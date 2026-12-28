package com.camryhu.launcher;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.provider.Settings;

import org.json.JSONObject;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * "Free memory": closes apps running in the background. Keeps the head
 * unit's own parts, this launcher and what draws its screens (WebView), the
 * keyboard, whatever is playing music, GMap6, and the navigation app while
 * guiding.
 * Uses root (su) when available; without it, only background apps Android
 * lets any app close are closed.
 */
final class Cleaner {
    private static volatile boolean running;

    private Cleaner() {}

    static void run(final Context ctx) {
        if (running) return;
        running = true;
        status("running", 0, 0);
        new Thread(new Runnable() {
            @Override public void run() {
                try { clean(ctx.getApplicationContext()); }
                finally { running = false; }
            }
        }, "cleaner").start();
    }

    private static void clean(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        long before = avail(am);
        Set<String> keep = keepList(c);
        PackageManager pm = c.getPackageManager();
        List<ApplicationInfo> apps = pm.getInstalledApplications(0);
        StringBuilder stop = new StringBuilder();
        int closed = 0;
        for (ApplicationInfo ai : apps) {
            String pkg = ai.packageName;
            if (keep.contains(pkg) || AppsActivity.isProtected(pkg) || pkg.startsWith("com.spd.")) continue;
            boolean user = (ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0;
            try { am.killBackgroundProcesses(pkg); } catch (RuntimeException ignored) { }
            if (user && (ai.flags & ApplicationInfo.FLAG_STOPPED) == 0) {
                // Running user app: stop it completely (root).
                stop.append("am force-stop ").append(pkg).append(";");
                closed++;
            }
        }
        // The file cache is left alone: dropping it frees nothing Android can't free by itself, and makes
        // every screen and app slow to open again afterwards.
        boolean root = stop.length() == 0 || Setup.su(stop.toString());
        if (!root) closed = 0;
        try { Thread.sleep(1500); } catch (InterruptedException ignored) { }
        long after = avail(am);
        status("done", Math.max(0, (after - before) / (1024 * 1024)), closed);
    }

    private static long avail(ActivityManager am) {
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return mi.availMem;
    }

    private static Set<String> keepList(Context c) {
        Set<String> keep = new HashSet<>();
        keep.add(c.getPackageName());
        // What draws this launcher's screens: closing it makes the home screen restart.
        keep.add("com.google.android.webview");
        keep.add("com.android.webview");
        keep.add("com.android.chrome");
        try {
            android.content.pm.PackageInfo wv = android.webkit.WebView.getCurrentWebViewPackage();
            if (wv != null) keep.add(wv.packageName);
        } catch (Throwable ignored) { }
        keep.add("com.android.bluetooth");
        keep.add("com.gmap6.app"); // offline navigation: keeps its map ready and a route going
        String ime = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        if (ime != null && ime.contains("/")) keep.add(ime.substring(0, ime.indexOf('/')));
        try {
            JSONObject s = new JSONObject(LiveState.snapshot());
            JSONObject m = s.optJSONObject("media");
            if (m != null && m.optString("pkg", "").length() > 0) keep.add(m.optString("pkg"));
            if (s.optJSONObject("nav") != null) {
                keep.add("com.google.android.apps.maps");
                keep.add("com.waze");
            }
        } catch (Exception ignored) { }
        return keep;
    }

    private static void status(String state, long freedMb, int closed) {
        JSONObject o = new JSONObject();
        try {
            o.put("state", state);
            o.put("freedMb", freedMb);
            o.put("closed", closed);
            o.put("at", System.currentTimeMillis());
        } catch (Exception ignored) { }
        LiveState.put("cleanup", o);
    }

    /* ---------------- automatic, gentle clean-up ----------------
     * Every 3 minutes: if free memory is low (under a fifth of it, or under 400 MB), apps sitting in
     * the background are closed, the way Android itself would close them. Nothing on screen, nothing
     * playing music, the navigation app while guiding, the keyboard and the head unit's own parts
     * are left alone, and apps are not force-stopped, so they reopen where they were. */
    private static android.os.Handler autoH;
    private static long lastAuto;
    private static final String AUTO_PREF = "autoClean";

    static boolean autoOn(Context c) { return NavRailService.prefs(c).getBoolean(AUTO_PREF, true); }

    static void setAuto(Context c, boolean on) {
        NavRailService.prefs(c).edit().putBoolean(AUTO_PREF, on).apply();
        LiveState.put("autoClean", on);
    }

    static synchronized void autoStart(Context ctx) {
        final Context c = ctx.getApplicationContext();
        LiveState.put("autoClean", autoOn(c));
        if (autoH != null) return;
        android.os.HandlerThread t = new android.os.HandlerThread("auto-clean", android.os.Process.THREAD_PRIORITY_BACKGROUND);
        t.start();
        autoH = new android.os.Handler(t.getLooper());
        autoH.postDelayed(new Runnable() { @Override public void run() {
            try { autoCheck(c); } catch (Throwable ignored) { }
            autoH.postDelayed(this, 180_000);
        } }, 90_000);
    }

    private static void autoCheck(Context c) {
        if (running || !autoOn(c)) return;
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        long low = Math.max(400L << 20, mi.totalMem / 5);
        LiveState.put("memFreeMb", mi.availMem >> 20);
        if (!mi.lowMemory && mi.availMem > low) return;
        long now = System.currentTimeMillis();
        if (now - lastAuto < 8 * 60_000) return;
        lastAuto = now;
        running = true;
        try {
            long before = mi.availMem;
            Set<String> keep = keepList(c);
            String top = Setup.topPkg;
            if (top != null) keep.add(top);
            int closed = 0;
            for (ApplicationInfo ai : c.getPackageManager().getInstalledApplications(0)) {
                String pkg = ai.packageName;
                if (keep.contains(pkg) || AppsActivity.isProtected(pkg) || pkg.startsWith("com.spd.")) continue;
                if ((ai.flags & ApplicationInfo.FLAG_STOPPED) != 0) continue;
                try { am.killBackgroundProcesses(pkg); closed++; } catch (RuntimeException ignored) { }
            }
            Setup.su("am kill-all"); // with root: every cached background process Android considers safe to close
            try { Thread.sleep(1500); } catch (InterruptedException ignored) { }
            long freed = Math.max(0, (avail(am) - before) >> 20);
            JSONObject o = new JSONObject();
            try { o.put("state", "auto"); o.put("freedMb", freed); o.put("closed", closed); o.put("at", now); } catch (Exception ignored) { }
            LiveState.put("cleanup", o);
            LiveState.put("memFreeMb", avail(am) >> 20);
        } finally {
            running = false;
        }
    }

    /** Free memory now, in MB, for the page. */
    static long availMb(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        return avail(am) / (1024 * 1024);
    }
}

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
 * "Free memory": closes apps running in the background and drops the
 * system's file cache. Keeps the head unit's own parts, this launcher, the
 * keyboard, whatever is playing music and the navigation app while guiding.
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
        boolean root = Setup.su(stop + "sync; echo 3 > /proc/sys/vm/drop_caches");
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

    /** Free memory now, in MB, for the page. */
    static long availMb(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        return avail(am) / (1024 * 1024);
    }
}

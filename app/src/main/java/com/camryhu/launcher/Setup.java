package com.camryhu.launcher;

import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;

/**
 * System switches the app can flip itself once it has the "write secure
 * settings" permission, given once from a computer:
 *   adb shell pm grant com.camryhu.launcher android.permission.WRITE_SECURE_SETTINGS
 * Without it, root (su) is tried, and failing that the adb command is shown.
 */
final class Setup {
    static final String GRANT = "adb shell pm grant com.camryhu.launcher android.permission.WRITE_SECURE_SETTINGS";

    private Setup() {}

    private static boolean exempted;

    /**
     * Android 9 blocks apps from calling some internal system methods. Lift
     * that for this app (only inside its own process) so it can keep a strip
     * of the screen free for the side buttons without root.
     */
    static synchronized void allowInternalApis() {
        if (exempted) return;
        exempted = true;
        try {
            java.lang.reflect.Method forName = Class.class.getDeclaredMethod("forName", String.class);
            java.lang.reflect.Method getMethod = Class.class.getDeclaredMethod("getDeclaredMethod", String.class, Class[].class);
            Class<?> vm = (Class<?>) forName.invoke(null, "dalvik.system.VMRuntime");
            java.lang.reflect.Method getRuntime = (java.lang.reflect.Method) getMethod.invoke(vm, "getRuntime", null);
            java.lang.reflect.Method setExempt = (java.lang.reflect.Method) getMethod.invoke(vm, "setHiddenApiExemptions",
                    new Class[]{String[].class});
            setExempt.invoke(getRuntime.invoke(null), new Object[]{new String[]{"L"}});
        } catch (Throwable ignored) { }
    }

    /**
     * The head unit has just started or woken up: show this home screen. Tried again a few times,
     * because the head unit's own start-up apps can open on top of it in the first seconds.
     */
    static void showHomeAtStart(Context ctx) {
        final Context c = ctx.getApplicationContext();
        if (!NavRailService.prefs(c).getBoolean("homeAtStart", true)) return;
        // The boot message and the side-button service both ask at start-up: one round of tries is enough.
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - homeAskedAt < 20000) return;
        homeAskedAt = now;
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        // The head unit brings back its own apps at power-on (radio, music, car info). That is not the
        // driver choosing an app, so the first tries come to the front whatever is open; only the later
        // ones step aside for an app the driver opened.
        final long t0 = System.currentTimeMillis();
        for (long d : new long[]{0, 1500, 3500, 6000, 9000, 14000, 22000, 32000}) {
            final long at = d;
            h.postDelayed(new Runnable() { @Override public void run() {
                if (at > 9000 && d0(c) && lastUserApp > t0 + 10000) return;
                if (at > 9000 && ScreenActivity.resumed) return;
                try {
                    c.startActivity(new android.content.Intent(c, MainActivity.class)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                            .putExtra("keepPage", true));
                } catch (Exception ignored) { }
            } }, d);
        }
        // Make sure Android itself treats this as the home screen too (needs root; harmless if refused).
        new Thread(new Runnable() { @Override public void run() { makeDefaultHome(c); } }, "home").start();
    }

    /** True once the driver has opened something else after start-up: then stop pulling Home to the front. */
    private static boolean d0(Context c) { return System.currentTimeMillis() - lastUserApp < 20000; }
    static volatile long lastUserApp;
    /** The app on screen now (from the side-button service), so clean-up never closes it. */
    static volatile String topPkg;
    private static long homeAskedAt = -60000;

    /** Makes this app the home screen, so Home and Back never lead to the old one. */
    static boolean makeDefaultHome(Context c) {
        return su("cmd package set-home-activity " + c.getPackageName() + "/" + MainActivity.class.getName());
    }

    /** Android's window, transition and animator speeds: 1 = normal, 0.5 = twice as fast. */
    static boolean setAnimationScale(Context c, float scale) {
        String v = String.valueOf(scale);
        if (canWrite(c)) {
            try {
                Settings.Global.putString(c.getContentResolver(), Settings.Global.WINDOW_ANIMATION_SCALE, v);
                Settings.Global.putString(c.getContentResolver(), Settings.Global.TRANSITION_ANIMATION_SCALE, v);
                Settings.Global.putString(c.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, v);
                return true;
            } catch (Exception ignored) { }
        }
        return su("settings put global window_animation_scale " + v + " && settings put global transition_animation_scale " + v
                + " && settings put global animator_duration_scale " + v);
    }

    static float animationScale(Context c) {
        try {
            return Settings.Global.getFloat(c.getContentResolver(), Settings.Global.WINDOW_ANIMATION_SCALE, 1f);
        } catch (Exception e) {
            return 1f;
        }
    }

    static boolean canWrite(Context c) {
        return c.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED;
    }

    private static String listener(Context c) { return c.getPackageName() + "/" + MediaListener.class.getName(); }

    private static String rail(Context c) { return c.getPackageName() + "/" + NavRailService.class.getName(); }

    /** Turns on music/notification access for this app, if allowed to. */
    static void selfEnable(Context c) {
        if (!canWrite(c)) return;
        try {
            String cur = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
            if (cur == null || !cur.contains(listener(c))) {
                Settings.Secure.putString(c.getContentResolver(), "enabled_notification_listeners",
                        cur == null || cur.isEmpty() ? listener(c) : cur + ":" + listener(c));
            }
        } catch (Exception ignored) { }
    }

    static boolean railEnabled(Context c) {
        String s = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(rail(c));
    }

    /** Switches the side buttons' accessibility service on or off. */
    static boolean setRail(Context c, boolean on) {
        String cur = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        StringBuilder sb = new StringBuilder();
        if (cur != null) for (String part : cur.split(":")) {
            if (part.isEmpty() || part.equals(rail(c))) continue;
            sb.append(sb.length() > 0 ? ":" : "").append(part);
        }
        if (on) sb.append(sb.length() > 0 ? ":" : "").append(rail(c));
        if (canWrite(c)) {
            try {
                Settings.Secure.putString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, sb.toString());
                if (on) Settings.Secure.putInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1);
                return true;
            } catch (Exception ignored) { }
        }
        return su("settings put secure enabled_accessibility_services '" + sb + "'"
                + (on ? " && settings put secure accessibility_enabled 1" : ""));
    }

    static boolean stockBarHidden(Context c) {
        String v = Settings.Global.getString(c.getContentResolver(), "policy_control");
        return v != null && v.contains("immersive");
    }

    /** Hides the head unit's own top bar in every app (swipe down from the top edge to show it). */
    static boolean setStockBarHidden(Context c, boolean hide) {
        if (canWrite(c)) {
            try {
                Settings.Global.putString(c.getContentResolver(), "policy_control", hide ? "immersive.full=*" : null);
                return true;
            } catch (Exception ignored) { }
        }
        return su("settings put global policy_control " + (hide ? "immersive.full=*" : "null"));
    }

    /**
     * Shrinks the area other apps use, so they sit beside the side buttons
     * instead of under them. Same as "adb shell wm overscan l,t,r,b".
     */
    static boolean overscan(int left, int top, int right, int bottom) {
        allowInternalApis();
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            Object b = sm.getMethod("getService", String.class).invoke(null, "window");
            Class<?> stub = Class.forName("android.view.IWindowManager$Stub");
            Object wm = stub.getMethod("asInterface", android.os.IBinder.class).invoke(null, b);
            wm.getClass().getMethod("setOverscan", int.class, int.class, int.class, int.class, int.class)
                    .invoke(wm, 0, left, top, right, bottom);
            return true;
        } catch (Throwable ignored) { }
        return su(left == 0 && top == 0 && right == 0 && bottom == 0 ? "wm overscan reset"
                : "wm overscan " + left + "," + top + "," + right + "," + bottom);
    }

    private static long lastKeep;

    /**
     * When the head unit force-closes this app (Recents "clear all", or its own cleaner when the
     * car starts), Android also switches off the side buttons' accessibility service. Turn it back
     * on, unless the driver switched the side buttons off. Runs off the main thread.
     */
    static void keepRailOn(final Context ctx) {
        long now = System.currentTimeMillis();
        if (now - lastKeep < 3000) return;
        lastKeep = now;
        final Context c = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                // With root, give the app its own right to change these settings, so no root prompt next time.
                if (!canWrite(c)) su("pm grant " + c.getPackageName() + " android.permission.WRITE_SECURE_SETTINGS");
                if (!NavRailService.prefs(c).getBoolean("on", true)) return;
                if (!railEnabled(c)) setRail(c, true);
                else if (canWrite(c)) {
                    try {
                        if (Settings.Secure.getInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1)
                            Settings.Secure.putInt(c.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 1);
                    } catch (Exception ignored) { }
                }
            }
        }, "keep-rail").start();
    }

    /** The head unit's floating shortcut buttons (two of the maker's own system settings). */
    static boolean stockFloatHidden(Context c) {
        return Settings.System.getInt(c.getContentResolver(), "SETTINGS_SHORTCUT_FLOAT", 0) == 0
                && Settings.System.getInt(c.getContentResolver(), "SIDEBAR_APPS_FLOAT_BUTTON", 0) == 0;
    }

    static boolean setStockFloatHidden(boolean hide) {
        return su("settings put system SETTINGS_SHORTCUT_FLOAT " + (hide ? 0 : 1)
                + " && settings put system SIDEBAR_APPS_FLOAT_BUTTON " + (hide ? 0 : 2));
    }

    /**
     * Sets the red-and-black GR Sport wallpaper for the whole head unit (home and lock screen),
     * which the stock apps such as car settings show behind their screens. Off the main thread.
     */
    static void applyWallpaper(final Context ctx, final Runnable done) {
        final Context c = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                boolean ok = false;
                try (java.io.InputStream in = c.getResources().openRawResource(R.raw.gr_wallpaper)) {
                    android.app.WallpaperManager wm = android.app.WallpaperManager.getInstance(c);
                    wm.setStream(in, null, true, android.app.WallpaperManager.FLAG_SYSTEM | android.app.WallpaperManager.FLAG_LOCK);
                    ok = true;
                } catch (Exception ignored) { }
                NavRailService.prefs(c).edit().putBoolean("wallApplied", true).putString("wallState", ok ? "ok" : "failed").apply();
                if (done != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(done);
            }
        }, "wallpaper").start();
    }

    /** Puts the head unit's own wallpaper back. */
    static void resetWallpaper(final Context ctx, final Runnable done) {
        final Context c = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                try { android.app.WallpaperManager.getInstance(c).clear(android.app.WallpaperManager.FLAG_SYSTEM | android.app.WallpaperManager.FLAG_LOCK); }
                catch (Exception ignored) { }
                NavRailService.prefs(c).edit().putString("wallState", "stock").apply();
                if (done != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(done);
            }
        }, "wallpaper").start();
    }

    /**
     * With root: give the launcher location and microphone access, and switch location on if it is off,
     * so the weather, speed and Pip's ears work without digging through settings. Runs off the main thread.
     */
    static void grantAccess(final Context ctx, final Runnable after) {
        final Context c = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                String pkg = c.getPackageName();
                if (c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
                    su("pm grant " + pkg + " android.permission.ACCESS_FINE_LOCATION; pm grant " + pkg + " android.permission.ACCESS_COARSE_LOCATION");
                if (c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                    su("pm grant " + pkg + " android.permission.RECORD_AUDIO");
                    su("pm grant " + pkg + " android.permission.READ_EXTERNAL_STORAGE");
                if (!locationOn(c)) {
                    try { if (canWrite(c)) Settings.Secure.putInt(c.getContentResolver(), Settings.Secure.LOCATION_MODE, Settings.Secure.LOCATION_MODE_HIGH_ACCURACY); }
                    catch (Exception ignored) { }
                    if (!locationOn(c)) su("settings put secure location_mode 3");
                }
                LiveState.put("locationOn", locationOn(c));
                if (after != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(after);
            }
        }, "grant-access").start();
    }

    static boolean locationOn(Context c) {
        try { return Settings.Secure.getInt(c.getContentResolver(), Settings.Secure.LOCATION_MODE, 0) != 0; }
        catch (Exception e) { return false; }
    }

    /** Runs a command as root; false if root is missing or refused. Blocks briefly. */
    static boolean su(String cmd) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }
}

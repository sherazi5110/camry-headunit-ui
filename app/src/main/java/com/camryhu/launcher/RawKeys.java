package com.camryhu.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * Steering wheel buttons that never reach Android as normal key presses (the maker's own key
 * app takes them first). With root, "getevent" shows the raw button signals of every input
 * device, so the button can still be learnt here and watched for, to open Pip.
 * The button keeps doing its normal job too: a raw signal can only be watched, not taken.
 */
final class RawKeys {
    interface Found { void found(String dev, String key); void nothing(String hint); }

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static volatile Process learnProc, watchProc;
    private static volatile boolean watching;
    private static Runnable holdTask;

    private RawKeys() {}

    /** Wait up to 12 s for any hardware button (not the touch screen). */
    static void learn(final Found cb) {
        stopLearning();
        new Thread(() -> {
            String[] got = null;
            try {
                Process p = learnProc = Runtime.getRuntime().exec(new String[]{"su", "-c", "getevent -ql"});
                UI.postDelayed(RawKeys::stopLearning, 12000);
                BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                String line;
                while ((line = r.readLine()) != null) {
                    String[] k = parse(line);
                    if (k != null && "DOWN".equals(k[2])) { got = k; break; }
                }
            } catch (Exception ignored) { }
            stopLearning();
            final String[] g = got;
            if (g != null) UI.post(() -> cb.found(g[0], g[1]));
            else { final String hint = logHint(); UI.post(() -> cb.nothing(hint)); }
        }, "raw-learn").start();
    }

    static void stopLearning() {
        Process p = learnProc; learnProc = null;
        if (p != null) try { p.destroy(); } catch (Exception ignored) { }
    }

    /** "/dev/input/event2: EV_KEY  KEY_VOLUMEUP  DOWN" -> {dev, key, DOWN}; null for anything else or touch. */
    private static String[] parse(String line) {
        int c = line.indexOf(':');
        if (c < 0) return null;
        String[] f = line.substring(c + 1).trim().split("\\s+");
        if (f.length < 3 || !"EV_KEY".equals(f[0])) return null;
        if (f[1].startsWith("BTN_")) return null; // touch screen and mouse, not buttons
        return new String[]{line.substring(0, c).trim(), f[1], f[2]};
    }

    /** Nothing seen: look in the system log for clues about how this head unit sends its buttons. */
    private static String logHint() {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", "logcat -d -v brief -t 400"});
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line, last = null;
            while ((line = r.readLine()) != null) {
                String l = line.toLowerCase();
                if ((l.contains("key") || l.contains("swc") || l.contains("steer") || l.contains("wheel")) && !l.contains("camryhu")) last = line;
            }
            p.destroy();
            return last == null ? "" : last.length() > 160 ? last.substring(0, 160) : last;
        } catch (Exception e) { return ""; }
    }

    /** Keep watching the learnt raw button (when there is one) and open Pip on it. Safe to call often. */
    static synchronized void watch(final Context ctx) {
        final Context c = ctx.getApplicationContext();
        SharedPreferences p = PipKeys.prefs(c);
        final String dev = p.getString("rawDev", null), key = p.getString("rawKey", null);
        if (dev == null || key == null) { unwatch(); return; }
        if (watching) return;
        watching = true;
        new Thread(() -> {
            int fails = 0;
            while (watching) {
                long started = System.currentTimeMillis();
                try {
                    Process proc = watchProc = Runtime.getRuntime().exec(new String[]{"su", "-c", "getevent -ql " + dev});
                    BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream()));
                    String line;
                    while (watching && (line = r.readLine()) != null) {
                        String[] k = parse(line);
                        if (k != null && key.equals(k[1])) UI.post(() -> press(c, "DOWN".equals(k[2]) || "REPEAT".equals(k[2]) ? 1 : 0, "REPEAT".equals(k[2])));
                    }
                } catch (Exception ignored) { }
                if (!watching) break;
                fails = System.currentTimeMillis() - started < 5000 ? fails + 1 : 0;
                if (fails > 5) { watching = false; break; } // no root or no device: give up quietly
                try { Thread.sleep(3000); } catch (InterruptedException e) { break; }
            }
        }, "raw-watch").start();
    }

    static synchronized void unwatch() {
        watching = false;
        Process p = watchProc; watchProc = null;
        if (p != null) try { p.destroy(); } catch (Exception ignored) { }
    }

    /** Same choice as for normal buttons: open Pip on a press, or only when the button is held. */
    private static void press(Context c, int down, boolean repeat) {
        boolean hold = !"press".equals(PipKeys.prefs(c).getString("mode", "hold"));
        if (down == 1 && !repeat) {
            if (!hold) { PipKeys.open(c, "button"); return; }
            if (holdTask != null) UI.removeCallbacks(holdTask);
            holdTask = () -> { holdTask = null; PipKeys.open(c, "button"); };
            UI.postDelayed(holdTask, 700);
        } else if (down == 0 && holdTask != null) {
            UI.removeCallbacks(holdTask);
            holdTask = null;
        }
    }
}

package com.camryhu.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;

/**
 * Opens Pip from a button, such as the voice or mic button on the steering wheel.
 * The side buttons service (NavRailService) passes every hardware key here; the button
 * is learnt in HU setup, "Steering wheel button for Pip".
 *
 * Two ways to use it:
 *   hold  - hold the button for most of a second; a short press still does its normal job.
 *   press - a press opens Pip; the button's normal job is replaced.
 */
final class PipKeys {
    static final String PREFS = "pipkeys";
    private static final long HOLD_MS = 700;

    /** Set while HU setup waits for a button; gets the key, then is cleared. */
    interface Learner { void learnt(int code, int scan); }
    static volatile Learner learning;

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static Runnable holdTask;
    private static boolean fired;

    private PipKeys() {}

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static String describe(Context c) {
        SharedPreferences p = prefs(c);
        int code = p.getInt("code", 0), scan = p.getInt("scan", 0);
        if (code == 0 && scan == 0 && p.getInt("canId", 0) != 0)
            return "Button: car signal " + p.getInt("canId", 0) + " " + CarIds.name(c, p.getInt("canId", 0)) + " = " + p.getString("canVal", "");
        if (code == 0 && scan == 0 && p.getString("rawKey", null) != null)
            return "Button: " + p.getString("rawKey", "").replace("KEY_", "").replace('_', ' ').toLowerCase() + " (raw signal, " + p.getString("rawDev", "") + ")";
        if (code == 0 && scan == 0 && p.getString("trigPkg", null) != null)
            return "Button: the one that opens " + p.getString("trigPkg", "") + " (Pip comes instead)";
        if (code == 0 && scan == 0) return "No button chosen yet";
        String name = code != 0 ? KeyEvent.keyCodeToString(code).replace("KEYCODE_", "").replace('_', ' ').toLowerCase() : "unnamed button";
        return "Button: " + name + " (key " + code + (scan != 0 ? ", scan " + scan : "") + ")";
    }

    /** Called with every hardware key. Returns true when the key was used up here. */
    static boolean onKey(final Context c, KeyEvent e) {
        Learner l = learning;
        if (l != null) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                learning = null;
                l.learnt(e.getKeyCode(), e.getScanCode());
            }
            return true;
        }
        SharedPreferences p = prefs(c);
        int code = p.getInt("code", 0), scan = p.getInt("scan", 0);
        if (code == 0 && scan == 0) return false;
        boolean match = code != 0 && code != KeyEvent.KEYCODE_UNKNOWN ? e.getKeyCode() == code : e.getScanCode() == scan;
        if (!match) return false;

        if ("press".equals(p.getString("mode", "hold"))) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) open(c, "button");
            return true;
        }
        // Hold: let the button work as usual, and open Pip when it is held.
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            fired = false;
            if (holdTask != null) UI.removeCallbacks(holdTask);
            holdTask = new Runnable() { @Override public void run() { fired = true; open(c, "button"); } };
            UI.postDelayed(holdTask, HOLD_MS);
        } else if (e.getAction() == KeyEvent.ACTION_UP) {
            if (holdTask != null) UI.removeCallbacks(holdTask);
            holdTask = null;
            if (fired) { fired = false; return true; }
        }
        return false;
    }

    /** Brings up Pip's screen and, if chosen, starts listening. */
    static void open(Context c, String why) {
        boolean listen = prefs(c).getBoolean("listen", true);
        LiveState.put("buddyWake", listen ? System.currentTimeMillis() : 0);
        Intent i = new Intent(c, MainActivity.class).putExtra("page", "Buddy");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(i); } catch (Exception ignored) { }
    }
}

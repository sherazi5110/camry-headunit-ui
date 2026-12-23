package com.camryhu.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.util.HashMap;
import java.util.Map;

/**
 * The steering wheel's mic button on this head unit is read from the car (CAN bus) by the maker's
 * car data service, not sent to Android as a key. This learns which car value the button changes,
 * and opens Pip when that value comes again.
 */
final class CanKeys {
    interface Found { void found(int id, String name, String value); }

    private static volatile Found learning;
    private static long learnStart;
    private static final Map<Integer, Long> lastSeen = new HashMap<>();
    private static long lastFire;
    private static final Handler UI = new Handler(Looper.getMainLooper());

    private CanKeys() {}

    static void learn(Found f) { learnStart = System.currentTimeMillis(); learning = f; }
    static void stopLearning() { learning = null; }

    private static boolean keyish(String name) {
        String n = name.toUpperCase();
        return n.startsWith("KEYS.") || n.contains("KEYCODE") || n.contains("VOICE") || n.contains("SPEECH")
                || n.contains("BUTTON") || n.contains("_KEY") || n.contains("KEY_") || n.startsWith("STEERINGWHEEL.");
    }

    /** Every value from the car data service. */
    static void onCar(final Context c, final int id, final String json) {
        long now = System.currentTimeMillis();
        Long before;
        synchronized (lastSeen) { before = lastSeen.put(id, now); }
        final Found f = learning;
        if (f != null) {
            String name = CarIds.name(c, id);
            // A button: a key-like value, or one that was quiet for the 10 s before learning began.
            boolean quiet = before == null || before < learnStart - 10000;
            if (now - learnStart > 300 && (keyish(name) || quiet) && !isRelease(json)) {
                learning = null;
                final String nm = name;
                UI.post(() -> f.found(id, nm, json));
            }
            return;
        }
        SharedPreferences p = PipKeys.prefs(c);
        int want = p.getInt("canId", 0);
        if (want == 0 || want != id) return;
        String val = p.getString("canVal", null);
        if (val != null && !val.equals(json)) return;
        if (now - lastFire < 1500) return;
        lastFire = now;
        UI.post(() -> PipKeys.open(c, "can"));
    }

    /** Button-up values (0, false, empty) are not the press. */
    private static boolean isRelease(String json) {
        String j = json.trim();
        return j.equals("0") || j.equals("0.0") || j.equals("false") || j.equals("{}") || j.equals("\"\"") || j.equals("null");
    }
}

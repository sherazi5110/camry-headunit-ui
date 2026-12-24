package com.camryhu.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

/**
 * Total distance. This car's CAN box profile does not send the odometer, so
 * the driver types the dashboard reading in once and the head unit adds the
 * distance driven since (from CAN speed, or GPS when CAN has none). If a CAN
 * box does send a total, that wins. Publishes LiveState "odo": {km, source}.
 */
final class Odometer {
    private static SharedPreferences prefs;
    private static double km = -1;
    private static long lastAt;
    private static long canAt;
    private static double savedKm;
    private static double shownKm = -1;

    private Odometer() {}

    static synchronized void init(Context c) {
        if (prefs != null) return;
        prefs = c.getApplicationContext().getSharedPreferences("odometer", 0);
        km = Double.longBitsToDouble(prefs.getLong("km", Double.doubleToLongBits(-1)));
        savedKm = km;
        publish(true);
    }

    /** Driver typed the dashboard reading. */
    static synchronized void set(double value) {
        if (prefs == null || value < 0 || value > 2_000_000) return;
        km = value;
        save();
        prefs.edit().putString("source", "set").putLong("setAt", System.currentTimeMillis()).apply();
        publish(true);
    }

    /** Total from the CAN box, if it ever sends one. */
    static synchronized void fromCar(double value) {
        if (prefs == null || value <= 0) return;
        km = value;
        save();
        prefs.edit().putString("source", "car").apply();
        publish(true);
    }

    /** Latest speed from either source, for screens that care whether the car is moving. */
    static volatile double lastKmh;
    static volatile long lastKmhAt;

    /** Speed in km/h; fromCar false = GPS (ignored while CAN speed is coming in). */
    static synchronized void onSpeed(double kmh, boolean fromCar) {
        long now = System.currentTimeMillis();
        if (fromCar || now - canAt >= 4000) { lastKmh = kmh; lastKmhAt = now; }
        Trip.onSpeed(kmh, fromCar);
        if (fromCar) canAt = now;
        else if (now - canAt < 4000) return;
        if (prefs == null || km < 0) { lastAt = now; return; }
        if (lastAt > 0 && kmh > 1 && kmh < 250) {
            long dt = Math.min(now - lastAt, 3000);
            km += kmh * dt / 3_600_000.0;
            if (km - savedKm >= 0.05) save();
            publish(false);
        }
        lastAt = now;
    }

    private static void save() {
        prefs.edit().putLong("km", Double.doubleToLongBits(km)).apply();
        savedKm = km;
    }

    private static void publish(boolean force) {
        if (!force && Math.abs(km - shownKm) < 0.1) return;
        shownKm = km;
        if (km < 0) { LiveState.put("odo", null); return; }
        JSONObject o = new JSONObject();
        try {
            o.put("km", Math.round(km * 10) / 10.0);
            o.put("source", prefs.getString("source", "set"));
        } catch (Exception ignored) { }
        LiveState.put("odo", o);
    }
}

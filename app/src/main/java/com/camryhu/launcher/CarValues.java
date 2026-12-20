package com.camryhu.launcher;

import org.json.JSONObject;

import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

/**
 * Turns raw car data codes from the head unit's car service into the named
 * values the pages use. Codes and formats come from the Toyota CAN box
 * handlers inside that service (Hiworld / Simple Soft / Raise / Binary).
 */
final class CarValues {
    static final int CURRENT_SPEED = 140062;   // float, km/h
    static final int GEAR = 140080;            // int, raw byte from the CAN box (meaning not confirmed yet)
    static final int TURN_SIGNAL = 140058;     // int: 0 off, 1 left, 2 right, 3 hazard
    static final int POSITION_LIGHT = 140059;  // int
    static final int DOORS = 50001;            // bundle: frontLeft, frontRight, rearLeft, rearRight, trunk, hood
    static final int OUT_TEMP = 30023;         // bundle: value, unit
    static final int AC_TEMP = 30006;          // bundle: value, unit, min, max (arg 0 driver, 1 passenger)
    static final int BATTERY_LEVEL = 160006;   // int, 0..8 bars
    static final int ENERGY_FLOW = 160003;     // bundle of 0/1 flags
    static final int EV_MODE = 100602;         // int 0/1
    static final int RANGE = 100011;           // bundle: value, unit
    static final int AVG_SPEED = 100001;

    static final int T_INT = 9, T_FLOAT = 10, T_BUNDLE = 12;

    /** What to read every couple of seconds: {code, arg, type}. */
    static final int[][] POLL = {
            {CURRENT_SPEED, 0, T_FLOAT}, {GEAR, 0, T_INT}, {TURN_SIGNAL, 0, T_INT},
            {DOORS, 0, T_BUNDLE}, {OUT_TEMP, 0, T_BUNDLE}, {AC_TEMP, 0, T_BUNDLE}, {AC_TEMP, 1, T_BUNDLE},
            {BATTERY_LEVEL, 0, T_INT}, {ENERGY_FLOW, 0, T_BUNDLE}, {EV_MODE, 0, T_INT}, {RANGE, 0, T_BUNDLE},
    };

    /** Codes the car has actually sent at least once (so a 0 from a read is real). */
    private static final Set<String> SEEN = Collections.synchronizedSet(new HashSet<String>());

    private CarValues() {}

    /** fromCar: true for a pushed change, false for a value we read ourselves. */
    static void onValue(int id, String json, int arg, boolean fromCar) {
        String seenKey = id + "/" + arg;
        Object v;
        try {
            v = json.startsWith("{") ? new JSONObject(json) : json.startsWith("\"") ? json : Double.valueOf(json);
        } catch (Exception e) {
            return;
        }
        if (fromCar) SEEN.add(seenKey);
        else if (!SEEN.contains(seenKey)) {
            if (isEmpty(v)) return; // never sent by the car: the service's default, not real data
            SEEN.add(seenKey);
        }
        try {
            switch (id) {
                case CURRENT_SPEED: {
                    double kmh = ((Number) v).doubleValue();
                    JSONObject p = new JSONObject();
                    p.put("canSpeed", kmh);
                    p.put("canSpeedAt", System.currentTimeMillis());
                    LiveState.apply(p);
                    break;
                }
                case GEAR:
                    LiveState.put("gearRaw", ((Number) v).intValue());
                    break;
                case TURN_SIGNAL:
                    LiveState.put("turn", ((Number) v).intValue());
                    break;
                case POSITION_LIGHT:
                    LiveState.put("lights", ((Number) v).intValue());
                    break;
                case BATTERY_LEVEL:
                    LiveState.put("battLevel", ((Number) v).intValue());
                    break;
                case EV_MODE:
                    LiveState.put("evMode", ((Number) v).intValue());
                    break;
                case DOORS: {
                    JSONObject b = (JSONObject) v, d = new JSONObject();
                    d.put("fl", b.optInt("frontLeft"));
                    d.put("fr", b.optInt("frontRight"));
                    d.put("rl", b.optInt("rearLeft"));
                    d.put("rr", b.optInt("rearRight"));
                    d.put("trunk", b.optInt("trunk"));
                    d.put("hood", b.optInt("hood"));
                    LiveState.put("doors", d);
                    break;
                }
                case OUT_TEMP: {
                    JSONObject b = (JSONObject) v;
                    if (!b.has("value")) break;
                    double t = b.optDouble("value");
                    if (b.optInt("unit") == 1) t = (t - 32) * 5 / 9; // Fahrenheit
                    LiveState.put("outTemp", t);
                    break;
                }
                case AC_TEMP: {
                    JSONObject b = (JSONObject) v;
                    if (!b.has("value")) break;
                    double t = b.optDouble("value");
                    double min = b.optDouble("min", Double.NaN), max = b.optDouble("max", Double.NaN);
                    if (!Double.isNaN(min) && t < min) t = -1;      // shown as LO
                    else if (!Double.isNaN(max) && t > max) t = 99; // shown as HI
                    LiveState.put(arg == 1 ? "acPassenger" : "acDriver", t);
                    break;
                }
                case ENERGY_FLOW:
                    LiveState.put("energy", v);
                    break;
                case RANGE: {
                    JSONObject b = (JSONObject) v;
                    if (b.has("value")) LiveState.put("range", b.optInt("value"));
                    break;
                }
                case AVG_SPEED:
                    if (v instanceof Number) LiveState.put("avgSpeed", ((Number) v).intValue());
                    break;
                default:
                    break;
            }
        } catch (Exception ignored) { }
    }

    private static boolean isEmpty(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue() == 0;
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v;
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                if ("unit".equals(k) || "step".equals(k) || "min".equals(k) || "max".equals(k)) continue;
                Object x = o.opt(k);
                if (x instanceof Number && ((Number) x).doubleValue() != 0) return false;
                if (x instanceof String && !((String) x).isEmpty()) return false;
                if (x instanceof Boolean && (Boolean) x) return false;
            }
            return true;
        }
        return v == null || "\"\"".equals(v);
    }
}

package com.camryhu.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Trip computer and eco coach for the hybrid page.
 *
 * Measured from the car: speed (CAN, else GPS), the energy-flow arrows (engine on, electric only,
 * recovering energy) and the hybrid battery level. The car does not send fuel use, so two things
 * are estimates and the page says so: energy recovered (from how much the car slowed down while
 * recovering) and the fuel cost of driving faster (air drag and how often the engine runs).
 *
 * A trip starts when the car moves after 15 minutes or more without driving. The last trips and a
 * per-speed record (how much of each speed range was driven on the battery) are remembered, so
 * the advice is about this car and this driver.
 *
 * Publishes LiveState "trip" (this trip), "tripHist" (last trips) and "eco" (learned advice).
 */
final class Trip {
    private static final double MASS = 1650; // kg, Camry hybrid with a driver
    private static final long NEW_TRIP_GAP = 15 * 60_000L;
    private static final int BANDS = 14; // 0-9, 10-19, ... 130+ km/h

    private static SharedPreferences prefs;

    // This trip.
    private static long startAt, lastAt, movingMs, idleMs, idleEngMs, engineMs, regenMs, fastMs, sumKmhMs;
    private static double km, evKm, flowKm, regenWh, maxKmh;
    private static int hardAcc, hardBrake, battStart = -1, battNow = -1;

    // Speed samples.
    private static long lastT, canAt, lastHardAcc, lastHardBrake, savedAt, shownAt;
    private static double lastV;

    // Energy flow from the car.
    private static long flowAt;
    private static boolean engineOn, regen;

    // Learned over all trips: per speed band, km driven, km with flow data, km on the battery.
    private static final double[] bandKm = new double[BANDS], bandFlowKm = new double[BANDS], bandEvKm = new double[BANDS];

    private Trip() {}

    static synchronized void init(Context c) {
        if (prefs != null) return;
        prefs = c.getApplicationContext().getSharedPreferences("trip", 0);
        try {
            JSONObject b = new JSONObject(prefs.getString("bands", "{}"));
            JSONArray a = b.optJSONArray("km"), f = b.optJSONArray("flow"), e = b.optJSONArray("ev");
            for (int i = 0; i < BANDS; i++) {
                if (a != null) bandKm[i] = a.optDouble(i, 0);
                if (f != null) bandFlowKm[i] = f.optDouble(i, 0);
                if (e != null) bandEvKm[i] = e.optDouble(i, 0);
            }
            JSONObject t = new JSONObject(prefs.getString("cur", "{}"));
            if (t.has("startAt")) {
                startAt = t.optLong("startAt"); lastAt = t.optLong("lastAt"); movingMs = t.optLong("movingMs");
                idleMs = t.optLong("idleMs"); idleEngMs = t.optLong("idleEngMs"); engineMs = t.optLong("engineMs");
                regenMs = t.optLong("regenMs"); fastMs = t.optLong("fastMs"); sumKmhMs = t.optLong("sumKmhMs");
                km = t.optDouble("km"); evKm = t.optDouble("evKm"); flowKm = t.optDouble("flowKm"); regenWh = t.optDouble("regenWh");
                maxKmh = t.optDouble("maxKmh"); hardAcc = t.optInt("hardAcc"); hardBrake = t.optInt("hardBrake");
                battStart = t.optInt("battStart", -1); battNow = t.optInt("battNow", -1);
            }
        } catch (Exception ignored) { }
        publish(true);
        publishHistory();
    }

    /** Speed in km/h from the car (fromCar) or GPS (ignored while the car's speed is coming in). */
    static synchronized void onSpeed(double v, boolean fromCar) {
        if (prefs == null || Double.isNaN(v) || v < 0 || v > 260) return;
        long now = System.currentTimeMillis();
        if (fromCar) canAt = now;
        else if (now - canAt < 4000) return;
        if (lastT == 0 || now - lastT > 5000) { lastT = now; lastV = v; return; } // first sample or a gap
        long dt = now - lastT;
        if (dt < 150) return;
        if (v > 1 && (startAt == 0 || now - lastAt > NEW_TRIP_GAP)) newTrip(now);
        if (startAt == 0) { lastT = now; lastV = v; return; }
        boolean flow = now - flowAt < 120_000;
        double dist = v * dt / 3_600_000.0;
        if (v > 1) {
            movingMs += dt; km += dist; sumKmhMs += (long) (v * dt);
            if (v > 110) fastMs += dt;
            if (v > maxKmh) maxKmh = v;
            int b = Math.min(BANDS - 1, (int) (v / 10));
            bandKm[b] += dist;
            if (flow) {
                flowKm += dist; bandFlowKm[b] += dist;
                if (engineOn) engineMs += dt; else { evKm += dist; bandEvKm[b] += dist; }
            }
            lastAt = now;
        } else {
            idleMs += dt;
            if (flow && engineOn) { idleEngMs += dt; engineMs += dt; }
        }
        if (flow && regen) regenMs += dt;
        // Acceleration over this sample: hard starts, hard braking, energy recovered.
        double a = (v - lastV) / 3.6 / (dt / 1000.0);
        if (a > 2.7 && now - lastHardAcc > 6000) { hardAcc++; lastHardAcc = now; }
        if (a < -3.5 && now - lastHardBrake > 6000) { hardBrake++; lastHardBrake = now; }
        if (v < lastV && lastV > 5) {
            double v0 = lastV / 3.6, v1 = v / 3.6, joules = 0.5 * MASS * (v0 * v0 - v1 * v1);
            // Gentle slowing in a Toyota hybrid is mostly done by the generator; hard braking mostly by the brakes.
            double eff = flow ? (regen ? 0.6 : 0) : (a > -2.5 ? 0.5 : 0.2);
            regenWh += joules * eff / 3600.0;
        }
        lastT = now; lastV = v;
        if (now - savedAt > 30_000) save(now);
        if (now - shownAt > 2000) publish(false);
    }

    /** The car's energy-flow arrows (CarValues ENERGY_FLOW). */
    static synchronized void onEnergy(Object v) {
        if (!(v instanceof JSONObject)) return;
        JSONObject f = (JSONObject) v;
        engineOn = f.optInt("engineWheel") > 0 || f.optInt("engineMotor") > 0;
        regen = f.optInt("wheelMotor") > 0 || f.optInt("wheelBattery") > 0;
        flowAt = System.currentTimeMillis();
    }

    /** Hybrid battery bars, 0-8. */
    static synchronized void onBattery(int level) {
        if (level < 0 || level > 8) return;
        battNow = level;
        if (battStart < 0 && startAt > 0) battStart = level;
    }

    /** "Start a new trip" on the page. */
    static synchronized void reset() {
        if (prefs == null) return;
        finish();
        clear();
        save(System.currentTimeMillis());
        publish(true);
        publishHistory();
    }

    private static void newTrip(long now) {
        finish();
        clear();
        startAt = now; lastAt = now;
        battStart = battNow;
        publishHistory();
    }

    private static void clear() {
        startAt = lastAt = movingMs = idleMs = idleEngMs = engineMs = regenMs = fastMs = sumKmhMs = 0;
        km = evKm = flowKm = regenWh = maxKmh = 0;
        hardAcc = hardBrake = 0; battStart = -1;
    }

    /** Keeps a finished trip (if it went anywhere) in the history, newest first, 12 at most. */
    private static void finish() {
        if (startAt == 0 || km < 0.3) return;
        try {
            JSONArray old = new JSONArray(prefs.getString("hist", "[]")), out = new JSONArray();
            JSONObject t = summary();
            JSONObject h = new JSONObject();
            h.put("at", startAt); h.put("km", t.opt("km")); h.put("min", t.opt("min")); h.put("score", t.opt("score"));
            h.put("evPct", t.opt("evPct")); h.put("regenWh", t.opt("regenWh")); h.put("avgKmh", t.opt("avgKmh"));
            out.put(h);
            for (int i = 0; i < old.length() && out.length() < 12; i++) out.put(old.get(i));
            double total = prefs.getFloat("totalKm", 0) + km, wh = prefs.getFloat("totalWh", 0) + regenWh;
            prefs.edit().putString("hist", out.toString()).putFloat("totalKm", (float) total).putFloat("totalWh", (float) wh).apply();
        } catch (Exception ignored) { }
    }

    private static void save(long now) {
        savedAt = now;
        try {
            JSONObject t = new JSONObject();
            if (startAt > 0) {
                t.put("startAt", startAt); t.put("lastAt", lastAt); t.put("movingMs", movingMs); t.put("idleMs", idleMs);
                t.put("idleEngMs", idleEngMs); t.put("engineMs", engineMs); t.put("regenMs", regenMs); t.put("fastMs", fastMs);
                t.put("sumKmhMs", sumKmhMs); t.put("km", km); t.put("evKm", evKm); t.put("flowKm", flowKm); t.put("regenWh", regenWh);
                t.put("maxKmh", maxKmh); t.put("hardAcc", hardAcc); t.put("hardBrake", hardBrake);
                t.put("battStart", battStart); t.put("battNow", battNow);
            }
            JSONObject b = new JSONObject();
            JSONArray a = new JSONArray(), f = new JSONArray(), e = new JSONArray();
            for (int i = 0; i < BANDS; i++) { a.put(round(bandKm[i], 2)); f.put(round(bandFlowKm[i], 2)); e.put(round(bandEvKm[i], 2)); }
            b.put("km", a); b.put("flow", f); b.put("ev", e);
            prefs.edit().putString("cur", t.toString()).putString("bands", b.toString()).apply();
        } catch (Exception ignored) { }
    }

    /* ---------------- scoring and advice ---------------- */

    private static double round(double v, int d) { double k = Math.pow(10, d); return Math.round(v * k) / k; }

    /** Eco score 0-100, or -1 for a trip too short to judge. */
    private static int score() {
        if (km < 1) return -1;
        double s = 100;
        double per10 = 10 / Math.max(km, 3);
        s -= Math.min(30, (hardAcc * 6 + hardBrake * 7) * per10);
        if (movingMs > 0) s -= Math.min(20, 60.0 * fastMs / movingMs);
        long all = movingMs + idleMs;
        if (all > 0 && idleEngMs > 0) s -= Math.min(12, 40.0 * idleEngMs / all);
        if (flowKm > 1) s += Math.max(-15, Math.min(12, (evKm / flowKm - 0.3) * 40));
        return (int) Math.max(0, Math.min(100, Math.round(s)));
    }

    /** Fuel needed per km at a speed, relative units: rolling + air drag, times how often the engine runs. */
    private static double cost(int kmh) {
        double v = kmh / 3.6;
        double load = 0.009 * MASS * 9.81 + 0.5 * 1.2 * 0.62 * v * v; // newtons
        int b = Math.min(BANDS - 1, kmh / 10);
        double engineShare = bandFlowKm[b] > 5 ? 1 - bandEvKm[b] / bandFlowKm[b] : kmh >= 90 ? 0.95 : kmh >= 70 ? 0.85 : 0.7;
        return load * (0.15 + 0.85 * engineShare);
    }

    /** The highway speed this driver uses most, from the learned record (90+ km/h), or 0. */
    private static int usualHighway() {
        int best = 0; double most = 8; // at least 8 km driven there
        for (int b = 9; b < BANDS; b++) if (bandKm[b] > most) { most = bandKm[b]; best = b * 10 + 5; }
        return best;
    }

    private static JSONObject advice() throws Exception {
        JSONObject o = new JSONObject();
        int usual = usualHighway();
        o.put("bestKmh", 90);
        o.put("usualKmh", usual);
        if (usual > 95) {
            int more = (int) Math.round((cost(usual) / cost(90) - 1) * 100);
            o.put("morePct", more);
            o.put("text", "Cruise at about 90 km/h on highways. At your usual " + usual + " km/h the car uses about " + more + "% more fuel (estimate from air drag and how often the engine runs).");
        } else if (usual > 0) {
            o.put("text", "Your highway speed is already efficient. Above 100 km/h air drag rises fast: 110 km/h costs about "
                    + Math.round((cost(110) / cost(90) - 1) * 100) + "% more fuel than 90.");
        } else {
            o.put("text", "Best cruising speed on highways: about 90 km/h. Each 10 km/h above that costs roughly 10-12% more fuel.");
        }
        // City driving on the battery.
        double cityKm = 0, cityEv = 0;
        for (int b = 1; b < 6; b++) { cityKm += bandFlowKm[b]; cityEv += bandEvKm[b]; }
        if (cityKm > 5) o.put("cityEvPct", (int) Math.round(cityEv / cityKm * 100));
        // How much of each speed range ran on the battery (for the little chart).
        JSONArray bands = new JSONArray();
        for (int b = 0; b < 12; b++) {
            JSONObject x = new JSONObject();
            x.put("kmh", b * 10); x.put("km", round(bandKm[b], 1));
            x.put("evPct", bandFlowKm[b] > 1 ? (int) Math.round(bandEvKm[b] / bandFlowKm[b] * 100) : -1);
            bands.put(x);
        }
        o.put("bands", bands);
        o.put("totalKm", Math.round(prefs.getFloat("totalKm", 0) + km));
        o.put("totalWh", Math.round(prefs.getFloat("totalWh", 0) + regenWh));
        return o;
    }

    private static JSONArray tips() {
        JSONArray t = new JSONArray();
        double per10 = 10 / Math.max(km, 3);
        if (hardAcc > 0 && hardAcc * per10 >= 0.8)
            t.put("Gentler starts: press lightly up to 20-30 km/h and the car can stay electric. " + hardAcc + (hardAcc == 1 ? " hard start" : " hard starts") + " this trip.");
        if (hardBrake > 0 && hardBrake * per10 >= 0.6)
            t.put("Brake earlier and softer: gentle braking charges the battery, hard braking turns that energy into heat. " + hardBrake + (hardBrake == 1 ? " hard stop" : " hard stops") + " this trip.");
        if (movingMs > 0 && fastMs > 60_000)
            t.put(Math.round(fastMs / 60_000.0) + " min above 110 km/h. Holding 90-100 km/h uses about 15-20% less fuel.");
        if (idleEngMs > 120_000)
            t.put("The engine ran " + Math.round(idleEngMs / 60_000.0) + " min while stopped. A/C on high or a low hybrid battery keeps it running.");
        if (flowKm > 2 && evKm / flowKm < 0.2 && sumKmhMs > 0 && sumKmhMs / Math.max(1, movingMs) < 60)
            t.put("In town, ease off the pedal once moving: the car switches to the battery more often on light throttle.");
        if (t.length() == 0 && km >= 1) t.put("Smooth, efficient driving. Keep it up!");
        return t;
    }

    static synchronized JSONObject summary() {
        JSONObject o = new JSONObject();
        try {
            o.put("active", startAt > 0);
            if (startAt > 0) {
                o.put("startAt", startAt);
                o.put("lastAt", lastAt);
                o.put("min", Math.round((movingMs + idleMs) / 60_000.0));
                o.put("km", round(km, 1));
                o.put("avgKmh", movingMs > 0 ? Math.round(sumKmhMs / (double) movingMs) : 0);
                o.put("maxKmh", Math.round(maxKmh));
                o.put("evPct", flowKm > 0.5 ? (int) Math.round(evKm / flowKm * 100) : -1);
                o.put("evKm", round(evKm, 1));
                o.put("regenWh", Math.round(regenWh));
                o.put("regenMin", Math.round(regenMs / 60_000.0));
                o.put("engineMin", Math.round(engineMs / 60_000.0));
                o.put("idleEngMin", Math.round(idleEngMs / 60_000.0));
                o.put("hardAcc", hardAcc);
                o.put("hardBrake", hardBrake);
                o.put("fastMin", Math.round(fastMs / 60_000.0));
                o.put("battStart", battStart);
                o.put("battNow", battNow);
                o.put("flow", flowKm > 0.5);
                int sc = score();
                o.put("score", sc);
                o.put("grade", sc < 0 ? "" : sc >= 85 ? "Excellent" : sc >= 70 ? "Good" : sc >= 55 ? "Fair" : "Needs work");
                o.put("tips", tips());
            }
        } catch (Exception ignored) { }
        return o;
    }

    private static void publish(boolean withAdvice) {
        shownAt = System.currentTimeMillis();
        LiveState.put("trip", summary());
        if (withAdvice || shownAt - adviceAt > 30_000) {
            adviceAt = shownAt;
            try { LiveState.put("eco", advice()); } catch (Exception ignored) { }
        }
    }
    private static long adviceAt;

    private static void publishHistory() {
        try {
            JSONArray h = new JSONArray(prefs.getString("hist", "[]"));
            LiveState.put("tripHist", h);
        } catch (Exception ignored) { }
    }
}

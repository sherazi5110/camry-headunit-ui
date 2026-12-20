package com.camryhu.launcher;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Speed limit of the road the car is on, from OpenStreetMap road data
 * (the "maxspeed" tag), fetched through the free Overpass API in squares of
 * about 2 x 2 km and kept on the head unit so roads already driven work
 * without internet. Publishes LiveState "speedLimit": {kmh, road, at} or null.
 */
final class SpeedLimit {
    private static final String TAG = "CamryHU.Limit";
    private static final double CELL = 0.02; // degrees, ~2.2 km
    private static final String[] SERVERS = {
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter"};
    private static final String ROADS = "motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street"
            + "|motorway_link|trunk_link|primary_link|secondary_link|tertiary_link|service|road";

    private static SpeedLimit instance;

    static synchronized SpeedLimit get(Context c) {
        if (instance == null) instance = new SpeedLimit(c.getApplicationContext());
        return instance;
    }

    /** One road piece: polyline in degrees, its limit (km/h, 0 = unknown) and name. */
    private static final class Way {
        double[] lat, lon;
        int kmh;
        String name;
        boolean oneway;
    }

    private final File dir;
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final Map<String, List<Way>> cells = new HashMap<>();
    private final Set<String> loading = new HashSet<>();
    private final Map<String, Long> failedAt = new HashMap<>();
    private long lastLookup;
    private int lastKmh = -1;
    private String lastRoad;
    private int misses;

    private SpeedLimit(Context c) {
        dir = new File(c.getFilesDir(), "speedlimits");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
    }

    /** Every GPS fix. bearing in degrees or NaN. */
    void onFix(double lat, double lon, double bearing) {
        long now = System.currentTimeMillis();
        if (now - lastLookup < 1000) return;
        lastLookup = now;
        int cy = (int) Math.floor(lat / CELL), cx = (int) Math.floor(lon / CELL);
        // Make sure this square and the ones next to it are loaded.
        List<Way> ways = new ArrayList<>();
        boolean ready = true;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                String key = (cy + dy) + "_" + (cx + dx);
                List<Way> w;
                synchronized (cells) { w = cells.get(key); }
                if (w == null) {
                    w = loadFile(key);
                    if (w != null) synchronized (cells) { cells.put(key, w); }
                }
                if (w == null) {
                    if (dx == 0 && dy == 0) ready = false;
                    fetch(key, cy + dy, cx + dx, dx == 0 && dy == 0);
                } else ways.addAll(w);
            }
        }
        if (!ready && ways.isEmpty()) return;
        Way best = nearest(ways, lat, lon, bearing);
        if (best == null) {
            if (++misses >= 3) publish(-1, null);
            return;
        }
        misses = 0;
        publish(best.kmh > 0 ? best.kmh : -1, best.name);
        // Forget far-away squares so memory stays small.
        synchronized (cells) {
            if (cells.size() > 40) {
                List<String> drop = new ArrayList<>();
                for (String k : cells.keySet()) {
                    String[] p = k.split("_");
                    if (Math.abs(Integer.parseInt(p[0]) - cy) > 2 || Math.abs(Integer.parseInt(p[1]) - cx) > 2) drop.add(k);
                }
                for (String k : drop) cells.remove(k);
            }
        }
    }

    private void publish(int kmh, String road) {
        if (kmh == lastKmh && (road == null ? lastRoad == null : road.equals(lastRoad))) return;
        lastKmh = kmh;
        lastRoad = road;
        if (kmh <= 0 && road == null) { LiveState.put("speedLimit", null); return; }
        JSONObject o = new JSONObject();
        try {
            o.put("kmh", kmh > 0 ? kmh : JSONObject.NULL);
            o.put("road", road == null ? JSONObject.NULL : road);
            o.put("at", System.currentTimeMillis());
        } catch (Exception ignored) { }
        LiveState.put("speedLimit", o);
    }

    /** Closest road within ~35 m, preferring ones that run the way the car is heading. */
    private static Way nearest(List<Way> ways, double lat, double lon, double bearing) {
        double kx = Math.cos(Math.toRadians(lat)) * 111320, ky = 110540;
        Way best = null;
        double bestScore = Double.MAX_VALUE;
        for (Way w : ways) {
            for (int i = 0; i + 1 < w.lat.length; i++) {
                double ax = (w.lon[i] - lon) * kx, ay = (w.lat[i] - lat) * ky;
                double bx = (w.lon[i + 1] - lon) * kx, by = (w.lat[i + 1] - lat) * ky;
                double dx = bx - ax, dy = by - ay, len2 = dx * dx + dy * dy;
                double t = len2 == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len2));
                double px = ax + t * dx, py = ay + t * dy;
                double d = Math.sqrt(px * px + py * py);
                if (d > 35) continue;
                double score = d;
                if (!Double.isNaN(bearing) && len2 > 1) {
                    double segBearing = (Math.toDegrees(Math.atan2(dx, dy)) + 360) % 360;
                    double diff = Math.abs(((bearing - segBearing) % 360 + 540) % 360 - 180);
                    if (!w.oneway) diff = Math.min(diff, 180 - diff);
                    score += diff / 6; // 30 degrees off counts like 5 m further away
                }
                if (score < bestScore) { bestScore = score; best = w; }
            }
        }
        return best;
    }

    // ---- data -----------------------------------------------------------

    private void fetch(final String key, final int cy, final int cx, final boolean urgent) {
        synchronized (loading) {
            if (loading.contains(key)) return;
            Long f = failedAt.get(key);
            if (f != null && System.currentTimeMillis() - f < (urgent ? 30000 : 120000)) return;
            loading.add(key);
        }
        net.execute(new Runnable() {
            @Override public void run() {
                try {
                    String q = String.format(Locale.US,
                            "[out:json][timeout:25];way[\"highway\"~\"^(%s)$\"](%.5f,%.5f,%.5f,%.5f);out tags geom;",
                            ROADS, cy * CELL, cx * CELL, (cy + 1) * CELL, (cx + 1) * CELL);
                    String body = null;
                    for (String server : SERVERS) {
                        body = post(server, "data=" + URLEncoder.encode(q, "UTF-8"));
                        if (body != null) break;
                    }
                    if (body == null) throw new Exception("no server answered");
                    String small = shrink(body);
                    List<Way> ways = parse(small);
                    try (OutputStream out = new FileOutputStream(new File(dir, key + ".json"))) {
                        out.write(small.getBytes(StandardCharsets.UTF_8));
                    }
                    synchronized (cells) { cells.put(key, ways); }
                    LiveState.put("speedLimitStatus", null);
                } catch (Exception e) {
                    Log.w(TAG, "fetch " + key + ": " + e);
                    synchronized (loading) { failedAt.put(key, System.currentTimeMillis()); }
                    if (urgent) LiveState.put("speedLimitStatus", "Road data needs internet for new areas");
                } finally {
                    synchronized (loading) { loading.remove(key); }
                }
            }
        });
    }

    private static String post(String server, String form) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(server).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(30000);
            c.setDoOutput(true);
            c.setRequestProperty("User-Agent", "CamryHU-headunit/1.0");
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            try (OutputStream o = c.getOutputStream()) { o.write(form.getBytes(StandardCharsets.UTF_8)); }
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) { return read(in); }
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String read(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return b.toString("UTF-8");
    }

    /** Keep only what we use: [[kmh, name, oneway, [lat, lon, lat, lon...]], ...]. */
    private static String shrink(String overpass) throws Exception {
        JSONArray els = new JSONObject(overpass).optJSONArray("elements");
        JSONArray out = new JSONArray();
        if (els == null) return out.toString();
        for (int i = 0; i < els.length(); i++) {
            JSONObject e = els.getJSONObject(i);
            JSONObject t = e.optJSONObject("tags");
            JSONArray g = e.optJSONArray("geometry");
            if (t == null || g == null || g.length() < 2) continue;
            JSONArray pts = new JSONArray();
            for (int j = 0; j < g.length(); j++) {
                JSONObject p = g.getJSONObject(j);
                pts.put(Math.round(p.optDouble("lat") * 1e6) / 1e6);
                pts.put(Math.round(p.optDouble("lon") * 1e6) / 1e6);
            }
            JSONArray w = new JSONArray();
            w.put(limitOf(t));
            String name = t.optString("name", t.optString("ref", ""));
            w.put(name);
            w.put("yes".equals(t.optString("oneway")) || "motorway".equals(t.optString("highway")) ? 1 : 0);
            w.put(pts);
            out.put(w);
        }
        return out.toString();
    }

    /** km/h from the maxspeed tag; 0 when the road has none we can trust. */
    static int limitOf(JSONObject t) {
        String m = t.optString("maxspeed", "").trim().toLowerCase(Locale.US);
        if (m.isEmpty()) return 0;
        if (m.equals("au:urban")) return 50;
        if (m.equals("au:rural")) return 100;
        if (m.equals("none") || m.equals("signals") || m.equals("variable")) return 0;
        try {
            if (m.endsWith("mph")) return (int) Math.round(Integer.parseInt(m.replace("mph", "").trim()) * 1.609);
            String num = m.split("[ ;]")[0];
            int v = Integer.parseInt(num);
            return v >= 5 && v <= 150 ? v : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private static List<Way> parse(String small) throws Exception {
        JSONArray arr = new JSONArray(small);
        List<Way> out = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            JSONArray w = arr.getJSONArray(i);
            JSONArray pts = w.getJSONArray(3);
            Way x = new Way();
            x.kmh = w.optInt(0);
            x.name = w.optString(1, "");
            if (x.name.isEmpty()) x.name = null;
            x.oneway = w.optInt(2) == 1;
            int n = pts.length() / 2;
            x.lat = new double[n];
            x.lon = new double[n];
            for (int j = 0; j < n; j++) { x.lat[j] = pts.getDouble(j * 2); x.lon[j] = pts.getDouble(j * 2 + 1); }
            out.add(x);
        }
        return out;
    }

    private List<Way> loadFile(String key) {
        File f = new File(dir, key + ".json");
        if (!f.exists()) return null;
        // Road data changes slowly; refresh squares older than 60 days when online.
        boolean old = System.currentTimeMillis() - f.lastModified() > 60L * 24 * 3600 * 1000;
        try (InputStream in = new FileInputStream(f)) {
            List<Way> w = parse(read(in));
            if (old) {
                String[] p = key.split("_");
                fetch(key, Integer.parseInt(p[0]), Integer.parseInt(p[1]), false);
            }
            return w;
        } catch (Exception e) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            return null;
        }
    }
}

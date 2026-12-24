package com.camryhu.launcher;

import android.content.Context;
import android.location.Location;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.HandlerThread;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Weather for the home screen. Whenever the head unit gets internet (Wi-Fi or a phone hotspot),
 * and every 30 minutes while it has it, downloads 16 days of hourly forecast from Open-Meteo
 * (free, no key) and keeps it in a file. Offline, the page reads the saved forecast for the
 * current hour, so the card keeps working for days without internet.
 * Published to the page as LiveState "weather": {at, pos:{lat,lon}, place, d:<Open-Meteo JSON>}.
 */
final class Weather {
    private static final long REFRESH_MS = 30 * 60 * 1000L;
    private static Context app;
    private static Handler worker;
    private static long lastOk;
    private static boolean started;

    private Weather() {}

    static synchronized void init(Context ctx) {
        if (started) return;
        started = true;
        app = ctx.getApplicationContext();
        HandlerThread t = new HandlerThread("weather");
        t.start();
        worker = new Handler(t.getLooper());
        worker.post(new Runnable() { @Override public void run() { loadSaved(); } });
        // Network came up: download now.
        try {
            ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            cm.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network n) { soon(3000, false); }
                @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) {
                    if (c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) soon(1000, false);
                }
            });
        } catch (Exception ignored) { }
        tick();
    }

    /** Page asked (opened the card, or tapped refresh). */
    static void refresh() { soon(0, true); }

    /** The car was just started (head unit woke up): fetch a new forecast if the saved one is old.
     *  Timers don't run while the head unit sleeps, so this is how a morning drive gets fresh weather. */
    static void woke() { soon(2000, false); }

    private static boolean waitingForGps;
    private static final Runnable RETRY = new Runnable() { @Override public void run() {
        if (System.currentTimeMillis() - lastOk < REFRESH_MS - 60000) return;
        download();
    } };
    /** One retry at a time, however many things ask. */
    private static void retry(long ms) { if (worker == null) return; worker.removeCallbacks(RETRY); worker.postDelayed(RETRY, ms); }

    /** First GPS position after waiting for one: get the forecast for it now. */
    static void gotFix() { if (waitingForGps) { waitingForGps = false; soon(500, true); } }

    private static void tick() {
        soon(0, false);
        worker.postDelayed(new Runnable() { @Override public void run() { tick(); } }, REFRESH_MS);
    }

    private static void soon(long delay, final boolean force) {
        if (worker == null) return;
        worker.postDelayed(new Runnable() { @Override public void run() {
            if (!force && System.currentTimeMillis() - lastOk < REFRESH_MS - 60000) return;
            download();
        } }, delay);
    }

    private static File file() { return new File(app.getFilesDir(), "weather.json"); }

    private static void loadSaved() {
        try {
            File f = file();
            if (!f.exists()) return;
            byte[] b = new byte[(int) f.length()];
            try (InputStream in = new java.io.FileInputStream(f)) {
                int off = 0, n;
                while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
            }
            JSONObject w = new JSONObject(new String(b, StandardCharsets.UTF_8));
            lastOk = w.optLong("at");
            LiveState.put("weather", w);
        } catch (Exception ignored) { }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private static double[] position() {
        try {
            LocationManager lm = (LocationManager) app.getSystemService(Context.LOCATION_SERVICE);
            Location best = null;
            for (String p : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(p);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
            if (best != null) return new double[]{best.getLatitude(), best.getLongitude(), 0};
        } catch (Exception ignored) { }
        try {
            JSONObject saved = new JSONObject(new String(java.nio.file.Files.readAllBytes(file().toPath()), StandardCharsets.UTF_8));
            JSONObject p = saved.getJSONObject("pos");
            if (!p.optBoolean("guess")) return new double[]{p.getDouble("lat"), p.getDouble("lon"), 0};
        } catch (Exception ignored) { }
        return null; // no GPS fix yet and no saved place: wait for the GPS
    }

    private static void download() {
        double[] pos = position();
        if (pos == null) {
            try { LiveState.put("weatherError", new JSONObject().put("at", System.currentTimeMillis()).put("why", "nogps")); } catch (Exception ignored) { }
            waitingForGps = true;
            retry(120000); // look again in 2 minutes (or at the first GPS fix)
            return;
        }
        String lat = String.format(Locale.ROOT, "%.3f", pos[0]), lon = String.format(Locale.ROOT, "%.3f", pos[1]);
        try {
            String url = "https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon
                    + "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,is_day"
                    + "&hourly=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,precipitation_probability,is_day"
                    + "&daily=weather_code,temperature_2m_max,temperature_2m_min,uv_index_max,precipitation_probability_max"
                    + "&timezone=auto&forecast_days=16";
            JSONObject d;
            try { d = new JSONObject(get(url)); }
            catch (java.io.FileNotFoundException e) {
                // Android reports some server answers (like 404) this way: try the plain address once.
                d = new JSONObject(get(url.replace("https://", "http://")));
            }
            catch (javax.net.ssl.SSLException | java.security.cert.CertificateException e) {
                // Secure connection failed (often a wrong clock on the head unit): the forecast isn't private, try plain http.
                d = new JSONObject(get(url.replace("https://", "http://")));
            }
            if (!d.has("hourly")) return;
            String place = "";
            try {
                JSONObject g = new JSONObject(get("https://nominatim.openstreetmap.org/reverse?format=json&zoom=10&lat=" + lat + "&lon=" + lon));
                JSONObject a = g.optJSONObject("address");
                if (a != null) for (String k : new String[]{"suburb", "town", "city", "village", "county", "state"}) {
                    if (a.optString(k, "").length() > 0) { place = a.optString(k); break; }
                }
            } catch (Exception ignored) { }
            JSONObject w = new JSONObject();
            w.put("at", System.currentTimeMillis());
            w.put("pos", new JSONObject().put("lat", pos[0]).put("lon", pos[1]).put("guess", pos[2] == 1));
            w.put("place", place);
            w.put("d", d);
            // Saving is only for offline days: if it fails (storage full or locked), still show the forecast.
            try {
                File tmp = new File(app.getFilesDir(), "weather.json.tmp");
                try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(w.toString().getBytes(StandardCharsets.UTF_8)); }
                //noinspection ResultOfMethodCallIgnored
                tmp.renameTo(file());
                LiveState.put("weatherSaveError", null);
            } catch (Exception se) { LiveState.put("weatherSaveError", String.valueOf(se.getMessage())); }
            lastOk = System.currentTimeMillis();
            LiveState.put("weather", w);
            LiveState.put("weatherError", null);
        } catch (Exception e) {
            try { LiveState.put("weatherError", new JSONObject().put("at", System.currentTimeMillis()).put("why", why(e))); }
            catch (Exception ignored) { LiveState.put("weatherError", System.currentTimeMillis()); }
            retry(90000); // no internet yet, or it dropped: try again shortly
            return;
        }
    }

    /** A short reason the driver can act on. */
    private static String why(Exception e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        String m = (e.getClass().getSimpleName() + " " + t.getClass().getSimpleName() + " " + String.valueOf(t.getMessage())).toLowerCase(Locale.ROOT);
        if (m.contains("unknownhost") || m.contains("unable to resolve")) return "dns";
        if (m.contains("ssl") || m.contains("certificate") || m.contains("trust anchor") || m.contains("not yet valid") || m.contains("expired")) return "clock";
        if (m.contains("timeout") || m.contains("timed out")) return "slow";
        if (m.contains("connect") || m.contains("unreachable") || m.contains("network")) return "offline";
        if (m.contains("http ")) return "server";
        String msg = String.valueOf(t.getMessage());
        return "other: " + t.getClass().getSimpleName() + (msg.equals("null") ? "" : " " + (msg.length() > 90 ? msg.substring(0, 90) : msg));
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(10000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "CamryHU-launcher/1.0 (Android head unit)");
            if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            c.disconnect();
        }
    }
}

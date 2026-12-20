package com.camryhu.launcher;

import android.content.Context;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Map tiles for the Home map, fetched by the app (not the web page) and kept
 * on the head unit, so places you have driven through show without internet.
 * Path: /tile/<carto|osm>/<style>/<z>/<x>/<y>.png
 */
final class TileCache {
    private static final Pattern P = Pattern.compile("^/tile/(carto|osm)/(dark_all|voyager|std)/(\\d{1,2})/(\\d{1,7})/(\\d{1,7})\\.png$");
    private static final long MAX_BYTES = 300L * 1024 * 1024;
    private static final String[] SUB = {"a", "b", "c", "d"};
    private static long lastPrune;

    private TileCache() {}

    static WebResourceResponse serve(Context c, String path) {
        Matcher m = P.matcher(path);
        if (!m.matches()) return notFound();
        String src = m.group(1), style = m.group(2);
        int z = Integer.parseInt(m.group(3));
        long x = Long.parseLong(m.group(4)), y = Long.parseLong(m.group(5));
        File dir = c.getExternalCacheDir() != null ? c.getExternalCacheDir() : c.getCacheDir();
        cleanOldCarto(dir);
        File f = new File(dir, "tiles/" + src + "/" + style + "/" + z + "/" + x + "/" + y + ".png");
        if (f.isFile() && f.length() > 0) return png(f);

        String url = "carto".equals(src)
                ? "https://" + SUB[(int) ((x + y) % 4)] + ".basemaps.cartocdn.com/" + style + "/" + z + "/" + x + "/" + y + "@2x.png"
                : "https://tile.openstreetmap.org/" + z + "/" + x + "/" + y + ".png";
        HttpURLConnection con = null;
        try {
            con = (HttpURLConnection) new URL(url).openConnection();
            con.setConnectTimeout(8000);
            con.setReadTimeout(12000);
            con.setRequestProperty("User-Agent", "CamryHU-launcher/1.0 (Android head unit)");
            int code = con.getResponseCode();
            if (code != 200) {
                LiveState.put("mapError", "Map server answered " + code);
                return notFound();
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = con.getInputStream()) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            byte[] bytes = out.toByteArray();
            f.getParentFile().mkdirs();
            try (FileOutputStream fo = new FileOutputStream(f)) { fo.write(bytes); } catch (Exception ignored) { }
            LiveState.put("mapError", null);
            pruneSometimes(new File(dir, "tiles"));
            return new WebResourceResponse("image/png", null, new ByteArrayInputStream(bytes));
        } catch (java.net.UnknownHostException e) {
            LiveState.put("mapError", "No internet connection (can't find the map server)");
        } catch (javax.net.ssl.SSLException e) {
            LiveState.put("mapError", "Secure connection failed: check the head unit's date and time");
        } catch (java.net.SocketTimeoutException e) {
            LiveState.put("mapError", "Map server too slow or no internet");
        } catch (Exception e) {
            LiveState.put("mapError", "Map download failed: " + e.getClass().getSimpleName());
        } finally {
            if (con != null) con.disconnect();
        }
        return notFound();
    }

    private static boolean cartoCleaned;

    /** CARTO tiles saved before it started asking for an API key are "API KEY REQUIRED" pictures: delete them. */
    private static void cleanOldCarto(File dir) {
        if (cartoCleaned) return;
        cartoCleaned = true;
        final File old = new File(dir, "tiles/carto");
        if (!old.exists()) return;
        new Thread(new Runnable() { @Override public void run() { delete(old); } }, "tile-clean").start();
    }

    private static void delete(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) delete(k);
        f.delete();
    }

    private static WebResourceResponse png(File f) {
        try {
            return new WebResourceResponse("image/png", null, new FileInputStream(f));
        } catch (Exception e) {
            return notFound();
        }
    }

    private static WebResourceResponse notFound() {
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, null);
    }

    /** Keeps the tile store under MAX_BYTES by removing the oldest files. */
    private static synchronized void pruneSometimes(File root) {
        long now = System.currentTimeMillis();
        if (now - lastPrune < 10 * 60 * 1000) return;
        lastPrune = now;
        java.util.List<File> files = new java.util.ArrayList<>();
        collect(root, files);
        long total = 0;
        for (File f : files) total += f.length();
        if (total <= MAX_BYTES) return;
        java.util.Collections.sort(files, new java.util.Comparator<File>() {
            @Override public int compare(File a, File b) { return Long.compare(a.lastModified(), b.lastModified()); }
        });
        for (File f : files) {
            if (total <= MAX_BYTES * 8 / 10) break;
            total -= f.length();
            f.delete();
        }
    }

    private static void collect(File d, java.util.List<File> out) {
        File[] l = d.listFiles();
        if (l == null) return;
        for (File f : l) { if (f.isDirectory()) collect(f, out); else out.add(f); }
    }
}

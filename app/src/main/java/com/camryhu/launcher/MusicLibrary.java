package com.camryhu.launcher;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Songs on the head unit's storage and USB drives, from Android's media index. */
final class MusicLibrary {
    static final class Song {
        long id, albumId, duration;
        String title, artist, album, folder, path;
    }

    private static List<Song> cache;
    private static final Map<Long, Song> BY_ID = new HashMap<>();

    private MusicLibrary() {}

    static boolean hasPermission(Context c) {
        return c.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    static synchronized List<Song> load(Context c, boolean refresh) {
        if (cache != null && !refresh) return cache;
        List<Song> out = new ArrayList<>();
        BY_ID.clear();
        java.util.Set<String> hidden = hiddenSet(c);
        hiddenN = 0;
        if (!hasPermission(c)) return cache = out;
        ContentResolver cr = c.getContentResolver();
        String[] cols = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATA};
        // "External" covers the head unit's user storage, SD cards and USB drives;
        // Android's "internal" index only holds system sounds.
        Uri[] uris = {MediaStore.Audio.Media.EXTERNAL_CONTENT_URI};
        for (Uri uri : uris) {
            boolean internal = uri.equals(MediaStore.Audio.Media.INTERNAL_CONTENT_URI);
            try (Cursor cur = cr.query(uri, cols,
                    MediaStore.Audio.Media.IS_MUSIC + "!=0 OR " + MediaStore.Audio.Media.DURATION + ">60000",
                    null, MediaStore.Audio.Media.TITLE + " COLLATE NOCASE")) {
                if (cur == null) continue;
                while (cur.moveToNext()) {
                    String path = cur.getString(6);
                    // Skip system sounds (ringtones, alarms) on internal storage.
                    if (internal && (path == null || path.startsWith("/system"))) continue;
                    if (junk(cur.getString(1), cur.getString(2), path)) continue;
                    if (path != null && hidden.contains(path)) { hiddenN++; continue; }
                    if (path != null && broken(path)) continue;
                    // The media scanner couldn't read it (no length): it won't play, and the car's own player hides it too.
                    if (cur.getLong(5) < 5000) continue;
                    Song s = new Song();
                    s.id = cur.getLong(0);
                    s.title = cur.getString(1);
                    s.artist = cur.getString(2);
                    if (s.artist == null || "<unknown>".equals(s.artist)) s.artist = "Unknown artist";
                    s.album = cur.getString(3);
                    if (s.album == null) s.album = "Unknown album";
                    s.albumId = cur.getLong(4);
                    s.duration = cur.getLong(5);
                    s.path = path;
                    if (path != null && path.lastIndexOf('/') > 0) {
                        String dir = path.substring(0, path.lastIndexOf('/'));
                        s.folder = dir;
                    } else {
                        s.folder = "";
                    }
                    if (s.title == null || s.title.isEmpty()) s.title = path == null ? "Unknown" : path.substring(path.lastIndexOf('/') + 1);
                    if (BY_ID.containsKey(s.id)) continue;
                    BY_ID.put(s.id, s);
                    out.add(s);
                }
            } catch (Exception ignored) { }
        }
        return cache = out;
    }

    /* ---------- songs you hid, and files that would not play ---------- */
    private static int hiddenN;
    private static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences("music", Context.MODE_PRIVATE); }
    private static java.util.Set<String> hiddenSet(Context c) { return new java.util.HashSet<>(prefs(c).getStringSet("hidden", new java.util.HashSet<String>())); }

    /** Hides a song from the list until "Show hidden songs". */
    static synchronized void hide(Context c, long id) {
        Song s = get(c, id); if (s == null || s.path == null) return;
        java.util.Set<String> h = hiddenSet(c); h.add(s.path);
        prefs(c).edit().putStringSet("hidden", h).apply();
        if (cache != null) cache.remove(s);
        BY_ID.remove(id); hiddenN++;
    }

    private static final Map<String, Integer> STRIKES = new HashMap<>();

    /** A file failed to play. It is hidden for good only if the file is really there (not a USB stick
     *  that was pulled out, or storage not ready yet at start-up) and it has failed twice. */
    static void markBad(Context c, String path) {
        if (path == null) return;
        java.io.File f = new java.io.File(path);
        if (!f.isFile() || !f.canRead()) return;
        synchronized (STRIKES) {
            Integer n = STRIKES.get(path);
            STRIKES.put(path, n == null ? 1 : n + 1);
            if (n == null) return;
        }
        java.util.Set<String> h = hiddenSet(c); if (!h.add(path)) return;
        prefs(c).edit().putStringSet("hidden", h).apply();
        synchronized (MusicLibrary.class) { cache = null; }
    }

    static synchronized void unhideAll(Context c) { prefs(c).edit().remove("hidden").apply(); cache = null; synchronized (STRIKES) { STRIKES.clear(); } }

    /** Android's media index changed (USB stick in or out, new files): read it again next time. */
    static synchronized void forget() { cache = null; }
    static synchronized boolean isHidden(Context c, String path) { return path != null && hiddenSet(c).contains(path); }

    /** Missing or tiny files (a few seconds of nothing) can't be real songs. */
    private static boolean broken(String path) {
        try { java.io.File f = new java.io.File(path); return f.exists() && f.length() < 48 * 1024; } catch (Exception e) { return false; }
    }

    static synchronized Song get(Context c, long id) {
        if (cache == null) load(c, false);
        return BY_ID.get(id);
    }

    static Uri uriOf(Song s) {
        return Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, String.valueOf(s.id));
    }

    /** Album cover from the media index, or null. */
    static android.graphics.Bitmap art(Context c, long albumId, int size) {
        Uri u = android.content.ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId);
        try (java.io.InputStream in = c.getContentResolver().openInputStream(u)) {
            if (in == null) return null;
            android.graphics.Bitmap b = android.graphics.BitmapFactory.decodeStream(in);
            if (b == null) return null;
            float k = Math.min(1f, size / (float) Math.max(b.getWidth(), b.getHeight()));
            return k < 1f ? android.graphics.Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * k), Math.round(b.getHeight() * k), true) : b;
        } catch (Exception e) {
            return null;
        }
    }

    /** Compact JSON for the Music page: [id, title, artist, album, albumId, durationMs, folder]. */
    static String toJson(Context c, boolean refresh) {
        JSONObject o = new JSONObject();
        try {
            o.put("permission", hasPermission(c));
            JSONArray rows = new JSONArray();
            for (Song s : load(c, refresh)) {
                JSONArray r = new JSONArray();
                r.put(s.id).put(s.title).put(s.artist).put(s.album).put(s.albumId).put(s.duration).put(s.folder);
                rows.put(r);
            }
            o.put("songs", rows);
            o.put("hidden", hiddenN);
        } catch (Exception ignored) { }
        return o.toString();
    }

    /** The maker's own audio the user can't delete (Chinese demo tracks and prompts, system folders):
     *  kept out of the music list. */
    static boolean junk(String title, String artist, String path) {
        if (path != null) {
            String p = path.toLowerCase(java.util.Locale.ROOT);
            if (p.startsWith("/system/") || p.startsWith("/vendor/") || p.startsWith("/oem/") || p.startsWith("/product/")
                    || p.contains("/ringtones/") || p.contains("/notifications/") || p.contains("/alarms/") || p.contains("/android/data/")) return true;
        }
        return cjk(title) || cjk(artist) || cjk(path) || garbled(title) || garbled(artist);
    }

    /** Chinese names saved in an old Chinese encoding show up as runs like "ÃÀÅ®Ö®¸è": several accented
     *  Latin letters and symbols in a row, which real titles ("Beyoncé") never have. */
    private static boolean garbled(String s) {
        if (s == null) return false;
        int hi = 0, run = 0, best = 0, letters = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= 0x80 && ch <= 0xFF) { hi++; run++; best = Math.max(best, run); } else run = 0;
            if (Character.isLetter(ch)) letters++;
            if (ch == 0xFFFD) return true;
        }
        return best >= 3 || (hi >= 3 && hi * 3 >= Math.max(1, letters));
    }

    private static boolean cjk(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if ((ch >= 0x3040 && ch <= 0x30FF) || (ch >= 0x3400 && ch <= 0x4DBF) || (ch >= 0x4E00 && ch <= 0x9FFF) || (ch >= 0xFF00 && ch <= 0xFFEF)) return true;
        }
        return false;
    }
}

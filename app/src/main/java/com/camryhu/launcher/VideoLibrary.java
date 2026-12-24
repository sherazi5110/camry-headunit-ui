package com.camryhu.launcher;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

/** Video files on the head unit's storage and USB drives, from Android's media index. */
final class VideoLibrary {
    private VideoLibrary() {}

    private static String cache;

    static synchronized void forget() { cache = null; }

    /** {permission, videos:[[id, title, durationMs, width, height, folder, sizeMb], ...]} */
    static synchronized String toJson(Context c, boolean refresh) {
        if (cache != null && !refresh) return cache;
        JSONObject o = new JSONObject();
        JSONArray rows = new JSONArray();
        try {
            o.put("permission", MusicLibrary.hasPermission(c));
            if (MusicLibrary.hasPermission(c)) {
                ContentResolver cr = c.getContentResolver();
                String[] cols = {MediaStore.Video.Media._ID, MediaStore.Video.Media.TITLE, MediaStore.Video.Media.DURATION,
                        MediaStore.Video.Media.WIDTH, MediaStore.Video.Media.HEIGHT, MediaStore.Video.Media.DATA, MediaStore.Video.Media.SIZE};
                try (Cursor cur = cr.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cols, null, null,
                        MediaStore.Video.Media.TITLE + " COLLATE NOCASE")) {
                    while (cur != null && cur.moveToNext()) {
                        String path = cur.getString(5);
                        if (MusicLibrary.junk(cur.getString(1), null, path)) continue;
                        if (cur.getLong(2) < 3000) continue; // unreadable or a clip of nothing
                        String folder = path != null && path.lastIndexOf('/') > 0 ? path.substring(0, path.lastIndexOf('/')) : "";
                        String title = cur.getString(1);
                        if (title == null || title.isEmpty()) title = path == null ? "Video" : path.substring(path.lastIndexOf('/') + 1);
                        JSONArray r = new JSONArray();
                        r.put(cur.getLong(0)).put(title).put(cur.getLong(2)).put(cur.getInt(3)).put(cur.getInt(4))
                                .put(folder).put(Math.round(cur.getLong(6) / 1048576.0));
                        rows.put(r);
                    }
                }
            }
            o.put("videos", rows);
        } catch (Exception ignored) { }
        return cache = o.toString();
    }

    static Uri uriOf(long id) {
        return Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, String.valueOf(id));
    }

    /** A still from the video for the list, or null. */
    @SuppressWarnings("deprecation")
    static android.graphics.Bitmap thumb(Context c, long id) {
        try {
            android.graphics.Bitmap b = MediaStore.Video.Thumbnails.getThumbnail(c.getContentResolver(), id,
                    MediaStore.Video.Thumbnails.MINI_KIND, null);
            if (b == null) return null;
            float k = Math.min(1f, 320f / b.getWidth());
            return k < 1f ? android.graphics.Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * k), Math.round(b.getHeight() * k), true) : b;
        } catch (Throwable e) {
            return null;
        }
    }
}

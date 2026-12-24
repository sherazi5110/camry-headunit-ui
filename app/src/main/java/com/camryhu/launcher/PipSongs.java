package com.camryhu.launcher;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Pip's own little music player: picks a random song from the music on the head unit (USB stick,
 * SD card or internal storage), plays it, and Pip dances along. State goes to LiveState "pipSong".
 */
final class PipSongs {
    static final class Song { String title, artist, path; Uri uri; File file; long ms; }

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final Random RND = new Random();
    private static MediaPlayer mp;
    private static Song now;
    private static List<Song> cache;
    private static long cacheAt;
    /** A song was hidden on the Music page: read the list again so Pip never plays it. */
    static void forget() { cache = null; }
    private static AudioFocusRequest focus;
    private static final List<String> recent = new ArrayList<>();

    private PipSongs() {}

    /** All songs: the media library first; if it's empty, a quick look through the usual folders. */
    static List<Song> all(Context c) {
        if (cache != null && System.currentTimeMillis() - cacheAt < 120000) return cache;
        List<Song> out = new ArrayList<>();
        try (Cursor q = c.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATA},
                MediaStore.Audio.Media.IS_MUSIC + "!=0 AND " + MediaStore.Audio.Media.DURATION + ">30000", null, null)) {
            while (q != null && q.moveToNext()) {
                if (MusicLibrary.junk(q.getString(1), q.getString(2), q.getString(4))) continue;
                if (MusicLibrary.isHidden(c, q.getString(4))) continue;
                Song s = new Song(); s.path = q.getString(4);
                s.uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, q.getLong(0));
                s.title = q.getString(1); s.artist = q.getString(2); s.ms = q.getLong(3);
                if (s.artist != null && s.artist.contains("<unknown>")) s.artist = null;
                out.add(s);
            }
        } catch (Throwable ignored) { }
        if (out.isEmpty()) {
            for (String root : new String[]{"/sdcard/Music", "/sdcard/Download", "/storage", "/mnt/media_rw", "/mnt/usb_storage", "/udisk"}) scan(c, new File(root), out, 0);
        }
        cache = out; cacheAt = System.currentTimeMillis();
        return out;
    }

    private static void scan(Context c, File d, List<Song> out, int depth) {
        if (depth > 5 || out.size() > 3000 || d == null) return;
        File[] fs = d.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) { if (!f.getName().startsWith(".") && !f.getName().equals("Android")) scan(c, f, out, depth + 1); continue; }
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (MusicLibrary.junk(f.getName(), null, f.getPath()) || MusicLibrary.isHidden(c, f.getPath())) continue;
            if ((n.endsWith(".mp3") || n.endsWith(".m4a") || n.endsWith(".flac") || n.endsWith(".ogg") || n.endsWith(".wav") || n.endsWith(".aac")) && f.length() > 300_000) {
                Song s = new Song(); s.file = f; s.title = f.getName().replaceAll("\\.[^.]+$", "").replace('_', ' '); out.add(s);
            }
        }
    }

    static int count(Context c) { return all(c).size(); }

    /** Plays a random song (not one of the last few). Returns false when there is no music. */
    static boolean random(final Context ctx) {
        final Context c = ctx.getApplicationContext();
        List<Song> list = all(c);
        if (list.isEmpty()) { report(null, "none"); return false; }
        List<Song> pick = new ArrayList<>();
        for (Song s : list) if (!recent.contains(key(s))) pick.add(s);
        if (pick.isEmpty()) { recent.clear(); pick = list; }
        Song s = pick.get(RND.nextInt(pick.size()));
        recent.add(key(s)); while (recent.size() > Math.min(20, list.size() / 2)) recent.remove(0);
        play(c, s);
        return true;
    }

    private static String key(Song s) { return s.uri != null ? s.uri.toString() : s.file.getPath(); }

    private static void play(final Context c, final Song s) {
        stopPlayer();
        try {
            MediaPlayer m = new MediaPlayer();
            m.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            if (s.uri != null) m.setDataSource(c, s.uri); else m.setDataSource(s.file.getPath());
            m.setOnPreparedListener(p -> {
                if (s.ms <= 0) s.ms = p.getDuration();
                AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
                try {
                    focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()).build();
                    am.requestAudioFocus(focus);
                } catch (Throwable ignored) { }
                p.start();
                report(s, "playing");
            });
            // One song, then Pip is free to talk again (it used to go on to another song for ever).
            m.setOnCompletionListener(p -> UI.post(() -> stop(c)));
            m.setOnErrorListener((p, w, e) -> { MusicLibrary.markBad(c, s.file != null ? s.file.getPath() : s.path); UI.post(() -> { stop(c); report(s, "error"); }); return true; });
            mp = m; now = s;
            m.prepareAsync();
        } catch (Throwable e) {
            report(s, "error");
        }
    }

    static void pauseToggle() {
        if (mp == null) return;
        try { if (mp.isPlaying()) { mp.pause(); report(now, "paused"); } else { mp.start(); report(now, "playing"); } } catch (Throwable ignored) { }
    }

    static void stop(Context c) {
        stopPlayer();
        try { if (focus != null) ((AudioManager) c.getSystemService(Context.AUDIO_SERVICE)).abandonAudioFocusRequest(focus); } catch (Throwable ignored) { }
        focus = null;
        report(null, "stopped");
    }

    private static void stopPlayer() {
        if (mp != null) { try { mp.stop(); } catch (Throwable ignored) { } try { mp.release(); } catch (Throwable ignored) { } mp = null; }
        now = null;
    }

    private static void report(Song s, String state) {
        try {
            JSONObject o = new JSONObject().put("state", state).put("at", System.currentTimeMillis());
            if (s != null) o.put("title", s.title == null ? "" : s.title).put("artist", s.artist == null ? "" : s.artist).put("ms", s.ms);
            LiveState.put("pipSong", o);
        } catch (Exception ignored) { }
    }
}

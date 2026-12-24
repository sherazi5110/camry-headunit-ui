package com.camryhu.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Plays music files stored on the head unit or a USB drive. It publishes a
 * normal media session, so steering-wheel buttons, the Home music card and
 * other media controls work with it like with any music app.
 */
public class MusicService extends Service {
    private static final String CHANNEL = "music";
    private static MusicService instance;

    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private MediaSession session;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private boolean pausedByFocus;

    private final List<Long> queue = new ArrayList<>();
    private final List<Long> original = new ArrayList<>();
    private int index = -1;
    private boolean shuffle;
    private int repeat; // 0 off, 1 all, 2 one
    private boolean prepared;
    private boolean hasCover;
    /** Songs in a row that wouldn't open; a whole queue of them stops playback instead of looping. */
    private int failed;

    /** Page commands: {"cmd":"play","ids":[..],"index":n} | toggle | next | prev | seek(ms) | shuffle | repeat. */
    static void command(Context c, String json) {
        try {
            JSONObject o = new JSONObject(json);
            Intent i = new Intent(c, MusicService.class).putExtra("json", o.toString());
            c.startForegroundService(i);
        } catch (Exception ignored) { }
    }

    static boolean isActive() {
        return instance != null && instance.index >= 0;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Music", NotificationManager.IMPORTANCE_LOW));
        session = new MediaSession(this, "CamryHU");
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { play(); }
            @Override public void onPause() { pause(); }
            @Override public void onSkipToNext() { next(true); }
            @Override public void onSkipToPrevious() { prev(); }
            @Override public void onSeekTo(long pos) { seek(pos); }
            @Override public void onStop() { pause(); }
        });
        startForeground(1, buildNotification());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(1, buildNotification());
        String json = intent == null ? null : intent.getStringExtra("json");
        if (json != null) handle(json);
        return START_NOT_STICKY;
    }

    private void handle(String json) {
        try {
            JSONObject o = new JSONObject(json);
            switch (o.optString("cmd")) {
                case "play": {
                    JSONArray ids = o.optJSONArray("ids");
                    if (ids == null) { play(); return; }
                    original.clear();
                    for (int i = 0; i < ids.length(); i++) original.add(ids.getLong(i));
                    long first = original.isEmpty() ? -1 : original.get(Math.max(0, Math.min(o.optInt("index"), original.size() - 1)));
                    rebuildQueue(first);
                    failed = 0;
                    LiveState.put("musicError", null);
                    start();
                    break;
                }
                case "toggle": if (player != null && player.isPlaying()) pause(); else play(); break;
                case "pause": pause(); break;
                case "next": next(true); break;
                case "prev": prev(); break;
                case "seek": seek(o.optLong("ms")); break;
                case "shuffle": shuffle = !shuffle; rebuildQueue(index >= 0 ? queue.get(index) : -1); publish(); break;
                case "repeat": repeat = (repeat + 1) % 3; publish(); break;
                default: break;
            }
        } catch (Exception ignored) { }
    }

    private void rebuildQueue(long current) {
        queue.clear();
        queue.addAll(original);
        if (shuffle) {
            Collections.shuffle(queue, new Random());
            if (current >= 0 && queue.remove(current)) queue.add(0, current);
        }
        index = current >= 0 ? queue.indexOf(current) : (queue.isEmpty() ? -1 : 0);
    }

    private void start() {
        if (index < 0 || index >= queue.size()) return;
        MusicLibrary.Song s = MusicLibrary.get(this, queue.get(index));
        if (s == null) { skipFailed(); return; }
        releasePlayer();
        prepared = false;
        player = new MediaPlayer();
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
        final String bad = s.path;
        try {
            player.setDataSource(this, MusicLibrary.uriOf(s));
        } catch (Exception e) {
            MusicLibrary.markBad(this, bad);
            skipFailed();
            return;
        }
        player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override public void onPrepared(MediaPlayer mp) { prepared = true; failed = 0; play(); }
        });
        player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override public void onCompletion(MediaPlayer mp) {
                if (repeat == 2) { seek(0); play(); } else next(false);
            }
        });
        player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override public boolean onError(MediaPlayer mp, int what, int extra) {
                // A file that won't play (the head unit's own Chinese demo files): hide it for good and go on.
                if (!prepared) { MusicLibrary.markBad(MusicService.this, bad); skipFailed(); }
                else next(false);
                return true;
            }
        });
        player.prepareAsync();
        android.graphics.Bitmap cover = MusicLibrary.art(this, s.albumId, 320);
        hasCover = cover != null;
        session.setMetadata(new MediaMetadata.Builder()
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover)
                .putString(MediaMetadata.METADATA_KEY_TITLE, s.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, s.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, s.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, s.duration)
                .putString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, "https://" + MainActivity.HOST + "/art/" + s.albumId)
                .build());
        publish();
    }

    /** This song won't open: go to the next one, unless every song in the queue has failed. */
    private void skipFailed() {
        failed++;
        if (failed >= Math.max(1, queue.size())) {
            failed = 0;
            releasePlayer(); prepared = false;
            LiveState.put("musicError", "None of these songs would play. Is the USB stick plugged in?");
            publish();
            return;
        }
        main.post(new Runnable() { @Override public void run() {
            if (queue.isEmpty()) return;
            index = index + 1 < queue.size() ? index + 1 : 0;
            start();
        } });
    }

    private void play() {
        if (player == null) { if (index >= 0) start(); return; }
        if (!prepared) return;
        if (!requestFocus()) return;
        session.setActive(true);
        player.start();
        pausedByFocus = false;
        publish();
    }

    private void pause() {
        if (player != null && prepared && player.isPlaying()) player.pause();
        publish();
    }

    private void seek(long ms) {
        if (player != null && prepared) player.seekTo((int) Math.max(0, ms));
        publish();
    }

    private void next(boolean user) {
        if (queue.isEmpty()) return;
        if (index + 1 < queue.size()) index++;
        else if (repeat == 1 || user) index = 0;
        else { pause(); return; }
        start();
    }

    private void prev() {
        if (player != null && prepared && player.getCurrentPosition() > 4000) { seek(0); return; }
        if (queue.isEmpty()) return;
        index = index > 0 ? index - 1 : (repeat == 1 ? queue.size() - 1 : 0);
        start();
    }

    private boolean requestFocus() {
        if (focus == null) {
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setOnAudioFocusChangeListener(new AudioManager.OnAudioFocusChangeListener() {
                        @Override
                        public void onAudioFocusChange(int change) {
                            if (change == AudioManager.AUDIOFOCUS_LOSS) { pause(); }
                            else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                                if (player != null && player.isPlaying()) { pausedByFocus = true; pause(); }
                            } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                                if (player != null) player.setVolume(0.3f, 0.3f);
                            } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
                                if (player != null) player.setVolume(1f, 1f);
                                if (pausedByFocus) play();
                            }
                        }
                    }, main).build();
        }
        return audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    /** Session state for media controls, plus our own state for the Music page. */
    private void publish() {
        boolean playing = player != null && prepared && player.isPlaying();
        long pos = player != null && prepared ? player.getCurrentPosition() : 0;
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, pos, playing ? 1f : 0f,
                        SystemClock.elapsedRealtime())
                .build());
        JSONObject o = new JSONObject();
        try {
            MusicLibrary.Song s = index >= 0 && index < queue.size() ? MusicLibrary.get(this, queue.get(index)) : null;
            if (s != null) {
                o.put("id", s.id);
                o.put("title", s.title);
                o.put("artist", s.artist);
                o.put("album", s.album);
                o.put("art", hasCover ? "https://" + MainActivity.HOST + "/art/" + s.albumId : JSONObject.NULL);
                o.put("dur", s.duration);
                o.put("pos", pos);
                o.put("posAt", System.currentTimeMillis());
                o.put("rate", 1);
                o.put("playing", playing);
                o.put("appName", "Camry HU");
                o.put("pkg", getPackageName());
            }
            o.put("shuffle", shuffle);
            o.put("repeat", repeat);
            o.put("queueSize", queue.size());
            o.put("index", index);
        } catch (Exception ignored) { }
        LiveState.put("localMedia", o);
        NowPlaying.fromLocal(o.has("title") ? o : null);
        getSystemService(NotificationManager.class).notify(1, buildNotification());
    }

    private Notification buildNotification() {
        MusicLibrary.Song s = index >= 0 && index < queue.size() ? MusicLibrary.get(this, queue.get(index)) : null;
        Intent open = new Intent(this, MainActivity.class).putExtra("page", "Music");
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(s == null ? "Music" : s.title)
                .setContentText(s == null ? "" : s.artist)
                .setContentIntent(pi)
                .setOngoing(true)
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()))
                .build();
    }

    private void releasePlayer() {
        if (player != null) {
            try { player.release(); } catch (Exception ignored) { }
            player = null;
        }
    }

    @Override
    public void onDestroy() {
        releasePlayer();
        if (focus != null) audio.abandonAudioFocusRequest(focus);
        session.release();
        instance = null;
        NowPlaying.fromLocal(null);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}

package com.camryhu.launcher;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * Notification access gives us two things:
 *  - the music that is playing in any app (title, artist, cover, progress)
 *    and its play/pause/next/previous controls;
 *  - Google Maps' turn-by-turn notification while navigating.
 * Enable once with:
 *   adb shell cmd notification allow_listener com.camryhu.launcher/com.camryhu.launcher.MediaListener
 */
public class MediaListener extends NotificationListenerService {
    private static final String MAPS = "com.google.android.apps.maps";
    private static volatile MediaListener instance;

    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaSessionManager msm;
    private MediaController current;
    private String lastArtKey;
    private String lastArt;

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override
                public void onActiveSessionsChanged(List<MediaController> controllers) {
                    pick(controllers);
                }
            };

    private final MediaController.Callback cb = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) { publish(); refreshPick(); }
        @Override public void onMetadataChanged(MediaMetadata metadata) { publish(); }
        @Override public void onSessionDestroyed() { refreshPick(); }
    };

    static boolean isEnabled(Context c) {
        String flat = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(c.getPackageName() + "/");
    }

    @Override
    public void onListenerConnected() {
        instance = this;
        msm = (MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);
        ComponentName me = new ComponentName(this, MediaListener.class);
        try {
            msm.addOnActiveSessionsChangedListener(sessionsChanged, me, main);
            pick(msm.getActiveSessions(me));
        } catch (SecurityException e) {
            LiveState.put("mediaStatus", "No notification access");
        }
        try {
            for (StatusBarNotification sbn : getActiveNotifications()) onNotificationPosted(sbn);
        } catch (Exception ignored) { }
        LiveState.put("mediaStatus", "ok");
    }

    @Override
    public void onListenerDisconnected() {
        if (msm != null) msm.removeOnActiveSessionsChangedListener(sessionsChanged);
        setController(null);
        instance = null;
    }

    private void refreshPick() {
        if (msm == null) return;
        try {
            pick(msm.getActiveSessions(new ComponentName(this, MediaListener.class)));
        } catch (SecurityException ignored) { }
    }

    /** Prefer a session that is playing; else keep the current one; else the first. */
    private void pick(List<MediaController> list) {
        MediaController best = null;
        if (list != null) {
            // This app's own player reports itself directly (NowPlaying.fromLocal).
            list = new java.util.ArrayList<>(list);
            for (java.util.Iterator<MediaController> it = list.iterator(); it.hasNext(); ) {
                if (getPackageName().equals(it.next().getPackageName())) it.remove();
            }
        }
        if (list != null) {
            for (MediaController c : list) {
                PlaybackState st = c.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) { best = c; break; }
            }
            if (best == null && current != null) {
                for (MediaController c : list) if (c.getSessionToken().equals(current.getSessionToken())) best = c;
            }
            if (best == null && !list.isEmpty()) best = list.get(0);
        }
        if (best == null || current == null || !best.getSessionToken().equals(current.getSessionToken())) setController(best);
        publish();
    }

    private void setController(MediaController c) {
        if (current != null) current.unregisterCallback(cb);
        current = c;
        if (current != null) current.registerCallback(cb, main);
    }

    private void publish() {
        MediaController c = current;
        if (c == null) {
            NowPlaying.fromSession(null);
            return;
        }
        MediaMetadata md = c.getMetadata();
        PlaybackState st = c.getPlaybackState();
        if (md == null && (st == null || st.getState() == PlaybackState.STATE_NONE || st.getState() == PlaybackState.STATE_STOPPED)) {
            NowPlaying.fromSession(null);
            return;
        }
        JSONObject m = new JSONObject();
        try {
            String title = md == null ? null : md.getString(MediaMetadata.METADATA_KEY_TITLE);
            if (title == null && md != null) title = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
            String artist = md == null ? null : md.getString(MediaMetadata.METADATA_KEY_ARTIST);
            if (artist == null && md != null) artist = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
            if (artist == null && md != null) artist = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
            m.put("title", title == null ? JSONObject.NULL : title);
            m.put("artist", artist == null ? JSONObject.NULL : artist);
            m.put("pkg", c.getPackageName());
            m.put("appName", appName(c.getPackageName()));
            long dur = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
            m.put("dur", dur > 0 ? dur : 0);
            boolean playing = st != null && st.getState() == PlaybackState.STATE_PLAYING;
            m.put("playing", playing);
            if (st != null && st.getPosition() >= 0) {
                // Convert the state's timestamp to wall clock for the page.
                long ageMs = SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime();
                m.put("pos", st.getPosition());
                m.put("posAt", System.currentTimeMillis() - Math.max(0, ageMs));
                m.put("rate", st.getPlaybackSpeed() == 0 ? 1 : st.getPlaybackSpeed());
            }
            String artKey = c.getPackageName() + "|" + title + "|" + artist;
            if (!artKey.equals(lastArtKey)) {
                lastArtKey = artKey;
                Bitmap art = md == null ? null : md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (art == null && md != null) art = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
                if (art == null && md != null) art = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                lastArt = art == null ? null : toDataUrl(art, 320, Bitmap.CompressFormat.JPEG);
            }
            m.put("art", lastArt == null ? JSONObject.NULL : lastArt);
        } catch (Exception ignored) { }
        NowPlaying.fromSession(m);
    }

    private String appName(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return String.valueOf(pm.getApplicationLabel(ai));
        } catch (Exception e) {
            return pkg;
        }
    }

    /** Called from the page: toggle, play, pause, next, prev. */
    static boolean command(String action) {
        MediaListener me = instance;
        MediaController c = me == null ? null : me.current;
        if (c == null) return false;
        MediaController.TransportControls t = c.getTransportControls();
        PlaybackState st = c.getPlaybackState();
        boolean playing = st != null && st.getState() == PlaybackState.STATE_PLAYING;
        switch (action) {
            case "toggle": if (playing) t.pause(); else t.play(); break;
            case "play": t.play(); break;
            case "pause": t.pause(); break;
            case "next": t.skipToNext(); break;
            case "prev": t.skipToPrevious(); break;
            default:
                if (!action.startsWith("seek:")) return false;
                try { t.seekTo(Long.parseLong(action.substring(5))); } catch (NumberFormatException e) { return false; }
        }
        return true;
    }

    /* ---------- Google Maps directions ---------- */

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (!MAPS.equals(sbn.getPackageName()) || !sbn.isOngoing()) return;
        Notification n = sbn.getNotification();
        Bundle x = n.extras;
        CharSequence title = x.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence text = x.getCharSequence(Notification.EXTRA_TEXT);
        CharSequence big = x.getCharSequence(Notification.EXTRA_BIG_TEXT);
        CharSequence sub = x.getCharSequence(Notification.EXTRA_SUB_TEXT);
        if (TextUtils.isEmpty(title) && TextUtils.isEmpty(text)) return;
        JSONObject nav = new JSONObject();
        try {
            nav.put("title", title == null ? "" : title.toString());
            nav.put("text", !TextUtils.isEmpty(big) ? big.toString() : text == null ? "" : text.toString());
            nav.put("sub", sub == null ? JSONObject.NULL : sub.toString());
            Bitmap icon = null;
            Icon li = n.getLargeIcon();
            if (li != null) {
                Drawable d = li.loadDrawable(this);
                if (d != null) icon = drawableToBitmap(d);
            }
            nav.put("icon", icon == null ? JSONObject.NULL : toDataUrl(icon, 96, Bitmap.CompressFormat.PNG));
            nav.put("key", sbn.getKey());
        } catch (Exception ignored) { }
        LiveState.put("nav", nav);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (MAPS.equals(sbn.getPackageName()) && sbn.isOngoing()) LiveState.put("nav", null);
    }

    private static Bitmap drawableToBitmap(Drawable d) {
        if (d instanceof BitmapDrawable && ((BitmapDrawable) d).getBitmap() != null) return ((BitmapDrawable) d).getBitmap();
        int w = Math.max(1, d.getIntrinsicWidth()), h = Math.max(1, d.getIntrinsicHeight());
        Bitmap b = Bitmap.createBitmap(Math.min(w, 256), Math.min(h, 256), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        d.setBounds(0, 0, cv.getWidth(), cv.getHeight());
        d.draw(cv);
        return b;
    }

    private static String toDataUrl(Bitmap src, int max, Bitmap.CompressFormat fmt) {
        Bitmap b = src;
        int w = src.getWidth(), h = src.getHeight();
        if (w > max || h > max) {
            float s = Math.min(max / (float) w, max / (float) h);
            b = Bitmap.createScaledBitmap(src, Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s)), true);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(fmt, 85, out);
        String mime = fmt == Bitmap.CompressFormat.PNG ? "image/png" : "image/jpeg";
        return "data:" + mime + ";base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }
}

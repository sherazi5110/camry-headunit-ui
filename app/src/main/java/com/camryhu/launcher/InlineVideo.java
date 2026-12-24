package com.camryhu.launcher;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The Music page's video player: a real ExoPlayer picture (SurfaceView) kept lined up with the
 * player box on the page, like the map widget. The list and the buttons are the page's own; they
 * talk to this through HU.playVideo / HU.videoCmd and read LiveState "video".
 * The player is released whenever the box isn't on screen (another tab or page, another app), and
 * picks up again from the same place, paused. Full screen hands over to VideoActivity and back.
 * While the car moves the picture is covered and the sound keeps playing.
 */
final class InlineVideo {
    /* What is loaded, kept while the player itself is released. */
    private static long[] ids;
    private static String[] titles;
    private static int index;
    private static long pos;
    private static boolean wantPlay;

    /** VideoActivity closing: carry on from where full screen got to. */
    static void fromFull(int i, long p, boolean play) {
        if (ids == null) return;
        index = Math.max(0, Math.min(i, ids.length - 1));
        pos = Math.max(0, p);
        wantPlay = play;
    }

    private final Activity act;
    private final FrameLayout root;
    private final View web;
    private final SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private FrameLayout box;
    private SurfaceView surface;
    private TextView cover;
    private ExoPlayer player;
    private float[] rect;
    private boolean resumed, software, switched;
    /** Decoder picked by itself after a decoding error (null: the saved choice). */
    private Boolean forceSoft;
    private String decoderName = "", error;
    private int vw, vh;
    private float par = 1f;

    InlineVideo(Activity act, FrameLayout root, View web) {
        this.act = act;
        this.root = root;
        this.web = web;
        this.prefs = act.getSharedPreferences("video", 0);
        publish();
    }

    /* ---------------- page calls ---------------- */

    /** Where the player box is (CSS px, page coordinates), or show=false when it isn't on screen. */
    void place(final float x, final float y, final float w, final float h, final boolean show) {
        ui.post(() -> {
            rect = show && w > 0 && h > 0 ? new float[]{x, y, w, h} : null;
            layout();
        });
    }

    /** Play these videos here: {"ids":[..],"titles":[..],"index":n}. */
    void open(final String json) {
        ui.post(() -> {
            try {
                JSONObject o = new JSONObject(json);
                JSONArray a = o.getJSONArray("ids"), t = o.optJSONArray("titles");
                if (a.length() == 0) return;
                long[] ni = new long[a.length()];
                String[] nt = new String[a.length()];
                for (int i = 0; i < ni.length; i++) { ni[i] = a.getLong(i); nt[i] = t != null ? t.optString(i, "Video") : "Video"; }
                ids = ni; titles = nt;
                index = Math.max(0, Math.min(o.optInt("index"), ni.length - 1));
                pos = 0; wantPlay = true; error = null; forceSoft = null; switched = false;
                release(false);
                if (rect != null && resumed) start(); else publish();
            } catch (Exception ignored) { }
        });
    }

    /** {"cmd":"toggle"|"next"|"prev"|"seek"|"decoder"|"full"|"stop", "ms":n}. */
    void cmd(final String json) {
        ui.post(() -> {
            String c; long ms;
            try { JSONObject o = new JSONObject(json); c = o.optString("cmd"); ms = o.optLong("ms", -1); } catch (Exception e) { return; }
            if ("stop".equals(c)) { release(false); ids = null; titles = null; publish(); return; }
            if (ids == null) return;
            if ("decoder".equals(c)) {
                software = !prefs.getBoolean("software", false);
                prefs.edit().putBoolean("software", software).apply();
                forceSoft = null;
                if (player != null) { boolean play = player.getPlayWhenReady(); release(true); wantPlay = play; start(); }
                publish();
                return;
            }
            if ("full".equals(c)) {
                boolean play = player == null ? wantPlay : player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED;
                release(true);
                wantPlay = false; // set again by fromFull when full screen closes
                VideoActivity.open(act, ids, titles, index, pos, play);
                act.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                return;
            }
            if (player == null) {
                // Not on screen yet: only remember the choice.
                if ("toggle".equals(c)) wantPlay = !wantPlay;
                if ("next".equals(c) && index < ids.length - 1) { index++; pos = 0; }
                if ("prev".equals(c)) { if (pos > 4000 || index == 0) pos = 0; else { index--; pos = 0; } }
                if ("seek".equals(c) && ms >= 0) pos = ms;
                publish();
                return;
            }
            switch (c) {
                case "toggle":
                    if (player.isPlaying() || (player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED)) player.pause();
                    else { if (player.getPlaybackState() == Player.STATE_ENDED) player.seekToDefaultPosition(); player.play(); }
                    break;
                case "next":
                    if (player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.play(); }
                    break;
                case "prev":
                    if (player.getCurrentPosition() > 4000 || !player.hasPreviousMediaItem()) player.seekTo(0);
                    else player.seekToPreviousMediaItem();
                    player.play();
                    break;
                case "seek":
                    if (ms >= 0) player.seekTo(ms);
                    break;
                default:
            }
            publish();
        });
    }

    /* ---------------- activity ---------------- */

    void onResume() { resumed = true; layout(); }

    /** Another app or screen: stop here (the place is kept; it picks up paused, or playing after full screen). */
    void onPause() {
        resumed = false;
        if (player != null) { release(true); wantPlay = false; }
        if (box != null) box.setVisibility(View.GONE);
        publish();
    }

    void destroy() { ui.removeCallbacksAndMessages(null); release(true); }

    /* ---------------- player ---------------- */

    private void layout() {
        if (rect == null || !resumed) {
            if (player != null) { release(true); wantPlay = false; publish(); }
            if (box != null) box.setVisibility(View.GONE);
            return;
        }
        if (box == null) build();
        float d = act.getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams webLp = (FrameLayout.LayoutParams) web.getLayoutParams();
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) box.getLayoutParams();
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = webLp.leftMargin + Math.round(rect[0] * d);
        lp.topMargin = webLp.topMargin + Math.round(rect[1] * d);
        lp.width = Math.round(rect[2] * d);
        lp.height = Math.round(rect[3] * d);
        box.setLayoutParams(lp);
        if (ids == null) { box.setVisibility(View.GONE); return; }
        box.setVisibility(View.VISIBLE);
        if (player == null) start();
    }

    private void build() {
        box = new FrameLayout(act);
        box.setBackgroundColor(Color.BLACK);
        surface = new SurfaceView(act);
        box.addView(surface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        box.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { if (r - l != or - ol || b - t != ob - ot) fit(); });
        TextView dc = new TextView(act);
        dc.setBackgroundColor(Color.BLACK);
        dc.setTextColor(0xFFB8C2D6);
        dc.setTextSize(19);
        dc.setGravity(Gravity.CENTER);
        dc.setText("The picture is hidden while the car is moving.\nThe sound keeps playing.");
        dc.setVisibility(View.GONE);
        cover = dc;
        box.addView(dc, new FrameLayout.LayoutParams(-1, -1));
        // Tap the picture for full screen.
        box.setOnClickListener(v -> cmd("{\"cmd\":\"full\"}"));
        // Above the page, below the home snapshot cover.
        root.addView(box, Math.min(1, root.getChildCount()), new FrameLayout.LayoutParams(1, 1));
        box.setVisibility(View.GONE);
    }

    private void start() {
        if (ids == null || player != null) return;
        software = forceSoft != null ? forceSoft : prefs.getBoolean("software", false);
        decoderName = ""; vw = vh = 0;
        player = VideoActivity.newPlayer(act, software);
        player.setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT);
        player.setVideoSurfaceView(surface);
        player.addListener(new Player.Listener() {
            @Override public void onVideoSizeChanged(VideoSize v) {
                if (v.width <= 0 || v.height <= 0) return;
                vw = v.width; vh = v.height; par = v.pixelWidthHeightRatio > 0 ? v.pixelWidthHeightRatio : 1f;
                fit(); publish();
            }
            @Override public void onEvents(Player p, Player.Events e) { publish(); }
            @Override public void onMediaItemTransition(MediaItem item, int reason) { error = null; decoderName = ""; if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) switched = false; }
            @Override public void onPlayerError(PlaybackException e) {
                // The decoder gave up on this file: try the other one once, from the same place.
                if (VideoActivity.decoderError(e) && !switched) {
                    switched = true;
                    final boolean other = !software;
                    ui.post(() -> { if (player == null) return; release(true); forceSoft = other; wantPlay = true; start(); });
                    return;
                }
                error = "Can't play this file (" + e.getErrorCodeName() + ")";
                publish();
                ui.postDelayed(() -> { if (player != null && player.hasNextMediaItem()) { error = null; player.seekToNextMediaItem(); player.prepare(); player.play(); } }, 2500);
            }
        });
        player.addAnalyticsListener(new AnalyticsListener() {
            @Override public void onVideoDecoderInitialized(EventTime t, String name, long initializedMs, long durationMs) {
                decoderName = name == null ? "" : name; publish();
            }
        });
        player.setMediaItems(VideoActivity.items(ids, titles), index, pos);
        player.setPlayWhenReady(wantPlay);
        player.prepare();
        ui.removeCallbacks(tick);
        ui.post(tick);
        publish();
    }

    /** Free the decoder; keep = remember the place first. */
    private void release(boolean keep) {
        ui.removeCallbacks(tick);
        if (player == null) return;
        if (keep) {
            index = player.getCurrentMediaItemIndex();
            pos = player.getPlaybackState() == Player.STATE_ENDED ? 0 : Math.max(0, player.getCurrentPosition());
        }
        player.release();
        player = null;
        if (cover != null) cover.setVisibility(View.GONE);
    }

    /** The picture at its own shape inside the box (letterbox), centred. */
    private void fit() {
        if (box == null || vw <= 0 || vh <= 0 || box.getWidth() <= 0) return;
        float aspect = vw * par / vh;
        int bw = box.getWidth(), bh = box.getHeight();
        int w = bw, h = Math.round(bw / aspect);
        if (h > bh) { h = bh; w = Math.round(bh * aspect); }
        surface.setLayoutParams(new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
    }

    /** Once a second: the position for the page, and the moving-car check. */
    private final Runnable tick = new Runnable() { @Override public void run() {
        if (player == null) return;
        boolean moving = Odometer.lastKmh >= 8 && System.currentTimeMillis() - Odometer.lastKmhAt < 6000;
        if (cover != null) cover.setVisibility(moving ? View.VISIBLE : View.GONE);
        publish();
        ui.postDelayed(this, 1000);
    } };

    private void publish() {
        try {
            JSONObject o = new JSONObject();
            o.put("software", prefs.getBoolean("software", false));
            if (ids == null) { o.put("has", false); LiveState.put("video", o); return; }
            int i = player != null ? player.getCurrentMediaItemIndex() : index;
            i = Math.max(0, Math.min(i, ids.length - 1));
            boolean playing = player != null && player.isPlaying();
            long p = player != null ? Math.max(0, player.getCurrentPosition()) : pos;
            long d = player != null && player.getDuration() != C.TIME_UNSET ? player.getDuration() : 0;
            o.put("has", true).put("id", ids[i]).put("index", i).put("count", ids.length).put("title", titles[i])
                    .put("playing", playing).put("pos", p).put("posAt", System.currentTimeMillis()).put("dur", d)
                    .put("want", player != null ? player.getPlayWhenReady() : wantPlay)
                    .put("buffering", player != null && player.getPlaybackState() == Player.STATE_BUFFERING)
                    .put("ended", player != null && player.getPlaybackState() == Player.STATE_ENDED)
                    .put("w", vw).put("h", vh)
                    .put("decoder", decoderName.isEmpty() ? "" : VideoActivity.softwareDecoder(decoderName) ? "software" : "hardware")
                    .put("moving", Odometer.lastKmh >= 8 && System.currentTimeMillis() - Odometer.lastKmhAt < 6000);
            if (error != null) o.put("error", error);
            LiveState.put("video", o);
        } catch (Exception ignored) { }
    }
}

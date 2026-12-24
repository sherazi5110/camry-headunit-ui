package com.camryhu.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;

import java.util.ArrayList;
import java.util.List;

/**
 * Full-screen video player (ExoPlayer); the Music page's side player (InlineVideo) opens it and
 * takes over again from the same place when it closes. The picture is decoded at the file's own resolution and
 * drawn on a SurfaceView, so the display hardware scales it once with no extra copies. Decoding is
 * done by the head unit's video chip (smooth even for 1080p and 4K); if the chip can't open a
 * file, ExoPlayer falls back to Android's software decoders. "Software" forces software decoding.
 * The controls are on the right, next to the driver. While the car moves the picture is hidden and
 * the sound keeps playing.
 */
public class VideoActivity extends Activity {
    static void open(Context c, long[] ids, String[] titles, int index) { open(c, ids, titles, index, 0, true); }

    /** Full screen from the Music page's side player: same video, same place. */
    static void open(Context c, long[] ids, String[] titles, int index, long posMs, boolean play) {
        if (ids == null || ids.length == 0) return;
        Intent i = new Intent(c, VideoActivity.class).putExtra("ids", ids).putExtra("titles", titles).putExtra("index", index)
                .putExtra("pos", posMs).putExtra("play", play);
        if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private ExoPlayer player;
    private FrameLayout stage;
    private SurfaceView surface;
    private View driveCover, controls;
    private TextView title, info, time, decoderBtn;
    private SeekBar seek;
    private Icon playBtn;
    private long[] ids;
    private String[] titles;
    private boolean software, dragging, switched;
    private String decoderName = "";
    private int vw, vh;
    private float par = 1f;
    private SharedPreferences prefs;

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("video", MODE_PRIVATE);
        software = prefs.getBoolean("software", false);
        ids = getIntent().getLongArrayExtra("ids");
        titles = getIntent().getStringArrayExtra("titles");
        if (ids == null || ids.length == 0) { finish(); return; }
        buildUi();
        startPlayer(Math.max(0, Math.min(getIntent().getIntExtra("index", 0), ids.length - 1)),
                Math.max(0, getIntent().getLongExtra("pos", 0)), getIntent().getBooleanExtra("play", true));
        ui.post(tick);
    }

    /* ---------------- player ---------------- */

    /** An ExoPlayer set up for the head unit: the video chip first (software if it can't, or if
     *  software is on), the file's own resolution, and a big buffer for slow USB sticks. */
    static ExoPlayer newPlayer(Context c, final boolean sw) {
        MediaCodecSelector selector = (mime, secure, tunneling) -> {
            List<MediaCodecInfo> all = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling);
            if (!sw || !MimeTypes.isVideo(mime)) return all;
            List<MediaCodecInfo> soft = new ArrayList<>();
            for (MediaCodecInfo m : all) if (m.softwareOnly) soft.add(m);
            return soft.isEmpty() ? all : soft;
        };
        DefaultRenderersFactory rf = new DefaultRenderersFactory(c)
                .setEnableDecoderFallback(true)
                .setMediaCodecSelector(selector)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF);
        DefaultTrackSelector ts = new DefaultTrackSelector(c);
        // Native resolution: never pick a smaller track because of the screen size.
        ts.setParameters(ts.buildUponParameters()
                .clearVideoSizeConstraints()
                .clearViewportSizeConstraints()
                .setExceedRendererCapabilitiesIfNecessary(true)
                .build());
        // A bigger buffer for high-bitrate files read from a slow USB stick.
        DefaultLoadControl lc = new DefaultLoadControl.Builder().setBufferDurationsMs(20000, 60000, 1500, 3000).build();
        ExoPlayer p = new ExoPlayer.Builder(c, rf).setTrackSelector(ts).setLoadControl(lc).build();
        p.setAudioAttributes(new androidx.media3.common.AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true);
        return p;
    }

    static List<MediaItem> items(long[] ids, String[] titles) {
        List<MediaItem> items = new ArrayList<>();
        for (int i = 0; i < ids.length; i++) {
            String t = titles != null && i < titles.length && titles[i] != null ? titles[i] : "Video";
            items.add(new MediaItem.Builder().setUri(VideoLibrary.uriOf(ids[i])).setMediaId(String.valueOf(ids[i]))
                    .setMediaMetadata(new MediaMetadata.Builder().setTitle(t).build()).build());
        }
        return items;
    }

    /** Errors that the other decoder (video chip or software) might not have. */
    static boolean decoderError(PlaybackException e) {
        int c = e.errorCode;
        return c == PlaybackException.ERROR_CODE_DECODING_FAILED || c == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
                || c == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES
                || c == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED || c == PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED;
    }

    /** True for Android's own (software) decoders. */
    static boolean softwareDecoder(String name) {
        String n = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
        return n.startsWith("omx.google.") || n.startsWith("c2.android.") || n.contains("ffmpeg") || n.contains(".sw") || n.endsWith("sw");
    }

    private void startPlayer(int index, long posMs, boolean play) {
        player = newPlayer(this, software);
        player.setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT);
        player.setVideoSurfaceView(surface);
        List<MediaItem> items = items(ids, titles);
        player.addListener(new Player.Listener() {
            @Override public void onVideoSizeChanged(VideoSize v) {
                if (v.width <= 0 || v.height <= 0) return;
                vw = v.width; vh = v.height; par = v.pixelWidthHeightRatio > 0 ? v.pixelWidthHeightRatio : 1f;
                fitVideo(); showInfo();
            }
            @Override public void onIsPlayingChanged(boolean playing) { playBtn.setKind(playing ? Icon.PAUSE : Icon.PLAY); }
            @Override public void onMediaItemTransition(MediaItem item, int reason) { showTitle(); if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) switched = false; }
            @Override public void onPlayerError(PlaybackException e) {
                // The decoder gave up on this file: try the other one once, from the same place.
                if (decoderError(e) && !switched) {
                    switched = true;
                    ui.post(() -> {
                        if (player == null) return;
                        int i = player.getCurrentMediaItemIndex();
                        long p = Math.max(0, player.getCurrentPosition());
                        software = !software; // for this file only; the saved choice stays
                        decoderName = "";
                        releasePlayer();
                        startPlayer(i, p, true);
                        decoderBtn.setText(software ? "Decoder: Software" : "Decoder: Auto");
                    });
                    return;
                }
                info.setText("Can't play this file (" + e.getErrorCodeName() + ")");
                showControls();
                ui.postDelayed(() -> { if (player != null && player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.prepare(); player.play(); } }, 2000);
            }
        });
        player.addAnalyticsListener(new AnalyticsListener() {
            @Override public void onVideoDecoderInitialized(EventTime t, String name, long initializedMs, long durationMs) {
                decoderName = name == null ? "" : name; showInfo();
            }
        });
        player.setMediaItems(items, index, posMs);
        player.setPlayWhenReady(play);
        player.prepare();
        showTitle();
    }

    private void releasePlayer() {
        if (player != null) { player.release(); player = null; }
    }

    /** Switch between the video chip (Auto) and software decoding, keeping the place. */
    private void toggleDecoder() {
        if (player == null) return;
        int index = player.getCurrentMediaItemIndex();
        long pos = player.getCurrentPosition();
        boolean play = player.getPlayWhenReady();
        software = !software;
        prefs.edit().putBoolean("software", software).apply();
        decoderName = "";
        releasePlayer();
        startPlayer(index, pos, play);
        decoderBtn.setText(software ? "Decoder: Software" : "Decoder: Auto");
        showControls();
    }

    /** Fit the picture in the screen at its own shape (letterbox), centred. */
    private void fitVideo() {
        if (vw <= 0 || vh <= 0 || stage.getWidth() <= 0) return;
        float aspect = vw * par / vh;
        int sw = stage.getWidth(), sh = stage.getHeight();
        int w = sw, h = Math.round(sw / aspect);
        if (h > sh) { h = sh; w = Math.round(sh * aspect); }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h, Gravity.CENTER);
        surface.setLayoutParams(lp);
    }

    private void showTitle() {
        if (player == null) return;
        MediaItem m = player.getCurrentMediaItem();
        CharSequence t = m != null ? m.mediaMetadata.title : null;
        title.setText(t == null ? "Video" : t);
    }

    private void showInfo() {
        if (vw <= 0) { info.setText(""); return; }
        boolean soft = softwareDecoder(decoderName);
        info.setText(vw + " × " + vh + (decoderName.isEmpty() ? "" : soft ? "  ·  software decoding" : "  ·  hardware decoding"));
    }

    /* ---------------- screen ---------------- */

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        stage = new FrameLayout(this);
        surface = new SurfaceView(this);
        stage.addView(surface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        stage.addOnLayoutChangeListener((v, l, t, r, b2, ol, ot, or, ob) -> { if (r - l != or - ol || b2 - t != ob - ot) fitVideo(); });
        root.addView(stage, new FrameLayout.LayoutParams(-1, -1));

        // Shown over the picture while the car is moving.
        TextView dc = new TextView(this);
        dc.setBackgroundColor(Color.BLACK);
        dc.setTextColor(0xFFB8C2D6);
        dc.setTextSize(22);
        dc.setGravity(Gravity.CENTER);
        dc.setText("The picture is hidden while the car is moving.\nThe sound keeps playing.");
        dc.setVisibility(View.GONE);
        driveCover = dc;
        root.addView(dc, new FrameLayout.LayoutParams(-1, -1));

        // Controls: a column on the right (driver's side), the title and position along the bottom.
        FrameLayout ctl = new FrameLayout(this);
        controls = ctl;
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable shade = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0x00000000, 0xB0000000, 0xD8000000});
        col.setBackground(shade);
        col.setPadding(dp(40), dp(18), dp(22), dp(18));
        Icon back = new Icon(this, Icon.BACK, dp(64));
        back.setOnClickListener(v -> finish());
        Icon prev = new Icon(this, Icon.PREV, dp(76));
        prev.setOnClickListener(v -> { if (player != null) { if (player.getCurrentPosition() > 4000 || !player.hasPreviousMediaItem()) player.seekTo(0); else player.seekToPreviousMediaItem(); } showControls(); });
        playBtn = new Icon(this, Icon.PAUSE, dp(112));
        playBtn.setOnClickListener(v -> { if (player != null) { if (player.isPlaying()) player.pause(); else { if (player.getPlaybackState() == Player.STATE_ENDED) player.seekTo(0); player.play(); } } showControls(); });
        Icon next = new Icon(this, Icon.NEXT, dp(76));
        next.setOnClickListener(v -> { if (player != null && player.hasNextMediaItem()) player.seekToNextMediaItem(); showControls(); });
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
        gap.topMargin = dp(14);
        col.addView(back);
        View spring = new View(this);
        col.addView(spring, new LinearLayout.LayoutParams(1, 0, 1f));
        col.addView(prev, gap);
        LinearLayout.LayoutParams gap2 = new LinearLayout.LayoutParams(-2, -2);
        gap2.topMargin = dp(18); gap2.bottomMargin = dp(4);
        col.addView(playBtn, gap2);
        col.addView(next, gap);
        View spring2 = new View(this);
        col.addView(spring2, new LinearLayout.LayoutParams(1, 0, 1f));
        decoderBtn = new TextView(this);
        decoderBtn.setText(software ? "Decoder: Software" : "Decoder: Auto");
        decoderBtn.setTextColor(Color.WHITE);
        decoderBtn.setTextSize(14);
        decoderBtn.setGravity(Gravity.CENTER);
        decoderBtn.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(20));
        pill.setColor(0x33FFFFFF);
        decoderBtn.setBackground(pill);
        decoderBtn.setOnClickListener(v -> toggleDecoder());
        pressFeel(decoderBtn);
        col.addView(decoderBtn);
        ctl.addView(col, new FrameLayout.LayoutParams(dp(210), -1, Gravity.END));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(28), dp(30), dp(28), dp(16));
        bottom.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xC0000000, 0x00000000}));
        title = new TextView(this);
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info = new TextView(this);
        info.setTextColor(0xFFAEB8CC);
        info.setTextSize(14);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        seek = new SeekBar(this);
        seek.setMax(1000);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user && player != null && player.getDuration() > 0) time.setText(fmt(player.getDuration() * p / 1000) + " / " + fmt(player.getDuration()));
            }
            @Override public void onStartTrackingTouch(SeekBar s) { dragging = true; ui.removeCallbacks(hide); }
            @Override public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                if (player != null && player.getDuration() > 0) player.seekTo(player.getDuration() * s.getProgress() / 1000);
                showControls();
            }
        });
        time = new TextView(this);
        time.setTextColor(Color.WHITE);
        time.setTextSize(15);
        time.setPadding(dp(12), 0, 0, 0);
        row.addView(seek, new LinearLayout.LayoutParams(0, dp(48), 1f));
        row.addView(time);
        bottom.addView(title);
        bottom.addView(info);
        bottom.addView(row);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        blp.rightMargin = dp(210);
        ctl.addView(bottom, blp);
        root.addView(ctl, new FrameLayout.LayoutParams(-1, -1));

        // Tap the picture to show or hide the controls.
        stage.setOnClickListener(v -> { if (controls.getAlpha() > 0.5f && controls.getVisibility() == View.VISIBLE) hideControls(); else showControls(); });
        dc.setOnClickListener(v -> showControls());
        setContentView(root);
        hideBars();
        showControls();
    }

    private final Runnable hide = this::hideControls;

    private void showControls() {
        ui.removeCallbacks(hide);
        controls.animate().cancel();
        controls.setVisibility(View.VISIBLE);
        controls.animate().alpha(1f).setDuration(140).start();
        ui.postDelayed(hide, 4500);
    }

    private void hideControls() {
        if (dragging || player == null || !player.isPlaying()) return;
        controls.animate().alpha(0f).setDuration(220).withEndAction(() -> controls.setVisibility(View.GONE)).start();
    }

    /** Position, and the moving-car check, a few times a second. */
    private final Runnable tick = new Runnable() { @Override public void run() {
        if (player != null && !dragging) {
            long d = player.getDuration(), p = player.getCurrentPosition();
            if (d > 0) { seek.setProgress((int) (p * 1000 / d)); time.setText(fmt(p) + " / " + fmt(d)); }
            else time.setText(fmt(p));
        }
        boolean moving = Odometer.lastKmh >= 8 && System.currentTimeMillis() - Odometer.lastKmhAt < 6000;
        driveCover.setVisibility(moving ? View.VISIBLE : View.GONE);
        ui.postDelayed(this, 300);
    } };

    private static String fmt(long ms) {
        long s = Math.max(0, ms / 1000);
        return s >= 3600 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(java.util.Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) hideBars(); }

    @Override protected void onPause() {
        // Leaving full screen: the Music page's side player carries on from here.
        if (isFinishing() && player != null) InlineVideo.fromFull(player.getCurrentMediaItemIndex(), player.getCurrentPosition(), player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_ENDED);
        super.onPause();
    }

    @Override protected void onStop() { super.onStop(); if (player != null) player.pause(); }

    @Override protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        releasePlayer();
        super.onDestroy();
    }

    /** Buttons shrink a little under the finger and spring back: feels quick and solid. */
    static void pressFeel(View v) {
        v.setOnTouchListener((view, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) view.animate().scaleX(0.9f).scaleY(0.9f).alpha(0.85f).setDuration(70).start();
            else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL)
                view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140).start();
            return false;
        });
    }

    /** Round control button drawn in code (no image files). */
    static final class Icon extends View {
        static final int PLAY = 0, PAUSE = 1, PREV = 2, NEXT = 3, BACK = 4;
        private int kind;
        private final int size;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), bg = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Icon(Context c, int kind, int size) {
            super(c);
            this.kind = kind; this.size = size;
            fill.setColor(Color.WHITE);
            bg.setColor(kind == PLAY || kind == PAUSE ? 0xFF1F7BEA : 0x40FFFFFF);
            line.setColor(Color.WHITE); line.setStyle(Paint.Style.STROKE); line.setStrokeCap(Paint.Cap.ROUND); line.setStrokeJoin(Paint.Join.ROUND);
            setClickable(true);
            setContentDescription(new String[]{"Play", "Pause", "Previous", "Next", "Back"}[kind]);
            pressFeel(this);
        }

        void setKind(int k) {
            if (k == kind) return;
            kind = k; setContentDescription(k == PLAY ? "Play" : "Pause"); invalidate();
        }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(size, size); }

        @Override protected void onDraw(Canvas c) {
            float s = size, cx = s / 2, cy = s / 2, u = s / 24f;
            c.drawCircle(cx, cy, s / 2, bg);
            path.reset();
            switch (kind) {
                case PLAY:
                    path.moveTo(cx - 4 * u, cy - 6 * u); path.lineTo(cx + 7 * u, cy); path.lineTo(cx - 4 * u, cy + 6 * u); path.close();
                    c.drawPath(path, fill); break;
                case PAUSE:
                    c.drawRoundRect(cx - 5.5f * u, cy - 6 * u, cx - 1.5f * u, cy + 6 * u, u, u, fill);
                    c.drawRoundRect(cx + 1.5f * u, cy - 6 * u, cx + 5.5f * u, cy + 6 * u, u, u, fill); break;
                case PREV:
                    c.drawRoundRect(cx - 6 * u, cy - 5.5f * u, cx - 4 * u, cy + 5.5f * u, u / 2, u / 2, fill);
                    path.moveTo(cx + 6 * u, cy - 5.5f * u); path.lineTo(cx - 3.5f * u, cy); path.lineTo(cx + 6 * u, cy + 5.5f * u); path.close();
                    c.drawPath(path, fill); break;
                case NEXT:
                    c.drawRoundRect(cx + 4 * u, cy - 5.5f * u, cx + 6 * u, cy + 5.5f * u, u / 2, u / 2, fill);
                    path.moveTo(cx - 6 * u, cy - 5.5f * u); path.lineTo(cx + 3.5f * u, cy); path.lineTo(cx - 6 * u, cy + 5.5f * u); path.close();
                    c.drawPath(path, fill); break;
                default:
                    line.setStrokeWidth(2.2f * u);
                    path.moveTo(cx + 2 * u, cy - 6 * u); path.lineTo(cx - 4 * u, cy); path.lineTo(cx + 2 * u, cy + 6 * u);
                    c.drawPath(path, line); break;
            }
        }
    }
}

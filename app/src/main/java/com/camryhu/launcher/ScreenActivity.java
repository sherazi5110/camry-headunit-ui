package com.camryhu.launcher;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.IOException;
import java.io.InputStream;

/** Home screen: shows the design pages full screen in a WebView. */
public class ScreenActivity extends Activity implements CarInfoClient.Listener, LiveState.Listener {
    /** Pages are served from this made-up https origin so images, masks and
     *  localStorage all behave as they do on the web. */
    static final String HOST = "appassets.androidplatform.net";
    static final String HOME_URL = "https://" + HOST + "/www/BlueHome.html";

    private WebView web;
    private CarInfoClient car;
    private GpsSource gps;
    private SpdMediaClient spdMedia;
    private android.widget.FrameLayout root;
    private MapWidget mapWidget;
    private InlineVideo video;
    static volatile boolean resumed;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener railPrefs =
            new android.content.SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override public void onSharedPreferenceChanged(android.content.SharedPreferences p, String k) {
                    root.postDelayed(new Runnable() { @Override public void run() { fitBesideRail(); } }, 600);
                }
            };

    /**
     * When the side buttons cover part of this screen (no strip kept free for
     * them), shrink the page so nothing sits under them.
     */
    private void fitBesideRail() {
        if (root == null) return;
        int padL = 0, padR = 0;
        if (NavRailService.RAIL_SHOWN) {
            // Measure: where this screen is and where the column really is.
            android.graphics.Rect rail = new android.graphics.Rect(NavRailService.RAIL_RECT);
            int[] loc = new int[2];
            root.getLocationOnScreen(loc);
            int left = loc[0], right = loc[0] + root.getWidth();
            boolean onLeft = "left".equals(NavRailService.prefs(this).getString("side", "right"));
            if (onLeft) padL = Math.max(0, Math.min(root.getWidth() / 3, rail.right - left));
            else padR = Math.max(0, Math.min(root.getWidth() / 3, right - rail.left));
        }
        android.widget.FrameLayout.LayoutParams lp = (android.widget.FrameLayout.LayoutParams) web.getLayoutParams();
        if (lp.leftMargin != padL || lp.rightMargin != padR) {
            lp.leftMargin = padL;
            lp.rightMargin = padR;
            web.setLayoutParams(lp);
        }
    }

    /** The column can move or change (settings, reserve on/off); keep checking while this screen shows. */
    private final Runnable railWatch = new Runnable() {
        @Override public void run() {
            fitBesideRail();
            if (root != null) root.postDelayed(this, 1500);
        }
    };
    private final org.json.JSONObject pending = new org.json.JSONObject();
    private boolean flushQueued;
    private boolean rebuilding;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        web.setBackgroundColor(0xFF000000);
        WebSettings s = web.getSettings();
        s.setMinimumFontSize(1);
        s.setMinimumLogicalFontSize(1);
        s.setTextZoom(100);
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setTextZoom(100);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                return serveAsset(req.getUrl());
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                hideCover(450);
                if (url != null && url.equals(HOME_URL)) snapLater(4000);
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
                if (mapWidget != null) mapWidget.place(0, 0, 0, 0, false);
                if (video != null) video.place(0, 0, 0, 0, false);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                return !HOST.equals(req.getUrl().getHost());
            }

            /* The process that draws the pages can be closed by Android when memory runs low, or crash.
             * Without this the whole launcher would crash with it; instead the screen is built again. */
            @Override
            public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail d) {
                android.util.Log.w("CamryHU", "page process gone (crash: " + d.didCrash() + "), rebuilding the screen");
                if (rebuilding) return true;
                rebuilding = true;
                if (root != null) root.removeView(view);
                ui.postDelayed(new Runnable() { @Override public void run() { recreate(); } }, 300);
                return true;
            }
        });
        // Keep the page process as important as the launcher itself, also while another app is on screen,
        // so Android doesn't close it first when memory is short.
        web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        web.addJavascriptInterface(new Bridge(), "HU");
        root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        root.addView(web, new android.widget.FrameLayout.LayoutParams(-1, -1));
        cover = new android.widget.ImageView(this);
        cover.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
        cover.setVisibility(View.GONE);
        root.addView(cover, new android.widget.FrameLayout.LayoutParams(-1, -1));
        if (HOME_URL.equals(urlFor(getIntent()))) showCover();
        setContentView(root);
        mapWidget = new MapWidget(this, root, web);
        video = new InlineVideo(this, root, web);
        root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (r - l != or - ol) fitBesideRail();
            }
        });
        NavRailService.prefs(this).registerOnSharedPreferenceChangeListener(railPrefs);
        hideBars();
        web.loadUrl(urlFor(getIntent()));

        LiveState.addListener(this);
        car = new CarInfoClient(this, this);
        car.connect();
        spdMedia = new SpdMediaClient(this);
        spdMedia.connect();
        Setup.selfEnable(this);
        Setup.keepRailOn(this);
        removeOldBuddyFiles();
        // First start: switch the whole head unit to the red-and-black wallpaper too.
        if (!NavRailService.prefs(this).getBoolean("wallApplied", false)) Setup.applyWallpaper(this, null);
        Odometer.init(this);
        Trip.init(this);
        Cleaner.autoStart(this);
        Weather.init(this);
        AmbientLight.get(this).start();
        LiveState.put("memFreeMb", Cleaner.availMb(this));
        gps = new GpsSource(this);
        // Location and microphone: granted with root where possible, otherwise Android asks once.
        Setup.grantAccess(this, () -> {
            if (isFinishing()) return;
            if (GpsSource.hasPermission(this)) gps.start();
            else requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION}, 1);
            Weather.refresh();
        });
        if (!MediaListener.isEnabled(this)) LiveState.put("mediaStatus", "no-access");
        LiveState.put("storage", MusicLibrary.hasPermission(this));
        watchMedia();
    }

    /* ---- USB stick in or out, files added: the Music page reads its lists again ---- */
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private android.content.BroadcastReceiver mediaWatch;
    private android.database.ContentObserver mediaObs;
    private final Runnable mediaChanged = new Runnable() { @Override public void run() {
        MusicLibrary.forget();
        VideoLibrary.forget();
        LiveState.put("mediaAt", System.currentTimeMillis());
    } };
    private void mediaSoon(long ms) { ui.removeCallbacks(mediaChanged); ui.postDelayed(mediaChanged, ms); }
    private void watchMedia() {
        mediaWatch = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context c, Intent i) { mediaSoon(2500); }
        };
        android.content.IntentFilter f = new android.content.IntentFilter();
        f.addAction(Intent.ACTION_MEDIA_MOUNTED);
        f.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        f.addAction(Intent.ACTION_MEDIA_EJECT);
        f.addAction(Intent.ACTION_MEDIA_REMOVED);
        f.addAction(Intent.ACTION_MEDIA_BAD_REMOVAL);
        f.addAction(Intent.ACTION_MEDIA_SCANNER_FINISHED);
        f.addDataScheme("file");
        try { registerReceiver(mediaWatch, f); } catch (Exception e) { mediaWatch = null; }
        // The media index changes while the scanner works through a stick: wait for it to settle.
        mediaObs = new android.database.ContentObserver(ui) {
            @Override public void onChange(boolean self) { mediaSoon(4000); }
        };
        try {
            getContentResolver().registerContentObserver(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, mediaObs);
            getContentResolver().registerContentObserver(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, mediaObs);
        } catch (Exception e) { mediaObs = null; }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        if (requestCode == 2) {
            LiveState.put("storage", MusicLibrary.hasPermission(this));
            return;
        }
        if (GpsSource.hasPermission(this)) gps.start();
        else LiveState.put("gpsStatus", "Location permission needed");
    }

    /** Collect changes and send them to the page at most ~6 times a second. */
    @Override
    public void onPatch(org.json.JSONObject patch) {
        synchronized (pending) {
            java.util.Iterator<String> it = patch.keys();
            while (it.hasNext()) {
                String k = it.next();
                try { pending.put(k, patch.get(k)); } catch (Exception ignored) { }
            }
            if (flushQueued) return;
            flushQueued = true;
        }
        web.postDelayed(flush, 150);
    }

    private final Runnable flush = new Runnable() {
        @Override
        public void run() {
            String json;
            synchronized (pending) {
                flushQueued = false;
                if (pending.length() == 0) return;
                json = pending.toString();
                java.util.Iterator<String> it = pending.keys();
                java.util.List<String> keys = new java.util.ArrayList<>();
                while (it.hasNext()) keys.add(it.next());
                for (String k : keys) pending.remove(k);
            }
            web.evaluateJavascript("window.Live&&Live._set(" + json + ")", null);
        }
    };

    private WebResourceResponse serveAsset(Uri uri) {
        if (!HOST.equals(uri.getHost())) return null;
        String path = uri.getPath();
        if (path == null || path.contains("..")) return null;
        if (path.startsWith("/art/")) return serveArt(path.substring(5));
        if (path.startsWith("/vthumb/")) return serveThumb(path.substring(8));
        if (path.equals("/spdart")) return serveFile(SpdMediaClient.artPath);
        if (path.startsWith("/tile/")) return TileCache.serve(this, path);
        try {
            InputStream in = getAssets().open(path.substring(1));
            return new WebResourceResponse(mime(path), mime(path).startsWith("text/") ? "utf-8" : null, in);
        } catch (IOException e) {
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, null);
        }
    }

    /** The stock player's current cover; only that one file is served. */
    private WebResourceResponse serveFile(String file) {
        try {
            if (file != null) {
                android.graphics.Bitmap b = android.graphics.BitmapFactory.decodeFile(file);
                if (b != null) {
                    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                    b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out);
                    return new WebResourceResponse("image/jpeg", null, new java.io.ByteArrayInputStream(out.toByteArray()));
                }
            }
        } catch (Exception ignored) { }
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, null);
    }

    /** Video stills for the Music page: /vthumb/<videoId>. */
    private WebResourceResponse serveThumb(String id) {
        try {
            android.graphics.Bitmap b = VideoLibrary.thumb(this, Long.parseLong(id));
            if (b != null) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, out);
                return new WebResourceResponse("image/jpeg", null, new java.io.ByteArrayInputStream(out.toByteArray()));
            }
        } catch (Exception ignored) { }
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, null);
    }

    /** Album covers for the Music page: /art/<albumId>. */
    private WebResourceResponse serveArt(String id) {
        try {
            android.graphics.Bitmap b = MusicLibrary.art(this, Long.parseLong(id), 400);
            if (b != null) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out);
                return new WebResourceResponse("image/jpeg", null, new java.io.ByteArrayInputStream(out.toByteArray()));
            }
        } catch (Exception ignored) { }
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, null);
    }

    private static String mime(String p) {
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".js")) return "text/javascript";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".woff2")) return "font/woff2";
        if (p.endsWith(".json")) return "application/json";
        return "application/octet-stream";
    }

    private void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideBars();
    }

    /** Pressing Home while already home goes back to the main page. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.getBooleanExtra("keepPage", false)) return; // came back from the old home screen
        String url = urlFor(intent);
        if (web != null && web.getUrl() != null && !web.getUrl().equals(url)) {
            if (HOME_URL.equals(url)) showCover();
            web.loadUrl(url);
        }
    }

    /* ---- No black screen on the way home ----
     * A picture of the home screen is kept (memory and a file). While the page loads (a fresh
     * start, or Home pressed on another page) the picture is shown on top, then fades away. */
    private android.widget.ImageView cover;
    private static android.graphics.Bitmap homeShot;
    private java.io.File shotFile() { return new java.io.File(getCacheDir(), "home-shot.jpg"); }

    private void showCover() {
        if (cover == null) return;
        if (homeShot == null) {
            try { homeShot = android.graphics.BitmapFactory.decodeFile(shotFile().getPath()); } catch (Throwable ignored) { }
        }
        if (homeShot == null) return;
        cover.removeCallbacks(coverOff);
        cover.animate().cancel();
        cover.setImageBitmap(homeShot);
        cover.setAlpha(1f);
        cover.setVisibility(View.VISIBLE);
        cover.postDelayed(coverOff, 6000); // never stays up if the page fails
    }

    private final Runnable coverOff = new Runnable() { @Override public void run() {
        if (cover == null || cover.getVisibility() != View.VISIBLE) return;
        cover.animate().alpha(0f).setDuration(160).withEndAction(new Runnable() { @Override public void run() {
            cover.setVisibility(View.GONE); cover.setImageDrawable(null);
        } }).start();
    } };

    private void hideCover(long ms) {
        if (cover == null || cover.getVisibility() != View.VISIBLE) return;
        cover.removeCallbacks(coverOff);
        cover.postDelayed(coverOff, ms);
    }

    private final Runnable snap = new Runnable() { @Override public void run() { takeShot(); } };
    private void snapLater(long ms) { if (root != null) { root.removeCallbacks(snap); root.postDelayed(snap, ms); } }

    /** Picture of the home page as it is on screen, saved for the next start. It's copied from the screen
     *  by the graphics system in the background, so the screen doesn't pause while it's taken. */
    private void takeShot() {
        if (!resumed || web == null || !HOME_URL.equals(web.getUrl()) || web.getWidth() < 100) return;
        if (cover != null && cover.getVisibility() == View.VISIBLE) return;
        try {
            final int w = web.getWidth(), h = web.getHeight();
            int[] at = new int[2];
            web.getLocationInWindow(at);
            final android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
            android.view.PixelCopy.request(getWindow(), new android.graphics.Rect(at[0], at[1], at[0] + w, at[1] + h), b,
                    new android.view.PixelCopy.OnPixelCopyFinishedListener() {
                        @Override public void onPixelCopyFinished(int result) {
                            // A blank picture (nothing drawn yet) is worse than none.
                            if (result != android.view.PixelCopy.SUCCESS || blank(b)) { b.recycle(); return; }
                            homeShot = b;
                            final java.io.File f = shotFile();
                            new Thread(new Runnable() { @Override public void run() {
                                try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, o); } catch (Throwable ignored) { }
                            } }, "home-shot").start();
                        }
                    }, ui);
        } catch (Throwable ignored) { }
    }

    private static boolean blank(android.graphics.Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] pts = {b.getPixel(w / 2, h / 2), b.getPixel(w / 4, h / 3), b.getPixel(w * 3 / 4, h * 2 / 3)};
        for (int p : pts) if ((p & 0xFFFFFF) != 0) return false;
        return true;
    }

    /** Home, or a page named in the intent (the Music side button, the music notification). */
    private static String urlFor(Intent i) {
        String page = i == null ? null : i.getStringExtra("page");
        if (page != null && page.matches("[A-Za-z]+")) return "https://" + HOST + "/www/" + page + ".html";
        return HOME_URL;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (web.canGoBack()) web.goBack();
            return true; // a launcher never closes itself
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        DoorOverlay.ownScreenShown();
        mapWidget.start();
        CustomApps.publish(this);
        Dock.publish(this);
        Setup.selfEnable(this);
        Setup.keepRailOn(this);
        LiveState.put("lite", NavRailService.prefs(this).getBoolean("lite", false));
        root.removeCallbacks(railWatch);
        root.postDelayed(railWatch, 300);
        String acc = android.provider.Settings.Secure.getString(getContentResolver(),
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        LiveState.put("railOn", acc != null && acc.contains(getPackageName() + "/"));
        web.onResume();
        web.resumeTimers();
        snapLater(5000);
        video.onResume();
    }

    @Override
    protected void onPause() {
        resumed = false;
        mapWidget.stop();
        video.onPause();
        if (root != null) { root.removeCallbacks(railWatch); root.removeCallbacks(snap); }
        web.onPause();
        super.onPause();
    }

    /** The AI buddy (Pip) was removed: delete its files once — the offline chat model (about 400 MB, if it
     *  was downloaded), the unpacked voice, and the older companion's voice and AI files. */
    private void removeOldBuddyFiles() {
        final android.content.SharedPreferences p = NavRailService.prefs(this);
        if (p.getBoolean("pipGone", false)) return;
        final java.io.File ext = getExternalFilesDir(null), in = getFilesDir();
        new Thread(new Runnable() { @Override public void run() {
            if (ext != null) { deleteTree(new java.io.File(ext, "models")); deleteTree(new java.io.File(ext, "brain")); }
            deleteTree(new java.io.File(in, "models"));
            deleteTree(new java.io.File(in, "voice-amy"));
            for (String name : new String[]{"ears", "pipkeys", "pip"}) {
                java.io.File sp = new java.io.File(in.getParentFile(), "shared_prefs/" + name + ".xml");
                if (sp.exists()) sp.delete();
            }
            p.edit().putBoolean("pipGone", true).putBoolean("oldBuddyGone", true).apply();
        } }).start();
    }

    private static void deleteTree(java.io.File f) {
        java.io.File[] kids = f.listFiles();
        if (kids != null) for (java.io.File k : kids) deleteTree(k);
        f.delete();
    }

    @Override
    protected void onDestroy() {
        LiveState.removeListener(this);
        if (mediaWatch != null) { try { unregisterReceiver(mediaWatch); } catch (Exception ignored) { } }
        if (mediaObs != null) { try { getContentResolver().unregisterContentObserver(mediaObs); } catch (Exception ignored) { } }
        ui.removeCallbacks(mediaChanged);
        NavRailService.prefs(this).unregisterOnSharedPreferenceChangeListener(railPrefs);
        gps.stop();
        car.disconnect();
        spdMedia.disconnect();
        video.destroy();
        web.destroy();
        super.onDestroy();
    }

    /** Raw car values only go to the log screen; named values reach the page through LiveState. */
    @Override
    public void onCarValue(int id, String jsonValue) { }

    /** Called from the pages as HU.openApp('Music') etc. */
    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        if (mapWidget != null && mapWidget.onResult(req, result, data)) return;
        super.onActivityResult(req, result, data);
    }

    class Bridge {
        /** Lights page commands, JSON. */
        @JavascriptInterface
        public void ambient(String json) { AmbientLight.get(ScreenActivity.this).command(json); }

        /** Dashboard odometer reading typed by the driver. */
        @JavascriptInterface
        public void odoSet(double km) { Odometer.set(km); }

        @JavascriptInterface
        public void freeMemory() { Cleaner.run(ScreenActivity.this); }

        @JavascriptInterface
        public double memFree() { return Cleaner.availMb(ScreenActivity.this); }

        /** Where the home page's map card is, in CSS px; show=false hides the hosted widget. */
        @JavascriptInterface
        public void widgetRect(float x, float y, float w, float h, boolean show) { mapWidget.place(x, y, w, h, show); }

        @JavascriptInterface
        public void widgetChoose() { mapWidget.choose(); }

        @JavascriptInterface
        public void widgetRemove() { mapWidget.forget(); }

        @JavascriptInterface
        public void openApp(final String label) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if ("music".equalsIgnoreCase(label)) web.loadUrl("https://" + HOST + "/www/Music.html");
                    else if ("lights".equalsIgnoreCase(label) || "ambient lights".equalsIgnoreCase(label)) web.loadUrl("https://" + HOST + "/www/Ambient.html");
                    else if ("free memory".equalsIgnoreCase(label)) Cleaner.run(ScreenActivity.this);
                    else Apps.openFor(ScreenActivity.this, label);
                }
            });
        }

        /** The car's media volume, 0..1 (the same as the head unit's volume knob for music). */
        @JavascriptInterface
        public float carVolume() {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            return am == null ? -1 : am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) / (float) Math.max(1, am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC));
        }

        @JavascriptInterface
        public void setCarVolume(final float v) {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            if (am == null) return;
            int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
            try { am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, Math.round(Math.max(0, Math.min(1, v)) * max), android.media.AudioManager.FLAG_SHOW_UI); } catch (Exception ignored) { }
        }

        /** Opens the head unit's own sound settings (balance, fader and equaliser for the whole car). */
        @JavascriptInterface
        public void openCarSound() {
            runOnUiThread(() -> {
                // The head unit's own sound / equaliser app if it has one (its balance and fader move every speaker), else Android's.
                android.content.Intent q = new android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER);
                for (android.content.pm.ResolveInfo r : getPackageManager().queryIntentActivities(q, 0)) {
                    String label = String.valueOf(r.loadLabel(getPackageManager())).toLowerCase(java.util.Locale.ROOT);
                    String pkg = r.activityInfo.packageName.toLowerCase(java.util.Locale.ROOT);
                    if (pkg.equals(getPackageName())) continue;
                    if (label.matches(".*(equali[sz]er|\\beq\\b|sound|audio|dsp|balance).*") || pkg.matches(".*(\\.eq|equalizer|sound|audio|dsp).*")) {
                        try { startActivity(new android.content.Intent().setClassName(r.activityInfo.packageName, r.activityInfo.name).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); return; }
                        catch (Exception ignored) { }
                    }
                }
                try { startActivity(new android.content.Intent(android.provider.Settings.ACTION_SOUND_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); }
                catch (Exception ignored) { }
            });
        }

        /** Weather card: download now if there is internet. */
        @JavascriptInterface
        public void weatherRefresh() { Weather.refresh(); }

        /** Dock: save a new order (JSON array of ids). */
        @JavascriptInterface
        public void dockSet(final String json) {
            runOnUiThread(new Runnable() { @Override public void run() { Dock.set(ScreenActivity.this, json); } });
        }

        /** Dock: open the app picker to add a button. */
        @JavascriptInterface
        public void dockAdd() {
            runOnUiThread(new Runnable() { @Override public void run() { Dock.pick(ScreenActivity.this); } });
        }

        /** Dock: open an app button ("app:package/class"). */
        @JavascriptInterface
        public void dockOpen(final String id) {
            runOnUiThread(new Runnable() { @Override public void run() {
                if (!Dock.open(ScreenActivity.this, id)) Dock.publish(ScreenActivity.this);
            } });
        }

        /** Dock "your app" buttons: slot 1 or 2; change = long press. */
        @JavascriptInterface
        public void customApp(final int slot, final boolean change) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    CustomApps.tap(ScreenActivity.this, slot, change);
                }
            });
        }

        /** Full current state, read by live.js when a page loads. */
        @JavascriptInterface
        public String state() {
            return LiveState.snapshot();
        }

        /** toggle, play, pause, next, prev for the app that is playing. */
        @JavascriptInterface
        public void media(final String action) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (NowPlaying.command(ScreenActivity.this, action)) return;
                    // Nothing known to be playing: open the Music page to pick something.
                    if (("toggle".equals(action) || "play".equals(action)) && web.getUrl() != null
                            && !web.getUrl().endsWith("/Music.html")) web.loadUrl("https://" + HOST + "/www/Music.html");
                }
            });
        }

        /** Songs on the head unit: {permission, songs:[[id,title,artist,album,albumId,ms,folder],...]}. */
        @JavascriptInterface
        public String library(boolean refresh) {
            return MusicLibrary.toJson(ScreenActivity.this, refresh);
        }

        /** Settings: close background apps by themselves when memory runs low. */
        @JavascriptInterface public void setAutoClean(boolean on) { Cleaner.setAuto(ScreenActivity.this, on); }

        /** Hybrid page: end this trip and start a new one. */
        @JavascriptInterface public void tripReset() { Trip.reset(); }

        /** Video files: {permission, videos:[[id,title,ms,width,height,folder,sizeMb],...]}. */
        @JavascriptInterface
        public String videos(boolean refresh) { return VideoLibrary.toJson(ScreenActivity.this, refresh); }

        /** Music page: play videos in its side player: {"ids":[..],"titles":[..],"index":n}. */
        @JavascriptInterface public void playVideo(final String json) { video.open(json); }

        /** Music page: where the side player's box is (CSS px), or show=false. */
        @JavascriptInterface public void videoRect(float x, float y, float w, float h, boolean show) { video.place(x, y, w, h, show); }

        /** Music page: {"cmd":"toggle"|"next"|"prev"|"seek"|"decoder"|"full"|"stop","ms":n}. */
        @JavascriptInterface public void videoCmd(final String json) { video.cmd(json); }

        /** Music page: hide a song you don't want (stays hidden), or bring every hidden song back. */
        @JavascriptInterface public void musicHide(long id) { MusicLibrary.hide(ScreenActivity.this, id); }
        @JavascriptInterface public void musicUnhideAll() { MusicLibrary.unhideAll(ScreenActivity.this); }

        /** The music card on the home screen: open the head unit's own music player. */
        @JavascriptInterface
        public void openCarMusic() {
            runOnUiThread(new Runnable() { @Override public void run() { Apps.openCarMusic(ScreenActivity.this); } });
        }

        /** Ask for storage access so the Music page can list songs. */
        @JavascriptInterface
        public void askStorage() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE}, 2);
                }
            });
        }

        /** Local player commands as JSON, e.g. {"cmd":"play","ids":[..],"index":3}, {"cmd":"seek","ms":1000}. */
        @JavascriptInterface
        public void local(String json) {
            MusicService.command(ScreenActivity.this, json);
        }

        @JavascriptInterface
        public void openPackage(final String pkg) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Apps.launch(ScreenActivity.this, pkg);
                }
            });
        }
    }
}

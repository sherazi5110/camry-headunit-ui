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
public class MainActivity extends Activity implements CarInfoClient.Listener, LiveState.Listener {
    /** Pages are served from this made-up https origin so images, masks and
     *  localStorage all behave as they do on the web. */
    static final String HOST = "appassets.androidplatform.net";
    static final String HOME_URL = "https://" + HOST + "/www/BlueHome.html";

    private WebView web;
    private CarInfoClient car;
    private GpsSource gps;
    private final org.json.JSONObject pending = new org.json.JSONObject();
    private boolean flushQueued;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        web.setBackgroundColor(0xFF000000);
        WebSettings s = web.getSettings();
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
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                return !HOST.equals(req.getUrl().getHost());
            }
        });
        web.addJavascriptInterface(new Bridge(), "HU");
        setContentView(web);
        hideBars();
        web.loadUrl(HOME_URL);

        LiveState.addListener(this);
        car = new CarInfoClient(this, this);
        car.connect();
        gps = new GpsSource(this);
        if (GpsSource.hasPermission(this)) gps.start();
        else requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION}, 1);
        if (!MediaListener.isEnabled(this)) LiveState.put("mediaStatus", "no-access");
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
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
        try {
            InputStream in = getAssets().open(path.substring(1));
            return new WebResourceResponse(mime(path), mime(path).startsWith("text/") ? "utf-8" : null, in);
        } catch (IOException e) {
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, null);
        }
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
        if (web != null && web.getUrl() != null && !web.getUrl().equals(HOME_URL)) web.loadUrl(HOME_URL);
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
        CustomApps.publish(this);
        web.onResume();
        web.resumeTimers();
    }

    @Override
    protected void onPause() {
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        LiveState.removeListener(this);
        gps.stop();
        car.disconnect();
        web.destroy();
        super.onDestroy();
    }

    /** Raw car values only go to the log screen; named values reach the page through LiveState. */
    @Override
    public void onCarValue(int id, String jsonValue) { }

    /** Called from the pages as HU.openApp('Music') etc. */
    class Bridge {
        @JavascriptInterface
        public void openApp(final String label) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Apps.openFor(MainActivity.this, label);
                }
            });
        }

        /** Dock "your app" buttons: slot 1 or 2; change = long press. */
        @JavascriptInterface
        public void customApp(final int slot, final boolean change) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    CustomApps.tap(MainActivity.this, slot, change);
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
                    if (MediaListener.command(action)) return;
                    if (!MediaListener.isEnabled(MainActivity.this)) {
                        android.widget.Toast.makeText(MainActivity.this,
                                "Music controls need notification access (see the README)", android.widget.Toast.LENGTH_LONG).show();
                    }
                    if ("toggle".equals(action) || "play".equals(action)) Apps.openFor(MainActivity.this, "Music");
                }
            });
        }

        @JavascriptInterface
        public void openPackage(final String pkg) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Apps.launch(MainActivity.this, pkg);
                }
            });
        }
    }
}

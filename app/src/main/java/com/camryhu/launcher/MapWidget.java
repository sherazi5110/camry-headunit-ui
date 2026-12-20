package com.camryhu.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Hosts another app's home-screen widget (normally Google Maps) on top of the
 * home page's map card. The page tells us where the card is; we keep the real
 * Android widget view lined up with it. Google decides what the widget shows.
 */
final class MapWidget {
    static final String MAPS_PKG = "com.google.android.apps.maps";
    static final int REQ_BIND = 41, REQ_CONFIG = 42, REQ_PICK = 43;
    private static final int HOST_ID = 0x4855;

    private final Activity act;
    private final FrameLayout root;
    private final View web;
    private final AppWidgetManager mgr;
    private final AppWidgetHost host;
    private final SharedPreferences prefs;
    private AppWidgetHostView view;
    private int pendingId = -1;
    /** Card position from the page, in CSS pixels; null while the card is not shown. */
    private float[] rect;

    MapWidget(Activity act, FrameLayout root, View web) {
        this.act = act;
        this.root = root;
        this.web = web;
        this.mgr = AppWidgetManager.getInstance(act);
        this.host = new AppWidgetHost(act, HOST_ID);
        this.prefs = act.getSharedPreferences("mapwidget", 0);
        publish();
    }

    void start() { try { host.startListening(); } catch (RuntimeException ignored) { } }

    void stop() { try { host.stopListening(); } catch (RuntimeException ignored) { } }

    private int savedId() { return prefs.getInt("id", -1); }

    private void publish() {
        int id = savedId();
        AppWidgetProviderInfo info = id >= 0 ? mgr.getAppWidgetInfo(id) : null;
        LiveState.put("mapWidget", info != null ? info.loadLabel(act.getPackageManager()) : null);
        LiveState.put("mapsInstalled", installed(MAPS_PKG));
    }

    private void fail(String why) {
        LiveState.put("mapWidgetError", why);
    }

    private boolean installed(String pkg) {
        try { act.getPackageManager().getPackageInfo(pkg, 0); return true; } catch (Exception e) { return false; }
    }

    /** Page call: where the card is (CSS px, page coordinates), or show=false to hide. */
    void place(final float x, final float y, final float w, final float h, final boolean show) {
        act.runOnUiThread(new Runnable() {
            @Override public void run() {
                rect = show ? new float[]{x, y, w, h} : null;
                layout();
            }
        });
    }

    private void layout() {
        int id = savedId();
        if (rect == null || id < 0) {
            if (view != null) view.setVisibility(View.GONE);
            return;
        }
        if (view == null || view.getAppWidgetId() != id) {
            AppWidgetProviderInfo info = mgr.getAppWidgetInfo(id);
            if (info == null) { forget(); return; }
            if (view != null) root.removeView(view);
            view = host.createView(act.getApplicationContext(), id, info);
            view.setPadding(0, 0, 0, 0);
            root.addView(view, new FrameLayout.LayoutParams(1, 1));
        }
        float d = act.getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams webLp = (FrameLayout.LayoutParams) web.getLayoutParams();
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
        lp.leftMargin = webLp.leftMargin + Math.round(rect[0] * d);
        lp.topMargin = webLp.topMargin + Math.round(rect[1] * d);
        lp.width = Math.round(rect[2] * d);
        lp.height = Math.round(rect[3] * d);
        view.setLayoutParams(lp);
        view.setVisibility(View.VISIBLE);
        Bundle size = new Bundle();
        int wd = Math.round(rect[2]), hd = Math.round(rect[3]);
        size.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, wd);
        size.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, wd);
        size.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, hd);
        size.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, hd);
        try { view.updateAppWidgetSize(size, wd, hd, wd, hd); } catch (RuntimeException ignored) { }
    }

    /** Page call: choose the widget. Google Maps' widgets first, any widget if Maps is missing. */
    void choose() {
        act.runOnUiThread(new Runnable() {
            @Override public void run() {
                fail(null);
                final List<AppWidgetProviderInfo> maps = new ArrayList<>();
                for (AppWidgetProviderInfo p : mgr.getInstalledProviders()) {
                    if (MAPS_PKG.equals(p.provider.getPackageName())) maps.add(p);
                }
                if (maps.isEmpty()) {
                    if (installed(MAPS_PKG)) fail("This Google Maps version has no home-screen widget. Update Google Maps, or pick another app's widget.");
                    pickAny();
                    return;
                }
                if (maps.size() == 1) { bind(maps.get(0).provider); return; }
                String[] names = new String[maps.size() + 1];
                for (int i = 0; i < maps.size(); i++) names[i] = maps.get(i).loadLabel(act.getPackageManager());
                names[maps.size()] = "Another app's widget...";
                new AlertDialog.Builder(act).setTitle("Choose a Google Maps widget")
                        .setItems(names, (dlg, which) -> {
                            if (which < maps.size()) bind(maps.get(which).provider);
                            else pickAny();
                        }).show();
            }
        });
    }

    private void pickAny() {
        pendingId = host.allocateAppWidgetId();
        Intent pick = new Intent(AppWidgetManager.ACTION_APPWIDGET_PICK)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingId);
        try { act.startActivityForResult(pick, REQ_PICK); }
        catch (RuntimeException e) {
            host.deleteAppWidgetId(pendingId); pendingId = -1;
            fail("This head unit has no widget picker, and Google Maps offers no widget here.");
        }
    }

    private void bind(final ComponentName provider) {
        pendingId = host.allocateAppWidgetId();
        if (tryBind(provider)) { configure(); return; }
        // Not allowed yet. The head unit is rooted: grant this launcher the right to add widgets,
        // the same switch Android's "Allow this app to create widgets" dialog flips.
        fail("Asking for permission to show widgets...");
        new Thread(new Runnable() {
            @Override public void run() {
                Setup.su("appwidget grantbind --package " + act.getPackageName());
                act.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (pendingId < 0) return;
                        if (tryBind(provider)) { fail(null); configure(); return; }
                        askUser(provider);
                    }
                });
            }
        }, "widget-grant").start();
    }

    private boolean tryBind(ComponentName provider) {
        try { return mgr.bindAppWidgetIdIfAllowed(pendingId, provider); } catch (RuntimeException e) { return false; }
    }

    private void askUser(ComponentName provider) {
        // Android asks the driver once whether this app may show the widget.
        Intent ask = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingId)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider);
        try { act.startActivityForResult(ask, REQ_BIND); fail(null); }
        catch (RuntimeException e) {
            host.deleteAppWidgetId(pendingId); pendingId = -1;
            fail("Android would not let the launcher add the widget. Over ADB run: adb shell appwidget grantbind --package " + act.getPackageName() + " then tap Choose widget again.");
        }
    }

    private void configure() {
        AppWidgetProviderInfo info = mgr.getAppWidgetInfo(pendingId);
        if (info != null && info.configure != null) {
            Intent c = new Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                    .setComponent(info.configure)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingId);
            try { act.startActivityForResult(c, REQ_CONFIG); return; } catch (RuntimeException ignored) { }
        }
        done();
    }

    private void done() {
        int old = savedId();
        if (old >= 0 && old != pendingId) host.deleteAppWidgetId(old);
        prefs.edit().putInt("id", pendingId).apply();
        pendingId = -1;
        fail(null);
        publish();
        layout();
    }

    /** Returns true when the result was ours. */
    boolean onResult(int req, int result, Intent data) {
        if (req != REQ_BIND && req != REQ_CONFIG && req != REQ_PICK) return false;
        if (data != null) {
            int id = data.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1);
            if (id >= 0) pendingId = id;
        }
        if (pendingId < 0) return true;
        if (result != Activity.RESULT_OK) {
            if (req == REQ_BIND) fail("Widget not allowed. Tap Choose widget and pick Allow (tick Always).");
            host.deleteAppWidgetId(pendingId);
            pendingId = -1;
            return true;
        }
        if (req == REQ_CONFIG) done(); else configure();
        return true;
    }

    /** Page call: go back to the built-in map. */
    void forget() {
        act.runOnUiThread(new Runnable() {
            @Override public void run() {
                int id = savedId();
                if (id >= 0) host.deleteAppWidgetId(id);
                prefs.edit().remove("id").apply();
                if (view != null) { root.removeView(view); view = null; }
                publish();
            }
        });
    }
}

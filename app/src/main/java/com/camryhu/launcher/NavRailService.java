package com.camryhu.launcher;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.ImageButton;
import android.widget.LinearLayout;

/**
 * A fixed column of buttons on the side of the screen that stays visible in
 * every app, so you no longer need to swipe down for the hidden top bar.
 * Side, size, position and the buttons shown are set in "Side buttons"
 * (RailSettingsActivity); long-press any button to open it.
 *
 * Turn on:  adb shell settings put secure enabled_accessibility_services com.camryhu.launcher/com.camryhu.launcher.NavRailService
 *           adb shell settings put secure accessibility_enabled 1
 * Turn off: adb shell settings put secure enabled_accessibility_services ""
 */
public class NavRailService extends AccessibilityService
        implements SharedPreferences.OnSharedPreferenceChangeListener {

    static final String PREFS = "rail";
    /** Every button the rail can show, in default order. */
    static final String[] KEYS = {"back", "home", "recents", "apps", "music", "notify"};
    static final String[] LABELS = {"Back", "Home", "Recent apps", "All apps", "Music", "Quick panel"};
    static final String DEFAULT_BUTTONS = "back,home,recents,apps";

    private View rail;
    private SharedPreferences prefs;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    /** Width of the rail in pixels for the saved size, used for overscan too. */
    static int width(Context c) {
        int h = c.getResources().getDisplayMetrics().heightPixels;
        int size = prefs(c).getInt("size", 1);
        float f = size == 0 ? 0.09f : size == 2 ? 0.14f : 0.115f; // ~65 / 84 / 100 px at 720 px tall
        return Math.round(h * f);
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        Setup.allowInternalApis();
        // Steering wheel key learning was removed: drop anything learnt before so no button is taken over.
        PipKeys.prefs(this).edit().remove("code").remove("scan").remove("rawDev").remove("rawKey").remove("trigPkg").remove("trigCls").remove("canId").remove("canVal").apply();
        try { RawKeys.unwatch(); } catch (Exception ignored) { }
        // Head unit woke up (car started after sleeping): show this home screen.
        wake = new android.content.BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                long now = System.currentTimeMillis();
                if (now - lastWake < 60000) return;
                lastWake = now;
                Setup.showHomeAtStart(c);
            }
        };
        android.content.IntentFilter wf = new android.content.IntentFilter(Intent.ACTION_SCREEN_ON);
        wf.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(wake, wf);
        // Connected soon after the head unit started: the boot message may have come before this app was ready.
        if (android.os.SystemClock.elapsedRealtime() < 180000) Setup.showHomeAtStart(this);
        Cleaner.autoStart(this);
        prefs = prefs(this);
        prefs.registerOnSharedPreferenceChangeListener(this);
        build();
        doors = new DoorOverlay(this);
        doors.start();
    }

    private DoorOverlay doors;

    /** Every hardware key passes here first: the steering wheel button for Pip (PipKeys). */
    @Override
    protected boolean onKeyEvent(android.view.KeyEvent event) {
        try { return PipKeys.onKey(this, event); } catch (Exception e) { return false; }
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        if ("reserveState".equals(key)) return;
        build();
    }

    /** Space kept free for the rail (left, right) and the cut-off stock top bar (top, negative). */
    private static int[] applied = {-1, -1, -1};

    /** Height of the head unit's own top bar, in pixels: the driver's setting, else Android's own size. */
    static int stockBarPx(Context c) {
        int saved = prefs(c).getInt("barPx", 0);
        if (saved > 0) return saved;
        int id = android.content.res.Resources.getSystem().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? android.content.res.Resources.getSystem().getDimensionPixelSize(id) : 40;
    }

    static void reserve(final Context c, boolean on) {
        final SharedPreferences p = prefs(c);
        int w = width(c);
        boolean left = "left".equals(p.getString("side", "right"));
        boolean full = "full".equals(p.getString("place", "full"));
        // Only a full-height rail needs a strip of its own.
        final int l = on && full && left && p.getBoolean("reserve", true) ? w : 0;
        final int r = on && full && !left && p.getBoolean("reserve", true) ? w : 0;
        // "Remove the stock top bar": tell Android the screen starts above the glass, so the
        // head unit's own bar (with its back and home buttons) is drawn off-screen.
        final int t = p.getBoolean("cutBar", false) ? -stockBarPx(c) : 0;
        if (applied[0] == l && applied[1] == r && applied[2] == t) return;
        applied = new int[]{l, r, t};
        new Thread(new Runnable() {
            @Override public void run() {
                boolean ok = Setup.overscan(l, t, r, 0);
                try { Thread.sleep(800); } catch (InterruptedException ignored) { }
                if (l + r > 0) {
                    // Did apps really get narrower? Compare the app area with the whole screen.
                    android.view.Display d = ((WindowManager) c.getSystemService(WINDOW_SERVICE)).getDefaultDisplay();
                    android.graphics.Point app = new android.graphics.Point(), real = new android.graphics.Point();
                    d.getSize(app);
                    d.getRealSize(real);
                    ok = app.x <= real.x - (l + r) + 2;
                }
                p.edit().putString("reserveState", ok ? "ok" : "failed").apply();
            }
        }).start();
    }

    private void build() {
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (rail != null) { wm.removeView(rail); rail = null; }
        RAIL_SHOWN = false;
        reserve(this, prefs.getBoolean("on", true));
        if (!prefs.getBoolean("on", true)) return;

        String side = prefs.getString("side", "right");
        String place = prefs.getString("place", "full"); // full, top, center, bottom
        int w = width(this);
        int btn = Math.round(w * 0.86f);
        boolean full = "full".equals(place);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setBackgroundResource(full ? R.drawable.rail_bg : R.drawable.rail_bg_round);
        col.setPadding(0, w / 4, 0, w / 4);

        int count = 0;
        for (String k : prefs.getString("buttons", DEFAULT_BUTTONS).split(",")) {
            if (addButton(col, k.trim(), btn, full)) count++;
        }
        if (count == 0) return;

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                w, full ? WindowManager.LayoutParams.MATCH_PARENT : WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | 0x02000000 /* FLAG_LAYOUT_IN_OVERSCAN: sit in the strip kept free for us */,
                PixelFormat.TRANSLUCENT);
        int vert = "top".equals(place) ? Gravity.TOP : "bottom".equals(place) ? Gravity.BOTTOM
                : "center".equals(place) ? Gravity.CENTER_VERTICAL : Gravity.TOP;
        lp.gravity = ("left".equals(side) ? Gravity.START : Gravity.END) | vert;
        if (!full) lp.y = 0;
        wm.addView(col, lp);
        rail = col;
        final boolean onLeft = "left".equals(side);
        final WindowManager.LayoutParams flp = lp;
        col.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            int fixes;
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                v.post(new Runnable() { @Override public void run() { settle(onLeft, flp); } });
            }

            /** Keep the column flush with the screen edge (inside the strip kept free for it) and report where it is. */
            void settle(boolean left, WindowManager.LayoutParams p) {
                if (rail == null) return;
                int[] loc = new int[2];
                rail.getLocationOnScreen(loc);
                android.graphics.Point real = new android.graphics.Point();
                ((WindowManager) getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealSize(real);
                int gap = left ? loc[0] : real.x - (loc[0] + rail.getWidth());
                if (gap != 0 && fixes < 3) {
                    fixes++;
                    p.x -= gap; // a negative offset pushes it out to the edge
                    ((WindowManager) getSystemService(WINDOW_SERVICE)).updateViewLayout(rail, p);
                    return;
                }
                RAIL_RECT.set(loc[0], loc[1], loc[0] + rail.getWidth(), loc[1] + rail.getHeight());
                RAIL_SHOWN = true;
            }
        });
    }

    /** Where the column is on screen, for the home screen to keep clear of it. */
    static final android.graphics.Rect RAIL_RECT = new android.graphics.Rect();
    static volatile boolean RAIL_SHOWN;

    private boolean addButton(LinearLayout col, String key, int size, boolean stretch) {
        int icon;
        String label;
        final Runnable action;
        switch (key) {
            case "back": icon = R.drawable.rail_back; label = "Back";
                action = new Runnable() { @Override public void run() { performGlobalAction(GLOBAL_ACTION_BACK); } }; break;
            case "home": icon = R.drawable.rail_home; label = "Home";
                action = new Runnable() { @Override public void run() { performGlobalAction(GLOBAL_ACTION_HOME); } }; break;
            case "recents": icon = R.drawable.rail_recents; label = "Recent apps";
                action = new Runnable() { @Override public void run() { performGlobalAction(GLOBAL_ACTION_RECENTS); } }; break;
            case "notify": icon = R.drawable.rail_notify; label = "Quick panel";
                action = new Runnable() { @Override public void run() { openHeadUnitPanel(); } }; break;
            case "apps": icon = R.drawable.rail_apps; label = "All apps";
                action = new Runnable() { @Override public void run() { open(new Intent(NavRailService.this, AppsActivity.class)); } }; break;
            case "music": icon = R.drawable.rail_music; label = "Music";
                action = new Runnable() { @Override public void run() {
                    open(new Intent(NavRailService.this, MainActivity.class).putExtra("page", "Music"));
                } }; break;
            default: return false;
        }
        ImageButton b = new ImageButton(this);
        b.setImageResource(icon);
        b.setContentDescription(label);
        b.setBackgroundResource(R.drawable.rail_btn);
        b.setScaleType(ImageButton.ScaleType.CENTER_INSIDE);
        int pad = size / 4;
        b.setPadding(pad, pad, pad, pad);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { action.run(); }
        });
        b.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                open(new Intent(NavRailService.this, RailSettingsActivity.class));
                return true;
            }
        });
        LinearLayout.LayoutParams p = stretch
                ? new LinearLayout.LayoutParams(size, 0, 1f)
                : new LinearLayout.LayoutParams(size, size);
        if (!stretch) p.setMargins(0, size / 8, 0, size / 8);
        col.addView(b, p);
        return true;
    }

    /**
     * Opens the head unit's own pull-down panel (Wi-Fi, Bluetooth, brightness...)
     * the way a finger does: a swipe down from the top edge. Android's own
     * "notifications" action would open the plain Android panel instead.
     */
    private void openHeadUnitPanel() {
        final android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        final Runnable swipe = new Runnable() {
            @Override public void run() {
                android.graphics.Path path = new android.graphics.Path();
                float x = dm.widthPixels / 2f;
                path.moveTo(x, 2);
                path.lineTo(x, dm.heightPixels * 0.6f);
                android.accessibilityservice.GestureDescription g = new android.accessibilityservice.GestureDescription.Builder()
                        .addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 260))
                        .build();
                if (!dispatchGesture(g, null, null)) performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
            }
        };
        swipe.run();
        // With the stock bar hidden, the first swipe only shows the bar; the second opens the panel.
        if (Setup.stockBarHidden(this)) new android.os.Handler().postDelayed(swipe, 450);
    }

    private void open(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }

    private long lastBounce;

    /**
     * Some head unit apps open the old home screen (com.spd.home) themselves,
     * e.g. on Back. When that happens, come back to this one instead.
     */
    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkg = event.getPackageName();
        if (pkg == null) return;
        String p = pkg.toString();
        String cls = event.getClassName() == null ? "" : event.getClassName().toString();
        boolean mine = p.equals(getPackageName()) || p.equals("com.android.systemui") || p.equals("android") || cls.startsWith("android.widget") || cls.startsWith("android.app.Dialog");
        // Learning the steering wheel button by the app it opens.
        WindowLearner wl = windowLearn;
        if (wl != null && !mine && !OLD_HOME.equals(p)) { windowLearn = null; wl.opened(p, cls); return; }
        // The learnt button opened its app: show Pip instead.
        SharedPreferences kp = PipKeys.prefs(this);
        String trig = kp.getString("trigPkg", null);
        if (trig != null && trig.equals(p) && !mine) {
            String tc = kp.getString("trigCls", "");
            if (tc.isEmpty() || tc.equals(cls) || !cls.contains(".")) {
                long now = System.currentTimeMillis();
                if (now - lastTrig > 1500) { lastTrig = now; performGlobalAction(GLOBAL_ACTION_BACK); PipKeys.open(this, "button"); }
                return;
            }
        }
        if (!mine) Setup.topPkg = p;
        if (!p.equals(getPackageName()) && !OLD_HOME.equals(p) && !p.equals("com.android.systemui") && event.getClassName() != null
                && !event.getClassName().toString().startsWith("android.widget")) Setup.lastUserApp = System.currentTimeMillis();
        if (!OLD_HOME.equals(p)) return;
        if (!prefs(this).getBoolean("ownHome", true)) return;
        long now = System.currentTimeMillis();
        if (now - lastBounce < 1500) return;
        lastBounce = now;
        Intent i = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .putExtra("keepPage", true);
        startActivity(i);
    }

    static final String OLD_HOME = "com.spd.home";
    interface WindowLearner { void opened(String pkg, String cls); }
    static volatile WindowLearner windowLearn;
    private static long lastTrig;
    private android.content.BroadcastReceiver wake;
    private static long lastWake;

    @Override public void onInterrupt() { }

    @Override
    public void onDestroy() {
        if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(this);
        if (wake != null) { try { unregisterReceiver(wake); } catch (Exception ignored) { } wake = null; }
        if (doors != null) doors.stop();
        reserve(this, false);
        if (rail != null) ((WindowManager) getSystemService(WINDOW_SERVICE)).removeView(rail);
        rail = null;
        RAIL_SHOWN = false;
        super.onDestroy();
    }
}

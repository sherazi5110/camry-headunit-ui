package com.camryhu.launcher;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.ImageButton;
import android.widget.LinearLayout;

/**
 * A fixed column of buttons on the right edge of the screen (Back, Home,
 * Recent apps, All apps) that stays visible in every app, so you no longer
 * need to swipe down for the hidden top bar.
 *
 * Turn on:  adb shell settings put secure enabled_accessibility_services com.camryhu.launcher/com.camryhu.launcher.NavRailService
 *           adb shell settings put secure accessibility_enabled 1
 * Turn off: adb shell settings put secure enabled_accessibility_services ""
 */
public class NavRailService extends AccessibilityService {
    private View rail;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        int h = getResources().getDisplayMetrics().heightPixels;
        int w = Math.round(h * 0.115f); // about 84 px on a 720 px tall screen
        int btn = Math.round(w * 0.86f);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setBackgroundResource(R.drawable.rail_bg);
        col.setPadding(0, w / 4, 0, w / 4);

        add(col, R.drawable.rail_back, "Back", btn, new Runnable() {
            @Override public void run() { performGlobalAction(GLOBAL_ACTION_BACK); }
        });
        add(col, R.drawable.rail_home, "Home", btn, new Runnable() {
            @Override public void run() { performGlobalAction(GLOBAL_ACTION_HOME); }
        });
        add(col, R.drawable.rail_recents, "Recent apps", btn, new Runnable() {
            @Override public void run() { performGlobalAction(GLOBAL_ACTION_RECENTS); }
        });
        add(col, R.drawable.rail_apps, "All apps", btn, new Runnable() {
            @Override public void run() {
                Intent i = new Intent(NavRailService.this, AppsActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            }
        });

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                w, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.END | Gravity.TOP;
        wm.addView(col, lp);
        rail = col;
    }

    private void add(LinearLayout col, int icon, String label, int size, final Runnable action) {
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
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(size, 0, 1f);
        col.addView(b, p);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override public void onInterrupt() { }

    @Override
    public void onDestroy() {
        if (rail != null) ((WindowManager) getSystemService(WINDOW_SERVICE)).removeView(rail);
        rail = null;
        super.onDestroy();
    }
}

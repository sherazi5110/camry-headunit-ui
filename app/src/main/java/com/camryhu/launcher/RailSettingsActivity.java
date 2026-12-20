package com.camryhu.launcher;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** "Side buttons" settings: side, size, position and which buttons show, in what order. */
public class RailSettingsActivity extends Activity {
    private SharedPreferences prefs;
    private LinearLayout root;
    private TextView result;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = NavRailService.prefs(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(8, 14, 34));
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(32), dp(20), dp(120), dp(32));
        scroll.addView(root);

        TextView title = text("Side buttons", 28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);
        root.addView(text("Long-press any side button to come back here.", 15));

        boolean enabled = serviceEnabled();
        section(enabled ? "Status: turned on" : "Status: turned off in Accessibility");
        if (!enabled) {
            root.addView(text("Turn on \"" + getString(R.string.nav_rail) + "\" in Accessibility, or run:\n"
                    + "adb shell settings put secure enabled_accessibility_services com.camryhu.launcher/com.camryhu.launcher.NavRailService\n"
                    + "adb shell settings put secure accessibility_enabled 1", 14));
            root.addView(button("Open Accessibility settings", new Runnable() {
                @Override public void run() {
                    try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception ignored) { }
                }
            }));
        }
        CheckBox show = check("Show side buttons", prefs.getBoolean("on", true));
        show.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) { prefs.edit().putBoolean("on", on).apply(); }
        });
        root.addView(show);

        section("Side of the screen");
        choice("side", "right", new String[]{"left", "right"}, new String[]{"Left", "Right"});

        section("Size");
        choiceInt("size", 1, new String[]{"Small", "Medium", "Large"});

        section("Position");
        choice("place", "full", new String[]{"full", "top", "center", "bottom"},
                new String[]{"Full height", "Top", "Middle", "Bottom"});

        section("Buttons (tick to show, arrows to reorder)");
        final List<String> order = new ArrayList<>(Arrays.asList(
                prefs.getString("buttons", NavRailService.DEFAULT_BUTTONS).split(",")));
        List<String> all = new ArrayList<>(order);
        for (String k : NavRailService.KEYS) if (!all.contains(k)) all.add(k);
        for (int i = 0; i < all.size(); i++) {
            final String key = all.get(i);
            final int pos = i;
            final List<String> list = all;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            CheckBox cb = check(label(key), order.contains(key));
            cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton c, boolean on) {
                    if (on && !order.contains(key)) order.add(key);
                    if (!on) order.remove(key);
                    saveOrder(list, order);
                }
            });
            row.addView(cb, new LinearLayout.LayoutParams(dp(300), -2));
            row.addView(small("▲", new Runnable() { @Override public void run() { move(list, order, pos, -1); } }));
            row.addView(small("▼", new Runnable() { @Override public void run() { move(list, order, pos, 1); } }));
            root.addView(row);
        }

        section("Keep apps clear of the buttons");
        root.addView(text("Shrinks the screen area other apps use, so nothing sits under the buttons. "
                + "Uses root (the head unit may ask to allow it).", 14));
        LinearLayout r = new LinearLayout(this);
        r.addView(button("Make room", new Runnable() { @Override public void run() { overscan(true); } }));
        r.addView(button("Undo", new Runnable() { @Override public void run() { overscan(false); } }));
        root.addView(r);

        section("Head unit's own top bar");
        root.addView(text("Hide the stock top bar so it only appears when you swipe down from the top edge.", 14));
        LinearLayout r2 = new LinearLayout(this);
        r2.addView(button("Hide stock bar", new Runnable() { @Override public void run() {
            su("settings put global policy_control immersive.full=*");
        } }));
        r2.addView(button("Show stock bar", new Runnable() { @Override public void run() {
            su("settings put global policy_control null");
        } }));
        root.addView(r2);

        result = text("", 14);
        result.setTextColor(Color.rgb(140, 200, 255));
        root.addView(result);
        setContentView(scroll);
    }

    private void overscan(boolean on) {
        int w = NavRailService.width(this);
        boolean left = "left".equals(prefs.getString("side", "right"));
        String cmd = !on ? "wm overscan reset"
                : left ? "wm overscan " + w + ",0,0,0" : "wm overscan 0,0," + w + ",0";
        su(cmd);
    }

    /** Runs a shell command as root; shows the adb command if root is refused. */
    private void su(final String cmd) {
        result.setText("Running: " + cmd);
        new Thread(new Runnable() {
            @Override public void run() {
                String msg;
                try {
                    Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                    int code = p.waitFor();
                    msg = code == 0 ? "Done: " + cmd
                            : "Root was refused. From your computer run:\nadb shell " + cmd;
                } catch (Exception e) {
                    msg = "Root is not available to this app. From your computer run:\nadb shell " + cmd;
                }
                final String m = msg;
                runOnUiThread(new Runnable() { @Override public void run() { result.setText(m); } });
            }
        }).start();
    }

    private void move(List<String> all, List<String> order, int pos, int dir) {
        int to = pos + dir;
        if (to < 0 || to >= all.size()) return;
        String k = all.remove(pos);
        all.add(to, k);
        saveOrder(all, order);
        render();
    }

    private void saveOrder(List<String> all, List<String> shown) {
        StringBuilder sb = new StringBuilder();
        for (String k : all) if (shown.contains(k)) sb.append(sb.length() > 0 ? "," : "").append(k);
        prefs.edit().putString("buttons", sb.toString()).apply();
    }

    private String label(String key) {
        for (int i = 0; i < NavRailService.KEYS.length; i++) if (NavRailService.KEYS[i].equals(key)) return NavRailService.LABELS[i];
        return key;
    }

    private void choice(final String key, String def, final String[] values, String[] labels) {
        String cur = prefs.getString(key, def);
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < values.length; i++) {
            final String v = values[i];
            Button b = button(labels[i], new Runnable() { @Override public void run() {
                prefs.edit().putString(key, v).apply(); render();
            } });
            if (v.equals(cur)) b.setBackgroundColor(Color.rgb(46, 110, 220));
            row.addView(b);
        }
        root.addView(row);
    }

    private void choiceInt(final String key, int def, String[] labels) {
        int cur = prefs.getInt(key, def);
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < labels.length; i++) {
            final int v = i;
            Button b = button(labels[i], new Runnable() { @Override public void run() {
                prefs.edit().putInt(key, v).apply(); render();
            } });
            if (v == cur) b.setBackgroundColor(Color.rgb(46, 110, 220));
            row.addView(b);
        }
        root.addView(row);
    }

    private boolean serviceEnabled() {
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(getPackageName() + "/");
    }

    private void section(String s) {
        TextView t = text(s, 18);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(22), 0, dp(6));
        root.addView(t);
    }

    private TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(Color.rgb(220, 230, 250));
        return t;
    }

    private CheckBox check(String s, boolean on) {
        CheckBox c = new CheckBox(this);
        c.setText(s);
        c.setTextSize(17);
        c.setTextColor(Color.WHITE);
        c.setChecked(on);
        c.setMinHeight(dp(52));
        return c;
    }

    private Button button(String s, final Runnable r) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.rgb(28, 40, 72));
        b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { r.run(); } });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(52));
        p.setMargins(0, dp(4), dp(10), dp(4));
        b.setLayoutParams(p);
        b.setPadding(dp(20), 0, dp(20), 0);
        return b;
    }

    private Button small(String s, Runnable r) {
        Button b = button(s, r);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(60), dp(48)));
        ((LinearLayout.LayoutParams) b.getLayoutParams()).setMargins(dp(6), 0, 0, 0);
        return b;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

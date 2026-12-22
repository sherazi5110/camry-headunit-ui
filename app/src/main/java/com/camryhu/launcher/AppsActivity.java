package com.camryhu.launcher;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Plain app drawer, plus the car data log as the first tile. */
public class AppsActivity extends Activity {
    static final String EXTRA_PICK_SLOT = "pickSlot";
    /** Pick an app to add at the end of the home dock. */
    static final int PICK_DOCK = 99;
    private int pickSlot;
    private static final class Item {
        String label, pkg, cls;
        Drawable icon;
        boolean off; // turned off; tap to turn back on
    }

    private final List<Item> items = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        pickSlot = getIntent().getIntExtra(EXTRA_PICK_SLOT, 0);
        if (pickSlot > 0) setTitle("Choose an app to add to the dock");
        final PackageManager pm = getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
            if (getPackageName().equals(ri.activityInfo.packageName)) continue;
            Item it = new Item();
            it.label = String.valueOf(ri.loadLabel(pm));
            // Two Settings apps: the head unit's own one is the one to use (its Wi-Fi connects).
            if ("com.android.settings".equals(ri.activityInfo.packageName)) it.label = "Android settings (advanced)";
            else if ("com.spd.spdsettings".equals(ri.activityInfo.packageName)) it.label = "Settings";
            it.pkg = ri.activityInfo.packageName;
            it.cls = ri.activityInfo.name;
            it.icon = ri.loadIcon(pm);
            items.add(it);
        }
        Collections.sort(items, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        if (pickSlot == 0) {
            // Apps that were turned off, last, so they can be turned back on.
            List<Item> offList = new ArrayList<>();
            for (android.content.pm.ApplicationInfo ai : pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)) {
                if (ai.enabled || pm.getLaunchIntentForPackage(ai.packageName) != null) continue;
                Intent li = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(ai.packageName);
                if (pm.queryIntentActivities(li, PackageManager.MATCH_DISABLED_COMPONENTS).isEmpty()) continue;
                Item it = new Item();
                it.label = ai.loadLabel(pm) + " (off)";
                it.pkg = ai.packageName;
                it.off = true;
                it.icon = ai.loadIcon(pm);
                it.icon.mutate().setAlpha(90);
                offList.add(it);
            }
            items.addAll(offList);
        }
        Item log = new Item();
        log.label = "Car data log";
        log.icon = getDrawable(android.R.drawable.ic_menu_info_details);
        Item rail = new Item();
        rail.label = "HU setup";
        rail.cls = "rail";
        rail.icon = getDrawable(R.drawable.rail_apps);
        Item lights = new Item();
        lights.label = "Ambient lights";
        lights.cls = "lights";
        lights.icon = getDrawable(android.R.drawable.ic_menu_view);
        Item clean = new Item();
        clean.label = "Free memory";
        clean.cls = "clean";
        clean.icon = getDrawable(android.R.drawable.ic_menu_delete);
        if (pickSlot == 0) { items.add(0, rail); items.add(0, log); items.add(0, clean); items.add(0, lights); }

        GridView grid = new GridView(this);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(168));
        grid.setVerticalSpacing(dp(14));
        grid.setHorizontalSpacing(dp(14));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setPadding(dp(24), dp(8), dp(24), dp(24));
        grid.setClipToPadding(false);
        grid.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Object getItem(int p) { return items.get(p); }
            @Override public long getItemId(int p) { return p; }

            @Override
            public View getView(int p, View v, ViewGroup parent) {
                Item it = items.get(p);
                boolean tool = it.pkg == null || "rail".equals(it.cls) || "lights".equals(it.cls) || "clean".equals(it.cls);
                LinearLayout box = new LinearLayout(AppsActivity.this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setGravity(Gravity.CENTER);
                box.setPadding(dp(10), dp(16), dp(10), dp(14));
                box.setMinimumHeight(dp(150));
                android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
                bg.setCornerRadius(dp(18));
                bg.setColor(tool ? Color.argb(46, 224, 24, 45) : Color.rgb(22, 23, 27));
                bg.setStroke(dp(1), tool ? Color.argb(110, 224, 24, 45) : Color.rgb(44, 47, 54));
                android.graphics.drawable.GradientDrawable pressed = new android.graphics.drawable.GradientDrawable();
                pressed.setCornerRadius(dp(18));
                pressed.setColor(Color.rgb(40, 42, 48));
                pressed.setStroke(dp(1), Color.rgb(224, 24, 45));
                android.graphics.drawable.StateListDrawable st = new android.graphics.drawable.StateListDrawable();
                st.addState(new int[]{android.R.attr.state_pressed}, pressed);
                st.addState(new int[]{}, bg);
                box.setBackground(st);
                ImageView img = new ImageView(AppsActivity.this);
                img.setImageDrawable(it.icon);
                if (tool && it.pkg == null) img.setColorFilter(Color.WHITE);
                box.addView(img, new LinearLayout.LayoutParams(dp(64), dp(64)));
                TextView t = new TextView(AppsActivity.this);
                t.setText(it.label);
                t.setTextColor(it.off ? Color.rgb(120, 124, 132) : Color.rgb(242, 243, 245));
                t.setTextSize(15);
                t.setPadding(0, dp(10), 0, 0);
                t.setGravity(Gravity.CENTER);
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                box.addView(t);
                return box;
            }
        });
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int p, long id) {
                Item it = items.get(p);
                if (it.off) {
                    confirmSwitch(it, true);
                } else if (pickSlot > 0 && it.pkg != null) {
                    if (pickSlot == PICK_DOCK) Dock.add(AppsActivity.this, it.pkg + "/" + it.cls);
                    else CustomApps.set(AppsActivity.this, pickSlot, it.pkg + "/" + it.cls);
                    finish();
                } else if ("lights".equals(it.cls)) {
                    startActivity(new Intent(AppsActivity.this, MainActivity.class).putExtra("page", "Ambient"));
                    finish();
                } else if ("clean".equals(it.cls)) {
                    Cleaner.run(AppsActivity.this);
                    android.widget.Toast.makeText(AppsActivity.this, "Closing background apps...", android.widget.Toast.LENGTH_SHORT).show();
                    view.postDelayed(new Runnable() { @Override public void run() { recreate(); } }, 3000);
                } else if ("rail".equals(it.cls)) {
                    startActivity(new Intent(AppsActivity.this, RailSettingsActivity.class));
                } else if (it.pkg == null) {
                    startActivity(new Intent(AppsActivity.this, CarLogActivity.class));
                } else {
                    Apps.launch(AppsActivity.this, it.pkg + "/" + it.cls);
                }
            }
        });
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int p, long id) {
                final Item it = items.get(p);
                if (it.pkg == null || pickSlot > 0) return false;
                if (it.off) { confirmSwitch(it, true); return true; }
                new android.app.AlertDialog.Builder(AppsActivity.this)
                        .setTitle(it.label)
                        .setItems(new String[]{"App info", "Turn off this app"}, new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface d, int which) {
                                if (which == 0) {
                                    try {
                                        startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                android.net.Uri.parse("package:" + it.pkg)));
                                    } catch (Exception e) {
                                        android.widget.Toast.makeText(AppsActivity.this, "App info is not available on this head unit", android.widget.Toast.LENGTH_LONG).show();
                                    }
                                } else {
                                    confirmSwitch(it, false);
                                }
                            }
                        }).show();
                return true;
            }
        });
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(12, 13, 16));
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(24), dp(14), dp(24), dp(14));
        TextView back = new TextView(this);
        back.setText("\u2039");
        back.setTextSize(30);
        back.setTextColor(Color.WHITE);
        back.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable bb = new android.graphics.drawable.GradientDrawable();
        bb.setCornerRadius(dp(12));
        bb.setColor(Color.rgb(22, 23, 27));
        bb.setStroke(dp(1), Color.rgb(44, 47, 54));
        back.setBackground(bb);
        back.setContentDescription("Back");
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        bar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = new TextView(this);
        title.setText(pickSlot > 0 ? "Choose an app to add to the dock" : "Apps");
        title.setTextSize(24);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.WHITE);
        title.setPadding(dp(16), 0, 0, 0);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView hint = new TextView(this);
        hint.setText(pickSlot > 0 ? "" : "Hold an app for more options");
        hint.setTextSize(14);
        hint.setTextColor(Color.rgb(154, 158, 168));
        bar.addView(hint);
        root.addView(bar);
        View line = new View(this);
        line.setBackgroundColor(Color.rgb(44, 47, 54));
        root.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
        View gap = new View(this);
        root.addView(gap, new LinearLayout.LayoutParams(-1, dp(16)));
        root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** Parts of the head unit that must keep running: car data, top bar, sound, Bluetooth, cameras, theme switcher. */
    private static final String[] PROTECTED = {"com.spd.carinfo", "com.spd.systemui", "com.android.systemui", "com.spd.media",
            "com.spd.bt", "com.spd.bluetooth", "com.spd.avm", "com.spd.dvr", "com.spd.home", "com.spd.uiswitcher",
            "com.spd.spdsettings", "com.android.settings", "com.spd.keylearn", "com.spd.iot", "com.txznet", "com.android", "android"};

    static boolean isProtected(String pkg) {
        for (String p : PROTECTED) if (pkg.equals(p) || pkg.startsWith(p + ".")) return true;
        return pkg.contains("launcher") || pkg.contains("inputmethod") || pkg.contains("carinfo");
    }

    /** Turns an app off (it disappears, nothing is deleted) or back on, with root. */
    private void confirmSwitch(final Item it, final boolean on) {
        if (!on && isProtected(it.pkg)) {
            new android.app.AlertDialog.Builder(this).setTitle(it.label)
                    .setMessage("This app is part of the head unit (car data, sound, Bluetooth, cameras or the system), so it can't be turned off here.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        final String cmd = (on ? "pm enable " : "pm disable-user --user 0 ") + it.pkg;
        new android.app.AlertDialog.Builder(this)
                .setTitle(on ? "Turn " + it.label.replace(" (off)", "") + " back on?" : "Turn off " + it.label + "?")
                .setMessage(on ? "It will show in the app list again."
                        : "It disappears from the app lists and stops running. Nothing is deleted: it stays at the end of this list as (off), and you can turn it back on there.")
                .setPositiveButton(on ? "Turn on" : "Turn off", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        new Thread(new Runnable() { @Override public void run() {
                            final boolean ok = Setup.su(cmd);
                            runOnUiThread(new Runnable() { @Override public void run() {
                                if (ok) recreate();
                                else new android.app.AlertDialog.Builder(AppsActivity.this).setTitle("Root was refused")
                                        .setMessage("Run this from your computer instead:\n\nadb shell " + cmd)
                                        .setPositiveButton("OK", null).show();
                            } });
                        } }).start();
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }
}

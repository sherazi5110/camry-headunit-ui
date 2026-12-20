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
        if (pickSlot > 0) setTitle("Choose an app for the dock");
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
        if (pickSlot == 0) { items.add(0, rail); items.add(0, log); }

        GridView grid = new GridView(this);
        grid.setBackgroundColor(Color.rgb(8, 14, 34));
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(150));
        grid.setVerticalSpacing(dp(12));
        grid.setPadding(dp(24), dp(24), dp(24), dp(24));
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Object getItem(int p) { return items.get(p); }
            @Override public long getItemId(int p) { return p; }

            @Override
            public View getView(int p, View v, ViewGroup parent) {
                LinearLayout box = new LinearLayout(AppsActivity.this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setGravity(Gravity.CENTER_HORIZONTAL);
                box.setPadding(0, dp(8), 0, dp(8));
                ImageView img = new ImageView(AppsActivity.this);
                img.setImageDrawable(items.get(p).icon);
                box.addView(img, new LinearLayout.LayoutParams(dp(72), dp(72)));
                TextView t = new TextView(AppsActivity.this);
                t.setText(items.get(p).label);
                t.setTextColor(Color.WHITE);
                t.setTextSize(16);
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
                    CustomApps.set(AppsActivity.this, pickSlot, it.pkg + "/" + it.cls);
                    finish();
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
        setContentView(grid);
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

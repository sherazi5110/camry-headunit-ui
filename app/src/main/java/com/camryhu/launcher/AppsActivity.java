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
        int cat;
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
            it.icon = RoundIcon.drawable(this, RoundIcon.of(ri.loadIcon(pm), dp(72)));
            it.cat = category(it.pkg, it.label, ri.activityInfo.applicationInfo);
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
                it.icon = RoundIcon.drawable(this, RoundIcon.of(ai.loadIcon(pm), dp(72)));
                it.icon.setAlpha(90);
                it.cat = CAT_OFF;
                offList.add(it);
            }
            items.addAll(offList);
        }
        Item log = new Item();
        log.label = "Car data log";
        log.icon = RoundIcon.drawable(this, RoundIcon.tool(this, android.R.drawable.ic_menu_info_details, Color.rgb(96, 165, 250), Color.rgb(29, 78, 216), dp(72)));
        Item rail = new Item();
        rail.label = "HU setup";
        rail.cls = "rail";
        rail.icon = RoundIcon.drawable(this, RoundIcon.tool(this, R.drawable.rail_apps, Color.rgb(255, 77, 94), Color.rgb(192, 16, 31), dp(72)));
        Item lights = new Item();
        lights.label = "Ambient lights";
        lights.cls = "lights";
        lights.icon = RoundIcon.drawable(this, RoundIcon.tool(this, android.R.drawable.ic_menu_view, Color.rgb(192, 132, 252), Color.rgb(126, 34, 206), dp(72)));
        Item buddy = new Item();
        buddy.label = "AI buddy";
        buddy.cls = "buddy";
        buddy.icon = RoundIcon.drawable(this, RoundIcon.tool(this, android.R.drawable.ic_btn_speak_now, Color.rgb(34, 211, 238), Color.rgb(14, 116, 144), dp(72)));
        Item clean = new Item();
        clean.label = "Free memory";
        clean.cls = "clean";
        clean.icon = RoundIcon.drawable(this, RoundIcon.tool(this, android.R.drawable.ic_menu_delete, Color.rgb(251, 191, 36), Color.rgb(180, 83, 9), dp(72)));
        log.cat = rail.cat = lights.cat = clean.cat = buddy.cat = CAT_CAR;
        if (pickSlot == 0) { items.add(0, rail); items.add(0, log); items.add(0, clean); items.add(0, buddy); items.add(0, lights); }

        // Sections, in this order; empty ones are left out.
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(24), 0, dp(24), dp(28));
        int cols = Math.max(4, (getResources().getDisplayMetrics().widthPixels - dp(48)) / dp(150));
        for (int cat = 0; cat < CATS.length; cat++) {
            List<Item> in = new ArrayList<>();
            for (Item it : items) if (it.cat == cat) in.add(it);
            if (in.isEmpty()) continue;
            LinearLayout head = new LinearLayout(this);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setPadding(dp(4), dp(18), 0, dp(10));
            View dot = new View(this);
            android.graphics.drawable.GradientDrawable dd = new android.graphics.drawable.GradientDrawable();
            dd.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            dd.setColor(CAT_COLORS[cat]);
            dot.setBackground(dd);
            head.addView(dot, new LinearLayout.LayoutParams(dp(10), dp(10)));
            TextView h = new TextView(this);
            h.setText(CATS[cat]);
            h.setTextSize(17);
            h.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            h.setTextColor(Color.rgb(242, 243, 245));
            h.setPadding(dp(10), 0, dp(10), 0);
            head.addView(h);
            TextView n = new TextView(this);
            n.setText(String.valueOf(in.size()));
            n.setTextSize(13);
            n.setTextColor(Color.rgb(154, 158, 168));
            head.addView(n);
            list.addView(head);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(8), dp(8), dp(8), dp(8));
            android.graphics.drawable.GradientDrawable cb = new android.graphics.drawable.GradientDrawable();
            cb.setCornerRadius(dp(22));
            cb.setColor(Color.argb(200, 20, 21, 25));
            cb.setStroke(dp(1), Color.rgb(40, 43, 50));
            card.setBackground(cb);
            LinearLayout row = null;
            for (int i = 0; i < in.size(); i++) {
                if (i % cols == 0) {
                    row = new LinearLayout(this);
                    card.addView(row);
                }
                row.addView(tile(in.get(i)), new LinearLayout.LayoutParams(0, -2, 1));
            }
            for (int i = in.size() % cols; i > 0 && i < cols; i++) row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            list.addView(card);
        }
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(list);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(wallpaper());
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
        hint.setText(pickSlot > 0 ? "Tap an app to add it" : "Hold an app for more options");
        hint.setTextSize(14);
        hint.setTextColor(Color.rgb(154, 158, 168));
        bar.addView(hint);
        root.addView(bar);
        View line = new View(this);
        line.setBackgroundColor(Color.rgb(44, 47, 54));
        root.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    private static final String[] CATS = {"Car", "Music and video", "Maps and driving", "Phone and messages", "Internet",
            "Tools", "Settings and system", "Other apps", "Turned off"};
    private static final int[] CAT_COLORS = {Color.rgb(255, 77, 94), Color.rgb(255, 154, 61), Color.rgb(56, 189, 248),
            Color.rgb(74, 222, 128), Color.rgb(96, 165, 250), Color.rgb(251, 191, 36), Color.rgb(148, 163, 184),
            Color.rgb(192, 132, 252), Color.rgb(100, 104, 112)};
    private static final int CAT_CAR = 0, CAT_OFF = 8;

    private static boolean has(String s, String... words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    /** Which section an app goes in: by its package name and label, then by the category the app declares. */
    static int category(String pkg, String label, android.content.pm.ApplicationInfo ai) {
        String k = (pkg + " " + label).toLowerCase(java.util.Locale.ROOT);
        if (has(k, "carinfo", "avm", "dvr", "camera360", "keylearn", "aircondition", "tpms", "obd", "torque", "carlink", "carplay", "android auto", "zlink", "vehicle", "canbus", "spd.car")) return 0;
        if (has(k, "music", "media", "radio", " fm", ".fm", "spotify", "youtube", "newpipe", "metrolist", "musify", "player", "video", "podcast", "audio", "vlc", "deezer", "tidal", "soundcloud", "netflix")) return 1;
        if (has(k, "maps", "navi", "waze", "gps", "here.", "sygic", "osmand", "petrol", "fuel", "speedcam", "traffic")) return 2;
        if (has(k, "phone", "dial", "contact", "bluetooth", ".bt", "mms", "messag", "sms", "whatsapp", "telegram", "signal", "messenger")) return 3;
        if (has(k, "browser", "chrome", "firefox", "opera", "facebook", "instagram", "twitter", "reddit", "news", "mail", "weather")) return 4;
        if (has(k, "settings", "system", "launcher", "update", "store", "vending", "installer", "file", "manager", "inputmethod", "keyboard", "permission", "magisk", "root")) return 6;
        if (has(k, "clock", "calculator", "calendar", "gallery", "photo", "camera", "recorder", "notes", "explorer", "download")) return 5;
        if (ai != null) {
            switch (ai.category) {
                case android.content.pm.ApplicationInfo.CATEGORY_AUDIO:
                case android.content.pm.ApplicationInfo.CATEGORY_VIDEO: return 1;
                case android.content.pm.ApplicationInfo.CATEGORY_MAPS: return 2;
                case android.content.pm.ApplicationInfo.CATEGORY_SOCIAL:
                case android.content.pm.ApplicationInfo.CATEGORY_NEWS: return 4;
                case android.content.pm.ApplicationInfo.CATEGORY_IMAGE:
                case android.content.pm.ApplicationInfo.CATEGORY_PRODUCTIVITY: return 5;
                default: break;
            }
            if ((ai.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0 && pkg.startsWith("com.spd")) return 0;
        }
        return 7;
    }

    /** The red-and-black wallpaper, darkened, behind the list. */
    private Drawable wallpaper() {
        try {
            Drawable w = getDrawable(R.raw.gr_wallpaper);
            if (w != null) {
                Drawable shade = new android.graphics.drawable.ColorDrawable(Color.argb(140, 8, 9, 11));
                return new android.graphics.drawable.LayerDrawable(new Drawable[]{w, shade});
            }
        } catch (Exception ignored) { }
        return new android.graphics.drawable.ColorDrawable(Color.rgb(12, 13, 16));
    }

    /** One app: round icon over its name. Tap opens it, hold for options. */
    private View tile(final Item it) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(6), dp(14), dp(6), dp(12));
        android.graphics.drawable.GradientDrawable pressed = new android.graphics.drawable.GradientDrawable();
        pressed.setCornerRadius(dp(18));
        pressed.setColor(Color.rgb(40, 42, 48));
        android.graphics.drawable.StateListDrawable st = new android.graphics.drawable.StateListDrawable();
        st.addState(new int[]{android.R.attr.state_pressed}, pressed);
        st.addState(new int[]{}, new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        box.setBackground(st);
        ImageView img = new ImageView(this);
        img.setImageDrawable(it.icon);
        img.setElevation(dp(4));
        img.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) { o.setOval(0, 0, v.getWidth(), v.getHeight()); }
        });
        box.addView(img, new LinearLayout.LayoutParams(dp(72), dp(72)));
        TextView t = new TextView(this);
        t.setText(it.label);
        t.setTextColor(it.off ? Color.rgb(120, 124, 132) : Color.rgb(242, 243, 245));
        t.setTextSize(14);
        t.setPadding(0, dp(10), 0, 0);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        box.addView(t);
        box.setContentDescription(it.label);
        box.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { open(it, v); } });
        box.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { return hold(it); } });
        return box;
    }

    private void open(Item it, View view) {
        if (it.off) {
            confirmSwitch(it, true);
        } else if (pickSlot > 0 && it.pkg != null) {
            if (pickSlot == PICK_DOCK) Dock.add(this, it.pkg + "/" + it.cls);
            else CustomApps.set(this, pickSlot, it.pkg + "/" + it.cls);
            finish();
        } else if ("lights".equals(it.cls)) {
            startActivity(new Intent(this, MainActivity.class).putExtra("page", "Ambient"));
            finish();
        } else if ("buddy".equals(it.cls)) {
            startActivity(new Intent(this, MainActivity.class).putExtra("page", "Buddy"));
            finish();
        } else if ("clean".equals(it.cls)) {
            Cleaner.run(this);
            android.widget.Toast.makeText(this, "Closing background apps...", android.widget.Toast.LENGTH_SHORT).show();
            view.postDelayed(new Runnable() { @Override public void run() { recreate(); } }, 3000);
        } else if ("rail".equals(it.cls)) {
            startActivity(new Intent(this, RailSettingsActivity.class));
        } else if (it.pkg == null) {
            startActivity(new Intent(this, CarLogActivity.class));
        } else {
            Apps.launch(this, it.pkg + "/" + it.cls);
        }
    }

    private boolean hold(final Item it) {
        if (it.pkg == null || pickSlot > 0) return false;
        if (it.off) { confirmSwitch(it, true); return true; }
        new android.app.AlertDialog.Builder(this)
                .setTitle(it.label)
                .setItems(new String[]{"Add to the home dock", "App info", "Turn off this app"}, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) {
                        if (which == 0) {
                            Dock.add(AppsActivity.this, it.pkg + "/" + it.cls);
                            android.widget.Toast.makeText(AppsActivity.this, it.label + " added to the dock", android.widget.Toast.LENGTH_SHORT).show();
                        } else if (which == 1) {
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

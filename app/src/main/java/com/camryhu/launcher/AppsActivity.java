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
        Item log = new Item();
        log.label = "Car data log";
        log.icon = getDrawable(android.R.drawable.ic_menu_info_details);
        Item rail = new Item();
        rail.label = "Side buttons";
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
                if (pickSlot > 0 && it.pkg != null) {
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
        setContentView(grid);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

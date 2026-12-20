package com.camryhu.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;

/** The dock's two "your app" buttons: which app each one opens. */
final class CustomApps {
    static final int SLOTS = 2;
    private static final String PREFS = "custom_apps";

    private CustomApps() {}

    static String get(Context c, int slot) {
        return prefs(c).getString("slot" + slot, null);
    }

    static void set(Context c, int slot, String component) {
        prefs(c).edit().putString("slot" + slot, component).apply();
        publish(c);
    }

    /** Tap: open the app, or the picker if the slot is empty or change is asked. */
    static void tap(Context c, int slot, boolean change) {
        String comp = get(c, slot);
        if (comp == null || change || !Apps.launch(c, comp)) {
            Intent i = new Intent(c, AppsActivity.class).putExtra(AppsActivity.EXTRA_PICK_SLOT, slot);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        }
    }

    /** Send labels and icons to the page. */
    static void publish(Context c) {
        JSONArray arr = new JSONArray();
        PackageManager pm = c.getPackageManager();
        for (int slot = 1; slot <= SLOTS; slot++) {
            String comp = get(c, slot);
            if (comp == null) continue;
            ComponentName cn = ComponentName.unflattenFromString(comp);
            if (cn == null) continue;
            try {
                ActivityInfo ai = pm.getActivityInfo(cn, 0);
                JSONObject o = new JSONObject();
                o.put("slot", slot);
                o.put("label", String.valueOf(ai.loadLabel(pm)));
                o.put("icon", iconUrl(ai.loadIcon(pm)));
                arr.put(o);
            } catch (Exception ignored) {
                // app was uninstalled: leave the slot empty
            }
        }
        LiveState.put("customApps", arr);
    }

    private static String iconUrl(Drawable d) {
        Bitmap b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        d.setBounds(0, 0, 96, 96);
        d.draw(cv);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, out);
        return "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}

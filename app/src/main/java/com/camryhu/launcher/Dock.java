package com.camryhu.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The home screen's dock: which buttons it shows and in what order. Built-in
 * buttons have short ids (home, music, ...); any other app is "app:package/class".
 * The page edits the order; adding an app goes through the app picker.
 */
final class Dock {
    static final String[] BUILT_IN = {"home", "music", "phone", "energy", "car", "lights", "nav", "apps", "mem"};
    private static final String PREFS = "dock";

    private Dock() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Saved order; the first time, the old layout plus the two old "your app" buttons. */
    static JSONArray items(Context c) {
        String saved = prefs(c).getString("items", null);
        if (saved != null) {
            try {
                // The AI buddy (Pip) was removed: drop its old button.
                JSONArray in = new JSONArray(saved), out = new JSONArray();
                for (int i = 0; i < in.length(); i++) if (!"buddy".equals(in.optString(i))) out.put(in.opt(i));
                return out;
            } catch (Exception ignored) { }
        }
        JSONArray a = new JSONArray();
        a.put("home").put("music").put("phone");
        for (int slot = 1; slot <= CustomApps.SLOTS; slot++) {
            String comp = CustomApps.get(c, slot);
            if (comp != null) a.put("app:" + comp);
        }
        a.put("energy").put("car").put("lights").put("nav").put("apps").put("mem");
        return a;
    }

    private static boolean valid(String id) {
        if (id == null) return false;
        if (id.startsWith("app:")) return ComponentName.unflattenFromString(id.substring(4)) != null;
        for (String b : BUILT_IN) if (b.equals(id)) return true;
        return false;
    }

    /** Page call: the new order (after a drag or a removal). Home always stays. */
    static void set(Context c, String json) {
        JSONArray out = new JSONArray();
        boolean home = false;
        try {
            JSONArray in = new JSONArray(json);
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            for (int i = 0; i < in.length() && out.length() < 16; i++) {
                String id = in.optString(i);
                if (!valid(id) || !seen.add(id)) continue;
                if ("home".equals(id)) home = true;
                out.put(id);
            }
        } catch (Exception e) { return; }
        if (!home) {
            JSONArray withHome = new JSONArray().put("home");
            for (int i = 0; i < out.length(); i++) withHome.put(out.optString(i));
            out = withHome;
        }
        prefs(c).edit().putString("items", out.toString()).apply();
        publish(c);
    }

    /** Adds an app at the end of the dock (from the picker). */
    static void add(Context c, String component) {
        JSONArray a = items(c);
        String id = "app:" + component;
        for (int i = 0; i < a.length(); i++) if (id.equals(a.optString(i))) { publish(c); return; }
        a.put(id);
        set(c, a.toString());
    }

    /** Opens the picker to add an app. */
    static void pick(Context c) {
        Intent i = new Intent(c, AppsActivity.class).putExtra(AppsActivity.EXTRA_PICK_SLOT, AppsActivity.PICK_DOCK);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }

    /** Opens an app button; false if the app is gone. */
    static boolean open(Context c, String id) {
        return id != null && id.startsWith("app:") && Apps.launch(c, id.substring(4));
    }

    /** Sends the dock to the page: ids, plus label and icon for app buttons. Uninstalled apps drop out. */
    static void publish(Context c) {
        PackageManager pm = c.getPackageManager();
        JSONArray a = items(c), out = new JSONArray();
        for (int i = 0; i < a.length(); i++) {
            String id = a.optString(i);
            try {
                JSONObject o = new JSONObject().put("id", id);
                if (id.startsWith("app:")) {
                    ComponentName cn = ComponentName.unflattenFromString(id.substring(4));
                    if (cn == null) continue;
                    ActivityInfo ai = pm.getActivityInfo(cn, 0);
                    o.put("label", String.valueOf(ai.loadLabel(pm)));
                    o.put("icon", CustomApps.iconUrl(ai.loadIcon(pm)));
                }
                out.put(o);
            } catch (Exception ignored) {
                // app uninstalled: leave it out
            }
        }
        LiveState.put("dock", out);
    }
}

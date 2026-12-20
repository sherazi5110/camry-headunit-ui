package com.camryhu.launcher;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** Names for the car data codes, read from assets/carinfo_ids.json. */
final class CarIds {
    private static JSONObject names;

    private CarIds() {}

    static synchronized String name(Context c, int id) {
        if (names == null) {
            try (InputStream in = c.getAssets().open("carinfo_ids.json")) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                names = new JSONObject(out.toString("UTF-8"));
            } catch (Exception e) {
                names = new JSONObject();
            }
        }
        return names.optString(String.valueOf(id), "?");
    }
}

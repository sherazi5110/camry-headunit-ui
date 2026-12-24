package com.camryhu.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.widget.Toast;

/** Maps the dock buttons to the head unit's own apps. */
final class Apps {
    private Apps() {}

    // Each entry is "package" or "package/activity"; the first one installed wins.
    private static final String[] PHONE = {"com.spd.bt/com.spd.bt.FullscreenActivity", "com.spd.bt", "com.spd.bluetooth"};
    private static final String[] MUSIC = {"com.spd.spdmedia/com.spd.spdmedia.MusicActivity", "com.spd.spdmedia",
            "com.gokadzev.musify", "com.metrolist.music", "com.spd.media"};
    private static final String[] NAVIGATION = {"com.google.android.apps.maps",
            "com.virtualmaze.offlinemapnavigationtracker"};
    private static final String[] CAMERA = {"com.spd.avm", "com.spd.dvr", "com.spd.spddvr"};
    private static final String[] RADIO = {"com.spd.spdradio/com.spd.spdradio.FullscreenActivity", "com.spd.spdradio"};
    private static final String[] EQ = {"com.spd.spdeq/com.spd.spdeq.EQActivity", "com.spd.spdeq"};

    static void openFor(Context c, String label) {
        String l = label == null ? "" : label.toLowerCase();
        if (l.contains("all apps") || l.equals("apps")) {
            c.startActivity(new Intent(c, AppsActivity.class));
            return;
        }
        if (l.contains("wi-fi") || l.contains("wifi") || l.equals("settings") || l.contains("head unit settings")) {
            // The head unit's own Settings: its Wi-Fi page is the one that connects.
            if (launch(c, "com.spd.spdsettings/com.spd.spdsettings.FullscreenActivity", false)) return;
        }
        if (l.contains("side button")) {
            c.startActivity(new Intent(c, RailSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        if (l.contains("car options")) {
            if (launch(c, "com.spd.carinfo.ui", false)) return;
            try {
                Intent i = new Intent("com.spd.carinfo.ui.ACTION_ACTIVITY").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(i);
                return;
            } catch (Exception ignored) { }
        }
        String[] list = null;
        if (l.contains("phone") || l.contains("bluetooth")) list = PHONE;
        else if (l.contains("stock music") || l.contains("media")) list = MUSIC;
        else if (l.contains("nav") || l.contains("map")) list = NAVIGATION;
        else if (l.contains("camera")) list = CAMERA;
        else if (l.contains("radio")) list = RADIO;
        else if (l.contains("eq") || l.contains("sound")) list = EQ;
        if (list != null) {
            for (String target : list) if (launch(c, target, false)) return;
        }
        Toast.makeText(c, "No app found for " + label, Toast.LENGTH_SHORT).show();
    }

    /** The head unit's own music player (the maker's app), else whatever music app Android knows. */
    static void openCarMusic(Context c) {
        for (String p : new String[]{"com.spd.spdmedia/com.spd.spdmedia.MusicActivity", "com.spd.spdmedia", "com.spd.media", "com.spd.music", "com.spd.localmusic"}) {
            if (launch(c, p, false)) return;
        }
        try {
            Intent i = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (i.resolveActivity(c.getPackageManager()) != null) { c.startActivity(i); return; }
        } catch (Exception ignored) { }
        Toast.makeText(c, "Couldn't find the head unit's music player", Toast.LENGTH_SHORT).show();
    }

    static boolean launch(Context c, String target) {
        return launch(c, target, true);
    }

    private static boolean launch(Context c, String target, boolean complain) {
        PackageManager pm = c.getPackageManager();
        Intent i;
        int slash = target.indexOf('/');
        if (slash > 0) {
            i = new Intent(Intent.ACTION_MAIN);
            i.setComponent(new ComponentName(target.substring(0, slash), target.substring(slash + 1)));
            if (i.resolveActivityInfo(pm, 0) == null) i = null;
        } else {
            i = pm.getLaunchIntentForPackage(target);
        }
        if (i == null) {
            if (complain) Toast.makeText(c, "Not installed: " + target, Toast.LENGTH_SHORT).show();
            return false;
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            c.startActivity(i);
            return true;
        } catch (Exception e) {
            if (complain) Toast.makeText(c, "Can't open " + target, Toast.LENGTH_SHORT).show();
            return false;
        }
    }
}

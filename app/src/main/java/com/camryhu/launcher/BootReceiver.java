package com.camryhu.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Head unit started (or the app was updated): bring the side buttons back if Android dropped them. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        final PendingResult r = goAsync();
        Setup.keepRailOn(c);
        if (!Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) Setup.showHomeAtStart(c);
        Weather.init(c);
        // keepRailOn works on its own thread; give it a moment before letting the process go.
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() { r.finish(); }
        }, 35000); // the home screen is tried for about half a minute (see Setup.showHomeAtStart)
    }
}

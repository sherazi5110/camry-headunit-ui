package com.camryhu.launcher;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * The Home button's target. It only opens ScreenActivity and closes: the
 * head unit keeps its own status bar on screen over home-screen apps, but
 * hides it over ordinary full-screen apps like ScreenActivity.
 */
public class MainActivity extends Activity {
    static final String HOST = ScreenActivity.HOST;
    static final String HOME_URL = ScreenActivity.HOME_URL;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        forward(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        forward(intent);
    }

    private void forward(Intent from) {
        Intent i = new Intent(this, ScreenActivity.class);
        if (from != null && from.getExtras() != null) i.putExtras(from.getExtras());
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        startActivity(i);
        overridePendingTransition(0, 0);
        finish();
        overridePendingTransition(0, 0);
    }
}

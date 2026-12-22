package com.camryhu.launcher;

import android.app.Activity;
import android.os.Bundle;

/**
 * "Pip" in the app list, and a voice assistant choice: when the head unit's voice button
 * asks which app to use (voice command, assist, long-press search), choose Pip.
 * Head units that let you pick an app for a steering wheel button can pick "Pip" too.
 */
public class PipActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        PipKeys.open(this, "app");
        finish();
        overridePendingTransition(0, 0);
    }
}

package com.camryhu.launcher;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * Shows the raw car data the head unit sends (newest first). Open a door,
 * switch the lights, change gear, and watch which codes change: that tells
 * us what to wire into the design in step 2. Also written to logcat with
 * tag CamryHU.Car.
 */
public class CarLogActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());
    private TextView text;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            StringBuilder sb = new StringBuilder();
            sb.append("Car data service: ").append(CarInfoClient.status).append("\n\n");
            List<String> lines = CarInfoClient.snapshot();
            if (lines.isEmpty()) sb.append("No data yet. Try opening a door or turning on the lights.");
            for (String l : lines) sb.append(l).append('\n');
            text.setText(sb);
            h.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        text = new TextView(this);
        text.setTextColor(Color.rgb(220, 230, 255));
        text.setTypeface(Typeface.MONOSPACE);
        text.setTextSize(15);
        text.setTextIsSelectable(true);
        int p = Math.round(20 * getResources().getDisplayMetrics().density);
        text.setPadding(p, p, p, p);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.rgb(6, 10, 26));
        sv.addView(text);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        h.post(tick);
    }

    @Override
    protected void onPause() {
        h.removeCallbacks(tick);
        super.onPause();
    }
}

package com.camryhu.launcher;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** "Side buttons" settings: side, size, position and which buttons show, in what order. */
public class RailSettingsActivity extends Activity {
    private SharedPreferences prefs;
    private LinearLayout root;
    private TextView result;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = NavRailService.prefs(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(8, 14, 34));
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(32), dp(20), dp(120), dp(32));
        scroll.addView(root);

        TextView title = text("Head unit setup", 28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);
        root.addView(text("Home screen, side buttons, smoother running. Long-press any side button to come back here.", 15));

        boolean canWrite = Setup.canWrite(this);
        if (!canWrite) {
            section("One-time setup from your computer");
            root.addView(text("Run this once so the app can switch on its side buttons and music access by itself, "
                    + "make other apps move aside for the buttons, and hide the stock top bar:\n" + Setup.GRANT, 15));
        }
        section("Home screen");
        CheckBox own = check("Always come back to this home screen, never the old one", prefs.getBoolean("ownHome", true));
        own.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) { prefs.edit().putBoolean("ownHome", on).apply(); }
        });
        root.addView(own);
        CheckBox atStart = check("Open this home screen when the head unit starts or wakes up", prefs.getBoolean("homeAtStart", true));
        atStart.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) { prefs.edit().putBoolean("homeAtStart", on).apply(); }
        });
        root.addView(atStart);
        root.addView(text("Works while the side buttons service is on.", 14));
        root.addView(button("Make this the default home screen", new Runnable() {
            @Override public void run() {
                new Thread(new Runnable() { @Override public void run() {
                    final boolean ok = Setup.makeDefaultHome(RailSettingsActivity.this);
                    runOnUiThread(new Runnable() { @Override public void run() {
                        result.setText(ok ? "Done: Home now always opens this screen."
                                : "Root was refused. From your computer run:\nadb shell cmd package set-home-activity com.camryhu.launcher/com.camryhu.launcher.MainActivity");
                    } });
                } }).start();
            }
        }));

        section("Smoother running");
        CheckBox fast = check("Faster animations when opening and closing apps (half the time)", Setup.animationScale(this) < 0.9f);
        fast.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, final boolean on) {
                new Thread(new Runnable() { @Override public void run() {
                    final boolean ok = Setup.setAnimationScale(RailSettingsActivity.this, on ? 0.5f : 1f);
                    runOnUiThread(new Runnable() { @Override public void run() {
                        if (!ok) result.setText("Could not change it. Run the one-time setup command above.");
                    } });
                } }).start();
            }
        });
        root.addView(fast);
        CheckBox lite = check("Lighter effects on this home screen (no blur and glow; easier on the head unit)", prefs.getBoolean("lite", false));
        lite.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) {
                prefs.edit().putBoolean("lite", on).apply();
                LiveState.put("lite", on);
            }
        });
        root.addView(lite);
        root.addView(button("Turn off apps you don't use", new Runnable() {
            @Override public void run() { startActivity(new Intent(RailSettingsActivity.this, AppsActivity.class)); }
        }));
        root.addView(text("In All apps, hold an app and choose Turn off. Fewer apps running = more memory free.", 14));

        boolean enabled = Setup.railEnabled(this);
        section(enabled ? "Status: turned on" : "Status: turned off");
        if (!enabled) {
            root.addView(button("Turn on side buttons", new Runnable() {
                @Override public void run() {
                    new Thread(new Runnable() { @Override public void run() {
                        final boolean ok = Setup.setRail(RailSettingsActivity.this, true);
                        runOnUiThread(new Runnable() { @Override public void run() {
                            if (!ok) result.setText("Could not turn them on. Run the command above, or turn on \""
                                    + getString(R.string.nav_rail) + "\" in Accessibility settings.");
                            else render();
                        } });
                    } }).start();
                }
            }));
            root.addView(button("Open Accessibility settings", new Runnable() {
                @Override public void run() {
                    try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (Exception ignored) { }
                }
            }));
        }
        CheckBox show = check("Show side buttons", prefs.getBoolean("on", true));
        show.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) { prefs.edit().putBoolean("on", on).apply(); }
        });
        root.addView(show);

        section("Side of the screen");
        choice("side", "right", new String[]{"left", "right"}, new String[]{"Left", "Right"});

        section("Size");
        choiceInt("size", 1, new String[]{"Small", "Medium", "Large"});

        section("Position");
        choice("place", "full", new String[]{"full", "top", "center", "bottom"},
                new String[]{"Full height", "Top", "Middle", "Bottom"});

        section("Buttons (tick to show, arrows to reorder)");
        final List<String> order = new ArrayList<>(Arrays.asList(
                prefs.getString("buttons", NavRailService.DEFAULT_BUTTONS).split(",")));
        List<String> all = new ArrayList<>(order);
        for (String k : NavRailService.KEYS) if (!all.contains(k)) all.add(k);
        for (int i = 0; i < all.size(); i++) {
            final String key = all.get(i);
            final int pos = i;
            final List<String> list = all;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            CheckBox cb = check(label(key), order.contains(key));
            cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton c, boolean on) {
                    if (on && !order.contains(key)) order.add(key);
                    if (!on) order.remove(key);
                    saveOrder(list, order);
                }
            });
            row.addView(cb, new LinearLayout.LayoutParams(dp(300), -2));
            row.addView(small("▲", new Runnable() { @Override public void run() { move(list, order, pos, -1); } }));
            row.addView(small("▼", new Runnable() { @Override public void run() { move(list, order, pos, 1); } }));
            root.addView(row);
        }

        section("Other apps");
        CheckBox reserve = check("Move other apps aside so nothing sits under the buttons (full height only)",
                prefs.getBoolean("reserve", true));
        reserve.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) { prefs.edit().putBoolean("reserve", on).apply(); }
        });
        root.addView(reserve);
        {
            int w = NavRailService.width(this);
            boolean left = "left".equals(prefs.getString("side", "right"));
            String cmd = "adb shell wm overscan " + (left ? w + ",0,0,0" : "0,0," + w + ",0");
            boolean failed = "failed".equals(prefs.getString("reserveState", ""));
            root.addView(text((failed ? "The app could not do this by itself on this head unit. " : "")
                    + "If other apps still go under the buttons, run this once from your computer (it stays after restarts):\n" + cmd
                    + "\nUndo: adb shell wm overscan reset", 14));
        }

        section("Head unit's own top bar");
        CheckBox bar = check("Hide the stock top bar (swipe down from the top edge to show it)", Setup.stockBarHidden(this));
        bar.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, final boolean on) {
                new Thread(new Runnable() { @Override public void run() {
                    final boolean ok = Setup.setStockBarHidden(RailSettingsActivity.this, on);
                    runOnUiThread(new Runnable() { @Override public void run() {
                        result.setText(ok ? (on ? "Stock top bar hidden." : "Stock top bar shown.")
                                : "Could not change it. Run the one-time setup command above, or:\nadb shell settings put global policy_control "
                                + (on ? "immersive.full=*" : "null"));
                    } });
                } }).start();
            }
        });
        root.addView(bar);

        CheckBox cut = check("Remove the stock top bar and its back/home buttons completely (apps get the whole screen)",
                prefs.getBoolean("cutBar", false));
        cut.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) {
                prefs.edit().putBoolean("cutBar", on).apply();
                NavRailService.reserve(RailSettingsActivity.this, prefs.getBoolean("on", true));
                result.setText(on ? "Stock top bar removed. If a strip of it still shows, tap Taller. If the top of apps is cut off, tap Shorter."
                        : "Stock top bar back.");
                render();
            }
        });
        root.addView(cut);
        if (prefs.getBoolean("cutBar", false)) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(text("Bar height: " + NavRailService.stockBarPx(this) + " px  ", 16));
            row.addView(small("Shorter", new Runnable() { @Override public void run() { barPx(-4); } }));
            row.addView(small("Taller", new Runnable() { @Override public void run() { barPx(4); } }));
            root.addView(row);
        }
        root.addView(text("Undo from a computer if the screen looks wrong: adb shell wm overscan reset", 14));

        CheckBox flt = check("Hide the head unit's floating shortcut buttons", Setup.stockFloatHidden(this));
        flt.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, final boolean on) {
                new Thread(new Runnable() { @Override public void run() {
                    final boolean ok = Setup.setStockFloatHidden(on);
                    runOnUiThread(new Runnable() { @Override public void run() {
                        result.setText(ok ? (on ? "Floating buttons hidden." : "Floating buttons back.")
                                : "Root was refused. From a computer:\nadb shell settings put system SETTINGS_SHORTCUT_FLOAT " + (on ? 0 : 1)
                                + "\nadb shell settings put system SIDEBAR_APPS_FLOAT_BUTTON " + (on ? 0 : 2));
                    } });
                } }).start();
            }
        });
        root.addView(flt);

        section("Steering wheel button for Pip");
        root.addView(text(PipKeys.describe(this), 16));
        root.addView(text("Tap Learn, then press the button on the steering wheel (for example the voice or mic button). "
                + "Needs the side buttons service on. Right after updating the app, turn the side buttons off and on once so Android passes buttons to it.", 14));
        LinearLayout krow = new LinearLayout(this);
        krow.addView(button("Learn a button", new Runnable() { @Override public void run() { learnKey(); } }));
        krow.addView(button("Forget it", new Runnable() { @Override public void run() {
            PipKeys.prefs(RailSettingsActivity.this).edit().remove("code").remove("scan").remove("rawDev").remove("rawKey").remove("trigPkg").remove("trigCls").remove("canId").remove("canVal").apply(); RawKeys.unwatch(); render();
        } }));
        krow.addView(button("Car data log", new Runnable() { @Override public void run() {
            startActivity(new android.content.Intent(RailSettingsActivity.this, CarLogActivity.class));
        } }));
        krow.addView(button("Make Pip the voice assistant", new Runnable() { @Override public void run() {
            new Thread(new Runnable() { @Override public void run() {
                String c = getPackageName() + "/" + PipActivity.class.getName();
                final boolean ok = Setup.su("settings put secure assistant " + c + "; settings put secure voice_interaction_service ''; settings put secure voice_recognition_service ''");
                runOnUiThread(new Runnable() { @Override public void run() { result.setText(ok
                        ? "Done: the voice button and holding Home now open Pip (if the head unit sends them to Android's assistant). If a list of apps appears, pick Pip and Always."
                        : "Root was refused. In Android settings, Apps, Default apps, Assist app: choose Pip."); } });
            } }).start();
        } }));
        krow.addView(button("Restart side buttons", new Runnable() { @Override public void run() {
            new Thread(new Runnable() { @Override public void run() {
                final boolean ok = Setup.setRail(RailSettingsActivity.this, false) && Setup.setRail(RailSettingsActivity.this, true);
                runOnUiThread(new Runnable() { @Override public void run() { result.setText(ok ? "Side buttons restarted." : "Could not restart them: turn the side buttons off and on in Accessibility settings."); } });
            } }).start();
        } }));
        root.addView(krow);
        final SharedPreferences kp = PipKeys.prefs(this);
        String mode = kp.getString("mode", "hold");
        LinearLayout mrow = new LinearLayout(this);
        Button hold = button("Hold it to open Pip (a short press works as normal)", new Runnable() { @Override public void run() { kp.edit().putString("mode", "hold").apply(); render(); } });
        Button press = button("Press opens Pip (replaces its normal job)", new Runnable() { @Override public void run() { kp.edit().putString("mode", "press").apply(); render(); } });
        (mode.equals("press") ? press : hold).setBackgroundColor(Color.rgb(46, 110, 220));
        mrow.addView(hold); mrow.addView(press);
        root.addView(mrow);
        CheckBox kl = check("Start listening when Pip opens", kp.getBoolean("listen", true));
        kl.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) { kp.edit().putBoolean("listen", on).apply(); }
        });
        root.addView(kl);
        root.addView(text("If the button never shows up here, it doesn't reach Android as a key. Then press it normally: if Android asks which app to use, "
                + "choose \"Pip\" and Always. If the head unit's own settings let you choose an app for a steering wheel button, choose \"Pip\".", 14));

        section("Wallpaper");
        root.addView(text("The red-and-black wallpaper is shown behind the head unit's own screens, such as car settings."
                + ("failed".equals(prefs.getString("wallState", "")) ? " The head unit refused it last time." : ""), 14));
        LinearLayout wrow = new LinearLayout(this);
        wrow.addView(button("Use red and black wallpaper", new Runnable() { @Override public void run() {
            Setup.applyWallpaper(RailSettingsActivity.this, new Runnable() { @Override public void run() {
                result.setText("failed".equals(prefs.getString("wallState", "")) ? "The head unit refused the wallpaper." : "Wallpaper set.");
            } });
        } }));
        wrow.addView(button("Head unit's own wallpaper", new Runnable() { @Override public void run() {
            Setup.resetWallpaper(RailSettingsActivity.this, new Runnable() { @Override public void run() { result.setText("Original wallpaper back."); } });
        } }));
        root.addView(wrow);

        result = text("", 14);
        result.setTextColor(Color.rgb(140, 200, 255));
        root.addView(result);
        setContentView(scroll);
    }



    private final Handler keyWait = new Handler();
    private String lastHint;

    private void learnKey() {
        result.setText("Press the steering wheel button now...");
        keyWait.removeCallbacksAndMessages(null);
        // Four ways to catch the button: the car's CAN data (the mic button here), a normal key press,
        // a raw signal (root), or the app it opens.
        final boolean[] done = {false};
        CanKeys.learn(new CanKeys.Found() {
            @Override public void found(int id, String name, String value) {
                if (done[0] || PipKeys.learning == null) return;
                done[0] = true;
                PipKeys.learning = null; NavRailService.windowLearn = null;
                RawKeys.stopLearning();
                keyWait.removeCallbacksAndMessages(null);
                startActivity(new android.content.Intent(RailSettingsActivity.this, RailSettingsActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                PipKeys.prefs(RailSettingsActivity.this).edit().putInt("code", 0).putInt("scan", 0).remove("rawDev").remove("rawKey")
                        .remove("trigPkg").remove("trigCls").putInt("canId", id).putString("canVal", value).apply();
                RawKeys.unwatch();
                render();
                result.setText("Got it from the car: " + name + " (" + id + ") = " + value + ". Press the button again: Pip should open. "
                        + "If Pip opens by itself without the button, tap Forget it.");
            }
        });
        NavRailService.windowLearn = new NavRailService.WindowLearner() {
            @Override public void opened(final String pkg, final String cls) {
                // Wait a moment: if the car also sent a button signal, that is the better match.
                keyWait.postDelayed(new Runnable() { @Override public void run() {
                    if (done[0] || PipKeys.learning == null) return;
                    done[0] = true;
                    PipKeys.learning = null; NavRailService.windowLearn = null;
                    RawKeys.stopLearning();
                    keyWait.removeCallbacksAndMessages(null);
                    PipKeys.prefs(RailSettingsActivity.this).edit().putInt("code", 0).putInt("scan", 0).remove("rawDev").remove("rawKey")
                            .putString("trigPkg", pkg).putString("trigCls", cls).remove("canId").remove("canVal").apply();
                    CanKeys.stopLearning();
                    RawKeys.unwatch();
                    render();
                    result.setText("Got it: the button opens " + pkg + ". From now on, when it opens, Pip comes instead. "
                            + "(Tap Forget it to undo.) Try the button now.");
                    startActivity(new android.content.Intent(RailSettingsActivity.this, RailSettingsActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                } }, 1500);
            }
        };
        RawKeys.learn(new RawKeys.Found() {
            @Override public void found(String dev, String key) {
                if (done[0] || PipKeys.learning == null) return;
                done[0] = true;
                PipKeys.learning = null;
                keyWait.removeCallbacksAndMessages(null);
                NavRailService.windowLearn = null; CanKeys.stopLearning();
                PipKeys.prefs(RailSettingsActivity.this).edit().putInt("code", 0).putInt("scan", 0).putString("rawDev", dev).putString("rawKey", key).remove("trigPkg").remove("trigCls").remove("canId").remove("canVal").apply();
                RawKeys.unwatch();
                RawKeys.watch(RailSettingsActivity.this);
                render();
                result.setText("Got it: " + PipKeys.describe(RailSettingsActivity.this) + ". Try holding it now.");
            }
            @Override public void nothing(String hint) { lastHint = hint; }
        });
        PipKeys.learning = new PipKeys.Learner() {
            @Override public void learnt(final int code, final int scan) {
                runOnUiThread(new Runnable() { @Override public void run() {
                    if (done[0]) return;
                    done[0] = true;
                    RawKeys.stopLearning(); CanKeys.stopLearning();
                    keyWait.removeCallbacksAndMessages(null);
                    NavRailService.windowLearn = null;
                    PipKeys.prefs(RailSettingsActivity.this).edit().putInt("code", code).putInt("scan", scan).remove("rawDev").remove("rawKey").remove("trigPkg").remove("trigCls").remove("canId").remove("canVal").apply();
                    RawKeys.unwatch();
                    render();
                    result.setText("Got it: " + PipKeys.describe(RailSettingsActivity.this) + ". Try holding it now.");
                } });
            }
        };
        keyWait.postDelayed(new Runnable() { @Override public void run() {
            if (PipKeys.learning == null) return;
            PipKeys.learning = null; NavRailService.windowLearn = null; CanKeys.stopLearning();
            result.setText("Nothing came in 12 seconds: no key, no raw signal, and no new car signal (car data service: " + CarInfoClient.status + "). "
                    + "Open Car data log, press the mic button and see which line appears; or set the button to open the \"Pip\" app "
                    + "in the head unit's steering wheel / key learning settings.");
            // The raw learner gives up at the same time; show its clue from the system log if it found one.
            keyWait.postDelayed(new Runnable() { @Override public void run() {
                if (lastHint != null && !lastHint.isEmpty()) result.append("\n\nLast key message in the system log:\n" + lastHint);
            } }, 2500);
        } }, 12000);
    }

    /** While learning, buttons pressed on this screen count too (in case the service can't see them yet). */
    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        if (PipKeys.learning != null) return PipKeys.onKey(this, e);
        return super.dispatchKeyEvent(e);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        PipKeys.learning = null; NavRailService.windowLearn = null;
        RawKeys.stopLearning(); CanKeys.stopLearning();
        keyWait.removeCallbacksAndMessages(null);
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Learning keeps going while another app is in front (the mic may open the maker's voice app);
        // the 12 s timer ends it.
    }

    private void barPx(int d) {
        int v = Math.max(16, Math.min(160, NavRailService.stockBarPx(this) + d));
        prefs.edit().putInt("barPx", v).apply();
        NavRailService.reserve(this, prefs.getBoolean("on", true));
        render();
    }

    private void move(List<String> all, List<String> order, int pos, int dir) {
        int to = pos + dir;
        if (to < 0 || to >= all.size()) return;
        String k = all.remove(pos);
        all.add(to, k);
        saveOrder(all, order);
        render();
    }

    private void saveOrder(List<String> all, List<String> shown) {
        StringBuilder sb = new StringBuilder();
        for (String k : all) if (shown.contains(k)) sb.append(sb.length() > 0 ? "," : "").append(k);
        prefs.edit().putString("buttons", sb.toString()).apply();
    }

    private String label(String key) {
        for (int i = 0; i < NavRailService.KEYS.length; i++) if (NavRailService.KEYS[i].equals(key)) return NavRailService.LABELS[i];
        return key;
    }

    private void choice(final String key, String def, final String[] values, String[] labels) {
        String cur = prefs.getString(key, def);
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < values.length; i++) {
            final String v = values[i];
            Button b = button(labels[i], new Runnable() { @Override public void run() {
                prefs.edit().putString(key, v).apply(); render();
            } });
            if (v.equals(cur)) b.setBackgroundColor(Color.rgb(46, 110, 220));
            row.addView(b);
        }
        root.addView(row);
    }

    private void choiceInt(final String key, int def, String[] labels) {
        int cur = prefs.getInt(key, def);
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < labels.length; i++) {
            final int v = i;
            Button b = button(labels[i], new Runnable() { @Override public void run() {
                prefs.edit().putInt(key, v).apply(); render();
            } });
            if (v == cur) b.setBackgroundColor(Color.rgb(46, 110, 220));
            row.addView(b);
        }
        root.addView(row);
    }


    private void section(String s) {
        TextView t = text(s, 18);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(22), 0, dp(6));
        root.addView(t);
    }

    private TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(Color.rgb(220, 230, 250));
        return t;
    }

    private CheckBox check(String s, boolean on) {
        CheckBox c = new CheckBox(this);
        c.setText(s);
        c.setTextSize(17);
        c.setTextColor(Color.WHITE);
        c.setChecked(on);
        c.setMinHeight(dp(52));
        return c;
    }

    private Button button(String s, final Runnable r) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.rgb(28, 40, 72));
        b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { r.run(); } });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(52));
        p.setMargins(0, dp(4), dp(10), dp(4));
        b.setLayoutParams(p);
        b.setPadding(dp(20), 0, dp(20), 0);
        return b;
    }

    private Button small(String s, Runnable r) {
        Button b = button(s, r);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(60), dp(48)));
        ((LinearLayout.LayoutParams) b.getLayoutParams()).setMargins(dp(6), 0, 0, 0);
        return b;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

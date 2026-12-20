package com.camryhu.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import org.json.JSONObject;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Door pop-up over other apps (the home page draws its own): the car seen from
 * above with the open doors swung out. Shown by the side-button service, which
 * may draw over any app, while a door, the boot or the bonnet is open.
 * Right-hand drive: the driver's door is front right.
 */
final class DoorOverlay implements LiveState.Listener {
    // key, name, image, left %, top %, width %, pivot x %, pivot y %, open angle
    private static final Object[][] DOORS = {
            {"fr", "Driver door", "top2_door_fr.png", 84.27f, 25.33f, 21.55f, 65.8f, 0f, -50f},
            {"rr", "Rear right door", "top2_door_rr.png", 84.08f, 49.58f, 14.56f, 98.7f, 0f, -50f},
            {"fl", "Front passenger door", "top2_door_fl.png", 1.17f, 26.75f, 21.75f, 32.1f, 0f, 50f},
            {"rl", "Rear left door", "top2_door_rl.png", 8.16f, 50.67f, 14.76f, 0f, 0f, 50f},
    };

    private final Context ctx;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private PopView view;
    private boolean added;
    private JSONObject doors = new JSONObject();

    DoorOverlay(Context ctx) {
        this.ctx = ctx;
        this.wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
    }

    static volatile DoorOverlay current;

    void start() { current = this; LiveState.addListener(this); }

    /** Our own screen came to the front: it shows the pop-up itself. */
    static void ownScreenShown() {
        final DoorOverlay o = current;
        if (o != null) o.main.post(new Runnable() { @Override public void run() { o.remove(); } });
    }

    void stop() {
        if (current == this) current = null;
        LiveState.removeListener(this);
        main.post(new Runnable() { @Override public void run() { remove(); } });
    }

    @Override
    public void onPatch(JSONObject patch) {
        if (!patch.has("doors")) return;
        final JSONObject d = patch.optJSONObject("doors");
        main.post(new Runnable() { @Override public void run() { update(d == null ? new JSONObject() : d); } });
    }

    private final Runnable hide = new Runnable() {
        @Override public void run() {
            if (view == null) return;
            view.animate().alpha(0f).translationY(-40f).setDuration(300).withEndAction(new Runnable() {
                @Override public void run() { remove(); }
            }).start();
        }
    };

    private void update(JSONObject d) {
        doors = d;
        List<String> open = openNames(d);
        main.removeCallbacks(hide);
        // Our own screen in front: the page shows its pop-up instead.
        if (ScreenActivity.resumed) { remove(); return; }
        if (open.isEmpty()) {
            if (view != null) { view.invalidate(); main.postDelayed(hide, 900); }
            return;
        }
        if (view == null) view = new PopView(ctx);
        if (!added) {
            float dp = ctx.getResources().getDisplayMetrics().density;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    Math.round(560 * dp), Math.round(230 * dp),
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.y = Math.round(18 * dp);
            try { wm.addView(view, lp); added = true; } catch (RuntimeException e) { return; }
            view.setAlpha(0f);
            view.setTranslationY(-40f);
        }
        view.animate().cancel();
        view.animate().alpha(1f).translationY(0f).setDuration(350).start();
        view.invalidate();
    }

    private void remove() {
        if (view != null && added) {
            try { wm.removeView(view); } catch (RuntimeException ignored) { }
        }
        added = false;
        view = null;
    }

    private static List<String> openNames(JSONObject d) {
        List<String> out = new ArrayList<>();
        for (Object[] x : DOORS) if (d.optInt((String) x[0]) != 0) out.add((String) x[1]);
        if (d.optInt("trunk") != 0) out.add("Boot");
        if (d.optInt("hood") != 0) out.add("Bonnet");
        return out;
    }

    private final class PopView extends View {
        private final Bitmap body;
        private final Bitmap[] doorBmp = new Bitmap[DOORS.length];
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint tint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint title = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sub = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);

        PopView(Context c) {
            super(c);
            body = load("top2_body.png");
            for (int i = 0; i < DOORS.length; i++) doorBmp[i] = load((String) DOORS[i][2]);
            tint.setColorFilter(new PorterDuffColorFilter(0xAAFF9F43, PorterDuff.Mode.SRC_ATOP));
            bg.setColor(0xF20C0D10);
            title.setColor(0xFFFF9F43);
            title.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            sub.setColor(0xFF9A9EA8);
            glow.setColor(0x99FF9F43);
        }

        private Bitmap load(String name) {
            try (InputStream in = getContext().getAssets().open("www/img/" + name)) {
                return BitmapFactory.decodeStream(in);
            } catch (Exception e) {
                return null;
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            float dp = getResources().getDisplayMetrics().density;
            float w = getWidth(), h = getHeight();
            RectF card = new RectF(1, 1, w - 1, h - 1);
            c.drawRoundRect(card, 22 * dp, 22 * dp, bg);
            Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(dp);
            edge.setColor(0xFF33363E);
            c.drawRoundRect(card, 22 * dp, 22 * dp, edge);

            // The car, 190 dp tall, with room either side for the doors to swing.
            float carH = h - 40 * dp, carW = carH * 515f / 1200f;
            float cx = 40 * dp + 44 * dp, cy = 20 * dp;
            if (body != null) c.drawBitmap(body, null, new RectF(cx, cy, cx + carW, cy + carH), p);
            for (int i = 0; i < DOORS.length; i++) {
                Bitmap b = doorBmp[i];
                if (b == null) continue;
                Object[] x = DOORS[i];
                boolean open = doors.optInt((String) x[0]) != 0;
                float dl = cx + (Float) x[3] / 100f * carW, dt = cy + (Float) x[4] / 100f * carH;
                float dw = (Float) x[5] / 100f * carW, dh = dw * b.getHeight() / b.getWidth();
                c.save();
                c.rotate(open ? (Float) x[8] : 0f, dl + (Float) x[6] / 100f * dw, dt + (Float) x[7] / 100f * dh);
                RectF r = new RectF(dl, dt, dl + dw, dt + dh);
                c.drawBitmap(b, null, r, p);
                if (open) c.drawBitmap(b, null, r, tint);
                c.restore();
            }
            if (doors.optInt("trunk") != 0) c.drawRoundRect(new RectF(cx + carW * .22f, cy + carH * .88f, cx + carW * .78f, cy + carH * .99f), 12 * dp, 12 * dp, glow);
            if (doors.optInt("hood") != 0) c.drawRoundRect(new RectF(cx + carW * .22f, cy + carH * .01f, cx + carW * .78f, cy + carH * .15f), 12 * dp, 12 * dp, glow);

            List<String> open = openNames(doors);
            float tx = cx + carW + 64 * dp;
            title.setTextSize(26 * dp);
            sub.setTextSize(16 * dp);
            String t = open.isEmpty() ? "All closed" : open.size() == 1 ? open.get(0) + " open" : open.size() + " open";
            String s = open.isEmpty() ? "" : open.size() == 1 ? "Close it to hide this" : android.text.TextUtils.join(", ", open);
            c.drawText(t, tx, h / 2f - 4 * dp, title);
            // Wrap the list of open doors over up to three lines.
            float max = w - tx - 24 * dp, y = h / 2f + 24 * dp;
            StringBuilder line = new StringBuilder();
            for (String word : s.split(" ")) {
                if (line.length() > 0 && sub.measureText(line + " " + word) > max) {
                    c.drawText(line.toString(), tx, y, sub);
                    y += 22 * dp;
                    line.setLength(0);
                }
                if (line.length() > 0) line.append(' ');
                line.append(word);
            }
            if (line.length() > 0) c.drawText(line.toString(), tx, y, sub);
        }
    }

}

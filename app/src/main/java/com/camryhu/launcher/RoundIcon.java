package com.camryhu.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

/** Turns any app icon into a round one, the same size and shape for every app. */
final class RoundIcon {
    private RoundIcon() {}

    /** Round bitmap of an app icon, size x size pixels. */
    static Bitmap of(Drawable d, int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        float r = size / 2f;

        if (d instanceof AdaptiveIconDrawable) {
            // Background and foreground layers are drawn 50% larger than the visible area: clip to a circle.
            AdaptiveIconDrawable a = (AdaptiveIconDrawable) d;
            Bitmap full = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas fc = new Canvas(full);
            int pad = Math.round(size * 0.25f);
            if (a.getBackground() != null) { a.getBackground().setBounds(-pad, -pad, size + pad, size + pad); a.getBackground().draw(fc); }
            if (a.getForeground() != null) { a.getForeground().setBounds(-pad, -pad, size + pad, size + pad); a.getForeground().draw(fc); }
            p.setShader(new BitmapShader(full, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            c.drawCircle(r, r, r, p);
            return out;
        }

        Bitmap src = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas sc = new Canvas(src);
        d.setBounds(0, 0, size, size);
        d.draw(sc);

        if (fullBleed(src)) {
            // Square icon that fills its box: just cut it round.
            p.setShader(new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            c.drawCircle(r, r, r, p);
            return out;
        }

        // Icon with its own shape: put it on a circle in its own colour, a bit darker.
        int avg = average(src);
        float[] hsv = new float[3];
        Color.colorToHSV(avg, hsv);
        hsv[2] = Math.min(hsv[2], 0.42f);
        hsv[1] = Math.min(hsv[1], 0.75f);
        int dark = Color.HSVToColor(hsv);
        hsv[2] = Math.min(1f, hsv[2] + 0.2f);
        int light = Color.HSVToColor(hsv);
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setShader(new LinearGradient(0, 0, size, size, light, dark, Shader.TileMode.CLAMP));
        c.drawCircle(r, r, r, bg);
        int in = Math.round(size * 0.16f);
        c.drawBitmap(src, null, new android.graphics.Rect(in, in, size - in, size - in), p);
        return out;
    }

    /** A white symbol on a coloured circle, for the launcher's own tools. */
    static Bitmap tool(Context ctx, int symbolRes, int top, int bottom, int size) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        float r = size / 2f;
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setShader(new LinearGradient(0, 0, size, size, top, bottom, Shader.TileMode.CLAMP));
        c.drawCircle(r, r, r, bg);
        Drawable g = ctx.getDrawable(symbolRes);
        if (g != null) {
            g = g.mutate();
            g.setTint(Color.WHITE);
            int in = Math.round(size * 0.25f);
            g.setBounds(in, in, size - in, size - in);
            g.draw(c);
        }
        return out;
    }

    static Drawable drawable(Context ctx, Bitmap b) {
        return new BitmapDrawable(ctx.getResources(), b);
    }

    private static boolean fullBleed(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight(), m = Math.max(1, w / 12);
        return Color.alpha(b.getPixel(m, m)) > 200 && Color.alpha(b.getPixel(w - 1 - m, m)) > 200
                && Color.alpha(b.getPixel(m, h - 1 - m)) > 200 && Color.alpha(b.getPixel(w - 1 - m, h - 1 - m)) > 200;
    }

    private static int average(Bitmap b) {
        long rs = 0, gs = 0, bs = 0, n = 0;
        int step = Math.max(1, b.getWidth() / 24);
        for (int y = 0; y < b.getHeight(); y += step) {
            for (int x = 0; x < b.getWidth(); x += step) {
                int px = b.getPixel(x, y);
                if (Color.alpha(px) < 160) continue;
                rs += Color.red(px); gs += Color.green(px); bs += Color.blue(px); n++;
            }
        }
        if (n == 0) return Color.rgb(60, 64, 72);
        return Color.rgb((int) (rs / n), (int) (gs / n), (int) (bs / n));
    }
}

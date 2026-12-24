package com.camryhu.launcher;

import android.content.Context;
import android.content.res.AssetManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pip's cute voice: the Piper "Amy" neural voice (offline, bundled in the app), spoken a little
 * slower and played 1.4x higher, so it sounds young and friendly instead of robotic.
 * Plays through the car speakers on the media channel, with Pip's own volume and left/right balance.
 * The model takes about 80 MB of memory while loaded, so it is let go after 4 quiet minutes.
 */
final class CuteVoice {
    private static final String ASSET = "voice-amy";
    private static final float PITCH = 1.4f;
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final ExecutorService PLAY = Executors.newSingleThreadExecutor(); // plays one piece while the next is made
    private static OfflineTts tts;
    private static AudioTrack track;
    private static volatile int session;
    private static volatile long brokenUntil; // after an error the voice rests a moment, then loads again
    static volatile float volume = 1f, balance = 0f; // balance: -1 left ... 0 middle ... +1 right

    private CuteVoice() {}

    static boolean usable() { return System.currentTimeMillis() > brokenUntil; }

    /** Pip's sound settings from the page: {"vol":0..1.5, "bal":-1..1}. */
    static void settings(String json) {
        try {
            JSONObject o = new JSONObject(json);
            volume = (float) Math.max(0, Math.min(1.5, o.optDouble("vol", 1)));
            balance = (float) Math.max(-1, Math.min(1, o.optDouble("bal", 0)));
        } catch (Exception ignored) { }
    }

    /** Says a line; speed and pitch follow Pip's mood (1 = normal). Returns at once. */
    static void say(final Context ctx, final String text, final float speed, final float pitch) {
        final int my = ++session;
        stopTrack();
        UI.removeCallbacks(release);
        WORK.execute(() -> {
            if (my != session) return;
            OfflineTts t = load(ctx.getApplicationContext());
            if (t == null) { UI.post(() -> Buddy.sayPhone(ctx, text)); return; }
            float p = PITCH * pitch;
            for (String part : sentences(text)) {
                if (my != session) return;
                GeneratedAudio a;
                try { a = t.generate(part, 0, speed / p); } catch (Throwable e) { failed(); UI.post(() -> Buddy.sayPhone(ctx, text)); return; }
                final float[] x = a.getSamples();
                if (x == null || x.length == 0 || my != session) continue;
                final int rate = Math.round(a.getSampleRate() * p);
                PLAY.execute(() -> play(x, rate, my));
            }
            UI.postDelayed(release, 240000);
        });
    }

    /** Says more after the current line, in the same breath (the chat brain's next sentence). */
    static void sayMore(final Context ctx, final String text, final float speed, final float pitch) {
        final int my = session;
        UI.removeCallbacks(release);
        WORK.execute(() -> {
            if (my != session) return;
            OfflineTts t = load(ctx.getApplicationContext());
            if (t == null) return;
            float p = PITCH * pitch;
            for (String part : sentences(text)) {
                if (my != session) return;
                GeneratedAudio a;
                try { a = t.generate(part, 0, speed / p); } catch (Throwable e) { return; }
                final float[] x = a.getSamples();
                if (x == null || x.length == 0 || my != session) continue;
                final int rate = Math.round(a.getSampleRate() * p);
                PLAY.execute(() -> play(x, rate, my));
            }
            UI.postDelayed(release, 240000);
        });
    }

    static void stop() { session++; stopTrack(); }

    /** Loads the voice in the background (and runs it once), so the first real line starts quickly. */
    static void warm(Context ctx) {
        final Context c = ctx.getApplicationContext();
        UI.removeCallbacks(release);
        WORK.execute(() -> {
            OfflineTts t = load(c);
            if (t != null) { try { t.generate("Hi.", 0, 1f); } catch (Throwable ignored) { } }
            UI.postDelayed(release, 240000);
        });
    }

    /** Splits long text so the first sentence plays while the next one is made. */
    private static List<String> sentences(String text) {
        List<String> out = new ArrayList<>();
        StringBuilder b = new StringBuilder();
        // A short first piece (up to the first comma) so Pip starts talking sooner; the rest is made while it plays.
        String[] parts = text.split("(?<=[.!?])\\s+");
        if (parts.length > 0 && parts[0].length() > 40) {
            int c = parts[0].indexOf(", ");
            if (c > 8 && c < parts[0].length() - 8) {
                out.add(parts[0].substring(0, c + 1));
                parts[0] = parts[0].substring(c + 2);
            }
        }
        for (String w : parts) {
            if (b.length() > 0 && b.length() + w.length() > 90) { out.add(b.toString()); b.setLength(0); }
            if (b.length() > 0) b.append(' ');
            b.append(w);
        }
        if (b.length() > 0) out.add(b.toString());
        return out;
    }

    /** Blocks while it plays (on the worker thread). */
    private static void play(float[] x, int rate, int my) {
        // Trim the silence, soft edges, steady loudness; then volume and balance on two channels.
        int s = 0, e = x.length - 1;
        while (s < e && Math.abs(x[s]) < 0.005f) s++;
        while (e > s && Math.abs(x[e]) < 0.005f) e--;
        s = Math.max(0, s - 200); e = Math.min(x.length - 1, e + 1500);
        float peak = 1e-3f;
        for (int i = s; i <= e; i++) peak = Math.max(peak, Math.abs(x[i]));
        float g = 0.85f / peak * volume;
        float l = g * Math.min(1f, 1f - balance), r = g * Math.min(1f, 1f + balance);
        int n = e - s + 1, fade = Math.min(rate / 100, n / 4);
        short[] pcm = new short[n * 2];
        for (int i = 0; i < n; i++) {
            float env = i < fade ? i / (float) fade : i > n - fade ? (n - i) / (float) fade : 1f;
            float v = x[s + i] * env;
            pcm[2 * i] = (short) Math.max(-32767, Math.min(32767, v * l * 32767));
            pcm[2 * i + 1] = (short) Math.max(-32767, Math.min(32767, v * r * 32767));
        }
        AudioTrack t;
        try {
            t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.length * 2).build();
            t.write(pcm, 0, pcm.length);
        } catch (Exception ex) { return; }
        if (my != session) { t.release(); return; }
        synchronized (CuteVoice.class) { track = t; }
        final long ms = n * 1000L / rate;
        UI.post(() -> Buddy.busy(ms + 400));
        try { LiveState.put("buddyTalk", new JSONObject().put("at", System.currentTimeMillis()).put("ms", ms)); } catch (Exception ignored) { }
        t.play();
        long end = System.currentTimeMillis() + ms + 150;
        while (System.currentTimeMillis() < end && my == session) {
            try { Thread.sleep(40); } catch (InterruptedException ie) { break; }
        }
        synchronized (CuteVoice.class) { if (track == t) track = null; }
        try { t.stop(); } catch (Exception ignored) { }
        t.release();
    }

    private static void stopTrack() {
        synchronized (CuteVoice.class) {
            if (track != null) { try { track.pause(); track.flush(); } catch (Exception ignored) { } }
        }
    }

    private static final Runnable release = () -> WORK.execute(() -> {
        if (tts != null) { try { tts.release(); } catch (Throwable ignored) { } tts = null; }
    });

    /** A line failed: drop the voice engine so the next line loads it fresh (it used to stay silent until a restart). */
    private static void failed() {
        brokenUntil = System.currentTimeMillis() + 20000;
        if (tts != null) { try { tts.release(); } catch (Throwable ignored) { } tts = null; }
    }

    private static OfflineTts load(Context c) {
        if (tts != null || System.currentTimeMillis() < brokenUntil) return tts;
        try {
            File dir = new File(c.getFilesDir(), ASSET);
            String stamp = "v" + c.getPackageManager().getPackageInfo(c.getPackageName(), 0).lastUpdateTime;
            File mark = new File(dir, ".ok");
            if (!mark.exists() || !stamp.equals(read(mark))) {
                LiveState.put("voiceState", "unpacking");
                deleteAll(dir);
                copy(c.getAssets(), ASSET, dir);
                try (OutputStream o = new FileOutputStream(mark)) { o.write(stamp.getBytes()); }
            }
            OfflineTtsVitsModelConfig v = new OfflineTtsVitsModelConfig();
            v.setModel(new File(dir, "en_US-amy-medium.onnx").getPath());
            v.setTokens(new File(dir, "tokens.txt").getPath());
            v.setDataDir(new File(dir, "espeak-ng-data").getPath());
            v.setNoiseScale(0.75f); v.setNoiseScaleW(0.8f); v.setLengthScale(1f);
            OfflineTtsModelConfig m = new OfflineTtsModelConfig();
            m.setVits(v); m.setNumThreads(4); m.setDebug(false); m.setProvider("cpu");
            OfflineTtsConfig cfg = new OfflineTtsConfig();
            cfg.setModel(m);
            tts = new OfflineTts(null, cfg);
            LiveState.put("voiceState", "ready");
        } catch (Throwable e) {
            brokenUntil = System.currentTimeMillis() + 120000;
            LiveState.put("voiceState", "broken: " + e.getClass().getSimpleName());
        }
        return tts;
    }

    private static String read(File f) {
        try (InputStream i = new java.io.FileInputStream(f)) { byte[] b = new byte[64]; int n = i.read(b); return n > 0 ? new String(b, 0, n) : ""; }
        catch (Exception e) { return ""; }
    }

    private static void copy(AssetManager am, String path, File to) throws Exception {
        String[] kids = am.list(path);
        if (kids == null || kids.length == 0) {
            to.getParentFile().mkdirs();
            try (InputStream i = am.open(path); OutputStream o = new FileOutputStream(to)) {
                byte[] buf = new byte[1 << 16]; int n;
                while ((n = i.read(buf)) > 0) o.write(buf, 0, n);
            }
            return;
        }
        to.mkdirs();
        for (String k : kids) copy(am, path + "/" + k, new File(to, k));
    }

    private static void deleteAll(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteAll(k);
        f.delete();
    }
}

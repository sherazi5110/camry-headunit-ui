package com.camryhu.launcher;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.StorageService;

import java.io.IOException;

/**
 * Pip's own ears: offline speech recognition with Vosk and its small English model, which is
 * built into the app (assets/model-en-us), so no Google app, internet or setup is needed.
 *
 * Two recognisers hear the same sound: one for any words, one that only knows Pip's command words
 * (much better with accents and noise). A tap listens for one phrase (up to 10 s). Keep listening leaves the microphone open and hears
 * phrase after phrase without restarting (no beeps). Pip's own voice pauses it so it never hears itself.
 * The model is unpacked once (about 10 s) and freed again after 3 minutes without listening.
 */
final class Ears {
    /** "in": South Asian English (Pakistan, India: the default); "us": American English. */
    private static volatile String accent = "in";
    private static String asset() { return "model-en-" + accent; }
    private static final float RATE = 16000f;
    private static final Handler ui = new Handler(Looper.getMainLooper());

    private static Model model;
    private static volatile boolean loading, broken, keep, paused;
    private static int session;
    private static Activity act;
    private static Boolean shipped;

    private Ears() {}

    /** True when the model is in the app and hasn't failed to load. */
    static boolean usable(Activity a) {
        if (broken) return false;
        if (shipped == null) {
            try { shipped = a.getAssets().list(asset()).length > 0; } catch (Exception e) { shipped = false; }
        }
        return shipped;
    }

    static void listen(Activity a, boolean keepOn) {
        act = a;
        keep = keepOn;
        ui.removeCallbacks(release);
        if (model != null) { start(); return; }
        if (loading) return;
        loading = true;
        LiveState.put("buddyMic", "loading");
        try { LibVosk.setLogLevel(LogLevel.WARNINGS); } catch (Throwable ignored) { }
        StorageService.unpack(a.getApplicationContext(), asset(), "model-" + accent,
                m -> { loading = false; model = m; if (act != null) start(); },
                e -> { loading = false; broken = true; LiveState.put("buddyMic", "unavailable"); });
    }

    /** Pip's command words (from the page): a second recogniser listens only for these, which copes far better with accents. */
    private static volatile String grammar;
    static void words(String json) {
        try {
            org.json.JSONArray a = new org.json.JSONArray(json), g = new org.json.JSONArray();
            for (int i = 0; i < a.length(); i++) { String w = a.optString(i, "").trim().toLowerCase(java.util.Locale.ROOT); if (w.matches("[a-z']{1,20}")) g.put(w); }
            g.put("[unk]");
            grammar = g.length() > 20 ? g.toString() : null;
        } catch (Exception ignored) { }
    }

    private static Thread worker;
    private static volatile long until;

    private static void start() {
        stopService();
        final int id = ++session;
        paused = false;
        if (!keep) { Buddy.duck(true); until = System.currentTimeMillis() + 10000; } else until = Long.MAX_VALUE;
        final Model m = model;
        LiveState.put("buddyMic", "listening");
        worker = new Thread(() -> run(id, m), "pip-ears");
        worker.start();
        long wait = Buddy.muteUntil - System.currentTimeMillis();
        if (wait > 0) mute(Buddy.muteUntil);
    }

    /** Reads the microphone and feeds both recognisers: free speech and Pip's command words. */
    private static void run(final int id, Model m) {
        android.media.AudioRecord ar = null;
        Recognizer free = null, cmd = null;
        try {
            free = new Recognizer(m, RATE);
            String g = grammar;
            if (g != null) { try { cmd = new Recognizer(m, RATE, g); } catch (Throwable e) { cmd = null; } }
            int min = android.media.AudioRecord.getMinBufferSize((int) RATE, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT);
            ar = new android.media.AudioRecord(android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION, (int) RATE,
                    android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 8192));
            if (ar.getState() != android.media.AudioRecord.STATE_INITIALIZED) throw new IllegalStateException("mic");
            ar.startRecording();
            short[] buf = new short[1600]; // 0.1 s
            boolean wasPaused = false, any = false;
            while (id == session) {
                int n = ar.read(buf, 0, buf.length);
                if (n <= 0) { if (n < 0) throw new IllegalStateException("read " + n); continue; }
                boolean mutedNow = paused || System.currentTimeMillis() < Buddy.muteUntil;
                if (mutedNow) { wasPaused = true; continue; }
                if (wasPaused) { free.reset(); if (cmd != null) cmd.reset(); wasPaused = false; }
                boolean endF = free.acceptWaveForm(buf, n);
                boolean endC = cmd != null && cmd.acceptWaveForm(buf, n);
                boolean timeUp = System.currentTimeMillis() > until;
                if (endF || endC || timeUp) {
                    String f = text(endF ? free.getResult() : free.getFinalResult());
                    String c = cmd == null ? "" : text(endC ? cmd.getResult() : cmd.getFinalResult());
                    if (deliver(id, c, f)) any = true;
                    if (!keep && (any || timeUp)) { final String st = any ? "idle" : "nospeech"; ui.post(() -> { if (id == session) done(st); }); break; }
                }
            }
        } catch (Throwable e) {
            if (id == session) {
                final boolean micBusy = ar == null || String.valueOf(e.getMessage()).startsWith("mic");
                ui.post(() -> { if (id == session) { if (!micBusy) broken = true; done(micBusy ? "busy" : "error"); } });
            }
        } finally {
            if (ar != null) { try { ar.stop(); } catch (Throwable ignored) { } ar.release(); }
            if (free != null) try { free.close(); } catch (Throwable ignored) { }
            if (cmd != null) try { cmd.close(); } catch (Throwable ignored) { }
        }
    }

    private static String text(String json) {
        try { return new JSONObject(json).optString("text", "").replace("[unk]", " ").replaceAll("\\s+", " ").trim(); }
        catch (Exception e) { return ""; }
    }

    /** Pip is talking until this time: stop hearing for now. */
    static void mute(long until) {
        long wait = until - System.currentTimeMillis();
        if (wait <= 0) return;
        paused = true;
        ui.removeCallbacks(unmute);
        ui.postDelayed(unmute, wait + 300);
    }

    private static final Runnable unmute = () -> {
        if (System.currentTimeMillis() < Buddy.muteUntil) { mute(Buddy.muteUntil); return; }
        paused = false;
    };

    /** Words the recogniser makes up from background noise. */
    private static final java.util.Set<String> NOISE = new java.util.HashSet<>(java.util.Arrays.asList(
            "the", "a", "an", "uh", "um", "huh", "hmm", "mm", "oh", "ah", "and", "but", "it", "i", "you", "he", "her", "in", "of", "to", "that", "is", "so"));

    /** Sends what was heard to the page: the command-word version first, the free version as a second guess. */
    private static boolean deliver(int id, String cmd, String free) {
        if (id != session) return false;
        boolean cOk = !cmd.isEmpty() && !NOISE.contains(cmd), fOk = !free.isEmpty() && !NOISE.contains(free);
        if (!cOk && !fOk) return false;
        try {
            LiveState.put("buddyHeard", new JSONObject().put("text", cOk ? cmd : free).put("alt", fOk ? free : "").put("at", System.currentTimeMillis()));
        } catch (Exception ignored) { }
        return true;
    }

    private static void done(String state) {
        stopService();
        Buddy.duck(false);
        LiveState.put("buddyMic", state);
        ui.removeCallbacks(release);
        ui.postDelayed(release, 180000);
    }

    /** Switch accent: the other model is loaded the next time Pip listens. */
    static void accent(String a) {
        String n = "us".equals(a) ? "us" : "in";
        if (n.equals(accent)) return;
        boolean wasKeep = keep;
        stop();
        accent = n; shipped = null; broken = false;
        if (model != null && !loading) { try { model.close(); } catch (Throwable ignored) { } model = null; }
        if (wasKeep && act != null) listen(act, true);
    }

    static void stop() {
        keep = false;
        if (worker == null) return;
        stopService();
        ui.removeCallbacks(release);
        ui.postDelayed(release, 180000);
    }

    private static void stopService() {
        ui.removeCallbacks(unmute);
        session++; // the listening thread sees this and stops; late results are dropped
        worker = null;
        paused = false;
    }

    /** Free the model's memory when the ears haven't been used for a while. */
    private static final Runnable release = () -> {
        if (worker != null || model == null) return;
        try { model.close(); } catch (Throwable ignored) { }
        model = null;
    };
}

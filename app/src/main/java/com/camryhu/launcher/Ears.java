package com.camryhu.launcher;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;
import org.vosk.android.StorageService;

import java.io.IOException;

/**
 * Pip's own ears: offline speech recognition with Vosk and its small English model, which is
 * built into the app (assets/model-en-us), so no Google app, internet or setup is needed.
 *
 * A tap listens for one phrase (up to 10 s). Keep listening leaves the microphone open and hears
 * phrase after phrase without restarting (no beeps). Pip's own voice pauses it so it never hears itself.
 * The model is unpacked once (about 10 s) and freed again after 3 minutes without listening.
 */
final class Ears {
    private static final String ASSET = "model-en-us";
    private static final float RATE = 16000f;
    private static final Handler ui = new Handler(Looper.getMainLooper());

    private static Model model;
    private static boolean loading, broken, keep, paused;
    private static SpeechService service;
    private static Recognizer rec;
    private static int session;
    private static Activity act;
    private static Boolean shipped;

    private Ears() {}

    /** True when the model is in the app and hasn't failed to load. */
    static boolean usable(Activity a) {
        if (broken) return false;
        if (shipped == null) {
            try { shipped = a.getAssets().list(ASSET).length > 0; } catch (Exception e) { shipped = false; }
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
        StorageService.unpack(a.getApplicationContext(), ASSET, "model",
                m -> { loading = false; model = m; if (act != null) start(); },
                e -> { loading = false; broken = true; LiveState.put("buddyMic", "unavailable"); });
    }

    private static void start() {
        stopService();
        try {
            rec = new Recognizer(model, RATE);
            service = new SpeechService(rec, RATE);
            paused = false;
            RecognitionListener l = listener(++session);
            if (keep) service.startListening(l);
            else { Buddy.duck(true); service.startListening(l, 10000); }
            LiveState.put("buddyMic", "listening");
            long wait = Buddy.muteUntil - System.currentTimeMillis();
            if (wait > 0) mute(Buddy.muteUntil);
        } catch (Throwable e) {
            stopService();
            broken = true; // fall back to Android's recogniser next time
            LiveState.put("buddyMic", "error");
        }
    }

    /** Pip is talking until this time: stop hearing for now. */
    static void mute(long until) {
        if (service == null) return;
        long wait = until - System.currentTimeMillis();
        if (wait <= 0) return;
        if (!paused) { paused = true; try { service.setPause(true); } catch (Throwable ignored) { } }
        ui.removeCallbacks(unmute);
        ui.postDelayed(unmute, wait + 300);
    }

    private static final Runnable unmute = () -> {
        if (service == null) return;
        if (System.currentTimeMillis() < Buddy.muteUntil) { mute(Buddy.muteUntil); return; }
        paused = false;
        try { service.setPause(false); } catch (Throwable ignored) { }
    };

    /** Each listening session gets its own listener, so a late result from an old one is ignored. */
    private static RecognitionListener listener(final int id) {
        return new RecognitionListener() {
            @Override public void onPartialResult(String hyp) { }
            @Override public void onResult(String hyp) { if (id == session) heard(hyp); }
            @Override public void onFinalResult(String hyp) { if (id != session) return; heard(hyp); if (!keep && service != null) done("idle"); }
            @Override public void onError(Exception e) { if (id == session) done("error"); }
            @Override public void onTimeout() { if (id == session) done("nospeech"); }
        };
    }

    /** Words the recogniser makes up from background noise. */
    private static final java.util.Set<String> NOISE = new java.util.HashSet<>(java.util.Arrays.asList(
            "the", "a", "an", "uh", "um", "huh", "hmm", "mm", "oh", "ah", "and", "but", "it", "i", "you", "he", "her", "in", "of", "to"));

    private static void heard(String json) {
        String text = "";
        try { text = new JSONObject(json).optString("text", "").trim(); } catch (Exception ignored) { }
        if (text.isEmpty() || NOISE.contains(text) || paused || System.currentTimeMillis() < Buddy.muteUntil) return;
        try { LiveState.put("buddyHeard", new JSONObject().put("text", text).put("at", System.currentTimeMillis())); } catch (Exception ignored) { }
        if (!keep) done("idle"); // one phrase per tap
    }

    private static void done(String state) {
        stopService();
        Buddy.duck(false);
        LiveState.put("buddyMic", state);
        ui.removeCallbacks(release);
        ui.postDelayed(release, 180000);
    }

    static void stop() {
        keep = false;
        if (service == null) return;
        stopService();
        ui.removeCallbacks(release);
        ui.postDelayed(release, 180000);
    }

    private static void stopService() {
        ui.removeCallbacks(unmute);
        session++; // results still on their way from this session are dropped
        if (service != null) {
            try { service.stop(); } catch (Throwable ignored) { }
            try { service.shutdown(); } catch (Throwable ignored) { }
            service = null;
        }
        if (rec != null) { try { rec.close(); } catch (Throwable ignored) { } rec = null; }
        paused = false;
    }

    /** Free the model's memory when the ears haven't been used for a while. */
    private static final Runnable release = () -> {
        if (service != null || model == null) return;
        try { model.close(); } catch (Throwable ignored) { }
        model = null;
    };
}

package com.camryhu.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;

import com.k2fsa.sherpa.onnx.OfflineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OfflineStream;
import com.k2fsa.sherpa.onnx.SileroVadModelConfig;
import com.k2fsa.sherpa.onnx.SpeechSegment;
import com.k2fsa.sherpa.onnx.Vad;
import com.k2fsa.sherpa.onnx.VadModelConfig;

import org.json.JSONObject;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Pip's ears, all offline: the Silero voice detector finds where you start and stop talking, and
 * Moonshine Base (a modern speech-to-text model, good with accents) writes down what you said.
 * Both run with sherpa-onnx, from assets/asr, so no Google app, internet or setup is needed.
 *
 * A tap listens for one phrase (10 s to start talking). Keep listening hears phrase after phrase.
 * While you talk, the words so far are shown live (LiveState "buddyHearing"); the sound level goes
 * to "earsLevel" so the page can show the microphone is working. Pip's own voice pauses it.
 * If the head unit's usual microphone input gives only silence, other inputs are tried.
 * The models are freed after 3 minutes without listening.
 */
final class Ears {
    private static final int RATE = 16000;
    private static final int WIN = 512; // Silero's window (32 ms)
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static final ExecutorService DEC = Executors.newSingleThreadExecutor();

    private static OfflineRecognizer asr;
    private static Vad vad;
    private static volatile boolean loading, broken, keep, paused;
    private static volatile int session;
    private static Activity act;
    private static Boolean shipped;
    private static Thread worker;
    private static volatile long until;

    /** Microphone inputs to try, best first. */
    private static final int[] SOURCES = {MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.DEFAULT, MediaRecorder.AudioSource.CAMCORDER, MediaRecorder.AudioSource.VOICE_COMMUNICATION};
    private static final String[] SOURCE_NAMES = {"voice recognition", "mic", "default", "camcorder", "voice call"};

    private Ears() {}

    static boolean usable(Activity a) {
        if (broken) return false;
        if (shipped == null) {
            try { shipped = Arrays.asList(a.getAssets().list("asr")).contains("encoder_model.ort"); } catch (Exception e) { shipped = false; }
        }
        return shipped;
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("ears", Context.MODE_PRIVATE); }

    static void listen(Activity a, boolean keepOn) {
        act = a;
        keep = keepOn;
        ui.removeCallbacks(release);
        if (asr != null && vad != null) { start(); return; }
        if (loading) return;
        loading = true;
        LiveState.put("buddyMic", "loading");
        final AssetManager am = a.getApplicationContext().getAssets();
        DEC.execute(() -> {
            try {
                if (vad == null) {
                    SileroVadModelConfig s = new SileroVadModelConfig();
                    s.setModel("asr/silero_vad.onnx");
                    s.setThreshold(0.35f);
                    s.setMinSilenceDuration(0.6f);
                    s.setMinSpeechDuration(0.2f);
                    s.setWindowSize(WIN);
                    s.setMaxSpeechDuration(8f);
                    VadModelConfig vc = new VadModelConfig();
                    vc.setSileroVadModelConfig(s);
                    vc.setSampleRate(RATE);
                    vc.setNumThreads(1);
                    vc.setProvider("cpu");
                    vad = new Vad(am, vc);
                }
                if (asr == null) {
                    OfflineMoonshineModelConfig m = new OfflineMoonshineModelConfig();
                    m.setEncoder("asr/encoder_model.ort");
                    m.setMergedDecoder("asr/decoder_model_merged.ort");
                    OfflineModelConfig mc = new OfflineModelConfig();
                    mc.setMoonshine(m);
                    mc.setTokens("asr/tokens.txt");
                    mc.setNumThreads(4);
                    mc.setProvider("cpu");
                    mc.setDebug(false);
                    OfflineRecognizerConfig rc = new OfflineRecognizerConfig();
                    rc.setModelConfig(mc);
                    asr = new OfflineRecognizer(am, rc);
                }
                ui.post(() -> { loading = false; if (act != null) start(); });
            } catch (Throwable e) {
                android.util.Log.w("CamryHU.Ears", "load failed", e);
                ui.post(() -> { loading = false; broken = true; LiveState.put("buddyMic", "unavailable"); });
            }
        });
    }

    /** Pip's command words: not needed by Moonshine (it knows all English words); kept for the page's call. */
    static void words(String json) { }

    private static void start() {
        stopService();
        final int id = ++session;
        paused = false;
        if (!keep) { Buddy.duck(true); until = System.currentTimeMillis() + 10000; } else until = Long.MAX_VALUE;
        LiveState.put("buddyMic", "listening");
        final Context c = act.getApplicationContext();
        worker = new Thread(() -> run(c, id), "pip-ears");
        worker.setPriority(Thread.MAX_PRIORITY - 1);
        worker.start();
        if (Buddy.muteUntil > System.currentTimeMillis()) mute(Buddy.muteUntil);
    }

    private static AudioRecord open(int source) {
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        try {
            AudioRecord ar = new AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, RATE));
            if (ar.getState() != AudioRecord.STATE_INITIALIZED) { ar.release(); return null; }
            ar.startRecording();
            if (ar.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) { ar.release(); return null; }
            return ar;
        } catch (Throwable e) { return null; }
    }

    /** Reads the microphone, finds speech, and writes it down. */
    private static void run(final Context c, final int id) {
        AudioRecord ar = null;
        final Vad v = vad;
        try {
            int pick = prefs(c).getInt("source", 0), tried = 0;
            ar = open(SOURCES[pick]);
            while (ar == null && tried < SOURCES.length) { pick = (pick + 1) % SOURCES.length; tried++; ar = open(SOURCES[pick]); }
            if (ar == null) throw new IllegalStateException("mic");
            report(c, pick);
            v.reset();

            short[] buf = new short[WIN];
            float[] win = new float[WIN];
            // The words so far, while you talk: kept from just before the voice detector noticed speech.
            float[] cur = new float[RATE * 12];
            int curN = 0;
            float[] pre = new float[RATE / 2];
            int preAt = 0;
            boolean speaking = false, any = false, wasPaused = false;
            long lastPartial = 0, lastLevel = 0, heardSound = 0, opened = System.currentTimeMillis();
            float peak = 0.02f, level = 0;
            final AtomicBoolean busy = new AtomicBoolean(false);

            while (id == session) {
                int n = ar.read(buf, 0, WIN);
                if (n < 0) throw new IllegalStateException("read " + n);
                if (n < WIN) continue;
                long now = System.currentTimeMillis();
                boolean mutedNow = paused || now < Buddy.muteUntil;
                if (mutedNow) { wasPaused = true; continue; }
                if (wasPaused) { v.reset(); speaking = false; curN = 0; wasPaused = false; }

                // Loudness, and automatic gain for quiet car microphones (up to 24x; tested on quiet, noisy speech).
                float max = 0;
                for (int i = 0; i < WIN; i++) { float x = buf[i] / 32768f; win[i] = x; float ax = Math.abs(x); if (ax > max) max = ax; }
                if (max > 0.0005f) heardSound = now;
                peak = Math.max(max, peak * 0.995f);
                float gain = Math.max(1f, Math.min(24f, 0.35f / Math.max(peak, 0.002f)));
                for (int i = 0; i < WIN; i++) win[i] = Math.max(-1f, Math.min(1f, win[i] * gain));
                level = Math.max(max * gain, level * 0.85f);
                if (now - lastLevel > 150) {
                    lastLevel = now;
                    try { LiveState.put("earsLevel", new JSONObject().put("v", Math.round(Math.min(1f, level) * 100)).put("at", now)); } catch (Exception ignored) { }
                }

                // Only silence (digital zeros) after 1.5 s: this input isn't the car microphone; try the next one.
                if (heardSound == 0 && now - opened > 1500) {
                    ar.stop(); ar.release(); ar = null;
                    int next = pick;
                    for (int k = 0; k < SOURCES.length && ar == null; k++) { next = (next + 1) % SOURCES.length; if (next != pick) ar = open(SOURCES[next]); }
                    if (ar == null) throw new IllegalStateException("mic silent");
                    pick = next; opened = now; report(c, pick);
                    continue;
                }

                v.acceptWaveform(win);
                boolean sp = v.isSpeechDetected();
                if (sp && !speaking) {
                    speaking = true; curN = 0;
                    for (int i = 0; i < pre.length; i++) cur[curN++] = pre[(preAt + i) % pre.length];
                    if (!keep) until = Math.max(until, now + 12000);
                    try { LiveState.put("buddyHearing", new JSONObject().put("text", "").put("talking", true).put("at", now)); } catch (Exception ignored) { }
                }
                if (speaking) {
                    int k = Math.min(WIN, cur.length - curN);
                    System.arraycopy(win, 0, cur, curN, k); curN += k;
                    // Live words: write down what's been said so far, about every 1.2 s, if the decoder is free.
                    if (now - lastPartial > 1200 && curN > RATE && busy.compareAndSet(false, true)) {
                        lastPartial = now;
                        final float[] copy = Arrays.copyOfRange(cur, Math.max(0, curN - RATE * 7), curN);
                        DEC.execute(() -> {
                            try {
                                if (id != session) return;
                                String t = decode(copy);
                                if (!t.isEmpty() && id == session)
                                    LiveState.put("buddyHearing", new JSONObject().put("text", t).put("talking", true).put("at", System.currentTimeMillis()));
                            } catch (Throwable ignored) { } finally { busy.set(false); }
                        });
                    }
                }
                for (int i = 0; i < WIN; i++) { pre[preAt] = win[i]; preAt = (preAt + 1) % pre.length; }

                while (!v.empty()) {
                    SpeechSegment seg = v.front();
                    v.pop();
                    speaking = false; curN = 0;
                    final float[] padded = seg.getSamples(); // decode() pads and evens the loudness
                    if (padded.length < RATE / 4) continue;
                    any = true;
                    final boolean last = !keep;
                    DEC.execute(() -> {
                        if (id != session && !last) return;
                        String t = "";
                        try { t = decode(padded); } catch (Throwable ignored) { }
                        try { LiveState.put("buddyHearing", new JSONObject().put("text", t).put("talking", false).put("at", System.currentTimeMillis())); } catch (Exception ignored) { }
                        deliver(t);
                    });
                    if (last) break;
                }
                if (!keep && (any || now > until)) {
                    final String st = any ? "idle" : "nospeech";
                    ui.post(() -> { if (id == session) done(st); });
                    break;
                }
            }
        } catch (Throwable e) {
            if (id == session) {
                final boolean micBusy = String.valueOf(e.getMessage()).startsWith("mic");
                android.util.Log.w("CamryHU.Ears", "listening stopped", e);
                ui.post(() -> { if (id == session) { if (!micBusy) broken = true; done(micBusy ? "busy" : "error"); } });
            }
        } finally {
            if (ar != null) { try { ar.stop(); } catch (Throwable ignored) { } ar.release(); }
        }
    }

    private static void report(Context c, int pick) {
        prefs(c).edit().putInt("source", pick).apply();
        try { LiveState.put("earsInfo", new JSONObject().put("input", SOURCE_NAMES[pick]).put("at", System.currentTimeMillis())); } catch (Exception ignored) { }
    }

    /** Writes down a piece of speech. Moonshine fails on more than about 12 s, so long speech goes in pieces of up to 7 s. */
    private static String decode(float[] samples) {
        OfflineRecognizer r = asr;
        if (r == null) return "";
        int max = RATE * 7, parts = (samples.length + max - 1) / max;
        StringBuilder out = new StringBuilder();
        for (int k = 0; k < parts; k++) {
            int a = samples.length * k / parts, b = samples.length * (k + 1) / parts;
            float[] x = Arrays.copyOfRange(samples, a, b);
            // Even loudness for the model.
            float pk = 1e-4f;
            for (float v : x) pk = Math.max(pk, Math.abs(v));
            float g = Math.min(20f, 0.7f / pk);
            float[] padded = new float[x.length + RATE / 2];
            for (int i = 0; i < x.length; i++) padded[RATE / 5 + i] = x[i] * g;
            OfflineStream st = r.createStream();
            try {
                st.acceptWaveform(padded, RATE);
                r.decode(st);
                out.append(' ').append(r.getResult(st).getText());
            } finally { st.release(); }
        }
        return clean(out.toString());
    }

    /** Lower case, no punctuation (keeps apostrophes), no runaway repeats. */
    static String clean(String t) {
        if (t == null) return "";
        String s = t.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9' ]+", " ").replaceAll("\\s+", " ").trim();
        // Speech models sometimes repeat a word forever on noise: "the the the the".
        s = s.replaceAll("\\b(\\w+)( \\1\\b){2,}", "$1");
        return s;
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

    /** Words made up from background noise. */
    private static final Set<String> NOISE = new HashSet<>(Arrays.asList(
            "the", "a", "an", "uh", "um", "huh", "hmm", "mm", "oh", "ah", "and", "but", "it", "i", "you", "he", "her", "in", "of", "to", "that", "is", "so",
            "thank you", "thanks", "bye", "you know", "okay", "yeah"));

    private static void deliver(String t) {
        if (t.isEmpty() || NOISE.contains(t)) return;
        try { LiveState.put("buddyHeard", new JSONObject().put("text", t).put("alt", t).put("at", System.currentTimeMillis())); } catch (Exception ignored) { }
    }

    private static void done(String state) {
        stopService();
        Buddy.duck(false);
        LiveState.put("buddyMic", state);
        ui.removeCallbacks(release);
        ui.postDelayed(release, 180000);
    }

    static void accent(String a) { }

    static void stop() {
        keep = false;
        if (worker == null) return;
        stopService();
        Buddy.duck(false);
        LiveState.put("buddyMic", "idle");
        ui.removeCallbacks(release);
        ui.postDelayed(release, 180000);
    }

    private static void stopService() {
        ui.removeCallbacks(unmute);
        session++; // the listening thread sees this and stops
        worker = null;
        paused = false;
    }

    /** Free the models' memory when the ears haven't been used for a while. */
    private static final Runnable release = () -> {
        if (worker != null || loading) return;
        DEC.execute(() -> {
            if (worker != null) return;
            try { if (asr != null) asr.release(); } catch (Throwable ignored) { }
            try { if (vad != null) vad.release(); } catch (Throwable ignored) { }
            asr = null; vad = null;
        });
    };
}

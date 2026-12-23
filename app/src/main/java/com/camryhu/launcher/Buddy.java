package com.camryhu.launcher;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Voice for the robot buddy page. Listens with the built-in offline recogniser (Vosk, its small
 * English model ships inside the app), and falls back to Android's speech recognition if that
 * can't start. Talks with text to speech, in a higher, cheerful voice.
 * The page gets "buddyMic" (idle, loading, listening, error, no-permission, unavailable) and "buddyHeard" {text, at}.
 */
final class Buddy {
    static final int REQ_MIC = 7;
    private static SpeechRecognizer rec;
    private static TextToSpeech tts;
    private static boolean ttsReady, keep, speaking, preferOffline = true, active;
    private static Activity act;
    /** Pip's own voice (eSpeak in the page) is talking until this time: don't listen, or it hears itself. */
    static long muteUntil;
    private static int fails;

    private Buddy() {}

    /** Start (on) or stop listening. keepOn: listen again after each phrase until stopped. */
    static void listen(Activity a, boolean on, boolean keepOn) {
        act = a;
        keep = on && keepOn;
        if (!on) { stop(); return; }
        if (a.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            LiveState.put("buddyMic", "no-permission");
            a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        if (Ears.usable(a)) { Ears.listen(a, keep); return; }
        if (!SpeechRecognizer.isRecognitionAvailable(a)) { LiveState.put("buddyMic", "unavailable"); return; }
        // A tap always listens, even with music on: the music is turned down while Pip listens.
        fails = 0;
        long wait = muteUntil - System.currentTimeMillis();
        if (wait > 0) { again(wait + 300); return; }
        start();
    }

    /** The page is about to talk for about ms milliseconds. */
    static void busy(long ms) {
        muteUntil = Math.max(muteUntil, System.currentTimeMillis() + Math.min(ms, 20000));
        Ears.mute(muteUntil);
        if (active && rec != null) {
            try { rec.cancel(); } catch (Exception ignored) { }
            active = false; duck(false);
            again(muteUntil - System.currentTimeMillis() + 300);
        }
    }

    static void onPermission(Activity a) {
        if (a.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen(a, true, keep);
        else LiveState.put("buddyMic", "no-permission");
    }

    private static void start() {
        if (act == null) return;
        try {
            if (rec == null) {
                rec = SpeechRecognizer.createSpeechRecognizer(act);
                rec.setRecognitionListener(new RecognitionListener() {
                    @Override public void onReadyForSpeech(Bundle b) { active = true; LiveState.put("buddyMic", "listening"); }
                    @Override public void onBeginningOfSpeech() { }
                    @Override public void onRmsChanged(float v) { }
                    @Override public void onBufferReceived(byte[] b) { }
                    @Override public void onEndOfSpeech() { }
                    @Override public void onPartialResults(Bundle b) { }
                    @Override public void onEvent(int t, Bundle b) { }
                    @Override public void onError(int e) {
                        active = false; duck(false);
                        String st; long wait = 700;
                        switch (e) {
                            case SpeechRecognizer.ERROR_NO_MATCH: st = "nomatch"; break;
                            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: st = "nospeech"; break;
                            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: st = "busy"; wait = 1500; break;
                            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: st = "no-permission"; keep = false; break;
                            case SpeechRecognizer.ERROR_NETWORK: case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: case SpeechRecognizer.ERROR_SERVER: case 12: case 13:
                                // No offline English: try once more allowing the online service, then give up.
                                if (preferOffline) { preferOffline = false; start(); return; }
                                st = "network"; wait = 8000; break;
                            case SpeechRecognizer.ERROR_CLIENT:
                                try { rec.destroy(); } catch (Exception ignored) { }
                                rec = null; st = "error"; break;
                            default: st = "error";
                        }
                        fails++;
                        // Keep listening quietly through silence; back off if it keeps failing.
                        if (keep && fails >= 6) { wait = 10000; fails = 0; }
                        LiveState.put("buddyMic", keep && ("nomatch".equals(st) || "nospeech".equals(st)) ? "listening" : st);
                        again(wait);
                    }
                    @Override public void onResults(Bundle b) {
                        active = false; fails = 0; duck(false);
                        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                        boolean ownVoice = System.currentTimeMillis() < muteUntil;
                        if (r != null && !r.isEmpty() && !ownVoice) {
                            try { LiveState.put("buddyHeard", new JSONObject().put("text", r.get(0)).put("at", System.currentTimeMillis())); }
                            catch (Exception ignored) { }
                        }
                        LiveState.put("buddyMic", keep ? "listening" : "idle");
                        again(2500); // let the buddy answer before listening again
                    }
                });
            }
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-AU");
            i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOffline);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, act.getPackageName());
            rec.cancel();
            duck(true);
            rec.startListening(i);
            LiveState.put("buddyMic", "listening");
        } catch (Exception e) {
            LiveState.put("buddyMic", "unavailable");
        }
    }

    private static void again(long delay) {
        if (!keep || act == null) return;
        act.getWindow().getDecorView().postDelayed(new Runnable() { @Override public void run() {
            if (!keep) return;
            if (speaking) { again(800); return; }
            long mute = muteUntil - System.currentTimeMillis();
            if (mute > 0) { again(mute + 300); return; }
            start();
        } }, delay);
    }

    // No "is music active" check here: Pip's own page sounds count as music to Android, so it was
    // always true and keep listening never started. The page stops keep listening while real music plays.

    /** Turn other audio down while the microphone is open, and back up afterwards. */
    private static android.media.AudioFocusRequest focus;
    private static boolean ducked;
    static void duck(boolean on) {
        if (act == null || on == ducked) return;
        try {
            android.media.AudioManager am = (android.media.AudioManager) act.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            if (focus == null) focus = new android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(new android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .build();
            if (on) am.requestAudioFocus(focus); else am.abandonAudioFocusRequest(focus);
            ducked = on;
        } catch (Exception ignored) { }
    }

    static void stop() {
        Ears.stop();
        CuteVoice.stop();
        duck(false);
        keep = false; active = false;
        try { if (rec != null) { rec.cancel(); rec.destroy(); } } catch (Exception ignored) { }
        rec = null;
        LiveState.put("buddyMic", "idle");
    }

    /** Pip's sound settings (volume, balance) for the phone voice too. */
    static volatile float volume = 1f, balance = 0f;

    /** Says a line in the head unit's own text-to-speech voice. */
    static void sayPhone(Context c, final String text) { say(c, text); }

    /** Says a line in the buddy's voice. */
    static void say(Context c, final String text) {
        if (tts == null) {
            tts = new TextToSpeech(c.getApplicationContext(), new TextToSpeech.OnInitListener() {
                @Override public void onInit(int status) {
                    ttsReady = status == TextToSpeech.SUCCESS;
                    if (!ttsReady) return;
                    int r = tts.setLanguage(new Locale("en", "AU"));
                    if (r < 0) tts.setLanguage(Locale.ENGLISH);
                    tts.setPitch(1.6f);
                    tts.setSpeechRate(1.08f);
                    tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                        @Override public void onStart(String id) { speaking = true; }
                        @Override public void onDone(String id) { speaking = false; }
                        @Override public void onError(String id) { speaking = false; }
                    });
                    speak(text);
                }
            });
            return;
        }
        if (ttsReady) speak(text);
    }

    private static void speak(String text) {
        if (text == null || text.isEmpty()) return;
        speaking = true;
        android.os.Bundle p = new android.os.Bundle();
        p.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, Math.min(1f, volume));
        p.putFloat(TextToSpeech.Engine.KEY_PARAM_PAN, balance);
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, p, "buddy");
    }
}

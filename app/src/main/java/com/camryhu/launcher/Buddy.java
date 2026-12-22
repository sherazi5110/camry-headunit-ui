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
 * Voice for the robot buddy page. Listens with Android's speech recognition (offline when the
 * head unit has offline speech installed) and talks with text to speech, in a higher, cheerful voice.
 * The page gets "buddyMic" (idle, listening, error, no-permission, unavailable) and "buddyHeard" {text, at}.
 */
final class Buddy {
    static final int REQ_MIC = 7;
    private static SpeechRecognizer rec;
    private static TextToSpeech tts;
    private static boolean ttsReady, keep, speaking;
    private static Activity act;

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
        if (!SpeechRecognizer.isRecognitionAvailable(a)) { LiveState.put("buddyMic", "unavailable"); return; }
        if (musicPlaying()) { LiveState.put("buddyMic", "music"); again(3000); return; }
        start();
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
                    @Override public void onReadyForSpeech(Bundle b) { LiveState.put("buddyMic", "listening"); }
                    @Override public void onBeginningOfSpeech() { }
                    @Override public void onRmsChanged(float v) { }
                    @Override public void onBufferReceived(byte[] b) { }
                    @Override public void onEndOfSpeech() { }
                    @Override public void onPartialResults(Bundle b) { }
                    @Override public void onEvent(int t, Bundle b) { }
                    @Override public void onError(int e) {
                        LiveState.put("buddyMic", keep ? "listening" : "error");
                        again(e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ? 1500 : 600);
                    }
                    @Override public void onResults(Bundle b) {
                        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                        if (r != null && !r.isEmpty()) {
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
            i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, act.getPackageName());
            rec.cancel();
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
            // Never take the microphone while music plays: speech recognition can pause it.
            if (musicPlaying()) { LiveState.put("buddyMic", "music"); again(3000); return; }
            start();
        } }, delay);
    }

    private static boolean musicPlaying() {
        try {
            android.media.AudioManager am = (android.media.AudioManager) act.getSystemService(Context.AUDIO_SERVICE);
            return am != null && am.isMusicActive();
        } catch (Exception e) { return false; }
    }

    static void stop() {
        keep = false;
        try { if (rec != null) { rec.cancel(); rec.destroy(); } } catch (Exception ignored) { }
        rec = null;
        LiveState.put("buddyMic", "idle");
    }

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
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "buddy");
    }
}

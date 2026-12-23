package com.camryhu.launcher;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.camryhu.companion.LlamaNative;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pip's chat brain: a small language model (Qwen2.5 0.5B Instruct, about 400 MB) run offline with
 * llama.cpp, for short open-ended chats. The model is downloaded once (Wi-Fi or hotspot) and kept on
 * the head unit. It is memory-mapped, uses 4 cores while it thinks, and is let go after 5 quiet minutes.
 *
 * Speed: Pip's personality and example chats always come first in the prompt and stay in the model's
 * cache, so each reply only reads the new words. warm() reads them ahead of time when Pip opens.
 * The reply is sent a sentence at a time (LiveState "brainPart"), so Pip starts talking early.
 */
final class Brain {
    static final String FILE = "Qwen2.5-0.5B-Instruct-Q4_K_M.gguf";
    static final String URL_ = "https://huggingface.co/bartowski/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/" + FILE;
    static final long BYTES = 397_808_192L;
    static final String OLD = "SmolLM2-360M-Instruct-Q4_K_M.gguf";

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final ExecutorService NET = Executors.newSingleThreadExecutor();
    private static long handle;
    private static volatile boolean downloading;
    private static volatile int ask;

    private Brain() {}

    static File file(Context c) {
        File dir = c.getExternalFilesDir("brain");
        if (dir == null) dir = new File(c.getFilesDir(), "brain");
        dir.mkdirs();
        return new File(dir, FILE);
    }

    static boolean ready(Context c) { File f = file(c); return LlamaNative.AVAILABLE && f.isFile() && f.length() == BYTES; }

    static void report(Context c, String state, int pct, String why) {
        try { LiveState.put("brain", new JSONObject().put("state", state).put("pct", pct).put("why", why == null ? "" : why)); } catch (Exception ignored) { }
    }

    static void status(Context c) {
        new File(file(c).getParentFile(), OLD).delete(); // the earlier, smaller brain
        new File(file(c).getParentFile(), OLD + ".part").delete();
        if (!LlamaNative.AVAILABLE) report(c, "unsupported", 0, null);
        else if (downloading) return;
        else if (ready(c)) report(c, "ready", 100, null);
        else { File p = new File(file(c).getPath() + ".part"); report(c, "none", p.isFile() ? (int) (p.length() * 100 / BYTES) : 0, null); }
    }

    /** Downloads the model (resumes a broken download). */
    static void download(Context ctx) {
        final Context c = ctx.getApplicationContext();
        if (downloading || ready(c)) { status(c); return; }
        downloading = true;
        NET.execute(() -> {
            File part = new File(file(c).getPath() + ".part");
            try {
                long have = part.isFile() ? part.length() : 0;
                if (have >= BYTES) { part.delete(); have = 0; }
                HttpURLConnection h = (HttpURLConnection) new URL(URL_).openConnection();
                h.setConnectTimeout(15000); h.setReadTimeout(30000); h.setInstanceFollowRedirects(true);
                h.setRequestProperty("User-Agent", "CamryHU-launcher/1.0");
                if (have > 0) h.setRequestProperty("Range", "bytes=" + have + "-");
                int code = h.getResponseCode();
                // Old Android does not follow a redirect to another host by itself.
                for (int hops = 0; hops < 5 && (code == 301 || code == 302 || code == 303 || code == 307 || code == 308); hops++) {
                    String loc = h.getHeaderField("Location"); h.disconnect();
                    h = (HttpURLConnection) new URL(new URL(URL_), loc).openConnection();
                    h.setConnectTimeout(15000); h.setReadTimeout(30000);
                    if (have > 0) h.setRequestProperty("Range", "bytes=" + have + "-");
                    code = h.getResponseCode();
                }
                if (code == 200) have = 0; else if (code != 206) throw new Exception("HTTP " + code);
                try (InputStream in = h.getInputStream(); RandomAccessFile out = new RandomAccessFile(part, "rw")) {
                    out.seek(have); out.setLength(have);
                    byte[] buf = new byte[1 << 16]; int n, lastPct = -1; long got = have;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n); got += n;
                        int pct = (int) (got * 100 / BYTES);
                        if (pct != lastPct) { lastPct = pct; report(c, "downloading", pct, null); }
                    }
                }
                h.disconnect();
                if (part.length() != BYTES) throw new Exception("incomplete (" + part.length() / 1048576 + " MB)");
                if (!part.renameTo(file(c))) throw new Exception("could not save");
                downloading = false;
                report(c, "ready", 100, null);
            } catch (Exception e) {
                downloading = false;
                report(c, "error", part.isFile() ? (int) (part.length() * 100 / BYTES) : 0, e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        });
    }

    static void delete(Context c) {
        WORK.execute(() -> { free(); file(c).delete(); new File(file(c).getPath() + ".part").delete(); status(c); });
    }

    private static String prompt(JSONObject o, boolean forReply) throws Exception {
        StringBuilder p = new StringBuilder();
        p.append("<|im_start|>system\n").append(o.optString("sys")).append("<|im_end|>\n");
        JSONArray t = o.optJSONArray("turns");
        for (int i = 0; t != null && i < t.length(); i++) {
            JSONArray r = t.getJSONArray(i);
            p.append("<|im_start|>").append(r.getString(0)).append('\n').append(r.getString(1)).append("<|im_end|>\n");
        }
        if (forReply) p.append("<|im_start|>assistant\n");
        return p.toString();
    }

    private static boolean open(Context c) throws Exception {
        if (handle != 0) return true;
        if (!ready(c)) throw new Exception("not downloaded");
        handle = LlamaNative.nativeLoad(file(c).getPath(), 1024, 4, true);
        if (handle == 0) throw new Exception("load failed");
        return true;
    }

    /** Loads the brain and reads Pip's personality and examples ahead of time. json: {"sys":..., "turns":[examples]} */
    static void warm(Context ctx, String json) {
        final Context c = ctx.getApplicationContext();
        if (!ready(c)) return;
        UI.removeCallbacks(release);
        WORK.execute(() -> {
            try {
                open(c);
                LlamaNative.nativeGenerate(handle, prompt(new JSONObject(json), false) + "<|im_start|>user\n", 1, 0.7f, 1.1f, 0.08f, 40, 1);
                report(c, "ready", 100, null);
            } catch (Throwable ignored) { }
            UI.postDelayed(release, 300000);
        });
    }

    /** Sentences finished so far (". ", "! ", "? " or the end). */
    private static int sentences(String t, boolean end) {
        int n = 0;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if ((ch == '.' || ch == '!' || ch == '?') && (i + 1 < t.length() ? t.charAt(i + 1) == ' ' || t.charAt(i + 1) == '\n' : end)) n++;
        }
        return n;
    }

    /**
     * One chat reply. json: {"id":n, "sys":"...", "turns":[["user","..."],["assistant","..."],...], "max":2}
     * Each finished sentence goes out as LiveState "brainPart" {id, text (all so far)}; the whole
     * answer as "brainReply" {id, text}. It stops after "max" sentences.
     */
    static void chat(Context ctx, String json) {
        final Context c = ctx.getApplicationContext();
        final int my = ++ask;
        if (handle != 0) LlamaNative.nativeCancel(handle);
        UI.removeCallbacks(release);
        WORK.execute(() -> {
            int id = 0; String text;
            try {
                JSONObject o = new JSONObject(json);
                id = o.optInt("id");
                final int fid = id, max = Math.max(1, o.optInt("max", 2)), len = Math.max(80, o.optInt("len", 140));
                if (my != ask) return;
                open(c);
                final int[] sent = {0};
                byte[] b = LlamaNative.nativeGenerateStream(handle, prompt(o, true), len > 200 ? 200 : 64, 0.6f, 1.1f, 0.08f, 40,
                        (int) (System.nanoTime() & 0x7fffffff), so -> {
                            if (my != ask) return false;
                            String t = new String(so, StandardCharsets.UTF_8);
                            int n = sentences(t, false);
                            if (n > sent[0]) {
                                sent[0] = n;
                                try { LiveState.put("brainPart", new JSONObject().put("id", fid).put("text", t.trim()).put("at", System.currentTimeMillis())); } catch (Exception ignored) { }
                            }
                            // Up to "max" sentences, but stop after two once it's getting long.
                            return n < max && !(n >= 2 && t.length() > len);
                        });
                text = b == null ? "" : new String(b, StandardCharsets.UTF_8).trim();
            } catch (Throwable e) {
                try { LiveState.put("brainReply", new JSONObject().put("id", id).put("text", "").put("error", String.valueOf(e.getMessage()))); } catch (Exception ignored) { }
                UI.postDelayed(release, 300000);
                return;
            }
            if (my == ask) {
                try { LiveState.put("brainReply", new JSONObject().put("id", id).put("text", text)); } catch (Exception ignored) { }
            }
            UI.postDelayed(release, 300000);
        });
    }

    private static void free() { if (handle != 0) { LlamaNative.nativeFree(handle); handle = 0; } }
    private static final Runnable release = () -> WORK.execute(Brain::free);
}

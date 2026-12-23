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
 * Pip's chat brain: a small language model (SmolLM2 360M, about 270 MB) run offline with llama.cpp,
 * for short open-ended chats. The model is downloaded once (Wi-Fi or hotspot) and kept on the head unit.
 * It is read from storage as needed (memory-mapped), uses 4 cores while it thinks, and is let go
 * after 5 quiet minutes.
 */
final class Brain {
    static final String FILE = "SmolLM2-360M-Instruct-Q4_K_M.gguf";
    static final String URL_ = "https://huggingface.co/bartowski/SmolLM2-360M-Instruct-GGUF/resolve/main/" + FILE;
    static final long BYTES = 270_590_880L;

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

    /**
     * One chat reply. json: {"id":n, "sys":"...", "turns":[["user","..."],["assistant","..."],...]}
     * The answer comes back as LiveState "brainReply" {id, text}.
     */
    static void chat(Context ctx, String json) {
        final Context c = ctx.getApplicationContext();
        final int my = ++ask;
        if (handle != 0) LlamaNative.nativeCancel(handle);
        UI.removeCallbacks(release);
        WORK.execute(() -> {
            int id = 0; String text = "";
            try {
                JSONObject o = new JSONObject(json);
                id = o.optInt("id");
                if (my != ask) return;
                if (handle == 0) {
                    if (!ready(c)) throw new Exception("not downloaded");
                    handle = LlamaNative.nativeLoad(file(c).getPath(), 768, 4, true);
                    if (handle == 0) throw new Exception("load failed");
                }
                StringBuilder p = new StringBuilder();
                p.append("<|im_start|>system\n").append(o.optString("sys")).append("<|im_end|>\n");
                JSONArray t = o.optJSONArray("turns");
                for (int i = 0; t != null && i < t.length(); i++) {
                    JSONArray r = t.getJSONArray(i);
                    p.append("<|im_start|>").append(r.getString(0)).append('\n').append(r.getString(1)).append("<|im_end|>\n");
                }
                p.append("<|im_start|>assistant\n");
                byte[] b = LlamaNative.nativeGenerate(handle, p.toString(), 48, 0.7f, 1.15f, 0.08f, 40, (int) (System.nanoTime() & 0x7fffffff));
                text = b == null ? "" : new String(b, StandardCharsets.UTF_8).trim();
            } catch (Throwable e) {
                text = "";
                try { LiveState.put("brainReply", new JSONObject().put("id", id).put("text", "").put("error", String.valueOf(e.getMessage()))); } catch (Exception ignored) { }
                UI.postDelayed(release, 300000);
                return;
            }
            try { LiveState.put("brainReply", new JSONObject().put("id", id).put("text", text)); } catch (Exception ignored) { }
            UI.postDelayed(release, 300000);
        });
    }

    private static void free() { if (handle != 0) { LlamaNative.nativeFree(handle); handle = 0; } }
    private static final Runnable release = () -> WORK.execute(Brain::free);
}

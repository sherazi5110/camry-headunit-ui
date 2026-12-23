package com.camryhu.companion

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.resume
import kotlin.random.Random

/**
 * Runs in its own process (android:process=":llm"), so the LLM's ~130 MB never sits in the
 * launcher's process, and the Low Memory Killer can only take this short-lived process.
 * Flow: bind -> MSG_GENERATE -> load model -> write batch -> free model -> MSG_RESULT ->
 * unbind -> process exits, so every byte goes back to the OS.
 */
class LlmWorkerService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var messenger: Messenger
    @Volatile private var engine: LlamaEngine? = null
    @Volatile private var cancelled = false

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("llm-batch", Process.THREAD_PRIORITY_BACKGROUND).also { it.start() }
        messenger = Messenger(Handler(thread.looper) { msg -> handle(msg); true })
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onUnbind(intent: Intent?): Boolean {
        cancelled = true
        engine?.cancel()
        // Nothing else lives in this process: end it so the OS reclaims all native memory.
        Handler(Looper.getMainLooper()).postDelayed({ stopSelf(); Process.killProcess(Process.myPid()) }, 300)
        return false
    }

    private fun handle(msg: Message) {
        if (msg.what != MSG_GENERATE) return
        val reply = msg.replyTo ?: return
        val data = msg.data
        val cfg = CompanionConfig(
            nCtx = data.getInt("nCtx"), nThreads = data.getInt("nThreads"), useMmap = data.getBoolean("useMmap"),
            temperature = data.getFloat("temp"), repeatPenalty = data.getFloat("repeat"), minP = data.getFloat("minP"),
            topK = data.getInt("topK"), maxTokens = data.getInt("maxTokens"), maxRerolls = data.getInt("rerolls"),
        )
        val kinds = data.getStringArray("kinds").orEmpty().map { LineKind.valueOf(it) }
        val recent = data.getStringArray("recent").orEmpty().toList()
        val out = Bundle()
        val t0 = SystemClock.elapsedRealtime()
        try {
            val e = LlamaEngine.open(data.getString("model").orEmpty(), cfg)
            if (e == null) {
                out.putString("error", if (LlamaNative.available) "model failed to load" else "native library missing")
            } else {
                engine = e
                out.putLong("loadMs", SystemClock.elapsedRealtime() - t0)
                out.putLong("rssLoadedKb", rssKb())
                val r = e.use { BatchWriter(cfg, Random(data.getLong("seed"))).write(it, kinds, recent) { cancelled } }
                engine = null
                out.putStringArray("kinds", r.lines.map { it.kind.name }.toTypedArray())
                out.putStringArray("lines", r.lines.map { it.text }.toTypedArray())
                out.putInt("rejected", r.rejected)
                out.putStringArray("reasons", r.reasons.toTypedArray())
            }
        } catch (t: Throwable) {
            out.putString("error", t.toString())
        }
        out.putLong("ms", SystemClock.elapsedRealtime() - t0)
        out.putLong("rssAfterFreeKb", rssKb())
        runCatching { reply.send(Message.obtain(null, MSG_RESULT).apply { this.data = out }) }
    }

    companion object {
        const val MSG_GENERATE = 1
        const val MSG_RESULT = 2

        fun rssKb(): Long = runCatching {
            File("/proc/self/status").readLines().first { it.startsWith("VmRSS:") }.split(Regex("\\s+"))[1].toLong()
        }.getOrDefault(-1L)
    }
}

/** Binds the :llm worker, sends one batch request and waits for the answer (or a timeout). */
class LlmClient(private val context: Context, private val cfg: CompanionConfig) {
    data class Batch(val lines: List<Line>, val rejected: Int, val ms: Long, val rssLoadedKb: Long, val error: String?)

    suspend fun generate(modelPath: String, kinds: List<LineKind>, recent: List<String>): Batch =
        withTimeoutOrNull(cfg.batchTimeoutMs) { request(modelPath, kinds, recent) }
            ?: Batch(emptyList(), 0, cfg.batchTimeoutMs, -1, "timed out")

    private suspend fun request(modelPath: String, kinds: List<LineKind>, recent: List<String>): Batch =
        suspendCancellableCoroutine { cont ->
            val main = Handler(Looper.getMainLooper())
            var bound = false
            lateinit var conn: ServiceConnection
            fun finish(b: Batch) {
                if (bound) { bound = false; runCatching { context.unbindService(conn) } }
                if (cont.isActive) cont.resume(b)
            }
            val replies = Messenger(Handler(Looper.getMainLooper()) { msg ->
                if (msg.what == LlmWorkerService.MSG_RESULT) {
                    val d = msg.data
                    val k = d.getStringArray("kinds").orEmpty()
                    val t = d.getStringArray("lines").orEmpty()
                    d.getStringArray("reasons")?.forEach { Log.d(TAG, "rejected $it") }
                    finish(Batch(k.indices.map { Line(LineKind.valueOf(k[it]), t[it]) }, d.getInt("rejected"),
                        d.getLong("ms"), d.getLong("rssLoadedKb", -1), d.getString("error")))
                }
                true
            })
            conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    val data = Bundle().apply {
                        putString("model", modelPath)
                        putInt("nCtx", cfg.nCtx); putInt("nThreads", cfg.nThreads); putBoolean("useMmap", cfg.useMmap)
                        putFloat("temp", cfg.temperature); putFloat("repeat", cfg.repeatPenalty); putFloat("minP", cfg.minP)
                        putInt("topK", cfg.topK); putInt("maxTokens", cfg.maxTokens); putInt("rerolls", cfg.maxRerolls)
                        putStringArray("kinds", kinds.map { it.name }.toTypedArray())
                        putStringArray("recent", recent.toTypedArray())
                        putLong("seed", Random.nextLong())
                    }
                    val m = Message.obtain(null, LlmWorkerService.MSG_GENERATE).apply { this.data = data; replyTo = replies }
                    runCatching { Messenger(service).send(m) }.onFailure { finish(Batch(emptyList(), 0, 0, -1, it.toString())) }
                }

                // The :llm process died mid-batch (most likely the Low Memory Killer).
                override fun onServiceDisconnected(name: ComponentName?) =
                    finish(Batch(emptyList(), 0, 0, -1, "worker process was killed"))
            }
            main.post {
                bound = context.bindService(Intent(context, LlmWorkerService::class.java), conn, Context.BIND_AUTO_CREATE)
                if (!bound) finish(Batch(emptyList(), 0, 0, -1, "could not bind worker"))
            }
            cont.invokeOnCancellation { main.post { finish(Batch(emptyList(), 0, 0, -1, "cancelled")) } }
        }

    companion object { const val TAG = "CompanionLLM" }
}

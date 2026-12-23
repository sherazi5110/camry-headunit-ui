package com.camryhu.companion

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.random.Random

/**
 * Owns the voice, sounds, line queue and LLM client, and performs every action
 * (talk, sing, dance, react...) one at a time. The scheduler decides *when*; the brain decides *how*.
 *
 * Memory lifecycle (the important part):
 *   idle/speaking:  voice loaded (~50-130 MB) + queue + animation. No LLM anywhere.
 *   refill():       voice unloaded -> :llm process loads SmolLM2 (~130 MB), writes 6-8 lines,
 *                   frees llama_context + llama_model, process exits -> voice reloads on next line.
 *   One line is always synthesised ahead ([prepared]), so Pip can still talk during a batch.
 */
class CompanionBrain(
    private val context: Context,
    val cfg: CompanionConfig = CompanionConfig(),
    private val scope: CoroutineScope,
) {
    val models = ModelManager(context)
    private val store = LineStore(context)
    private val focus = AudioFocusHelper(context)
    private val voice = NeuralVoice(models, cfg)
    private val systemVoice by lazy { SystemVoice(context, focus) }
    private val player = PcmPlayer(focus)
    private val sounds = SoundBank(context, focus)
    private val rng = Random(SystemClock.elapsedRealtimeNanos())
    private val synth = Synth(rng)
    private val llm = LlmClient(context, cfg)

    private val _ui = MutableStateFlow(CompanionUi(queued = store.size()))
    private val _mouth = MutableStateFlow(0f)
    private val _cues = MutableSharedFlow<Cue>(extraBufferCapacity = 64)
    val ui: StateFlow<CompanionUi> = _ui
    val mouth: StateFlow<Float> = _mouth
    val cues: SharedFlow<Cue> = _cues

    private val actionLock = Mutex()   // one action at a time
    private val voiceLock = Mutex()    // synthesis vs. unloading for a batch
    @Volatile var batchRunning = false; private set
    @Volatile private var lastBatchEnd = 0L
    @Volatile private var prepared: Pair<Line, Pcm>? = null
    private var batchJob: Job? = null

    /** Set by the scheduler: called on every touch/command so idle timers reset. */
    var onUserInteraction: ((String) -> Unit)? = null

    val busy get() = actionLock.isLocked

    init {
        focus.onInterrupted = { player.stop(); if (voiceMode() == "android") systemVoice.stop() }
        scope.launch(Dispatchers.Default) { refreshVoiceStatus() }
    }

    private fun voiceMode() = when {
        models.voiceReady() -> "neural"
        else -> "android"
    }

    private fun refreshVoiceStatus() = _ui.update { it.copy(voice = voiceMode(), queued = store.size()) }

    private fun set(state: CompanionState, text: String? = null, kind: LineKind? = null, clip: Clip? = null,
                    style: String? = null, bpm: Int = 0) =
        _ui.update { it.copy(state = state, text = text, kind = kind, clip = clip, style = style, bpm = bpm, queued = store.size()) }

    fun setMood(m: Mood) = _ui.update { it.copy(mood = m) }
    fun setStatus(s: String?) = _ui.update { it.copy(status = s) }

    // ------------------------------------------------------------------ actions

    /** Tell a joke, gossip or story (or an attention call). Returns false if it couldn't speak. */
    suspend fun tell(kinds: List<LineKind>, pre: Clip? = null, post: Clip? = null): Boolean = actionLock.withLock {
        if (focus.inCall()) return@withLock false
        val ready = prepared?.takeIf { it.first.kind in kinds }
        val line = ready?.first ?: store.take(kinds) ?: fallback(kinds)
        if (ready != null) prepared = null
        val pcm = ready?.second ?: synthNow(line.text)
        if (pcm == null && models.voiceReady() && batchRunning) {
            // Strict memory mode: the voice is unloaded while the LLM writes. Keep it non-verbal.
            store.putBack(line)
            set(CompanionState.THINKING)
            reactInner(listOf(Clip.HMM, Clip.OH).random(rng))
            set(CompanionState.THINKING)
            return@withLock false
        }
        pre?.let { reactInner(it) }
        val spoke = focus.withFocus {
            set(if (line.kind == LineKind.ATTENTION) CompanionState.ATTENTION else CompanionState.TALKING, line.text, line.kind)
            if (pcm != null) player.play(pcm) { _mouth.value = it } else systemVoice.speak(line.text) { _mouth.value = it }
        } ?: false
        if (spoke) store.markSpoken(line.text) else if (line.text !in FallbackLines.ALL.values.flatten()) store.putBack(line)
        if (spoke) post?.let { reactInner(it) }
        set(CompanionState.IDLE)
        spoke
    }

    suspend fun askAttention() = tell(listOf(LineKind.ATTENTION), pre = listOf(Clip.HMM, Clip.OH, null).random(rng))

    suspend fun sing() = actionLock.withLock {
        val bpm = listOf(96, 108, 120).random(rng)
        val (pcm, notes) = withContext(Dispatchers.Default) { synth.song(bpm, rng.nextInt(10, 14)) }
        focus.withFocus {
            set(CompanionState.SINGING, text = "", bpm = bpm)
            val t0 = SystemClock.elapsedRealtime()
            val lyric = StringBuilder()
            val cueJob = scope.launch {
                for (n in notes) {
                    delay(n.startMs - (SystemClock.elapsedRealtime() - t0))
                    lyric.append(if (lyric.isEmpty()) "" else "-").append(n.syllable)
                    _cues.tryEmit(Cue.Syllable(n.syllable, n.lengthMs, n.freq))
                    _ui.update { it.copy(text = "♪ $lyric") }
                    _mouth.value = 0.8f
                    delay(n.lengthMs * 2 / 3)
                    _mouth.value = 0.15f
                }
            }
            player.play(pcm)
            cueJob.cancel()
            _mouth.value = 0f
        }
        reactInner(listOf(Clip.YAY, Clip.GIGGLE).random(rng))
        set(CompanionState.IDLE)
    }

    suspend fun dance() = actionLock.withLock {
        val bpm = listOf(100, 112, 124).random(rng)
        val style = listOf("bounce", "robot", "wiggle", "spin", "shuffle").random(rng)
        val pcm = withContext(Dispatchers.Default) { synth.beat(bpm, bars = 4) }
        reactInner(Clip.WOW)
        focus.withFocus {
            set(CompanionState.DANCING, style = style, bpm = bpm)
            val spb = 60_000L / bpm
            val t0 = SystemClock.elapsedRealtime()
            val beats = scope.launch {
                for (n in 0 until 16) {
                    delay(t0 + n * spb - SystemClock.elapsedRealtime())
                    _cues.tryEmit(Cue.Beat(n, bpm))
                }
            }
            player.play(pcm)
            beats.cancel()
        }
        set(CompanionState.HAPPY)
        reactInner(Clip.GIGGLE)
        set(CompanionState.IDLE)
    }

    suspend fun react(clip: Clip) = actionLock.withLock { reactInner(clip); set(CompanionState.IDLE) }

    private suspend fun reactInner(clip: Clip) {
        set(CompanionState.REACTING, clip = clip)
        _cues.tryEmit(Cue.Sound(clip))
        focus.withFocus { sounds.play(clip) } ?: delay(400)
    }

    suspend fun sleep() = actionLock.withLock {
        reactInner(Clip.YAWN)
        set(CompanionState.SLEEPING)
    }

    suspend fun wake() = actionLock.withLock {
        set(CompanionState.IDLE)
        reactInner(Clip.WOW)
        set(CompanionState.IDLE)
    }

    /** Touches from the character view: "pet", "poke", "tickle". */
    fun touch(kind: String) {
        onUserInteraction?.invoke(kind)
        _cues.tryEmit(Cue.Touch(kind))
        if (busy) return
        scope.launch {
            actionLock.withLock {
                when (kind) {
                    "pet" -> { set(CompanionState.HAPPY); reactInner(listOf(Clip.AWW, Clip.GIGGLE).random(rng)) }
                    "tickle" -> { set(CompanionState.HAPPY); reactInner(Clip.GIGGLE) }
                    else -> reactInner(listOf(Clip.GASP, Clip.OH).random(rng))
                }
                set(CompanionState.IDLE)
            }
        }
    }

    /** Commands from buttons / the steering-wheel key / an intent. */
    fun command(cmd: String) {
        onUserInteraction?.invoke(cmd)
        scope.launch {
            when (cmd) {
                "joke" -> tell(listOf(LineKind.JOKE), post = Clip.GIGGLE)
                "gossip" -> tell(listOf(LineKind.GOSSIP), pre = Clip.OH, post = Clip.GIGGLE)
                "story" -> tell(listOf(LineKind.STORY), pre = Clip.HMM, post = Clip.WOW)
                "talk" -> tell(listOf(LineKind.JOKE, LineKind.GOSSIP, LineKind.STORY))
                "sing" -> sing()
                "dance" -> dance()
                "sleep" -> sleep()
                "wake" -> wake()
                "pet", "poke", "tickle" -> touch(cmd)
            }
        }
    }

    fun stopTalking() {
        player.stop()
        systemVoice.stop()
    }

    // ------------------------------------------------------------------ voice + prefetch

    private suspend fun synthNow(text: String): Pcm? = voiceLock.withLock {
        if (batchRunning && cfg.unloadVoiceForBatch) return@withLock null
        withContext(Dispatchers.Default) { voice.synth(text) }
    }

    /** Synthesises the next line while nothing else is happening, so speech starts instantly. */
    suspend fun prefetch() {
        if (prepared != null || busy || batchRunning || !models.voiceReady()) return
        val line = store.peek(LineKind.values().toList()) ?: return
        val pcm = synthNow(line.text) ?: return
        if (store.take(listOf(line.kind))?.text == line.text) prepared = line to pcm
    }

    private fun fallback(kinds: List<LineKind>): Line {
        val recent = store.recentLines()
        val pool = kinds.flatMap { k -> FallbackLines.ALL.getValue(k).map { Line(k, it) } }.shuffled(rng)
        return pool.firstOrNull { LineFilter.rejectReason(it.text, recent) == null } ?: pool.first()
    }

    // ------------------------------------------------------------------ LLM batches

    fun needsRefill() = store.size() < cfg.refillBelow && !batchRunning &&
        SystemClock.elapsedRealtime() - lastBatchEnd > cfg.batchCooldownMs && models.llmReady()

    fun freeRamMb(): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return if (mi.lowMemory) 0 else mi.availMem / (1024 * 1024)
    }

    /** Starts one batch in the background (load LLM -> 6-8 lines -> free). */
    fun refill() {
        if (batchJob?.isActive == true || !needsRefill()) return
        val free = freeRamMb()
        if (free < cfg.minFreeRamMb) {
            Log.i(TAG, "skipping batch: only $free MB free")
            lastBatchEnd = SystemClock.elapsedRealtime()
            return
        }
        batchJob = scope.launch {
            batchRunning = true
            _ui.update { it.copy(generating = true) }
            try {
                if (cfg.unloadVoiceForBatch) voiceLock.withLock { voice.unload() }   // free ~50-130 MB first
                if (!busy) set(CompanionState.THINKING)
                val kinds = plan()
                val recent = store.recentLines() + store.queuedTexts() + listOfNotNull(prepared?.first?.text)
                val b = llm.generate(models.llmFile.absolutePath, kinds, recent)
                val kept = store.addAll(b.lines)
                Log.i(TAG, "batch: ${b.lines.size} lines, kept $kept, ${b.rejected} re-rolled, ${b.ms} ms, " +
                    "worker RSS ${b.rssLoadedKb / 1024} MB, error=${b.error}")
                setStatus(b.error?.let { "LLM: $it" } ?: "wrote $kept new lines in ${b.ms / 1000}s")
            } finally {
                batchRunning = false
                lastBatchEnd = SystemClock.elapsedRealtime()
                _ui.update { it.copy(generating = false, queued = store.size()) }
                if (_ui.value.state == CompanionState.THINKING) set(CompanionState.IDLE)
            }
        }
    }

    /** Which kinds to write: the emptiest kinds first, attention calls included. */
    private fun plan(): List<LineKind> {
        val order = LineKind.values().sortedBy { store.size(it) }
        return List(cfg.batchSize) { order[it % order.size] }.shuffled(rng)
    }

    /** Called from onTrimMemory: give memory back right away. */
    fun trimMemory(critical: Boolean) {
        prepared = null
        if (critical && !busy) voice.unload()
    }

    fun release() {
        batchJob?.cancel()
        player.stop()
        voice.unload()
        sounds.release()
        runCatching { systemVoice.shutdown() }
    }

    companion object { const val TAG = "CompanionBrain" }
}

package com.camryhu.companion

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.SoundPool
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.camryhu.launcher.R
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Mono 16-bit audio. */
class Pcm(val samples: ShortArray, val sampleRate: Int) {
    val durationMs get() = samples.size * 1000L / sampleRate

    /** Mouth openness 0..1 every [frameMs], for lip-sync. */
    fun envelope(frameMs: Int = 33): FloatArray {
        val hop = max(1, sampleRate * frameMs / 1000)
        val n = samples.size / hop
        val out = FloatArray(max(1, n))
        var peak = 1e-4f
        for (i in 0 until n) {
            var acc = 0.0
            for (j in i * hop until (i + 1) * hop) { val v = samples[j] / 32768.0; acc += v * v }
            out[i] = sqrt(acc / hop).toFloat()
            peak = max(peak, out[i])
        }
        for (i in out.indices) out[i] = min(1f, out[i] / peak * 1.15f)
        return out
    }

    companion object {
        fun fromFloat(x: FloatArray, sr: Int, gain: Float = 1f) =
            Pcm(ShortArray(x.size) { (max(-1f, min(1f, x[it] * gain)) * 32767f).toInt().toShort() }, sr)
    }
}

/**
 * The neural voice: sherpa-onnx running a Piper VITS model. ~50 MB when loaded, peaks around
 * 100-130 MB while synthesising a sentence. load()/unload() let it step aside for LLM batches.
 */
class NeuralVoice(private val models: ModelManager, private val cfg: CompanionConfig) {
    private var tts: OfflineTts? = null
    val loaded get() = tts != null

    @Synchronized fun load(): Boolean {
        if (tts != null) return true
        if (!models.voiceReady()) return false
        return runCatching {
            val vits = OfflineTtsVitsModelConfig(
                model = models.voiceModel().absolutePath,
                tokens = models.voiceTokens().absolutePath,
                dataDir = models.espeakData().absolutePath,
                noiseScale = cfg.noiseScale, noiseScaleW = cfg.noiseScaleW, lengthScale = 1.0f,
            )
            val config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(vits = vits, numThreads = cfg.voiceThreads, debug = false, provider = "cpu"),
                maxNumSentences = 1,
            )
            tts = OfflineTts(assetManager = null, config = config)
            true
        }.getOrElse { Log.w(TAG, "voice failed to load", it); false }
    }

    @Synchronized fun unload() {
        tts?.free()
        tts = null
    }

    /** Synthesises one line. Slow on a Cortex-A53 (~1x real time), so call it ahead of time. */
    @Synchronized fun synth(text: String): Pcm? {
        val t = tts ?: if (load()) tts else null
        t ?: return null
        return runCatching {
            val pitch = cfg.voicePitch.coerceIn(0.8f, 1.6f)
            val sid = cfg.voiceSpeaker.coerceIn(0, maxOf(0, t.numSpeakers() - 1))
            // Slower synthesis played back faster: higher, younger voice at the normal pace.
            val a = t.generate(text = text, sid = sid, speed = cfg.voiceSpeed / pitch)
            if (a.samples.isEmpty()) null else Pcm.fromFloat(a.samples, Math.round(a.sampleRate * pitch), cfg.volume)
        }.getOrNull()
    }

    companion object { const val TAG = "CompanionVoice" }
}

/** Plays PCM through a static AudioTrack and reports lip-sync levels while it plays. */
class PcmPlayer(private val focus: AudioFocusHelper) {
    @Volatile private var track: AudioTrack? = null

    /** Returns true if it played to the end, false if interrupted or refused. */
    suspend fun play(pcm: Pcm, mouth: ((Float) -> Unit)? = null): Boolean {
        val env = if (mouth != null) pcm.envelope(33) else null
        val t = AudioTrack.Builder()
            .setAudioAttributes(focus.attributes)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(pcm.sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.samples.size * 2)
            .build()
        track = t
        var finished = false
        try {
            t.write(pcm.samples, 0, pcm.samples.size)
            t.play()
            val total = pcm.samples.size
            while (coroutineContext.isActive && track === t) {
                val pos = t.playbackHeadPosition
                if (env != null) mouth?.invoke(env[min(env.size - 1, (pos.toLong() * 1000 / pcm.sampleRate / 33).toInt())])
                if (pos >= total || t.playState != AudioTrack.PLAYSTATE_PLAYING) { finished = pos >= total - 64; break }
                delay(33)
            }
        } finally {
            mouth?.invoke(0f)
            runCatching { t.stop() }
            t.release()
            if (track === t) track = null
        }
        return finished
    }

    fun stop() {
        track?.let { runCatching { it.pause(); it.flush() } }
        track = null
    }
}

/** Fallback only: Android's built-in TTS, used when the neural voice isn't downloaded yet. */
class SystemVoice(context: Context, private val focus: AudioFocusHelper) {
    private var ready = CompletableDeferred<Boolean>()
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { ready.complete(it == TextToSpeech.SUCCESS) }

    suspend fun speak(text: String, mouth: (Float) -> Unit): Boolean {
        if (withTimeoutOrNull(3_000) { ready.await() } != true) return false
        val done = CompletableDeferred<Boolean>()
        tts.setAudioAttributes(focus.attributes)
        tts.setPitch(1.5f)   // fallback voice: as young-sounding as Android allows
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { done.complete(true) }
            @Deprecated("Deprecated in Java") override fun onError(id: String?) { done.complete(false) }
        })
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pip")
        var t = 0
        while (!done.isCompleted && coroutineContext.isActive) {   // no real envelope: flap the mouth
            mouth(((sin(t * 0.9) + 1) / 2 * 0.8).toFloat()); t++; delay(60)
        }
        mouth(0f)
        return done.await()
    }

    fun stop() { tts.stop() }
    fun shutdown() { tts.shutdown() }
}

/** The res/raw reaction clips. SoundPool keeps them decoded: ~1 MB in total. */
class SoundBank(context: Context, focus: AudioFocusHelper) {
    private val pool = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(focus.attributes).build()
    private val ids = HashMap<Clip, Int>()
    private val lengths = HashMap<Clip, Long>()

    init {
        val res = mapOf(
            Clip.GIGGLE to R.raw.giggle, Clip.GASP to R.raw.gasp, Clip.HMM to R.raw.hmm, Clip.UFF to R.raw.uff,
            Clip.WOW to R.raw.wow, Clip.OH to R.raw.oh, Clip.YAWN to R.raw.yawn, Clip.YAY to R.raw.yay, Clip.AWW to R.raw.aww,
        )
        for ((clip, id) in res) {
            ids[clip] = pool.load(context, id, 1)
            lengths[clip] = runCatching {
                context.resources.openRawResourceFd(id).use { fd -> ((fd.length - 44) / 2 * 1000 / 22050) }
            }.getOrDefault(500L)
        }
    }

    /** Plays a clip and suspends for its length. */
    suspend fun play(clip: Clip, volume: Float = 0.9f) {
        ids[clip]?.let { pool.play(it, volume, volume, 1, 0, 1f) }
        delay(lengths[clip] ?: 500L)
    }

    fun release() = pool.release()
}

/** Tiny synth for songs and dance beats (no audio files needed). */
class Synth(private val rng: Random) {
    data class Note(val startMs: Long, val lengthMs: Long, val syllable: String, val freq: Float)

    private fun tone(freq: Double, seconds: Double, out: FloatArray, at: Int, vib: Double = 0.006) {
        val n = (SR * seconds).toInt()
        var ph = 0.0
        val a = min(n / 4, (0.02 * SR).toInt())
        val r = min(n / 2, (0.12 * SR).toInt())
        for (i in 0 until n) {
            if (at + i >= out.size) break
            val t = i / SR.toDouble()
            ph += 2 * PI * freq * (1 + vib * sin(2 * PI * 5.5 * t)) / SR
            var env = 1.0
            if (i < a) env = i / a.toDouble()
            if (i > n - r) env *= (n - i) / r.toDouble()
            out[at + i] += ((sin(ph) + 0.35 * sin(2 * ph) + 0.12 * sin(3 * ph)) * env * 0.28).toFloat()
        }
    }

    /** A short cheerful tune built from a repeating motif, plus its syllable timeline. */
    fun song(bpm: Int, notes: Int = 12): Pair<Pcm, List<Note>> {
        val scale = listOf(intArrayOf(0, 2, 4, 7, 9), intArrayOf(0, 3, 5, 7, 10), intArrayOf(0, 2, 4, 5, 7, 9, 11))[rng.nextInt(3)]
        val root = listOf(440.0, 494.0, 523.25, 587.33)[rng.nextInt(4)]
        val beat = 60.0 / bpm
        val motif = List(4) { rng.nextInt(scale.size) }
        val steps = (motif + motif.map { it + listOf(-1, 0, 1, 2)[rng.nextInt(4)] } + motif).take(notes)
        val lengths = steps.mapIndexed { i, _ -> if (i == steps.size - 1) beat * 2 else beat * listOf(0.5, 0.5, 1.0, 1.0, 1.5)[rng.nextInt(5)] }
        val out = FloatArray((SR * (lengths.sum() + 0.3)).toInt())
        val timeline = ArrayList<Note>()
        var t = 0.0
        steps.forEachIndexed { i, st ->
            val octave = Math.floorDiv(st, scale.size)
            val deg = Math.floorMod(st, scale.size)
            val f = root * 2.0.pow((scale[deg] + 12 * octave) / 12.0)
            tone(f, lengths[i], out, (t * SR).toInt())
            timeline += Note((t * 1000).toLong(), (lengths[i] * 1000).toLong(), SYLLABLES[rng.nextInt(SYLLABLES.size)], f.toFloat())
            t += lengths[i]
        }
        return Pcm.fromFloat(out, SR) to timeline
    }

    /** Kick on 1 and 3, clap on 2 and 4, hi-hats in between. */
    fun beat(bpm: Int, bars: Int = 4): Pcm {
        val spb = 60.0 / bpm
        val out = FloatArray((SR * spb * 4 * bars).toInt())
        val noise = FloatArray((0.12 * SR).toInt()) { rng.nextFloat() * 2 - 1 }
        for (b in 0 until bars * 4) {
            val s = (b * spb * SR).toInt()
            if (b % 2 == 0) for (i in 0 until (0.18 * SR).toInt()) {
                if (s + i >= out.size) break
                val t = i / SR.toDouble()
                out[s + i] += (sin(2 * PI * (50 + 120 * exp(-t * 30)) * t) * exp(-t * 18) * 0.7).toFloat()
            } else for (i in noise.indices) {
                if (s + i >= out.size) break
                out[s + i] += (noise[i] * exp(-i / SR.toDouble() * 30) * 0.35).toFloat()
            }
            val h = s + (spb * SR / 2).toInt()
            for (i in 0 until (0.04 * SR).toInt()) if (h + i < out.size) out[h + i] += (noise[i] * exp(-i / SR.toDouble() * 120) * 0.2).toFloat()
        }
        return Pcm.fromFloat(out, SR, 0.8f)
    }

    companion object {
        const val SR = 22050
        val SYLLABLES = listOf("la", "da", "doo", "bee", "na", "ooh", "ba", "dee", "lu", "pa", "vroom", "beep")
    }
}

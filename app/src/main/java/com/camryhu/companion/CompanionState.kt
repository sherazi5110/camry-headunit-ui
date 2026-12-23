package com.camryhu.companion

/**
 * Everything the 2D character needs to know, in three streams:
 *  - [CompanionUi] (StateFlow): what it is doing now. Changes a few times a second at most.
 *  - mouth level (StateFlow<Float>): lip-sync, ~30 updates a second while talking.
 *  - [Cue] (SharedFlow): one-off timing hits: dance beats, sung syllables, reaction clips.
 */
enum class CompanionState {
    IDLE,       // breathing, blinking, looking around
    ATTENTION,  // waving / bouncing to get noticed
    TALKING,    // telling a joke, gossip or story (see CompanionUi.kind)
    REACTING,   // short non-verbal clip: giggle, gasp, hmm... (see CompanionUi.clip)
    SINGING,    // swaying; lyrics arrive as Cue.Syllable
    DANCING,    // bouncing on Cue.Beat; CompanionUi.style says which dance
    THINKING,   // the LLM is writing new lines in the background
    HAPPY,      // was petted / fed
    SLEEPING,   // napping to recharge energy
}

enum class LineKind { JOKE, GOSSIP, STORY, ATTENTION }

/** Short reaction sounds in res/raw. */
enum class Clip { GIGGLE, GASP, HMM, UFF, WOW, OH, YAWN, YAY, AWW }

data class Mood(
    val boredom: Float = 20f,
    val energy: Float = 80f,
    val playfulness: Float = 60f,
    val label: String = "calm",
)

data class CompanionUi(
    val state: CompanionState = CompanionState.IDLE,
    val text: String? = null,         // speech bubble text, or the current lyric
    val kind: LineKind? = null,
    val clip: Clip? = null,
    val style: String? = null,        // dance style: bounce, robot, wiggle, spin, shuffle
    val bpm: Int = 0,
    val mood: Mood = Mood(),
    val queued: Int = 0,              // fresh lines waiting
    val generating: Boolean = false,  // an LLM batch is running in the :llm process
    val voice: String = "loading",    // "neural", "android" (fallback), "none", "loading"
    val status: String? = null,       // human-readable status for a debug line
)

sealed class Cue {
    data class Beat(val n: Int, val bpm: Int) : Cue()
    data class Syllable(val text: String, val durationMs: Long, val pitch: Float) : Cue()
    data class Sound(val clip: Clip) : Cue()
    data class Touch(val kind: String) : Cue()
}

/** Implement this in your own renderer (Canvas View, OpenGL, Lottie, WebView bridge...). */
interface CompanionAnimator {
    fun onState(ui: CompanionUi)
    fun onMouth(level: Float) {}
    fun onCue(cue: Cue) {}
}

data class Line(val kind: LineKind, val text: String)

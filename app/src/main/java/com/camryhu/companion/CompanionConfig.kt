package com.camryhu.companion

/** All the knobs in one place. Defaults are for a 512 MB-class budget on Android 9. */
data class CompanionConfig(
    // ---- LLM (runs only inside the short-lived ":llm" process) ----
    val nCtx: Int = 128,
    val nThreads: Int = 2,              // 2 of the Snapdragon 625's 8 cores: no UI stutter, little heat
    val useMmap: Boolean = false,       // false = weights read into RAM; true = paged from flash (lower RSS)
    val temperature: Float = 0.85f,
    val repeatPenalty: Float = 1.2f,
    val minP: Float = 0.08f,
    val topK: Int = 40,
    val maxTokens: Int = 80,
    val batchSize: Int = 8,             // lines per LLM visit (6-8)
    val maxRerolls: Int = 2,            // extra tries per line when the filter rejects it
    val refillBelow: Int = 4,           // start a batch when fewer lines than this are queued
    val batchCooldownMs: Long = 90_000, // rest between batches
    val batchTimeoutMs: Long = 240_000,
    val minFreeRamMb: Int = 220,        // skip a batch if the system has less free RAM than this

    // ---- memory policy ----
    val unloadVoiceForBatch: Boolean = true, // strict: never hold the voice and the LLM at the same time

    // ---- voice ----
    val voiceSpeed: Float = 1.0f,
    // Child-like voice: synthesise slower by this factor, then play faster by the same factor.
    // Pitch (and voice "size") go up, talking pace stays the same, and it costs nothing extra.
    // 1.0 = the voice as recorded (adult), 1.2 = younger, 1.3 = kid, 1.4 = cartoon-cute.
    val voicePitch: Float = 1.4f,       // Amy x1.4: picked by ear
    val voiceSpeaker: Int = 0,          // multi-speaker voices: Southern English has 6 (4 sounds youngest)
    val voiceThreads: Int = 2,
    val noiseScale: Float = 0.667f,     // expressiveness
    val noiseScaleW: Float = 0.8f,      // rhythm variation
    val volume: Float = 0.9f,

    // ---- behaviour (ms) ----
    val tickMs: Long = 1_000,
    val attentionAfterMs: Long = 120_000,
    val chatGapMs: LongRange = 45_000L..120_000L,
    val singCooldownMs: Long = 6 * 60_000L,
    val danceCooldownMs: Long = 5 * 60_000L,
    val reactCooldownMs: Long = 25_000,
    val attentionCooldownMs: Long = 3 * 60_000L,
    val quietHours: IntRange = 22..23,  // also 0-5: see AutonomousScheduler.isQuietHour
)

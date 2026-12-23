package com.camryhu.companion

import kotlin.random.Random

/**
 * Drives that tick on their own, 0..100. Pure Kotlin (no Android), so it is unit-testable.
 *   boredom:     rises while nobody interacts; chatting, singing and dancing bring it down
 *   energy:      drains slowly, faster when dancing; naps recharge it
 *   playfulness: drifts toward a time-of-day baseline; touches and good jokes push it up
 */
class MoodEngine(private val rng: Random = Random.Default) {
    var boredom = 20f; private set
    var energy = 80f; private set
    var playfulness = 60f; private set
    var sleeping = false
    var idleMs = 0L; private set

    private fun c(v: Float) = v.coerceIn(0f, 100f)

    fun tick(dtMs: Long, hour: Int) {
        val dt = dtMs / 1000f
        idleMs += dtMs
        if (sleeping) {
            energy = c(energy + 0.9f * dt)
            boredom = c(boredom - 0.3f * dt)
        } else {
            boredom = c(boredom + (if (idleMs > 60_000) 0.30f else 0.10f) * dt)
            energy = c(energy - 0.03f * dt)
        }
        val base = when (hour) { in 6..9 -> 55f; in 10..17 -> 70f; in 18..21 -> 60f; else -> 30f }
        playfulness = c(playfulness + (base - playfulness) * 0.002f * dt + (rng.nextFloat() - 0.5f) * 0.2f * dt)
    }

    fun did(action: String) {
        val (b, e, p) = when (action) {
            "chat" -> Triple(-25f, -2f, 3f)
            "attention" -> Triple(-8f, -1f, 0f)
            "sing" -> Triple(-30f, -5f, 6f)
            "dance" -> Triple(-35f, -12f, 8f)
            "react" -> Triple(-4f, 0f, 1f)
            else -> Triple(0f, 0f, 0f)
        }
        boredom = c(boredom + b); energy = c(energy + e); playfulness = c(playfulness + p)
    }

    fun user(kind: String) {
        idleMs = 0
        val (b, e, p) = when (kind) {
            "pet" -> Triple(-15f, 2f, 8f)
            "tickle" -> Triple(-15f, -2f, 12f)
            "poke" -> Triple(-10f, 4f, 2f)
            "dance", "sing" -> Triple(-20f, -4f, 10f)
            else -> Triple(-12f, 0f, 4f)
        }
        boredom = c(boredom + b); energy = c(energy + e); playfulness = c(playfulness + p)
    }

    fun label(): String = when {
        sleeping || energy < 20 -> "sleepy"
        boredom > 75 -> "bored"
        playfulness > 70 && energy > 60 -> "excited"
        playfulness > 50 -> "happy"
        else -> "calm"
    }

    fun snapshot() = Mood(boredom, energy, playfulness, label())
}

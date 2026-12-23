package com.camryhu.companion

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.random.Random

/**
 * The idle loop: once a second it ticks the mood and, from timers and thresholds, may pick an
 * action. It never needs touch or voice input. Quiet during calls and late at night.
 */
class AutonomousScheduler(
    private val brain: CompanionBrain,
    private val scope: CoroutineScope,
    private val rng: Random = Random.Default,
) {
    val mood = MoodEngine(rng)
    private val cfg = brain.cfg
    private val last = HashMap<String, Long>()
    private var nextChat = now() + rng.nextLong(15_000, 30_000)
    private var job: Job? = null

    init {
        brain.onUserInteraction = { mood.user(it); if (mood.sleeping) { mood.sleeping = false } }
    }

    private fun now() = SystemClock.elapsedRealtime()
    private fun cool(key: String, ms: Long) = now() - (last[key] ?: 0L) > ms
    private fun hour() = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

    /** Fewer words late at night: 22:00-05:59. */
    fun isQuietHour(h: Int = hour()) = h in cfg.quietHours || h < 6

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            var t = now()
            while (isActive) {
                delay(cfg.tickMs)
                val n = now()
                mood.tick(n - t, hour())
                t = n
                brain.setMood(mood.snapshot())
                if (brain.busy) continue
                if (brain.needsRefill()) brain.refill()
                val action = choose() ?: run { brain.prefetch(); null } ?: continue
                action()
            }
        }
    }

    fun stop() { job?.cancel() }

    /** Picks the next autonomous action, or null to just idle this tick. */
    internal fun choose(): (suspend () -> Unit)? {
        val n = now()
        val m = mood
        val quiet = isQuietHour()
        if (m.sleeping) return if (m.energy > 85 && !quiet) suspend { m.sleeping = false; brain.wake() } else null
        if (m.energy < 15 || (quiet && m.idleMs > 10 * 60_000)) return suspend { m.sleeping = true; brain.sleep() }

        if (m.idleMs > cfg.attentionAfterMs && m.boredom > 55 && cool("attention", cfg.attentionCooldownMs) && !quiet)
            return suspend { last["attention"] = now(); brain.askAttention(); m.did("attention") }

        val options = ArrayList<Pair<suspend () -> Unit, Float>>()
        val label = m.label()
        if (n >= nextChat) {
            val kinds = when (label) {
                "bored" -> listOf(LineKind.GOSSIP, LineKind.JOKE)
                "calm", "sleepy" -> listOf(LineKind.STORY, LineKind.GOSSIP)
                else -> listOf(LineKind.JOKE, LineKind.GOSSIP, LineKind.STORY)
            }
            val kind = kinds.random(rng)
            val (pre, post) = when (kind) {
                LineKind.JOKE -> null to Clip.GIGGLE
                LineKind.GOSSIP -> Clip.OH to listOf(Clip.GIGGLE, Clip.HMM).random(rng)
                else -> listOf(Clip.HMM, null).random(rng) to listOf(Clip.WOW, Clip.AWW, null).random(rng)
            }
            options += suspend {
                brain.tell(listOf(kind), pre, post)
                m.did("chat")
                nextChat = now() + rng.nextLong(cfg.chatGapMs.first, cfg.chatGapMs.last) * (if (quiet) 3 else 1)
            } to (3f + if (label == "bored") 2f else 0f)
        }
        if (cool("sing", cfg.singCooldownMs) && m.energy > 40 && label in setOf("happy", "excited", "calm") && !quiet)
            options += suspend { last["sing"] = now(); brain.sing(); m.did("sing") } to (if (label == "calm") 0.6f else 1.4f)
        if (cool("dance", cfg.danceCooldownMs) && m.energy > 55 && label in setOf("excited", "happy", "bored") && !quiet)
            options += suspend { last["dance"] = now(); brain.dance(); m.did("dance") } to (if (label == "excited") 1.8f else 0.7f)
        if (cool("react", cfg.reactCooldownMs)) {
            val clip = when (label) {
                "sleepy" -> Clip.YAWN; "bored" -> Clip.UFF; "excited" -> Clip.GIGGLE; "happy" -> Clip.HMM
                else -> listOf(Clip.HMM, Clip.OH, Clip.WOW).random(rng)
            }
            options += suspend { last["react"] = now(); brain.react(clip); m.did("react") } to (0.5f + if (label == "bored") 0.8f else 0f)
        }
        if (options.isEmpty()) return null
        // A small chance per tick, so it feels alive rather than clockwork.
        if (rng.nextFloat() > (if (n >= nextChat) 0.30f else 0.04f)) return null
        val total = options.sumOf { it.second.toDouble() }
        var r = rng.nextDouble() * total
        for ((fn, w) in options) { r -= w; if (r <= 0) return fn }
        return options.last().first
    }
}

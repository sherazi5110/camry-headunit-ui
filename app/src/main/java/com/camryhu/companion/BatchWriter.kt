package com.camryhu.companion

import kotlin.random.Random

/** What BatchWriter needs from an LLM. LlamaEngine is the real one; tests use a fake. */
interface LlmEngine {
    fun countTokens(prompt: String): Int
    fun generate(prompt: String, maxTokens: Int, seed: Int): String
}

/**
 * Writes a batch of fresh lines: seeded prompt -> generate -> clean -> dedup filter -> re-roll.
 * Pure Kotlin, so the logic is testable without a phone.
 */
class BatchWriter(private val cfg: CompanionConfig, private val rng: Random) {
    data class Result(val lines: List<Line>, val rejected: Int, val reasons: List<String>)

    fun write(engine: LlmEngine, kinds: List<LineKind>, recent: List<String>, cancelled: () -> Boolean = { false }): Result {
        val seeds = SeedGenerator(rng)
        val accepted = ArrayList<Line>()
        val reasons = ArrayList<String>()
        var rejected = 0
        for (kind in kinds) {
            for (attempt in 0..cfg.maxRerolls) {
                if (cancelled()) return Result(accepted, rejected, reasons)
                var prompt = seeds.build(kind)
                var n = engine.countTokens(prompt.text)
                if (cfg.nCtx - n - 1 < 40) {          // keep at least 40 tokens for the reply
                    prompt = seeds.shorter(kind)
                    n = engine.countTokens(prompt.text)
                }
                val budget = minOf(cfg.maxTokens, cfg.nCtx - n - 1)
                if (budget < 16) break
                val text = LineFilter.clean(engine.generate(prompt.text, budget, rng.nextInt()))
                val why = LineFilter.rejectReason(text, recent + accepted.map { it.text })
                if (why == null) {
                    accepted += Line(kind, text)
                    break
                }
                rejected++
                if (reasons.size < 12) reasons += "$kind: $why"
            }
        }
        return Result(accepted, rejected, reasons)
    }
}

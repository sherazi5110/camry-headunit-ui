package com.camryhu.companion

/**
 * Cleans tiny-LLM output and rejects lines that repeat recent ones.
 * Pure Kotlin (no Android), so it is unit-testable on a PC.
 */
object LineFilter {
    private val WORD = Regex("[a-z']+")
    private val SPECIAL = Regex("<\\|[^|]*\\|>")
    private val PREAMBLE = Regex(
        "^(sure|okay|ok|alright|of course|here'?s|here is|absolutely)\\b[^a-zA-Z]{0,3}" +
            "(a |an |one |your |my )?(short |silly |funny |tiny |little |cheeky |quick )?" +
            "(joke|story|gossip|line|pun)?[:!.,\\-\\s]*",
        RegexOption.IGNORE_CASE,
    )
    private val LABEL = Regex("^(joke|gossip|story|pip|assistant|answer)\\s*:\\s*", RegexOption.IGNORE_CASE)
    private val BANNED = listOf(
        "as an ai", "language model", "assistant", "i cannot", "i can't help", "i'm sorry", "smollm",
        "hugging face", "openai", "http", "www.", "#", "@",
    )
    private val STOP = setOf(
        "a", "an", "the", "and", "or", "but", "of", "to", "in", "on", "at", "is", "it", "was", "i", "you",
        "he", "she", "they", "we", "my", "your", "for", "with", "this", "that", "so", "just", "are", "be",
    )

    const val OPENING_WORDS = 3
    const val MAX_JACCARD = 0.45
    const val MAX_OVERLAP = 0.5

    /** Strips chat tokens, "Sure! Here's a joke:" preambles and quotes; keeps at most 2 sentences. */
    fun clean(raw: String, maxChars: Int = 220): String {
        var t = raw.replace(SPECIAL, " ").replace('\n', ' ').trim()
        repeat(3) { t = PREAMBLE.replace(t, "").trim() }
        t = LABEL.replace(t, "").trim().trim('"', '\'', '*', '-', ' ', '“', '”')
        t = t.replace(Regex("\\s+"), " ")
        val sentences = Regex("(?<=[.!?])\\s+").split(t).filter { it.isNotBlank() }
        t = sentences.take(2).joinToString(" ").trim()
        if (t.length > maxChars) t = t.take(maxChars).substringBeforeLast(' ').trimEnd(',', ';', ':') + "..."
        if (t.isNotEmpty() && t.last() !in ".!?…") t += "."
        return t.replaceFirstChar { it.uppercaseChar() }
    }

    fun words(text: String): List<String> = WORD.findAll(text.lowercase()).map { it.value }.toList()

    fun opening(text: String): List<String> = words(text).take(OPENING_WORDS)

    /** Content words, lightly stemmed so "cross" and "crossed" count as the same word. */
    fun content(text: String): Set<String> = words(text).filter { it !in STOP && it.length > 2 }.map(::stem).toSet()

    private fun stem(w: String): String = when {
        w.length > 5 && w.endsWith("ing") -> w.dropLast(3)
        w.length > 4 && w.endsWith("ed") -> w.dropLast(2)
        w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
        else -> w
    }

    /** null = fresh; otherwise why it was rejected. */
    fun rejectReason(text: String, recent: Collection<String>): String? {
        val w = words(text)
        if (w.size < 5) return "too short"
        if (w.size > 60) return "too long"
        val low = text.lowercase()
        BANNED.firstOrNull { low.contains(it) }?.let { return "banned: $it" }
        // the same word 4+ times usually means the tiny model got stuck
        if (w.groupingBy { it }.eachCount().any { (k, v) -> v >= 4 && k !in STOP }) return "stuck repeating"
        val op = opening(text)
        val cs = content(text)
        for (old in recent) {
            if (op.size == OPENING_WORDS && op == opening(old)) return "same opening as: $old"
            val oc = content(old)
            if (cs.isEmpty() || oc.isEmpty()) continue
            val shared = (cs intersect oc).size.toDouble()
            val jaccard = shared / (cs union oc).size
            val overlap = shared / minOf(cs.size, oc.size)
            if (jaccard > MAX_JACCARD || overlap > MAX_OVERLAP) return "too similar to: $old"
        }
        return null
    }
}

package com.camryhu.companion

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The line queue and the recent-history list, both kept in SharedPreferences so fresh lines
 * survive a restart (fewer LLM runs) and the dedup filter remembers the last 15 spoken lines.
 */
class LineStore(context: Context) {
    private val prefs = context.getSharedPreferences("companion_lines", Context.MODE_PRIVATE)
    private val queue = ArrayDeque<Line>()
    private val recent = ArrayDeque<String>()

    init {
        runCatching {
            val q = JSONArray(prefs.getString("queue", "[]"))
            for (i in 0 until q.length()) {
                val o = q.getJSONObject(i)
                queue.addLast(Line(LineKind.valueOf(o.getString("k")), o.getString("t")))
            }
            val r = JSONArray(prefs.getString("recent", "[]"))
            for (i in 0 until r.length()) recent.addLast(r.getString(i))
        }
    }

    @Synchronized fun size(kind: LineKind? = null) = if (kind == null) queue.size else queue.count { it.kind == kind }

    @Synchronized fun recentLines(): List<String> = recent.toList()

    @Synchronized fun queuedTexts(): List<String> = queue.map { it.text }

    /** Adds lines that are still fresh against what was spoken meanwhile. Returns how many were kept. */
    @Synchronized fun addAll(lines: List<Line>): Int {
        var kept = 0
        for (l in lines) {
            if (queue.size >= MAX_QUEUE) break
            if (LineFilter.rejectReason(l.text, recent + queue.map { it.text }) == null) {
                queue.addLast(l)
                kept++
            }
        }
        save()
        return kept
    }

    /** Puts a line back at the front (e.g. it was interrupted by a navigation prompt). */
    @Synchronized fun putBack(line: Line) {
        queue.addFirst(line)
        save()
    }

    @Synchronized fun take(kinds: Collection<LineKind>): Line? {
        val i = queue.indexOfFirst { it.kind in kinds }
        if (i < 0) return null
        val l = queue.removeAt(i)
        save()
        return l
    }

    @Synchronized fun peek(kinds: Collection<LineKind>): Line? = queue.firstOrNull { it.kind in kinds }

    /** Removes exactly this line, if it is still queued. */
    @Synchronized fun remove(line: Line): Boolean = queue.remove(line).also { if (it) save() }

    /** Call when a line was actually spoken. */
    @Synchronized fun markSpoken(text: String) {
        recent.addLast(text)
        while (recent.size > HISTORY) recent.removeFirst()
        save()
    }

    private fun save() {
        val q = JSONArray()
        queue.forEach { q.put(JSONObject().put("k", it.kind.name).put("t", it.text)) }
        prefs.edit().putString("queue", q.toString()).putString("recent", JSONArray(recent.toList()).toString()).apply()
    }

    companion object {
        const val HISTORY = 15
        const val MAX_QUEUE = 24
    }
}

/** Hand-written lines for before the first LLM batch, when the model is missing, or memory is low. */
object FallbackLines {
    val ALL = mapOf(
        LineKind.JOKE to listOf(
            "Why did the car get a promotion? Because it was always driven.",
            "What do you call a kangaroo who drives? A hop-on passenger. Well, a hop-on driver, I guess.",
            "My favourite song for road trips? Anything with a good bass. Get it? Like the fish.",
            "Why did the speed camera blush? It saw everyone's best side, at sixty kilometres an hour.",
            "I tried to tell the GPS a joke. It said recalculating, and never laughed.",
        ),
        LineKind.GOSSIP to listOf(
            "Psst. The spare tyre has been feeling a bit deflated lately. Don't tell anyone I said so.",
            "Rumour says the windscreen wipers only move fast when they're arguing.",
            "I heard the servo pies and the sausage rolls are no longer on speaking terms.",
            "Don't look now, but the cupholder has been holding more than just cups. Very suspicious.",
        ),
        LineKind.STORY to listOf(
            "Once a tiny galah wanted to see the sea. It hitched a ride on a road train, and waved at every cow on the way.",
            "A lost sock lived under the passenger seat for a year. Then one day, it found its partner in the glove box.",
            "The moon followed us all the way home. I think it just wanted to hear the radio.",
        ),
        LineKind.ATTENTION to listOf(
            "Hey driver, eyes on the road. Want to hear some juicy gossip?",
            "Psst, passengers! I've been practising a brand new joke. Want it?",
            "Helloooo? I'm getting bored up here. Shall I sing you something?",
            "Knock knock! Don't answer, just keep driving. But I do have a story ready.",
        ),
    )
}

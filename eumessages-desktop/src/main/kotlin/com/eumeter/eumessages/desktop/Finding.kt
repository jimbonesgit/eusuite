package com.eumeter.eumessages.desktop

import com.eumeter.eumessages.Search

/**
 * FINDING INSIDE A CONVERSATION (docs/USABILITY_2026-11-21.md U24: a search
 * hit opened the thread at its newest message, and there was no search
 * inside a thread). The find bar in a thread (Ctrl+F, the magnifier in its
 * header, or arriving from a hit in the inbox's search) lists the messages
 * that hold the words, stands on one of them — the newest first, the same
 * message the inbox's line showed — and steps to the next and the previous.
 *
 * The rule is the inbox's own for the line under a hit (Store.snippet):
 * every word, in any order; when no message holds them all, any of them.
 * Plain and tested; the screen only draws what this says.
 */
internal object Finding {
    /** The messages [query] finds, oldest first, by id. */
    fun matches(msgs: List<Msg>, query: String): List<Long> {
        val words = Search.words(query)
        if (words.isEmpty()) return emptyList()
        val all = msgs.filter { m -> words.all { m.text.contains(it, ignoreCase = true) } }
        return all.ifEmpty { msgs.filter { m -> words.any { m.text.contains(it, ignoreCase = true) } } }.map { it.id }
    }

    /** Where to stand when the words change: where it stood while that still matches, else the newest match. */
    fun start(found: List<Long>, current: Long?): Long? = if (current != null && current in found) current else found.lastOrNull()

    /** The match [by] steps on from [current] (+1 = next, towards newer; -1 = previous), round the ends. */
    fun step(found: List<Long>, current: Long?, by: Int): Long? {
        if (found.isEmpty()) return null
        val i = found.indexOf(current)
        if (i < 0) return if (by >= 0) found.first() else found.last()
        return found[Math.floorMod(i + by, found.size)]
    }

    /** "3 of 12" beside the box; "No matches" once something is typed and nothing holds it; "" before. */
    fun count(found: List<Long>, current: Long?, query: String): String = when {
        query.isBlank() -> ""
        found.isEmpty() -> "No matches"
        else -> "${found.indexOf(current).coerceAtLeast(0) + 1} of ${found.size}"
    }

    /** Where the words of [query] stand in [text], for the marker: in order, touching ones joined. */
    fun ranges(text: String, query: String): List<IntRange> {
        val spans = ArrayList<IntRange>()
        for (w in Search.words(query)) {
            var from = text.indexOf(w, 0, ignoreCase = true)
            while (from >= 0) { spans += from until from + w.length; from = text.indexOf(w, from + w.length, ignoreCase = true) }
        }
        val out = ArrayList<IntRange>()
        for (r in spans.sortedBy { it.first }) {
            val last = out.lastOrNull()
            if (last != null && r.first <= last.last + 1) out[out.size - 1] = last.first..maxOf(last.last, r.last) else out += r
        }
        return out
    }
}

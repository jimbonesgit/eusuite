package com.eumeter.eumessages

/**
 * FINDING INSIDE A CONVERSATION (docs/USABILITY_2026-11-21.md U24). A search
 * hit used to open its conversation at the newest message, leaving the
 * person to scroll for the one that matched. Now the thread opens AT the
 * match, marked, with previous / next; the same bar is the thread's own
 * search (the magnifier in its bar).
 *
 * What matches is the inbox's rule ([Search]): the messages holding every
 * word; failing any, those holding at least one — the same two steps by
 * which the inbox chose the line it showed under the hit, so the message
 * opened is the one that was shown.
 */
object ThreadFind {
    /** Positions in [texts] (null = not a message: a day line) that match [query], in the list's own order. */
    fun matches(texts: List<String?>, query: String): List<Int> {
        val words = Search.words(query)
        if (words.isEmpty()) return emptyList()
        fun at(test: (String) -> Boolean) = texts.indices.filter { i -> texts[i]?.let(test) == true }
        return at { t -> words.all { t.contains(it, ignoreCase = true) } }.ifEmpty { at { t -> words.any { t.contains(it, ignoreCase = true) } } }
    }

    /** From match [at] of [count], [by] steps on, going round at either end; -1 when there are none. */
    fun step(at: Int, count: Int, by: Int): Int = if (count <= 0) -1 else ((at + by) % count + count) % count

    /** "2 of 5", counted in the list's order (the thread's runs newest first, so 1 is the newest match). */
    fun label(at: Int, count: Int): String = if (count <= 0 || at < 0) "None" else "${at + 1} of $count"

    /** Where each of [words] stands in [text] (start, end), for marking; overlapping finds are left as they come. */
    fun spans(text: String, query: String): List<Pair<Int, Int>> = buildList {
        for (w in Search.words(query)) {
            var from = 0
            while (true) {
                val i = text.indexOf(w, from, ignoreCase = true)
                if (i < 0) break
                add(i to i + w.length); from = i + w.length
            }
        }
    }
}

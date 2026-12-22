package com.eumeter.eumessages

/**
 * FINDING AN OLD MESSAGE: what a search box matches, one rule for the phone
 * and the desktop (both stores ask here; compiled by both).
 *
 * Every word typed must be found, in any order, each either in the
 * conversation's name or in one of its messages ("anna tuesday" finds Anna's
 * chat where she wrote "see you Tuesday") — the same rule eumail's search
 * keeps (eumail seam 1.1). Before 2026-11-21 the words had to stand together
 * as one phrase, so "dinner anna" found nothing. `%` and `_` typed are
 * themselves, not wildcards.
 *
 * The line shown under a hit is the newest message holding every word the
 * name lacks; failing that, the newest holding any of them.
 */
object Search {
    /** At most this many words are matched (a pasted paragraph would otherwise make a long query). */
    private const val MAX_WORDS = 8

    fun words(query: String): List<String> =
        query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.take(MAX_WORDS)

    /** [w] as a LIKE pattern that matches it anywhere, its own `%`, `_` and `\` taken literally (with ESCAPE '\'). */
    fun like(w: String): String = "%" + w.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

    /**
     * The conversation filter: " AND (…)" per word, and its arguments, in order.
     * Empty for no words. The conversation table's columns are `id`, `title` and `space` (the community or group it stands under: a group is found by its community's name too); messages are `msg(conv, text)`.
     */
    fun convClause(words: List<String>): Pair<String, List<String>> {
        val sql = StringBuilder(); val args = ArrayList<String>()
        for (w in words) {
            sql.append(" AND (title LIKE ? ESCAPE '\\' OR space LIKE ? ESCAPE '\\' OR id IN (SELECT conv FROM msg WHERE text LIKE ? ESCAPE '\\'))")
            args += like(w); args += like(w); args += like(w)
        }
        return sql.toString() to args
    }

    /** The words the name does not hold: what a message line has to show. Empty = the name says it all (no line). */
    fun notInName(title: String, words: List<String>): List<String> = words.filterNot { title.contains(it, ignoreCase = true) }

    /**
     * The two snippet queries' WHERE parts after `conv=? AND `: every word, then any word.
     * Each comes with its arguments (the conversation id is the caller's first argument).
     */
    fun snippetAll(words: List<String>): Pair<String, List<String>> =
        words.joinToString(" AND ") { "text LIKE ? ESCAPE '\\'" } to words.map(::like)

    /**
     * PEOPLE FIRST (Jim, 2026-12-20: search works the same on the phone and the computer, people first): of what a
     * search found, the conversations whose NAME holds every word stand before those found by a message, each
     * part in the order it came (pinned, then newest). [byName] = the hit has no message line to show.
     */
    fun <T> peopleFirst(hits: List<T>, byName: (T) -> Boolean): List<T> = hits.filter(byName) + hits.filterNot(byName)

    fun snippetAny(words: List<String>): Pair<String, List<String>> =
        "(" + words.joinToString(" OR ") { "text LIKE ? ESCAPE '\\'" } + ")" to words.map(::like)
}

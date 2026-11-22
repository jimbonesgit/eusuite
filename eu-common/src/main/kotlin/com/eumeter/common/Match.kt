package com.eumeter.common

/**
 * THE FAMILY'S TEXT MATCHER. One way to say "this name answers this search",
 * and one order for the answers, so a search in eufiles, eusafe, eumessages
 * and eumeter's cabinets agrees with itself.
 *
 * It starts as eumeter's own cabinet search (CabinetSearch, 2026-09-16),
 * unchanged: every word of the query must appear; an exact name ranks
 * first, then a name that starts with the query, then the rest.
 */
object Match {

    /** The words of a query, lower case. */
    fun terms(query: String): List<String> =
        query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }

    const val EXACT = 0
    const val PREFIX = 1
    const val CONTAINS = 2

    /**
     * How well [nameLower] (already lower case) answers the query [q]
     * (trimmed, lower case) whose words are [terms]: [EXACT], [PREFIX],
     * [CONTAINS], or null when some word is missing.
     */
    fun band(nameLower: String, q: String, terms: List<String>): Int? = when {
        terms.isEmpty() -> null
        !terms.all { nameLower.contains(it) } -> null
        nameLower == q -> EXACT
        nameLower.startsWith(q) -> PREFIX
        else -> CONTAINS
    }

    /** [band] from a raw query and name. */
    fun band(name: String, query: String): Int? =
        band(name.lowercase(), query.trim().lowercase(), terms(query))

    /**
     * True when every word of the query begins a word of [nameLower] ("tax"
     * in "my tax return", not in "syntax"): a closer answer than a word
     * found in the middle of another.
     */
    fun wordStarts(nameLower: String, terms: List<String>): Boolean =
        terms.isNotEmpty() && terms.all { t ->
            var i = nameLower.indexOf(t)
            var found = false
            while (i >= 0 && !found) {
                found = i == 0 || !nameLower[i - 1].isLetterOrDigit()
                i = nameLower.indexOf(t, i + 1)
            }
            found
        }

    /** True when every word of the query is in [textLower]. */
    fun containsAll(textLower: String, terms: List<String>): Boolean =
        terms.isNotEmpty() && terms.all { textLower.contains(it) }

    /** Characters of context on either side of the first matched word. */
    const val SNIPPET_RADIUS = 48

    /**
     * The passage around the earliest word, on one line: line breaks folded
     * to spaces, cut at [radius] either side with an ellipsis where text
     * was dropped.
     */
    fun snippet(text: String, lower: String = text.lowercase(), terms: List<String>, radius: Int = SNIPPET_RADIUS): String {
        val at = terms.mapNotNull { t -> lower.indexOf(t).takeIf { it >= 0 } }.minOrNull() ?: 0
        val start = (at - radius).coerceAtLeast(0)
        val end = (at + radius).coerceAtMost(text.length)
        val core = text.substring(start, end).replace(Regex("\\s+"), " ").trim()
        return buildString {
            if (start > 0) append('…')
            append(core)
            if (end < text.length) append('…')
        }
    }
}

package com.eumeter.ui.cabinet

/**
 * SEARCH WITHIN A CABINET (FILING_CABINET_SPEC.md "Next: search").
 *
 * One pure engine, fed by each platform the way the classic list is fed:
 * every drawer, note and file under the surface being searched, notes with
 * their current text. Two answers come back, in the order Jim asked for
 * — "by-name matches at the top and within-text matches below":
 *
 *  - [CabinetSearchResult.byName]: anything whose NAME holds every term.
 *    Exact name first, then names that start with the query, then the
 *    rest, alphabetical within each band.
 *  - [CabinetSearchResult.inText]: notes whose TEXT holds every term and
 *    whose name did not (a note is listed once, in the higher section),
 *    newest edit first, each with a snippet around the first term.
 *
 * Matching is case-insensitive and term-wise: "tax 2025" finds "2025 tax
 * return" and a note whose text mentions both words anywhere. Terms are
 * whitespace-separated; there is no phrase or operator syntax — a cabinet
 * is not a corpus, and the thing people actually type is a word or two.
 */
data class SearchEntry(
    val key: String,
    val kind: DrawerListItem.Kind,
    val name: String,
    /** Notes only: the current text. Null = nothing to search inside. */
    val text: String? = null,
    /** Where it sits, for the row's second line: "Work › Invoices". */
    val place: String = "",
    /** The note's latest edit, for ordering text hits. */
    val modifiedAt: Long? = null,
) {
    /** Lower-cased once per entry, not once per keystroke (see rememberCabinetSearch). */
    val nameLower: String by lazy(LazyThreadSafetyMode.PUBLICATION) { name.lowercase() }
    val textLower: String? by lazy(LazyThreadSafetyMode.PUBLICATION) { text?.lowercase() }
}

data class SearchHit(
    val entry: SearchEntry,
    /** Text hits: the passage around the first term; name hits: null. */
    val snippet: String? = null,
)

data class CabinetSearchResult(
    val query: String,
    val byName: List<SearchHit>,
    val inText: List<SearchHit>,
) {
    val isEmpty: Boolean get() = byName.isEmpty() && inText.isEmpty()
    val total: Int get() = byName.size + inText.size

    companion object {
        val NONE = CabinetSearchResult("", emptyList(), emptyList())
    }
}

object CabinetSearch {
    /** Characters of context on either side of the first matched term. */
    const val SNIPPET_RADIUS = 48
    /** Hits per section — plenty to scroll, not enough to stall a phone. */
    const val LIMIT = 200

    fun terms(query: String): List<String> =
        query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }

    fun run(query: String, entries: List<SearchEntry>, limit: Int = LIMIT): CabinetSearchResult {
        val terms = terms(query)
        if (terms.isEmpty()) return CabinetSearchResult.NONE
        val q = query.trim().lowercase()
        val byName = ArrayList<Pair<Int, SearchEntry>>()
        val inText = ArrayList<SearchHit>()
        for (e in entries) {
            val name = e.nameLower
            if (terms.all { name.contains(it) }) {
                val band = when {
                    name == q -> 0
                    name.startsWith(q) -> 1
                    else -> 2
                }
                byName += band to e
                continue
            }
            val text = e.text ?: continue
            val lower = e.textLower ?: continue
            if (terms.all { lower.contains(it) }) {
                inText += SearchHit(e, snippet(text, lower, terms))
            }
        }
        return CabinetSearchResult(
            query = query.trim(),
            byName = byName
                .sortedWith(compareBy<Pair<Int, SearchEntry>> { it.first }.thenBy { it.second.name.lowercase() })
                .take(limit)
                .map { SearchHit(it.second) },
            inText = inText
                .sortedWith(
                    compareByDescending<SearchHit> { it.entry.modifiedAt ?: 0L }
                        .thenBy { it.entry.name.lowercase() },
                )
                .take(limit),
        )
    }

    /**
     * The passage around the earliest term, on one line: line breaks
     * folded to spaces, cut at [SNIPPET_RADIUS] either side with an
     * ellipsis where text was dropped.
     */
    fun snippet(text: String, lower: String = text.lowercase(), terms: List<String>): String {
        val at = terms.mapNotNull { t -> lower.indexOf(t).takeIf { it >= 0 } }.minOrNull() ?: 0
        val start = (at - SNIPPET_RADIUS).coerceAtLeast(0)
        val end = (at + SNIPPET_RADIUS).coerceAtMost(text.length)
        val core = text.substring(start, end).replace(Regex("\\s+"), " ").trim()
        return buildString {
            if (start > 0) append('…')
            append(core)
            if (end < text.length) append('…')
        }
    }
}

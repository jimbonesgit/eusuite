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
 *  - [CabinetSearchResult.inText]: notes whose TEXT holds every term and
 *    whose name did not (a note is listed once, in the higher section),
 *    each with a snippet around the first term.
 *
 * Within each, [SearchRank] orders them: where it matched, how often and
 * how lately this device opened it, what it is; alphabetical only as the
 * last tie-break (2026-11-18).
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
    const val SNIPPET_RADIUS = com.eumeter.common.Match.SNIPPET_RADIUS
    /** Hits per section — plenty to scroll, not enough to stall a phone. */
    const val LIMIT = 200

    /** The family's matcher (eu-common's Match) began as this search, unchanged. */
    fun terms(query: String): List<String> = com.eumeter.common.Match.terms(query)

    /**
     * [uses]: this device's opens ([OpenedLedger.uses]) by entry key —
     * what [SearchRank] needs to put the things you use first.
     */
    fun run(
        query: String,
        entries: List<SearchEntry>,
        limit: Int = LIMIT,
        uses: Map<String, OpenedLedger.Use> = emptyMap(),
        now: Long = System.currentTimeMillis(),
    ): CabinetSearchResult {
        val terms = terms(query)
        if (terms.isEmpty()) return CabinetSearchResult.NONE
        val q = query.trim().lowercase()
        val byName = ArrayList<Pair<Double, SearchEntry>>()
        val inText = ArrayList<Pair<Double, SearchHit>>()
        for (e in entries) {
            val band = com.eumeter.common.Match.band(e.nameLower, q, terms)
            if (band != null) {
                byName += SearchRank.byName(e, band, terms, uses[e.key], now) to e
                continue
            }
            val text = e.text ?: continue
            val lower = e.textLower ?: continue
            if (com.eumeter.common.Match.containsAll(lower, terms)) {
                inText += SearchRank.inText(e, lower, terms, uses[e.key], now) to SearchHit(e, snippet(text, lower, terms))
            }
        }
        return CabinetSearchResult(
            query = query.trim(),
            byName = byName
                .sortedWith(compareByDescending<Pair<Double, SearchEntry>> { it.first }.thenBy { it.second.nameLower })
                .take(limit)
                .map { SearchHit(it.second) },
            inText = inText
                .sortedWith(
                    compareByDescending<Pair<Double, SearchHit>> { it.first }
                        .thenByDescending { it.second.entry.modifiedAt ?: 0L }
                        .thenBy { it.second.entry.nameLower },
                )
                .take(limit)
                .map { it.second },
        )
    }

    /**
     * The passage around the earliest term, on one line: line breaks
     * folded to spaces, cut at [SNIPPET_RADIUS] either side with an
     * ellipsis where text was dropped.
     */
    fun snippet(text: String, lower: String = text.lowercase(), terms: List<String>): String =
        com.eumeter.common.Match.snippet(text, lower, terms)
}

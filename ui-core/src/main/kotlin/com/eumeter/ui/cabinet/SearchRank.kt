package com.eumeter.ui.cabinet

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow

/**
 * HOW SEARCH ORDERS WHAT IT FOUND (Jim, 2026-11-18: "should prioritize
 * recent/regularly opened things over just alphabetical sort of all
 * matches … prioritizing in title, in the regular note, over other ones
 * with the name in the title or where the name is mentioned in a note, or
 * it's not been opened in years"). One ranking, used by eumeter's search on
 * the phone and on the computer ([CabinetSearch.run]).
 *
 * The two sections stay — things whose NAME matched above, notes whose TEXT
 * matched below — and within each, a score:
 *
 *  - WHERE it matched: the whole name > the name's start > the start of a
 *    word in it > inside a word; in the text, a match in its opening line
 *    (where a note says what it is) counts a little more.
 *  - HOW YOU USE IT, on this device ([OpenedLedger]): a decayed count of
 *    opens (halving every [HALF_LIFE_MS]), so the note you open every week
 *    rises and one untouched for years sinks; plus a nudge for one opened
 *    in the last days.
 *  - WHAT it is, faintly: a note or a cabinet before a file.
 *  - For text hits, how lately it was written.
 *
 * Names in A–Z order only break a tie.
 */
object SearchRank {
    /** An open's weight halves in this time: a month. */
    const val HALF_LIFE_MS = 30L * 24 * 3_600_000L
    private const val DAY_MS = 24 * 3_600_000.0

    /** [use]'s open count, decayed to [now]. */
    fun decayed(use: OpenedLedger.Use, now: Long): Double {
        val age = (now - use.lastOpened).coerceAtLeast(0L).toDouble()
        return use.count * 0.5.pow(age / HALF_LIFE_MS)
    }

    /** What use adds: 0 for never opened (or long ago), up to 4. */
    fun useScore(use: OpenedLedger.Use?, now: Long): Double {
        if (use == null) return 0.0
        val habit = min(3.5, 1.5 * ln(1.0 + decayed(use, now)))
        val ageDays = (now - use.lastOpened).coerceAtLeast(0L) / DAY_MS
        val lately = 0.5 * exp(-ageDays / 7.0)
        return habit + lately
    }

    /** Where in the name: [com.eumeter.common.Match]'s band, with the start of a word between a prefix and the middle of a word. */
    fun nameScore(band: Int, wordStart: Boolean): Double = when (band) {
        com.eumeter.common.Match.EXACT -> 4.0
        com.eumeter.common.Match.PREFIX -> 3.0
        else -> if (wordStart) 2.0 else 1.0
    }

    fun kindScore(kind: DrawerListItem.Kind): Double = when (kind) {
        DrawerListItem.Kind.NOTE, DrawerListItem.Kind.CABINET -> 0.1
        DrawerListItem.Kind.DRAWER -> 0.05
        else -> 0.0
    }

    /** A name hit's score. */
    fun byName(e: SearchEntry, band: Int, terms: List<String>, use: OpenedLedger.Use?, now: Long): Double =
        nameScore(band, com.eumeter.common.Match.wordStarts(e.nameLower, terms)) + useScore(use, now) + kindScore(e.kind)

    /** A text hit's score: use, how lately written (0..1, fading over months), the opening line. */
    fun inText(e: SearchEntry, textLower: String, terms: List<String>, use: OpenedLedger.Use?, now: Long): Double {
        val edited = e.modifiedAt?.let { exp(-((now - it).coerceAtLeast(0L) / DAY_MS) / 90.0) } ?: 0.0
        val head = textLower.substringBefore('\n').take(120)
        val inHead = if (com.eumeter.common.Match.containsAll(head, terms)) 0.5 else 0.0
        return useScore(use, now) + edited + inHead
    }
}

package com.eumeter.app.domain.sync

import org.json.JSONArray

/**
 * A SESSION'S PAUSES, EACH WITH ITS TIMES (2026-12-13). A session used to keep
 * its finished pauses only as a total (`pausedAccumMs`), so nothing that
 * looked at what happened DURING the session could leave the pauses out: it
 * knew how long they were, not when. The field `pauses` holds them as
 * `[[start,end],…]`, oldest first, written whenever a pause is closed.
 *
 * `pausedAccumMs` stays the figure the length is computed from, and stays
 * true on its own: a session written before this field, or by a device that
 * does not know it, has a total and fewer intervals than make it up. What the
 * intervals do not account for is [unplaced]; readers say so rather than guess.
 *
 * One shape on both sides: the phone's column and the record's row both hold
 * this JSON text.
 */
object SessionPauses {
    fun parse(json: String?): List<Pair<Long, Long>> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val a = JSONArray(json)
            (0 until a.length()).mapNotNull { i ->
                val p = a.optJSONArray(i) ?: return@mapNotNull null
                val s = p.optLong(0, -1); val e = p.optLong(1, -1)
                if (s >= 0 && e > s) s to e else null
            }
        }.getOrDefault(emptyList()).sortedBy { it.first }
    }

    fun encode(pauses: List<Pair<Long, Long>>): String? =
        if (pauses.isEmpty()) null else JSONArray().also { a -> pauses.forEach { a.put(JSONArray().put(it.first).put(it.second)) } }.toString()

    /** [json] with the pause [start]..[end] closed onto it. A pause already there (the same start) is not doubled. */
    fun closed(json: String?, start: Long, end: Long): String? {
        val had = parse(json)
        if (end <= start || had.any { it.first == start }) return encode(had)
        return encode((had + (start to end)).sortedBy { it.first })
    }

    /**
     * The pause [start]..[end] closed: (the paused total, the intervals) it leaves. A pause the intervals already
     * hold (the same start: it was ended on another device) is counted in the total already and is left as it is.
     */
    fun close(accumMs: Long, json: String?, start: Long, end: Long): Pair<Long, String?> {
        if (end <= start || parse(json).any { it.first == start }) return accumMs to json
        return (accumMs + (end - start)) to closed(json, start, end)
    }

    /** A pause in progress, unless [pauses] says it was ended (on another device): the start it has, or null. */
    fun stillPaused(pauseStartedAt: Long?, pauses: String?): Long? =
        pauseStartedAt?.takeIf { at -> parse(pauses).none { it.first == at } }

    /** What is left of a total and its intervals when the session ended at [end]: nothing after an end is part of it. */
    fun until(end: Long, accumMs: Long, json: String?): Pair<Long, String?> {
        val all = parse(json)
        val kept = all.mapNotNull { (s, e) -> if (s >= end) null else s to minOf(e, end) }
        if (kept == all) return accumMs to json
        return (unplaced(accumMs, all) + kept.sumOf { it.second - it.first }) to encode(kept)
    }

    /**
     * RECORDING ENDS A PAUSE (2027-01-01). A session paused, then worked in again without pressing Resume, kept its
     * pause until the end: two hours of work read as 0 minutes. A thing recorded at [at] in a session paused since
     * [pauseStart] says the person is back. Not in the first minute: the editor's own last save lands just after the
     * press on Pause.
     */
    fun endedByRecording(pauseStart: Long, at: Long): Boolean = at - pauseStart > SETTLE_MS

    const val SETTLE_MS = 60_000L

    /** How much of the paused total [accumMs] the known intervals do not account for; 0 when they cover it. */
    fun unplaced(accumMs: Long, pauses: List<Pair<Long, Long>>): Long =
        (accumMs - pauses.sumOf { it.second - it.first }).coerceAtLeast(0L)

    /**
     * Two versions of one session (a merge): the paused total is the larger, as before, and the intervals are
     * both versions' together, the same pause (same start) once with its EARLIER end: a session paused on the phone
     * and taken up again on the computer was running from then on, and the phone, which never heard, would close the
     * pause hours later at the end (2027-01-01; the later end was kept, and the session read as 0 minutes). The same
     * answer whichever side is named first, and the same again when repeated.
     */
    fun merged(a: String?, b: String?): String? =
        encode((parse(a) + parse(b)).groupBy { it.first }.map { (s, same) -> s to same.minOf { it.second } }.sortedBy { it.first })

    /**
     * The paused total of two versions of one session taken together: what the merged intervals add up to, plus
     * the larger of what either version could not place. Never the larger of the two totals: two versions that
     * each hold a pause the other never saw were paused for both (2026-12-13; an end kept over a pause took the
     * larger total and the session read longer than it ran).
     */
    fun total(aAccumMs: Long, aPauses: String?, bAccumMs: Long, bPauses: String?): Long {
        val all = parse(merged(aPauses, bPauses))
        return maxOf(unplaced(aAccumMs, parse(aPauses)), unplaced(bAccumMs, parse(bPauses))) + all.sumOf { it.second - it.first }
    }

    /**
     * NO PAUSE IS LOST TO A NEWER VERSION THAT NEVER SAW IT. One session
     * paused on two devices before they met: each row holds its own pause,
     * the newer row wins as every row does, and the other pause (its times,
     * and its share of the total) was gone. A pause is a fact with times;
     * nothing un-pauses a session after the event, so both stand.
     *
     * What the winning version must hold to keep the other's pauses: (the
     * paused total, the intervals), or null when it already holds every one
     * of them. The total is the intervals' own sum plus the larger of what
     * either version could not place. The caller writes it as a fresh edit
     * so it travels; a row that already holds everything gives null, so the
     * same merge made twice, or on two devices, settles. [end]: the winner's
     * end, when it has one; a pause made after it is no part of the session.
     */
    fun kept(winnerAccumMs: Long, winnerPauses: String?, otherAccumMs: Long, otherPauses: String?, end: Long? = null): Pair<Long, String?>? {
        val mine = parse(winnerPauses)
        val theirs = parse(otherPauses)
        if (theirs.isEmpty()) return null
        fun cut(json: String?) = parse(if (end == null) json else until(end, 0L, json).second)
        val all = cut(merged(winnerPauses, otherPauses))
        if (all == cut(winnerPauses)) return null
        val loose = maxOf(unplaced(winnerAccumMs, mine), unplaced(otherAccumMs, theirs))
        return (loose + all.sumOf { it.second - it.first }) to encode(all)
    }
}

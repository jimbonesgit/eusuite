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

    /** How much of the paused total [accumMs] the known intervals do not account for; 0 when they cover it. */
    fun unplaced(accumMs: Long, pauses: List<Pair<Long, Long>>): Long =
        (accumMs - pauses.sumOf { it.second - it.first }).coerceAtLeast(0L)

    /**
     * Two versions of one session (a merge): the paused total is the larger, as before, and the intervals are
     * both versions' together, the same pause (same start) once with its later end. The same answer whichever
     * side is named first, and the same again when repeated.
     */
    fun merged(a: String?, b: String?): String? =
        encode((parse(a) + parse(b)).groupBy { it.first }.map { (s, same) -> s to same.maxOf { it.second } }.sortedBy { it.first })
}

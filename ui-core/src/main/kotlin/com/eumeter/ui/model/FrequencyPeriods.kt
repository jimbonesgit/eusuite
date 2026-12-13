package com.eumeter.ui.model

import com.eumeter.ui.data.MetricPeriodInfo
import com.eumeter.ui.data.standsUntil
import com.eumeter.ui.time.nextAnchorMs
import com.eumeter.ui.time.periodAnchorMs
import com.eumeter.ui.time.wallClockMs

/**
 * IN HOW MANY OF THE METRIC'S PERIODS THE YES/NO WAS [target]: the old-style
 * frequency goal ("Yes in at least N periods"), for both engines (the phone's
 * and the shared one call this, so they cannot count differently).
 *
 * THE PERIODS ARE THE METRIC'S OWN, FROM ITS CONFIG (2026-12-08). They used to
 * be told apart by the reset ROWS found among the entries, and a reset row is
 * written when the app next looks: one row however many periods went by. A
 * week nobody opened the app in was one period, not seven, so "No in at least
 * 5 periods" stood at 1 after a week of No, and a Yes followed by six untouched
 * days read as one period of Yes and nothing else. Now:
 *
 *  - a fixed reset: each occurrence of its anchor begins a period, an entry
 *    belonging to the period its own recorded clock says (wallClockMs), as
 *    the tile judges it;
 *  - a rolling window: its width, end to end back from now (the data pages'
 *    "by period");
 *  - no reset: the metric has no periods, and the whole window is the one
 *    stretch there is. The count is then 0 or 1. A goal of MORE than one
 *    period could then never be met (2026-12-08, second pass), so for such a
 *    goal the callers hand in [dayAnchor], the record's day change, and the
 *    periods are the record's days: "Yes in at least 5" is Yes on five days,
 *    a value that holds counting on every day it stood. A goal of one keeps
 *    the one stretch (what stands, or the last answer), as before.
 *
 * A reset row written BY HAND ([isHandReset]) still ends a stretch where it
 * stands, inside a period: the person's own act. An automatic reset row ends
 * nothing (the period's own boundary already did); it only says what value
 * the reset left.
 *
 * A stretch counts by the last answer given inside it. With no answer inside:
 *  - what the reset left, for a yes/no with a fixed reset ([leaves]: the tile
 *    shows that value in a period nobody touched, whether the metric holds its
 *    value or counts events);
 *  - for a value that holds ([holds]), the answer still standing from before
 *    ([opening] for the first stretch; later, the last answer unless the
 *    metric's reset has cleared it: [standsUntil]);
 *  - otherwise nothing, and the stretch does not count.
 *
 * [rows] are the metric's rows inside the goal window, summaries left out,
 * oldest first. [windowStart] is where the window begins on its own measure
 * (0 or less = no beginning). Periods before the metric's first row are not
 * made up: the count begins at the window's start only when the metric was
 * already in use before it ([usedBefore]), else at its first row.
 */
fun <T> qualifyingPeriods(
    rows: List<T>,
    at: (T) -> Long,
    tzOffsetMin: (T) -> Int?,
    isReset: (T) -> Boolean,
    isHandReset: (T) -> Boolean,
    bool: (T) -> Boolean?,
    target: Boolean,
    holds: Boolean,
    opening: Boolean?,
    leaves: Boolean?,
    period: MetricPeriodInfo?,
    windowStart: Long,
    now: Long,
    usedBefore: Boolean = opening != null,
    /** What the tile shows now in a period nobody has touched, for a metric with no row at all in the window. */
    emptyNow: Boolean? = null,
    /** The record's day change ("04:00"), for a metric with NO reset whose goal asks for more than one period: its periods are then days. */
    dayAnchor: String? = null,
): Int {
    val width = period?.rollingWindowMs?.takeIf { period.resetMode == "rolling" && it > 0L }
    val anchor = period?.anchor?.takeIf { period.resetMode == "fixed" && it.isNotBlank() }
        ?: dayAnchor?.takeIf { width == null && it.isNotBlank() }
    // Where a row sits on the period's measure: a fixed period by the row's own clock, the rest by the instant.
    fun place(r: T): Long = if (anchor != null) wallClockMs(at(r), tzOffsetMin(r)) else at(r)
    // The start of the period a moment falls in.
    fun periodOf(t: Long): Long = when {
        anchor != null -> periodAnchorMs(anchor, t)
        width != null -> now + 1 - (Math.floorDiv(now - t, width) + 1) * width
        else -> Long.MIN_VALUE
    }
    fun next(start: Long): Long = when {
        anchor != null -> nextAnchorMs(anchor, start) ?: Long.MAX_VALUE
        width != null -> start + width
        else -> Long.MAX_VALUE
    }

    if (rows.isEmpty() && !usedBefore) return if (emptyNow == target) 1 else 0
    val first = when {
        usedBefore && windowStart > 0L -> windowStart
        rows.isNotEmpty() -> place(rows.first())
        else -> now
    }
    val byPeriod = rows.groupBy { periodOf(place(it)) }
    val last = periodOf(now)

    var count = 0
    var standing: Boolean? = opening ?: leaves.takeIf { usedBefore }
    // The last answer given and where it sits, for a value that holds across a boundary that did not clear it.
    var answer: Boolean? = null
    var answerAt = Long.MIN_VALUE
    var start = periodOf(first)
    var guard = 0
    while (start <= last && guard++ < MAX_FREQUENCY_PERIODS) {
        if (guard > 1) {
            // A new period began: what stands in it before anyone answers.
            standing = when {
                holds && answer != null && standsUntil(answerAt, period) > start -> answer
                else -> leaves
            }
        }
        var inside: Boolean? = null
        var answered = false
        for (r in byPeriod[start].orEmpty()) {
            if (isReset(r)) {
                if (isHandReset(r)) {
                    if ((if (answered) inside else standing) == target) count++
                    answered = false; inside = null
                    answer = null
                }
                // either way, the row says what the reset left
                standing = bool(r) ?: if (isHandReset(r)) null else standing
            } else {
                answered = true; inside = bool(r)
                answer = bool(r); answerAt = place(r)
            }
        }
        if ((if (answered) inside else standing) == target) count++
        val n = next(start)
        if (n <= start) break
        start = n
    }
    return count
}

/** No window is cut into more periods than this (a rolling window of minutes over years). */
private const val MAX_FREQUENCY_PERIODS = 5_000

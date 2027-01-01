package com.eumeter.app.domain.sync

/**
 * HOW LONG A SESSION WAS (2027-01-01; Jim: "showing 0 minutes for sessions I know for a fact were much longer").
 *
 * The one place a session's length is worked out. Everything used `end - start - paused` cut off at 0, so a paused
 * total that was wrong read as a session of 0 minutes and nothing said so. Here the pauses are read against what was
 * recorded in the session: a pause something was recorded in ended there ([SessionPauses.endedByRecording]), a pause
 * after the end is no part of it, two pauses over the same time are paused once. Rows already in a record are read
 * right this way; none is rewritten.
 */
object SessionLength {
    /**
     * [ranMs] null: it cannot be known (the end is before the start). [pausedMs]: what was left out.
     * [timesKnown] false: part of the paused time is only a total (sessions from before 2026-12-13), so it could
     * not be read against what was recorded.
     */
    data class Said(val spanMs: Long, val ranMs: Long?, val pausedMs: Long, val timesKnown: Boolean)

    fun of(
        startedAt: Long,
        /** The end, or the time now for a session still running. */
        end: Long,
        pausedAccumMs: Long,
        pauseStartedAt: Long?,
        pauses: String?,
        /** When things were recorded in it. */
        recordedAt: Collection<Long> = emptyList(),
    ): Said {
        val span = end - startedAt
        if (span < 0) return Said(span, null, 0L, true)
        val stored = SessionPauses.parse(pauses)
        val open = SessionPauses.stillPaused(pauseStartedAt, pauses)?.let { listOf(it to maxOf(end, it)) }.orEmpty()
        val times = recordedAt.sorted()
        val spans = (stored + open).mapNotNull { (s, e) ->
            val back = times.firstOrNull { it in s..e && SessionPauses.endedByRecording(s, it) } ?: e
            val from = maxOf(s, startedAt)
            val to = minOf(back, end)
            if (to > from) from to to else null
        }.sortedBy { it.first }
        var placed = 0L
        var upTo = Long.MIN_VALUE
        for ((s, e) in spans) {
            if (e > upTo) placed += e - maxOf(s, upTo)
            upTo = maxOf(upTo, e)
        }
        val loose = SessionPauses.unplaced(pausedAccumMs, stored)
        val paused = (placed + loose).coerceAtMost(span)
        return Said(span, span - paused, paused, loose < 1_000L)
    }

    /** "1h 32m", "4m", "40s". */
    fun words(ms: Long): String {
        val m = ms / 60_000
        return when {
            m >= 60 -> "%dh %02dm".format(m / 60, m % 60)
            m >= 1 -> "${m}m"
            else -> "${(ms / 1000).coerceAtLeast(0)}s"
        }
    }

    /**
     * The length as it is written: "1h 32m", "1h 32m · paused 20m"; where only the total of the pauses was kept and
     * it is most of the session, the whole time first, so that a wrong total is never shown as the length.
     */
    fun line(s: Said): String = when {
        s.ranMs == null -> "length not known: it ends before it starts"
        s.pausedMs < 60_000 -> words(s.ranMs)
        !s.timesKnown && s.pausedMs * 2 > s.spanMs -> "${words(s.spanMs)} from start to end, ${words(s.pausedMs)} of it marked paused"
        else -> "${words(s.ranMs)} · paused ${words(s.pausedMs)}"
    }
}

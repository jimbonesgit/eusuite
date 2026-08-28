package com.eumeter.ui.time

import org.json.JSONArray
import org.json.JSONObject

/**
 * One in-flight timer or stopwatch, and the arithmetic that governs it.
 *
 * WALL-CLOCK ANCHORED, and that is the whole design: elapsed time is derived
 * from `startedAt` and the accumulated pause, never counted tick by tick. A
 * run is therefore immune to recomposition, to the app being backgrounded or
 * killed, and to the machine sleeping — the per-second ticker that repaints a
 * panel is purely cosmetic and can be wrong without the DATA being wrong.
 *
 * Lifted out of the Android TimeKeeper so both platforms share it. What stayed
 * behind is genuinely platform business: WHERE runs are persisted, HOW a due
 * countdown is noticed while the app isn't looking, and what a completion
 * notification looks like. The rules for what a run IS live here.
 */
data class TimeRun(
    val metricId: Long,
    /** Non-null = countdown; null = stopwatch. */
    val targetMs: Long?,
    /** Wall clock, ms. */
    val startedAt: Long,
    /** Total ms spent paused, over closed pause intervals. */
    val pausedAccum: Long = 0L,
    /** Non-null = currently paused, since this moment. */
    val pauseStartedAt: Long? = null,
) {
    val isRunning: Boolean get() = pauseStartedAt == null

    val isCountdown: Boolean get() = targetMs != null

    /** Time actually run for, excluding every pause. */
    fun elapsedMs(now: Long): Long =
        ((pauseStartedAt ?: now) - startedAt - pausedAccum).coerceAtLeast(0L)

    /** Time left on a running countdown; null for a stopwatch. */
    fun remainingMs(now: Long): Long? =
        targetMs?.let { (it - elapsedMs(now)).coerceAtLeast(0L) }

    /**
     * The wall-clock moment a RUNNING countdown reaches zero; null otherwise.
     *
     * Null while paused is deliberate: a paused countdown has no due moment,
     * because it is not going to arrive at one until it is resumed.
     */
    val dueAt: Long?
        get() = if (targetMs != null && isRunning) startedAt + pausedAccum + targetMs else null

    fun isDue(now: Long): Boolean = dueAt?.let { it <= now } == true

    // ── Transitions ─────────────────────────────────────────────────────────

    fun paused(now: Long): TimeRun =
        if (!isRunning) this else copy(pauseStartedAt = now)

    fun resumed(now: Long): TimeRun {
        val pausedAt = pauseStartedAt ?: return this
        return copy(pausedAccum = pausedAccum + (now - pausedAt), pauseStartedAt = null)
    }

    companion object {
        fun start(metricId: Long, targetMs: Long?, now: Long): TimeRun =
            TimeRun(metricId = metricId, targetMs = targetMs, startedAt = now)
    }
}

/**
 * Persisted form of the in-flight runs.
 *
 * Kept as its own function rather than left to each platform because a run
 * that survives a restart is the point: a stopwatch started on Monday still
 * reads correctly on Tuesday only if the SAME fields cross the restart, in
 * the same shape, on every platform.
 */
fun encodeTimeRuns(runs: Collection<TimeRun>): String {
    val arr = JSONArray()
    runs.forEach { r ->
        arr.put(
            JSONObject().apply {
                put("metricId", r.metricId)
                r.targetMs?.let { put("targetMs", it) }
                put("startedAt", r.startedAt)
                put("pausedAccum", r.pausedAccum)
                r.pauseStartedAt?.let { put("pauseStartedAt", it) }
            },
        )
    }
    return arr.toString()
}

/** Restore runs from [json]. Junk yields no runs rather than throwing — a
 *  corrupt timer file must not stop the app from opening. */
fun decodeTimeRuns(json: String?): Map<Long, TimeRun> {
    if (json.isNullOrBlank()) return emptyMap()
    return runCatching {
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            if (!o.has("metricId") || !o.has("startedAt")) return@mapNotNull null
            TimeRun(
                metricId = o.getLong("metricId"),
                targetMs = if (o.has("targetMs")) o.getLong("targetMs") else null,
                startedAt = o.getLong("startedAt"),
                pausedAccum = o.optLong("pausedAccum", 0L),
                pauseStartedAt = if (o.has("pauseStartedAt")) o.getLong("pauseStartedAt") else null,
            )
        }.associateBy { it.metricId }
    }.getOrElse { emptyMap() }
}

/**
 * The countdowns that have come due at [now].
 *
 * A countdown that finished while nothing was watching still finished THEN,
 * so callers log it with [TimeRun.dueAt] rather than the moment they noticed.
 * The record says what happened, not when the app happened to look.
 */
fun Map<Long, TimeRun>.dueCountdowns(now: Long): List<TimeRun> =
    values.filter { it.isDue(now) }

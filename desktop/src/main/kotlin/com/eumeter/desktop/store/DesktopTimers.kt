package com.eumeter.desktop.store

import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.renderId
import com.eumeter.ui.time.TimerRun
import com.eumeter.ui.time.decodeTimerRuns
import com.eumeter.ui.time.encodeTimerRuns
import com.eumeter.ui.time.formatTimerClock
import com.eumeter.ui.time.timerLink
import com.eumeter.ui.time.timerLinkUnit
import com.eumeter.ui.time.timerLinkValue
import com.eumeter.ui.time.timerRunRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * TIMERS on the desktop (rebuilt 2026-11-14).
 *
 * What a run IS — and what it records — is :ui-core's ([TimerRun],
 * [timerRunRecord]), the same as the phone's. The desktop's own part:
 *
 *  - Runs are kept in this machine's preferences, not the record: a timer
 *    in flight is this machine's state. What reaches the record is the
 *    finished run.
 *  - A countdown reaching zero is ONE NOTIFICATION, never a ring — the
 *    desktop's rule for alarms too — and it is recorded at once, stamped
 *    with the moment it finished. One that came due while the app was
 *    closed is settled the same way at the next start.
 *
 * A timer may live in the main record or in a room's; [stores] names the
 * records to look in, the one on screen first.
 */
class DesktopTimers(
    private val stores: () -> List<DesktopStore>,
    private val scope: CoroutineScope,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val loadRuns: () -> String? = { Prefs.timerRuns() },
    private val saveRuns: (String) -> Unit = { Prefs.setTimerRuns(it) },
    private val notifier: (String, String, String) -> Unit = { t, b, i -> DesktopNotifs.post(t, b, i) },
) {
    private val _runs = MutableStateFlow<Map<Long, TimerRun>>(emptyMap())
    val runs: StateFlow<Map<Long, TimerRun>> = _runs.asStateFlow()

    private var waker: Job? = null

    @Synchronized
    fun restore() {
        _runs.value = decodeTimerRuns(loadRuns())
        settleDue()
        rearm()
    }

    fun start(metricId: Long, targetMs: Long?, link: String?) = mutate { runs ->
        if (metricId in runs) runs else runs + (metricId to TimerRun.start(metricId, targetMs, nowMs(), link))
    }

    fun pause(metricId: Long) = edit(metricId) { it.paused(nowMs()) }
    fun resume(metricId: Long) = edit(metricId) { it.resumed(nowMs()) }
    fun extend(metricId: Long, byMs: Long) = edit(metricId) { it.extended(byMs) }
    fun setRunLink(metricId: Long, link: String?) = edit(metricId) { it.copy(link = link) }

    /** End the run and record nothing. */
    fun discard(metricId: Long) = mutate { it - metricId }

    /** End the run and record it. */
    fun stop(metricId: Long) {
        val run = synchronized(this) { _runs.value[metricId] } ?: return
        mutate { it - metricId }
        record(run, endedAt = nowMs())
    }

    /** Settle every countdown already due: recorded, announced, gone. */
    @Synchronized
    fun settleDue(): List<Long> {
        val now = nowMs()
        val due = _runs.value.values.filter { it.isDue(now) }
        if (due.isEmpty()) return emptyList()
        _runs.value = _runs.value - due.map { it.metricId }.toSet()
        persist()
        due.forEach { run ->
            val at = run.dueAt ?: now
            val name = record(run.copy(finishedAt = at), endedAt = at)
            // "When a timer ends" (routines, R3): the engine itself leaves a long-past end alone. Never throws.
            find { it.renderId == run.metricId }?.let { (s, m) ->
                DesktopRoutineEvents.tell(DesktopRoutineEvents.Event.TimerEnded(s, m.optString("uid"), at))
            }
            // A countdown that finished long ago (the app was closed) is
            // recorded but not announced: the moment has passed.
            if (now - at <= STALE_MS) {
                notifier(name ?: "Timer", "Timer done · ${formatTimerClock((run.targetMs ?: 0L) / 1000L)}", "alarm-clock")
            }
        }
        return due.map { it.metricId }
    }

    fun close() {
        waker?.cancel()
        waker = null
    }

    private fun edit(metricId: Long, change: (TimerRun) -> TimerRun) = mutate { runs ->
        runs[metricId]?.let { runs + (metricId to change(it)) } ?: runs
    }

    private fun mutate(change: (Map<Long, TimerRun>) -> Map<Long, TimerRun>) {
        synchronized(this) {
            _runs.value = change(_runs.value)
            persist()
        }
        rearm()
    }

    private fun persist() = saveRuns(encodeTimerRuns(_runs.value.values))

    /** One sleeper for all runs: the next due moment is the only one that matters. */
    private fun rearm() {
        waker?.cancel()
        val next = synchronized(this) { _runs.value.values.mapNotNull { it.dueAt }.minOrNull() } ?: return
        waker = scope.launch {
            delay((next - nowMs()).coerceAtLeast(0L))
            settleDue()
            rearm()
        }
    }

    private fun find(pred: (JSONObject) -> Boolean): Pair<DesktopStore, JSONObject>? {
        for (s in stores()) {
            val row = s.rows(T.METRICS).firstOrNull { it.isLive && pred(it) }
            if (row != null) return s to row
        }
        return null
    }

    /** Writes the run's row (and its linked duration entry). Returns the timer's name. */
    private fun record(run: TimerRun, endedAt: Long): String? {
        val (store, metric) = find { it.renderId == run.metricId } ?: return null
        val config = metric.optString("config").ifBlank { null }
        val linkKey = (run.link ?: timerLink(config))?.takeIf { it.isNotBlank() }
        // A link names a duration or number metric of the SAME record as the timer.
        val target = linkKey?.let { k ->
            store.rows(T.METRICS).firstOrNull {
                it.isLive && it.optString("uid") == k && it.optString("inputType") in com.eumeter.common.FamilyClock.RUN_TYPES
            }
        }
        val rec = timerRunRecord(run, endedAt, offAt = null, linkName = target?.optString("name")?.ifBlank { null })
        Ops.logEntry(
            store, metric,
            valueInt = rec.ranSecs, valueText = rec.ending, note = rec.note, timestamp = rec.startedAt,
        )
        // a duration metric takes the seconds; a number metric (linked from eutime) a number of the unit chosen there
        if (target != null && rec.ranSecs > 0) {
            val (whole, number) = timerLinkValue(target.optString("inputType"), rec.ranSecs, timerLinkUnit(config))
            if (whole != null || number != null) Ops.logEntry(store, target, valueNumeric = number, valueInt = whole, timestamp = rec.endedAt)
        }
        return metric.optString("name").ifBlank { null }
    }

    private companion object {
        const val STALE_MS = 10 * 60_000L
    }
}

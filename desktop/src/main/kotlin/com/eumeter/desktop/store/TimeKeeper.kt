package com.eumeter.desktop.store

import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.ui.time.TimeRun
import com.eumeter.ui.time.decodeTimeRuns
import com.eumeter.ui.time.dueCountdowns
import com.eumeter.ui.time.encodeTimeRuns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Timers and stopwatches on the desktop.
 *
 * The RULES are :ui-core's [TimeRun] — wall-clock anchored, so a run is
 * derived rather than counted and survives the app being closed. What is
 * desktop's own is the machinery around them: where runs are persisted (this
 * machine's preferences, not the record), and how a due countdown is noticed.
 *
 * Android uses AlarmManager for that last part because a phone aggressively
 * kills processes. A desktop app that is open is simply open, so a coroutine
 * that sleeps until the next due moment is the honest equivalent — and a
 * countdown that came due while the app was CLOSED is settled on the next
 * start, stamped with the moment it actually finished.
 *
 * A running timer is deliberately NOT synced. It is this machine's state, not
 * a fact about you; two machines sharing one stopwatch would fight over it.
 * What reaches the record is the finished duration, which is the real datum.
 */
class DesktopTimeKeeper(
    private val store: DesktopStore,
    private val scope: CoroutineScope,
    /** Overridable so tests do not depend on the real clock. */
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val loadRuns: () -> String? = { Prefs.activeTimeRuns() },
    private val saveRuns: (String) -> Unit = { Prefs.setActiveTimeRuns(it) },
) {

    private val _runs = MutableStateFlow<Map<Long, TimeRun>>(emptyMap())
    val runs: StateFlow<Map<Long, TimeRun>> = _runs.asStateFlow()

    /** Metric ids whose countdown finished, newest last — the UI announces these. */
    private val _finished = MutableStateFlow<List<Long>>(emptyList())
    val finished: StateFlow<List<Long>> = _finished.asStateFlow()

    private var waker: Job? = null

    /**
     * Restore runs and settle anything that came due while we were away.
     *
     * Called once at startup. A countdown that finished during the closed
     * hours is logged with ITS OWN due moment: the record says what happened,
     * not when the app noticed.
     */
    @Synchronized
    fun restore() {
        _runs.value = decodeTimeRuns(loadRuns())
        settleDue()
        rearm()
    }

    fun start(metricId: Long, targetMs: Long?) = mutate {
        it + (metricId to TimeRun.start(metricId, targetMs, nowMs()))
    }

    fun pause(metricId: Long) = mutate { runs ->
        runs[metricId]?.let { runs + (metricId to it.paused(nowMs())) } ?: runs
    }

    fun resume(metricId: Long) = mutate { runs ->
        runs[metricId]?.let { runs + (metricId to it.resumed(nowMs())) } ?: runs
    }

    /** Throw the run away — nothing is recorded. */
    fun discard(metricId: Long) = mutate { it - metricId }

    /**
     * Stop and record what it ran for.
     *
     * A stopwatch's whole purpose is the entry it produces, so stopping logs
     * it; discarding is the separate, deliberate way to end one for nothing.
     */
    fun stopAndLog(metricId: Long): JSONObject? {
        val run = synchronized(this) { _runs.value[metricId] } ?: return null
        val secs = run.elapsedMs(nowMs()) / 1000L
        mutate { it - metricId }
        return logDuration(metricId, secs, timestamp = null)
    }

    /** Settle every countdown already due. Returns what completed. */
    @Synchronized
    fun settleDue(): List<Long> {
        val due = _runs.value.dueCountdowns(nowMs())
        if (due.isEmpty()) return emptyList()
        _runs.value = _runs.value - due.map { it.metricId }.toSet()
        persist()
        due.forEach { run ->
            logDuration(run.metricId, (run.targetMs ?: 0L) / 1000L, timestamp = run.dueAt)
        }
        _finished.value = _finished.value + due.map { it.metricId }
        return due.map { it.metricId }
    }

    /** The UI has shown the completion; stop announcing it. */
    fun clearFinished(metricId: Long) {
        _finished.value = _finished.value - metricId
    }

    fun stop() {
        waker?.cancel()
        waker = null
    }

    // ── Internals ───────────────────────────────────────────────────────────

    private fun mutate(change: (Map<Long, TimeRun>) -> Map<Long, TimeRun>) {
        synchronized(this) {
            _runs.value = change(_runs.value)
            persist()
        }
        rearm()
    }

    private fun persist() = saveRuns(encodeTimeRuns(_runs.value.values))

    /**
     * Sleep until the next countdown is due, then settle it.
     *
     * One waker for all runs rather than one per timer: the next due moment is
     * the only one that matters, and re-arming after every change keeps it
     * correct without tracking a timer per metric.
     */
    private fun rearm() {
        waker?.cancel()
        val next = synchronized(this) {
            _runs.value.values.mapNotNull { it.dueAt }.minOrNull()
        } ?: return
        waker = scope.launch {
            val wait = (next - nowMs()).coerceAtLeast(0L)
            delay(wait)
            settleDue()
            rearm()
        }
    }

    private fun logDuration(metricId: Long, secs: Long, timestamp: Long?): JSONObject? {
        val metric = store.rows(T.METRICS)
            .firstOrNull { it.isLive && it.optLong("id") == metricId } ?: return null
        // DURATION metrics store whole seconds; a NUMERIC one asked to time
        // something stores the same number in its own numeric slot.
        val row = if (metric.optString("inputType") == "NUMERIC") {
            Ops.logEntry(store, metric, valueNumeric = secs.toDouble())
        } else {
            Ops.logEntry(store, metric, valueInt = secs)
        }
        // A countdown that finished while we were away is stamped with the
        // moment it FINISHED, not the moment it was noticed.
        timestamp?.let { store.editRow(T.ENTRIES, row.optString("uid")) { put("timestamp", it) } }
        return row
    }
}

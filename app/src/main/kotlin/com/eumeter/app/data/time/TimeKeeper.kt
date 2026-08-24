package com.eumeter.app.data.time

import android.content.Context
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.usecase.LogMetricEntryUseCase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The single source of truth for in-flight timers and stopwatches.
 *
 * Every run is WALL-CLOCK ANCHORED: elapsed time is computed from `startedAt`
 * and the accumulated pause time, never counted tick by tick. That makes runs
 * immune to UI recomposition, backgrounding, process death and clock drift —
 * the ticker that repaints the panel each second is purely cosmetic.
 *
 * Runs are persisted to DataStore on every mutation and restored at app start,
 * so a stopwatch keeps counting through an app kill or reboot. A countdown
 * that came due while the process was dead is completed ON RESTORE with the
 * timestamp it actually finished at — the data records what happened, not
 * when the app happened to notice.
 */
@Singleton
class TimeKeeper @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsDataStore,
    private val metricRepository: MetricRepository,
    private val logMetricEntry: LogMetricEntryUseCase,
    private val scheduler: TimeSignalScheduler,
) {
    data class TimeRun(
        val metricId: Long,
        val targetMs: Long?,          // non-null = countdown; null = stopwatch
        val startedAt: Long,          // wall clock, ms
        val pausedAccum: Long = 0L,   // total ms spent paused (closed intervals)
        val pauseStartedAt: Long? = null, // non-null = currently paused
    ) {
        val isRunning: Boolean get() = pauseStartedAt == null

        fun elapsedMs(now: Long = System.currentTimeMillis()): Long =
            ((pauseStartedAt ?: now) - startedAt - pausedAccum).coerceAtLeast(0L)

        /** Wall-clock moment a running countdown reaches zero; null otherwise. */
        val dueAt: Long? get() =
            if (targetMs != null && isRunning) startedAt + pausedAccum + targetMs else null
    }

    private val mutex = Mutex()
    private val _runs = MutableStateFlow<Map<Long, TimeRun>>(emptyMap())
    val runs: StateFlow<Map<Long, TimeRun>> = _runs.asStateFlow()

    /** Emits (metricId, loggedEntryId) whenever a countdown completes and auto-logs. */
    private val _countdownFinished = MutableSharedFlow<Pair<Long, Long>>(extraBufferCapacity = 4)
    val countdownFinished: SharedFlow<Pair<Long, Long>> = _countdownFinished.asSharedFlow()

    /** Called once from EumeterApplication. Restores persisted runs and settles overdue countdowns. */
    suspend fun restore() {
        mutex.withLock {
            val json = settings.activeTimeRuns.first() ?: return@withLock
            val restored = runCatching {
                val arr = JSONArray(json)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    TimeRun(
                        metricId       = o.getLong("metricId"),
                        targetMs       = if (o.has("targetMs")) o.getLong("targetMs") else null,
                        startedAt      = o.getLong("startedAt"),
                        pausedAccum    = o.optLong("pausedAccum", 0L),
                        pauseStartedAt = if (o.has("pauseStartedAt")) o.getLong("pauseStartedAt") else null,
                    )
                }.associateBy { it.metricId }
            }.getOrElse { emptyMap() }
            _runs.value = restored
        }
        completeDueCountdowns()
        // Re-arm signals for countdowns still in flight (alarms don't survive reboot).
        mutex.withLock {
            _runs.value.values.forEach { run -> run.dueAt?.let { scheduler.scheduleCountdown(run.metricId, it) } }
        }
    }

    suspend fun start(metricId: Long, targetMs: Long?) = mutex.withLock {
        val now = System.currentTimeMillis()
        val run = TimeRun(metricId = metricId, targetMs = targetMs, startedAt = now)
        _runs.value = _runs.value + (metricId to run)
        run.dueAt?.let { scheduler.scheduleCountdown(metricId, it) }
        persist()
    }

    suspend fun pause(metricId: Long) = mutex.withLock {
        val run = _runs.value[metricId] ?: return@withLock
        if (!run.isRunning) return@withLock
        scheduler.cancelCountdown(metricId)
        _runs.value = _runs.value + (metricId to run.copy(pauseStartedAt = System.currentTimeMillis()))
        persist()
    }

    suspend fun resume(metricId: Long) = mutex.withLock {
        val run = _runs.value[metricId] ?: return@withLock
        val pausedAt = run.pauseStartedAt ?: return@withLock
        val now = System.currentTimeMillis()
        val resumed = run.copy(pausedAccum = run.pausedAccum + (now - pausedAt), pauseStartedAt = null)
        _runs.value = _runs.value + (metricId to resumed)
        resumed.dueAt?.let { scheduler.scheduleCountdown(metricId, it) }
        persist()
    }

    /** Discard without logging. */
    suspend fun discard(metricId: Long) = mutex.withLock {
        scheduler.cancelCountdown(metricId)
        _runs.value = _runs.value - metricId
        persist()
    }

    /** Stop a run and log its elapsed time as an entry. Returns the entry id, or null if no run. */
    suspend fun stopAndLog(metricId: Long): Long? {
        val elapsedSecs = mutex.withLock {
            val run = _runs.value[metricId] ?: return null
            scheduler.cancelCountdown(metricId)
            _runs.value = _runs.value - metricId
            persist()
            run.elapsedMs() / 1000L
        }
        return logDuration(metricId, elapsedSecs, timestamp = null)
    }

    /**
     * Settle every countdown whose due moment has passed — called by the exact
     * alarm receiver, the UI ticker (belt and braces) and restore(). Logs with
     * the timestamp the countdown ACTUALLY finished at. Returns what completed.
     */
    suspend fun completeDueCountdowns(): List<Pair<Long, Long>> {
        val due = mutex.withLock {
            val now = System.currentTimeMillis()
            val finished = _runs.value.values.filter { r -> r.dueAt?.let { it <= now } == true }
            if (finished.isEmpty()) return emptyList()
            _runs.value = _runs.value - finished.map { it.metricId }.toSet()
            persist()
            finished
        }
        return due.map { run ->
            val secs = (run.targetMs ?: 0L) / 1000L
            val entryId = logDuration(run.metricId, secs, timestamp = run.dueAt)
            val name = metricRepository.getMetricById(run.metricId)?.name ?: "Timer"
            postCountdownDoneNotification(context, run.metricId, name, secs)
            _countdownFinished.tryEmit(run.metricId to entryId)
            run.metricId to entryId
        }
    }

    private suspend fun logDuration(metricId: Long, secs: Long, timestamp: Long?): Long {
        val metric = metricRepository.getMetricById(metricId)
        return if (metric?.inputType == Metric.InputType.NUMERIC)
            logMetricEntry(metricId = metricId, valueNumeric = secs.toDouble(), timestamp = timestamp)
        else
            logMetricEntry(metricId = metricId, valueInt = secs, timestamp = timestamp)
    }

    /** Caller must hold [mutex]. */
    private suspend fun persist() {
        val arr = JSONArray()
        _runs.value.values.forEach { r ->
            arr.put(JSONObject().apply {
                put("metricId", r.metricId)
                r.targetMs?.let { put("targetMs", it) }
                put("startedAt", r.startedAt)
                put("pausedAccum", r.pausedAccum)
                r.pauseStartedAt?.let { put("pauseStartedAt", it) }
            })
        }
        settings.setActiveTimeRuns(arr.toString())
    }
}

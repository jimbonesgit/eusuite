package com.eumeter.app.data.time

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.eumeter.app.MainActivity
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.usecase.LogMetricEntryUseCase
import com.eumeter.ui.time.TimerRun
import com.eumeter.ui.time.decodeTimerRuns
import com.eumeter.ui.time.encodeTimerRuns
import com.eumeter.ui.time.formatTimerClock
import com.eumeter.ui.time.timerLink
import com.eumeter.ui.time.timerLinkUnit
import com.eumeter.ui.time.timerLinkValue
import com.eumeter.ui.time.timerRunRecord
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * TIMERS on the phone (rebuilt 2026-11-14): the runs of every TIMER metric
 * — countdowns and stopwatches — and what happens when one ends.
 *
 * What a run IS lives in :ui-core ([TimerRun]); it is wall-clock anchored
 * and persisted on every change, so it is right after the process dies or
 * the phone restarts. What is the phone's own:
 *
 *  - A COUNTDOWN REACHING ZERO RINGS LIKE AN ALARM, through the alarm's
 *    own path ([AlarmEngine.ringTimer]): the exact alarm-clock signal, the
 *    foreground ring service on the alarm stream, the screen over the lock,
 *    the guard that restarts a ring that is not sounding, the alarm log.
 *    The countdown this replaces only ever posted an ordinary notification
 *    and played its sound from the home screen — silent whenever eumeter
 *    was off screen or the phone locked (James, 2026-11-14).
 *  - A RUN IN FLIGHT IS IN SIGHT: a quiet ongoing notification with what is
 *    left and Pause / Stop, so it does not depend on the home being open.
 *  - ONE ROW PER RUN in the timer's own metric, and — when the run is
 *    linked, permanently or for this run — the same seconds logged into
 *    that duration metric.
 */
@Singleton
class TimerEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsDataStore,
    private val metricRepository: MetricRepository,
    private val logMetricEntry: LogMetricEntryUseCase,
    private val scheduler: TimeSignalScheduler,
    private val alarmEngine: dagger.Lazy<AlarmEngine>,
) {
    private val mutex = Mutex()
    private val _runs = MutableStateFlow<Map<Long, TimerRun>>(emptyMap())
    val runs: StateFlow<Map<Long, TimerRun>> = _runs.asStateFlow()

    @Volatile private var loaded = false

    /** Every operation waits for the stored runs: a Stop pressed on the
     *  notification can be the first thing a fresh process is asked. */
    private suspend fun ensureLoaded() {
        if (loaded) return
        mutex.withLock { if (!loaded) loadLocked() }
    }

    private suspend fun loadLocked() {
        // [loaded] goes true only AFTER the runs are in (the alarm engine's rule, and for its reason): it is read
        // without the lock, and set first it let a Stop that woke a dead process see "no run finished" while the
        // stored runs were still being read. The ringing countdown was then recorded as stopped now, and its
        // ring was never told to end.
        _runs.value = decodeTimerRuns(settings.timerRuns.first())
        loaded = true
    }

    /** Called from EumeterApplication and after boot: read the runs back,
     *  re-arm what is still to come, ring what came due while away. */
    suspend fun restore() {
        mutex.withLock { loadLocked() }
        val now = System.currentTimeMillis()
        _runs.value.values.toList().forEach { run ->
            // ITS TIMER IS GONE (archived or deleted while it ran): the run
            // goes with it, unrecorded — the alarm's rule, which drops the
            // signal of an alarm that is no longer there.
            val metric = metricRepository.getMetricById(run.metricId)
            if (metric == null || metric.isArchived || metric.inputType != Metric.InputType.TIMER) {
                mutex.withLock { take(run.metricId) }
                if (run.isFinished) runCatching { alarmEngine.get().endTimerRing(run.metricId) }
                return@forEach
            }
            val due = run.dueAt
            when {
                // LONG PAST (the phone was off): the moment to ring has
                // gone. The run is recorded as finished when it was due,
                // and nothing sounds hours late.
                due != null && now - due > LATE_RING_MS -> {
                    val gone = mutex.withLock { take(run.metricId) }
                    if (gone != null) runCatching { record(gone.copy(finishedAt = due), endedAt = due, offAt = null) }
                    return@forEach
                }
                // The SAME SIGNAL, set for a moment already gone, which
                // AlarmManager delivers at once — a ring that arrives as an
                // alarm may start the ring service; one started from here
                // (a boot, a cold process) may be refused it.
                due != null -> scheduler.scheduleTimerDue(run.metricId, due)
                else -> Unit
            }
            if (!run.isFinished) runCatching { showRunning(run, now) }
        }
    }

    suspend fun start(metricId: Long, targetMs: Long?, link: String?) {
        ensureLoaded()
        val run = mutex.withLock {
            // One run per timer: starting over a run in flight replaces it
            // only when that one has finished ringing; otherwise it stands.
            _runs.value[metricId]?.let { return }
            val r = TimerRun.start(metricId, targetMs, System.currentTimeMillis(), link)
            _runs.value = _runs.value + (metricId to r)
            persist()
            r.dueAt?.let { scheduler.scheduleTimerDue(metricId, it) }
            r
        }
        showRunning(run, System.currentTimeMillis())
    }

    suspend fun pause(metricId: Long) = change(metricId) { run, now ->
        if (!run.isRunning) null else run.paused(now)
    }

    suspend fun resume(metricId: Long) = change(metricId) { run, now ->
        if (run.pauseStartedAt == null) null else run.resumed(now)
    }

    suspend fun extend(metricId: Long, byMs: Long) = change(metricId) { run, _ -> run.extended(byMs) }

    suspend fun setRunLink(metricId: Long, link: String?) = change(metricId) { run, _ -> run.copy(link = link) }

    /** One change to a run in flight: stored, its signal moved to match,
     *  its notification redrawn. [edit] returns null for "nothing to do". */
    private suspend fun change(metricId: Long, edit: (TimerRun, Long) -> TimerRun?) {
        ensureLoaded()
        val now = System.currentTimeMillis()
        val after = mutex.withLock {
            val run = _runs.value[metricId] ?: return
            if (run.isFinished) return
            val next = edit(run, now) ?: return
            _runs.value = _runs.value + (metricId to next)
            persist()
            val due = next.dueAt
            if (due != null) scheduler.scheduleTimerDue(metricId, due) else scheduler.cancelTimerDue(metricId)
            next
        }
        showRunning(after, now)
    }

    /** End the run and record nothing. */
    suspend fun discard(metricId: Long) {
        ensureLoaded()
        val run = mutex.withLock { take(metricId) } ?: return
        if (run.isFinished) alarmEngine.get().endTimerRing(metricId)
    }

    /**
     * END THE RUN AND RECORD IT. For a countdown that has finished and is
     * ringing this is OFF: the ring is silenced first, by the alarm engine,
     * which then hands the run back through [onRingEnded].
     */
    suspend fun stop(metricId: Long) {
        ensureLoaded()
        if (_runs.value[metricId]?.isFinished == true) {
            alarmEngine.get().respond(metricId)
            // The ring normally hands the run back (onRingEnded). A finished
            // run with no ring on record still ends here, recorded.
            val left = mutex.withLock { take(metricId) } ?: return
            record(left, endedAt = left.finishedAt ?: System.currentTimeMillis(), offAt = null)
            return
        }
        val run = mutex.withLock { take(metricId) } ?: return
        record(run, endedAt = System.currentTimeMillis(), offAt = null)
    }

    /** Removes the run, its signal and its notification. Caller holds [mutex]. */
    private suspend fun take(metricId: Long): TimerRun? {
        val run = _runs.value[metricId] ?: return null
        _runs.value = _runs.value - metricId
        persist()
        scheduler.cancelTimerDue(metricId)
        cancelRunning(metricId)
        return run
    }

    /** Receiver entry point: the signal for [metricId]'s countdown arrived. */
    suspend fun onDue(metricId: Long) {
        ensureLoaded()
        val now = System.currentTimeMillis()
        val run = mutex.withLock {
            val r = _runs.value[metricId]
            if (r == null) { AlarmLog.append(context, "timer: signal for $metricId, no run — dropped"); return }
            if (r.isFinished) return
            val due = r.dueAt
            if (due == null) { AlarmLog.append(context, "timer: signal for $metricId while paused — dropped"); return }
            if (due > now + 1_500L) {
                // Early (the run was extended after this signal was set):
                // the right one is already scheduled.
                scheduler.scheduleTimerDue(metricId, due)
                return
            }
            // It finished WHEN IT WAS DUE, whenever the signal got here.
            val done = r.copy(finishedAt = due)
            _runs.value = _runs.value + (metricId to done)
            persist()
            done
        }
        cancelRunning(metricId)
        val metric = metricRepository.getMetricById(metricId)
        if (metric == null || metric.isArchived) {
            // Its timer is gone: nothing to ring for, nothing to record into.
            mutex.withLock { take(metricId) }
            return
        }
        val length = formatTimerClock((run.targetMs ?: 0L) / 1000L)
        AlarmLog.append(context, "timer: '${metric.name}' $length finished — ringing")
        // "When a timer ends" (routines, R3). Never waits, never throws; the ring below does not depend on it.
        com.eumeter.app.data.routine.RoutineEvents.tell(
            com.eumeter.app.data.routine.RoutineEvents.Event.TimerEnded(metricId, run.finishedAt ?: now),
        )
        alarmEngine.get().ringTimer(metricId, metric.name.ifBlank { "Timer" }, metric.config, length)
    }

    /**
     * The alarm engine's hand-back: the ring for [metricId]'s finished
     * countdown ended — turned off at [offAt], or written off (null).
     */
    suspend fun onRingEnded(metricId: Long, offAt: Long?) {
        ensureLoaded()
        val run = mutex.withLock { take(metricId) } ?: return
        record(run, endedAt = run.finishedAt ?: System.currentTimeMillis(), offAt = offAt)
    }

    private suspend fun record(run: TimerRun, endedAt: Long, offAt: Long?) {
        val metric = metricRepository.getMetricById(run.metricId) ?: return
        // null = the timer's permanent link; "" = nowhere, this once.
        val linkKey = (run.link ?: timerLink(metric.config))?.takeIf { it.isNotBlank() }
        val target = linkKey?.let { linkTarget(it) }
        val rec = timerRunRecord(run, endedAt, offAt, linkName = target?.name)
        logMetricEntry(
            metricId  = run.metricId,
            valueInt  = rec.ranSecs,
            valueText = rec.ending,
            note      = rec.note,
            timestamp = rec.startedAt,
        )
        // The linked metric gets the run as its own ordinary entry, at the
        // moment the run ended — exactly what typing it in would have
        // written: a duration metric the seconds; a number metric (linked
        // from eutime's picker, 2026-11-22) a number of the unit chosen
        // there (ui-core timerLinkValue).
        if (target != null && rec.ranSecs > 0) {
            val (whole, number) = timerLinkValue(target.inputType.name, rec.ranSecs, timerLinkUnit(metric.config))
            if (whole != null || number != null)
                logMetricEntry(metricId = target.id, valueInt = whole, valueNumeric = number, timestamp = rec.endedAt)
        }
    }

    /** The live duration or number metric whose key (its record uid) is [key]. */
    private suspend fun linkTarget(key: String): Metric? =
        metricRepository.observeActive().first()
            .filter { it.inputType == Metric.InputType.DURATION || it.inputType == Metric.InputType.NUMERIC || it.inputType == Metric.InputType.INTEGER }
            .firstOrNull { metricRepository.getMetricUid(it.id) == key }

    /** A countdown that came due while the phone was off still rings when
     *  it is this late or less; later than that it is only recorded. */
    private val LATE_RING_MS = 10 * 60_000L

    /** Caller must hold [mutex]. */
    private suspend fun persist() {
        settings.setTimerRuns(encodeTimerRuns(_runs.value.values))
    }

    // ── The run's own notification ──────────────────────────────────────────

    private suspend fun showRunning(run: TimerRun, now: Long) {
        if (run.isFinished) return
        val metric = metricRepository.getMetricById(run.metricId)
        val name = metric?.name?.ifBlank { null } ?: "Timer"
        ensureTimeChannel(context)
        val id = notificationId(run.metricId, false)
        val open = PendingIntent.getActivity(
            context, id, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun action(act: String, code: Int): PendingIntent = PendingIntent.getBroadcast(
            context, id xor code,
            Intent(context, TimeSignalReceiver::class.java).setAction(act)
                .putExtra(TimeSignalReceiver.EXTRA_METRIC_ID, run.metricId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(context, TIMER_RUNNING_CHANNEL_ID)
            .setSmallIcon(com.eumeter.app.R.drawable.ic_stat_eumeter).setColor(0xFFF6B73C.toInt())
            .setContentTitle(name)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        val due = run.dueAt
        when {
            // The system draws the moving clock itself: nothing here has to
            // stay alive for the number to be right.
            run.isRunning && due != null ->
                b.setUsesChronometer(true).setChronometerCountDown(true).setWhen(due).setShowWhen(true)
                    .setContentText("of ${formatTimerClock((run.targetMs ?: 0L) / 1000L)}")
            run.isRunning ->
                b.setUsesChronometer(true).setWhen(now - run.elapsedMs(now)).setShowWhen(true)
                    .setContentText("Stopwatch")
            else -> b.setShowWhen(false).setContentText(
                if (run.isCountdown) "Paused · ${formatTimerClock((run.remainingMs(now) ?: 0L) / 1000L)} left"
                else "Paused · ${formatTimerClock(run.elapsedMs(now) / 1000L)}",
            )
        }
        if (run.isRunning) b.addAction(0, "Pause", action(TimeSignalReceiver.ACTION_TIMER_PAUSE, 0x1000000))
        else b.addAction(0, "Resume", action(TimeSignalReceiver.ACTION_TIMER_RESUME, 0x2000000))
        // the same act under the word that says what it does: a linked run's Stop IS its record (see [record])
        val linked = !(run.link ?: timerLink(metric?.config)).isNullOrBlank()
        b.addAction(0, if (linked) "Record" else if (run.isCountdown) "Stop" else "Stop and record", action(TimeSignalReceiver.ACTION_TIMER_STOP, 0x3000000))
        // DISCARD (James, 2026-11-22: "a discard button for timers and stopwatches running is useful yes"):
        // the tile's own "discard" — [discard], the run let go and nothing recorded — without opening eumeter.
        b.addAction(0, "Discard", action(TimeSignalReceiver.ACTION_TIMER_DISCARD, 0x4000000))
        runCatching { NotificationManagerCompat.from(context).notify(id, b.build()) }
    }

    private fun cancelRunning(metricId: Long) {
        runCatching { NotificationManagerCompat.from(context).cancel(notificationId(metricId, false)) }
    }
}

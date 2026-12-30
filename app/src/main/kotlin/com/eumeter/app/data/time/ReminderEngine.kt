package com.eumeter.app.data.time

import android.content.Context
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.app.domain.usecase.LogMetricEntryUseCase
import com.eumeter.app.domain.usecase.ResolvedSession
import com.eumeter.ui.time.configWithReminderSchedulesDisarmed
import com.eumeter.ui.time.AlarmSpec
import com.eumeter.ui.time.nextReminderAt
import com.eumeter.ui.time.parseReminders
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reminders: the alarm that doesn't ring. Fires as an ordinary notification
 * on the Reminders channel (DEFAULT importance — the device's own sound and
 * DND rules decide everything), and records both sides: the firing, and the
 * response if one comes.
 *
 * CONVERGENT IDENTITY: a firing's entry uid is derived from the metric uid,
 * the SCHEDULED instant, and the item's text (SyncStamp.reminderFireUid).
 * The phone and the desktop both compute the same schedule from the same
 * synced spec, so when both notify for the same moment they write the SAME
 * row — the merge collapses them, exactly as period resets converge. (This
 * assumes both devices share a timezone: the schedule vocabulary is
 * local-time, so devices in different zones would derive different
 * instants — same as reset boundaries.)
 *
 * ALL config writes and firing decisions run under one [mutex]: a panel
 * arm-toggle racing an auto-disarm is a read-modify-write on the same row,
 * and last-writer-wins there quietly re-armed a fired one-off.
 */
@Singleton
class ReminderEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val metricRepository: MetricRepository,
    private val logMetricEntry: LogMetricEntryUseCase,
    private val scheduler: TimeSignalScheduler,
    private val panelRepository: com.eumeter.app.domain.repository.PanelRepository,
) {
    private val mutex = Mutex()

    /** How far back a ring nobody answered is looked for when a reminder is ticked. */
    private val RINGS_BACK_MS = 400L * 24 * 3_600_000L

    // The instant each metric's signal was scheduled FOR — so a fire can ask
    // "which items were due at the scheduled moment" instead of guessing
    // from a possibly-late delivery time. Plain prefs: tiny, device-local,
    // rebuilt by any rescheduleAll.
    private val sched = context.getSharedPreferences("reminder_sched", Context.MODE_PRIVATE)

    /** (Re)arms the next firing for every live reminder metric — and STANDS
     *  DOWN metrics that left the active set (archived, deleted, type
     *  changed): their AlarmManager signal and prefs key must not outlive
     *  them. Runs from the same observers that re-arm alarms. */
    suspend fun rescheduleAll() = mutex.withLock { rescheduleAllLocked() }

    /** [write] with nothing else changing a reminder meanwhile (an app's whole set taken, family/FamilySets). It must not call back into this engine. */
    suspend fun <T> alone(write: suspend () -> T): T = mutex.withLock { write() }

    /** (Re)arms one metric's next firing from [config] — the per-metric
     *  half of [rescheduleAllLocked], for edits that touch one row. */
    private suspend fun rescheduleOneLocked(metricId: Long, config: String?) {
        val now = System.currentTimeMillis()
        // MISSED, NOT DROPPED: an armed dated one-off whose moment passed
        // while no signal could fire it (phone off through it, or the
        // reminder arrived by sync after its moment) had no next — so no
        // signal, and no notification ever (Jim, 2026-11-30: "a reminder
        // passed, i didnt get the reminder"). One that never fired here is
        // fired now, late; one that did (its row exists) is left overdue.
        if (hasUnfiredMissed(metricId, config, now)) {
            scheduler.scheduleReminder(metricId, now + 2_000L)
            sched.edit().putLong("at-$metricId", now + 2_000L).apply()
            return
        }
        // ITS SIGNAL IS ON ITS WAY, OR WAS LOST (ui-core reminderSignalAwaited): arming the next time now would
        // replace it, and that firing would never be told. The same signal again, to land at once; the armed time
        // stays, so the firing is told for its own moment.
        val awaited = sched.getLong("at-$metricId", 0L)
        if (com.eumeter.ui.time.reminderSignalAwaited(awaited, now, now - android.os.SystemClock.elapsedRealtime())) {
            scheduler.scheduleReminder(metricId, now + 1_000L)
            return
        }
        val next = nextReminderAt(parseReminders(config), now)
        if (next != null) {
            scheduler.scheduleReminder(metricId, next.first)
            sched.edit().putLong("at-$metricId", next.first).apply()
        } else {
            scheduler.cancelReminder(metricId)
            sched.edit().remove("at-$metricId").apply()
        }
    }

    /** An armed dated one-off of [metricId] passed within the catch-up
     *  window with no firing row (live or deleted) for its moment. */
    private suspend fun hasUnfiredMissed(metricId: Long, config: String?, now: Long): Boolean {
        val items = parseReminders(config)
        val missed = com.eumeter.ui.time.missedReminderFirings(items, now)
        if (missed.isEmpty()) return false
        val metricUid = metricRepository.getMetricUid(metricId) ?: return false
        return missed.any { (i, _, at) ->
            metricRepository.getEntryByUidIncludingDeleted(SyncStamp.reminderFireUid(metricUid, at, items[i].text)) == null
        }
    }

    private suspend fun rescheduleAllLocked() {
        val metrics = metricRepository.observeActive().first()
        val reminderIds = mutableSetOf<Long>()
        metrics.filter { it.inputType == Metric.InputType.REMINDER }.forEach { metric ->
            reminderIds += metric.id
            rescheduleOneLocked(metric.id, metric.config)
        }
        sched.all.keys.filter { it.startsWith("at-") }.forEach { key ->
            val id = key.removePrefix("at-").toLongOrNull() ?: return@forEach
            if (id !in reminderIds) {
                scheduler.cancelReminder(id)
                sched.edit().remove(key).apply()
            }
        }
    }

    /** Receiver entry point: the scheduled signal arrived for [metricId]. */
    suspend fun onFired(metricId: Long) {
        fired(metricId)
        // an event's reminder rang: eucalendar is asked for the times that follow (family/FamilySets.follow)
        com.eumeter.app.family.FamilySets.followAfter(context, metricRepository.getMetricById(metricId)?.config)
    }

    private suspend fun fired(metricId: Long) = mutex.withLock {
        val metric = metricRepository.getMetricById(metricId) ?: return@withLock
        if (metric.isArchived || metric.inputType != Metric.InputType.REMINDER) {
            scheduler.cancelReminder(metricId)
            sched.edit().remove("at-$metricId").apply()
            return@withLock
        }
        val items = parseReminders(metric.config)
        val metricUid = metricRepository.getMetricUid(metricId) ?: return@withLock
        val now = System.currentTimeMillis()

        // The recorded scheduled instant is what makes the firing exact.
        // Without it (prefs cleared, write lost to a kill) fall back to a
        // LOOKBACK window ending now: "which items had an occurrence in the
        // last few minutes" — never `nextAt(now)`, which names a FUTURE
        // occurrence and would mint a future-dated row under a uid the
        // desktop will never agree with.
        val recorded = sched.getLong("at-$metricId", 0L)
        val scheduledAt = recorded.takeIf { it > 0 } ?: now
        val lookback = if (recorded > 0) 1_000L else 10 * 60_000L

        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
        // (item index, schedule index) pairs — a one-off among an item's
        // several times stands down alone; see configWithReminderScheduleDisarmed.
        val disarm = mutableSetOf<Pair<Int, Int>>()
        suspend fun fire(index: Int, item: com.eumeter.ui.time.ReminderItem, schedIndex: Int, sched: com.eumeter.ui.time.ReminderSchedule, occurrence: Long) {
            val fireUid = SyncStamp.reminderFireUid(metricUid, occurrence, item.text)
            // Derived identity makes duplicate deliveries (and the other
            // device's identical write arriving by sync) harmless: one row.
            val existing = metricRepository.getEntryByUid(fireUid)
            // Tombstones count: a firing the user deleted must not be
            // minted again under the same uid by a repeated delivery.
            val everExisted = existing ?: metricRepository.getEntryByUidIncludingDeleted(fireUid)
            if (everExisted == null) {
                logMetricEntry(
                    metricId  = metricId,
                    valueText = item.text,
                    note      = "🔔 ${fmt.format(java.util.Date(occurrence))}",
                    timestamp = occurrence,
                    uid       = fireUid,
                    // A nudge from the schedule is general recording, never
                    // part of whatever room session happens to be open.
                    resolvedSession = ResolvedSession(null),
                )
            }
            // Notify unless this firing was already ANSWERED (on either
            // device). An unanswered row that synced in first still nudges
            // here — both devices notifying is the chosen behaviour — but a
            // handled one must not come back from the dead.
            if (existing?.valueInt == null) {
                postReminderNotification(
                    context,
                    metricId   = metric.id,
                    metricName = metric.name,
                    itemText   = item.wordsAt(occurrence),
                    fireUid    = fireUid,
                    // a late one (missed, fired now) says its day too
                    timeLabel  = if (com.eumeter.ui.time.localIsoDate(occurrence) == com.eumeter.ui.time.localIsoDate(now))
                        fmt.format(java.util.Date(occurrence))
                    else java.text.SimpleDateFormat("EEE yyyy/MM/dd HH:mm", java.util.Locale.US).format(java.util.Date(occurrence)),
                    link       = item.link,
                )
            }
            // One-offs disarm themselves — the row stays on the panel with
            // its switch off, ready to tap back on (Jim: nothing silently
            // disappears).
            if (sched.spec is AlarmSpec.Once) disarm += index to schedIndex
        }
        items.forEachIndexed { index, item ->
            if (!item.armed) return@forEachIndexed
            item.schedules.forEachIndexed { schedIndex, sched ->
                if (!sched.armed) return@forEachIndexed
                val occurrence = sched.spec.nextAt(scheduledAt - lookback) ?: return@forEachIndexed
                if (occurrence > scheduledAt + 60_000L) return@forEachIndexed
                fire(index, item, schedIndex, sched, occurrence)
            }
        }
        // MISSED DATED ONE-OFFS, fired late at their own moment (same uid as
        // any other device's firing of it) — see rescheduleOneLocked.
        com.eumeter.ui.time.missedReminderFirings(items, now).forEach { (index, schedIndex, at) ->
            if ((index to schedIndex) in disarm) return@forEach
            val item = items[index]
            fire(index, item, schedIndex, item.schedules[schedIndex], at)
        }
        if (disarm.isNotEmpty()) {
            // Patch armed flags in the RAW config — never re-serialise the
            // specs (that rewrote "3 weeks" as "21 days" and dropped keys).
            configWithReminderSchedulesDisarmed(metric.config, disarm)?.let { next ->
                metricRepository.updateMetric(metric.copy(config = next))
                // ONCE IT HAS PASSED, THE PANEL GOES — when asked for: a
                // single reminder that just fired with nothing left to come
                // is archived and taken off home (the two always agree); its
                // firing stays in the record (Jim, 2026-10-01).
                if (com.eumeter.ui.time.reminderClearsWhenPassed(next) &&
                    com.eumeter.ui.time.reminderMode(next) == "single" &&
                    nextReminderAt(parseReminders(next), now) == null
                ) {
                    clearPassedReminderPanel(metricId)
                }
            }
        }
        // Re-arm THIS metric with a floor just past the window we handled:
        // an item fired early (two intervals sharing one signal) must not
        // be re-armed for the very occurrence it already fired — that
        // double-notified a minute apart. Other metrics' signals stand.
        val current = metricRepository.getMetricById(metricId)
        val next = nextReminderAt(
            parseReminders(current?.config),
            // a signal that landed late does not skip what came due while it was on its way (reminderRearmFloor)
            now = com.eumeter.ui.time.reminderRearmFloor(scheduledAt, now),
        )
        if (next != null) {
            scheduler.scheduleReminder(metricId, next.first)
            sched.edit().putLong("at-$metricId", next.first).apply()
        } else {
            scheduler.cancelReminder(metricId)
            sched.edit().remove("at-$metricId").apply()
        }
    }

    /** Archive the metric and take it off every panel — ManageViewModel's
     *  archive, done here because the firing is where "passed" is known. */
    private suspend fun clearPassedReminderPanel(metricId: Long) {
        metricRepository.setArchived(metricId, true)
        panelRepository.observePanelsWithMetrics().first().forEach { pwm ->
            if (pwm.metrics.any { it.id == metricId }) {
                val remaining = pwm.metrics.map { it.id }.filter { it != metricId }
                if (remaining.isEmpty() && !com.eumeter.ui.model.DrawerPanel.isDrawer(pwm.panel.displayConfig)) {
                    panelRepository.deletePanel(pwm.panel)
                } else {
                    panelRepository.updatePanelMetrics(pwm.panel.id, remaining)
                }
            }
        }
    }

    /** The panel's tap-to-arm, routed through the engine so it holds the
     *  same lock as auto-disarm — two writers hand-editing one config row
     *  without it was a lost-update race. */
    suspend fun toggleItem(metricId: Long, index: Int) = mutex.withLock {
        val metric = metricRepository.getMetricById(metricId) ?: return@withLock
        val next = com.eumeter.ui.time.configWithReminderArmed(metric.config, index)
            ?: return@withLock
        metricRepository.updateMetric(metric.copy(config = next))
        // The metric-change observer also reschedules, but debounced — do
        // it now so a just-armed one-off is live immediately.
        rescheduleAllLocked()
    }

    /** The manager's arm switch for one item — a patch, never a rewrite. */
    suspend fun setArmed(metricId: Long, index: Int, armed: Boolean) = mutex.withLock {
        val metric = metricRepository.getMetricById(metricId) ?: return@withLock
        val next = com.eumeter.ui.time.configWithReminderArmed(metric.config, index, armed)
            ?: return@withLock
        metricRepository.updateMetric(metric.copy(config = next))
        rescheduleOneLocked(metricId, next)
    }

    /**
     * The manager's check: the [index]-th item is DONE. It leaves the set
     * and the completion is written as a row of the metric — a firing
     * answered by hand (valueInt 0, the way an answered nudge carries its
     * latency), which is what the manager's history shows as "done". Done
     * and deleted look the same; done can be undone ([restoreDone]), and
     * the record keeps the row (Jim, 2026-10-01).
     */
    suspend fun markDone(metricId: Long, index: Int, entryUid: String) = mutex.withLock {
        val metric = metricRepository.getMetricById(metricId) ?: return@withLock
        val at = System.currentTimeMillis()
        // Out of the set, kept aside under the completion row's uid, so
        // Undo and the history's Restore can bring it back as it was.
        val words = parseReminders(metric.config).getOrNull(index)?.text
        val waiting = metricRepository.getRawEntriesInRange(metricId, at - RINGS_BACK_MS, at)
            .filter { it.valueInt == null && it.valueText == words && it.note?.startsWith("🔔") == true }.mapNotNull { r -> r.uid?.let { it to r.timestamp } }
        val tick = com.eumeter.ui.time.reminderTicked(metric.config, index, entryUid, at, waiting) ?: return@withLock
        val next = tick.config; val text = tick.text
        metricRepository.updateMetric(metric.copy(config = next))
        rescheduleOneLocked(metricId, next)
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
        // a ring of an event's reminder that waited: that one is answered, as from its notification
        if (tick.ring != null) {
            cancelReminderNotification(context, tick.ring!!)
            metricRepository.getEntryByUid(tick.ring!!)?.let {
                metricRepository.updateEntry(it.copy(valueInt = ((at - it.timestamp) / 1000L).coerceAtLeast(0L), note = com.eumeter.ui.reminder.reminderNoteSeen(it.note, fmt.format(java.util.Date(at)))))
            }
        } else logMetricEntry(
            metricId  = metricId,
            valueText = text,
            valueInt  = 0L,
            note      = "✓ done ${fmt.format(java.util.Date(at))}",
            uid       = entryUid,
            resolvedSession = ResolvedSession(null),
        )
        // "When a reminder is marked done" (routines, R3). Never waits, never throws.
        com.eumeter.app.data.routine.RoutineEvents.tell(
            com.eumeter.app.data.routine.RoutineEvents.Event.ReminderDone(metricId, tick.ring ?: entryUid, at),
        )
        // an event's reminder: eucalendar is asked for the times that follow
        com.eumeter.app.family.FamilySets.followSoon(context, next)
    }

    /** Undo of [markDone]: the reminder back in the set, the completion row gone. */
    suspend fun restoreDone(metricId: Long, entryUid: String) = mutex.withLock {
        val metric = metricRepository.getMetricById(metricId) ?: return@withLock
        val next = com.eumeter.ui.time.configWithReminderRestored(metric.config, entryUid) ?: return@withLock
        metricRepository.updateMetric(metric.copy(config = next))
        metricRepository.getEntryByUid(com.eumeter.ui.time.doneReminderRow(metric.config, entryUid))?.let { row ->
            // A FIRING answered from the notification is a real event in the
            // record — it rang. Restoring the reminder un-answers it; only
            // the manager's own completion row (✓) is removed.
            if (row.note?.startsWith("🔔") == true) {
                metricRepository.updateEntry(row.copy(valueInt = null, note = com.eumeter.ui.reminder.reminderNoteUnseen(row.note)))
            } else metricRepository.deleteEntry(row)
        }
        rescheduleOneLocked(metricId, next)
    }

    /**
     * The manager's edits: the whole set, re-serialised through the form's
     * own serialiser (the same path the metric editor's Save takes), under
     * the engine lock so an auto-disarm can't interleave, then rescheduled
     * at once so a new reminder is live before the screen is closed.
     *
     * [items] is the manager's working copy and [base] what that copy
     * started from. The copy can be older than the row — a sync landed, a
     * one-off fired and stood down — so it is CARRIED ONTO the row as it is
     * now (rebaseReminderItems), never written over it: writing it whole
     * deleted whatever the row had gained since the copy was taken.
     */
    suspend fun replaceItems(
        metricId: Long,
        base: List<com.eumeter.ui.util.ReminderEditItem>,
        items: List<com.eumeter.ui.util.ReminderEditItem>,
    ) = mutex.withLock {
        val metric = metricRepository.getMetricById(metricId) ?: return@withLock
        val merged = com.eumeter.ui.reminder.rebaseReminderItems(
            base, items, com.eumeter.ui.util.parseReminderEditItems(metric.config),
        )
        val next = com.eumeter.ui.time.configWithReminders(metric.config, merged)
        if (next == metric.config) return@withLock
        metricRepository.updateMetric(metric.copy(config = next))
        // Just this metric: the manager writes on every valid edit, and the
        // debounced metric observer sweeps everything shortly after anyway.
        rescheduleOneLocked(metricId, next)
    }

    /**
     * The response half: the person saw it (notification tap or its Done
     * action). Updates the firing's own row — response latency in seconds
     * as the value, like an alarm's — from whichever device they touched.
     */
    suspend fun respond(fireUid: String) {
        cancelReminderNotification(context, fireUid)
        val entry = metricRepository.getEntryByUid(fireUid) ?: return
        if (entry.valueInt != null) return  // already answered (here or elsewhere)
        val now = System.currentTimeMillis()
        val latencySecs = ((now - entry.timestamp) / 1000L).coerceAtLeast(0L)
        val seenAt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
            .format(java.util.Date(now))
        metricRepository.updateEntry(
            entry.copy(
                valueInt = latencySecs,
                // Into the stamp line only: the person's own note on this
                // firing (the history's editor) sits below it, untouched.
                note     = com.eumeter.ui.reminder.reminderNoteSeen(entry.note, seenAt),
            ),
        )
        // DONE MEANS DONE, from the notification too. A reminder with
        // nothing left to come (every time it has is a one-off) was marked
        // answered in the history but stayed in the active list, so the
        // manager showed it in both (Jim, 2026-10-22). It now leaves the
        // set exactly as the manager's check takes it out, kept aside under
        // this firing's uid so Restore brings it back. A repeating reminder
        // stays: Done answered this occurrence, not the habit.
        mutex.withLock {
            val metric = metricRepository.getMetricById(entry.metricId) ?: return@withLock
            // Which one-off reminder this Done takes out — the nearest by
            // day and time among those with these words — and only once
            // none of its times is still to come: Done on an early "also"
            // answers that nudge alone, and the main time still fires
            // (Jim, 2026-11-21). Shared: ui-core reminderIndexDoneTakesOut.
            val next = com.eumeter.ui.time.configAfterReminderAnswered(
                metric.config, entry.valueText, entry.timestamp, fireUid, now,
            ) ?: return@withLock
            metricRepository.updateMetric(metric.copy(config = next))
            rescheduleOneLocked(entry.metricId, next)
            // Done from the notification took it out of the set: marked done, as the manager's check (routines, R3).
            com.eumeter.app.data.routine.RoutineEvents.tell(
                com.eumeter.app.data.routine.RoutineEvents.Event.ReminderDone(entry.metricId, fireUid, now),
            )
            com.eumeter.app.family.FamilySets.followSoon(context, next)
        }
    }
}

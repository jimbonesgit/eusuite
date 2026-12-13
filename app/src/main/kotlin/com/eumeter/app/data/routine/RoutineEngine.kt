package com.eumeter.app.data.routine

import android.content.Context
import android.content.Intent
import com.eumeter.app.MainActivity
import com.eumeter.app.data.time.AlarmAnswers
import com.eumeter.app.data.time.TimeSignalScheduler
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.app.domain.usecase.LogMetricEntryUseCase
import com.eumeter.app.domain.usecase.ResolvedSession
import com.eumeter.app.ui.navigation.Screen
import com.eumeter.ui.routine.RecordMode
import com.eumeter.ui.routine.Routine
import com.eumeter.ui.routine.RoutineStep
import com.eumeter.ui.routine.RoutineTrigger
import com.eumeter.ui.routine.Routines
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * FIRES ROUTINES on this phone (docs/ROUTINES.md §5) — R1: time and alarm
 * triggers, Record and Ask steps, general record only.
 *
 * TIME: one exact signal (TimeSignalScheduler.scheduleRoutine) for the
 * earliest routine due; when it arrives, every routine with a slot since
 * the last look is fired, and the next signal set. Re-armed from the same
 * places the alarms and reminders are: app start, boot and app update
 * (BootReceiver), and whenever the routines change.
 *
 * ALARM: AlarmEngine.respond tells [AlarmAnswers] once the ring has stopped
 * and the answer is in the record; this engine's listener only launches its
 * work on its own scope, so nothing here can hold or break an alarm.
 *
 * CONVERGENCE: every entry a routine records has a uid DERIVED from the
 * routine, the step and the slot (SyncStamp.routineFireUid) — the phone and
 * another device firing the same slot write the same row, and the record
 * keeps one. A slot whose row exists, or ever existed (an Undo is a
 * tombstone), is never written again.
 *
 * FAMILY (R2): another family app fires one of its triggers through
 * eumeter's door (EumeterOffers → [onFamilyFire]); the door has already
 * named the caller (Android's calling package, signed alike). Matching
 * routines run here, on this engine's own scope, with the firing's slot
 * (FamilyTriggers.slotLabel) — so the same firing delivered twice, or seen
 * on two devices, records one row — and a ledger of firings already run
 * keeps a re-delivery from asking twice.
 *
 * EUMETER'S OWN EVENTS (R3): a timer's countdown ending, a reminder marked
 * done, an entry recorded reach this engine through [RoutineEvents], told
 * by the paths where they happen on this phone. Each is its own slot (the
 * timer and its end, the completion row, the entry). An entry a routine
 * itself records may start routines too, inside the same firing and under
 * its guard (Routines.startedByRecordIn): never the one that wrote it,
 * never round a ring, never deeper than "run another routine" goes.
 *
 * NOTHING DESTROYS (§5.4): a routine only adds entries and asks.
 */
@Singleton
class RoutineEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: RoutineStore,
    private val catalog: RoutineCatalog,
    private val metricRepository: MetricRepository,
    private val logMetricEntry: LogMetricEntryUseCase,
    private val scheduler: TimeSignalScheduler,
    private val roomDao: com.eumeter.app.data.local.dao.RoomDao,
    private val activeRoomStore: com.eumeter.app.ui.ActiveRoomStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val prefs = context.getSharedPreferences("routine_engine", Context.MODE_PRIVATE)
    @Volatile private var started = false

    init {
        AlarmAnswers.listener = { answer -> scope.launch { runCatching { onAlarmAnswered(answer) } } }
        RoutineEvents.listener = { event -> if (wanted(event)) scope.launch { runCatching { onEvent(event) } } }
    }

    /** From app start: arm the next signal, and re-arm whenever the routines change. */
    fun start() {
        if (started) return
        started = true
        // A ROUTINE'S HOME TILE (WidgetKind.ROUTINE) runs through here, and says when it last ran.
        val runs = java.io.File(context.filesDir, "routine-runs.json")
        com.eumeter.ui.routine.RoutineRuns.load(runCatching { runs.readText() }.getOrNull())
        com.eumeter.ui.routine.RoutineRuns.save = { json -> runCatching { com.eumeter.common.SafeFile.writeText(runs, json) } }
        com.eumeter.ui.routine.RoutineTiles.exists = { uid -> store.get(uid)?.isGeneral == true }
        com.eumeter.ui.routine.RoutineTiles.run = { uid -> store.get(uid)?.takeIf { it.isGeneral }?.let { runNow(it); true } ?: false }
        com.eumeter.ui.routine.RoutineTiles.note = { uid -> store.get(uid)?.let { r -> notRunNote(r) } }
        scope.launch {
            store.routines
                .map { list -> list.filter { it.enabled }.map { Routines.toJson(it) } }
                .distinctUntilChanged()
                .collectLatest { delay(300L); runCatching { rescheduleAll() } }
        }
        // HIDE THE CLOCK (§11.4): a step still running when eumeter was last closed holds on;
        // by-hand "Show the clock" (the gear) ends it, and that is kept too.
        com.eumeter.ui.time.ClockHide.update {
            it.copy(routineUntil = prefs.getLong(KEY_CLOCK_UNTIL, 0L), routineOutsideUntil = prefs.getLong(KEY_CLOCK_OUTSIDE_UNTIL, 0L))
        }
        com.eumeter.ui.time.ClockHide.listeners += { _ ->
            saveClock()
            // "and in other apps" may end before the step itself: look again at the nearer end
            watchClockEnd()
        }
        watchClockEnd()
        // A ROOM CALLS A ROUTINE (§11.3): the sessions this phone follows, looked at on every change.
        scope.launch {
            kotlinx.coroutines.flow.combine(
                roomDao.observeActiveSessions(), roomDao.observeRooms(), com.eumeter.app.family.OwnSessions.followed,
            ) { sessions, rooms, followed ->
                val byId = rooms.filter { it.deletedAt == null && !it.isArchived }.associateBy { it.id }
                val live = sessions.filter { it.endedAt == null && it.deletedAt == null && it.roomId in byId }
                    .filter { com.eumeter.app.family.OwnSessions.follows(it, followed = followed) }
                    .map { com.eumeter.ui.routine.RoomCalls.Live(it.uid, byId.getValue(it.roomId).uid, it.startedAt) }
                live to byId.values.associate { it.uid to it.config }
            }.distinctUntilChanged().collect { (live, configs) -> runCatching { onSessions(live, configs) } }
        }
        // A ROOM ENTERED OR LEFT (H7): where this phone is, as it changes. The room it was in when
        // eumeter started is where it already was: nobody walked anywhere, so nothing starts.
        scope.launch {
            var before = activeRoomStore.activeRoomId.value
            activeRoomStore.activeRoomId.collect { now ->
                val was = before
                before = now
                if (was != now) runCatching { onRoomChanged(was, now) }
            }
        }
    }

    /**
     * A ROOM ENTERED OR LEFT (H7): the room this phone is in changed
     * ([com.eumeter.app.ui.ActiveRoomStore], the state the home itself
     * follows; nothing new is watched). The routines a walk starts run
     * through [fire] like any other, as general routines: what they record
     * never goes into the room (§5.3). Each walk is its own slot.
     */
    private suspend fun onRoomChanged(beforeId: Long?, nowId: Long?) = mutex.withLock {
        if (!Routines.asksRooms(store.routines.value)) return@withLock
        val rooms = roomDao.getAllRoomsForBackup().filter { it.deletedAt == null }.associate { it.id to it.uid }
        val at = System.currentTimeMillis()
        val date = Instant.ofEpochMilli(at).atZone(zone()).toLocalDate()
        for (w in Routines.roomWalks(beforeId?.let { rooms[it] }, nowId?.let { rooms[it] })) {
            store.routines.value.filter { Routines.startedByRoom(it, w.roomUid, w.enter) }
                .forEach { r -> runCatching { fire(r, at, date, Routines.roomWalkSlotLabel(w.roomUid, at, w.enter), direct = MainActivity.inFront) } }
        }
    }

    private var clockJob: kotlinx.coroutines.Job? = null

    /** Looks again when the running "Hide the clock" ends. */
    private fun watchClockEnd() {
        clockJob?.cancel()
        val end = com.eumeter.ui.time.ClockHide.nextChange() ?: return
        clockJob = scope.launch {
            delay((end - System.currentTimeMillis()).coerceAtLeast(0L) + 200L)
            com.eumeter.ui.time.ClockHide.settle()
        }
    }

    private var sessionsLooked = false

    /**
     * The sessions this phone follows changed: run what their rooms call
     * (ui-core RoomCalls). The routine is a general one, on and still here;
     * it runs through [fire] like any other, under the session's own slot.
     */
    private suspend fun onSessions(live: List<com.eumeter.ui.routine.RoomCalls.Live>, configs: Map<String, String?>) = mutex.withLock {
        val now = System.currentTimeMillis()
        val before = com.eumeter.ui.routine.RoomCalls.decode(prefs.getString(KEY_SESSIONS, null))
        val calls = com.eumeter.ui.routine.RoomCalls.calls(
            before, firstLook = !sessionsLooked, now = live,
            rulesOf = { uid -> com.eumeter.common.HouseRules.of(configs[uid]) }, at = now, lateMs = LATE_LIMIT_MS,
        )
        sessionsLooked = true
        prefs.edit().putString(KEY_SESSIONS, com.eumeter.ui.routine.RoomCalls.encode(com.eumeter.ui.routine.RoomCalls.remember(live))).apply()
        for (c in calls) {
            val r = store.get(c.routineUid)?.takeIf { it.enabled && it.isGeneral } ?: continue
            val date = Instant.ofEpochMilli(c.at).atZone(zone()).toLocalDate()
            runCatching { fire(r, c.at, date, c.slot, direct = MainActivity.inFront) }
        }
    }

    /** HIDE THE CLOCK: until the step's end; a later end wins, and a new run hides again after a by-hand "show". */
    private fun hideClock(step: RoutineStep.HideClock, at: Long) {
        val end = Routines.hideClockEnd(step, at, zone()) ?: return
        if (end <= System.currentTimeMillis()) return
        // [step.outside]: euhome covers the system's clock in other apps too (ClockHide.outside)
        com.eumeter.ui.time.ClockHide.hideUntil(end, step.outside)
        saveClock()
        watchClockEnd()
    }

    private fun saveClock() {
        val st = com.eumeter.ui.time.ClockHide.state
        prefs.edit().putLong(KEY_CLOCK_UNTIL, st.routineUntil).putLong(KEY_CLOCK_OUTSIDE_UNTIL, st.routineOutsideUntil).apply()
    }

    private fun zone(): ZoneId = ZoneId.systemDefault()

    /** The routines a time starts (any of their triggers, §11.1). */
    private fun timeRoutines(): List<Routine> =
        store.routines.value.filter { r -> r.enabled && r.isGeneral && r.triggers.any { it is RoutineTrigger.Time } }

    /** Sets the one signal for the earliest routine due (or clears it). */
    suspend fun rescheduleAll() = mutex.withLock { rescheduleLocked() }

    private fun rescheduleLocked() {
        val now = System.currentTimeMillis()
        // The first look on this device: nothing before now is owed.
        if (prefs.getLong(KEY_HANDLED, 0L) <= 0L) prefs.edit().putLong(KEY_HANDLED, now).apply()
        // a slot already due and not yet fired keeps its signal (ui-core Routines.signalAt)
        val next = Routines.signalAt(timeRoutines(), prefs.getLong(KEY_HANDLED, now), now, LATE_LIMIT_MS, zone())
        if (next != null) scheduler.scheduleRoutine(next) else scheduler.cancelRoutine()
    }

    /** The routines' signal arrived: fire every slot since the last look. */
    suspend fun onTimeSignal() = mutex.withLock {
        val now = System.currentTimeMillis()
        val handled = prefs.getLong(KEY_HANDLED, 0L).takeIf { it > 0 } ?: (now - 60_000L)
        // A slot long past (the phone was off, the signal very late) is not
        // fired after the fact: a "how was your evening?" at breakfast helps
        // nobody. Its row is simply not there; the next slot fires as usual.
        val from = maxOf(minOf(handled, now), now - LATE_LIMIT_MS)
        val zone = zone()
        for (routine in timeRoutines()) {
            // An edit means "from now on": slots before it are not owed.
            Routines.timeSlots(routine, from, now, zone)
                .filter { it.at > routine.updatedAt }
                .forEach { slot -> runCatching { fire(routine, slot.at, slot.date, slot.label, direct = false) } }
        }
        prefs.edit().putLong(KEY_HANDLED, now).apply()
        rescheduleLocked()
    }

    /**
     * RUN NOW (James, 2026-11-21): [routine]'s steps at once, through [fire] —
     * the very path a scheduled slot takes — under a by-hand slot
     * (Routines.handSlotLabel), so each press records its own rows and no
     * scheduled slot is spent. The schedule and its "handled through" mark
     * are not touched. eumeter is in front, so an Ask opens straight away.
     * A routine kept in a room never runs here (§5.3), as a scheduled one.
     */
    fun runNow(routine: Routine) {
        if (!routine.isGeneral) return
        scope.launch {
            mutex.withLock {
                val now = System.currentTimeMillis()
                val date = Instant.ofEpochMilli(now).atZone(zone()).toLocalDate()
                runCatching { fire(routine, now, date, Routines.handSlotLabel(now), direct = true, byHand = true) }
            }
        }
    }

    // ── Family triggers (R2) ─────────────────────────────────────────────

    private val ledger = com.eumeter.common.FamilyTriggers.Ledger().apply { load(prefs.getString(KEY_LEDGER, null)) }

    /** What [app]'s triggers routines use here (answered to that app alone: EumeterOffers). */
    fun wantedBy(app: String): List<com.eumeter.common.FamilyTriggers.Want> = Routines.wantsOf(store.routines.value, app)

    /**
     * A firing from a family app, already vetted (FamilyTriggers.vet) by the
     * door. Returns how many routines it runs — at once; the running happens
     * on this engine's scope, never on the caller's binder thread.
     */
    fun onFamilyFire(f: com.eumeter.common.FamilyTriggers.Fire): Int {
        val matching = Routines.routinesFor(store.routines.value, f)
        if (matching.isEmpty()) return 0
        if (!ledger.first(com.eumeter.common.FamilyTriggers.ledgerKey(f), System.currentTimeMillis())) return 0
        prefs.edit().putString(KEY_LEDGER, ledger.toJson()).apply()
        scope.launch {
            mutex.withLock {
                val zone = zone()
                val date = Instant.ofEpochMilli(f.at).atZone(zone).toLocalDate()
                val slot = com.eumeter.common.FamilyTriggers.slotLabel(f)
                // read again under the lock: an edit or a delete since the door counted wins
                Routines.routinesFor(store.routines.value, f)
                    .forEach { r -> runCatching { fire(r, f.at, date, slot, direct = false) } }
            }
        }
        return matching.size
    }

    private suspend fun onAlarmAnswered(a: AlarmAnswers.Answer) {
        // Off the ring's heels: whatever the alarm screen still does, it does first.
        delay(400L)
        mutex.withLock {
            val alarmUid = catalog.uidOf(a.metricId) ?: return@withLock
            val metric = metricRepository.getMetricById(a.metricId) ?: return@withLock
            if (metric.inputType != Metric.InputType.ALARM) return@withLock
            val zone = zone()
            val date = Instant.ofEpochMilli(a.ringAt).atZone(zone).toLocalDate()
            val label = Routines.alarmSlotLabel(alarmUid, a.ringAt, zone)
            store.routines.value
                .filter { r -> Routines.startedByAlarm(r, alarmUid) }
                .forEach { r -> runCatching { fire(r, a.offAt, date, label, direct = true) } }
        }
    }

    /** Could [e] start anything? Judged from memory alone, on the teller's thread: most entries start nothing and cost nothing. */
    private fun wanted(e: RoutineEvents.Event): Boolean {
        // a routine's own row is followed inside its firing ([record]), where its callers are known
        if (e is RoutineEvents.Event.Recorded && (e.isBackfill || SyncStamp.isRoutineUid(e.uid))) return false
        return store.routines.value.any { r ->
            r.enabled && r.isGeneral && r.triggers.any { t ->
                when (e) {
                    is RoutineEvents.Event.TimerEnded -> t is RoutineTrigger.Timer
                    is RoutineEvents.Event.ReminderDone -> t is RoutineTrigger.Reminder
                    is RoutineEvents.Event.Recorded -> t is RoutineTrigger.Recorded || t is RoutineTrigger.AnyRecorded || t is RoutineTrigger.Crossed
                }
            }
        }
    }

    /**
     * A timer ended, a reminder was marked done, something was recorded
     * (R3): the routines it starts run through [fire], like any other
     * firing. Only what is in the general record starts one (§5.3), and
     * nothing long past (a signal that came very late, a row dated another
     * day): the half hour a late time slot gets.
     */
    private suspend fun onEvent(e: RoutineEvents.Event) = mutex.withLock {
        val now = System.currentTimeMillis()
        val zone = zone()
        when (e) {
            is RoutineEvents.Event.TimerEnded -> {
                if (now - e.endAt > LATE_LIMIT_MS) return@withLock
                val (metric, uid) = generalOf(e.metricId) ?: return@withLock
                if (metric.inputType != Metric.InputType.TIMER) return@withLock
                val date = Instant.ofEpochMilli(e.endAt).atZone(zone).toLocalDate()
                store.routines.value.filter { Routines.startedByTimer(it, uid) }
                    .forEach { r -> runCatching { fire(r, e.endAt, date, Routines.timerSlotLabel(uid, e.endAt), direct = MainActivity.inFront) } }
            }
            is RoutineEvents.Event.ReminderDone -> {
                val (metric, uid) = generalOf(e.metricId) ?: return@withLock
                if (metric.inputType != Metric.InputType.REMINDER) return@withLock
                val date = Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate()
                store.routines.value.filter { Routines.startedByReminder(it, uid) }
                    .forEach { r -> runCatching { fire(r, e.at, date, Routines.reminderSlotLabel(e.entryUid), direct = MainActivity.inFront) } }
            }
            is RoutineEvents.Event.Recorded -> {
                if (!Routines.recordFires(e.isBackfill, e.at, now, LATE_LIMIT_MS)) return@withLock
                val metricUid = catalog.uidOf(e.metricId) ?: return@withLock
                if (store.routines.value.none { Routines.wantsRecord(it, metricUid) }) return@withLock
                val (metric, _) = catalog.generalMetric(metricUid) ?: return@withLock
                if (!Routines.recordable(panelType(metric))) return@withLock
                val entryUid = e.uid ?: metricRepository.getEntryById(e.entryId)?.uid ?: return@withLock
                val date = Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate()
                val all = store.routines.value
                Routines.startedByRecordIn(all, metricUid, emptyList(), crossJudge(all, metric, metricUid, entryUid, e.at))
                    .forEach { r ->
                        runCatching {
                            fire(r, e.at, date, Routines.recordSlotLabel(entryUid), direct = MainActivity.inFront,
                                startedBy = metricUid, byAny = Routines.startedOnlyByAny(r, metricUid))
                        }
                    }
            }
        }
    }

    /**
     * DID THIS ENTRY CROSS A LEVEL (H7, Routines.crossed)? The metric's
     * facts without the entry and with it, read once and only when some
     * routine watches a level of this metric: today's rows (the person's
     * own day) and the newest row before them.
     */
    private suspend fun crossJudge(
        all: List<Routine>, metric: Metric, metricUid: String, entryUid: String, at: Long,
    ): (RoutineTrigger.Crossed) -> Boolean {
        if (!Routines.asksLevel(all, metricUid)) return { false }
        val facts = runCatching {
            val (start, end) = com.eumeter.ui.routine.Conditions.dayOf(at, zone(), com.eumeter.ui.time.DayStart.minuteOfDay)
            val today = metricRepository.getRawEntriesInRange(metric.id, start, end - 1)
            // the newest row before today, looked for a week back, then a season, then all of it
            var earlier: com.eumeter.app.domain.model.MetricEntry? = null
            for (days in longArrayOf(7L, 90L, 0L)) {
                earlier = metricRepository.getRawEntriesInRange(metric.id, if (days == 0L) 0L else start - days * 86_400_000L, start - 1).maxByOrNull { it.timestamp }
                if (earlier != null) break
            }
            fun fact(rows: List<com.eumeter.app.domain.model.MetricEntry>) = com.eumeter.ui.routine.MetricFact.of(
                rows.map { com.eumeter.ui.routine.MetricFact.Entry(it.timestamp, it.valueNumeric, it.valueInt, it.valueBool, it.isReset, it.isSummary) }, start, end,
                metric.config ?: "{}", metric.inputType.name, at,
            )
            // the entry itself first: among rows of one instant (a routine's rows carry its firing's) it is the newest
            val (own, rest) = today.partition { it.uid == entryUid }
            fact(rest + listOfNotNull(earlier)) to fact(own + rest + listOfNotNull(earlier))
        }.getOrNull() ?: return { false }
        return { t -> Routines.crossed(t, facts.first, facts.second) }
    }

    private suspend fun generalOf(metricId: Long): Pair<Metric, String>? = catalog.generalMetric(catalog.uidOf(metricId))

    private fun panelType(m: Metric): com.eumeter.ui.model.PanelInputType =
        runCatching { com.eumeter.ui.model.PanelInputType.valueOf(m.inputType.name) }.getOrDefault(com.eumeter.ui.model.PanelInputType.SPACER)

    /**
     * Runs [routine]'s steps in order for one firing. [direct] = eumeter is
     * in front (an alarm was just answered on its screen).
     *
     * ONLY IF (§11.2): judged once, here, at the firing's instant. Not TRUE
     * (false, or unknown) = nothing runs and NOTHING IS RECORDED, not even
     * that it was looked at. [byHand] (Run now, its tile) runs regardless:
     * the press is the person's own word. A routine another one runs
     * ([chain] = its callers) is judged like any other firing.
     * [startedBy]: the metric whose being recorded began this firing (R3),
     * so an Ask for that very metric is skipped (Routines.askSkipped);
     * [byAny]: it began only because anything recorded starts its routine,
     * so every Ask in it is skipped.
     */
    private suspend fun fire(
        routine: Routine, at: Long, date: LocalDate, slot: String, direct: Boolean,
        byHand: Boolean = false, chain: List<String> = emptyList(), startedBy: String? = null, byAny: Boolean = false,
    ) {
        if (!byHand && routine.onlyIf != null && !com.eumeter.ui.routine.Conditions.holds(routine.onlyIf, facts(routine, at))) return
        com.eumeter.ui.routine.RoutineRuns.mark(routine.uid, System.currentTimeMillis())
        val here = chain + routine.uid
        for (step in routine.steps) {
            when (step) {
                // RUN ANOTHER ROUTINE (§11.1): on, general, still here; never one already running in this firing, never too deep.
                is RoutineStep.Run -> runCatching {
                    if (Routines.mayRun(here, step.routineUid)) store.get(step.routineUid)?.takeIf { it.enabled && it.isGeneral }
                        ?.let { fire(it, at, date, slot, direct, byHand = false, chain = here, startedBy = startedBy, byAny = byAny) }
                }
                is RoutineStep.Record -> runCatching { record(routine, step, at, date, slot, direct, here) }
                is RoutineStep.Ask -> runCatching { if (!Routines.askSkipped(step, startedBy, byAny)) ask(routine, step, slot, direct) }
                is RoutineStep.BlockApps -> runCatching { block(routine, step, at, slot) }
                is RoutineStep.HideClock -> runCatching { hideClock(step, at) }
                is RoutineStep.Unknown -> Unit
            }
        }
    }

    /**
     * THE FACTS [r]'s "Only if" is judged from (ui-core ConditionFacts), read
     * from the general record and the clock at [at]: nothing leaves the
     * phone, nothing is asked of any other app.
     */
    private suspend fun facts(r: Routine, at: Long): com.eumeter.ui.routine.ConditionFacts {
        val zone = zone()
        // "today" is the person's own day (the record's day-change setting, 04:00 unless set): eu-common FamilyDay
        val dayChange = com.eumeter.ui.time.DayStart.minuteOfDay
        val (start, end) = com.eumeter.ui.routine.Conditions.dayOf(at, zone, dayChange)
        val metrics = HashMap<String, com.eumeter.ui.routine.MetricFact>()
        for (uid in com.eumeter.ui.routine.Conditions.metricUids(r.onlyIf)) {
            val (m, _) = catalog.generalMetric(uid) ?: continue
            val today = metricRepository.getRawEntriesInRange(m.id, start, end - 1)
            val latest = metricRepository.getLatestEntry(m.id)?.takeIf { l -> today.none { it.id == l.id } }
            metrics[uid] = com.eumeter.ui.routine.MetricFact.of(
                (today + listOfNotNull(latest)).map {
                    com.eumeter.ui.routine.MetricFact.Entry(it.timestamp, it.valueNumeric, it.valueInt, it.valueBool, it.isReset, it.isSummary)
                }, start, end,
                m.config ?: "{}", m.inputType.name, at,
            )
        }
        // the record's running sessions (paused counts), whichever device started them
        val running = if (!com.eumeter.ui.routine.Conditions.asksSessions(r.onlyIf)) emptySet() else runCatching {
            val rooms = roomDao.getAllRoomsForBackup().filter { it.deletedAt == null }.associate { it.id to it.uid }
            roomDao.observeActiveSessions().first().mapNotNull { rooms[it.roomId] }.toSet()
        }.getOrNull()
        return com.eumeter.ui.routine.ConditionFacts(
            at = at, zone = zone, selfUid = r.uid, runningRooms = running, metrics = metrics,
            lastRun = { com.eumeter.ui.routine.RoutineRuns.lastRun(it) },
            clockHidden = com.eumeter.ui.time.ClockHide.state.hidden(System.currentTimeMillis()),
            dayChangeMinute = dayChange,
            // "has run today" also from what a routine RECORDED today, on any device
            ranInRecord = com.eumeter.ui.routine.Conditions.ranUids(r.onlyIf).map { it ?: r.uid }
                .filter { uid -> (if (uid == r.uid) r else store.get(uid))?.let { ranInRecord(it, start, end) } == true }.toSet(),
        )
    }

    /** Does the record hold a row [r]'s firing wrote in [start, end), from any device? (Routines.firedInRecord) */
    private suspend fun ranInRecord(r: Routine, start: Long, end: Long): Boolean = runCatching {
        val rows = HashMap<String, List<Routines.FiredRow>>()
        for (uid in Routines.recordMetrics(r)) {
            val (m, _) = catalog.generalMetric(uid) ?: continue
            rows[uid] = metricRepository.getRawEntriesInRange(m.id, start, end - 1).mapNotNull { e ->
                e.uid?.let { Routines.FiredRow(it, e.note, e.timestamp) }
            }
        }
        Routines.firedInRecord(r, rows, start, end, zone())
    }.getOrDefault(false)

    /** Does [r]'s "Only if" hold right now? Null when it has none. For what is SAID about it; never stored. */
    suspend fun conditionHolds(r: Routine): Boolean? =
        r.onlyIf?.let { runCatching { com.eumeter.ui.routine.Conditions.holds(it, facts(r, System.currentTimeMillis())) }.getOrNull() }

    /** "Not run today: condition not met", or null (Routines.notRunNote). */
    suspend fun notRunNote(r: Routine): String? {
        if (r.onlyIf == null) return null
        val now = System.currentTimeMillis()
        val dayChange = com.eumeter.ui.time.DayStart.minuteOfDay
        val (start, end) = com.eumeter.ui.routine.Conditions.dayOf(now, zone(), dayChange)
        return Routines.notRunNote(
            r, com.eumeter.ui.routine.RoutineRuns.lastRun(r.uid), conditionHolds(r), now, zone(),
            dayChangeMinute = dayChange, ranInRecord = ranInRecord(r, start, end),
        )
    }

    /**
     * BLOCK APPS (docs/ROUTINES.md §8): the block goes to euhome, which
     * holds the access and keeps it — through eumeter closing, a reboot —
     * until it ends. eumeter asks and holds nothing. Its id is derived from
     * the firing, so the same firing twice is one block. Without euhome (or
     * its switch off) the step says so once in a notification, and the
     * routine's other steps run as ever.
     */
    private fun block(routine: Routine, step: RoutineStep.BlockApps, at: Long, slot: String) {
        val b = Routines.blockOf(routine, step, at, slot, zone()) ?: return
        if (b.endAt <= System.currentTimeMillis()) return
        val reply = com.eumeter.app.data.launcher.Euhome.startBlock(context, b)
        val title = routine.name.ifBlank { "Routine" }
        val id = (("block" + routine.uid + step.id).hashCode() and 0x0FFFFFFF) or 0x20000000
        // off, and on-but-not-answering (Android dropped the service), are two things with two remedies (Routines.blockNotKeptNote)
        val ready = reply?.getBoolean("ready", false) == true
        val why = Routines.blockNotKeptNote(
            reached = reply != null, ready = ready,
            switchedOn = !ready && reply != null && com.eumeter.app.data.launcher.Euhome.blockingOn(context),
        )
        if (why != null) postRoutineNote(context, id, "$title: apps not blocked", why)
    }

    private suspend fun record(
        routine: Routine, step: RoutineStep.Record, at: Long, date: LocalDate, slot: String,
        direct: Boolean = false, chain: List<String> = listOf(routine.uid),
    ) {
        val (metric, metricUid) = catalog.generalMetric(step.metricUid) ?: return
        val uid = SyncStamp.routineFireUid(routine.uid, step.id, slot)
        if (metricRepository.getEntryByUidIncludingDeleted(uid) != null) return
        val v = RoutineValues.valueFor(step, metric, routine, at, date, zone()) { metricRepository.getLatestEntry(metric.id) }
            ?: return
        logMetricEntry(
            metricId = metric.id,
            valueNumeric = v.numeric, valueInt = v.int, valueBool = v.bool, valueText = v.text,
            note = Routines.NOTE_MARK + routine.name.ifBlank { "Routine" },
            timestamp = at,
            uid = uid,
            // General recording, never part of whatever room session is open.
            resolvedSession = ResolvedSession(null),
        )
        store.addRecent(RoutineStore.Recent(routine.uid, uid, metric.name.ifBlank { "Metric" }, v.describe, System.currentTimeMillis()))
        // WHAT A ROUTINE RECORDS MAY START ROUTINES (R3), here, inside this
        // firing, where its callers are known: never one already running in
        // it (so never this one again), never too deep. The row was written
        // once (the check above), so this is reached once per firing.
        if (Routines.recordable(panelType(metric))) {
            val all = store.routines.value
            Routines.startedByRecordIn(all, metricUid, chain, crossJudge(all, metric, metricUid, uid, at)).forEach { r ->
                runCatching { fire(r, at, date, Routines.recordSlotLabel(uid), direct, chain = chain, startedBy = metricUid, byAny = Routines.startedOnlyByAny(r, metricUid)) }
            }
        }
    }

    private suspend fun ask(routine: Routine, step: RoutineStep.Ask, slot: String, direct: Boolean) {
        val (route, what) = askRoute(step, routine.uid) ?: return
        val title = routine.name.ifBlank { "Routine" }
        val id = (("ask" + routine.uid + step.id + slot).hashCode() and 0x0FFFFFFF) or 0x20000000
        postRoutineAsk(context, id, title, what, route)
        // In front (an alarm just answered on its screen, or eumeter open):
        // straight to the input. The notification stays as the way back if
        // the system holds the opening; the input clears it when it opens.
        if (direct || MainActivity.inFront) runCatching {
            context.startActivity(routineAskIntent(context, id, route).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }

    /** Where an Ask step opens, and what it asks about — null when its target is gone or in a room. */
    suspend fun askRoute(step: RoutineStep.Ask, routineUid: String): Pair<String, String>? {
        catalog.survey(step.surveyUid)?.let { return Screen.SurveyTake.route(it.id) to it.title }
        val (m, _) = catalog.generalMetric(step.metricUid) ?: return null
        val name = m.name.ifBlank { m.inputType.displayName }
        return when {
            m.inputType == Metric.InputType.SURVEY && m.surveyId != null -> Screen.SurveyTake.route(m.surveyId) to name
            m.inputType.isNoteLike -> Screen.NoteEditor.route(m.id) to name
            else -> Screen.RoutineAsk.route(m.id, routineUid) to name
        }
    }

    private companion object {
        const val KEY_HANDLED = "handled_through"
        const val KEY_LEDGER = "family_fired"
        const val KEY_CLOCK_UNTIL = "clock_hidden_until"
        const val KEY_CLOCK_OUTSIDE_UNTIL = "clock_outside_until"
        const val KEY_SESSIONS = "sessions_followed"
        const val LATE_LIMIT_MS = 30 * 60_000L
    }
}

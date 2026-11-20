package com.eumeter.app.family

import android.content.Context
import android.os.Bundle
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.time.AlarmEngine
import com.eumeter.app.data.time.ReminderEngine
import com.eumeter.app.data.time.TimerEngine
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.domain.usecase.ArchiveNoteUseCase
import com.eumeter.app.domain.usecase.MetricNameScopeUseCase
import com.eumeter.app.domain.usecase.NewLooseNoteUseCase
import com.eumeter.common.EuApps
import com.eumeter.common.FamilyClock
import com.eumeter.seam.EuTriggers
import com.eumeter.ui.time.TIMER_MODE_COUNTDOWN
import com.eumeter.ui.time.alarmAutoName
import com.eumeter.ui.time.alarmMessage
import com.eumeter.ui.time.alarmSnoozeMinutes
import com.eumeter.ui.time.alarmsOn
import com.eumeter.ui.time.configWithTimer
import com.eumeter.ui.time.nextAlarmAt
import com.eumeter.ui.time.parseAlarmSpecs
import com.eumeter.ui.time.parseReminders
import com.eumeter.ui.time.reminderAutoName
import com.eumeter.ui.time.reminderMode
import com.eumeter.ui.time.timerMode
import com.eumeter.ui.time.timerPresets
import com.eumeter.ui.time.timerSecs
import com.eumeter.ui.time.TIMER_MODE_STOPWATCH
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/** What the clock door needs (the offers class is made by name, outside Hilt). */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface ClockDoorEntryPoint {
    fun metricRepository(): MetricRepository
    fun metricDao(): MetricDao
    fun panelRepository(): PanelRepository
    fun alarmEngine(): AlarmEngine
    fun timerEngine(): TimerEngine
    fun reminderEngine(): ReminderEngine
    fun archiveNote(): ArchiveNoteUseCase
    fun names(): MetricNameScopeUseCase
    fun looseNotes(): NewLooseNoteUseCase
    fun settings(): SettingsDataStore
}

/**
 * EUCLOCK'S WAY IN (docs/EUCLOCK.md §1–§4; eu-common FamilyClock is the
 * shape). eumeter keeps the record and the one ringing engine; euclock reads
 * and changes eumeter's ALARM, TIMER and REMINDER metrics through here and
 * nothing else.
 *
 * WHAT THIS DOES NOT DO: it never schedules, rings, snoozes or silences
 * anything itself. A change is a write of the metric's config (patched by
 * [ClockConfig], every other key kept), after which the engines re-arm from
 * the saved row exactly as after a save in eumeter's own editor — they are
 * asked at once (rescheduleAll) as well as by the app's usual metric-change
 * observer. Timer acts call TimerEngine's own start/pause/stop, the same
 * calls the timer tile makes.
 *
 * Answered to euclock alone: the caller as Android names it, signed alike
 * (the FAMILY_SEAM permission already keeps every other signer out).
 */
class ClockDoor(private val ctx: Context) {

    private val d = EntryPointAccessors.fromApplication(ctx.applicationContext, ClockDoorEntryPoint::class.java)

    companion object {
        /** True when [caller] may use the clock ops. */
        fun allowed(ctx: Context, caller: String?): Boolean =
            caller != null && caller == EuApps.EUCLOCK.androidPackage && EuTriggers.signedAlike(ctx, caller)

        private val KINDS = setOf(Metric.InputType.ALARM, Metric.InputType.TIMER, Metric.InputType.REMINDER)
        private const val DAY_MS = 86_400_000L
    }

    fun answer(method: String, arg: String?): Bundle? = runBlocking(Dispatchers.IO) {
        val json: String? = when (method) {
            FamilyClock.OP_LIST -> list(arg)
            FamilyClock.OP_EDIT -> FamilyClock.Edit.parse(arg)?.let { edit(it) }
            FamilyClock.OP_ARM -> FamilyClock.Arm.parse(arg)?.let { arm(it) }
            FamilyClock.OP_DELETE -> runCatching { JSONObject(arg ?: "{}").optString("uid") }.getOrNull()?.takeIf { it.isNotBlank() }?.let { delete(it) }
            FamilyClock.OP_TIMER -> FamilyClock.TimerAct.parse(arg)?.let { timer(it) }
            FamilyClock.OP_ANSWERS -> answers(arg)
            else -> null
        }
        json?.let { Bundle().apply { putString(FamilyClock.KEY_JSON, it) } }
    }

    // ── reading ───────────────────────────────────────────────────────────

    private suspend fun live(): List<Pair<Metric, String>> {
        val repo = d.metricRepository()
        return repo.observeActive().first()
            .filter { it.inputType in KINDS && !it.isArchived }
            .mapNotNull { m -> repo.getMetricUid(m.id)?.let { m to it } }
    }

    private suspend fun byUid(uid: String): Metric? {
        val e = d.metricDao().getByUidLive(uid) ?: return null
        return d.metricRepository().getMetricById(e.id)?.takeIf { it.inputType in KINDS && !it.isArchived }
    }

    private suspend fun list(arg: String?): String {
        val now = System.currentTimeMillis()
        val (from, to) = FamilyClock.parseWindow(arg) ?: (now to now + DAY_MS)
        val rings = d.alarmEngine().pendingFires.value
        val runs = d.timerEngine().runs.value
        val items = live().map { (m, uid) -> itemOf(m, uid, now, from, to, rings, runs) }
        return FamilyClock.Listing(now, items).toJson()
    }

    private fun itemOf(
        m: Metric, uid: String, now: Long, from: Long, to: Long,
        rings: Map<Long, AlarmEngine.PendingFire>, runs: Map<Long, com.eumeter.ui.time.TimerRun>,
    ): FamilyClock.Item {
        val cfg = runCatching { JSONObject(m.config ?: "{}") }.getOrElse { JSONObject() }
        val ringing = rings[m.id]?.let { it.snoozedUntil == null } == true
        return when (m.inputType) {
            Metric.InputType.ALARM -> {
                val (times, other) = ClockConfig.alarmTimes(m.config)
                val armed = alarmsOn(m.config)
                FamilyClock.Item(
                    uid = uid, kind = FamilyClock.Kind.ALARM, name = m.name, armed = armed,
                    next = if (armed) nextAlarmAt(parseAlarmSpecs(m.config), now)?.first else null,
                    rings = ClockConfig.alarmRings(m.config, armed, from, to),
                    times = times, other = other, summary = ClockConfig.summary(times, other),
                    message = alarmMessage(m.config).orEmpty(), snooze = alarmSnoozeMinutes(m.config),
                    ringing = ringing,
                )
            }
            Metric.InputType.TIMER -> {
                val run = runs[m.id]?.let { FamilyClock.Run(it.startedAt, it.targetMs, it.pausedAccum, it.pauseStartedAt, it.finishedAt) }
                val due = run?.dueAt
                FamilyClock.Item(
                    uid = uid, kind = FamilyClock.Kind.TIMER, name = m.name, armed = run != null,
                    next = due, rings = listOfNotNull(due?.takeIf { it in from..to }),
                    summary = if (timerMode(m.config) == TIMER_MODE_STOPWATCH) "Stopwatch" else com.eumeter.ui.time.formatTimerWords(timerSecs(m.config)),
                    timerSecs = timerSecs(m.config), presets = timerPresets(m.config),
                    stopwatch = timerMode(m.config) == TIMER_MODE_STOPWATCH, run = run,
                    quick = cfg.optBoolean(FamilyClock.QUICK_KEY, false),
                    ringing = ringing || run?.finishedAt != null,
                )
            }
            else -> {
                val items = parseReminders(m.config)
                val lines = items.mapIndexed { i, it ->
                    FamilyClock.Line(i, it.text, it.armed, it.nextAt(now), ClockConfig.timeOf(it.spec))
                }
                val all = items.flatMap { it.schedules.filter { s -> s.armed } }.flatMap { ClockConfig.ringsOf(it.spec, from, to) }.distinct().sorted()
                val manager = reminderMode(m.config) == "manager"
                FamilyClock.Item(
                    uid = uid, kind = FamilyClock.Kind.REMINDER, name = m.name,
                    armed = items.any { it.armed && it.spec != null },
                    next = lines.mapNotNull { it.next }.minOrNull(), rings = all,
                    times = if (!manager) listOfNotNull(lines.firstOrNull()?.time) else emptyList(),
                    summary = if (manager) "${items.size} reminders" else lines.firstOrNull()?.time?.let { FamilyClock.describe(it) } ?: "No time",
                    lines = lines, manager = manager,
                )
            }
        }
    }

    /** Each alarm ring in the window from eumeter's own alarm entries. */
    private suspend fun answers(arg: String?): String {
        val now = System.currentTimeMillis()
        val (from, to) = FamilyClock.parseWindow(arg) ?: (now - 56 * DAY_MS to now)
        val repo = d.metricRepository()
        val out = ArrayList<FamilyClock.Answer>()
        for ((m, uid) in live().filter { it.first.inputType == Metric.InputType.ALARM }) {
            repo.getRawEntriesInRange(m.id, from, to).forEach { e ->
                val outcome = when {
                    e.valueText == "off" || (e.valueText == null && (e.valueInt != null || e.valueNumeric != null)) -> "off"
                    e.valueText == com.eumeter.app.data.time.DID_NOT_RING -> "did-not-ring"
                    else -> "missed"
                }
                out += FamilyClock.Answer(uid, m.name, e.timestamp, outcome,
                    if (outcome == "off") (e.valueInt ?: e.valueNumeric?.toLong()) else null, ClockConfig.snoozesInNote(e.note))
            }
        }
        return FamilyClock.Answer.listJson(out.sortedBy { it.at })
    }

    // ── changing ──────────────────────────────────────────────────────────

    private suspend fun rearm() {
        runCatching { d.alarmEngine().rescheduleAll() }
        runCatching { d.reminderEngine().rescheduleAll() }
    }

    private fun typeOf(kind: FamilyClock.Kind) = when (kind) {
        FamilyClock.Kind.ALARM -> Metric.InputType.ALARM
        FamilyClock.Kind.TIMER -> Metric.InputType.TIMER
        FamilyClock.Kind.REMINDER -> Metric.InputType.REMINDER
    }

    private suspend fun edit(e: FamilyClock.Edit): String {
        val repo = d.metricRepository()
        val editUid = e.uid
        if (editUid != null) {
            val m = byUid(editUid) ?: return FamilyClock.okJson(false, why = "gone")
            if (m.inputType != typeOf(e.kind)) return FamilyClock.okJson(false, why = "kind")
            // read fresh at the write: never a stale copy over the record
            val config = ClockConfig.applyEdit(m.config, e)
            val name = e.name?.trim()?.takeIf { it.isNotBlank() && it != m.name }
                ?.let { d.names().freeName(it, d.names().scopeRoomIdOf(m.id), exceptId = m.id) } ?: m.name
            repo.updateMetric(m.copy(config = config, name = name))
            rearm()
            return FamilyClock.okJson(true, editUid)
        }
        // A NEW ONE: eumeter's defaults, then the edit; an alarm or reminder gets a tile on the main home.
        val type = typeOf(e.kind)
        val base = when (e.kind) {
            FamilyClock.Kind.ALARM -> JSONObject().put("alarms", org.json.JSONArray()).put("alarmsOn", true).toString()
            FamilyClock.Kind.TIMER -> configWithTimer("{}", TIMER_MODE_COUNTDOWN, e.timerSecs ?: com.eumeter.ui.time.TIMER_DEFAULT_SECS)
            FamilyClock.Kind.REMINDER -> JSONObject().put("reminders", org.json.JSONArray()).put("reminderMode", "single").toString()
        }
        val config = ClockConfig.applyEdit(base, e)
        val auto = when (e.kind) {
            FamilyClock.Kind.ALARM -> alarmAutoName(e.times?.firstOrNull()?.hhmm)
            FamilyClock.Kind.TIMER -> com.eumeter.ui.time.timerAutoName(if (e.stopwatch == true) TIMER_MODE_STOPWATCH else TIMER_MODE_COUNTDOWN)
            FamilyClock.Kind.REMINDER -> e.text?.trim()?.takeIf { it.isNotBlank() } ?: reminderAutoName(e.times?.firstOrNull()?.hhmm)
        }
        val name = d.names().freeName(e.name?.trim()?.takeIf { it.isNotBlank() } ?: auto, null)
        val id = repo.insertMetric(Metric(name = name, inputType = type, config = config, createdAt = System.currentTimeMillis()))
        if (e.kind != FamilyClock.Kind.TIMER) runCatching {
            val (col, row) = d.looseNotes().freeCell(null, null, 0)
            d.panelRepository().insertPanel(
                Panel(gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = if (e.kind == FamilyClock.Kind.ALARM) 1 else 2, gridPage = 0),
                listOf(id),
            )
        }
        rearm()
        return FamilyClock.okJson(true, repo.getMetricUid(id))
    }

    private suspend fun arm(a: FamilyClock.Arm): String {
        val m = byUid(a.uid) ?: return FamilyClock.okJson(false, why = "gone")
        when (m.inputType) {
            Metric.InputType.ALARM -> {
                val cfg = runCatching { JSONObject(m.config ?: "{}") }.getOrElse { JSONObject() }
                cfg.put("alarmsOn", a.on)
                d.metricRepository().updateMetric(m.copy(config = cfg.toString()))
                rearm()
            }
            Metric.InputType.REMINDER -> {
                val n = parseReminders(m.config).size
                val which = a.index?.let { listOf(it) } ?: (0 until n).toList()
                which.filter { it in 0 until n }.forEach { d.reminderEngine().setArmed(m.id, it, a.on) }
            }
            else -> return FamilyClock.okJson(false, why = "kind")
        }
        return FamilyClock.okJson(true, a.uid)
    }

    /** ARCHIVED, never erased: it comes back from eumeter's archive. Its tiles go (eumeter's archive does that). */
    private suspend fun delete(uid: String): String {
        val m = byUid(uid) ?: return FamilyClock.okJson(false, why = "gone")
        if (m.inputType == Metric.InputType.TIMER) runCatching { d.timerEngine().discard(m.id) }
        d.settings().clearUnpanelled(listOf(m.id))
        d.archiveNote().invoke(m.id)
        rearm()
        return FamilyClock.okJson(true, uid)
    }

    private suspend fun timer(t: FamilyClock.TimerAct): String {
        val engine = d.timerEngine()
        if (t.act == FamilyClock.Act.QUICK) {
            val secs = t.secs?.takeIf { it in 1..(24 * 3600) } ?: return FamilyClock.okJson(false, why = "length")
            val m = quickTimer(secs, t.name)
            engine.start(m.id, secs * 1000L, null)
            return FamilyClock.okJson(true, d.metricRepository().getMetricUid(m.id))
        }
        val uid = t.uid ?: return FamilyClock.okJson(false, why = "uid")
        val m = byUid(uid)?.takeIf { it.inputType == Metric.InputType.TIMER } ?: return FamilyClock.okJson(false, why = "gone")
        when (t.act) {
            FamilyClock.Act.START -> {
                val stopwatch = timerMode(m.config) == TIMER_MODE_STOPWATCH
                val secs = t.secs?.takeIf { it > 0 } ?: timerSecs(m.config)
                engine.start(m.id, if (stopwatch && t.secs == null) null else secs * 1000L, null)
            }
            FamilyClock.Act.PAUSE -> engine.pause(m.id)
            FamilyClock.Act.RESUME -> engine.resume(m.id)
            FamilyClock.Act.STOP -> engine.stop(m.id)
            FamilyClock.Act.DISCARD -> engine.discard(m.id)
            FamilyClock.Act.EXTEND -> engine.extend(m.id, (t.secs ?: 60L) * 1000L)
            FamilyClock.Act.QUICK -> Unit
        }
        return FamilyClock.okJson(true, uid)
    }

    /**
     * One of euclock's QUICK TIMERS: a TIMER metric marked [FamilyClock.QUICK_KEY],
     * with no tile, so a preset tapped in euclock rings through eumeter's
     * alarm path like any timer. An idle one is reused (only as many exist as
     * have ever run at once); its runs are its rows, like every timer's.
     */
    private suspend fun quickTimer(secs: Long, wanted: String?): Metric {
        val repo = d.metricRepository()
        val running = d.timerEngine().runs.value.keys
        val idle = live().map { it.first }.firstOrNull { m ->
            m.inputType == Metric.InputType.TIMER && m.id !in running &&
                runCatching { JSONObject(m.config ?: "{}").optBoolean(FamilyClock.QUICK_KEY, false) }.getOrDefault(false)
        }
        val config = JSONObject(configWithTimer(idle?.config ?: "{}", TIMER_MODE_COUNTDOWN, secs)).put(FamilyClock.QUICK_KEY, true).toString()
        if (idle != null) {
            val name = wanted?.takeIf { it.isNotBlank() }?.let { d.names().freeName(it, null, exceptId = idle.id) } ?: idle.name
            val m = idle.copy(config = config, name = name)
            repo.updateMetric(m)
            return m
        }
        val name = d.names().freeName(wanted?.takeIf { it.isNotBlank() } ?: "Quick timer", null)
        val id = repo.insertMetric(Metric(name = name, inputType = Metric.InputType.TIMER, config = config,
            description = "A quick timer from euclock: it rings through eumeter's alarm path. No tile.", createdAt = System.currentTimeMillis()))
        return repo.getMetricById(id)!!
    }
}

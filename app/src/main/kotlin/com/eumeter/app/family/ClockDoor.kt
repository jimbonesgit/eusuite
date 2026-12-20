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
import com.eumeter.ui.time.ClockConfig
import com.eumeter.ui.time.parseReminders
import com.eumeter.ui.time.timerMode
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
    fun panelDao(): com.eumeter.app.data.local.dao.PanelDao
    fun routineCatalog(): com.eumeter.app.data.routine.RoutineCatalog
    fun logMetricEntry(): com.eumeter.app.domain.usecase.LogMetricEntryUseCase
}

/**
 * EUTIME'S WAY IN (docs/EUTIME.md §1–§4; eu-common FamilyClock is the
 * shape). eumeter keeps the record and the one ringing engine; eutime reads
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
 * Answered to eutime alone: the caller as Android names it, signed alike
 * (the FAMILY_SEAM permission already keeps every other signer out).
 */
class ClockDoor(private val ctx: Context) {

    private val d = EntryPointAccessors.fromApplication(ctx.applicationContext, ClockDoorEntryPoint::class.java)

    companion object {
        /** True when [caller] may use the clock ops. */
        fun allowed(ctx: Context, caller: String?): Boolean =
            caller != null && caller == EuApps.EUTIME.androidPackage && EuTriggers.signedAlike(ctx, caller)

        /**
         * True when [caller] may READ what rings and when ([FamilyClock.OP_LIST] alone): eutime, and eucalendar,
         * which shows eumeter's alarms and reminders on their days (docs/EUCALENDAR.md §4).
         */
        fun mayList(ctx: Context, caller: String?): Boolean =
            allowed(ctx, caller) || (caller != null && caller == EuApps.EUCALENDAR.androidPackage && EuTriggers.signedAlike(ctx, caller))

        /**
         * WHAT EUCALENDAR MAY DO WITH WHAT IT SHOWS (Jim, 2026-12-20: a reminder tapped there showed "NONE of the
         * content … or ability to edit or work with"): read and change a reminder that is tapped
         * ([FamilyClock.OP_REMINDERS]), switch one or an alarm on and off, and change an alarm that EXISTS. It can
         * make nothing, delete nothing, start nothing, and reads none of the rest of the record.
         */
        fun mayTouch(ctx: Context, caller: String?, method: String, arg: String?): Boolean = mayList(ctx, caller) && when (method) {
            FamilyClock.OP_LIST, FamilyClock.OP_REMINDERS, FamilyClock.OP_ARM -> true
            FamilyClock.OP_EDIT -> FamilyClock.Edit.parse(arg)?.let { it.uid != null && it.kind == FamilyClock.Kind.ALARM } == true
            else -> false
        }

        /**
         * `clock-sound` (eu-common FamilyClock.OP_SOUND): the custom ring sounds
         * eumeter keeps (ui-core/src/phone RingSoundStore) — listed for
         * eutime's picker, or whether one is here yet. Not the record: files
         * eumeter keeps beside it.
         */
        fun sound(ctx: Context, arg: String?): Bundle? {
            val (what, ref) = FamilyClock.parseSoundAsk(arg) ?: return null
            val lib = com.eumeter.ui.phone.RingSoundStore.library(ctx)
            val json = when (what) {
                "list" -> FamilyClock.SoundInfo.listJson(lib.list().map { FamilyClock.SoundInfo(it.ref.toString(), it.name, it.size) })
                else -> FamilyClock.haveJson(ref != null && lib.has(ref))
            }
            return Bundle().apply { putString(FamilyClock.KEY_JSON, json) }
        }

        /**
         * THE AUDIO ITSELF, piped (eu-seam EuPipe): `sound/<hash>.<ext>` opened
         * "w" — eutime hands eumeter a sound, kept only when its bytes hash to
         * that name; opened "r" — eutime reads one of eumeter's (to preview it,
         * or keep its own copy). Any other path is absent.
         */
        fun openSound(ctx: Context, uri: android.net.Uri, mode: String): android.os.ParcelFileDescriptor? {
            val ref = FamilyClock.soundOfPath(uri.pathSegments) ?: return null
            val lib = com.eumeter.ui.phone.RingSoundStore.library(ctx)
            return when {
                mode == "r" -> if (lib.has(ref)) android.os.ParcelFileDescriptor.open(lib.file(ref), android.os.ParcelFileDescriptor.MODE_READ_ONLY) else null
                mode.startsWith("w") -> {
                    val name = uri.getQueryParameter("name")?.take(200)
                    com.eumeter.seam.EuPipe.sink("eu-sound-in") { input -> lib.putExpecting(input, ref, name) }
                }
                else -> null
            }
        }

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
            FamilyClock.OP_METRICS -> FamilyClock.MetricsAsk.parse(arg)?.let { metrics(it) }
            FamilyClock.OP_ENTRY -> FamilyClock.parseEntry(arg)?.let { entry(it) }
            FamilyClock.OP_ENTRY_DELETE -> FamilyClock.parseEntryDelete(arg)?.let { entryDelete(it) }
            FamilyClock.OP_ENTRIES -> FamilyClock.EntriesAsk.parse(arg)?.let { entries(it) }
            FamilyClock.OP_ROW -> FamilyClock.RowAct.parse(arg)?.let { row(it) }
            FamilyClock.OP_REMINDERS -> FamilyClock.RemindersAct.parse(arg)?.let { reminders(it) }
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
        val tiled = tiled()
        val items = live().map { (m, uid) ->
            itemOf(m, uid, now, from, to, rings, runs).let { if (m.id in tiled) it.copy(tile = true) else it }
                // a timer's link, named: the metric as it is called now ("" when it is gone: eutime then shows it unlinked)
                .let { i -> if (i.link.isBlank()) i else runMetric(i.link)?.let { i.copy(linkName = it.name) } ?: i.copy(link = "", linkUnit = "") }
        }
        return FamilyClock.Listing(now, items).toJson()
    }

    /** The metrics that have a tile somewhere (home, a cabinet, a room): a timer's tile is a widget of the same timer. */
    private suspend fun tiled(): Set<Long> = runCatching {
        val panels = d.panelDao().getAllPanelsSuspend().map { it.id }.toHashSet()
        d.panelDao().getAllPanelMetricsSuspend().filter { it.panelId in panels }.map { it.metricId }.toHashSet()
    }.getOrDefault(emptySet())

    // ── the stopwatch's tie (docs/EUTIME.md §8) ───────────────────────────

    /**
     * `clock-metrics`: the GENERAL record's duration and number metrics in the
     * order they live (RoutineCatalog.choices: home page by page, cabinets,
     * then no tile — never A–Z), each with its type.
     *
     * IT ONLY LISTS. Until 2026-11-22 a "new" ask made a DURATION metric here
     * at one tap in eutime's picker, named after the stopwatch — "Stopwatch"
     * for the general one — and "Stopwatch (2)" at the next tap (freeName),
     * with nothing to tell it from a metric the person made. A new metric is
     * made by the person, in eumeter's own editor (eu://eumeter/metric/new?do=new).
     */
    private suspend fun metrics(@Suppress("UNUSED_PARAMETER") ask: FamilyClock.MetricsAsk): String {
        val rows = d.routineCatalog().choices().mapNotNull { c ->
            val type = runType(c.type) ?: return@mapNotNull null
            FamilyClock.MetricChoice(c.uid, c.name, c.place, type)
        }
        return FamilyClock.MetricChoice.listJson(rows)
    }

    /** The metric types a run can go into (FamilyClock.RUN_TYPES), by eumeter's own names. */
    private fun runType(t: Metric.InputType): String? = when (t) {
        Metric.InputType.DURATION -> FamilyClock.TYPE_DURATION
        Metric.InputType.NUMERIC -> FamilyClock.TYPE_NUMERIC
        Metric.InputType.INTEGER -> FamilyClock.TYPE_INTEGER
        else -> null
    }

    /**
     * `clock-entry`: one run of a stopwatch tied to [e]'s metric, through
     * eumeter's own entry path (LogMetricEntryUseCase decides the room, as for
     * any live entry), with the stopwatch's name, span and laps as the note
     * and the run's own tags on the entry. A duration metric takes the length
     * (seconds); a number metric takes it as a number of [e]'s unit. The
     * person chose the metric in eutime's picker: that is the consent.
     *
     * With an entry uid of eutime's own ([com.eumeter.common.FamilyCapture.wroteEntry])
     * the row is pinned to it: the same uid again CHANGES that entry (value,
     * time, note, tags — a run edited in eutime), and brings it back when it
     * had been deleted. Never a second row, never a new metric.
     */
    private suspend fun entry(e: com.eumeter.common.FamilyCapture.Entry): String {
        val uid = e.metricUid ?: return FamilyClock.okJson(false, why = "metric")
        val row = d.metricDao().getByUidLive(uid) ?: return FamilyClock.okJson(false, why = "gone")
        val m = d.metricRepository().getMetricById(row.id)?.takeIf { runType(it.inputType) != null && !it.isArchived }
            ?: return FamilyClock.okJson(false, why = "gone")
        val whole: Long? = when (m.inputType) {
            Metric.InputType.DURATION -> e.secs
            Metric.InputType.INTEGER -> com.eumeter.common.FamilyCapture.asWhole(e.secs, e.unit)
            else -> null
        }
        val number: Double? = if (m.inputType == Metric.InputType.NUMERIC) com.eumeter.common.FamilyCapture.asNumber(e.secs, e.unit) else null
        val note = e.note ?: e.name
        val own = e.entry?.takeIf { com.eumeter.common.FamilyCapture.wroteEntry(EuApps.EUTIME.name, it) }
        val had = own?.let { d.metricRepository().getEntryByUidIncludingDeleted(it) }
        if (had != null) {
            if (had.metricId != m.id) return FamilyClock.okJson(false, why = "entry")
            // deleted meanwhile (here or in eutime) and sent again: it comes back, then takes the change
            if (d.metricRepository().getEntryByUid(own!!) == null) d.metricRepository().restoreEntry(had.id)
            d.metricRepository().updateEntry(had.copy(valueInt = whole, valueNumeric = number, note = note, timestamp = e.at, tags = e.tagsText))
            return FamilyClock.okJson(true, uid)
        }
        d.logMetricEntry().invoke(metricId = m.id, valueInt = whole, valueNumeric = number, note = note, timestamp = e.at, tags = e.tagsText, uid = own)
        return FamilyClock.okJson(true, uid)
    }

    /** The live duration or number metric whose record uid is [uid] — the only kind a run, a link or a row act can name. */
    private suspend fun runMetric(uid: String): Metric? {
        val row = d.metricDao().getByUidLive(uid) ?: return null
        return d.metricRepository().getMetricById(row.id)?.takeIf { runType(it.inputType) != null && !it.isArchived }
    }

    /**
     * `clock-entries`: a page of ONE duration or number metric's entries,
     * newest first — what a stopwatch or timer linked to it shows as its
     * runs (Jim, 2026-11-22: "eutime can read eumeter"). Reset markers and
     * period summaries are not runs and are left out.
     */
    private suspend fun entries(ask: FamilyClock.EntriesAsk): String? {
        val m = runMetric(ask.metric) ?: return FamilyClock.okJson(false, why = "gone")
        val upTo = (ask.before ?: Long.MAX_VALUE) - 1
        val all = d.metricRepository().getRawEntriesInRange(m.id, 0L, upTo)
            .filter { !it.isReset && !it.isSummary && !it.uid.isNullOrBlank() }.sortedByDescending { it.timestamp }
        val rows = all.take(ask.limit).map { e ->
            FamilyClock.EntryRow(e.uid!!, e.timestamp, e.valueInt, e.valueNumeric, FamilyClock.EntryRow.tagsOf(e.tags), e.note.orEmpty())
        }
        return FamilyClock.EntryPage(ask.metric, m.name, runType(m.inputType)!!, rows, more = all.size > rows.size).toJson()
    }

    /**
     * `clock-row`: THE PERSON CHANGED OR DELETED ONE ROW of that list in
     * eutime — one explicit act on one entry shown to them, so it may be an
     * entry eutime did not write. What keeps it narrow: the entry must be an
     * entry OF THE METRIC NAMED, that metric must be a live duration or
     * number metric (what a link can point at), and an entry eumeter has
     * locked stays locked. Nothing else of the record can be reached, and
     * `clock-entry` / `clock-entry-delete` keep their own-entries-only guard.
     */
    private suspend fun row(a: FamilyClock.RowAct): String {
        val m = runMetric(a.metric) ?: return FamilyClock.okJson(false, why = "gone")
        val had = d.metricRepository().getEntryByUid(a.entry)?.takeIf { it.metricId == m.id && !it.isReset && !it.isSummary }
            ?: return FamilyClock.okJson(false, why = "entry")
        if (had.editLockedAt != null) return FamilyClock.okJson(false, why = "locked")
        val r = a.row
        if (r == null) { d.metricRepository().deleteEntry(had); return FamilyClock.okJson(true, a.entry) }
        // the value in the metric's own terms: a NUMERIC metric's number, anything else a whole
        val numeric = m.inputType == Metric.InputType.NUMERIC
        val number = if (numeric) (r.number ?: r.whole?.toDouble()) else null
        val whole = if (numeric) null else (r.whole ?: r.number?.let { Math.round(it) })
        if (whole == null && number == null) return FamilyClock.okJson(false, why = "value")
        d.metricRepository().updateEntry(had.copy(valueInt = whole, valueNumeric = number, timestamp = r.at,
            note = r.note.ifBlank { null }, tags = r.tags.joinToString(", ").ifBlank { null }))
        return FamilyClock.okJson(true, a.entry)
    }

    /** `clock-entry-delete`: one entry eutime wrote (no other can be named), deleted as eumeter's own log deletes one. */
    private suspend fun entryDelete(entryUid: String): String {
        val had = d.metricRepository().getEntryByUid(entryUid) ?: return FamilyClock.okJson(false, why = "gone")
        d.metricRepository().deleteEntry(had)
        return FamilyClock.okJson(true, entryUid)
    }

    private fun itemOf(
        m: Metric, uid: String, now: Long, from: Long, to: Long,
        rings: Map<Long, AlarmEngine.PendingFire>, runs: Map<Long, com.eumeter.ui.time.TimerRun>,
    ): FamilyClock.Item {
        val kind = when (m.inputType) {
            Metric.InputType.ALARM -> FamilyClock.Kind.ALARM
            Metric.InputType.TIMER -> FamilyClock.Kind.TIMER
            else -> FamilyClock.Kind.REMINDER
        }
        val run = runs[m.id]?.let { FamilyClock.Run(it.startedAt, it.targetMs, it.pausedAccum, it.pauseStartedAt, it.finishedAt) }
        val ringing = rings[m.id]?.let { it.snoozedUntil == null } == true && kind != FamilyClock.Kind.REMINDER
        // one shape on the phone and the desktop (ui-core ClockConfig.itemOf)
        return ClockConfig.itemOf(uid, kind, m.name, m.config, now, from, to, run, ringing)
    }

    /** Each alarm ring in the window from eumeter's own alarm entries. */
    private suspend fun answers(arg: String?): String {
        val now = System.currentTimeMillis()
        val (from, to) = FamilyClock.parseWindow(arg) ?: (now - 56 * DAY_MS to now)
        val repo = d.metricRepository()
        val out = ArrayList<FamilyClock.Answer>()
        for ((m, uid) in live().filter { it.first.inputType == Metric.InputType.ALARM }) {
            repo.getRawEntriesInRange(m.id, from, to).forEach { e ->
                val outcome = ClockConfig.answerOutcome(e.valueText, e.valueInt != null || e.valueNumeric != null)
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
        // a timer's link names one of the person's duration or number metrics, or nothing
        if (!e.link.isNullOrBlank() && runMetric(e.link!!) == null) return FamilyClock.okJson(false, why = "link")
        if (editUid != null) {
            val m = byUid(editUid) ?: return FamilyClock.okJson(false, why = "gone")
            if (m.inputType != typeOf(e.kind)) return FamilyClock.okJson(false, why = "kind")
            // read fresh at the write: never a stale copy over the record
            val config = ClockConfig.applyEdit(m.config, e)
            val name = e.name?.trim()?.takeIf { it.isNotBlank() && it != m.name }
                ?.let { d.names().freeName(it, d.names().scopeRoomIdOf(m.id), exceptId = m.id) } ?: m.name
            repo.updateMetric(m.copy(config = config, name = name))
            if (e.tile == true && m.id !in tiled()) homeTile(m.id, e.kind)
            rearm()
            return FamilyClock.okJson(true, editUid)
        }
        // A NEW ONE: eumeter's defaults, then the edit. IT GETS NO TILE, whatever it is — a timer (since the
        // morning of 2026-11-22) and an alarm or a reminder too (Jim, that evening: "also wait for put on
        // home when new"). It lives in eutime's lists. newConfig marks it (FamilyClock.OWN_GRID_KEY), so
        // RepairArchiveInvariantUseCase — which gives a tile-less metric a 2×2 tile at the next start or
        // sync — leaves it alone. A tile comes from the person: eutime's "Put on home" (the family's pin
        // ask, HomeViewModel.placePinned) or "No tile here › Put here". IT RINGS ALL THE SAME: rearm() below
        // arms it from the saved metric, and no engine reads tiles. `tile` is an older eutime's explicit ask.
        val type = typeOf(e.kind)
        val config = ClockConfig.newConfig(e)
        val name = d.names().freeName(ClockConfig.newName(e), null)
        val id = repo.insertMetric(Metric(name = name, inputType = type, config = config, createdAt = System.currentTimeMillis()))
        if (e.tile == true) homeTile(id, e.kind)
        rearm()
        return FamilyClock.okJson(true, repo.getMetricUid(id))
    }

    /** A tile on the main home's first page with room (an alarm one row tall, a reminder or timer two). */
    private suspend fun homeTile(id: Long, kind: FamilyClock.Kind) = runCatching {
        val (col, row) = d.looseNotes().freeCell(null, null, 0)
        d.panelRepository().insertPanel(
            Panel(gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = if (kind == FamilyClock.Kind.ALARM) 1 else 2, gridPage = 0),
            listOf(id),
        )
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

    /**
     * `clock-reminders`: one reminder metric whole, and the acts of eumeter's
     * own reminder manager on it, through the same engine calls the manager
     * makes (so what is changed is armed at once): what eutime and eucalendar
     * show when a reminder is tapped there. Answered with the metric as it is
     * after the act.
     */
    private suspend fun reminders(a: FamilyClock.RemindersAct): String {
        val m = byUid(a.uid)?.takeIf { it.inputType == Metric.InputType.REMINDER } ?: return FamilyClock.remindersGone(a.uid)
        val engine = d.reminderEngine()
        var why = ""
        suspend fun at(): Int? = ClockConfig.reminderAt(byUid(a.uid)?.config, a.index ?: -1, a.text).also { if (it == null) why = "moved" }
        fun items(t: String?) = com.eumeter.ui.util.parseReminderEditItems(JSONObject().put("reminders", org.json.JSONArray(t ?: "[]")).toString())
        when (a.act) {
            "set" -> {
                engine.replaceItems(m.id, items(a.base), items(a.items))
                // a single reminder is called by its own words: changed here, the tile's name follows as from eumeter's editor
                byUid(a.uid)?.let { now ->
                    ClockConfig.singleNameAfter(now.name, m.config, now.config)
                        ?.let { d.metricRepository().updateMetric(now.copy(name = d.names().freeName(it, d.names().scopeRoomIdOf(now.id), exceptId = now.id))) }
                }
            }
            "arm" -> at()?.let { engine.setArmed(m.id, it, a.on == true) }
            "done" -> at()?.let { engine.markDone(m.id, it, a.entry!!) }
            "answer" -> if (d.metricRepository().getEntryByUid(a.entry!!)?.metricId == m.id) engine.respond(a.entry!!) else why = "entry"
            "restore" -> engine.restoreDone(m.id, a.entry!!)
            "note" -> d.metricRepository().getEntryByUid(a.entry!!)?.takeIf { it.metricId == m.id }?.let { row ->
                val next = com.eumeter.ui.reminder.reminderNoteWithText(row.note, a.text!!)
                if (next != row.note) d.metricRepository().updateEntry(row.copy(note = next))
            }
        }
        val now = byUid(a.uid) ?: return FamilyClock.remindersGone(a.uid)
        val history = d.metricRepository().getRawEntriesInRange(m.id, 0L, Long.MAX_VALUE)
            .filter { !it.isReset && !it.isSummary }.sortedByDescending { it.timestamp }.take(FamilyClock.RemindersPage.HISTORY)
            .map { FamilyClock.Happened(it.uid.orEmpty(), it.timestamp, it.valueText.orEmpty(), it.valueInt, it.note.orEmpty()) }
        return ClockConfig.remindersPage(a.uid, now.name, now.config, history, why.isEmpty(), why).toJson()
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
        // A QUICK TIMER MAKES NOTHING HERE (Jim, 2026-11-22: "the same offence" as the forced Stopwatch
        // metric). Until then this made a TIMER metric named "Quick timer" for every one-off countdown, so
        // that this engine rang it. eutime rings a one-off on its own engine now; an older eutime that still
        // asks is told no, and its own engine keeps the countdown.
        if (t.act == FamilyClock.Act.QUICK) return FamilyClock.okJson(false, why = "quick")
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
}

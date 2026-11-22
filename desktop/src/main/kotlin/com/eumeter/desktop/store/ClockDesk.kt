package com.eumeter.desktop.store

import com.eumeter.common.FamilyClock
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.renderId
import com.eumeter.ui.time.ClockConfig
import com.eumeter.ui.time.TIMER_MODE_STOPWATCH
import com.eumeter.ui.time.configWithReminderArmed
import com.eumeter.ui.time.parseReminders
import com.eumeter.ui.time.timerMode
import com.eumeter.ui.time.timerSecs
import org.json.JSONObject

/**
 * EUTIME ON THE DESKTOP, ANSWERED BY EUMETER (docs/EUTIME.md C5; the
 * shape is eu-common FamilyClock, the same ops the phone's ClockDoor
 * answers). eutime-desktop asks over eumeter's family socket
 * (`{op: "clock-list", arg: "<from>..<to>"}` → `{ok, json}`).
 *
 * ONE ENGINE: nothing here schedules or rings. eumeter desktop's own engine
 * stays what it was — [ReminderTicker] (reminders and alarms as one native
 * notification each; the phone does the ringing) and [DesktopTimers]
 * (countdowns, one notification when done). A change here is a write of
 * the metric's config, patched by the shared ui-core [ClockConfig] exactly
 * as on the phone, and those engines read the saved row at their next look.
 *
 * MAIN RECORD ONLY, like the reminder ticker: a room's alarms ring on the
 * phone.
 */
class ClockDesk(
    private val store: DesktopStore,
    private val timers: DesktopTimers,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    companion object {
        private val KINDS = mapOf("ALARM" to FamilyClock.Kind.ALARM, "TIMER" to FamilyClock.Kind.TIMER, "REMINDER" to FamilyClock.Kind.REMINDER)
        private const val DAY_MS = 86_400_000L

        /**
         * "PUT ON HOME" FROM EUTIME, SAID YES TO (the family's `pin`, asked in
         * eumeter's window like every pin): when [link] names an alarm, timer
         * or reminder that is a live metric of [store]'s record
         * (FamilyClock.pinnedItem), THAT METRIC'S OWN TILE goes on [page] of
         * the surface being looked at — the phone's HomeViewModel.placePinned.
         * False when it names nothing of this record: the caller then makes
         * the link tile every other pin gets.
         */
        fun placePinned(store: DesktopStore, link: com.eumeter.common.EuLink, page: Int, drawerUid: String?): Boolean {
            val uid = FamilyClock.pinnedItem(link) ?: return false
            val m = store.rows(T.METRICS).firstOrNull { it.optString("uid") == uid && it.isLive && !it.optBoolean("isArchived") } ?: return false
            val kind = KINDS[m.optString("inputType")] ?: return false
            Prefs.clearUnpanelled(listOf(uid))
            return PanelOps.addPanelForMetric(store, uid, m.optLong("id"), colSpan = 2,
                rowSpan = if (kind == FamilyClock.Kind.ALARM) 1 else 2, page = page, drawerUid = drawerUid)
        }
    }

    /** The JSON reply of [op] (under FamilyClock.KEY_JSON), or null when the op or its arg isn't one. */
    fun answer(op: String, arg: String?): String? = when (op) {
        FamilyClock.OP_LIST -> list(arg)
        FamilyClock.OP_EDIT -> FamilyClock.Edit.parse(arg)?.let { edit(it) }
        FamilyClock.OP_ARM -> FamilyClock.Arm.parse(arg)?.let { arm(it) }
        FamilyClock.OP_DELETE -> runCatching { JSONObject(arg ?: "{}").optString("uid") }.getOrNull()?.takeIf { it.isNotBlank() }?.let { delete(it) }
        FamilyClock.OP_TIMER -> FamilyClock.TimerAct.parse(arg)?.let { timer(it) }
        FamilyClock.OP_ANSWERS -> answers(arg)
        FamilyClock.OP_METRICS -> FamilyClock.MetricsAsk.parse(arg)?.let { metrics(it) }
        FamilyClock.OP_ENTRY -> FamilyClock.parseEntry(arg, nowMs())?.let { entry(it) }
        FamilyClock.OP_ENTRY_DELETE -> FamilyClock.parseEntryDelete(arg)?.let { entryDelete(it) }
        else -> null
    }

    /** Metrics with a tile somewhere in this computer's layout (home or a cabinet): a timer's tile is a widget of it. */
    private fun tiled(): Set<String> = runCatching {
        DesktopRoutines.choices(store).filter { it.place != "No tile" }.map { it.uid }.toHashSet()
    }.getOrDefault(emptySet())

    /**
     * `clock-metrics` (docs/EUTIME.md §8): the general record's duration and
     * number metrics in the order they live (DesktopRoutines.choices, the
     * phone's RoutineCatalog order — never A–Z), each with its type.
     *
     * IT ONLY LISTS, as the phone's ClockDoor: the "new" that made a metric
     * named after the stopwatch at one tap ("Stopwatch", then "Stopwatch (2)")
     * is gone. A new metric is made by the person in eumeter's own add chooser.
     */
    private fun metrics(@Suppress("UNUSED_PARAMETER") ask: FamilyClock.MetricsAsk): String {
        val rows = DesktopRoutines.choices(store).mapNotNull { c ->
            val type = c.type.name.takeIf { it in FamilyClock.RUN_TYPES } ?: return@mapNotNull null
            FamilyClock.MetricChoice(c.uid, c.name, c.place, type)
        }
        return FamilyClock.MetricChoice.listJson(rows)
    }

    private fun runMetric(s: DesktopStore, uid: String, general: Boolean): JSONObject? = s.rows(T.METRICS).firstOrNull {
        it.optString("uid") == uid && it.isLive && !it.optBoolean("isArchived") && it.optString("inputType") in FamilyClock.RUN_TYPES &&
            (!general || it.optString("roomUid").isBlank())
    }

    /** The store an entry of [metricUid] lives in: the room in view while the person's session runs there and the metric is its own, else the main record. */
    private fun storeOf(metricUid: String): Pair<DesktopStore, JSONObject>? {
        val room = DesktopCapture.sessionRoom(com.eumeter.desktop.FamilyDoor.captureRoom)
        room?.let { r -> runMetric(r, metricUid, general = false)?.let { return r to it } }
        return runMetric(store, metricUid, general = true)?.let { store to it }
    }

    /**
     * `clock-entry`: one run of a stopwatch tied to the entry's metric — a
     * session room's metric into that room's store, a general one into the
     * main record (the capture door's rule), never a new metric. A duration
     * metric takes the length; a number metric a number of the entry's unit;
     * the run's tags go on the entry. With an entry uid of eutime's own the
     * same uid again CHANGES that entry (and brings a deleted one back), as
     * the phone's ClockDoor. The person chose the metric in eutime: the consent.
     */
    private fun entry(e: com.eumeter.common.FamilyCapture.Entry): String {
        val uid = e.metricUid ?: return FamilyClock.okJson(false, why = "metric")
        // a room's own window: not the record eutime's metrics are in — not now, and never "gone" (which unties the stopwatch)
        if (store.roomMode) return FamilyClock.okJson(false, why = "busy")
        val (target, metric) = storeOf(uid) ?: return FamilyClock.okJson(false, why = "gone")
        val type = metric.optString("inputType")
        val whole: Long? = when (type) {
            FamilyClock.TYPE_DURATION -> e.secs
            FamilyClock.TYPE_INTEGER -> com.eumeter.common.FamilyCapture.asWhole(e.secs, e.unit)
            else -> null
        }
        val number: Double? = if (type == FamilyClock.TYPE_NUMERIC) com.eumeter.common.FamilyCapture.asNumber(e.secs, e.unit) else null
        val note = e.note ?: e.name
        val own = e.entry?.takeIf { com.eumeter.common.FamilyCapture.wroteEntry(com.eumeter.common.EuApps.EUTIME.name, it) }
        val had = own?.let { target.row(T.ENTRIES, it) }
        if (had != null) {
            if (had.optString("metricUid") != uid) return FamilyClock.okJson(false, why = "entry")
            target.editRow(T.ENTRIES, own!!) {
                remove("deletedAt")
                if (whole != null) put("valueInt", whole) else remove("valueInt")
                if (number != null) put("valueNumeric", number) else remove("valueNumeric")
                put("timestamp", e.at)
                if (note.isBlank()) remove("note") else put("note", note.trim())
                e.tagsText?.let { put("tags", it) } ?: put("tags", JSONObject.NULL)
            }
            return FamilyClock.okJson(true, uid)
        }
        val row = Ops.logEntry(target, metric, valueNumeric = number, valueInt = whole, note = note, timestamp = e.at, uid = own)
        e.tagsText?.let { tags -> target.editRow(T.ENTRIES, row.optString("uid")) { put("tags", tags) } }
        return FamilyClock.okJson(true, uid)
    }

    /** `clock-entry-delete`: one entry eutime wrote (no other can be named), tombstoned as the log's own delete does. */
    private fun entryDelete(entryUid: String): String {
        val room = DesktopCapture.sessionRoom(com.eumeter.desktop.FamilyDoor.captureRoom)
        val target = listOfNotNull(room, store).firstOrNull { it.row(T.ENTRIES, entryUid)?.isLive == true }
            ?: return FamilyClock.okJson(false, why = "gone")
        target.tombstone(T.ENTRIES, entryUid)
        return FamilyClock.okJson(true, entryUid)
    }

    private fun kindOf(m: JSONObject) = KINDS[m.optString("inputType")]

    private fun live(): List<JSONObject> = store.rows(T.METRICS)
        .filter { it.isLive && !it.optBoolean("isArchived") && kindOf(it) != null && it.optString("uid").isNotBlank() }

    private fun byUid(uid: String): JSONObject? = store.row(T.METRICS, uid)?.takeIf { it.isLive && !it.optBoolean("isArchived") && kindOf(it) != null }

    private fun config(m: JSONObject): String? = m.optString("config").ifBlank { null }

    private fun list(arg: String?): String {
        val now = nowMs()
        val (from, to) = FamilyClock.parseWindow(arg) ?: (now to now + DAY_MS)
        com.eumeter.ui.time.DayStart.set(RecordSettings.dayChangeTime(store))
        val runs = timers.runs.value
        val tiled = tiled()
        val items = live().map { m ->
            val run = runs[m.renderId]?.let { FamilyClock.Run(it.startedAt, it.targetMs, it.pausedAccum, it.pauseStartedAt, it.finishedAt) }
            ClockConfig.itemOf(m.optString("uid"), kindOf(m)!!, m.optString("name"), config(m), now, from, to, run)
                .let { if (m.optString("uid") in tiled) it.copy(tile = true) else it }
        }
        return FamilyClock.Listing(now, items).toJson()
    }

    /** Each alarm ring in the window, from the alarm entries the phone wrote (the desktop writes none). */
    private fun answers(arg: String?): String {
        val now = nowMs()
        val (from, to) = FamilyClock.parseWindow(arg) ?: (now - 56 * DAY_MS to now)
        val out = ArrayList<FamilyClock.Answer>()
        for (m in live().filter { kindOf(it) == FamilyClock.Kind.ALARM }) {
            val uid = m.optString("uid")
            store.entriesOf(uid).forEach { e ->
                val at = e.optLong("timestamp")
                if (at !in from..to || e.optBoolean("isReset")) return@forEach
                val text = if (e.isNull("valueText")) null else e.optString("valueText").ifBlank { null }
                val value = if (!e.isNull("valueInt") && e.has("valueInt")) e.optLong("valueInt")
                    else if (!e.isNull("valueNumeric") && e.has("valueNumeric")) e.optDouble("valueNumeric").toLong() else null
                val outcome = ClockConfig.answerOutcome(text, value != null)
                out += FamilyClock.Answer(uid, m.optString("name"), at, outcome, if (outcome == "off") value else null,
                    ClockConfig.snoozesInNote(e.optString("note")))
            }
        }
        return FamilyClock.Answer.listJson(out.sortedBy { it.at })
    }

    private fun edit(e: FamilyClock.Edit): String {
        val uid = e.uid
        if (uid != null) {
            val m = byUid(uid) ?: return FamilyClock.okJson(false, why = "gone")
            if (kindOf(m) != e.kind) return FamilyClock.okJson(false, why = "kind")
            // read fresh at the write: never a stale copy over the record
            val next = ClockConfig.applyEdit(config(m), e)
            val name = e.name?.trim()?.takeIf { it.isNotBlank() && it != m.optString("name") }
                ?.let { Ops.freeMetricName(store, it, exceptUid = uid) }
            store.editRow(T.METRICS, uid) {
                put("config", next)
                name?.let { put("name", it) }
            }
            if (e.tile == true && uid !in tiled()) runCatching {
                PanelOps.addPanelForMetric(store, uid, m.optLong("id"), colSpan = 2, rowSpan = if (e.kind == FamilyClock.Kind.ALARM) 1 else 2)
            }
            return FamilyClock.okJson(true, uid)
        }
        // A NEW ONE: eumeter's defaults, then the edit; an alarm or reminder gets a tile on the main home (as on the phone).
        // A TIMER GETS NONE (it lives on eutime's grid, marked FamilyClock.OWN_GRID_KEY by newConfig, so the phone's
        // "no tile? give it one" repair leaves it alone too); `tile` is an older eutime's explicit ask.
        val name = Ops.freeMetricName(store, ClockConfig.newName(e))
        val row = Ops.createMetric(store, name, e.kind.name)
        val newUid = row.optString("uid")
        store.editRow(T.METRICS, newUid) { put("config", ClockConfig.newConfig(e)) }
        if (e.kind != FamilyClock.Kind.TIMER || e.tile == true) runCatching {
            PanelOps.addPanelForMetric(store, newUid, row.optLong("id"), colSpan = 2,
                rowSpan = if (e.kind == FamilyClock.Kind.ALARM) 1 else 2)
        }
        return FamilyClock.okJson(true, newUid)
    }

    private fun arm(a: FamilyClock.Arm): String {
        val m = byUid(a.uid) ?: return FamilyClock.okJson(false, why = "gone")
        when (kindOf(m)) {
            FamilyClock.Kind.ALARM -> {
                val cfg = runCatching { JSONObject(config(m) ?: "{}") }.getOrElse { JSONObject() }
                cfg.put("alarmsOn", a.on)
                store.editRow(T.METRICS, a.uid) { put("config", cfg.toString()) }
            }
            FamilyClock.Kind.REMINDER -> {
                var text = config(m)
                val n = parseReminders(text).size
                val which = a.index?.let { listOf(it) } ?: (0 until n).toList()
                which.filter { it in 0 until n }.forEach { i -> configWithReminderArmed(text, i, a.on)?.let { text = it } }
                if (text != config(m)) store.editRow(T.METRICS, a.uid) { put("config", text) }
            }
            else -> return FamilyClock.okJson(false, why = "kind")
        }
        return FamilyClock.okJson(true, a.uid)
    }

    /** ARCHIVED, never erased (as on the phone): its tiles go, it comes back from the archive with its history. */
    private fun delete(uid: String): String {
        val m = byUid(uid) ?: return FamilyClock.okJson(false, why = "gone")
        if (kindOf(m) == FamilyClock.Kind.TIMER) runCatching { timers.discard(m.renderId) }
        Ops.removePanelsOf(store, uid)
        Ops.setMetricArchived(store, m, true)
        return FamilyClock.okJson(true, uid)
    }

    private fun timer(t: FamilyClock.TimerAct): String {
        if (t.act == FamilyClock.Act.QUICK) {
            val secs = t.secs?.takeIf { it in 1..(24 * 3600) } ?: return FamilyClock.okJson(false, why = "length")
            val m = quickTimer(secs, t.name)
            timers.start(m.renderId, secs * 1000L, null)
            return FamilyClock.okJson(true, m.optString("uid"))
        }
        val uid = t.uid ?: return FamilyClock.okJson(false, why = "uid")
        val m = byUid(uid)?.takeIf { kindOf(it) == FamilyClock.Kind.TIMER } ?: return FamilyClock.okJson(false, why = "gone")
        val id = m.renderId
        when (t.act) {
            FamilyClock.Act.START -> {
                val stopwatch = timerMode(config(m)) == TIMER_MODE_STOPWATCH
                val secs = t.secs?.takeIf { it > 0 } ?: timerSecs(config(m))
                timers.start(id, if (stopwatch && t.secs == null) null else secs * 1000L, null)
            }
            FamilyClock.Act.PAUSE -> timers.pause(id)
            FamilyClock.Act.RESUME -> timers.resume(id)
            FamilyClock.Act.STOP -> timers.stop(id)
            FamilyClock.Act.DISCARD -> timers.discard(id)
            FamilyClock.Act.EXTEND -> timers.extend(id, (t.secs ?: 60L) * 1000L)
            FamilyClock.Act.QUICK -> Unit
        }
        return FamilyClock.okJson(true, uid)
    }

    /** One of eutime's quick timers (a TIMER metric marked quick, no tile); an idle one is reused, as on the phone. */
    private fun quickTimer(secs: Long, wanted: String?): JSONObject {
        val running = timers.runs.value.keys
        val idle = live().firstOrNull { kindOf(it) == FamilyClock.Kind.TIMER && it.renderId !in running && ClockConfig.isQuick(config(it)) }
        if (idle != null) {
            val uid = idle.optString("uid")
            val name = wanted?.takeIf { it.isNotBlank() }?.let { Ops.freeMetricName(store, it, exceptUid = uid) }
            store.editRow(T.METRICS, uid) {
                put("config", ClockConfig.quickConfig(config(idle), secs))
                name?.let { put("name", it) }
            }
            return store.row(T.METRICS, uid) ?: idle
        }
        val row = Ops.createMetric(store, Ops.freeMetricName(store, wanted?.takeIf { it.isNotBlank() } ?: "Quick timer"), "TIMER")
        val uid = row.optString("uid")
        store.editRow(T.METRICS, uid) {
            put("config", ClockConfig.quickConfig(null, secs))
            put("description", "A quick timer from eutime: it counts down in eumeter. No tile.")
        }
        return store.row(T.METRICS, uid) ?: row
    }
}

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
 * EUCLOCK ON THE DESKTOP, ANSWERED BY EUMETER (docs/EUCLOCK.md C5; the
 * shape is eu-common FamilyClock, the same ops the phone's ClockDoor
 * answers). euclock-desktop asks over eumeter's family socket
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
    private companion object {
        val KINDS = mapOf("ALARM" to FamilyClock.Kind.ALARM, "TIMER" to FamilyClock.Kind.TIMER, "REMINDER" to FamilyClock.Kind.REMINDER)
        const val DAY_MS = 86_400_000L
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
        else -> null
    }

    /** Metrics with a tile somewhere in this computer's layout (home or a cabinet): a timer's tile is a widget of it. */
    private fun tiled(): Set<String> = runCatching {
        DesktopRoutines.choices(store).filter { it.place != "No tile" }.map { it.uid }.toHashSet()
    }.getOrDefault(emptySet())

    /**
     * `clock-metrics` (docs/EUCLOCK.md §8): the general record's duration
     * metrics in the order they live (DesktopRoutines.choices, the phone's
     * RoutineCatalog order — never A–Z), or a new one, with no tile.
     */
    private fun metrics(ask: FamilyClock.MetricsAsk): String {
        val name = ask.newName
        if (name != null) {
            val row = Ops.createMetric(store, Ops.freeMetricName(store, name), "DURATION")
            return FamilyClock.MetricChoice.listJson(listOf(FamilyClock.MetricChoice(row.optString("uid"), row.optString("name"), "No tile")))
        }
        val rows = DesktopRoutines.choices(store).filter { it.type == com.eumeter.ui.model.PanelInputType.DURATION }
            .map { FamilyClock.MetricChoice(it.uid, it.name, it.place) }
        return FamilyClock.MetricChoice.listJson(rows)
    }

    /**
     * `clock-entry`: one run of a stopwatch tied to the entry's metric — the
     * capture door's own write (DesktopCapture.addEntry: a session room's
     * metric into that room's store, a general one into the main record),
     * never a new metric. The person chose the metric in euclock: the consent.
     */
    private fun entry(e: com.eumeter.common.FamilyCapture.Entry): String {
        val uid = e.metricUid ?: return FamilyClock.okJson(false, why = "metric")
        val done = DesktopCapture.addEntry(store, e.copy(note = e.note ?: e.name), uid, com.eumeter.desktop.FamilyDoor.captureRoom)
            ?: return FamilyClock.okJson(false, why = "gone")
        return FamilyClock.okJson(true, done.first)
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

    /** One of euclock's quick timers (a TIMER metric marked quick, no tile); an idle one is reused, as on the phone. */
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
            put("description", "A quick timer from euclock: it counts down in eumeter. No tile.")
        }
        return store.row(T.METRICS, uid) ?: row
    }
}

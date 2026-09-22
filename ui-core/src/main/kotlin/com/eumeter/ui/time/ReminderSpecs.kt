package com.eumeter.ui.time

import org.json.JSONArray
import org.json.JSONObject

// A REMINDER is an alarm that doesn't ring: it posts an ordinary
// notification and lets the device's own sound rules decide the rest. The
// scheduling vocabulary is AlarmSpec, reused whole — same anchors, same
// one-shots, same intervals — but where an ALARM metric is one armed thing
// with several ring times, a REMINDER panel is a MANAGER: a list of items,
// each with its own text, its own schedule and its own arm switch. A lone
// one-off reminder is simply a manager of one.
//
// Pure Kotlin (this half renders the panel on both platforms); the firing
// halves live per-platform — :app schedules through the same engine alarms
// use, :desktop ticks while the app runs.

/** One TIME an item fires at, with its own switch. */
data class ReminderSchedule(val spec: AlarmSpec, val armed: Boolean = true)

/**
 * One reminder: what to say, when to say it, and whether it's armed.
 *
 * SEVERAL TIMES, ONE TEXT (Jim, 2026-09-21): "water the plants" can be
 * Mon and Thu at 18:00 AND the 1st of the month at 09:00 AND once
 * tomorrow — one item, typed once, [spec] plus any number of [extra]
 * schedules. Each schedule has its own switch so a one-off among them can
 * fire and stand itself down without touching the rest; [armed] is the
 * item's master switch (the panel's tap, the manager's row switch).
 */
data class ReminderItem(
    val text: String,
    val spec: AlarmSpec,
    val armed: Boolean = true,
    /** The main schedule's own switch — only meaningful when [extra] is
     *  non-empty (a lone schedule's switch IS [armed]). */
    val mainArmed: Boolean = true,
    val extra: List<ReminderSchedule> = emptyList(),
) {
    /** Every schedule, main first (index 0), each LIVE only when the item
     *  is armed and it is itself armed. */
    val schedules: List<ReminderSchedule>
        get() = listOf(ReminderSchedule(spec, armed && (extra.isEmpty() || mainArmed))) +
            extra.map { it.copy(armed = armed && it.armed) }

    /** When this item next fires, across all its live schedules, or null
     *  (disarmed / every schedule exhausted). */
    fun nextAt(now: Long): Long? =
        schedules.filter { it.armed }.mapNotNull { it.spec.nextAt(now) }.minOrNull()
}

/**
 * Parses the `reminders` array from a REMINDER metric's config JSON.
 * Format mirrors the alarms array, plus text and armed per item:
 * [{"text":"water the plants","anchor":"18:00","once":true,"armed":true},
 *  {"text":"posture","every":120,"armed":true},
 *  {"text":"call home","anchor":"MON,THU 20:00","armed":false},
 *  {"text":"plants deep-soak","every":2,"unit":"weeks","time":"09:00","armed":true}]
 * Extra times ride on the same item under "also", each a spec object with
 * its own "armed"; "mainArmed" is the inline schedule's own switch:
 *  {"text":"stretch","anchor":"08:00","armed":true,"mainArmed":true,
 *   "also":[{"anchor":"MON,WED 18:00","armed":true},{"anchor":"21:00","once":true,"armed":false}]}
 */
fun parseReminders(config: String?): List<ReminderItem> {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { JSONObject() }
    val arr = cfg.optJSONArray("reminders") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val text = o.optString("text").trim()
        if (text.isBlank()) return@mapNotNull null
        val spec = parseOneSpec(o) ?: return@mapNotNull null
        ReminderItem(
            text = text, spec = spec, armed = o.optBoolean("armed", true),
            mainArmed = o.optBoolean("mainArmed", true),
            extra = parseExtraSchedules(o),
        )
    }
}

/** The "also" array of an item object → its extra schedules, unparseable
 *  ones dropped (the same filtered view the editor shows). */
fun parseExtraSchedules(o: JSONObject): List<ReminderSchedule> {
    val arr = o.optJSONArray("also") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val e = arr.optJSONObject(i) ?: return@mapNotNull null
        val spec = parseOneSpec(e) ?: return@mapNotNull null
        ReminderSchedule(spec, e.optBoolean("armed", true))
    }
}

/** One spec object → AlarmSpec, the same field grammar parseAlarmSpecs
 *  reads — the legacy {"time","days"} shape included, so this reader and
 *  the form's (parseAlarmEditItems) always agree on WHICH items exist:
 *  the panel's tap-to-arm indexes must mean the same item the editor
 *  shows at that position. */
private fun parseOneSpec(o: JSONObject): AlarmSpec? {
    val every = o.optInt("every", -1)
    if (every > 0) {
        val unit = o.optString("unit", "")
        if (unit == "days" || unit == "weeks") {
            val tp = o.optString("time", "08:00").split(":")
            val h = tp.getOrNull(0)?.toIntOrNull() ?: 8
            val m = tp.getOrNull(1)?.toIntOrNull() ?: 0
            return AlarmSpec.IntervalDays(
                days = every * (if (unit == "weeks") 7 else 1), hour = h, minute = m,
            )
        }
        return AlarmSpec.Interval(every)
    }
    val anchor = o.optString("anchor", "").ifBlank {
        // Legacy shape, mirrored from parseAlarmSpecs.
        val time = o.optString("time", "")
        if (time.isBlank()) return null
        val days = o.optString("days", "").trim()
        if (days.isBlank()) time else "$days $time"
    }
    if (o.optBoolean("once", false)) {
        val tp = anchor.split(":")
        val h = tp.getOrNull(0)?.toIntOrNull() ?: return null
        val m = tp.getOrNull(1)?.toIntOrNull() ?: 0
        return AlarmSpec.Once(h, m)
    }
    return AlarmSpec.Anchored(anchor)
}

/**
 * Sets `armed` on the [index]-th PARSEABLE item — the index space the panel
 * and both engines share (parseReminders' filtered view) — by PATCHING the
 * raw stored object in place. Never re-serialises the spec: rebuilding it
 * from the parsed AlarmSpec collapsed "every 3 weeks" into "every 21 days"
 * (AlarmSpec has no unit) and dropped any key the writer didn't know, so a
 * panel tap silently rewrote the user's own setting. The stored form is
 * the user's; arming touches one flag.
 *
 * [armed] null = toggle. Returns null when [index] doesn't resolve.
 */
fun configWithReminderArmed(config: String?, index: Int, armed: Boolean? = null): String? {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { return null }
    val arr = cfg.optJSONArray("reminders") ?: return null
    var kept = 0
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        if (o.optString("text").trim().isBlank()) continue
        if (parseOneSpec(o) == null) continue
        if (kept == index) {
            o.put("armed", armed ?: !o.optBoolean("armed", true))
            return cfg.toString()
        }
        kept++
    }
    return null
}

/** Disarms every item in [indices] (the parseReminders index space) in one
 *  pass — the engines' auto-disarm for fired one-offs. */
fun configWithRemindersDisarmed(config: String?, indices: Set<Int>): String? {
    if (indices.isEmpty()) return null
    var out: String? = config
    var changed = false
    indices.forEach { i ->
        configWithReminderArmed(out, i, armed = false)?.let { out = it; changed = true }
    }
    return if (changed) out else null
}

/**
 * Disarms ONE SCHEDULE of an item — (itemIndex, scheduleIndex) in the
 * [ReminderItem.schedules] index space, 0 = the main schedule — by
 * patching the raw config, as [configWithReminderArmed] does. An item with
 * a single schedule is switched off whole (its switch IS the item's); one
 * with extras has just that time switched off, and the item's master
 * switch follows only when its last live time goes. The engines' one-off
 * stand-down: a "once tomorrow" among weekly times fires and steps aside,
 * the weekly times stay.
 */
fun configWithReminderScheduleDisarmed(config: String?, itemIndex: Int, scheduleIndex: Int): String? {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { return null }
    val arr = cfg.optJSONArray("reminders") ?: return null
    var kept = 0
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        if (o.optString("text").trim().isBlank()) continue
        if (parseOneSpec(o) == null) continue
        if (kept != itemIndex) { kept++; continue }
        val extras = o.optJSONArray("also")
        // Parseable extras only — the index space the item exposes.
        val liveExtras = (0 until (extras?.length() ?: 0)).mapNotNull { k ->
            extras!!.optJSONObject(k)?.takeIf { parseOneSpec(it) != null }
        }
        if (liveExtras.isEmpty()) {
            if (scheduleIndex != 0) return null
            o.put("armed", false)
            return cfg.toString()
        }
        when (scheduleIndex) {
            0 -> o.put("mainArmed", false)
            else -> (liveExtras.getOrNull(scheduleIndex - 1) ?: return null).put("armed", false)
        }
        val anyLive = o.optBoolean("mainArmed", true) || liveExtras.any { it.optBoolean("armed", true) }
        if (!anyLive) o.put("armed", false)
        return cfg.toString()
    }
    return null
}

/** Several schedule stand-downs in one pass — see [configWithReminderScheduleDisarmed]. */
fun configWithReminderSchedulesDisarmed(config: String?, which: Set<Pair<Int, Int>>): String? {
    if (which.isEmpty()) return null
    var out: String? = config
    var changed = false
    which.forEach { (item, sched) ->
        configWithReminderScheduleDisarmed(out, item, sched)?.let { out = it; changed = true }
    }
    return if (changed) out else null
}

/**
 * The panel's KIND (Jim, 2026-09-09: "we want BOTH types of reminders as
 * valid"): a SINGLE reminder — one thing, a one-off or a cycle, the panel
 * shows it and a tap arms it, like an alarm — or a MANAGER, a set behind
 * one door that a tap opens. Stored as `reminderMode`; a config written
 * before the key existed is read by its shape (several items = manager).
 */
fun reminderMode(config: String?): String {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { JSONObject() }
    cfg.optString("reminderMode", "").takeIf { it == "single" || it == "manager" }?.let { return it }
    val n = cfg.optJSONArray("reminders")?.length() ?: 0
    return if (n > 1) "manager" else "single"
}

/**
 * The MANAGER's write: the whole set through the form's item serialiser
 * (remindersToJson — the same rows the editor's Save writes). A config
 * saved before `reminderMode` existed has no key and is read by shape, so
 * shrinking it to one item would demote it to a single reminder and lose
 * its door: stamp "manager" THEN — and only then. An explicit key is the
 * editor's decision and stands, so a set switched to "single" in the
 * metric editor while the manager sits on the back stack is not undone
 * by the manager's next write. One helper, so the phone engine and the
 * desktop pane write the same document.
 */
fun configWithReminders(config: String?, items: List<com.eumeter.ui.util.ReminderEditItem>): String {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { JSONObject() }
    cfg.put("reminders", com.eumeter.ui.util.remindersToJson(items))
    if (!cfg.has("reminderMode")) cfg.put("reminderMode", "manager")
    return cfg.toString()
}

/** The earliest upcoming firing across [items]: (whenMs, index, item). */
fun nextReminderAt(
    items: List<ReminderItem>,
    now: Long = System.currentTimeMillis(),
): Triple<Long, Int, ReminderItem>? =
    items.mapIndexedNotNull { i, item -> item.nextAt(now)?.let { Triple(it, i, item) } }
        .minByOrNull { it.first }

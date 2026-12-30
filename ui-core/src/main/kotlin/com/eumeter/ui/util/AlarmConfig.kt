package com.eumeter.ui.util

import org.json.JSONArray
import org.json.JSONObject

// ── Alarms ────────────────────────────────────────────────────────────────

/**
 * One alarm row in the edit sheet, mirroring the reset-period vocabulary:
 * daily/weekly/monthly anchors (same grammar as periodResetAnchor) or an
 * interval ("rolling" analogue — every N minutes/hours).
 */
data class AlarmEditItem(
    val type       : String = "once",            // "none" | "once" | "daily" | "weekly" | "monthly" | "interval" | "random"
    val time       : String = "08:00",           // HH:mm for anchored types
    /** A one-off's DAY, "YYYY-MM-DD" — blank means "the next time the clock
     *  reads [time]" (the original one-off, the plain alarm). */
    val date       : String = "",
    val weekdays   : List<String> = listOf("MON"),
    val daysOfMonth: List<Int> = listOf(1),
    val everyValue : String = "2",
    val everyUnit  : String = "hours",           // "minutes" | "hours" | "days" | "weeks"
    /** EVERY N DAYS OR WEEKS: the day the count starts, "YYYY-MM-DD" (the stored `from`): it rings on that day
     *  and every N after it, never before. Blank = not chosen yet, which is TODAY when it is written
     *  ([alarmsToJson]). One read from an alarm stored before there was a start day holds the day that alarm
     *  is in fact counted from ([parseAlarmEditItems]). */
    val from       : String = "",
    // RANDOM: a seeded draw inside a window (AlarmSpec.Random).
    val randomFrom : String = "08:00",
    val randomTo   : String = "20:00",
    val randomSeed : String = "",
    val randomEach : String = "day",             // "day" | "week" | "month"
)

val ALARM_DAY_KEYS = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")

/**
 * Parses the `alarms` config array ({"anchor": …} / {"every": minutes}, plus the legacy {"time","days"} shape).
 *
 * AN "EVERY N DAYS" STORED WITHOUT ITS START DAY (before 2026-12-14) is counted from 1970-01-01. Its item is
 * given the day that count is on as of [today] (the most recent day it rang or rings on), so the editor's
 * "From" shows what is true and counting from it changes no ring. It is written only when the person saves.
 */
fun parseAlarmEditItems(config: String?, today: java.time.LocalDate = java.time.LocalDate.now()): List<AlarmEditItem> {
    val cfg = try { JSONObject(config ?: "{}") } catch (_: Exception) { JSONObject() }
    val arr = cfg.optJSONArray("alarms") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        o.optJSONObject("random")?.let { r ->
            return@mapNotNull AlarmEditItem(
                type = "random",
                randomFrom = r.optString("from", "08:00"), randomTo = r.optString("to", "20:00"),
                randomSeed = r.optString("seed", ""), randomEach = r.optString("each", "day").ifBlank { "day" },
            )
        }
        val every = o.optInt("every", -1)
        if (every > 0) {
            val unit = o.optString("unit", "")
            return@mapNotNull when {
                unit == "days" || unit == "weeks" -> AlarmEditItem(
                    type = "interval", everyValue = every.toString(), everyUnit = unit,
                    time = o.optString("time", "08:00"),
                    from = (com.eumeter.ui.time.isoDayOrNull(o.optString("from", ""))
                        ?: com.eumeter.ui.time.intervalDaysCountedFrom(every * (if (unit == "weeks") 7 else 1), null, today)).toString(),
                )
                every % 60 == 0 -> AlarmEditItem(type = "interval", everyValue = (every / 60).toString(), everyUnit = "hours")
                else            -> AlarmEditItem(type = "interval", everyValue = every.toString(), everyUnit = "minutes")
            }
        }
        // NO TIME AT ALL — a reminder that is only its text (Jim: "a
        // reminder that doesn't even have time/date, they just added one
        // line to say remember this, is fine"). Never fires; never dropped.
        // A DAY WITHOUT A TIME is kept ("Wed 24 Sep", nothing to fire at yet).
        if (o.optBoolean("none", false)) return@mapNotNull AlarmEditItem(type = "none", date = o.optString("date", ""))
        if (o.optBoolean("once", false)) {
            return@mapNotNull AlarmEditItem(
                type = "once", time = o.optString("anchor", "08:00"), date = o.optString("date", ""),
            )
        }
        // Anchored (or legacy) — normalise to the anchor grammar first.
        val anchor = o.optString("anchor", "").ifBlank {
            val time = o.optString("time", "")
            if (time.isBlank()) return@mapNotNull null
            val days = o.optString("days", "").trim()
            if (days.isBlank()) time else "$days $time"
        }
        val parts = anchor.trim().split(" ")
        if (parts.size >= 2) {
            val dayPart = parts[0]
            if (dayPart.any { it.isLetter() }) {
                AlarmEditItem(
                    type     = "weekly",
                    time     = parts[1],
                    weekdays = dayPart.split(",").map { it.trim().uppercase() }
                        .filter { it in ALARM_DAY_KEYS }.ifEmpty { listOf("MON") },
                )
            } else {
                AlarmEditItem(
                    type        = "monthly",
                    time        = parts[1],
                    daysOfMonth = dayPart.split(",").mapNotNull { it.trim().toIntOrNull() }
                        .filter { it in 1..31 }.ifEmpty { listOf(1) },
                )
            }
        } else {
            AlarmEditItem(type = "daily", time = anchor)
        }
    }
}

/** One reminder in the FORM's vocabulary: an alarm edit item plus the two
 *  things a reminder adds — its own text and its own arm switch. The
 *  schedule grammar (and its parser/serialiser) is the alarms' own, reused
 *  whole: a reminder is an alarm that doesn't ring. */
data class ReminderEditItem(
    val text: String = "",
    val armed: Boolean = true,
    /** NO TIME by default: a wrong time is worse than no time (Jim). The
     *  person adds a time when the reminder needs one. */
    val schedule: AlarmEditItem = AlarmEditItem(type = "none"),
    /** The main schedule's own switch (matters only with [also] present). */
    val mainArmed: Boolean = true,
    /** MORE TIMES for the same text (Jim, 2026-09-21) — each with its
     *  own switch, stored under "also" on the same item. */
    val also: List<ReminderExtraTime> = emptyList(),
    /** A FAMILY LINK this reminder opens when tapped (eu://…, eu-common's
     *  EuLink): "answer Anna" opens her conversation in eumessages. Stored
     *  under "link" on the item; "" = none. Kept through every edit. */
    val link: String = "",
) {
    /** Every schedule in the engine's index order: main first. */
    val allSchedules: List<AlarmEditItem> get() = listOf(schedule) + also.map { it.schedule }
}

/** One extra time on a reminder item. */
data class ReminderExtraTime(
    val schedule: AlarmEditItem = AlarmEditItem(),
    val armed: Boolean = true,
)

/** Parses the `reminders` config array — spec fields per the alarms grammar,
 *  plus "text" and "armed" on each object. Takes the whole config JSON. */
fun parseReminderEditItems(config: String?): List<ReminderEditItem> {
    val cfg = try { JSONObject(config ?: "{}") } catch (_: Exception) { JSONObject() }
    val arr = cfg.optJSONArray("reminders") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val o = com.eumeter.common.FamilyCapture.ReminderSet.here(cfg, arr.optJSONObject(i) ?: return@mapNotNull null)
        val text = o.optString("text").trim()
        if (text.isBlank()) return@mapNotNull null
        // Route the spec fields through the alarms parser by wrapping the
        // one object as a one-item alarms config — one grammar, one reader.
        val schedule = parseAlarmEditItems(
            JSONObject().put("alarms", JSONArray().put(o)).toString(),
        ).firstOrNull() ?: return@mapNotNull null
        val also = o.optJSONArray("also")?.let { arr ->
            (0 until arr.length()).mapNotNull { k ->
                val e = arr.optJSONObject(k) ?: return@mapNotNull null
                val s = parseAlarmEditItems(
                    JSONObject().put("alarms", JSONArray().put(e)).toString(),
                ).firstOrNull() ?: return@mapNotNull null
                ReminderExtraTime(schedule = s, armed = e.optBoolean("armed", true))
            }
        } ?: emptyList()
        ReminderEditItem(
            text = text, armed = o.optBoolean("armed", true), schedule = schedule,
            mainArmed = o.optBoolean("mainArmed", true), also = also,
            link = o.optString("link", ""),
        )
    }
}

/** Why [items] cannot be saved as-is, or null when they can. The
 *  serialiser silently DROPS an item whose text is blank or whose interval
 *  doesn't parse — a reminder vanishing because its field was mid-edit at
 *  save time is never acceptable, so both platforms block the save with
 *  this instead. */
fun reminderItemsProblem(items: List<ReminderEditItem>): String? {
    items.forEachIndexed { i, item ->
        val which = if (items.size > 1) "Reminder ${i + 1}" else "The reminder"
        if (item.text.isBlank()) return "$which needs its text."
        item.allSchedules.forEachIndexed { k, s ->
            if (s.type == "interval" && (s.everyValue.toIntOrNull() ?: 0) <= 0) {
                return if (k == 0) "$which needs a number in “Every”."
                else "$which, time ${k + 1}, needs a number in “Every”."
            }
        }
    }
    return null
}

/** Serialises reminder edit items for the `"reminders"` config key. */
fun remindersToJson(items: List<ReminderEditItem>): JSONArray {
    val arr = JSONArray()
    items.forEach { item ->
        if (item.text.isBlank()) return@forEach
        val spec = alarmsToJson(listOf(item.schedule)).optJSONObject(0) ?: return@forEach
        spec.put("text", item.text.trim()).put("armed", item.armed)
        if (item.link.isNotBlank()) spec.put("link", item.link.trim())
        if (item.also.isNotEmpty()) {
            spec.put("mainArmed", item.mainArmed)
            val also = JSONArray()
            item.also.forEach { extra ->
                alarmsToJson(listOf(extra.schedule)).optJSONObject(0)
                    ?.let { also.put(it.put("armed", extra.armed)) }
            }
            spec.put("also", also)
        }
        arr.put(spec)
    }
    return arr
}

/** Serialises alarm edit items for the `"alarms"` config key. An "every N days" (or weeks) with no start day
 *  chosen gets [today] as its `from`: a new one counts from the day it is made. */
fun alarmsToJson(items: List<AlarmEditItem>, today: java.time.LocalDate = java.time.LocalDate.now()): JSONArray {
    val arr = JSONArray()
    items.forEach { item ->
        val obj = JSONObject()
        when (item.type) {
            "random" -> obj.put(
                "random",
                JSONObject()
                    .put("from", item.randomFrom.trim()).put("to", item.randomTo.trim())
                    .put("seed", item.randomSeed.trim()).put("each", item.randomEach),
            )
            "interval" -> {
                val v = item.everyValue.toIntOrNull() ?: return@forEach
                if (v <= 0) return@forEach
                when (item.everyUnit) {
                    "days", "weeks" -> {
                        obj.put("every", v)
                        obj.put("unit", item.everyUnit)
                        obj.put("time", item.time.trim())
                        obj.put("from", (com.eumeter.ui.time.isoDayOrNull(item.from) ?: today).toString())
                    }
                    "hours" -> obj.put("every", v * 60)
                    else    -> obj.put("every", v)
                }
            }
            "none"    -> {
                obj.put("none", true)
                if (item.date.isNotBlank()) obj.put("date", item.date.trim())
            }
            "once"    -> {
                obj.put("anchor", item.time.trim())
                obj.put("once", true)
                if (item.date.isNotBlank()) obj.put("date", item.date.trim())
            }
            "weekly"  -> obj.put("anchor",
                ALARM_DAY_KEYS.filter { it in item.weekdays }.joinToString(",") + " " + item.time.trim())
            "monthly" -> obj.put("anchor",
                item.daysOfMonth.sorted().joinToString(",") + " " + item.time.trim())
            else      -> obj.put("anchor", item.time.trim())
        }
        arr.put(obj)
    }
    return arr
}

/** Why [items] cannot be saved as an alarm, or null when they can. An
 *  alarm is a time: a row still blank ("Pick a time") or an interval
 *  without its number would serialise to nothing that rings. */
fun alarmItemsProblem(items: List<AlarmEditItem>): String? {
    if (items.isEmpty()) return "Pick a time."
    items.forEachIndexed { i, s ->
        val which = if (items.size > 1) "Time ${i + 1}" else "The alarm"
        if (s.type == "none") return if (items.size > 1) "$which needs a time." else "Pick a time."
        if (s.type == "interval" && (s.everyValue.toIntOrNull() ?: 0) <= 0) {
            return "$which needs a number in “Every”."
        }
        if (s.type == "random" &&
            (com.eumeter.ui.time.hhmmToMinutes(s.randomFrom) == null || com.eumeter.ui.time.hhmmToMinutes(s.randomTo) == null)
        ) return "$which needs both ends of its window."
    }
    return null
}

/** Why a typed snooze list cannot be saved, or null when it can ("" is no
 *  snooze). Every comma-separated part must be whole minutes above zero:
 *  "ten" or "5 min" used to save as NO snooze while the switch read on, so
 *  the ring screen had nothing to snooze with (walkthrough 2026-11-21). */
fun alarmSnoozeProblem(snooze: String): String? {
    if (snooze.isBlank()) return null
    val parts = snooze.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    return if (parts.isEmpty() || parts.any { (it.toIntOrNull() ?: 0) <= 0 })
        "Snooze takes minutes, like 10 or 5, 10." else null
}

/** The "HH:mm" of the first row that has a time of day — the form-side
 *  twin of alarmFirstTime (config-side); the two must agree, since the
 *  automatic name is derived from one at save and checked with the other. */
fun firstAlarmTime(items: List<AlarmEditItem>): String? = items.firstOrNull { s ->
    s.type != "none" && s.type != "random" && (s.type != "interval" || s.everyUnit == "days" || s.everyUnit == "weeks")
}?.time?.trim()?.ifBlank { null }

package com.eumeter.ui.util

import org.json.JSONArray
import org.json.JSONObject

/**
 * A single configured timer option for a metric panel.
 *
 * @param label    Human-readable label, e.g. "Stopwatch", "5m", "1h 30m"
 * @param targetMs Countdown target duration in ms, or null for a free-running stopwatch
 */
data class TimerOption(val label: String, val targetMs: Long?)

/**
 * Capture options for a DURATION metric. A missing "timers" key means the
 * default (stopwatch); an explicit EMPTY array means "no clocks — typed entry
 * only". Typing a duration in is always available regardless.
 */
fun parseCaptureOptions(config: String?): List<TimerOption> = parseTimerOptions(config)

/** True when countdown capture is enabled at all — with presets or as a
 *  bare marker ({"type":"countdown"} with no minutes = custom-length only). */
fun countdownEnabled(config: String?): Boolean {
    val cfg = try { JSONObject(config ?: "{}") } catch (_: Exception) { JSONObject() }
    val arr = cfg.optJSONArray("timers") ?: return false
    return (0 until arr.length()).any { i ->
        arr.optJSONObject(i)?.optString("type") == "countdown"
    }
}

/**
 * Parses the timer option list from a metric's config JSON string.
 *
 * Supports two formats:
 * - **New**: `{ "timers": [{"type":"stopwatch"}, {"type":"countdown","minutes":5}] }`
 * - **Legacy**: `{ "enableStopwatch": true }` / `{ "enableCountdown": true, "countdownMinutes": 5 }`
 *
 * Returns an empty list when no timer is configured.
 */
fun parseTimerOptions(config: String?): List<TimerOption> {
    val cfg = try { JSONObject(config ?: "{}") } catch (_: Exception) { JSONObject() }

    val arr = cfg.optJSONArray("timers")
    if (arr != null && arr.length() > 0) {
        return (0 until arr.length()).mapNotNull { i ->
            val t = arr.optJSONObject(i) ?: return@mapNotNull null
            val type    = t.optString("type", "stopwatch")
            val minutes = t.optInt("minutes", 0)
            // A countdown with no length is a MARKER (countdown on, custom
            // length only) — it enables the custom chip, not a preset chip.
            if (type == "countdown" && minutes <= 0) return@mapNotNull null
            val label   = timerLabel(type, minutes)
            val targetMs = if (type == "countdown") minutes * 60_000L else null
            TimerOption(label, targetMs)
        }
    }

    // Legacy single-timer fallback
    val options = mutableListOf<TimerOption>()
    if (cfg.optBoolean("enableStopwatch", false)) {
        options.add(TimerOption("Stopwatch", null))
    }
    if (cfg.optBoolean("enableCountdown", false)) {
        val mins = cfg.optInt("countdownMinutes", 5)
        options.add(TimerOption(timerLabel("countdown", mins), mins * 60_000L))
    }
    return options
}

/**
 * Serialises a list of [TimerEditItem]s to a JSON array string suitable for
 * storing under the `"timers"` key in a metric's config object.
 */
fun timerOptionsToJson(items: List<TimerEditItem>): JSONArray {
    val arr = JSONArray()
    items.forEach { item ->
        val obj = JSONObject()
        obj.put("type", item.type)
        if (item.type == "countdown" && item.minutes > 0) obj.put("minutes", item.minutes)
        arr.put(obj)
    }
    return arr
}

/** Human-readable label for a timer type + optional duration in minutes. */
fun timerLabel(type: String, minutes: Int): String = when {
    type != "countdown"                         -> "Stopwatch"
    minutes >= 60 && minutes % 60 == 0         -> "${minutes / 60}h"
    minutes >= 60                              -> "${minutes / 60}h ${minutes % 60}m"
    else                                       -> "${minutes}m"
}

/**
 * Mutable representation of a single timer entry as shown in the edit sheet,
 * used only for UI state (not persisted directly).
 */
data class TimerEditItem(val type: String, val minutes: Int)

/**
 * Converts legacy per-metric config keys (`enableStopwatch`, `enableCountdown`,
 * `countdownMinutes`) to the canonical [TimerEditItem] list, migrating on first
 * open if the new `"timers"` array is absent.
 */
fun parseTimerEditItems(config: String?): List<TimerEditItem> {
    val cfg = try { JSONObject(config ?: "{}") } catch (_: Exception) { JSONObject() }
    val arr = cfg.optJSONArray("timers")
    if (arr != null && arr.length() > 0) {
        return (0 until arr.length()).mapNotNull { i ->
            val t = arr.optJSONObject(i) ?: return@mapNotNull null
            TimerEditItem(t.optString("type", "stopwatch"), t.optInt("minutes", 0))
        }
    }
    val items = mutableListOf<TimerEditItem>()
    if (cfg.optBoolean("enableStopwatch", false)) items.add(TimerEditItem("stopwatch", 0))
    if (cfg.optBoolean("enableCountdown", false)) items.add(TimerEditItem("countdown", cfg.optInt("countdownMinutes", 5)))
    return items
}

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
    val everyUnit  : String = "hours",           // "minutes" | "hours"
    // RANDOM: a seeded draw inside a window (AlarmSpec.Random).
    val randomFrom : String = "08:00",
    val randomTo   : String = "20:00",
    val randomSeed : String = "",
    val randomEach : String = "day",             // "day" | "week" | "month"
)

val ALARM_DAY_KEYS = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")

/** Parses the `alarms` config array ({"anchor": …} / {"every": minutes}, plus the legacy {"time","days"} shape). */
fun parseAlarmEditItems(config: String?): List<AlarmEditItem> {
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
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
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

/** Serialises alarm edit items for the `"alarms"` config key. */
fun alarmsToJson(items: List<AlarmEditItem>): JSONArray {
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

/** The "HH:mm" of the first row that has a time of day — the form-side
 *  twin of alarmFirstTime (config-side); the two must agree, since the
 *  automatic name is derived from one at save and checked with the other. */
fun firstAlarmTime(items: List<AlarmEditItem>): String? = items.firstOrNull { s ->
    s.type != "none" && s.type != "random" && (s.type != "interval" || s.everyUnit == "days" || s.everyUnit == "weeks")
}?.time?.trim()?.ifBlank { null }

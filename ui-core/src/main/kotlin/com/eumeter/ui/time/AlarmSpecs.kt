package com.eumeter.ui.time

import java.util.Calendar
import org.json.JSONArray
import org.json.JSONObject

// The PARSING and SELECTION half of the alarm engine — what an alarm config
// means and when it next rings. Pure Kotlin, so the home panel can render an
// alarm identically on both platforms.
//
// The SCHEDULING half (AlarmEngine itself: AlarmManager, notifications,
// wake-locks) stays in :app. It needs a real Android Context and has no
// desktop equivalent — a desktop alarm would ring through entirely different
// machinery. The split is along that seam deliberately: the panel needs to
// know WHEN the next ring is, not how to make a phone buzz.

/**
 * One scheduled ring, in the app's shared scheduling vocabulary:
 *  - [Anchored]: the same anchor grammar reset periods use — "HH:mm" (daily),
 *    "MON,WED 06:00" (weekdays), "1,15 04:00" (days of month).
 *  - [Interval]: the rolling analogue — rings every N minutes, day-anchored
 *    at local midnight so the pattern is predictable.
 */
sealed class AlarmSpec {
    data class Anchored(val anchor: String) : AlarmSpec()
    /** One-shot: rings at the NEXT occurrence of the time, then the metric
     *  auto-disarms — tap the panel to arm it again for the next day. */
    data class Once(
        val hour: Int, val minute: Int,
        /** The DAY, "YYYY-MM-DD" — a dated one-off fires on that day (or
         *  never, once it has passed); null = the next time the clock
         *  reads hour:minute, the original one-off. */
        val date: String? = null,
    ) : AlarmSpec()
    /** Sub-daily repetition: every N minutes, day-anchored at local midnight. */
    data class Interval(val minutes: Int) : AlarmSpec()
    /** Multi-day repetition: every N days at a time of day ("every 2 days at 08:00");
     *  weeks are expressed as N*7. Phase is epoch-day based, so it's stable. */
    data class IntervalDays(val days: Int, val hour: Int, val minute: Int) : AlarmSpec()

    fun nextAt(now: Long): Long? = when (this) {
        is Anchored -> nextAnchorMs(anchor, now)
        is Once     -> if (date == null) nextAnchorMs("%02d:%02d".format(hour, minute), now) else {
            val day = date
            runCatching {
                val p = day.split("-").map { it.trim().toInt() }
                Calendar.getInstance().apply {
                    clear(); set(p[0], p[1] - 1, p[2], hour, minute, 0)
                }.timeInMillis
            }.getOrNull()?.takeIf { it > now }
        }
        is Interval -> {
            if (minutes <= 0) null else {
                val intervalMs = minutes * 60_000L
                val midnight = Calendar.getInstance().apply {
                    timeInMillis = now
                    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0);      set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                midnight + ((now - midnight) / intervalMs + 1) * intervalMs
            }
        }
        is IntervalDays -> {
            if (days <= 0) null else {
                val cal = Calendar.getInstance().apply {
                    timeInMillis = now
                    set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute)
                    set(Calendar.SECOND, 0);         set(Calendar.MILLISECOND, 0)
                }
                var result: Long? = null
                repeat(days + 1) {
                    val dayNumber = ((cal.timeInMillis + cal.get(Calendar.ZONE_OFFSET) + cal.get(Calendar.DST_OFFSET)) / 86_400_000L)
                    if (result == null && dayNumber % days == 0L && cal.timeInMillis > now) {
                        result = cal.timeInMillis
                    }
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                }
                result
            }
        }
    }
}

/**
 * Parses the `alarms` array from a metric's config JSON.
 * Current format: [{"anchor":"MON,WED 07:30"}, {"anchor":"09:00"}, {"every":90}]
 * Legacy (first alarm build): [{"time":"07:30","days":"MON,WED"}] — converted.
 */
fun parseAlarmSpecs(config: String?): List<AlarmSpec> {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { JSONObject() }
    val arr = cfg.optJSONArray("alarms") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val every = o.optInt("every", -1)
        if (every > 0) {
            val unit = o.optString("unit", "")
            if (unit == "days" || unit == "weeks") {
                val tp = o.optString("time", "08:00").split(":")
                val h = tp.getOrNull(0)?.toIntOrNull() ?: 8
                val m = tp.getOrNull(1)?.toIntOrNull() ?: 0
                return@mapNotNull AlarmSpec.IntervalDays(
                    days = every * (if (unit == "weeks") 7 else 1), hour = h, minute = m,
                )
            }
            return@mapNotNull AlarmSpec.Interval(every)
        }
        if (o.optBoolean("none", false)) return@mapNotNull null
        val anchor = o.optString("anchor", "")
        if (anchor.isNotBlank()) {
            if (o.optBoolean("once", false)) {
                val tp = anchor.split(":")
                val h = tp.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
                val m = tp.getOrNull(1)?.toIntOrNull() ?: 0
                return@mapNotNull AlarmSpec.Once(h, m, o.optString("date", "").ifBlank { null })
            }
            return@mapNotNull AlarmSpec.Anchored(anchor)
        }
        // Legacy shape
        val time = o.optString("time", "")
        if (time.isBlank()) return@mapNotNull null
        val days = o.optString("days", "").trim()
        AlarmSpec.Anchored(if (days.isBlank()) time else "$days $time")
    }
}



/** The home-panel on/off switch: alarms armed unless explicitly switched off. */
fun alarmsOn(config: String?): Boolean =
    runCatching { JSONObject(config ?: "{}").optBoolean("alarmsOn", true) }.getOrDefault(true)

/** Optional message shown on the ring (notification + panel). */
fun alarmMessage(config: String?): String? =
    runCatching { JSONObject(config ?: "{}").optString("alarmMessage", "").ifBlank { null } }.getOrNull()

/** Snooze choices in minutes; empty = snoozing not offered. */
fun alarmSnoozeMinutes(config: String?): List<Int> = runCatching {
    val arr = JSONObject(config ?: "{}").optJSONArray("snoozeMinutes") ?: return emptyList()
    (0 until arr.length()).mapNotNull { arr.optInt(it, -1).takeIf { v -> v > 0 } }
}.getOrDefault(emptyList())

/** The earliest upcoming ring across [specs], strictly after [now]. */
fun nextAlarmAt(specs: List<AlarmSpec>, now: Long = System.currentTimeMillis()): Pair<Long, AlarmSpec>? =
    specs.mapNotNull { spec -> spec.nextAt(now)?.let { it to spec } }.minByOrNull { it.first }

// ── The QUICK alarm (Jim, 2026-09-23) ────────────────────────────────────
//
// The plain alarm is ONE TIME: armed, it rings the next time the clock
// reads it; a tap on the panel arms or disarms; a tap ON THE TIME CHIP
// opens the dial to change the time — set for the next time it hits,
// remembering the last one. The helpers below patch the stored config in
// place (never re-serialise the whole spec — see configWithReminderArmed
// for why) so the chip touches the time and nothing else.

/** The "HH:mm" of the first alarm that has a time of day — what the dial
 *  opens on, and what an unnamed alarm is called after. Null when the
 *  alarm has no time (none set yet, or minute intervals only). */
fun alarmFirstTime(config: String?): String? {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { return null }
    val arr = cfg.optJSONArray("alarms") ?: return null
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        alarmTimeOf(o)?.let { return it }
    }
    return null
}

/** The time-of-day part of one stored alarm object, or null (no time). */
private fun alarmTimeOf(o: JSONObject): String? {
    if (o.optBoolean("none", false)) return null
    if (o.optInt("every", -1) > 0) {
        val unit = o.optString("unit", "")
        return if (unit == "days" || unit == "weeks") o.optString("time", "").ifBlank { null } else null
    }
    val anchor = storedAnchor(o) ?: return null
    val t = anchor.substringAfterLast(' ')
    return if (Regex("^\\d{1,2}:\\d{2}$").matches(t)) t else null
}

/** The anchor of a stored alarm object in the current grammar — the legacy
 *  {"time","days"} shape lifted to "DAYS HH:mm" — or null when it has none. */
private fun storedAnchor(o: JSONObject): String? {
    o.optString("anchor", "").trim().ifBlank { null }?.let { return it }
    val time = o.optString("time", "").trim()
    if (time.isBlank()) return null
    val days = o.optString("days", "").trim()
    return if (days.isBlank()) time else "$days $time"
}

/**
 * The same alarm with its FIRST timed entry set to [time] ("HH:mm") and,
 * when [arm], switched on — the panel hold's write. Only the time part
 * changes: a weekly "MON,WED 07:30" keeps its days, an "every 2 days at"
 * keeps its cadence, a one-off stays a one-off (a DATED one-off keeps its
 * day — the time on that day moves). An alarm with no timed entry yet gets
 * one plain one-off. Returns null when nothing could be set (only minute
 * intervals) or the config does not parse.
 */
fun configWithAlarmTime(config: String?, time: String, arm: Boolean = true): String? {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { return null }
    val t = time.trim()
    if (!Regex("^\\d{2}:\\d{2}$").matches(t)) return null
    val arr = cfg.optJSONArray("alarms") ?: JSONArray().also { cfg.put("alarms", it) }
    var done = false
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        if (alarmTimeOf(o) == null) continue
        if (o.optInt("every", -1) > 0) o.put("time", t)
        else {
            val anchor = storedAnchor(o) ?: ""
            val dayPart = anchor.substringBeforeLast(' ', "")
            o.put("anchor", if (dayPart.isBlank()) t else "$dayPart $t")
            o.remove("time"); o.remove("days")   // legacy shape, now in anchor grammar
        }
        done = true
        break
    }
    if (!done) {
        if ((0 until arr.length()).any { arr.optJSONObject(it)?.optInt("every", -1)?.let { e -> e > 0 } == true }) return null
        // Nothing timed yet (a form saved with "none", or an empty list):
        // the plain one-off, which is what a quick alarm is.
        val fresh = JSONObject().put("anchor", t).put("once", true)
        val noneAt = (0 until arr.length()).firstOrNull { arr.optJSONObject(it)?.optBoolean("none", false) == true }
        if (noneAt != null) arr.put(noneAt, fresh) else arr.put(fresh)
    }
    if (arm) cfg.put("alarmsOn", true)
    return cfg.toString()
}

/** What an alarm left unnamed is called: "Alarm 07:30" (or just "Alarm"). */
fun alarmAutoName(time: String?): String = if (time.isNullOrBlank()) "Alarm" else "Alarm $time"

/** Does [name] look like the automatic name for this alarm's current
 *  time (a " (2)" style dedupe suffix allowed)? Such a name follows the
 *  time when the panel hold changes it, and the panel does not print it
 *  above the big time it merely repeats. */
fun isAutoAlarmName(name: String, config: String?): Boolean =
    isAutoAlarmNameFor(name, alarmFirstTime(config))

/** [isAutoAlarmName] for a known first time (the editor's form state). */
fun isAutoAlarmNameFor(name: String, time: String?): Boolean {
    val auto = alarmAutoName(time)
    return Regex("^" + Regex.escape(auto) + "( \\(\\d+\\))?$").matches(name.trim())
}

/**
 * The little bottom patch after an alarm is armed from its panel (Jim,
 * 2026-09-23: "should have little patch at bottom for alarm activated"):
 * "Rings at 07:30 · in 7 h 32 min", the clock app's confirmation. Beyond
 * today's date the day is named too ("Rings Thu 07:30 · in 1 d 3 h").
 * Null when the alarm has nothing to ring at.
 */
fun alarmSetNotice(config: String?, now: Long = System.currentTimeMillis()): String? {
    val next = nextAlarmAt(parseAlarmSpecs(config), now)?.first ?: return null
    val at = Calendar.getInstance().apply { timeInMillis = next }
    val today = Calendar.getInstance().apply { timeInMillis = now }
    val sameDay = at.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
        at.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
    val hhmm = "%02d:%02d".format(at.get(Calendar.HOUR_OF_DAY), at.get(Calendar.MINUTE))
    val when_ = if (sameDay) "at $hhmm"
                else java.text.SimpleDateFormat("EEE", java.util.Locale.US).format(java.util.Date(next)) + " " + hhmm
    val mins = ((next - now) / 60_000L).coerceAtLeast(0L)
    val d = mins / (24 * 60); val h = (mins % (24 * 60)) / 60; val m = mins % 60
    val gap = when {
        d > 0     -> "$d d $h h"
        h > 0     -> "$h h $m min"
        m > 0     -> "$m min"
        else      -> "under a minute"
    }
    return "Rings $when_ · in $gap"
}

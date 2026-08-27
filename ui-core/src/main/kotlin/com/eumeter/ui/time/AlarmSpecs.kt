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
    data class Once(val hour: Int, val minute: Int) : AlarmSpec()
    /** Sub-daily repetition: every N minutes, day-anchored at local midnight. */
    data class Interval(val minutes: Int) : AlarmSpec()
    /** Multi-day repetition: every N days at a time of day ("every 2 days at 08:00");
     *  weeks are expressed as N*7. Phase is epoch-day based, so it's stable. */
    data class IntervalDays(val days: Int, val hour: Int, val minute: Int) : AlarmSpec()

    fun nextAt(now: Long): Long? = when (this) {
        is Anchored -> nextAnchorMs(anchor, now)
        is Once     -> nextAnchorMs("%02d:%02d".format(hour, minute), now)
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
        val anchor = o.optString("anchor", "")
        if (anchor.isNotBlank()) {
            if (o.optBoolean("once", false)) {
                val tp = anchor.split(":")
                val h = tp.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
                val m = tp.getOrNull(1)?.toIntOrNull() ?: 0
                return@mapNotNull AlarmSpec.Once(h, m)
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

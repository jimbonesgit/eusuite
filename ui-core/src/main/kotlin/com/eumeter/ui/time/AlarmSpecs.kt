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
    /** Sub-daily repetition: every N minutes, one steady chain on the wall clock ([nextIntervalAt]). */
    data class Interval(val minutes: Int) : AlarmSpec()
    /** Multi-day repetition: every N days at a time of day ("every 2 days at 08:00");
     *  weeks are expressed as N*7. Counted from [from] ("YYYY-MM-DD", the stored
     *  `from`): that day and every N days after it, never before it. Null = an alarm
     *  stored before there was a start day, counted from 1970-01-01 as it always
     *  was ([nextIntervalDaysAt]). */
    data class IntervalDays(val days: Int, val hour: Int, val minute: Int, val from: String? = null,
        /** The zone its days and clock are counted in, when that is not this device's (an event's own: FamilyCapture.ReminderSet.here). */
        val zone: String? = null) : AlarmSpec()
    /**
     * A RANDOM moment inside a window, once a day — drawn from a SEED, not
     * from chance, so the draw is the same on every device that holds the
     * same seed and window: two phones that never speak, set to "cold
     * plunge, 08:00–20:00, seed 'bears'", ring at the same minute, and
     * their owners can compare how the day's random moment treated them
     * (Jim, 2026-10-09). [each] is how often the draw moves: "day" (a
     * fresh moment every day, the default), "week" (one moment, the same
     * every day that week), "month".
     */
    data class Random(
        val fromMinute: Int, val toMinute: Int,
        val seed: String = "", val each: String = "day",
    ) : AlarmSpec()

    fun nextAt(now: Long): Long? = when (this) {
        is Random -> nextRandomAt(this, now, DayStart.minuteOfDay)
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
        is Interval -> nextIntervalAt(minutes, now, java.util.TimeZone.getDefault().toZoneId())
        is IntervalDays -> nextIntervalDaysAt(days, hour, minute, isoDayOrNull(from), now, java.util.TimeZone.getTimeZone(zone ?: java.util.TimeZone.getDefault().id).toZoneId())
    }
}

/** "YYYY-MM-DD" as a day, or null when it is blank or not one. */
fun isoDayOrNull(s: String?): java.time.LocalDate? =
    s?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }

/**
 * "EVERY N DAYS" COUNTED FROM A CHOSEN DAY (Jim, 2026-12-14: "let users
 * choose clearly, as long as users have freedom to choose and its
 * transparent. maybe default to from when its made with a 'from' option
 * defaulting to today but settable to custom whatever one likes even in the
 * future"). It rings on [from] and every [days] days after it, at
 * [hour]:[minute]; never before [from], so a start in the future rings
 * nothing until that day.
 *
 * CALENDAR DAYS OF THE DEVICE'S OWN CALENDAR are counted from the stored day,
 * not hours: a clock change between two rings does not move the day, and the
 * phone and the computer derive the same days from the same config in any
 * zone. A time in the hour a clock change skips rings that much later the
 * same day; one in the hour it repeats rings once, the second time round.
 *
 * [from] null is an alarm stored before there was a start day. Those were
 * counted from 1970-01-01 (local days since then, divisible by N), and still
 * are: they ring on exactly the days they did.
 */
fun nextIntervalDaysAt(days: Int, hour: Int, minute: Int, from: java.time.LocalDate?, now: Long, zone: java.time.ZoneId): Long? {
    if (days <= 0) return null
    val origin = from ?: java.time.LocalDate.ofEpochDay(0)
    val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    // the day of the count at or before today (the start itself while it is still ahead)
    var day = intervalDaysCountedFrom(days, origin, today)
    repeat(3) {
        // a time the clock shows twice (the hour a clock change repeats) is the second of the two, as it always was
        val at = day.atStartOfDay().plusHours(hour.toLong()).plusMinutes(minute.toLong()).atZone(zone).withLaterOffsetAtOverlap().toInstant().toEpochMilli()
        if (at > now) return at
        day = day.plusDays(days.toLong())
    }
    return null
}

/**
 * THE DAY AN "EVERY N DAYS" IS IN FACT COUNTED FROM, as of [today]: its start
 * while that is today or ahead, else the most recent day of the count (start
 * + k·N) not after today. For an alarm with no stored start ([from] null, the
 * 1970 count) that is the day an editor shows as "From": counting from it
 * gives exactly the days the alarm already rings on.
 */
fun intervalDaysCountedFrom(days: Int, from: java.time.LocalDate?, today: java.time.LocalDate): java.time.LocalDate {
    val origin = from ?: java.time.LocalDate.ofEpochDay(0)
    if (days <= 0) return origin
    val since = today.toEpochDay() - origin.toEpochDay()
    return if (since <= 0) origin else origin.plusDays(Math.floorDiv(since, days.toLong()) * days)
}

/**
 * "EVERY N MINUTES" AS ONE STEADY CHAIN. The chain is counted on the WALL
 * CLOCK from one fixed moment, local midnight of 1970-01-01, so every step is
 * N minutes after the one before for as long as the alarm lives.
 *
 * Before (to 2026-12-13) the count began again at each local midnight. For an
 * N that divides a day (30 min, 2 h, 6 h) that is the same thing, and those
 * alarms ring exactly when they did: 00:00, 06:00, 12:00, 18:00. For one that
 * does not (7 h, 45 min) the last step of a day was cut short or stretched,
 * and worse, the answer depended on when it was asked: at 22:00 a 7 h alarm's
 * next ring was 04:00, but asked again after midnight it was 07:00, so what a
 * tile announced and what rang could differ, and phone and desktop could
 * derive different firings for the same alarm.
 *
 * Wall-clock steps, so a clock change does not move the pattern: a 6 h alarm
 * still rings at 06:00 on the day the clocks go forward. A step that falls in
 * the hour that does not exist rings that much later, on the far side of the jump; none is
 * ever dropped, and the result is always after [now].
 */
fun nextIntervalAt(minutes: Int, now: Long, zone: java.time.ZoneId): Long? {
    if (minutes <= 0) return null
    val step = minutes * 60_000L
    val origin = java.time.LocalDateTime.of(1970, 1, 1, 0, 0)
    val wallNow = java.time.Duration.between(origin, java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDateTime()).toMillis()
    var k = Math.floorDiv(wallNow, step) + 1
    // In the repeated hour of an autumn change the wall clock runs back: a step may resolve to
    // a moment not after now. Walk on; a handful of steps always passes it.
    repeat(4 + (2 * 3_600_000L / step).toInt()) {
        val at = origin.plus(java.time.Duration.ofMillis(k * step)).atZone(zone).toInstant().toEpochMilli()
        if (at > now) return at
        k++
    }
    return now + step
}

// ── The seeded draw ────────────────────────────────────────────────────────

/** Minutes since midnight of the window's draw for [periodKey] — pure, so
 *  two devices agree. FNV-1a over "seed|key|from|to", finished with a
 *  SplitMix64 mix so neighbouring keys land far apart, then reduced onto
 *  the window. The window is inclusive at both ends. */
fun randomDrawMinute(seed: String, periodKey: String, fromMinute: Int, toMinute: Int): Int {
    val lo = minOf(fromMinute, toMinute).coerceIn(0, 24 * 60 - 1)
    val hi = maxOf(fromMinute, toMinute).coerceIn(0, 24 * 60 - 1)
    val span = (hi - lo + 1).toLong()
    var h = -0x340d631b7bdddcdbL // FNV-1a 64 offset basis
    for (b in "${seed.trim()}|$periodKey|$lo|$hi".toByteArray(Charsets.UTF_8)) {
        h = (h xor (b.toLong() and 0xff)) * 0x100000001b3L
    }
    // SplitMix64 finaliser.
    h = (h xor (h ushr 30)) * -0x40a7b892e31b1a47L
    h = (h xor (h ushr 27)) * -0x6b2fb644ecceee15L
    h = h xor (h ushr 31)
    return lo + ((h ushr 1) % span).toInt()
}

/**
 * THE DAY A CLOCK MOMENT BELONGS TO, as the person counts days: their day
 * turns at [dayStartMinute] (the "day change" setting), so 02:00 with a
 * 04:00 day change is still YESTERDAY's day. Returned as midnight of the
 * calendar date the day is named after. "Oct 1" is one day for everyone —
 * the same name, the same draw — even though one person's Oct 1 runs
 * midnight to midnight and another's 04:00 to 04:00 (Jim, 2026-10-09).
 */
fun dayLabelOf(at: Calendar, dayStartMinute: Int): Calendar {
    // THE RULE ITSELF is the family's, in one place: eu-common FamilyDay (before the day change = the date before).
    val date = com.eumeter.common.FamilyDay.dateOf(at.timeInMillis, at.timeZone.toZoneId(), dayStartMinute)
    val c = (at.clone() as Calendar)
    c.set(date.year, date.monthValue - 1, date.dayOfMonth, 0, 0, 0)
    c.set(Calendar.MILLISECOND, 0)
    return c
}

/** The key the draw is made for: the day's name (see [dayLabelOf]), the
 *  Monday that opens its week, or its month — so [each] decides when the
 *  moment moves. [day] is a day LABEL (midnight of the named date). */
fun randomPeriodKey(day: Calendar, each: String): String {
    val c = day.clone() as Calendar
    return when (each) {
        "week" -> {
            // Back to Monday (ISO week), whatever the locale's first day.
            val back = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7 // MON=0 … SUN=6
            c.add(Calendar.DAY_OF_MONTH, -back)
            "W%04d-%02d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        }
        "month" -> "%04d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
        else -> "%04d-%02d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }
}

/**
 * The first drawn moment strictly after [now]: this day's draw if it is
 * still ahead, otherwise the next day's (and so on — the loop is for leap
 * edges). THE DRAW LANDS INSIDE THE PERSON'S OWN DAY: a day named D runs
 * from D at [dayStartMinute] to D+1 at the same minute, so a drawn clock
 * time before the day change falls on the calendar date AFTER D — still
 * D's day. Two people with the same seed and window draw the same clock
 * minute for "Oct 1"; each rings inside their own Oct 1.
 */
internal fun nextRandomAt(spec: AlarmSpec.Random, now: Long, dayStartMinute: Int): Long? {
    val day = dayLabelOf(Calendar.getInstance().apply { timeInMillis = now }, dayStartMinute)
    repeat(400) {
        val minute = randomDrawMinute(spec.seed, randomPeriodKey(day, spec.each), spec.fromMinute, spec.toMinute)
        val at = (day.clone() as Calendar).apply {
            if (minute < dayStartMinute) add(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, minute / 60); set(Calendar.MINUTE, minute % 60)
        }.timeInMillis
        if (at > now) return at
        day.add(Calendar.DAY_OF_MONTH, 1)
    }
    return null
}

/** "HH:mm" → minutes since midnight, or null. */
internal fun hhmmToMinutes(s: String): Int? {
    val m = Regex("^(\\d{1,2}):(\\d{2})$").find(s.trim()) ?: return null
    val h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toInt()
    if (h !in 0..23 || mi !in 0..59) return null
    return h * 60 + mi
}

/** The stored {"random":{…}} object as a spec, or null when it is not one. */
fun randomSpecOf(o: JSONObject): AlarmSpec.Random? {
    val r = o.optJSONObject("random") ?: return null
    val from = hhmmToMinutes(r.optString("from", "")) ?: return null
    val to = hhmmToMinutes(r.optString("to", "")) ?: return null
    return AlarmSpec.Random(from, to, r.optString("seed", ""), r.optString("each", "day").ifBlank { "day" })
}

/**
 * Parses the `alarms` array from a metric's config JSON.
 * Current format: [{"anchor":"MON,WED 07:30"}, {"anchor":"09:00"}, {"every":90},
 *  {"every":3,"unit":"days"|"weeks","time":"08:00","from":"2026-12-14"}]
 * Legacy (first alarm build): [{"time":"07:30","days":"MON,WED"}] — converted.
 */
fun parseAlarmSpecs(config: String?): List<AlarmSpec> {
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { JSONObject() }
    val arr = cfg.optJSONArray("alarms") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        randomSpecOf(o)?.let { return@mapNotNull it }
        val every = o.optInt("every", -1)
        if (every > 0) {
            val unit = o.optString("unit", "")
            if (unit == "days" || unit == "weeks") {
                val tp = o.optString("time", "08:00").split(":")
                val h = tp.getOrNull(0)?.toIntOrNull() ?: 8
                val m = tp.getOrNull(1)?.toIntOrNull() ?: 0
                return@mapNotNull AlarmSpec.IntervalDays(
                    days = every * (if (unit == "weeks") 7 else 1), hour = h, minute = m,
                    from = isoDayOrNull(o.optString("from", ""))?.toString(),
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
    if (o.has("random")) return null   // a window, not a time of day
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
            // THE DIAL SETS A ONE-TIME ALARM. A plain time with no day part
            // that predates the "once" flag was read as DAILY, so it never
            // disarmed after ringing and was back on the panel the next
            // morning ("one-off alarms should be one-off" — Jim,
            // 2026-10-18). Weekly and monthly anchors keep their repeat.
            if (dayPart.isBlank()) o.put("once", true)
        }
        done = true
        break
    }
    if (!done) {
        if ((0 until arr.length()).any { arr.optJSONObject(it)?.optInt("every", -1)?.let { e -> e > 0 } == true }) return null
        // A random window has no time to move either: the dial does not apply.
        if ((0 until arr.length()).any { arr.optJSONObject(it)?.has("random") == true }) return null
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
/**
 * A quick alarm saved before the "once" flag existed: auto-named
 * ("Alarm HH:mm"), one plain time, no repeat asked for. It was stored as a
 * bare anchor, which the parser reads as daily — so it rang every day and
 * never disarmed. Returns the config with that one entry marked one-time,
 * or null when nothing needs changing.
 */
fun configMarkingLegacyQuickAlarmOnce(name: String, config: String?): String? {
    if (!isAutoAlarmName(name, config)) return null
    val cfg = runCatching { JSONObject(config ?: "{}") }.getOrElse { return null }
    val arr = cfg.optJSONArray("alarms") ?: return null
    if (arr.length() != 1) return null
    val o = arr.optJSONObject(0) ?: return null
    if (o.optBoolean("once", false) || o.optBoolean("none", false) || o.has("random") || o.optInt("every", -1) > 0) return null
    val anchor = o.optString("anchor", "").trim()
    if (!Regex("^\\d{2}:\\d{2}$").matches(anchor)) return null
    o.put("once", true)
    return cfg.toString()
}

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
    // MINUTES ROUNDED UP (2026-12-08, second pass), so the wait and the clock agree: at 23:28:30, 07:00 is
    // 7 h 32 min off by the clock on the wall, and cut off it read 7 h 31 min. Under a minute stays so.
    val mins = if (next - now < 60_000L) 0L else (next - now + 59_999L) / 60_000L
    val d = mins / (24 * 60); val h = (mins % (24 * 60)) / 60; val m = mins % 60
    val gap = when {
        d > 0     -> "$d d $h h"
        h > 0     -> "$h h $m min"
        m > 0     -> "$m min"
        else      -> "under a minute"
    }
    // the clock hidden (EuClock): that it is set, and the day; neither the time nor how long until it
    if (com.eumeter.look.EuClock.hidden) return if (sameDay) "Set for today" else "Set for " + java.text.SimpleDateFormat("EEE", java.util.Locale.US).format(java.util.Date(next))
    return "Rings $when_ · in $gap"
}

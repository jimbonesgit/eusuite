package com.eumeter.common

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * THE FAMILY'S DAY (Jim, 2026-11-22: "follow eumeter custom times,
 * default 4:00-4:00, whenever possible so yes including euweather").
 *
 * A person's day does not turn at midnight: it turns at eumeter's "day
 * change" time (the record's synced `dayChangeTime` setting, 04:00 unless
 * they chose another). So 02:00 on the 21st is still the 20th's day, and
 * "today" runs from 04:00 to 04:00.
 *
 * This is the ONE place that rule lives. eumeter's own time code reads it
 * (ui-core `dayLabelOf`, routines' "today"); the other family apps learn
 * the minute from eumeter's context ([FamilyContext.dayChangeMinute]) and
 * use [DEFAULT_MINUTE] when eumeter is not there.
 *
 * A day is NAMED after the calendar date it starts on. Its name is found
 * from the wall clock ([dateOf]: before the day change = the date before),
 * its span from that date ([startOf] .. [endOf], the next day's start). On
 * the two days a year the clocks move, a day is 23 or 25 hours long; a day
 * change set inside the very hour that is skipped starts at the first
 * moment after it.
 *
 * Never an identity: what a row IS (a reset's uid, a routine's firing slot)
 * stays derived from its own calendar date as before. This is for reading
 * "today".
 */
object FamilyDay {
    /** 04:00, as minutes after midnight: the family's day change when nobody set one. */
    const val DEFAULT_MINUTE = 4 * 60

    /** "HH:mm" as minutes after midnight, or null when it is not a time of day. */
    fun minuteOf(hhmm: String?): Int? {
        val m = Regex("^\\s*(\\d{1,2}):(\\d{2})\\s*$").find(hhmm ?: return null) ?: return null
        val h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toInt()
        return if (h in 0..23 && mi in 0..59) h * 60 + mi else null
    }

    private fun clamp(dayChangeMinute: Int) = dayChangeMinute.coerceIn(0, 24 * 60 - 1)

    /**
     * THE DAY CHANGE THIS APP KNOWS, minutes after midnight: eumeter's own
     * setting inside eumeter (ui-core DayStart keeps it), and in another
     * family app the last thing eumeter said ([FamilyContext.parse] keeps
     * it from every word heard). [DEFAULT_MINUTE] until then, and where
     * eumeter is not installed.
     */
    @Volatile var minute: Int = DEFAULT_MINUTE
        private set

    fun follow(dayChangeMinute: Int) { if (dayChangeMinute in 0 until 24 * 60) minute = dayChangeMinute }

    /**
     * THE DAY THE WEEK BEGINS ON: eumeter's "week start" inside eumeter (ui-core DayStart.setWeekStart says it here),
     * Monday elsewhere. Never the language's (English (United States) begins its week on Sunday).
     */
    @Volatile var weekStart: java.time.DayOfWeek = java.time.DayOfWeek.MONDAY

    /** The day a clock moment belongs to, by its name (the calendar date that day starts on). */
    fun dateOf(local: java.time.LocalDateTime, dayChangeMinute: Int = minute): LocalDate =
        if (local.hour * 60 + local.minute < clamp(dayChangeMinute)) local.toLocalDate().minusDays(1) else local.toLocalDate()

    /** The day [at] belongs to in [zone], by its name. */
    fun dateOf(at: Long, zone: ZoneId, dayChangeMinute: Int = DEFAULT_MINUTE): LocalDate =
        dateOf(Instant.ofEpochMilli(at).atZone(zone).toLocalDateTime(), dayChangeMinute)

    /** The instant the day named [date] starts in [zone]. */
    fun startOf(date: LocalDate, zone: ZoneId, dayChangeMinute: Int = DEFAULT_MINUTE): Long {
        val m = clamp(dayChangeMinute)
        return ZonedDateTime.of(date, LocalTime.of(m / 60, m % 60), zone).toInstant().toEpochMilli()
    }

    /** The instant the day named [date] ends in [zone]: the next day's start (not part of this day). */
    fun endOf(date: LocalDate, zone: ZoneId, dayChangeMinute: Int = DEFAULT_MINUTE): Long =
        startOf(date.plusDays(1), zone, dayChangeMinute)

    /** The day [at] belongs to, as [start, end). */
    fun boundsAt(at: Long, zone: ZoneId, dayChangeMinute: Int = DEFAULT_MINUTE): Pair<Long, Long> {
        val d = dateOf(at, zone, dayChangeMinute)
        return startOf(d, zone, dayChangeMinute) to endOf(d, zone, dayChangeMinute)
    }

    /** Are [a] and [b] in the same day? */
    fun sameDay(a: Long, b: Long, zone: ZoneId, dayChangeMinute: Int = DEFAULT_MINUTE): Boolean =
        dateOf(a, zone, dayChangeMinute) == dateOf(b, zone, dayChangeMinute)
}

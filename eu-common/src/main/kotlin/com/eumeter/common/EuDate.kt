package com.eumeter.common

import java.time.LocalDate
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * THE ONE WAY A FULL DATE IS SHOWN, in every family app (Jim, 2026-11-23:
 * "across all apps preferred default date format should be yyyy/mm/DD,
 * Japanese style, it's the least ambiguous and sorts alphabetically
 * chronologically").
 *
 * A full date (one that names its year) on any screen is "2026/11/23":
 * [date] for the text, [PATTERN] and its companions where a formatter is
 * already built from a pattern (SimpleDateFormat and DateTimeFormatter both
 * read them).
 *
 * DISPLAY ONLY. What is stored, exported, named or synced keeps the form it
 * has ("yyyy-MM-dd" in file names, CSV columns, keys): none of that comes
 * here. A date of THIS year is written the same way: until 2026-12-16 those
 * stayed "3 Mar", which was not what he asked. Only where there is no room (a
 * chart's axis, a tile, the inbox's stamp) the year is left off: [SHORT].
 * Not dates, and so in words: "Today", a weekday, and a day of EVERY year
 * ("the usual on 13 November"). A time beside a date goes through HiddenClock.
 *
 * Plain Kotlin: no Android, no Compose.
 */
object EuDate {
    /** A full date. */
    const val PATTERN = "yyyy/MM/dd"

    /** Where the year has no room: "12/16", month first, as in the full date. */
    const val SHORT = "MM/dd"

    /** A full date behind its short weekday: "Mon 2026/11/23". */
    const val WITH_DAY = "EEE $PATTERN"

    /** A full date behind its weekday in full: "Monday 2026/11/23". */
    const val WITH_LONG_DAY = "EEEE $PATTERN"

    /** The pattern of a full date with a time after it: "yyyy/MM/dd HH:mm". */
    fun withTime(time: String = "HH:mm", date: String = PATTERN): String = "$date $time"

    fun date(year: Int, month: Int, day: Int): String =
        String.format(Locale.ROOT, "%04d/%02d/%02d", year, month, day)

    fun date(d: LocalDate): String = date(d.year, d.monthValue, d.dayOfMonth)

    /** The date of [epochMs] on [zone]'s clock (this device's unless given). */
    fun date(epochMs: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val c = Calendar.getInstance(zone, Locale.ROOT).apply { timeInMillis = epochMs }
        return date(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    /**
     * A date with a time already written ("14:05"): "2026/11/23 14:05", or
     * the date alone while the family hides the clock.
     */
    fun dateTime(epochMs: Long, time: String, zone: TimeZone = TimeZone.getDefault()): String =
        HiddenClock.dateTime(date(epochMs, zone), time, " ")
}

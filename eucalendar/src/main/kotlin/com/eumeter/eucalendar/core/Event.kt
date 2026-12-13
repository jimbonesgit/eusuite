package com.eumeter.eucalendar.core

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * WHEN, as a calendar says it. Three kinds, kept apart on purpose:
 *
 *  - A DATE ([time] null): an all-day event. A date is a date wherever the
 *    person is: 8 December stays 8 December in every zone, never an instant.
 *  - A TIME IN A ZONE ([zone] set; "UTC" for a `…Z` time): one instant
 *    everywhere, shown on the device's clock, with its own zone noted when
 *    that differs.
 *  - A FLOATING TIME ([zone] null): "09:00, wherever I am" — read on
 *    whatever clock the device shows. [tzid] holds the zone's name as a
 *    file wrote it when this device could not place it (the time then floats).
 */
data class EvTime(val date: LocalDate, val time: LocalTime? = null, val zone: String? = null, val tzid: String? = null) {
    val allDay: Boolean get() = time == null
    val floating: Boolean get() = time != null && zone == null

    val local: LocalDateTime get() = LocalDateTime.of(date, time ?: LocalTime.MIDNIGHT)

    /** The zone its clock time is read in: its own, else [device] (a floating time, a date). */
    fun zoneId(device: ZoneId): ZoneId = zone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: device

    /** The instant it names; a date is its first moment on the [device]'s clock. A clock time a zone skips (spring forward) is the first moment after. */
    fun instant(device: ZoneId): Instant = local.atZone(zoneId(device)).toInstant()

    /** This moment later by [d]: whole days on a date; on a clock time, real elapsed time in its own zone. */
    fun plus(d: Duration): EvTime {
        if (allDay) return copy(date = date.plusDays(d.toDays()))
        val z = zone?.let { runCatching { ZoneId.of(it) }.getOrNull() }
        val later = if (z != null) local.atZone(z).plus(d).toLocalDateTime() else local.plus(d)
        return copy(date = later.toLocalDate(), time = later.toLocalTime())
    }

    /** The same kind of moment on [d] (a repeat's next day): the clock time and zone stay. */
    fun onDate(d: LocalDate): EvTime = copy(date = d)

    override fun toString(): String = Ical.value(this) + (zone?.takeIf { it != "UTC" }?.let { "[$it]" } ?: "")
}

/**
 * ONE EVENT of a calendar: eucalendar's own, or one read from a file. The
 * shape is iCalendar's, so a calendar is stored as the .ics it is and goes
 * back out as one.
 */
data class Event(
    val uid: String,
    val summary: String = "",
    val location: String = "",
    val description: String = "",
    val start: EvTime,
    /** As iCalendar has it: the first moment AFTER the event (for an all-day event, the day after its last day). Null: one day, or no length. */
    val end: EvTime? = null,
    /** How it repeats, when eucalendar reads the rule; [rruleRaw] is the rule as the file wrote it (kept when not read). */
    val rrule: Rrule? = null,
    val rruleRaw: String? = null,
    val exdates: List<EvTime> = emptyList(),
    val rdates: List<EvTime> = emptyList(),
    /** Set on a CHANGED OCCURRENCE of a repeating event: the start that occurrence had. It shares the uid of the event it changes. */
    val recurrenceId: EvTime? = null,
    /** TENTATIVE, CONFIRMED, CANCELLED, or "". */
    val status: String = "",
    /** Minutes before the start a reminder is wanted; null for none. */
    val reminderMin: Int? = null,
    /** Lines eucalendar does not read (other properties, nested components), kept as they were and written back. */
    val extra: List<String> = emptyList(),
) {
    val allDay: Boolean get() = start.allDay
    val cancelled: Boolean get() = status == "CANCELLED"
    val repeats: Boolean get() = rrule != null || rdates.isNotEmpty()
    /** It repeats in a way eucalendar does not read: shown once, the rule kept for export. */
    val repeatNotRead: Boolean get() = rrule == null && rruleRaw != null

    /** The end to reckon with: the given one, else the day after (a date) or the start itself (a clock time). */
    val endOrDefault: EvTime get() = end ?: if (allDay) start.copy(date = start.date.plusDays(1)) else start

    /** What tells this row from every other in its calendar: the uid, and for a changed occurrence which one. */
    val key: String get() = uid + (recurrenceId?.let { "|" + Ical.value(it) } ?: "")
}

/** A weekday of a rule, with its ordinal: 0 = every one, 2 = the second, -1 = the last (in the month or year). */
data class WeekdayNum(val ordinal: Int, val day: DayOfWeek)

enum class Freq { DAILY, WEEKLY, MONTHLY, YEARLY }

/**
 * HOW AN EVENT REPEATS (RRULE). The parts read: FREQ (daily, weekly,
 * monthly, yearly), INTERVAL, COUNT, UNTIL, BYDAY (with ordinals: 2TU, -1FR),
 * BYMONTHDAY (-1 = the last day), BYMONTH, BYSETPOS (Outlook's "last
 * weekday of the month") and WKST. A rule with any other part (BYHOUR,
 * BYWEEKNO, BYYEARDAY, a frequency under a day) is NOT read: [parse] gives
 * null, the event shows once, and the rule is kept as written.
 */
data class Rrule(
    val freq: Freq,
    val interval: Int = 1,
    val count: Int? = null,
    val until: EvTime? = null,
    val byDay: List<WeekdayNum> = emptyList(),
    val byMonthDay: List<Int> = emptyList(),
    val byMonth: List<Int> = emptyList(),
    val bySetPos: List<Int> = emptyList(),
    val wkst: DayOfWeek = DayOfWeek.MONDAY,
) {
    fun format(): String = buildList {
        add("FREQ=${freq.name}")
        if (interval != 1) add("INTERVAL=$interval")
        count?.let { add("COUNT=$it") }
        until?.let { add("UNTIL=" + Ical.value(it)) }
        if (byMonth.isNotEmpty()) add("BYMONTH=" + byMonth.joinToString(","))
        if (byMonthDay.isNotEmpty()) add("BYMONTHDAY=" + byMonthDay.joinToString(","))
        if (byDay.isNotEmpty()) add("BYDAY=" + byDay.joinToString(",") { (if (it.ordinal != 0) it.ordinal.toString() else "") + CODES.getValue(it.day) })
        if (bySetPos.isNotEmpty()) add("BYSETPOS=" + bySetPos.joinToString(","))
        if (wkst != DayOfWeek.MONDAY) add("WKST=" + CODES.getValue(wkst))
    }.joinToString(";")

    companion object {
        val CODES: Map<DayOfWeek, String> = mapOf(
            DayOfWeek.MONDAY to "MO", DayOfWeek.TUESDAY to "TU", DayOfWeek.WEDNESDAY to "WE", DayOfWeek.THURSDAY to "TH",
            DayOfWeek.FRIDAY to "FR", DayOfWeek.SATURDAY to "SA", DayOfWeek.SUNDAY to "SU",
        )
        private val DAYS: Map<String, DayOfWeek> = CODES.entries.associate { it.value to it.key }

        /** The rule in [value] ("FREQ=WEEKLY;BYDAY=MO,WE"); null when it is malformed or uses a part eucalendar does not read. */
        fun parse(value: String): Rrule? = runCatching {
            val parts = LinkedHashMap<String, String>()
            for (p in value.trim().removePrefix("RRULE:").split(';')) {
                if (p.isBlank()) continue
                val eq = p.indexOf('=')
                if (eq <= 0) return null
                parts[p.substring(0, eq).trim().uppercase()] = p.substring(eq + 1).trim()
            }
            val freq = Freq.entries.firstOrNull { it.name == parts["FREQ"]?.uppercase() } ?: return null
            if (parts.keys.any { it !in READ }) return null
            fun ints(k: String, ok: (Int) -> Boolean): List<Int>? =
                parts[k]?.split(',')?.map { it.trim().toIntOrNull()?.takeIf(ok) ?: return null }
            val byDay = parts["BYDAY"]?.split(',')?.map { d ->
                val m = Regex("^([+-]?\\d{1,2})?(MO|TU|WE|TH|FR|SA|SU)$").find(d.trim().uppercase()) ?: return null
                WeekdayNum(m.groupValues[1].ifEmpty { "0" }.toInt(), DAYS.getValue(m.groupValues[2]))
            }.orEmpty()
            // an ordinal weekday only means something inside a month or a year
            if (byDay.any { it.ordinal != 0 } && freq != Freq.MONTHLY && freq != Freq.YEARLY) return null
            val setPos = if ("BYSETPOS" in parts) (ints("BYSETPOS") { it != 0 && it in -366..366 } ?: return null) else emptyList()
            if (setPos.isNotEmpty() && freq != Freq.MONTHLY && freq != Freq.YEARLY) return null
            Rrule(
                freq = freq,
                interval = parts["INTERVAL"]?.let { it.toIntOrNull()?.takeIf { n -> n >= 1 } ?: return null } ?: 1,
                count = parts["COUNT"]?.let { it.toIntOrNull()?.takeIf { n -> n >= 1 } ?: return null },
                until = parts["UNTIL"]?.let { Ical.time(it) ?: return null },
                byDay = byDay,
                byMonthDay = if ("BYMONTHDAY" in parts) (ints("BYMONTHDAY") { it != 0 && it in -31..31 } ?: return null) else emptyList(),
                byMonth = if ("BYMONTH" in parts) (ints("BYMONTH") { it in 1..12 } ?: return null) else emptyList(),
                bySetPos = setPos,
                wkst = parts["WKST"]?.let { DAYS[it.uppercase()] ?: return null } ?: DayOfWeek.MONDAY,
            )
        }.getOrNull()

        private val READ = setOf("FREQ", "INTERVAL", "COUNT", "UNTIL", "BYDAY", "BYMONTHDAY", "BYMONTH", "BYSETPOS", "WKST")
    }
}

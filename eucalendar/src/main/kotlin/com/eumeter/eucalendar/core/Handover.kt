package com.eumeter.eucalendar.core

import com.eumeter.common.FamilyCalendar
import com.eumeter.common.FamilyCapture
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * AN EVENT WITH A REMINDER REMINDS (Jim's rule of 2026-12-14 stands: eucalendar shows no notification of its own;
 * eumeter reminds). Every own event that has a reminder is handed to eumeter as one reminder with the event's link,
 * all of them together as one set (eu-common FamilyCapture.KIND_SET): a changed event's reminder is replaced, a
 * deleted event's withdrawn, with no button.
 *
 * WHEN IT REMINDS, in a reminders tile's own grammar: every coming time of the event.
 *  - every N days or weeks, or every month on its day, with no end: one repeating reminder, for good. A day taken
 *    out or changed is told apart: single times up to it, and the repeat from there on;
 *  - anything else (one day; yearly; one that ends; the last Friday of the month): each of its times in the coming
 *    year, and its next one however far ahead. Handed again at every start and save, and whenever eumeter asks
 *    (after a ring, a journey, once a day: FamilyCapture.OP_WANTED), so later times follow by themselves.
 *
 * Plain Kotlin, tested on the JVM (HandoverTest).
 */
object Handover {
    private const val YEAR = 366L
    /** How far ahead an event with nothing in the coming year is looked for (days): a leap day's birthday, a date set years ahead. */
    private const val FAR = 20 * 366L

    /** The reminders of [calendars] (own ones: id to its events) as they stand at [now]. */
    fun items(calendars: List<Pair<String, List<Event>>>, now: Long, zone: ZoneId): List<JSONObject> =
        calendars.flatMap { (cal, events) ->
            val byUid = events.groupBy { it.uid }
            events.filter { it.recurrenceId == null && it.reminderMin != null && !it.cancelled }.mapNotNull { e -> item(cal, byUid.getValue(e.uid), e, now, zone) }
        }

    private fun item(cal: String, events: List<Event>, e: Event, now: Long, zone: ZoneId): JSONObject? {
        val min = e.reminderMin ?: return null
        val title = e.summary.ifBlank { "Event" }
        val own = starts(events, e, now + min * 60_000L, zone); val next = own.firstOrNull() ?: return null
        val words = if (e.allDay) title else title + " · " + Agenda.clock(next, zone)
        val link = FamilyCalendar.eventLink(cal, e.uid, title).format()
        val tz = java.util.TimeZone.getTimeZone(zone)
        // single times up to the last day taken out or changed, and the repeat from there on; no repeat: a year of them
        val every = steady(events, e, min, now, zone)
        val alone = if (every == null) own else own.filter { it !in every.second }
        val times = alone.map { FamilyCapture.onceAt(it - min * 60_000L, tz) } + every?.first.orEmpty()
        return FamilyCapture.setItem(words, link, times, stands(cal, events, e))
    }

    /**
     * The event as far as its reminder goes, as it stands: the same until the person changes when or whether it
     * reminds, or its name. Its coming times moving on by themselves do not change it.
     */
    private fun stands(cal: String, events: List<Event>, e: Event): String = hash(listOf(cal, e.uid, e.summary, e.reminderMin, said(e.start), e.rrule?.format(), e.rdates.map(::said), e.exdates.map(::said),
        events.filter { it.uid == e.uid && it.recurrenceId != null }.map { listOf(said(it.recurrenceId!!), said(it.start), it.status) }).toString())

    private fun said(t: EvTime) = "${t.date} ${t.time} ${t.zone}"

    private fun hash(s: String) = java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    /** The moments [e] reminds at from [now] on, a year of them: [min] minutes before each coming start. */
    internal fun coming(events: List<Event>, e: Event, min: Int, now: Long, zone: ZoneId): List<Long> = starts(events, e, now + min * 60_000L, zone).map { it - min * 60_000L }

    /** The starts of [e] from [after] on: those of the coming year, or the next one when it is further off. */
    private fun starts(events: List<Event>, e: Event, after: Long, zone: ZoneId): List<Long> {
        val from = Instant.ofEpochMilli(after).atZone(zone).toLocalDate().minusDays(1)
        val year = Occurrences.between(events, from, from.plusDays(YEAR + 1), zone, 0).map { it.startMs }.filter { it >= after }.distinct().sorted()
        return year.ifEmpty { listOfNotNull(Occurrences.nextStart(events, e, after, zone, FAR)?.startMs) }
    }

    /**
     * [e] as a repeating reminder of eumeter's, and which of its coming starts that repeat rings for; null when it
     * is none eumeter knows. Where a day was taken out or changed the repeat begins after the last such day.
     */
    internal fun steady(events: List<Event>, e: Event, min: Int, now: Long, zone: ZoneId): Pair<List<JSONObject>, Set<Long>>? {
        val r = e.rrule ?: return null
        if (r.count != null || r.until != null) return null
        if (r.byMonth.isNotEmpty() || r.byMonthDay.isNotEmpty() || r.bySetPos.isNotEmpty() || r.byDay.any { it.ordinal != 0 }) return null
        // its clock must be this device's: a repeating reminder counts this device's days
        if (e.start.zoneId(zone) != zone) return null
        val after = now + min * 60_000L; val today = Instant.ofEpochMilli(after).atZone(zone).toLocalDate()
        val odd = (e.exdates + e.rdates + events.mapNotNull { it.recurrenceId }).map { if (it.allDay) it.date else it.instant(zone).atZone(e.start.zoneId(zone)).toLocalDate() }.filter { it >= today }.maxOrNull()
        val first = maxOf(e.start.date, odd?.plusDays(1) ?: e.start.date)
        fun remind(day: LocalDate) = Instant.ofEpochMilli(e.start.copy(date = day).instant(zone).toEpochMilli() - min * 60_000L).atZone(zone)
        /** The first day of the count that starts at [day], every [n] days, not before [first]. */
        fun from(day: LocalDate, n: Long): LocalDate = if (day >= first) day else day.plusDays((first.toEpochDay() - day.toEpochDay() + n - 1) / n * n)
        val times = when (r.freq) {
            Freq.DAILY, Freq.WEEKLY -> {
                val week = e.start.date.with(TemporalAdjusters.previousOrSame(r.wkst)); val n = r.interval * (if (r.freq == Freq.WEEKLY) 7L else 1L)
                val days = if (r.freq == Freq.DAILY) { if (r.byDay.isEmpty()) listOf(e.start.date) else return null }
                    else r.byDay.map { it.day }.ifEmpty { listOf(e.start.date.dayOfWeek) }.distinct().map { week.with(TemporalAdjusters.nextOrSame(it)) }
                days.map { from(it, n) }.sorted().map { day ->
                    val at = remind(day)
                    FamilyCapture.everyFrom(r.interval, if (r.freq == Freq.DAILY) "days" else "weeks", "%02d:%02d".format(at.hour, at.minute), at.toLocalDate().toString())
                }
            }
            Freq.MONTHLY -> {
                // eumeter's "every month on day N" has no first day and takes a short month's last day: only where neither shows
                val d = e.start.date.dayOfMonth
                if (r.interval != 1 || r.byDay.isNotEmpty() || odd != null || d > 28) return null
                val day = generateSequence(java.time.YearMonth.from(today)) { it.plusMonths(1) }.map { it.atDay(d) }.first { e.start.copy(date = it).instant(zone).toEpochMilli() >= after }
                if (day < e.start.date) return null
                val at = remind(day)
                if (java.time.temporal.ChronoUnit.DAYS.between(at.toLocalDate(), day) >= d) return null   // it falls in the month before
                listOf(FamilyCapture.everyMonth(at.dayOfMonth, "%02d:%02d".format(at.hour, at.minute)))
            }
            else -> return null
        }
        val rule = e.copy(exdates = emptyList(), rdates = emptyList())
        return times to Occurrences.between(listOf(rule), minOf(first, today.minusDays(1)), today.plusDays(YEAR + 1), zone, 0)
            .filter { Instant.ofEpochMilli(it.startMs).atZone(zone).toLocalDate() >= first }.map { it.startMs }.toSet()
    }
}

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
 * WHEN IT REMINDS, in a reminders tile's own grammar:
 *  - an event that repeats every N days or weeks with no end and no day taken out or changed is one repeating
 *    reminder ("every N days/weeks at this time, from this day"), one time for each weekday it falls on;
 *  - any other event (one day; monthly, yearly; one that ends; one with a day deleted or changed) is reminded at
 *    each of its coming times as eucalendar itself works them out ([Occurrences.nextStart]), a year ahead and
 *    [MOST] at most. The set is handed again whenever eucalendar starts or an event is saved, so later times follow.
 *
 * Plain Kotlin, tested on the JVM (HandoverTest).
 */
object Handover {
    const val MOST = 24
    private const val YEAR_MS = 366 * 86_400_000L

    /** The reminders of [calendars] (own ones: id to its events) as they stand at [now]. */
    fun items(calendars: List<Pair<String, List<Event>>>, now: Long, zone: ZoneId): List<JSONObject> =
        calendars.flatMap { (cal, events) ->
            events.filter { it.recurrenceId == null && it.reminderMin != null && !it.cancelled }.mapNotNull { e -> item(cal, events, e, now, zone) }
        }

    private fun item(cal: String, events: List<Event>, e: Event, now: Long, zone: ZoneId): JSONObject? {
        val min = e.reminderMin ?: return null
        val title = e.summary.ifBlank { "Event" }
        val next = Occurrences.nextStart(events, e, now + min * 60_000L, zone)?.startMs ?: return null
        val words = if (e.allDay) title else title + " · " + Agenda.clock(next, zone)
        val link = FamilyCalendar.eventLink(cal, e.uid, title).format()
        val tz = java.util.TimeZone.getTimeZone(zone)
        val times = steady(events, e, min, zone) ?: coming(events, e, min, now, zone).map { FamilyCapture.onceAt(it, tz) }
        return FamilyCapture.setItem(words, link, times, stands(cal, events, e))
    }

    /**
     * The event as far as its reminder goes, as it stands: the same until the person changes when or whether it
     * reminds, or its name. Its coming times moving on by themselves do not change it.
     */
    private fun stands(cal: String, events: List<Event>, e: Event): String = hash(listOf(cal, e.uid, e.summary, e.reminderMin, said(e.start), e.rrule?.format(), e.rdates.map(::said), e.exdates.map(::said),
        events.filter { it.uid == e.uid && it.recurrenceId != null }.map { listOf(said(it.recurrenceId!!), said(it.start), it.status) }).toString())

    private fun said(t: EvTime) = "${t.date} ${t.time} ${t.zone}"

    private fun hash(s: String) = java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    /** The moments [e] reminds at from [now] on: [min] minutes before each coming start. */
    internal fun coming(events: List<Event>, e: Event, min: Int, now: Long, zone: ZoneId): List<Long> {
        val out = ArrayList<Long>()
        var after = now + min * 60_000L
        while (out.size < MOST) {
            val next = Occurrences.nextStart(events, e, after, zone) ?: break
            if (out.isNotEmpty() && next.startMs > now + YEAR_MS) break
            out += next.startMs - min * 60_000L
            after = next.startMs + 1
        }
        return out
    }

    /** [e] as a repeating reminder, when it repeats every N days or weeks for good with nothing taken out; else null. */
    internal fun steady(events: List<Event>, e: Event, min: Int, zone: ZoneId): List<JSONObject>? {
        val r = e.rrule ?: return null
        if (r.count != null || r.until != null || e.rdates.isNotEmpty() || e.exdates.isNotEmpty()) return null
        if (events.any { it.uid == e.uid && it.recurrenceId != null }) return null
        if (r.byMonth.isNotEmpty() || r.byMonthDay.isNotEmpty() || r.bySetPos.isNotEmpty() || r.byDay.any { it.ordinal != 0 }) return null
        // its clock must be this device's: a repeating reminder counts this device's days
        if (e.start.zoneId(zone) != zone) return null
        val firsts: List<LocalDate> = when (r.freq) {
            Freq.DAILY -> if (r.byDay.isEmpty()) listOf(e.start.date) else return null
            Freq.WEEKLY -> {
                val week = e.start.date.with(TemporalAdjusters.previousOrSame(r.wkst))
                r.byDay.map { it.day }.ifEmpty { listOf(e.start.date.dayOfWeek) }.distinct().map { d ->
                    val day = week.with(TemporalAdjusters.nextOrSame(d))
                    if (day < e.start.date) day.plusWeeks(r.interval.toLong()) else day
                }.sorted()
            }
            else -> return null
        }
        return firsts.map { day ->
            val at = Instant.ofEpochMilli(e.start.copy(date = day).instant(zone).toEpochMilli() - min * 60_000L).atZone(zone)
            FamilyCapture.everyFrom(r.interval, if (r.freq == Freq.DAILY) "days" else "weeks", "%02d:%02d".format(at.hour, at.minute), at.toLocalDate().toString())
        }
    }

    /** What stands for a whole set, to see whether it changed since it was last handed. */
    fun mark(items: List<JSONObject>): String = items.map(FamilyCapture.ReminderSet::same).sorted().joinToString("\n").let { if (it.isEmpty()) "" else hash(it) }
}

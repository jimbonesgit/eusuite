package com.eumeter.eucalendar.core

import com.eumeter.common.FamilyDay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * A DAY DRAWN AS A COLUMN OF HOURS (the week page and the day page; Jim,
 * 2026-12-21: "'saturday night' goes until 4am sunday … where/how things are
 * shown should reflect this"). The column is THE PERSON'S DAY, from its start
 * to the next day's start (04:00 to 04:00 when the day ends at 04:00), so a
 * late night is one unbroken block under the evening it belongs to.
 *
 * Laid out by REAL ELAPSED TIME, never by a clock face: an hour of the
 * column is an hour that passes. So the night the clocks go forward is a
 * column of 23 hours with no 02:00, and the night they go back one of 25
 * with 02:00 twice: drawn as they are lived.
 *
 * THE SCALE SAYS THE REAL CLOCK ([ticks]: … 23, 00, 01, 02, 03) and marks
 * where the clock's date turns ([Tick.turnsTo]: "Sun" at 00:00), so a
 * flight at 01:00 cannot be read as the evening's date.
 *
 * Plain Kotlin, tested on the JVM (HoursTest); the screens (shared/Hours
 * screens) only draw what this says.
 */
object Hours {
    const val HOUR_MS = 3_600_000L
    /** A thing with no length (a reminder, an alarm) or a very short one is given this much of the column, so it can be read and pressed. */
    const val LEAST_MS = 30 * 60_000L
    /** A press on an empty part of the column lands on the half hour under it. */
    const val SLOT_MIN = 30

    /** One line of the hour scale. */
    data class Tick(
        val ms: Long,
        /** As the clock reads there: "23", "00"; with its minutes where the hour is not whole ("04:30", a day that ends on the half hour). */
        val label: String,
        /** The calendar date that begins at this line, when the clock's date turns here (midnight inside the column); else null. */
        val turnsTo: LocalDate? = null,
    )

    /** The person's day [day] as instants: [start, end). */
    fun bounds(day: LocalDate, zone: ZoneId, dayEnd: Int): Pair<Long, Long> =
        FamilyDay.startOf(day, zone, dayEnd) to FamilyDay.endOf(day, zone, dayEnd)

    /**
     * The hour lines of [day]'s column, first to last: its start, then every whole hour of the wall clock that
     * passes before it ends. 24 of them on an ordinary day, 23 or 25 on the nights the clocks move.
     */
    fun ticks(day: LocalDate, zone: ZoneId, dayEnd: Int): List<Tick> {
        val (start, end) = bounds(day, zone, dayEnd)
        val out = ArrayList<Tick>(25)
        var at = Instant.ofEpochMilli(start).atZone(zone)
        var date = at.toLocalDate()
        var first = true
        while (at.toInstant().toEpochMilli() < end) {
            val label = if (at.minute == 0) "%02d".format(at.hour) else "%02d:%02d".format(at.hour, at.minute)
            val turned = !first && at.toLocalDate() != date
            out += Tick(at.toInstant().toEpochMilli(), label, if (turned) at.toLocalDate() else null)
            date = at.toLocalDate(); first = false
            // the next whole hour that passes (on the instant line: over a clock change it is still one hour on)
            at = at.truncatedTo(ChronoUnit.HOURS).plusHours(1)
        }
        return out
    }

    /** One row's place in a day's column. */
    data class Block(
        val row: Shown,
        /** Where it is drawn from and to, inside the day: never before its start nor past its end, and never shorter than [LEAST_MS]. */
        val fromMs: Long,
        val toMs: Long,
        /** Which of [lanes] side-by-side places it takes (0 = the first), among the rows it overlaps. */
        val lane: Int,
        val lanes: Int,
        /** It began before this day / goes on after it: the block runs to the column's edge. */
        val before: Boolean,
        val after: Boolean,
    )

    /** The rows of [day] that fill it like an all-day one, in the day's order: the strip on top of the column. */
    fun allDay(rows: List<Shown>, day: LocalDate): List<Shown> =
        Agenda.day(rows, day).filter { it.allDay || (it.firstDay < day && it.lastDay > day) }

    /**
     * The timed rows of [day], each cut to the day and given a place side by side with the ones it overlaps: rows
     * that touch in time (as drawn) form a group, each takes the first free lane, and all of a group are as wide
     * as the group needs.
     */
    fun blocks(rows: List<Shown>, day: LocalDate, zone: ZoneId, dayEnd: Int): List<Block> {
        val (start, end) = bounds(day, zone, dayEnd)
        val whole = allDay(rows, day).toSet()
        val cut = Agenda.day(rows, day).filter { it !in whole && !it.allDay }.mapNotNull { s ->
            val a = s.startMs.coerceAtLeast(start)
            if (a >= end) return@mapNotNull null
            var b = s.endMs.coerceAtMost(end).coerceAtLeast(a)
            if (b - a < LEAST_MS) b = (a + LEAST_MS).coerceAtMost(end)
            // a moment in the day's last half hour is drawn up from the day's end, not squeezed to nothing
            val from = if (b - a < LEAST_MS) (b - LEAST_MS).coerceAtLeast(start) else a
            Triple(s, from, b)
        }.sortedWith(compareBy({ it.second }, { -(it.third - it.second) }, { it.first.order }))
        val out = ArrayList<Block>(cut.size)
        var group = ArrayList<Triple<Shown, Long, Long>>()
        var groupEnd = Long.MIN_VALUE
        fun close() {
            if (group.isEmpty()) return
            val laneEnds = ArrayList<Long>()
            val lanes = IntArray(group.size)
            group.forEachIndexed { i, (_, a, b) ->
                val free = laneEnds.indexOfFirst { it <= a }
                if (free >= 0) { lanes[i] = free; laneEnds[free] = b } else { lanes[i] = laneEnds.size; laneEnds += b }
            }
            group.forEachIndexed { i, (s, a, b) -> out += Block(s, a, b, lanes[i], laneEnds.size, before = s.startMs < start, after = s.endMs > end) }
            group = ArrayList()
        }
        for (t in cut) {
            if (t.second >= groupEnd) close()
            group += t
            groupEnd = maxOf(groupEnd, t.third)
        }
        close()
        return out
    }

    /**
     * The half hour of the clock under a press at [ms] in [day]'s column: the calendar date and the time a new
     * event there is written with (01:00 in Saturday's column is Sunday 01:00).
     */
    fun slotAt(ms: Long, day: LocalDate, zone: ZoneId, dayEnd: Int): Pair<LocalDate, LocalTime> {
        val (start, end) = bounds(day, zone, dayEnd)
        val at = Instant.ofEpochMilli(ms.coerceIn(start, end - 1)).atZone(zone)
        val t = LocalTime.of(at.hour, at.minute / SLOT_MIN * SLOT_MIN)
        // a day that starts off the half hour (04:10): the first slot is the day's own start, never a time before it
        val slot = at.toLocalDate().atTime(t).atZone(zone)
        return if (slot.toInstant().toEpochMilli() < start) Instant.ofEpochMilli(start).atZone(zone).let { it.toLocalDate() to it.toLocalTime().withSecond(0).withNano(0) }
        else at.toLocalDate() to t
    }

    /** The seven days of the week [day] is in, when weeks start on [weekStart]. */
    fun weekOf(day: LocalDate, weekStart: java.time.DayOfWeek): List<LocalDate> {
        val first = day.minusDays(((day.dayOfWeek.value - weekStart.value + 7) % 7).toLong())
        return (0L until 7L).map { first.plusDays(it) }
    }
}

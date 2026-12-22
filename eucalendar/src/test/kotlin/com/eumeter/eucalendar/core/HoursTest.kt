package com.eumeter.eucalendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * A DAY AS A COLUMN OF HOURS (core Hours) and the editor's date that follows its time (EditWhen). The column is
 * the person's day; its scale is the real clock; a clock-change night is as long as it is. Made-up events only.
 * 2026-12-26 is a Saturday.
 */
class HoursTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val berlin = ZoneId.of("Europe/Berlin")
    private val four = 4 * 60
    private val sat = LocalDate.parse("2026-12-26")
    private val sun = LocalDate.parse("2026-12-27")
    private fun d(s: String) = LocalDate.parse(s)
    private fun at(date: String, time: String, zone: String? = "Europe/Paris") = EvTime(d(date), LocalTime.parse(time), zone, zone?.takeIf { it != "UTC" })
    private fun ms(s: String) = Instant.parse(s).toEpochMilli()
    private val mine = Shelf.Cal("own-1", "Mine", Shelf.Kind.OWN, 0)
    private fun rows(events: List<Event>, from: LocalDate, to: LocalDate, dayEnd: Int, zone: ZoneId = paris) =
        Agenda.of(mine, 0, Occurrences.between(events, from, to, zone, dayEnd), zone)

    @Test fun theScaleRunsFromTheDaysStartToTheNextAndSaysWhereTheDateTurns() {
        val t = Hours.ticks(sat, paris, four)
        assertEquals(24, t.size)
        assertEquals(listOf("04", "05", "06"), t.take(3).map { it.label })
        assertEquals(listOf("22", "23", "00", "01", "02", "03"), t.takeLast(6).map { it.label })
        // the clock's date turns at 00:00, and only there
        assertEquals(listOf(20), t.indices.filter { t[it].turnsTo != null })
        assertEquals(sun, t[20].turnsTo)
        assertEquals(ms("2026-12-26T03:00:00Z"), t.first().ms)
        assertEquals(Hours.bounds(sat, paris, four).second, t.last().ms + Hours.HOUR_MS)
        // midnight to midnight: 00 to 23, and no turn inside it
        val plain = Hours.ticks(sat, paris, 0)
        assertEquals((0..23).map { "%02d".format(it) }, plain.map { it.label })
        assertTrue(plain.all { it.turnsTo == null })
        // a day that ends on the half hour starts its scale there, then goes by whole hours
        assertEquals(listOf("04:30", "05", "06"), Hours.ticks(sat, paris, four + 30).take(3).map { it.label })
        // 04:30, then 05 … 04: twenty-five lines over the same twenty-four hours
        assertEquals(25, Hours.ticks(sat, paris, four + 30).size)
        assertEquals("04", Hours.ticks(sat, paris, four + 30).last().label)
    }

    @Test fun theNightsTheClocksMoveAreDrawnAsLongAsTheyAre() {
        // spring: no 02:00 on Sunday 2026-03-29; Saturday's column is 23 hours
        val spring = Hours.ticks(d("2026-03-28"), berlin, four)
        assertEquals(23, spring.size)
        assertEquals(listOf("23", "00", "01", "03"), spring.takeLast(4).map { it.label })
        assertTrue(spring.zipWithNext().all { (a, b) -> b.ms - a.ms == Hours.HOUR_MS })
        // autumn: 02:00 twice on Sunday 2026-10-25; Saturday's column is 25 hours
        val autumn = Hours.ticks(d("2026-10-24"), berlin, four)
        assertEquals(25, autumn.size)
        assertEquals(listOf("00", "01", "02", "02", "03"), autumn.takeLast(5).map { it.label })
        assertTrue(autumn.zipWithNext().all { (a, b) -> b.ms - a.ms == Hours.HOUR_MS })
        assertEquals(1, autumn.count { it.turnsTo != null })
        // an event in the second 02:30 stands an hour below one in the first
        val first = Event("a", "First 02:30", start = EvTime(d("2026-10-25"), LocalTime.of(0, 30), "UTC"))
        val second = Event("b", "Second 02:30", start = EvTime(d("2026-10-25"), LocalTime.of(1, 30), "UTC"))
        val b = Hours.blocks(rows(listOf(first, second), d("2026-10-24"), d("2026-10-24"), four, berlin), d("2026-10-24"), berlin, four)
        assertEquals(listOf("First 02:30", "Second 02:30"), b.map { it.row.title })
        assertEquals(Hours.HOUR_MS, b[1].fromMs - b[0].fromMs)
    }

    @Test fun aLateNightIsOneUnbrokenBlockUnderItsEvening() {
        val party = Event("party", "Party", start = at("2026-12-26", "22:00"), end = at("2026-12-27", "03:00"))
        val flight = Event("flight", "Flight", start = at("2026-12-27", "01:00"), end = at("2026-12-27", "03:10"))
        val first = Event("first", "First train", start = at("2026-12-27", "04:00"))
        val r = rows(listOf(party, flight, first), sat, sun, four)
        val saturday = Hours.blocks(r, sat, paris, four)
        assertEquals(listOf("Party", "Flight"), saturday.map { it.row.title })
        val p = saturday[0]
        assertEquals(ms("2026-12-26T21:00:00Z") to ms("2026-12-27T02:00:00Z"), p.fromMs to p.toMs)
        assertFalse(p.before || p.after)
        // they overlap from 01:00 to 03:00: side by side, each half the column
        assertEquals(listOf(0 to 2, 1 to 2), saturday.map { it.lane to it.lanes })
        // Sunday's column has the 04:00 alone at its very top, and nothing of the night
        val sunday = Hours.blocks(r, sun, paris, four)
        assertEquals(listOf("First train"), sunday.map { it.row.title })
        assertEquals(Hours.bounds(sun, paris, four).first, sunday.single().fromMs)
        // with midnight as the day's end the party is cut at midnight, as before
        val plain = rows(listOf(party), sat, sun, 0)
        assertTrue(Hours.blocks(plain, sat, paris, 0).single().after)
        assertTrue(Hours.blocks(plain, sun, paris, 0).single().before)
    }

    @Test fun overlappingRowsStandSideBySideAndFreeLanesAreTakenAgain() {
        fun e(id: String, from: String, to: String) = Event(id, id, start = at("2026-12-26", from), end = at("2026-12-26", to))
        val r = rows(listOf(e("a", "09:00", "11:00"), e("b", "10:00", "12:00"), e("c", "11:00", "12:00"), e("d", "14:00", "15:00"), e("e", "09:30", "10:00")), sat, sat, four)
        val b = Hours.blocks(r, sat, paris, four).associateBy { it.row.title }
        assertEquals(0 to 2, b["a"]!!.let { it.lane to it.lanes })
        assertEquals(1 to 2, b["e"]!!.let { it.lane to it.lanes })
        // b starts as e ends, c as a ends: each takes the lane that came free, and two lanes are enough
        assertEquals(1 to 2, b["b"]!!.let { it.lane to it.lanes })
        assertEquals(0 to 2, b["c"]!!.let { it.lane to it.lanes })
        // alone in the afternoon: the whole width
        assertEquals(0 to 1, b["d"]!!.let { it.lane to it.lanes })
    }

    @Test fun aMomentIsGivenRoomAndALongEventIsCutToTheDayOrGoesToTheStrip() {
        val ring = Event("r", "Pill", start = at("2026-12-26", "09:00"))
        val last = Event("l", "Last train", start = at("2026-12-27", "03:59"))
        val long = Event("n", "Night shift", start = at("2026-12-26", "20:00"), end = at("2026-12-27", "10:00"))
        val trip = Event("t", "Trip", start = at("2026-12-25", "10:00"), end = at("2026-12-28", "10:00"))
        val bday = Event("b", "Birthday", start = EvTime(sat))
        val r = rows(listOf(ring, last, long, trip, bday), d("2026-12-25"), d("2026-12-28"), four)
        val b = Hours.blocks(r, sat, paris, four).associateBy { it.row.title }
        assertEquals(Hours.LEAST_MS, b["Pill"]!!.let { it.toMs - it.fromMs })
        // in the day's last minute: drawn up from the day's end, whole
        val (_, end) = Hours.bounds(sat, paris, four)
        assertEquals(end - Hours.LEAST_MS to end, b["Last train"]!!.let { it.fromMs to it.toMs })
        // it runs past the day's end: cut there, and said to go on
        assertEquals(end, b["Night shift"]!!.toMs)
        assertTrue(b["Night shift"]!!.after)
        assertTrue(Hours.blocks(r, sun, paris, four).first { it.row.title == "Night shift" }.before)
        // what fills the day stands in the strip on top, never in the column
        assertEquals(listOf("Birthday", "Trip"), Hours.allDay(r, sat).map { it.title })
        assertNull(b["Trip"]); assertNull(b["Birthday"])
        // on its first day the trip is a block from 10:00 to the day's end
        assertTrue(Hours.blocks(r, d("2026-12-25"), paris, four).single { it.row.title == "Trip" }.after)
    }

    @Test fun aPressOnTheColumnIsTheHalfHourAndTheDateTheClockHasThere() {
        val (start, _) = Hours.bounds(sat, paris, four)
        fun slot(hoursIn: Double) = Hours.slotAt(start + (hoursIn * Hours.HOUR_MS).toLong(), sat, paris, four)
        assertEquals(sat to LocalTime.of(4, 0), slot(0.2))
        assertEquals(sat to LocalTime.of(19, 30), slot(15.7))
        // 21 hours down Saturday's column it is 01:00 on Sunday: written so
        assertEquals(sun to LocalTime.of(1, 0), slot(21.1))
        assertEquals(sun to LocalTime.of(3, 30), slot(23.99))
        assertEquals(sat to LocalTime.of(0, 30), Hours.slotAt(ms("2026-12-25T23:40:00Z"), sat, paris, 0))
        // the same date the editor works out for a new event on that day
        assertEquals(slot(21.1).first, Agenda.clockDate(sat, LocalTime.of(1, 0), four))
    }

    @Test fun aWeekIsSevenDaysFromTheDayWeeksStartOn() {
        assertEquals(d("2026-12-21"), Hours.weekOf(sat, DayOfWeek.MONDAY).first())
        assertEquals(sun, Hours.weekOf(sat, DayOfWeek.MONDAY).last())
        assertEquals(d("2026-12-20"), Hours.weekOf(sat, DayOfWeek.SUNDAY).first())
        assertEquals(sat, Hours.weekOf(sat, DayOfWeek.SATURDAY).first())
        assertEquals(7, Hours.weekOf(sat, DayOfWeek.WEDNESDAY).size)
    }

    // ── the editor's date follows its time ──

    @Test fun aNewEventsDateFollowsItsTimeUntilADateIsPickedByHand() {
        // added to Saturday at 22:00
        var w = EditWhen.fresh(sat, LocalTime.of(22, 0), four)
        assertEquals(EditWhen(sat, LocalTime.of(22, 0), sat, LocalTime.of(23, 0), true), w)
        assertNull(w.shownUnder(four))
        // the time is moved to 01:00: Sunday on the clock, the end with it, and said to be Saturday's night
        w = w.withStartTime(LocalTime.of(1, 0), sat, four)
        assertEquals(EditWhen(sun, LocalTime.of(1, 0), sun, LocalTime.of(2, 0), true), w)
        assertEquals(sat, w.shownUnder(four))
        // 03:59 is still the night; 04:00 would be Saturday morning again
        assertEquals(sun, w.withStartTime(LocalTime.of(3, 59), sat, four).startDate)
        w = w.withStartTime(LocalTime.of(4, 0), sat, four)
        assertEquals(sat to sat, w.startDate to w.endDate)
        assertEquals(LocalTime.of(5, 0), w.endTime)
        assertNull(w.shownUnder(four))
        // back to the evening: Saturday, as it was
        w = w.withStartTime(LocalTime.of(21, 0), sat, four)
        assertEquals(sat to LocalTime.of(22, 0), w.startDate to w.endTime)
        // A DATE PICKED BY HAND IS THE PERSON'S: the time no longer moves it
        w = w.withStartDate(d("2026-12-30"))
        assertFalse(w.follows)
        assertEquals(d("2026-12-30"), w.endDate)
        w = w.withStartTime(LocalTime.of(1, 0), sat, four)
        assertEquals(d("2026-12-30"), w.startDate)
        // and that 01:00 on Wednesday the 30th is shown in Tuesday's night, which the editor says
        assertEquals(d("2026-12-29"), w.shownUnder(four))
    }

    @Test fun aSlotPressedAfterMidnightStartsOnTheNextDateAndAnEditedEventNeverMoves() {
        // 01:00 pressed in Saturday's column
        val w = EditWhen.fresh(sat, LocalTime.of(1, 0), four)
        assertEquals(EditWhen(sun, LocalTime.of(1, 0), sun, LocalTime.of(2, 0), true), w)
        // 23:30 runs over midnight: its end is the next date
        assertEquals(sun, EditWhen.fresh(sat, LocalTime.of(23, 30), four).endDate)
        // with midnight as the day's end nothing follows anything
        assertEquals(sat, EditWhen.fresh(sat, LocalTime.of(1, 0), 0).startDate)
        assertEquals(sat, EditWhen.fresh(sat, LocalTime.of(9, 0), 0).withStartTime(LocalTime.of(1, 0), sat, 0).startDate)
        // an event that exists is not "new": its date stays whatever time is picked
        val old = EditWhen.of("2026-12-26", "22:00", "2026-12-26", "23:00", follows = false)!!
        assertEquals(sat, old.withStartTime(LocalTime.of(1, 0), sat, four).startDate)
        // an all-day event has no time to follow
        assertEquals(sat, EditWhen.fresh(sat, LocalTime.of(22, 0), four).withStartTime(LocalTime.of(1, 0), sat, four, allDay = true).startDate)
        assertNull(EditWhen.of("soon", "01:00", "2026-12-26", "02:00", true))
    }
}

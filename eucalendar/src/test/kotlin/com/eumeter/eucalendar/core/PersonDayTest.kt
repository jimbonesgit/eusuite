package com.eumeter.eucalendar.core

import com.eumeter.common.FamilyCalendar
import com.eumeter.common.FamilyClock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/**
 * THE CALENDAR'S DAY IS THE PERSON'S DAY (Jim, 2026-12-21: "a 1am flight is really kind of part of the day
 * before … 'saturday night' goes until 4am sunday"). With a day that ends at 04:00: where every kind of row
 * stands, how its real date and time are still said, and that nothing written moves. Made-up events only.
 * 2026-12-26 is a Saturday, 2026-12-27 a Sunday.
 */
class PersonDayTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val four = 4 * 60
    private val sat = LocalDate.parse("2026-12-26")
    private val sun = LocalDate.parse("2026-12-27")
    private fun d(s: String) = LocalDate.parse(s)
    private fun at(date: String, time: String, zone: String? = "Europe/Paris") = EvTime(d(date), LocalTime.parse(time), zone, zone?.takeIf { it != "UTC" })
    private val mine = Shelf.Cal("own-1", "Mine", Shelf.Kind.OWN, 0)
    private fun rows(events: List<Event>, from: LocalDate, to: LocalDate, dayEnd: Int, zone: ZoneId = paris) =
        Agenda.of(mine, 0, Occurrences.between(events, from, to, zone, dayEnd), zone)

    private lateinit var was: Locale
    @Before fun english() { was = Locale.getDefault(); Locale.setDefault(Locale.UK) }
    @After fun back() { Locale.setDefault(was) }

    private val flight = Event("flight", "Flight to Lisbon", start = at("2026-12-27", "01:00"), end = at("2026-12-27", "03:10"))
    private val party = Event("party", "Party", start = at("2026-12-26", "22:00"), end = at("2026-12-27", "03:00"))
    private val almost = Event("almost", "Last train", start = at("2026-12-27", "03:59"))
    private val morning = Event("morning", "First train", start = at("2026-12-27", "04:00"))
    private val dinner = Event("dinner", "Dinner", start = at("2026-12-26", "19:00"), end = at("2026-12-26", "21:00"))
    private val birthday = Event("bday", "Anna's birthday", start = EvTime(sun))
    private val all = listOf(flight, party, almost, morning, dinner, birthday)

    @Test fun aLateNightStandsUnderTheDayBeforeAndItsRealDateIsAlwaysSaid() {
        val r = rows(all, sat, sun, four)
        assertEquals(listOf("Dinner", "Party", "Flight to Lisbon", "Last train"), Agenda.day(r, sat).map { it.title })
        assertEquals(listOf("Anna's birthday", "First train"), Agenda.day(r, sun).map { it.title })
        fun span(title: String, day: LocalDate) = Agenda.span(r.first { it.title == title }, day, paris)
        // never a bare "01:00" under Saturday
        assertEquals("Sun 01:00 – 03:10", span("Flight to Lisbon", sat))
        assertEquals("22:00 – Sun 03:00", span("Party", sat))
        assertEquals("Sun 03:59", span("Last train", sat))
        assertEquals("04:00", span("First train", sun))
        assertEquals("19:00 – 21:00", span("Dinner", sat))
        assertEquals("All day", span("Anna's birthday", sun))
        // the month's cell marks the rows that are really the next date's
        assertEquals(listOf("", "", "Sun", "Sun"), Agenda.day(r, sat).map { Agenda.lateMark(it, sat, paris) })
        assertEquals(listOf("", ""), Agenda.day(r, sun).map { Agenda.lateMark(it, sun, paris) })
        // the event's page names the real dates
        assertEquals(sun to sun, Agenda.clockDays(r.first { it.title == "Flight to Lisbon" }, paris))
        assertEquals(sat to sun, Agenda.clockDays(r.first { it.title == "Party" }, paris))
        // and the instants never moved
        val f = r.first { it.title == "Flight to Lisbon" }
        assertEquals(Instant.parse("2026-12-27T00:00:00Z").toEpochMilli(), f.startMs)
        assertEquals(flight.start, f.occurrence!!.start)
    }

    @Test fun withMidnightNothingIsDifferentFromBefore() {
        val r = rows(all, sat, sun, 0)
        assertEquals(listOf("Dinner", "Party"), Agenda.day(r, sat).map { it.title })
        assertEquals(listOf("Anna's birthday", "Party", "Flight to Lisbon", "Last train", "First train"), Agenda.day(r, sun).map { it.title })
        fun span(title: String, day: LocalDate) = Agenda.span(r.first { it.title == title }, day, paris)
        assertEquals("01:00 – 03:10", span("Flight to Lisbon", sun))
        assertEquals("from 22:00", span("Party", sat))
        assertEquals("until 03:00", span("Party", sun))
        // an evening that ends at midnight exactly still reads as it did
        val late = Event("l", "Late show", start = at("2026-12-26", "22:00"), end = at("2026-12-27", "00:00"))
        assertEquals("22:00 – 00:00", Agenda.span(rows(listOf(late), sat, sun, 0).single(), sat, paris))
        assertTrue(Agenda.day(r, sat).all { Agenda.lateMark(it, sat, paris).isEmpty() })
    }

    @Test fun anEventAcrossThePersonsDayBoundaryIsSplitThereAndNotAtMidnight() {
        val long = Event("long", "Night shift", start = at("2026-12-26", "20:00"), end = at("2026-12-27", "10:00"))
        val early = Event("early", "Night bus", start = at("2026-12-27", "02:00"), end = at("2026-12-27", "06:00"))
        val toEnd = Event("end", "Club", start = at("2026-12-26", "23:00"), end = at("2026-12-27", "04:00"))
        val r = rows(listOf(long, early, toEnd), sat, sun, four)
        fun row(t: String) = r.first { it.title == t }
        assertEquals(sat to sun, row("Night shift").let { it.firstDay to it.lastDay })
        assertEquals("from 20:00", Agenda.span(row("Night shift"), sat, paris))
        assertEquals("until 10:00", Agenda.span(row("Night shift"), sun, paris))
        assertEquals(sat to sun, row("Night bus").let { it.firstDay to it.lastDay })
        assertEquals("from Sun 02:00", Agenda.span(row("Night bus"), sat, paris))
        assertEquals("until 06:00", Agenda.span(row("Night bus"), sun, paris))
        // it ends as the day ends: it does not touch the day that begins there
        assertEquals(sat to sat, row("Club").let { it.firstDay to it.lastDay })
        assertEquals("23:00 – Sun 04:00", Agenda.span(row("Club"), sat, paris))
    }

    @Test fun allDayEventsAreDatesAndDoNotMove() {
        val trip = Event("trip", "Trip", start = EvTime(sat), end = EvTime(d("2026-12-29")))
        for (end in listOf(0, four, 23 * 60 + 59)) {
            val r = rows(listOf(trip, birthday), d("2026-12-20"), d("2026-12-31"), end)
            assertEquals(sat to d("2026-12-28"), r.first { it.title == "Trip" }.let { it.firstDay to it.lastDay })
            assertEquals(sun to sun, r.first { it.title == "Anna's birthday" }.let { it.firstDay to it.lastDay })
        }
    }

    @Test fun aWeeklySaturdayNightEventIsSundayInTheFileAndSitsOnSaturdays() {
        val weekly = Event("w", "Night bus home", start = at("2026-12-27", "00:30"), rrule = Rrule.parse("FREQ=WEEKLY;BYDAY=SU"), rruleRaw = "FREQ=WEEKLY;BYDAY=SU")
        val r = rows(listOf(weekly), d("2026-12-21"), d("2027-01-17"), four)
        assertEquals(listOf("2026-12-26", "2027-01-02", "2027-01-09", "2027-01-16").map(::d), r.map { it.firstDay })
        assertTrue(r.all { it.firstDay.dayOfWeek == java.time.DayOfWeek.SATURDAY && it.lastDay == it.firstDay })
        assertEquals("Sun 00:30", Agenda.span(r.first(), sat, paris))
        // asked for one Saturday alone, it is there; asked for the Sunday alone, it is not
        assertEquals(1, rows(listOf(weekly), sat, sat, four).size)
        assertEquals(0, rows(listOf(weekly), sun, sun, four).size)
        // WHAT IS WRITTEN NEVER CHANGES: the file says Sunday 00:30, every Sunday, as it did
        val text = Ical.write("Mine", listOf(weekly))
        assertTrue(text, text.contains("DTSTART;TZID=Europe/Paris:20261227T003000"))
        assertTrue(text, text.contains("RRULE:FREQ=WEEKLY;BYDAY=SU"))
        assertEquals(weekly, Ical.parse(text)!!.events.single())
        // the next one to come (a reminder handed to eumeter rings at the real moment)
        val next = Occurrences.nextStart(listOf(weekly), weekly, Instant.parse("2026-12-26T23:00:00Z").toEpochMilli(), paris, dayEnd = four)!!
        assertEquals(Instant.parse("2026-12-26T23:30:00Z").toEpochMilli(), next.startMs)
        assertEquals(sat, next.firstDay)
    }

    @Test fun theNightsTheClocksMoveAreTwentyThreeAndTwentyFiveHoursLong() {
        val berlin = ZoneId.of("Europe/Berlin")
        val hour = 3_600_000L
        // spring: 02:00 becomes 03:00 on Sunday 2026-03-29; Saturday the 28th's day is 23 hours
        val spring = d("2026-03-28")
        Agenda.window(spring, spring, berlin, four).let { (a, b) -> assertEquals(23 * hour, b + 1 - a) }
        val e = Event("s", "After the jump", start = at("2026-03-29", "03:30", "Europe/Berlin"))
        val skipped = Event("k", "In the hour that is not", start = at("2026-03-29", "02:30", "Europe/Berlin"))
        val r = rows(listOf(e, skipped), spring, spring.plusDays(1), four, berlin)
        assertEquals(listOf(spring, spring), r.map { it.firstDay })
        assertEquals("Sun 03:30", Agenda.span(r.first { it.title == "After the jump" }, spring, berlin))
        // autumn: 03:00 becomes 02:00 on Sunday 2026-10-25; Saturday the 24th's day is 25 hours, and both 02:30s are in it
        val autumn = d("2026-10-24")
        val (a, b) = Agenda.window(autumn, autumn, berlin, four)
        assertEquals(25 * hour, b + 1 - a)
        val first = Instant.parse("2026-10-25T00:30:00Z").toEpochMilli()
        assertEquals(autumn, Agenda.dayOf(first, berlin, four))
        assertEquals(autumn, Agenda.dayOf(first + hour, berlin, four))
        assertEquals(autumn.plusDays(1), Agenda.dayOf(b + 1, berlin, four))
        // days meet with no gap and no overlap, all year
        var day = d("2026-01-01")
        while (day < d("2027-01-01")) {
            assertEquals(Agenda.window(day, day, berlin, four).second + 1, Agenda.window(day.plusDays(1), day.plusDays(1), berlin, four).first)
            day = day.plusDays(1)
        }
    }

    @Test fun anotherZonesEventStandsWhereTheDevicesClockPutsIt() {
        // 09:30 on Sunday in Tokyo is 01:30 on Sunday in Paris: Saturday's night here, with both clocks said
        val call = Event("c", "Call with Tokyo", start = at("2026-12-27", "09:30", "Asia/Tokyo"), end = at("2026-12-27", "10:00", "Asia/Tokyo"))
        val here = rows(listOf(call), sat, sun, four).single()
        assertEquals(sat, here.firstDay)
        assertEquals("Sun 01:30 – 02:00", Agenda.span(here, sat, paris))
        assertEquals("09:30 in Asia/Tokyo", here.zoneNote)
        // on a device in Tokyo it is Sunday morning, plainly
        val tokyo = ZoneId.of("Asia/Tokyo")
        val there = rows(listOf(call), sat, sun, four, tokyo).single()
        assertEquals(sun, there.firstDay)
        assertEquals("09:30 – 10:00", Agenda.span(there, sun, tokyo))
        // a floating 01:00 is 01:00 wherever the device is: Saturday's night in both
        val floating = Event("f", "Take the pill", start = at("2026-12-27", "01:00", null))
        assertEquals(sat, rows(listOf(floating), sat, sun, four).single().firstDay)
        assertEquals(sat, rows(listOf(floating), sat, sun, four, tokyo).single().firstDay)
    }

    @Test fun eumetersAlarmsAndRemindersStandOnThePersonsDayAtTheirRealTime() {
        val ring = Instant.parse("2026-12-27T00:30:00Z").toEpochMilli()   // 01:30 on Sunday in Paris
        val listing = FamilyClock.Listing(0L, listOf(FamilyClock.Item("a1", FamilyClock.Kind.ALARM, "Taxi", true, null, rings = listOf(ring))))
        val r = Agenda.eumeter(listing, paris, 9, four).single()
        assertEquals(sat, r.firstDay)
        assertEquals(ring, r.startMs)
        assertEquals("Sun 01:30", Agenda.span(r, sat, paris))
        assertEquals(sun, Agenda.eumeter(listing, paris, 9).single().firstDay)
        // the window asked of eumeter is the person's days: Saturday 04:00 to the moment before Sunday 04:00
        val (a, b) = Agenda.window(sat, sat, paris, four)
        assertEquals(Instant.parse("2026-12-26T03:00:00Z").toEpochMilli(), a)
        assertEquals(Instant.parse("2026-12-27T03:00:00Z").toEpochMilli() - 1, b)
        assertTrue(ring in a..b)
    }

    @Test fun eumetersGlanceIsLentTheSameDaysWithTheRealDateBesideALateTime() {
        val r = rows(all, sat, sun, four)
        val days = Agenda.glance(r, sat, sun, paris).associateBy { it.date }
        val saturday = days[sat]!!.rows.associateBy { it.title }
        assertEquals("Sun 01:00–03:10", saturday["Flight to Lisbon"]!!.span)
        assertEquals("22:00–Sun 03:00", saturday["Party"]!!.span)
        assertEquals("Sun 03:59", saturday["Last train"]!!.span)
        assertEquals("19:00–21:00", saturday["Dinner"]!!.span)
        assertEquals(listOf("Anna's birthday", "First train"), days[sun]!!.rows.map { it.title })
        assertEquals("04:00", days[sun]!!.rows[1].span)
        // over the seam and back, the mark included; its link opens it on the day it stands under
        val back = FamilyCalendar.parse(FamilyCalendar.toJson(days.values.toList()))!!
        assertEquals(days[sat]!!.rows, back[sat]!!.rows)
        assertEquals("Sun 01:00–03:10", back[sat]!!.rows.first { it.title == "Flight to Lisbon" }.span)
        assertEquals(sat, FamilyCalendar.eventDay(com.eumeter.common.EuLink.parse(saturday["Flight to Lisbon"]!!.link)))
        // a date that is not one is dropped, never shown
        assertEquals("01:00", FamilyCalendar.Row.from(org.json.JSONObject().put("title", "x").put("start", "01:00").put("startOn", "soon")).span)
    }

    @Test fun aNewEventAddedToALateSlotOfSaturdayIsWrittenSunday() {
        assertEquals(sun, Agenda.clockDate(sat, LocalTime.of(1, 0), four))
        assertEquals(sun, Agenda.clockDate(sat, LocalTime.of(3, 59), four))
        assertEquals(sat, Agenda.clockDate(sat, LocalTime.of(4, 0), four))
        assertEquals(sat, Agenda.clockDate(sat, LocalTime.of(23, 0), four))
        assertEquals(sat, Agenda.clockDate(sat, LocalTime.of(1, 0), 0))
        // and what is written then stands on the day it was added to
        val e = Event("n", "New", start = EvTime(Agenda.clockDate(sat, LocalTime.of(1, 0), four), LocalTime.of(1, 0), "Europe/Paris"))
        assertEquals(sat, rows(listOf(e), sat, sat, four).single().firstDay)
    }

    @Test fun todayTurnsWhenThePersonsDayEnds() {
        fun now(s: String) = Instant.parse(s).toEpochMilli()
        assertEquals(sat, Agenda.dayOf(now("2026-12-27T00:00:00Z"), paris, four))   // 01:00 on Sunday
        assertEquals(sat, Agenda.dayOf(now("2026-12-27T02:59:59Z"), paris, four))
        assertEquals(sun, Agenda.dayOf(now("2026-12-27T03:00:00Z"), paris, four))   // 04:00
        assertEquals(sun, Agenda.dayOf(now("2026-12-27T00:00:00Z"), paris, 0))
    }

    @Test fun theSettingIsKeptAndEumetersWordComesFirst() {
        val dir = Files.createTempDirectory("eucalendar-day").toFile().also { it.deleteOnExit() }
        val shelf = Shelf(dir)
        // nothing chosen: midnight, so nobody's calendar changes unasked
        assertEquals(0, shelf.load().settings.dayEndMinute)
        assertNull(shelf.load().settings.dayEnd)
        assertFalse(shelf.load().settings.dayFollowsEumeter)
        val own = Shelf.Settings(dayEnd = 5 * 60, dayOffered = true)
        shelf.save(Shelf.State(listOf(mine), own))
        assertEquals(own, Shelf(dir).load().settings)
        assertEquals(300, Shelf(dir).load().settings.dayEndMinute)
        // eumeter's day change, once heard, is the day; eucalendar's own waits behind it
        val both = own.copy(eumeterDay = four)
        shelf.save(Shelf.State(listOf(mine), both))
        assertEquals(both, Shelf(dir).load().settings)
        assertEquals(four, Shelf(dir).load().settings.dayEndMinute)
        assertTrue(Shelf(dir).load().settings.dayFollowsEumeter)
        // eumeter set to midnight is followed too
        assertEquals(0, both.copy(eumeterDay = 0).dayEndMinute)
        dir.deleteRecursively()
    }
}

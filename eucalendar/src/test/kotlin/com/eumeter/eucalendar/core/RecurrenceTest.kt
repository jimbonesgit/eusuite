package com.eumeter.eucalendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Repeating events worked out (Recurrence.kt). Every event here is made up. */
class RecurrenceTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val la = ZoneId.of("America/Los_Angeles")

    private fun d(s: String) = LocalDate.parse(s)
    private fun dates(start: String, rule: String, n: Int = 50) = Recurrence.dates(d(start), Rrule.parse(rule)!!).take(n).map { it.toString() }.toList()
    private fun at(date: String, time: String, zone: String? = "Europe/Paris") = EvTime(d(date), LocalTime.parse(time), zone, zone?.takeIf { it != "UTC" })
    private fun days(events: List<Event>, from: String, to: String, zone: ZoneId = paris) =
        Occurrences.between(events, d(from), d(to), zone).sortedBy { it.startMs }.map { it.firstDay.toString() }
    private fun utc(s: String) = Instant.parse(s).toEpochMilli()

    // ── the rule's days ──

    @Test fun dailyWithCountAndInterval() {
        assertEquals(listOf("2026-12-08", "2026-12-09", "2026-12-10"), dates("2026-12-08", "FREQ=DAILY;COUNT=3"))
        assertEquals(listOf("2026-12-08", "2026-12-10", "2026-12-12"), dates("2026-12-08", "FREQ=DAILY;INTERVAL=2", 3))
        assertEquals(listOf("2026-12-08"), dates("2026-12-08", "FREQ=DAILY;COUNT=1"))
        // weekdays only, said as a daily rule
        assertEquals(listOf("2026-12-11", "2026-12-14", "2026-12-15"), dates("2026-12-11", "FREQ=DAILY;BYDAY=MO,TU,WE,TH,FR", 3))
    }

    @Test fun theStartIsAlwaysTheFirstOccurrenceAndIsCounted() {
        // a Tuesday start under a Monday-Wednesday-Friday rule
        assertEquals(listOf("2026-12-08", "2026-12-09", "2026-12-11", "2026-12-14"), dates("2026-12-08", "FREQ=WEEKLY;BYDAY=MO,WE,FR;COUNT=4"))
    }

    @Test fun everyOtherWeekDependsOnWhereTheWeekStarts() {
        // RFC 5545's own pair of examples
        assertEquals(listOf("1997-08-05", "1997-08-10", "1997-08-19", "1997-08-24"), dates("1997-08-05", "FREQ=WEEKLY;INTERVAL=2;COUNT=4;BYDAY=TU,SU;WKST=MO"))
        assertEquals(listOf("1997-08-05", "1997-08-17", "1997-08-19", "1997-08-31"), dates("1997-08-05", "FREQ=WEEKLY;INTERVAL=2;COUNT=4;BYDAY=TU,SU;WKST=SU"))
    }

    @Test fun the31stEveryMonthSkipsTheMonthsWithoutOne() {
        assertEquals(
            listOf("2026-01-31", "2026-03-31", "2026-05-31", "2026-07-31", "2026-08-31", "2026-10-31", "2026-12-31", "2027-01-31"),
            dates("2026-01-31", "FREQ=MONTHLY", 8),
        )
        assertEquals(listOf("2026-01-31", "2026-03-31", "2026-05-31"), dates("2026-01-31", "FREQ=MONTHLY;BYMONTHDAY=31", 3))
        // the 30th: only February goes without
        assertEquals(listOf("2026-01-30", "2026-03-30", "2026-04-30"), dates("2026-01-30", "FREQ=MONTHLY", 3))
    }

    @Test fun theLastDayOfTheMonthWhicheverItIs() {
        assertEquals(listOf("2028-01-31", "2028-02-29", "2028-03-31", "2028-04-30"), dates("2028-01-31", "FREQ=MONTHLY;BYMONTHDAY=-1", 4))
        assertEquals(listOf("2027-01-31", "2027-02-28", "2027-03-31"), dates("2027-01-31", "FREQ=MONTHLY;BYMONTHDAY=-1", 3))
        assertEquals(
            listOf("2026-12-15", "2026-12-31", "2027-01-15", "2027-01-31", "2027-02-15", "2027-02-28"),
            dates("2026-12-15", "FREQ=MONTHLY;BYMONTHDAY=15,-1", 6),
        )
    }

    @Test fun theSecondTuesdayAndTheLastFriday() {
        assertEquals(listOf("2026-12-08", "2027-01-12", "2027-02-09", "2027-03-09"), dates("2026-12-08", "FREQ=MONTHLY;BYDAY=2TU", 4))
        assertEquals(listOf("2026-12-25", "2027-01-29", "2027-02-26"), dates("2026-12-25", "FREQ=MONTHLY;BYDAY=-1FR", 3))
        // a fifth Monday: the months that have none are skipped
        assertEquals(listOf("2026-11-30", "2027-03-29"), dates("2026-11-30", "FREQ=MONTHLY;BYDAY=5MO", 2))
        // every Tuesday and Thursday of the month, said monthly
        assertEquals(listOf("2026-12-08", "2026-12-10", "2026-12-15"), dates("2026-12-08", "FREQ=MONTHLY;BYDAY=TU,TH", 3))
    }

    @Test fun theLastWeekdayOfTheMonthAsOutlookWritesIt() {
        assertEquals(listOf("2026-12-31", "2027-01-29", "2027-02-26"), dates("2026-12-31", "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1", 3))
    }

    @Test fun fridayThe13th() {
        // 13 November 2026 is a Friday; the next one is in August 2027
        assertEquals(listOf("2026-11-13", "2027-08-13"), dates("2026-11-13", "FREQ=MONTHLY;BYMONTHDAY=13;BYDAY=FR", 2))
    }

    @Test fun aLeapDayEveryYearIsEveryFourthYear() {
        assertEquals(listOf("2024-02-29", "2028-02-29", "2032-02-29"), dates("2024-02-29", "FREQ=YEARLY", 3))
        // 2100 is no leap year
        assertEquals(listOf("2096-02-29", "2104-02-29"), dates("2096-02-29", "FREQ=YEARLY", 2))
    }

    @Test fun yearlyRules() {
        assertEquals(listOf("2026-12-08", "2027-12-08", "2028-12-08"), dates("2026-12-08", "FREQ=YEARLY", 3))
        assertEquals(listOf("2026-01-10", "2026-07-10", "2027-01-10"), dates("2026-01-10", "FREQ=YEARLY;BYMONTH=1,7", 3))
        // the last Sunday of March
        assertEquals(listOf("2026-03-29", "2027-03-28", "2028-03-26"), dates("2026-03-29", "FREQ=YEARLY;BYMONTH=3;BYDAY=-1SU", 3))
        // RFC 5545: the twentieth Monday of the year
        assertEquals(listOf("1997-05-19", "1998-05-18", "1999-05-17"), dates("1997-05-19", "FREQ=YEARLY;BYDAY=20MO", 3))
        assertEquals(listOf("2026-12-08", "2028-12-08"), dates("2026-12-08", "FREQ=YEARLY;INTERVAL=2", 2))
    }

    @Test fun aRuleThatLandsNowhereEnds() {
        assertEquals(listOf("2026-12-08"), dates("2026-12-08", "FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=30", 5))
        assertEquals(listOf("2026-12-08"), dates("2026-12-08", "FREQ=MONTHLY;BYDAY=6MO", 5))
    }

    @Test fun rulesEucalendarDoesNotReadAreNull() {
        assertNull(Rrule.parse("FREQ=HOURLY"))
        assertNull(Rrule.parse("FREQ=DAILY;BYHOUR=9,17"))
        assertNull(Rrule.parse("FREQ=YEARLY;BYWEEKNO=20"))
        assertNull(Rrule.parse("FREQ=WEEKLY;BYDAY=2TU"))
        assertNull(Rrule.parse("FREQ=DAILY;INTERVAL=0"))
        assertNull(Rrule.parse("FREQ=DAILY;COUNT=many"))
        assertNull(Rrule.parse("FREQ=MONTHLY;BYMONTHDAY=32"))
        assertNull(Rrule.parse("every now and then"))
        assertNull(Rrule.parse(""))
    }

    @Test fun aRuleIsWrittenAsItWasRead() {
        for (text in listOf("FREQ=DAILY", "FREQ=WEEKLY;INTERVAL=2;COUNT=10;BYDAY=MO,WE;WKST=SU", "FREQ=MONTHLY;BYDAY=-1FR", "FREQ=MONTHLY;BYMONTHDAY=15,-1",
            "FREQ=YEARLY;UNTIL=20301231;BYMONTH=3;BYDAY=-1SU", "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1", "FREQ=DAILY;UNTIL=20261210T080000Z")) {
            val r = Rrule.parse(text)!!
            assertEquals(text, r.format())
            assertEquals(r, Rrule.parse(r.format()))
        }
        // lower case and a leading name are let through
        assertNotNull(Rrule.parse("RRULE:freq=weekly;byday=mo"))
    }

    @Test fun aRuleInWords() {
        assertEquals("Every week on Mon, Wed", Recurrence.words(Rrule.parse("FREQ=WEEKLY;BYDAY=MO,WE")!!, d("2026-12-07")))
        assertEquals("Every 2 months on the last Fri, 6 times", Recurrence.words(Rrule.parse("FREQ=MONTHLY;INTERVAL=2;BYDAY=-1FR;COUNT=6")!!, d("2026-12-25")))
        assertEquals("Every year, until 2030-12-31", Recurrence.words(Rrule.parse("FREQ=YEARLY;UNTIL=20301231")!!, d("2026-12-08")))
        assertEquals("Every month on the last day", Recurrence.words(Rrule.parse("FREQ=MONTHLY;BYMONTHDAY=-1")!!, d("2026-12-31")))
    }

    // ── occurrences: UNTIL, EXDATE, changed occurrences ──

    private fun weekly(vararg more: Event, rule: String = "FREQ=WEEKLY;COUNT=4", exdates: List<EvTime> = emptyList()) =
        listOf(Event("w", "Weekly", start = at("2026-12-08", "09:30"), end = at("2026-12-08", "10:15"), rrule = Rrule.parse(rule), exdates = exdates)) + more

    @Test fun untilIsTheLastMomentItselfIncluded() {
        fun daily(until: String) = listOf(Event("u", "Daily", start = at("2026-12-08", "09:00"), rrule = Rrule.parse("FREQ=DAILY;UNTIL=$until")))
        // 08:00 UTC is 09:00 in Paris in December: the occurrence that starts at that very moment still happens
        assertEquals(listOf("2026-12-08", "2026-12-09", "2026-12-10"), days(daily("20261210T080000Z"), "2026-12-01", "2026-12-31"))
        assertEquals(listOf("2026-12-08", "2026-12-09"), days(daily("20261210T075959Z"), "2026-12-01", "2026-12-31"))
        // a date holds the whole of that day
        assertEquals(listOf("2026-12-08", "2026-12-09", "2026-12-10"), days(daily("20261210"), "2026-12-01", "2026-12-31"))
        // an until before the start still leaves the start
        assertEquals(listOf("2026-12-08"), days(daily("20261201"), "2026-12-01", "2026-12-31"))
    }

    @Test fun countStopsWhereItSaysAndAWindowSeesOnlyItsShare() {
        assertEquals(listOf("2026-12-08", "2026-12-15", "2026-12-22", "2026-12-29"), days(weekly(), "2026-11-01", "2027-03-01"))
        assertEquals(listOf("2026-12-22"), days(weekly(), "2026-12-16", "2026-12-23"))
        assertEquals(emptyList<String>(), days(weekly(), "2027-01-01", "2027-03-01"))
    }

    @Test fun aDayTakenOutIsGoneAndStillCounted() {
        // taken out in the event's zone, and the same instant written in UTC
        val out = listOf(at("2026-12-15", "09:30"), at("2026-12-22", "08:30", "UTC"))
        assertEquals(listOf("2026-12-08", "2026-12-29"), days(weekly(exdates = out), "2026-11-01", "2027-03-01"))
        // a bare date takes that day's occurrence of a timed event
        assertEquals(listOf("2026-12-08", "2026-12-22", "2026-12-29"), days(weekly(exdates = listOf(EvTime(d("2026-12-15")))), "2026-11-01", "2027-03-01"))
        // a day taken out that was never an occurrence changes nothing
        assertEquals(4, days(weekly(exdates = listOf(at("2026-12-16", "09:30"))), "2026-11-01", "2027-03-01").size)
    }

    @Test fun aChangedOccurrenceReplacesTheOneItNames() {
        val moved = Event("w", "Weekly, moved", start = at("2026-12-16", "14:00"), end = at("2026-12-16", "15:00"), recurrenceId = at("2026-12-15", "09:30"))
        val cancelled = Event("w", "Weekly", start = at("2026-12-22", "09:30"), recurrenceId = at("2026-12-22", "09:30"), status = "CANCELLED")
        val all = weekly(moved, cancelled)
        val occ = Occurrences.between(all, d("2026-11-01"), d("2027-03-01"), paris).sortedBy { it.startMs }
        assertEquals(listOf("2026-12-08", "2026-12-16", "2026-12-29"), occ.map { it.firstDay.toString() })
        assertEquals(listOf("Weekly", "Weekly, moved", "Weekly"), occ.map { it.event.summary })
        assertEquals(utc("2026-12-16T13:00:00Z"), occ[1].startMs)
        // the day it left is empty, the day it moved to has it
        assertEquals(emptyList<String>(), days(all, "2026-12-15", "2026-12-15"))
        assertEquals(listOf("2026-12-16"), days(all, "2026-12-16", "2026-12-16"))
    }

    @Test fun extraDaysAreAdded() {
        val e = Event("x", "With extras", start = at("2026-12-08", "09:00"), rdates = listOf(at("2026-12-20", "11:00"), EvTime(d("2026-12-24"))))
        val occ = Occurrences.between(listOf(e), d("2026-12-01"), d("2026-12-31"), paris).sortedBy { it.startMs }
        assertEquals(listOf("2026-12-08", "2026-12-20", "2026-12-24"), occ.map { it.firstDay.toString() })
        // an extra day given as a date takes the event's own time
        assertEquals(utc("2026-12-24T08:00:00Z"), occ[2].startMs)
    }

    // ── clocks: zones, summer time, dates ──

    @Test fun aRepeatKeepsItsClockTimeWhenTheClocksChange() {
        // Paris moves to summer time on 28 March 2027 at 02:00
        val nine = listOf(Event("s", "Nine", start = at("2027-03-27", "09:00"), rrule = Rrule.parse("FREQ=DAILY;COUNT=3")))
        assertEquals(
            listOf(utc("2027-03-27T08:00:00Z"), utc("2027-03-28T07:00:00Z"), utc("2027-03-29T07:00:00Z")),
            Occurrences.between(nine, d("2027-03-20"), d("2027-04-05"), paris).map { it.startMs },
        )
        // a time the clocks skip is the first moment after; a time they repeat is its first reading
        val skipped = listOf(Event("g", "Half past two", start = at("2027-03-27", "02:30"), rrule = Rrule.parse("FREQ=DAILY;COUNT=2")))
        assertEquals(listOf(utc("2027-03-27T01:30:00Z"), utc("2027-03-28T01:30:00Z")), Occurrences.between(skipped, d("2027-03-20"), d("2027-04-05"), paris).map { it.startMs })
        val twice = listOf(Event("t", "Half past two", start = at("2027-10-31", "02:30")))
        assertEquals(listOf(utc("2027-10-31T00:30:00Z")), Occurrences.between(twice, d("2027-10-25"), d("2027-11-05"), paris).map { it.startMs })
    }

    @Test fun aLengthIsRealTimeAndAnAllDayEventIsItsDayEvenWhenTheDayIs23HoursLong() {
        val night = listOf(Event("n", "Night", start = at("2027-03-27", "22:00"), end = at("2027-03-28", "06:00")))
        val o = Occurrences.between(night, d("2027-03-27"), d("2027-03-28"), paris).single()
        assertEquals(7 * 3_600_000L, o.endMs - o.startMs)
        assertEquals(d("2027-03-27"), o.firstDay); assertEquals(d("2027-03-28"), o.lastDay)
        val day = listOf(Event("a", "All day", start = EvTime(d("2027-03-28"))))
        val a = Occurrences.between(day, d("2027-03-28"), d("2027-03-28"), paris).single()
        assertEquals(23 * 3_600_000L, a.endMs - a.startMs)
        assertEquals(d("2027-03-28"), a.firstDay); assertEquals(d("2027-03-28"), a.lastDay)
    }

    @Test fun anAllDayEventIsADateEverywhereATimedOneIsAnInstant() {
        val birthday = listOf(Event("b", "Birthday", start = EvTime(d("2026-12-08")), rrule = Rrule.parse("FREQ=YEARLY")))
        for (zone in listOf(paris, tokyo, la)) {
            assertEquals(listOf("2026-12-08"), days(birthday, "2026-12-01", "2026-12-31", zone))
            assertEquals(listOf("2027-12-08"), days(birthday, "2027-12-08", "2027-12-08", zone))
            assertEquals(emptyList<String>(), days(birthday, "2026-12-09", "2026-12-09", zone))
        }
        val call = listOf(Event("c", "Call", start = at("2026-12-08", "23:30", "UTC"), end = at("2026-12-09", "00:00", "UTC")))
        assertEquals(listOf("2026-12-09"), days(call, "2026-12-01", "2026-12-31", tokyo))
        assertEquals(listOf("2026-12-08"), days(call, "2026-12-01", "2026-12-31", la))
        // found from either side of the date line when only that one day is asked
        assertEquals(listOf("2026-12-09"), days(call, "2026-12-09", "2026-12-09", tokyo))
        assertEquals(emptyList<String>(), days(call, "2026-12-08", "2026-12-08", tokyo))
        assertEquals(listOf("2026-12-08"), days(call, "2026-12-08", "2026-12-08", la))
    }

    @Test fun aFloatingTimeIsReadOnWhateverClockTheDeviceShows() {
        val walk = listOf(Event("f", "Walk", start = EvTime(d("2026-12-08"), LocalTime.of(7, 15)), rrule = Rrule.parse("FREQ=DAILY;COUNT=2")))
        assertEquals(listOf(utc("2026-12-07T22:15:00Z"), utc("2026-12-08T22:15:00Z")), Occurrences.between(walk, d("2026-12-01"), d("2026-12-31"), tokyo).map { it.startMs })
        assertEquals(listOf(utc("2026-12-08T15:15:00Z"), utc("2026-12-09T15:15:00Z")), Occurrences.between(walk, d("2026-12-01"), d("2026-12-31"), la).map { it.startMs })
        assertEquals(listOf("2026-12-08", "2026-12-09"), days(walk, "2026-12-01", "2026-12-31", tokyo))
    }

    @Test fun severalDaysAndAnEndAtMidnight() {
        val away = listOf(Event("m", "Away", start = EvTime(d("2026-12-24")), end = EvTime(d("2026-12-27"))))
        val o = Occurrences.between(away, d("2026-12-26"), d("2026-12-26"), paris).single()
        assertEquals(d("2026-12-24"), o.firstDay); assertEquals(d("2026-12-26"), o.lastDay)
        assertEquals(emptyList<String>(), days(away, "2026-12-27", "2026-12-27"))
        val late = listOf(Event("l", "Late", start = at("2026-12-08", "22:00"), end = at("2026-12-09", "00:00")))
        val l = Occurrences.between(late, d("2026-12-08"), d("2026-12-09"), paris).single()
        assertEquals(d("2026-12-08"), l.lastDay)
        assertEquals(emptyList<String>(), days(late, "2026-12-09", "2026-12-09"))
    }

    // ── old events shown today ──

    @Test fun anEventYearsOldIsFoundWithoutWalkingEveryDay() {
        val daily = listOf(Event("o1", "Daily", start = at("2001-01-01", "08:00"), rrule = Rrule.parse("FREQ=DAILY")))
        assertEquals(listOf("2026-12-08"), days(daily, "2026-12-08", "2026-12-08"))
        val the31st = listOf(Event("o2", "31st", start = EvTime(d("2000-01-31")), rrule = Rrule.parse("FREQ=MONTHLY")))
        assertEquals(listOf("2027-03-31"), days(the31st, "2027-03-01", "2027-04-30"))
        val leap = listOf(Event("o3", "Leap", start = EvTime(d("1996-02-29")), rrule = Rrule.parse("FREQ=YEARLY")))
        assertEquals(listOf("2028-02-29"), days(leap, "2028-02-01", "2028-03-31"))
        assertEquals(emptyList<String>(), days(leap, "2027-02-01", "2027-03-31"))
        // every other Monday since 6 January 2020: the 14th is one, the 7th is not
        val fortnight = listOf(Event("o4", "Fortnight", start = EvTime(d("2020-01-06")), rrule = Rrule.parse("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO")))
        assertEquals(listOf("2026-12-14"), days(fortnight, "2026-12-07", "2026-12-20"))
        val quarterly = listOf(Event("o5", "Quarterly", start = EvTime(d("2010-01-15")), rrule = Rrule.parse("FREQ=MONTHLY;INTERVAL=3")))
        assertEquals(listOf("2027-01-15"), days(quarterly, "2026-11-01", "2027-03-31"))
    }

    @Test fun theNextOccurrenceFromNow() {
        val all = weekly()
        val next = Occurrences.nextStart(all, all.first(), utc("2026-12-08T08:30:00Z") + 1, paris)!!
        assertEquals(d("2026-12-15"), next.firstDay)
        assertNull(Occurrences.nextStart(all, all.first(), utc("2027-01-01T00:00:00Z"), paris))
        assertTrue(Occurrences.nextStart(all, all.first(), 0L.coerceAtLeast(utc("2026-12-01T00:00:00Z")), paris)!!.firstDay == d("2026-12-08"))
    }
}

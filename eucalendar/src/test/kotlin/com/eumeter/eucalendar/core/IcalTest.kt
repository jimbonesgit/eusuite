package com.eumeter.eucalendar.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

/** Calendar files read and written (Ical.kt). Every event here is made up. */
class IcalTest {

    private fun cal(vararg body: String) = (listOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//test//EN") + body + "END:VCALENDAR").joinToString("\r\n")
    private fun event(vararg body: String) = (listOf("BEGIN:VEVENT") + body + "END:VEVENT").joinToString("\r\n")

    // ── lines ──

    @Test fun foldedLinesAreJoinedWhateverTheLineEnds() {
        assertEquals(listOf("SUMMARY:A long title", "UID:1"), Ical.unfold("SUMMARY:A lo\r\n ng \r\n\ttitle\r\nUID:1\r\n"))
        assertEquals(listOf("SUMMARY:A long title", "UID:1"), Ical.unfold("SUMMARY:A lo\n ng title\nUID:1"))
        assertEquals(listOf("A:1", "B:2"), Ical.unfold("﻿A:1\r\r\nB:2"))
    }

    @Test fun aLineIsANameItsParametersAndAValue() {
        val l = Ical.line("DTSTART;TZID=\"Europe/Paris\";VALUE=DATE-TIME:20261208T093000")!!
        assertEquals("DTSTART", l.name)
        assertEquals("Europe/Paris", l.params["TZID"])
        assertEquals("20261208T093000", l.value)
        // a colon or a semicolon inside a quoted parameter is not a cut
        val q = Ical.line("ATTENDEE;CN=\"Doe; Jane: Dr\";ROLE=CHAIR:mailto:jane@example.invalid")!!
        assertEquals("Doe; Jane: Dr", q.params["CN"])
        assertEquals("mailto:jane@example.invalid", q.value)
        assertNull(Ical.line("no colon here"))
        assertNull(Ical.line(":nameless"))
    }

    @Test fun textIsEscapedAndComesBack() {
        val s = "Milk, eggs; bread\nand a back\\slash"
        assertEquals("Milk\\, eggs\\; bread\\nand a back\\\\slash", Ical.escape(s))
        assertEquals(s, Ical.unescape(Ical.escape(s)))
        assertEquals("a\nb", Ical.unescape("a\\Nb"))
    }

    @Test fun aLongLineIsFoldedUnder75OctetsAndNeverInsideACharacter() {
        val line = "SUMMARY:" + "é".repeat(120)
        val folded = Ical.fold(line)
        for (piece in folded.split("\r\n")) assertTrue(piece.toByteArray(Charsets.UTF_8).size <= 75)
        assertEquals(listOf(line), Ical.unfold(folded))
    }

    // ── times ──

    @Test fun theFourKindsOfTime() {
        assertEquals(EvTime(LocalDate.of(2026, 12, 8)), Ical.time("20261208", mapOf("VALUE" to "DATE")))
        assertEquals(EvTime(LocalDate.of(2026, 12, 8)), Ical.time("20261208"))
        assertEquals(EvTime(LocalDate.of(2026, 12, 8), LocalTime.of(9, 30), "UTC"), Ical.time("20261208T093000Z"))
        assertEquals(EvTime(LocalDate.of(2026, 12, 8), LocalTime.of(9, 30), "Europe/Paris", "Europe/Paris"), Ical.time("20261208T093000", mapOf("TZID" to "Europe/Paris")))
        val floating = Ical.time("20261208T093000")!!
        assertTrue(floating.floating)
        assertFalse(floating.allDay)
        // dashes and colons are let through
        assertEquals(EvTime(LocalDate.of(2026, 12, 8), LocalTime.of(9, 30)), Ical.time("2026-12-08T09:30:00"))
        assertNull(Ical.time("someday"))
        assertNull(Ical.time("20261340"))
    }

    @Test fun outlooksZoneNamesAndZonesBehindAPathAreFound() {
        assertEquals("Europe/Berlin", Zones.resolve("W. Europe Standard Time"))
        assertEquals("America/New_York", Zones.resolve("Eastern Standard Time"))
        assertEquals("Europe/Paris", Zones.resolve("/freeassociation.sourceforge.net/Europe/Paris"))
        assertEquals("America/Argentina/Buenos_Aires", Zones.resolve("/x/America/Argentina/Buenos_Aires"))
        assertEquals("UTC", Zones.resolve("UTC"))
        assertNull(Zones.resolve("Customized Time Zone"))
        // a zone nobody knows: the clock time is kept as written, the name with it
        val t = Ical.time("20261208T093000", mapOf("TZID" to "Customized Time Zone"))!!
        assertTrue(t.floating)
        assertEquals("Customized Time Zone", t.tzid)
    }

    @Test fun durations() {
        assertEquals(Duration.ofMinutes(90), Ical.duration("PT1H30M"))
        assertEquals(Duration.ofDays(1), Ical.duration("P1D"))
        assertEquals(Duration.ofDays(14), Ical.duration("P2W"))
        assertEquals(Duration.ofMinutes(-15), Ical.duration("-PT15M"))
        assertNull(Ical.duration("P"))
        assertNull(Ical.duration("soon"))
    }

    // ── events ──

    @Test fun anEventWithEverythingRead() {
        val f = Ical.parse(cal(
            "X-WR-CALNAME:Work",
            event(
                "UID:abc-1@example.invalid", "DTSTAMP:20261201T000000Z",
                "DTSTART;TZID=Europe/Paris:20261208T093000", "DTEND;TZID=Europe/Paris:20261208T101500",
                "SUMMARY:Planning\\, part 2", "LOCATION:Room 4\\; upstairs", "DESCRIPTION:Bring:\\n- notes",
                "STATUS:CONFIRMED", "RRULE:FREQ=WEEKLY;BYDAY=TU;COUNT=4", "EXDATE;TZID=Europe/Paris:20261215T093000",
                "X-SOMETHING-ELSE:kept", "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER:-PT10M", "END:VALARM",
            ),
        ))!!
        assertEquals("Work", f.name)
        assertEquals(0, f.skipped)
        val e = f.events.single()
        assertEquals("abc-1@example.invalid", e.uid)
        assertEquals("Planning, part 2", e.summary)
        assertEquals("Room 4; upstairs", e.location)
        assertEquals("Bring:\n- notes", e.description)
        assertEquals("CONFIRMED", e.status)
        assertEquals(LocalTime.of(9, 30), e.start.time)
        assertEquals("Europe/Paris", e.start.zone)
        assertEquals(LocalTime.of(10, 15), e.end!!.time)
        assertEquals(Freq.WEEKLY, e.rrule!!.freq)
        assertEquals(4, e.rrule!!.count)
        assertEquals(1, e.exdates.size)
        assertEquals(10, e.reminderMin)
        assertEquals(listOf("X-SOMETHING-ELSE:kept"), e.extra)
    }

    @Test fun anAllDayEventAndOneGivenByItsLength() {
        val f = Ical.parse(cal(
            event("UID:d1", "DTSTART;VALUE=DATE:20261224", "DTEND;VALUE=DATE:20261227", "SUMMARY:Away"),
            event("UID:d2", "DTSTART:20261208T090000Z", "DURATION:PT45M", "SUMMARY:Call"),
            event("UID:d3", "DTSTART;VALUE=DATE:20261231", "DURATION:P2D", "SUMMARY:Two days"),
        ))!!
        val (away, call, two) = f.events
        assertTrue(away.allDay)
        assertEquals(LocalDate.of(2026, 12, 27), away.end!!.date)
        assertEquals(LocalTime.of(9, 45), call.end!!.time)
        assertEquals("UTC", call.end!!.zone)
        assertEquals(LocalDate.of(2027, 1, 2), two.end!!.date)
    }

    @Test fun whatIsNotUnderstoodIsKeptAndWrittenBack() {
        val text = cal(
            "BEGIN:VTIMEZONE", "TZID:Europe/Paris", "BEGIN:STANDARD", "DTSTART:19701025T030000", "TZOFFSETFROM:+0200", "TZOFFSETTO:+0100", "END:STANDARD", "END:VTIMEZONE",
            event("UID:k1", "DTSTART:20261208T090000", "SUMMARY:Kept", "ATTENDEE;CN=Someone:mailto:someone@example.invalid", "RRULE:FREQ=HOURLY;INTERVAL=3",
                "BEGIN:X-ODD", "X-INSIDE:1", "END:X-ODD"),
            "BEGIN:VTODO", "UID:t1", "SUMMARY:A task", "END:VTODO",
        )
        val f = Ical.parse(text)!!
        val e = f.events.single()
        // a rule eucalendar does not read: not a crash, not a guess; kept as written
        assertNull(e.rrule)
        assertEquals("FREQ=HOURLY;INTERVAL=3", e.rruleRaw)
        assertTrue(e.repeatNotRead)
        assertTrue(e.extra.any { it.startsWith("ATTENDEE") })
        assertTrue(e.extra.containsAll(listOf("BEGIN:X-ODD", "X-INSIDE:1", "END:X-ODD")))
        assertTrue(f.other.contains("BEGIN:VTIMEZONE") && f.other.contains("BEGIN:VTODO"))
        val again = Ical.parse(Ical.write(f.name, f.events, f.other))!!
        assertEquals(f.events, again.events)
        assertEquals(f.other, again.other)
    }

    @Test fun everyKindOfEventSurvivesAWriteAndARead() {
        val events = listOf(
            Event("w1", "Date", start = EvTime(LocalDate.of(2026, 12, 8)), end = EvTime(LocalDate.of(2026, 12, 10))),
            Event("w2", "Zone; with, marks\nand lines", "Somewhere", "Notes", EvTime(LocalDate.of(2026, 12, 8), LocalTime.of(9, 0), "Asia/Tokyo", "Asia/Tokyo"),
                EvTime(LocalDate.of(2026, 12, 8), LocalTime.of(10, 0), "Asia/Tokyo", "Asia/Tokyo"), reminderMin = 30),
            Event("w3", "Utc", start = EvTime(LocalDate.of(2026, 12, 8), LocalTime.of(9, 0), "UTC")),
            Event("w4", "Floating", start = EvTime(LocalDate.of(2026, 12, 8), LocalTime.of(7, 15)), rrule = Rrule.parse("FREQ=MONTHLY;BYDAY=-1FR;UNTIL=20270630T000000Z"),
                rruleRaw = "FREQ=MONTHLY;BYDAY=-1FR;UNTIL=20270630T000000Z", exdates = listOf(EvTime(LocalDate.of(2027, 1, 29), LocalTime.of(7, 15)))),
            Event("w4", "Floating, moved", start = EvTime(LocalDate.of(2027, 2, 27), LocalTime.of(8, 0)), recurrenceId = EvTime(LocalDate.of(2027, 2, 26), LocalTime.of(7, 15)), status = "TENTATIVE"),
        )
        val back = Ical.parse(Ical.write("Mine", events))!!
        assertEquals("Mine", back.name)
        assertEquals(events.map { it.copy(rruleRaw = it.rrule?.format()) }, back.events)
    }

    @Test fun aMalformedFileNeverThrowsAndSaysWhatItCould() {
        // not a calendar at all
        assertNull(Ical.parse("Dear all,\nthe meeting moves to Thursday.\n"))
        assertNull(Ical.parse(""))
        assertNull(Ical.parse("<html><body>Sign in to continue</body></html>"))
        // a calendar with rubbish inside: the good event comes in, the bad ones are counted
        val f = Ical.parse(cal(
            "garbage line with no sense",
            event("UID:bad1", "SUMMARY:No start at all"),
            event("UID:bad2", "DTSTART:tomorrow-ish", "SUMMARY:A start nobody can read"),
            event("UID:ok", "DTSTART:20261208T090000", "DTEND;VALUE=DATE:20261209", "RRULE:FREQ=WEEKLY;BYDAY=XX", "EXDATE:nonsense,20261215T090000", "SUMMARY:Good enough"),
            "BEGIN:VEVENT", "UID:cut", "DTSTART:20261210T090000", "SUMMARY:The file ends before the event does",
        ).removeSuffix("\r\nEND:VCALENDAR"))!!
        assertEquals(2, f.skipped)
        assertEquals(listOf("ok", "cut"), f.events.map { it.uid })
        val ok = f.events.first()
        // an end of another kind than the start is dropped; a rule that is not one is kept as text; the readable EXDATE stays
        assertNull(ok.end)
        assertNull(ok.rrule)
        assertEquals("FREQ=WEEKLY;BYDAY=XX", ok.rruleRaw)
        assertEquals(1, ok.exdates.size)
    }

    @Test fun anEventWithNoUidGetsTheSameOneEveryRead() {
        val text = cal(event("DTSTART:20261208T090000", "SUMMARY:Nameless"))
        val a = Ical.parse(text)!!.events.single().uid
        assertTrue(a.startsWith("eucalendar-"))
        assertEquals(a, Ical.parse(text)!!.events.single().uid)
    }

    @Test fun eventsWithNoCalendarAroundThemAreStillRead() {
        assertNotNull(Ical.parse(event("UID:bare", "DTSTART:20261208T090000")))
    }

    // ── a newer export of the same calendar ──

    @Test fun reimportUpdatesByUidAndNeverDoubles() {
        fun e(uid: String, title: String, day: Int) = Event(uid, title, start = EvTime(LocalDate.of(2026, 12, day)))
        val kept = listOf(e("a", "Alpha", 1), e("b", "Beta", 2), e("c", "Gamma", 3))
        val file = listOf(e("b", "Beta, moved", 5), e("c", "Gamma", 3), e("d", "Delta", 6), e("d", "Delta, said twice", 7))
        val r = Reimport.merge(kept, file)
        assertEquals(listOf("a", "b", "c", "d"), r.events.map { it.uid })
        assertEquals("Beta, moved", r.events[1].summary)
        assertEquals("Delta, said twice", r.events[3].summary)
        assertEquals(1, r.added); assertEquals(1, r.updated); assertEquals(1, r.same); assertEquals(1, r.kept)
        // the same file again changes nothing
        val again = Reimport.merge(r.events, file)
        assertEquals(r.events, again.events)
        assertEquals(0, again.added); assertEquals(0, again.updated)
        assertEquals(2, Reimport.shared(kept, file + e("b", "x", 1)))
    }

    @Test fun aChangedOccurrenceIsItsOwnRowInAReimport() {
        val master = Event("r", "Weekly", start = EvTime(LocalDate.of(2026, 12, 1), LocalTime.of(9, 0)), rrule = Rrule.parse("FREQ=WEEKLY"))
        val moved = Event("r", "Weekly, moved", start = EvTime(LocalDate.of(2026, 12, 9), LocalTime.of(9, 0)), recurrenceId = EvTime(LocalDate.of(2026, 12, 8), LocalTime.of(9, 0)))
        val r = Reimport.merge(listOf(master), listOf(master, moved))
        assertEquals(2, r.events.size)
        assertEquals(1, r.added); assertEquals(1, r.same)
    }
}

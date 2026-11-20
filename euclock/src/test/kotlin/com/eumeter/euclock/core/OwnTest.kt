package com.eumeter.euclock.core

import com.eumeter.common.ClockUse
import com.eumeter.common.FamilyClock
import com.eumeter.common.FamilyClock.Time
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class OwnTest {
    private val zone = TimeZone.getTimeZone("Europe/London")

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long = Calendar.getInstance(zone).apply {
        clear(); set(y, mo - 1, d, h, mi, 0)
    }.timeInMillis

    // 2026-11-16 is a Monday
    private val mon0600 = at(2026, 11, 16, 6, 0)

    @Test fun dailyRingsTodayThenTomorrow() {
        assertEquals(at(2026, 11, 16, 7, 30), OwnTimes.next(Time(7, 30), mon0600, zone))
        assertEquals(at(2026, 11, 17, 5, 0), OwnTimes.next(Time(5, 0), mon0600, zone))
    }

    @Test fun weekdaysSkipTheWeekend() {
        val fri2300 = at(2026, 11, 20, 23, 0)
        assertEquals(at(2026, 11, 23, 7, 0), OwnTimes.next(Time(7, 0, setOf(1, 2, 3, 4, 5)), fri2300, zone))
        assertEquals(at(2026, 11, 21, 9, 0), OwnTimes.next(Time(9, 0, setOf(6, 7)), fri2300, zone))
    }

    @Test fun aDatedOneOffRingsOnItsDayOrNever() {
        val t = Time(8, 0, once = true, date = "2026-11-18")
        assertEquals(at(2026, 11, 18, 8, 0), OwnTimes.next(t, mon0600, zone))
        assertNull(OwnTimes.next(t, at(2026, 11, 19, 0, 0), zone))
    }

    @Test fun ringsInTheDayAheadAndOffMeansNone() {
        val a = OwnAlarm("a", times = listOf(Time(7, 0), Time(19, 0, setOf(1))))
        assertEquals(listOf(at(2026, 11, 16, 7, 0), at(2026, 11, 16, 19, 0)), a.ringsIn(mon0600, mon0600 + 86_400_000L - 1, zone))
        assertEquals(emptyList<Long>(), a.copy(armed = false).ringsIn(mon0600, mon0600 + 86_400_000L, zone))
        assertNull(a.copy(armed = false).nextAt(mon0600, zone))
        assertTrue(OwnAlarm("o", times = listOf(Time(7, 0, once = true))).oneShot)
        assertFalse(a.oneShot)
    }

    @Test fun signalsCoverAlarmsTimersAndSnoozesButNotARingInProgress() {
        val alarm = OwnAlarm("a", times = listOf(Time(7, 0)))
        val ringing = OwnAlarm("b", times = listOf(Time(8, 0)))
        val timer = OwnTimer("t", "", FamilyClock.Run(mon0600, 60_000L))
        val paused = OwnTimer("p", "", FamilyClock.Run(mon0600, 60_000L, pauseStartedAt = mon0600 + 10))
        val book = OwnBook(listOf(alarm, ringing), listOf(timer, paused), listOf(OwnRing("b", false, mon0600, snoozedUntil = mon0600 + 600_000L)))
        val s = book.signals(mon0600 + 1, zone)
        assertEquals(listOf("t" to OwnBook.Signal.TIMER, "b" to OwnBook.Signal.SNOOZE, "a" to OwnBook.Signal.ALARM), s.map { it.id to it.kind })
        assertEquals(mon0600 + 60_000L, s.first().at)
    }

    @Test fun theBookRoundTripsThroughItsFile() {
        val book = OwnBook(
            listOf(OwnAlarm("a", "Wake", listOf(Time(7, 0, setOf(1, 5)), Time(6, 0, once = true, date = "2026-12-01")), true, "up", listOf(5, 10))),
            listOf(OwnTimer("t", "Tea", FamilyClock.Run(1L, 180_000L, 5L, null, null))),
            listOf(OwnRing("a", false, 9L, listOf(10L), 20L, 15L)),
        )
        assertEquals(book, OwnBook.parse(book.toJson()))
        assertEquals(OwnBook(), OwnBook.parse("not json"))
    }

    @Test fun handOverCarriesEverythingEumeterNeeds() {
        val a = OwnAlarm("a", "Wake", listOf(Time(7, 0)), armed = false, message = "m", snooze = listOf(5))
        val e = OwnBook(alarms = listOf(a)).handOver().single()
        assertEquals(FamilyClock.Edit(kind = FamilyClock.Kind.ALARM, name = "Wake", times = listOf(Time(7, 0)), message = "m", snooze = listOf(5), armed = false), e)
        assertNull(OwnBook(alarms = listOf(a.copy(name = ""))).handOver().single().name)
    }

    @Test fun timersPauseResumeAndExtend() {
        val t = OwnTimer("t", "", FamilyClock.Run(0L, 60_000L))
        val p = t.paused(10_000L)
        assertNull(p.run.dueAt)
        val r = p.resumed(20_000L)
        assertEquals(70_000L, r.run.dueAt)
        assertEquals(130_000L, r.extended(60_000L).run.dueAt)
        assertEquals(60_000L, r.finished(70_000L).run.elapsedMs(999_999L))
    }

    // ── C2: assigning, and the clock-use rows ─────────────────────────────

    @Test fun assignmentsReplaceThePendingOneAndSurviveTheFile() {
        val pending = Assigned("r1", "", "", 0L)
        val done = Assigned("r1", "uid-1", "Reading", 50L)
        val b = Book().assign(pending).assign(done).assign(Assigned("r1#2", "uid-2", "Running", 60L))
        assertEquals(listOf(done), b.assignedTo("r1"))
        assertEquals(listOf("uid-2", "uid-1"), b.knownMetrics().map { it.metricUid })
        assertEquals(b.assigned, BookFiles.readAssigned(BookFiles.writeAssigned(b.assigned)))
        assertEquals(listOf(pending), BookFiles.readAssigned(BookFiles.writeAssigned(listOf(pending))))
        // deleting the run takes its assignments with it
        val withRun = b.copy(runs = listOf(RunRow("r1", 0, 1, 1, 0, 0)))
        assertTrue(withRun.delete("r1").assigned.isEmpty())
    }

    @Test fun rowsAreOnePerRunAndPerLap() {
        val book = Book(
            runs = listOf(RunRow("r", 1_000L, 61_000L, 59_000L, 1_000L, 60, tags = listOf("work", "deep"))),
            laps = listOf(LapRow("r", 1, 21_000L, 20_000L, 20_000L), LapRow("r", 2, 41_000L, 40_000L, 20_000L)),
        )
        val rows = ClockRows.fromBook(book)
        assertEquals(listOf(ClockUse.RUN, ClockUse.LAP, ClockUse.LAP), rows.map { it.kind })
        assertEquals(59L, rows[0].value)
        assertEquals("work; deep", rows[0].subject)
        assertEquals(21_000L - 20_000L, rows[1].start)
        val s = ClockUse.summary(rows)
        assertEquals(listOf(1_000L to 2), s.lapsPerRun)
        assertEquals(59L, s.perTag.first { it.first == "work" }.second)
    }

    @Test fun lengthsAreReadAsPeopleWriteThem() {
        assertEquals(600L, TimeText.parseLength("10"))
        assertEquals(150L, TimeText.parseLength("2.5"))
        assertEquals(90L, TimeText.parseLength("1:30"))
        assertEquals(3723L, TimeText.parseLength("1:02:03"))
        assertNull(TimeText.parseLength("soon"))
        assertNull(TimeText.parseLength("0"))
    }

    @Test fun zonesSayHowTheyStand() {
        val london = TimeZone.getTimeZone("Europe/London")
        val tokyo = TimeZone.getTimeZone("Asia/Tokyo")
        val kolkata = TimeZone.getTimeZone("Asia/Kolkata")
        val noon = at(2026, 11, 16, 12, 0)
        assertEquals("9 h ahead", Zones.relative(tokyo, london, noon))
        assertEquals("5 h 30 min ahead", Zones.relative(kolkata, london, noon))
        assertEquals("Same time", Zones.relative(london, london, noon))
        assertEquals("9 h ahead · tomorrow", Zones.relative(tokyo, london, at(2026, 11, 16, 20, 0)))
        assertEquals("UTC+5:30", Zones.offset(kolkata, noon))
        assertEquals("New York", Zones.city("America/New_York"))
        assertEquals("Tokyo", Zones.search(listOf("America/New_York", "Asia/Tokyo"), "tok").single().let(Zones::city))
    }
}

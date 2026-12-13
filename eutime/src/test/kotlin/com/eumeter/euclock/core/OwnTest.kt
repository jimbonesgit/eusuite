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

    // eumeter's rules work in the phone's zone
    init { TimeZone.setDefault(zone) }

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long = Calendar.getInstance(zone).apply {
        clear(); set(y, mo - 1, d, h, mi, 0)
    }.timeInMillis

    // 2026-11-16 is a Monday
    private val mon0600 = at(2026, 11, 16, 6, 0)

    // An own alarm is eumeter's alarm config, rung by eumeter's own rules (ui-core AlarmSpec).
    private fun alarm(id: String, alarms: String, name: String = "", on: Boolean = true, extra: String = "") =
        OwnAlarm(id, name, """{"alarms":$alarms,"alarmsOn":$on$extra}""")

    @Test fun dailyRingsTodayThenTomorrow() {
        assertEquals(at(2026, 11, 16, 7, 30), alarm("a", """[{"anchor":"07:30"}]""").nextAt(mon0600))
        assertEquals(at(2026, 11, 17, 5, 0), alarm("a", """[{"anchor":"05:00"}]""").nextAt(mon0600))
    }

    @Test fun weekdaysSkipTheWeekend() {
        val fri2300 = at(2026, 11, 20, 23, 0)
        assertEquals(at(2026, 11, 23, 7, 0), alarm("a", """[{"anchor":"MON,TUE,WED,THU,FRI 07:00"}]""").nextAt(fri2300))
        assertEquals(at(2026, 11, 21, 9, 0), alarm("a", """[{"anchor":"SAT,SUN 09:00"}]""").nextAt(fri2300))
    }

    @Test fun aDatedOneOffRingsOnItsDayOrNever() {
        val a = alarm("a", """[{"anchor":"08:00","once":true,"date":"2026-11-18"}]""")
        assertEquals(at(2026, 11, 18, 8, 0), a.nextAt(mon0600))
        assertNull(a.nextAt(at(2026, 11, 19, 0, 0)))
        assertTrue(a.oneShot)
    }

    @Test fun eumetersRicherTimesRingHereToo() {
        // every 90 minutes, day-anchored at midnight: 06:00 → 07:30
        assertEquals(at(2026, 11, 16, 7, 30), alarm("a", """[{"every":90}]""").nextAt(mon0600))
        // the 1st and 15th of the month
        assertEquals(at(2026, 12, 1, 4, 0), alarm("a", """[{"anchor":"1,15 04:00"}]""").nextAt(mon0600))
    }

    @Test fun ringsInTheDayAheadAndOffMeansNone() {
        val a = alarm("a", """[{"anchor":"07:00"},{"anchor":"MON 19:00"}]""")
        assertEquals(listOf(at(2026, 11, 16, 7, 0), at(2026, 11, 16, 19, 0)), a.ringsIn(mon0600, mon0600 + 86_400_000L - 1))
        assertEquals(emptyList<Long>(), a.withArmed(false).ringsIn(mon0600, mon0600 + 86_400_000L))
        assertNull(a.withArmed(false).nextAt(mon0600))
        assertFalse(a.oneShot)
    }

    @Test fun signalsCoverAlarmsTimersAndSnoozesButNotARingInProgress() {
        val alarm = alarm("a", """[{"anchor":"07:00"}]""")
        val ringing = alarm("b", """[{"anchor":"08:00"}]""")
        val timer = OwnTimer("t", "", FamilyClock.Run(mon0600, 60_000L))
        val paused = OwnTimer("p", "", FamilyClock.Run(mon0600, 60_000L, pauseStartedAt = mon0600 + 10))
        val book = OwnBook(listOf(alarm, ringing), listOf(timer, paused), listOf(OwnRing("b", false, mon0600, snoozedUntil = mon0600 + 600_000L)))
        val s = book.signals(mon0600 + 1)
        assertEquals(listOf("t" to OwnBook.Signal.TIMER, "b" to OwnBook.Signal.SNOOZE, "a" to OwnBook.Signal.ALARM), s.map { it.id to it.kind })
        assertEquals(mon0600 + 60_000L, s.first().at)
    }

    @Test fun theBookRoundTripsThroughItsFile() {
        val book = OwnBook(
            listOf(alarm("a", """[{"anchor":"MON,FRI 07:00"}]""", "Wake", extra = ""","alarmSound":"system","snoozeMinutes":[5,10]""")),
            listOf(OwnTimer("t", "Tea", FamilyClock.Run(1L, 180_000L, 5L, null, null), sound = "content://s")),
            listOf(OwnRing("a", false, 9L, listOf(10L), 20L, 15L, sound = "")),
        )
        assertEquals(book, OwnBook.parse(book.toJson()))
        assertEquals(OwnBook(), OwnBook.parse("not json"))
    }

    @Test fun anAlarmFromBeforeTheOneModelIsReadAsEumetersConfig() {
        val old = """{"v":1,"alarms":[{"id":"a","name":"Wake","armed":false,"message":"up","times":[{"h":7,"m":0,"days":[1,5]}],"snooze":[5]}]}"""
        val a = OwnBook.parse(old).alarms.single()
        assertEquals("Wake", a.name)
        assertFalse(a.armed)
        assertEquals("up", a.message)
        assertEquals(listOf(5), a.snooze)
        assertEquals("", a.sound)   // random, eumeter's default
        assertEquals(listOf(Time(7, 0, setOf(1, 5))), a.times)
    }

    @Test fun anEditIsEumetersPatchAndTheSoundIsKeptWhereEumeterKeepsIt() {
        val a = OwnAlarm("a").edited(FamilyClock.Edit(kind = FamilyClock.Kind.ALARM, name = "Wake",
            alarms = """[{"anchor":"07:00"},{"random":{"from":"08:00","to":"09:00","seed":"x"}}]""", sound = "system", snooze = emptyList()))
        assertEquals("Wake", a.name)
        assertEquals("system", a.sound)
        assertEquals(emptyList<Int>(), a.snooze)
        assertTrue(a.armed)
        assertEquals(1, a.times.size)   // the random window is a richer time, kept in the array
        assertEquals("", a.edited(FamilyClock.Edit(kind = FamilyClock.Kind.ALARM, sound = "")).sound)
    }

    @Test fun handOverCarriesEverythingEumeterNeeds() {
        val a = alarm("a", """[{"anchor":"07:00"}]""", "Wake", on = false, extra = ""","alarmMessage":"m","snoozeMinutes":[5],"alarmSound":"system"""")
        val e = OwnBook(alarms = listOf(a)).handOver().single()
        assertEquals(FamilyClock.Edit(kind = FamilyClock.Kind.ALARM, name = "Wake", alarms = """[{"anchor":"07:00"}]""",
            message = "m", snooze = listOf(5), armed = false, sound = "system"), e)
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

    // ── a ring left in the book past its hour (2026-12-13) ──
    // Two rang at once and nobody answered: the one ring service wrote off only the ring it was sounding, and
    // the other stayed in the book. Its alarm then waited for that ring for good: on, and never signalled again.

    @Test fun aRingLeftPastItsHourNoLongerHoldsItsAlarmBack() {
        val a = alarm("a", """[{"anchor":"07:30"}]""")
        val rangYesterday = at(2026, 11, 15, 7, 30)
        val book = OwnBook(alarms = listOf(a), rings = listOf(OwnRing("a", timer = false, firedAt = rangYesterday)))
        assertEquals(listOf(OwnBook.Signal("a", at(2026, 11, 16, 7, 30), OwnBook.Signal.ALARM)), book.signals(mon0600))
        assertEquals(listOf("a"), book.staleRings(mon0600).map { it.id })
    }

    @Test fun aRingStillSoundingOrSnoozedHoldsItsAlarmAsBefore() {
        val a = alarm("a", """[{"every":30}]""")
        val sounding = OwnBook(alarms = listOf(a), rings = listOf(OwnRing("a", timer = false, firedAt = mon0600 - 10 * 60_000L)))
        assertTrue(sounding.signals(mon0600).none { it.kind == OwnBook.Signal.ALARM })
        assertTrue(sounding.staleRings(mon0600).isEmpty())
        // snoozed: however long ago it first rang, it is coming back
        val snoozed = OwnBook(alarms = listOf(a), rings = listOf(
            OwnRing("a", timer = false, firedAt = mon0600 - 3 * 3_600_000L, snoozedUntil = mon0600 + 60_000L, ringingSince = mon0600 - 3 * 3_600_000L)))
        assertEquals(listOf(OwnBook.Signal.SNOOZE), snoozed.signals(mon0600).map { it.kind })
        assertTrue(snoozed.staleRings(mon0600).isEmpty())
    }

    // ── an alarm whose time passed without its signal: eumeter's rule (ui-core LateFire) ──

    @Test fun aOneOffMissedWhileThePhoneWasOffIsWrittenOffNotRungTomorrow() {
        val due = at(2026, 11, 16, 5, 0)                                   // set for 05:00, the phone off until 05:58
        val book = OwnBook(alarms = listOf(alarm("a", """[{"anchor":"05:00","once":true}]""")))
        assertTrue(book.alarm("a")!!.oneShot)
        // what the arming did until now: nothing looked, the next 05:00 (tomorrow) was simply set
        assertEquals(at(2026, 11, 17, 5, 0), book.alarm("a")!!.nextAt(mon0600))
        val lost = book.lostAlarms(mapOf("a" to due), mon0600, upForMs = 2 * 60_000L)
        assertEquals(listOf(OwnBook.Lost("a", due, com.eumeter.ui.time.LateFire.PHONE_WAS_OFF)), lost)
        // off even a moment before: no grace, the signal died with the restart
        assertEquals(1, book.lostAlarms(mapOf("a" to due), due + 20_000L, upForMs = 5_000L).size)
    }

    @Test fun aLostSignalOnARunningPhoneRingsLateWithinHalfAnHourThenIsWrittenOff() {
        val due = at(2026, 11, 16, 5, 50)
        val up = 24 * 3600_000L
        val book = OwnBook(alarms = listOf(alarm("a", """[{"anchor":"05:50"}]""")))
        assertEquals(com.eumeter.ui.time.LateFire.RING_LATE, book.lostAlarms(mapOf("a" to due), mon0600, up).single().verdict)
        assertEquals(com.eumeter.ui.time.LateFire.TOO_LATE, book.lostAlarms(mapOf("a" to due), due + 31 * 60_000L, up).single().verdict)
        // within its grace the signal is still on its way
        assertTrue(book.lostAlarms(mapOf("a" to due), due + 60_000L, up).isEmpty())
        // one still to come, one that rang (its ring is in the book), one switched off, one deleted: none is lost
        assertTrue(book.lostAlarms(mapOf("a" to mon0600 + 60_000L), mon0600, up).isEmpty())
        assertTrue(book.put(OwnRing("a", timer = false, firedAt = due)).lostAlarms(mapOf("a" to due), mon0600, up).isEmpty())
        assertTrue(OwnBook(alarms = listOf(alarm("a", """[{"anchor":"05:50"}]""", on = false))).lostAlarms(mapOf("a" to due), mon0600, up).isEmpty())
        assertTrue(OwnBook().lostAlarms(mapOf("a" to due), mon0600, up).isEmpty())
    }

    @Test fun answeringOneRingLeavesTheOtherSounding() {
        val book = OwnBook(rings = listOf(
            OwnRing("a", timer = false, firedAt = mon0600 - 60_000L),
            OwnRing("b", timer = false, firedAt = mon0600 - 30_000L),
            OwnRing("c", timer = false, firedAt = mon0600 - 90_000L, snoozedUntil = mon0600 + 60_000L),
            OwnRing("d", timer = true, firedAt = mon0600 - 2 * OwnRing.MAX_RING_MS),
        ))
        assertEquals("b", book.soundingBeside("a", mon0600)?.id)          // not the snoozed one, not the one past its hour
        assertEquals("a", book.soundingBeside("b", mon0600)?.id)
        assertNull(book.dropRing("b").soundingBeside("a", mon0600))        // a single ring: Off leaves silence
    }
}

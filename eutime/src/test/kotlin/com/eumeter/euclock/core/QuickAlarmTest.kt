package com.eumeter.euclock.core

import com.eumeter.common.FamilyClock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** The quick alarm (U20), the system's clock intents (U76) and a clock or zone change under an own alarm (U61). */
class QuickAlarmTest {
    private val london = TimeZone.getTimeZone("Europe/London")
    private val before = TimeZone.getDefault()

    init { TimeZone.setDefault(london) }
    @After fun putBack() { TimeZone.setDefault(before) }

    private fun at(zone: TimeZone, y: Int, mo: Int, d: Int, h: Int, mi: Int): Long = Calendar.getInstance(zone).apply {
        clear(); set(y, mo - 1, d, h, mi, 0)
    }.timeInMillis

    // ── the time the dial opens on ──

    @Test fun `from noon to the small hours the dial opens on seven`() {
        assertEquals("07:00", QuickAlarm.suggest(at(london, 2026, 11, 16, 22, 48), london))
        assertEquals("07:00", QuickAlarm.suggest(at(london, 2026, 11, 16, 12, 0), london))
        assertEquals("07:00", QuickAlarm.suggest(at(london, 2026, 11, 16, 2, 10), london))
    }

    @Test fun `in the morning it opens on the next whole hour at least half an hour away`() {
        assertEquals("10:00", QuickAlarm.suggest(at(london, 2026, 11, 16, 9, 20), london))
        assertEquals("11:00", QuickAlarm.suggest(at(london, 2026, 11, 16, 9, 45), london))
        assertEquals("07:00", QuickAlarm.suggest(at(london, 2026, 11, 16, 6, 0), london))
    }

    // ── the edit OK saves ──

    @Test fun `OK on the dial is a one-off alarm, on, snooze ten, named by its time`() {
        val e = QuickAlarm.edit("07:00")!!
        assertEquals(FamilyClock.Kind.ALARM, e.kind)
        assertNull(e.uid)
        assertEquals("Alarm 07:00", e.name)
        assertEquals(listOf(10), e.snooze)
        assertEquals(true, e.armed)
        // through the same patch as the editor's save: the own book rings it at the next 07:00, once
        val a = OwnAlarm("a").edited(e)
        val now = at(london, 2026, 11, 16, 21, 48)
        assertTrue(a.armed)
        assertTrue(a.oneShot)
        assertEquals(at(london, 2026, 11, 17, 7, 0), a.nextAt(now))
        assertEquals(a.nextAt(now), QuickAlarm.nextAt("07:00", now, london))
    }

    @Test fun `days make it weekly, all seven daily, and a label names it`() {
        val weekdays = OwnAlarm("a").edited(QuickAlarm.edit("06:30", "Work", listOf(1, 2, 3, 4, 5))!!)
        assertEquals("Work", weekdays.name)
        assertFalse(weekdays.oneShot)
        // Friday 20:00 → Monday 06:30
        assertEquals(at(london, 2026, 11, 23, 6, 30), weekdays.nextAt(at(london, 2026, 11, 20, 20, 0)))
        val daily = OwnAlarm("b").edited(QuickAlarm.edit("06:30", days = (1..7).toList())!!)
        assertFalse(daily.oneShot)
        assertEquals(at(london, 2026, 11, 21, 6, 30), daily.nextAt(at(london, 2026, 11, 20, 20, 0)))
    }

    @Test fun `a time that isn't one makes no edit`() {
        assertNull(QuickAlarm.edit("25:00"))
        assertNull(QuickAlarm.edit("seven"))
        assertNull(QuickAlarm.edit(""))
    }

    @Test fun `the word after the save says how long until it rings`() {
        val now = at(london, 2026, 11, 16, 21, 48)
        assertEquals("Rings in 9 h 12 min", QuickAlarm.ringsIn(at(london, 2026, 11, 17, 7, 0), now))
        assertEquals("Rings in 5 min", QuickAlarm.ringsIn(now + 5 * 60_000L, now))
        assertEquals("Rings in 1 min", QuickAlarm.ringsIn(now + 20_000L, now))
        assertEquals("Rings in 2 d 0 h", QuickAlarm.ringsIn(now + 2 * 86_400_000L, now))
    }

    // ── Android's clock intents ──

    // 2026-12-08, second pass: "Next: … in" and "Rings in" are one rule, up to the minute
    @Test fun `how long until is the sum done from the clock`() {
        val now = at(london, 2026, 11, 16, 23, 58) + 30_000L
        assertEquals("7 h 32 min", QuickAlarm.gap(at(london, 2026, 11, 17, 7, 30), now))
        assertEquals("Rings in " + QuickAlarm.gap(now + 90_000L, now), QuickAlarm.ringsIn(now + 90_000L, now))
        assertEquals("1 min", QuickAlarm.gap(now + 1_000L, now))
        assertEquals("under a minute", QuickAlarm.gap(now, now))
    }

    @Test fun `set alarm with an hour is that time, minutes defaulting to nought`() {
        assertEquals(SystemAsk.Alarm("07:00"), SystemAsk.of(SystemAsk.SET_ALARM, hour = 7))
        assertEquals(SystemAsk.Alarm("07:45", "Bins", skipUi = true), SystemAsk.of(SystemAsk.SET_ALARM, hour = 7, minutes = 45, message = " Bins ", skipUi = true))
    }

    @Test fun `set alarm without a usable hour opens the dial even when asked to skip it`() {
        val none = SystemAsk.of(SystemAsk.SET_ALARM, skipUi = true)
        assertEquals(SystemAsk.Alarm(null, skipUi = true), none)
        assertFalse(none!!.silent)
        assertFalse(SystemAsk.of(SystemAsk.SET_ALARM, hour = 31, skipUi = true)!!.silent)
        assertTrue(SystemAsk.of(SystemAsk.SET_ALARM, hour = 7, skipUi = true)!!.silent)
        assertFalse(SystemAsk.of(SystemAsk.SET_ALARM, hour = 7)!!.silent)
    }

    @Test fun `the calendar's days become Monday-first days`() {
        // Calendar: Sunday = 1, Monday = 2 … Saturday = 7
        val ask = SystemAsk.of(SystemAsk.SET_ALARM, hour = 6, minutes = 30, calendarDays = listOf(Calendar.MONDAY, Calendar.FRIDAY, Calendar.SUNDAY, 9)) as SystemAsk.Alarm
        assertEquals(listOf(1, 5, 7), ask.days)
        val a = OwnAlarm("a").edited(QuickAlarm.edit(ask.hhmm!!, ask.label, ask.days)!!)
        // Tuesday 2026-11-17 08:00 → Friday 06:30
        assertEquals(at(london, 2026, 11, 20, 6, 30), a.nextAt(at(london, 2026, 11, 17, 8, 0)))
    }

    @Test fun `set timer takes a length from a second to a day`() {
        assertEquals(SystemAsk.Timer(300, "Tea", skipUi = true), SystemAsk.of(SystemAsk.SET_TIMER, lengthSecs = 300, message = "Tea", skipUi = true))
        assertTrue(SystemAsk.of(SystemAsk.SET_TIMER, lengthSecs = 300, skipUi = true)!!.silent)
        assertEquals(SystemAsk.Timer(null, skipUi = true), SystemAsk.of(SystemAsk.SET_TIMER, skipUi = true))
        assertFalse(SystemAsk.of(SystemAsk.SET_TIMER, skipUi = true)!!.silent)
        assertEquals(SystemAsk.Timer(null), SystemAsk.of(SystemAsk.SET_TIMER, lengthSecs = 0))
        assertEquals(SystemAsk.Timer(null), SystemAsk.of(SystemAsk.SET_TIMER, lengthSecs = 90_000))
    }

    @Test fun `the two show intents and anything else`() {
        assertEquals(SystemAsk.ShowAlarms, SystemAsk.of(SystemAsk.SHOW_ALARMS))
        assertEquals(SystemAsk.ShowTimers, SystemAsk.of(SystemAsk.SHOW_TIMERS))
        assertNull(SystemAsk.of("android.intent.action.MAIN"))
        assertNull(SystemAsk.of(null))
    }

    // ── a zone or clock change under an own alarm (the receiver asks the engine for its signals again) ──

    @Test fun `after a zone change the signals are worked out from the new wall clock`() {
        val book = OwnBook().put(OwnAlarm("a").edited(QuickAlarm.edit("07:00", days = (1..7).toList())!!))
        val now = at(london, 2026, 11, 16, 21, 0)
        assertEquals(at(london, 2026, 11, 17, 7, 0), book.signals(now).single().at)
        // the phone lands in New York: the same instant is 16:00 there, and 07:00 is the New York morning
        val newYork = TimeZone.getTimeZone("America/New_York")
        TimeZone.setDefault(newYork)
        val again = book.signals(now).single()
        assertEquals(at(newYork, 2026, 11, 17, 7, 0), again.at)
        assertEquals("a", again.id)
    }

    @Test fun `after the clock is set forward a one-off still rings at its time, never in the past`() {
        val book = OwnBook().put(OwnAlarm("a").edited(QuickAlarm.edit("07:00")!!))
        val set = at(london, 2026, 11, 16, 21, 0)
        assertEquals(at(london, 2026, 11, 17, 7, 0), book.signals(set).single().at)
        // the clock is put forward past it by hand: the next 07:00 is the day after
        val forward = at(london, 2026, 11, 17, 9, 0)
        val s = book.signals(forward).single()
        assertNotNull(s)
        assertEquals(at(london, 2026, 11, 18, 7, 0), s.at)
    }
}

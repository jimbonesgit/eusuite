package com.eumeter.ui.time

import com.eumeter.common.FamilyClock
import com.eumeter.common.FamilyClock.Kind
import com.eumeter.common.FamilyClock.Time
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * The seam ops eutime uses (ClockDoor: clock-edit, clock-arm, clock-list's
 * reading) go through ClockConfig. These pin that an edit coming through the
 * seam (as JSON, the way eutime sends it) writes exactly the config
 * eumeter's own editor and engines read — and never touches what eutime
 * doesn't speak of.
 */
class ClockConfigTest {

    /** What arrives over the seam: the edit as eutime serialises it. */
    private fun viaSeam(e: FamilyClock.Edit): FamilyClock.Edit = FamilyClock.Edit.parse(e.toJson())!!

    @Test fun `an alarm and a reminder made in eutime are marked to stay off eumeter's home too`() {
        val alarm = ClockConfig.newConfig(viaSeam(FamilyClock.Edit(kind = Kind.ALARM, times = listOf(Time(7, 30)))))
        val reminder = ClockConfig.newConfig(viaSeam(FamilyClock.Edit(kind = Kind.REMINDER, text = "Call the bank", times = listOf(Time(17, 0, once = true)))))
        assertTrue(FamilyClock.homeUnasked(alarm)); assertTrue(FamilyClock.homeUnasked(reminder))
        // the mark changes nothing the engines read: the alarm is on with its time, the reminder armed with its words
        assertTrue(alarmsOn(alarm)); assertEquals(1, parseAlarmSpecs(alarm).size)
        assertEquals("Call the bank", parseReminders(reminder).single().text)
        // and it rides through every later change from eutime (a config is patched, never rebuilt)
        assertTrue(FamilyClock.homeUnasked(ClockConfig.applyEdit(alarm, viaSeam(FamilyClock.Edit(uid = "a", kind = Kind.ALARM, armed = false)))))
        assertTrue(FamilyClock.homeUnasked(ClockConfig.applyEdit(reminder, viaSeam(FamilyClock.Edit(uid = "r", kind = Kind.REMINDER, text = "Call them")))))
        // what eumeter's own editor makes has no mark
        assertFalse(FamilyClock.homeUnasked("""{"alarms":[{"anchor":"07:30"}],"alarmsOn":true}"""))
    }

    @Test fun `a timer's link through the seam is eumeter's own timerLink, with the unit of a number metric`() {
        val timer = ClockConfig.newConfig(viaSeam(FamilyClock.Edit(kind = Kind.TIMER, name = "Pasta", timerSecs = 600)))
        assertEquals("", ClockConfig.itemOf("t", Kind.TIMER, "Pasta", timer, 0, 0, 1).link)
        val linked = ClockConfig.applyEdit(timer, viaSeam(FamilyClock.Edit(uid = "t", kind = Kind.TIMER, link = "m-cooking")))
        assertEquals("m-cooking", timerLink(linked)); assertNull(timerLinkUnit(linked))
        assertEquals("m-cooking", ClockConfig.itemOf("t", Kind.TIMER, "Pasta", linked, 0, 0, 1).link)
        // changed to a number metric, in minutes
        val minutes = ClockConfig.applyEdit(linked, viaSeam(FamilyClock.Edit(uid = "t", kind = Kind.TIMER, link = "m-minutes", linkUnit = "min")))
        assertEquals("m-minutes", timerLink(minutes)); assertEquals("min", timerLinkUnit(minutes))
        assertEquals("min", ClockConfig.itemOf("t", Kind.TIMER, "Pasta", minutes, 0, 0, 1).linkUnit)
        // an edit that says nothing of the link leaves it; eumeter's own form saving the same link keeps the unit
        assertEquals("m-minutes", timerLink(ClockConfig.applyEdit(minutes, viaSeam(FamilyClock.Edit(uid = "t", kind = Kind.TIMER, timerSecs = 120)))))
        assertEquals("min", timerLinkUnit(configWithTimerLink(minutes, "m-minutes")))
        // a different link set in eumeter's form drops the unit that belonged to the old one
        assertNull(timerLinkUnit(configWithTimerLink(minutes, "m-other")))
        // removed ("" over the seam): link and unit gone, the length, the mark and everything else kept
        val removed = ClockConfig.applyEdit(minutes, viaSeam(FamilyClock.Edit(uid = "t", kind = Kind.TIMER, link = "")))
        assertNull(timerLink(removed)); assertNull(timerLinkUnit(removed))
        assertEquals(600L, timerSecs(removed)); assertTrue(FamilyClock.homeUnasked(removed))
    }

    @Test fun `a linked run's value is in the metric's own terms`() {
        assertEquals(754L to null, timerLinkValue("DURATION", 754, null))
        assertEquals(754L to null, timerLinkValue("DURATION", 754, "min"))
        assertEquals(null to 12.57, timerLinkValue("NUMERIC", 754, "min"))
        assertEquals(13L to null, timerLinkValue("INTEGER", 754, "min"))
        assertEquals(null to 754.0, timerLinkValue("NUMERIC", 754, null))
        assertEquals(null to null, timerLinkValue("TEXT", 754, "min"))
    }

    @Test fun `a timer made in eutime is marked to stay off eumeter's home`() {
        val timer = ClockConfig.newConfig(viaSeam(FamilyClock.Edit(kind = Kind.TIMER, name = "Pasta", timerSecs = 600)))
        assertTrue(FamilyClock.homeUnasked(timer))
        assertEquals(600L, timerSecs(timer))
        // every later change through the seam keeps the mark (a config is patched, never rebuilt)
        assertTrue(FamilyClock.homeUnasked(ClockConfig.applyEdit(timer, viaSeam(FamilyClock.Edit(uid = "t", kind = Kind.TIMER, timerSecs = 300)))))
        // and so does eumeter's own timer form writing its length
        assertTrue(FamilyClock.homeUnasked(configWithTimer(timer, TIMER_MODE_COUNTDOWN, 120)))
        // a "Quick timer" metric left from before 2026-11-22 still reads as one to leave alone
        assertTrue(FamilyClock.homeUnasked("""{"timerMode":"countdown","timerSecs":60,"euclockQuick":true}"""))
        // a timer made in eumeter's own editor has no mark
        assertFalse(FamilyClock.homeUnasked(configWithTimer("{}", TIMER_MODE_COUNTDOWN, 600)))
    }

    @Test fun `a new alarm from eutime is what eumeter's engine reads`() {
        val edit = viaSeam(FamilyClock.Edit(kind = Kind.ALARM, times = listOf(Time(7, 30, setOf(1, 2, 3, 4, 5)), Time(6, 0, once = true)),
            message = "Up", snooze = listOf(5, 10), armed = true))
        val cfg = ClockConfig.applyEdit("""{"alarms":[],"alarmsOn":true}""", edit)
        assertEquals(listOf(AlarmSpec.Anchored("MON,TUE,WED,THU,FRI 07:30"), AlarmSpec.Once(6, 0, null)), parseAlarmSpecs(cfg))
        assertEquals("Up", alarmMessage(cfg))
        assertEquals(listOf(5, 10), alarmSnoozeMinutes(cfg))
        assertTrue(alarmsOn(cfg))
    }

    @Test fun `richer times and unknown keys survive an edit of the plain ones`() {
        val stored = """{"alarms":[{"anchor":"08:00"},{"every":90},{"anchor":"1,15 04:00"},{"random":{"from":"08:00","to":"20:00","seed":"b"}}],
            "alarmSound":"content://x","colourMark":7,"alarmsOn":false}"""
        val (plain, other) = ClockConfig.alarmTimes(stored)
        assertEquals(listOf(Time(8, 0)), plain)
        assertEquals(3, other)
        val cfg = ClockConfig.applyEdit(stored, viaSeam(FamilyClock.Edit(uid = "u", kind = Kind.ALARM, times = listOf(Time(9, 15)))))
        val specs = parseAlarmSpecs(cfg)
        assertEquals(AlarmSpec.Anchored("09:15"), specs[0])
        assertTrue(specs.any { it is AlarmSpec.Interval })
        assertTrue(specs.any { it is AlarmSpec.Anchored && it.anchor == "1,15 04:00" })
        assertTrue(specs.any { it is AlarmSpec.Random })
        val o = JSONObject(cfg)
        assertEquals("content://x", o.getString("alarmSound"))
        assertEquals(7, o.getInt("colourMark"))
        // armed was not part of the edit: the stored switch stands
        assertFalse(alarmsOn(cfg))
    }

    @Test fun `the legacy time-and-days shape reads as plain`() {
        val (plain, other) = ClockConfig.alarmTimes("""{"alarms":[{"time":"07:30","days":"MON,WED"},{"anchor":"21:00","once":true,"date":"2026-12-01"}]}""")
        assertEquals(listOf(Time(7, 30, setOf(1, 3)), Time(21, 0, once = true, date = "2026-12-01")), plain)
        assertEquals(0, other)
    }

    @Test fun `an emptied alarm keeps only its richer times`() {
        val cfg = ClockConfig.withAlarmTimes("""{"alarms":[{"anchor":"08:00"},{"every":30},{"none":true}]}""", emptyList())
        assertEquals(listOf(AlarmSpec.Interval(30)), parseAlarmSpecs(cfg))
    }

    @Test fun `snooze emptied means no snooze, message blank removes it`() {
        val cfg = ClockConfig.applyEdit("""{"alarms":[],"snoozeMinutes":[5],"alarmMessage":"x"}""",
            viaSeam(FamilyClock.Edit(uid = "u", kind = Kind.ALARM, snooze = emptyList(), message = "")))
        assertEquals(emptyList<Int>(), alarmSnoozeMinutes(cfg))
        assertNull(alarmMessage(cfg))
    }

    @Test fun `a timer edit sets length mode and presets, keeping its link`() {
        val cfg = ClockConfig.applyEdit("""{"timerMode":"countdown","timerSecs":300,"timerLink":"abc"}""",
            viaSeam(FamilyClock.Edit(uid = "t", kind = Kind.TIMER, timerSecs = 900, presets = listOf(60, 600))))
        assertEquals(900L, timerSecs(cfg))
        assertEquals(listOf(60L, 600L), timerPresets(cfg))
        assertEquals("countdown", timerMode(cfg))
        assertEquals("abc", JSONObject(cfg).getString("timerLink"))
        assertEquals("stopwatch", timerMode(ClockConfig.applyEdit(cfg, FamilyClock.Edit(uid = "t", kind = Kind.TIMER, stopwatch = true))))
    }

    @Test fun `a single reminder from eutime is one eumeter reads`() {
        val cfg = ClockConfig.applyEdit("""{"reminders":[],"reminderMode":"single"}""",
            viaSeam(FamilyClock.Edit(kind = Kind.REMINDER, text = "Water the plants", times = listOf(Time(18, 0, setOf(1, 4))))))
        val items = parseReminders(cfg)
        assertEquals(1, items.size)
        assertEquals("Water the plants", items[0].text)
        assertEquals(AlarmSpec.Anchored("MON,THU 18:00"), items[0].spec)
        assertTrue(items[0].armed)
        assertEquals("single", reminderMode(cfg))
        assertEquals(Time(18, 0, setOf(1, 4)), ClockConfig.timeOf(items[0].spec))
    }

    @Test fun `a reminder set is never rewritten from eutime`() {
        val stored = """{"reminders":[{"text":"a","anchor":"08:00","armed":true},{"text":"b","every":120,"armed":false}],"reminderMode":"manager"}"""
        val cfg = ClockConfig.applyEdit(stored, FamilyClock.Edit(uid = "r", kind = Kind.REMINDER, text = "x", times = listOf(Time(9, 0))))
        assertEquals(parseReminders(stored), parseReminders(cfg))
    }

    @Test fun `rings in a window follow the engine's own next-ring`() {
        val cal = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 16, 0, 0, 0); set(Calendar.MILLISECOND, 0) } // a Monday
        val from = cal.timeInMillis
        val to = from + 7 * 86_400_000L
        val weekday = ClockConfig.alarmRings("""{"alarms":[{"anchor":"MON,TUE,WED,THU,FRI 07:30"}]}""", true, from, to)
        assertEquals(5, weekday.size)
        val once = ClockConfig.alarmRings("""{"alarms":[{"anchor":"07:30","once":true}]}""", true, from, to, now = from)
        assertEquals(1, once.size)
        // "once at 07:30" in a month's window is the next 07:30 from now, never the window's first day
        val now = from + 4 * 86_400_000L + 9 * 3_600_000L
        assertEquals(from + 5 * 86_400_000L + 7 * 3_600_000L + 30 * 60_000L, ClockConfig.alarmRings("""{"alarms":[{"anchor":"07:30","once":true}]}""", true, from, to, now = now).single())
        assertEquals(emptyList<Long>(), ClockConfig.alarmRings("""{"alarms":[{"anchor":"07:30"}]}""", false, from, to))
    }

    @Test fun `snoozes are counted from the ring's own note`() {
        assertEquals(2, ClockConfig.snoozesInNote("⏰ rang 07:30 · snoozed 07:35, 07:45 · off at 08:01"))
        assertEquals(0, ClockConfig.snoozesInNote("⏰ rang 07:30 · off at 07:31"))
        assertEquals(0, ClockConfig.snoozesInNote(null))
    }

    @Test fun `an old Quick timer metric is listed as a timer to keep or delete, never as a one-off that hides at rest`() {
        val old = """{"timerMode":"countdown","timerSecs":300,"${FamilyClock.QUICK_KEY}":true}"""
        val i = ClockConfig.itemOf("q", Kind.TIMER, "Quick timer", old, 0, 0, 1)
        assertFalse(i.quick); assertEquals(300L, i.timerSecs)
        // still kept off eumeter's home by its mark
        assertTrue(FamilyClock.homeUnasked(old))
    }

    @Test fun `summary describes plain times and counts the rest`() {
        assertEquals("Weekdays 07:30 · 1 other time", ClockConfig.summary(listOf(Time(7, 30, setOf(1, 2, 3, 4, 5))), 1))
        assertEquals("No time set", ClockConfig.summary(emptyList(), 0))
    }
}

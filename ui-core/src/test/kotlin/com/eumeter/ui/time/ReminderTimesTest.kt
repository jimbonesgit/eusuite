package com.eumeter.ui.time

import com.eumeter.ui.util.ReminderEditItem
import com.eumeter.ui.util.ReminderExtraTime
import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.parseReminderEditItems
import com.eumeter.ui.util.remindersToJson
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.eumeter.ui.model.toConfigJson

/** One reminder text, several independent times (Jim, 2026-09-21). */
class ReminderTimesTest {

    private val cfg = """{"reminders":[
        {"text":"stretch","anchor":"08:00","armed":true,"mainArmed":true,
         "also":[{"anchor":"MON,WED 18:00","armed":true},{"anchor":"21:00","once":true,"armed":true}]},
        {"text":"posture","every":120}
    ]}"""

    @Test
    fun `an item carries every time and fires at the earliest live one`() {
        val items = parseReminders(cfg)
        assertEquals(2, items.size)
        assertEquals(3, items[0].schedules.size)
        assertTrue(items[0].schedules.all { it.armed })
        val now = System.currentTimeMillis()
        val next = items[0].nextAt(now)!!
        val each = items[0].schedules.mapNotNull { it.spec.nextAt(now) }
        assertEquals(each.min(), next)
        assertEquals(1, items[1].schedules.size)
    }

    /** A "this day" event with no clock time, reminded at a specific time
     *  by a separate reminder: the day is kept, only the timed one fires. */
    @Test
    fun `a day without a time fires only through its separate reminder`() {
        val edit = ReminderEditItem(
            text = "dentist", schedule = AlarmEditItem(type = "none", date = "2099-03-04"),
            also = listOf(ReminderExtraTime(AlarmEditItem(type = "once", time = "16:30", date = "2099-03-04"))),
        )
        val json = JSONObject().put("reminders", remindersToJson(listOf(edit))).toString()
        val back = parseReminderEditItems(json).single()
        assertEquals("2099-03-04", back.schedule.date)
        assertEquals("none", back.schedule.type)
        val item = parseReminders(json).single()
        assertNull(item.spec)
        assertEquals(1, item.schedules.size)
        assertNotNull(item.nextAt(System.currentTimeMillis()))
        // Standing the timed reminder down stands the item down: nothing left to fire.
        val patched = configWithReminderScheduleDisarmed(json, 0, 0)!!
        assertFalse(parseReminders(patched).single().armed)
    }

    @Test
    fun `a one-off among several times stands down alone`() {
        val patched = configWithReminderScheduleDisarmed(cfg, itemIndex = 0, scheduleIndex = 2)!!
        val item = parseReminders(patched)[0]
        assertTrue(item.armed)                 // master untouched
        assertTrue(item.schedules[0].armed)
        assertTrue(item.schedules[1].armed)
        assertFalse(item.schedules[2].armed)
        // The raw spec text is patched, not re-serialised.
        val raw = JSONObject(patched).getJSONArray("reminders").getJSONObject(0)
        assertEquals("MON,WED 18:00", raw.getJSONArray("also").getJSONObject(0).getString("anchor"))
    }

    @Test
    fun `the master switch follows the last live time`() {
        var c: String? = cfg
        c = configWithReminderScheduleDisarmed(c, 0, 0); c = configWithReminderScheduleDisarmed(c, 0, 1)
        assertTrue(parseReminders(c)[0].armed)
        c = configWithReminderScheduleDisarmed(c, 0, 2)
        assertFalse(parseReminders(c)[0].armed)
        assertNull(parseReminders(c)[0].nextAt(System.currentTimeMillis()))
    }

    @Test
    fun `a lone time is switched off whole - the old behaviour`() {
        val patched = configWithReminderScheduleDisarmed(cfg, 1, 0)!!
        assertFalse(parseReminders(patched)[1].armed)
        assertNull(configWithReminderScheduleDisarmed(cfg, 1, 1))
    }

    @Test
    fun `the editor round-trips extra times`() {
        val items = parseReminderEditItems(cfg)
        assertEquals(2, items[0].also.size)
        assertEquals("weekly", items[0].also[0].schedule.type)
        assertEquals("once", items[0].also[1].schedule.type)
        val back = JSONObject().put("reminders", remindersToJson(items)).toString()
        val again = parseReminderEditItems(back)
        assertEquals(items, again)
        // The engine reads the same three times back.
        assertEquals(3, parseReminders(back)[0].schedules.size)
        // A single-time item writes no "also"/"mainArmed" keys — unchanged shape.
        val posture = JSONObject(back).getJSONArray("reminders").getJSONObject(1)
        assertFalse(posture.has("also")); assertFalse(posture.has("mainArmed"))
    }

    @Test
    fun `an extra time added in the editor is what fires`() {
        val item = ReminderEditItem(text = "call", schedule = AlarmEditItem(type = "daily", time = "09:00"),
            also = listOf(ReminderExtraTime(AlarmEditItem(type = "daily", time = "17:00"))))
        val json = JSONObject().put("reminders", remindersToJson(listOf(item))).toString()
        val parsed = parseReminders(json)[0]
        assertEquals(2, parsed.schedules.size)
        assertNotNull(parsed.nextAt(System.currentTimeMillis()))
    }

    /** ONE FIELD NAMES THE PANEL (Jim, 2026-10-01). */
    @Test
    fun `a single reminder is named by its words, or its time`() {
        assertEquals("call mom", singleReminderName("  call mom ", "17:00"))
        assertEquals("Reminder 17:00", singleReminderName("", "17:00"))
        assertEquals("Reminder", singleReminderName(null, null))
        assertTrue(isSingleReminderName("call mom", "call mom", "17:00"))
        assertTrue(isSingleReminderName("call mom (2)", "call mom", null))
        assertTrue(isSingleReminderName("Reminder 17:00", "", "17:00"))
        assertFalse(isSingleReminderName("Chores", "call mom", "17:00"))
        assertFalse(reminderClearsWhenPassed("""{"reminderMode":"single"}"""))
        assertTrue(reminderClearsWhenPassed("""{"reminderMode":"single","clearWhenPassed":true}"""))
    }

    /** DONE LEAVES THE SET AND CAN COME BACK (Jim, 2026-10-01). */
    @Test
    fun `a done reminder waits aside and is restored as it was`() {
        val json = """{"reminderMode":"manager","reminders":[{"text":"bins","anchor":"07:00","once":true,"armed":true},{"text":"water","none":true}]}"""
        val (done, text) = configWithReminderDone(json, 0, "row-1", at = 5L)!!
        assertEquals("bins", text)
        assertEquals(listOf("water"), parseReminders(done).map { it.text })
        assertEquals(setOf("row-1"), doneReminderEntryUids(done))
        assertNull(configWithReminderDone(json, 5, "row-x"))
        val back = configWithReminderRestored(done, "row-1")!!
        assertEquals(listOf("water", "bins"), parseReminders(back).map { it.text })
        assertEquals("07:00", parseReminderEditItems(back)[1].schedule.time)
        assertTrue(doneReminderEntryUids(back).isEmpty())
        assertNull(configWithReminderRestored(back, "row-1"))
        // The waiting list survives the form's own save (an unknown key is carried).
        val form = com.eumeter.ui.model.metricFormOf(name = "chores", inputType = com.eumeter.ui.model.PanelInputType.REMINDER, config = done)
        assertEquals(setOf("row-1"), doneReminderEntryUids(form.toConfigJson()))
    }

    /** The day is never hidden: assumed "Today" while the time is ahead,
     *  "Tomorrow" once it has passed; a chosen moment behind the clock is
     *  flagged, an assumed one never is (Jim, 2026-10-09). */
    @Test
    fun `assumed day follows the clock and only a chosen past moment is flagged`() {
        val now = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.OCTOBER, 9, 14, 30, 0); set(java.util.Calendar.MILLISECOND, 0)
        }
        assertEquals("Today", assumedDayLabel("once", "15:00", now))
        assertEquals("Tomorrow", assumedDayLabel("once", "14:30", now))
        assertEquals("Tomorrow", assumedDayLabel("once", "08:00", now))
        assertEquals("Day", assumedDayLabel("none", "", now))
        assertFalse(scheduleHasPassed("once", "08:00", "", now))
        assertTrue(scheduleHasPassed("once", "08:00", "2026-10-09", now))
        assertFalse(scheduleHasPassed("once", "15:00", "2026-10-09", now))
        assertTrue(scheduleHasPassed("once", "23:00", "2026-10-08", now))
        assertTrue(scheduleHasPassed("none", "", "2026-10-08", now))
        assertFalse(scheduleHasPassed("none", "", "2026-10-09", now))
        assertFalse(scheduleHasPassed("daily", "08:00", "2026-10-01", now))
    }
}

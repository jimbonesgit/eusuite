package com.eumeter.ui.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * DONE ON AN EARLY "ALSO" (Jim, 2026-11-21): "if another reminder is
 * coming, don't clear it until the actual reminder and time pass." Done
 * on a notification answers that nudge; the item leaves the set only when
 * none of its times is still to come. Later times still fire.
 */
class ReminderEarlyDoneTest {
    private val zone = ZoneId.systemDefault()   // AlarmSpec.Once reads the device's clock
    private val day = "2099-03-14"
    private fun at(h: Int, m: Int, d: String = day) =
        ZonedDateTime.of(LocalDate.parse(d), LocalTime.of(h, m), zone).toInstant().toEpochMilli()

    /** "Call mum" at 18:00 on [day], with an early nudge at 17:30 ("also"). */
    private fun config(earlyArmed: Boolean = true, mainArmed: Boolean = true) = """{"reminders":[
        {"text":"Call mum","anchor":"18:00","once":true,"date":"$day","armed":true,"mainArmed":$mainArmed,
         "also":[{"anchor":"17:30","once":true,"date":"$day","armed":$earlyArmed}]}
    ]}"""

    @Test
    fun `Done on the early nudge keeps the item, and the main time still fires`() {
        // the early one-off fired at 17:30 and stood itself down, as the engines do
        val fired = configWithReminderScheduleDisarmed(config(), 0, 1)!!
        val items = parseReminders(fired)
        assertEquals(-1, reminderIndexDoneTakesOut(items, "Call mum", at(17, 30), now = at(17, 32), zone = zone))
        // nothing touched the set: 18:00 is still what comes next
        assertEquals(at(18, 0), nextReminderAt(items, at(17, 32))?.first)
        assertEquals(at(18, 0), items[0].nextAt(at(17, 32)))
    }

    @Test
    fun `Done once the main time has fired takes the item out`() {
        val bothFired = configWithReminderScheduleDisarmed(configWithReminderScheduleDisarmed(config(), 0, 1), 0, 0)!!
        val items = parseReminders(bothFired)
        assertNull(items[0].nextAt(at(18, 1)))
        assertEquals(0, reminderIndexDoneTakesOut(items, "Call mum", at(18, 0), now = at(18, 1), zone = zone))
        // and Done on the EARLY nudge, answered late (after 18:00 has fired), clears it too
        assertEquals(0, reminderIndexDoneTakesOut(items, "Call mum", at(17, 30), now = at(18, 5), zone = zone))
    }

    @Test
    fun `a single one-off with no other time leaves on Done as before`() {
        val cfg = """{"reminders":[{"text":"Bins","anchor":"07:00","once":true,"date":"$day","armed":false}]}"""
        assertEquals(0, reminderIndexDoneTakesOut(parseReminders(cfg), "Bins", at(7, 0), now = at(7, 2), zone = zone))
    }

    @Test
    fun `a repeating reminder never leaves on Done`() {
        val cfg = """{"reminders":[{"text":"Stretch","anchor":"08:00","armed":true}]}"""
        assertEquals(-1, reminderIndexDoneTakesOut(parseReminders(cfg), "Stretch", at(8, 0), now = at(8, 1), zone = zone))
    }

    @Test
    fun `same words on two days - the early nudge of today keeps today and never takes tomorrow`() {
        val tomorrow = "2099-03-15"
        val cfg = """{"reminders":[
            {"text":"Call mum","anchor":"18:00","once":true,"date":"$day","armed":true,"mainArmed":true,
             "also":[{"anchor":"17:30","once":true,"date":"$day","armed":false}]},
            {"text":"Call mum","anchor":"09:00","once":true,"date":"$tomorrow","armed":true}
        ]}"""
        val items = parseReminders(cfg)
        assertEquals(-1, reminderIndexDoneTakesOut(items, "Call mum", at(17, 30), now = at(17, 31), zone = zone))
    }

    @Test
    fun `the later time of an item still schedules after the early one stood down`() {
        val fired = configWithReminderScheduleDisarmed(config(), 0, 1)!!
        val item = parseReminders(fired)[0]
        assertEquals(1, item.schedules.count { it.armed })
        assertNotNull(item.schedules[0].spec.nextAt(at(17, 31)))
    }
}

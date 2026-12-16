package com.eumeter.ui.time

import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.ReminderEditItem
import com.eumeter.ui.util.parseReminderEditItems
import com.eumeter.ui.util.remindersToJson
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

/** The typed time and day fields of the reminder editor (Jim, 2026-09-23). */
class TypedTimeDateTest {

    @Test
    fun `times in every casual form`() {
        assertEquals("17:00", parseTypedTime("17:00"))
        assertEquals("17:00", parseTypedTime("1700"))
        assertEquals("17:00", parseTypedTime("5pm"))
        assertEquals("17:00", parseTypedTime("5 PM"))
        assertEquals("16:30", parseTypedTime("4:30pm"))
        assertEquals("16:30", parseTypedTime("430pm"))
        assertEquals("16:30", parseTypedTime("16.30"))
        assertEquals("04:30", parseTypedTime("430"))
        assertEquals("05:00", parseTypedTime("5"))
        assertEquals("00:00", parseTypedTime("12am"))
        assertEquals("12:00", parseTypedTime("12pm"))
        assertEquals("12:00", parseTypedTime("noon"))
        assertEquals("09:05", parseTypedTime("9:5"))
        assertNull(parseTypedTime("25:00"))
        assertNull(parseTypedTime("13pm"))
        assertNull(parseTypedTime("soon"))
        assertNull(parseTypedTime(""))
    }

    private val today: Calendar = Calendar.getInstance().apply { clear(); set(2026, Calendar.SEPTEMBER, 23) } // a Wednesday

    @Test
    fun `days in every casual form`() {
        assertEquals("2026-09-24", parseTypedDate("24 sep", today))
        assertEquals("2026-09-24", parseTypedDate("Sep 24", today))
        assertEquals("2026-09-24", parseTypedDate("24th September", today))
        assertEquals("2026-09-24", parseTypedDate("Wed 24 Sep", today))
        assertEquals("2026-09-24", parseTypedDate("24/9", today))
        assertEquals("2026-09-24", parseTypedDate("24/09/2026", today))
        assertEquals("2026-09-24", parseTypedDate("24/9/26", today))
        assertEquals("2026-09-24", parseTypedDate("2026-09-24", today))
        assertEquals("2026-09-24", parseTypedDate("24", today))
        assertEquals("2026-09-23", parseTypedDate("today", today))
        assertEquals("2026-09-24", parseTypedDate("tomorrow", today))
        assertEquals("2026-09-25", parseTypedDate("fri", today))
        assertEquals("2026-09-30", parseTypedDate("wednesday", today))   // next one, never today
        assertEquals("2026-10-03", parseTypedDate("3", today))            // the 3rd has passed: next month
        assertEquals("2027-01-01", parseTypedDate("1 jan", today))        // next January
        assertEquals("2026-09-23", parseTypedDate("23 sep", today))       // today is still today
        assertNull(parseTypedDate("31 feb", today))
        assertNull(parseTypedDate("someday", today))
        assertNull(parseTypedDate("ma 3", today))
    }

    @Test
    fun `a separate reminder sits before the time`() {
        assertEquals("16:30", minutesBefore("17:00", 30))
        assertEquals("00:00", minutesBefore("00:10", 30))
    }

    @Test
    fun `a day without a time survives the record`() {
        val item = ReminderEditItem(text = "dentist", schedule = AlarmEditItem(type = "none", date = "2026-09-24"))
        val json = JSONObject().put("reminders", remindersToJson(listOf(item))).toString()
        val back = parseReminderEditItems(json).single()
        assertEquals("none", back.schedule.type)
        assertEquals("2026-09-24", back.schedule.date)
        assertEquals("Thu 2026/09/24", scheduleSummary(back.schedule))
        assertNull(parseReminders(json).single().spec)   // nothing to fire at
        assertEquals("", scheduleSummary(AlarmEditItem(type = "none")))
    }

    @Test
    fun `repeat labels leave the time out`() {
        assertEquals("", repeatLabel(AlarmEditItem(type = "once")))
        assertEquals("Daily", repeatLabel(AlarmEditItem(type = "daily")))
        assertEquals("Weekly Mo, We", repeatLabel(AlarmEditItem(type = "weekly", weekdays = listOf("MON", "WED"))))
        assertEquals("Every 2 hours", repeatLabel(AlarmEditItem(type = "interval", everyValue = "2", everyUnit = "hours")))
    }
}

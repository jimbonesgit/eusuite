package com.eumeter.ui.time

import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.alarmItemsProblem
import com.eumeter.ui.util.alarmSnoozeProblem
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The quick alarm (Jim, 2026-09-23): one time, hold to move it. */
class AlarmQuickSetTest {

    @Test
    fun `first time is read from every shape that has one`() {
        assertEquals("07:30", alarmFirstTime("""{"alarms":[{"anchor":"07:30","once":true}]}"""))
        assertEquals("06:00", alarmFirstTime("""{"alarms":[{"anchor":"MON,WED 06:00"}]}"""))
        assertEquals("09:15", alarmFirstTime("""{"alarms":[{"every":2,"unit":"days","time":"09:15"}]}"""))
        assertEquals("05:00", alarmFirstTime("""{"alarms":[{"time":"05:00","days":"MON"}]}"""))
        // Minute intervals have no time of day; a "none" row is skipped.
        assertNull(alarmFirstTime("""{"alarms":[{"every":90}]}"""))
        assertEquals("08:00", alarmFirstTime("""{"alarms":[{"none":true},{"anchor":"08:00"}]}"""))
        assertNull(alarmFirstTime("""{"alarms":[]}"""))
        assertNull(alarmFirstTime(null))
    }

    @Test
    fun `hold moves only the time and arms`() {
        val out = configWithAlarmTime("""{"alarms":[{"anchor":"07:30","once":true}],"alarmsOn":false}""", "06:45")!!
        val cfg = JSONObject(out)
        assertTrue(cfg.getBoolean("alarmsOn"))
        val a = cfg.getJSONArray("alarms").getJSONObject(0)
        assertEquals("06:45", a.getString("anchor"))
        assertTrue(a.getBoolean("once"))
        assertEquals(listOf(AlarmSpec.Once(6, 45)), parseAlarmSpecs(out))
    }

    @Test
    fun `weekly keeps its days, a dated one-off keeps its day, a cadence keeps its every`() {
        val weekly = JSONObject(configWithAlarmTime("""{"alarms":[{"anchor":"MON,WED 06:00"}]}""", "07:00")!!)
        assertEquals("MON,WED 07:00", weekly.getJSONArray("alarms").getJSONObject(0).getString("anchor"))
        val dated = JSONObject(configWithAlarmTime("""{"alarms":[{"anchor":"06:00","once":true,"date":"2026-10-01"}]}""", "07:00")!!)
            .getJSONArray("alarms").getJSONObject(0)
        assertEquals("2026-10-01", dated.getString("date"))
        assertEquals("07:00", dated.getString("anchor"))
        val every = JSONObject(configWithAlarmTime("""{"alarms":[{"every":3,"unit":"weeks","time":"09:00"}]}""", "10:00")!!)
            .getJSONArray("alarms").getJSONObject(0)
        assertEquals(3, every.getInt("every"))
        assertEquals("weeks", every.getString("unit"))
        assertEquals("10:00", every.getString("time"))
    }

    @Test
    fun `legacy shape is lifted into the anchor grammar, nothing else touched`() {
        val out = configWithAlarmTime("""{"alarms":[{"time":"05:00","days":"MON"}],"alarmMessage":"up"}""", "05:30")!!
        val cfg = JSONObject(out)
        assertEquals("up", cfg.getString("alarmMessage"))
        assertEquals("MON 05:30", cfg.getJSONArray("alarms").getJSONObject(0).getString("anchor"))
    }

    @Test
    fun `an alarm with no time yet gets one plain one-off, minute intervals cannot be set`() {
        val fromNone = JSONObject(configWithAlarmTime("""{"alarms":[{"none":true}]}""", "07:00")!!)
        assertEquals(1, fromNone.getJSONArray("alarms").length())
        assertEquals(listOf(AlarmSpec.Once(7, 0)), parseAlarmSpecs(fromNone.toString()))
        val fromEmpty = JSONObject(configWithAlarmTime("{}", "07:00")!!)
        assertEquals(listOf(AlarmSpec.Once(7, 0)), parseAlarmSpecs(fromEmpty.toString()))
        assertNull(configWithAlarmTime("""{"alarms":[{"every":90}]}""", "07:00"))
        assertNull(configWithAlarmTime("""{"alarms":[{"anchor":"07:30"}]}""", "7:30"))
    }

    @Test
    fun `the automatic name follows the time and tolerates a dedupe suffix`() {
        val cfg = """{"alarms":[{"anchor":"07:30","once":true}]}"""
        assertEquals("Alarm 07:30", alarmAutoName(alarmFirstTime(cfg)))
        assertEquals("Alarm", alarmAutoName(null))
        assertTrue(isAutoAlarmName("Alarm 07:30", cfg))
        assertTrue(isAutoAlarmName("Alarm 07:30 (2)", cfg))
        assertFalse(isAutoAlarmName("Alarm 08:00", cfg))
        assertFalse(isAutoAlarmName("Wake up", cfg))
        assertFalse(isAutoAlarmName("Alarm 07:30 backup", cfg))
    }

    @Test
    fun `an alarm must have a time`() {
        assertEquals("Pick a time.", alarmItemsProblem(emptyList()))
        assertEquals("Pick a time.", alarmItemsProblem(listOf(AlarmEditItem(type = "none"))))
        assertNull(alarmItemsProblem(listOf(AlarmEditItem(type = "once", time = "07:00"))))
        assertEquals("Time 2 needs a time.", alarmItemsProblem(listOf(AlarmEditItem(), AlarmEditItem(type = "none"))))
        assertEquals("The alarm needs a number in “Every”.",
            alarmItemsProblem(listOf(AlarmEditItem(type = "interval", everyValue = ""))))
    }

    @Test
    fun `a manager's settings save keeps the stored set, a single reminder keeps the editor's`() {
        val stored = """{"reminderMode":"manager","reminders":[{"text":"a","anchor":"08:00","once":true,"armed":false}]}"""
        val edited = """{"reminderMode":"manager","reminders":[{"text":"a","anchor":"08:00","once":true,"armed":true}],"displayName":"R"}"""
        val kept = JSONObject(configKeepingStoredReminders(edited, stored))
        assertEquals("R", kept.getString("displayName"))
        assertFalse(kept.getJSONArray("reminders").getJSONObject(0).getBoolean("armed"))
        val single = edited.replace("manager", "single")
        assertEquals(single, configKeepingStoredReminders(single, stored.replace("manager", "single")))
        // What is known of the reminders goes with them: as stored, not as it was when the page opened.
        val known = """{"reminderMode":"manager","reminders":[],"events":{"x":{"of":"new"}},"doneReminders":[{"text":"b"}]}"""
        val open = """{"reminderMode":"manager","reminders":[],"events":{"x":{"of":"old"}},"displayName":"R"}"""
        val both = JSONObject(configKeepingStoredReminders(open, known))
        assertEquals("new", both.getJSONObject("events").getJSONObject("x").getString("of")); assertEquals(1, both.getJSONArray("doneReminders").length())
        assertFalse(JSONObject(configKeepingStoredReminders(open, stored)).has("events"))
        // Nothing stored yet (a new manager): the editor's write stands.
        assertEquals(edited, configKeepingStoredReminders(edited, null))
        assertEquals(edited, configKeepingStoredReminders(edited, "{}"))
    }
}

class AlarmSetNoticeTest {
    private fun at(h: Int, m: Int, dayOffset: Int = 0): Long = java.util.Calendar.getInstance().apply {
        add(java.util.Calendar.DAY_OF_YEAR, dayOffset)
        set(java.util.Calendar.HOUR_OF_DAY, h); set(java.util.Calendar.MINUTE, m)
        set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test
    fun `same day names the time and the gap`() {
        val now = at(6, 0)
        assertEquals("Rings at 07:32 · in 1 h 32 min",
            alarmSetNotice("""{"alarms":[{"anchor":"07:32","once":true}]}""", now))
        assertEquals("Rings at 06:05 · in 5 min",
            alarmSetNotice("""{"alarms":[{"anchor":"06:05","once":true}]}""", now))
    }

    @Test
    fun `tomorrow names the day`() {
        val now = at(8, 0)
        val notice = alarmSetNotice("""{"alarms":[{"anchor":"07:30","once":true}]}""", now)!!
        val day = java.text.SimpleDateFormat("EEE", java.util.Locale.US).format(java.util.Date(at(7, 30, 1)))
        assertTrue(notice, notice.startsWith("Rings $day 07:30 · in "))
    }

    @Test
    fun `nothing to ring at is no notice`() {
        assertNull(alarmSetNotice("""{"alarms":[]}"""))
        assertNull(alarmSetNotice(null))
    }

    /** A settings save keeps the row's switch: a one-off that stood itself
     *  down after ringing is not re-armed by saving its settings. */
    @Test
    fun `saving settings keeps the stored alarm switch`() {
        val stored = """{"alarms":[{"anchor":"07:30","once":true}],"alarmsOn":false}"""
        val fromForm = """{"alarms":[{"anchor":"07:45","once":true}],"alarmMessage":"up"}"""
        val out = JSONObject(configKeepingStoredReminders(fromForm, stored))
        assertFalse(out.getBoolean("alarmsOn"))
        assertEquals("07:45", out.getJSONArray("alarms").getJSONObject(0).getString("anchor"))
        // The other way too: switched on at the panel, saved from a form opened while off.
        val on = JSONObject(configKeepingStoredReminders("""{"alarms":[],"alarmsOn":false}""", """{"alarms":[]}"""))
        assertFalse(on.has("alarmsOn"))
        // No stored row (a creation): the form's value stands.
        assertFalse(JSONObject(configKeepingStoredReminders("""{"alarms":[],"alarmsOn":false}""", null)).getBoolean("alarmsOn"))
    }

    @Test
    fun `a snooze list is whole minutes or nothing`() {
        assertNull(alarmSnoozeProblem(""))
        assertNull(alarmSnoozeProblem("10"))
        assertNull(alarmSnoozeProblem("5, 10"))
        assertEquals("Snooze takes minutes, like 10 or 5, 10.", alarmSnoozeProblem("ten"))
        assertEquals("Snooze takes minutes, like 10 or 5, 10.", alarmSnoozeProblem("5 min"))
        assertEquals("Snooze takes minutes, like 10 or 5, 10.", alarmSnoozeProblem("0"))
        assertEquals("Snooze takes minutes, like 10 or 5, 10.", alarmSnoozeProblem("5, x"))
    }
}

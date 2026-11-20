package com.eumeter.ui.time

import com.eumeter.common.FamilyClock
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * ONE ALARM MODEL (2026-11-20): euclock edits eumeter's whole `alarms` array
 * and its ring sound, stored exactly where eumeter's own editor stores them.
 */
class ClockSoundTest {

    private val rich = """[{"anchor":"07:30"},{"every":90},{"random":{"from":"08:00","to":"20:00","seed":"bears"}}]"""

    @Test fun theListingCarriesTheWholeArrayAndTheSound() {
        val config = """{"alarms":$rich,"alarmSound":"system","colour":"x"}"""
        val i = ClockConfig.itemOf("u", FamilyClock.Kind.ALARM, "Wake", config, 0L, 0L, 1L)
        assertEquals("system", i.sound)
        assertEquals(3, org.json.JSONArray(i.alarms).length())
        assertEquals("", ClockConfig.itemOf("u", FamilyClock.Kind.ALARM, "Wake", """{"alarms":[]}""", 0L, 0L, 1L).sound)
    }

    @Test fun anEditReplacesTheWholeArrayAndKeepsEveryOtherKey() {
        val config = """{"alarms":[{"anchor":"06:00"}],"colour":"x","alarmMessage":"up"}"""
        val out = JSONObject(ClockConfig.applyEdit(config, FamilyClock.Edit(uid = "u", kind = FamilyClock.Kind.ALARM, alarms = rich, sound = "content://s")))
        assertEquals(3, out.getJSONArray("alarms").length())
        assertEquals("content://s", out.getString("alarmSound"))
        assertEquals("x", out.getString("colour"))
        assertEquals("up", out.getString("alarmMessage"))
    }

    @Test fun blankSoundMeansRandomSoTheKeyGoes() {
        val config = """{"alarms":[],"alarmSound":"system"}"""
        val out = JSONObject(ClockConfig.applyEdit(config, FamilyClock.Edit(uid = "u", kind = FamilyClock.Kind.ALARM, sound = "")))
        assertFalse(out.has("alarmSound"))
        // no sound in the edit: the stored one stays
        assertEquals("system", JSONObject(ClockConfig.applyEdit(config, FamilyClock.Edit(uid = "u", kind = FamilyClock.Kind.ALARM))).getString("alarmSound"))
    }

    @Test fun aTimerKeepsItsSoundWhereEumeterDoes() {
        val config = configWithTimer("{}", TIMER_MODE_COUNTDOWN, 300)
        val out = ClockConfig.applyEdit(config, FamilyClock.Edit(uid = "t", kind = FamilyClock.Kind.TIMER, timerSecs = 600, sound = "system"))
        assertEquals("system", ClockConfig.soundOf(out))
        assertEquals(600L, timerSecs(out))
        assertEquals("system", ClockConfig.itemOf("t", FamilyClock.Kind.TIMER, "Tea", out, 0L, 0L, 1L).sound)
    }

    @Test fun aNewAlarmIsNamedAfterItsFirstTime() {
        assertEquals("Alarm 07:30", ClockConfig.newName(FamilyClock.Edit(kind = FamilyClock.Kind.ALARM, alarms = rich)))
    }
}

class ClockWordsTest {
    @Test fun theListSaysTheTimesInEumetersOwnWords() {
        val config = """{"alarms":[{"anchor":"07:30"},{"anchor":"MON,FRI 06:00"},{"random":{"from":"08:00","to":"20:00"}}]}"""
        assertEquals("Daily at 07:30 · Weekly Mo, Fr at 06:00 · Random 08:00–20:00", ClockConfig.alarmWords(config))
        assertEquals("No time set", ClockConfig.alarmWords("""{"alarms":[]}"""))
    }
}

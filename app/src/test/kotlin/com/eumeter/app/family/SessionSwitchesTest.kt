package com.eumeter.app.family

import com.eumeter.common.HouseRules
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionSwitchesTest {
    @Test fun aSessionsSwitchStandsOverTheRoomsSettingAndOnlyWhatWasSwitched() {
        val room = HouseRules(onlyInBell = true, hideClock = false, startRoutine = "r")
        assertEquals(room, SessionSwitches.rules(room, null))
        assertEquals(room.copy(onlyInBell = false), SessionSwitches.rules(room, SessionSwitches.Said(onlyInBell = false)))
        assertEquals(room.copy(hideClock = true), SessionSwitches.rules(room, SessionSwitches.Said(hideClock = true)))
    }

    @Test fun whatWasSwitchedOutlivesTheProcess() {
        val m = mapOf("s1" to SessionSwitches.Said(onlyInBell = false), "s2" to SessionSwitches.Said(hideClock = true))
        assertEquals(m, SessionSwitches.parse(SessionSwitches.format(m)))
        assertEquals(emptyMap<String, SessionSwitches.Said>(), SessionSwitches.parse("not json"))
    }
}

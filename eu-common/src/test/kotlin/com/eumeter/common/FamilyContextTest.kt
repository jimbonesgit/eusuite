package com.eumeter.common

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyContextTest {
    @Test fun newRoomHasNoRules() {
        assertEquals(HouseRules.NONE, HouseRules.of(null))
        assertEquals(HouseRules.NONE, HouseRules.of("{\"bannerColorHex\":\"#FF0000\"}"))
        assertFalse(HouseRules.NONE.asksFamily)
        assertFalse(HouseRules.NONE.sessionWindow)
    }

    @Test fun earlierHoldingAndQuietReadAsOnlyInBell() {
        assertTrue(HouseRules.of("{\"houseRules\":{\"holdMessages\":true}}").onlyInBell)
        assertTrue(HouseRules.of("{\"houseRules\":{\"hold\":\"all\"}}").onlyInBell)
        assertTrue(HouseRules.of("{\"houseRules\":{\"quiet\":true}}").onlyInBell)
        assertFalse(HouseRules.of("{\"houseRules\":{\"hold\":\"none\",\"bringAtEnd\":false}}").onlyInBell)
    }

    @Test fun rulesRoundTripThroughConfig() {
        val rules = HouseRules(onlyInBell = true, sessionWindow = true)
        val cfg = HouseRules.into("{\"tags\":\"x\"}", rules)
        assertEquals(rules, HouseRules.of(cfg))
        assertEquals("x", JSONObject(cfg).getString("tags"))
    }

    @Test fun allOffRemovesTheKey() {
        val cfg = HouseRules.into("{\"houseRules\":{\"onlyInBell\":true}}", HouseRules.NONE)
        assertFalse(JSONObject(cfg).has(FamilyContext.RULES_KEY))
    }

    @Test fun sessionWindowNeverToldToTheFamily() {
        val ctx = FamilyContext("u", "Work", true, rulesOn = true, since = 5, rules = HouseRules(sessionWindow = true))
        val back = FamilyContext.parse(ctx.toJson().toString())
        assertFalse(back.rules.sessionWindow)
        assertEquals(5L, back.since)
    }

    @Test fun onlyInBellOnlyWhileInForce() {
        val off = FamilyContext("u", "Work", false, rulesOn = false, rules = HouseRules(onlyInBell = true))
        assertFalse(off.onlyInBellNow)
        val on = off.copy(inSession = true, rulesOn = true, since = 1)
        assertTrue(on.onlyInBellNow)
        assertEquals(on, FamilyContext.parse(on.toJson().toString()))
    }

    @Test fun versionOneMessageIsInForceWhileInRoom() {
        val v1 = "{\"version\":1,\"roomUid\":\"u\",\"roomName\":\"Work\",\"inSession\":false,\"holdMessages\":true,\"quiet\":false}"
        val c = FamilyContext.parse(v1)
        assertTrue(c.rulesOn)
        assertTrue(c.onlyInBellNow)
    }

    @Test fun versionTwoCarriesVersionOneWordsForOldFollowers() {
        val o = FamilyContext("u", "Work", true, rulesOn = true, since = 1, rules = HouseRules(onlyInBell = true)).toJson()
        assertTrue(o.getBoolean("holdMessages"))
        assertTrue(o.getBoolean("quiet"))
    }

    // ── Hide the clock, and the routines a room calls (2026-11-22) ──

    @Test fun hideClockIsARoomRuleToldToTheFamilyOnlyWhileInForce() {
        val rules = HouseRules(hideClock = true)
        assertTrue(rules.asksFamily)
        val off = FamilyContext("u", "Work", false, rulesOn = false, rules = rules)
        assertFalse(off.hideClockNow)
        val on = off.copy(inSession = true, rulesOn = true, since = 1)
        assertTrue(on.hideClockNow)
        assertTrue(FamilyContext.parse(on.toJson().toString()).hideClockNow)
    }

    @Test fun aRoutinesHideClockHoldsWithNoRoom() {
        val c = FamilyContext(hideClock = true)
        assertTrue(c.hideClockNow)
        assertTrue(FamilyContext.parse(c.toJson().toString()).hideClockNow)
        assertFalse(FamilyContext.NONE.hideClockNow)
    }

    @Test fun calledRoutinesStayInTheRoomsConfigAndNeverReachTheFamily() {
        val rules = HouseRules(startRoutine = "r1", endRoutine = "r2")
        assertFalse(rules.asksFamily)
        val cfg = HouseRules.into("{\"tags\":\"x\"}", rules)
        assertEquals(rules, HouseRules.of(cfg))
        val told = FamilyContext("u", "Work", true, rulesOn = true, since = 1, rules = rules).toJson().toString()
        assertFalse(told.contains("r1"))
        assertFalse(told.contains("r2"))
    }

    @Test fun aLaterBuildsRuleIsKeptWhenThisOneSaves() {
        val cfg = HouseRules.into("{\"houseRules\":{\"onlyInBell\":true,\"someLaterRule\":7}}", HouseRules(hideClock = true))
        val o = JSONObject(cfg).getJSONObject(FamilyContext.RULES_KEY)
        assertEquals(7, o.getInt("someLaterRule"))
        assertFalse(o.has("onlyInBell"))
        assertTrue(o.getBoolean("hideClock"))
        // with nothing of ours on, a later build's rule alone keeps the key
        assertTrue(JSONObject(HouseRules.into(cfg, HouseRules.NONE)).has(FamilyContext.RULES_KEY))
    }

    @Test fun hidingTheClockOutsideIsToldOnlyWhileTheClockIsHidden() {
        // a room's rule: kept with the room, and nothing without "Hide the clock" itself
        val rules = HouseRules(hideClock = true, hideClockOutside = true)
        assertTrue(HouseRules.of(HouseRules.into(null, rules)).hideClockOutside)
        assertFalse(HouseRules.of(HouseRules.into(null, rules.copy(hideClock = false))).hideClockOutside)
        // what euhome hears: outside only while hidden, with the end a routine's step has
        val on = FamilyContext(hideClock = true, hideClockOutside = true, hideClockOutsideUntil = 900L)
        val back = FamilyContext.parse(on.toJson().toString())
        assertTrue(back.hideClockOutsideNow)
        assertEquals(900L, back.hideClockOutsideUntil)
        val notHidden = FamilyContext(hideClockOutside = true, hideClockOutsideUntil = 900L)
        assertFalse(notHidden.hideClockOutsideNow)
        assertFalse(FamilyContext.parse(notHidden.toJson().toString()).hideClockOutside)
        assertFalse(FamilyContext.parse(FamilyContext(hideClock = true).toJson().toString()).hideClockOutsideNow)
    }
}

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
}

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

    @Test fun legacyHoldMessagesReadsAsMessages() {
        val r = HouseRules.of("{\"houseRules\":{\"holdMessages\":true,\"quiet\":true}}")
        assertEquals(HouseRules.Hold.MESSAGES, r.hold)
        assertTrue(r.quiet)
        assertTrue(r.bringAtEnd)
    }

    @Test fun rulesRoundTripThroughConfig() {
        val rules = HouseRules(HouseRules.Hold.ALL, bringAtEnd = false, quiet = true, sessionWindow = true)
        val cfg = HouseRules.into("{\"tags\":\"x\"}", rules)
        assertEquals(rules, HouseRules.of(cfg))
        assertEquals("x", JSONObject(cfg).getString("tags"))
    }

    @Test fun allOffRemovesTheKey() {
        val cfg = HouseRules.into("{\"houseRules\":{\"hold\":\"all\"}}", HouseRules.NONE.copy(bringAtEnd = false))
        assertFalse(JSONObject(cfg).has(FamilyContext.RULES_KEY))
    }

    @Test fun sessionWindowNeverToldToTheFamily() {
        val ctx = FamilyContext("u", "Work", true, rulesOn = true, since = 5, rules = HouseRules(sessionWindow = true))
        val back = FamilyContext.parse(ctx.toJson().toString())
        assertFalse(back.rules.sessionWindow)
        assertEquals(5L, back.since)
    }

    @Test fun holdingOnlyWhileInForce() {
        val rules = HouseRules(HouseRules.Hold.ALL, quiet = true)
        val off = FamilyContext("u", "Work", false, rulesOn = false, rules = rules)
        assertEquals(HouseRules.Hold.NONE, off.holding)
        assertFalse(off.quietNow)
        val on = off.copy(inSession = true, rulesOn = true, since = 1)
        assertEquals(HouseRules.Hold.ALL, on.holding)
        assertTrue(on.quietNow)
        assertEquals(on, FamilyContext.parse(on.toJson().toString()))
    }

    @Test fun versionOneMessageIsInForceWhileInRoom() {
        val v1 = "{\"version\":1,\"roomUid\":\"u\",\"roomName\":\"Work\",\"inSession\":false,\"holdMessages\":true,\"quiet\":false}"
        val c = FamilyContext.parse(v1)
        assertTrue(c.rulesOn)
        assertEquals(HouseRules.Hold.MESSAGES, c.holding)
    }

    @Test fun versionTwoCarriesVersionOneWordsForOldFollowers() {
        val on = FamilyContext("u", "Work", true, rulesOn = true, since = 1, rules = HouseRules(HouseRules.Hold.ALL, quiet = true))
        val o = on.toJson()
        assertTrue(o.getBoolean("holdMessages"))
        assertTrue(o.getBoolean("quiet"))
    }
}

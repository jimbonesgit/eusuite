package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** An app's switches over the family door: how they travel, who may ask, and that only a named switch is turned. */
class FamilySwitchesTest {
    @Test fun aListTravelsAsItIs() {
        val l = listOf(FamilySwitches.State("use", true), FamilySwitches.State("history_keep", false))
        assertEquals(l, FamilySwitches.decode(FamilySwitches.encode(l)))
    }

    @Test fun aSwitchsOwnNameTravelsWithIt() {
        val l = listOf(FamilySwitches.State("eumeter", true, "eumeter"), FamilySwitches.State("use", false))
        assertEquals(l, FamilySwitches.decode(FamilySwitches.encode(l)))
        val offers = listOf(FamilySwitches.Offer("desktop:slack", { true }, { }, name = "Slack"))
        assertEquals(listOf(FamilySwitches.State("desktop:slack", true, "Slack")), FamilySwitches.list(offers))
    }

    @Test fun malformedEntriesAreLeftOutNeverGuessed() {
        assertEquals(emptyList<FamilySwitches.State>(), FamilySwitches.decode(null))
        assertEquals(emptyList<FamilySwitches.State>(), FamilySwitches.decode("not json"))
        assertEquals(
            listOf(FamilySwitches.State("a", true)),
            FamilySwitches.decode("""[{"id":"a","on":true},{"id":"b"},{"on":true},{"id":"c","on":"yes"},7]"""),
        )
    }

    @Test fun aSetNamesOneSwitchAndAValue() {
        assertEquals("use=on", FamilySwitches.encodeSet("use", true))
        assertEquals(FamilySwitches.State("use", false), FamilySwitches.decodeSet("use=off"))
        assertEquals(FamilySwitches.State("a=b", true), FamilySwitches.decodeSet("a=b=on"))
        assertNull(FamilySwitches.decodeSet("use"))
        assertNull(FamilySwitches.decodeSet("use=maybe"))
        assertNull(FamilySwitches.decodeSet("=on"))
        assertNull(FamilySwitches.decodeSet(null))
    }

    @Test fun onlyEumeterMayAsk() {
        assertTrue(FamilySwitches.mayCallerAsk("com.eumeter.app"))
        assertFalse(FamilySwitches.mayCallerAsk("com.eumeter.eusync"))
        assertFalse(FamilySwitches.mayCallerAsk(null))
    }

    @Test fun turningReachesOnlyTheSwitchNamed() {
        var use = false
        var keep = true
        val offers = listOf(
            FamilySwitches.Offer("use", { use }, { use = it }),
            FamilySwitches.Offer("keep", { keep }, { keep = it }),
        )
        assertEquals(listOf(FamilySwitches.State("use", true), FamilySwitches.State("keep", true)), FamilySwitches.turn(offers, "use=on"))
        assertTrue(use); assertTrue(keep)
        // a switch the app never offered: nothing is turned, and the answer is absent
        assertNull(FamilySwitches.turn(offers, "other=off"))
        assertNull(FamilySwitches.turn(offers, "garbage"))
        assertTrue(use); assertTrue(keep)
    }

    @Test fun listingNeverTurnsAnything() {
        var sets = 0
        val offers = listOf(FamilySwitches.Offer("use", { false }, { sets++ }))
        assertEquals(listOf(FamilySwitches.State("use", false)), FamilySwitches.list(offers))
        assertEquals(0, sets)
    }
}

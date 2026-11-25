package com.eumeter.eusync.desktop

import com.eumeter.common.FamilySwitches
import com.eumeter.desk.DeskSwitches
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** eumeter's "What is recorded" turns eusync's "Runs on its own" through the family socket's answer. */
class DeskSwitchOffersTest {
    @Test fun runsRoundTrip() {
        var paused = false
        val offers = DeskSwitchOffers.offers({ !paused }, { paused = !it })
        assertEquals(listOf(FamilySwitches.State("runs", true)),
            FamilySwitches.decode(DeskSwitches.answer(FamilySwitches.OP_LIST, JSONObject(), offers)!!.getString(FamilySwitches.KEY_JSON)))
        val off = DeskSwitches.answer(FamilySwitches.OP_SET, JSONObject().put("arg", FamilySwitches.encodeSet("runs", false)), offers)!!
        assertTrue(off.getBoolean("ok"))
        assertTrue(paused)
        assertEquals(listOf(FamilySwitches.State("runs", false)), FamilySwitches.decode(off.getString(FamilySwitches.KEY_JSON)))
    }
}

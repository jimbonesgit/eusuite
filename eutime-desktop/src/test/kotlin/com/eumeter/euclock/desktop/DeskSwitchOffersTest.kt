package com.eumeter.euclock.desktop

import com.eumeter.common.FamilySwitches
import com.eumeter.desk.DeskSwitches
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** eumeter's "What is recorded" turns eutime's `use` through the family socket's answer: listed, turned, nothing else. */
class DeskSwitchOffersTest {
    @Test fun useRoundTrip() {
        var share = false
        val offers = DeskSwitchOffers.offers({ share }, { share = it })
        val list = DeskSwitches.answer(FamilySwitches.OP_LIST, JSONObject(), offers)!!
        assertEquals(listOf(FamilySwitches.State("use", false)), FamilySwitches.decode(list.getString(FamilySwitches.KEY_JSON)))
        val set = DeskSwitches.answer(FamilySwitches.OP_SET, JSONObject().put("arg", FamilySwitches.encodeSet("use", true)), offers)!!
        assertTrue(set.getBoolean("ok"))
        assertTrue(share)
        assertEquals(listOf(FamilySwitches.State("use", true)), FamilySwitches.decode(set.getString(FamilySwitches.KEY_JSON)))
        assertFalse(DeskSwitches.answer(FamilySwitches.OP_SET, JSONObject().put("arg", "keep=off"), offers)!!.getBoolean("ok"))
        assertTrue(share)
    }
}

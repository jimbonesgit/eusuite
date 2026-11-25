package com.eumeter.euview.desktop

import com.eumeter.common.FamilySwitches
import com.eumeter.desk.DeskSwitches
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** eumeter's "What is recorded" turns euview's `keep_recents` through the family socket's answer. */
class DeskSwitchOffersTest {
    @Test fun keepRecentsRoundTrip() {
        var keep = true
        val offers = DeskSwitchOffers.offers({ keep }, { keep = it })
        assertEquals(listOf(FamilySwitches.State("keep_recents", true)),
            FamilySwitches.decode(DeskSwitches.answer(FamilySwitches.OP_LIST, JSONObject(), offers)!!.getString(FamilySwitches.KEY_JSON)))
        val off = DeskSwitches.answer(FamilySwitches.OP_SET, JSONObject().put("arg", FamilySwitches.encodeSet("keep_recents", false)), offers)!!
        assertTrue(off.getBoolean("ok"))
        assertFalse(keep)
        assertEquals(listOf(FamilySwitches.State("keep_recents", false)), FamilySwitches.decode(off.getString(FamilySwitches.KEY_JSON)))
    }
}

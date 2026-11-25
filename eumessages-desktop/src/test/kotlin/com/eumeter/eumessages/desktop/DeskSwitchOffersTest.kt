package com.eumeter.eumessages.desktop

import com.eumeter.common.FamilySwitches
import com.eumeter.desk.DeskSwitches
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** eumeter's "What is recorded" turns which programs eumessages reads: Settings' own switches, the same settings written. */
class DeskSwitchOffersTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun states(store: Store, op: String, arg: String? = null): List<FamilySwitches.State> {
        val a = DeskSwitches.answer(op, JSONObject().apply { if (arg != null) put("arg", arg) }, DeskSwitchOffers.offers(store))!!
        assertTrue(a.optBoolean("ok"))
        return FamilySwitches.decode(a.getString(FamilySwitches.KEY_JSON))
    }

    @Test fun sourcesAndOtherProgramsRoundTrip() {
        val store = Store(tmp.newFolder())
        assertEquals(emptyList<FamilySwitches.State>(), states(store, FamilySwitches.OP_LIST))
        store.setIncluded(Sources.SIGNAL, true)
        store.setPref("heard", "b:Firefox\np:Slack")
        val listed = states(store, FamilySwitches.OP_LIST)
        assertEquals(listOf(
            FamilySwitches.State(DeskSwitchOffers.FROM + Sources.SIGNAL, true, Sources.label(Sources.SIGNAL)),
            FamilySwitches.State(DeskSwitchOffers.OTHER + "slack", false, "Slack"),
        ), listed)

        states(store, FamilySwitches.OP_SET, FamilySwitches.encodeSet(DeskSwitchOffers.FROM + Sources.SIGNAL, false))
        assertFalse(store.sources().first { it.pkg == Sources.SIGNAL }.included)
        assertTrue(Sources.SIGNAL in store.excluded())

        val after = states(store, FamilySwitches.OP_SET, FamilySwitches.encodeSet(DeskSwitchOffers.OTHER + "slack", true))
        assertEquals("1", store.pref("on.desktop:slack"))   // the very setting Settings › Other programs that notify writes
        assertTrue(after.first { it.id == DeskSwitchOffers.OTHER + "slack" }.on)
    }
}

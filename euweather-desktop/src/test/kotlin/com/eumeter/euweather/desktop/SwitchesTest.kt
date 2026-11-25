package com.eumeter.euweather.desktop

import com.eumeter.common.FamilySwitches
import com.eumeter.desk.DeskSwitches
import com.eumeter.euweather.Store
import com.eumeter.euweather.WeatherSwitches
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** eumeter's "What is recorded" turns euweather's own switches: the same keys Settings writes, kept across a restart. */
class SwitchesTest {
    private fun ask(store: Store, op: String, arg: String? = null): List<FamilySwitches.State> {
        val req = JSONObject().put("op", op).apply { if (arg != null) put("arg", arg) }
        val a = DeskSwitches.answer(op, req, WeatherSwitches.offers(store, phone = false))!!
        assertTrue(a.optBoolean("ok"))
        return FamilySwitches.decode(a.getString(FamilySwitches.KEY_JSON))
    }

    @Test fun listedTurnedAndKept() {
        val dir = Files.createTempDirectory("euweather-switches").toFile()
        val s = Store(DeskEnv(dir))
        assertEquals(
            listOf(FamilySwitches.State("history_keep", false), FamilySwitches.State("history_offer", false), FamilySwitches.State("carry", false)),
            ask(s, FamilySwitches.OP_LIST),
        )
        val after = ask(s, FamilySwitches.OP_SET, FamilySwitches.encodeSet("history_keep", true))
        assertTrue(after.first { it.id == "history_keep" }.on)
        assertTrue(s.keepingHistory)
        ask(s, FamilySwitches.OP_SET, FamilySwitches.encodeSet("history_offer", true))
        // what Settings shows after a restart is what eumeter turned
        val again = Store(DeskEnv(dir))
        assertTrue(again.keepingHistory)
        assertTrue(again.offeringHistory)
        // and the `use` door opens with it, as if turned in Settings
        assertTrue(DeskUse.answer(again, JSONObject().put("op", "use").put("arg", "0..1"), now = 5).optBoolean("ok"))
        ask(again, FamilySwitches.OP_SET, FamilySwitches.encodeSet("history_offer", false))
        assertFalse(Store(DeskEnv(dir)).offeringHistory)
    }

    @Test fun thePhonesOwnSwitchesAreNotOfferedHere() {
        val s = Store(DeskEnv(Files.createTempDirectory("euweather-switches").toFile()))
        val ids = WeatherSwitches.offers(s, phone = false).map { it.id }
        assertFalse("history_follow" in ids)
        assertFalse("here_follows" in ids)
        assertEquals(listOf("here_follows", "history_follow", "history_keep", "history_offer", "carry"), WeatherSwitches.offers(s, phone = true).map { it.id })
        val no = DeskSwitches.answer(FamilySwitches.OP_SET, JSONObject().put("arg", "history_follow=on"), WeatherSwitches.offers(s, phone = false))!!
        assertFalse(no.optBoolean("ok"))
    }
}

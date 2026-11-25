package com.eumeter.desk

import com.eumeter.common.FamilySwitches
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** An app's switches through a real family socket: listed, turned by id, and an app without them reads as absent. */
class DeskSwitchesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun listedAndTurnedThroughTheSocket() {
        var use = false
        val offers = listOf(FamilySwitches.Offer("use", { use }, { use = it }))
        val f = tmp.root.resolve("t.sock")
        val s = FamilySocket("eutest", DeskSwitches.OPS, f) { op, req -> DeskSwitches.answer(op, req, offers) }
        assertTrue(s.start())
        try {
            val list = FamilySocket.ask(f, JSONObject().put("op", FamilySwitches.OP_LIST))!!
            assertEquals(listOf(FamilySwitches.State("use", false)), FamilySwitches.decode(list.getString(FamilySwitches.KEY_JSON)))
            assertFalse(use)
            val set = FamilySocket.ask(f, JSONObject().put("op", FamilySwitches.OP_SET).put("arg", FamilySwitches.encodeSet("use", true)))!!
            assertTrue(set.getBoolean("ok"))
            assertTrue(use)
            assertEquals(listOf(FamilySwitches.State("use", true)), FamilySwitches.decode(set.getString(FamilySwitches.KEY_JSON)))
            // a switch it never offered: refused, nothing turned
            val no = FamilySocket.ask(f, JSONObject().put("op", FamilySwitches.OP_SET).put("arg", "other=off"))!!
            assertFalse(no.getBoolean("ok"))
            assertTrue(use)
        } finally { s.stop() }
    }

    @Test fun anAppWithoutSwitchesIsAbsent() {
        val f = tmp.root.resolve("old.sock")
        val s = FamilySocket("euold", file = f) { _, _ -> null }
        assertTrue(s.start())
        try {
            assertNull(FamilySocket.ask(f, JSONObject().put("op", FamilySwitches.OP_LIST)))
        } finally { s.stop() }
    }

    @Test fun anyOtherOpIsLeftToTheApp() {
        assertNull(DeskSwitches.answer("show", JSONObject(), emptyList()))
    }
}

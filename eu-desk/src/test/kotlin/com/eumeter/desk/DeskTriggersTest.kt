package com.eumeter.desk

import com.eumeter.common.EuApps
import com.eumeter.common.FamilyTriggers
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskTriggersTest {
    private val now = 1_800_000_000_000L
    private fun fireReq(app: String, at: Long = now) = JSONObject().put(FamilyTriggers.KEY_JSON,
        FamilyTriggers.toJson(FamilyTriggers.Fire(app, "stop", emptyMap(), at, "stop:1")).toString())

    @Test fun onlyFamilyDesktopProgramsOtherThanEumeter() {
        assertEquals(EuApps.EUFILES, DeskTriggers.callerOf("eufiles"))
        assertNull(DeskTriggers.callerOf("eumeter"))
        assertNull(DeskTriggers.callerOf("eumaps"))   // no desktop program
        assertNull(DeskTriggers.callerOf("firefox"))
        assertNull(DeskTriggers.callerOf(null))
    }

    @Test fun fireRunsOnlyWhenVetted() {
        var ran = 0
        val run: (FamilyTriggers.Fire) -> Int = { ran++; 2 }
        val ok = DeskTriggers.answer(FamilyTriggers.OP_FIRE, fireReq("eufiles"), { emptyList() }, run, now)!!
        assertTrue(ok.optBoolean("ok")); assertEquals(2, ok.optInt("ran"))
        val self = DeskTriggers.answer(FamilyTriggers.OP_FIRE, fireReq("eumeter"), { emptyList() }, run, now)!!
        assertFalse(self.optBoolean("ok"))
        val late = DeskTriggers.answer(FamilyTriggers.OP_FIRE, fireReq("eufiles", now - FamilyTriggers.LATE_LIMIT_MS - 1), { emptyList() }, run, now)!!
        assertEquals("too_late", late.optString("error"))
        assertEquals(1, ran)
    }

    @Test fun wantedIsPerCallerApp() {
        val r = DeskTriggers.answer(FamilyTriggers.OP_WANTED, JSONObject().put("app", "eusafe"),
            { app -> if (app == "eusafe") listOf(FamilyTriggers.Want("locked")) else emptyList() }, { 0 }, now)!!
        assertEquals(listOf(FamilyTriggers.Want("locked")), FamilyTriggers.parseWants(r.optString(FamilyTriggers.KEY_JSON)))
        assertFalse(DeskTriggers.answer(FamilyTriggers.OP_WANTED, JSONObject().put("app", "nobody"), { emptyList() }, { 0 }, now)!!.optBoolean("ok"))
        assertNull(DeskTriggers.answer("other", JSONObject(), { emptyList() }, { 0 }, now))
    }

    /** A copy still running under its old name (euclock) is the renamed app: it is answered, and its firing is its own. */
    @Test fun aFormerNameIsAnsweredAsTheRenamedApp() {
        val r = DeskTriggers.answer(FamilyTriggers.OP_WANTED, JSONObject().put("app", "euclock"),
            { app -> if (com.eumeter.common.EuApps.current(app) == "eutime") listOf(FamilyTriggers.Want("stop")) else emptyList() }, { 0 }, now)!!
        assertTrue(r.optBoolean("ok"))
        assertEquals(listOf(FamilyTriggers.Want("stop")), FamilyTriggers.parseWants(r.optString(FamilyTriggers.KEY_JSON)))
        var ran = 0
        val fired = DeskTriggers.answer(FamilyTriggers.OP_FIRE, fireReq("euclock"), { emptyList() }, { ran++; 1 }, now)!!
        assertTrue(fired.toString(), fired.optBoolean("ok"))
        assertEquals(1, ran)
    }
}

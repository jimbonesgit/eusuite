package com.eumeter.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The blank desk between sessions: one rule, read by the phone and the computer (T86). */
class CleanSlateTest {
    @Test fun `a room clears unless its own setting says not to`() {
        assertTrue(CleanSlate.on(null)); assertTrue(CleanSlate.on("{}")); assertTrue(CleanSlate.on("not json"))
        assertFalse(CleanSlate.on("""{"sessionCleanSlate":false}"""))
    }

    @Test fun `a window out of the room is never the room's to clear`() {
        assertTrue(CleanSlate.isWindowOut("""{"superRoom":true}"""))
        assertFalse(CleanSlate.isWindowOut(null)); assertFalse(CleanSlate.isWindowOut("{}"))
    }

    @Test fun `only what holds something is cleared, and a yes or no to no`() {
        for (t in listOf("NOTE", "TODO", "SCALE", "boolean")) assertTrue(t, CleanSlate.clears(t))
        for (t in listOf("SPACER", "WIDGET", "ROOM")) assertFalse(t, CleanSlate.clears(t))
        assertEquals(false, CleanSlate.valueBool("BOOLEAN")); assertEquals(null, CleanSlate.valueBool("NOTE"))
    }
}

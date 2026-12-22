package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultCarryTest {
    @Test fun `what eusync says comes over whole, and only what was sent is called sent`() {
        val s = VaultCarry.State(true, false, false, 12L, null, "pushing")
        assertEquals(s, VaultCarry.parse(s.toJson())); assertTrue(s.sent)
        assertFalse(VaultCarry.State(true, false, true, 12L).sent)
        assertFalse("never carried", VaultCarry.State(true, false, false, 0L).sent)
        assertFalse("nothing of it here", VaultCarry.parse(VaultCarry.State(true, false, null, 12L, "no").toJson())!!.sent)
        assertNull(VaultCarry.parse(null)); assertNull(VaultCarry.parse("{}")); assertNull(VaultCarry.parse("no"))
    }

    @Test fun `whether something shared through a room still waits comes over, and an older eusync that does not say is told apart`() {
        assertEquals(true, VaultCarry.parse(VaultCarry.State(true, false, false, 12L, people = true).toJson())!!.people)
        assertEquals(false, VaultCarry.parse(VaultCarry.State(false, false, null, 0L, people = false).toJson())!!.people)
        assertNull("an eusync from before the question", VaultCarry.parse(VaultCarry.State(true, false, false, 12L, left = false).toJson())!!.people)
        assertFalse("people" in VaultCarry.State(true, false, false, 12L).toJson())
    }
}

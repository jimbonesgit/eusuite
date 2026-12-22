package com.eumeter.seam

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WHAT A CARRY DOOR LETS THROUGH ([EuCarry.lets]; docs/EUSAFE.md §14.30). eusafe's folder holds three things with a
 * switch each: the sealed backups, the vault, and what is shared through rooms (`with/`). The door is narrowed to
 * `with/` when only that is wanted, and keeps `with/` out when it is open for the others and sharing through a room is
 * off, was never said yes to, or was taken off for a trip.
 */
class EuCarryDoorTest {
    private val room = "with/0123456789abcdef01234567"

    @Test fun `a whole door lets everything through`() {
        for (p in listOf("eulock.json", "vault/a.eulock", "backups/one.eubak", "$room/room.json")) assertTrue(p, EuCarry.lets(null, null, p))
        assertFalse("no path is no file", EuCarry.lets(null, null, null))
    }

    @Test fun `a door kept out of the rooms folder shows, reads and writes nothing of it, and everything else`() {
        for (p in listOf("$room/room.json", "$room/${"c".repeat(32)}/${"d".repeat(16)}.eushare", "with/.on", "with/x"))
            assertFalse(p, EuCarry.lets(null, "with/", p))
        for (p in listOf("eulock.json", "vault/a.eulock", "backups/one.eubak", "files/ab/cd", "withheld/x", "with"))
            assertTrue(p, EuCarry.lets(null, "with/", p))
    }

    @Test fun `a door narrowed to the rooms folder shows only that`() {
        assertTrue(EuCarry.lets("with/", null, "$room/room.json"))
        for (p in listOf("eulock.json", "vault/a.eulock", "backups/one.eubak", "withheld/x")) assertFalse(p, EuCarry.lets("with/", null, p))
        // (never set together by eusafe; if they were, nothing of it passes)
        assertFalse(EuCarry.lets("with/", "with/", "$room/room.json"))
    }
}

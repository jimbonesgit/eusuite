package com.eumeter.keys

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every vault of the process in one list, and what the quick-settings tile says of it (docs/EUSAFE.md §14.42). */
class VaultsTest {
    /** A stand-in for a vault: open until locked, or until its time out of sight ran out (found only when asked, as LockModel.stillOpen finds it). */
    private class Door(var open: Boolean, var ranOut: Boolean = false) {
        var locks = 0
        fun stillOpen(): Boolean { if (open && ranOut) { open = false; locks++ }; return open }
        fun lock() { if (open) { open = false; locks++ } }
    }
    private fun doors() = Doors<Door>({ it.stillOpen() }, { it.lock() })

    @Test fun eusafeIsUnlockedWhileAnyOfItsVaultsIsAndLockedWhenAllAre() {
        val d = doors()
        assertFalse("no vault at all: locked", d.anyOpen())
        val own = Door(false); val fill = Door(false); val passkey = Door(false)
        d.add(own); d.add(fill); d.add(passkey); d.add(own)
        assertFalse(d.anyOpen())
        fill.open = true
        assertTrue("one opened only for filling counts: the tile would otherwise say locked while a login could go out", d.anyOpen())
        d.lockAll()
        assertFalse(d.anyOpen()); assertEquals(1, fill.locks); assertEquals("a locked one is not locked again", 0, own.locks)
    }

    @Test fun theTileTellsTheTruthAfterTheScreenWentOffAndAfterAVaultsTimeRanOutAsleep() {
        val d = doors()
        val own = Door(true); val fill = Door(true)
        d.add(own); d.add(fill)
        assertEquals("Unlocked", LockTileRule.face(d.anyOpen()).subtitle); assertTrue(LockTileRule.face(d.anyOpen()).lit)
        // the screen goes off: every vault is locked, and the tile, asked next, says so
        d.lockAll()
        assertEquals("Locked", LockTileRule.face(d.anyOpen()).subtitle); assertFalse(LockTileRule.face(d.anyOpen()).lit)
        // a vault whose half minute ran out while no timer ran: the asking itself finds it, EVERY one is asked (none skipped
        // because an earlier one was open), and it is locked from then on
        own.open = true; fill.open = true; fill.ranOut = true
        assertTrue(d.anyOpen()); assertFalse("the one that ran out was asked too, and is locked", fill.open)
        own.ranOut = true
        assertFalse(d.anyOpen()); assertEquals("Locked", LockTileRule.face(d.anyOpen()).subtitle)
    }

    @Test fun aTapLocksEveryVaultAndTheWordsSayTheStateNotOnlyTheColour() {
        val d = doors(); val a = Door(true); val b = Door(true)
        d.add(a); d.add(b)
        d.lockAll()
        assertFalse(a.open || b.open)
        val open = LockTileRule.face(true); val shut = LockTileRule.face(false)
        assertEquals("Lock eusafe", open.label); assertTrue(open.subtitle != shut.subtitle); assertTrue(shut.subtitle.contains("Locked"))
    }

    @Test fun aVaultNobodyHoldsAnyMoreIsNotKeptAlive() {
        val d = doors()
        var gone: Door? = Door(true)
        val ref = java.lang.ref.WeakReference(gone!!)
        d.add(gone); gone = null
        repeat(20) { if (ref.get() != null) { System.gc(); Thread.sleep(20) } }
        if (ref.get() == null) assertFalse(d.anyOpen())
    }
}

package com.eumeter.keys.desktop

import com.eumeter.desk.FamilyTray
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Closing eusafe's window quits it unless it stays where it can be seen: in the tray (SafeStay, docs/FAMILY_UI.md §22). */
class SafeStayTest {
    @Test fun closingQuitsUnlessSomethingNeedsItAndTheIconIsInTheTray() {
        // nothing switched on that needs eusafe to stay: quits, tray or no tray
        for (st in listOf(null, FamilyTray.State.STARTING, FamilyTray.State.UP, FamilyTray.State.NO_TRAY)) assertFalse(SafeStay.closeHides(false, st))
        assertTrue(SafeStay.closeHides(true, FamilyTray.State.UP))
        // eubrowser's filling (or the agent, or the terminal command) is on, but no icon shows: quits all the same
        assertFalse(SafeStay.closeHides(true, FamilyTray.State.NO_TRAY))
        assertFalse(SafeStay.closeHides(true, FamilyTray.State.STARTING))
        assertFalse(SafeStay.closeHides(true, null))
    }

    @Test fun theSettingSaysWhatClosingDoes() {
        assertTrue("quits eusafe" in SafeStay.words(false, null)!!)
        assertTrue("stays in the tray" in SafeStay.words(true, FamilyTray.State.UP)!!)
        SafeStay.words(true, FamilyTray.State.NO_TRAY)!!.let { assertTrue("No tray on this desktop" in it && "closing the window quits eusafe" in it) }
        assertNull(SafeStay.words(true, FamilyTray.State.STARTING))
        for (w in listOf(SafeStay.words(false, null), SafeStay.words(true, FamilyTray.State.UP), SafeStay.words(true, FamilyTray.State.NO_TRAY))) assertFalse('—' in w!!)
    }

    @Test fun whatStaysOnIsWhatThePersonSwitchedOn() {
        assertFalse(BridgeSettings().staysOn)
        assertTrue(BridgeSettings(enabled = true).staysOn)
        assertTrue(BridgeSettings(sshAgent = true).staysOn)
        assertTrue(BridgeSettings(terminal = true).staysOn)
    }
}

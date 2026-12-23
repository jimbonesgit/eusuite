package com.eumeter.eumessages.desktop

import com.eumeter.desk.FamilyTray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Closing the window quits; going on is the person's choice and only in the tray (Stay.kt, docs/FAMILY_UI.md §22).
 * What closing does, and what becomes of "keep listening when the window is closed" from before 2026-12-23.
 */
class StayTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun store(vararg prefs: Pair<String, String>) = Store(tmp.newFolder()).also { s -> prefs.forEach { (k, v) -> s.setPref(k, v) } }

    @Test fun closingQuitsUnlessChosenAndTheIconIsInTheTray() {
        // never chosen: quits, tray or no tray
        for (st in listOf(null, FamilyTray.State.STARTING, FamilyTray.State.UP, FamilyTray.State.NO_TRAY)) assertFalse(StayChoice.closeHides(false, st))
        // chosen, and the icon is there: into the tray
        assertTrue(StayChoice.closeHides(true, FamilyTray.State.UP))
        // chosen, but no tray icon shows (none on this desktop, not there yet, switched off): quits whatever the switch says
        assertFalse(StayChoice.closeHides(true, FamilyTray.State.NO_TRAY))
        assertFalse(StayChoice.closeHides(true, FamilyTray.State.STARTING))
        assertFalse(StayChoice.closeHides(true, null))
    }

    @Test fun someoneNewStartsWithItOffAndIsToldNothing() {
        val s = store()
        assertFalse(StayChoice.wanted(s, startsAtLogin = false))
        assertEquals("0", s.pref(StayChoice.KEY))
        assertFalse(StayChoice.changeDue(s))
    }

    @Test fun someoneItWentOnUnseenForGetsTheTrayAndIsToldOnce() {
        // closed the window once under the old default: the notification "still listening" had been shown
        val closed = store(StayChoice.OLD_TOLD to "1")
        assertTrue(StayChoice.wanted(closed, false)); assertTrue(StayChoice.changeDue(closed))
        // switched it on themselves
        val chose = store(StayChoice.OLD to "1")
        assertTrue(StayChoice.wanted(chose, false)); assertTrue(StayChoice.changeDue(chose))
        // had it start with the computer (without a window, then)
        val login = store()
        assertTrue(StayChoice.wanted(login, startsAtLogin = true)); assertTrue(StayChoice.changeDue(login))
        // said once: not due again, and the choice is kept as made
        StayChoice.changeSaid(closed)
        assertFalse(StayChoice.changeDue(closed)); assertTrue(StayChoice.wanted(closed, false))
    }

    @Test fun someoneWhoHadSwitchedItOffStaysOff() {
        val s = store(StayChoice.OLD to "0", StayChoice.OLD_TOLD to "1")
        assertFalse(StayChoice.wanted(s, startsAtLogin = true))
        assertFalse(StayChoice.changeDue(s))
    }

    @Test fun theChoiceMadeHereIsNeverWorkedOutAgain() {
        val s = store(StayChoice.OLD_TOLD to "1")
        assertTrue(StayChoice.wanted(s, false))
        StayChoice.set(s, false)
        assertFalse(StayChoice.wanted(s, startsAtLogin = true))
        // and it is kept in the folder: a new start reads the same
        assertFalse(StayChoice.wanted(Store(s.home), startsAtLogin = true))
    }

    @Test fun theWordsSayWhatIsTrue() {
        assertTrue("quits" in StayChoice.words(false, null))
        assertTrue("in the tray" in StayChoice.words(true, FamilyTray.State.UP))
        assertTrue("No tray on this desktop" in StayChoice.words(true, FamilyTray.State.NO_TRAY) && "closing the window quits" in StayChoice.words(true, FamilyTray.State.NO_TRAY))
        assertTrue("now quits" in StayChoice.changedWords(up = false))
        assertTrue("its icon is in the tray" in StayChoice.changedWords(up = true))
        assertEquals("Starts in the tray, without a window.", StayChoice.loginWords(canAutostart = true, wanted = true))
        assertEquals("Starts with its window open.", StayChoice.loginWords(canAutostart = true, wanted = false))
        // no em dash in what a person reads
        for (w in listOf(StayChoice.words(false, null), StayChoice.words(true, FamilyTray.State.UP), StayChoice.words(true, FamilyTray.State.NO_TRAY), StayChoice.changedWords(true), StayChoice.changedWords(false), STAY_TITLE)) assertFalse('—' in w)
    }
}

// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.strip

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Undo and Redo hold the strip until something else is used (docs/EUKEYBOARD.md §27). The codes here are made up. */
class EuToolbarHoldTest {
    private val undo = -31; private val redo = -32; private val left = -21
    private fun press(code: Int, now: Long = 0) = EuToolbarHold.key(code, undo, redo, now)
    @After fun rest() = EuToolbarHold.other()

    @Test fun nothingIsHeldBeforeAPress() = assertFalse(EuToolbarHold.holds())

    @Test fun undoHoldsAndSoDoesRedo() {
        press(undo); assertTrue(EuToolbarHold.holds())
        EuToolbarHold.other()
        press(redo); assertTrue(EuToolbarHold.holds())
    }

    @Test fun severalUndosInARowStayHeld() {
        for (i in 0 until 8) { press(if (i % 3 == 2) redo else undo, i * 300L); assertTrue("press $i", EuToolbarHold.holds()) }
    }

    @Test fun aLetterEndsIt() { press(undo); press('a'.code); assertFalse(EuToolbarHold.holds()) }

    @Test fun anotherToolbarKeyEndsIt() { press(redo); press(left); assertFalse(EuToolbarHold.holds()) }

    @Test fun anythingElseEndsIt() { press(undo); EuToolbarHold.other(); assertFalse(EuToolbarHold.holds()) }

    @Test fun theUndosOwnCaretMoveDoesNotEndIt() {
        press(undo, 10_000)
        EuToolbarHold.moved(10_040); EuToolbarHold.moved(10_000 + EuToolbarHold.OWN_MS)
        assertTrue(EuToolbarHold.holds())
    }

    @Test fun aLaterCaretMoveIsThePersonsAndEndsIt() {
        press(undo, 10_000)
        EuToolbarHold.moved(10_001 + EuToolbarHold.OWN_MS)
        assertFalse(EuToolbarHold.holds())
    }

    @Test fun eachPressStartsTheCountAgain() {
        press(undo, 10_000); press(undo, 11_000)
        EuToolbarHold.moved(11_900)
        assertTrue(EuToolbarHold.holds())
    }

    @Test fun aClockThatWentBackEndsItRatherThanHoldingForGood() {
        press(undo, 10_000); EuToolbarHold.moved(500)
        assertFalse(EuToolbarHold.holds())
    }

    @Test fun aCaretMoveWithNothingHeldHoldsNothing() { EuToolbarHold.moved(5); assertFalse(EuToolbarHold.holds()) }
}

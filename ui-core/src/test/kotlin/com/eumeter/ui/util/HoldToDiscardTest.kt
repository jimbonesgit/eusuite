package com.eumeter.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Discard is a hold, never a tap (Jim, 2026-11-17). */
class HoldToDiscardTest {
    @Test fun `a tap never confirms`() {
        assertFalse(HoldToDiscard.confirms(0))
        assertFalse(HoldToDiscard.confirms(120))
        assertFalse(HoldToDiscard.confirms(HoldToDiscard.HOLD_MS - 1))
    }

    @Test fun `only the whole hold confirms`() {
        assertTrue(HoldToDiscard.confirms(HoldToDiscard.HOLD_MS))
        assertTrue(HoldToDiscard.confirms(HoldToDiscard.HOLD_MS + 500))
    }

    @Test fun `the hold is longer than any tap or long-press`() {
        assertTrue(HoldToDiscard.HOLD_MS >= 1_000L)
    }

    @Test fun `fill tracks the press and stays in range`() {
        assertEquals(0f, HoldToDiscard.progress(0), 0f)
        assertEquals(0.5f, HoldToDiscard.progress(HoldToDiscard.HOLD_MS / 2), 0.001f)
        assertEquals(1f, HoldToDiscard.progress(HoldToDiscard.HOLD_MS * 3), 0f)
        assertEquals(0f, HoldToDiscard.progress(-50), 0f)
    }

    @Test fun `the length lost reads as a clock`() {
        assertEquals("0:00", HoldToDiscard.length(0))
        assertEquals("1:05", HoldToDiscard.length(65_000))
        assertEquals("1:02:03", HoldToDiscard.length(3_723_000))
    }
}

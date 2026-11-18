package com.eumeter.look

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The switch shows at once and is kept where the app keeps it. */
class EuTonesTest {
    @After fun reset() { EuTones.save = null; EuTide.enabled = true }

    @Test fun setShowsAndKeeps() {
        val kept = mutableListOf<Boolean>()
        EuTones.save = { kept += it }
        EuTones.set(false)
        assertFalse(EuTide.enabled)
        EuTones.set(true)
        assertTrue(EuTide.enabled)
        assertEquals(listOf(false, true), kept)
    }

    @Test fun withNothingBoundItStillTurnsForThisRun() {
        EuTones.set(false)
        assertFalse(EuTide.enabled)
    }
}

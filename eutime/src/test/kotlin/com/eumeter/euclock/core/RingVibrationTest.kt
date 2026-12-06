package com.eumeter.euclock.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RingVibrationTest {
    @Test fun `untouched, the ring vibrates as it always did`() {
        assertTrue(RingVibration.DEFAULT)
        assertTrue(RingVibration.on(null))
    }

    @Test fun `the stored choice is the choice`() {
        assertFalse(RingVibration.on(false))
        assertTrue(RingVibration.on(true))
    }

    @Test fun `off, or a phone that cannot, never vibrates`() {
        assertTrue(RingVibration.vibrates(setting = true, hasVibrator = true))
        assertFalse(RingVibration.vibrates(setting = false, hasVibrator = true))
        assertFalse(RingVibration.vibrates(setting = true, hasVibrator = false))
    }

    @Test fun `the pattern is the one the ring has always used, repeating from its start`() {
        assertArrayEquals(longArrayOf(0, 700, 500, 700, 1_200), RingVibration.PATTERN)
        assertEquals(0, RingVibration.REPEAT_FROM)
    }
}

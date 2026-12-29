package com.eumeter.ui.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Pulse button's glow: what it always was, 0.15 to 0.35 and back in 1.8 s each way, in steps too small to be seen. */
class PulseGlowTest {
    @Test fun `up and down again, evenly`() {
        assertEquals(0.15f, glowAlphaAt(0), 1e-4f)
        assertEquals(0.25f, glowAlphaAt(900), 1e-4f)
        assertEquals(0.35f, glowAlphaAt(1_800), 1e-4f)
        assertEquals(0.25f, glowAlphaAt(2_700), 1e-4f)
        assertEquals(0.15f, glowAlphaAt(3_600), 1e-4f)
        assertEquals(glowAlphaAt(500), glowAlphaAt(36_500), 1e-4f)
    }

    @Test fun `no step is more than two of a colour's 256 shades`() {
        for (ms in 0L..7_200L step 50) assertTrue(kotlin.math.abs(glowAlphaAt(ms + 50) - glowAlphaAt(ms)) * 255 < 2f)
    }
}

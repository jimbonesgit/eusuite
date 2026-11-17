package com.eumeter.ui.panel

import com.eumeter.ui.theme.AmberGlow
import org.junit.Assert.assertTrue
import org.junit.Test

/** The notification orb fades through yellow to amber — never to the
 *  logo's orange-red (Jim, 2026-11-17: "a bit too orange"). */
class OrbHuesTest {
    @Test fun `no stop is redder than the amber`() {
        val amberRatio = AmberGlow.green / AmberGlow.red
        ORB_HUES.forEach { (at, c) ->
            assertTrue("stop $at is redder than amber", c.green / c.red >= amberRatio - 0.001f)
        }
    }

    @Test fun `stops run outward in order`() {
        assertTrue(ORB_HUES.zipWithNext().all { (a, b) -> a.first < b.first })
    }
}

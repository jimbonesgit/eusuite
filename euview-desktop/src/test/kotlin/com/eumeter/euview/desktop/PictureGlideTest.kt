package com.eumeter.euview.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The picture's zoom glides to where the wheel sent it, through every size between, and arrives exactly. */
class PictureGlideTest {
    private fun ctl() = PictureCtl().apply { measured(800f, 600f, 1000f, 700f, fullWidth = 4000); reset() }

    @Test fun aNotchGlidesThroughTheSizesBetween() {
        val c = ctl()
        c.zoomToward(1.15f)
        assertTrue(c.gliding)
        assertEquals(1f, c.scale, 1e-6f)                 // nothing jumps when the wheel turns
        val seen = ArrayList<Float>()
        var frames = 0
        while (c.glide(16f) && frames++ < 200) seen += c.scale
        assertFalse(c.gliding)
        assertEquals(1.15f, c.scale, 1e-4f)              // and it arrives exactly
        assertTrue("several sizes between", seen.size >= 5)
        assertTrue("always closer", seen.zipWithNext().all { (a, b) -> b > a })
    }

    @Test fun notchesAddUpWhileItIsStillMoving() {
        val c = ctl()
        c.zoomToward(1.15f); c.glide(16f); c.zoomToward(1.15f); c.glide(16f); c.zoomToward(1.15f)
        var frames = 0
        while (c.glide(16f) && frames++ < 300) Unit
        assertEquals(1.15f * 1.15f * 1.15f, c.scale, 1e-3f)
    }

    @Test fun itStopsAtTheLimitsAndWhenAnotherActTakesOver() {
        val c = ctl()
        c.zoomToward(0.5f)                                // already fitted: nowhere smaller to go
        assertFalse(c.gliding)
        c.zoomToward(1000f)
        var frames = 0
        while (c.glide(16f) && frames++ < 2000) Unit
        assertFalse(c.gliding)
        assertEquals(40f, c.scale, 1e-2f)                 // 8× its own pixels (natural = 5)
        c.zoomToward(0.5f); c.glide(16f); c.fit()
        assertFalse(c.gliding)
        assertEquals(1f, c.scale, 1e-6f)
    }

    @Test fun whatIsUnderThePointerStaysThere() {
        val c = ctl()
        c.zoomToward(2f, fx = 200f, fy = -100f)
        var frames = 0
        while (c.glide(16f) && frames++ < 300) Unit
        // the picture's point that was under (200, -100) at scale 1 is still there: offset = focus * (1 - scale)
        assertEquals(-200f, c.ox, 0.5f)
        assertEquals(100f, c.oy, 0.5f)
    }
}

package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StepDownTest {
    private val seen = "Decoder init failed: c2.exynos.vp9.decoder, Format(315, 2160p60, null, video/x-vnd.on2.vp9, vp9, 26538845, null, [3840, 2160, 60.0], [-1, -1])"

    @Test fun readsThePictureOutOfTheEnginesError() {
        assertEquals(StepDown.Rung(2160, 60, false), StepDown.read(seen))
        assertEquals(StepDown.Rung(1080, 30, true), StepDown.read("Decoder init failed: x, Format(137, 1080p, null, video/avc, avc1.640028, 4000000, null, [1920, 1080, 29.97], [-1, -1])"))
        assertNull(StepDown.read("Response code: 403"))
        assertNull(StepDown.read(null))
        assertTrue(StepDown.isDecoder(seen))
        assertFalse(StepDown.isDecoder("Response code: 403"))
    }

    @Test fun theWayDownEndsAndNeverClimbs() {
        var at: StepDown.Rung? = StepDown.read(seen)
        val walked = ArrayList<String>()
        while (true) { at = StepDown.after(at) ?: break; walked += at.spec }
        assertEquals(listOf("1920,1080,60,vp9", "1920,1080,30,avc", "1280,720,30,avc", "640,360,30,avc"), walked)
        assertNull(StepDown.after(StepDown.Rung(360, 30, true)))
        assertNull(StepDown.after(StepDown.Rung(240, 30, true)))
    }

    @Test fun sameHeightStepsToFewerFramesOrToAvc() {
        assertEquals(StepDown.Rung(1080, 30, true), StepDown.after(StepDown.Rung(1080, 60, false)))
        assertEquals(StepDown.Rung(1080, 30, true), StepDown.after(StepDown.Rung(1080, 30, false)))
        assertEquals(StepDown.Rung(1080, 30, true), StepDown.after(StepDown.Rung(1080, 60, true)))
        assertEquals(StepDown.Rung(720, 30, true), StepDown.after(StepDown.Rung(1080, 30, true)))
        assertEquals(StepDown.Rung(720, 30, true), StepDown.after(StepDown.Rung(720, 60, false)))
        assertEquals(StepDown.Rung(1080, 60, false), StepDown.after(StepDown.Rung(1440, 30, false)))
        assertEquals(StepDown.UNKNOWN, StepDown.after(null))
    }

    @Test fun laterVideosAreHeldToWhatThePhoneManaged() {
        val ceiling = StepDown.Rung(1080, 60, false)
        assertEquals(ceiling, StepDown.held(StepDown.Rung(2160, 60, false), ceiling))
        assertEquals(ceiling, StepDown.held(null, ceiling))
        assertNull(StepDown.held(StepDown.Rung(720, 30, true), ceiling))
        assertNull(StepDown.held(ceiling, ceiling))
        assertNull(StepDown.held(StepDown.Rung(2160, 60, false), null))
        assertEquals("1080p60", ceiling.label)
        assertEquals("720p", StepDown.Rung(720, 30, true).label)
    }
}

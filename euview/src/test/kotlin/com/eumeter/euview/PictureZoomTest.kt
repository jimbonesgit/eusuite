package com.eumeter.euview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureZoomTest {

    @Test fun aHugePhotoStepsCloserThenToItsOwnPixels() {
        // a 50 MP photo on a phone: fitted at about an eighth of its pixels, 100% a long way in
        val fit = 0.13f
        val levels = PictureZoom.levels(fit)
        assertEquals(2, levels.size)
        assertEquals(0.325f, levels[0], 1e-4f)
        assertEquals(1f, levels[1], 1e-4f)
        assertEquals(0.325f, PictureZoom.next(fit, fit)!!, 1e-4f)
        assertEquals(1f, PictureZoom.next(fit, levels[0])!!, 1e-4f)
        // at 100% (or pinched past it): the whole picture again
        assertNull(PictureZoom.next(fit, 1f))
        assertNull(PictureZoom.next(fit, 3f))
        // pinched to somewhere between: on to the next stop above, never back down a little
        assertEquals(1f, PictureZoom.next(fit, 0.6f)!!, 1e-4f)
    }

    @Test fun anOrdinaryPhotoGoesToItsOwnPixels() {
        // a 12 MP photo: fitted at about a quarter; 100% is one useful step in, never the library's 16×
        assertEquals(listOf(1f), PictureZoom.levels(0.27f))
        assertEquals(1f, PictureZoom.next(0.27f, 0.27f)!!, 1e-4f)
        assertNull(PictureZoom.next(0.27f, 1f))
    }

    @Test fun aPictureNearTheScreensSizeGoesStraightToItsOwnPixels() {
        // 100% is closer than the fit but not far off: one stop
        assertEquals(listOf(1f), PictureZoom.levels(0.6f))
        assertEquals(1f, PictureZoom.next(0.6f, 0.6f)!!, 1e-4f)
        assertNull(PictureZoom.next(0.6f, 1f))
    }

    @Test fun aSmallPictureGetsOneStepCloser() {
        // an icon shown at its own size, or already enlarged to fit: 100% is no closer, so 2.5× the fit
        assertEquals(listOf(2.5f), PictureZoom.levels(1f))
        assertEquals(listOf(7.5f), PictureZoom.levels(3f))
        assertNull(PictureZoom.next(1f, 2.5f))
        // never past the deepest zoom the viewer allows
        assertEquals(listOf(16f), PictureZoom.levels(8f))
        assertTrue(PictureZoom.levels(16f).isEmpty())
        assertNull(PictureZoom.next(16f, 16f))
    }

    @Test fun nothingKnownIsNoZoom() {
        assertTrue(PictureZoom.levels(0f).isEmpty())
        assertTrue(PictureZoom.levels(Float.NaN).isEmpty())
        assertNull(PictureZoom.next(0f, 0f))
    }
}

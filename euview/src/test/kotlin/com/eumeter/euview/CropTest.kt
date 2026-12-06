package com.eumeter.euview

import com.eumeter.euview.Crop.Frame
import com.eumeter.euview.Crop.Handle
import com.eumeter.euview.Crop.Pixels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The crop frame's maths (Crop.kt): taking hold, dragging, whole pixels, and the stored rectangle under each orientation. */
class CropTest {
    private fun near(a: Float, b: Float) = assertEquals(a, b, 1e-5f)

    @Test fun theWholePictureIsNoCrop() {
        assertTrue(Crop.WHOLE.whole)
        assertFalse(Frame(0f, 0f, 0.9f, 1f).whole)
    }

    @Test fun aTouchTakesTheCornerThenTheEdgeThenTheFrame() {
        val f = Frame(0.2f, 0.2f, 0.8f, 0.8f)
        assertEquals(Handle.TOP_LEFT, Crop.handleAt(f, 0.21f, 0.19f, 0.05f, 0.05f))
        assertEquals(Handle.BOTTOM_RIGHT, Crop.handleAt(f, 0.83f, 0.78f, 0.05f, 0.05f))
        assertEquals(Handle.TOP, Crop.handleAt(f, 0.5f, 0.22f, 0.05f, 0.05f))
        assertEquals(Handle.LEFT, Crop.handleAt(f, 0.18f, 0.5f, 0.05f, 0.05f))
        assertEquals(Handle.RIGHT, Crop.handleAt(f, 0.8f, 0.5f, 0.05f, 0.05f))
        assertEquals(Handle.MOVE, Crop.handleAt(f, 0.5f, 0.5f, 0.05f, 0.05f))
        assertNull(Crop.handleAt(f, 0.05f, 0.05f, 0.05f, 0.05f))
        // beside an edge but past its ends: nothing
        assertNull(Crop.handleAt(f, 0.5f, 0.95f, 0.05f, 0.05f))
    }

    @Test fun inASmallFrameTheNearerLineTakesTheTouch() {
        val f = Frame(0.50f, 0.50f, 0.54f, 0.54f)
        assertEquals(Handle.TOP_LEFT, Crop.handleAt(f, 0.49f, 0.49f, 0.05f, 0.05f))
        assertEquals(Handle.BOTTOM_RIGHT, Crop.handleAt(f, 0.55f, 0.55f, 0.05f, 0.05f))
    }

    @Test fun aCornerMovesItsTwoLinesOnly() {
        val f = Crop.drag(Crop.WHOLE, Handle.TOP_LEFT, 0.25f, 0.1f)
        near(0.25f, f.l); near(0.1f, f.t); near(1f, f.r); near(1f, f.b)
        val g = Crop.drag(f, Handle.RIGHT, -0.2f, 0.5f)
        near(0.8f, g.r); near(0.1f, g.t); near(1f, g.b)
    }

    @Test fun aLineStopsAtThePictureAndShortOfTheOppositeLine() {
        val f = Frame(0.2f, 0.2f, 0.8f, 0.8f)
        near(0f, Crop.drag(f, Handle.LEFT, -5f, 0f).l)
        near(1f, Crop.drag(f, Handle.BOTTOM, 0f, 5f).b)
        val squeezed = Crop.drag(f, Handle.LEFT, 5f, 0f)
        near(0.8f - Crop.MIN, squeezed.l); near(0.8f, squeezed.r)
        val up = Crop.drag(f, Handle.BOTTOM, 0f, -5f)
        near(0.2f + Crop.MIN, up.b)
    }

    @Test fun movedAsAWholeItKeepsItsSizeAndStaysInside() {
        val f = Frame(0.2f, 0.2f, 0.6f, 0.5f)
        val m = Crop.drag(f, Handle.MOVE, 0.9f, -0.9f)
        near(1f, m.r); near(0f, m.t); near(f.width, m.width); near(f.height, m.height)
    }

    @Test fun wholePixelsNeverEmptyNeverOutside() {
        assertEquals(Pixels(0, 0, 4000, 3000), Crop.pixels(Crop.WHOLE, 4000, 3000))
        assertEquals(Pixels(1000, 300, 2000, 2400), Crop.pixels(Frame(0.25f, 0.1f, 0.75f, 0.9f), 4000, 3000))
        // a sliver on a tiny picture is still one pixel, inside it
        val p = Crop.pixels(Frame(0.99f, 0.99f, 1f, 1f), 3, 3)
        assertTrue(p.w >= 1 && p.h >= 1 && p.x + p.w <= 3 && p.y + p.h <= 3)
        assertEquals("2000 × 2400 pixels", Crop.words(Pixels(1000, 300, 2000, 2400)))
    }

    @Test fun theShownSizeSwapsForAQuarterTurn() {
        assertEquals(4000 to 3000, Crop.shownSize(4000, 3000, 1))
        assertEquals(4000 to 3000, Crop.shownSize(4000, 3000, 3))
        for (o in 5..8) assertEquals(3000 to 4000, Crop.shownSize(4000, 3000, o))
    }

    @Test fun theWholeShownPictureIsTheWholeStoredOneUnderEveryOrientation() {
        for (o in 1..8) {
            val (sw, sh) = Crop.shownSize(40, 30, o)
            assertEquals("orientation $o", Pixels(0, 0, 40, 30), Crop.stored(Pixels(0, 0, sw, sh), o, 40, 30))
        }
    }

    @Test fun aCropKeepsItsAreaAndStaysInsideUnderEveryOrientation() {
        for (o in 1..8) {
            val (sw, sh) = Crop.shownSize(40, 30, o)
            val shown = Pixels(2, 3, sw - 10, sh - 12)
            val s = Crop.stored(shown, o, 40, 30)
            assertEquals("orientation $o", shown.w * shown.h, s.w * s.h)
            assertTrue("orientation $o", s.x >= 0 && s.y >= 0 && s.x + s.w <= 40 && s.y + s.h <= 30)
            assertEquals("orientation $o", Crop.quarterTurned(o), s.w == shown.h && s.h == shown.w && shown.w != shown.h)
        }
    }

    @Test fun theShownTopLeftCornerIsWhereEachOrientationPutsIt() {
        // a stored 40 × 30 file; the shown picture's top-left 4 × 2 (or 2 × 4 turned) corner
        val w = 40; val h = 30
        assertEquals(Pixels(0, 0, 4, 2), Crop.stored(Pixels(0, 0, 4, 2), 1, w, h))
        // mirrored left-right: the stored top-right
        assertEquals(Pixels(36, 0, 4, 2), Crop.stored(Pixels(0, 0, 4, 2), 2, w, h))
        // upside down: the stored bottom-right
        assertEquals(Pixels(36, 28, 4, 2), Crop.stored(Pixels(0, 0, 4, 2), 3, w, h))
        assertEquals(Pixels(0, 28, 4, 2), Crop.stored(Pixels(0, 0, 4, 2), 4, w, h))
        // transposed: the stored top-left, sides swapped
        assertEquals(Pixels(0, 0, 2, 4), Crop.stored(Pixels(0, 0, 4, 2), 5, w, h))
        // shown a quarter turn clockwise (a phone held upright): the stored bottom-left
        assertEquals(Pixels(0, 26, 2, 4), Crop.stored(Pixels(0, 0, 4, 2), 6, w, h))
        assertEquals(Pixels(38, 26, 2, 4), Crop.stored(Pixels(0, 0, 4, 2), 7, w, h))
        // shown a quarter turn anticlockwise: the stored top-right
        assertEquals(Pixels(38, 0, 2, 4), Crop.stored(Pixels(0, 0, 4, 2), 8, w, h))
    }
}

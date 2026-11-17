package com.eumeter.ui.panel

import com.eumeter.ui.panel.DrawerFront.DoubleTap
import com.eumeter.ui.panel.DrawerFront.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The double tap on a CLOSED drawer tile: a tile one column wide or one row
 * high goes back to its front and opens nothing; 2×2 and up keeps each
 * page's own double tap and wears the "back to the front" icon while away.
 * The span is the home grid's (eight columns), the unit of the resize handle.
 *
 * Faces below are the phone's (8 columns on a 360 dp screen: a 36 dp cell,
 * 8 dp gaps) less the stack's lean (5 dp off the width, 7 dp off the height).
 */
class DrawerFrontTest {
    private fun face(cols: Int, rows: Int, cell: Float = 36f): Pair<Float, Float> =
        (cols * cell + (cols - 1) * 8f - 5f) to (rows * cell + (rows - 1) * 8f - 7f)

    private fun small(cols: Int, rows: Int, cell: Float = 36f): Boolean =
        face(cols, rows, cell).let { (w, h) -> DrawerFront.isSmall(cols, rows, w, h) }

    private fun tap(cols: Int, rows: Int, page: Page, atFront: Boolean = false): DoubleTap =
        face(cols, rows).let { (w, h) -> DrawerFront.doubleTap(cols, rows, w, h, page, atFront) }

    @Test fun `any dimension of one is small, however long the other`() {
        for ((c, r) in listOf(1 to 1, 2 to 1, 1 to 2, 4 to 1, 1 to 4, 8 to 1, 1 to 8)) {
            assertTrue("$c×$r", small(c, r))
        }
    }

    @Test fun `two by two and up is large`() {
        for ((c, r) in listOf(2 to 2, 3 to 2, 2 to 3, 4 to 2, 2 to 4, 3 to 3, 4 to 4, 8 to 2)) {
            assertFalse("$c×$r", small(c, r))
        }
    }

    @Test fun `the span decides, not the size drawn`() {
        // A one-row tile drawn very large (a wide desktop page) is still small…
        assertTrue(DrawerFront.isSmall(8, 1, 900f, 120f))
        // …and a 2×2 drawn at the phone's 75 × 73 dp is large.
        assertFalse(DrawerFront.isSmall(2, 2, 75f, 73f))
    }

    @Test fun `the floor - a two by two too small for the icon's target is small`() {
        // The target and 8 dp of face beside it, each way.
        assertFalse(DrawerFront.isSmall(2, 2, 56f, 56f))
        assertTrue(DrawerFront.isSmall(2, 2, 55f, 80f))
        assertTrue(DrawerFront.isSmall(2, 2, 80f, 55f))
        // A 280 dp screen: 26 dp cells, a 2×2 face of 55 × 53.
        assertTrue(small(2, 2, cell = 26f))
        // A 320 dp screen: 31 dp cells, 65 × 63 — still large.
        assertFalse(small(2, 2, cell = 31f))
    }

    @Test fun `a small drawer away from its front goes back to it, whatever the page`() {
        for (page in Page.values().filter { it != Page.FRONT }) {
            assertEquals(page.name, DoubleTap.TO_FRONT, tap(1, 1, page))
            assertEquals(page.name, DoubleTap.TO_FRONT, tap(4, 1, page))
            assertEquals(page.name, DoubleTap.TO_FRONT, tap(1, 3, page))
        }
    }

    @Test fun `a small drawer never opens history, on its front either`() {
        // No summary page: the first entry is the front, and stays put.
        assertEquals(DoubleTap.NOTHING, tap(1, 1, Page.METRIC, atFront = true))
        assertEquals(DoubleTap.NOTHING, tap(1, 1, Page.APP, atFront = true))
        assertEquals(DoubleTap.NOTHING, tap(1, 1, Page.FRONT, atFront = true))
    }

    @Test fun `a large drawer keeps the page's own double tap`() {
        assertEquals(DoubleTap.PAGE_OWN, tap(2, 2, Page.METRIC))
        assertEquals(DoubleTap.PAGE_OWN, tap(3, 2, Page.METRIC))
        assertEquals(DoubleTap.PAGE_OWN, tap(4, 2, Page.METRIC))
        assertEquals(DoubleTap.PAGE_OWN, tap(4, 2, Page.METRIC, atFront = true))
        assertEquals(DoubleTap.PAGE_OWN, tap(4, 4, Page.APP))
        assertEquals(DoubleTap.PAGE_OWN, tap(4, 4, Page.ROOM_DOOR))
    }

    @Test fun `a large drawer's summary, doors and inner drawers have no double tap`() {
        assertEquals(DoubleTap.NOTHING, tap(4, 2, Page.FRONT, atFront = true))
        assertEquals(DoubleTap.NOTHING, tap(4, 2, Page.DRAWER_DOOR))
        assertEquals(DoubleTap.NOTHING, tap(4, 2, Page.CHILD_DRAWER))
    }

    @Test fun `the icon shows only on a large face away from the front, and never in edit mode`() {
        val (w, h) = face(2, 2)
        assertTrue(DrawerFront.showsIcon(2, 2, w, h, atFront = false, inert = false, pageCount = 5))
        assertFalse(DrawerFront.showsIcon(2, 2, w, h, atFront = true, inert = false, pageCount = 5))
        assertFalse(DrawerFront.showsIcon(2, 2, w, h, atFront = false, inert = true, pageCount = 5))
        assertFalse(DrawerFront.showsIcon(2, 2, w, h, atFront = false, inert = false, pageCount = 1))
        val (sw, sh) = face(4, 1)
        assertFalse(DrawerFront.showsIcon(4, 1, sw, sh, atFront = false, inert = false, pageCount = 5))
    }

    @Test fun `the nearest front of the carousel, back on a tie`() {
        // Five pages, started in the middle of the carousel at 5000.
        assertEquals(5000, DrawerFront.frontPage(5000, 5))
        assertEquals(5000, DrawerFront.frontPage(5001, 5))
        assertEquals(5000, DrawerFront.frontPage(5002, 5))
        assertEquals(5005, DrawerFront.frontPage(5003, 5))
        assertEquals(5005, DrawerFront.frontPage(5004, 5))
        // Swiped backwards past the front.
        assertEquals(5000, DrawerFront.frontPage(4999, 5))
        assertEquals(4995, DrawerFront.frontPage(4997, 5))
        // Four pages, two away either way: back.
        assertEquals(4000, DrawerFront.frontPage(4002, 4))
        // Every answer is a front.
        for (p in 0..40) for (n in 1..7) assertEquals(0, DrawerFront.frontPage(p, n) % n)
    }

    @Test fun `no pages, no move`() {
        assertEquals(3, DrawerFront.frontPage(3, 0))
    }
}

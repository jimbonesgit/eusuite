package com.eumeter.ui.panel

import com.eumeter.ui.panel.DrawerFront.DoubleTap
import com.eumeter.ui.panel.DrawerFront.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The double tap on a CLOSED drawer tile: a small face goes back to its
 * front and opens nothing; a larger face keeps each page's own double tap
 * and wears the "back to the front" icon while away.
 *
 * Faces below are the phone's (8 columns on a 360 dp screen: a 36 dp cell,
 * 8 dp gaps) less the stack's lean (5 dp off the width, 7 dp off the height).
 */
class DrawerFrontTest {
    private fun face(cols: Int, rows: Int): Pair<Float, Float> =
        (cols * 36f + (cols - 1) * 8f - 5f) to (rows * 36f + (rows - 1) * 8f - 7f)

    private fun tap(cols: Int, rows: Int, page: Page, atFront: Boolean = false): DoubleTap =
        face(cols, rows).let { (w, h) -> DrawerFront.doubleTap(w, h, page, atFront) }

    @Test fun `one cell, one row, one column and two by two are small`() {
        for ((c, r) in listOf(1 to 1, 2 to 1, 1 to 2, 4 to 1, 1 to 4, 8 to 1, 2 to 2, 3 to 2, 2 to 3)) {
            val (w, h) = face(c, r)
            assertTrue("$c×$r", DrawerFront.isSmall(w, h))
        }
    }

    @Test fun `four by two and three by three and up are large`() {
        for ((c, r) in listOf(4 to 2, 2 to 4, 3 to 3, 4 to 4, 8 to 2)) {
            val (w, h) = face(c, r)
            assertFalse("$c×$r", DrawerFront.isSmall(w, h))
        }
    }

    @Test fun `the icon's target is never more than a fifth of a large face`() {
        val target = DrawerFront.ICON_TARGET_DP * DrawerFront.ICON_TARGET_DP
        assertFalse(DrawerFront.isSmall(120f, 96f))
        assertTrue(120f * 96f >= 5 * target)
        assertTrue(DrawerFront.isSmall(119f, 96f))
        // Wide enough in area, but too low for the target to leave the face alone.
        assertTrue(DrawerFront.isSmall(400f, 71f))
    }

    @Test fun `a small drawer away from its front goes back to it, whatever the page`() {
        for (page in Page.values().filter { it != Page.FRONT }) {
            assertEquals(page.name, DoubleTap.TO_FRONT, tap(1, 1, page))
            assertEquals(page.name, DoubleTap.TO_FRONT, tap(2, 2, page))
        }
    }

    @Test fun `a small drawer never opens history, on its front either`() {
        // No summary page: the first entry is the front, and stays put.
        assertEquals(DoubleTap.NOTHING, tap(1, 1, Page.METRIC, atFront = true))
        assertEquals(DoubleTap.NOTHING, tap(1, 1, Page.APP, atFront = true))
        assertEquals(DoubleTap.NOTHING, tap(1, 1, Page.FRONT, atFront = true))
    }

    @Test fun `a large drawer keeps the page's own double tap`() {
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
        val (w, h) = face(4, 2)
        assertTrue(DrawerFront.showsIcon(w, h, atFront = false, inert = false, pageCount = 5))
        assertFalse(DrawerFront.showsIcon(w, h, atFront = true, inert = false, pageCount = 5))
        assertFalse(DrawerFront.showsIcon(w, h, atFront = false, inert = true, pageCount = 5))
        assertFalse(DrawerFront.showsIcon(w, h, atFront = false, inert = false, pageCount = 1))
        val (sw, sh) = face(1, 1)
        assertFalse(DrawerFront.showsIcon(sw, sh, atFront = false, inert = false, pageCount = 5))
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

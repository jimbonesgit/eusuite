package com.eumeter.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.awt.Insets
import java.awt.Point
import java.awt.Rectangle

/**
 * Where a tray pop-out stands (PopPlace), over the two screens it went wrong on (Jim, 2026-12-04): a wide screen
 * at the right with the top bar and a dock, the laptop's at the left with a dock only — the figures the desktop
 * itself gave that day, X's pixels two to a unit.
 */
class PopPlaceTest {
    // what Java said: the wide screen (its first, the main one) without insets, the bar's 32 on the laptop's
    private val wide = PopPlace.Device(Rectangle(1536, 0, 3440, 1440), 2.0, Insets(0, 0, 0, 0), main = true)
    private val laptop = PopPlace.Device(Rectangle(0, 0, 1536, 960), 2.0, Insets(32, 51, 0, 0), main = false)
    // what the window manager said (_GTK_WORKAREAS_D0)
    private val areas = listOf(Rectangle(3206, 64, 6746, 2816), Rectangle(102, 0, 2970, 1920))
    private val screens = PopPlace.screensFrom(listOf(wide, laptop), areas)

    @Test fun `each screen's usable part is the window manager's, not Java's`() {
        assertEquals(Rectangle(1603, 32, 3373, 1408), screens[0].work)
        assertEquals(Rectangle(51, 0, 1485, 960), screens[1].work)
        assertEquals(true, screens[0].primary)
    }

    @Test fun `a click on the wide screen's bar opens under the icon, under the bar, no higher than a window may be`() {
        val s = PopPlace.at(Point(4000, 16), null, screens, 440)!!
        assertEquals(4000 - 220, s.x)
        // at the bar's end, where the tray is: kept on the screen
        assertEquals(1536 + 3440 - 440 - 8, PopPlace.at(Point(4900, 16), null, screens, 440)!!.x)
        assertEquals(40, s.y)
        assertEquals(1408 - 16, s.maxHeight)
        assertEquals(screens[0], s.screen)
    }

    @Test fun `a click on the other screen opens on that screen, never on Java's first`() {
        val s = PopPlace.at(Point(1400, 10), null, screens, 440)!!
        assertEquals(screens[1], s.screen)
        // kept inside it: the icon is nearer the edge than half the panel
        assertEquals(51 + 1485 - 440 - 8, s.x)
        assertEquals(8, s.y)
    }

    @Test fun `from the menu it opens where the icon was clicked last, else on the main screen, at the right`() {
        assertEquals(screens[1], PopPlace.at(null, Point(1400, 10), screens, 440)!!.screen)
        val s = PopPlace.at(null, null, screens, 440)!!
        assertEquals(screens[0], s.screen)
        assertEquals(1536 + 3440 - 440 - 8, s.x)
    }

    @Test fun `a click point on no screen goes to the nearest one`() {
        assertEquals(screens[1], PopPlace.screenOf(Point(700, 1200), screens))
        assertEquals(screens[0], PopPlace.screenOf(Point(6000, 20), screens))
    }

    @Test fun `asked for from eubrowser it drops down there, on that screen, wholly on it whatever was said`() {
        // the button near the right of a window on the wide screen: the panel ends where the button does, under it
        PopPlace.under(PopPlace.Edge(3000, 90, true), 440, 480, screens)!!.let { assertEquals(listOf(2560, 90), listOf(it.x, it.y)); assertEquals(screens[0], it.screen) }
        // a login box: it begins where the box does
        PopPlace.under(PopPlace.Edge(300, 200, false), 440, 480, screens)!!.let { assertEquals(listOf(300, 200), listOf(it.x, it.y)); assertEquals(screens[1], it.screen) }
        // a window filling the laptop's screen: its right edge is the wide screen's left, and the panel stays on the laptop's
        assertEquals(screens[1], PopPlace.under(PopPlace.Edge(1536, 80, true), 440, 480, screens)!!.screen)
        // low on the screen: up as far as it must be
        assertEquals(960 - 8 - 480, PopPlace.under(PopPlace.Edge(300, 940, false), 440, 480, screens)!!.y)
        // nonsense: on a screen all the same
        for (e in listOf(PopPlace.Edge(-900000, -900000, true), PopPlace.Edge(900000, 900000, false), PopPlace.Edge(Int.MIN_VALUE, Int.MAX_VALUE, true))) {
            val s = PopPlace.under(e, 440, 480, screens)!!
            assertEquals(true, s.screen.work.contains(Rectangle(s.x, s.y, 440, 480)))
        }
        assertNull(PopPlace.under(PopPlace.Edge(1, 1, false), 440, 480, emptyList()))
    }

    @Test fun `where it was dragged to is kept while it is on a screen, and moved up to have room`() {
        val s = PopPlace.kept(Point(300, 200), 440, 64, 480, screens)!!
        assertEquals(300, s.x); assertEquals(200, s.y); assertEquals(960 - 8 - 200, s.maxHeight)
        // too low for its content: up, as far as it must
        assertEquals(960 - 8 - 480, PopPlace.kept(Point(300, 800), 440, 64, 480, screens)!!.y)
        // the laptop's screen gone: the spot is on no screen
        assertNull(PopPlace.kept(Point(300, 200), 440, 64, 480, PopPlace.screensFrom(listOf(wide), areas.take(1))))
        // across the edge between two screens, or under the bar: not a place to stand
        assertNull(PopPlace.kept(Point(1400, 200), 440, 64, 480, screens))
        assertNull(PopPlace.kept(Point(2000, 10), 440, 64, 480, screens))
    }

    @Test fun `one screen without a window manager's word uses Java's insets, several use the whole screen`() {
        val one = PopPlace.screensFrom(listOf(PopPlace.Device(Rectangle(0, 0, 1536, 960), 1.25, Insets(32, 0, 0, 0), true)), emptyList())
        assertEquals(Rectangle(0, 32, 1536, 928), one[0].work)
        val two = PopPlace.screensFrom(listOf(wide, laptop), emptyList())
        assertEquals(Rectangle(0, 0, 1536, 960), two[1].work)
        assertNull(PopPlace.at(Point(1, 1), null, emptyList(), 440))
    }
}

package com.eumeter.ui.filesmanager

import org.junit.Assert.assertEquals
import org.junit.Test

/** ONE PUSH IS ONE THING (Jim, 2026-12-17): which mouse button goes back a folder, and which never does. */
class MouseNavTest {
    @Test fun `on a computer the side buttons go back and forward, a sideways push does neither`() {
        assertEquals(-1, MouseNav.awt(6)); assertEquals(1, MouseNav.awt(7))
        // AWT's 4 and 5: the steps of a sideways scroll, a burst of them for one push
        assertEquals(0, MouseNav.awt(4)); assertEquals(0, MouseNav.awt(5))
        for (b in listOf(null, 0, 1, 2, 3, 8)) assertEquals("button $b", 0, MouseNav.awt(b))
    }

    @Test fun `where the buttons come named, the names are believed`() {
        assertEquals(-1, MouseNav.named(back = true, forward = false))
        assertEquals(1, MouseNav.named(back = false, forward = true))
        assertEquals(0, MouseNav.named(back = false, forward = false))
    }
}

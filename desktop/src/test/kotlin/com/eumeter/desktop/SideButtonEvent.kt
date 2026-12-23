package com.eumeter.desktop

import java.awt.Component
import java.awt.event.MouseEvent

/**
 * A press or release of one of a mouse's EXTRA buttons (4 to 7: what a sideways push arrives as on some hardware),
 * for the harness tests that hand one to a scene.
 *
 * AWT's own event refuses to be made with such a button unless it can ask a screen how many buttons its mouse has,
 * and a test's JVM has no screen (docs/TESTS.md). The code under test reads only the event's `button`, so this one
 * is made with no button and answers with the one meant.
 */
class SideButtonEvent(source: Component, id: Int, at: Long, x: Int, y: Int, private val side: Int) :
    MouseEvent(source, id, at, 0, x, y, 1, false, NOBUTTON) {
    override fun getButton(): Int = side
}

package com.eumeter.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent

class SidewaysPushTest {
    private val here = object : java.awt.Component() {}
    // (without a screen Java makes no event of a button past the third: it is told which it is)
    private fun mouse(id: Int, button: Int, mods: Int = 0): MouseEvent =
        object : MouseEvent(here, id, 7L, mods, 30, 40, 130, 140, 1, false, 0) { override fun getButton() = button }

    @Test fun `a press of either sideways button is one wheel step with Shift, that way, at that place`() {
        for ((button, way) in listOf(4 to -1, 5 to 1)) {
            val s = SidewaysPush.instead(mouse(MouseEvent.MOUSE_PRESSED, button, InputEvent.getMaskForButton(button))) as MouseWheelEvent
            assertEquals(way, s.wheelRotation); assertEquals(way.toDouble(), s.preciseWheelRotation, 0.0)
            assertTrue(s.isShiftDown); assertFalse("no button is held", s.modifiersEx and InputEvent.getMaskForButton(button) != 0)
            assertEquals(listOf(30, 40, 130, 140), listOf(s.x, s.y, s.xOnScreen, s.yOnScreen))
            assertEquals(button == 4, (s as SidewaysPush.Step).left)
        }
    }

    @Test fun `its release and click are nothing, so a push is counted once`() {
        for (b in 4..5) { assertNull(SidewaysPush.instead(mouse(MouseEvent.MOUSE_RELEASED, b))); assertNull(SidewaysPush.instead(mouse(MouseEvent.MOUSE_CLICKED, b))) }
    }

    @Test fun `every other button and the wheel itself go through untouched`() {
        for (b in listOf(0, 1, 2, 3, 6, 7)) mouse(MouseEvent.MOUSE_PRESSED, b).let { assertSame(it, SidewaysPush.instead(it)) }
        val wheel = MouseWheelEvent(here, MouseEvent.MOUSE_WHEEL, 0L, 0, 1, 1, 0, false, 0, 3, 1)
        assertSame(wheel, SidewaysPush.instead(wheel))
    }

    @Test fun `Ctrl held stays held`() {
        assertTrue((SidewaysPush.instead(mouse(MouseEvent.MOUSE_PRESSED, 5, InputEvent.CTRL_DOWN_MASK)) as MouseWheelEvent).isControlDown)
    }
}

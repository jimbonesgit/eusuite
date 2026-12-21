package com.eumeter.eufiles.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.event.MouseEvent
import java.io.File

/**
 * ONE PRESS IS ONE THING (Jim, 2026-12-17: "mouse clicks or taps being taken as more than one thing when there is
 * cleraly one and only one function intended"), in eufiles: a sideways push over a folder is not "back", however many
 * steps it comes in; the mouse's own back and forward buttons are, once each.
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class OnePressOneThingTest {
    private val panel = javax.swing.JPanel()
    private var t = 500_000L

    /** A press and its release as the window gets them: [awt] is the button's number there, [named] what Compose makes of it. */
    private suspend fun Stage.press(awt: Int, named: PointerButton, at: Offset = Offset(700f, 500f)) {
        fun native(id: Int) = object : MouseEvent(panel, id, t, 0, at.x.toInt(), at.y.toInt(), 1, false, NOBUTTON) { override fun getButton() = awt }
        val held = PointerButtons(isBackPressed = named == PointerButton.Back, isForwardPressed = named == PointerButton.Forward)
        t += 400
        scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = t, buttons = held, nativeEvent = native(MouseEvent.MOUSE_PRESSED), button = named)
        scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = t + 10, nativeEvent = native(MouseEvent.MOUSE_RELEASED), button = named)
        settle(150)
    }

    @Test fun `a sideways push stays in the folder, the back and forward buttons go one folder each`() = Stage.play("Docs", set = { home ->
        File(home, "Docs/Deeper").mkdirs(); File(home, "Docs/upper.txt").writeText("x"); File(home, "Docs/Deeper/lower.txt").writeText("x")
    }) {
        val sub = place("Deeper").center
        click(sub); click(sub, soon = true)
        until("Deeper is open") { shows("lower.txt") }
        // AWT's buttons 4 and 5, which Compose names back and forward: a touchpad's push to the side, in a burst
        repeat(4) { press(4, PointerButton.Back) }
        repeat(2) { press(5, PointerButton.Forward) }
        settle(300)
        assertTrue("still in Deeper: " + words(), shows("lower.txt")); assertFalse(shows("upper.txt"))
        // the mouse's own side buttons (X11's 8 and 9)
        press(6, PointerButton(5))
        until("back in Docs") { shows("upper.txt") }
        assertFalse(shows("lower.txt"))
        press(7, PointerButton(6))
        until("forward into Deeper again") { shows("lower.txt") }
    }
}

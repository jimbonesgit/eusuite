package com.eumeter.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import com.eumeter.ui.gesture.LocalPointerDialect
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.PointerDialect
import com.eumeter.ui.gesture.panelGestures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * THE MOUSE'S OTHER BUTTONS ON A TILE (ui-core gesture/PanelGestures).
 *
 * The machine's right-click branch (EditMode at the press, consumed to the
 * end) and middle-click branch (AltOpen) were waited for with Compose's
 * `awaitFirstDown`, which for a mouse only ever reports a PRIMARY press — so
 * neither branch could fire on the desktop: a right-click on a tile reached
 * edit mode only through the home's own dead-space fallback, and a middle
 * click on a note or drawer did nothing. These drive a real composition with
 * real pointer events and read what the machine said.
 */
class PanelGesturesButtonsHarnessTest {

    private fun run(act: (press: (PointerButtons, PointerButton?, PointerType) -> Unit) -> Unit): List<PanelGestureEvent> {
        val seen = mutableListOf<PanelGestureEvent>()
        val scene = ImageComposeScene(width = 200, height = 200, density = Density(1f)) {
            CompositionLocalProvider(LocalPointerDialect provides PointerDialect.Mouse) {
                Box(Modifier.fillMaxSize().panelGestures { seen += it })
            }
        }
        val t0 = System.currentTimeMillis()
        var now = 0L
        fun frames(ms: Long) {
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) {
                now = System.currentTimeMillis() - t0
                scene.render(now * 1_000_000L).close()
                Thread.sleep(4)
            }
            now = System.currentTimeMillis() - t0
        }
        try {
            val at = Offset(100f, 100f)
            frames(50)
            act { buttons, button, type ->
                scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = now, type = type)
                frames(20)
                scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = now, type = type, buttons = buttons, button = button)
                frames(60)
                scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = now, type = type, buttons = PointerButtons(), button = button)
                frames(700)   // past the double-tap window: the press resolves
            }
        } finally { scene.close() }
        return seen
    }

    @Test fun `a right-click on a tile is its hold - edit mode, never a tap`() {
        val seen = run { press -> press(PointerButtons(isSecondaryPressed = true), PointerButton.Secondary, PointerType.Mouse) }
        assertEquals(listOf(PanelGestureEvent.EditMode), seen)
    }

    @Test fun `a middle click on a tile opens it aside`() {
        val seen = run { press -> press(PointerButtons(isTertiaryPressed = true), PointerButton.Tertiary, PointerType.Mouse) }
        assertEquals(listOf(PanelGestureEvent.AltOpen), seen)
    }

    @Test fun `a left click is still a tap`() {
        val seen = run { press -> press(PointerButtons(isPrimaryPressed = true), PointerButton.Primary, PointerType.Mouse) }
        assertTrue("a click starts with the press cue: $seen", seen.firstOrNull() == PanelGestureEvent.Down)
        assertTrue("a click resolves as a tap: $seen", seen.any { it is PanelGestureEvent.Tap })
        assertTrue("never edit mode: $seen", PanelGestureEvent.EditMode !in seen)
    }

    @Test fun `a touch is unchanged - a tap`() {
        val seen = run { press -> press(PointerButtons(isPrimaryPressed = true), null, PointerType.Touch) }
        assertTrue("a touch resolves as a tap: $seen", seen.any { it is PanelGestureEvent.Tap })
        assertTrue("never edit mode: $seen", PanelGestureEvent.EditMode !in seen)
    }

    @Test fun `a scroll-step button press on a tile is nothing at all`() {
        // AWT's buttons 4/5 (a sideways scroll step on Jim's hardware, PageSwipe) carry no primary,
        // secondary or tertiary bit: the machine must not take them for a click (a click logs data).
        val seen = run { press -> press(PointerButtons(), PointerButton(5), PointerType.Mouse) }
        assertEquals(emptyList<PanelGestureEvent>(), seen)
    }
}

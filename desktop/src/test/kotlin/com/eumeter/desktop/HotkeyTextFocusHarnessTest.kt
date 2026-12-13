package com.eumeter.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Density
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.Hotkeys
import com.eumeter.desktop.ui.PageArrowKeys
import com.eumeter.desktop.ui.TextFocusTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ARROWS BELONG TO A FOCUSED TEXT FIELD (Jim, 2026-11-08: "when text
 * entry is up on desktop, arrow keys should move text not homescreen pages
 * behind it"). The window's hotkey layer runs before the field, so it has
 * to know; TextFocusTracker tells it. This drives the real pieces: a text
 * field under the tracker, PageArrowKeys installed, the hotkey handler
 * fed a bare Right arrow with the field focused and again after it lets go.
 */
class HotkeyTextFocusHarnessTest {

    @Test
    fun `a bare arrow flips no page while a text field has the keyboard, and flips once it lets go`() {
        val focus = FocusRequester()
        var flips = 0
        var text by mutableStateOf("")
        var fm: FocusManager? = null
        Hotkeys.textInputActive = false
        val scene = ImageComposeScene(width = 600, height = 300, density = Density(1f)) {
            EumeterTheme {
                TextFocusTracker {
                    fm = LocalFocusManager.current
                    Column {
                        BasicTextField(text, { text = it }, Modifier.focusRequester(focus))
                        PageArrowKeys(enabled = true) { flips += it }
                    }
                }
            }
        }
        try {
            scene.render(0).close()
            val toCompose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt")
                .getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)
            val comp = java.awt.Container()
            val right = androidx.compose.ui.input.key.KeyEvent(
                toCompose.invoke(
                    null,
                    java.awt.event.KeyEvent(
                        comp, java.awt.event.KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0,
                        java.awt.event.KeyEvent.VK_RIGHT, java.awt.event.KeyEvent.CHAR_UNDEFINED,
                    ),
                )!!,
            )
            val handler = Hotkeys.handler ?: error("PageArrowKeys installed no handler")

            // Nothing focused: the arrow is the page's.
            assertFalse(Hotkeys.textInputActive)
            assertTrue(handler(right))
            assertEquals(1, flips)

            // The field takes the keyboard: the arrow is the caret's.
            focus.requestFocus()
            scene.render(16_000_000L).close()
            scene.render(32_000_000L).close()
            assertTrue("the tracker should see the field take the keyboard", Hotkeys.textInputActive)
            assertFalse(handler(right))
            assertEquals(1, flips)

            // It lets go: the page has its arrows back.
            fm!!.clearFocus()
            scene.render(48_000_000L).close()
            scene.render(64_000_000L).close()
            assertFalse("the tracker should see the field let go", Hotkeys.textInputActive)
            assertTrue(handler(right))
            assertEquals(2, flips)
        } finally {
            scene.close()
            Hotkeys.textInputActive = false
        }
    }
}

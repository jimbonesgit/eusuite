package com.eumeter.desktop

import androidx.compose.foundation.focusable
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
            val handler: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { Hotkeys.onKey(it) || Hotkeys.onKeyAfter(it) }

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

    /**
     * THE QUICK NOTE (Jim, 2026-12-30: "arrow keys swipe pages instead of moving the cursor"): it stands in a popup, a
     * layer of its own with its own text input, which [TextFocusTracker] is never told about. Every key goes the window's
     * way (Main.kt): the shortcuts first, then what has the focus, then what nothing took.
     */
    @Test
    fun `an arrow in a popup's text moves its cursor and flips no page`() {
        val focus = FocusRequester()
        val behind = FocusRequester()
        var flips = 0
        var up by mutableStateOf(true)
        var text by mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("abc", androidx.compose.ui.text.TextRange(3)))
        Hotkeys.textInputActive = false
        val scene = ImageComposeScene(width = 600, height = 300, density = Density(1f)) {
            EumeterTheme {
                TextFocusTracker {
                    PageArrowKeys(enabled = true) { flips += it }
                    androidx.compose.foundation.layout.Box(Modifier.focusRequester(behind).focusable()) { BasicTextField("other", {}) }
                    if (up) androidx.compose.ui.window.Popup(properties = androidx.compose.ui.window.PopupProperties(focusable = true)) {
                        BasicTextField(text, { text = it }, Modifier.focusRequester(focus))
                    }
                }
            }
        }
        try {
            var t = 0L
            fun frames() = repeat(3) { t += 16_000_000L; scene.render(t).close() }
            fun press(code: Int) {
                val e = androidx.compose.ui.input.key.KeyEvent(
                    Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt").getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)
                        .invoke(null, java.awt.event.KeyEvent(java.awt.Container(), java.awt.event.KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, code, java.awt.event.KeyEvent.CHAR_UNDEFINED))!!,
                )
                Hotkeys.onKey(e) || scene.sendKeyEvent(e) || Hotkeys.onKeyAfter(e)
                frames()
            }
            frames()
            focus.requestFocus()
            frames()
            press(java.awt.event.KeyEvent.VK_LEFT)
            assertEquals("no page turned under the note", 0, flips)
            assertEquals("the cursor moved", 2, text.selection.start)
            // at the very end of the text the arrow is still the text's
            press(java.awt.event.KeyEvent.VK_RIGHT); press(java.awt.event.KeyEvent.VK_RIGHT)
            assertEquals(0, flips)

            // the note put away: the page has its arrows back, with the page itself focused
            up = false
            frames()
            behind.requestFocus()
            frames()
            press(java.awt.event.KeyEvent.VK_RIGHT)
            assertEquals(1, flips)
        } finally {
            scene.close()
            Hotkeys.textInputActive = false
        }
    }
}

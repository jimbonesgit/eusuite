package com.eumeter.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.platform.LocalTextInputService
import androidx.compose.ui.text.input.TextInputService

/**
 * Window-level keyboard shortcuts. The Window (Main.kt) forwards every key
 * event here; MainScaffold installs the handler for as long as it is on
 * screen. Global by design — shortcuts must work wherever focus happens to
 * be, which is what makes a desktop app feel like one.
 */
object Hotkeys {
    @Volatile
    var handler: ((KeyEvent) -> Boolean)? = null

    /**
     * A TEXT FIELD HAS THE KEYBOARD (Jim, 2026-11-08: "when text entry is
     * up on desktop, arrow keys should move text not homescreen pages
     * behind it"). The window's shortcuts run BEFORE the focused field sees
     * a key, so an unmodified arrow meant for the caret flipped the page
     * under the entry. Kept by [TextFocusTracker]; a plain-key shortcut
     * (arrows, letters) stands down while this is true, a Ctrl one still works.
     */
    @Volatile
    var textInputActive = false
}

/**
 * Keeps [Hotkeys.textInputActive] honest for every text field under it:
 * Compose's own text-input service is told when a field takes the
 * keyboard (startInput) and when it lets go (stopInput), so the flag
 * follows focus into and out of ANY field — the entry sheet, a search
 * box, the capture strip, a name prompt — with nothing added to the fields.
 */
@Suppress("DEPRECATION")
@Composable
fun TextFocusTracker(content: @Composable () -> Unit) {
    val real = LocalTextInputService.current
    val tracked = remember(real) {
        if (real == null) null else TextInputService(
            object : androidx.compose.ui.text.input.PlatformTextInputService {
                private var session: androidx.compose.ui.text.input.TextInputSession? = null
                override fun startInput(
                    value: androidx.compose.ui.text.input.TextFieldValue,
                    imeOptions: androidx.compose.ui.text.input.ImeOptions,
                    onEditCommand: (List<androidx.compose.ui.text.input.EditCommand>) -> Unit,
                    onImeActionPerformed: (androidx.compose.ui.text.input.ImeAction) -> Unit,
                ) {
                    Hotkeys.textInputActive = true
                    session = real.startInput(value, imeOptions, onEditCommand, onImeActionPerformed)
                }
                override fun stopInput() {
                    Hotkeys.textInputActive = false
                    session?.let { real.stopInput(it) }
                    session = null
                }
                override fun showSoftwareKeyboard() { session?.showSoftwareKeyboard() }
                override fun hideSoftwareKeyboard() { session?.hideSoftwareKeyboard() }
                override fun updateState(
                    oldValue: androidx.compose.ui.text.input.TextFieldValue?,
                    newValue: androidx.compose.ui.text.input.TextFieldValue,
                ) { session?.updateState(oldValue, newValue) }
                override fun notifyFocusedRect(rect: androidx.compose.ui.geometry.Rect) { session?.notifyFocusedRect(rect) }
            },
        )
    }
    if (tracked == null) content()
    else CompositionLocalProvider(LocalTextInputService provides tracked) { content() }
}

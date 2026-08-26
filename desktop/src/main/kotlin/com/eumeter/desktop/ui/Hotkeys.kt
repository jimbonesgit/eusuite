package com.eumeter.desktop.ui

import androidx.compose.ui.input.key.KeyEvent

/**
 * Window-level keyboard shortcuts. The Window (Main.kt) forwards every key
 * event here; MainScaffold installs the handler for as long as it is on
 * screen. Global by design — shortcuts must work wherever focus happens to
 * be, which is what makes a desktop app feel like one.
 */
object Hotkeys {
    @Volatile
    var handler: ((KeyEvent) -> Boolean)? = null
}

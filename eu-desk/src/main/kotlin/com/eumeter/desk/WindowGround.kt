package com.eumeter.desk

import java.awt.Color
import java.awt.Window
import javax.swing.RootPaneContainer

/**
 * A FAMILY WINDOW'S GROUND BEFORE COMPOSE PAINTS. Until its first frame (and
 * for a moment while it grows) a window shows what Swing gives it: a pale
 * grey that flashes on a dark app. The family's dark ground instead
 * (background `#14110E`, docs/FAMILY_UI.md §1), since dark is the default
 * everywhere (§19). [WindowMemory.follow] lays it, so every family window
 * that is remembered gets it without a line of its own.
 */
object WindowGround {
    val DARK = Color(0x14, 0x11, 0x0E)

    fun lay(window: Window, ground: Color = DARK) {
        runCatching {
            window.background = ground
            (window as? RootPaneContainer)?.let { c ->
                c.rootPane?.background = ground
                c.layeredPane?.background = ground
                c.contentPane?.background = ground
            }
        }
    }
}

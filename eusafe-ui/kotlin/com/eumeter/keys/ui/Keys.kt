package com.eumeter.keys.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type

/**
 * What a real keyboard does on the page now on screen (2026-11-22: the
 * desktop had no keys at all). The window hands every key press here first
 * ([handleKey]); a page that wants keys sets its door while it is shown:
 *
 *  - [back]: Esc — the page's own way back ([Page] sets it from its back arrow).
 *  - [page]: anything else the page takes (home: Ctrl+F, the arrows, Enter,
 *    Ctrl+B / Ctrl+C); it answers true when the key was its own.
 *
 * Plain fields, not state: they are read only when a key arrives.
 */
class KeyDoors {
    var back: (() -> Unit)? = null
    var page: ((KeyEvent) -> Boolean)? = null
}

/** A key press, before anything on screen sees it; true when a door took it. */
fun handleKey(keys: KeyDoors, ev: KeyEvent): Boolean {
    if (ev.type != KeyEventType.KeyDown) return false
    keys.page?.let { if (it(ev)) return true }
    if (com.eumeter.look.euIsBackKey(ev)) keys.back?.let { it(); return true }
    return false
}

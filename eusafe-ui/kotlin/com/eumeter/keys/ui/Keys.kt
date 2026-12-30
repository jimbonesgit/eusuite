package com.eumeter.keys.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isShiftPressed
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
 *  - [leaving]: a page that asks before it is left with something half typed: true, it asks now, and goes on with
 *    what it was given (quitting) once the person says so. No page is asked twice, and none refuses.
 *
 * Plain fields, not state: they are read only when a key arrives.
 */
class KeyDoors {
    var leaving: ((go: () -> Unit) -> Boolean)? = null
    var back: (() -> Unit)? = null
    var page: ((KeyEvent) -> Boolean)? = null
    /** A passphrase or words were typed on a locked page since the windows were last let go (the computer's Main.kt lets them go for it). */
    var typed = false
}

/** A key press, before anything on screen sees it; true when a door took it. */
fun handleKey(keys: KeyDoors, ev: KeyEvent): Boolean {
    if (ev.type != KeyEventType.KeyDown) return false
    keys.page?.let { if (it(ev)) return true }
    if (com.eumeter.look.euIsBackKey(ev)) keys.back?.let { it(); return true }
    return false
}

/**
 * QUIT EUSAFE, FROM ANY OF ITS WINDOWS, LOCKED OR NOT (Jim, 2026-12-25: "eusafe cant be properly closed without unlocking
 * currently- should be able to close it without unlocking those arent tied togheter"). The one Quit there is
 * ([LockPlatform.quitWay], the tray's too), and never a question about the vault: ending eusafe locks it. Only a page
 * that already asks before it is left asks here as well ([KeyDoors.leaving]). Nothing where the system ends its apps
 * itself (the phone).
 */
fun quitEusafe(model: LockModel) {
    val go = model.platform.quitWay ?: return
    if (model.keys.leaving?.invoke(go) != true) go()
}

/** Ctrl+Q in every window of eusafe, whatever is on it; true when the key was that. */
fun quitKey(model: LockModel, ev: KeyEvent): Boolean {
    if (model.platform.quitWay == null || ev.key != Key.Q || !ev.isCtrlPressed || ev.isAltPressed || ev.isShiftPressed) return false
    // (while a question stands, Quit waits as its buttons do: the key may be the end of what was being pressed elsewhere)
    if (ev.type == KeyEventType.KeyDown && (!model.asking || model.askArmed())) quitEusafe(model)
    return true
}

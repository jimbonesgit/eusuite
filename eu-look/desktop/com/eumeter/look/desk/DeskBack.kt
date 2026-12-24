package com.eumeter.look.desk

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import com.eumeter.look.euIsBackKey

/**
 * BACK ON THE COMPUTER, one for the family (six apps each had a copy that knew only Escape): given to the
 * newest Back that is enabled, as Android's dispatcher does (the one composed last answers first).
 */
open class DeskBack {
    private class Holder(var enabled: Boolean, var onBack: () -> Unit)
    private val holders = ArrayList<Holder>()

    @Composable
    open fun Register(enabled: Boolean, onBack: () -> Unit) {
        val h = remember { Holder(enabled, onBack) }
        h.enabled = enabled; h.onBack = onBack
        DisposableEffect(h) {
            synchronized(holders) { holders.add(h) }
            onDispose { synchronized(holders) { holders.remove(h) } }
        }
    }

    /** True when something went back. */
    fun back(): Boolean {
        // a menu that is open is what Back means first: it closes, and the page behind it stays (EuMenu)
        if (com.eumeter.look.EuOpenMenus.closeNewest()) return true
        val h = synchronized(holders) { holders.lastOrNull { it.enabled } } ?: return false
        h.onBack(); return true
    }

    /** The window's key door: Escape and Alt+Left. */
    fun key(e: KeyEvent): Boolean = euIsBackKey(e) && back()
}

/** X11's button 8 as AWT counts it (it leaves out the wheel's two). 4 and 5 are NOT it: those are a sideways push. */
const val MOUSE_BACK = 6

/** The mouse's back button, anywhere on what this is put round. */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.euMouseBack(back: () -> Boolean): Modifier = pointerInput(back) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            if (e.type != PointerEventType.Press || (e.nativeEvent as? java.awt.event.MouseEvent)?.button != MOUSE_BACK) continue
            if (back()) e.changes.forEach { it.consume() }
        }
    }
}

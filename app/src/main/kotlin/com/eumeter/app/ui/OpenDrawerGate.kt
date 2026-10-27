package com.eumeter.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue

/**
 * WHILE A DRAWER IS OPEN, A TAP ON THE HOME CORNERS CLOSES IT (Jim,
 * 2026-10-25). The pulse overlay — the hue button and the word button in the
 * permanent bottom corners — is composed ABOVE every screen (MainActivity),
 * so the home screen's own scrim never covers them: with a compound drawer
 * open, a tap on a corner logged a hue or opened the word menu as if nothing
 * stood in the way. A tap outside the open box means "put it away".
 *
 * The home screen registers each open drawer overlay here with the way to
 * close it; the corner buttons ask [closeIfOpen] before acting on a TAP.
 * Drags (the hue arc, the note menu reveal) are left alone — a swipe from a
 * corner may still work while the drawer stands, as asked.
 */
object OpenDrawerGate {
    private val open = linkedMapOf<Any, () -> Unit>()

    /** Close every registered open drawer. True when there was one. */
    fun closeIfOpen(): Boolean {
        if (open.isEmpty()) return false
        open.values.toList().forEach { it() }
        return true
    }

    /** Hold the gate open for as long as [enabled] and this composable are present. */
    @Composable
    fun Register(enabled: Boolean, onClose: () -> Unit) {
        val latest by rememberUpdatedState(onClose)
        val key = androidx.compose.runtime.remember { Any() }
        DisposableEffect(enabled) {
            if (enabled) open[key] = { latest() } else open.remove(key)
            onDispose { open.remove(key) }
        }
    }
}

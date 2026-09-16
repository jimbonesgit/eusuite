package com.eumeter.ui.cabinet

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput

/**
 * "OPEN ASIDE" — what a middle-click on a note or a drawer means.
 *
 * The desktop has workspace tabs and a mouse, so there middle-click opens
 * the thing in a new tab, the way every browser does. The phone has
 * neither. The panels are one set of files compiled twice, so the
 * difference is INJECTED: the desktop provides a handler through this
 * local at the top of its grid, the phone provides nothing, and a panel
 * that sees [com.eumeter.ui.gesture.PanelGestureEvent.AltOpen] calls
 * whatever is there. No parameter threads through PanelCard's variants.
 */
sealed class AltOpenTarget {
    data class Note(val metricId: Long) : AltOpenTarget()
    data class Drawer(val drawerUid: String) : AltOpenTarget()
}

val LocalAltOpen: ProvidableCompositionLocal<((AltOpenTarget) -> Unit)?> = compositionLocalOf { null }

/**
 * Mouse buttons on a plain row (the classic list, search results): the
 * right button asks for the row's menu, the middle button opens aside.
 * Both are taken at the Initial pass so the row's ordinary `clickable`
 * never sees the press — a right-click that also counted as a tap would
 * open the thing whose menu was asked for. Touch has neither button, so
 * this is inert on the phone by construction.
 */
fun Modifier.mouseButtons(
    onSecondary: (() -> Unit)? = null,
    onTertiary: (() -> Unit)? = null,
): Modifier = if (onSecondary == null && onTertiary == null) this else pointerInput(onSecondary, onTertiary) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            if (e.type != PointerEventType.Press) continue
            val handler = when {
                e.buttons.isSecondaryPressed -> onSecondary
                e.buttons.isTertiaryPressed -> onTertiary
                else -> null
            } ?: continue
            e.changes.forEach { it.consume() }
            handler()
        }
    }
}

package com.eumeter.look

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * WHERE THE KEYBOARD IS, SEEN (eureferences' second walk, 2026-12-24: "keyboard only: focus cannot be seen").
 *
 * Material marks the thing that has the keyboard with a tenth of the text's tone over it, which on the family's dark
 * grounds is next to nothing. Under a mouse that is right: a button that was pressed has the keyboard too, and must not
 * stay lit. So the family tells the two apart: once Tab is pressed, the keyboard is what moves through the window
 * ([EuKeysMoving]), and the thing that has it is marked plainly, every button, row and chip alike (they all draw
 * Material's ripple); the next press of the mouse takes the mark away again. On a computer only: [EuDeskProportions]
 * puts this around every family window; a phone has no Tab.
 */
object EuKeysMoving {
    /** True from a press of Tab until the pointer is pressed. */
    var on by mutableStateOf(false)
}

/** [content] with the family's focus mark; used by [EuDeskProportions] alone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EuFocusMark(content: @Composable () -> Unit) {
    val keys = EuKeysMoving.on
    // (Material's own figures, but for the thing that has the keyboard while the keyboard moves)
    val ripple = remember(keys) { RippleConfiguration(rippleAlpha = RippleAlpha(draggedAlpha = 0.16f, focusedAlpha = if (keys) 0.32f else 0.10f, hoveredAlpha = 0.08f, pressedAlpha = 0.10f)) }
    CompositionLocalProvider(LocalRippleConfiguration provides ripple) {
        Box(
            Modifier
                .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Tab) EuKeysMoving.on = true; false }
                .pointerInput(Unit) { awaitPointerEventScope { while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.type == PointerEventType.Press) EuKeysMoving.on = false } } },
            // (the window's own size goes on to the page, as if this were not here)
            propagateMinConstraints = true,
        ) { content() }
    }
}

/**
 * THE FAMILY'S FOCUS RING, for a part that takes the keyboard but is no button and draws no ripple (a table, a list
 * moved through with the arrows): a thin line around it in the text's tone while it has the keyboard and the keyboard
 * is what moves ([EuKeysMoving]). Put it before `focusable()`.
 */
fun Modifier.euFocusRing(): Modifier = composed {
    var has by remember { mutableStateOf(false) }
    val tone = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    this.onFocusChanged { has = it.hasFocus }.then(if (has && EuKeysMoving.on) Modifier.border(1.5.dp, tone, EuShapes.Small) else Modifier)
}

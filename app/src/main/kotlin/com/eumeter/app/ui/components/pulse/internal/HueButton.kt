package com.eumeter.app.ui.components.pulse.internal

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.sqrt

private const val HUE_CANCEL_RADIUS_DP = 40f
private const val HUE_HOLD_MS = 120L

/**
 * Palette button that supports both a tap (open full picker sheet) and a drag
 * gesture that emerges the 2D hue field. Mirrors PulseButton's gesture model.
 *
 * Callbacks:
 *  - [onTap]            : fired when the user lifts before activation (a quick tap).
 *  - [onButtonPositioned]: emits the button centre in root coords.
 *  - [onGestureStart]   : drag activated (hold threshold passed).
 *  - [onDrag]           : drag offset from button centre, while active.
 *  - [onGestureEnd]     : drag released. `committed=true` if outside cancel radius.
 */
@Composable
fun HueButton(
    isActive: Boolean,
    onTap: () -> Unit,
    onButtonPositioned: (Offset) -> Unit,
    onGestureStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onGestureEnd: (committed: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cancelRadiusPx = with(LocalDensity.current) { HUE_CANCEL_RADIUS_DP.dp.toPx() }

    Box(
        modifier = modifier
            .size(48.dp)
            .onGloballyPositioned { coords ->
                val pos  = coords.positionInRoot()
                val size = coords.size
                onButtonPositioned(
                    Offset(pos.x + size.width / 2f, pos.y + size.height / 2f)
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var lastPointerPos = down.position
                    val downTimeMs = System.currentTimeMillis()
                    var activated = false

                    while (true) {
                        val event   = awaitPointerEvent()
                        val change  = event.changes.firstOrNull { it.id == down.id }
                        val elapsed = System.currentTimeMillis() - downTimeMs

                        if (change == null) {
                            if (activated) onGestureEnd(false)
                            break
                        }

                        if (!change.pressed) {
                            if (activated) {
                                val buttonCenter = Offset(size.width / 2f, size.height / 2f)
                                val dx = lastPointerPos.x - buttonCenter.x
                                val dy = lastPointerPos.y - buttonCenter.y
                                val dist = sqrt(dx * dx + dy * dy)
                                onGestureEnd(dist > cancelRadiusPx)
                            } else {
                                onTap()
                            }
                            change.consume()
                            break
                        }

                        if (event.type == PointerEventType.Move) {
                            if (!activated && elapsed >= HUE_HOLD_MS) {
                                activated = true
                                onGestureStart()
                            }
                            if (activated) {
                                lastPointerPos = change.position
                                val buttonCenter = Offset(size.width / 2f, size.height / 2f)
                                onDrag(lastPointerPos - buttonCenter)
                            }
                            change.consume()
                        } else if (!activated && elapsed >= HUE_HOLD_MS) {
                            activated = true
                            onGestureStart()
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector        = Icons.Outlined.Palette,
            contentDescription = "Tag colour",
            tint               = MaterialTheme.colorScheme.onSurfaceVariant
                .copy(alpha = if (isActive) 1f else 0.4f),
        )
    }
}

package com.eumeter.app.ui.components.pulse.internal

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import com.eumeter.app.ui.theme.AmberGlow
import com.eumeter.app.ui.theme.GoldBright

@Composable
fun PulseButton(
    isActive: Boolean,
    onButtonPositioned: (Offset) -> Unit,
    onGestureStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onGestureEnd: (committed: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulse_glow")
    val glowAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue  = 0.65f,
        animationSpec = infiniteRepeatable(
            animation  = tween(1800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "glow_alpha",
    )

    var totalDragOffset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .size(64.dp)
            .onGloballyPositioned { coords ->
                val pos = coords.positionInRoot()
                val size = coords.size
                onButtonPositioned(
                    Offset(pos.x + size.width / 2f, pos.y + size.height / 2f)
                )
            }
            .drawBehind {
                // Ambient bloom glow behind the button
                drawCircle(
                    brush  = Brush.radialGradient(
                        colors = listOf(
                            AmberGlow.copy(alpha = glowAlpha),
                            Color.Transparent,
                        ),
                        radius = size.minDimension * 1.4f,
                    ),
                    radius = size.minDimension * 1.4f,
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    totalDragOffset = Offset.Zero
                    onGestureStart()
                    var cancelled = false
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null) {
                            cancelled = true
                            break
                        }
                        if (event.type == PointerEventType.Move) {
                            totalDragOffset += change.positionChange()
                            onDrag(totalDragOffset)
                            change.consume()
                        }
                    } while (event.changes.any { it.pressed })
                    onGestureEnd(!cancelled)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = if (isActive) GoldBright else AmberGlow,
            modifier = Modifier.size(56.dp),
        ) {}
    }
}

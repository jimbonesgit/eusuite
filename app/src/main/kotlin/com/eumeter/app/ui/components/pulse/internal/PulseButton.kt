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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.eumeter.app.ui.components.EumeterLogo
import com.eumeter.app.ui.theme.AmberGlow
import kotlin.math.sqrt

/** Minimum drag distance from the initial touch point (dp) required to commit a pulse.
 *  If the thumb never travels this far — or returns to within this radius — the gesture is aborted. */
private const val ABORT_RADIUS_DP = 28f

/** How long the user must hold before the arc overlay appears.
 *  Accidental touches that lift before this threshold are silently ignored. */
private const val PULSE_HOLD_MS = 180L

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
        initialValue = 0.25f,
        targetValue  = 0.55f,
        animationSpec = infiniteRepeatable(
            animation  = tween(1800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "glow_alpha",
    )

    val minCommitPx = with(LocalDensity.current) { ABORT_RADIUS_DP.dp.toPx() }

    var totalDragOffset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .size(72.dp)
            .onGloballyPositioned { coords ->
                val pos  = coords.positionInRoot()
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
                            AmberGlow.copy(alpha = if (isActive) glowAlpha + 0.3f else glowAlpha),
                            Color.Transparent,
                        ),
                        radius = size.minDimension * 1.6f,
                    ),
                    radius = size.minDimension * 1.6f,
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    totalDragOffset = Offset.Zero

                    val downTimeMs = System.currentTimeMillis()
                    var activated  = false
                    var committed  = true

                    do {
                        val event   = awaitPointerEvent()
                        val change  = event.changes.firstOrNull { it.id == down.id }
                        val elapsed = System.currentTimeMillis() - downTimeMs

                        if (change == null) {
                            committed = false
                            break
                        }

                        if (event.type == PointerEventType.Move) {
                            totalDragOffset += change.position - change.previousPosition

                            // Activate once hold threshold passed
                            if (!activated && elapsed >= PULSE_HOLD_MS) {
                                totalDragOffset = Offset.Zero  // re-anchor from activation point
                                activated = true
                                onGestureStart()
                            }

                            if (activated) {
                                // Abort if thumb returns to the dead-zone around the button centre
                                val dist = sqrt(
                                    totalDragOffset.x * totalDragOffset.x +
                                    totalDragOffset.y * totalDragOffset.y
                                )
                                if (dist < minCommitPx) {
                                    onGestureEnd(false)
                                    activated = false
                                    committed = false
                                    change.consume()
                                    // Drain remaining events until lift
                                    var tail = awaitPointerEvent()
                                    while (tail.changes.any { it.pressed }) {
                                        tail.changes.forEach { it.consume() }
                                        tail = awaitPointerEvent()
                                    }
                                    break
                                }
                                onDrag(totalDragOffset)
                            }
                            change.consume()
                        }
                    } while (event.changes.any { it.pressed })

                    if (activated && committed) {
                        val dist = sqrt(
                            totalDragOffset.x * totalDragOffset.x +
                            totalDragOffset.y * totalDragOffset.y
                        )
                        onGestureEnd(dist >= minCommitPx)
                    }
                    // Quick tap (never activated) → silently discard.
                    // Centre-return abort already fired onGestureEnd(false) above.
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // Logo-as-button: animate alpha between idle-dim and active-bright
        EumeterLogo(
            size  = 60.dp,
            alpha = if (isActive) 1f else 0.55f + glowAlpha * 0.8f,
        )
    }
}

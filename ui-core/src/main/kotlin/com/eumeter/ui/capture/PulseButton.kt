package com.eumeter.ui.capture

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
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import com.eumeter.ui.theme.AmberGlow
import kotlin.math.sqrt

/** Radius of the cancel zone around the button centre (dp).
 *  If the thumb is within this circle at release, the gesture is cancelled regardless of path. */
private const val CANCEL_RADIUS_DP = 52f

/** How long the user must hold before the arc overlay appears.
 *  Accidental quick taps that lift before this threshold are silently ignored. */
private const val PULSE_HOLD_MS = 120L

@Composable
fun PulseButton(
    isActive: Boolean,
    onButtonPositioned: (Offset) -> Unit,
    onGestureStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onGestureEnd: (committed: Boolean) -> Unit,
    onDoubleTap: () -> Unit = {},
    onSingleTap: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulse_glow")
    val glowAlpha by infiniteTransition.animateFloat(
        initialValue = 0.15f,
        targetValue  = 0.35f,
        animationSpec = infiniteRepeatable(
            animation  = tween(1800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "glow_alpha",
    )

    val cancelRadiusPx = with(LocalDensity.current) { CANCEL_RADIUS_DP.dp.toPx() }
    var lastQuickTapMs by remember { mutableStateOf(0L) }
    val currentOnSingleTap by rememberUpdatedState(onSingleTap)
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)

    val scope = rememberCoroutineScope()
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
                            AmberGlow.copy(alpha = if (isActive) glowAlpha + 0.2f else glowAlpha),
                            Color.Transparent,
                        ),
                        radius = size.minDimension * 1.0f,
                    ),
                    radius = size.minDimension * 1.0f,
                )
            }
            .pointerInput(Unit) {
                // A coroutine job, not an Android Handler: the job is only
                // delaying a single tap while a possible double tap arrives,
                // and pointerInput already gives us a scope that is cancelled
                // with the composable.
                var pendingSingleTap: kotlinx.coroutines.Job? = null
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    // Track last known pointer position in local composable coords.
                    var lastPointerPos = down.position

                    val downTimeMs   = System.currentTimeMillis()
                    var activated    = false
                    var activationLogged = false

                    while (true) {
                        val event   = awaitPointerEvent()
                        val change  = event.changes.firstOrNull { it.id == down.id }
                        val elapsed = System.currentTimeMillis() - downTimeMs

                        // Pointer cancelled / lost
                        if (change == null) {
                            if (activated) onGestureEnd(false)
                            break
                        }

                        // Lifted — decide commit vs cancel.
                        // Cancel if thumb is within the cancel-zone circle centred on the button.
                        if (!change.pressed) {
                            if (activated) {
                                val buttonCenter = Offset(size.width / 2f, size.height / 2f)
                                val dx = lastPointerPos.x - buttonCenter.x
                                val dy = lastPointerPos.y - buttonCenter.y
                                val dist = sqrt(dx * dx + dy * dy)
                                onGestureEnd(dist > cancelRadiusPx)
                            } else {
                                // Quick tap — detect double-tap, else single-tap.
                                val now = System.currentTimeMillis()
                                if (now - lastQuickTapMs < 180L) {
                                    pendingSingleTap?.cancel()
                                    pendingSingleTap = null
                                    currentOnDoubleTap()
                                    lastQuickTapMs = 0L
                                } else {
                                    pendingSingleTap?.cancel()
                                    lastQuickTapMs = now
                                    pendingSingleTap = scope.launch {
                                        kotlinx.coroutines.delay(180L)
                                        currentOnSingleTap()
                                    }
                                }
                            }
                            change.consume()
                            break
                        }

                        if (event.type == PointerEventType.Move) {
                            // Activate once hold threshold passed.
                            if (!activated && elapsed >= PULSE_HOLD_MS) {
                                activated = true
                                activationLogged = true
                                onGestureStart()
                            }

                            if (activated) {
                                lastPointerPos = change.position
                                val buttonCenter = Offset(size.width / 2f, size.height / 2f)
                                onDrag(lastPointerPos - buttonCenter)
                            }
                            change.consume()
                        } else if (!activated && elapsed >= PULSE_HOLD_MS && !activationLogged) {
                            // Static hold (no Move yet) — still activate.
                            activated = true
                            activationLogged = true
                            onGestureStart()
                        }
                    }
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

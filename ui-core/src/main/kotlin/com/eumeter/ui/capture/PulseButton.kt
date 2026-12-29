package com.eumeter.ui.capture

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.eumeter.ui.theme.AmberGlow
import kotlin.math.sqrt

/** Radius of the cancel zone around the button centre (dp).
 *  If the thumb is within this circle at release, the gesture is cancelled regardless of path. */
private const val CANCEL_RADIUS_DP = 52f

/** How long the user must hold before the arc overlay appears.
 *  Accidental quick taps that lift before this threshold are silently ignored. */
private const val PULSE_HOLD_MS = 120L

private const val GLOW_LOW = 0.15f
private const val GLOW_HIGH = 0.35f
private const val GLOW_WAY_MS = 1_800L
private const val GLOW_STEP_MS = 50L

/** How strong the glow is [ms] into it: up and down again, evenly. */
internal fun glowAlphaAt(ms: Long): Float {
    val t = ms % (2 * GLOW_WAY_MS)
    val up = (if (t <= GLOW_WAY_MS) t else 2 * GLOW_WAY_MS - t).toFloat() / GLOW_WAY_MS
    return GLOW_LOW + (GLOW_HIGH - GLOW_LOW) * up
}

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
    // THE GLOW, 0.15 to 0.35 and back, 1.8 s each way. Every change of it has the computer draw the whole window again, and at
    // the screen's own rate that was sixty times a second for as long as the button was shown (2026-12-29,
    // docs/DESKTOP_START.md). So it moves twenty times a second, each step at most two of a colour's 256 shades, rests
    // where it is while the window is not the one in front, and is read only where it is drawn, never laid out again.
    val glow = remember { mutableFloatStateOf(GLOW_LOW) }
    val inFront = LocalWindowInfo.current.isWindowFocused
    val glowAt = remember { longArrayOf(0L) }
    LaunchedEffect(inFront) {
        val from = System.nanoTime() - glowAt[0]
        while (inFront) {
            glowAt[0] = System.nanoTime() - from
            glow.floatValue = glowAlphaAt(glowAt[0] / 1_000_000)
            delay(GLOW_STEP_MS)
        }
    }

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
                            AmberGlow.copy(alpha = if (isActive) glow.floatValue + 0.2f else glow.floatValue),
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
            modifier = Modifier.graphicsLayer { alpha = if (isActive) 1f else 0.55f + glow.floatValue * 0.8f; clip = true },
        )
    }
}

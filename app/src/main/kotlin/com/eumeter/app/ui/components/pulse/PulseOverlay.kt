package com.eumeter.app.ui.components.pulse

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.ui.components.pulse.internal.PulseArcCanvas
import com.eumeter.app.ui.components.pulse.internal.PulseButton
import com.eumeter.app.ui.components.pulse.internal.PostPulseChip
import com.eumeter.app.ui.screens.pulse.PulseViewModel
import kotlin.math.PI
import kotlin.math.atan2

// Grace window shown on chip — configurable in Settings; hardcoded default for Phase 1
private const val DEFAULT_GRACE_WINDOW_MS = 5 * 60 * 1000L

@Composable
fun PulseOverlay(
    modifier: Modifier = Modifier,
    viewModel: PulseViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var isGestureActive by remember { mutableStateOf(false) }
    var dragValue by remember { mutableIntStateOf(50) }
    var buttonCenterScreen by remember { mutableStateOf(Offset.Zero) }

    Box(modifier = Modifier.fillMaxSize()) {
        // Full-screen arc canvas — only drawn while gesture is active
        AnimatedVisibility(
            visible = isGestureActive,
            enter = fadeIn(tween(120)),
            exit  = fadeOut(tween(200)),
            modifier = Modifier.fillMaxSize(),
        ) {
            PulseArcCanvas(
                value = dragValue,
                buttonCenter = buttonCenterScreen,
            )
        }

        // Pulse button — always at bottom centre; handles the gesture
        Box(
            modifier = modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
        ) {
            PulseButton(
                isActive = isGestureActive,
                onButtonPositioned = { offset -> buttonCenterScreen = offset },
                onGestureStart = {
                    isGestureActive = true
                    dragValue = 50
                },
                onDrag = { offset ->
                    dragValue = angleToValue(
                        origin = buttonCenterScreen,
                        touch  = buttonCenterScreen + offset,
                    )
                },
                onGestureEnd = { committed ->
                    isGestureActive = false
                    if (committed) viewModel.logPulse(dragValue)
                },
            )
        }

        // Post-pulse chip — visible after a successful log
        val loggedId    = uiState.lastLoggedId
        val loggedScore = uiState.lastLoggedScore
        AnimatedVisibility(
            visible = loggedId != null,
            enter   = fadeIn(tween(300)),
            exit    = fadeOut(tween(500)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 96.dp),
        ) {
            if (loggedId != null && loggedScore != null) {
                PostPulseChip(
                    score = loggedScore,
                    graceWindowMs = DEFAULT_GRACE_WINDOW_MS,
                    onNoteSubmit = { note ->
                        viewModel.updateNote(loggedId, note)
                        viewModel.dismissPostPulseChip()
                    },
                    onExpire = { viewModel.dismissPostPulseChip() },
                )
            }
        }
    }
}

/**
 * Maps touch position relative to the arc origin to a 1–100 value.
 *
 * The arc spans roughly 270° from the bottom-left to bottom-right of the screen
 * (origin at the Pulse button, top = 100, bottom edges = 1/100 wrap).
 * We map the full 270° sweep to 1–100.
 */
private fun angleToValue(origin: Offset, touch: Offset): Int {
    val dx = touch.x - origin.x
    val dy = origin.y - touch.y   // invert Y so up = positive
    val angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
    // atan2 returns -180..180. We rotate so 90° (straight up) = value 50.
    // Map -135° (bottom-left) → 1,  90° (up) → 50,  315° (bottom-right) → 100
    val rotated = ((angleDeg - (-135f) + 360f) % 360f)
    val clamped = rotated.coerceIn(0f, 270f)
    return ((clamped / 270f) * 99f + 1f).toInt().coerceIn(1, 100)
}

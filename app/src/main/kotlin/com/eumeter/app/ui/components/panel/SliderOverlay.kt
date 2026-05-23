package com.eumeter.app.ui.components.panel

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.eumeter.app.ui.screens.home.HomeViewModel
import kotlin.math.roundToInt

/**
 * Full-screen overlay shown while a numeric/integer panel slider is active.
 * Tapping outside the card commits the current value.
 */
@Composable
fun SliderOverlay(
    state    : HomeViewModel.SliderState,
    onCommit : () -> Unit,
    onCancel : () -> Unit,
    onChange : (Float) -> Unit,
    modifier : Modifier = Modifier,
) {
    val unit = state.unit
    // Back press cancels the slider without logging.
    BackHandler { onCancel() }

    // Tap-outside scrim
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f))
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    // Only commit when the pointer is released outside the card
                    // (the card's pointerInput consumes UP events inside it)
                    val up = waitForUpOrCancellation()
                    if (up != null && !up.isConsumed) onCommit()
                }
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            shape          = MaterialTheme.shapes.large,
            color          = MaterialTheme.colorScheme.surfaceVariant,
            tonalElevation = 8.dp,
            modifier       = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp)
                .pointerInput(Unit) {
                    // Consume all pointer events inside the card so the scrim UP check
                    // never sees events that originated and ended within the card.
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        var anyPressed = true
                        while (anyPressed) {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                            anyPressed = event.changes.any { it.pressed }
                        }
                    }
                },
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                val display = if (state.isInteger)
                    "${state.value.roundToInt()}$unit"
                else
                    "${formatOverlayNumeric(state.value)}$unit"

                Text(
                    text     = display,
                    style    = MaterialTheme.typography.displaySmall,
                    color    = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
                Slider(
                    value         = state.value,
                    onValueChange = onChange,
                    valueRange    = state.min..state.max,
                    steps         = if (state.isInteger) (state.max - state.min).toInt().coerceIn(0, 499) else 0,
                    modifier      = Modifier.fillMaxWidth(),
                )
                val minLabel = if (state.isInteger) "${state.min.toInt()}" else formatOverlayNumeric(state.min)
                val maxLabel = if (state.isInteger) "${state.max.toInt()}" else formatOverlayNumeric(state.max)
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                ) {
                    Text(minLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
                    Text(maxLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
                }
            }
        }
    }
}

private fun formatOverlayNumeric(v: Float): String =
    if (v == v.toLong().toFloat()) v.toLong().toString() else "%.1f".format(v)

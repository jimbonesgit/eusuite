package com.eumeter.ui.panel

import com.eumeter.ui.OnDismissRequest
import androidx.compose.foundation.background
import com.eumeter.ui.model.SliderState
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
import kotlin.math.roundToInt

/**
 * Full-screen overlay shown while a numeric/integer panel slider is active.
 * Tapping outside the card commits the current value.
 */
@Composable
fun SliderOverlay(
    state    : SliderState,
    onCommit : () -> Unit,
    onCancel : () -> Unit,
    onChange : (Float) -> Unit,
    modifier : Modifier = Modifier,
) {
    val unit = state.unit
    // Back press (phone) / Escape (desktop) cancels without logging.
    OnDismissRequest { onCancel() }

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
                .padding(horizontal = 8.dp, vertical = 24.dp)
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

/**
 * What the overlay logs is what it showed (2026-12-08, second pass): it printed one decimal and the hosts stored
 * the pointer's exact Float widened (3.4568… under "3.5"), and for a whole number printed the nearest and stored
 * the one below (3.6 read "4", logged 3; a range over 500 wide does not snap).
 */
fun sliderOverlayNumeric(value: Float): Double = sliderStored(value)
fun sliderOverlayWhole(value: Float): Long = value.roundToInt().toLong()

// One decimal while dragging, as it is logged (NumericPanelContent.sliderShown); a nought only for nought.
private fun formatOverlayNumeric(v: Float): String =
    com.eumeter.ui.data.shownNumber(Math.round(v * 10.0) / 10.0, 1)

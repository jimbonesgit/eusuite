package com.eumeter.app.ui.components.panel

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.ui.theme.AmberGlow
import com.eumeter.app.ui.theme.GoalProgress

@Composable
fun NumericPanelContent(
    metric: Metric,
    latestEntry: MetricEntry?,
    onTap: () -> Unit,
    onSliderRelease: (Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showSlider by remember { mutableStateOf(false) }
    var sliderValue by remember { mutableFloatStateOf(latestEntry?.valueNumeric?.toFloat() ?: 0f) }
    val displayValue = latestEntry?.valueNumeric

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    // Brief hold threshold: wait ~300ms then switch to slider mode
                    var held = false
                    val downTime = System.currentTimeMillis()
                    do {
                        val event = awaitPointerEvent()
                        if (System.currentTimeMillis() - downTime > 300L && !held) {
                            held = true
                            showSlider = true
                            sliderValue = displayValue?.toFloat() ?: 0f
                        }
                        if (event.type == PointerEventType.Release ||
                            !event.changes.any { it.pressed }
                        ) {
                            if (!held) onTap()
                            break
                        }
                    } while (true)
                }
            },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier         = Modifier.fillMaxSize().padding(12.dp),
                contentAlignment = Alignment.BottomStart,
            ) {
                Column {
                    Text(
                        text  = metric.name,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (displayValue != null) {
                        Text(
                            text  = "${formatNumeric(displayValue)}${metric.unit?.let { " $it" } ?: ""}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            if (showSlider) {
                // Slider overlay — expands above grid without reflow
                Surface(
                    shape         = MaterialTheme.shapes.large,
                    color         = MaterialTheme.colorScheme.surface,
                    tonalElevation = 8.dp,
                    modifier      = Modifier.fillMaxWidth().padding(8.dp),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text  = formatNumeric(sliderValue.toDouble()) + (metric.unit?.let { " $it" } ?: ""),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Slider(
                            value         = sliderValue,
                            onValueChange = { sliderValue = it },
                            valueRange    = 0f..100f,
                            onValueChangeFinished = {
                                onSliderRelease(sliderValue.toDouble())
                                showSlider = false
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun IntegerPanelContent(
    metric: Metric,
    latestEntry: MetricEntry?,
    onTap: () -> Unit,
    onSliderReleaseInt: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showSlider by remember { mutableStateOf(false) }
    var sliderValue by remember { mutableFloatStateOf(latestEntry?.valueInt?.toFloat() ?: 0f) }
    val displayValue = latestEntry?.valueInt

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var held = false
                    val downTime = System.currentTimeMillis()
                    do {
                        val event = awaitPointerEvent()
                        if (System.currentTimeMillis() - downTime > 300L && !held) {
                            held = true
                            showSlider = true
                            sliderValue = displayValue?.toFloat() ?: 0f
                        }
                        if (event.type == PointerEventType.Release ||
                            !event.changes.any { it.pressed }
                        ) {
                            if (!held) onTap()
                            break
                        }
                    } while (true)
                }
            },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier         = Modifier.fillMaxSize().padding(12.dp),
                contentAlignment = Alignment.BottomStart,
            ) {
                Column {
                    Text(
                        text  = metric.name,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (displayValue != null) {
                        Text(
                            text  = "$displayValue${metric.unit?.let { " $it" } ?: ""}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            if (showSlider) {
                Surface(
                    shape          = MaterialTheme.shapes.large,
                    color          = MaterialTheme.colorScheme.surface,
                    tonalElevation = 8.dp,
                    modifier       = Modifier.fillMaxWidth().padding(8.dp),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text  = "${sliderValue.toLong()}${metric.unit?.let { " $it" } ?: ""}",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Slider(
                            value         = sliderValue,
                            onValueChange = { sliderValue = it },
                            valueRange    = 0f..100f,
                            onValueChangeFinished = {
                                onSliderReleaseInt(sliderValue.toLong())
                                showSlider = false
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun formatNumeric(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString()
    else "%.1f".format(value)

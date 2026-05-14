package com.eumeter.app.ui.components.panel

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun MultipleChoicePanelContent(
    metric: Metric,
    latestEntry: MetricEntry?,
    onLogChoice: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = remember(metric.config) { parseOptions(metric.config) }
    var hoveredIndex by remember { mutableIntStateOf(-1) }
    var showOverlay by remember { mutableStateOf(false) }

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .fillMaxSize()
            .pointerInput(options) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var held = false
                    val downTime = System.currentTimeMillis()
                    var lastDrag = down.position

                    do {
                        val event = awaitPointerEvent()
                        if (System.currentTimeMillis() - downTime > 300L && !held) {
                            held = true
                            showOverlay = true
                        }
                        if (held && event.type == PointerEventType.Move) {
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change != null) {
                                lastDrag = change.position
                                // Map vertical drag position to option index
                                // Options rise from panel; higher drag = earlier option
                                val optionHeight = 48.dp.toPx()
                                val idx = ((size.height - lastDrag.y) / optionHeight).toInt()
                                    .coerceIn(0, options.size - 1)
                                hoveredIndex = idx
                                change.consume()
                            }
                        }
                        if (event.type == PointerEventType.Release ||
                            !event.changes.any { it.pressed }
                        ) {
                            if (held && hoveredIndex >= 0 && hoveredIndex < options.size) {
                                onLogChoice(options[hoveredIndex])
                            }
                            showOverlay  = false
                            hoveredIndex = -1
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
                    val display = latestEntry?.valueText
                    if (display != null) {
                        Text(
                            text  = display,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            // Options overlay — rises from the panel on hold
            if (showOverlay) {
                Surface(
                    shape          = MaterialTheme.shapes.medium,
                    color          = MaterialTheme.colorScheme.surface,
                    tonalElevation = 8.dp,
                    modifier       = Modifier
                        .fillMaxWidth()
                        .wrapContentHeight()
                        .align(Alignment.BottomCenter),
                ) {
                    Column {
                    options.forEachIndexed { index, option ->
                        val isHovered = index == hoveredIndex
                        Surface(
                            color    = if (isHovered)
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                            else
                                MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text     = option,
                                style    = MaterialTheme.typography.bodyLarge,
                                color    = if (isHovered)
                                    MaterialTheme.colorScheme.primary
                                else
                                    MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            )
                        }
                    }
                    }
                }
            }
        }
    }
}

private fun parseOptions(config: String?): List<String> {
    if (config == null) return emptyList()
    return try {
        val obj = JSONObject(config)
        val arr = obj.optJSONArray("options") ?: return emptyList()
        (0 until arr.length()).map { arr.getString(it) }
    } catch (_: Exception) {
        emptyList()
    }
}

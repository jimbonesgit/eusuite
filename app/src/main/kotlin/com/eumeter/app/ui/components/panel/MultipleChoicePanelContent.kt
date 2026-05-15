package com.eumeter.app.ui.components.panel

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.sqrt

private const val MC_HOLD_OVERLAY_MS  = 350L   // hold this long → options overlay
private const val MC_HOLD_EDIT_MS     = 600L   // hold this long without drift → enter edit mode
private const val MC_COMMIT_MIN_DP    = 20f    // must drift at least this far to commit
private const val MC_STILL_DP         = 8f     // max drift to be "holding still"

@Composable
fun MultipleChoicePanelContent(
    metric: Metric,
    latestEntry: MetricEntry?,
    displayConfig: String = "{}",
    recentlyLogged: Boolean = false,
    periodCount: Int = 0,
    onLogChoice: (String) -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = remember(metric.config) { parseOptions(metric.config) }
    var hoveredIndex by remember { mutableIntStateOf(-1) }
    var showOverlay  by remember { mutableStateOf(false) }

    val satisfactionCount = remember(metric.config) {
        try { JSONObject(metric.config ?: "{}").optInt("satisfactionCount", 0) }
        catch (_: Exception) { 0 }
    }

    val showValue = remember(displayConfig) {
        try { JSONObject(displayConfig).optBoolean("showValue", true) }
        catch (_: Exception) { true }
    }
    val valueAlpha by animateFloatAsState(
        targetValue   = when {
            showValue      -> 1f
            recentlyLogged -> 1f
            else           -> 0f
        },
        animationSpec = tween(if (!showValue && !recentlyLogged) 800 else 0),
        label         = "mc_value_alpha",
    )

    val density       = LocalDensity.current.density
    val commitMinPx   = MC_COMMIT_MIN_DP * density
    val stillThreshPx = MC_STILL_DP      * density

    val surfaceColor by animateColorAsState(
        targetValue   = if (recentlyLogged) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                        else MaterialTheme.colorScheme.surfaceVariant,
        animationSpec = tween(if (recentlyLogged) 0 else 1200),
        label         = "log_flash",
    )

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = surfaceColor,
        modifier = modifier
            .fillMaxSize()
            .pointerInput(options) {
                awaitEachGesture {
                    val down      = awaitFirstDown()
                    val startPos  = down.position
                    val startTime = System.currentTimeMillis()
                    var held      = false
                    var editOn    = false
                    var lastDrag  = startPos

                    try {
                        do {
                            val event   = awaitPointerEvent()
                            val change  = event.changes.firstOrNull { it.id == down.id }
                            val elapsed = System.currentTimeMillis() - startTime

                            if (change == null || !change.pressed) {
                                // Finger lifted
                                if (held && !editOn && hoveredIndex >= 0 && hoveredIndex < options.size) {
                                    val dx   = lastDrag.x - startPos.x
                                    val dy   = lastDrag.y - startPos.y
                                    val dist = sqrt(dx * dx + dy * dy)
                                    if (dist >= commitMinPx) {
                                        onLogChoice(options[hoveredIndex])
                                    }
                                    // else: aborted (returned to start zone)
                                }
                                // No-hold tap: do nothing (avoid accidental logging)
                                break
                            }

                            lastDrag = change.position
                            val driftX = lastDrag.x - startPos.x
                            val driftY = lastDrag.y - startPos.y
                            val drift  = sqrt(driftX * driftX + driftY * driftY)

                            when {
                                editOn -> change.consume()

                                // Very long still hold → edit sheet
                                elapsed >= MC_HOLD_EDIT_MS && drift < stillThreshPx -> {
                                    editOn = true
                                    showOverlay  = false
                                    hoveredIndex = -1
                                    onLongPress()
                                    change.consume()
                                }

                                // Standard hold → show options overlay (only if there are options)
                                !held && elapsed >= MC_HOLD_OVERLAY_MS && options.isNotEmpty() -> {
                                    held = true
                                    showOverlay = true
                                }

                                held && options.isNotEmpty() -> {
                                    // The options overlay is pinned to the bottom of the panel.
                                    // Option[0] is at the top of the overlay, option[N-1] at the bottom.
                                    // Map drag Y into that overlay region.
                                    val optionHeight = 48.dp.toPx()
                                    val overlayTop = (size.height - options.size * optionHeight)
                                        .coerceAtLeast(0f)
                                    val relY = (lastDrag.y - overlayTop).coerceAtLeast(0f)
                                    val idx = (relY / optionHeight).toInt()
                                        .coerceIn(0, options.size - 1)
                                    hoveredIndex = idx
                                    change.consume()
                                }
                            }
                        } while (true)
                    } finally {
                        showOverlay  = false
                        hoveredIndex = -1
                    }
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
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = valueAlpha),
                        )
                    }
                }
            }
            // Goal progress bar
            if (satisfactionCount > 0) {
                val goalColor  = MaterialTheme.colorScheme.primary
                val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                val progress   = (periodCount.toFloat() / satisfactionCount).coerceIn(0f, 1f)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .align(Alignment.BottomStart),
                ) {
                    drawRect(color = trackColor, size = size)
                    drawRect(color = goalColor, size = size.copy(width = size.width * progress))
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

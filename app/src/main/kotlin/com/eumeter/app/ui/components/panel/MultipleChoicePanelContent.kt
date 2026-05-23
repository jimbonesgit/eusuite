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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import kotlin.math.abs
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.layout.widthIn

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
    val allowFreeEntry = remember(metric.config) {
        try { JSONObject(metric.config ?: "{}").optBoolean("allowFreeEntry", false) }
        catch (_: Exception) { false }
    }
    var hoveredIndex by remember { mutableIntStateOf(-1) }
    var showOverlay  by remember { mutableStateOf(false) }
    var showFreeTextDialog by remember { mutableStateOf(false) }
    var freeTextInput by remember { mutableStateOf("") }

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

    val density            = LocalDensity.current.density
    val commitMinPx        = MC_COMMIT_MIN_DP * density
    val stillThreshPx      = MC_STILL_DP      * density
    val optionItemHeightPx = 48f * density
    var showTapMenu by remember { mutableStateOf(false) }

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
                    down.consume()
                    val startPos  = down.position
                    val startTime = System.currentTimeMillis()
                    var held               = false
                    var editOn             = false
                    var lastDrag           = startPos
                    var holdAnchorY        = 0f
                    var hasDraggedSinceHold = false

                    try {
                        do {
                            val event   = awaitPointerEvent()
                            val change  = event.changes.firstOrNull { it.id == down.id }
                            val elapsed = System.currentTimeMillis() - startTime

                            if (change == null || !change.pressed) {
                                // Finger lifted
                                if (held && !editOn && hasDraggedSinceHold && hoveredIndex >= 0) {
                                    if (allowFreeEntry && hoveredIndex == options.size) {
                                        showFreeTextDialog = true
                                    } else if (hoveredIndex < options.size) {
                                        onLogChoice(options[hoveredIndex])
                                    }
                                } else if (!held && !editOn && options.isNotEmpty()) {
                                    // Quick tap -> show options popup
                                    val dx = lastDrag.x - startPos.x
                                    val dy = lastDrag.y - startPos.y
                                    if (kotlin.math.sqrt(dx * dx + dy * dy) < commitMinPx) {
                                        showTapMenu = true
                                    }
                                }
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

                                // Standard hold → show options popup (only if there are options)
                                !held && elapsed >= MC_HOLD_OVERLAY_MS && options.isNotEmpty() -> {
                                    held               = true
                                    showOverlay        = true
                                    holdAnchorY        = lastDrag.y
                                    hoveredIndex       = 0
                                    hasDraggedSinceHold = false
                                }

                                held && options.isNotEmpty() -> {
                                    val optionCount = options.size + if (allowFreeEntry) 1 else 0
                                    val deltaY      = lastDrag.y - holdAnchorY
                                    hoveredIndex    = (deltaY / optionItemHeightPx).toInt()
                                        .coerceIn(0, optionCount - 1).coerceAtLeast(0)
                                    if (kotlin.math.abs(lastDrag.y - holdAnchorY) > stillThreshPx) {
                                        hasDraggedSinceHold = true
                                    }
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

            // Options popup -- floats outside panel bounds
            if (showOverlay || showTapMenu) {
                Popup(
                    alignment        = Alignment.BottomCenter,
                    onDismissRequest = { showOverlay = false; showTapMenu = false; hoveredIndex = -1 },
                    // focusable=true when opened by a completed tap so the dismiss-tap is
                    // consumed by the popup and does NOT pass through to the home gesture
                    // surface (which would trigger panel actions or open new-metric).
                    // Keep focusable=false during a hold-and-drag (showOverlay) so the
                    // ongoing pointer stream in the parent Surface isn't cancelled.
                    properties       = PopupProperties(focusable = showTapMenu),
                ) {
                    Surface(
                        shape           = MaterialTheme.shapes.medium,
                        color           = MaterialTheme.colorScheme.surface,
                        tonalElevation  = 8.dp,
                        shadowElevation = 8.dp,
                        modifier        = Modifier.widthIn(min = 160.dp),
                    ) {
                        Column {
                            options.forEachIndexed { index, option ->
                                val isHovered = index == hoveredIndex
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (isHovered) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                            else Color.Transparent
                                        )
                                        .clickable(enabled = showTapMenu) {
                                            onLogChoice(option)
                                            showTapMenu  = false
                                            hoveredIndex = -1
                                        }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                ) {
                                    Text(
                                        text  = option,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (isHovered) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                            if (allowFreeEntry) {
                                val isHovered = hoveredIndex == options.size
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (isHovered) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                            else Color.Transparent
                                        )
                                        .clickable(enabled = showTapMenu) {
                                            showFreeTextDialog = true
                                            showTapMenu  = false
                                            hoveredIndex = -1
                                        }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                ) {
                                    Text(
                                        text  = "Other…",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (isHovered) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFreeTextDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showFreeTextDialog = false },
            title            = { Text("Enter value") },
            text             = {
                val focusRequester = remember { FocusRequester() }
                LaunchedEffect(Unit) { focusRequester.requestFocus() }
                androidx.compose.material3.OutlinedTextField(
                    value         = freeTextInput,
                    onValueChange = { freeTextInput = it },
                    singleLine    = true,
                    label         = { Text("Value") },
                    modifier      = Modifier.focusRequester(focusRequester),
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    if (freeTextInput.isNotBlank()) {
                        onLogChoice(freeTextInput.trim())
                        showFreeTextDialog = false
                        freeTextInput = ""
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showFreeTextDialog = false }) {
                    Text("Cancel")
                }
            },
        )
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

package com.eumeter.app.ui.components.panel

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp as colorLerp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.ui.gesture.PanelGestureEvent
import com.eumeter.app.ui.gesture.panelGestures
import com.eumeter.app.ui.util.activeColor
import com.eumeter.app.ui.util.completeColor
import com.eumeter.app.ui.util.contrastingContentColor
import com.eumeter.app.ui.util.incompleteColor
import com.eumeter.app.ui.util.label
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.layout.widthIn

private const val MC_OPTION_ITEM_HEIGHT_DP = 48f

@Composable
fun MultipleChoicePanelContent(
    metric: Metric,
    latestEntry: MetricEntry?,
    displayConfig: String = "{}",
    recentlyLogged: Boolean = false,
    periodCount: Int = 0,
    /** Rendered goal saturation [0,1] with DIM_FACTOR already applied. Non-null iff a goal is
     *  configured. When present, drives a continuous colour lerp instead of the log-flash-only logic. */
    goalSaturation: Float? = null,
    activeThisPeriod: Boolean = true,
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

    val showValue = remember(metric.config) {
        try { JSONObject(metric.config ?: "{}").optBoolean("showValue", true) }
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
    val optionItemHeightPx = MC_OPTION_ITEM_HEIGHT_DP * density
    var showTapMenu by remember { mutableStateOf(false) }
    // Panel height in pixels — captured by the Surface onSizeChanged so we can
    // translate finger-in-panel coordinates into option-index under the popup
    // (popup is anchored BottomCenter and grows upward from the panel bottom).
    var panelHeightPx by remember { mutableStateOf(0f) }

    fun indexUnderFinger(fingerY: Float): Int {
        val optionCount = options.size + if (allowFreeEntry) 1 else 0
        if (optionCount <= 0) return -1
        val popupHeightPx = optionCount * optionItemHeightPx
        val popupTopY     = panelHeightPx - popupHeightPx
        val rawIdx        = ((fingerY - popupTopY) / optionItemHeightPx).toInt()
        return rawIdx.coerceIn(0, optionCount - 1)
    }

    // Per docs/design-system/COLOUR.md: every panel uses the metric's
    // incomplete colour at rest and complete colour as the just-logged flash.
    // When goalSaturation is available, the panel uses a continuous lerp
    // (incompleteColor → completeColor) so goal progress is visible.
    val surfaceColor by animateColorAsState(
        targetValue   = when {
            recentlyLogged         -> metric.completeColor()
            // goalSaturation is the pre-baked render value: lerp it directly.
            // DIM_FACTOR (0.85) for "met but not fresh" is already applied by the use case.
            goalSaturation != null -> colorLerp(metric.incompleteColor(), metric.completeColor(), goalSaturation)
            activeThisPeriod       -> metric.completeColor()
            else                   -> metric.incompleteColor()
        },
        // Snap to peak on entry, then fade back over the full window so the
        // panel never "sits" at the complete colour — it begins decaying
        // immediately, leaving a rapid follow-up tap still visible.
        animationSpec = tween(if (recentlyLogged) 0 else 2500),
        label         = "log_flash",
    )
    val contentColor = contrastingContentColor(surfaceColor)

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = surfaceColor,
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { panelHeightPx = it.height.toFloat() }
            .panelGestures(key = metric.id) { event ->
                when (event) {
                    is PanelGestureEvent.Tap -> {
                        if (options.isNotEmpty()) showTapMenu = true
                    }
                    is PanelGestureEvent.OverlayOpen -> {
                        // Per GESTURE_SPEC §2.3 the still-hold window between
                        // HOLD_OVERLAY_MS and HOLD_EDIT_MS may still resolve to
                        // EDIT_MODE. Showing the option popup here would mean a
                        // user holding to enter edit-mode briefly sees the
                        // chooser flash up before edit fires — two visible
                        // outcomes overlapping. Instead, only record the anchor
                        // now; the popup appears at OverlayDragStart, by which
                        // point edit-mode is permanently cancelled for this
                        // pointer.
                        if (options.isNotEmpty()) {
                            hoveredIndex = indexUnderFinger(event.position.y)
                        }
                    }
                    is PanelGestureEvent.OverlayDragStart -> {
                        if (options.isNotEmpty()) {
                            showOverlay  = true
                            hoveredIndex = indexUnderFinger(event.position.y)
                        }
                    }
                    is PanelGestureEvent.DragMove -> {
                        if (showOverlay && options.isNotEmpty()) {
                            hoveredIndex = indexUnderFinger(event.position.y)
                        }
                    }
                    is PanelGestureEvent.OverlayCommit -> {
                        if (hoveredIndex >= 0) {
                            if (allowFreeEntry && hoveredIndex == options.size) {
                                showFreeTextDialog = true
                            } else if (hoveredIndex < options.size) {
                                onLogChoice(options[hoveredIndex])
                            }
                        }
                        showOverlay  = false
                        hoveredIndex = -1
                    }
                    is PanelGestureEvent.OverlayCancel -> {
                        showOverlay  = false
                        hoveredIndex = -1
                    }
                    is PanelGestureEvent.EditMode -> {
                        showOverlay  = false
                        hoveredIndex = -1
                        onLongPress()
                    }
                    is PanelGestureEvent.Cancel,
                    is PanelGestureEvent.DragOutStart,
                    is PanelGestureEvent.DragOutRelease -> {
                        showOverlay  = false
                        hoveredIndex = -1
                    }
                }
            },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Name — always visible at 0.7f. If value overlaps on small panels,
            // the value's own background covers it naturally.
            Box(
                modifier         = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                contentAlignment = Alignment.BottomStart,
            ) {
                Text(
                    text     = metric.label(),
                    style    = MaterialTheme.typography.bodySmall,
                    color    = contentColor.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
            // Value — shifted down from center toward original position; overlays name on small panels
            val display = latestEntry?.valueText
            if (display != null) {
                Box(
                    modifier         = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text     = display,
                        style    = MaterialTheme.typography.bodyMedium,
                        color    = contentColor.copy(alpha = valueAlpha),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .background(surfaceColor.copy(alpha = valueAlpha))
                            .padding(horizontal = 4.dp),
                    )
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

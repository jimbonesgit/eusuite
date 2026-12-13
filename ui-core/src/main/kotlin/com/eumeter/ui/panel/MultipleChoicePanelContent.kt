package com.eumeter.ui.panel

import com.eumeter.look.EuLabel
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.gesture.LocalPointerDialect
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.PointerDialect
import com.eumeter.ui.gesture.panelGestures
import com.eumeter.ui.util.activeColor
import com.eumeter.ui.util.completeColor
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.util.incompleteColor
import com.eumeter.ui.util.label
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.layout.widthIn

private const val MC_CELL_WIDTH_DP  = 108f
private const val MC_CELL_HEIGHT_DP = 52f

/** Column count for the option grid — kept square-ish so it reads like the home
 *  grid rather than a single tall column. */
private fun mcGridCols(count: Int): Int = when {
    count <= 1 -> 1
    count <= 4 -> 2
    else       -> 3
}

@Composable
fun MultipleChoicePanelContent(
    metric: PanelMetric,
    latestEntry: PanelEntry?,
    displayConfig: String = "{}",
    recentlyLogged: Boolean = false,
    periodCount: Int = 0,
    /** Rendered goal saturation [0,1] with DIM_FACTOR already applied. Non-null iff a goal is
     *  configured. When present, drives a continuous colour lerp instead of the log-flash-only logic. */
    goalSaturation: Float? = null,
    activeThisPeriod: Boolean = true,
    onLogChoice: (String) -> Unit,
    onLongPress: () -> Unit,
    onViewData: () -> Unit = {},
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

    val density        = LocalDensity.current.density
    val cellWidthPx    = MC_CELL_WIDTH_DP  * density
    val cellHeightPx   = MC_CELL_HEIGHT_DP * density
    var showTapMenu by remember { mutableStateOf(false) }
    // Panel size in pixels — captured by the Surface onSizeChanged so we can
    // translate finger-in-panel coordinates into the option cell under the popup.
    // The popup is anchored BottomCenter, so it is horizontally centred on the
    // panel with its bottom edge on the panel's bottom edge, growing upward.
    var panelWidthPx  by remember { mutableStateOf(0f) }
    var panelHeightPx by remember { mutableStateOf(0f) }

    fun indexUnderFinger(fingerX: Float, fingerY: Float): Int {
        val optionCount = options.size + if (allowFreeEntry) 1 else 0
        if (optionCount <= 0) return -1
        val cols   = mcGridCols(optionCount)
        val rows   = (optionCount + cols - 1) / cols
        val popupW = cols * cellWidthPx
        val popupH = rows * cellHeightPx
        val left   = (panelWidthPx - popupW) / 2f
        val top    = panelHeightPx - popupH
        val col = ((fingerX - left) / cellWidthPx).toInt().coerceIn(0, cols - 1)
        val row = ((fingerY - top)  / cellHeightPx).toInt().coerceIn(0, rows - 1)
        val idx = row * cols + col
        // Trailing cells of a partially-filled last row map to nothing.
        return if (idx in 0 until optionCount) idx else -1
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
            // No reset period, no goal (Jim, 2026-08-19): TIMESTAMPED
            // entries stay unlit — each entry is a moment, nothing stands
            // "active". UNTIL-CHANGED stays lit after the first entry — the
            // value is standing until changed. With a reset period, both
            // light on the period's first entry (at-least-one-since-reset).
            activeThisPeriod && rememberEventNeverResets(metric) -> metric.incompleteColor()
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

    // PRESS CUE (Mouse dialect only — see BooleanPanelContent): acknowledge
    // the click on the DOWN, before the tap disambiguation window settles.
    val pressCue = LocalPointerDialect.current == PointerDialect.Mouse
    var pressed by remember { mutableStateOf(false) }

    TileSurface(
        color    = surfaceColor,
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged {
                panelWidthPx  = it.width.toFloat()
                panelHeightPx = it.height.toFloat()
            }
            .panelGestures(key = metric.id) { event ->
                if (pressCue) pressed = event is PanelGestureEvent.Down
                when (event) {
                    is PanelGestureEvent.Down -> Unit  // press cue handled above
                    is PanelGestureEvent.AltOpen -> Unit  // "open aside" means nothing for a value panel
                    is PanelGestureEvent.Tap -> {
                        if (options.isNotEmpty()) showTapMenu = true
                        // no fixed options, only "Other…": a tap did nothing at all, and the tile could not be answered (2026-12-09)
                        else if (allowFreeEntry) showFreeTextDialog = true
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
                            hoveredIndex = indexUnderFinger(event.position.x, event.position.y)
                        }
                    }
                    is PanelGestureEvent.OverlayDragStart -> {
                        if (options.isNotEmpty()) {
                            showOverlay  = true
                            hoveredIndex = indexUnderFinger(event.position.x, event.position.y)
                        }
                    }
                    is PanelGestureEvent.DragMove -> {
                        if (showOverlay && options.isNotEmpty()) {
                            hoveredIndex = indexUnderFinger(event.position.x, event.position.y)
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
                    is PanelGestureEvent.DoubleTap -> onViewData()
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
            val cueAlpha by pressCueAlpha(pressed)
            if (cueAlpha > 0f) {
                Box(Modifier.fillMaxSize().background(contentColor.copy(alpha = cueAlpha)))
            }
            // Name — always visible at 0.7f. If value overlaps on small panels,
            // the value's own background covers it naturally.
            Box(
                modifier         = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                contentAlignment = Alignment.TopStart,
            ) {
                PanelName(
                    text     = metric.label(),
                    style    = MaterialTheme.typography.bodySmall,
                    displayConfig = displayConfig,
                    color    = contentColor.copy(alpha = 0.7f),
                    maxLines = 2,
                    modifier = Modifier.padding(top = 10.dp),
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
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .tileBacking(surfaceColor.copy(alpha = valueAlpha))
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
                    // Grid of equal cells. Cell size MUST match the constants used by
                    // indexUnderFinger so the hold-and-drag hit-test lines up with what
                    // is drawn. Cells flow left-to-right, top-to-bottom; the optional
                    // free-entry "Other…" is the final cell.
                    val optionCount = options.size + if (allowFreeEntry) 1 else 0
                    val cols        = mcGridCols(optionCount)
                    Surface(
                        shape           = MaterialTheme.shapes.medium,
                        color           = MaterialTheme.colorScheme.surface,
                        tonalElevation  = 8.dp,
                        shadowElevation = 8.dp,
                    ) {
                        Column {
                            (0 until optionCount step cols).forEach { rowStart ->
                                Row {
                                    for (c in 0 until cols) {
                                        val index = rowStart + c
                                        if (index >= optionCount) {
                                            Spacer(
                                                Modifier
                                                    .width(MC_CELL_WIDTH_DP.dp)
                                                    .height(MC_CELL_HEIGHT_DP.dp),
                                            )
                                            continue
                                        }
                                        val isFree    = allowFreeEntry && index == options.size
                                        val isHovered = index == hoveredIndex
                                        Box(
                                            modifier = Modifier
                                                .width(MC_CELL_WIDTH_DP.dp)
                                                .height(MC_CELL_HEIGHT_DP.dp)
                                                .background(
                                                    if (isHovered) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                                    else Color.Transparent
                                                )
                                                .clickable(enabled = showTapMenu) {
                                                    if (isFree) showFreeTextDialog = true
                                                    else onLogChoice(options[index])
                                                    showTapMenu  = false
                                                    hoveredIndex = -1
                                                }
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text      = if (isFree) "Other…" else options[index],
                                                style     = MaterialTheme.typography.bodyLarge,
                                                color     = when {
                                                    isHovered -> MaterialTheme.colorScheme.primary
                                                    isFree    -> MaterialTheme.colorScheme.onSurfaceVariant
                                                    else      -> MaterialTheme.colorScheme.onSurface
                                                },
                                                maxLines  = 2,
                                                overflow  = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }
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
                com.eumeter.look.EuOutlinedTextField(
                    value         = freeTextInput,
                    onValueChange = { freeTextInput = it },
                    singleLine    = true,
                    label         = { Text("Value") },
                    modifier      = Modifier.focusRequester(focusRequester),
                )
            },
            confirmButton = {
                // Ghosted while empty, as Duration's is.
                androidx.compose.material3.TextButton(enabled = freeTextInput.isNotBlank(), onClick = {
                    if (freeTextInput.isNotBlank()) {
                        onLogChoice(freeTextInput.trim())
                        showFreeTextDialog = false
                        freeTextInput = ""
                    }
                }) { EuLabel("Save") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { showFreeTextDialog = false }) {
                    EuLabel("Cancel")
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

/** True when illumination should stay OFF despite entries existing: no reset
 *  period AND timestamped (event) semantics — a moment happened, but nothing
 *  is standing. Until-changed metrics keep their lit state. */
@androidx.compose.runtime.Composable
private fun rememberEventNeverResets(metric: com.eumeter.ui.model.PanelMetric): Boolean =
    androidx.compose.runtime.remember(metric.config) {
        com.eumeter.ui.model.eventNeverResets(metric.config, metric.inputType)
    }

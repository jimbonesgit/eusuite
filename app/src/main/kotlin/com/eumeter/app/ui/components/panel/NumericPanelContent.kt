package com.eumeter.app.ui.components.panel

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp as colorLerp
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import com.eumeter.app.ui.util.TimerOption
import com.eumeter.app.ui.util.computeTimerOptionPositions
import com.eumeter.app.ui.util.parseTimerOptions
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.ui.gesture.PanelGestureEvent
import com.eumeter.app.ui.gesture.panelGestures
import com.eumeter.app.ui.util.activeColor
import com.eumeter.app.ui.util.completeColor
import com.eumeter.app.ui.util.incompleteColor
import com.eumeter.app.ui.screens.home.HomeViewModel
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Gesture thresholds
private const val HOLD_FOR_ICONS_MS   = 250L   // hold this long → show gear + edit icons
private const val HOLD_FOR_EDIT_MS    = 550L   // hold still this long → enter home edit mode
private const val TAP_MAX_MS          = 300L
private const val TAP_MAX_DRIFT_DP    = 16f    // max finger travel to still count as a tap (rejects pager swipes)
private const val MIN_COMMIT_DP       = 24f
private const val SCRUBBER_START_DP   = 12f
private const val STILL_THRESHOLD_DP  = 8f
private const val ICON_HIT_DP         = 44f    // square hit area for each release-target icon

/**
 * Unified panel content for NUMERIC and INTEGER metrics.
 *
 * Gesture vocabulary:
 * - Quick tap (< 300 ms)  → [onTap]
 * - Hold still ≥ 700 ms   → open edit sheet via [onLongPress]
 * - Hold + horizontal drag → [onSliderActivate] (slider overlay pops up)
 *   - During drag: if released over manual-entry icon → [onManualEntry]
 *   - Otherwise on release: [onSliderRelease] with committed value
 */
@Composable
fun NumericPanelContent(
    metric          : Metric,
    latestEntry     : MetricEntry?,
    timerState      : HomeViewModel.TimerState? = null,
    displayConfig   : String = "{}",
    recentlyLogged  : Boolean = false,
    periodTotal     : Double? = null,
    onTap           : () -> Unit,
    onSliderRelease : (Double) -> Unit,
    onSliderActivate: (value: Float, min: Float, max: Float) -> Unit,
    onLongPress     : () -> Unit,
    onManualEntry   : () -> Unit = {},
    onTimerTap              : () -> Unit = {},
    onTimerStop             : () -> Unit = {},
    onTimerCancel           : () -> Unit = {},
    onTimerMenuDragReveal   : () -> Unit = {},
    onTimerMenuDragUpdate   : (Offset) -> Unit = {},
    onTimerMenuDragRelease  : (Offset) -> Unit = {},
    onTimerButtonPositioned : (Offset) -> Unit = {},
    modifier                : Modifier = Modifier,
) = NumericOrIntegerContent(
    metric                  = metric,
    latestEntry             = latestEntry,
    isInteger               = false,
    timerState              = timerState,
    displayConfig           = displayConfig,
    recentlyLogged          = recentlyLogged,
    periodTotal             = periodTotal,
    onTap                   = onTap,
    onSliderRelease         = onSliderRelease,
    onSliderReleaseInt      = { _ -> },
    onSliderActivate        = onSliderActivate,
    onLongPress             = onLongPress,
    onManualEntry           = onManualEntry,
    onTimerTap              = onTimerTap,
    onTimerStop             = onTimerStop,
    onTimerCancel           = onTimerCancel,
    onTimerMenuDragReveal   = onTimerMenuDragReveal,
    onTimerMenuDragUpdate   = onTimerMenuDragUpdate,
    onTimerMenuDragRelease  = onTimerMenuDragRelease,
    onTimerButtonPositioned = onTimerButtonPositioned,
    modifier                = modifier,
)

@Composable
fun IntegerPanelContent(
    metric             : Metric,
    latestEntry        : MetricEntry?,
    timerState         : HomeViewModel.TimerState? = null,
    displayConfig      : String = "{}",
    recentlyLogged     : Boolean = false,
    periodTotal        : Double? = null,
    onTap              : () -> Unit,
    onSliderReleaseInt : (Long) -> Unit,
    onSliderActivate   : (value: Float, min: Float, max: Float) -> Unit,
    onLongPress        : () -> Unit,
    onManualEntry      : () -> Unit = {},
    onTimerTap              : () -> Unit = {},
    onTimerStop             : () -> Unit = {},
    onTimerCancel           : () -> Unit = {},
    onTimerMenuDragReveal   : () -> Unit = {},
    onTimerMenuDragUpdate   : (Offset) -> Unit = {},
    onTimerMenuDragRelease  : (Offset) -> Unit = {},
    onTimerButtonPositioned : (Offset) -> Unit = {},
    modifier                : Modifier = Modifier,
) = NumericOrIntegerContent(
    metric                  = metric,
    latestEntry             = latestEntry,
    isInteger               = true,
    timerState              = timerState,
    displayConfig           = displayConfig,
    recentlyLogged          = recentlyLogged,
    periodTotal             = periodTotal,
    onTap                   = onTap,
    onSliderRelease         = { _ -> },
    onSliderReleaseInt      = onSliderReleaseInt,
    onSliderActivate        = onSliderActivate,
    onLongPress             = onLongPress,
    onManualEntry           = onManualEntry,
    onTimerTap              = onTimerTap,
    onTimerStop             = onTimerStop,
    onTimerCancel           = onTimerCancel,
    onTimerMenuDragReveal   = onTimerMenuDragReveal,
    onTimerMenuDragUpdate   = onTimerMenuDragUpdate,
    onTimerMenuDragRelease  = onTimerMenuDragRelease,
    onTimerButtonPositioned = onTimerButtonPositioned,
    modifier                = modifier,
)

@Composable
private fun NumericOrIntegerContent(
    metric             : Metric,
    latestEntry        : MetricEntry?,
    isInteger          : Boolean,
    timerState         : HomeViewModel.TimerState?,
    displayConfig      : String = "{}",
    recentlyLogged     : Boolean = false,
    periodTotal        : Double? = null,
    onTap              : () -> Unit,
    onSliderRelease    : (Double) -> Unit,
    onSliderReleaseInt : (Long) -> Unit,
    onSliderActivate   : (value: Float, min: Float, max: Float) -> Unit,
    onLongPress        : () -> Unit,
    onManualEntry      : () -> Unit,
    onTimerTap              : () -> Unit,
    onTimerStop             : () -> Unit,
    onTimerCancel           : () -> Unit,
    onTimerMenuDragReveal   : () -> Unit,
    onTimerMenuDragUpdate   : (Offset) -> Unit,
    onTimerMenuDragRelease  : (Offset) -> Unit,
    onTimerButtonPositioned : (Offset) -> Unit,
    modifier                : Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val minCommitPx   = MIN_COMMIT_DP    * density
    val scrubStartPx  = SCRUBBER_START_DP * density
    val stillThreshPx = STILL_THRESHOLD_DP * density
    val tapSlopPx     = TAP_MAX_DRIFT_DP * density
    val iconHitPx     = ICON_HIT_DP * density

    val cfg = remember(metric.config) {
        try { JSONObject(metric.config ?: "{}") } catch (_: Exception) { JSONObject() }
    }
    val timerOptions  = remember(displayConfig) { parseTimerOptions(displayConfig) }
    val enableTimer   = timerOptions.isNotEmpty()
    // Single-timer backward-compat helpers
    val isCountdown   = timerOptions.size == 1 && timerOptions[0].targetMs != null
    val countdownSecs = (timerOptions.firstOrNull()?.targetMs ?: 0L) / 1000L

    val (minF, maxF) = remember(metric.config, isInteger) {
        if (isInteger) {
            val r = parseIntRange(metric.config)
            r.first.toFloat() to r.second.toFloat()
        } else {
            parseNumericRange(metric.config)
        }
    }

    val unit = metric.unit?.let { " $it" } ?: ""

    val displayNumeric = latestEntry?.valueNumeric
    val displayInt     = latestEntry?.valueInt

    // showValue: read from displayConfig (default true)
    val showValue = remember(displayConfig) {
        try { org.json.JSONObject(displayConfig).optBoolean("showValue", true) }
        catch (_: Exception) { true }
    }
    // valueMode: "latest" (default) or "total"
    val valueMode = remember(displayConfig) {
        try { org.json.JSONObject(displayConfig).optString("valueMode", "latest") }
        catch (_: Exception) { "latest" }
    }
    // entryMethod from metric.config: "tap" | "slider" | "free".
    // Back-compat default: INTEGER (accumulating) → "tap"; NUMERIC → "slider".
    val entryMethod = remember(metric.config, isInteger) {
        try {
            JSONObject(metric.config ?: "{}").optString(
                "entryMethod",
                if (isInteger) "tap" else "slider",
            )
        } catch (_: Exception) { if (isInteger) "tap" else "slider" }
    }
    // Slider scale: "linear" (default) or "log". Log requires minF > 0;
    // if the configured range crosses zero we silently fall back to linear.
    val useLogScale = remember(metric.config, minF, maxF) {
        val cfgScale = try {
            JSONObject(metric.config ?: "{}").optString("sliderScale", "linear")
        } catch (_: Exception) { "linear" }
        cfgScale == "log" && minF > 0f && maxF > minF
    }
    val logMin = remember(minF, useLogScale) {
        if (useLogScale) kotlin.math.ln(minF.toDouble()) else 0.0
    }
    val logMax = remember(maxF, useLogScale) {
        if (useLogScale) kotlin.math.ln(maxF.toDouble()) else 0.0
    }
    // True when the slider range has integer boundaries — applies to both INTEGER
    // (accumulate) and NUMERIC metrics whose min/max are whole numbers. Drives
    // display format, step snapping, and rounding consistently for both types.
    val isIntegerRange = !useLogScale && minF % 1f == 0f && maxF % 1f == 0f
    // allowDecimals: explicit user choice stored in config; falls back to the
    // type flag for backward compat (INTEGER = no decimals, NUMERIC = decimals).
    val allowDecimals = remember(metric.config, isInteger) {
        try { JSONObject(metric.config ?: "{}").optBoolean("allowDecimals", !isInteger) }
        catch (_: Exception) { !isInteger }
    }
    // isAccumulate: whether entries should be summed over the period.
    // Falls back to isInteger for backward compat (old INTEGER metrics = accumulate).
    val isAccumulate = remember(metric.config, isInteger) {
        try { JSONObject(metric.config ?: "{}").optBoolean("accumulate", isInteger) }
        catch (_: Exception) { isInteger }
    }
    // Override isIntegerRange to respect the explicit allowDecimals setting.
    @Suppress("NAME_SHADOWING")
    val isIntegerRange = !allowDecimals && !useLogScale
    fun fracToValue(frac: Float): Float {
        val f = frac.coerceIn(0f, 1f)
        return if (useLogScale) {
            kotlin.math.exp(logMin + (logMax - logMin) * f).toFloat()
                .coerceIn(minF, maxF)
        } else {
            (minF + f * (maxF - minF)).coerceIn(minF, maxF)
        }
    }
    fun valueToFrac(v: Float): Float {
        val vv = v.coerceIn(minF, maxF)
        return if (useLogScale) {
            ((kotlin.math.ln(vv.toDouble()) - logMin) / (logMax - logMin)).toFloat()
                .coerceIn(0f, 1f)
        } else {
            ((vv - minF) / (maxF - minF)).coerceIn(0f, 1f)
        }
    }
    // When showValue=false: hide value unless recently logged (illuminate flash)
    val valueAlpha by animateFloatAsState(
        targetValue   = when {
            showValue      -> 1f
            recentlyLogged -> 1f
            else           -> 0f
        },
        animationSpec = tween(if (!showValue && !recentlyLogged) 800 else 0),
        label         = "value_alpha",
    )

    // Track panel size & position in window — size used for icon hit-test;
    // position used to anchor the slider Dialog near the panel and to
    // translate finger-in-panel x into a window-x for slider thumb tracking.
    var panelSize by remember { mutableStateOf(IntSize.Zero) }
    var panelPosWindow by remember { mutableStateOf(Offset.Zero) }

    // Slider widget's window-x range (captured when the Dialog is laid out)
    // so finger-window-x maps 1:1 onto slider thumb position regardless of
    // the Dialog's width vs the panel's width.
    var sliderTrackLeftWindow by remember { mutableStateOf(0f) }
    var sliderTrackWidthPx by remember { mutableStateOf(0f) }

    // Whether to show the gear/edit icons (briefly after hold threshold)
    var showIcons by remember { mutableStateOf(false) }
    var sliderActive by remember { mutableStateOf(false) }
    var liveValue by remember { mutableStateOf(0f) }
    var showTapPopup by remember { mutableStateOf(false) }
    // During hold-drag, the popup's Manual-entry icon can be "released
    // over" to switch to manual entry. Releasing anywhere inside the
    // panel + popup "active zone" commits the dragged value; releasing
    // outside it (finger dragged far away) cancels with no log. Track
    // both regions in SCREEN coordinates so they match the popup's
    // separate Android window.
    var editBtnRect by remember {
        mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    }
    var popupSurfaceRect by remember {
        mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    }
    var dragHover by remember { mutableStateOf(0) } // 0=slider, 1=cancel, 2=edit
    // For tap-opened popup: track whether the user has actually picked a
    // value yet. Until they touch the slider, the value text is blank and
    // Done is disabled, so no hidden preset can be committed by accident.
    var tapValueTouched by remember { mutableStateOf(false) }
    // When manual entry was opened by a drag-release over the Edit icon,
    // backing out of it should close the popup entirely (not return to the
    // tap-mode slider).
    var manualOpenedViaDrag by remember { mutableStateOf(false) }
    // When true within the slider Dialog, swap content to a manual-entry
    // text field. Cancel returns to the slider view; commit logs and closes.
    var manualEntryMode by remember { mutableStateOf(false) }
    // Popup width in px — kept for any legacy callers; no longer used for
    // slider value mapping (which now uses the slider widget's own bounds).
    var popupWidthPx by remember { mutableStateOf(0f) }

    fun valueUnderFingerX(fingerX: Float): Float {
        // Map finger position to slider thumb 1:1 in window coordinates.
        // finger window-x = panel window-x + finger panel-local-x.
        // frac = (finger_x - sliderLeft) / sliderWidth.
        // This makes thumb track finger closely regardless of Dialog width.
        val sliderW = sliderTrackWidthPx.coerceAtLeast(1f)
        val fingerWindowX = panelPosWindow.x + fingerX
        val frac = ((fingerWindowX - sliderTrackLeftWindow) / sliderW).coerceIn(0f, 1f)
        val v = fracToValue(frac)
        return if (isInteger) v.roundToInt().toFloat().coerceIn(minF, maxF) else v
    }

    fun hoverUnderFinger(fingerLocal: Offset): Int {
        val winPt = Offset(
            panelPosWindow.x + fingerLocal.x,
            panelPosWindow.y + fingerLocal.y,
        )
        // Edit button wins first.
        editBtnRect?.let { if (it.contains(winPt)) return 2 }
        // Only the popup surface is the slider-live zone. The panel
        // itself (where the finger started) and everywhere else are
        // the cancel zone: dragging back onto the panel that spawned
        // the popup cancels, same as dragging off-screen.
        popupSurfaceRect?.let { if (it.contains(winPt)) return 0 }
        return 1
    }

    fun commitValue(value: Float) {
        if (isInteger) onSliderReleaseInt(value.roundToInt().toLong())
        else onSliderRelease(value.toDouble())
    }

    // Per docs/design-system/COLOUR.md: incomplete colour at rest, complete
    // colour as the just-logged flash. Universal across all panel types.
    val surfaceColor by animateColorAsState(
        targetValue   = if (recentlyLogged) metric.completeColor()
                        else metric.incompleteColor(),
        animationSpec = tween(if (recentlyLogged) 0 else 2500),
        label         = "log_flash",
    )

    // When the slider is open, illuminate the panel with a blend of the
    // complete color to show it is active. Use 60% completeColor, 40%
    // normal (incomplete/flash) color for a subtle highlight.
    val illuminatedColor by animateColorAsState(
        targetValue = when {
            dragHover == 1               -> surfaceColor
            sliderActive || showTapPopup -> colorLerp(surfaceColor, metric.completeColor(), 0.6f)
            else                         -> surfaceColor
        },
        animationSpec = tween(220),
        label = "slider_illuminate",
    )

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = illuminatedColor,
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned {
                panelSize = it.size
                // Use SCREEN coords (not window coords) for the panel so
                // hover hit-tests work against button rects that live in
                // the Popup's separate Android window.
                panelPosWindow = it.positionOnScreen()
            }
            .panelGestures(key = metric.id) { event ->
                when (event) {
                    is PanelGestureEvent.Tap -> {
                        if (enableTimer) onTimerTap()
                        else when (entryMethod) {
                            "tap"  -> onTap()
                            "free" -> onManualEntry()
                            else   -> {
                                // "slider": open the popup persistently so
                                // the user can drag the thumb. Start at
                                // the midpoint with no number shown — the
                                // user picks a value from a neutral start.
                                liveValue       = fracToValue(0.5f)
                                tapValueTouched = false
                                manualEntryMode = false
                                showTapPopup    = true
                            }
                        }
                    }
                    is PanelGestureEvent.OverlayOpen -> {
                        showIcons = true
                    }
                    is PanelGestureEvent.OverlayDragStart -> {
                        sliderActive = true
                        showIcons = true
                        liveValue = valueUnderFingerX(event.position.x)
                        dragHover = hoverUnderFinger(event.position)
                    }
                    is PanelGestureEvent.DragMove -> {
                        if (sliderActive) {
                            dragHover = hoverUnderFinger(event.position)
                            // Only update slider value when not hovering an
                            // action button — keeps the displayed value
                            // steady while the user decides cancel/edit.
                            if (dragHover == 0) {
                                liveValue = valueUnderFingerX(event.position.x)
                            }
                        }
                    }
                    is PanelGestureEvent.OverlayCommit -> {
                        // Drag release: route based on which action button
                        // (if any) the finger was over at release time.
                        when (dragHover) {
                            1 -> { /* Cancel: dismiss without committing */ }
                            2 -> {
                                // Manual entry: keep popup open, swap to
                                // text-field view. Promote to tap-mode so
                                // the popup becomes focusable for input.
                                // Flag the drag origin so Cancel in the
                                // text view closes everything (rather than
                                // returning to a slider the user never
                                // opened by tap).
                                showTapPopup        = true
                                manualEntryMode     = true
                                manualOpenedViaDrag = true
                            }
                            else -> commitValue(liveValue)
                        }
                        sliderActive = false
                        showIcons    = false
                        dragHover    = 0
                    }
                    is PanelGestureEvent.OverlayCancel -> {
                        sliderActive = false
                        showIcons = false
                        dragHover = 0
                    }
                    is PanelGestureEvent.EditMode -> {
                        // Do nothing: long-press should not close the popup when opened from compound panel
                    }
                    is PanelGestureEvent.Cancel,
                    is PanelGestureEvent.DragOutStart -> {
                        sliderActive = false
                        showIcons = false
                    }
                    is PanelGestureEvent.DragOutRelease -> {
                        sliderActive = false
                        showIcons = false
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
                        text     = metric.name,
                        style    = MaterialTheme.typography.titleMedium,
                        color    = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Start),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val valueText = when {
                        (valueMode == "total" || isAccumulate) && periodTotal != null -> formatNumeric(periodTotal) + unit
                        isInteger && displayInt != null -> "$displayInt$unit"
                        !isInteger && displayNumeric != null -> formatNumeric(displayNumeric) + unit
                        else -> null
                    }
                    if (valueText != null) {
                        Text(
                            text  = valueText,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = valueAlpha),
                        )
                    }
                }
            }

            // Release-target ghost icons removed - the popup now owns
            // all action-selection UI (X / Edit / Done in tap mode,
            // release-outside-popup in drag mode).

            // ── Goal bar ───────────────────────────────────────────────────
            val goalProgress: Float = run {
                val cfg = try { org.json.JSONObject(metric.config ?: "{}") } catch (_: Exception) { org.json.JSONObject() }
                val goalRaw = cfg.optDouble("goalValue", Double.NaN)
                if (goalRaw.isNaN() || goalRaw == 0.0) return@run -1f  // no goal
                val goalDirection = cfg.optString("goalDirection", "over")
                val goalCheckMode = cfg.optString("goalCheckMode", "latest")
                val current: Double? = when {
                    goalCheckMode == "total" && periodTotal != null -> periodTotal
                    isInteger -> displayInt?.toDouble()
                    else -> displayNumeric
                }
                current ?: return@run 0f
                val fraction = (current / goalRaw).toFloat().coerceIn(0f, 1f)
                if (goalDirection == "under") (1f - (current / goalRaw).toFloat()).coerceIn(0f, 1f) else fraction
            }
            if (goalProgress >= 0f) {
                val animProgress by animateFloatAsState(
                    targetValue   = goalProgress,
                    animationSpec = tween(600),
                    label         = "goal_progress",
                )
                val dimColor     = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                val isMet        = goalProgress >= 1f
                val primaryColor = metric.activeColor(isMet)
                val barColor     = colorLerp(dimColor, primaryColor, animProgress)
                Canvas(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 0.dp),
                ) {
                    val barH = 3.dp.toPx()
                    drawRect(
                        color      = dimColor,
                        topLeft    = androidx.compose.ui.geometry.Offset(0f, size.height - barH),
                        size       = androidx.compose.ui.geometry.Size(size.width, barH),
                    )
                    drawRect(
                        color      = barColor,
                        topLeft    = androidx.compose.ui.geometry.Offset(0f, size.height - barH),
                        size       = androidx.compose.ui.geometry.Size(size.width * animProgress, barH),
                    )
                }
            }

            // ── Value popup ────────────────────────────────────────────────
            // Two modes share most of the inner layout, but they need very
            // different positioning:
            //   • sliderActive (hold-and-drag) → Popup anchored to panel,
            //     pinned to panel width so finger-x ↔ thumb-x line up.
            //   • showTapPopup (tap on panel) → Dialog: full-window modal
            //     overlay with system-managed scrim and outside-tap dismiss.
            //     Uses the whole screen width so Cancel/Enter…/Done fit on
            //     one line and the user has space to drag the slider.
            val sliderContent: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
                val display = when {
                    showTapPopup && !tapValueTouched -> " "
                    isIntegerRange -> "${liveValue.roundToInt()}$unit"
                    else           -> formatNumeric(liveValue.toDouble()) + unit
                }
                val valueDim by animateFloatAsState(
                    targetValue   = if (sliderActive && dragHover != 0) 0.15f else 1f,
                    animationSpec = tween(120),
                    label         = "value_dim",
                )
                val minLabel = if (isIntegerRange) "${minF.toInt()}" else formatNumeric(minF.toDouble())
                val maxLabel = if (isIntegerRange) "${maxF.toInt()}" else formatNumeric(maxF.toDouble())
                var showScale by remember { mutableStateOf(false) }
                Box(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text     = display,
                        style    = MaterialTheme.typography.headlineSmall,
                        color    = MaterialTheme.colorScheme.onSurface.copy(alpha = valueDim),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .background(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
                                shape = CircleShape,
                            )
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        maxLines = 1,
                    )
                }
                Slider(
                    value         = if (useLogScale) valueToFrac(liveValue) else liveValue,
                    onValueChange = { v ->
                        tapValueTouched = true
                        liveValue = if (useLogScale) {
                            val raw = fracToValue(v)
                            if (isInteger) raw.roundToInt().toFloat().coerceIn(minF, maxF) else raw
                        } else if (isIntegerRange) {
                            v.roundToInt().toFloat().coerceIn(minF, maxF)
                        } else v
                    },
                    valueRange    = if (useLogScale) 0f..1f else minF..maxF,
                    steps         = if (isIntegerRange)
                                        (maxF - minF).toInt().coerceIn(0, 499)
                                    else 0,
                    enabled       = true,
                    modifier      = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            sliderTrackLeftWindow = coords.positionInWindow().x
                            sliderTrackWidthPx    = coords.size.width.toFloat()
                        },
                )
                // Scale hint — hidden by default, two separate pills when expanded
                if (showScale) {
                    Row(
                        modifier              = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text     = minLabel,
                            style    = MaterialTheme.typography.labelSmall,
                            color    = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .background(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                                    shape = CircleShape,
                                )
                                .clickable { showScale = false }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                        Text(
                            text     = maxLabel,
                            style    = MaterialTheme.typography.labelSmall,
                            color    = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .background(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                                    shape = CircleShape,
                                )
                                .clickable { showScale = false }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                } else {
                    Text(
                        text     = "\u00b7\u00b7\u00b7",
                        style    = MaterialTheme.typography.labelSmall,
                        color    = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f),
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .clickable { showScale = !showScale }
                            .padding(vertical = 2.dp),
                    )
                }
            }

            // ── Hold-drag & tap mode: Popup anchored to the panel ─────────
            // Popup (not Dialog) so the surface floats right next to the
            // panel (BottomCenter alignment), matching MultipleChoice / Hue.
            //   • sliderActive (hold-drag) → no buttons; commits on release
            //     of the in-flight panel gesture. Popup is non-focusable so
            //     the ongoing pointer stream stays with the panel handler.
            //   • showTapPopup (tap) → Cancel / Manual entry / Done icon row
            //     inside the popup. Popup is focusable so an outside-tap
            //     dismisses cleanly without leaking to the home grid.
            if (sliderActive || showTapPopup) {
                // Position the popup just below the panel (or above if
                // there's no room), with a small gap so it visibly
                // "pops out from" the panel rather than overlapping it.
                val gapPx = with(LocalDensity.current) { 6.dp.roundToPx() }
                val popupPositionProvider = remember(gapPx) {
                    object : PopupPositionProvider {
                        override fun calculatePosition(
                            anchorBounds: IntRect,
                            windowSize: IntSize,
                            layoutDirection: LayoutDirection,
                            popupContentSize: IntSize,
                        ): IntOffset {
                            val rawX = anchorBounds.left +
                                (anchorBounds.width - popupContentSize.width) / 2
                            val x = rawX.coerceIn(
                                0,
                                (windowSize.width - popupContentSize.width)
                                    .coerceAtLeast(0),
                            )
                            val below = anchorBounds.bottom + gapPx
                            val above = anchorBounds.top - popupContentSize.height - gapPx
                            val y = if (below + popupContentSize.height <= windowSize.height)
                                below
                            else
                                above.coerceAtLeast(0)
                            return IntOffset(x, y)
                        }
                    }
                }
                Popup(
                    popupPositionProvider = popupPositionProvider,
                    onDismissRequest = {
                        if (showTapPopup) {
                            showTapPopup    = false
                            manualEntryMode = false
                        }
                    },
                    properties = PopupProperties(focusable = showTapPopup),
                ) {
                    Surface(
                        shape    = MaterialTheme.shapes.medium,
                        color    = Color.Transparent,
                        modifier = Modifier
                            .widthIn(min = 220.dp)
                            .onSizeChanged { popupWidthPx = it.width.toFloat() }
                            .onGloballyPositioned {
                                val p = it.positionOnScreen()
                                popupSurfaceRect = androidx.compose.ui.geometry.Rect(
                                    p.x, p.y,
                                    p.x + it.size.width,
                                    p.y + it.size.height,
                                )
                            },
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            if (showTapPopup && manualEntryMode) {
                                // ── Inline manual-entry view ──
                                val focusRequester = remember { FocusRequester() }
                                // Prefill with the slider's current value
                                // only when the user has actually picked
                                // one in tap-mode. Drag-opened manual
                                // entry and an untouched tap slider both
                                // start blank.
                                var manualText by remember(manualEntryMode) {
                                    val prefill = if (
                                        manualEntryMode &&
                                        !manualOpenedViaDrag &&
                                        tapValueTouched
                                    ) {
                                        if (isIntegerRange) liveValue.roundToInt().toString()
                                        else formatNumeric(liveValue.toDouble())
                                    } else ""
                                    mutableStateOf(prefill)
                                }
                                LaunchedEffect(manualEntryMode) {
                                    if (manualEntryMode) focusRequester.requestFocus()
                                }
                                Text(
                                    text  = if (unit.isNotBlank()) "Manual entry ($unit)"
                                            else "Manual entry",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                OutlinedTextField(
                                    value         = manualText,
                                    onValueChange = { manualText = it },
                                    singleLine    = true,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = if (isInteger) KeyboardType.Number
                                                       else KeyboardType.Decimal,
                                        imeAction    = ImeAction.Done,
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onDone = {
                                            val parsed = if (isInteger)
                                                manualText.toLongOrNull()?.toFloat()
                                            else
                                                manualText.toDoubleOrNull()?.toFloat()
                                            if (parsed != null) {
                                                commitValue(parsed.coerceIn(minF, maxF))
                                                showTapPopup    = false
                                                manualEntryMode = false
                                            }
                                        },
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp)
                                        .focusRequester(focusRequester),
                                )
                                Row(
                                    modifier              = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    TextButton(onClick = {
                                        if (manualOpenedViaDrag) {
                                            // Drag-opened manual entry: a
                                            // cancel here closes the whole
                                            // popup, not back to a tap
                                            // slider the user never asked
                                            // for.
                                            showTapPopup        = false
                                            manualEntryMode     = false
                                            manualOpenedViaDrag = false
                                        } else {
                                            manualEntryMode = false
                                        }
                                    }) {
                                        Text("Cancel")
                                    }
                                    TextButton(onClick = {
                                        val parsed = if (isInteger)
                                            manualText.toLongOrNull()?.toFloat()
                                        else
                                            manualText.toDoubleOrNull()?.toFloat()
                                        if (parsed != null) {
                                            commitValue(parsed.coerceIn(minF, maxF))
                                            showTapPopup        = false
                                            manualEntryMode     = false
                                            manualOpenedViaDrag = false
                                        }
                                    }) {
                                        Text("Save")
                                    }
                                }
                            } else {
                                // ── Slider view ──
                                sliderContent()
                                // Action row shown in BOTH modes so the
                                // popup looks identical whether opened by
                                // tap or by hold-drag. During hold-drag the
                                // Popup is non-focusable so clicks can't
                                // reach the buttons (the in-flight gesture
                                // owns the pointer); release on the panel
                                // commits via the gesture handler. The
                                // icons remain at full opacity for visual
                                // consistency with tap mode.
                                Row(
                                    modifier              = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp),
                                    horizontalArrangement = if (showTapPopup)
                                        Arrangement.SpaceBetween
                                    else
                                        Arrangement.Center,
                                    verticalAlignment     = androidx.compose.ui.Alignment.CenterVertically,
                                ) {
                                    // Tap mode: explicit X to dismiss
                                    // without committing. Drag mode
                                    // doesn't show it (release-outside
                                    // the active zone cancels instead).
                                    if (showTapPopup) {
                                        FilledTonalIconButton(
                                            onClick  = {
                                                showTapPopup    = false
                                                manualEntryMode = false
                                            },
                                            modifier = Modifier.size(40.dp),
                                        ) {
                                            Icon(
                                                imageVector        = Icons.Outlined.Close,
                                                contentDescription = "Cancel",
                                            )
                                        }
                                    }
                                    val editHl   = dragHover == 2
                                    // Match the Notes overlay pattern
                                    // (PulseOverlay.NoteMenuOption):
                                    // FilledTonalIconButton at rest,
                                    // FilledIconButton (primary fill +
                                    // onPrimary icon) when hovered, with a
                                    // 1.35x scale-up. Uses M3 colour roles
                                    // so it stays in-theme app-wide.
                                    val editScale by animateFloatAsState(
                                        targetValue   = if (editHl) 1.35f else 1f,
                                        animationSpec = tween(120),
                                        label         = "edit_scale",
                                    )
                                    val editMod = Modifier
                                        .size(40.dp)
                                        .scale(editScale)
                                        .onGloballyPositioned {
                                            val p = it.positionOnScreen()
                                            editBtnRect = androidx.compose.ui.geometry.Rect(
                                                p.x, p.y,
                                                p.x + it.size.width,
                                                p.y + it.size.height,
                                            )
                                        }
                                    if (editHl) {
                                        FilledIconButton(
                                            onClick  = { manualEntryMode = true },
                                            modifier = editMod,
                                        ) {
                                            Icon(
                                                imageVector        = Icons.Outlined.Edit,
                                                contentDescription = "Manual entry",
                                            )
                                        }
                                    } else {
                                        FilledTonalIconButton(
                                            onClick  = { manualEntryMode = true },
                                            modifier = editMod,
                                        ) {
                                            Icon(
                                                imageVector        = Icons.Outlined.Edit,
                                                contentDescription = "Manual entry",
                                            )
                                        }
                                    }
                                    // Done check only in tap mode. In
                                    // hold-drag, releasing the finger on
                                    // the panel commits \u2014 no button is
                                    // needed. We keep an invisible Spacer
                                    // the size of an IconButton so Cancel
                                    // and Edit stay in the same positions
                                    // in both modes (Edit centered).
                                    if (showTapPopup) {
                                        FilledTonalIconButton(
                                            onClick = {
                                                showTapPopup = false
                                                commitValue(liveValue)
                                            },
                                            enabled  = tapValueTouched,
                                            modifier = Modifier.size(40.dp),
                                        ) {
                                            Icon(
                                                imageVector        = Icons.Outlined.Check,
                                                contentDescription = "Done",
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
}

private fun formatNumeric(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString()
    else "%.1f".format(value)

private fun formatTimerSecs(secs: Long): String {
    val h = secs / 3600
    val m = (secs % 3600) / 60
    val s = secs % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s)
           else "%02d:%02d".format(m, s)
}

private fun parseNumericRange(config: String?): Pair<Float, Float> =
    try {
        val obj = JSONObject(config ?: "{}")
        obj.optDouble("min", 0.0).toFloat() to obj.optDouble("max", 100.0).toFloat()
    } catch (_: Exception) { 0f to 100f }

private fun parseIntRange(config: String?): Pair<Long, Long> =
    try {
        val obj = JSONObject(config ?: "{}")
        obj.optLong("min", 0L) to obj.optLong("max", 100L)
    } catch (_: Exception) { 0L to 100L }


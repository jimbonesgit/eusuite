package com.eumeter.app.ui.components.panel

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.lerp as colorLerp
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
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

    // Track panel size in px for icon hit-test
    var panelSize by remember { mutableStateOf(IntSize.Zero) }

    // Whether to show the gear/edit icons (briefly after hold threshold)
    var showIcons by remember { mutableStateOf(false) }
    var sliderActive by remember { mutableStateOf(false) }
    var liveValue by remember { mutableStateOf(0f) }
    var baseValue by remember { mutableStateOf(0f) }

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
            .onGloballyPositioned { panelSize = it.size }
            .panelGestures(key = metric.id) { event ->
                when (event) {
                    is PanelGestureEvent.Tap -> {
                        if (enableTimer) onTimerTap() else onTap()
                    }
                    is PanelGestureEvent.OverlayOpen -> {
                        showIcons = true
                    }
                    is PanelGestureEvent.OverlayDragStart -> {
                        baseValue = if (isInteger) displayInt?.toFloat() ?: 0f
                                    else displayNumeric?.toFloat() ?: 0f
                        liveValue = baseValue
                        sliderActive = true
                        showIcons = true
                        onSliderActivate(liveValue, minF, maxF)
                    }
                    is PanelGestureEvent.DragMove -> {
                        if (sliderActive) {
                            val width = panelSize.width.toFloat().coerceAtLeast(1f)
                            val range = (maxF - minF).coerceAtLeast(1f)
                            val pxPerUnit = (width / range).coerceAtLeast(0.5f)
                            liveValue = (baseValue + event.totalDrift.x / pxPerUnit).coerceIn(minF, maxF)
                        }
                    }
                    is PanelGestureEvent.OverlayCommit -> {
                        // Hit-test the manual-entry icon (bottom-left square).
                        val pos = event.position
                        val iconY = panelSize.height.toFloat() - iconHitPx
                        if (pos.x <= iconHitPx && pos.y >= iconY) {
                            onManualEntry()
                        } else {
                            if (isInteger) onSliderReleaseInt(liveValue.roundToInt().toLong())
                            else onSliderRelease(liveValue.toDouble())
                        }
                        sliderActive = false
                        showIcons = false
                    }
                    is PanelGestureEvent.OverlayCancel -> {
                        sliderActive = false
                        showIcons = false
                    }
                    is PanelGestureEvent.EditMode -> {
                        onLongPress()
                        sliderActive = false
                        showIcons = false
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
                        style    = MaterialTheme.typography.labelLarge,
                        color    = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (enableTimer) {
                        if (timerState != null) {
                            val secs    = timerState.elapsedMs / 1000L
                            val target  = timerState.targetMs
                            val display = if (target != null) {
                                val rem = (target - timerState.elapsedMs).coerceAtLeast(0) / 1000L
                                formatTimerSecs(rem)
                            } else {
                                formatTimerSecs(secs)
                            }
                            val stateLabel = when {
                                timerState.isRunning -> "●"
                                timerState.elapsedMs > 0 -> "⏸"
                                else -> "▶"
                            }
                            val isPaused = !timerState.isRunning && timerState.elapsedMs > 0
                            @OptIn(ExperimentalFoundationApi::class)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier.combinedClickable(
                                        onClick     = onTimerTap,
                                        onLongClick = onTimerStop,
                                    ),
                                ) {
                                    Text(
                                        text  = "$stateLabel $display",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = (if (timerState.isRunning) MaterialTheme.colorScheme.primary
                                                 else MaterialTheme.colorScheme.onSurface).copy(alpha = valueAlpha),
                                    )
                                }
                                if (isPaused) {
                                    Box(
                                        modifier = Modifier
                                            .padding(start = 8.dp)
                                            .combinedClickable(
                                                onClick     = {},
                                                onLongClick = onTimerCancel,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector        = Icons.Outlined.Close,
                                            contentDescription = "Cancel timer",
                                            modifier           = Modifier.size(16.dp),
                                            tint               = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                        )
                                    }
                                }
                            }
                        } else {
                            // Idle — timer configured but not yet started
                            if (timerOptions.size >= 2) {
                                // Multiple timers: tap or drag to select which to start
                                val timerDragThreshPx = with(LocalDensity.current) { 60.dp.toPx() }
                                var timerButtonCenter by remember { mutableStateOf(Offset.Zero) }
                                Box(
                                    modifier = Modifier
                                        .onGloballyPositioned { coords ->
                                            val p = coords.positionInRoot()
                                            val s = coords.size
                                            val c = Offset(p.x + s.width / 2f, p.y + s.height / 2f)
                                            timerButtonCenter = c
                                            onTimerButtonPositioned(c)
                                        }
                                        .pointerInput(Unit) {
                                            awaitEachGesture {
                                                val down = awaitFirstDown()
                                                down.consume()
                                                var menuRevealed = false
                                                while (true) {
                                                    val event  = awaitPointerEvent()
                                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                                    if (!change.pressed) {
                                                        if (menuRevealed) {
                                                            val dx = change.position.x - down.position.x
                                                            val dy = change.position.y - down.position.y
                                                            onTimerMenuDragRelease(timerButtonCenter + Offset(dx, dy))
                                                        } else {
                                                            onTimerTap()
                                                        }
                                                        change.consume()
                                                        break
                                                    }
                                                    if (event.type == PointerEventType.Move) {
                                                        val dx   = change.position.x - down.position.x
                                                        val dy   = change.position.y - down.position.y
                                                        val dist = sqrt(dx * dx + dy * dy)
                                                        if (!menuRevealed && dist >= timerDragThreshPx) {
                                                            menuRevealed = true
                                                            onTimerMenuDragReveal()
                                                        } else if (menuRevealed) {
                                                            onTimerMenuDragUpdate(timerButtonCenter + Offset(dx, dy))
                                                        }
                                                        change.consume()
                                                    }
                                                }
                                            }
                                        },
                                ) {
                                    Text(
                                        text  = "▶ ···",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                                    )
                                }
                            } else {
                                // Single timer
                                val idleDisplay = if (isCountdown) formatTimerSecs(countdownSecs) else "00:00"
                                @OptIn(ExperimentalFoundationApi::class)
                                Box(
                                    modifier = Modifier.combinedClickable(
                                        onClick     = onTimerTap,
                                        onLongClick = onTimerStop,
                                    ),
                                ) {
                                    Text(
                                        text  = "▶ $idleDisplay",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                                    )
                                }
                            }
                        }
                    } else {
                        val valueText = when {
                            valueMode == "total" && periodTotal != null -> formatNumeric(periodTotal) + unit
                            isInteger && displayInt != null -> "$displayInt$unit"
                            !isInteger && displayNumeric != null -> formatNumeric(displayNumeric) + unit
                            else -> null
                        }
                        if (valueText != null) {
                            Text(
                                text  = valueText,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = valueAlpha),
                            )
                        }
                    }
                }
            }

            // Manual-entry icon — bottom-left release target (shows while slider active)
            if (showIcons) {
                Icon(
                    imageVector        = Icons.Outlined.Edit,
                    contentDescription = "Manual entry",
                    tint               = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier           = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .size(28.dp),
                )
            }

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


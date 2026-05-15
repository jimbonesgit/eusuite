package com.eumeter.app.ui.components.panel

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Settings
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.ui.screens.home.HomeViewModel
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Gesture thresholds
private const val HOLD_FOR_ICONS_MS   = 250L   // hold this long → show gear + edit icons
private const val HOLD_FOR_EDIT_MS    = 550L   // hold still this long → enter home edit mode
private const val TAP_MAX_MS          = 300L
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
 *   - During drag: if released over gear icon → [onLongPress]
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
    onGearRelease   : () -> Unit = {},
    onManualEntry   : () -> Unit = {},
    onTimerTap      : () -> Unit = {},
    onTimerStop     : () -> Unit = {},
    modifier        : Modifier = Modifier,
) = NumericOrIntegerContent(
    metric             = metric,
    latestEntry        = latestEntry,
    isInteger          = false,
    timerState         = timerState,
    displayConfig      = displayConfig,
    recentlyLogged     = recentlyLogged,
    periodTotal        = periodTotal,
    onTap              = onTap,
    onSliderRelease    = onSliderRelease,
    onSliderReleaseInt = { _ -> },
    onSliderActivate   = onSliderActivate,
    onLongPress        = onLongPress,
    onGearRelease      = onGearRelease,
    onManualEntry      = onManualEntry,
    onTimerTap         = onTimerTap,
    onTimerStop        = onTimerStop,
    modifier           = modifier,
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
    onGearRelease      : () -> Unit = {},
    onManualEntry      : () -> Unit = {},
    onTimerTap         : () -> Unit = {},
    onTimerStop        : () -> Unit = {},
    modifier           : Modifier = Modifier,
) = NumericOrIntegerContent(
    metric             = metric,
    latestEntry        = latestEntry,
    isInteger          = true,
    timerState         = timerState,
    displayConfig      = displayConfig,
    recentlyLogged     = recentlyLogged,
    periodTotal        = periodTotal,
    onTap              = onTap,
    onSliderRelease    = { _ -> },
    onSliderReleaseInt = onSliderReleaseInt,
    onSliderActivate   = onSliderActivate,
    onLongPress        = onLongPress,
    onGearRelease      = onGearRelease,
    onManualEntry      = onManualEntry,
    onTimerTap         = onTimerTap,
    onTimerStop        = onTimerStop,
    modifier           = modifier,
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
    onGearRelease      : () -> Unit = {},
    onManualEntry      : () -> Unit,
    onTimerTap         : () -> Unit,
    onTimerStop        : () -> Unit,
    modifier           : Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val minCommitPx   = MIN_COMMIT_DP    * density
    val scrubStartPx  = SCRUBBER_START_DP * density
    val stillThreshPx = STILL_THRESHOLD_DP * density
    val iconHitPx     = ICON_HIT_DP * density

    val cfg = remember(metric.config) {
        try { JSONObject(metric.config ?: "{}") } catch (_: Exception) { JSONObject() }
    }
    val enableTimer = cfg.optBoolean("enableStopwatch", false) || cfg.optBoolean("enableCountdown", false)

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
            .pointerInput(metric.id) {
                awaitEachGesture {
                    val down      = awaitFirstDown()
                    down.consume()
                    val startPos  = down.position
                    val startTime = System.currentTimeMillis()
                    var lastPos   = startPos
                    val baseValue = if (isInteger) displayInt?.toFloat() ?: 0f
                                    else displayNumeric?.toFloat() ?: 0f
                    liveValue = baseValue
                    var sliderOn  = false
                    var editOn    = false

                    try {
                        while (true) {
                            val event   = awaitPointerEvent()
                            val change  = event.changes.firstOrNull { it.id == down.id }
                            val elapsed = System.currentTimeMillis() - startTime

                            // ── finger lifted ──────────────────────────────────────
                            if (change == null || !change.pressed) {
                                showIcons = false
                                when {
                                    editOn -> { /* already handled */ }

                                    sliderOn -> {
                                        val hOffset = lastPos.x - startPos.x
                                        // Hit-test: gear = bottom-right, manual-entry = bottom-left
                                        val gearX  = panelSize.width.toFloat()  - iconHitPx
                                        val editX  = 0f
                                        val iconY  = panelSize.height.toFloat() - iconHitPx

                                        when {
                                            lastPos.x >= gearX && lastPos.y >= iconY -> onGearRelease()
                                            lastPos.x <= editX + iconHitPx && lastPos.y >= iconY -> onManualEntry()
                                            abs(hOffset) >= minCommitPx -> {
                                                if (isInteger) onSliderReleaseInt(liveValue.roundToInt().toLong())
                                                else onSliderRelease(liveValue.toDouble())
                                            }
                                        }
                                    }

                                    elapsed < TAP_MAX_MS -> {
                                        if (enableTimer) onTimerTap()
                                        else onTap()
                                    }
                                }
                                break
                            }

                            lastPos = change.position
                            val hOffset    = lastPos.x - startPos.x
                            val dy         = lastPos.y - startPos.y
                            val totalDrift = sqrt(hOffset * hOffset + dy * dy)

                            when {
                                sliderOn -> {
                                    val range     = (maxF - minF).coerceAtLeast(1f)
                                    val pxPerUnit = (size.width / range).coerceAtLeast(0.5f)
                                    liveValue = (baseValue + hOffset / pxPerUnit).coerceIn(minF, maxF)
                                    change.consume()
                                }

                                editOn -> change.consume()

                                elapsed >= HOLD_FOR_EDIT_MS && totalDrift < stillThreshPx -> {
                                    editOn = true
                                    showIcons = false
                                    onLongPress()
                                    change.consume()
                                }

                                elapsed >= HOLD_FOR_ICONS_MS && abs(hOffset) >= scrubStartPx -> {
                                    sliderOn = true
                                    liveValue = baseValue
                                    sliderActive = true
                                    showIcons = true
                                    onSliderActivate(liveValue, minF, maxF)
                                    change.consume()
                                }
                            }
                        }
                    } finally {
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
                        text  = metric.name,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (enableTimer && timerState != null) {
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
                        @OptIn(ExperimentalFoundationApi::class)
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

            // Gear icon — bottom-right release target (shows while slider active)
            if (showIcons) {
                Icon(
                    imageVector        = Icons.Outlined.Settings,
                    contentDescription = "Panel settings",
                    tint               = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier           = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(28.dp),
                )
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
                val primaryColor = MaterialTheme.colorScheme.primary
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


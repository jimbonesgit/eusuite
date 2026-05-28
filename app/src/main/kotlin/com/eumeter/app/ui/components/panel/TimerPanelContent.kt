package com.eumeter.app.ui.components.panel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp as colorLerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.ui.gesture.PanelGestureEvent
import com.eumeter.app.ui.gesture.panelGestures
import com.eumeter.app.ui.screens.home.HomeViewModel
import com.eumeter.app.ui.util.completeColor
import com.eumeter.app.ui.util.contrastingContentColor
import com.eumeter.app.ui.util.incompleteColor
import com.eumeter.app.ui.util.label
import com.eumeter.app.ui.util.parseTimerOptions
import org.json.JSONObject

/**
 * Dedicated full-panel composable for timer / stopwatch metrics.
 *
 * Interaction model:
 *  - Tap (idle, 1 preset)   → start timer immediately
 *  - Tap (idle, N presets)  → reveal preset chip row; tap a chip to start
 *  - Tap (running)          → pause
 *  - Tap (paused)           → resume
 *  - Tap (preset row shown) → dismiss preset row
 *  - Long hold              → enter home edit mode
 *
 * Stop (✓) and discard (✕) icon buttons appear inline with the metric label
 * whenever a timer is active, keeping the panel face uncluttered.
 * A pencil icon in the top-right allows direct numeric entry.
 */
@Composable
fun TimerPanelContent(
    metric        : Metric,
    timerState    : HomeViewModel.TimerState?,
    recentlyLogged: Boolean = false,
    latestEntry   : MetricEntry? = null,
    onTimerTap    : () -> Unit = {},       // pause / resume when timer is active
    onTimerStart  : (Long?) -> Unit = {},  // start a fresh timer; null = stopwatch, non-null = countdown targetMs
    onTimerStop   : () -> Unit = {},       // log elapsed and stop
    onTimerCancel : () -> Unit = {},       // discard without logging
    onLongPress   : () -> Unit = {},
    onManualEntry : () -> Unit = {},
    modifier      : Modifier = Modifier,
) {
    val timerOptions = remember(metric.config) { parseTimerOptions(metric.config) }

    val isRunning   = timerState?.isRunning == true
    val hasTimer    = timerState != null
    val elapsedMs   = timerState?.elapsedMs ?: 0L
    val targetMs    = timerState?.targetMs
    val isCountdown = targetMs != null

    // Preset chip row — shown when the user taps an idle multi-option panel.
    // Auto-hides when a timer starts (hasTimer becomes true).
    var showPresets by remember { mutableStateOf(false) }

    // Background colour:
    //  running         → complete colour
    //  paused          → dimmed halfway between incomplete and complete
    //  recently logged → brief flash of complete colour, then fades
    //  idle            → incomplete colour
    val bgColor by animateColorAsState(
        targetValue = when {
            recentlyLogged -> metric.completeColor()
            isRunning      -> metric.completeColor()
            hasTimer       -> colorLerp(metric.incompleteColor(), metric.completeColor(), 0.40f)
            else           -> metric.incompleteColor()
        },
        animationSpec = tween(if (recentlyLogged && !isRunning && !hasTimer) 2500 else 300),
        label = "timer_bg",
    )
    val contentColor = contrastingContentColor(bgColor)

    // Display seconds: remaining for countdown, elapsed for stopwatch
    val displaySecs: Long = when {
        isCountdown -> ((targetMs!! - elapsedMs).coerceAtLeast(0L)) / 1000L
        else        -> elapsedMs / 1000L
    }

    // Whether to persist the last logged value when the timer is idle
    val showValue = remember(metric.config) {
        try { JSONObject(metric.config ?: "{}").optBoolean("showValue", true) }
        catch (_: Exception) { true }
    }
    val latestSecs: Long? = latestEntry?.let { it.valueNumeric?.toLong() ?: it.valueInt }
    val displayText = when {
        hasTimer                                             -> timerFormatSecs(displaySecs)
        latestSecs != null && (recentlyLogged || showValue) -> timerFormatSecs(latestSecs)
        else                                                 -> "--:--"
    }

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = bgColor,
        modifier = modifier
            .fillMaxSize()
            .panelGestures(key = metric.id) { event ->
                when (event) {
                    is PanelGestureEvent.Tap -> when {
                        showPresets && !hasTimer -> showPresets = false
                        hasTimer                 -> onTimerTap()
                        timerOptions.size > 1    -> showPresets = true
                        else                     -> onTimerStart(timerOptions.firstOrNull()?.targetMs)
                    }
                    is PanelGestureEvent.EditMode -> onLongPress()
                    else -> Unit
                }
            },
    ) {
        Box(Modifier.fillMaxSize()) {

            // ── Countdown progress arc ────────────────────────────────────
            if (isCountdown && targetMs!! > 0L) {
                val progress = (elapsedMs.toFloat() / targetMs.toFloat()).coerceIn(0f, 1f)
                Canvas(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                    val strokePx = 5.dp.toPx()
                    val inset    = strokePx / 2f
                    val arcSize  = Size(size.width - strokePx, size.height - strokePx)
                    val topLeft  = Offset(inset, inset)
                    drawArc(
                        color      = contentColor.copy(alpha = 0.18f),
                        startAngle = -90f, sweepAngle = 360f, useCenter = false,
                        topLeft = topLeft, size = arcSize,
                        style   = Stroke(strokePx, cap = StrokeCap.Round),
                    )
                    if (progress > 0f) {
                        drawArc(
                            color      = contentColor.copy(alpha = 0.85f),
                            startAngle = -90f, sweepAngle = 360f * progress, useCenter = false,
                            topLeft = topLeft, size = arcSize,
                            style   = Stroke(strokePx, cap = StrokeCap.Round),
                        )
                    }
                }
            }

            // ── Content (padded inner Box) ────────────────────────────────
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            ) {
                // Time display — centred in the panel
                Text(
                    text     = displayText,
                    style    = MaterialTheme.typography.headlineMedium,
                    color    = contentColor,
                    modifier = Modifier.align(Alignment.Center),
                )

                // Pencil icon (top-right) — manual entry
                IconButton(
                    onClick  = onManualEntry,
                    modifier = Modifier.align(Alignment.TopEnd).size(32.dp),
                ) {
                    Icon(
                        imageVector        = Icons.Outlined.Edit,
                        contentDescription = "Manual entry",
                        tint               = contentColor.copy(alpha = 0.70f),
                        modifier           = Modifier.size(16.dp),
                    )
                }

                // ── Bottom section ────────────────────────────────────────
                Box(modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
                    if (showPresets && !hasTimer) {
                        // Preset picker — scrollable chip row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                // Consume DOWN so panelGestures on the Surface does not also fire Tap
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false).consume()
                                    }
                                },
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            timerOptions.forEach { option ->
                                FilterChip(
                                    selected = false,
                                    onClick  = {
                                        showPresets = false
                                        onTimerStart(option.targetMs)
                                    },
                                    label   = {
                                        Text(
                                            option.label,
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    },
                                    colors  = FilterChipDefaults.filterChipColors(
                                        containerColor         = contentColor.copy(alpha = 0.15f),
                                        labelColor             = contentColor,
                                        selectedContainerColor = contentColor.copy(alpha = 0.30f),
                                    ),
                                    border  = FilterChipDefaults.filterChipBorder(
                                        enabled             = true,
                                        selected            = false,
                                        borderColor         = contentColor.copy(alpha = 0.30f),
                                        selectedBorderColor = contentColor.copy(alpha = 0.30f),
                                    ),
                                )
                            }
                        }
                    } else {
                        // Label row: metric name + hint (idle) or stop/discard controls (active)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .let { m ->
                                    // Consume DOWN on controls row so parent Surface tap does not also fire
                                    if (hasTimer) m.pointerInput(Unit) {
                                        awaitEachGesture {
                                            awaitFirstDown(requireUnconsumed = false).consume()
                                        }
                                    } else m
                                },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment     = Alignment.CenterVertically,
                        ) {
                            Text(
                                text     = metric.label(),
                                style    = MaterialTheme.typography.bodySmall,
                                color    = contentColor.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (hasTimer) {
                                // Stop/discard controls — small icon buttons inline with label
                                Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                                    IconButton(
                                        onClick  = onTimerCancel,
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector        = Icons.Outlined.Close,
                                            contentDescription = "Discard",
                                            tint               = contentColor.copy(alpha = 0.60f),
                                            modifier           = Modifier.size(14.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick  = onTimerStop,
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector        = Icons.Outlined.Check,
                                            contentDescription = "Save",
                                            tint               = contentColor,
                                            modifier           = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            } else {
                                val hint = when {
                                    timerOptions.size > 1                        -> "Tap to choose"
                                    timerOptions.firstOrNull()?.targetMs != null -> timerOptions[0].label
                                    else                                         -> "Tap to start"
                                }
                                Text(
                                    text  = hint,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = contentColor.copy(alpha = 0.50f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun timerFormatSecs(secs: Long): String {
    val h = secs / 3600
    val m = (secs % 3600) / 60
    val s = secs % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s)
           else "%02d:%02d".format(m, s)
}

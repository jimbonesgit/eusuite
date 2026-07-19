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
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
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
 * Layout: metric label always at the top; time display centred; discard/save
 * buttons span the full bottom width when a timer is active.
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
                // Metric label — always at the top so context is never lost
                Text(
                    text     = metric.label(),
                    style    = MaterialTheme.typography.bodySmall,
                    color    = contentColor.copy(alpha = 0.7f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.TopStart).fillMaxWidth(),
                )

                // Time display + state icon — centred in the panel.
                // Icon alpha signals state without text: low = idle (tap hint),
                // medium = paused (tap to resume), high = running (tap to pause).
                Row(
                    modifier            = Modifier.align(Alignment.Center),
                    verticalAlignment   = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val stateIcon  = if (isRunning) Icons.Filled.Pause else Icons.Filled.PlayArrow
                    val iconAlpha  = when {
                        isRunning -> 0.85f
                        hasTimer  -> 0.70f
                        else      -> 0.35f
                    }
                    Icon(
                        imageVector        = stateIcon,
                        contentDescription = null,
                        tint               = contentColor.copy(alpha = iconAlpha),
                        modifier           = Modifier.size(16.dp),
                    )
                    Text(
                        text  = displayText,
                        style = MaterialTheme.typography.headlineMedium,
                        color = contentColor,
                    )
                }

                // ── Bottom section ────────────────────────────────────────
                Box(modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
                    when {
                        showPresets && !hasTimer -> {
                            // Preset picker — scrollable chip row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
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
                        }
                        hasTimer -> {
                            // Full-width discard / save row — large tap targets
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pointerInput(Unit) {
                                        awaitEachGesture {
                                            awaitFirstDown(requireUnconsumed = false).consume()
                                        }
                                    },
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment     = Alignment.CenterVertically,
                            ) {
                                IconButton(
                                    onClick  = onTimerCancel,
                                    modifier = Modifier.size(44.dp),
                                ) {
                                    Icon(
                                        imageVector        = Icons.Outlined.Close,
                                        contentDescription = "Discard",
                                        tint               = contentColor.copy(alpha = 0.65f),
                                        modifier           = Modifier.size(22.dp),
                                    )
                                }
                                IconButton(
                                    onClick  = onTimerStop,
                                    modifier = Modifier.size(44.dp),
                                ) {
                                    Icon(
                                        imageVector        = Icons.Outlined.Check,
                                        contentDescription = "Save",
                                        tint               = contentColor,
                                        modifier           = Modifier.size(22.dp),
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

private fun timerFormatSecs(secs: Long): String {
    val h = secs / 3600
    val m = (secs % 3600) / 60
    val s = secs % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s)
           else "%02d:%02d".format(m, s)
}

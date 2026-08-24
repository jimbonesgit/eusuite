package com.eumeter.app.ui.components.panel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp as colorLerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.app.data.time.formatDurationSecs
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.ui.gesture.PanelGestureEvent
import com.eumeter.app.ui.gesture.panelGestures
import com.eumeter.app.ui.screens.home.HomeViewModel
import com.eumeter.app.ui.util.completeColor
import com.eumeter.app.ui.util.contrastingContentColor
import com.eumeter.app.ui.util.countdownEnabled
import com.eumeter.app.ui.util.incompleteColor
import com.eumeter.app.ui.util.label
import com.eumeter.app.ui.util.parseCaptureOptions

/**
 * Panel for DURATION metrics.
 *
 * Design rules (small panels are the norm, not the exception):
 *  - One vertical, scrollable column — content never overlaps; anything that
 *    doesn't fit is reachable by scrolling inside the panel.
 *  - Every way to capture is a VISIBLE chip, so what a tap will start is never
 *    a mystery: configured presets, custom countdown, and typed entry.
 *  - A run in progress shows explicit controls (discard / pause-resume / save)
 *    and never hides the accumulated context line.
 *  - Tap on a running panel = pause/resume; double-tap = data view;
 *    long-press = edit mode.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimerPanelContent(
    metric        : Metric,
    timerState    : HomeViewModel.TimerState?,
    recentlyLogged: Boolean = false,
    latestEntry   : MetricEntry? = null,
    periodTotal   : Double? = null,
    onTimerTap    : () -> Unit = {},       // pause / resume when a run is active
    onTimerStart  : (Long?) -> Unit = {},  // null = stopwatch, non-null = countdown targetMs
    onTimerStop   : () -> Unit = {},       // log elapsed and stop
    onTimerCancel : () -> Unit = {},       // discard without logging
    onLongPress   : () -> Unit = {},
    onLogDuration : (secs: Long) -> Unit = {},  // typed entry — log a duration directly
    onViewData    : () -> Unit = {},
    modifier      : Modifier = Modifier,
) {
    val captureOptions = remember(metric.config) { parseCaptureOptions(metric.config) }
    val customAllowed  = remember(metric.config) { countdownEnabled(metric.config) }

    val isRunning   = timerState?.isRunning == true
    val hasTimer    = timerState != null
    val elapsedMs   = timerState?.elapsedMs ?: 0L
    val targetMs    = timerState?.targetMs
    val isCountdown = targetMs != null

    var showCustom by remember { mutableStateOf(false) }
    var showTypeIn by remember { mutableStateOf(false) }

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

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = bgColor,
        modifier = modifier
            .fillMaxSize()
            .panelGestures(key = metric.id) { event ->
                when (event) {
                    is PanelGestureEvent.Tap       -> if (hasTimer) onTimerTap()
                    is PanelGestureEvent.DoubleTap -> onViewData()
                    is PanelGestureEvent.EditMode  -> onLongPress()
                    else                           -> Unit
                }
            },
    ) {
      androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        // Small panels get a tightened layout so the essentials FIT without
        // scrolling; whatever still overflows scrolls, with fade edges making
        // the scrollability visible instead of content just vanishing.
        val compact = maxHeight < 120.dp
        val scroll  = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(if (compact) 6.dp else 8.dp),
        ) {
            Text(
                text     = metric.label(),
                style    = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                color    = contentColor.copy(alpha = 0.7f),
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(if (compact) 3.dp else 6.dp))

            if (hasTimer) {
                // ── Active run ────────────────────────────────────────────
                val displaySecs =
                    if (isCountdown) ((targetMs!! - elapsedMs).coerceAtLeast(0L)) / 1000L
                    else elapsedMs / 1000L
                Row(
                    modifier              = Modifier.fillMaxWidth(),
                    verticalAlignment     = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                ) {
                    Icon(
                        imageVector        = if (isRunning) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint               = contentColor.copy(alpha = if (isRunning) 0.85f else 0.6f),
                        modifier           = Modifier.size(15.dp),
                    )
                    Text(
                        text  = formatDurationSecs(displaySecs),
                        style = if (compact) MaterialTheme.typography.titleMedium
                                else MaterialTheme.typography.headlineSmall,
                        color = contentColor,
                    )
                    // Compact: fold the countdown target into the same row so
                    // time + controls always fit on screen together.
                    if (compact && isCountdown) {
                        Text(
                            text  = "/${formatDurationSecs(targetMs!! / 1000L)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor.copy(alpha = 0.55f),
                        )
                    }
                }
                if (!compact && isCountdown) {
                    Text(
                        text     = "of ${formatDurationSecs(targetMs!! / 1000L)}" +
                                   (if (!isRunning) " · paused" else ""),
                        style    = MaterialTheme.typography.labelSmall,
                        color    = contentColor.copy(alpha = 0.55f),
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                } else if (!compact && !isRunning) {
                    Text(
                        text     = "paused — tap to resume",
                        style    = MaterialTheme.typography.labelSmall,
                        color    = contentColor.copy(alpha = 0.55f),
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }
                Spacer(Modifier.height(if (compact) 2.dp else 4.dp))
                // Explicit controls: discard / pause-resume / save.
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
                    val btn = if (compact) 30.dp else 38.dp
                    val ico = if (compact) 16.dp else 19.dp
                    IconButton(onClick = onTimerCancel, modifier = Modifier.size(btn)) {
                        Icon(
                            Icons.Outlined.Close, contentDescription = "Discard",
                            tint = contentColor.copy(alpha = 0.6f), modifier = Modifier.size(ico),
                        )
                    }
                    IconButton(onClick = onTimerTap, modifier = Modifier.size(btn)) {
                        Icon(
                            imageVector        = if (isRunning) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isRunning) "Pause" else "Resume",
                            tint               = contentColor,
                            modifier           = Modifier.size(if (compact) 18.dp else 21.dp),
                        )
                    }
                    IconButton(onClick = onTimerStop, modifier = Modifier.size(btn)) {
                        Icon(
                            Icons.Outlined.Check, contentDescription = "Save",
                            tint = contentColor, modifier = Modifier.size(ico),
                        )
                    }
                }
            } else {
                // ── Idle: every capture option, visible and labelled ──────
                FlowRow(
                    modifier              = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement   = Arrangement.spacedBy(5.dp),
                ) {
                    captureOptions.forEach { option ->
                        CaptureChip(
                            label        = if (option.targetMs == null) "▶ stopwatch" else "▶ ${option.label}",
                            contentColor = contentColor,
                            onClick      = { onTimerStart(option.targetMs) },
                        )
                    }
                    if (customAllowed) {
                        CaptureChip(
                            label        = "▶ custom…",
                            contentColor = contentColor,
                            onClick      = { showCustom = true },
                        )
                    }
                    CaptureChip(
                        label        = "＋ type in…",
                        contentColor = contentColor,
                        onClick      = { showTypeIn = true },
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // ── Context line — always present, run or no run ──────────────
            val lastSecs   = latestEntry?.let { it.valueInt ?: it.valueNumeric?.toLong() }
            val totalSecs  = periodTotal?.toLong()?.takeIf { it > 0L }
            val contextText = buildList {
                totalSecs?.let { add("period ${formatDurationSecs(it)}") }
                lastSecs?.let { add("last ${formatDurationSecs(it)}") }
            }.joinToString(" · ")
            if (contextText.isNotEmpty()) {
                Text(
                    text     = contextText,
                    style    = MaterialTheme.typography.labelSmall,
                    color    = contentColor.copy(alpha = 0.5f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // ── Fade edges: visible proof there's more to scroll to ───────────
        if (scroll.canScrollForward) {
            androidx.compose.foundation.layout.Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(16.dp)
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            0f to androidx.compose.ui.graphics.Color.Transparent,
                            1f to bgColor,
                        ),
                    ),
            )
        }
        if (scroll.canScrollBackward) {
            androidx.compose.foundation.layout.Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(12.dp)
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            0f to bgColor,
                            1f to androidx.compose.ui.graphics.Color.Transparent,
                        ),
                    ),
            )
        }
      }
    }

    if (showTypeIn) {
        TypeInDurationDialog(
            onDismiss = { showTypeIn = false },
            onLog     = { secs ->
                showTypeIn = false
                onLogDuration(secs)
            },
        )
    }
    if (showCustom) {
        CustomDurationDialog(
            onDismiss = { showCustom = false },
            onStart   = { target ->
                showCustom = false
                onTimerStart(target)
            },
        )
    }
}

/** Small, quiet, always-visible capture chip — consumes its own taps so the
 *  panel gesture machine never competes with it. */
@Composable
private fun CaptureChip(
    label       : String,
    contentColor: Color,
    onClick     : () -> Unit,
) {
    Surface(
        shape   = MaterialTheme.shapes.small,
        color   = contentColor.copy(alpha = 0.13f),
        onClick = onClick,
    ) {
        Text(
            text     = label,
            style    = MaterialTheme.typography.labelSmall,
            color    = contentColor.copy(alpha = 0.9f),
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun CustomDurationDialog(
    onDismiss: () -> Unit,
    onStart  : (targetMs: Long) -> Unit,
) = DurationInputDialog(
    title        = "Countdown length",
    confirmLabel = "Start",
    onDismiss    = onDismiss,
    onConfirm    = { secs -> onStart(secs * 1000L) },
)

@Composable
private fun TypeInDurationDialog(
    onDismiss: () -> Unit,
    onLog    : (secs: Long) -> Unit,
) = DurationInputDialog(
    title        = "Log a duration",
    confirmLabel = "Log",
    onDismiss    = onDismiss,
    onConfirm    = onLog,
)

/**
 * One duration input for everything: a single value in whichever unit the
 * user prefers — seconds, minutes, or hours — with a live preview of the
 * resulting time. No forced hours+minutes split.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun DurationInputDialog(
    title       : String,
    confirmLabel: String,
    onDismiss   : () -> Unit,
    onConfirm   : (secs: Long) -> Unit,
) {
    var valueText by remember { mutableStateOf("") }
    var unit      by remember { mutableStateOf("min") }
    val secs: Long? = valueText.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }?.let {
        when (unit) {
            "sec" -> it
            "hr"  -> it * 3600.0
            else  -> it * 60.0
        }.toLong()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title            = { Text(title) },
        text             = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                OutlinedTextField(
                    value           = valueText,
                    onValueChange   = { valueText = it },
                    singleLine      = true,
                    textStyle       = MaterialTheme.typography.headlineSmall.copy(
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    ),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier        = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("sec" to "sec", "min" to "min", "hr" to "hr").forEachIndexed { i, (v, lbl) ->
                        SegmentedButton(
                            selected = unit == v,
                            onClick  = { unit = v },
                            shape    = SegmentedButtonDefaults.itemShape(index = i, count = 3),
                            label    = { Text(lbl) },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text  = secs?.let { "= ${formatDurationSecs(it)}" } ?: " ",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = if (secs != null) 1f else 0f),
                )
            }
        },
        confirmButton    = {
            TextButton(
                enabled = secs != null,
                onClick = { secs?.let(onConfirm) },
            ) { Text(confirmLabel) }
        },
        dismissButton    = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

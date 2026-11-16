package com.eumeter.ui.panel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.panelGestures
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.time.LocalTimerHost
import com.eumeter.ui.time.TIMER_MODE_COUNTDOWN
import com.eumeter.ui.time.TIMER_MODE_STOPWATCH
import com.eumeter.ui.time.TimerHost
import com.eumeter.ui.time.TimerRun
import com.eumeter.ui.time.configWithTimer
import com.eumeter.ui.time.configWithTimerLink
import com.eumeter.ui.time.configWithTimerPresets
import com.eumeter.ui.time.formatTimerClock
import com.eumeter.ui.time.formatTimerWords
import com.eumeter.ui.time.isAutoTimerName
import com.eumeter.ui.time.parseTimerLength
import com.eumeter.ui.time.timerLink
import com.eumeter.ui.time.timerMode
import com.eumeter.ui.time.timerPresets
import com.eumeter.ui.time.timerSecs
import com.eumeter.ui.util.completeColor
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.util.incompleteColor
import com.eumeter.ui.util.label
import kotlinx.coroutines.delay

/**
 * Panel for TIMER metrics — a countdown or a stopwatch — built on the
 * alarm panel's rules (Jim, 2026-11-14: "like an alarm, should be able to
 * quickly change the time and start it, with what's last on starting
 * immediately when tapped in the right place").
 *
 * The face is an ICON and a TIME at every size, down to the phone's 1-row
 * tile. Two tap targets, no modes:
 *  - a tap ANYWHERE BUT THE TIME is the switch: idle → start the last
 *    length; running → pause; paused → resume; finished → off;
 *  - a tap ON THE TIME opens the timer's own sheet: change the length and
 *    start, keep lengths for one-tap starts, switch countdown/stopwatch,
 *    choose where the run is logged, and — while one runs — stop, discard
 *    or add time.
 * A hold is edit mode and a double tap the data view, as on every panel.
 */
@Composable
fun TimerPanelContent(
    metric        : PanelMetric,
    displayConfig : String = "{}",
    recentlyLogged: Boolean = false,
    latestEntry   : PanelEntry? = null,
    onLongPress   : () -> Unit = {},
    onViewData    : () -> Unit = {},
    modifier      : Modifier = Modifier,
) {
    val host = LocalTimerHost.current
    val run = host?.runs?.get(metric.id)
    val mode = remember(metric.config) { timerMode(metric.config) }
    val lengthSecs = remember(metric.config) { timerSecs(metric.config) }
    val autoNamed = remember(metric.name) { isAutoTimerName(metric.name) }
    var sheet by remember { mutableStateOf(false) }

    // Second-grain only while something is moving; an idle face has nothing
    // to repaint.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val moving = run != null
    LaunchedEffect(moving, run?.isRunning) {
        now = System.currentTimeMillis()
        while (moving) {
            delay(if (run?.isRunning == true || run?.isFinished == true) 500L else 5_000L)
            now = System.currentTimeMillis()
        }
    }

    val bgColor by animateColorAsState(
        targetValue   = if (run != null || recentlyLogged) metric.completeColor() else metric.incompleteColor(),
        animationSpec = tween(if (recentlyLogged && run == null) 2500 else 300),
        label         = "timer_bg",
    )
    val contentColor = contrastingContentColor(bgColor)

    // Where the tap landed — the alarm panel's way: the down is noted on the
    // Initial pass and compared with the time text's bounds, so the gesture
    // machine (double tap, hold, right-click) stays whole.
    var panelCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var chipBounds  by remember { mutableStateOf<Rect?>(null) }
    var lastDown    by remember { mutableStateOf(Offset.Unspecified) }

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = bgColor,
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { panelCoords = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    lastDown = down.position
                }
            }
            .panelGestures(key = metric.id) { event ->
                when (event) {
                    is PanelGestureEvent.Tap -> {
                        val onChip = lastDown.isSpecified && chipBounds?.contains(lastDown) == true
                        when {
                            host == null -> Unit
                            // A finished countdown is ringing: every tap is Off.
                            run?.isFinished == true -> host.stop(metric.id)
                            onChip -> sheet = true
                            run == null -> host.start(
                                metric.id,
                                if (mode == TIMER_MODE_STOPWATCH) null else lengthSecs * 1000L,
                                null,
                            )
                            run.isRunning -> host.pause(metric.id)
                            else -> host.resume(metric.id)
                        }
                    }
                    is PanelGestureEvent.EditMode  -> onLongPress()
                    is PanelGestureEvent.DoubleTap -> onViewData()
                    else                           -> Unit
                }
            },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // The alarm panel's three sizes: the phone's 1-row tile holds the
            // icon and the time and nothing else.
            val tiny = maxHeight < 60.dp
            val compact = tiny || maxHeight < 100.dp || maxWidth < 110.dp
            val pad = if (tiny) 2.dp else if (compact) 6.dp else 8.dp
            Box(Modifier.fillMaxSize().padding(pad)) {
                if (!autoNamed && !tiny) PanelName(
                    text          = metric.label(),
                    style         = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                    displayConfig = displayConfig,
                    color         = contentColor.copy(alpha = 0.7f),
                    maxLines      = if (compact) 1 else 2,
                    modifier      = Modifier.align(Alignment.TopStart).fillMaxWidth(),
                )

                Column(
                    modifier            = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val shownSecs = when {
                        run == null -> if (mode == TIMER_MODE_STOPWATCH) 0L else lengthSecs
                        run.isFinished -> 0L
                        // A countdown shows what is LEFT, rounded up so it
                        // reads 10:00 at the start and 0:01 in its last second.
                        run.isCountdown -> ((run.remainingMs(now) ?: 0L) + 999L) / 1000L
                        else -> run.elapsedMs(now) / 1000L
                    }
                    Row(
                        verticalAlignment     = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
                    ) {
                        Icon(
                            imageVector = when {
                                run?.isFinished == true -> Icons.Outlined.NotificationsActive
                                run != null && !run.isRunning -> Icons.Filled.PlayArrow
                                run != null -> Icons.Filled.Pause
                                mode == TIMER_MODE_STOPWATCH -> Icons.Outlined.Timer
                                else -> Icons.Outlined.HourglassEmpty
                            },
                            contentDescription = when {
                                run?.isFinished == true -> "Finished — tap to turn off"
                                run != null && !run.isRunning -> "Paused — tap to resume"
                                run != null -> "Running — tap to pause"
                                else -> "Tap to start"
                            },
                            tint     = contentColor.copy(alpha = if (run != null) 0.9f else 0.6f),
                            modifier = Modifier.size(if (compact) 16.dp else 20.dp),
                        )
                        Text(
                            text     = formatTimerClock(shownSecs),
                            style    = if (tiny) MaterialTheme.typography.titleSmall
                                       else if (compact) MaterialTheme.typography.titleMedium
                                       else MaterialTheme.typography.titleLarge,
                            color    = contentColor.copy(alpha = if (run == null || run.isRunning || run.isFinished) 1f else 0.7f),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .onGloballyPositioned { c ->
                                    panelCoords?.let { p -> chipBounds = p.localBoundingBoxOf(c, clipBounds = false) }
                                }
                                .background(
                                    color = contentColor.copy(alpha = if (run?.isFinished == true) 0f else 0.12f),
                                    shape = MaterialTheme.shapes.small,
                                )
                                .padding(
                                    horizontal = if (compact) 5.dp else 8.dp,
                                    vertical   = if (tiny) 0.dp else if (compact) 1.dp else 3.dp,
                                ),
                        )
                    }
                    if (!compact) {
                        val line = when {
                            run?.isFinished == true -> "done"
                            run != null && !run.isRunning -> "paused"
                            run != null && run.isCountdown -> "of ${formatTimerClock((run.targetMs ?: 0L) / 1000L)}"
                            else -> null
                        }
                        if (line != null) Text(
                            text  = line,
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor.copy(alpha = 0.7f),
                        )
                    }
                }

                if (run?.isFinished == true && !tiny) {
                    // RINGING: the alarm panel's one unmistakable red OFF.
                    // (Every tap on a finished timer is Off as well — the
                    // 1-row tile has no room for a button.) The press is
                    // kept from the panel's own gesture machine, which
                    // would read it as a second tap and start a new run.
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .pointerInput(Unit) {
                                awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() }
                            },
                    ) {
                        Button(
                            onClick = { host?.stop(metric.id) },
                            colors  = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor   = MaterialTheme.colorScheme.onError,
                            ),
                            shape   = MaterialTheme.shapes.medium,
                            contentPadding = if (compact) androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                             else ButtonDefaults.ContentPadding,
                            modifier = Modifier.fillMaxWidth().heightIn(min = if (compact) 28.dp else 40.dp),
                        ) {
                            Text("OFF", style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleSmall)
                        }
                    }
                } else if (!compact) {
                    // Bottom line: where this run (or the next) is logged,
                    // else the last run, quietly.
                    val linkKey = run?.link ?: timerLink(metric.config)
                    val linkName = linkKey?.takeIf { it.isNotBlank() }
                        ?.let { k -> host?.linkTargets?.firstOrNull { it.key == k }?.name }
                    val lastSecs = latestEntry?.let { it.valueInt ?: it.valueNumeric?.toLong() }
                    val bottom = when {
                        linkName != null -> "→ $linkName"
                        run == null && lastSecs != null -> "last ${formatTimerClock(lastSecs)}"
                        else -> null
                    }
                    if (bottom != null) Text(
                        text     = bottom,
                        style    = MaterialTheme.typography.labelSmall,
                        color    = contentColor.copy(alpha = 0.5f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.BottomStart),
                    )
                }
            }
        }
    }

    if (sheet && host != null) TimerSheet(
        metric    = metric,
        host      = host,
        run       = run,
        now       = now,
        onDismiss = { sheet = false },
    )
}

/**
 * THE TIMER'S SHEET — what a tap on the time opens. Idle, it is the quick
 * set: a length, Start, the kept lengths as one-tap chips, and behind More
 * the stopwatch switch and where runs are logged. With a run in flight it
 * is that run's controls.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TimerSheet(
    metric   : PanelMetric,
    host     : TimerHost,
    run      : TimerRun?,
    now      : Long,
    onDismiss: () -> Unit,
) {
    val config = metric.config
    val presets = remember(config) { timerPresets(config) }
    val permanent = remember(config) { timerLink(config) }
    var mode by remember(config) { mutableStateOf(timerMode(config)) }
    var lengthText by remember(config) { mutableStateOf(formatTimerClock(timerSecs(config))) }
    val lengthSecs = parseTimerLength(lengthText)
    var more by remember { mutableStateOf(false) }

    // Where the next run goes: starts on the permanent link.
    var link by remember(config, run == null) { mutableStateOf(run?.link ?: permanent) }
    var everyTime by remember(config) { mutableStateOf(permanent != null) }

    fun save(): String {
        var c = configWithTimer(config, mode, lengthSecs ?: timerSecs(config))
        c = configWithTimerLink(c, if (everyTime) link?.takeIf { it.isNotBlank() } else null)
        if (c != config) host.saveConfig(metric.id, c)
        return c
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (isAutoTimerName(metric.name)) (if (mode == TIMER_MODE_STOPWATCH) "Stopwatch" else "Timer")
                else metric.label(),
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (run != null) {
                    val secs = when {
                        run.isFinished -> 0L
                        run.isCountdown -> ((run.remainingMs(now) ?: 0L) + 999L) / 1000L
                        else -> run.elapsedMs(now) / 1000L
                    }
                    Text(formatTimerClock(secs), style = MaterialTheme.typography.displaySmall)
                    Text(
                        when {
                            run.isFinished -> "finished"
                            !run.isRunning -> "paused"
                            run.isCountdown -> "of ${formatTimerClock((run.targetMs ?: 0L) / 1000L)}"
                            else -> "stopwatch"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    if (!run.isFinished) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                if (run.isRunning) host.pause(metric.id) else host.resume(metric.id)
                            }) {
                                Icon(
                                    if (run.isRunning) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = null, modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.size(6.dp))
                                Text(if (run.isRunning) "Pause" else "Resume")
                            }
                            if (run.isCountdown) OutlinedButton(onClick = { host.extend(metric.id, 60_000L) }) {
                                Text("+1 min")
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Button(
                        onClick  = { host.stop(metric.id); onDismiss() },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(
                            when {
                                run.isFinished -> "Off"
                                run.isCountdown -> "Stop and record"
                                else -> "Stop and record ${formatTimerClock(secs)}"
                            },
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    LinkRow(
                        host = host, link = link,
                        label = "Also log this run to",
                        onPick = { k -> link = k; host.setRunLink(metric.id, k ?: "") },
                    )
                } else {
                    if (mode == TIMER_MODE_COUNTDOWN) {
                        OutlinedTextField(
                            value         = lengthText,
                            onValueChange = { lengthText = it },
                            singleLine    = true,
                            label         = { Text("Length") },
                            supportingText = {
                                Text(
                                    lengthSecs?.let { formatTimerWords(it) }
                                        ?: "minutes, or 1:30, 90s, 2h",
                                )
                            },
                            textStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center),
                            modifier  = Modifier.fillMaxWidth(),
                        )
                        if (presets.isNotEmpty() || lengthSecs != null) {
                            Spacer(Modifier.height(4.dp))
                            FlowRow(
                                modifier              = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                presets.forEach { p ->
                                    InputChip(
                                        selected = false,
                                        // A kept length starts at once.
                                        onClick  = {
                                            val c = configWithTimer(config, TIMER_MODE_COUNTDOWN, p)
                                            if (c != config) host.saveConfig(metric.id, c)
                                            host.start(metric.id, p * 1000L, if (everyTime) null else (link ?: ""))
                                            onDismiss()
                                        },
                                        label = { Text(formatTimerWords(p)) },
                                        trailingIcon = {
                                            Icon(
                                                Icons.Outlined.Close,
                                                contentDescription = "Forget ${formatTimerWords(p)}",
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .pointerInput(p) {
                                                        awaitEachGesture {
                                                            awaitFirstDown().consume()
                                                            host.saveConfig(
                                                                metric.id,
                                                                configWithTimerPresets(config, presets - p),
                                                            )
                                                        }
                                                    },
                                            )
                                        },
                                    )
                                }
                                if (lengthSecs != null && lengthSecs !in presets) {
                                    TextButton(onClick = {
                                        host.saveConfig(
                                            metric.id,
                                            configWithTimerPresets(
                                                configWithTimer(config, mode, lengthSecs), presets + lengthSecs,
                                            ),
                                        )
                                    }) { Text("Keep ${formatTimerWords(lengthSecs)}") }
                                }
                            }
                        }
                    } else {
                        Text(
                            "Counts up from zero until you stop it.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    if (!more && permanent == null && mode == TIMER_MODE_COUNTDOWN) {
                        TextButton(onClick = { more = true }, modifier = Modifier.align(Alignment.Start)) {
                            Text("More")
                        }
                    } else {
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            listOf(TIMER_MODE_COUNTDOWN to "Countdown", TIMER_MODE_STOPWATCH to "Stopwatch")
                                .forEachIndexed { i, (v, lbl) ->
                                    SegmentedButton(
                                        selected = mode == v,
                                        onClick  = { mode = v },
                                        shape    = SegmentedButtonDefaults.itemShape(index = i, count = 2),
                                        label    = { Text(lbl) },
                                    )
                                }
                        }
                        Spacer(Modifier.height(4.dp))
                        LinkRow(host = host, link = link, label = "Also log runs to", onPick = { k ->
                            link = k
                            if (k == null) everyTime = false
                        })
                        if (!link.isNullOrBlank()) Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                "Every run, not just the next",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(checked = everyTime, onCheckedChange = { everyTime = it })
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (run == null) TextButton(
                enabled = mode == TIMER_MODE_STOPWATCH || lengthSecs != null,
                onClick = {
                    save()
                    host.start(
                        metric.id,
                        if (mode == TIMER_MODE_STOPWATCH) null else (lengthSecs ?: timerSecs(config)) * 1000L,
                        // null = follow the permanent link just saved; a
                        // one-run choice rides on the run itself.
                        if (everyTime) null else (link ?: ""),
                    )
                    onDismiss()
                },
            ) { Text("Start") }
            else TextButton(onClick = onDismiss) { Text("Close") }
        },
        dismissButton = {
            if (run == null) TextButton(
                enabled = mode == TIMER_MODE_STOPWATCH || lengthSecs != null,
                onClick = { save(); onDismiss() },
            ) { Text("Set") }
            else TextButton(onClick = { host.discard(metric.id); onDismiss() }) { Text("Discard") }
        },
    )
}

/** "Also log … to  [Nothing ▾]" — the duration metrics, in home order. */
@Composable
private fun LinkRow(
    host  : TimerHost,
    link  : String?,
    label : String,
    onPick: (String?) -> Unit,
) {
    if (host.linkTargets.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    val name = link?.takeIf { it.isNotBlank() }
        ?.let { k -> host.linkTargets.firstOrNull { it.key == k }?.name }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Box {
            TextButton(onClick = { open = true }) {
                Text(name ?: "Nothing", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text("Nothing") }, onClick = { open = false; onPick(null) })
                host.linkTargets.forEach { t ->
                    DropdownMenuItem(text = { Text(t.name) }, onClick = { open = false; onPick(t.key) })
                }
            }
        }
    }
}

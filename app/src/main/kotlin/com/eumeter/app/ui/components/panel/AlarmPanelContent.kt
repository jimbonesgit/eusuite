package com.eumeter.app.ui.components.panel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.app.data.time.AlarmEngine
import com.eumeter.app.data.time.alarmMessage
import com.eumeter.app.data.time.alarmSnoozeMinutes
import com.eumeter.app.data.time.alarmsOn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Surface as M3Surface
import com.eumeter.app.data.time.formatDurationSecs
import com.eumeter.app.data.time.nextAlarmAt
import com.eumeter.app.data.time.parseAlarmSpecs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.ui.gesture.PanelGestureEvent
import com.eumeter.app.ui.gesture.panelGestures
import com.eumeter.app.ui.util.completeColor
import com.eumeter.app.ui.util.contrastingContentColor
import com.eumeter.app.ui.util.incompleteColor
import com.eumeter.app.ui.util.label
import kotlinx.coroutines.delay

/**
 * Panel for alarm metrics: shows the next scheduled ring while idle, and
 * flips to the metric's complete colour when ringing — a tap anywhere on the
 * ringing panel logs the response (latency from ring to tap is the value).
 * The ✕ writes the ring off as missed instead; both sides of the event are
 * always recorded.
 */
@Composable
fun AlarmPanelContent(
    metric        : Metric,
    alarmRing     : AlarmEngine.PendingFire?,
    recentlyLogged: Boolean = false,
    latestEntry   : MetricEntry? = null,
    onRespond     : () -> Unit = {},
    onDismissMissed: () -> Unit = {},
    onSnooze      : (minutes: Int) -> Unit = {},
    onToggle      : () -> Unit = {},
    onLongPress   : () -> Unit = {},
    onViewData : () -> Unit = {},
    modifier      : Modifier = Modifier,
) {
    val specs   = remember(metric.config) { parseAlarmSpecs(metric.config) }
    val armed   = remember(metric.config) { alarmsOn(metric.config) }
    val message = remember(metric.config) { alarmMessage(metric.config) }
    val snoozes = remember(metric.config) { alarmSnoozeMinutes(metric.config) }
    val ringing = alarmRing != null

    // Minute-grain clock for the "next ring" line; second-grain while ringing
    // so the waiting counter visibly climbs.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(ringing) {
        while (true) {
            now = System.currentTimeMillis()
            delay(if (ringing) 1_000L else 30_000L)
        }
    }

    val bgColor by animateColorAsState(
        targetValue   = when {
            ringing || recentlyLogged -> metric.completeColor()
            !armed                    -> metric.incompleteColor().copy(alpha = 0.55f)
            else                      -> metric.incompleteColor()
        },
        animationSpec = tween(if (recentlyLogged && !ringing) 2500 else 300),
        label         = "alarm_bg",
    )
    val contentColor = contrastingContentColor(bgColor)

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = bgColor,
        modifier = modifier
            .fillMaxSize()
            .panelGestures(key = metric.id) { event ->
                when (event) {
                    is PanelGestureEvent.Tap      -> if (!ringing) onToggle()
                    is PanelGestureEvent.EditMode -> onLongPress()
                    is PanelGestureEvent.DoubleTap -> onViewData()
                    else                          -> Unit
                }
            },
    ) {
        Box(Modifier.fillMaxSize().padding(8.dp)) {
            Text(
                text     = metric.label(),
                style    = MaterialTheme.typography.bodySmall,
                color    = contentColor.copy(alpha = 0.7f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.TopStart).fillMaxWidth(),
            )

            Column(
                modifier            = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (ringing) {
                    val waitingSecs = ((now - alarmRing!!.firedAt) / 1000L).coerceAtLeast(0L)
                    Row(
                        verticalAlignment     = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector        = Icons.Outlined.Alarm,
                            contentDescription = null,
                            tint               = contentColor,
                            modifier           = Modifier.size(18.dp),
                        )
                        Text(
                            text  = formatDurationSecs(waitingSecs),
                            style = MaterialTheme.typography.headlineMedium,
                            color = contentColor,
                        )
                    }
                    Text(
                        text  = "rang ${alarmRing.timeLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.75f),
                    )
                    message?.let {
                        Text(
                            text      = it,
                            style     = MaterialTheme.typography.bodySmall,
                            color     = contentColor.copy(alpha = 0.9f),
                            maxLines  = 2,
                            overflow  = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    val next = remember(specs, now) { nextAlarmAt(specs, now) }
                    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }
                    Row(
                        verticalAlignment     = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector        = Icons.Outlined.Alarm,
                            contentDescription = null,
                            tint               = contentColor.copy(alpha = if (armed) 0.35f else 0.2f),
                            modifier           = Modifier.size(16.dp),
                        )
                        Text(
                            text  = when {
                                !armed       -> "off"
                                next != null -> timeFmt.format(Date(next.first))
                                else         -> "--:--"
                            },
                            style = MaterialTheme.typography.headlineMedium,
                            color = contentColor.copy(alpha = if (armed) 1f else 0.6f),
                        )
                    }
                    Text(
                        text  = when {
                            !armed && next != null -> "would ring " + timeFmt.format(Date(next.first)) + " · tap to arm"
                            !armed                 -> "tap to arm"
                            next != null           -> "rings in " + formatWait(next.first - now) + " · tap to switch off"
                            else                   -> "no alarm set"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.55f),
                    )
                }
            }

            // Ringing controls. Turning off = ONE unmistakable big red button;
            // snoozing = deliberately gentler chips beside it. The write-off-as-
            // missed ✕ hides in the corner so nothing gets confused for it.
            if (ringing) {
                IconButton(
                    onClick  = onDismissMissed,
                    modifier = Modifier.align(Alignment.TopEnd).size(32.dp),
                ) {
                    Icon(
                        imageVector        = Icons.Outlined.Close,
                        contentDescription = "Log as missed",
                        tint               = contentColor.copy(alpha = 0.45f),
                        modifier           = Modifier.size(16.dp),
                    )
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false).consume()
                            }
                        },
                ) {
                    if (snoozes.isNotEmpty()) {
                        Row(
                            modifier              = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        ) {
                            snoozes.take(3).forEach { mins ->
                                M3Surface(
                                    shape   = MaterialTheme.shapes.small,
                                    color   = contentColor.copy(alpha = 0.14f),
                                    onClick = { onSnooze(mins) },
                                ) {
                                    Text(
                                        text     = "snooze ${mins}m",
                                        style    = MaterialTheme.typography.labelSmall,
                                        color    = contentColor.copy(alpha = 0.85f),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    Button(
                        onClick  = onRespond,
                        colors   = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor   = MaterialTheme.colorScheme.onError,
                        ),
                        shape    = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
                    ) {
                        Text("OFF", style = MaterialTheme.typography.titleSmall)
                    }
                }
            } else {
                // Idle bottom line: the last response latency, quietly.
                val lastSecs = latestEntry?.valueNumeric?.toLong() ?: latestEntry?.valueInt
                if (lastSecs != null) {
                    Text(
                        text     = "last response ${formatDurationSecs(lastSecs)}",
                        style    = MaterialTheme.typography.labelSmall,
                        color    = contentColor.copy(alpha = 0.45f),
                        modifier = Modifier.align(Alignment.BottomStart),
                    )
                }
            }
        }
    }
}

/** "9h 12m" / "42m" / "under a minute" — coarse on purpose; the ring is exact. */
private fun formatWait(ms: Long): String {
    val mins = ms / 60_000L
    return when {
        mins >= 60L -> "${mins / 60}h ${mins % 60}m"
        mins >= 1L  -> "${mins}m"
        else        -> "under a minute"
    }
}

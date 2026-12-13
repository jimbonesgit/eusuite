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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.AlarmOff
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Snooze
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.time.PendingFire
import com.eumeter.ui.time.alarmMessage
import com.eumeter.ui.time.alarmSnoozeMinutes
import com.eumeter.ui.time.alarmsOn
import com.eumeter.ui.time.alarmFirstTime
import com.eumeter.ui.time.isAutoAlarmName
import com.eumeter.ui.time.TimePickerDialog
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Surface as M3Surface
import com.eumeter.ui.time.formatDurationSecs
import com.eumeter.ui.time.nextAlarmAt
import com.eumeter.ui.time.parseAlarmSpecs
import com.eumeter.ui.time.snoozeEndsAt
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.panelGestures
import com.eumeter.ui.util.completeColor
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.util.incompleteColor
import com.eumeter.ui.util.label
import kotlinx.coroutines.delay

/**
 * Panel for alarm metrics: shows the next scheduled ring while idle, and
 * flips to the metric's complete colour when ringing — a tap anywhere on the
 * ringing panel logs the response (latency from ring to tap is the value).
 * The ✕ writes the ring off as missed instead; both sides of the event are
 * always recorded. A SNOOZED ring keeps the lit colour, the OFF and the ✕,
 * and shows the time it comes back in place of the waiting counter.
 *
 * Idle, the face is an ICON and a TIME — "⏰ 07:30" — and colour (Jim,
 * 2026-09-23: "a simple time and alarm icon needs very little space").
 * Two tap targets, no modes, at every size: a TAP ON THE TIME opens the
 * dial to move it (arming it); a tap ANYWHERE ELSE — the icon included —
 * arms or disarms, and the icon SHOWS the state (alarm / alarm-off) beside
 * the colour. Jim, 2026-09-24: the smallest face is the phone's 2-wide,
 * 1-tall tile (~94×36dp), which has room for exactly the icon and the
 * time and nothing else — so the icon is the switch and the text is the
 * dial, instead of two areas that cannot both fit. A HOLD is what a hold
 * is on every other panel — edit mode, via [onLongPress].
 */
@Composable
fun AlarmPanelContent(
    metric        : PanelMetric,
    alarmRing     : PendingFire?,
    displayConfig : String = "{}",
    recentlyLogged: Boolean = false,
    latestEntry   : PanelEntry? = null,
    onRespond     : () -> Unit = {},
    onDismissMissed: () -> Unit = {},
    onSnooze      : (minutes: Int) -> Unit = {},
    onToggle      : () -> Unit = {},
    onLongPress   : () -> Unit = {},
    /** The chip's write: the new "HH:mm" for the alarm's first time,
     *  arming it. Null = the host has no writer; the chip is then just
     *  part of the arm/disarm face. */
    onSetTime     : ((String) -> Unit)? = null,
    onViewData : () -> Unit = {},
    modifier      : Modifier = Modifier,
) {
    val specs   = remember(metric.config) { parseAlarmSpecs(metric.config) }
    val armed   = remember(metric.config) { alarmsOn(metric.config) }
    val firstTime = remember(metric.config) { alarmFirstTime(metric.config) }
    // An alarm left unnamed is "Alarm 07:30" in the record; above a panel
    // whose whole face is that time the name would only repeat it.
    val autoNamed = remember(metric.name, metric.config) { isAutoAlarmName(metric.name, metric.config) }
    var dial by remember { mutableStateOf(false) }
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
    val snoozedTill = alarmRing?.snoozeEndsAt(now)

    // COLOUR IS THE SWITCH (Jim, 2026-09-23: "the time of next ring with
    // colour on/off is most important"): lit in the complete colour while
    // armed, unlit while off — the reminder panel's rule. The face is
    // always the time it would ring at; the times it DID ring are the data.
    val bgColor by animateColorAsState(
        targetValue   = if (ringing || recentlyLogged || armed) metric.completeColor()
                        else metric.incompleteColor(),
        animationSpec = tween(if (recentlyLogged && !ringing) 2500 else 300),
        label         = "alarm_bg",
    )
    val contentColor = contrastingContentColor(bgColor)

    // WHERE THE TAP LANDED. The gesture machine's Tap carries no position
    // (and must stay whole: double-tap, hold and right-click all live in
    // it), so the down is noted on the Initial pass and the TIME TEXT's
    // bounds are measured in the same panel-local space. A tap resolves to
    // the dial when it began on the time, to arm/disarm otherwise — the
    // numeric panel's "one surface, two meanings by place" done without a
    // child clickable stealing the press from the machine.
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
                    is PanelGestureEvent.Tap -> if (!ringing) {
                        val onChip = onSetTime != null && lastDown.isSpecified &&
                            chipBounds?.contains(lastDown) == true
                        if (onChip) dial = true else onToggle()
                    }
                    is PanelGestureEvent.EditMode  -> onLongPress()
                    is PanelGestureEvent.DoubleTap -> onViewData()
                    else                           -> Unit
                }
            },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // THREE SIZES. The phone's row is 36dp: a 1-tall tile is ~36dp
            // high and holds the icon and the time and NOTHING else — no
            // name, no pill, no lines. Under ~100dp everything shrinks to
            // fit rather than overflowing (Jim: "can't be seen when the
            // panel is small"); above it the face has room to say more.
            val tiny = maxHeight < 60.dp
            val compact = tiny || maxHeight < 100.dp || maxWidth < 110.dp
            val pad = if (tiny) 2.dp else if (compact) 6.dp else 8.dp
            val faceWidth = maxWidth
            val faceHeight = maxHeight
            Box(Modifier.fillMaxSize().padding(pad)) {
                if (!autoNamed && !tiny) PanelName(
                    text     = metric.label(),
                    style    = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                    displayConfig = displayConfig,
                    color    = contentColor.copy(alpha = 0.7f),
                    maxLines = if (compact) 1 else 2,
                    modifier = Modifier.align(Alignment.TopStart).fillMaxWidth(),
                )

                Column(
                    modifier            = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }
                    if (ringing) {
                        val waitingSecs = ((now - alarmRing!!.firedAt) / 1000L).coerceAtLeast(0L)
                        // SNOOZED IS NOT RINGING: the face is the time the
                        // ring comes back, not a counter climbing through a
                        // quiet the person asked for. The time stays alone
                        // on the big line — it is the one thing a small
                        // panel must never clip — and the word sits under it.
                        Row(
                            verticalAlignment     = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector        = if (snoozedTill != null) Icons.Outlined.Snooze else Icons.Outlined.Alarm,
                                contentDescription = null,
                                tint               = contentColor,
                                modifier           = Modifier.size(if (compact) 14.dp else 18.dp),
                            )
                            Text(
                                text  = if (snoozedTill != null) com.eumeter.look.EuClock.time(timeFmt.format(Date(snoozedTill)))
                                        else formatDurationSecs(waitingSecs),
                                style = if (compact) MaterialTheme.typography.titleMedium
                                        else MaterialTheme.typography.titleLarge,
                                color = contentColor,
                            )
                        }
                        if (!compact) {
                            Text(
                                text  = if (snoozedTill != null) "snoozed" else if (com.eumeter.look.EuClock.hidden) "ringing" else "rang ${alarmRing.timeLabel}",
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
                        }
                    } else {
                        val next = remember(specs, now) { nextAlarmAt(specs, now) }
                        // A bare time reads as today's, so a ring that is
                        // another day's names its day — "Thu 07:30". Only
                        // while armed: an alarm that is off has no next
                        // ring to date. And only where it fits: the small
                        // tiles hold the icon and the time and nothing
                        // else, so a day that would push the time out of
                        // the panel is dropped, never the time.
                        val day = if (armed && next != null) alarmFaceDay(next.first, now) else null
                        var dayFits by remember(day, faceWidth, faceHeight) { mutableStateOf(true) }
                        // ICON = THE SWITCH, TIME = THE DIAL. The icon shows
                        // the state (alarm / alarm-off) and, like the rest
                        // of the face, arms or disarms on a tap; only the
                        // time — drawn as a faint pill so it reads as the
                        // one small target — opens the dial (Jim: "icon
                        // itself tappable and visually indicates on/off
                        // and text to change").
                        Row(
                            verticalAlignment     = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
                        ) {
                            Icon(
                                imageVector        = if (armed) Icons.Outlined.Alarm else Icons.Outlined.AlarmOff,
                                contentDescription = if (armed) "Alarm on" else "Alarm off",
                                tint               = contentColor.copy(alpha = if (armed) 0.9f else 0.5f),
                                modifier           = Modifier.size(if (tiny) 16.dp else if (compact) 16.dp else 20.dp),
                            )
                            Text(
                                text     = if (next == null) "--:--"
                                           // the clock hidden (EuClock): the alarm's own time is not shown on its tile either; the dial still sets it
                                           else (if (day != null && dayFits) "$day " else "") + com.eumeter.look.EuClock.time(timeFmt.format(Date(next.first))),
                                style    = if (tiny) MaterialTheme.typography.titleSmall
                                           else if (compact) MaterialTheme.typography.titleMedium
                                           else MaterialTheme.typography.titleLarge,
                                color    = contentColor.copy(alpha = if (armed) 1f else 0.7f),
                                maxLines = 1,
                                softWrap = false,
                                onTextLayout = { if (it.hasVisualOverflow && day != null) dayFits = false },
                                modifier = Modifier
                                    .onGloballyPositioned { c ->
                                        panelCoords?.let { p -> chipBounds = p.localBoundingBoxOf(c, clipBounds = false) }
                                    }
                                    .background(
                                        color = contentColor.copy(alpha = if (onSetTime != null) 0.12f else 0f),
                                        shape = MaterialTheme.shapes.small,
                                    )
                                    .padding(
                                        horizontal = if (compact) 5.dp else 8.dp,
                                        vertical   = if (tiny) 0.dp else if (compact) 1.dp else 3.dp,
                                    ),
                            )
                        }
                        // No countdown (Jim: "the important thing is WHEN it
                        // is"): the time is the face; the colour says armed.
                        if (!compact && (!armed || next == null)) Text(
                            text  = if (!armed) "off" else "no alarm set",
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
                        modifier = Modifier.align(Alignment.TopEnd).size(if (compact) 24.dp else 32.dp),
                    ) {
                        Icon(
                            imageVector        = Icons.Outlined.Close,
                            contentDescription = "Log as missed",
                            tint               = contentColor.copy(alpha = 0.45f),
                            modifier           = Modifier.size(if (compact) 12.dp else 16.dp),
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
                        if (snoozes.isNotEmpty() && !compact && snoozedTill == null) {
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
                            contentPadding = if (compact) androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                             else ButtonDefaults.ContentPadding,
                            modifier = Modifier.fillMaxWidth().heightIn(min = if (compact) 28.dp else 40.dp),
                        ) {
                            Text("OFF", style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else if (!compact) {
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
    // THE CHIP'S DIAL: opens on the alarm's current time — the last one
    // set is remembered — and OK sets it for the next time it hits.
    if (dial && onSetTime != null) TimePickerDialog(
        value     = firstTime ?: "08:00",
        onPick    = { t -> onSetTime(t) },
        onDismiss = { dial = false },
    )
}

/**
 * The weekday an idle face puts before its time — "Thu" — or null while the
 * ring at [at] is still to come today. The same day rule as the "Rings Thu
 * 07:30" notice (alarmSetNotice): the calendar date, not 24 hours.
 */
internal fun alarmFaceDay(at: Long, now: Long): String? = ringDayWord(at, now)

/**
 * THE DAY A RING IS NAMED BY, on an alarm's or a reminder's tile and on the widget: nothing for today, the
 * weekday ("Thu") for the six days after, and THE DATE ("17 Dec") from a week away (2026-12-08, second pass).
 * A weekday alone read as the coming one: an alarm dated three weeks off stood on its tile as "Thu 07:30".
 * Days are the calendar's, so the count is right across a clock change.
 */
fun ringDayWord(at: Long, now: Long): String? {
    val ring = Calendar.getInstance().apply { timeInMillis = at }
    val today = Calendar.getInstance().apply { timeInMillis = now }
    val sameDay = ring.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
        ring.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
    if (sameDay) return null
    val weekOn = (today.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_MONTH, 7)
    }.timeInMillis
    // within the week ahead (and for a moment already behind, which only a stale face shows): the weekday
    return SimpleDateFormat(if (at < weekOn) "EEE" else "d MMM", Locale.US).format(Date(at))
}

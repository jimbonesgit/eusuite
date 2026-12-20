package com.eumeter.ui.panel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.panelGestures
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.time.overdueSince
import com.eumeter.ui.time.parseReminders
import com.eumeter.ui.trackPanelOrigin
import com.eumeter.ui.util.completeColor
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.util.incompleteColor
import com.eumeter.ui.util.label
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * Panel for REMINDER metrics — the DOOR to its manager. One row per
 * reminder: armed dot, its text, and when it next fires. A TAP on the
 * panel opens the reminder manager for the whole set (add, edit, remove,
 * arm — one-offs and cycles alike), the way a to-do panel opens its task
 * editor; tapping a row's DOT is the quick arm switch, the way a task's
 * circle ticks it without leaving home. Long-press and double-tap keep
 * their universal meanings.
 */
@Composable
fun ReminderPanelContent(
    metric        : PanelMetric,
    displayConfig : String = "{}",
    recentlyLogged: Boolean = false,
    onToggleItem  : (index: Int) -> Unit = {},
    onOpenManager : () -> Unit = {},
    onLongPress   : () -> Unit = {},
    onViewData    : () -> Unit = {},
    modifier      : Modifier = Modifier,
) {
    // The manager GROWS out of this panel — record where it sits on screen.
    val panelOrigin = remember { com.eumeter.ui.PanelOrigin() }
    val items = remember(metric.config) { parseReminders(metric.config) }
    // BOTH kinds are valid (Jim): a SINGLE reminder — the panel IS the
    // reminder, a tap arms it like an alarm — or a MANAGER of a set, where
    // a tap opens the manager.
    val single = remember(metric.config) { com.eumeter.ui.time.reminderMode(metric.config) == "single" }

    // Minute-grain clock so the "in 3h" lines stay honest while the panel sits.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(30_000L)
        }
    }

    // ILLUMINATED like a note with words in it: lit the moment at least one
    // reminder is armed, unlit when nothing is (Jim, 2026-09-23: "grey"
    // read as dead). A reminder with no time has nothing to arm and does
    // not count.
    val anyArmed = items.any { it.armed && it.schedules.isNotEmpty() }
    val bgColor by animateColorAsState(
        targetValue   = if (recentlyLogged || anyArmed) metric.completeColor() else metric.incompleteColor(),
        animationSpec = tween(if (recentlyLogged) 2500 else 300),
        label         = "reminder_bg",
    )
    val contentColor = contrastingContentColor(bgColor)
    val accent = metric.completeColor()

    val notifHost = com.eumeter.ui.widget.LocalWidgetHost.current
    androidx.compose.foundation.layout.Box(modifier.fillMaxSize()) {
    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = bgColor,
        modifier = Modifier
            .fillMaxSize()
            .trackPanelOrigin(panelOrigin)
            .panelGestures(key = metric.id) { event ->
                when (event) {
                    is PanelGestureEvent.Tap       ->
                        if (single) onToggleItem(0) else { panelOrigin.capture(); onOpenManager() }
                    is PanelGestureEvent.EditMode  -> onLongPress()
                    is PanelGestureEvent.DoubleTap -> onViewData()
                    else                           -> Unit
                }
            },
    ) {
        // A single reminder named by its own words does not print them twice.
        val ownName = remember(metric.config, metric.label()) {
            single && items.isNotEmpty() && com.eumeter.ui.time.isSingleReminderName(
                metric.label(), items[0].text,
                com.eumeter.ui.util.firstAlarmTime(
                    com.eumeter.ui.util.parseReminderEditItems(metric.config).firstOrNull()?.allSchedules.orEmpty(),
                ),
            )
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp)) {
            if (!ownName) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector        = Icons.Outlined.Notifications,
                    contentDescription = null,
                    tint               = contentColor.copy(alpha = 0.5f),
                    modifier           = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(5.dp))
                PanelName(
                    text     = metric.label(),
                    style    = MaterialTheme.typography.bodySmall,
                    displayConfig = displayConfig,
                    color    = contentColor.copy(alpha = 0.7f),
                    maxLines = 1,
                )
            }
            Spacer(Modifier.padding(top = 4.dp))
            if (items.isEmpty()) {
                Text(
                    text  = if (single) "not set up yet — long-press to edit" else "no reminders yet — tap to add",
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor.copy(alpha = 0.5f),
                )
            }
            val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }
            if (single && items.isNotEmpty()) {
                // ONE reminder, the alarm panel's shape: its text large, when
                // it next fires beneath, dimmed when off. Tap = arm/disarm.
                val item = items[0]
                val nextAt = item.nextAt(now)
                val overdue = item.overdueSince(now)
                Column(
                    modifier            = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text      = item.text,
                        style     = MaterialTheme.typography.titleMedium,
                        color     = contentColor.copy(alpha = if (item.armed) 0.95f else 0.55f),
                        maxLines  = 2,
                        overflow  = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    val wait = nextAt?.let { "in " + formatWaitShort(it - now) }
                    // the whole line where it fits; on a small tile the one part that says most (it was cut after the dot)
                    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.wholeOrNothing()) {
                    val letters = maxWidth.value / (6.2f * androidx.compose.ui.platform.LocalDensity.current.fontScale)
                    Text(
                        text  = when {
                            item.schedules.isEmpty() -> ""
                            // PASSED AND NOT DONE: overdue, never "next year"
                            overdue != null -> overdueLabel(overdue)
                            !item.armed    -> "off · tap to arm"
                            // the clock hidden (EuClock): neither the time nor how long until it
                            nextAt != null -> if (com.eumeter.look.EuClock.hidden) "coming up" else {
                                val at = timeFmt.format(Date(nextAt))
                                if ("$wait · $at".length <= letters) "$wait · $at" else if (nextAt - now < 24 * 3_600_000L) at else wait.orEmpty()
                            }
                            else           -> "nothing coming up"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.6f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    }
                }
                return@Column
            }
            // THE PREVIEW — one line per reminder, the to-do tile's shape:
            // dot, words, and when it next fires at the right. Rows scroll
            // when the list outgrows the panel.
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                items.take(PREVIEW_MAX_LINES).forEachIndexed { index, item ->
                    val hasTime = item.schedules.isNotEmpty()
                    val nextAt = item.nextAt(now)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier          = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                    ) {
                        // The arm switch: a generous hit box around a small
                        // dot — ghosted, and inert, when there is no time to arm.
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier         = Modifier.size(24.dp).let { m ->
                                if (hasTime) m.clip(CircleShape).clickable { onToggleItem(index) } else m
                            },
                        ) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .background(
                                        color = when {
                                            !hasTime   -> contentColor.copy(alpha = 0.12f)
                                            item.armed -> accent
                                            else       -> contentColor.copy(alpha = 0.25f)
                                        },
                                        shape = CircleShape,
                                    ),
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text     = item.text,
                            style    = MaterialTheme.typography.bodySmall,
                            color    = contentColor.copy(alpha = if (!hasTime || item.armed) 0.95f else 0.55f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        val right = when {
                            !hasTime       -> ""
                            item.overdueSince(now) != null -> "overdue"
                            !item.armed    -> "off"
                            nextAt != null ->
                                if (nextAt - now < 24 * 3_600_000L) com.eumeter.look.EuClock.time(timeFmt.format(Date(nextAt)))
                                // the day's own word: a weekday within the week, the date beyond it (ringDayWord)
                                else (ringDayWord(nextAt, now) ?: SimpleDateFormat("EEE", Locale.US).format(Date(nextAt))).let { day ->
                                    if (com.eumeter.look.EuClock.hidden) day else day + " " + timeFmt.format(Date(nextAt))
                                }
                            else           -> "—"
                        }
                        if (right.isNotEmpty()) Text(
                            text  = right,
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor.copy(alpha = 0.55f),
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
            }
        }
    }
    // THE REMINDER'S OWN DOT (Jim, 2026-11-01: "when eumeter has a
    // notification from a reminder, should show that on the reminder's own
    // panel(s), not on the icon for the eumeter app"): while one of its
    // firings waits in the shade, the orb sits on this panel's corner, as an
    // app's does on its panel.
    if (notifHost?.metricHasNotification(metric.id) == true) {
        val corner = MaterialTheme.shapes.medium.topEnd
        androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
            val r = corner.toPx(this.size, this)
            val inset = r * (1f - 1f / kotlin.math.sqrt(2f))
            drawNotificationOrb(androidx.compose.ui.geometry.Offset(this.size.width - inset, inset), DOT_SIZE.toPx() / 2f)
        }
    }
    }
}

/** "9h 12m" / "42m" / "under a minute" — coarse on purpose. */
internal fun formatWaitShort(ms: Long): String {
    // MINUTES ROUNDED UP (2026-12-08, second pass), so the wait and the clock agree: at 23:28:30, 07:00 is
    // 7h 32m off by the clock on the wall (23:28 + 7h 32m), and cut off it read 7h 31m. Under a minute stays so.
    val mins = if (ms < 60_000L) 0L else (ms + 59_999L) / 60_000L
    return when {
        mins >= 24 * 60L -> "${mins / (24 * 60)}d ${(mins % (24 * 60)) / 60}h"
        mins >= 60L      -> "${mins / 60}h ${mins % 60}m"
        mins >= 1L       -> "${mins}m"
        else             -> "under a minute"
    }
}

/** Arm/disarm one reminder in [config]; returns the rewritten config.
 *  Patches the raw stored item — the spec's stored form is untouched. */
fun configWithReminderToggled(config: String?, index: Int): String? =
    com.eumeter.ui.time.configWithReminderArmed(config, index)

/** "overdue · Sun 29 Nov, 17:00" — a one-off that passed and was not marked
 *  done; with the clock hidden, the day alone. */
internal fun overdueLabel(at: Long): String =
    "overdue · " + SimpleDateFormat(if (com.eumeter.look.EuClock.hidden) "EEE MM/dd" else "EEE MM/dd HH:mm", Locale.US).format(Date(at))

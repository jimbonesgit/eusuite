package com.eumeter.ui.panel

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.panelGestures
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.time.parseReminders
import com.eumeter.ui.util.completeColor
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.util.incompleteColor
import com.eumeter.ui.util.label
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * Panel for REMINDER metrics — the manager face. One row per reminder:
 * armed dot, its text, and when it next fires. Tapping a ROW is the arm
 * switch (the alarm panel's tap-to-arm, per item); long-press and
 * double-tap keep their universal meanings. Editing the items themselves
 * happens where every metric is edited — this face only shows and arms.
 */
@Composable
fun ReminderPanelContent(
    metric        : PanelMetric,
    recentlyLogged: Boolean = false,
    onToggleItem  : (index: Int) -> Unit = {},
    onLongPress   : () -> Unit = {},
    onViewData    : () -> Unit = {},
    modifier      : Modifier = Modifier,
) {
    val items = remember(metric.config) { parseReminders(metric.config) }

    // Minute-grain clock so the "in 3h" lines stay honest while the panel sits.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(30_000L)
        }
    }

    val anyArmed = items.any { it.armed }
    val bgColor by animateColorAsState(
        targetValue   = when {
            recentlyLogged -> metric.completeColor()
            !anyArmed      -> metric.incompleteColor().copy(alpha = 0.55f)
            else           -> metric.incompleteColor()
        },
        animationSpec = tween(if (recentlyLogged) 2500 else 300),
        label         = "reminder_bg",
    )
    val contentColor = contrastingContentColor(bgColor)
    val accent = metric.completeColor()

    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = bgColor,
        modifier = modifier
            .fillMaxSize()
            .panelGestures(key = metric.id) { event ->
                when (event) {
                    is PanelGestureEvent.EditMode  -> onLongPress()
                    is PanelGestureEvent.DoubleTap -> onViewData()
                    else                           -> Unit
                }
            },
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector        = Icons.Outlined.Notifications,
                    contentDescription = null,
                    tint               = contentColor.copy(alpha = 0.5f),
                    modifier           = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text     = metric.label(),
                    style    = MaterialTheme.typography.bodySmall,
                    color    = contentColor.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.padding(top = 4.dp))
            if (items.isEmpty()) {
                Text(
                    text  = "no reminders yet — long-press to edit",
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor.copy(alpha = 0.5f),
                )
            }
            val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }
            // Rows scroll when the list outgrows the panel — buttons and
            // rows must never sit trapped below the panel edge.
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                items.forEachIndexed { index, item ->
                    val nextAt = item.nextAt(now)
                    Surface(
                        color    = androidx.compose.ui.graphics.Color.Transparent,
                        onClick  = { onToggleItem(index) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier          = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 30.dp)
                                .padding(vertical = 2.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .background(
                                        color = if (item.armed) accent
                                                else contentColor.copy(alpha = 0.25f),
                                        shape = CircleShape,
                                    ),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text     = item.text,
                                    style    = MaterialTheme.typography.bodySmall,
                                    color    = contentColor.copy(
                                        alpha = if (item.armed) 0.95f else 0.55f,
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text  = when {
                                        !item.armed     -> "off · tap to arm"
                                        nextAt != null  ->
                                            "in ${formatWaitShort(nextAt - now)} · " +
                                                timeFmt.format(Date(nextAt))
                                        else            -> "nothing scheduled"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = contentColor.copy(alpha = 0.5f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "9h 12m" / "42m" / "under a minute" — coarse on purpose. */
private fun formatWaitShort(ms: Long): String {
    val mins = (ms / 60_000L).coerceAtLeast(0L)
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

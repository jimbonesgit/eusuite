package com.eumeter.ui.reminder

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.ui.time.AlarmScheduleFields
import com.eumeter.ui.time.scheduleSummary
import com.eumeter.ui.util.ReminderEditItem
import com.eumeter.ui.util.ReminderExtraTime

/**
 * THE TIMES OF ONE REMINDER — its main schedule and any number of extra
 * ones, all for the same text (Jim, 2026-09-21: "schedule the same thing
 * without re-entering text — a bunch of independent reminders, or on a
 * schedule, or what have you"). One editor, used by the reminder manager
 * and by both platforms' metric editors, so the three never drift.
 *
 * With a single time the item's own switch is the only switch (as it
 * always was). Once a second time exists each time gets its own switch —
 * a one-off among weekly times fires and stands itself down alone — and
 * the item's switch becomes the master over all of them.
 */
@Composable
fun ReminderTimesFields(
    item      : ReminderEditItem,
    verb      : String,
    updateItem: (ReminderEditItem.() -> ReminderEditItem) -> Unit,
) {
    val several = item.also.isNotEmpty()
    if (several) TimeHeader(
        label = "Time 1", armed = item.mainArmed,
        onArmed = { on -> updateItem { copy(mainArmed = on) } },
        onRemove = null,
    )
    AlarmScheduleFields(item = item.schedule, verb = verb) { block ->
        updateItem { copy(schedule = schedule.block()) }
    }
    item.also.forEachIndexed { k, extra ->
        Spacer(Modifier.height(6.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        TimeHeader(
            label = "Time ${k + 2}", armed = extra.armed,
            onArmed = { on ->
                updateItem { copy(also = also.toMutableList().also { it[k] = it[k].copy(armed = on) }) }
            },
            onRemove = {
                // Back to one time: the main schedule's own switch has no
                // meaning without siblings, so it is not left half-off.
                updateItem {
                    val rest = also.toMutableList().also { it.removeAt(k) }
                    copy(also = rest, mainArmed = if (rest.isEmpty()) true else mainArmed)
                }
            },
        )
        AlarmScheduleFields(item = extra.schedule, verb = verb) { block ->
            updateItem {
                copy(also = also.toMutableList().also { it[k] = it[k].copy(schedule = it[k].schedule.block()) })
            }
        }
    }
    TextButton(onClick = { updateItem { copy(also = also + ReminderExtraTime()) } }) {
        Icon(Icons.Outlined.Add, contentDescription = null)
        Spacer(Modifier.width(4.dp))
        Text("Another time", style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun TimeHeader(label: String, armed: Boolean, onArmed: (Boolean) -> Unit, onRemove: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Switch(checked = armed, onCheckedChange = onArmed)
        if (onRemove != null) IconButton(onClick = onRemove) {
            Icon(Icons.Outlined.Close, contentDescription = "Remove this time")
        }
    }
}

/** One line for all of an item's times: "Daily at 08:00 · +2 more times"
 *  (a switched-off extra is counted; the row's own "off" says the rest). */
fun reminderTimesSummary(item: ReminderEditItem): String {
    val main = scheduleSummary(item.schedule)
    val n = item.also.size
    return when (n) {
        0 -> main
        1 -> "$main · +1 more time"
        else -> "$main · +$n more times"
    }
}

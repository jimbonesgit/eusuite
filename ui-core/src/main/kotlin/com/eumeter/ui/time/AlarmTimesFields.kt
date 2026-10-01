package com.eumeter.ui.time

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.ui.reminder.QuietScheduleFields
import com.eumeter.ui.util.AlarmEditItem

/**
 * THE TIMES OF AN ALARM — the plain case is one quiet time field (Jim,
 * 2026-09-23: "default only asks you to pick a time"). Nothing is filled
 * in for you; type "7", "630", "5pm", or open the dial behind the chevron.
 * Everything else — repeating, another time, a name, a message, snooze,
 * the ring sound — lives behind the one "More" on the first time and pops
 * out only when asked for. The recurrence row is never on screen unless a
 * repeat was asked for; then it is the quiet "Daily" line the reminders
 * have. Same editor on both platforms.
 *
 * [extras] are the alarm-level entries the host adds to More (a tap
 * reveals that field below); a second time's More has only its own
 * Repeat and "Another time".
 */
@Composable
fun AlarmTimesFields(
    items : List<AlarmEditItem>,
    update: (List<AlarmEditItem>) -> Unit,
    extras: List<Pair<String, () -> Unit>> = emptyList(),
) {
    val several = items.size > 1
    fun addTime() = update(items + AlarmEditItem(type = "none"))
    items.forEachIndexed { index, item ->
        if (index > 0) {
            Spacer(Modifier.height(6.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        }
        if (several) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (index == 0) "Time" else "Another time",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            // Any time can go, the first included: the next moves up.
            IconButton(onClick = { update(items.toMutableList().also { it.removeAt(index) }) }) {
                Icon(Icons.Outlined.Close, contentDescription = "Remove this time")
            }
        }
        QuietScheduleFields(
            item = item, verb = "rings",
            update = { block ->
                if (items.getOrNull(index) != null) {
                    update(items.toMutableList().also { it[index] = it[index].block() })
                }
            },
            onAddReminder = ::addTime,
            addLabel = "Another time",
            extras = if (index == 0) extras else emptyList(),
        )
    }
}

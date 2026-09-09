package com.eumeter.ui.time

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MultiChoiceSegmentedButtonRow
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.alarmsToJson
import org.json.JSONObject

// The SCHEDULE EDITOR, shared. This is the phone's ManageScreen trio —
// SegmentedSelector / TimePickerField / AlarmScheduleFields — moved here
// verbatim so the reminder manager (both platforms) and the desktop metric
// editor render the very same controls the phone does. The phone's own
// functions now delegate to these; nothing is forked.

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> SegmentedSelector(
    label   : String?,
    options : List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    if (label != null) {
        Text(label, style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
    }
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (value, text) ->
            SegmentedButton(
                selected = selected == value,
                onClick  = { onSelect(value) },
                shape    = SegmentedButtonDefaults.itemShape(index = i, count = options.size),
                // Never let a long label bulge the row into multiple lines.
                label    = { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
    Spacer(Modifier.height(8.dp))
}

/**
 * Time-of-day field in the app's gesture language: tap the time to open a
 * DRAG dial (Material's clock face — drag and release), with a toggle to
 * type instead for those who prefer taps.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickerField(
    label   : String?,
    value   : String,          // "HH:mm"
    onChange: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Row(
        modifier          = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (label != null) {
            Text(label, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = { open = true }) {
            Text(
                text  = value.ifBlank { "--:--" },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
    if (open) {
        val parts = value.split(":")
        val pickerState = rememberTimePickerState(
            initialHour   = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 8,
            initialMinute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0,
            is24Hour      = true,
        )
        var typeMode by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { open = false },
            text             = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (typeMode) TimeInput(state = pickerState)
                    else          TimePicker(state = pickerState)
                    TextButton(onClick = { typeMode = !typeMode }) {
                        Text(if (typeMode) "Use dial" else "Type instead")
                    }
                }
            },
            confirmButton    = {
                TextButton(onClick = {
                    onChange("%02d:%02d".format(pickerState.hour, pickerState.minute))
                    open = false
                }) { Text("OK") }
            },
            dismissButton    = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        )
    }
}

/**
 * ONE schedule editor for everything that fires at times: alarm rings and
 * reminder nudges share the once/daily/weekly/monthly/interval vocabulary,
 * so they share this. [verb] keeps the captions honest per host ("rings"
 * vs "reminds").
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AlarmScheduleFields(
    item      : AlarmEditItem,
    verb      : String,
    updateItem: (AlarmEditItem.() -> AlarmEditItem) -> Unit,
) {
    SegmentedSelector(
        label    = null,
        options  = listOf("once" to "Once", "daily" to "Daily", "weekly" to "Weekly", "monthly" to "Monthly", "interval" to "Interval"),
        selected = item.type,
        onSelect = { t -> updateItem { copy(type = t) } },
    )
    if (item.type == "once") {
        Text(
            text  = "${verb.replaceFirstChar { it.uppercase() }} at the next occurrence, then switches off — tap the panel to arm it again.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
    }
    if (item.type == "interval") {
        OutlinedTextField(
            value         = item.everyValue,
            onValueChange = { v -> updateItem { copy(everyValue = v) } },
            label         = { Text("Every") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            listOf("minutes" to "Min", "hours" to "Hours", "days" to "Days", "weeks" to "Weeks")
                .forEachIndexed { i, (v, lbl) ->
                    SegmentedButton(
                        selected = item.everyUnit == v,
                        onClick  = { updateItem { copy(everyUnit = v) } },
                        shape    = SegmentedButtonDefaults.itemShape(index = i, count = 4),
                        label    = { Text(lbl) },
                    )
                }
        }
        if (item.everyUnit == "days" || item.everyUnit == "weeks") {
            Spacer(Modifier.height(6.dp))
            TimePickerField(
                label    = "At time",
                value    = item.time,
                onChange = { v -> updateItem { copy(time = v) } },
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text  = if (item.everyUnit == "days" || item.everyUnit == "weeks")
                        "Every 2 days at 08:00, every 3 weeks — $verb at the set time on the repeating day."
                    else
                        "Repeats through the day from midnight — every 2 hours $verb at 02:00, 04:00, …",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        TimePickerField(
            label    = "At time",
            value    = item.time,
            onChange = { v -> updateItem { copy(time = v) } },
        )
        if (item.type == "weekly") {
            Spacer(Modifier.height(4.dp))
            val weekDays = listOf(
                "MON" to "Mo", "TUE" to "Tu", "WED" to "We", "THU" to "Th",
                "FRI" to "Fr", "SAT" to "Sa", "SUN" to "Su"
            )
            MultiChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                weekDays.forEachIndexed { i, (value, lbl) ->
                    SegmentedButton(
                        checked         = value in item.weekdays,
                        onCheckedChange = {
                            updateItem {
                                val newDays = if (value in weekdays)
                                    (weekdays - value).ifEmpty { listOf(value) }
                                else weekdays + value
                                copy(weekdays = newDays)
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = i, count = weekDays.size),
                        icon  = {},
                        label = { Text(lbl) },
                    )
                }
            }
        }
        if (item.type == "monthly") {
            Spacer(Modifier.height(4.dp))
            Text("Days", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement   = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                (1..31).forEach { day ->
                    FilterChip(
                        selected = day in item.daysOfMonth,
                        onClick  = {
                            updateItem {
                                val newDays = if (day in daysOfMonth)
                                    (daysOfMonth - day).ifEmpty { listOf(day) }
                                else daysOfMonth + day
                                copy(daysOfMonth = newDays)
                            }
                        },
                        label    = { Text(day.toString()) },
                    )
                }
            }
        }
    }
}

/** The edit item as the engine sees it — the same serialise-then-parse
 *  path a save takes, so "next" on screen is the "next" that fires. */
fun AlarmEditItem.toSpec(): AlarmSpec? =
    parseAlarmSpecs(JSONObject().put("alarms", alarmsToJson(listOf(this))).toString()).firstOrNull()

/** One line saying when it fires: "Daily at 08:00", "Weekly Mo, We at 18:00",
 *  "Monthly 1, 15 at 09:00", "Every 2 hours", "Every 3 weeks at 09:00". */
fun scheduleSummary(item: AlarmEditItem): String {
    val short = mapOf(
        "MON" to "Mo", "TUE" to "Tu", "WED" to "We", "THU" to "Th",
        "FRI" to "Fr", "SAT" to "Sa", "SUN" to "Su",
    )
    return when (item.type) {
        "once"    -> "Once at ${item.time}"
        "daily"   -> "Daily at ${item.time}"
        "weekly"  -> "Weekly " + item.weekdays.mapNotNull { short[it] }.joinToString(", ") + " at ${item.time}"
        "monthly" -> "Monthly " + item.daysOfMonth.sorted().joinToString(", ") + " at ${item.time}"
        else      -> {
            val n = item.everyValue.trim()
            val unit = if (n == "1") item.everyUnit.removeSuffix("s") else item.everyUnit
            "Every $n $unit" +
                (if (item.everyUnit == "days" || item.everyUnit == "weeks") " at ${item.time}" else "")
        }
    }
}

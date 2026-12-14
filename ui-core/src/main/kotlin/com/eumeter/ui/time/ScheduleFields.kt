package com.eumeter.ui.time

import com.eumeter.look.EuLabel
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
import androidx.compose.foundation.verticalScroll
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
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (open) TimePickerDialog(value = value, onPick = onChange, onDismiss = { open = false })
}

/** The DRAG DIAL (with "type instead") as a dialog on its own, so the
 *  quiet typed fields can offer it behind a chevron. [onPick] receives "HH:mm". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickerDialog(value: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val parts = value.split(":")
    val pickerState = rememberTimePickerState(
        initialHour   = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 8,
        initialMinute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0,
        is24Hour      = true,
    )
    var typeMode by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        text             = {
            // Scrolls: the dial is tall, and a phone on its side has little
            // height — OK and Cancel must stay in reach (AlertDialog's text
            // slot never scrolls itself).
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
            ) {
                if (typeMode) TimeInput(state = pickerState)
                else          TimePicker(state = pickerState)
                TextButton(onClick = { typeMode = !typeMode }) {
                    EuLabel(if (typeMode) "Use dial" else "Type instead")
                }
            }
        },
        confirmButton    = {
            TextButton(onClick = {
                onPick("%02d:%02d".format(pickerState.hour, pickerState.minute))
                onDismiss()
            }) { EuLabel("OK") }
        },
        dismissButton    = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** "YYYY-MM-DD" ⇄ the UTC-midnight millis Material's date picker speaks. */
fun isoDateToUtcMillis(s: String): Long? = runCatching {
    val p = s.trim().split("-").map { it.toInt() }
    java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
        clear(); set(p[0], p[1] - 1, p[2])
    }.timeInMillis
}.getOrNull()

fun utcMillisToIsoDate(ms: Long): String =
    java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = ms }.let {
        "%04d-%02d-%02d".format(
            it.get(java.util.Calendar.YEAR), it.get(java.util.Calendar.MONTH) + 1,
            it.get(java.util.Calendar.DAY_OF_MONTH),
        )
    }

/** Today's local date as "YYYY-MM-DD". */
fun todayIsoDate(): String = java.util.Calendar.getInstance().let {
    "%04d-%02d-%02d".format(
        it.get(java.util.Calendar.YEAR), it.get(java.util.Calendar.MONTH) + 1,
        it.get(java.util.Calendar.DAY_OF_MONTH),
    )
}

/** "Wed 24 Sep" for an ISO date, or the raw string if it does not parse. */
fun isoDateLabel(s: String): String {
    val ms = isoDateToUtcMillis(s) ?: return s
    // ANOTHER YEAR SAYS SO: "Sun 29 Nov" a year off reads exactly like this
    // year's, which is how a reminder moved a year on unseen (2026-11-30).
    val thisYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
    val other = s.trim().take(4).toIntOrNull()?.let { it != thisYear } == true
    val fmt = java.text.SimpleDateFormat(if (other) "EEE d MMM yyyy" else "EEE d MMM", java.util.Locale.getDefault())
    fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
    return fmt.format(java.util.Date(ms))
}

/**
 * THE DAY of a one-off — a calendar, in the same shape as [TimePickerField].
 * Blank means "the next time the clock reads the time", the original
 * one-off; the manager had no way to say "on the 24th" at all (Jim:
 * "the reminder manager doesn't even have dates").
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerField(
    label   : String?,
    value   : String,          // "YYYY-MM-DD" or blank
    onChange: (String) -> Unit,
    /** False where a day is always wanted (an "every N days" start): no way back to blank is offered. */
    clearable: Boolean = true,
) {
    var open by remember { mutableStateOf(false) }
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (label != null) {
            Text(label, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.weight(1f))
        if (clearable && value.isNotBlank()) {
            TextButton(onClick = { onChange("") }) {
                Text("Clear", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }
        TextButton(onClick = { open = true }) {
            Text(
                text  = if (value.isBlank()) "Pick a day" else isoDateLabel(value),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (open) DatePickDialog(value = value, onPick = onChange, onDismiss = { open = false })
}

/** The CALENDAR as a dialog on its own; [onPick] receives "YYYY-MM-DD". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickDialog(value: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val state = androidx.compose.material3.rememberDatePickerState(
        initialSelectedDateMillis = isoDateToUtcMillis(value) ?: isoDateToUtcMillis(todayIsoDate()),
    )
    androidx.compose.material3.DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(utcMillisToIsoDate(it)) }
                onDismiss()
            }) { EuLabel("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    ) {
        androidx.compose.material3.DatePicker(state = state)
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
        options  = listOf("once" to "No repeat", "daily" to "Daily", "weekly" to "Weekly", "monthly" to "Monthly", "interval" to "Interval"),
        selected = item.type,
        onSelect = { t -> updateItem { copy(type = t) } },
    )
    if (item.type == "once") {
        DatePickerField(
            label    = "On",
            value    = item.date,
            onChange = { v -> updateItem { copy(date = v) } },
        )
        Text(
            text  = if (item.date.isBlank())
                        "${verb.replaceFirstChar { it.uppercase() }} the next time the clock reads this, then switches off."
                    else "${verb.replaceFirstChar { it.uppercase() }} once on that day, then switches off.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
    }
    if (item.type == "interval") {
        IntervalFields(item = item, verb = verb, updateItem = updateItem)
    } else {
        TimePickerField(
            label    = "At time",
            value    = item.time,
            onChange = { v -> updateItem { copy(time = v) } },
        )
        if (item.type == "weekly") {
            Spacer(Modifier.height(4.dp))
            WeekdayRow(item = item, updateItem = updateItem)
        }
        if (item.type == "monthly") {
            Spacer(Modifier.height(4.dp))
            MonthDaysRow(item = item, updateItem = updateItem)
        }
    }
}

/** "Every N minutes/hours/days/weeks" — the interval's own fields, time
 *  included for the day-sized units. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IntervalFields(
    item      : AlarmEditItem,
    verb      : String,
    updateItem: (AlarmEditItem.() -> AlarmEditItem) -> Unit,
) {
    com.eumeter.look.EuOutlinedTextField(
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
                    // switched to days or weeks: the count starts today until another day is chosen
                    onClick  = { updateItem { copy(everyUnit = v, from = if ((v == "days" || v == "weeks") && from.isBlank()) todayIsoDate() else from) } },
                    shape    = SegmentedButtonDefaults.itemShape(index = i, count = 4),
                    label    = { EuLabel(lbl) },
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
        // THE DAY THE COUNT STARTS: today for a new one, any day past or to come
        // by the same calendar a one-off's day uses. Always a day, never blank.
        DatePickerField(
            label     = "From",
            value     = item.from.ifBlank { todayIsoDate() },
            onChange  = { v -> if (v.isNotBlank()) updateItem { copy(from = v) } },
            clearable = false,
        )
    }
    Spacer(Modifier.height(2.dp))
    Text(
        text  = if (item.everyUnit == "days" || item.everyUnit == "weeks") intervalDaysHint(item, verb)
                else intervalHint(item.everyValue, item.everyUnit, verb),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** What "every N days" (or weeks) will do, said for the start chosen: the count is on that day and every N
 *  after it, and with a start still ahead nothing happens before it ([nextIntervalDaysAt]). */
internal fun intervalDaysHint(item: AlarmEditItem, verb: String, today: String = todayIsoDate()): String {
    val n = item.everyValue.trim().toIntOrNull() ?: 0
    val unit = if (n == 1) item.everyUnit.removeSuffix("s") else item.everyUnit
    val every = if (n > 0) "every $n $unit after it" else "every so many ${item.everyUnit} after it"
    val start = item.from.ifBlank { today }
    val v = verb.replaceFirstChar { it.uppercase() }
    return if (start > today) "$v on that day and $every, at the set time. Nothing before it."
    else "$v on that day and $every, at the set time."
}

/** " from Sun 20 Dec" for an "every N days" whose start is still ahead; "" otherwise (a count already
 *  running needs no more words on a tile or in a list). */
internal fun startAheadWords(item: AlarmEditItem, today: String = todayIsoDate()): String =
    if (item.type == "interval" && (item.everyUnit == "days" || item.everyUnit == "weeks") && isoDayOrNull(item.from) != null && item.from.trim() > today)
        " from ${isoDateLabel(item.from.trim())}" else ""

/** What "every N" will do, said for the N typed: a step that fits the day lands on the same times every
 *  day; one that does not (7 hours) keeps its length through midnight, so its times move ([nextIntervalAt]). */
internal fun intervalHint(everyValue: String, everyUnit: String, verb: String, now: Long = System.currentTimeMillis()): String {
    val n = everyValue.trim().toIntOrNull() ?: 0
    val minutes = if (everyUnit == "hours") n * 60 else n
    if (minutes <= 0 || 1440 % minutes == 0) return "Repeats through the day from midnight — every 2 hours $verb at 02:00, 04:00, …"
    val next = nextIntervalAt(minutes, now, java.util.TimeZone.getDefault().toZoneId()) ?: return ""
    val at = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(next))
    return "Does not fit a day evenly, so it keeps its length through midnight and the times move each day. Next: $at."
}

/**
 * THE RANDOM WINDOW's own fields: its two ends, the seed, how often the
 * draw moves — and the next draw, so the setting is never a mystery. The
 * seed is the shareable part: the same seed, window and cadence on any
 * other device draws the same moments.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RandomFields(
    item      : AlarmEditItem,
    verb      : String,
    updateItem: (AlarmEditItem.() -> AlarmEditItem) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            TimePickerField(label = "Between", value = item.randomFrom, onChange = { v -> updateItem { copy(randomFrom = v) } })
        }
        Column(Modifier.weight(1f)) {
            TimePickerField(label = "and", value = item.randomTo, onChange = { v -> updateItem { copy(randomTo = v) } })
        }
    }
    Spacer(Modifier.height(6.dp))
    com.eumeter.look.EuOutlinedTextField(
        value         = item.randomSeed,
        onValueChange = { v -> updateItem { copy(randomSeed = v) } },
        label         = { Text("Seed (optional)") },
        singleLine    = true,
        modifier      = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(6.dp))
    Text("New time each", style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(4.dp))
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        listOf("day" to "Day", "week" to "Week", "month" to "Month")
            .forEachIndexed { i, (v, lbl) ->
                SegmentedButton(
                    selected = item.randomEach == v,
                    onClick  = { updateItem { copy(randomEach = v) } },
                    shape    = SegmentedButtonDefaults.itemShape(index = i, count = 3),
                    label    = { EuLabel(lbl) },
                )
            }
    }
    Spacer(Modifier.height(2.dp))
    val clockHidden = com.eumeter.look.EuClock.hidden
    val next = remember(item.randomFrom, item.randomTo, item.randomSeed, item.randomEach, clockHidden) {
        item.toSpec()?.nextAt(System.currentTimeMillis())?.let {
            java.text.SimpleDateFormat(if (clockHidden) "EEE" else "EEE HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it))
        }
    }
    Text(
        text  = buildString {
            append("A random moment in the window, drawn from the seed — the same seed, window and cadence on another device ")
            append("draw the same moment, so two people can compare notes. ")
            if (next != null) append("Next $verb $next.")
        },
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Mo … Su, multi-choice; never lets the last day go. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeekdayRow(item: AlarmEditItem, updateItem: (AlarmEditItem.() -> AlarmEditItem) -> Unit) {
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
                label = { EuLabel(lbl) },
            )
        }
    }
}

/** 1 … 31 as chips; never lets the last day go. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MonthDaysRow(item: AlarmEditItem, updateItem: (AlarmEditItem.() -> AlarmEditItem) -> Unit) {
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
                label    = { EuLabel(day.toString()) },
            )
        }
    }
}

/** The edit item as the engine sees it — the same serialise-then-parse
 *  path a save takes, so "next" on screen is the "next" that fires. */
fun AlarmEditItem.toSpec(): AlarmSpec? =
    parseAlarmSpecs(JSONObject().put("alarms", alarmsToJson(listOf(this))).toString()).firstOrNull()

/** One line saying when it fires: "Daily at 08:00", "Weekly Mo, We at 18:00",
 *  "Monthly 1, 15 at 09:00", "Every 2 hours", "Every 3 weeks at 09:00", and with a start
 *  still ahead "Every 3 days at 08:00 from Sun 20 Dec". */
fun scheduleSummary(item: AlarmEditItem, today: String = todayIsoDate()): String {
    val short = mapOf(
        "MON" to "Mo", "TUE" to "Tu", "WED" to "We", "THU" to "Th",
        "FRI" to "Fr", "SAT" to "Sa", "SUN" to "Su",
    )
    // the clock hidden (EuClock): a list says how often, never at what time (the editor's own field still shows it)
    if (com.eumeter.look.EuClock.hidden) return when (item.type) {
        "none", "once" -> if (item.date.isBlank()) "" else isoDateLabel(item.date)
        "random" -> "Random" + when (item.randomEach) { "week" -> ", new each week"; "month" -> ", new each month"; else -> "" }
        else -> repeatLabel(item) + startAheadWords(item, today)
    }
    return when (item.type) {
        "none"    -> if (item.date.isBlank()) "" else isoDateLabel(item.date)
        "once"    -> if (item.date.isBlank()) "At ${item.time}"
                     else "${isoDateLabel(item.date)} at ${item.time}"
        "daily"   -> "Daily at ${item.time}"
        "weekly"  -> "Weekly " + item.weekdays.mapNotNull { short[it] }.joinToString(", ") + " at ${item.time}"
        "monthly" -> "Monthly " + item.daysOfMonth.sorted().joinToString(", ") + " at ${item.time}"
        "random"  -> "Random ${item.randomFrom}–${item.randomTo}" +
            when (item.randomEach) { "week" -> ", new each week"; "month" -> ", new each month"; else -> "" }
        else      -> {
            val n = item.everyValue.trim()
            val unit = if (n == "1") item.everyUnit.removeSuffix("s") else item.everyUnit
            "Every $n $unit" +
                (if (item.everyUnit == "days" || item.everyUnit == "weeks") " at ${item.time}" else "") +
                startAheadWords(item, today)
        }
    }
}

/** The recurrence alone, no time: "Daily", "Weekly Mo, We", "Monthly 1, 15",
 *  "Every 2 hours"; "" for a one-off or a time-less item. */
fun repeatLabel(item: AlarmEditItem): String {
    val short = mapOf(
        "MON" to "Mo", "TUE" to "Tu", "WED" to "We", "THU" to "Th",
        "FRI" to "Fr", "SAT" to "Sa", "SUN" to "Su",
    )
    return when (item.type) {
        "daily"   -> "Daily"
        "weekly"  -> "Weekly " + item.weekdays.mapNotNull { short[it] }.joinToString(", ")
        "monthly" -> "Monthly " + item.daysOfMonth.sorted().joinToString(", ")
        "random"  -> "Random"
        "interval" -> {
            val n = item.everyValue.trim()
            val unit = if (n == "1") item.everyUnit.removeSuffix("s") else item.everyUnit
            "Every $n $unit"
        }
        else      -> ""
    }
}

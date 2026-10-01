package com.eumeter.ui.reminder

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.ui.time.DatePickDialog
import com.eumeter.ui.time.IntervalFields
import com.eumeter.ui.time.MonthDaysRow
import com.eumeter.ui.time.SegmentedSelector
import com.eumeter.ui.time.TimePickerDialog
import com.eumeter.ui.time.WeekdayRow
import com.eumeter.ui.time.isoDateLabel
import com.eumeter.ui.time.minutesBefore
import com.eumeter.ui.time.parseTypedDate
import com.eumeter.ui.time.parseTypedTime
import com.eumeter.ui.time.repeatLabel
import com.eumeter.ui.time.scheduleSummary
import com.eumeter.ui.time.todayIsoDate
import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.ReminderEditItem
import com.eumeter.ui.util.ReminderExtraTime

/**
 * THE TIMES OF ONE REMINDER — its own time and any separate reminders for
 * the same text, all in one editor shared by the reminder manager and
 * both platforms' metric editors, so the three never drift.
 *
 * SLEEK UNTIL ASKED (Jim, 2026-09-23): every reminder has a time field
 * and a day field already there, quiet and empty — nothing to press to
 * get them, and typed rather than picked ("5pm", "430pm", "tomorrow",
 * "24 sep"). A blank time is the text-only reminder; nothing is ever
 * filled in for you. Everything else — a SEPARATE reminder ("event at 5,
 * remind me at 4:30"), REPEATING — lives behind one small "More" and
 * pops out below it only when tapped. A one-off is the plain case and
 * looks like one; the once/daily/weekly row is never on screen unless a
 * repeat was asked for.
 *
 * With a single time the item's own switch is the only switch. Once a
 * separate reminder exists each time gets its own switch — the 4:30
 * nudge can stand down alone — and the item's switch is the master.
 */
@Composable
fun ReminderTimesFields(
    item      : ReminderEditItem,
    verb      : String,
    /** The host's own entries for the main time's More, after Repeat. */
    extras    : List<Pair<String, () -> Unit>> = emptyList(),
    updateItem: (ReminderEditItem.() -> ReminderEditItem) -> Unit,
) {
    val several = item.also.isNotEmpty()
    // A separate reminder starts half an hour before the item's own time,
    // on its day — the "event at 5, remind at 4:30" case, ready to adjust.
    fun addReminder() = updateItem {
        copy(also = also + ReminderExtraTime(schedule = reminderBefore(schedule)))
    }
    if (several) TimeHeader(
        label = "Time", armed = item.mainArmed,
        // A DAY WITHOUT A TIME ("this day" event, reminded at 4:30 by a
        // separate time) has nothing to fire: its switch sits ghosted.
        enabled = item.schedule.type != "none",
        onArmed = { on -> updateItem { copy(mainArmed = on) } },
        // ANY time can go, the first included: the next one moves up to
        // be the main time (Jim: "let users delete any").
        onRemove = {
            updateItem {
                val next = also.first()
                val rest = also.drop(1)
                copy(schedule = next.schedule, mainArmed = if (rest.isEmpty()) true else next.armed, also = rest)
            }
        },
    )
    QuietScheduleFields(
        item = item.schedule, verb = verb,
        update = { block -> updateItem { copy(schedule = schedule.block()) } },
        onAddReminder = ::addReminder,
        extras = extras,
    )
    item.also.forEachIndexed { k, extra ->
        Spacer(Modifier.height(6.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        TimeHeader(
            label = "Reminder", armed = extra.armed,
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
        QuietScheduleFields(
            item = extra.schedule, verb = verb,
            update = { block ->
                updateItem {
                    copy(also = also.toMutableList().also { it[k] = it[k].copy(schedule = it[k].schedule.block()) })
                }
            },
            onAddReminder = ::addReminder,
        )
    }
}

/**
 * ONE schedule, compactly: `[ time ] [ day ]            More ▾`. The repeat
 * (if any) is a quiet line beneath — "Daily", "Weekly Mo, We" — that opens
 * the full recurrence controls when tapped, and folds them away again.
 * Shared by reminders and alarms (AlarmTimesFields): one row, one More.
 */
@Composable
fun QuietScheduleFields(
    item         : AlarmEditItem,
    verb         : String,
    update       : (AlarmEditItem.() -> AlarmEditItem) -> Unit,
    onAddReminder: () -> Unit,
    /** What the "add another" entry in More is called — "Separate
     *  reminder" for a reminder, "Another time" for an alarm. */
    addLabel     : String = "Separate reminder",
    /** The host's own More entries (an alarm's name, message, snooze…):
     *  label → what a tap reveals. Listed after Repeat. */
    extras       : List<Pair<String, () -> Unit>> = emptyList(),
) {
    var more by remember { mutableStateOf(false) }
    var repeatOpen by remember { mutableStateOf(false) }
    val recurring = item.type != "none" && item.type != "once"
    val dayUnit = item.everyUnit == "days" || item.everyUnit == "weeks"
    val showTime = item.type != "interval" || dayUnit
    val showDate = !recurring
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (showTime) QuietField(
            committed   = if (item.type == "none") "" else item.time,
            placeholder = "Time",
            parse       = ::parseTypedTime,
            display     = { it },
            onCommit    = { t ->
                update {
                    when {
                        t == null && recurring -> this            // a repeat needs its time: keep it
                        t == null              -> copy(type = "none")
                        else                   -> copy(type = if (type == "none") "once" else type, time = t)
                    }
                }
            },
            picker      = { close ->
                TimePickerDialog(
                    value = item.time,
                    onPick = { t -> update { copy(type = if (type == "none") "once" else type, time = t) } },
                    onDismiss = close,
                )
            },
            modifier    = Modifier.width(86.dp),
        )
        if (showTime && showDate) Spacer(Modifier.width(8.dp))
        if (showDate) QuietField(
            committed   = item.date,
            placeholder = "Day",
            parse       = { parseTypedDate(it) },
            display     = { isoDateLabel(it) },
            onCommit    = { d -> update { copy(date = d ?: "") } },
            picker      = { close ->
                DatePickDialog(value = item.date, onPick = { d -> update { copy(date = d) } }, onDismiss = close)
            },
            modifier    = Modifier.width(132.dp),
        )
        Spacer(Modifier.weight(1f))
        TextButton(onClick = { more = !more }) {
            Text("More", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(
                if (more) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                contentDescription = null, modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    // THE POP-OUT: the complexities, only when asked for.
    if (more) Column(Modifier.fillMaxWidth().padding(start = 4.dp)) {
        TextButton(onClick = { more = false; onAddReminder() }) {
            Text(addLabel, style = MaterialTheme.typography.labelMedium)
        }
        if (!recurring) TextButton(onClick = {
            more = false; repeatOpen = true
            // A repeat needs a time; a blank one starts at the next full
            // hour — a real moment to adjust, never a stale 08:00.
            update { copy(type = "daily", time = if (type == "none") nextFullHour() else time) }
        }) {
            Text("Repeat", style = MaterialTheme.typography.labelMedium)
        }
        extras.forEach { (label, reveal) ->
            TextButton(onClick = { more = false; reveal() }) {
                Text(label, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    if (recurring || repeatOpen) {
        TextButton(onClick = { repeatOpen = !repeatOpen }) {
            Text(
                repeatLabel(item).ifBlank { "Repeat" },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Icon(
                if (repeatOpen) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                contentDescription = null, modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
    if (repeatOpen) Column(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 4.dp)) {
        SegmentedSelector(
            label    = null,
            options  = listOf("once" to "Once", "daily" to "Daily", "weekly" to "Weekly", "monthly" to "Monthly", "interval" to "Interval"),
            selected = if (item.type == "none") "once" else item.type,
            onSelect = { t ->
                // Back to a one-off: the time stays, the repeat controls go.
                if (t == "once") repeatOpen = false
                update { copy(type = t) }
            },
        )
        when (item.type) {
            "weekly"   -> WeekdayRow(item = item, updateItem = update)
            "monthly"  -> MonthDaysRow(item = item, updateItem = update)
            "interval" -> IntervalFields(item = item, verb = verb, updateItem = update)
        }
    }
}

/**
 * A QUIET FIELD: a small bordered box you type into, a placeholder when
 * empty, a tiny chevron that opens the dial or calendar for those who
 * prefer it. What you type is read when you leave the field or press
 * Enter; a reading that makes sense is shown back normalised ("5pm" →
 * "17:00", "24 sep" → "Wed 24 Sep"), one that doesn't turns the border
 * red and is kept for correcting. Blank clears the value.
 */
@Composable
private fun QuietField(
    committed  : String,
    placeholder: String,
    parse      : (String) -> String?,
    display    : (String) -> String,
    onCommit   : (String?) -> Unit,
    picker     : @Composable (close: () -> Unit) -> Unit,
    modifier   : Modifier = Modifier,
) {
    var text by remember(committed) { mutableStateOf(display(committed)) }
    var bad by remember { mutableStateOf(false) }
    var hadFocus by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf(false) }
    val committedNow by rememberUpdatedState(committed)
    val commit by rememberUpdatedState(onCommit)
    // Blur and disposal can both fire for one edit; the value goes up once.
    // Forgotten when the committed value changes by another hand (the dial,
    // a record that moved): typing the earlier value again is a new edit,
    // and was being swallowed as a repeat while the field showed it as set.
    var lastSent by remember(committed) { mutableStateOf<String?>(null) }
    fun commitNow() {
        val t = text.trim()
        if (t.isEmpty()) {
            bad = false
            if (committedNow.isNotEmpty() && lastSent != "") { lastSent = ""; commit(null) }
            return
        }
        if (t == display(committedNow)) { bad = false; return }
        val v = parse(t)
        if (v == null) { bad = true; return }
        bad = false
        text = display(v)
        if (v != lastSent) { lastSent = v; commit(v) }
    }
    // Leaving the row (Done, collapse) removes the field before its blur
    // lands: whatever was typed still counts.
    DisposableEffect(Unit) { onDispose { commitNow() } }
    val outline = if (bad) MaterialTheme.colorScheme.error
                  else MaterialTheme.colorScheme.outlineVariant
    Row(
        modifier
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, outline, RoundedCornerShape(8.dp))
            .padding(start = 10.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) Text(
                placeholder,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
            )
            BasicTextField(
                value           = text,
                onValueChange   = { text = it; bad = false },
                singleLine      = true,
                textStyle       = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush     = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commitNow() }),
                modifier        = Modifier.fillMaxWidth()
                    .onFocusChanged { f ->
                        if (f.isFocused) hadFocus = true
                        else if (hadFocus) commitNow()
                    }
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && (ev.key == Key.Enter || ev.key == Key.NumPadEnter)) {
                            commitNow(); true
                        } else false
                    },
            )
        }
        Box(
            Modifier.size(28.dp).clip(RoundedCornerShape(6.dp)).clickable { pick = true },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.KeyboardArrowDown, contentDescription = "Pick",
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
        }
    }
    if (pick) picker { pick = false }
}

/** "HH:00" for the next full hour — a real moment to adjust. */
private fun nextFullHour(): String {
    val cal = java.util.Calendar.getInstance()
    return "%02d:00".format((cal.get(java.util.Calendar.HOUR_OF_DAY) + 1).coerceAtMost(23))
}

/** Where a separate reminder starts: half an hour before [main] on its
 *  day; if [main] has no time yet, today at the next full hour. */
internal fun reminderBefore(main: AlarmEditItem): AlarmEditItem = when {
    main.type == "none" && main.date.isBlank() -> AlarmEditItem(type = "once", time = nextFullHour(), date = todayIsoDate())
    main.type == "none" -> AlarmEditItem(type = "once", time = nextFullHour(), date = main.date)
    main.type == "once" -> AlarmEditItem(type = "once", time = minutesBefore(main.time, 30), date = main.date)
    else                -> AlarmEditItem(type = "once", time = minutesBefore(main.time, 30))
}

@Composable
private fun TimeHeader(
    label: String, armed: Boolean, onArmed: (Boolean) -> Unit, onRemove: (() -> Unit)?,
    enabled: Boolean = true,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        SmallSwitch(checked = armed, enabled = enabled, onCheckedChange = onArmed)
        if (onRemove != null) IconButton(onClick = onRemove) {
            Icon(Icons.Outlined.Close, contentDescription = "Remove this time")
        }
    }
}

/**
 * THE ARM SWITCH, DEMOTED (Jim, 2026-09-23: "the switch is wayyy too
 * prominent … deprioritize the switch"). A full Material switch beside
 * every reminder's name made arming look like the point of the row; it
 * is a detail of the TIME, so it sits small on the time's own line. The
 * 48 dp touch halo is dropped with it — the row is the tap target, the
 * switch a small thing within it.
 */
@Composable
internal fun SmallSwitch(
    checked        : Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled        : Boolean = true,
    modifier       : Modifier = Modifier,
) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Box(modifier.size(width = 36.dp, height = 22.dp), contentAlignment = Alignment.Center) {
            Switch(
                checked         = checked,
                enabled         = enabled,
                onCheckedChange = onCheckedChange,
                modifier        = Modifier.scale(0.68f),
            )
        }
    }
}

/** One line for all of an item's times: "Wed 24 Sep at 17:00 · +1 reminder"
 *  ("" for a reminder that is only its words — no time is said by having
 *  none; a switched-off reminder is counted, the row's own "off" says the
 *  rest). */
fun reminderTimesSummary(item: ReminderEditItem): String {
    val n = item.also.size
    val more = when (n) { 0 -> ""; 1 -> "+1 reminder"; else -> "+$n reminders" }
    return listOf(scheduleSummary(item.schedule), more).filter { it.isNotBlank() }.joinToString(" · ")
}

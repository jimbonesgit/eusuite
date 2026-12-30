package com.eumeter.ui.reminder

import com.eumeter.look.EuLabel
import androidx.compose.ui.text.style.TextOverflow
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
import com.eumeter.look.EuShapes
import com.eumeter.look.EuSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import com.eumeter.ui.time.assumedDayLabel
import com.eumeter.ui.time.scheduleHasPassed
import com.eumeter.ui.time.toSpec
import com.eumeter.ui.time.IntervalFields
import com.eumeter.ui.time.MonthDaysRow
import com.eumeter.ui.time.RandomFields
import com.eumeter.ui.time.SegmentedSelector
import com.eumeter.ui.time.TimePickerDialog
import com.eumeter.ui.time.WeekdayRow
import com.eumeter.ui.time.assumedDayIso
import com.eumeter.ui.time.isoDateLabel
import com.eumeter.ui.time.typedFieldCommitOnLeave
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
    // a reminder with a year of single days (an event's, by eucalendar) does not draw them all at once
    var shown by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(TIMES_DRAWN) }
    // A separate reminder starts half an hour before the item's own time,
    // on its day — the "event at 5, remind at 4:30" case, ready to adjust.
    fun addReminder() {
        if (item.also.size >= shown) shown = Int.MAX_VALUE
        updateItem { copy(also = also + ReminderExtraTime(schedule = reminderBefore(schedule))) }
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
        promptDay = true,
    )
    item.also.forEachIndexed { k, extra ->
        if (k >= shown) return@forEachIndexed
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
            promptDay = true,
        )
    }
    if (item.also.size > shown) androidx.compose.material3.TextButton(onClick = { shown = Int.MAX_VALUE }) { com.eumeter.look.EuLabel("${item.also.size - shown} more times") }
}

/**
 * ONE schedule, compactly: `[ time ]  No repeat ▾            More ▾`.
 *
 * A TIME ALONE IS THE PLAIN CASE: it fires the next time the clock reads it
 * (Jim, 2026-10-02: "should default to only needing time — it's next that
 * time hits — with an option for schedule ahead"). REPEAT IS ALWAYS IN VIEW,
 * one quiet selector that reads "No repeat" until a repeat is chosen, and
 * the way back to plain is the same selector ("once" was a bad word for it,
 * and a repeat opened from More could not be found again). THE DAY IS
 * ALWAYS IN VIEW for a one-off: ghosted as the day it is assumed to be
 * ("Today" while the time is ahead, "Tomorrow" once it has passed) until a
 * day is chosen, with a ✕ back to assumed, and a quiet note when the chosen
 * moment is already behind the clock (Jim, 2026-10-09: "don't have pick a
 * day in more… it's never hidden, just assumes it's next of the time unless
 * specified a day otherwise. Give a lil message also if in the past").
 * Whatever More opens, a ✕ closes. Shared by reminders and alarms.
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
    /** The host's own More entries (an alarm's message, sound…): label →
     *  what a tap reveals. Listed after the schedule's own. */
    extras       : List<Pair<String, () -> Unit>> = emptyList(),
    /** TIME, THEN DAY (Jim, 2026-11-30: "date prompts immediately upon
     *  selecting a time in a reminder or reminder manager"): a time picked
     *  on the dial opens the calendar at once (a TYPED time leaves the
     *  keyboard flow alone — the day field is right below it), on the day it would otherwise be assumed to be — a close
     *  keeps that. Reminders ask; an alarm's day is nearly always "next",
     *  so it doesn't (WhenPick). */
    promptDay    : Boolean = false,
) {
    var more by remember { mutableStateOf(false) }
    var dayPrompt by remember { mutableStateOf(false) }
    val recurring = item.type != "none" && item.type != "once"
    val dayUnit = item.everyUnit == "days" || item.everyUnit == "weeks"
    val showTime = (item.type != "interval" || dayUnit) && item.type != "random"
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
                    onPick = { t ->
                        update { copy(type = if (type == "none") "once" else type, time = t) }
                        if (promptDay && showDate) dayPrompt = true
                    },
                    onDismiss = close,
                )
            },
            modifier    = Modifier.width(86.dp),
        )
        if (showTime) Spacer(Modifier.width(6.dp))
        RepeatChooser(item, update)
        Spacer(Modifier.weight(1f))
        TextButton(onClick = { more = !more }) {
            Text("More", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            Icon(
                if (more) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                contentDescription = null, modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    // THE DAY, always on its own line for a one-off: assumed (ghosted
    // "Today"/"Tomorrow") until chosen; chosen, it carries the ✕ back to
    // assumed and, when the moment is already gone, says so.
    if (showDate) Row(
        Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QuietField(
            committed   = item.date,
            placeholder = assumedDayLabel(item.type, item.time),
            parse       = { parseTypedDate(it) },
            display     = { isoDateLabel(it) },
            onCommit    = { d -> update { copy(date = d ?: "") } },
            picker      = { close ->
                DatePickDialog(value = item.date, onPick = { d -> update { copy(date = d) } }, onDismiss = close)
            },
            modifier    = Modifier.width(150.dp),
        )
        if (item.date.isNotBlank()) IconButton(onClick = { update { copy(date = "") } }) {
            Icon(Icons.Outlined.Close, contentDescription = "No particular day", modifier = Modifier.size(18.dp))
        }
    }
    // THE DAY, ASKED RIGHT AFTER THE TIME: opened on the chosen day, or on
    // the one it would be assumed to be; a close keeps whatever is there.
    if (dayPrompt) DatePickDialog(
        value = item.date.ifBlank { assumedDayIso(item.time) },
        onPick = { d -> update { copy(date = d) } },
        onDismiss = { dayPrompt = false },
    )
    // ALREADY BEHIND THE CLOCK: say so, and offer the fix in one tap. Clearing
    // the chosen day puts it back on "the next time the clock reads it" —
    // tomorrow, for a time already past today.
    if (showDate && scheduleHasPassed(item.type, item.time, item.date)) Row(
        Modifier.fillMaxWidth().padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            passedNote(item.time, item.date),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f, fill = false),
        )
        TextButton(onClick = { update { copy(date = "") } }) {
            Text("Set it", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
        }
    }
    // THE POP-OUT: the rarer things, only when asked for.
    if (more) Column(Modifier.fillMaxWidth().padding(start = 4.dp)) {
        TextButton(onClick = { more = false; onAddReminder() }) {
            Text(addLabel, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
        extras.forEach { (label, reveal) ->
            TextButton(onClick = { more = false; reveal() }) {
                Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    // A repeat's own detail, for as long as it repeats.
    if (recurring) Column(Modifier.fillMaxWidth().padding(start = 4.dp, top = 4.dp, bottom = 4.dp)) {
        when (item.type) {
            "weekly"   -> WeekdayRow(item = item, updateItem = update)
            "monthly"  -> MonthDaysRow(item = item, updateItem = update)
            "interval" -> IntervalFields(item = item, verb = verb, updateItem = update)
            "random"   -> RandomFields(item = item, verb = verb, updateItem = update)
        }
        // WHEN IT NEXT GOES OFF, for a repeat (a one-off shows its day above;
        // a random window says its own next moment). The engine's own reading
        // of the schedule (AlarmSpec.nextAt), so the line and the ring agree.
        if (item.type != "random") {
            val clockHidden = com.eumeter.look.EuClock.hidden
            val next = remember(item, clockHidden) {
                item.toSpec()?.nextAt(System.currentTimeMillis())?.let {
                    java.text.SimpleDateFormat(if (clockHidden) "EEE yyyy/MM/dd" else "EEE yyyy/MM/dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it))
                }
            }
            if (next != null) Text(
                "Next: $next",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** The words for a one-off whose chosen moment is already gone. */
internal fun passedNote(time: String, date: String, now: java.util.Calendar = java.util.Calendar.getInstance()): String {
    val today = "%04d-%02d-%02d".format(now.get(java.util.Calendar.YEAR), now.get(java.util.Calendar.MONTH) + 1, now.get(java.util.Calendar.DAY_OF_MONTH))
    return if (date == today) "That time has passed today. Set it for tomorrow?"
    else "That day has passed. Set it for the next ${time.ifBlank { "time" }}?"
}

/** "No repeat ▾" / "Daily ▾" / "Weekly Mo, We ▾" — the repeat, and the way
 *  to change or drop it, always in view. */
@Composable
private fun RepeatChooser(item: AlarmEditItem, update: (AlarmEditItem.() -> AlarmEditItem) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val recurring = item.type != "none" && item.type != "once"
    Box {
        TextButton(onClick = { open = true }) {
            Text(
                repeatLabel(item).ifBlank { "No repeat" },
                style = MaterialTheme.typography.labelMedium,
                color = if (recurring) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Icon(
                Icons.Outlined.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf("once" to "No repeat", "daily" to "Daily", "weekly" to "Weekly", "monthly" to "Monthly", "interval" to "Every…", "random" to "Random…")
                .forEach { (key, label) ->
                    com.eumeter.look.EuMenuItem(
                        text = { EuLabel(label) },
                        onClick = {
                            open = false
                            update {
                                when {
                                    // Back to plain: the time stays; a time-less one stays time-less.
                                    key == "once" -> if (type == "none") this else copy(type = "once")
                                    // A window, not a time: the time field steps aside.
                                    key == "random" -> copy(type = "random", date = "")
                                    // A repeat needs a time; a blank one starts at the next
                                    // full hour — a real moment to adjust, never a stale 08:00.
                                    else -> copy(type = key, time = if (type == "none") nextFullHour() else time, date = "")
                                }
                            }
                        },
                    )
                }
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
    // TAKES WHAT IS TYPED, AS IT IS TYPED (Jim, 2026-10-02: "why does
    // this deviate from every other entry field in the app?"). Every reading
    // that makes sense goes up at once; leaving the field only tidies how it
    // reads ("5pm" → "17:00") and marks one that never made sense.
    var text by remember { mutableStateOf(display(committed)) }
    var focused by remember { mutableStateOf(false) }
    var bad by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf(false) }
    // What was saved when typing began: a reading that never made sense puts
    // it back, so a half-typed step ("7:7" on the way to the mistyped "7:75")
    // is never what gets saved behind a red box (walkthrough 2026-11-21).
    var atFocus by remember { mutableStateOf<String?>(null) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val committedNow by rememberUpdatedState(committed)
    val commit by rememberUpdatedState(onCommit)
    // A change from elsewhere (the dial, the calendar, the record) shows,
    // unless the person is typing in this very field.
    LaunchedEffect(committed) { if (!focused) text = display(committed) }
    fun live(t: String) {
        val v = t.trim()
        if (v.isEmpty()) { if (committedNow.isNotEmpty()) commit(null); return }
        parse(v)?.let { if (it != committedNow) commit(it) }
    }
    fun tidy(): Boolean {
        val t = text.trim()
        if (t.isEmpty()) { bad = false; return false }
        // WHAT THE FIELD ITSELF SHOWS IS NOT RE-READ: "Sun 29 Nov" has no
        // year, and reading it back once the day had passed moved the
        // reminder to next year (typedFieldCommitOnLeave).
        if (committedNow.isNotEmpty() && t == display(committedNow).trim()) { bad = false; return true }
        val v = parse(t)
        if (v == null) {
            bad = true
            atFocus?.let { before -> if (before != committedNow) commit(before.ifEmpty { null }) }
            return false
        }
        bad = false
        text = display(v)
        typedFieldCommitOnLeave(t, committedNow, display, parse)?.let { commit(it) }
        return true
    }
    val outline = if (bad) MaterialTheme.colorScheme.error
                  else MaterialTheme.colorScheme.outlineVariant
    Row(
        modifier
            .height(34.dp)
            .clip(EuShapes.Small)
            .border(1.dp, outline, EuShapes.Small)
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
                onValueChange   = { text = it; bad = false; live(it) },
                singleLine      = true,
                textStyle       = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush     = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { tidy() }),
                modifier        = Modifier.fillMaxWidth()
                    .onFocusChanged { f ->
                        val was = focused
                        focused = f.isFocused
                        if (!was && f.isFocused) atFocus = committedNow
                        if (was && !f.isFocused) { tidy(); atFocus = null }
                    }
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && (ev.key == Key.Enter || ev.key == Key.NumPadEnter)) {
                            tidy(); true
                        } else false
                    },
            )
        }
        Box(
            // THE DIAL LETS GO OF THE FIELD. On a phone a tap on the chevron
            // leaves the box focused, and a focused box ignores changes from
            // elsewhere (it is "being typed in"), so a time picked on the
            // dial was saved but the box stayed blank until the manager was
            // left (Jim, 2026-10-22). Releasing focus first lets the
            // pick show at once.
            Modifier.size(28.dp).clip(EuShapes.Small).clickable {
                focusManager.clearFocus()
                focused = false
                pick = true
            },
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
            EuSwitch(
                checked         = checked,
                enabled         = enabled,
                onCheckedChange = onCheckedChange,
                modifier        = Modifier.scale(0.68f),
            )
        }
    }
}

/** How many of a reminder's further times are drawn before "more". */
private const val TIMES_DRAWN = 12

/** One line for all of an item's times: "Wed 24 Sep at 17:00 · +1 reminder"
 *  ("" for a reminder that is only its words — no time is said by having
 *  none; a switched-off reminder is counted, the row's own "off" says the
 *  rest). */
fun reminderTimesSummary(item: ReminderEditItem): String {
    val n = item.also.size
    val more = when (n) { 0 -> ""; 1 -> "+1 reminder"; else -> "+$n reminders" }
    return listOf(scheduleSummary(item.schedule), more).filter { it.isNotBlank() }.joinToString(" · ")
}

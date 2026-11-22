package com.eumeter.euclock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.common.FamilyClock
import com.eumeter.common.FamilyClock.Kind
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import com.eumeter.ui.time.AlarmFormFields
import com.eumeter.ui.time.ClockConfig
import com.eumeter.ui.time.TIMER_DEFAULT_SECS
import com.eumeter.ui.time.TIMER_MODE_COUNTDOWN
import com.eumeter.ui.time.TIMER_MODE_STOPWATCH
import com.eumeter.ui.time.TimerFormWithSound
import com.eumeter.ui.time.alarmAutoName
import com.eumeter.ui.time.formatTimerClock
import com.eumeter.ui.time.parseTimerLength
import com.eumeter.ui.time.timerAutoName
import com.eumeter.ui.time.timerFormProblem
import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.alarmItemsProblem
import com.eumeter.ui.util.alarmsToJson
import com.eumeter.ui.util.firstAlarmTime
import com.eumeter.ui.util.parseAlarmEditItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val DAY_LETTERS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

/** Which of eumeter's own pages "… in eumeter" opens. */
enum class EumeterView { EDIT, REMINDERS, DATA }

/**
 * WHAT DIFFERS AROUND THE ONE EDITOR between the phone and the desktop:
 * the words for whose alarm it is (the phone rings; the desktop notifies,
 * the phone rings), the clock's 12/24 h, and how eumeter's own pages are
 * opened (the phone's seam link, the desktop's family socket). The fields,
 * checks and saving are the same code ([EditorPage]).
 */
class EditorPlace(
    /** The line at the top when the item is eumeter's. */
    val whoseEumeter: String,
    /** …and when it is euclock's own (eumeter absent). */
    val whoseOwn: String,
    /** What deleting an own alarm does, said in the ask. */
    val ownDeleted: String,
    /** eumeter answered before but not now: "Is it still installed?" / "…running?" */
    val eumeterGone: String,
    /** A reminder or named timer asked for while eumeter is absent (only eumeter keeps those). */
    val needsEumeter: String,
    val is24Hour: Boolean,
    val openInEumeter: (FamilyClock.Item, EumeterView) -> Unit,
) {
    companion object {
        /** The phone's words (they were the editor's own before it was shared). */
        fun phone(is24Hour: Boolean, open: (FamilyClock.Item, EumeterView) -> Unit) = EditorPlace(
            whoseEumeter = "In eumeter's record — the same alarm eumeter shows. eumeter rings it.",
            whoseOwn = "euclock's own: eumeter isn't on this phone, so euclock rings it.",
            ownDeleted = "It stops ringing and is removed from euclock.",
            eumeterGone = "eumeter didn't take the change. Is it still installed?",
            needsEumeter = "Reminders and named timers are eumeter's: install eumeter to add one.",
            is24Hour = is24Hour, openInEumeter = open,
        )
        /** The desktop's: a notification here (eumeter desktop's ticker, or euclock's own while eumeter isn't running). */
        fun desktop(open: (FamilyClock.Item, EumeterView) -> Unit) = EditorPlace(
            whoseEumeter = "In eumeter's record — the same alarm eumeter shows. eumeter notifies for it here; the phone rings it.",
            whoseOwn = "euclock's own: eumeter isn't running, so euclock notifies for it while euclock is open.",
            ownDeleted = "It stops and is removed from euclock.",
            eumeterGone = "eumeter didn't take the change. Is it still running?",
            needsEumeter = "Reminders and named timers are eumeter's: start eumeter to add one.",
            is24Hour = true, openInEumeter = open,
        )
    }
}

/**
 * The open editor's say on Back: set while an editor is on screen; the shell's
 * Back calls it first, and true means "I asked, stay". (Shared code has no
 * Back key of its own: the phone's is the Activity's, the desktop's a key.)
 */
object EditorLeave { @Volatile var ask: (() -> Boolean)? = null }

/**
 * EUCLOCK'S EDITOR for one alarm, reminder or timer — eumeter's (written
 * through eumeter's door; eumeter's engine re-arms from it) or, without
 * eumeter, euclock's own. [item] null = a new one of [kind]. ONE EDITOR on
 * the phone and the desktop (shared/, compiled by both): only [place]
 * differs.
 *
 * ONE ALARM, ONE EDITOR (Jim, 2026-11-20: "they are shared and the same"):
 * an alarm and a timer are edited with EUMETER'S OWN FIELDS (ui-core
 * AlarmFormFields / TimerFormWithSound — the very composables eumeter's
 * metric editor draws), over eumeter's own stored shape (the whole `alarms`
 * array, the message, the snoozes, the ring sound with its Random), so the
 * same alarm reads the same in both apps and nothing in eumeter is out of
 * reach here: several times, repeats, every N minutes or days, days of the
 * month, a random window, a dated one-off. euclock adds the On switch.
 * A single reminder keeps its words and one time; a set is managed in
 * eumeter's reminder manager.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnScope.EditorPage(item: FamilyClock.Item?, kind: Kind, eumeter: Boolean, clocks: Clocks, place: EditorPlace, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    var name by remember { mutableStateOf(item?.name.orEmpty()) }
    // a single reminder's one time (euclock's plain shape)
    var times by remember { mutableStateOf(item?.times ?: listOf(FamilyClock.Time(7, 0, once = true))) }
    // an alarm: eumeter's own edit items over its stored array, every kind of time
    var alarmItems by remember { mutableStateOf(alarmItemsOf(item)) }
    var message by remember { mutableStateOf(item?.message.orEmpty()) }
    var sound by remember { mutableStateOf(item?.sound.orEmpty()) }
    // eumeter's snooze field: minutes, comma for several; "" = no snooze. A new alarm: 10 (eumeter's default).
    var snooze by remember { mutableStateOf(if (item == null) "10" else item.snooze.joinToString(",")) }
    var armed by remember { mutableStateOf(item?.armed ?: true) }
    var text by remember { mutableStateOf(item?.lines?.firstOrNull()?.text.orEmpty()) }
    var timerMode by remember { mutableStateOf(if (item?.stopwatch == true) TIMER_MODE_STOPWATCH else TIMER_MODE_COUNTDOWN) }
    var length by remember { mutableStateOf(formatTimerClock(item?.timerSecs?.takeIf { it > 0 } ?: TIMER_DEFAULT_SECS)) }
    var picking by remember { mutableStateOf<Int?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val manager = item?.manager == true

    // LEAVING WITH CHANGES ASKS (before 2026-11-22 Back, the bar's arrow and Cancel all threw a half-set alarm away).
    // "Changed" = anything differs from what the editor opened with; an untouched editor still leaves at once.
    fun fields(): List<Any?> = listOf(name, times, alarmItems, message, sound, snooze, armed, text, timerMode, length)
    val opened = remember { fields() }
    var leaving by remember { mutableStateOf(false) }
    val leave = { if (fields() != opened) leaving = true else onBack() }
    // the shell's own Back (the phone's key, the desktop's Esc) asks here first
    androidx.compose.runtime.DisposableEffect(Unit) {
        val ask = { if (fields() != opened) { leaving = true; true } else false }
        EditorLeave.ask = ask
        onDispose { if (EditorLeave.ask === ask) EditorLeave.ask = null }
    }
    if (leaving) com.eumeter.look.EuConfirm(
        title = "Leave without saving?",
        confirm = "Leave",
        onConfirm = { leaving = false; onBack() },
        onDismiss = { leaving = false },
        text = "What you changed here hasn't been saved.",
        dismiss = "Keep editing",
    )

    val title = when {
        item == null -> when (kind) { Kind.ALARM -> "New alarm"; Kind.REMINDER -> "New reminder"; Kind.TIMER -> "New timer" }
        else -> itemTitle(item)
    }
    EuTopBar(title, onBack = leave) {
        if (item != null) IconButton(onClick = { deleting = true }) { EuDeleteIcon("Delete") }
    }
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp).imePadding()) {
        // WHOSE ALARM THIS IS, said once, at the top (the lists say it too)
        Text(if (eumeter) place.whoseEumeter else place.whoseOwn, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        // only eumeter keeps reminders and named timers: said before the fields, not after a failed save
        if (!eumeter && kind != Kind.ALARM) {
            Spacer(Modifier.height(4.dp))
            Text(place.needsEumeter, style = MaterialTheme.typography.bodySmall, color = c.error)
        }
        Spacer(Modifier.height(8.dp))
        when (kind) {
            Kind.ALARM -> AlarmFormFields(
                name = name, onName = { name = it },
                items = alarmItems, onItems = { alarmItems = it },
                message = message, onMessage = { message = it },
                sound = sound, onSound = { sound = it },
                snooze = snooze, onSnooze = { snooze = it },
                footer = "Rings the next time the clock reads this.",
            )
            Kind.TIMER -> TimerFormWithSound(
                name = name, onName = { name = it },
                mode = timerMode, onMode = { timerMode = it },
                length = length, onLength = { length = it },
                sound = sound, onSound = { sound = it },
            )
            Kind.REMINDER -> {
                if (manager) {
                    Text("A set of ${item!!.lines.size} reminders. Each one is switched on or off in the list; the set itself is edited in eumeter's reminder manager.",
                        style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                } else {
                    OutlinedTextField(text, { text = it }, label = { Text("Reminder") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(16.dp))
                    EuSection("Time", "When it reminds you")
                    for ((i, t) in times.withIndex()) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { picking = i }) { Text(t.hhmm, style = MaterialTheme.typography.headlineMedium.merge(TabularFigures)) }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(selected = t.once, onClick = { times = times.toMutableList().also { l -> l[i] = t.copy(once = !t.once, days = emptySet(), date = null) } },
                                label = { EuLabel("Once") })
                            DAY_LETTERS.forEachIndexed { d, w ->
                                val on = !t.once && (t.days.isEmpty() || (d + 1) in t.days)
                                FilterChip(selected = on, onClick = {
                                    val cur = if (t.once || t.days.isEmpty()) (if (t.once) emptySet() else (1..7).toSet()) else t.days
                                    val next = if ((d + 1) in cur) cur - (d + 1) else cur + (d + 1)
                                    times = times.toMutableList().also { l -> l[i] = t.copy(once = false, date = null, days = if (next.size == 7) emptySet() else next) }
                                }, label = { EuLabel(w) })
                            }
                        }
                        Text(FamilyClock.describe(t), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                }
            }
        }

        if (kind == Kind.ALARM) {
            Spacer(Modifier.height(12.dp))
            EuSwitchRow("On", armed, { armed = it })
        }

        problem?.let { Spacer(Modifier.height(8.dp)); Text(it, color = c.error, style = MaterialTheme.typography.bodySmall) }

        if (eumeter && item != null) {
            Spacer(Modifier.height(20.dp))
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { place.openInEumeter(item, if (manager) EumeterView.REMINDERS else EumeterView.EDIT) }) {
                    EuLabel(if (manager) "Manage in eumeter" else "Edit in eumeter")
                }
                TextButton(onClick = { place.openInEumeter(item, EumeterView.DATA) }) { EuLabel("Data in eumeter") }
            }
        }
    }
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = leave) { EuLabel("Cancel") }
        Spacer(Modifier.padding(4.dp))
        FilledTonalButton(onClick = {
            // eumeter's own checks, word for word
            problem = when (kind) {
                Kind.ALARM -> alarmItemsProblem(alarmItems)
                Kind.TIMER -> timerFormProblem(timerMode, length)
                Kind.REMINDER -> if (!manager && text.isBlank()) "Say what to remind you of." else null
            }
            if (problem != null) return@FilledTonalButton
            val edit = when (kind) {
                // the name as eumeter's editor saves it: left blank, the first time names it ("Alarm 07:30")
                Kind.ALARM -> FamilyClock.Edit(uid = item?.uid, kind = kind,
                    name = name.trim().ifBlank { alarmAutoName(firstAlarmTime(alarmItems)) },
                    alarms = alarmsToJson(alarmItems).toString(), message = message.trim(),
                    snooze = snooze.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it > 0 },
                    armed = armed, sound = sound)
                Kind.REMINDER -> if (manager) FamilyClock.Edit(uid = item?.uid, kind = kind)
                    else FamilyClock.Edit(uid = item?.uid, kind = kind, text = text.trim(), times = times.take(1), armed = true)
                Kind.TIMER -> FamilyClock.Edit(uid = item?.uid, kind = kind,
                    name = name.trim().ifBlank { timerAutoName(timerMode) },
                    timerSecs = if (timerMode == TIMER_MODE_COUNTDOWN) parseTimerLength(length) else null,
                    stopwatch = timerMode == TIMER_MODE_STOPWATCH, sound = sound)
            }
            scope.launch {
                val ok = clocks.save(edit)
                if (ok) onBack() else problem = if (eumeter) place.eumeterGone else "Couldn't save."
            }
        }) { EuLabel("Save") }
    }

    picking?.let { i ->
        val t = times.getOrNull(i)
        if (t == null) picking = null else TimeDialog(t.hour, t.minute, place.is24Hour, onPick = { h, m ->
            times = times.toMutableList().also { l -> l[i] = t.copy(hour = h, minute = m) }; picking = null
        }, onDismiss = { picking = null })
    }
    if (deleting && item != null) EuConfirm(
        title = "Delete ${itemTitle(item)}?",
        text = if (eumeter) "It is archived in eumeter and stops ringing. It can be brought back from eumeter's archive, with its history."
            else place.ownDeleted,
        confirm = "Delete", destructive = true,
        onConfirm = { deleting = false; scope.launch { withContext(Dispatchers.IO) { clocks.delete(item) }; onBack() } },
        onDismiss = { deleting = false },
    )
}

/**
 * An alarm's times as eumeter's own edit items: from its stored array (the
 * whole of it), or — from an eumeter too old to send the array — its plain
 * times. A new alarm starts as eumeter's does: one empty time.
 */
private fun alarmItemsOf(item: FamilyClock.Item?): List<AlarmEditItem> {
    val stored = when {
        item == null -> ""
        item.alarms.isNotBlank() -> item.alarms
        else -> org.json.JSONArray().apply { item.times.forEach { put(ClockConfig.storedOf(it)) } }.toString()
    }
    val items = if (stored.isBlank()) emptyList() else parseAlarmEditItems(ClockConfig.withAlarms("{}", stored))
    return items.ifEmpty { listOf(AlarmEditItem(type = "none")) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(hour: Int, minute: Int, is24Hour: Boolean, onPick: (Int, Int) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(hour, minute, is24Hour = is24Hour)
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { TimePicker(state) },
        confirmButton = { TextButton(onClick = { onPick(state.hour, state.minute) }) { EuLabel("Set") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}


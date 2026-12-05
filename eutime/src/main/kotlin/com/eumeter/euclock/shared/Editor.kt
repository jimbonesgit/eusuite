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
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.eumeter.ui.util.alarmSnoozeProblem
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
    /**
     * What an alarm or timer of eutime's OWN can't do on this device, said
     * where it is set (null = nothing to warn of: the phone rings it). Who
     * rings what is otherwise one line in Settings, not the top of every
     * screen (usability 2026-11-21, U60).
     */
    val ownCaveat: String?,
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
        /**
         * THE DESKTOP'S OWN ALARM, SAID PLAINLY (usability U62): it is one
         * notification, without a sound, and only while eutime is open —
         * nothing like the phone's ring. Said in the editor and over the list
         * for as long as it is eutime's own that would notify.
         */
        const val OWN_ON_DESKTOP = "On this computer an alarm or timer of eutime's own is a notification without a sound, and only while eutime is open. For one that must wake you, use the phone."

        /** The phone's words (they were the editor's own before it was shared). */
        fun phone(is24Hour: Boolean, open: (FamilyClock.Item, EumeterView) -> Unit) = EditorPlace(
            ownCaveat = null,
            ownDeleted = "It stops ringing and is removed from eutime.",
            eumeterGone = "eumeter didn't take the change. Is it still installed?",
            needsEumeter = "Reminders are kept by eumeter, and eumeter isn't answering: this one can't be saved here.",
            is24Hour = is24Hour, openInEumeter = open,
        )
        /** The desktop's: a notification here (eumeter desktop's ticker, or eutime's own while eumeter isn't running). */
        fun desktop(open: (FamilyClock.Item, EumeterView) -> Unit) = EditorPlace(
            ownCaveat = OWN_ON_DESKTOP,
            ownDeleted = "It stops and is removed from eutime.",
            eumeterGone = "eumeter didn't take the change. Is it still running?",
            needsEumeter = "Reminders are kept by eumeter, and eumeter isn't running: this one can't be saved here.",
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
 * EUTIME'S EDITOR for one alarm, reminder or timer — eumeter's (written
 * through eumeter's door; eumeter's engine re-arms from it) or, without
 * eumeter, eutime's own. [item] null = a new one of [kind]. ONE EDITOR on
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
 * month, a random window, a dated one-off. eutime adds the On switch.
 * A single reminder keeps its words and one time; a set is managed in
 * eumeter's reminder manager.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnScope.EditorPage(item: FamilyClock.Item?, kind: Kind, eumeter: Boolean, clocks: Clocks, place: EditorPlace, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    // WHAT IS TYPED HERE OUTLIVES THE PROCESS (usability 2026-11-21, F2): every field is kept with the
    // screen's saved state, so a half-set alarm is still there after Android ends eutime behind another app.
    // keyed by WHAT is edited: a draft kept for one alarm can never come back in another's editor
    val k = "editor:${kind.name}:${item?.uid.orEmpty()}:"
    var name by rememberSaveable(key = k + "name") { mutableStateOf(item?.name.orEmpty()) }
    // a single reminder's one time (eutime's plain shape)
    var times by rememberSaveable(stateSaver = TimesSaver, key = k + "times") { mutableStateOf(item?.times ?: listOf(FamilyClock.Time(7, 0, once = true))) }
    // an alarm: eumeter's own edit items over its stored array, every kind of time
    var alarmItems by rememberSaveable(stateSaver = AlarmItemsSaver, key = k + "alarmItems") { mutableStateOf(alarmItemsOf(item)) }
    var message by rememberSaveable(key = k + "message") { mutableStateOf(item?.message.orEmpty()) }
    var sound by rememberSaveable(key = k + "sound") { mutableStateOf(item?.sound.orEmpty()) }
    // eumeter's snooze field: minutes, comma for several; "" = no snooze. A new alarm: 10 (eumeter's default).
    var snooze by rememberSaveable(key = k + "snooze") { mutableStateOf(if (item == null) "10" else item.snooze.joinToString(",")) }
    var armed by rememberSaveable(key = k + "armed") { mutableStateOf(item?.armed ?: true) }
    var text by rememberSaveable(key = k + "text") { mutableStateOf(item?.lines?.firstOrNull()?.text.orEmpty()) }
    var timerMode by rememberSaveable(key = k + "timerMode") { mutableStateOf(if (item?.stopwatch == true) TIMER_MODE_STOPWATCH else TIMER_MODE_COUNTDOWN) }
    var length by rememberSaveable(key = k + "length") { mutableStateOf(formatTimerClock(item?.timerSecs?.takeIf { it > 0 } ?: TIMER_DEFAULT_SECS)) }
    var picking by remember { mutableStateOf<Int?>(null) }
    var datePicking by remember { mutableStateOf<Int?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val manager = item?.manager == true

    // LEAVING WITH CHANGES ASKS (before 2026-11-22 Back, the bar's arrow and Cancel all threw a half-set alarm away).
    // "Changed" = anything differs from what the editor opened with; an untouched editor still leaves at once.
    fun fields(): List<Any?> = listOf(name, times, alarmItems, message, sound, snooze, armed, text, timerMode, length)
    // what it opened with, as a figure that is kept with the fields: after the process was ended, "changed" still means changed
    val opened = rememberSaveable(key = k + "opened") { fields().hashCode() }
    fun changed() = fields().hashCode() != opened
    var leaving by remember { mutableStateOf(false) }
    val leave = { if (changed()) leaving = true else onBack() }
    // the shell's own Back (the phone's key, the desktop's Esc) asks here first
    androidx.compose.runtime.DisposableEffect(Unit) {
        val ask = { if (changed()) { leaving = true; true } else false }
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
    // only eumeter keeps reminders (the lists offer a new one only while it answers; this is one opened as it went away)
    val cannotSave = !eumeter && kind == Kind.REMINDER
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
        if (cannotSave) {
            Text(place.needsEumeter, style = MaterialTheme.typography.bodySmall, color = c.error)
            Spacer(Modifier.height(8.dp))
        } else if (!eumeter && place.ownCaveat != null) {
            Text(place.ownCaveat, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
        }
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
                    com.eumeter.look.EuOutlinedTextField(text, { text = it }, label = { Text("Reminder") }, modifier = Modifier.fillMaxWidth())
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
            // AN ALARM OR REMINDER MADE HERE HAS NO TILE ON A HOME UNASKED (Jim, 2026-11-22: "also wait for put on home
            // when new"): it is in eutime's list and rings from there; this is the way onto a home, as for a timer.
            if (kind != Kind.TIMER) {
                if (item.tile) Text("On eumeter's home too: its tile there is this same ${if (kind == Kind.ALARM) "alarm" else "reminder"}.",
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
                else PutOnHome(clocks, FamilyClock.itemLink(item.uid), itemTitle(item))
            }
        }
    }
    // why it wasn't saved, beside the button that was pressed (inside the scrolling fields it could be out of sight)
    problem?.let { Text(it, color = c.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) }
    // SAVE IS NEVER UNDER THE KEYBOARD (U20): the bar itself rides above it, and the fields scroll in what is left
    Row(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = leave) { EuLabel("Cancel") }
        Spacer(Modifier.padding(4.dp))
        FilledTonalButton(enabled = !cannotSave, onClick = {
            // eumeter's own checks, word for word (a mistyped snooze — "ten" — used to save as NO snooze: U113)
            problem = when (kind) {
                Kind.ALARM -> alarmItemsProblem(alarmItems) ?: alarmSnoozeProblem(snooze)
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
            // TIME, THEN DAY (Jim, 2026-11-30): a one-off's day is asked at once, as in eumeter's editors
            if (t.once) datePicking = i
        }, onDismiss = { picking = null })
    }
    datePicking?.let { i ->
        val t = times.getOrNull(i)
        if (t == null || !t.once) datePicking = null else com.eumeter.ui.time.DatePickDialog(
            // opened on its day, or on the one it would be assumed to be (today while the time is ahead, else tomorrow)
            value = t.date ?: com.eumeter.ui.time.assumedDayIso(t.hhmm),
            onPick = { d -> times = times.toMutableList().also { l -> l[i] = l[i].copy(date = d) } },
            onDismiss = { datePicking = null },
        )
    }
    if (deleting && item != null) EuConfirm(
        title = "Delete ${itemTitle(item)}?",
        text = if (eumeter) "It is archived in eumeter and stops ringing. It can be brought back from eumeter's archive, with its history."
            else place.ownDeleted,
        confirm = "Delete", destructive = true,
        onConfirm = {
            deleting = false
            // a delete that didn't take is said and the editor stays: it never looked deleted while it still rings
            scope.launch { if (withContext(Dispatchers.IO) { clocks.delete(item) }) onBack() else problem = if (eumeter) place.eumeterGone else "Couldn't delete it." }
        },
        onDismiss = { deleting = false },
    )
}

/** A single reminder's times, kept with the screen as the seam's own JSON. */
private val TimesSaver = Saver<List<FamilyClock.Time>, String>(
    save = { l -> org.json.JSONArray().apply { l.forEach { put(it.toJson()) } }.toString() },
    restore = { t -> runCatching { org.json.JSONArray(t).let { a -> (0 until a.length()).mapNotNull { FamilyClock.Time.from(a.optJSONObject(it)) } } }.getOrNull() },
)

/** An alarm's edit items, kept with the screen as eumeter's stored `alarms` array (what Save writes). */
private val AlarmItemsSaver = Saver<List<AlarmEditItem>, String>(
    save = { alarmsToJson(it).toString() },
    restore = { t -> parseAlarmEditItems(ClockConfig.withAlarms("{}", t)).ifEmpty { listOf(AlarmEditItem(type = "none")) } },
)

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


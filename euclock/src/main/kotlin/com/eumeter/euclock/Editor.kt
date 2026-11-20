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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.eumeter.common.FamilyClock
import com.eumeter.common.FamilyClock.Kind
import com.eumeter.euclock.core.TimeText
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val DAY_LETTERS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val SNOOZES = listOf(5, 10, 15, 20, 30)

/**
 * EUCLOCK'S RICHER EDITOR for one alarm, reminder or timer — eumeter's
 * (written through eumeter's door; eumeter's engine re-arms from it) or, on a
 * phone without eumeter, euclock's own. [item] null = a new one of [kind].
 *
 * Several times, each with its days or once; the words on the ring; which
 * snoozes are offered; on or off. What eumeter has that euclock doesn't draw
 * (every N minutes, days of the month, a random window, the ring sound) stays
 * as it is and is one tap away: "Edit in eumeter".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnScope.EditorPage(item: FamilyClock.Item?, kind: Kind, eumeter: Boolean, ringing: Ringing, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    var name by remember { mutableStateOf(item?.name.orEmpty()) }
    var times by remember { mutableStateOf(item?.times ?: if (kind == Kind.TIMER) emptyList() else listOf(FamilyClock.Time(7, 0, once = true))) }
    var message by remember { mutableStateOf(item?.message.orEmpty()) }
    var snooze by remember { mutableStateOf(item?.snooze?.toSet() ?: setOf(10)) }
    var armed by remember { mutableStateOf(item?.armed ?: true) }
    var text by remember { mutableStateOf(item?.lines?.firstOrNull()?.text.orEmpty()) }
    var length by remember { mutableStateOf(item?.timerSecs?.takeIf { it > 0 }?.let { TimeText.watch(it * 1000, tenths = false) } ?: "5:00") }
    var picking by remember { mutableStateOf<Int?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val manager = item?.manager == true

    val title = when {
        item == null -> when (kind) { Kind.ALARM -> "New alarm"; Kind.REMINDER -> "New reminder"; Kind.TIMER -> "New timer" }
        else -> itemTitle(item)
    }
    EuTopBar(title, onBack = onBack) {
        if (item != null) IconButton(onClick = { deleting = true }) { EuDeleteIcon("Delete") }
    }
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp).imePadding()) {
        if (kind == Kind.REMINDER) {
            if (manager) {
                Text("A set of ${item!!.lines.size} reminders. Each one is switched on or off in the list; the set itself is edited in eumeter's reminder manager.",
                    style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            } else OutlinedTextField(text, { text = it }, label = { Text("Reminder") }, modifier = Modifier.fillMaxWidth())
        } else OutlinedTextField(name, { name = it }, label = { Text("Name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())

        if (kind == Kind.TIMER) {
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(length, { length = it }, label = { Text("Length") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Minutes, or m:ss, or h:mm:ss") })
        }

        if (kind != Kind.TIMER && !manager) {
            Spacer(Modifier.height(16.dp))
            EuSection("Times", if (kind == Kind.REMINDER) "When it reminds you" else "Each one rings; pick its days, or once")
            for ((i, t) in times.withIndex()) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { picking = i }) { Text(t.hhmm, style = MaterialTheme.typography.headlineMedium.merge(TabularFigures)) }
                    Spacer(Modifier.weight(1f))
                    if (times.size > 1 || kind == Kind.ALARM) IconButton(onClick = { times = times.toMutableList().also { it.removeAt(i) } }) { EuDeleteIcon("Remove this time") }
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
            if (kind == Kind.ALARM) TextButton(onClick = { times = times + FamilyClock.Time(8, 0) }) { EuLabel("Another time") }
            if ((item?.other ?: 0) > 0) Text(
                "${item!!.other} more ${if (item.other == 1) "time" else "times"} in eumeter (an interval, days of the month or a random window) — kept as they are.",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
            )
        }

        if (kind == Kind.ALARM) {
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(message, { message = it }, label = { Text("Words on the ring (optional)") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            EuSection("Snooze", "The snoozes the ring offers; none = no snooze")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (m in SNOOZES) FilterChip(selected = m in snooze, onClick = { snooze = if (m in snooze) snooze - m else snooze + m }, label = { EuLabel("$m min") })
            }
            Spacer(Modifier.height(12.dp))
            EuSwitchRow("On", armed, { armed = it })
        }

        problem?.let { Spacer(Modifier.height(8.dp)); Text(it, color = c.error, style = MaterialTheme.typography.bodySmall) }

        if (eumeter && item != null) {
            Spacer(Modifier.height(20.dp))
            HorizontalDivider()
            Spacer(Modifier.height(8.dp))
            Text("In eumeter's record; eumeter rings it.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { if (manager) Eumeter.openReminders(ctx, item.uid, item.name) else Eumeter.openEditor(ctx, item.uid, item.name) }) {
                    EuLabel(if (manager) "Manage in eumeter" else "Edit in eumeter")
                }
                TextButton(onClick = { Eumeter.openData(ctx, item.uid, item.name) }) { EuLabel("Data in eumeter") }
            }
        }
    }
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onBack) { EuLabel("Cancel") }
        Spacer(Modifier.padding(4.dp))
        FilledTonalButton(onClick = {
            val secs = if (kind == Kind.TIMER) parseLength(length) else null
            problem = when {
                kind == Kind.TIMER && secs == null -> "That isn't a length."
                kind == Kind.ALARM && times.isEmpty() && (item?.other ?: 0) == 0 -> "Pick a time."
                kind == Kind.REMINDER && !manager && text.isBlank() -> "Say what to remind you of."
                else -> null
            }
            if (problem != null) return@FilledTonalButton
            val edit = when (kind) {
                Kind.ALARM -> FamilyClock.Edit(uid = item?.uid, kind = kind, name = name.trim(), times = times,
                    message = message.trim(), snooze = snooze.sorted(), armed = armed)
                Kind.REMINDER -> if (manager) FamilyClock.Edit(uid = item?.uid, kind = kind)
                    else FamilyClock.Edit(uid = item?.uid, kind = kind, text = text.trim(), times = times.take(1), armed = true)
                Kind.TIMER -> FamilyClock.Edit(uid = item?.uid, kind = kind, name = name.trim(), timerSecs = secs)
            }
            scope.launch {
                val ok = ringing.save(edit)
                if (ok) onBack() else problem = if (eumeter) "eumeter didn't take the change. Is it still installed?" else "Couldn't save."
            }
        }) { EuLabel("Save") }
    }

    picking?.let { i ->
        val t = times.getOrNull(i)
        if (t == null) picking = null else TimeDialog(t.hour, t.minute, onPick = { h, m ->
            times = times.toMutableList().also { l -> l[i] = t.copy(hour = h, minute = m) }; picking = null
        }, onDismiss = { picking = null })
    }
    if (deleting && item != null) EuConfirm(
        title = "Delete ${itemTitle(item)}?",
        text = if (eumeter) "It is archived in eumeter and stops ringing. It can be brought back from eumeter's archive, with its history."
            else "It stops ringing and is removed from euclock.",
        confirm = "Delete", destructive = true,
        onConfirm = { deleting = false; scope.launch { withContext(Dispatchers.IO) { ringing.delete(item) }; onBack() } },
        onDismiss = { deleting = false },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(hour: Int, minute: Int, onPick: (Int, Int) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(hour, minute, is24Hour = android.text.format.DateFormat.is24HourFormat(LocalContext.current))
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { TimePicker(state) },
        confirmButton = { TextButton(onClick = { onPick(state.hour, state.minute) }) { EuLabel("Set") } },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

fun parseLength(text: String): Long? = TimeText.parseLength(text)

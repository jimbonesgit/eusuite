package com.eumeter.euclock.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.common.FamilyClock
import com.eumeter.common.FamilyClock.Kind
import com.eumeter.euclock.core.TimeText
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import androidx.compose.material3.Icon
import kotlinx.coroutines.launch

private val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

/** One time line while it is being edited: "07:30", its weekdays (1 = Monday), once. */
private class TimeDraft(hhmm: String, days: Set<Int>, once: Boolean) {
    var text by mutableStateOf(hhmm)
    var days by mutableStateOf(days)
    var once by mutableStateOf(once)
    fun time(): FamilyClock.Time? = FamilyClock.Time.parse(text, if (once) emptySet() else days, once)
}

/**
 * THE DESKTOP EDITOR for an alarm, a reminder or a timer — the fields of the
 * phone's euclock editor (several times, days or once, words, snoozes, on),
 * typed rather than dialled. It writes through [DeskClocks]: into eumeter
 * when eumeter runs, else euclock's own alarm.
 *
 * NOT YET SHARED with the phone's Editor.kt: that file was being changed by
 * the sound-picker work when this was written (2026-11-20). Once that lands,
 * the two should become one editor in shared/ (docs/DESKTOP_PARITY.md).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnScope.DeskEditorPage(item: FamilyClock.Item?, kind: Kind, eumeter: Boolean, clocks: DeskClocks, onBack: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(item?.name.orEmpty()) }
    var message by remember { mutableStateOf(item?.message.orEmpty()) }
    var words by remember { mutableStateOf(item?.lines?.firstOrNull()?.text.orEmpty()) }
    var snooze by remember { mutableStateOf((item?.snooze ?: listOf(10)).joinToString(", ")) }
    var armed by remember { mutableStateOf(item?.armed ?: true) }
    var length by remember { mutableStateOf(item?.timerSecs?.takeIf { it > 0 }?.let { (it / 60).toString() } ?: "5") }
    var stopwatch by remember { mutableStateOf(item?.stopwatch ?: false) }
    val times = remember {
        mutableStateListOf<TimeDraft>().apply {
            (item?.times ?: emptyList()).forEach { add(TimeDraft(it.hhmm, it.days, it.once)) }
            if (isEmpty() && kind != Kind.TIMER) add(TimeDraft("07:00", emptySet(), false))
        }
    }
    var deleting by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val manager = item?.manager == true
    val title = when { item == null -> "New " + kind.name.lowercase(); else -> item.name.ifBlank { kind.name.lowercase().replaceFirstChar { it.uppercase() } } }

    EuTopBar(title, onBack = onBack) {
        if (item != null) IconButton(onClick = { deleting = true }) { EuDeleteIcon("Delete") }
    }
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp).widthIn(max = 640.dp)) {
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        when (kind) {
            Kind.TIMER -> {
                EuSwitchRow("Counts up (a stopwatch)", stopwatch, { stopwatch = it })
                if (!stopwatch) OutlinedTextField(length, { length = it }, label = { Text("Length") }, singleLine = true,
                    supportingText = { Text(TimeText.parseLength(length)?.let { TimeText.length(it * 1000) } ?: "Minutes, or m:ss, or h:mm:ss") },
                    modifier = Modifier.fillMaxWidth())
            }
            else -> {
                if (manager) Text("A set of ${item?.lines?.size ?: 0} reminders: each is switched on the Alarms tab; the set is edited in eumeter.",
                    style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                else {
                    if (kind == Kind.REMINDER) OutlinedTextField(words, { words = it }, label = { Text("Words") }, modifier = Modifier.fillMaxWidth())
                    if (kind == Kind.ALARM) OutlinedTextField(message, { message = it }, label = { Text("Message") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(12.dp))
                    Text(if (kind == Kind.ALARM) "Rings at" else "At", style = MaterialTheme.typography.titleMedium)
                    for ((i, t) in times.withIndex()) {
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(t.text, { t.text = it }, label = { Text("hh:mm") }, singleLine = true,
                                isError = t.time() == null, modifier = Modifier.width(120.dp))
                            Spacer(Modifier.width(8.dp))
                            FilterChip(selected = t.once, onClick = { t.once = !t.once }, label = { EuLabel("Once") })
                            Spacer(Modifier.weight(1f))
                            if (kind == Kind.ALARM && times.size > 1) IconButton(onClick = { times.removeAt(i) }) { EuDeleteIcon("Remove this time") }
                        }
                        if (!t.once) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DAYS.forEachIndexed { d, w ->
                                val day = d + 1
                                FilterChip(selected = day in t.days, onClick = { t.days = if (day in t.days) t.days - day else t.days + day }, label = { EuLabel(w) })
                            }
                        }
                        Text(t.time()?.let { FamilyClock.describe(it) } ?: "Not a time", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        if (kind != Kind.ALARM) break
                    }
                    if (kind == Kind.ALARM) TextButton(onClick = { times.add(TimeDraft("08:00", emptySet(), false)) }) {
                        Icon(EuIcons.Add, null); Spacer(Modifier.width(6.dp)); EuLabel("Another time")
                    }
                    if ((item?.other ?: 0) > 0) Text("Its ${item!!.other} other times (richer kinds) are kept as they are; eumeter edits those.",
                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    if (kind == Kind.ALARM) OutlinedTextField(snooze, { snooze = it }, label = { Text("Snooze minutes") }, singleLine = true,
                        supportingText = { Text("Separate with commas; empty for no snooze") }, modifier = Modifier.fillMaxWidth())
                }
                EuSwitchRow("On", armed, { armed = it })
            }
        }
        if (kind != Kind.ALARM && !eumeter) Text("Reminders and named timers are eumeter's: start eumeter to add one.",
            style = MaterialTheme.typography.bodySmall, color = c.error)
        if (failed) Text("That didn't take. Is eumeter still running?", style = MaterialTheme.typography.bodySmall, color = c.error)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = {
                val edit = FamilyClock.Edit(
                    uid = item?.uid, kind = kind,
                    name = name.trim(),
                    times = if (kind == Kind.TIMER || manager) null else times.mapNotNull { it.time() },
                    message = if (kind == Kind.ALARM) message else null,
                    snooze = if (kind == Kind.ALARM) snooze.split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..240 } else null,
                    armed = if (kind == Kind.TIMER) null else armed,
                    timerSecs = if (kind == Kind.TIMER && !stopwatch) TimeText.parseLength(length) else null,
                    stopwatch = if (kind == Kind.TIMER) stopwatch else null,
                    text = if (kind == Kind.REMINDER && !manager) words else null,
                )
                scope.launch { if (clocks.save(edit)) onBack() else failed = true }
            }) { EuLabel("Save") }
            if (item != null && eumeter) {
                TextButton(onClick = { clocks.openInEumeter(item.uid, item.name, edit = true) }) { EuLabel("Edit in eumeter") }
                TextButton(onClick = { clocks.openInEumeter(item.uid, item.name, edit = false) }) { EuLabel("Data in eumeter") }
            }
        }
    }
    if (deleting && item != null) EuConfirm(
        title = "Delete ${title}?",
        text = if (eumeter) "It is archived in eumeter and stops. It can be brought back from eumeter's archive, with its history."
            else "It is removed from euclock. This can't be undone.",
        confirm = "Delete", destructive = true,
        onConfirm = { deleting = false; scope.launch { clocks.delete(item); onBack() } },
        onDismiss = { deleting = false },
    )
}

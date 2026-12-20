package com.eumeter.eucalendar.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.common.FamilyClock
import com.eumeter.eucalendar.core.Shown
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import com.eumeter.ui.reminder.FamilyReminderPage
import com.eumeter.ui.reminder.reminderMoment
import com.eumeter.ui.time.AlarmFormFields
import com.eumeter.ui.time.ClockConfig
import com.eumeter.ui.time.alarmAutoName
import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.alarmItemsProblem
import com.eumeter.ui.util.alarmSnoozeProblem
import com.eumeter.ui.util.alarmsToJson
import com.eumeter.ui.util.firstAlarmTime
import com.eumeter.ui.util.parseAlarmEditItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ONE OF EUMETER'S ROWS, OPENED HERE (Jim, 2026-12-20: a reminder tapped in
 * eucalendar sent the person through eutime's screens to "a screen with the
 * name of it and a button to manage in eumeter"). eumeter still keeps it and
 * rings it; what it says, when, what came of it and changing it are on this
 * page, and no other app opens unless the person asks for one.
 */
@Composable
internal fun EumeterScreen(store: Store, row: Shown, back: () -> Unit) {
    val host = LocalCalHost.current
    // the month and the day under this page are read again when it is left: what was changed shows there at once
    val leave = { store.looked(); back() }
    if (row.eumeterKind == FamilyClock.Kind.REMINDER) FamilyReminderPage(
        uid = row.eumeterUid, line = row.eumeterLine ?: 0, words = row.title, at = row.startMs,
        ask = { host.eumeter.reminders(it).also { _ -> if (it.act != "read") store.looked() } },
        onBack = leave, onOpenEumeter = { store.open(row) }, say = { store.chips.say(it) },
    ) else AlarmScreen(store, row, leave)
}

/** An alarm: when it rings, its message, its switch, and its times edited in eumeter's own fields. */
@Composable
private fun AlarmScreen(store: Store, row: Shown, back: () -> Unit) {
    val host = LocalCalHost.current
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var item by remember { mutableStateOf<FamilyClock.Item?>(null) }
    var read by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    suspend fun look() {
        item = withContext(Dispatchers.IO) { runCatching { System.currentTimeMillis().let { host.eumeter.list(it, it + 86_400_000L) }?.items?.firstOrNull { it.uid == row.eumeterUid } }.getOrNull() }
        read = true
    }
    LaunchedEffect(Unit) { look() }
    val i = item
    if (editing && i != null) { AlarmEdit(store, i) { saved -> editing = false; if (saved) scope.launch { look() } }; return }
    Column(Modifier.fillMaxSize()) {
        EuTopBar("Alarm", back) { if (i != null) IconButton(onClick = { editing = true }) { Icon(EuIcons.Edit, "Edit") } }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            SelectionContainer {
                Column {
                    Text(i?.name?.ifBlank { null } ?: row.title, style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(8.dp))
                    val now = System.currentTimeMillis()
                    Text(reminderMoment(row.startMs, now), style = MaterialTheme.typography.bodyLarge)
                    if (i != null) {
                        if (i.summary.isNotBlank()) Text(i.summary, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                        i.next?.takeIf { it != row.startMs }?.let { Text("Next: " + reminderMoment(it, now), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
                        if (i.message.isNotBlank()) { Spacer(Modifier.height(10.dp)); Text(i.message, style = MaterialTheme.typography.bodyLarge) }
                        if (i.snooze.isNotEmpty()) { Spacer(Modifier.height(10.dp)); Text("Snooze: " + i.snooze.joinToString(", ") + " min", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
                    } else if (read) { Spacer(Modifier.height(10.dp)); Text("eumeter isn't answering, or this alarm has been deleted or archived since.", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
                }
            }
            if (i != null) {
                Spacer(Modifier.height(12.dp))
                EuSwitchRow("On", i.armed, { on ->
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { host.eumeter.arm(FamilyClock.Arm(i.uid, on)) }
                        if (!ok) store.chips.say("It wasn't switched ${if (on) "on" else "off"}: eumeter didn't take the change.")
                        look()
                    }
                })
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { editing = true }) { EuLabel("Edit") }
                    TextButton(onClick = { store.open(row) }) { EuLabel("Open in eumeter") }
                }
            }
        }
    }
}

@Composable
private fun AlarmEdit(store: Store, item: FamilyClock.Item, done: (Boolean) -> Unit) {
    val host = LocalCalHost.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(item.name) }
    var items by remember { mutableStateOf(parseAlarmEditItems(ClockConfig.withAlarms("{}", item.alarms.ifBlank { "[]" })).ifEmpty { listOf(AlarmEditItem(type = "none")) }) }
    var message by remember { mutableStateOf(item.message) }
    var snooze by remember { mutableStateOf(item.snooze.joinToString(",")) }
    var sound by remember { mutableStateOf(item.sound) }
    var problem by remember { mutableStateOf<String?>(null) }
    host.Back(true) { done(false) }
    Column(Modifier.fillMaxSize()) {
        EuTopBar(item.name.ifBlank { "Alarm" }, { done(false) })
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
            AlarmFormFields(name, { name = it }, items, { items = it }, message, { message = it }, sound, { sound = it }, snooze, { snooze = it },
                footer = "Rings the next time the clock reads this.")
        }
        problem?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { done(false) }) { EuLabel("Cancel") }
            FilledTonalButton(onClick = {
                problem = alarmItemsProblem(items) ?: alarmSnoozeProblem(snooze)
                if (problem == null) scope.launch {
                    val e = FamilyClock.Edit(uid = item.uid, kind = FamilyClock.Kind.ALARM, name = name.trim().ifBlank { alarmAutoName(firstAlarmTime(items)) },
                        alarms = alarmsToJson(items).toString(), message = message.trim(), snooze = snooze.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it > 0 })
                    if (withContext(Dispatchers.IO) { host.eumeter.edit(e) }) { store.looked(); done(true) } else problem = "eumeter didn't take the change."
                }
            }) { EuLabel("Save") }
        }
    }
}

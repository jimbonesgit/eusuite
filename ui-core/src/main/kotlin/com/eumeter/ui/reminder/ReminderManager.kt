package com.eumeter.ui.reminder

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.time.toSpec
import com.eumeter.ui.util.ReminderEditItem
import com.eumeter.ui.util.reminderItemsProblem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * THE REMINDER MANAGER — what a tap on a reminder panel opens, on both
 * platforms. The panel is the door; this is the room: the whole SET of
 * reminders behind one panel, each its own thing — a one-off, a daily
 * time, an every-N-hours nudge — with its own arm switch, editable in
 * place, removable, and more added at the bottom. It mirrors the to-do
 * editor's shape (back · title · gear; rows; add at the foot) because a
 * reminder set IS a list you keep, not a form you fill once.
 *
 * Every change is committed the moment it is valid — like a tick in the
 * task editor, an edit here is a real moment, not a draft awaiting Save.
 * A row mid-edit with blank text is simply not committed yet: the
 * serialiser would drop it, and a reminder must never vanish because its
 * field happened to be empty when the screen closed.
 *
 * Arming goes through [onToggleArmed] separately from [onItemsChange]: the
 * arm flag is PATCHED into the stored config (re-serialising a spec
 * rewrote "every 3 weeks" as "21 days"), and both engines' auto-disarm
 * writes race a full rewrite otherwise.
 */
@Composable
fun ReminderManagerContent(
    title        : String,
    items        : List<ReminderEditItem>,
    onItemsChange: (List<ReminderEditItem>) -> Unit,
    onToggleArmed: (index: Int, armed: Boolean) -> Unit,
    onBack       : () -> Unit,
    onOpenSettings: () -> Unit,
    modifier     : Modifier = Modifier,
) {
    // The working copy: follows the record whenever nothing is mid-edit.
    var draft by remember { mutableStateOf(items) }
    var editing by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(items) { if (editing == null) draft = items }

    // Minute-grain clock for the "next in 3h" lines.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { now = System.currentTimeMillis(); delay(30_000L) }
    }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }

    fun commit(next: List<ReminderEditItem>) {
        draft = next
        // Only a saveable set reaches the record; a blank row waits.
        if (reminderItemsProblem(next) == null) onItemsChange(next)
    }
    // TEXT commits are debounced: every keystroke would otherwise be a
    // record write (a journal append and, on the desktop, a snapshot).
    // Structural edits — schedule, add, remove, arm — still commit at once.
    var pendingText by remember { mutableStateOf<List<ReminderEditItem>?>(null) }
    val latestPending by rememberUpdatedState(pendingText)
    fun flushText() { pendingText?.let { pendingText = null; commit(it) } }
    LaunchedEffect(pendingText) {
        if (pendingText == null) return@LaunchedEffect
        delay(500L)
        flushText()
    }
    DisposableEffect(Unit) {
        onDispose { latestPending?.let { if (reminderItemsProblem(it) == null) onItemsChange(it) } }
    }

    Column(modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Text(
                text     = title,
                style    = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // The gear goes to the SAME metric editor as every other gear.
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Outlined.Settings, contentDescription = "Metric settings")
            }
        }
        Text(
            text  = "Notifications only — never rings. Your device's sound and " +
                "Do-Not-Disturb rules decide how each one arrives.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(8.dp))
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
        ) {
            if (draft.isEmpty()) {
                Text(
                    "No reminders yet — add one below.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp),
                )
            }
            draft.forEachIndexed { index, item ->
                val open = editing == index
                fun updateItem(block: ReminderEditItem.() -> ReminderEditItem) {
                    // getOrNull: an in-flight IME commit can land after an
                    // earlier row was removed — indexing then threw.
                    if (draft.getOrNull(index) == null) return
                    flushText()
                    commit(draft.toMutableList().also { it[index] = it[index].block() })
                }
                fun updateText(v: String) {
                    if (draft.getOrNull(index) == null) return
                    val next = draft.toMutableList().also { it[index] = it[index].copy(text = v) }
                    draft = next
                    pendingText = next
                }
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (open) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { flushText(); editing = if (open) null else index }
                                .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        ) {
                            Switch(
                                checked         = item.armed,
                                onCheckedChange = { on ->
                                    flushText()
                                    draft = draft.toMutableList().also { it[index] = it[index].copy(armed = on) }
                                    onToggleArmed(index, on)
                                },
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text     = item.text.ifBlank { "New reminder" },
                                    style    = MaterialTheme.typography.bodyLarge,
                                    color    = if (item.armed) MaterialTheme.colorScheme.onSurface
                                               else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                // Next across EVERY live time of the item, main and extras.
                                val nextAt: Long? = if (!item.armed) null else {
                                    val times = mutableListOf<Long>()
                                    if (item.also.isEmpty() || item.mainArmed) {
                                        item.schedule.toSpec()?.nextAt(now)?.let { times.add(it) }
                                    }
                                    item.also.filter { it.armed }.forEach { e ->
                                        e.schedule.toSpec()?.nextAt(now)?.let { times.add(it) }
                                    }
                                    times.minOrNull()
                                }
                                Text(
                                    text  = reminderTimesSummary(item) + when {
                                        !item.armed    -> " · off"
                                        nextAt != null -> " · next " + formatWaitShort(nextAt - now) +
                                            " (" + timeFmt.format(Date(nextAt)) + ")"
                                        else           -> " · nothing scheduled"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = {
                                pendingText = null
                                editing = null
                                commit(draft.toMutableList().also { it.removeAt(index) })
                            }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Remove reminder")
                            }
                        }
                        if (open) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                                OutlinedTextField(
                                    value         = item.text,
                                    onValueChange = { v -> updateText(v) },
                                    label         = { Text("Reminds you to…") },
                                    singleLine    = true,
                                    modifier      = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(6.dp))
                                ReminderTimesFields(item = item, verb = "reminds") { block ->
                                    updateItem { block() }
                                }
                                reminderItemsProblem(listOf(item))?.let { problem ->
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        problem,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                Row(Modifier.fillMaxWidth()) {
                                    Spacer(Modifier.weight(1f))
                                    TextButton(onClick = { flushText(); editing = null }) { Text("Done") }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(
                onClick = {
                    flushText()
                    draft = draft + ReminderEditItem()
                    editing = draft.lastIndex
                },
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Add reminder")
            }
            Spacer(Modifier.height(96.dp))
        }
    }
}

/** "9h 12m" / "42m" / "under a minute" — coarse on purpose. */
private fun formatWaitShort(ms: Long): String {
    val mins = (ms / 60_000L).coerceAtLeast(0L)
    return when {
        mins >= 24 * 60L -> "in ${mins / (24 * 60)}d ${(mins % (24 * 60)) / 60}h"
        mins >= 60L      -> "in ${mins / 60}h ${mins % 60}m"
        mins >= 1L       -> "in ${mins}m"
        else             -> "under a minute"
    }
}

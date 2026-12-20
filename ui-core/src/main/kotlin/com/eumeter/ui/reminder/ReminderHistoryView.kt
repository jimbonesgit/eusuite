package com.eumeter.ui.reminder

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/** How many lines of the history stand open at first. */
private const val HISTORY_SHOWN = 12

/**
 * WHAT CAME OF THE REMINDERS (2026-12-20): by day, the reminder's own words
 * first and in full, under them when it was and what came of it in plain
 * words ([reminderHappened]). One that rang many times in a day is one line
 * ([reminderDays]). A line opens a note on that ring ([onNote]); a reminder
 * that was done can be brought back.
 */
@Composable
internal fun ReminderHistoryBlock(
    history: List<ReminderFiring>,
    now: Long,
    onRestore: (entryUid: String) -> Unit,
    onNote: ((entryUid: String, text: String) -> Unit)?,
) {
    if (history.isEmpty()) return
    val c = MaterialTheme.colorScheme
    // THE NOTE ON A PAST FIRING. One line at a time is open; its field is this screen's own text from the moment
    // it opens — the record moving under it (a sync, "seen" landing) never replaces what is being typed. Typing is
    // written a moment after it stops, and at once on Done, on opening another line and on leaving the screen.
    val latestOnNote by rememberUpdatedState(onNote)
    var noteOpen by remember { mutableStateOf<String?>(null) }
    var noteDraft by remember { mutableStateOf("") }
    var noteSaved by remember { mutableStateOf("") }
    fun flushNote() {
        val uid = noteOpen ?: return
        if (noteDraft != noteSaved) { noteSaved = noteDraft; latestOnNote?.invoke(uid, noteDraft) }
    }
    fun openNote(f: ReminderFiring?) {
        flushNote()
        noteOpen = f?.uid; noteDraft = f?.note.orEmpty(); noteSaved = noteDraft
    }
    LaunchedEffect(noteOpen, noteDraft) { if (noteOpen != null && noteDraft != noteSaved) { delay(400L); flushNote() } }
    DisposableEffect(Unit) { onDispose { flushNote() } }

    var all by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<Set<String>>(emptySet()) }
    val days = remember(history, now / 60_000L) { reminderDays(history, now) }
    val clockHidden = com.eumeter.look.EuClock.hidden
    val clock = remember { SimpleDateFormat("HH:mm", Locale.US) }

    @Composable fun one(f: ReminderFiring, words: Boolean) {
        val canNote = onNote != null && f.uid.isNotBlank()
        val open = canNote && noteOpen == f.uid
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
                .then(if (canNote) Modifier.clickable(onClickLabel = "Add a note") { openNote(if (open) null else f) } else Modifier)
                .padding(start = if (words) 4.dp else 20.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
        ) {
            Column(Modifier.weight(1f)) {
                if (words) Text(f.text.ifBlank { "Reminder" }, style = MaterialTheme.typography.bodyMedium, color = c.onSurface,
                    maxLines = if (open) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                val under = listOf(if (clockHidden) "" else clock.format(Date(f.at)), f.outcome).filter { it.isNotBlank() }.joinToString(" · ")
                if (under.isNotBlank()) Text(under, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                if (!open && f.note.isNotBlank()) Text(f.note, style = MaterialTheme.typography.bodySmall, color = c.onSurface, modifier = Modifier.padding(top = 2.dp))
            }
            // A reminder that was done can come back from here.
            if (f.restorable) TextButton(onClick = { onRestore(f.uid) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) { EuLabel("Bring back") }
        }
        if (open) Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp)) {
            // the words again, selectable (the line above takes the tap)
            if (f.text.isNotBlank()) SelectionContainer { Text(f.text, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant) }
            val noteFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { noteFocus.requestFocus() } }
            com.eumeter.look.EuOutlinedTextField(
                value = noteDraft, onValueChange = { noteDraft = it },
                placeholder = { Text("Note: cancelled, how it went…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                textStyle = MaterialTheme.typography.bodyMedium, minLines = 1, maxLines = 6,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp).focusRequester(noteFocus),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { FilledTonalButton(onClick = { openNote(null) }) { EuLabel("Done") } }
        }
    }

    Spacer(Modifier.height(20.dp))
    Text("History", style = MaterialTheme.typography.titleMedium, color = c.onSurface, modifier = Modifier.padding(horizontal = 4.dp))
    if (onNote != null) Text("Tap a line to add a note to it.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
    var left = if (all) Int.MAX_VALUE else HISTORY_SHOWN
    for (d in days) {
        if (left <= 0) break
        Text(d.title, style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp))
        for (l in d.lines) {
            if (left-- <= 0) break
            if (!l.many) { one(l.firings.single(), words = true); continue }
            val key = "${d.day}|${l.words}"
            val open = key in opened
            Box(Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Close" else "Show each") { opened = if (open) opened - key else opened + key }.padding(horizontal = 4.dp, vertical = 5.dp)) {
                Column {
                    Text(l.words.ifBlank { "Reminder" }, style = MaterialTheme.typography.bodyMedium, color = c.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(l.summary, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            }
            if (open) l.firings.forEach { one(it, words = false) }
        }
    }
    if (!all && days.sumOf { it.lines.size } > HISTORY_SHOWN) TextButton(onClick = { all = true }) { EuLabel("Show earlier") }
}

package com.eumeter.eumessages.desktop

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.eumessages.LaterWords
import com.eumeter.eumessages.MIRROR_WEEKS
import com.eumeter.eumessages.MirrorHost
import com.eumeter.eumessages.MirrorView
import com.eumeter.eumessages.Moments
import com.eumeter.eumessages.Reflection
import com.eumeter.eumessages.Rounds
import com.eumeter.look.EuClock
import com.eumeter.look.EuLabel
import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuOutlinedTextField
import com.eumeter.look.EuSection
import com.eumeter.look.EuShapes
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// WHAT WAITS FOR ITS TIME, ON THE COMPUTER (2026-12-22): the phone's "Answer later", "Send later", the seconds in
// which a message can be taken back, and Rounds, with the phone's own words (shared LaterWords, Moments, Rounds).
// What differs: a computer has no clock to turn, so a time of its own choosing is typed (TimeAsk).

private fun dayOf(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).toLocalDate()

/** "19:00", "tomorrow 08:00", "Sat 2026/12/26 10:00": a later moment, said as the phone says it. */
internal fun momentLabel(t: Long, now: Long = System.currentTimeMillis()): String {
    val d = dayOf(t); val today = dayOf(now)
    val date = DateTimeFormatter.ofPattern("EEE yyyy/MM/dd").format(d)
    // the clock hidden (eu-look EuClock; docs/FAMILY_UI.md §15): the day, not the time
    if (EuClock.hidden) return when (d) { today -> "later today"; today.plusDays(1) -> "tomorrow"; else -> date }
    return when (d) { today -> clock(t); today.plusDays(1) -> "tomorrow ${clock(t)}"; else -> "$date ${clock(t)}" }
}

/** [momentLabel] for a narrow place (a menu row beside its own name): the time alone today and tomorrow, else the weekday and the time. */
internal fun momentShort(t: Long, now: Long = System.currentTimeMillis()): String {
    val d = dayOf(t); val today = dayOf(now)
    return if (d == today || d == today.plusDays(1)) clock(t) else DateTimeFormatter.ofPattern("EEE").format(d) + " " + clock(t)
}

/**
 * A TIME OF THE PERSON'S OWN CHOOSING, typed ("8:30", "19", "7pm": shared Moments.clock). What it will mean is said
 * under the box as it is typed, so nothing is set by guesswork. Enter sets it.
 */
@Composable
internal fun TimeAsk(title: String, close: () -> Unit, chosen: (hour: Int, minute: Int) -> Unit) {
    var typed by remember { mutableStateOf("") }
    val time = Moments.clock(typed)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun set() { time?.let { (h, m) -> close(); chosen(h, m) } }
    AlertDialog(
        onDismissRequest = close, title = { Text(title) },
        text = {
            Column {
                EuOutlinedTextField(typed, { typed = it }, singleLine = true, placeholder = { Text("A time, as in 8:30 or 19:00") },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e -> if (e.key == Key.Enter) { if (e.type == KeyEventType.KeyDown) set(); true } else false })
                Spacer(Modifier.height(6.dp))
                Text(
                    when { typed.isBlank() -> "The next time the clock reads it: today if that is still ahead, else tomorrow."; time == null -> "That is not a time of day."; else -> momentLabel(Moments.next(time.first, time.second)).replaceFirstChar { it.uppercase() } },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(::set, enabled = time != null) { EuLabel("Set") } },
        dismissButton = { TextButton(close) { EuLabel("Cancel") } },
    )
}

/**
 * ANSWER THIS LATER (the phone's dialog): the conversation leaves the mind now and comes back at the chosen
 * moment, unread, with the line the person left themselves. Reading here told the other side nothing, so putting
 * it off is invisible to them. It clears by itself when a reply is sent from here.
 */
@Composable
internal fun LaterDialog(store: Store, c: Conv, close: () -> Unit) {
    var note by remember(c.id) { mutableStateOf(c.remindNote) }
    var asking by remember { mutableStateOf(false) }
    // ALSO AS AN EUMETER REMINDER (the phone's switch), where eumeter is on this computer: asked over the family
    // socket off this thread; eumeter asks the person in its own window the first time. The last choice is kept.
    val eumeterHere = remember { DeskEumeter.installed() }
    var inEumeter by remember { mutableStateOf(eumeterHere && store.laterInEumeter) }
    val chips = LocalChips.current
    fun set(at: Long) {
        close(); store.setRemind(c.id, at, note)
        if (eumeterHere) store.laterInEumeter = inEumeter
        if (inEumeter && at > 0) Thread({ DeskEumeter.add(c, note, at)?.let { chips.say(it) } }, "eumessages-eumeter").apply { isDaemon = true }.start()
    }
    if (asking) { TimeAsk(LaterWords.TITLE, { asking = false }) { h, m -> set(Moments.next(h, m)) }; return }
    AlertDialog(
        onDismissRequest = close, title = { Text(LaterWords.TITLE) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (c.remindAt > 0) Text("Set for ${momentLabel(c.remindAt)}.", Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                EuOutlinedTextField(note, { note = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text(LaterWords.NOTE_HINT) })
                if (eumeterHere) Row(Modifier.fillMaxWidth().clip(EuShapes.Small).clickable { inEumeter = !inEumeter }.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(LaterWords.IN_EUMETER, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    com.eumeter.look.EuSwitch(inEumeter, { inEumeter = it })
                }
                Spacer(Modifier.height(6.dp))
                for ((label, t) in Moments.later()) Row(Modifier.fillMaxWidth().clip(EuShapes.Small).clickable { set(t) }.padding(vertical = 11.dp)) {
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(momentLabel(t), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth().clip(EuShapes.Small).clickable { asking = true }.padding(vertical = 11.dp)) { Text(LaterWords.PICK, style = MaterialTheme.typography.bodyLarge) }
            }
        },
        confirmButton = { TextButton(close) { EuLabel("Cancel") } },
        dismissButton = { if (c.remindAt > 0) TextButton({ set(0) }) { EuLabel(LaterWords.DEALT_WITH) } },
    )
}

/** The line in a conversation that is to be answered later: when, the word left, and "Dealt with". A click on it changes it. */
@Composable
internal fun RemindRow(store: Store, conv: Conv, change: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Schedule, null, Modifier.size(18.dp), tint = c.primary); Spacer(Modifier.width(6.dp))
        Text(LaterWords.toAnswer("To answer " + momentLabel(conv.remindAt), conv.remindNote, ": "), Modifier.weight(1f).clip(EuShapes.Small).clickable(onClick = change),
            style = MaterialTheme.typography.labelLarge, color = c.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = { store.setRemind(conv.id, 0) }) { EuLabel(LaterWords.DEALT_WITH) }
    }
}

/**
 * WRITTEN AND WAITING (the phone's rows): each message that waits for its time, or for the seconds in which it
 * can still be taken back, with how long still, and what can be done: Send now (or Send in the program where
 * eumessages has no route of its own), Undo or Take back (the words return to the box, joined to what is there).
 */
@Composable
internal fun PendingRows(store: Store, conv: Conv, canSend: Boolean, toBox: (String) -> Unit, sendNow: (Store.Pending) -> Unit) {
    val pending = loaded(store, conv.id, initial = emptyList()) { store.pending(conv.id) }
    if (pending.isEmpty()) return
    val c = MaterialTheme.colorScheme
    val app = Sources.label(conv.pkg)
    // a clock that ticks only while something is counting down
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    val counting = pending.any { !it.waiting && it.due - System.currentTimeMillis() < 90_000 }
    LaunchedEffect(counting, pending) { while (pending.any { !it.waiting && it.due - System.currentTimeMillis() < 90_000 }) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(500) } }
    for (p in pending) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), horizontalAlignment = Alignment.End) {
        SelectionContainer {
            Text(p.text, Modifier.widthIn(max = 460.dp).clip(EuShapes.Card).border(1.dp, c.outline, EuShapes.Card).padding(horizontal = 12.dp, vertical = 7.dp),
                style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val left = ((p.due - now) / 1000).coerceAtLeast(0)
            Text(LaterWords.goes(p.waiting, left, momentLabel(p.due)), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
            if (p.waiting) TextButton(onClick = { sendNow(p) }) { EuLabel("Send in $app") }
            else if (left >= 90) TextButton(onClick = { sendNow(p) }) { EuLabel(if (canSend) "Send now" else "Send in $app") }
            TextButton(onClick = {
                // taken back: the words return to the box, joined to what is being written there, so nothing is lost
                if (store.removePending(p.id)) toBox(p.text)
            }) { EuLabel(if (!p.waiting && left < 90) "Undo" else "Take back") }
        }
    }
}

/** SEND LATER (the clock beside Send): the usual moments, or a time typed. [goAt] takes the moment chosen. */
@Composable
internal fun SendLaterMenu(shown: Boolean, close: () -> Unit, canSend: Boolean, app: String, goAt: (Long) -> Unit) {
    var asking by remember { mutableStateOf(false) }
    DropdownMenu(shown && !asking, onDismissRequest = close) {
        Text(LaterWords.SEND_LATER, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for ((label, t) in Moments.later()) EuMenuItem({ EuLabel("$label · ${momentShort(t)}", style = MaterialTheme.typography.bodyLarge) }, { close(); goAt(t) })
        EuMenuItem({ EuLabel(LaterWords.PICK, style = MaterialTheme.typography.bodyLarge) }, { asking = true })
        if (!canSend) Text(
            "At its time it is brought back to you to send in $app: eumessages has no way of its own to this conversation right now.",
            Modifier.widthIn(max = 260.dp).padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (asking) TimeAsk(LaterWords.SEND_LATER, { asking = false; close() }) { h, m -> goAt(Moments.next(h, m)) }
}

/** A round in waiting, over the list: how many are held, and when they come; "Open now" brings them at once. */
@Composable
internal fun HeldLine(store: Store, later: DeskLater?, opened: () -> Unit) {
    if (later == null) return
    val held = loaded(store, initial = 0) { if (later.holding()) store.held else 0 }
    val next = loaded<Long?>(store, initial = null) { if (later.holding()) Rounds.next(store.rounds, System.currentTimeMillis()) else null }
    if (held <= 0 || next == null) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        // the clock hidden (eu-look EuClock; docs/FAMILY_UI.md §15): held, without the round's time
        Text(if (EuClock.hidden) "$held held for the next round" else "$held held for ${clock(next)}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // (no notification for it: the person is looking at them)
        TextButton(onClick = { later.bringRound(tellIt = false); opened() }) { EuLabel("Open now") }
    }
}

// ── their settings (the phone's sections, word for word) ────────────────────

/** Sending: the few seconds in which a message can still be taken back. */
@Composable
internal fun SendingSettings(store: Store) {
    val v by store.version.collectAsState()
    val hold = remember(v) { store.holdSeconds }
    Column {
        EuSection(LaterWords.SENDING_TITLE, LaterWords.SENDING_ABOUT)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for ((name, s) in LaterWords.HOLDS) Chip(name, hold == s) { store.holdSeconds = s } }
        Spacer(Modifier.height(4.dp))
        Text("Held where eumessages sends by itself (WhatsApp's page, the phone). A message handed to its program is sent by your own Enter there.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * ROUNDS: messages reach the person at the times they chose, not at the sender's. (Three fixed rounds a day is the
 * pattern that has been measured to lower stress; hourly does little, and silence altogether backfires.) A
 * conversation set "always through" is never held.
 */
@Composable
internal fun RoundsSettings(store: Store) {
    val v by store.version.collectAsState()
    val deliver = remember(v) { store.deliver }
    val on = remember(v) { store.roundsOn }
    val times = remember(v) { Rounds.times(store.roundTimes) }
    var asking by remember { mutableStateOf(false) }
    fun save(list: List<Pair<Int, Int>>) { store.rounds = Rounds.write(list) }
    Column {
        EuSection(
            "Rounds",
            if (!deliver) "With “Notify through eumessages” on, messages can be held and brought to you at times you choose."
            else if (times.isEmpty() || !on) "Off: every message is notified as it arrives. Add times, and messages are held and brought to you then, in one notification. They are in the inbox all along; a conversation set “always through” is never held."
            else "Messages are held and brought to you at these times. They are in the inbox all along; a conversation set “always through” is never held.",
        )
        if (deliver) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                for (t in times) Chip("%02d:%02d  ×".format(t.first, t.second), on) { save(times - t) }
                Chip("Add a time", false) { asking = true }
                if (times.isEmpty()) Chip("Three a day", false) { store.rounds = Rounds.THREE_A_DAY }
            }
            // the times are kept while rounds are switched off (the phone's gear has the same switch)
            if (times.isNotEmpty()) com.eumeter.look.EuSwitchRow("Rounds", on, { store.roundsOn = it; store.onLater?.invoke() }, about = "Off keeps the times and notifies every message as it arrives.")
        }
    }
    if (asking) TimeAsk("A round at", { asking = false }) { h, m -> save(times + (h to m)) }
}

/** THE MIRROR on the computer: the family's one mirror screen (shared MirrorView, the phone's), fed this computer's arrivals. */
@Composable
internal fun DeskMirror(store: Store, open: (Long) -> Unit, step: (() -> Boolean) -> Unit, back: () -> Unit) {
    val r = loaded<Reflection?>(store, initial = null) { Reflection.of(store.arrivalRows(System.currentTimeMillis() - MIRROR_WEEKS * 7 * 86_400_000L)) }
    val host = remember { MirrorHost("computer", "Click", Sources::label, { pkg, size -> ProgramIcon(pkg, size.dp) }, { accentBrush() }) }
    Box(Modifier.fillMaxHeight().widthIn(max = 720.dp)) { MirrorView(r, host, open, step, back) }
}

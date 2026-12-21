package com.eumeter.keys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.common.VaultCarry

/**
 * HOW THE VAULT STANDS WITH EUSYNC, in eusync's own words (2026-12-20: eusafe said "kept with eusync" as soon as it had
 * written its own folder, while the vault had never left the device). "Sent" is said only once eusync has confirmed it.
 * [short]: for a row on home. [todo]: what a button here does.
 */
class Standing(val title: String, val about: String, val short: String, val todo: Todo?, val sent: Boolean = false) {
    enum class Todo(val says: String) { SEND("Send it now"), AGAIN("Try again"), OPEN("Open eusync") }
}

fun standingOf(s: VaultCarry.State?, asked: Boolean, asking: Boolean, d: String): Standing = when {
    asking || !asked -> Standing("Asking eusync…", "", "Asking eusync…", null)
    s == null -> Standing("Waiting for eusync to take it", "eusync is not running on this $d, or is an older one that can't be asked. Press Send it now. If this stays, open eusync, update it and press Quick sync there.",
        "Waiting for eusync to take it", Standing.Todo.SEND)
    !s.carrying -> Standing("Waiting for eusync to be set up", "eusync is on this $d, but carries nothing yet. Open it and choose where your eumeter record syncs. Your vault then goes with every sync, by itself.",
        "Waiting for eusync to be set up", Standing.Todo.OPEN)
    s.running -> Standing("eusync is taking it now", s.line, "On its way…", null)
    s.sent -> Standing("Sent ${ProtectModel.whenWords(s.at)}", "Everything in this vault is in your record's folder too, locked. Every Quick sync brings it up to date." +
        (s.why?.let { " The last try did not work: $it. What was sent before is still there." } ?: ""), "Sent ${ProtectModel.whenWords(s.at)}", if (s.why != null) Standing.Todo.AGAIN else null, sent = true)
    s.why != null -> Standing("eusync could not take it", "${s.why}. Until it can, your latest changes are on this $d only.", "Not sent yet: ${s.why}", Standing.Todo.AGAIN)
    else -> Standing("Waiting for eusync to take it", "Your latest changes are on this $d only until the next sync.", "Waiting for eusync to take it", Standing.Todo.SEND)
}

@Composable
fun eusyncStanding(model: LockModel): Standing = standingOf(model.eusync, model.eusyncAsked, model.eusyncAsking, model.platform.deviceWord)

/** The same on a page, followed while it is shown, with the one press that helps. */
@Composable
fun EusyncStanding(model: LockModel) {
    LaunchedEffect(Unit) { model.followEusync() }
    val s = eusyncStanding(model)
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SelectionContainer { Text(s.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface) }
        if (s.about.isNotEmpty()) Hint(s.about)
        val todo = s.todo
        if (todo != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { if (todo == Standing.Todo.OPEN) openEusync(model) else model.sendWithEusync() }) { Label(todo.says) }
            if (todo == Standing.Todo.AGAIN) TextButton(onClick = { openEusync(model) }) { Label("Open eusync") }
        }
    }
}

internal fun openEusync(model: LockModel) { if (!model.platform.openEusync()) model.fail("eusync couldn't be opened from here. Open it from your apps.") }

/** The other kind of device, in the person's words. */
internal fun otherDevice(d: String): String = if (d == "phone") "computer" else "phone"

/** What to do on the other device, step by step, once the vault is sent. */
@Composable
internal fun OnTheOtherDevice(model: LockModel) {
    val other = otherDevice(model.platform.deviceWord)
    Text("On your $other", style = MaterialTheme.typography.titleMedium)
    Hint("1. eusync there must already sync your eumeter record, as it does here.\n" +
        "2. Open eusafe. It says your vault is in eusync: choose “Open your vault on this $other” (or “I already have a vault”). It is fetched while you watch.\n" +
        "3. Choose how eusafe opens there (${if (other == "computer") "a passphrase" else "a PIN, and the fingerprint"}), then type your 24 words, once: it opens by itself. No words to hand? Choose Get in from your other device there, and use Let another device in below.")
    Hint("From then on, a password changed on one is on the other after a Quick sync on each.")
}

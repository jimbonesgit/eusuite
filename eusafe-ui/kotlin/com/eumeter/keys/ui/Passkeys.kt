package com.eumeter.keys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.Passkey
import java.text.DateFormat
import java.util.Date
import com.eumeter.look.EuShapes

/**
 * PASSKEYS ON A LOGIN'S PAGE (docs/EUSAFE.md §14.10), the same on the phone and the desktop: each says the site
 * it signs in to, the account, when it was made and when it was last used. That is all there is to see: the key
 * itself is never shown, copied or exported but in eusafe's own sealed export. Remove asks, and only takes the
 * passkey off the entry: it stays under "Removed passkeys", from where it is put back. (The site still knows the
 * passkey until it is removed there too, which the question says.)
 */
@Composable
internal fun PasskeysSection(model: LockModel, h: EntryHistory) {
    val set = h.passkeySet
    if (set.present.isEmpty() && set.removed.isEmpty()) return      // no head for an absence
    val canChange = !h.deleted && !model.readOnly
    val time = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
    fun day(at: Long) = com.eumeter.look.EuClock.fullDate(at, time.format(Date(at)))
    ListHead(if (set.present.size == 1) "Passkey" else "Passkeys")
    for (p in set.present) PasskeyRow(model, h, p, canChange, ::day, taken = false)
    if (set.removed.isNotEmpty()) Fold("Removed passkeys", counted(set.removed.size, "passkey", "passkeys") + " still kept") {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { for (p in set.removed) PasskeyRow(model, h, p, canChange, ::day, taken = true) }
    }
}

/** What a passkey's row says, in its two lines; one place, so that the tests read the same words the screen shows. */
fun passkeyWords(p: Passkey, day: (Long) -> String): Pair<String, String> {
    val first = "Passkey for " + p.rpId + (if (p.account.isNotBlank()) " · " + p.account else "")
    val second = listOfNotNull(
        if (p.created > 0) "made " + day(p.created) else null,
        if (p.used > 0) "last used " + day(p.used) else "not used yet",
        "needs a newer eusafe".takeIf { !p.usable },
    ).joinToString(" · ")
    return first to second
}

@Composable
private fun PasskeyRow(model: LockModel, h: EntryHistory, p: Passkey, canChange: Boolean, day: (Long) -> String, taken: Boolean) {
    var asking by remember(p.id) { mutableStateOf(false) }
    val (first, second) = passkeyWords(p, day)
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, EuShapes.Small).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SelectionContainer { Column {
            Text(first, style = MaterialTheme.typography.bodyMedium)
            Text(second, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (p.rpName.isNotBlank() && p.rpName != p.rpId) Text("The site calls itself \"${p.rpName}\".", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
        when {
            !canChange -> {}
            taken -> FilledTonalButton(onClick = { model.putBackPasskey(h.uid, p.id) }, enabled = !model.busy) { Label("Put back") }
            asking -> {
                Hint("Remove this passkey from eusafe? You can then no longer sign in to ${p.rpId} with it from here. It is kept under Removed passkeys below and can be put back. " +
                    "The site goes on accepting it until you remove it there too, in your account's settings.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { asking = false; model.removePasskey(h.uid, p.id) }, enabled = !model.busy) { Label("Remove") }
                    TextButton(onClick = { asking = false }) { Label("Keep it") }
                }
            }
            else -> TextButton(onClick = { asking = true }) { Text("Remove…", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) }
        }
    }
}

/**
 * A SITE ASKING, through the browser or (on the phone) the system, FOR A PASSKEY TO BE MADE, or for a sign-in the
 * site wants the person checked for. The answer is given HERE, in eusafe's own window, which no page can draw on:
 * the site's id is shown as eusafe itself checked it, never as a page worded it. Where the person must be checked
 * and was not just now, the same proof as for showing the 24 words is asked ([Reconfirm]).
 */
/**
 * What the question to MAKE a passkey says, whether or not a proof is asked with it: who asks, for which account,
 * with which login it is kept, and what the site calls itself against where the passkey works. (With a proof asked,
 * which is the usual case since 2026-12-23, all of this was replaced by one line and the passphrase was typed
 * without it: 2026-12-24.)
 */
internal fun passkeyMakeWords(ask: LockModel.PasskeyAsk): List<String> = listOfNotNull(
    "${ask.from} asks eusafe to make a passkey${if (ask.account.isNotBlank()) " for ${ask.account}" else ""} at ${ask.site}. From then on you sign in there with eusafe instead of typing a password.",
    if (ask.into != null) "It is kept with your login \"${ask.into}\"." else "It is kept as a new login for ${ask.site}.",
    if (ask.siteName.isNotBlank() && ask.siteName != ask.site) "The site calls itself \"${ask.siteName}\"; the passkey works only at ${ask.site}." else null,
)

@Composable
internal fun PasskeyAskDialog(model: LockModel, ask: LockModel.PasskeyAsk) {
    fun answer(yes: Boolean) { if (model.passkeyAsk === ask) model.passkeyAsk = null; ask.answer.complete(yes) }
    val who = if (ask.account.isNotBlank()) " for ${ask.account}" else ""
    val armed = askArmed(model, ask)
    AlertDialog(
        onDismissRequest = {},
        title = { Text(if (ask.sign) "Sign in to ${ask.site}?" else "Make a passkey for ${ask.site}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ask.sign) Text("${ask.from} asks to sign in to ${ask.site}$who with the passkey eusafe keeps." + if (ask.many || ask.since != null) "" else " The site asks that you are checked first.")
                if (ask.many) Text("${ask.from} has asked for many sign-ins and passwords in a short time. If that was not you, answer Not now and remove it in Settings \u203a ${model.platform.fillName ?: "Filling in"}.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ask.since?.let { SinceWords(model, ask.from, it, "Not now") }
                if (!ask.many && ask.since == null) passkeyMakeWords(ask).forEachIndexed { i, line ->
                    if (i == 0) Text(line) else Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (ask.prove) Reconfirm(model, if (ask.sign) "The site asks that you are checked." else "The site asks that you are checked. A passkey made that way can sign you in without your password, where the site allows it.", if (ask.sign) "Sign in" else "Make the passkey") { e -> e.fill(0); answer(true) }
                if (ask.prove && ask.mayWeak) {
                    Text("This passkey was made without that check, so the site may take it without one. It will then ask for your password as well.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(enabled = armed, onClick = { if (model.askArmed()) { ask.weak = true; answer(true) } }) { Label("Sign in without the check") }
                }
            }
        },
        confirmButton = { if (!ask.prove) TextButton(enabled = armed, onClick = { if (model.askArmed()) answer(true) }) { Label(if (ask.sign) "Sign in" else "Make the passkey") } },
        dismissButton = { TextButton(onClick = { answer(false) }) { Label("Not now") } },
    )
}

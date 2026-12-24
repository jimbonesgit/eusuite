package com.eumeter.keys.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.eumeter.keys.core.Handover
import com.eumeter.keys.core.Phrase

/**
 * THE NEW DEVICE'S PART (docs/EUSAFE.md §14.24), on the page that brings the vault here, beside the 24 words and
 * never instead of them. [ready]: the vault is here and the PIN is chosen ([notReady] says what is missing).
 * [onPhrase]: the way in arrived and is this vault's.
 */
@Composable
fun HandoverBring(model: LockModel, ready: Boolean, notReady: String, keyIds: () -> Set<String>, onPhrase: (Phrase) -> Unit) {
    val other = otherDevice(model.platform.deviceWord)
    // leaving the page takes the ask back
    DisposableEffect(Unit) { onDispose { model.clearBringing() } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (val s = model.handNew) {
            LockModel.HandNew.Off -> {
                FilledTonalButton(onClick = { model.bringFromOtherDevice(keyIds, onPhrase) }, enabled = ready, modifier = Modifier.fillMaxWidth()) { Label("No words to hand? Get in from your other device") }
                Hint(if (!ready) notReady else "For when eusafe is open on your $other (or another device of yours) and both are in your hands. No words are typed: you type six figures there.")
            }
            LockModel.HandNew.Waiting -> {
                Text("On your other device, now", style = MaterialTheme.typography.titleSmall)
                Hint("1. Open eusafe there and unlock it.\n2. Home › Your other devices › Let another device in.\n3. Come back to this page: six figures appear here.")
                Hint("Waiting for it… eusync carries each step between the two, so this can take a minute or two. Keep both open.")
                HandoverCarrier(model)
                TextButton(onClick = { model.stopBringing() }) { Label("Stop") }
            }
            is LockModel.HandNew.Figures -> {
                Text("Type these six figures into your other device", style = MaterialTheme.typography.titleSmall)
                SelectionContainer { Text(Handover.shown(s.figures), style = MaterialTheme.typography.displayMedium) }
                Hint("It asks for them now. Once they are typed there, eusafe opens here by itself (a minute or two). Type them only into a device that is in your hands: never read them to anybody.")
                HandoverCarrier(model)
                TextButton(onClick = { model.stopBringing() }) { Label("Stop") }
            }
            is LockModel.HandNew.Failed -> {
                Warning(s.why)
                FilledTonalButton(onClick = { model.bringFromOtherDevice(keyIds, onPhrase) }, enabled = ready, modifier = Modifier.fillMaxWidth()) { Label("Try again") }
            }
        }
    }
}

/** What a hand-over's waiting page says when eusync on this device is not carrying its steps; null: it is. */
internal fun handoverTrouble(s: com.eumeter.common.VaultCarry.State?, asked: Boolean, slow: Boolean, d: String): String? {
    val go = "Open eusync and press Quick sync, then come back here: this goes on from where it is."
    return when {
        !asked -> null
        s == null -> "eusync on this $d does not answer, so nothing is carried between your devices. $go"
        !s.carrying -> "eusync on this $d carries no record yet, so it cannot carry this. Open it and join the folder your eumeter record is in."
        s.why != null -> "eusync on this $d could not carry this step: ${s.why}. $go"
        slow -> "eusync on this $d was asked and has not finished. " + (if (d == "phone") "Android may be holding it back to save battery, or it is in the middle of a long sync. " else "It may be in the middle of a long sync. ") + go
        else -> null
    }
}

/**
 * THE TRUTH WHILE A HAND-OVER WAITS (2026-12-23, docs/EUSAFE.md §14.36): eusafe can only ask eusync to carry a step.
 * When eusync on this device does not answer, cannot carry, or was asked and has not finished, the page says that
 * and the one press that helps, in place of "waiting" for as long as the hand-over lasts.
 */
@Composable
private fun HandoverCarrier(model: LockModel) {
    val why = handoverTrouble(model.eusync, model.eusyncAsked, model.handSlow, model.platform.deviceWord) ?: return
    Warning(why)
    FilledTonalButton(onClick = { openEusync(model) }, modifier = Modifier.fillMaxWidth()) { Label("Open eusync") }
}

/**
 * THE PART OF THE DEVICE THAT HAS THE VAULT, on "Your other devices": it proves it is the person, waits for the
 * new device to ask, takes the six figures, and hands the way in over. It shows no figures of its own.
 */
@Composable
fun HandoverGive(model: LockModel) {
    var figures by remember { mutableStateOf("") }
    var started by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { model.clearGiving() } }
    Text("Without typing the 24 words", style = MaterialTheme.typography.titleMedium)
    val no = model.handHaveRefusal()
    when (val s = model.handHave) {
        LockModel.HandHave.Off -> {
            Hint("This device can let your other device in. There: open eusafe, choose I already have a vault, choose its PIN or passphrase, then Get in from your other device. Here: start below, and type the six figures it shows.")
            if (no != null) Hint(no)
            else if (!started) FilledTonalButton(onClick = { started = true }, modifier = Modifier.fillMaxWidth()) { Label("Let another device in") }
            else {
                Warning("Only go on if the other device is in your hands. Nobody else ever needs this: someone who asks you to do it by phone or message is after your vault.")
                Reconfirm(model, "First, show it is you: this gives the other device everything the 24 words give.", action = "Start") { e -> figures = ""; model.giveToOtherDevice(e) }
                TextButton(onClick = { started = false }) { Label("Cancel") }
            }
        }
        LockModel.HandHave.Waiting -> {
            Hint("Waiting for your other device to ask… eusync carries each step between the two, so this can take a minute or two. Keep both open. It ends by itself after ten minutes.")
            HandoverCarrier(model)
            TextButton(onClick = { model.stopGiving(); started = false }) { Label("Stop") }
        }
        LockModel.HandHave.Typing -> {
            val go = { if (model.handFigures(figures)) figures = "" }
            Text("Type the six figures your other device shows", style = MaterialTheme.typography.titleSmall)
            com.eumeter.look.EuOutlinedTextField(
                value = figures, onValueChange = { v -> figures = v.filter { it.isDigit() || it == ' ' }.take(7) },
                label = { Label("Six figures") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                // (the figures let a device into the vault: the keyboard is told they are a secret, to learn and suggest nothing)
                keyboardOptions = secretKeys(digits = true, action = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { go() }),
            )
            Button(onClick = go, enabled = Handover.typed(figures) != null, modifier = Modifier.fillMaxWidth()) { Label("Let it in") }
            Hint("One try, within two minutes: wrong figures end it, and nothing is handed over. Only a device in your hands.")
            HandoverCarrier(model)
            TextButton(onClick = { model.stopGiving(); started = false }) { Label("Stop") }
        }
        LockModel.HandHave.Done -> {
            Hint("Handed over. Your other device opens by itself once eusync has carried it there (a minute or two). From then on it holds what your 24 words hold: that cannot be taken back from a device. " +
                "If this was not a device of yours, make a new vault with new words and move what you keep into it.")
            EusyncStanding(model)
            TextButton(onClick = { model.clearGiving(); started = false }) { Label("Done") }
        }
        is LockModel.HandHave.Failed -> {
            Warning(s.why)
            FilledTonalButton(onClick = { model.clearGiving(); started = true }, modifier = Modifier.fillMaxWidth()) { Label("Start again") }
        }
    }
}

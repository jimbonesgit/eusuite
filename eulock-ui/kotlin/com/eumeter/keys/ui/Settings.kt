package com.eumeter.keys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.eumeter.keys.core.Layout
import com.eumeter.keys.core.VaultSession
import kotlinx.coroutines.delay

@Composable
fun SettingsScreen(model: LockModel, back: () -> Unit) {
    val p = model.platform
    val r = model.record ?: return
    var revealed by remember { mutableStateOf<List<String>?>(null) }
    var revealSecret by remember { mutableStateOf("") }
    var practice by remember { mutableStateOf("") }
    var practiceVerdict by remember { mutableStateOf<String?>(null) }
    var enrolWords by remember { mutableStateOf<String?>(null) }
    var askForget by remember { mutableStateOf(false) }

    Page("Settings", onBack = { revealed = null; back() }) {
        Button(onClick = model::lock, modifier = Modifier.fillMaxWidth()) { Text("Lock now") }

        Section("Lock by itself after")
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (m in listOf(1, 5, 15, 60)) TextButton(onClick = { model.setLockMinutes(m) }, enabled = r.lockMinutes != m) {
                Text(if (m == 60) "1 hour" else "$m min")
            }
        }
        Hint("Idle time. Leaving eulock for more than ${LockModel.HIDDEN_GRACE_MS / 1000} s also locks it.")

        Section("Vault folder")
        Hint(when (val s = model.folderStatus) {
            VaultSession.FolderStatus.NotChosen -> "None — the vault is only on this ${p.deviceWord}."
            is VaultSession.FolderStatus.Ok -> "${r.folderLabel} — up to date."
            is VaultSession.FolderStatus.Unavailable -> "${r.folderLabel} — can't be reached (${s.reason})."
            is VaultSession.FolderStatus.OtherVault -> "${r.folderLabel} — holds a different vault (${s.keyId}); nothing is written there."
            is VaultSession.FolderStatus.Newer -> "${r.folderLabel} — written by a newer eulock (format ${s.format})."
        })
        p.FolderButton(if (r.folderRef.isEmpty()) "Choose a folder" else "Move to another folder") { ref, label -> model.changeFolder(ref, label) }
        Hint("Everything this ${p.deviceWord} holds is copied into the new folder. The old folder is left as it is.")

        Section("Quick unlock")
        if (r.quick != null) {
            Hint("On — ${p.quickName}.")
            TextButton(onClick = model::turnOffQuick) { Text("Turn off") }
        } else {
            Hint(if (p.quickAvailable()) "Off — the 24 words open eulock." else "Not available: this ${p.deviceWord} has no screen lock.")
            if (p.quickAvailable() && enrolWords == null) TextButton(onClick = { enrolWords = "" }) { Text("Turn on…") }
            enrolWords?.let { w ->
                WordsField(w, { enrolWords = it }, "Your 24 words, to turn it on")
                if (p.quickNeedsSecret) PassphrasePair(confirmText = "Turn on") { secret ->
                    model.phraseFor(w, setOf(r.keyId))?.let { model.enrolQuick(it.first, secret); enrolWords = null }
                        ?: run { model.notice = "Those words don't open this vault."; secret.fill(' ') }
                } else Button(onClick = {
                    model.phraseFor(w, setOf(r.keyId))?.let { model.enrolQuick(it.first, null); enrolWords = null }
                        ?: run { model.notice = "Those words don't open this vault." }
                }, enabled = w.isNotBlank()) { Text("Turn on") }
            }
        }

        Section("Bring in from another password manager")
        Hint("From 1Password: on a computer, File › Export, choose your account, then the 1PUX format — it keeps " +
            "everything (sections, one-time codes, old passwords). Its CSV export loses some of that. Other managers: their CSV export.")
        val preview = model.importPreview
        if (preview == null) {
            p.FileButton("Choose the export file") { name, open -> model.readImport(name, open) }
        } else {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${preview.source}: ${preview.items.size} items", style = MaterialTheme.typography.titleSmall)
                Hint(preview.byCategory.entries.sortedByDescending { it.value }.joinToString(" · ") { "${it.value} ${it.key}" })
                val archived = preview.items.count { it.archived }
                if (archived > 0) Hint("$archived archived — they arrive in Deleted, restorable.")
                preview.warnings.forEach { Warning(it) }
                Hint("Importing the same export again later updates these entries; it never doubles them.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = model::runImport, enabled = !model.busy && !model.readOnly) { Text("Import ${preview.items.size}") }
                    TextButton(onClick = model::cancelImport) { Text("Cancel") }
                }
            }
        }
        if (model.importDone || preview != null) Warning("The export file holds everything unencrypted. Once you've checked your entries here, delete it " +
            "(and empty the bin / Downloads it sits in).")

        p.ExtraSettings(model)

        Section("Your recovery phrase")
        if (r.quick != null) {
            val shown = revealed
            if (shown == null) {
                if (p.quickNeedsSecret) OutlinedTextField(revealSecret, { revealSecret = it }, label = { Text("This computer's passphrase") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                TextButton(onClick = {
                    val s = if (p.quickNeedsSecret) revealSecret.toCharArray() else null
                    revealSecret = ""
                    model.launch { revealed = model.revealWords(s) ?: run { model.notice = "Not confirmed."; null } }
                }) { Text("Show the 24 words") }
            } else {
                WordGrid(shown)
                TextButton(onClick = { revealed = null }) { Text("Hide them") }
            }
        }
        Hint("Practise now and then: type the words from your paper to check they still open your vault.")
        WordsField(practice, { practice = it; practiceVerdict = null }, "Check my words", minLines = 3)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { practiceVerdict = model.checkWords(practice) }, enabled = practice.isNotBlank()) { Text("Check") }
            practiceVerdict?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }

        if (model.vault.problems.isNotEmpty()) {
            Section("Lines that couldn't be read")
            Hint("Nothing is deleted. Everything else in the vault is shown.")
            SelectionContainer { Column { model.vault.problems.forEach { Text(it, style = MaterialTheme.typography.bodySmall) } } }
        }

        Section("About this vault")
        SelectionContainer {
            Column {
                Hint("Vault key ${r.keyId} · format ${Layout.FORMAT}")
                Hint("This ${p.deviceWord}: ${r.deviceId} (its file is vault/${Layout.ownFile(r.deviceId)})")
                Hint("${counted(model.vault.live.size, "entry", "entries")}, ${model.vault.bin.size} deleted, ${counted(model.vault.versionCount, "version", "versions")}")
            }
        }

        HorizontalDivider()
        TextButton(onClick = { askForget = true }) { Text("Remove eulock from this ${p.deviceWord}…") }
    }
    if (askForget) AlertDialog(
        onDismissRequest = { askForget = false },
        title = { Text("Remove from this ${p.deviceWord}?") },
        text = { Text("This ${p.deviceWord} forgets the vault and its quick unlock. Your vault folder is not touched, and " +
            "the 24 words open it again here or anywhere. Refused while changes haven't reached the folder.") },
        confirmButton = { TextButton(onClick = { askForget = false; model.forget() }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { askForget = false }) { Text("Cancel") } },
    )
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
}

/**
 * eulock's root on both platforms: the screen for the model's state, a line
 * for notices, and the idle lock (any touch, click or key counts as activity).
 */
@Composable
fun EulockApp(model: LockModel) {
    LaunchedEffect(Unit) { while (true) { delay(5_000); model.tick() } }
    EuLockTheme {
        // The Surface sets the content colour: without it text defaults to
        // black, which on the dark scheme made the 24 words near-invisible.
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); model.touched() } }
                }
                .onPreviewKeyEvent { model.touched(); false },
        ) {
            when (val s = model.screen) {
                LockModel.Screen.Loading -> {}
                LockModel.Screen.Welcome -> WelcomeScreen(model)
                is LockModel.Screen.NewPhrase -> NewPhraseScreen(model, s.phrase)
                is LockModel.Screen.Confirm -> ConfirmScreen(model, s.phrase)
                LockModel.Screen.Recover -> RecoverScreen(model)
                is LockModel.Screen.Folder -> FolderScreen(model, s.phrase)
                is LockModel.Screen.Quick -> QuickScreen(model, s.phrase)
                LockModel.Screen.Locked -> LockedScreen(model)
                LockModel.Screen.Open -> OpenVault(model)
            }
            model.pairAsk?.let { ask ->
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text("Let ${ask.name} fill your logins?") },
                    text = { Text("${ask.name} on this computer asks to connect to eulock. Once allowed, it can offer your logins " +
                        "for the site you're on — only while eulock is unlocked — and offer to save new ones. You can remove it in Settings.") },
                    confirmButton = { TextButton(onClick = { model.pairAsk = null; ask.answer.complete(true) }) { Text("Allow") } },
                    dismissButton = { TextButton(onClick = { model.pairAsk = null; ask.answer.complete(false) }) { Text("Don't allow") } },
                )
            }
            model.notice?.let { n ->
                LaunchedEffect(n) { delay(8_000); if (model.notice == n) model.notice = null }
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth()
                        .background(MaterialTheme.colorScheme.inverseSurface, RoundedCornerShape(10.dp)).padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SelectionContainer(Modifier.weight(1f)) { Text(n, color = MaterialTheme.colorScheme.surface) }
                    TextButton(onClick = { model.notice = null }) { Text("OK", color = MaterialTheme.colorScheme.surface) }
                }
            }
        }
        }
    }
}

/** "1 entry", "3 entries": a count with its noun in the right number. */
internal fun counted(n: Int, one: String, many: String): String = "$n ${if (n == 1) one else many}"

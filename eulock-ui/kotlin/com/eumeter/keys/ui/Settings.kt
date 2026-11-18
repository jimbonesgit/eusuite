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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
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
import com.eumeter.keys.core.DeviceRecord
import com.eumeter.keys.core.Layout
import com.eumeter.keys.core.VaultSession
import kotlinx.coroutines.delay

/**
 * Settings' front page: eulock as the person's security system, a row for
 * each part of it. Plain things one tap away; the depth is on the pages.
 */
@Composable
fun SettingsScreen(model: LockModel, back: () -> Unit, go: (Route) -> Unit = {}) {
    val p = model.platform
    val r = model.record ?: return
    var askForget by remember { mutableStateOf(false) }
    Page("Settings", onBack = back) {
        Column {
            NavRow("This ${p.deviceWord}", if (p.quickNeedsSecret) "Passphrase, locking by itself, the clipboard" else "Fingerprint, locking by itself, the clipboard") { go(Route.Device()) }
            NavRow("Recovery", "Your 24 words, where the vault is kept, testing your way back") { go(Route.Recovery) }
            NavRow("Family", "What else on this ${p.deviceWord} uses eulock") { go(Route.Family) }
            if (model.protect != null) NavRow("Protect", "Sealed backups of the family's apps, and restoring them") { go(Route.Protect) }
            NavRow("Bring in passwords", "From 1Password, Bitwarden or a browser") { go(Route.Import()) }
        }
        HorizontalDivider()
        com.eumeter.look.EuTonesRow()
        HorizontalDivider()
        Fold("About this vault") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Hint("${counted(model.vault.live.size, "entry", "entries")}, ${model.vault.bin.size} deleted, ${counted(model.vault.versionCount, "version", "versions")}")
                Hint("Vault key ${r.keyId} · format ${Layout.FORMAT}")
                Hint("This ${p.deviceWord}: ${r.deviceId} (its file is vault/${Layout.ownFile(r.deviceId)})")
            }
        }
        HorizontalDivider()
        TextButton(onClick = { askForget = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
            IconLabel(Icons.Outlined.Delete, "Remove eulock from this ${p.deviceWord}…")
        }
    }
    if (askForget) AlertDialog(
        onDismissRequest = { askForget = false },
        title = { Text("Remove from this ${p.deviceWord}?") },
        text = { Text("This ${p.deviceWord} forgets the vault. Your vault folder is not touched, and " +
            "the 24 words open it again here or anywhere. eulock refuses while changes haven't reached the folder.") },
        confirmButton = { TextButton(onClick = { askForget = false; model.forget() }) { Text("Remove", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) } },
        dismissButton = { TextButton(onClick = { askForget = false }) { Label("Cancel") } },
    )
}

/** This device: how eulock opens here, when it locks by itself, how long a copy lives. */
@Composable
fun DevicePage(model: LockModel, askQuick: Boolean = false, back: () -> Unit) {
    val p = model.platform
    val r = model.record ?: return
    /** The words being typed to switch quick unlock; null = not being changed. */
    var quickWords by remember { mutableStateOf(if (askQuick) "" else null) }
    val quickOn = r.quick != null
    // The switch has moved: the words that moved it are not kept on screen.
    var seen by remember { mutableStateOf(quickOn) }
    LaunchedEffect(quickOn) { if (seen != quickOn) { seen = quickOn; quickWords = null } }

    Page("This ${p.deviceWord}", onBack = back) {
        val can = p.quickAvailable()
        SwitchRow(
            p.quickSwitchLabel, on = quickOn, enabled = quickOn || can,
            detail = when {
                quickOn && p.quickNeedsSecret -> "On. The 24 words still open eulock."
                quickOn -> "On, to open eulock and to show or copy a password. The 24 words still open it."
                !can -> "This ${p.deviceWord} has no ${p.quickName} set up. Add one in the ${p.deviceWord}'s own settings, then come back."
                else -> "Off. The 24 words open eulock."
            },
        ) { quickWords = if (quickWords == null) "" else null }
        quickWords?.let { w ->
            Hint(if (quickOn) "Turning this off takes your 24 words." else "Turning this on takes your 24 words.")
            WordsField(w, { quickWords = it }, "Your 24 words", minLines = 3)
            WordsFeedback(w)
            if (!quickOn && p.quickNote.isNotEmpty()) Hint(p.quickNote)
            if (!quickOn && p.quickNeedsSecret) PassphrasePair(confirmText = "Turn on") { secret -> model.turnOnQuick(w, secret) }
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { if (quickOn) model.turnOffQuick(w) else model.turnOnQuick(w, null) }, enabled = w.isNotBlank() && !model.busy) {
                    Label(if (quickOn) "Turn off" else "Turn on")
                }
                TextButton(onClick = { quickWords = null }) { Label("Cancel") }
            }
        }

        Section("Lock by itself after")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (m in listOf(1, 5, 15, 60)) FilterChip(selected = r.lockMinutes == m, onClick = { model.setLockMinutes(m) }, label = { Label(lockWords(m)) })
        }
        Hint("Time without a touch. Leaving eulock for more than ${LockModel.HIDDEN_GRACE_MS / 1000} s locks it too.")

        Section("Clear copies after")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in DeviceRecord.CLIP_CHOICES) FilterChip(selected = r.clipSeconds == c, onClick = { model.setClipSeconds(c) }, label = { Label(LockModel.clipWords(c)) })
        }
        Hint("A copied password or code is taken off the clipboard again after this time.")
    }
}

/** Recovery: the words, where the vault is kept, the drill, and the way in that needs no eulock. */
@Composable
fun RecoveryPage(model: LockModel, back: () -> Unit) {
    val p = model.platform
    val r = model.record ?: return
    var revealed by remember { mutableStateOf<List<String>?>(null) }
    var revealSecret by remember { mutableStateOf("") }
    var practice by remember { mutableStateOf("") }
    var practiceVerdict by remember { mutableStateOf<String?>(null) }
    val quickOn = r.quick != null

    Page("Recovery", onBack = { revealed = null; back() }) {
        Text("Your 24 words", style = MaterialTheme.typography.titleMedium)
        Hint("They are the only way back into your vault: on a new ${p.deviceWord}, or when ${p.quickName} can't open it. Keep the paper safe.")
        if (!p.quickRevealsPhrase) {
            Hint("eulock showed them once, when the vault was made. It doesn't show them again on this ${p.deviceWord}.")
        } else if (quickOn) {
            val shown = revealed
            if (shown == null) {
                if (p.quickNeedsSecret) OutlinedTextField(revealSecret, { revealSecret = it }, label = { Label("This computer's passphrase") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                TextButton(onClick = {
                    val s = if (p.quickNeedsSecret) revealSecret.toCharArray() else null
                    revealSecret = ""
                    model.launch { revealed = model.revealWords(s) ?: run { model.notice = "That passphrase didn't show them."; null } }
                }) { IconLabel(Icons.Outlined.Visibility, "Show the 24 words") }
            } else {
                WordGrid(shown)
                TextButton(onClick = { revealed = null }) { IconLabel(Icons.Outlined.VisibilityOff, "Hide them") }
            }
        }

        Section("Test your recovery")
        Hint("A drill worth doing now and then. Take your paper and type the words here: eulock says whether they would open your vault. Nothing is changed.")
        WordsField(practice, { practice = it; practiceVerdict = null }, "The words on your paper", minLines = 3)
        WordsFeedback(practice)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { practiceVerdict = model.checkWords(practice) }, enabled = practice.isNotBlank()) { Label("Check") }
            practiceVerdict?.let { v -> SelectionContainer { Text(v, style = MaterialTheme.typography.bodyMedium) } }
        }

        Section("Where the vault is kept")
        Hint(when (val s = model.folderStatus) {
            VaultSession.FolderStatus.NotChosen -> "Only on this ${p.deviceWord}. If it is lost, the 24 words have nothing to open. Choose a folder your devices sync."
            is VaultSession.FolderStatus.Ok -> "${r.folderLabel}, up to date."
            is VaultSession.FolderStatus.Unavailable -> "${r.folderLabel} can't be reached (${s.reason}). Changes wait on this ${p.deviceWord}."
            is VaultSession.FolderStatus.OtherVault -> "${r.folderLabel} holds a different vault (${s.keyId}). Nothing is written there; choose another folder."
            is VaultSession.FolderStatus.Newer -> "${r.folderLabel} was written by a newer eulock (format ${s.format}). Update eulock to change it."
        })
        p.FolderButton(if (r.folderRef.isEmpty()) "Choose a folder" else "Move to another folder", r.folderRef, weighty = r.folderRef.isNotEmpty()) { ref, label -> model.changeFolder(ref, label) }
        if (r.folderRef.isNotEmpty()) Hint("Everything this ${p.deviceWord} holds is copied into the new folder. The old folder is left as it is.")

        if (model.vault.problems.isNotEmpty()) {
            Section("Lines that couldn't be read")
            Hint("Nothing is deleted. Everything else in the vault is shown.")
            SelectionContainer { Column { model.vault.problems.forEach { Text(it, style = MaterialTheme.typography.bodySmall) } } }
        }

        HorizontalDivider(Modifier.padding(top = 6.dp))
        Fold("If eulock itself is gone", "The folder and the words are enough") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Hint("Your vault folder carries a README that says how to open it without this app: a small program, Recover.java, " +
                    "that runs on any computer with Java. It asks for the 24 words and prints what you kept.")
                SelectionContainer {
                    Text("java Recover.java /path/to/eulock", fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(8.dp)).padding(10.dp))
                }
            }
        }
    }
}

/**
 * Family: what else on this device uses eulock. Only what exists is here —
 * filling logins in (the phone's apps and browsers; eubrowser on the
 * desktop). Each is off until the person switches it on.
 */
@Composable
fun FamilyPage(model: LockModel, back: () -> Unit) {
    Page("Family", onBack = back) {
        Hint("eulock is the lock of the eu family. What uses it on this ${model.platform.deviceWord} is listed here, and only does so once you switch it on.")
        model.platform.ExtraSettings(model)
    }
}

/** Bringing logins in from another password manager. */
@Composable
fun ImportPage(model: LockModel, back: () -> Unit) {
    val p = model.platform
    Page("Bring in passwords", onBack = { model.cancelImport(); back() }) {
        Hint("Export from the password manager you use now, then choose that file here. eulock shows what it holds before anything is saved.")
        val preview = model.importPreview
        if (preview == null) {
            p.FileButton("Choose the export file") { name, open -> model.readImport(name, open) }
            Fold("How to export", "1Password, Bitwarden, Chrome, Firefox") {
                Hint("1Password: on a computer, File › Export, choose your account, then the 1PUX format. It keeps " +
                    "everything (sections, one-time codes, old passwords); its CSV export loses some of that. Others: their CSV export.")
            }
        } else {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SelectionContainer { Text("${preview.source}: ${counted(preview.items.size, "item", "items")}", style = MaterialTheme.typography.titleSmall) }
                Hint(preview.byCategory.entries.sortedByDescending { it.value }.joinToString(" · ") { "${it.value} ${it.key}" })
                val archived = preview.items.count { it.archived }
                if (archived > 0) Hint("$archived archived: ${if (archived == 1) "it arrives" else "they arrive"} in Deleted, and can be restored.")
                preview.warnings.forEach { Warning(it) }
                Hint("Bringing the same export in again later updates these entries; it never doubles them.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = model::runImport, enabled = !model.busy && !model.readOnly) { Label("Bring in ${preview.items.size}") }
                    TextButton(onClick = model::cancelImport) { Label("Cancel") }
                }
            }
        }
        if (model.importDone || preview != null) Warning("The export file holds everything unlocked. Once you've checked your entries here, delete it, " +
            "and empty the bin or Downloads folder it sits in.")
    }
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
                LockModel.Screen.Intro -> IntroScreen(model)
                is LockModel.Screen.NewPhrase -> NewPhraseScreen(model, s.phrase)
                is LockModel.Screen.Confirm -> ConfirmScreen(model, s.phrase)
                LockModel.Screen.Recover -> RecoverScreen(model)
                is LockModel.Screen.Folder -> FolderScreen(model, s.phrase)
                is LockModel.Screen.Quick -> QuickScreen(model, s.phrase, s.settingUp)
                LockModel.Screen.Locked -> LockedScreen(model)
                LockModel.Screen.Open -> OpenVault(model)
            }
            model.pairAsk?.let { ask ->
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text("Let ${ask.name} fill your logins?") },
                    text = { Text("${ask.name} on this computer asks to connect to eulock. Once allowed, it can offer your logins " +
                        "for the site you're on, only while eulock is unlocked, and offer to save new ones. You can remove it in Settings › Family.") },
                    confirmButton = { TextButton(onClick = { model.pairAsk = null; ask.answer.complete(true) }) { Label("Allow") } },
                    dismissButton = { TextButton(onClick = { model.pairAsk = null; ask.answer.complete(false) }) { Label("Don't allow") } },
                )
            }
            model.notice?.let { n ->
                LaunchedEffect(n) { delay(8_000); if (model.notice == n) model.notice = null }
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth()
                        .background(MaterialTheme.colorScheme.inverseSurface, RoundedCornerShape(10.dp)).padding(start = 14.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.foundation.layout.Box(Modifier.weight(1f), propagateMinConstraints = true) { SelectionContainer { Text(n, color = MaterialTheme.colorScheme.inverseOnSurface) } }
                    IconAction(Icons.Outlined.Close, "Dismiss", onClick = { model.notice = null }, tint = MaterialTheme.colorScheme.inverseOnSurface)
                }
            }
        }
        }
    }
}

/** "1 entry", "3 entries": a count with its noun in the right number. */
internal fun counted(n: Int, one: String, many: String): String = "$n ${if (n == 1) one else many}"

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
 * Settings' front page: a row for each thing a person comes here to do,
 * named by what it does. Plain things one tap away; the depth is on the pages.
 */
@Composable
fun SettingsScreen(model: LockModel, back: () -> Unit, go: (Route) -> Unit = {}) {
    val p = model.platform
    val r = model.record ?: return
    var askForget by remember { mutableStateOf(false) }
    Page("Settings", onBack = back) {
        Column {
            NavRow("This ${p.deviceWord}", if (p.quickNeedsSecret) "Passphrase, locking by itself, the clipboard" else "PIN, fingerprint, locking by itself, the clipboard") { go(Route.Device()) }
            NavRow("Recovery", (if (r.wordsKept) "Your 24 words" else "Your 24 words: not written down yet") + ", the backup folder, testing your way back") { go(Route.Recovery) }
            p.fillName?.let { name -> NavRow(name, (if (p.fillOn()) "On. " else "Off. ") + p.fillAbout) { go(Route.Fill()) } }
            NavRow("Bring in passwords", "From 1Password, Bitwarden, a browser, or an eusafe export") { go(Route.Import()) }
            NavRow("Export", "Take everything out: a file for another password manager, or an encrypted copy") { go(Route.Export) }
            if (model.protect != null) NavRow("Protect", "Backups of eumeter, eumessages and euweather that only your 24 words open") { go(Route.Protect()) }
        }
        HorizontalDivider()
        com.eumeter.look.EuThemeRow(device = p.deviceWord)
        com.eumeter.look.EuTonesRow()
        HorizontalDivider()
        Fold("About this vault") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Hint("${counted(model.vault.live.size, "entry", "entries")}, ${model.vault.bin.size} deleted, ${counted(model.vault.versionCount, "saved version", "saved versions")}")
                Hint("This vault's name in its files: ${r.keyId}. It tells one vault from another and is no secret.")
                Hint("This ${p.deviceWord}'s name in the backup folder: ${r.deviceId} (it writes the file vault/${Layout.ownFile(r.deviceId)})")
            }
        }
        HorizontalDivider()
        TextButton(onClick = { askForget = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
            IconLabel(Icons.Outlined.Delete, "Remove eusafe from this ${p.deviceWord}…")
        }
    }
    if (askForget) AlertDialog(
        onDismissRequest = { askForget = false },
        title = { Text("Remove from this ${p.deviceWord}?") },
        text = { Text("This ${p.deviceWord} forgets the vault. Your backup folder is not touched, and " +
            "the 24 words open it again here or anywhere. eusafe refuses while changes haven't reached the folder" +
            (if (!r.wordsKept) ", and while your recovery words aren't written down." else ".")) },
        confirmButton = { TextButton(onClick = { askForget = false; model.forget() }) { Text("Remove", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) } },
        dismissButton = { TextButton(onClick = { askForget = false }) { Label("Cancel") } },
    )
}

/**
 * This device: how eusafe opens here, when it locks by itself, how long a copy
 * lives. Changing how it opens takes a fresh PIN, passphrase or fingerprint
 * (2026-11-22: it took all 24 words) — the words only where nothing else is set.
 */
@Composable
fun DevicePage(model: LockModel, fingerOn: Boolean = false, back: () -> Unit, words: () -> Unit = {}) {
    val p = model.platform
    val r = model.record ?: return
    /** What is being changed: "typed" (set or change the PIN / passphrase) or "finger" (turn the fingerprint on); null = nothing. */
    var doing by remember { mutableStateOf(if (fingerOn && !model.hasFinger) "finger" else null) }
    /** The fresh proof given for "typed", held until the new PIN is typed; wiped when it is used or the page goes. */
    var proof by remember { mutableStateOf<ByteArray?>(null) }
    val held = androidx.compose.runtime.rememberUpdatedState(proof)
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { held.value?.fill(0) } }
    fun stop() { proof?.fill(0); proof = null; doing = null }
    val typedOn = model.hasTyped
    val name = if (p.quickNeedsSecret) "Passphrase" else "PIN or passphrase"

    Page("This ${p.deviceWord}", onBack = back) {
        Text("How eusafe opens here", style = MaterialTheme.typography.titleMedium)
        // ---- the PIN or passphrase
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(name, style = MaterialTheme.typography.bodyMedium)
                Text(when {
                    typedOn && !r.wordsKept -> "On. Until your recovery words are written down it is the way in, and can't be turned off."
                    typedOn -> "On. The 24 words still open eusafe if you forget it."
                    else -> "Off."
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledTonalButton(onClick = { if (doing == "typed") stop() else { stop(); doing = "typed" } }) { Label(if (typedOn) "Change" else "Set one") }
        }
        if (doing == "typed") {
            val e = proof
            if (e == null) Reconfirm(model, if (typedOn) "First the one you use now" + (if (model.hasFinger) ", or your fingerprint." else ".") else "First, show it is you.") { proof = it }
            else PassphrasePair("New ${model.typedWord}", p.typedMin,
                if (p.quickNeedsSecret) "Used only on this computer." else "eusafe's own, not the PIN of your screen lock. Digits or words; longer is safer.",
                "Use this", enabled = !model.busy) { secret -> proof = null; doing = null; model.setTyped(e, secret) }
            TextButton(onClick = { stop() }) { Label("Cancel") }
        }
        if (typedOn && doing == null) {
            if (r.wordsKept) TextButton(onClick = { model.removeTyped() }, enabled = !model.busy) { Label("Stop using a ${model.typedWord}") }
            else TextButton(onClick = words) { Label("Write down your recovery words") }
        }

        // ---- the fingerprint (the phone)
        if (!p.quickNeedsSecret) {
            val on = model.hasFinger
            val can = p.quickAvailable()
            SwitchRow(
                p.quickSwitchLabel, on = on, enabled = on || can,
                detail = when {
                    on -> "On, to open eusafe and to show or copy a password."
                    !can -> "This ${p.deviceWord} has no fingerprint set up. Add one in the ${p.deviceWord}'s own settings, then come back."
                    else -> "Off."
                },
            ) { if (on) model.fingerOff() else { stop(); doing = if (doing == "finger") null else "finger" } }
            if (doing == "finger" && !on) {
                if (p.quickNote.isNotEmpty()) Hint(p.quickNote)
                Reconfirm(model, "Turning it on takes your ${if (typedOn) model.typedWord else "24 words"} once.", action = "Turn on") { e -> doing = null; model.fingerOn(e) }
                TextButton(onClick = { stop() }) { Label("Cancel") }
            }
        }

        Section("Lock by itself after")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (m in listOf(1, 5, 15, 60)) FilterChip(selected = r.lockMinutes == m, onClick = { model.setLockMinutes(m) }, label = { Label(lockWords(m)) })
        }
        Hint("Time without a touch. Leaving eusafe for more than ${LockModel.HIDDEN_GRACE_MS / 1000} s locks it too. What you were typing is kept and comes back when you unlock.")

        Section("Clear copies after")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in DeviceRecord.CLIP_CHOICES) FilterChip(selected = r.clipSeconds == c, onClick = { model.setClipSeconds(c) }, label = { Label(LockModel.clipWords(c)) })
        }
        Hint("A copied password or code is taken off the clipboard again after this time.")
    }
}

/** Recovery: the words (write them, see them again, test them), the backup folder, and the way in that needs no eusafe. */
@Composable
fun RecoveryPage(model: LockModel, back: () -> Unit, go: (Route) -> Unit = {}) {
    val p = model.platform
    val r = model.record ?: return
    var revealed by remember { mutableStateOf<List<String>?>(null) }
    var asking by remember { mutableStateOf(false) }
    var practice by remember { mutableStateOf("") }
    var practiceVerdict by remember { mutableStateOf<String?>(null) }

    Page("Recovery", onBack = { revealed = null; back() }) {
        Text("Your 24 words", style = MaterialTheme.typography.titleMedium)
        Hint("They are the way back into your vault: on a new ${p.deviceWord}, or when nothing else can open it. Keep the paper safe.")
        if (!r.wordsKept) {
            Warning("Not written down yet. Until they are, losing this ${p.deviceWord} or forgetting your ${model.typedWord} loses everything you keep here.")
            FilledTonalButton(onClick = { go(Route.Words()) }, modifier = Modifier.fillMaxWidth()) { Label("Write down your recovery words") }
        } else {
            // LOST THE PAPER? (2026-11-22) The phone never showed the words again; whoever lost the paper had no way to
            // make another. They are shown again behind a fresh PIN, passphrase or fingerprint — the same words.
            val shown = revealed
            when {
                shown != null -> {
                    WordGrid(shown)
                    Warning("Paper only. No photo, no screenshot: whoever has these words can open your vault.")
                    TextButton(onClick = { revealed = null }) { IconLabel(Icons.Outlined.VisibilityOff, "Hide them") }
                }
                asking && (model.hasTyped || model.hasFinger) ->
                    Reconfirm(model, "Lost the paper, or want a second copy? They are shown after a fresh unlock.", action = "Show my recovery words") { e ->
                        val ph = model.wordsOf(e); revealed = ph.words(); ph.wipe(); asking = false
                    }
                model.hasTyped || model.hasFinger -> TextButton(onClick = { asking = true }) { IconLabel(Icons.Outlined.Visibility, "Show my recovery words") }
                else -> Hint("On this ${p.deviceWord} only the words themselves open eusafe, so it can't show them. Set a ${model.typedWord} in Settings › This ${p.deviceWord} to be able to see them again here.")
            }
        }

        Section("Test your recovery")
        Hint("A drill worth doing now and then. Take your paper and type the words here: eusafe says whether they would open your vault. Nothing is changed.")
        WordsField(practice, { practice = it; practiceVerdict = null }, "The words on your paper", minLines = 3)
        WordsFeedback(practice)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { practiceVerdict = model.checkWords(practice) }, enabled = practice.isNotBlank()) { Label("Check") }
            practiceVerdict?.let { v -> SelectionContainer { Text(v, style = MaterialTheme.typography.bodyMedium) } }
        }

        Section("The backup folder")
        Hint(when (val s = model.folderStatus) {
            VaultSession.FolderStatus.NotChosen -> "None yet: your vault is only on this ${p.deviceWord}. If it is lost, the 24 words have nothing to open."
            is VaultSession.FolderStatus.Ok -> "${r.folderLabel}, up to date. eusafe keeps a locked copy there; whatever syncs or carries that folder carries it."
            is VaultSession.FolderStatus.Unavailable -> "${r.folderLabel} can't be reached (${s.reason}). Changes wait on this ${p.deviceWord}."
            is VaultSession.FolderStatus.OtherVault -> "${r.folderLabel} holds a different vault. Nothing is written there; choose another folder."
            is VaultSession.FolderStatus.Newer -> "${r.folderLabel} was written by a newer eusafe. Update eusafe to change it."
        })
        if (r.folderRef.isEmpty()) FilledTonalButton(onClick = { go(Route.Backup()) }, modifier = Modifier.fillMaxWidth()) { Label("Set up a backup folder") }
        else {
            p.FolderButton("Move to another folder", r.folderRef, weighty = true) { ref, label -> model.changeFolder(ref, label) }
            Hint("Everything this ${p.deviceWord} holds is copied into the new folder. The old folder is left as it is.")
        }

        if (model.vault.problems.isNotEmpty()) {
            Section("Lines that couldn't be read")
            Hint("Nothing is deleted. Everything else in the vault is shown.")
            SelectionContainer { Column { model.vault.problems.forEach { Text(it, style = MaterialTheme.typography.bodySmall) } } }
        }

        HorizontalDivider(Modifier.padding(top = 6.dp))
        Fold("If eusafe itself is gone", "The folder and the words are enough") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Hint("Your backup folder carries a README that says how to open it without this app: a small program, Recover.java, " +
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
 * Filling logins in elsewhere on this device — the phone's autofill, the
 * desktop's eubrowser — under its own name (2026-11-22: it was "Family — what
 * else on this phone uses eusafe"). Off until the person switches it on.
 */
@Composable
fun FillPage(model: LockModel, back: () -> Unit) {
    Page(model.platform.fillName ?: "Filling in", onBack = back) {
        model.platform.ExtraSettings(model)
    }
}

/** Bringing logins in from another password manager, or from eusafe's own export. */
@Composable
fun ImportPage(model: LockModel, back: () -> Unit) {
    val p = model.platform
    var pass by remember { mutableStateOf("") }
    Page("Bring in passwords", onBack = { model.cancelImport(); back() }) {
        Hint("Export from the password manager you use now, then choose that file here. eusafe shows what it holds before anything is saved.")
        val preview = model.importPreview
        val sealed = model.importSealed
        if (model.readOnly) Warning("This vault was written by a newer eusafe. Nothing can be brought in until eusafe is updated.")
        if (sealed != null) {
            Text("An encrypted eusafe export", style = MaterialTheme.typography.titleSmall)
            val go = { if (pass.isNotEmpty() && !model.busy) { val s = pass.toCharArray(); pass = ""; model.openImport(s) } }
            SecretField(pass, { pass = it }, "The passphrase chosen for that export", onGo = go)
            if (model.busy) Hint("Opening…")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = go, enabled = pass.isNotEmpty() && !model.busy) { Label("Open it") }
                TextButton(onClick = { pass = ""; model.cancelImport() }) { Label("Cancel") }
            }
        } else if (preview == null) {
            if (model.busy) Hint("Reading…")
            p.FileButton("Choose the export file") { name, open -> model.readImport(name, open) }
            Fold("How to export", "1Password, Bitwarden, Chrome, Firefox") {
                Hint("1Password: on a computer, File › Export, choose your account, then the 1PUX format. It keeps " +
                    "everything (sections, one-time codes, old passwords); its CSV export loses some of that. Others: their CSV export. " +
                    "eusafe's own exports (Settings › Export) come back in here too.")
            }
        } else {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SelectionContainer { Text("${preview.source}: ${counted(preview.items.size, "item", "items")}", style = MaterialTheme.typography.titleSmall) }
                Hint(preview.byCategory.entries.sortedByDescending { it.value }.joinToString(" · ") { "${it.value} ${it.key}" })
                val archived = preview.items.count { it.archived }
                if (archived > 0) Hint("$archived archived: ${if (archived == 1) "it arrives" else "they arrive"} in Deleted, and can be restored.")
                preview.warnings.forEach { Warning(it) }
                if (preview.items.isEmpty()) Warning("Nothing to bring in: the file holds no entries.")
                Hint("Bringing the same export in again later updates these entries; it never doubles them.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = model::runImport, enabled = !model.busy && !model.readOnly && preview.items.isNotEmpty()) { Label("Bring in ${preview.items.size}") }
                    TextButton(onClick = model::cancelImport) { Label("Cancel") }
                }
            }
        }
        if (model.importDone || preview != null) Warning("A plain export file holds everything unlocked. Once you've checked your entries here, delete it, " +
            "and empty the bin or Downloads folder it sits in.")
    }
}

/**
 * Export (2026-11-22: there was no way out but `java Recover.java`): behind a
 * fresh unlock, everything as a CSV another password manager reads — plain
 * text, said before it is made — or as an encrypted file only eusafe opens.
 */
@Composable
fun ExportPage(model: LockModel, back: () -> Unit) {
    val p = model.platform
    var proven by remember { mutableStateOf(false) }
    var understood by remember { mutableStateOf(false) }
    var pass by remember { mutableStateOf("") }
    var pass2 by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf<String?>(null) }
    val day = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date()) }
    val done = { what: String -> { where: String?, error: String? ->
        if (where != null) { saved = "$what saved: $where"; model.notice = "$what saved." }
        else if (error != null) model.fail("Not exported: $error.")
    } }
    Page("Export", onBack = back) {
        val n = model.vault.live.size
        Hint("Takes what you keep out of eusafe, as a file you save where you choose. Nothing is removed from eusafe.")
        if (n == 0) { Hint("There is nothing to export yet."); return@Page }
        if (!proven) {
            Reconfirm(model, "First, show it is you: an export holds every password.", action = "Continue") { e -> e.fill(0); proven = true }
            return@Page
        }
        saved?.let { Warning(it) }

        Section("An encrypted copy")
        Hint("Everything (${counted(model.vault.entries.size, "entry", "entries")}, with deleted ones and older passwords), locked with a passphrase you choose for this file. " +
            "Only eusafe opens it: Settings › Bring in passwords, here or on another device.")
        SecretField(pass, { pass = it }, "Passphrase for this file")
        SecretField(pass2, { pass2 = it }, "The same again")
        val ok = pass.length >= 8 && pass == pass2
        Hint(when {
            pass.isNotEmpty() && pass.length < 8 -> "At least 8 characters."
            pass2.isNotEmpty() && pass != pass2 -> "The two don't match."
            else -> "Without this passphrase the file can't be opened by anyone, you included. It is not your eusafe ${model.typedWord} unless you type the same."
        })
        p.SaveButton("Save the encrypted copy", "eusafe-export-$day.json", weighty = false, enabled = ok,
            make = { model.exportSealed(pass.toCharArray()) }, onDone = { w, e -> if (w != null) { pass = ""; pass2 = "" }; done("Encrypted copy")(w, e) })

        Section("A file for another password manager")
        Hint("A CSV with the usual columns (name, website, username, password, authenticator key, notes) for your ${counted(n, "entry", "entries")}. Most password managers and browsers read it.")
        Warning("This file is NOT locked. Anyone who gets it, and any app that can read where you save it, reads every password in it. " +
            "Bring it into the other app at once, then delete it and empty the bin.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Checkbox(understood, { understood = it })
            Text("I understand the file can be read by anyone", modifier = Modifier.weight(1f))
        }
        p.SaveButton("Save the unlocked CSV", "eusafe-passwords-$day.csv", weighty = true, enabled = understood,
            make = { model.exportCsv() }, onDone = { w, e -> done("CSV")(w, e) })
    }
}

/**
 * eusafe's root on both platforms: the screen for the model's state, a line
 * for notices, and the idle lock (any touch, click or key counts as activity).
 */
@Composable
fun EulockApp(model: LockModel) {
    LaunchedEffect(Unit) { while (true) { delay(5_000); model.tick() } }
    EuLockTheme {
        // The Surface sets the content colour: without it text defaults to
        // black, which on the dark scheme made the 24 words near-invisible.
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        androidx.compose.runtime.CompositionLocalProvider(LocalKeys provides model.keys) {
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
                is LockModel.Screen.Start -> StartScreen(model, s.phrase)
                LockModel.Screen.Recover -> RecoverScreen(model)
                is LockModel.Screen.Quick -> QuickScreen(model, s.phrase, s.settingUp)
                LockModel.Screen.Locked -> LockedScreen(model)
                LockModel.Screen.Open -> OpenVault(model)
                LockModel.Screen.Damaged -> DamagedScreen(model)
            }
            model.pairAsk?.let { ask ->
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text("Let ${ask.name} fill your logins?") },
                    text = { Text("${ask.name} on this computer asks to connect to eusafe. Once allowed, it can offer your logins " +
                        "for the site you're on, only while eusafe is unlocked, and offer to save new ones. You can remove it in Settings › ${model.platform.fillName ?: "Filling in"}.") },
                    confirmButton = { TextButton(onClick = { model.pairAsk = null; ask.answer.complete(true) }) { Label("Allow") } },
                    dismissButton = { TextButton(onClick = { model.pairAsk = null; ask.answer.complete(false) }) { Label("Don't allow") } },
                )
            }
            // THE FAMILY'S CHIP (eu-look EuChip, docs/FAMILY_UI.md §14): bottom centre, a tap or a swipe puts it away.
            // A refusal can take a few lines; the chip wraps them rather than cut the reason off. A passing word goes
            // by itself; something that did NOT happen stays until it is put away (2026-11-22: a failed save was gone in 8 s).
            model.notice?.let { n ->
                val stays = model.noticeStays
                if (!stays) LaunchedEffect(n) { delay(8_000); if (model.notice == n && !model.noticeStays) model.notice = null }
                com.eumeter.look.EuChip(
                    text = n, onDismiss = { model.notice = null }, lines = if (stays) 6 else 4,
                    action = if (stays) "OK" else null, onAction = { model.notice = null },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                )
            }
        }
        }
        }
    }
}

/** "1 entry", "3 entries": a count with its noun in the right number. */
internal fun counted(n: Int, one: String, many: String): String = "$n ${if (n == 1) one else many}"

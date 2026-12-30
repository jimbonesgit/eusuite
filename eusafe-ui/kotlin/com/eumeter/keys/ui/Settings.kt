package com.eumeter.keys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ImportExport
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.FilledTonalButton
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
import com.eumeter.look.EuShapes

/**
 * SETTINGS, ORGANISED (F4, 2026-12-07; eu-look EuSettings, as euview's): a
 * few groups under one search, each its own page. Every row is one that
 * stood here before, with its words: the front page's six destinations, the
 * theme and tones rows, "About this vault" and the removal. "This phone" and
 * "Recovery" show their pages' own rows in place, so search can land on one;
 * bringing in, export and Protect stay the flows they are, a row away.
 * [pages] is held by the caller so a flow left from a group comes back to it.
 */
@Composable
fun SettingsScreen(
    model: LockModel, back: () -> Unit, go: (Route) -> Unit = {},
    pages: com.eumeter.look.EuSettingsState = com.eumeter.look.rememberEuSettingsState(),
) {
    val p = model.platform
    val r = model.record ?: return
    var askForget by remember { mutableStateOf(false) }
    // Back and Esc step out of a group's page (or a search) first, then leave the settings
    PageBack { if (!pages.back()) back() }
    val removeLabel = SettingsWords.removeLabel(p.deviceWord)
    val words = SettingsWords.of(
        device = p.deviceWord, typedOnly = p.quickNeedsSecret, quickLabel = p.quickSwitchLabel, fillName = p.fillName,
        protect = model.protect != null, problems = model.vault.problems.isNotEmpty(), hidden = model.vault.hidden.isNotEmpty(),
    )
    val groups = listOfNotNull(
        com.eumeter.look.EuSettingsGroup(
            GROUP_DEVICE, "This ${p.deviceWord}",
            if (p.quickNeedsSecret) "Passphrase, locking by itself, the clipboard" else "PIN, fingerprint, locking by itself, the clipboard",
            Icons.Outlined.Lock,
            words.getValue(GROUP_DEVICE),
        ) { GroupColumn { DeviceBody(model, words = { go(Route.Words()) }) } },
        com.eumeter.look.EuSettingsGroup(
            GROUP_RECOVERY, "Recovery",
            (if (r.wordsKept) "Your 24 words" else "Your 24 words: not written down yet") + ", the backup folder, testing your way back",
            Icons.Outlined.Key,
            words.getValue(GROUP_RECOVERY),
        ) { GroupColumn { RecoveryBody(model, go) } },
        p.fillName?.let { name ->
            com.eumeter.look.EuSettingsGroup(
                GROUP_FILL, name, (if (p.fillOn()) "On. " else "Off. ") + p.fillAbout, Icons.Outlined.Password,
                words.getValue(GROUP_FILL),
            ) {
                // as the page's Back did: filling in was offered and answered, taken or not
                androidx.compose.runtime.DisposableEffect(Unit) { onDispose { model.fillAnswered() } }
                GroupColumn { p.ExtraSettings(model) }
            }
        },
        com.eumeter.look.EuSettingsGroup(
            GROUP_MOVING, "Bring in and export",
            "From another password manager, a file to take out" + (if (model.protect != null) ", backups of the family's apps." else "."),
            Icons.Outlined.ImportExport,
            words.getValue(GROUP_MOVING),
        ) {
            com.eumeter.look.EuSettingAnchor("Bring in passwords") {
                NavRow("Bring in passwords", "From 1Password, Bitwarden, KeePass, Proton Pass, a browser, an authenticator app, or an eusafe export") { go(Route.Import()) }
            }
            com.eumeter.look.EuSettingAnchor("Export") {
                NavRow("Export", "Take everything out: a file for another password manager, or an encrypted copy") { go(Route.Export) }
            }
            if (model.protect != null) com.eumeter.look.EuSettingAnchor("Protect") {
                NavRow("Protect", "Backups of eumeter, eumessages and euweather that only your 24 words open") { go(Route.Protect()) }
            }
        },
        com.eumeter.look.EuSettingsGroup(
            GROUP_LOOK, "Look", "Dark or light, tones.", Icons.Outlined.Palette,
            words.getValue(GROUP_LOOK),
        ) {
            com.eumeter.look.EuSettingAnchor("Theme") { com.eumeter.look.EuThemeRow(device = p.deviceWord) }
            com.eumeter.look.EuSettingAnchor(com.eumeter.look.EuTones.LABEL) { com.eumeter.look.EuTonesRow() }
        },
        com.eumeter.look.EuSettingsGroup(
            GROUP_VAULT, "This vault", "What it holds, its names, removing eusafe from this ${p.deviceWord}.", Icons.Outlined.Info,
            words.getValue(GROUP_VAULT),
        ) {
            com.eumeter.look.EuSettingAnchor("About this vault") {
                // open: it is what this page is for (on the single column it was a closed fold)
                Fold("About this vault", startOpen = true) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Hint("${counted(model.vault.kept.size + model.vault.made.size, "entry", "entries")}, " +
                            (if (model.vault.archived.isNotEmpty()) "${model.vault.archived.size} archived, " else "") +
                            "${model.vault.binShown.size} deleted, ${counted(model.vault.versionCount, "saved version", "saved versions")}")
                        Hint("This vault's name in its files: ${r.keyId}. It tells one vault from another and is no secret.")
                        Hint("This ${p.deviceWord}'s name in the backup folder: ${r.deviceId} (it writes the file vault/${Layout.ownFile(r.deviceId)})")
                    }
                }
            }
            com.eumeter.look.EuSettingAnchor("Sharing") {
                val offered = model.vault.offered.size
                NavRow("Sharing", "With people who have eusafe, and a sealed page for someone who has not",
                    if (offered > 0) counted(offered, "collection is", "collections are") + " shared with you and not answered" else null) { go(Route.Sharing()) }
            }
            com.eumeter.look.EuSettingAnchor("Password health") {
                NavRow("Password health", "Reused, weak and long-unchanged passwords, worked out on this ${p.deviceWord}") {
                    model.launch { if (model.confirmSecret()) go(Route.Health(fromHome = false)) }
                }
            }
            com.eumeter.look.EuSettingAnchor("Known-breach check") {
                NavRow("Known-breach check", if (model.breach.on) "On, on this ${p.deviceWord}. What is sent, to whom, and Check now" else "Off. Whether a password is in the lists found in breaches; what asking would send") {
                    go(Route.Breach())
                }
            }
            com.eumeter.look.EuSettingAnchor("Travel") {
                NavRow("Travel", "For a trip: take most of your vault off this ${p.deviceWord}, and bring it back after") { go(Route.Travel) }
            }
            com.eumeter.look.EuSettingAnchor("Remembered per site") {
                NavRow("Remembered per site", "How passwords are made for each site where you changed a suggestion; Forget") { go(Route.Sites()) }
            }
            HorizontalDivider()
            com.eumeter.look.EuSettingAnchor(removeLabel) {
                TextButton(onClick = { askForget = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    IconLabel(Icons.Outlined.Delete, removeLabel)
                }
            }
        },
    )
    // held to a page's readable width, as every eusafe page is
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
        com.eumeter.look.EuSettingsPages(groups, pages, onBack = back, modifier = Modifier.widthIn(max = 640.dp))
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
 * WHAT THE SETTINGS' SEARCH READS, group by group and in the pages' own order:
 * each setting by the words on its row or section, and other words a person
 * might look for it by. Pure, so a test holds that every row can be found.
 */
object SettingsWords {
    fun typedName(typedOnly: Boolean) = if (typedOnly) "Passphrase" else "PIN or passphrase"
    fun startLabel(device: String) = "Start with the $device"
    fun removeLabel(device: String) = "Remove eusafe from this $device…"

    fun of(
        device: String, typedOnly: Boolean, quickLabel: String, fillName: String?, protect: Boolean, problems: Boolean = false, hidden: Boolean = false,
    ): Map<String, List<com.eumeter.look.EuSetting>> {
        fun s(label: String, words: String) = com.eumeter.look.EuSetting(label, words)
        return linkedMapOf(
            GROUP_DEVICE to listOfNotNull(
                s(typedName(typedOnly), "password code change set how eusafe opens here unlock"),
                if (!typedOnly) s(quickLabel, "fingerprint biometric unlock") else null,
                s("Lock by itself after", "auto lock minutes idle time"),
                if (typedOnly) s(startLabel(device), "autostart startup login log in background tray running boot") else null,
                s("Clear copies after", "clipboard copy seconds password code"),
            ),
            GROUP_RECOVERY to listOfNotNull(
                s("Your 24 words", "recovery words phrase paper show write down print sheet"),
                s("Test your recovery", "drill check practice type"),
                s("Trusted people", "emergency access family heir inherit pieces split share words someone else death hospital"),
                s("The backup folder", "move another folder copy sync"),
                if (hidden) s("Entries that are not shown", "hidden missing gone two collections claim shared stand in") else null,
                if (problems) s("Lines that couldn't be read", "problems damaged") else null,
                s("If eusafe itself is gone", "Recover.java README without the app"),
            ),
            GROUP_FILL to listOfNotNull(fillName?.let { s(it, "autofill fill logins usernames passwords browser eubrowser save suggestions passkeys passkey" + if (typedOnly) " quick find shortcut key anywhere small window ssh key agent git terminal sign login start command script secret print" else "") }),
            GROUP_MOVING to listOfNotNull(
                s("Bring in passwords", "import 1Password Bitwarden KeePass KeePassXC Proton Pass LastPass NordPass Dashlane Chrome Edge Firefox Safari browser csv undo eusafe export"),
                s("Export", "csv encrypted copy take everything out another password manager"),
                if (protect) s("Protect", "backups eumeter eumessages euweather restore 24 words") else null,
            ),
            GROUP_LOOK to listOf(
                s("Theme", "dark light appearance $device"),
                s(com.eumeter.look.EuTones.LABEL, "colour color"),
            ),
            GROUP_VAULT to listOf(
                s("About this vault", "entries deleted archived saved versions name device files"),
                s("Sharing", "share shared people person collection family send give code words sealed page without eusafe"),
                s("Password health", "reused weak old strength duplicate same password check"),
                s("Known-breach check", "breach breached leaked leak pwned hacked exposed known haveibeenpwned internet eubrowser"),
                s("Travel", "trip border customs abroad take off remove hide leave behind journey flight"),
                s("Remembered per site", "suggested password length symbols site settings forget generator"),
                s(removeLabel(device), "forget delete uninstall"),
            ),
        )
    }
}

/** The settings' groups, by id (a link into the settings names one: `EuSettingsState.go`). */
const val GROUP_DEVICE = "device"
const val GROUP_RECOVERY = "recovery"
const val GROUP_FILL = "fill"
const val GROUP_MOVING = "moving"
const val GROUP_LOOK = "look"
const val GROUP_VAULT = "vault"

/** A group's page, spaced as [Page] spaces its rows. */
@Composable
private fun GroupColumn(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)

/** A place the settings' search can land on (eu-look EuSettingAnchor), its rows spaced as the page's. */
@Composable
private fun Landing(label: String, content: @Composable ColumnScope.() -> Unit) =
    com.eumeter.look.EuSettingAnchor(label) { Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp), content = content) }

/**
 * This device: how eusafe opens here, when it locks by itself, how long a copy
 * lives. Changing how it opens takes a fresh PIN, passphrase or fingerprint
 * (2026-11-22: it took all 24 words) — the words only where nothing else is set.
 */
@Composable
fun DevicePage(model: LockModel, fingerOn: Boolean = false, back: () -> Unit, words: () -> Unit = {}) {
    val p = model.platform
    Page("This ${p.deviceWord}", onBack = back) { DeviceBody(model, fingerOn, words) }
}

/** [DevicePage]'s rows: the page's own, and the settings' "This phone" group. */
@Composable
fun DeviceBody(model: LockModel, fingerOn: Boolean = false, words: () -> Unit = {}) {
    val p = model.platform
    val r = model.record ?: return
    /** What is being changed: "typed" (set or change the PIN / passphrase) or "finger" (turn the fingerprint on); null = nothing. */
    var doing by remember { mutableStateOf(if (fingerOn && !model.hasFinger) "finger" else null) }
    /** The fresh proof given for "typed", held until the new PIN is typed; wiped when it is used or the page goes. */
    var proof by remember { mutableStateOf<ByteArray?>(null) }
    val held = androidx.compose.runtime.rememberUpdatedState(proof)
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { held.value?.fill(0) } }
    fun stop() { proof?.fill(0); proof = null; doing = null }
    // (a proof is not held for ever: let go by itself after a while, and asked for again; LockModel.shownMs)
    LaunchedEffect(proof) { if (proof != null) { kotlinx.coroutines.delay(model.shownMs); stop() } }
    val typedOn = model.hasTyped
    val name = if (p.quickNeedsSecret) "Passphrase" else "PIN or passphrase"

    Text("How eusafe opens here", style = MaterialTheme.typography.titleMedium)
    // ---- the PIN or passphrase
    Landing(name) {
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
        var askStop by remember { mutableStateOf(false) }
        if (r.wordsKept) TextButton(onClick = { askStop = true }, enabled = !model.busy) { Label("Stop using a ${model.typedWord}") }
        else TextButton(onClick = words) { Label("Write down your recovery words") }
        if (askStop) AlertDialog(
            onDismissRequest = { askStop = false },
            title = { Text("Stop using a ${model.typedWord}?") },
            text = { Text(if (model.hasFinger) "From now on the fingerprint opens eusafe on this ${p.deviceWord}, and when it can't, all 24 words."
                else "From now on eusafe asks for all 24 words every time it opens on this ${p.deviceWord}.") },
            confirmButton = { TextButton(onClick = { askStop = false; model.removeTyped() }) { Label("Stop using it") } },
            dismissButton = { TextButton(onClick = { askStop = false }) { Label("Keep it") } },
        )
    }
    }

    // ---- the fingerprint (the phone)
    if (!p.quickNeedsSecret) Landing(p.quickSwitchLabel) {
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

    Landing("Lock by itself after") {
    Section("Lock by itself after")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (m in LOCK_MINUTES) FilterChip(selected = r.lockMinutes == m, onClick = { model.setLockMinutes(m) }, label = { Label(lockWords(m)) })
    }
    Hint(if (p.staysWhenClosed) "Time without anyone using the computer, in any program. It locks with the computer's screen and when the computer sleeps, too. " +
            "Where the computer does not say when it is used, the time without using eusafe counts. The locked page says why it locked. What you were typing is kept and comes back when you unlock."
        else "Time without a touch. Leaving eusafe for more than ${LockModel.HIDDEN_GRACE_MS / 1000} s locks it too. The locked page says why it locked. What you were typing is kept and comes back when you unlock.")
    if (p.staysWhenClosed) {
        var onClose by remember { mutableStateOf(p.lockOnClose) }
        SwitchRow("Closing the window locks it", onClose) { p.lockOnClose = it; onClose = it }
    }
    p.closeWords?.let { Hint(it) }

    }
    p.startsWithDevice?.let { first ->
        val label = SettingsWords.startLabel(p.deviceWord)
        Landing(label) {
            var starts by remember { mutableStateOf(first) }
            SwitchRow(label, starts, enabled = p.canStartWithDevice || starts,
                detail = if (p.canStartWithDevice) "In the tray and locked, with no window. On a desktop with no tray its window opens instead."
                    else "Only an eusafe installed on this ${p.deviceWord} can be started with it; this one was started another way.") { starts = p.startWithDevice(it) }
        }
    }
    Landing("Clear copies after") {
    Section("Clear copies after")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (c in DeviceRecord.CLIP_CHOICES) FilterChip(selected = r.clipSeconds == c, onClick = { model.setClipSeconds(c) }, label = { Label(LockModel.clipWords(c)) })
    }
    Hint("A copied password or code is taken off the clipboard again after this time. A program that keeps a history of the clipboard has it from the moment it is copied, and eusafe cannot take it out of there.")
    }
}

/** Recovery: the words (write them, see them again, test them), the backup folder, and the way in that needs no eusafe. */
@Composable
fun RecoveryPage(model: LockModel, back: () -> Unit, go: (Route) -> Unit = {}) {
    Page("Recovery", onBack = back) { RecoveryBody(model, go) }
}

/** [RecoveryPage]'s rows: the page's own, and the settings' "Recovery" group. Leaving it hides the words again (its state goes with it). */
@Composable
fun RecoveryBody(model: LockModel, go: (Route) -> Unit = {}) {
    val p = model.platform
    val r = model.record ?: return
    var revealed by remember { mutableStateOf<List<String>?>(null) }
    var asking by remember { mutableStateOf(false) }
    var practice by remember { mutableStateOf("") }
    var practiceVerdict by remember { mutableStateOf<String?>(null) }

    Landing("Your 24 words") {
    Text("Your 24 words", style = MaterialTheme.typography.titleMedium)
    Hint("They are the way back into your vault: on a new ${p.deviceWord}, or when nothing else can open it. Keep the paper safe.")
    if (!r.wordsKept) {
        Warning("Not written down yet. Until they are, losing this ${p.deviceWord} or forgetting your ${model.typedWord} loses everything you keep here.")
        FilledTonalButton(onClick = { go(Route.Words()) }, modifier = Modifier.fillMaxWidth()) { Label("Write down your recovery words") }
    } else {
        // LOST THE PAPER? (2026-11-22) The phone never showed the words again; whoever lost the paper had no way to
        // make another. They are shown again behind a fresh PIN, passphrase or fingerprint — the same words.
        val shown = revealed
        // (the words do not stay on show for ever: hidden by themselves after a while, shown again behind a fresh unlock; LockModel.shownMs)
        LaunchedEffect(shown) { if (shown != null) { kotlinx.coroutines.delay(model.shownMs); revealed = null } }
        when {
            shown != null -> {
                WordGrid(shown)
                Warning("Paper only. No photo, no screenshot: whoever has these words can open your vault.")
                SheetOffer(model, shown)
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

    }
    Landing("Test your recovery") {
    Section("Test your recovery")
    Hint("A drill worth doing now and then. Take your paper and type the words here: eusafe says whether they would open your vault. Nothing is changed.")
    WordsField(practice, { practice = it; practiceVerdict = null }, "The words on your paper", minLines = 3)
    WordsFeedback(practice)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = { practiceVerdict = model.checkWords(practice) }, enabled = practice.isNotBlank()) { Label("Check") }
        practiceVerdict?.let { v -> SelectionContainer { Text(v, style = MaterialTheme.typography.bodyMedium) } }
    }

    }
    Landing("Trusted people") {
    Section("Trusted people")
    Hint("For the day you cannot do it yourself: your 24 words cut into pieces for people you trust. Enough of them together rebuild the words; fewer learn nothing.")
    NavRow("Make pieces for trusted people", "You choose how many, and how many of them it takes") { go(Route.Pieces) }

    }
    Landing("The backup folder") {
    Section("The backup folder")
    Hint(when (val s = model.folderStatus) {
        VaultSession.FolderStatus.NotChosen -> "None yet: your vault is only on this ${p.deviceWord}. If it is lost, the 24 words have nothing to open."
        is VaultSession.FolderStatus.Ok -> if (model.withEusync) "With eusync, which takes a locked copy to your other devices. eusync cannot open it; your 24 words do."
            else "${r.folderLabel}, up to date. eusafe keeps a locked copy there; whatever syncs or carries that folder carries it."
        is VaultSession.FolderStatus.Unavailable -> "${r.folderLabel} can't be reached (${s.reason}). Changes wait on this ${p.deviceWord}."
        is VaultSession.FolderStatus.OtherVault -> "${r.folderLabel} holds a different vault. Nothing is written there; choose another folder."
        is VaultSession.FolderStatus.Newer -> "${r.folderLabel} was written by a newer eusafe. Update eusafe to change it."
    })
    if (model.withEusync) {
        EusyncStanding(model)
        // (read once per visit and per change of the vault: it reads the whole copy)
        val long = remember(model.vault) { model.tooLongForEusync() }
        if (long > 0) Warning("One entry in your vault is too large for a phone to take through eusync (${long / 1024} KB in one piece; a phone takes 512 KB). " +
            "Your computers carry it. A phone gets everything else, and that entry once it is smaller: a very long note is the usual cause.")
    }
    if (r.folderRef.isEmpty()) FilledTonalButton(onClick = { go(Route.Backup()) }, modifier = Modifier.fillMaxWidth()) { Label(if (p.eusyncHere) "Keep a copy outside this ${p.deviceWord}" else "Set up a backup folder") }
    else if (model.withEusync) Fold("More", "A folder you choose instead") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Hint("The copy is kept in one place: with eusync, or in a folder you choose. Choosing a folder here moves it there, and eusync then stops bringing its copy up to date (what it already took stays where it is).")
            p.FolderButton("Move to a folder you choose", "", weighty = true) { ref, label -> model.changeFolder(ref, label) }
        }
    }
    else {
        p.FolderButton("Move to another folder", r.folderRef, weighty = true) { ref, label -> model.changeFolder(ref, label) }
        Hint("Everything this ${p.deviceWord} holds is copied into the new folder. The old folder is left as it is.")
        if (p.eusyncHere) Fold("More", "Keep it with eusync instead") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Hint("eusync can take the locked copy to your other devices itself, with no folder to choose. The copy is kept in one place: moving it to eusync leaves this folder as it is, no longer brought up to date.")
                if (model.eusyncChecking) Hint("Asking eusync whether your record already holds a vault (up to half a minute)…")
                WeighedButton(true, onClick = { model.keepWithEusync() }, enabled = !model.busy && !model.eusyncChecking, modifier = Modifier.fillMaxWidth()) { Label("Keep it with eusync") }
            }
        }
    }

    }
    if (model.vault.hidden.isNotEmpty()) Landing("Entries that are not shown") {
        Section("Entries that are not shown")
        HiddenAsk(model, model.vault.hidden, go)
    }
    if (model.vault.problems.isNotEmpty()) Landing("Lines that couldn't be read") {
        Section("Lines that couldn't be read")
        Hint("Nothing is deleted." + if (model.vault.hidden.isEmpty()) " Everything else in the vault is shown." else "")
        SelectionContainer { Column { model.vault.problems.forEach { Text(it, style = MaterialTheme.typography.bodySmall) } } }
    }

    Landing("If eusafe itself is gone") {
    HorizontalDivider(Modifier.padding(top = 6.dp))
    Fold("If eusafe itself is gone", "The folder and the words are enough") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Hint("Your backup folder carries a README that says how to open it without this app: a small program, Recover.java, " +
                "that runs on any computer with Java. It asks for the 24 words and prints what you kept.")
            SelectionContainer {
                Text("java Recover.java /path/to/eulock", fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, EuShapes.Small).padding(10.dp))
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
fun ImportPage(model: LockModel, back: () -> Unit, devices: (() -> Unit)? = null) {
    val p = model.platform
    var pass by remember { mutableStateOf("") }
    Page("Bring in passwords", onBack = { model.cancelImport(); back() }) {
        Hint("Export from the password manager you use now, then choose that file here. eusafe tells what the file is by itself and shows what it holds before anything is saved.")
        val preview = model.importPreview
        val sealed = model.importSealed
        val locked = model.importLocked
        val done = model.lastImport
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
        } else if (locked != null) {
            // another app's file with a password of its own (an authenticator's backup): its password is not eusafe's
            Text(locked.what, style = MaterialTheme.typography.titleSmall)
            Hint("It is protected with a password of its own, chosen in that app. eusafe uses it once, here, to read the file, and keeps it nowhere.")
            val go = { if (pass.isNotEmpty() && !model.busy) { val s = pass.toCharArray(); pass = ""; model.openLocked(s) } }
            SecretField(pass, { pass = it }, locked.ask, onGo = go)
            if (model.busy) Hint("Opening…")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = go, enabled = pass.isNotEmpty() && !model.busy) { Label("Open it") }
                TextButton(onClick = { pass = ""; model.cancelImport() }) { Label("Cancel") }
            }
        } else if (preview == null) {
            if (done != null) {
                ImportDoneCard(model, done)
                if (devices != null && done.undone == null && model.record?.folderRef.isNullOrEmpty()) Door(Icons.Outlined.Devices, "Also on your ${otherDevice(p.deviceWord)}?",
                    "Right now all of this is on this ${p.deviceWord} only.", onClick = devices)
            }
            if (model.busy) Hint("Reading…")
            p.FileButton(if (done == null) "Choose the export file" else "Choose another file") { name, open -> model.readImport(name, open) }
            Fold("How to export", "1Password, Bitwarden, KeePass, Proton Pass, browsers and others") {
                Hint("1Password: on a computer, File › Export, choose your account, then the 1PUX format. It keeps everything (sections, one-time codes, old passwords); its CSV keeps less. " +
                    "Neither holds your passkeys, nor a list of them: in 1Password search for =passkey, then for plain passkey, and note those accounts.\n" +
                    "Bitwarden: Tools › Export vault, file format .json. Not “Encrypted”: eusafe does not open those, and says so.\n" +
                    "KeePass: File › Export › KeePass XML (2.x). KeePassXC: Database › Export › CSV. A .kdbx file itself is not read yet.\n" +
                    "Proton Pass: Settings › Export, without encryption (a ZIP or JSON; its CSV keeps less).\n" +
                    "Chrome, Edge, Brave, Firefox, Safari, LastPass, NordPass, Dashlane: their password export (a CSV, Dashlane's a ZIP of them).\n" +
                    "Any other CSV with a header row is read by its column names. eusafe's own exports (Settings › Export) come back in here too.")
            }
            Fold("Codes from an authenticator app", "Aegis, 2FAS, Google Authenticator and others") {
                Hint("The six-digit codes another app makes come over from that app's own backup file, chosen above like any export.\n" +
                    "Aegis: Settings › Import & Export › Export. Its own format, with or without its password, or plain text.\n" +
                    "2FAS: Settings › 2FAS Backup › Export to file, with or without a password.\n" +
                    "Ente Auth: Settings › Data › Export codes › Plain text. Stratum: Backup › URI list. andOTP: Backup › Plain-text. Proton Authenticator: Export.\n" +
                    "Google Authenticator gives no file: Transfer accounts › Export shows a QR code, which eusafe on a phone reads: Codes › Scan a QR code.\n" +
                    "Authy, Microsoft Authenticator and Duo give neither a file nor a code to scan. For those, switch two-step sign-in off and on again at each site and give the new QR code or setup key to eusafe. " +
                    "Sign-ins that are approved by a tap in Duo or Microsoft's app (no digits) belong to that company's server and cannot be moved.\n" +
                    "The codes keep working in the other app. Remove them there only once you have seen them work from eusafe.")
            }
            ImportsList(model)
        } else ImportLook(model, preview)
    }
}

/** The look before the yes: what the file holds, and what bringing it in would do. Nothing has been written. */
@Composable
private fun ImportLook(model: LockModel, preview: com.eumeter.keys.core.Import.Batch) {
    val plan = model.importPlan
    fun n(d: VaultSession.Doing) = plan.count { it.doing == d }
    val fresh = n(VaultSession.Doing.NEW); val beside = n(VaultSession.Doing.BESIDE); val newer = n(VaultSession.Doing.NEWER)
    val same = n(VaultSession.Doing.SAME); val twins = n(VaultSession.Doing.TWIN)
    val over = plan.count { it.overEdit }
    // (docs/EUSAFE.md §14.12) what a file may not bring, and what it would put over an entry of the person's own
    val notTaken = plan.filter { it.doing == VaultSession.Doing.NOT_TAKEN }
    val replaces = plan.count { it.replacesOwn }
    val unchecked = plan.count { it.doing != VaultSession.Doing.NOT_TAKEN && it.item.draft.kind == com.eumeter.keys.core.Sharing.KIND_PERSON && it.why != null }
    val codes = model.importCodes
    val writes = fresh + beside + newer + (codes?.into?.size ?: 0)
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, EuShapes.Card).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SelectionContainer { Text("${preview.source}: ${counted(preview.items.size, "item", "items")}", style = MaterialTheme.typography.titleSmall) }
        // how many of each kind, in the order home shows the kinds
        if (preview.items.isNotEmpty()) Hint(preview.byKind.joinToString(" · ") { "${it.second} ${it.first}" })
        // the files that come with entries: sealed as they are read, each with the entry it was on
        if (preview.fileCount > 0) Hint("${counted(preview.fileCount, "file", "files")} kept with entries" + (if (preview.fileBytes > 0) " (${com.eumeter.keys.core.FileRef.sizeWords(preview.fileBytes)})" else "") +
            ": ${if (preview.fileCount == 1) "it comes" else "they come"} in with ${if (preview.fileCount == 1) "its entry" else "their entries"}.")
        if (codes != null) {
            if (codes.into.isNotEmpty()) {
                Hint("${counted(codes.into.size, "code goes", "codes go")} into a login you already have (the same name and user name, and no code yet):")
                SelectionContainer { Column { codes.into.forEach { (h, _) -> Text("• " + h.current.title.ifBlank { "(no name)" } + " · " + h.current.user, style = MaterialTheme.typography.bodySmall) } } }
            }
            if (codes.already > 0) Hint("${counted(codes.already, "code is", "codes are")} already in eusafe: left alone.")
            if (fresh > 0) Hint("The others each become a login of their own with the code. Add its password later, or move the code into a login you have (Edit › Authenticator code).")
        }
        // WHAT THE FILE HOLDS AND WILL NOT COME IN, by name and with why, before the yes (2026-12-23)
        if (preview.missed.isNotEmpty()) MissedLines(preview.missed, done = false)
        if (preview.items.isEmpty() && codes == null) Warning("Nothing to bring in: the file holds no entries.")
        else if (preview.items.isNotEmpty()) {
            Text("What bringing it in does", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
            if (fresh > 0) Hint("${counted(fresh, "new entry", "new entries")}.")
            if (beside > 0) Hint("$beside ${if (beside == 1) "has" else "have"} the name, user name and site of an entry already here but ${if (beside == 1) "differs" else "differ"} from it: both are kept, side by side.")
            if (newer > 0) Hint("$newer ${if (newer == 1) "was" else "were"} brought in from this source before and the file now says something else: " +
                "${if (newer == 1) "it becomes" else "each becomes"} a newer version, the old one kept in the entry's history." +
                (if (over > 0) " $over of them you have changed here since: your version goes into the history too, and can be restored." else ""))
            if (same + twins > 0) Hint("${same + twins} already here and identical: skipped." + (if (same > 0) " What you changed here yourself since is left alone." else ""))
            if (replaces > 0) Warning("$replaces of them ${if (replaces == 1) "names an entry of your own" else "name entries of your own"} that no import brought: what the file says goes over ${if (replaces == 1) "it" else "them"}. " +
                "What is here now stays in the history. They are marked in the list below.")
            if (unchecked > 0) Warning("${counted(unchecked, "person", "people")} in the file: ${if (unchecked == 1) "that person arrives" else "they arrive"} NOT checked, whatever the file says. " +
                "Compare the ten words with ${if (unchecked == 1) "them" else "each of them"} before you share anything.")
            if (notTaken.isNotEmpty()) Hint("${notTaken.size} of eusafe's own records in the file ${if (notTaken.size == 1) "is" else "are"} not taken: " +
                notTaken.mapNotNull { it.why }.distinct().joinToString("; ") + ".")
            val archived = preview.items.count { it.marks?.archived == true && !it.deleted }
            val binned = preview.items.count { it.deleted }
            // (by name: an entry that arrives out of the lists is one a person then looks for in them)
            fun names(of: (com.eumeter.keys.core.Import.Item) -> Boolean) = named(preview.items.filter(of).map { it.draft.title })
            if (archived > 0) Hint("$archived archived there: ${if (archived == 1) "it arrives" else "they arrive"} archived here, out of your lists (under Archived, at the foot of Passwords, or of Other things to keep for what is not a login): " +
                names { it.marks?.archived == true && !it.deleted } + ".")
            if (binned > 0) Hint("$binned in the bin there: ${if (binned == 1) "it arrives" else "they arrive"} in Deleted, restorable (at the foot of Passwords, or of Other things to keep for what is not a login): " + names { it.deleted } + ".")
        }
        preview.warnings.forEach { Warning(it) }
        if (preview.left.isNotEmpty()) {
            Text("Not carried over", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
            preview.left.forEach { Hint("• $it") }
        }
        if (plan.isNotEmpty()) Fold("The items", "Each by name, with what happens to it") {
            // (a long file is thousands of rows: a list of its own that scrolls inside the page, drawn as it is scrolled to)
            SelectionContainer {
                androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    items(plan.size) { i ->
                        val it = plan[i]
                        val what = when (it.doing) {
                            VaultSession.Doing.NEW -> "new"; VaultSession.Doing.BESIDE -> "kept beside the one here"
                            VaultSession.Doing.NEWER -> if (it.replacesOwn) "goes over your own entry" else if (it.overEdit) "newer version, over your change" else "newer version"
                            VaultSession.Doing.SAME, VaultSession.Doing.TWIN -> "already here"
                            VaultSession.Doing.NOT_TAKEN -> "not taken"
                        } + (if (it.doing != VaultSession.Doing.NOT_TAKEN && it.why != null && it.item.draft.kind == com.eumeter.keys.core.Sharing.KIND_PERSON) " · not checked" else "")
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(it.item.draft.title.ifBlank { "(no name)" }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text(what, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
        }
        if ((preview.items.isNotEmpty() || codes != null) && writes == 0) Hint("Everything in this file is already here: there is nothing to bring in.")
        else if (writes > 0) Hint("It is saved in one go, and can be undone as a whole afterwards, here.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = model::runImport, enabled = !model.busy && !model.readOnly && writes > 0) { Label("Bring in $writes") }
            TextButton(onClick = model::cancelImport) { Label("Cancel") }
        }
    }
    Warning("The export file holds everything unlocked. Once it is in, eusafe reminds you where it lies and offers to delete it.")
}

/** After the yes: what was done, the way to take it back, and the file that still lies there unencrypted. */
@Composable
private fun ImportDoneCard(model: LockModel, done: LockModel.ImportDone) {
    val r = done.report
    var undoing by remember(done.report) { mutableStateOf(false) }
    var deleting by remember(done.report) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, EuShapes.Card).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SelectionContainer { Text("Brought in from ${done.source}", style = MaterialTheme.typography.titleSmall) }
        Hint(listOfNotNull(counted(r.added, "new entry", "new entries"), "${r.updated} updated".takeIf { r.updated > 0 },
            "${r.beside} kept beside one already here".takeIf { r.beside > 0 }, "${r.unchanged + r.twins} already here, skipped".takeIf { r.unchanged + r.twins > 0 },
            "${counted(r.files, "file", "files")} with them".takeIf { r.files > 0 }).joinToString(" · "))
        if (done.codesPlaced > 0) Hint("${counted(done.codesPlaced, "code was", "codes were")} put into logins you already had. Undoing the import below does not take those out: " +
            "each login's Edit page does, and its History keeps how it was.")
        if (done.codesHere > 0) Hint("${counted(done.codesHere, "code was", "codes were")} already in eusafe and left alone.")
        if (r.filesLeft.isNotEmpty()) {
            Warning("${counted(r.filesLeft.size, "file was", "files were")} not brought in. The entries themselves are in.")
            r.filesLeft.forEach { Hint("• $it") }
        }
        // WHAT DID NOT COME IN, by name and with why; then what did, each with where it is now (2026-12-23)
        if (done.missed.isNotEmpty()) MissedLines(done.missed, done = true)
        // (what the look warned of is still true after the yes: said again here, where it is read at leisure)
        done.warnings.forEach { Warning(it) }
        done.left.forEach { Hint("Not brought over: $it") }
        r.id?.let { BroughtList(model, it) }
        if (done.skipped.isNotEmpty()) Fold("Already here, skipped (${done.skipped.size})", "Each by name: nothing was written for these") {
            SelectionContainer { Text(done.skipped.joinToString("\n"), style = MaterialTheme.typography.bodySmall) }
        }
        val id = r.id
        val u = done.undone
        when {
            u != null -> Hint("Undone: ${counted(u.removed, "entry", "entries")} moved to Deleted" + (if (u.putBack > 0) ", ${u.putBack} put back as before" else "") + "." +
                (if (u.leftChanged > 0) " Changed since and left as ${if (u.leftChanged == 1) "it is" else "they are"}: ${u.leftNames.joinToString(", ")}." else ""))
            id == null -> {}
            undoing -> {
                Hint("Undo this import? What it added moves to Deleted, where each can be restored. What it changed says again what it said before. Anything you have changed since is left as it is.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { undoing = false; model.undoImport(id) }, enabled = !model.busy) { Label("Undo the import") }
                    TextButton(onClick = { undoing = false }) { Label("Keep it") }
                }
            }
            else -> TextButton(onClick = { undoing = true }, enabled = !model.readOnly) { Label("Undo this import") }
        }
    }
    val f = done.file
    when {
        done.fileGone -> Hint("The export file is deleted. If a copy went to a bin, a Downloads folder or a cloud folder, delete that too.")
        f == null -> Warning("The export file is still where you saved it, unencrypted: anyone who opens it reads every password. Delete it once you have checked your entries here, and empty the bin it goes to.")
        else -> {
            Warning("The export file is still there, unencrypted:\n${f.where}\nAnyone who opens it reads every password. Delete it once you have checked your entries here.")
            when {
                f.delete == null -> Hint("eusafe can't delete it from here: delete it where it lies, and empty the bin it goes to.")
                deleting -> {
                    Hint("Delete this file for good? It does not go to the bin. Your entries in eusafe stay.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { deleting = false; model.deleteImportFile() }, enabled = !model.busy) { Label("Delete the file") }
                        TextButton(onClick = { deleting = false }) { Label("Not now") }
                    }
                }
                else -> FilledTonalButton(onClick = { deleting = true }) { Label("Delete the export file…") }
            }
        }
    }
}

/** A few names in a row, and how many more there are: for a sentence, never a list of hundreds. */
private fun named(names: List<String>, most: Int = 12): String =
    names.take(most).joinToString(", ") { it.ifBlank { "(no name)" } } + if (names.size > most) ", and ${names.size - most} more" else ""

/** What a file held and eusafe did not (or will not) bring in: each by its name there, with why. Never without a word. */
@Composable
private fun MissedLines(missed: List<com.eumeter.keys.core.Import.Missed>, done: Boolean) {
    Warning("${counted(missed.size, "item", "items")} ${if (done) (if (missed.size == 1) "was" else "were") else (if (missed.size == 1) "is" else "are")} not brought in. " +
        "Keep ${if (missed.size == 1) "it" else "them"} from where the file came from, or add ${if (missed.size == 1) "it" else "them"} here by hand:")
    SelectionContainer { Column { missed.forEach { Text("• ${it.name}: ${it.why}", style = MaterialTheme.typography.bodySmall) } } }
}

/**
 * WHAT AN IMPORT BROUGHT, LOOKED AT AFTERWARDS: every entry it wrote, by name, with where it is now (in the lists,
 * archived, deleted). Read from the entries' own marks ([com.eumeter.keys.core.Imports.brought]), so it is there for
 * an import of last month as for one of a minute ago. Names only: nothing an entry holds is shown here.
 */
@Composable
private fun BroughtList(model: LockModel, id: String) {
    val all = remember(model.vault, id) { com.eumeter.keys.core.Imports.brought(model.vault, id) }
    if (all.isEmpty()) return
    val away = all.filter { it.stands != com.eumeter.keys.core.Imports.Stands.HERE }
    // said outright, not behind the fold: these came in and are in no list
    if (away.isNotEmpty()) Hint(listOfNotNull(
        all.filter { it.stands == com.eumeter.keys.core.Imports.Stands.ARCHIVED }.takeIf { it.isNotEmpty() }?.let { "${it.size} archived (out of your lists; under Archived, at the foot of Passwords, or of Other things to keep for what is not a login): ${named(it.map { b -> b.title })}" },
        all.filter { it.stands == com.eumeter.keys.core.Imports.Stands.DELETED }.takeIf { it.isNotEmpty() }?.let { "${it.size} in Deleted (restorable; at the foot of Passwords, or of Other things to keep for what is not a login): ${named(it.map { b -> b.title })}" },
    ).joinToString(". ") + ".")
    Fold("What it brought (${all.size})", "Each by name, with where it is now") {
        SelectionContainer {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                items(all.size) { i ->
                    val b = all[i]
                    val kind = com.eumeter.keys.core.Kinds.of(b.kind)?.one ?: b.kind
                    val where = when (b.stands) { com.eumeter.keys.core.Imports.Stands.HERE -> if (b.kind == com.eumeter.keys.core.EntryVersion.KIND_LOGIN) "in Passwords" else "in Other things to keep"; com.eumeter.keys.core.Imports.Stands.ARCHIVED -> "archived"; com.eumeter.keys.core.Imports.Stands.DELETED -> "in Deleted" }
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(b.title.ifBlank { "(no name)" }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text("$kind · $where" + (if (b.changed) " · changed since" else ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Every import this vault knows, newest first (they are written in the entries, so every device knows them), each with its undo. */
@Composable
private fun ImportsList(model: LockModel) {
    val all = remember(model.vault) { com.eumeter.keys.core.Imports.of(model.vault) }
    if (all.isEmpty()) return
    var asking by remember { mutableStateOf<String?>(null) }
    val day = remember { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT) }
    Fold("Earlier imports", counted(all.size, "import", "imports")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (i in all) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SelectionContainer { Text("${i.from} · ${day.format(java.util.Date(i.at))}", style = MaterialTheme.typography.bodyMedium) }
                Hint(counted(i.entries, "entry", "entries") + when (i.standing) {
                    0 -> ", none still as it was brought in"
                    i.entries -> ", all still as brought in"
                    else -> ", ${i.standing} still as brought in"
                })
                BroughtList(model, i.id)
                if (i.standing > 0 && !model.readOnly) {
                    if (asking == i.id) {
                        Hint("What it added moves to Deleted, restorable; what it changed says again what it said before; anything changed since is left as it is.")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { asking = null; model.undoImport(i.id) }, enabled = !model.busy) { Label("Undo the import") }
                            TextButton(onClick = { asking = null }) { Label("Keep it") }
                        }
                    } else TextButton(onClick = { asking = i.id }) { Label("Undo this import") }
                }
            }
        }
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
    // with the files kept with entries, unless the person says without (an "everything" that silently lacked them would be worse)
    var withFiles by remember { mutableStateOf(true) }
    val day = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date()) }
    val done = { what: String -> { where: String?, error: String? ->
        // (a copy saved WITHOUT some files has said so, to stay: that is not written over by "saved")
        if (where != null) { saved = "$what saved: $where"; if (!model.noticeStays) model.notice = "$what saved." }
        else if (error != null) model.fail("Not exported: $error.")
    } }
    Page("Export", onBack = back) {
        val n = model.vault.kept.size + model.vault.made.size + model.vault.archived.size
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
        val (fileCount, fileBytes) = model.keptFiles
        if (fileCount > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Checkbox(withFiles, { withFiles = it })
                Text("With the ${counted(fileCount, "file", "files")} kept with entries (${com.eumeter.keys.core.FileRef.sizeWords(fileBytes)})", modifier = Modifier.weight(1f))
            }
            Hint(if (withFiles) "One archive (.zip): the encrypted copy and, beside it, each file still sealed. The same passphrase opens all of it; nothing in it is readable without."
                 else "Without them: the entries only. Their files are NOT in this copy, and bringing it in elsewhere brings no file.")
        }
        if (fileCount > 0 && withFiles) p.SaveStreamButton("Save the encrypted copy with its files", "eusafe-export-$day.zip", weighty = false, enabled = ok,
            write = { out -> model.exportWithFiles(pass.toCharArray(), out) }, onDone = { w, e -> if (w != null) { pass = ""; pass2 = "" }; done("Encrypted copy")(w, e) })
        else p.SaveButton("Save the encrypted copy", "eusafe-export-$day.json", weighty = false, enabled = ok,
            make = { model.exportSealed(pass.toCharArray()) }, onDone = { w, e -> if (w != null) { pass = ""; pass2 = "" }; done("Encrypted copy")(w, e) })

        Section("A file for another password manager")
        Hint("A CSV with the usual columns (name, website, username, password, authenticator key, notes) for your ${counted(n, "entry", "entries")}. Most password managers and browsers read it.")
        Hint("Every kind is a row, its own fields as further columns (a card's number, a network's name), with its kind in the \"type\" column. " +
            "A CSV cannot carry which fields were hidden, older passwords, deleted entries or what is remembered per site: the encrypted copy above keeps all of those.")
        Hint("A spreadsheet runs a cell that begins with = + - or @ as a formula, and a name or a note is what a site or someone you share with made it. " +
            "Such a cell is written with a ' before it, and its row says so in a last column, \"eusafe guarded\". eusafe takes the ' off again when it reads the file. " +
            "Another app will not: if a password of yours begins with one of those signs, check it there.")
        if (fileCount > 0) Warning("The ${counted(fileCount, "file", "files")} kept with entries ${if (fileCount == 1) "is" else "are"} NOT in a CSV. Save each from its entry (Save a copy), or use the encrypted copy with its files.")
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
 * WHAT EUSAFE ASKS THE PERSON, each a question with its two answers: a browser that wants to connect, a passkey to
 * keep or use, a signature for ssh, a secret for a command in the terminal, a login, card or address that needs a yes.
 * Drawn over eusafe's page; on the computer, where eusafe's window is not up, in a small window of their own
 * (eusafe-desktop Main.kt, docs/EUSAFE.md §14.35), so an ask never brings the whole window up over the program that asked.
 */
@Composable
fun Asks(model: LockModel) {
    // ONE QUESTION AT A TIME (2026-12-25). They were drawn one over the other, and each was armed when it was first
    // drawn: answering the one on top uncovered the next already live, under the same click or Enter. Only the one
    // in front is drawn now ([frontAsk]); the next is drawn when it comes to the front, and is armed from then.
    val front = model.frontAsk
    // (the panel's Quit waits as the answers do: a question comes up where the search or its rows were, under the pointer)
    val quit = LocalQuitHere.current
    if (quit != null && front != null && LocalQuitLive.current == null) {
        val live = askArmed(model, front)
        androidx.compose.runtime.CompositionLocalProvider(LocalQuitLive provides live, LocalQuitHere provides { if (model.askArmed()) quit() }) { Asks(model) }
        return
    }
    model.pairAsk?.takeIf { it === front }?.let { ask ->
        val armed = askArmed(model, ask)
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Let ${ask.name} fill your logins?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${ask.name} on this computer asks to connect to eusafe. Once allowed, it can offer your logins " +
                        "for the site you're on, only while eusafe is unlocked, and offer to save new ones. " +
                        (if (ask.switchesOn) "Allowing it also switches on filling in eusafe. " else "") + "You can undo this in Settings › ${model.platform.fillName ?: "Filling in"}.")
                    // what cannot be faked, and that the name can (docs/EUSAFE.md §14.12)
                    Asker("\"${ask.name}\" is only what the program calls itself; any program can say that. What this computer says is asking:", ask.program,
                        "\"${ask.name}\" is only what the program calls itself; any program can say that. eusafe could not find out which program is asking.")
                    Text("Allow it only if you asked eubrowser to connect just now.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(enabled = armed, onClick = { if (model.askArmed()) { model.pairAsk = null; ask.answer.complete(true) } }) { Label("Allow") } },
            dismissButton = { TextButton(enabled = armed, onClick = { if (model.askArmed()) { model.pairAsk = null; ask.answer.complete(false) } }) { Label("Don't allow") } },
        )
    }
    model.beforeAsk?.takeIf { it === front }?.let { ask -> BeforeAskDialog(model, ask) }
    model.passkeyAsk?.takeIf { it === front }?.let { ask -> PasskeyAskDialog(model, ask) }
    model.sshAsk?.takeIf { it === front }?.let { ask -> SshAskDialog(model, ask) }
    model.secretAsk?.takeIf { it === front }?.let { ask -> SecretAskDialog(model, ask) }
    model.fillAsk?.takeIf { it === front }?.let { ask -> FillAskDialog(model, ask) }
}

/** The one question that is drawn now, of those that wait ([Asks]); null: none. In a fixed order, so that it never changes while it stands. */
val LockModel.frontAsk: Any? get() = beforeAsk ?: pairAsk ?: passkeyAsk ?: sshAsk ?: secretAsk ?: fillAsk

/**
 * Whether the answers of [ask] may be pressed yet, the refusing ones too ([LockModel.askArmed]): not for a moment after
 * the question first shows, nor after it is brought forward again. The buttons read this for their look; what they do
 * asks the model again at the press.
 */
@Composable
internal fun askArmed(model: LockModel, ask: Any): Boolean {
    LaunchedEffect(ask) { model.askFront() }
    var armed by remember(ask) { mutableStateOf(false) }
    LaunchedEffect(ask, model.askFrontAt) { armed = false; while (!model.askArmed()) kotlinx.coroutines.delay(40); armed = true }
    return armed
}

/** One of [Asks] is open and waits for the person. */
val LockModel.asking: Boolean get() = beforeAsk != null || pairAsk != null || passkeyAsk != null || sshAsk != null || secretAsk != null || fillAsk != null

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
            // (every page is built anew each time the pages are left: nothing a page held waits behind a closed window, LockModel.leavePages)
            androidx.compose.runtime.key(model.pagesLeft) {
            // (every page but the open vault's can stand before an unlock, and each has the way to end eusafe under it,
            // the empty one too while a folder does not answer; the open vault has it in Settings, and Ctrl+Q)
            when (val s = model.screen) {
                LockModel.Screen.Open -> OpenVault(model)
                else -> WithQuit(model) { when (s) {
                    LockModel.Screen.Loading -> {}
                    LockModel.Screen.Welcome -> WelcomeScreen(model)
                    is LockModel.Screen.Start -> StartScreen(model, s.phrase)
                    LockModel.Screen.Recover -> RecoverScreen(model)
                    is LockModel.Screen.Quick -> QuickScreen(model, s.phrase, s.settingUp, s.renew)
                    LockModel.Screen.Locked -> LockedScreen(model)
                    LockModel.Screen.Damaged -> DamagedScreen(model)
                    LockModel.Screen.Open -> {}
                } }
            }
            }
            if (LocalAsksOnPage.current) Asks(model)
            // THE FAMILY'S CHIP (eu-look EuChip, docs/FAMILY_UI.md §14): bottom centre, a tap or a swipe puts it away.
            // A refusal can take a few lines; the chip wraps them rather than cut the reason off. A passing word goes
            // by itself; something that did NOT happen stays until it is put away (2026-11-22: a failed save was gone in 8 s).
            // what stays, said once: the locked page has its own line for it, at the field
            if (model.locksSoon && model.notice == null) com.eumeter.look.EuChip(
                text = "eusafe locks in a moment", onDismiss = { model.touched() }, action = "Stay open", onAction = { model.touched() },
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
            )
            // (one notice at a time, and every one of them: what could not be shown yet comes when this one has gone)
            if (model.screen != LockModel.Screen.Locked && model.notice == null) LaunchedEffect(model.noticesWaiting) { model.nextNotice() }
            if (model.screen != LockModel.Screen.Locked) model.notice?.let { n ->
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

/**
 * A BROWSER ASKING FOR A LOGIN THE PAGE HAS NO CLAIM TO (docs/EUSAFE.md §14.12): one saved for another site, one
 * saved for https where the page is http, or one more after many in a short time. The answer is given HERE, in
 * eusafe's own window: the entry and the asking site are named by eusafe, not by a page or a browser. The safe
 * answer is the prominent one (FAMILY_UI §10, "a warning about harm").
 */
@Composable
internal fun FillAskDialog(model: LockModel, ask: LockModel.FillAsk) {
    ask.card?.let { return CardAskDialog(model, ask, it) }
    fun answer(yes: Boolean) { if (model.fillAsk === ask) model.fillAsk = null; ask.answer.complete(yes) }
    var remember by remember(ask) { mutableStateOf(false) }
    val armed = askArmed(model, ask)
    val who = if (ask.user.isNotBlank()) " (${ask.user})" else ""
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Fill \"${ask.title}\" on ${ask.site}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectionContainer {
                    Text(when {
                        ask.plain -> "${ask.from} asks for your login \"${ask.title}\"$who to fill it on ${ask.site}. It is saved for the https address of this site. " +
                            "This page's address starts with http: what is filled there travels unprotected, and anyone on the way can read it."
                        ask.elsewhere -> "${ask.from} asks for your ${ask.what} \"${ask.title}\"$who to fill it on ${ask.site}. It is saved for " +
                            "${ask.savedFor.joinToString().ifBlank { "no site" }}, not for that site. If you did not pick it yourself just now, or did not expect to sign in to ${ask.site}, " +
                            "stop: a look-alike page is how passwords get stolen."
                        else -> "${ask.from} asks for your ${ask.what} \"${ask.title}\"$who on ${ask.site}."
                    })
                }
                if (ask.many) Text("${ask.from} has asked for many different entries in a short time. If that was not you, answer Don't fill and remove it in Settings › ${model.platform.fillName ?: "Filling in"}.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ask.since?.let { SinceWords(model, ask.from, it, "Don't fill") }
                if (ask.shared != null) Text("This ${ask.what} is shared" + (if (ask.shared.isNotEmpty()) " with ${ask.shared}" else "") + ".", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (ask.mayRemember) Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(remember, { remember = it; ask.remember = it })
                    Text("Offer it on ${ask.site} from now on")
                }
            }
        },
        // (the answer that gives is in the confirm slot, which the keyboard reaches LAST: in the other slot it was the first stop of Tab)
        confirmButton = { TextButton(enabled = armed, onClick = { if (model.askArmed()) { ask.remember = remember && ask.mayRemember; answer(true) } }) { Label("Fill") } },
        dismissButton = { FilledTonalButton(enabled = armed, onClick = { if (model.askArmed()) answer(false) }) { Label("Don't fill") } },
    )
}

/**
 * A PAYMENT CARD ASKED FOR (docs/EUSAFE.md §14.13): its security code, or a second card. A card belongs to no site,
 * so only the person can say that it goes there; what a browser says about the page is named here as eusafe was told it.
 */
@Composable
private fun CardAskDialog(model: LockModel, ask: LockModel.FillAsk, card: LockModel.CardAsk) {
    fun answer(yes: Boolean, withoutCode: Boolean = false) { ask.withoutCode = withoutCode; if (model.fillAsk === ask) model.fillAsk = null; ask.answer.complete(yes) }
    // an ordinary checkout: Fill is the likely answer. Another card than before: the safe answer is the prominent one.
    val likely = !card.another
    val armed = askArmed(model, ask)
    AlertDialog(
        onDismissRequest = {},
        title = { Text(if (card.code) "Fill this card with its security code?" else "Fill this card?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(ask.title + (if (card.line.isNotBlank() && card.line != ask.title) " (${card.line})" else ""), style = MaterialTheme.typography.titleMedium)
                        Text("${ask.from} asks for it on ${ask.site}." + (card.inside?.let { " The boxes are in a part of that page that comes from $it." }.orEmpty()))
                    }
                }
                if (card.another) Text("Another card was already filled since eusafe started. If you did not pick this one just now, answer Don't fill.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (ask.shared != null) Text("This card is shared" + (if (ask.shared.isNotEmpty()) " with ${ask.shared}" else "") + ".", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        // (the answer that gives is in the confirm slot, which the keyboard reaches last, prominent only where it is the likely one)
        confirmButton = {
            if (likely) FilledTonalButton(enabled = armed, onClick = { if (model.askArmed()) answer(true) }) { Label("Fill") }
            else TextButton(enabled = armed, onClick = { if (model.askArmed()) answer(true) }) { Label("Fill") }
        },
        dismissButton = {
            Row {
                if (likely) TextButton(enabled = armed, onClick = { if (model.askArmed()) answer(false) }) { Label("Don't fill") }
                else FilledTonalButton(enabled = armed, onClick = { if (model.askArmed()) answer(false) }) { Label("Don't fill") }
                if (card.code) TextButton(enabled = armed, onClick = { if (model.askArmed()) answer(true, withoutCode = true) }) { Label("Fill without the code") }
            }
        },
    )
}

/**
 * WHICH PROGRAM ASKS, AS THE COMPUTER SAYS IT, IN ALL THREE QUESTIONS (a browser to be allowed, an SSH signature, a
 * terminal command; 2026-12-24): each program on a line of its own, and every line cleaned for showing here, whatever
 * came before ([com.eumeter.keys.core.Shown.name]: a file's name may hold line breaks and signs that turn text round,
 * and it was printed as it came, inside the sentence).
 */
@Composable
internal fun Asker(lead: String, program: String?, unknown: String) {
    val small = MaterialTheme.typography.bodySmall; val dim = MaterialTheme.colorScheme.onSurfaceVariant
    SelectionContainer {
        Column {
            if (program == null) Text(unknown, style = small, color = dim) else {
                Text(lead, style = small, color = dim)
                for (line in askerLines(program)) Text(line, style = small, color = dim, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            }
        }
    }
}

/** The lines [Asker] shows: one per program, cleaned, none empty. */
fun askerLines(program: String): List<String> = program.split('\n').map { com.eumeter.keys.core.Shown.name(it, 240) }.filter { it.isNotEmpty() }.ifEmpty { listOf("a program with no name that can be shown") }

/** The longer memory's words in a question ([LockModel.Since]): how many, and which program. */
@Composable
internal fun SinceWords(model: LockModel, from: String, since: LockModel.Since, no: String) {
    Text("$from has been given ${since.count} different entries since eusafe was unlocked, and asks for another. eusafe asks once each time that many have gone. " +
        "If that was not you, answer $no and remove it in Settings › ${model.platform.fillName ?: "Filling in"}.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Asker("What this computer says is asking:", since.program, "eusafe could not find out which program is asking.")
}

/**
 * A command in the terminal asks for a secret (docs/EUSAFE.md §14.27). Asked every time, with nothing to tick: the
 * default is no, and a question nobody answers is a no after a minute.
 */
@Composable
fun SecretAskDialog(model: LockModel, ask: LockModel.SecretAsk) {
    val armed = askArmed(model, ask)
    val from: @Composable () -> Unit = { Asker("What this computer says ran it:", ask.asker, "eusafe could not find out what ran the command.") }
    if (ask.entry == null) {
        // nothing to give: said, so that a command guessing at names is seen. The command is told no more than for a no.
        AlertDialog(
            onDismissRequest = {},
            title = { Text("A command asked for something eusafe does not have") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectionContainer { Text("It asked for ${ask.what} of \u201c${ask.asked}\u201d. No entry of your own has exactly that name, or two have it, or it keeps no such value. Nothing was given, and the command was not told why.") }
                    from()
                }
            },
            confirmButton = { TextButton(enabled = armed, onClick = { if (model.askArmed()) { model.secretAsk = null; ask.answer.complete(false) } }) { Label("Close") } },
            dismissButton = { TextButton(enabled = armed, onClick = { if (model.askArmed()) { ask.switchOff = true; model.secretAsk = null; ask.answer.complete(false) } }) { Label("Close, and switch this off") } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Give ${ask.what} of \u201c${ask.entry}\u201d to a command?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("A command in a terminal asks eusafe to print it. Whatever ran the command has it afterwards, and eusafe cannot take it back.")
                from()
                Text("Give it only if you ran eusafe --get just now. eusafe asks every time: it cannot be told to stop.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(enabled = armed, onClick = { if (model.askArmed()) { model.secretAsk = null; ask.answer.complete(true) } }) { Label("Give it") } },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(enabled = armed, onClick = { if (model.askArmed()) { ask.switchOff = true; model.secretAsk = null; ask.answer.complete(false) } }) { Label("Don't, and switch this off") }
                TextButton(enabled = armed, onClick = { if (model.askArmed()) { model.secretAsk = null; ask.answer.complete(false) } }) { Label("Don't give it") }
            }
        },
    )
}

/**
 * A program wants a signature from an SSH key kept here (docs/EUSAFE.md §14.21). The default is no: nothing but the
 * person's press on "Sign" lets it through, and a question nobody answers is a no after a minute.
 */
@Composable
fun SshAskDialog(model: LockModel, ask: LockModel.SshAsk) {
    val armed = askArmed(model, ask)
    var keep by remember(ask) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Sign with your SSH key \u201c${ask.key}\u201d?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("A program on this computer asks eusafe to sign ${ask.what} with this key. That is how ssh and git prove they are you; the key itself stays in eusafe.")
                Asker("What this computer says is asking:", ask.program, "eusafe could not find out which program is asking.")
                SelectionContainer { Text("The key: ${ask.kind}, ${ask.fingerprint}.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Text("Sign only if you started ssh or git just now.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // what the tick covers, said as it is (docs/EUSAFE.md §14.35): this key, this program file, and the
                // terminal it was started in. (It was the file alone, whoever started it and whatever was loaded into it.)
                // (and that it is the TERMINAL that is trusted, 2026-12-25: whatever runs that program there signs unasked)
                if (ask.mayRemember) SwitchRow("Don't ask again for this key from this program in this terminal, until eusafe locks", keep,
                    detail = "Covers everything in that terminal: any command or script run there that starts this program gets this key's signature without a question, not only what you ran just now. Started anywhere else, it is asked about again.") { keep = it }
                else if (ask.program != null) Text("eusafe asks every time here: this is a program that runs scripts or commands given to it, or ssh's own server asking for another computer, so a tick would cover more than what you see here.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(enabled = armed, onClick = { if (model.askArmed()) { ask.untilLock = keep; model.sshAsk = null; ask.answer.complete(true) } }) { Label("Sign") } },
        dismissButton = { TextButton(enabled = armed, onClick = { if (model.askArmed()) { model.sshAsk = null; ask.answer.complete(false) } }) { Label("Don't sign") } },
    )
}

/**
 * AFTER AN UPDATE, ONCE: what was switched on before it ([LockModel.BeforeAsk]). The old file says so, and any program
 * of the account could have written it; so nothing of it is on, it is shown whole, and the person's press here, with
 * the vault open, is what switches it on.
 */
@Composable
fun BeforeAskDialog(model: LockModel, ask: LockModel.BeforeAsk) {
    val armed = askArmed(model, ask)
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Switch these on again?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("eusafe was updated. It now keeps its switches where no other program can change them, so it does not take over the ones from before without your word. These were on:")
                ask.lines.forEach { Text("\u2022  $it") }
                ask.program?.let {
                    Text("Filling is for this program and no other: $it", style = MaterialTheme.typography.bodyMedium)
                }
                Text("Nothing in this list is on now. If something in it surprises you, leave them off: you can switch on what you use in Settings.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(enabled = armed, onClick = { if (model.askArmed()) { model.beforeAsk = null; ask.answer.complete(true) } }) { Label("Switch them on") } },
        dismissButton = { TextButton(enabled = armed, onClick = { if (model.askArmed()) { model.beforeAsk = null; ask.answer.complete(false) } }) { Label("Leave them off") } },
    )
}

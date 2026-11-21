package com.eumeter.keys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.keys.core.DeviceRecord
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.core.Generator
import com.eumeter.keys.core.OtpScan
import com.eumeter.keys.core.Totp
import com.eumeter.keys.core.VaultSession
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

// ---- locked -------------------------------------------------------------------

@Composable
fun LockedScreen(model: LockModel) {
    val p = model.platform
    val quick = model.record?.quick
    var useWords by remember(quick == null) { mutableStateOf(quick == null) }
    var words by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    // The phone asks for the fingerprint as soon as eulock opens.
    LaunchedEffect(quick) { if (quick != null && !p.quickNeedsSecret) model.unlockQuick(null) }
    Page("") {
        Wordmark()
        Text("Locked", style = MaterialTheme.typography.titleMedium)
        model.attention?.let { Warning(it) }
        if (!useWords && quick != null) {
            if (p.quickNeedsSecret) {
                OutlinedTextField(secret, { secret = it }, label = { Label("This computer's passphrase") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                FilledTonalButton(onClick = { model.unlockQuick(secret.toCharArray()); secret = "" }, enabled = secret.isNotEmpty() && !model.busy,
                    modifier = Modifier.fillMaxWidth()) { Label("Unlock") }
            } else {
                FilledTonalButton(onClick = { model.unlockQuick(null) }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) {
                    IconLabel(Icons.Outlined.Fingerprint, "Unlock")
                }
            }
            TextButton(onClick = { useWords = true }) { Label("Use the 24 words instead") }
        } else {
            WordsField(words, { words = it }, "Your 24 words")
            WordsFeedback(words)
            FilledTonalButton(onClick = { model.unlockPhrase(words) }, enabled = words.isNotBlank() && !model.busy,
                modifier = Modifier.fillMaxWidth()) { Label("Open") }
            if (quick != null) TextButton(onClick = { useWords = false; words = "" }) { Label("Use ${p.quickName}") }
        }
        if (model.busy) Hint("Opening…")
    }
}

// ---- the open vault ---------------------------------------------------------

sealed interface Route {
    /** Home: what the person keeps, and the doors to add more. */
    data object List : Route
    class View(val uid: String) : Route
    /**
     * [code]: a scanned one-time-code key to put into the entry being edited.
     * [resume]: the text an editor held when the vault locked, put back as it was.
     */
    class Edit(val uid: String?, val kind: String, val code: OtpScan.Result.Key? = null, val resume: EntryDraft? = null) : Route
    /** The settings' front page: a row for each place below. */
    data object Settings : Route
    /** This device: quick unlock, locking by itself, the clipboard. [askQuick]: straight to changing quick unlock (from the gear). */
    class Device(val askQuick: Boolean = false, val fromHome: Boolean = false) : Route
    /** The words, where the vault is kept, the drill, the tool that needs no eulock. */
    data object Recovery : Route
    /** What else on this device uses eulock. */
    data object Family : Route
    class Import(val fromHome: Boolean = false) : Route
    /** A scanned one-time-code key, waiting to be told which login it belongs to. */
    data object PlaceCode : Route
    /** eulock › Protect (sealed backups) and its restore. */
    data object Protect : Route
    data object Restore : Route
}

@Composable
fun OpenVault(model: LockModel) {
    // An editor put away when the vault locked comes back first, as it was; otherwise
    // set-up started from a door ends at that door: adding the thing the person came for.
    val resumed = remember { model.takeParked() }
    var route by remember {
        mutableStateOf<Route>(resumed?.let { Route.Edit(it.uid, it.draft.kind, resume = it.draft) }
            ?: model.takeStartDoor()?.let { Route.Edit(null, it) } ?: Route.List)
    }
    if (resumed != null) LaunchedEffect(Unit) { model.notice = "What you hadn't saved is back. Save to keep it." }
    // A key scanned while not in a login's editor (the editor takes it itself): ask where it goes.
    val scanned = model.scannedCode
    LaunchedEffect(scanned, route) {
        val r = route
        if (scanned != null && (r !is Route.Edit || r.kind != EntryVersion.KIND_LOGIN) && r != Route.PlaceCode) route = Route.PlaceCode
    }
    when (val r = route) {
        Route.List -> HomeScreen(model, open = { route = Route.View(it) }, add = { route = Route.Edit(null, it) },
            settings = { route = Route.Settings }, quickSwitch = { route = Route.Device(askQuick = true, fromHome = true) },
            bringIn = { route = Route.Import(fromHome = true) })
        is Route.View -> EntryScreen(model, r.uid, back = { route = Route.List }, edit = { route = Route.Edit(r.uid, it) })
        is Route.Edit -> EditScreen(model, r.uid, r.kind, r.code, r.resume,
            done = { saved -> route = if (saved != null) Route.View(saved) else if (r.uid != null) Route.View(r.uid) else Route.List })
        Route.Settings -> SettingsScreen(model, back = { route = Route.List }, go = { route = it })
        is Route.Device -> DevicePage(model, r.askQuick, back = { route = if (r.fromHome) Route.List else Route.Settings })
        Route.Recovery -> RecoveryPage(model, back = { route = Route.Settings })
        Route.Family -> FamilyPage(model, back = { route = Route.Settings })
        Route.Protect -> ProtectPage(model, back = { route = Route.Settings }, restore = { route = Route.Restore })
        Route.Restore -> RestorePage(model, back = { route = Route.Protect })
        is Route.Import -> ImportPage(model, back = { route = if (r.fromHome) Route.List else Route.Settings })
        Route.PlaceCode -> {
            val key = scanned
            if (key == null) LaunchedEffect(Unit) { route = Route.List }
            else PlaceCodeScreen(model, key,
                into = { uid -> model.scannedCode = null; route = Route.Edit(uid, EntryVersion.KIND_LOGIN, key) },
                cancel = { model.scannedCode = null; route = Route.List })
        }
    }
}

/** What the person needs to know about where their vault is, in one line. */
@Composable
fun FolderBanner(model: LockModel) {
    val d = model.platform.deviceWord
    val text = when (val s = model.folderStatus) {
        VaultSession.FolderStatus.NotChosen -> "Kept only on this $d. Choose a folder in Settings › Recovery, so it can be brought back if this $d is lost."
        is VaultSession.FolderStatus.Unavailable -> "Your vault folder can't be reached (${s.reason}). Changes are safe on this $d and are copied when it's back."
        is VaultSession.FolderStatus.OtherVault -> "The chosen folder holds a different vault; nothing is written there. Choose another in Settings › Recovery."
        is VaultSession.FolderStatus.Newer -> "This vault was written by a newer eulock. You can read it; update eulock to change it."
        is VaultSession.FolderStatus.Ok -> if (model.pending) "Some changes haven't reached your vault folder yet. They are safe on this $d." else null
    }
    text?.let { Warning(it) }
    if (model.vault.problems.isNotEmpty()) Warning("Some lines couldn't be read. Everything else is here; Settings › Recovery lists them.")
}

/** The search box of every list here: the family's search icon, a cross to empty it. */
@Composable
private fun SearchField(query: String, onChange: (String) -> Unit, label: String = "Search") {
    OutlinedTextField(query, onChange, label = { Label(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = { if (query.isNotEmpty()) IconAction(Icons.Outlined.Close, "Clear the search", onClick = { onChange("") }) })
}

/** How many of a group home shows before "Show all". */
private const val GROUP_PREVIEW = 6

private val LOCK_MINUTES = listOf(1, 5, 15, 60)
internal fun lockWords(m: Int) = if (m == 60) "1 hour" else "$m min"

/**
 * Home. A new vault is the doors — what eulock can do, one tap each. Once
 * there is something in it, home leads with that: search, then what is kept,
 * grouped by door, the most recently used first; each group's "+" is its door.
 * The gear at the top right drops down the quick settings.
 */
@Composable
fun HomeScreen(model: LockModel, open: (String) -> Unit, add: (String) -> Unit, settings: () -> Unit, quickSwitch: () -> Unit = {}, bringIn: () -> Unit = {}) {
    var query by remember { mutableStateOf("") }
    val scan = model.platform.codeScanner { model.offerCode(it) }
    val p = model.platform
    val r = model.record
    Page("eulock", actions = {
        if (r != null && r.folderRef.isNotEmpty()) IconAction(Icons.Outlined.Sync, "Read the vault folder again", model::refresh)
        GearMenu(onOpenSettings = settings) {
            Action("Lock now") { model.lock() }
            Divider()
            if (r != null) {
                val quickOn = r.quick != null
                // The words are what switch this (the model's rule): the tap leads to where they are typed.
                Switch(p.quickSwitchLabel, checked = quickOn, enabled = quickOn || p.quickAvailable(), closes = true) { quickSwitch() }
                Choice("Lock after", LOCK_MINUTES.map(::lockWords), LOCK_MINUTES.indexOf(r.lockMinutes)) { model.setLockMinutes(LOCK_MINUTES[it]) }
                Choice("Clear copies after", DeviceRecord.CLIP_CHOICES.map(LockModel::clipWords), DeviceRecord.CLIP_CHOICES.indexOf(r.clipSeconds)) {
                    model.setClipSeconds(DeviceRecord.CLIP_CHOICES[it])
                }
            }
        }
    }) {
        FolderBanner(model)
        val all = model.vault.live
        val can = !model.readOnly
        if (all.isEmpty()) {
            Text("What would you like to keep safe?", style = MaterialTheme.typography.titleLarge)
            Door(Icons.Outlined.Key, "Keep passwords", "Your logins and one-time codes, filled in for you in ${p.fillWhere}.", enabled = can) { add(EntryVersion.KIND_LOGIN) }
            Door(Icons.Outlined.Shield, "Keep something safe", "A recovery code, a PIN, a card number. Put it here and stop thinking about it.", enabled = can) { add(EntryVersion.KIND_NOTE) }
            if (can) NavRow("Bring in passwords", "From 1Password, Bitwarden or a browser.", bringIn)
        } else {
            SearchField(query, { query = it })
            val q = query.trim().lowercase()
            val found = model.byUse(all.filter { q.isEmpty() || it.matches(q) })
            if (found.isEmpty()) Hint("Nothing matches \"$query\".")
            val logins = found.filter { it.current.kind != EntryVersion.KIND_NOTE }
            val others = found.filter { it.current.kind == EntryVersion.KIND_NOTE }
            if (logins.isNotEmpty()) Group("Logins", logins, q.isNotEmpty(), open) {
                if (scan != null) IconAction(Icons.Outlined.QrCodeScanner, "Scan a one-time code's QR code", scan, enabled = can)
                IconAction(Icons.Outlined.Add, "Add a login", onClick = { add(EntryVersion.KIND_LOGIN) }, enabled = can)
            } else if (q.isEmpty()) Door(Icons.Outlined.Key, "Keep passwords", "Your logins and one-time codes, filled in for you in ${p.fillWhere}.", enabled = can) { add(EntryVersion.KIND_LOGIN) }
            if (others.isNotEmpty()) Group("Other secrets", others, q.isNotEmpty(), open) {
                IconAction(Icons.Outlined.Add, "Add another secret", onClick = { add(EntryVersion.KIND_NOTE) }, enabled = can)
            } else if (q.isEmpty()) Door(Icons.Outlined.Shield, "Keep something safe", "A recovery code, a PIN, a card number.", enabled = can) { add(EntryVersion.KIND_NOTE) }
        }
        val q = query.trim().lowercase()
        val bin = model.vault.bin.filter { q.isEmpty() || it.matches(q) }
        if (bin.isNotEmpty()) Fold("Deleted (${bin.size})", "Kept, and can be restored.") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { bin.forEach { EntryRow(it) { open(it.uid) } } }
        }
    }
}

/** One door's entries under its head; a long group shows its first few, the rest behind "Show all". */
@Composable
private fun Group(title: String, entries: List<EntryHistory>, searching: Boolean, open: (String) -> Unit, tools: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    var showAll by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ListHead(title, tools)
        val shown = if (searching || showAll || entries.size <= GROUP_PREVIEW + 1) entries else entries.take(GROUP_PREVIEW)
        shown.forEach { EntryRow(it) { open(it.uid) } }
        if (shown.size < entries.size) TextButton(onClick = { showAll = true }) { Label("Show all ${entries.size}") }
    }
}

private fun EntryHistory.matches(q: String): Boolean {
    val c = current
    return c.title.lowercase().contains(q) || c.user.lowercase().contains(q) || c.urls.any { it.lowercase().contains(q) } ||
        (c.kind == EntryVersion.KIND_NOTE && c.notes.lowercase().contains(q))
}

@Composable
private fun EntryRow(h: EntryHistory, onClick: () -> Unit) {
    val c = h.current
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(10.dp))
        .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(c.title.ifBlank { "(no name)" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val sub = when {
            c.kind == EntryVersion.KIND_NOTE -> ""
            c.user.isNotBlank() -> c.user
            else -> c.urls.firstOrNull().orEmpty()
        } + if (c.totp.isNotBlank()) "  · one-time code" else ""
        if (sub.isNotBlank()) Text(sub.trim(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---- a scanned one-time-code key ------------------------------------------------

@Composable
fun PlaceCodeScreen(model: LockModel, key: OtpScan.Result.Key, into: (uid: String?) -> Unit, cancel: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val named = listOf(key.title, key.account).filter { it.isNotBlank() }.distinct().joinToString(" · ")
    Page("One-time code key", onBack = cancel) {
        Text(if (named.isEmpty()) "A one-time-code key was scanned." else "Scanned: $named", style = MaterialTheme.typography.titleMedium)
        if (model.readOnly) { Warning("This vault was written by a newer eulock; update eulock to add to it."); return@Page }
        Hint("Which login does it belong to? Nothing is saved until you press Save there.")
        FilledTonalButton(onClick = { into(null) }, modifier = Modifier.fillMaxWidth()) { IconLabel(Icons.Outlined.Add, "New login") }
        val logins = model.vault.live.filter { it.current.kind == EntryVersion.KIND_LOGIN }
        if (logins.isNotEmpty()) {
            SearchField(query, { query = it }, "Or an existing login")
            val q = query.trim().lowercase()
            // The ones the code names come first; then the most recently used.
            val words = listOf(key.title, key.account).map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            fun near(h: EntryHistory) = words.any { w -> h.current.title.lowercase().contains(w) || h.current.user.lowercase() == w }
            model.byUse(logins.filter { q.isEmpty() || it.matches(q) }).sortedByDescending(::near).forEach { h -> EntryRow(h) { into(h.uid) } }
        }
    }
}

// ---- one entry ----------------------------------------------------------------

@Composable
fun EntryScreen(model: LockModel, uid: String, back: () -> Unit, edit: (String) -> Unit) {
    val h = model.vault.entry(uid)
    if (h == null) { LaunchedEffect(uid) { back() }; return }
    val c = h.current
    var askDelete by remember { mutableStateOf(false) }
    LaunchedEffect(uid) { model.used(uid) }
    Page(c.title.ifBlank { "(no name)" }, onBack = back, actions = {
        if (!h.deleted && !model.readOnly) {
            // The editor shows everything the entry holds: the same check as showing a password.
            IconAction(Icons.Outlined.Edit, "Edit", onClick = { model.launch { if (model.confirmSecret()) edit(c.kind) } })
            IconAction(Icons.Outlined.Delete, "Delete", onClick = { askDelete = true }, tint = MaterialTheme.colorScheme.error)
        }
    }) {
        if (h.deleted) {
            Warning("Deleted. Every version is still kept. Restore brings it back.")
            FilledTonalButton(onClick = { model.undelete(uid) }, enabled = !model.readOnly) { Label("Restore") }
        }
        val shown = if (h.deleted) h.versions.lastOrNull { !it.deleted } ?: c else c
        if (shown.user.isNotBlank()) ValueRow(model, "Username", shown.user, secret = false)
        if (shown.password.isNotBlank()) ValueRow(model, "Password", shown.password, secret = true)
        Totp.parse(shown.totp)?.let { TotpRow(model, it) }
        shown.urls.forEach { ValueRow(model, "Website", it, secret = false) }
        shown.fields.forEach { ValueRow(model, it.name.ifBlank { "Field" }, it.value, secret = it.hidden) }
        // A secret that is not a login is its text: hidden until asked for, like a password.
        if (shown.kind == EntryVersion.KIND_NOTE) {
            if (shown.notes.isNotBlank()) ValueRow(model, "Secret", shown.notes, secret = true)
        } else if (shown.notes.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Notes", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                IconAction(Icons.Outlined.ContentCopy, "Copy the notes", onClick = { model.copy(shown.notes, sensitive = true) })
            }
            SelectionContainer { Text(shown.notes) }
        }
        HistorySection(model, h)
    }
    if (askDelete) AlertDialog(
        onDismissRequest = { askDelete = false },
        title = { Text("Delete \"${c.title.ifBlank { "(no name)" }}\"?") },
        text = { Text("It moves to Deleted, where every version stays and it can be restored at any time.") },
        confirmButton = { TextButton(onClick = { askDelete = false; model.delete(uid) }) { Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) } },
        dismissButton = { TextButton(onClick = { askDelete = false }) { Label("Cancel") } },
    )
}

/**
 * One value with its copy icon. A [secret] one is drawn as dots until the
 * eye is pressed; showing or copying it asks [LockModel.confirmSecret] first.
 */
@Composable
fun ValueRow(model: LockModel, label: String, value: String, secret: Boolean) {
    var show by remember(value) { mutableStateOf(!secret) }
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (show) SelectionContainer { Text(value, fontFamily = if (secret) FontFamily.Monospace else null) }
                else Text("••••••••••", fontFamily = FontFamily.Monospace)
            }
            if (secret) IconAction(if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (show) "Hide" else "Show", onClick = {
                if (show) show = false else model.launch { if (model.confirmSecret()) show = true }
            })
            IconAction(Icons.Outlined.ContentCopy, "Copy", onClick = {
                if (!secret) model.copy(value, sensitive = false)
                else model.launch { if (model.confirmSecret()) model.copy(value, sensitive = true) }
            })
        }
    }
}

@Composable
fun TotpRow(model: LockModel, spec: Totp.Spec) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(spec) { while (true) { now = System.currentTimeMillis() / 1000; delay(1000) } }
    val code = Totp.code(spec, now)
    Column(Modifier.fillMaxWidth()) {
        Text("One-time code" + (spec.issuer?.let { " · $it" } ?: ""), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                SelectionContainer {
                    Text(code.chunked(3).joinToString(" "), style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false)
                }
            }
            Text("${Totp.secondsLeft(spec, now)} s", color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            IconAction(Icons.Outlined.ContentCopy, "Copy the code", onClick = { model.copy(code, sensitive = true, what = "Code copied") })
        }
    }
}

@Composable
private fun HistorySection(model: LockModel, h: EntryHistory) {
    var open by remember { mutableStateOf(false) }
    if (h.versions.size < 2) return
    HorizontalDivider()
    TextButton(onClick = { open = !open }) {
        IconLabel(Icons.Outlined.History, (if (open) "Hide" else "Show") + " history (${counted(h.versions.size, "version", "versions")})")
    }
    if (!open) return
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    h.versions.asReversed().forEachIndexed { i, v ->
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(8.dp)).padding(10.dp)) {
            SelectionContainer {
                Column {
                    Text(fmt.format(Date(v.at)) + (if (i == 0) " · current" else "") + (if (v.deleted) " · deleted" else ""),
                        style = MaterialTheme.typography.labelMedium)
                    if (!v.deleted) Text(v.title.ifBlank { "(no name)" } + (if (v.user.isNotBlank()) " · ${v.user}" else ""), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (!v.deleted) {
                if (v.password.isNotBlank()) ValueRow(model, "Password then", v.password, secret = true)
                if (i != 0 && !model.readOnly) TextButton(onClick = { model.restore(v) }) { Label("Make this the current version") }
            }
        }
    }
}

// ---- editing ------------------------------------------------------------------

@Composable
fun EditScreen(model: LockModel, uid: String?, kind: String, code: OtpScan.Result.Key? = null, resume: EntryDraft? = null, done: (String?) -> Unit) {
    val start = remember(uid) { uid?.let { model.vault.entry(it)?.current }?.let { EntryDraft.of(it) } ?: EntryDraft(kind = resume?.kind ?: kind) }
    // remember, never rememberSaveable: saved state can be written to disk by the system (in plain text).
    // [resume]: what this editor held when the vault locked, opened again with the vault's key.
    var title by remember { mutableStateOf(resume?.title ?: start.title.ifBlank { code?.title.orEmpty() }) }
    var user by remember { mutableStateOf(resume?.user ?: start.user.ifBlank { code?.account.orEmpty() }) }
    var password by remember { mutableStateOf(resume?.password ?: start.password) }
    // After a lock the password starts hidden again, whatever it was before.
    var showPassword by remember { mutableStateOf(uid == null && resume == null) }
    var urls by remember { mutableStateOf((resume?.urls ?: start.urls).joinToString("\n")) }
    var totp by remember { mutableStateOf(resume?.totp ?: code?.text ?: start.totp) }
    var notes by remember { mutableStateOf(resume?.notes ?: start.notes) }
    var fields by remember { mutableStateOf(resume?.fields ?: start.fields) }
    // Which hidden fields are shown while editing (by position; memory only, like the password's eye).
    var shownFields by remember { mutableStateOf(emptySet<Int>()) }
    var generating by remember { mutableStateOf(false) }
    val isNote = start.kind == EntryVersion.KIND_NOTE

    // A key scanned from here (or handed over by the phone's scanner meanwhile) lands in this login.
    val scan = if (isNote) null else model.platform.codeScanner { model.offerCode(it) }
    val scanned = model.scannedCode
    LaunchedEffect(scanned) {
        if (scanned != null && !isNote) {
            totp = scanned.text
            if (title.isBlank()) title = scanned.title
            if (user.isBlank()) user = scanned.account
            model.scannedCode = null
        }
    }

    // LEAVING ASKS WHEN SOMETHING WAS TYPED (2026-11-21): Back used to drop the editor at once, so a
    // generated password already given to a site could be lost with one stray Back. Memory only, as before.
    val draftNow = EntryDraft(start.kind, title.trim(), user.trim(), password, urls.lines(), notes, totp, fields).normalized()
    // What counts as "nothing changed": the entry as it was (a resumed editor is compared with that, not with itself).
    val initial = remember(uid) {
        if (resume == null) draftNow
        else EntryDraft(start.kind, start.title.trim(), start.user.trim(), start.password, start.urls, start.notes, start.totp, start.fields).normalized()
    }
    var askLeave by remember { mutableStateOf(false) }
    // Closing by the person's choice (saved or left): nothing of this editor is kept.
    val close: (String?) -> Unit = { model.editorClosed(); done(it) }
    val leave: () -> Unit = { if (draftNow != initial) askLeave = true else close(null) }

    // KEPT THROUGH A LOCK (2026-11-21): when the vault locks (30 s away, idle, Lock now) or the window
    // goes, the model seals what is typed here with the vault's key and puts it back after the unlock.
    // Only changed text is kept; as typed, so it reopens exactly.
    val changed by androidx.compose.runtime.rememberUpdatedState(draftNow != initial)
    val raw by androidx.compose.runtime.rememberUpdatedState(EntryDraft(start.kind, title, user, password, urls.lines(), notes, totp, fields))
    val now = remember(uid) { { if (changed) LockModel.EditorNow(uid, raw) else null } }
    androidx.compose.runtime.DisposableEffect(now) {
        model.editorOpened(now)
        onDispose { model.editorGone(now) }
    }

    Page(if (uid == null) (if (isNote) "New secret" else "New login") else "Edit", onBack = leave) {
        OutlinedTextField(title, { title = it }, label = { Label(if (isNote) "What it is" else "Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (!isNote) {
            OutlinedTextField(user, { user = it }, label = { Label("Username or email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Label("Password") }, singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace), modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RevealToggle(showPassword) { showPassword = !showPassword }
                        // Copied as a secret, cleared again like any other (selecting the text left it on the clipboard for good).
                        if (password.isNotEmpty()) IconAction(Icons.Outlined.ContentCopy, "Copy the password", onClick = { model.copy(password, sensitive = true, what = "Password copied") })
                    }
                })
            TextButton(onClick = { generating = true }) { Label("Generate…") }
            OutlinedTextField(urls, { urls = it }, label = { Label("Websites (one per line)") }, minLines = 1, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(totp, { totp = it }, label = { Label("One-time code key (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                trailingIcon = if (scan == null) null else ({ IconAction(Icons.Outlined.QrCodeScanner, "Scan the QR code", scan) }))
            if (totp.isNotBlank()) Hint(when {
                Totp.parse(totp) == null -> "Not recognised. Paste the setup key the site gave you" +
                    (if (scan != null) ", or scan its QR code." else ".")
                start.totp.isNotBlank() && totp.trim() != start.totp -> "Recognised. It replaces the key this login had; the old one stays in its history."
                else -> "Recognised. The code will show with this login."
            })
        }
        // The other secret's text is the stored "notes" field (the kind's stored value stays "note").
        if (isNote) {
            OutlinedTextField(notes, { notes = it }, label = { Label("The secret") }, minLines = 3, modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace))
            Hint("A recovery code, a PIN, a card number, a key. It is hidden until you ask to see it.")
        } else OutlinedTextField(notes, { notes = it }, label = { Label("Notes") }, minLines = 3, modifier = Modifier.fillMaxWidth())
        Text("More fields", style = MaterialTheme.typography.labelLarge)
        fields.forEachIndexed { i, f ->
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(8.dp)).padding(8.dp)) {
                OutlinedTextField(f.name, { v -> fields = fields.toMutableList().also { it[i] = f.copy(name = v) } },
                    label = { Label("Label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(f.value, { v -> fields = fields.toMutableList().also { it[i] = f.copy(value = v) } },
                    label = { Label("Value") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = if (f.hidden && i !in shownFields) PasswordVisualTransformation() else VisualTransformation.None,
                    // A hidden field gets the password's own eye (2026-11-21: it could not be shown while editing).
                    trailingIcon = if (!f.hidden) null else ({
                        RevealToggle(i in shownFields) { shownFields = if (i in shownFields) shownFields - i else shownFields + i }
                    }))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(f.hidden, { v -> fields = fields.toMutableList().also { it[i] = f.copy(hidden = v) } })
                    Text("Hidden", modifier = Modifier.weight(1f), maxLines = 1)
                    IconAction(Icons.Outlined.Delete, "Remove this field", onClick = {
                        fields = fields.toMutableList().also { it.removeAt(i) }
                        shownFields = shownFields.filter { it != i }.map { if (it > i) it - 1 else it }.toSet()
                    },
                        tint = MaterialTheme.colorScheme.error)
                }
            }
        }
        TextButton(onClick = { fields = fields + EntryVersion.Field("", "", true) }) { IconLabel(Icons.Outlined.Add, "Add a field") }
        FilledTonalButton(
            onClick = {
                val draft = EntryDraft(start.kind, title.trim(), user.trim(), password, urls.lines(), notes, totp, fields)
                model.save(uid, draft) { close(it) }
            },
            enabled = !model.busy && !model.readOnly && (title.isNotBlank() || password.isNotBlank() || notes.isNotBlank() || totp.isNotBlank()),
            modifier = Modifier.fillMaxWidth(),
        ) { Label("Save") }
        if (uid != null) Hint("Saving keeps the previous version in its history.")
    }
    if (generating) GeneratorDialog(onUse = { password = it; showPassword = true; generating = false }, onDismiss = { generating = false })
    if (askLeave) AlertDialog(
        onDismissRequest = { askLeave = false },
        title = { Text("Leave without saving?") },
        text = { Text("What you typed here isn't kept. Save first to keep it" + (if (uid != null) "; the entry stays as it was." else ".")) },
        confirmButton = { TextButton(onClick = { askLeave = false; close(null) }) { Text("Leave", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) } },
        dismissButton = { TextButton(onClick = { askLeave = false }) { Label("Keep editing") } },
    )
}

/** The show/hide eye of a secret field in the editor: the password's and every hidden field's. */
@Composable
internal fun RevealToggle(shown: Boolean, onToggle: () -> Unit) =
    IconAction(if (shown) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (shown) "Hide" else "Show", onClick = onToggle)

@Composable
fun GeneratorDialog(onUse: (String) -> Unit, onDismiss: () -> Unit) {
    var words by remember { mutableStateOf(false) }
    var length by remember { mutableStateOf(20f) }
    var count by remember { mutableStateOf(6f) }
    var upper by remember { mutableStateOf(true) }
    var digits by remember { mutableStateOf(true) }
    var symbols by remember { mutableStateOf(true) }
    var seed by remember { mutableStateOf(0) }
    val value = remember(words, length.toInt(), count.toInt(), upper, digits, symbols, seed) {
        if (words) Generator.passphrase(count.toInt()) else Generator.password(length.toInt(), upper, digits, symbols)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Generate") },
        text = {
            // The dialog's text slot doesn't scroll by itself; on a short screen the sliders would be cut off.
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SelectionContainer { Text(value, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = !words, onClick = { words = false }, label = { Label("Characters") })
                    FilterChip(selected = words, onClick = { words = true }, label = { Label("Words") })
                }
                if (words) {
                    Text("${count.toInt()} words")
                    Slider(count, { count = it }, valueRange = 4f..12f, steps = 7)
                } else {
                    Text("${length.toInt()} characters")
                    Slider(length, { length = it }, valueRange = 8f..64f, steps = 55)
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(upper, { upper = it }); Text("Capitals") }
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(digits, { digits = it }); Text("Digits") }
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(symbols, { symbols = it }); Text("Symbols") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onUse(value) }) { Label("Use") } },
        dismissButton = {
            Row {
                TextButton(onClick = { seed++ }) { Label("Another") }
                TextButton(onClick = onDismiss) { Label("Cancel") }
            }
        },
    )
}

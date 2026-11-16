package com.eumeter.keys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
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
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.core.Generator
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
    var useWords by remember { mutableStateOf(quick == null) }
    var words by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    // The phone asks for the fingerprint/screen lock as soon as eulock opens.
    LaunchedEffect(quick) { if (quick != null && !p.quickNeedsSecret) model.unlockQuick(null) }
    Page("") {
        Wordmark()
        Text("Locked", style = MaterialTheme.typography.titleMedium)
        model.attention?.let { Warning(it) }
        if (!useWords && quick != null) {
            if (p.quickNeedsSecret) {
                OutlinedTextField(secret, { secret = it }, label = { Text("This computer's passphrase") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                Button(onClick = { model.unlockQuick(secret.toCharArray()); secret = "" }, enabled = secret.isNotEmpty() && !model.busy,
                    modifier = Modifier.fillMaxWidth()) { Text("Unlock") }
            } else {
                Button(onClick = { model.unlockQuick(null) }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) { Text("Unlock") }
            }
            TextButton(onClick = { useWords = true }) { Text("Use the 24 words instead") }
        } else {
            WordsField(words, { words = it }, "Recovery phrase")
            WordsFeedback(words)
            Button(onClick = { model.unlockPhrase(words) }, enabled = words.isNotBlank() && !model.busy,
                modifier = Modifier.fillMaxWidth()) { Text("Open") }
            if (quick != null) TextButton(onClick = { useWords = false; words = "" }) { Text("Use ${p.quickName}") }
        }
        if (model.busy) Hint("Opening…")
    }
}

// ---- the open vault ---------------------------------------------------------

sealed interface Route {
    data object List : Route
    class View(val uid: String) : Route
    class Edit(val uid: String?, val kind: String) : Route
    data object Settings : Route
}

@Composable
fun OpenVault(model: LockModel) {
    var route by remember { mutableStateOf<Route>(Route.List) }
    when (val r = route) {
        Route.List -> VaultList(model, open = { route = Route.View(it) }, add = { route = Route.Edit(null, it) },
            settings = { route = Route.Settings })
        is Route.View -> EntryScreen(model, r.uid, back = { route = Route.List }, edit = { route = Route.Edit(r.uid, it) })
        is Route.Edit -> EditScreen(model, r.uid, r.kind,
            done = { saved -> route = if (saved != null) Route.View(saved) else if (r.uid != null) Route.View(r.uid) else Route.List })
        Route.Settings -> SettingsScreen(model, back = { route = Route.List })
    }
}

/** What the person needs to know about where their vault is, in one line. */
@Composable
fun FolderBanner(model: LockModel) {
    val d = model.platform.deviceWord
    val text = when (val s = model.folderStatus) {
        VaultSession.FolderStatus.NotChosen -> "Only on this $d — choose a synced folder in Settings so it can be recovered."
        is VaultSession.FolderStatus.Unavailable -> "Your vault folder can't be reached (${s.reason}). Changes are safe on this $d and will be copied when it's back."
        is VaultSession.FolderStatus.OtherVault -> "The chosen folder holds a different vault; nothing is written there. Choose another folder in Settings."
        is VaultSession.FolderStatus.Newer -> "This vault was written by a newer eulock. You can read it; update eulock to change it."
        is VaultSession.FolderStatus.Ok -> if (model.pending) "Some changes haven't reached your vault folder yet." else null
    }
    text?.let { Warning(it) }
    if (model.vault.problems.isNotEmpty()) Warning("Some lines couldn't be read — see Settings. Everything else is here.")
}

@Composable
fun VaultList(model: LockModel, open: (String) -> Unit, add: (String) -> Unit, settings: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var showBin by remember { mutableStateOf(false) }
    Page("eulock", actions = {
        TextButton(onClick = model::refresh) { Text("Refresh") }
        TextButton(onClick = settings) { Text("Settings") }
        TextButton(onClick = model::lock) { Text("Lock") }
    }) {
        FolderBanner(model)
        OutlinedTextField(query, { query = it }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { add(EntryVersion.KIND_LOGIN) }, enabled = !model.readOnly) { Text("+ Login") }
            OutlinedButton(onClick = { add(EntryVersion.KIND_NOTE) }, enabled = !model.readOnly) { Text("+ Note") }
        }
        val q = query.trim().lowercase()
        val live = model.vault.live.filter { q.isEmpty() || it.matches(q) }
        if (model.vault.live.isEmpty()) Hint("Nothing here yet. Add a login or a note.")
        else if (live.isEmpty()) Hint("Nothing matches \"$query\".")
        live.forEach { EntryRow(it) { open(it.uid) } }
        val bin = model.vault.bin.filter { q.isEmpty() || it.matches(q) }
        if (bin.isNotEmpty()) {
            TextButton(onClick = { showBin = !showBin }) { Text((if (showBin) "Hide" else "Show") + " deleted (${bin.size})") }
            if (showBin) bin.forEach { EntryRow(it) { open(it.uid) } }
        }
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
        Text(c.title.ifBlank { "(untitled)" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val sub = when {
            c.kind == EntryVersion.KIND_NOTE -> "Note"
            c.user.isNotBlank() -> c.user
            else -> c.urls.firstOrNull().orEmpty()
        } + if (c.totp.isNotBlank()) "  · one-time code" else ""
        if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---- one entry ----------------------------------------------------------------

@Composable
fun EntryScreen(model: LockModel, uid: String, back: () -> Unit, edit: (String) -> Unit) {
    val h = model.vault.entry(uid)
    if (h == null) { LaunchedEffect(uid) { back() }; return }
    val c = h.current
    var askDelete by remember { mutableStateOf(false) }
    Page(c.title.ifBlank { "(untitled)" }, onBack = back, actions = {
        if (!h.deleted && !model.readOnly) TextButton(onClick = { edit(c.kind) }) { Text("Edit") }
    }) {
        if (h.deleted) {
            Warning("Deleted. Every version is still kept; restore it to bring it back.")
            Button(onClick = { model.undelete(uid) }, enabled = !model.readOnly) { Text("Restore") }
        }
        val shown = if (h.deleted) h.versions.lastOrNull { !it.deleted } ?: c else c
        if (shown.user.isNotBlank()) ValueRow(model, "Username", shown.user, secret = false)
        if (shown.password.isNotBlank()) ValueRow(model, "Password", shown.password, secret = true)
        Totp.parse(shown.totp)?.let { TotpRow(model, it) }
        shown.urls.forEach { ValueRow(model, "Website", it, secret = false) }
        shown.fields.forEach { ValueRow(model, it.name.ifBlank { "Field" }, it.value, secret = it.hidden) }
        if (shown.notes.isNotBlank()) {
            Text("Notes", style = MaterialTheme.typography.labelLarge)
            SelectionContainer { Text(shown.notes) }
        }
        HistorySection(model, h)
        if (!h.deleted && !model.readOnly) TextButton(onClick = { askDelete = true }) { Text("Delete") }
    }
    if (askDelete) AlertDialog(
        onDismissRequest = { askDelete = false },
        title = { Text("Delete \"${c.title.ifBlank { "(untitled)" }}\"?") },
        text = { Text("It moves to Deleted, where every version stays and it can be restored at any time.") },
        confirmButton = { TextButton(onClick = { askDelete = false; model.delete(uid) }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Cancel") } },
    )
}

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
            if (secret) TextButton(onClick = { show = !show }) { Text(if (show) "Hide" else "Show") }
            TextButton(onClick = { model.platform.copy(value, sensitive = secret); model.notice = "Copied — cleared in ${LockPlatform.CLEAR_SECONDS} s." }) { Text("Copy") }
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
            Text(code.chunked(3).joinToString(" "), style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace,
                modifier = Modifier.weight(1f))
            Text("${Totp.secondsLeft(spec, now)} s", color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { model.platform.copy(code, sensitive = true); model.notice = "Code copied." }) { Text("Copy") }
        }
    }
}

@Composable
private fun HistorySection(model: LockModel, h: EntryHistory) {
    var open by remember { mutableStateOf(false) }
    if (h.versions.size < 2) return
    HorizontalDivider()
    TextButton(onClick = { open = !open }) { Text((if (open) "Hide" else "Show") + " history (${counted(h.versions.size, "version", "versions")})") }
    if (!open) return
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    h.versions.asReversed().forEachIndexed { i, v ->
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(8.dp)).padding(10.dp)) {
            Text(fmt.format(Date(v.at)) + (if (i == 0) " · current" else "") + (if (v.deleted) " · deleted" else ""),
                style = MaterialTheme.typography.labelMedium)
            if (!v.deleted) {
                Text(v.title.ifBlank { "(untitled)" } + (if (v.user.isNotBlank()) " · ${v.user}" else ""), style = MaterialTheme.typography.bodySmall)
                if (v.password.isNotBlank()) ValueRow(model, "Password then", v.password, secret = true)
                if (i != 0 && !model.readOnly) TextButton(onClick = { model.restore(v) }) { Text("Make this the current version") }
            }
        }
    }
}

// ---- editing ------------------------------------------------------------------

@Composable
fun EditScreen(model: LockModel, uid: String?, kind: String, done: (String?) -> Unit) {
    val start = remember(uid) { uid?.let { model.vault.entry(it)?.current }?.let { EntryDraft.of(it) } ?: EntryDraft(kind = kind) }
    // remember, never rememberSaveable: saved state can be written to disk by the system.
    var title by remember { mutableStateOf(start.title) }
    var user by remember { mutableStateOf(start.user) }
    var password by remember { mutableStateOf(start.password) }
    var showPassword by remember { mutableStateOf(uid == null) }
    var urls by remember { mutableStateOf(start.urls.joinToString("\n")) }
    var totp by remember { mutableStateOf(start.totp) }
    var notes by remember { mutableStateOf(start.notes) }
    var fields by remember { mutableStateOf(start.fields) }
    var generating by remember { mutableStateOf(false) }
    val isNote = start.kind == EntryVersion.KIND_NOTE

    Page(if (uid == null) (if (isNote) "New note" else "New login") else "Edit", onBack = { done(null) }) {
        OutlinedTextField(title, { title = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (!isNote) {
            OutlinedTextField(user, { user = it }, label = { Text("Username or email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace), modifier = Modifier.fillMaxWidth())
            Row {
                TextButton(onClick = { showPassword = !showPassword }) { Text(if (showPassword) "Hide" else "Show") }
                TextButton(onClick = { generating = true }) { Text("Generate…") }
            }
            OutlinedTextField(urls, { urls = it }, label = { Text("Websites (one per line)") }, minLines = 1, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(totp, { totp = it }, label = { Text("One-time code key (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (totp.isNotBlank()) Hint(if (Totp.parse(totp) != null) "Recognised — the code will show on the entry."
                else "Not recognised. Paste the setup key or the otpauth:// link the site gave you.")
        }
        OutlinedTextField(notes, { notes = it }, label = { Text("Notes") }, minLines = if (isNote) 8 else 3, modifier = Modifier.fillMaxWidth())
        Text("More fields", style = MaterialTheme.typography.labelLarge)
        fields.forEachIndexed { i, f ->
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(8.dp)).padding(8.dp)) {
                OutlinedTextField(f.name, { v -> fields = fields.toMutableList().also { it[i] = f.copy(name = v) } },
                    label = { Text("Label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(f.value, { v -> fields = fields.toMutableList().also { it[i] = f.copy(value = v) } },
                    label = { Text("Value") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = if (f.hidden) PasswordVisualTransformation() else VisualTransformation.None)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(f.hidden, { v -> fields = fields.toMutableList().also { it[i] = f.copy(hidden = v) } })
                    Text("Hidden", modifier = Modifier.weight(1f))
                    TextButton(onClick = { fields = fields.toMutableList().also { it.removeAt(i) } }) { Text("Remove") }
                }
            }
        }
        TextButton(onClick = { fields = fields + EntryVersion.Field("", "", true) }) { Text("+ Add a field") }
        Button(
            onClick = {
                val draft = EntryDraft(start.kind, title.trim(), user.trim(), password, urls.lines(), notes, totp, fields)
                model.save(uid, draft) { done(it) }
            },
            enabled = !model.busy && !model.readOnly && (title.isNotBlank() || password.isNotBlank() || notes.isNotBlank()),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save") }
        if (uid != null) Hint("Saving keeps the previous version in this entry's history.")
    }
    if (generating) GeneratorDialog(onUse = { password = it; showPassword = true; generating = false }, onDismiss = { generating = false })
}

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
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(value, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
                Row {
                    TextButton(onClick = { words = false }, enabled = words) { Text("Characters") }
                    TextButton(onClick = { words = true }, enabled = !words) { Text("Words") }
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
        confirmButton = { TextButton(onClick = { onUse(value) }) { Text("Use") } },
        dismissButton = {
            Row {
                TextButton(onClick = { seed++ }) { Text("Another") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

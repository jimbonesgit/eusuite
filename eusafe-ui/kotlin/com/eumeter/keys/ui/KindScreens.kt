package com.eumeter.keys.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CardMembership
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.core.Health
import com.eumeter.keys.core.Import
import com.eumeter.keys.core.Kinds
import com.eumeter.keys.core.SiteMemory
import com.eumeter.keys.core.Totp
import com.eumeter.keys.core.WifiQr
import java.text.DateFormat
import java.util.Date
import com.eumeter.look.EuShapes

// THE KINDS OF ENTRY, ORGANISING, PASSWORD HEALTH, WHAT IS REMEMBERED PER SITE (2026-12-14).
// Nothing here is written for one kind: the editor's boxes and an entry's rows are drawn from
// eusafe-core's table (Kinds), the same on the phone and the desktop.

/** A kind whose editor and page come from the table (every kind but the login and the other secret, which keep theirs). */
internal fun tabledKind(id: String): Boolean = Kinds.isTabled(id)

/** Kinds the person organises (a favourite, tags, the archive): everything but what eusafe keeps for itself. */
internal fun organisedKind(id: String): Boolean = id != EntryVersion.KIND_MADE && id != EntryVersion.KIND_SITE && id != com.eumeter.keys.core.Breach.KIND && !com.eumeter.keys.core.Sharing.inner(id)

/** A kind's icon at its door: Material's own, one each. */
internal fun kindIcon(id: String): ImageVector = when (id) {
    EntryVersion.KIND_LOGIN -> Icons.Outlined.Key
    Kinds.WIFI -> Icons.Outlined.Wifi
    Kinds.CARD -> Icons.Outlined.CreditCard
    Kinds.BANK -> Icons.Outlined.AccountBalance
    Kinds.IDENTITY -> Icons.Outlined.Person
    Kinds.DOCUMENT -> Icons.Outlined.Badge
    Kinds.SERVER -> Icons.Outlined.Dns
    Kinds.LICENCE -> Icons.Outlined.VerifiedUser
    Kinds.MEMBERSHIP -> Icons.Outlined.CardMembership
    Kinds.PASSWORD -> Icons.Outlined.Password
    else -> Icons.Outlined.Shield
}

/** Every kind eusafe keeps, a door each, in the table's order. */
@Composable
fun AddPage(model: LockModel, back: () -> Unit, add: (String) -> Unit) {
    Page("Add", onBack = back) {
        if (model.readOnly) Warning("This vault was written by a newer eusafe; update eusafe to add to it.")
        Kinds.ADDABLE.forEach { k -> Door(kindIcon(k.id), k.one, k.about, enabled = !model.readOnly) { add(k.id) } }
    }
}

// ---- the editor's boxes, from the table ---------------------------------------------

/**
 * The boxes of one kind, in the table's order. [value]/[onChange] read and
 * write the editor's own state (the fixed slots and the fields array), so the
 * editor stays the one editor: leaving asks, a lock keeps what was typed.
 * Hidden fields are dots with the password's own eye and Copy; [startShown]:
 * a new entry shows what is typed, as a new login's password does.
 */
@Composable
internal fun KindFields(
    model: LockModel, kind: Kinds.Kind, value: (Kinds.Field) -> String, onChange: (Kinds.Field, String) -> Unit,
    startShown: Boolean, onGenerate: () -> Unit,
    /** Fields the table shows whose value came over as a secret: dots here too. */
    secrets: Set<String> = emptySet(),
) {
    // which hidden boxes are shown while editing (by name; memory only)
    var shown by remember { mutableStateOf(if (startShown) kind.fields.filter { it.hidden }.map { it.name }.toSet() else emptySet()) }
    for (f in kind.fields) {
        val v = value(f)
        val secret = f.hidden || (f.slot == Kinds.Slot.FIELD && f.name in secrets)
        when {
            f.input == Kinds.Input.CHOICE -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(f.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // a value the table does not offer (typed in an older eusafe, brought in) stays, as a chip of its own
                    (f.options + listOfNotNull(v.takeIf { it.isNotBlank() && it !in f.options })).forEach { o ->
                        FilterChip(selected = v == o, onClick = { onChange(f, if (v == o) "" else o) }, label = { Label(o) })
                    }
                }
            }
            f.input == Kinds.Input.YESNO -> SwitchRow(f.name, v == "yes") { onChange(f, if (it) "yes" else "") }
            else -> {
                val lines = f.input == Kinds.Input.LINES
                val hide = secret && f.name !in shown
                com.eumeter.look.EuOutlinedTextField(
                    v, { onChange(f, it) }, label = { Label(f.name) }, singleLine = !lines, minLines = if (lines) 3 else 1, modifier = Modifier.fillMaxWidth(),
                    placeholder = if (f.example.isEmpty()) null else ({ Label(f.example) }),
                    visualTransformation = if (hide) PasswordVisualTransformation() else VisualTransformation.None,
                    textStyle = if (secret) MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodyLarge,
                    keyboardOptions = KeyboardOptions(keyboardType = when {
                        secret && f.input == Kinds.Input.NUMBER -> KeyboardType.NumberPassword
                        secret -> KeyboardType.Password
                        f.input == Kinds.Input.NUMBER -> KeyboardType.Number
                        f.input == Kinds.Input.PHONE -> KeyboardType.Phone
                        f.input == Kinds.Input.EMAIL -> KeyboardType.Email
                        else -> KeyboardType.Text
                    }),
                    trailingIcon = if (!secret) null else ({
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RevealToggle(f.name in shown) { shown = if (f.name in shown) shown - f.name else shown + f.name }
                            // copied as a secret, cleared again like any other
                            if (v.isNotEmpty()) IconAction(Icons.Outlined.ContentCopy, "Copy ${f.name}", onClick = { model.copy(Kinds.copied(f, v), sensitive = true, what = "${f.name} copied") })
                        }
                    }),
                )
                if (f.slot == Kinds.Slot.PASSWORD) TextButton(onClick = { shown = shown + f.name; onGenerate() }) { Label("Generate…") }
                // a date eusafe cannot read is said while it is typed: the entry would never say "expires"
                if (f.expires && v.isNotBlank() && Kinds.dateOf(v) == null)
                    Hint("Not read as a date, so eusafe cannot say when it runs out. Write it as ${f.example.ifEmpty { "YYYY-MM-DD" }}.")
            }
        }
    }
}

// ---- an entry's rows, from the table -------------------------------------------------

/**
 * What an entry of [kind] holds, as the table names it: hidden fields as dots
 * with Show and Copy (after the same check as a password), a card number in
 * fours, an expiry that is near or past said plainly with its date. Then
 * everything else the line holds that the kind has no field for (an older
 * eusafe's edit, an import): nothing kept is ever left off the page.
 */
@Composable
internal fun KindRows(model: LockModel, kind: Kinds.Kind, shown: EntryVersion) {
    val today = remember { java.time.LocalDate.now() }
    Kinds.expiry(shown, today)?.let { e -> if (e.past) Warning(e.words + ".") else Hint(e.words + ".") }
    for (f in kind.fields) {
        val v = Kinds.value(shown, f)
        if (v.isBlank()) continue
        when {
            f.slot == Kinds.Slot.NOTES && !f.hidden -> NotesRows(model, shown.notes)
            f.slot == Kinds.Slot.URLS -> shown.urls.forEach { ValueRow(model, f.name, it, secret = false) }
            f.slot == Kinds.Slot.TOTP -> Totp.parse(v)?.let { TotpRow(model, it) }
            f.input == Kinds.Input.YESNO -> ValueRow(model, f.name, if (v == "yes") "Yes" else v, secret = false)
            else -> ValueRow(model, f.name, v, secret = Kinds.isHidden(shown, f), shownAs = Kinds.shown(f, v), copied = Kinds.copied(f, v))
        }
    }
    if (!kind.has(Kinds.Slot.USER) && shown.user.isNotBlank()) ValueRow(model, "Username", shown.user, secret = false)
    if (!kind.has(Kinds.Slot.PASSWORD) && shown.password.isNotBlank()) ValueRow(model, "Password", shown.password, secret = true)
    if (!kind.has(Kinds.Slot.TOTP)) Totp.parse(shown.totp)?.let { TotpRow(model, it) }
    if (!kind.has(Kinds.Slot.URLS)) shown.urls.forEach { ValueRow(model, "Website", it, secret = false) }
    Kinds.extras(shown).forEach { ValueRow(model, it.name.ifBlank { "Field" }, it.value, secret = it.hidden) }
    if (!kind.has(Kinds.Slot.NOTES) && shown.notes.isNotBlank()) NotesRows(model, shown.notes)
    if (kind.id == Kinds.WIFI) WifiJoin(model, shown)
}

@Composable
private fun NotesRows(model: LockModel, notes: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Notes", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        IconAction(Icons.Outlined.ContentCopy, "Copy the notes", onClick = { model.copy(notes, sensitive = true) })
    }
    SelectionContainer { Text(notes) }
}

/**
 * The code a guest's phone scans to join the network. Behind a deliberate
 * tap, and behind the same check as showing the password: the code IS the
 * password, readable by any camera that sees the screen.
 */
@Composable
private fun WifiJoin(model: LockModel, shown: EntryVersion) {
    val text = WifiQr.text(shown) ?: return
    var show by remember(text) { mutableStateOf(false) }
    if (!show) {
        FilledTonalButton(onClick = { model.launch { if (model.confirmSecret()) show = true } }) { IconLabel(Icons.Outlined.QrCode2, "Show a code to join") }
        return
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        QrCode(text, "A QR code to join ${shown.field(Kinds.WIFI_NETWORK).ifBlank { shown.title }}")
        Hint("A phone's camera pointed at this joins \"${shown.field(Kinds.WIFI_NETWORK).ifBlank { shown.title }}\". " +
            "The code holds the password: anyone who photographs it has it.")
        TextButton(onClick = { show = false }) { Label("Hide the code") }
    }
}

/**
 * [text] as a QR code: black on white whatever the theme (a camera needs the
 * contrast), with the quiet margin the standard asks for. Made on the device
 * by ZXing's encoder; nothing is fetched.
 */
@Composable
fun QrCode(text: String, what: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) { qrMatrix(text) }
    if (matrix == null) { Hint("This is too long for a QR code."); return }
    Canvas(modifier.size(232.dp).background(Color.White, EuShapes.Small).semantics { contentDescription = what }) {
        val quiet = 4
        val n = matrix.size + quiet * 2
        // whole pixels a module, so no hairlines open between them
        val cell = kotlin.math.floor(size.minDimension / n).coerceAtLeast(1f)
        val left = (size.width - cell * matrix.size) / 2
        val top = (size.height - cell * matrix.size) / 2
        for (y in matrix.indices) for (x in matrix.indices) if (matrix[y][x]) drawRect(Color.Black, Offset(left + x * cell, top + y * cell), Size(cell, cell))
    }
}

/** The dark modules of [text]'s QR code, row by row; null when it cannot be made. Pure: tested by reading it back. */
fun qrMatrix(text: String): Array<BooleanArray>? = runCatching {
    // UTF-8 said in the code only where it is needed: a plain ASCII code is the one every reader takes
    val hints = if (text.all { it.code < 128 }) emptyMap() else mapOf(com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8")
    val m = com.google.zxing.qrcode.encoder.Encoder.encode(text, com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M, hints).matrix
    Array(m.height) { y -> BooleanArray(m.width) { x -> m.get(x, y).toInt() == 1 } }
}.getOrNull()

// ---- tags and the archive, on an entry's page ---------------------------------------

/** The entry's tags (a tap on one takes it off; "Tag" adds), and putting the entry away. */
@Composable
internal fun OrganiseRows(model: LockModel, h: EntryHistory) {
    val c = h.current
    var adding by remember { mutableStateOf(false) }
    var askArchive by remember { mutableStateOf(false) }
    val can = !model.readOnly
    Column(Modifier.fillMaxWidth()) {
        Text("Tags", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            c.tags.forEach { t ->
                InputChip(selected = false, enabled = can, onClick = { model.mark(h.uid) { m -> m.copy(tags = m.tags - t) } }, label = { Label(t) },
                    trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = "Take the tag $t off", modifier = Modifier.size(16.dp)) })
            }
            TextButton(onClick = { adding = true }, enabled = can) { IconLabel(Icons.Outlined.Add, "Tag") }
        }
    }
    if (!c.archived) TextButton(onClick = { askArchive = true }, enabled = can) { IconLabel(Icons.Outlined.Archive, "Archive") }
    if (adding) TagDialog(model, c.tags, onAdd = { t -> model.mark(h.uid) { m -> m.copy(tags = m.tags + t) } }, onDismiss = { adding = false })
    if (askArchive) AlertDialog(
        onDismissRequest = { askArchive = false },
        title = { Text("Archive \"${c.title.ifBlank { "(no name)" }}\"?") },
        text = { Text("It leaves your lists and is no longer offered for filling. It stays under Archived on home, whole, and can be put back at any time.") },
        confirmButton = { TextButton(onClick = { askArchive = false; model.archive(h.uid, true) }) { Label("Archive") } },
        dismissButton = { TextButton(onClick = { askArchive = false }) { Label("Cancel") } },
    )
}

/** A new tag typed, or one already in use picked (the most used first). */
@Composable
private fun TagDialog(model: LockModel, has: List<String>, onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val others = remember(model.vault, has) { model.tagsInUse().filter { it !in has } }
    val add = { val t = text.trim(); if (t.isNotEmpty()) { onAdd(t); onDismiss() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a tag") },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                com.eumeter.look.EuOutlinedTextField(text, { text = it }, label = { Label("Tag") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { add() }))
                if (others.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    others.forEach { t -> FilterChip(selected = false, onClick = { onAdd(t); onDismiss() }, label = { Label(t) }) }
                }
            }
        },
        confirmButton = { TextButton(onClick = add, enabled = text.isNotBlank()) { Label("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Label("Cancel") } },
    )
}

// ---- password health -----------------------------------------------------------------

private fun years(y: Int) = when (y) { 0 -> "Off"; 1 -> "1 year"; else -> "$y years" }

/**
 * Password health: the same password on more than one entry, weak ones (with
 * the arithmetic that calls them so), ones not changed for a time the person
 * chooses, and what eusafe made and still holds unsaved. Worked out here and
 * now from the open vault; nothing of it is written down or sent.
 */
@Composable
fun HealthPage(model: LockModel, back: () -> Unit, open: (String) -> Unit, breach: () -> Unit = {}) {
    val oldYears = model.record?.healthOldYears ?: 0
    val r = remember(model.vault, oldYears) { Health.report(model.vault, System.currentTimeMillis(), oldYears) }
    val day = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    Page("Password health", onBack = back) {
        Hint("Reused, weak and old are worked out on this ${model.platform.deviceWord} from what your vault holds, each time this page opens; nothing of that is written down or sent. " +
            "Whether a password is in known breaches is the one thing that cannot be worked out here: it is asked only if you switch that check on, and says below what it asked and when.")
        Hint("Looked at: ${counted(r.checked, "password", "passwords")} (logins, Wi-Fi, servers and plain passwords that you keep; not archived or deleted ones, not PINs).")

        BreachSection(model, open, breach)

        Section(if (r.reused.isEmpty()) "Reused" else "Reused (${r.reusedEntries})")
        if (r.reused.isEmpty()) Hint("None. No two entries have the same password.")
        else Hint("The same password on more than one entry: whoever learns it at one of them has the others too. Each group below shares one password.")
        r.reused.forEach { group ->
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, EuShapes.Card).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("One password, ${group.size} entries", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                group.forEach { h -> EntryRow(h, copies = false) { open(h.uid) } }
            }
        }

        Section(if (r.weak.isEmpty()) "Weak" else "Weak (${r.weak.size})")
        if (r.weak.isEmpty()) Hint("None by eusafe's rule.")
        r.weak.forEach { w ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                EntryRow(w.entry, copies = false) { open(w.entry.uid) }
                // WHY, with its figures
                SelectionContainer { Text(w.verdict.why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 14.dp)) }
            }
        }
        Fold("How eusafe decides", "The rule, and what it cannot see.") {
            Hint("bits = characters × log2(size of the sets used). The sets: ${Health.LOWER} lowercase letters, ${Health.UPPER} capitals, ${Health.DIGITS} digits, " +
                "${Health.SYMBOLS} symbols (anything else counts as a set of ${Health.OTHER}). A run of three or more, the same character again or neighbours in the alphabet, " +
                "the digits or a keyboard row (aaaa, 1234, qwerty, cba), counts as one character. Under ${Health.WEAK_BITS} bits is called weak; so is any of the " +
                "${Health.COMMON.size} most used passwords carried in the app, with or without up to four digits or symbols at its end.")
            Hint("The figure is an upper bound: it treats every character as chosen at random, so a dictionary word scores better than it deserves. " +
                "A password called weak here is weak; one not called weak may still be guessable. A long password that eusafe made is neither.")
        }

        Section(if (r.old.isEmpty()) "Not changed for a long time" else "Not changed for ${years(oldYears)} or more (${r.old.size})")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Health.OLD_CHOICES.forEach { y -> FilterChip(selected = y == oldYears, onClick = { model.setHealthOldYears(y) }, label = { Label(years(y)) }) }
        }
        if (oldYears == 0) Hint("Off, and that is eusafe's choice until you make another: age alone is no reason to change a password that is long, " +
            "used in one place and has not leaked. Counted from when the password became what it is in eusafe, so one brought in from elsewhere is as old as the day it came.")
        else if (r.old.isEmpty()) Hint("None.")
        r.old.forEach { o ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                EntryRow(o.entry, copies = false) { open(o.entry.uid) }
                SelectionContainer { Text("The same since ${day.format(Date(o.since))}.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 14.dp)) }
            }
        }

        Section(if (r.made == 0) "Made, not yet saved" else "Made, not yet saved (${r.made})")
        Hint(if (r.made == 0) "None. Every password eusafe made is a login, or was put away."
        else "${counted(r.made, "password", "passwords")} eusafe made for a site and still ${if (r.made == 1) "holds" else "hold"} without a login. " +
            "On home, under \"Made, not yet saved\": save each as a login, or delete it if the site never took it.")
    }
}

// ---- what is remembered per site -------------------------------------------------------

/** "16 characters, with capitals, digits and symbols" / "… no symbols". */
internal fun choiceWords(c: com.eumeter.keys.core.Choice): String {
    val with = listOfNotNull("capitals".takeIf { c.upper }, "digits".takeIf { c.digits }, "symbols".takeIf { c.symbols })
    val without = listOfNotNull("capitals".takeIf { !c.upper }, "digits".takeIf { !c.digits }, "symbols".takeIf { !c.symbols })
    fun and(l: List<String>) = if (l.size < 2) l.joinToString() else l.dropLast(1).joinToString(", ") + " and " + l.last()
    return "${c.length} characters" + (if (with.isNotEmpty()) ", with ${and(with)}" else ", lowercase letters only") +
        (if (without.isNotEmpty() && with.isNotEmpty()) "; no ${and(without)}" else "")
}

/**
 * How passwords are made per site: what the person set on a suggestion they
 * then used, kept for that site alone. Each can be forgotten (the next
 * suggestion there starts from eusafe's default again); a forgotten one can be
 * put back. The most recently set first.
 */
@Composable
fun SitesPage(model: LockModel, back: () -> Unit) {
    val sites = model.vault.sites
    val forgotten = model.vault.bin.filter { h -> h.versions.any { it.kind == EntryVersion.KIND_SITE } }.sortedByDescending { it.current.at }
    val can = !model.readOnly
    fun name(v: EntryVersion) = v.urls.firstNotNullOfOrNull { u -> Import.hostOf(u) ?: u.removePrefix(com.eumeter.keys.core.Matching.APP_SCHEME).takeIf { it != u } } ?: v.title.ifBlank { "(no name)" }
    @Composable fun SiteRow(h: EntryHistory, v: EntryVersion, button: String, act: () -> Unit) {
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, EuShapes.Card).padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                SelectionContainer {
                    Column {
                        Text(name(v), style = MaterialTheme.typography.titleMedium)
                        Text(SiteMemory.read(v)?.let(::choiceWords) ?: "Settings eusafe cannot read", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Set ${madeWhen(v.at)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            TextButton(onClick = act, enabled = can) { Label(button) }
        }
    }
    Page("Remembered per site", onBack = back) {
        Hint("When you change a suggested password's length or sets and then use it, eusafe remembers that for the site, and starts there the next time. " +
            "Only for that site, never as the default anywhere else. No password is kept here.")
        if (sites.isEmpty()) Hint("Nothing is remembered for any site" + (if (forgotten.isEmpty()) " yet." else "."))
        sites.forEach { h -> SiteRow(h, h.current, "Forget") { model.delete(h.uid); model.notice = "Forgotten. The next suggestion at ${name(h.current)} starts from eusafe's default." } }
        if (forgotten.isNotEmpty()) Fold("Forgotten (${forgotten.size})", "Kept, and can be put back.") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                forgotten.forEach { h -> SiteRow(h, h.versions.lastOrNull { !it.deleted } ?: h.current, "Remember again") { model.undelete(h.uid) } }
            }
        }
    }
}

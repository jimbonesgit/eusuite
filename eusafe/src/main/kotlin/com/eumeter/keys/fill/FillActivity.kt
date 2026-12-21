package com.eumeter.keys.fill

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.service.autofill.Dataset
import android.view.WindowManager
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.keys.AndroidPlatform
import com.eumeter.keys.MainActivity
import com.eumeter.keys.R
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.core.Forms
import com.eumeter.keys.core.Choice
import com.eumeter.keys.core.Limits
import com.eumeter.keys.core.Made
import com.eumeter.keys.core.Matching
import com.eumeter.keys.core.SiteMemory
import com.eumeter.keys.core.SiteRules
import com.eumeter.keys.core.Suggest
import com.eumeter.keys.ui.SuggestControls
import com.eumeter.keys.ui.madeWhen
import com.eumeter.keys.ui.EuLockTheme
import com.eumeter.keys.ui.Hint
import com.eumeter.keys.ui.Label
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.LockedScreen
import com.eumeter.keys.ui.matches
import com.eumeter.keys.ui.Page
import com.eumeter.keys.ui.Section
import com.eumeter.keys.ui.Warning
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel

/**
 * The only place autofill touches the vault: unlock (fingerprint / eusafe's
 * PIN or passphrase / words), then pick a login to fill, or confirm a login to save.
 * Opened by the system for [FillService]; never on its own.
 * The same for a card or an identity (docs/EUSAFE.md §14.7): pick one to fill, or confirm one to save.
 */
class FillActivity : ComponentActivity() {
    private val scope = MainScope()
    private lateinit var model: LockModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        com.eumeter.look.euBarsAtStart(this)
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        val platform = AndroidPlatform(this)
        model = LockModel(platform, scope, clock = android.os.SystemClock::elapsedRealtime, offersQuick = false).also { it.start() }
        // What didn't happen (a chooser that won't open) is said on this sheet, and stays until put away.
        platform.problem = { model.fail(it) }
        val save = if (intent.getStringExtra(EXTRA_MODE) == MODE_SAVE) {
            SaveStash.take(intent.getIntExtra(EXTRA_SAVE_TOKEN, -1)) ?: run { finish(); return }
        } else null
        // WHICH SITE OR APP ASKS, AND WHICH BOXES: never read from the intent (the system can add to it, so it is not
        // ours alone), always from what the service kept in this process under the intent's number ([FillStash];
        // docs/EUSAFE.md §14.12). Gone (eusafe was closed meanwhile): nothing is offered, and that is said.
        val form = if (save == null) FillStash.get(intent.getIntExtra(EXTRA_FILL_TOKEN, -1)) ?: run {
            android.widget.Toast.makeText(this, "eusafe was closed meanwhile. Tap the box again to fill.", android.widget.Toast.LENGTH_LONG).show()
            finish(); return
        } else null
        val users = form?.usernames.orEmpty()
        val passwords = form?.passwords.orEmpty()
        val domain = save?.webDomain ?: form?.webDomain
        val pkg = save?.packageName ?: form?.packageName.orEmpty()
        // The login boxes are in a frame of another site than the page around it: that page's host (asked about before any fill).
        val inside = form?.inside
        val unproven = form?.unproven == true
        // Boxes that ask for a NEW password, and what the first says a password may be (FormParser): where a
        // password can be suggested. The username already typed on that screen, for "Save as a login".
        val fresh = form?.fresh.orEmpty()
        val rules = form?.rules ?: SiteRules()
        @Suppress("DEPRECATION")
        val structure = runCatching { intent.getParcelableExtra<android.app.assist.AssistStructure>(AutofillManager.EXTRA_ASSIST_STRUCTURE) }.getOrNull()
        val typedUser = runCatching { structure?.let { st -> users.firstNotNullOfOrNull { FormParser.valueOf(st, it) } } }.getOrNull().orEmpty()
        // The boxes of a card and of an identity on that screen (FormParser; none beside a password box).
        // LOOKED AT AGAIN at the pick (docs/EUSAFE.md §14.13): Android hands the screen's structure over with the tap; a box
        // that is no longer there, in view and what it said it was gets nothing. (Where Android hands over the earlier
        // look, this changes nothing.)
        val again = structure?.let { st -> runCatching { FormParser.parse(st) { Browsers.isBrowser(this, it) } }.getOrNull() }
        fun still(boxes: List<FormBox>, now: Form?) = when {
            now == null -> boxes
            // (the tap on the suggestion may have taken the focus away: then the boxes are looked at one by one)
            !now.focused -> boxes.filter { now.inView[it.id] == it.name }
            now.formPlace != form?.formPlace -> emptyList()
            else -> (now.card + now.identity).let { there -> boxes.filter { b -> there.any { it.id == b.id && it.name == b.name } } }
        }
        val cardBoxes = still(form?.card.orEmpty(), again); val identityBoxes = still(form?.identity.orEmpty(), again)
        val formsGone = form != null && form.hasForms && cardBoxes.isEmpty() && identityBoxes.isEmpty() && passwords.isEmpty() && users.isEmpty()
        if (formsGone) { android.widget.Toast.makeText(this, "That screen changed. Tap the box again to fill.", android.widget.Toast.LENGTH_LONG).show(); finish(); return }

        // eusafe's theme choice (dark unless chosen otherwise), as in the app itself
        com.eumeter.look.EuTheme.keptIn(com.eumeter.seam.ThemePref.get(this)) { com.eumeter.seam.ThemePref.set(this, it) }
        setContent {
            // What was typed into "Save this login?" is held here, above the screens: the sheet locking (30 s away)
            // swaps the screen for the lock and back, and the typing used to be gone. Memory only, never saved state.
            val saveEdits = remember { mutableStateOf<List<String>?>(null) }
            // Suggesting a password (null = the list of logins). Opened by itself where the screen asks for a new
            // password and eusafe has nothing for it yet; otherwise from the list's "Suggest a password".
            var suggesting by remember { mutableStateOf<Boolean?>(null) }
            // the bars' icons follow eusafe's own dark or light from the first frame (eu-look EuBars)
            com.eumeter.look.EuBars(this@FillActivity, com.eumeter.look.euDark())
            EuLockTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.safeDrawingPadding().fillMaxSize()) {
                        when (model.screen) {
                            LockModel.Screen.Locked -> LockedScreen(model)
                            LockModel.Screen.Open ->
                                if (save?.typed != null) FormSaveScreen(model, save, save.typed, onDone = ::finish)
                                else if (save != null) SaveScreen(model, save, saveEdits, onDone = ::finish)
                                else if (passwords.isEmpty() && (cardBoxes.isNotEmpty() || identityBoxes.isNotEmpty()))
                                    FormPickScreen(model, domain, pkg, cardBoxes, identityBoxes, form?.formPlace, form?.formInside, unproven,
                                        onFill = { e -> fillForm(e, if (e.kind == Forms.CARD) cardBoxes else identityBoxes, structure) }, onCancel = ::finish)
                                else {
                                    val into = fresh.ifEmpty { passwords }
                                    val nothingHere = remember(model.vault) {
                                        Matching.split(model.vault, domain, pkg).first.isEmpty() && Made.held(model.vault, domain, pkg).isEmpty()
                                    }
                                    if (suggesting ?: (fresh.isNotEmpty() && nothingHere))
                                        SuggestScreen(model, domain, pkg, rules, typedUser, canFill = into.isNotEmpty(),
                                            onFill = { fillMade(it, into) }, onBack = { suggesting = false }, onCancel = ::finish)
                                    else PickScreen(model, domain, pkg, inside, unproven, onFill = { e, rememberHere -> fill(e, users, passwords, domain, pkg, rememberHere) },
                                        onFillMade = { fillMade(it, into) }, onSuggest = if (passwords.isNotEmpty()) ({ suggesting = true }) else null,
                                        onCancel = ::finish)
                                }
                            LockModel.Screen.Loading -> {}
                            LockModel.Screen.Damaged -> Page("eusafe", onBack = ::finish) {
                                Hint("eusafe needs your 24 words once on this phone before it can fill: what you kept is still here.")
                                FilledTonalButton(onClick = { startActivity(Intent(this@FillActivity, MainActivity::class.java)); finish() }) { Label("Open eusafe") }
                            }
                            else -> Page("eusafe", onBack = ::finish) {
                                Hint("eusafe isn't ready to fill on this phone yet: open it once and finish setting it up.")
                                FilledTonalButton(onClick = { startActivity(Intent(this@FillActivity, MainActivity::class.java)); finish() }) { Label("Open eusafe") }
                            }
                        }
                        // THE FAMILY'S CHIP (eu-look EuChip, docs/FAMILY_UI.md §14), as eusafe's own window shows it
                        model.notice?.let { n ->
                            com.eumeter.look.EuChip(
                                text = n, onDismiss = { model.notice = null }, lines = 4,
                                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun fill(e: EntryVersion, users: List<AutofillId>, passwords: List<AutofillId>, domain: String?, pkg: String, rememberHere: Boolean) {
        val shown = RemoteViews(packageName, R.layout.fill_item).apply { setTextViewText(R.id.fill_text, e.title.ifBlank { "eusafe" }) }
        val b = Dataset.Builder()
        @Suppress("DEPRECATION") users.forEach { b.setValue(it, AutofillValue.forText(e.user), shown) }
        @Suppress("DEPRECATION") passwords.forEach { b.setValue(it, AutofillValue.forText(e.password), shown) }
        setResult(Activity.RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, b.build()))
        val here = if (rememberHere) Matching.here(domain, pkg) else null
        if (here != null) model.save(e.uid, EntryDraft.of(e).copy(urls = e.urls + here)) { finish() }
        else finish()
    }

    /**
     * The picked identity or card into its boxes on that screen: each box
     * gets the shape of the value it takes (eusafe-core [Forms.values]; a
     * list box the option that says it), and a box nothing fits gets nothing.
     * Android puts a value only into the boxes named here, which are the ones
     * [FormParser] found: in view, in the page or frame the person is in.
     */
    private fun fillForm(e: EntryVersion, boxes: List<FormBox>, structure: android.app.assist.AssistStructure?) {
        val values = Forms.values(e, boxes.map { it.name })
        val shown = RemoteViews(packageName, R.layout.fill_item).apply { setTextViewText(R.id.fill_text, e.title.ifBlank { "eusafe" }) }
        val b = Dataset.Builder()
        var any = false
        for (box in boxes) {
            val v = values[box.name] ?: continue
            val value = if (box.list) {
                val options = structure?.let { FormParser.optionsOf(it, box.id) }.orEmpty()
                FormRules.option(v, options)?.let { AutofillValue.forList(it) }
            } else FormRules.text(v, box.max.takeIf { it > 0 }, box.lines)?.let { AutofillValue.forText(it) }
            if (value != null) { @Suppress("DEPRECATION") b.setValue(box.id, value, shown); any = true }
        }
        if (any) setResult(Activity.RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, b.build()))
        model.used(e.uid)
        finish()
    }

    /** A password eusafe made (and already holds) into the new-password boxes; the username is left as the person has it. */
    private fun fillMade(password: String, into: List<AutofillId>) {
        if (into.isEmpty()) { finish(); return }
        val shown = RemoteViews(packageName, R.layout.fill_item).apply { setTextViewText(R.id.fill_text, "eusafe") }
        val b = Dataset.Builder()
        @Suppress("DEPRECATION") into.forEach { b.setValue(it, AutofillValue.forText(password), shown) }
        setResult(Activity.RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, b.build()))
        finish()
    }

    override fun onDestroy() { model.closeNow(); scope.cancel(); super.onDestroy() }

    companion object {
        const val EXTRA_MODE = "eulock.mode"
        const val MODE_FILL = "fill"
        const val MODE_SAVE = "save"
        const val EXTRA_SAVE_TOKEN = "eulock.save"
        const val EXTRA_FILL_TOKEN = "eulock.fill"
    }
}

@Composable
private fun PickScreen(model: LockModel, domain: String?, pkg: String, inside: String?, unproven: Boolean, onFill: (EntryVersion, Boolean) -> Unit,
                       onFillMade: (String) -> Unit, onSuggest: (() -> Unit)?, onCancel: () -> Unit) {
    val where = Matching.label(domain, pkg)
    val (matching, others) = remember(model.vault) { Matching.split(model.vault, domain, pkg) }
    // What eusafe made here and holds, not yet a login: never lost, filled again from here.
    val held = remember(model.vault) { Made.held(model.vault, domain, pkg) }
    var query by remember { mutableStateOf("") }
    var elsewhere by remember { mutableStateOf<EntryVersion?>(null) }
    // A FRAME OF ANOTHER SITE (docs/EUSAFE.md §14.12): the boxes are a part of the page that belongs to [where], and the
    // page around it is [inside]'s. Nothing goes into it before the person has been told and said yes.
    var framed by remember { mutableStateOf<(() -> Unit)?>(null) }
    val guarded = { go: () -> Unit -> if (inside != null) framed = go else go() }
    Page("Fill $where", onBack = onCancel) {
        if (inside != null) Warning("These boxes are in a part of the page that belongs to $where. The page around it is $inside.")
        if (unproven) Hint("eusafe does not know this browser by its signature, so it cannot be sure which page asks. Pick the login yourself below.")
        if (matching.isEmpty()) Hint("No login saved for $where yet.")
        matching.forEach { h -> LoginRow(h, model.vault) { guarded { onFill(h.current, false) } } }
        held.forEach { h ->
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(10.dp))
                .clickable { guarded { onFillMade(h.current.password) } }.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text("Fill the password made here", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Made ${madeWhen(h.current.at)} · kept in eusafe, not yet a login", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (onSuggest != null) TextButton(onClick = onSuggest) { Label("Suggest a password") }
        OutlinedTextField(query, { query = it }, label = { Label("Another login") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        val q = query.trim().lowercase()
        // The most recently used first, never by name; looked for wherever home's search looks.
        if (q.isNotEmpty()) {
            val hits = model.byUse(others.filter { it.matches(q) })
            if (hits.isEmpty()) Hint("No login matches \"$query\".")
            hits.forEach { h -> LoginRow(h, model.vault) { elsewhere = h.current } }
        } else if (matching.isEmpty()) Hint("Type a name above to pick one of your other logins, or go back and sign in by hand: Android then offers to save it in eusafe.")
        TextButton(onClick = onCancel) { Label("Cancel") }
    }
    elsewhere?.let { e ->
        var rememberHere by remember(e.uid) { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { elsewhere = null },
            title = { Text("Fill it here?") },
            text = {
                Column {
                    Text("\"${e.title}\" is saved for ${e.urls.joinToString { u -> com.eumeter.keys.core.Import.hostOf(u) ?: u }.ifBlank { "no site" }}, not for $where. " +
                        "If you didn't expect to sign in to $where, stop: a look-alike page is how passwords get stolen.")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(rememberHere, { rememberHere = it }); Text("Offer it for $where from now on")
                    }
                }
            },
            // A possible look-alike page: the SAFE answer is the prominent one
            // (FAMILY_UI §10, "a warning about harm"), the risky one is plain text.
            confirmButton = { FilledTonalButton(onClick = { elsewhere = null }) { Label("Don't fill") } },
            dismissButton = { TextButton(onClick = { elsewhere = null; onFill(e, rememberHere) }) { Label("Fill anyway") } },
        )
    }
    framed?.let { go ->
        AlertDialog(
            onDismissRequest = { framed = null },
            title = { Text("Fill into this part of the page?") },
            text = { Text("The boxes belong to $where, shown inside a page of $inside. A page can show another site's sign-in inside itself, and it can also dress up its own. " +
                "If you did not expect $where here, stop.") },
            confirmButton = { FilledTonalButton(onClick = { framed = null }) { Label("Don't fill") } },
            dismissButton = { TextButton(onClick = { framed = null; go() }) { Label("Fill anyway") } },
        )
    }
}

/**
 * A suggested password for the screen that asked (docs/EUSAFE.md, "Suggested
 * passwords"): made here by the rules the desktop uses (eusafe-core), shaped
 * first by what the box says it takes and by what the person last set for
 * this site, adjusted with the controls on it. Fill (or Copy) HOLDS it in the
 * vault at once, and the question "Save it as a login?" comes right then,
 * before this sheet goes back to the app with the password.
 */
@Composable
private fun SuggestScreen(model: LockModel, domain: String?, pkg: String, rules: SiteRules, typedUser: String, canFill: Boolean,
                          onFill: (String) -> Unit, onBack: () -> Unit, onCancel: () -> Unit) {
    val where = Matching.label(domain, pkg)
    val limits = remember(rules) { Limits.of(rules) }
    // remember, never rememberSaveable: nothing of a password may reach saved state.
    var choice by remember { mutableStateOf(SiteMemory.choice(model.vault, domain, pkg) ?: Choice()) }
    var adjusted by remember { mutableStateOf(false) }
    var seed by remember { mutableStateOf(0) }
    val recipe = remember(choice, limits) { Suggest.recipe(choice, limits) }
    val password = remember(recipe, seed) { Suggest.make(recipe) }
    // Once held: the password that is now in the vault, and whether it goes back to the app's boxes.
    var kept by remember { mutableStateOf<String?>(null) }
    var fillIt by remember { mutableStateOf(true) }
    var user by remember { mutableStateOf(typedUser) }
    val before = remember(model.vault, kept) { if (kept == null) Made.held(model.vault, domain, pkg).firstOrNull() else null }

    val hold = { fill: Boolean ->
        val pw = password
        val set = recipe.choice
        val keepChoice = adjusted
        model.change(then = { fillIt = fill; kept = pw; if (!fill) model.copy(pw, sensitive = true, what = "Password copied") }) { s ->
            checkNotNull(Made.hold(s, domain, pkg, pw)) { "there is no site or app to keep it for" }
            if (keepChoice) SiteMemory.remember(s, domain, pkg, set)
        }
    }
    val done = { kept?.let { if (fillIt) onFill(it) else onCancel() } ?: onCancel() }

    val k = kept
    if (k == null) Page("A password for $where", onBack = onBack) {
        SuggestControls(recipe, password, onChoice = { choice = it; adjusted = true }, onAnother = { seed++ }, onCopy = { hold(false) })
        if (before != null) Hint("Using this one replaces the password made ${madeWhen(before.current.at)}. That one stays in its history.")
        if (model.readOnly) Warning("This vault was written by a newer eusafe; update eusafe to keep a password here.")
        if (canFill) FilledTonalButton(onClick = { hold(true) }, enabled = !model.busy && !model.readOnly, modifier = Modifier.fillMaxWidth()) { Label("Fill") }
        TextButton(onClick = onCancel) { Label("Cancel") }
    } else Page("Kept in eusafe", onBack = done) {
        // (a login shared with other people is never the one updated from here: the password would reach them. In eusafe, knowingly.)
        val logins = remember(model.vault) { Matching.split(model.vault, domain, pkg).first.filter { it.share == null } }
        val held = Made.held(model.vault, domain, pkg).firstOrNull { it.current.password == k }
        Hint("The password made for $where is kept in eusafe from now on. It is not yet a login. Save it as a login?")
        OutlinedTextField(user, { user = it }, label = { Label("Username or email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        // a login already saved here: its password may be what is being changed (its old one stays in its history)
        val into = if (user.isNotBlank()) logins.firstOrNull { it.current.user == user.trim() } else logins.singleOrNull()
        val keep = { target: String? ->
            if (held != null) model.change(then = done) { s -> Made.keep(s, held.uid, domain, pkg, user.trim(), target) }
        }
        if (into != null) FilledTonalButton(onClick = { keep(into.uid) }, enabled = !model.busy && held != null, modifier = Modifier.fillMaxWidth()) {
            Label("Update \"${into.current.title.ifBlank { "(untitled)" }}\"")
        }
        FilledTonalButton(onClick = { keep(null) }, enabled = !model.busy && held != null, modifier = Modifier.fillMaxWidth()) {
            Label(if (into != null) "Save as a new login" else "Save as a login")
        }
        TextButton(onClick = done) { Label("Not now") }
    }
}

@Composable
private fun LoginRow(h: EntryHistory, vault: com.eumeter.keys.core.VaultState, onClick: () -> Unit) {
    // an entry of a shared collection says so, and with whom
    val shared = if (h.share != null) "shared" + vault.sharedWithWords(h).let { if (it.isNotEmpty()) " with $it" else "" } else null
    val line = listOfNotNull(h.current.user.takeIf { it.isNotBlank() }, shared).joinToString(" · ")
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(10.dp))
        .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(h.current.title.ifBlank { "(untitled)" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The words for what a set of boxes asks for: "name, address, phone and email". */
private fun words(names: Collection<String>): String {
    val w = LinkedHashSet<String>()
    for (n in names) w += when {
        n.startsWith("cc-") -> when (n) { "cc-number" -> "number"; "cc-csc" -> "security code"; "cc-name", "cc-given-name", "cc-family-name" -> "name on the card"; "cc-type" -> "kind of card"; else -> "expiry" }
        n in setOf("name", "given-name", "additional-name", "family-name") -> "name"
        n == "organization" -> "company"
        n.startsWith("tel") -> "phone"
        n == "email" -> "email"
        n.startsWith("bday") -> "birthday"
        else -> "address"
    }
    val l = w.toList()
    return if (l.size <= 1) l.joinToString() else l.dropLast(1).joinToString(", ") + " and " + l.last()
}

/** One card or identity in a list: its title, one telling line (a card: its kind and last four figures; an identity: its city) and, where it is shared, with whom. */
@Composable
private fun FormRow(h: EntryHistory, vault: com.eumeter.keys.core.VaultState, onClick: () -> Unit) {
    val shared = if (h.share != null) "shared" + vault.sharedWithWords(h).let { if (it.isNotEmpty()) " with $it" else "" } else null
    val line = listOfNotNull(Forms.line(h.current).takeIf { it.isNotBlank() }, shared).joinToString(" · ")
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(10.dp))
        .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(h.current.title.ifBlank { "(untitled)" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Pick a card or an identity for the screen that asked. WHAT WOULD BE FILLED
 * is said before the pick, and WHERE: the page or frame the boxes are of, as
 * the app says it ([place]; a claim where eusafe does not know the browser,
 * or the app is none), and the page around it where that is another site
 * ([inside]), which is asked about before anything goes in (docs/EUSAFE.md §14.13).
 */
@Composable
private fun FormPickScreen(model: LockModel, domain: String?, pkg: String, cards: List<FormBox>, identities: List<FormBox>, place: String?, inside: String?, unproven: Boolean,
                           onFill: (EntryVersion) -> Unit, onCancel: () -> Unit) {
    val claimed = place?.let { com.eumeter.keys.core.Import.hostOf(it) }
    // a page is named as the place only from a browser eusafe believes; otherwise the app is, and the page is its claim
    val where = if (domain != null && claimed != null) claimed else Matching.label(null, pkg)
    var framed by remember { mutableStateOf<EntryVersion?>(null) }
    Page("Fill $where", onBack = onCancel) {
        if (inside != null) Warning("These boxes are in a part of the page that ${if (domain != null) "belongs to" else "says it belongs to"} ${claimed ?: where}. The page around it is $inside.")
        if (domain == null && claimed != null) Hint((if (unproven) "eusafe does not know this browser by its signature, so it cannot be sure which page asks. " else "") + "This app says the page is $claimed.")
        else if (unproven) Hint("eusafe does not know this browser by its signature, and it does not say which page asks.")
        for ((kind, boxes, none) in listOf(Triple(Forms.CARD, cards, "No payment card in eusafe yet."), Triple(Forms.IDENTITY, identities, "No identity in eusafe yet."))) {
            if (boxes.isEmpty()) continue
            val list = remember(model.vault, kind) { model.byUse(Forms.offered(model.vault, kind)) }
            Section(if (kind == Forms.CARD) "Payment cards" else "Identities")
            Text("Fills the ${words(boxes.map { it.name })}.", style = MaterialTheme.typography.bodyMedium)
            if (list.isEmpty()) Hint("$none Add one in eusafe, or fill the form by hand: Android then offers to save it here.")
            list.forEach { h -> FormRow(h, model.vault) { if (inside != null) framed = h.current else onFill(h.current) } }
        }
        Hint("Only the boxes in view on that screen are filled. If you didn't expect $where to ask for this, stop.")
        TextButton(onClick = onCancel) { Label("Cancel") }
    }
    framed?.let { e ->
        AlertDialog(
            onDismissRequest = { framed = null },
            title = { Text("Fill into this part of the page?") },
            text = { Text("The boxes belong to ${claimed ?: where}, shown inside a page of $inside. Shops often take payment this way, through a payment firm's own form; a page can also dress up its own. " +
                "If you did not expect ${claimed ?: where} here, stop.") },
            confirmButton = { FilledTonalButton(onClick = { framed = null }) { Label("Don't fill") } },
            dismissButton = { TextButton(onClick = { framed = null; onFill(e) }) { Label("Fill") } },
        )
    }
}

/**
 * Android's "Save to eusafe?" for a card or an address typed into a form:
 * what would be kept, said in words; a card's security code only if the box
 * here is ticked (it starts unticked). Update where eusafe holds that card,
 * or that person, with something different: each change is shown, from what to
 * what. An entry SHARED with other people is said as that, and the first
 * answer keeps what was typed the person's own (docs/EUSAFE.md §14.13).
 */
@Composable
private fun FormSaveScreen(model: LockModel, p: SaveStash.Pending, t: SaveStash.Typed, onDone: () -> Unit) {
    val where = Matching.label(p.webDomain, p.packageName)
    val card = t.kind == Forms.CARD
    val code = t.values["cc-csc"].orEmpty()
    var keepCode by remember { mutableStateOf(false) }
    val plain = remember(t) { t.values - "cc-csc" }
    val check = remember(model.vault) { Forms.check(model.vault, t.kind, plain) }
    val update = check as? Forms.Check.Update
    val shared = check as? Forms.Check.Shared
    val read = remember(t) { Forms.read(t.kind, plain).orEmpty() }
    val send = { into: String?, intoShared: String?, fresh: Boolean ->
        val withCode = card && keepCode && code.isNotEmpty()
        model.change(then = onDone) { s ->
            // (an entry that went, or was shared, since this sheet was drawn takes nothing: said, never passed over)
            if (Forms.save(s, t.kind, if (withCode) t.values else plain, into, fresh, withCode, intoShared) == Forms.Saved.NOTHING) error("that entry changed meanwhile")
        }
    }
    Page(when {
        update != null && card -> "Update the card?"
        update != null -> "Update the address?"
        card -> "Save this card?"
        else -> "Save this address?"
    }, onBack = onDone) {
        when (check) {
            is Forms.Check.Known -> Hint("eusafe already holds this: \"${check.entry.current.title.ifBlank { "(untitled)" }}\".")
            Forms.Check.Nothing -> Hint("There is too little here to keep.")
            else -> {
                Hint(if (update != null) "\"${update.entry.current.title.ifBlank { "(untitled)" }}\" would change as below. What it held stays in its history."
                    else "Typed into $where.")
                if (shared != null) {
                    val whom = model.vault.sharedWithWords(shared.entry)
                    Warning("\"${shared.entry.current.title.ifBlank { "(untitled)" }}\" in eusafe is ${if (card) "this card" else "this person"}, and it is shared" + (if (whom.isNotEmpty()) " with $whom" else "") +
                        ". Saved as your own, what you typed stays yours. Updating the shared one gives it to " + whom.ifEmpty { "everyone it is shared with" } + ".")
                }
                // what the person typed, theirs to read and copy (the sheet is kept out of screenshots)
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Column {
                        if (card) Text(Forms.cardLine(plain["cc-number"].orEmpty()), style = MaterialTheme.typography.titleMedium)
                        val changes = update?.changes ?: shared?.changes
                        val held = (update?.entry ?: shared?.entry)?.current
                        if (changes != null && held != null) for (n in changes) {
                            val was = held.field(n)
                            Text("$n: " + (if (was.isNotBlank()) "$was → " else "") + read[n].orEmpty(), style = MaterialTheme.typography.bodyMedium)
                        } else for ((name, value) in plain) if (name != "cc-number") Text(value, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Hint("Kept: ${words(plain.keys)}.")
                if (card && code.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(keepCode, { keepCode = it }); Text("Keep its security code too")
                }
                if (model.readOnly) Warning("This vault was written by a newer eusafe; update eusafe to save here.")
                val can = !model.busy && !model.readOnly
                val fresh: @Composable (String) -> Unit = { words -> FilledTonalButton(onClick = { send(null, null, true) }, enabled = can, modifier = Modifier.fillMaxWidth()) { Label(words) } }
                when {
                    shared != null -> {
                        fresh("Save as my own")
                        TextButton(onClick = { send(null, shared.entry.uid, false) }, enabled = can) { Label("Update the shared one") }
                    }
                    update != null -> {
                        // another street or postcode is as likely a second address: then "Save as new" comes first
                        if (!card && update.moved) fresh("Save as new")
                        FilledTonalButton(onClick = { send(update.entry.uid, null, false) }, enabled = can, modifier = Modifier.fillMaxWidth()) { Label("Update") }
                        if (!card && !update.moved) fresh("Save as new")
                    }
                    else -> FilledTonalButton(onClick = { send(null, null, false) }, enabled = can, modifier = Modifier.fillMaxWidth()) { Label("Save") }
                }
            }
        }
        TextButton(onClick = onDone) { Label(if (check is Forms.Check.Known || check == Forms.Check.Nothing) "Close" else "Not now") }
    }
}

@Composable
private fun SaveScreen(model: LockModel, p: SaveStash.Pending, edits: androidx.compose.runtime.MutableState<List<String>?>, onDone: () -> Unit) {
    val where = Matching.label(p.webDomain, p.packageName)
    val here = Matching.here(p.webDomain, p.packageName) ?: Matching.appRef(p.packageName)
    // What this sign-in is against the vault (eusafe-core Made, the rule the desktop's bridge uses): a password eusafe
    // made here and holds BECOMES the login, or updates the one that is there; it never makes a second entry.
    val submit = remember(model.vault) { Made.onSubmit(model.vault, p.webDomain, p.packageName, p.user, p.password) }
    // (the person's OWN login of this site and name: one that is shared with other people is never taken for it)
    val same = remember(model.vault) {
        Matching.split(model.vault, p.webDomain, p.packageName).first.firstOrNull { it.share == null && it.current.user == p.user }
    }
    // eusafe has this site and name only as an entry SHARED with other people (docs/EUSAFE.md §14.12): what was typed would
    // reach them. So it is said, with whom, and the first answer keeps the password the person's own.
    val shared = (submit as? Made.Submit.Shared)?.login?.takeIf { same == null }
    val existing = (submit as? Made.Submit.Update)?.login ?: (submit as? Made.Submit.Complete)?.login ?: same
    val into = submit.into ?: same
    var title by remember { mutableStateOf(edits.value?.get(0) ?: into?.current?.title?.takeIf { it.isNotBlank() } ?: where) }
    var user by remember { mutableStateOf(edits.value?.get(1) ?: p.user) }
    var password by remember { mutableStateOf(edits.value?.get(2) ?: p.password) }
    var show by remember { mutableStateOf(false) }
    edits.value = listOf(title, user, password)
    Page(if (existing != null) "Update the password?" else "Save this login?", onBack = onDone) {
        Hint(if (existing != null) "\"${existing.current.title}\" gets the new password; the old one stays in its history."
            else "For $where.")
        if (shared != null) {
            val whom = model.vault.sharedWithWords(shared)
            Warning("\"${shared.current.title.ifBlank { "(untitled)" }}\" in eusafe is for $where with this name, and it is shared" + (if (whom.isNotEmpty()) " with $whom" else "") +
                ". Saved as your own, what you typed stays yours. Updating the shared one gives " + (whom.ifEmpty { "everyone it is shared with" }) + " this password.")
        }
        OutlinedTextField(title, { title = it }, label = { Label("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(user, { user = it }, label = { Label("Username or email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(password, { password = it }, label = { Label("Password") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation())
        TextButton(onClick = { show = !show }) { Label(if (show) "Hide" else "Show") }
        if (model.readOnly) Warning("This vault was written by a newer eusafe; update eusafe to save here.")
        FilledTonalButton(onClick = {
            val base = into?.current?.let { EntryDraft.of(it) } ?: EntryDraft()
            val urls = if (base.urls.any { Matching.matchesUrl(it, p.webDomain, p.packageName) }) base.urls else base.urls + here
            val draft = base.copy(kind = EntryVersion.KIND_LOGIN, title = title.trim(), user = user.trim(), password = password, urls = urls)
            val spent = submit.spent
            model.change(then = onDone) { s -> s.save(into?.uid, draft); spent?.let { s.delete(it.uid) } }
        }, enabled = !model.busy && !model.readOnly && password.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Label(if (shared != null) "Save as my own" else "Save") }
        if (shared != null) TextButton(onClick = {
            val t = title.trim(); val u = user.trim(); val pw = password
            model.change(then = onDone) { s -> Made.save(s, p.webDomain, p.packageName, u, pw, t, intoShared = shared.uid) }
        }, enabled = !model.busy && !model.readOnly && password.isNotEmpty()) { Label("Update the shared one") }
        TextButton(onClick = onDone) { Label("Not now") }
    }
}

/** eusafe's Settings section for filling in other apps (the phone only). */
@Composable
fun AutofillSettings(activity: ComponentActivity) {
    val afm = remember { activity.getSystemService(AutofillManager::class.java) }
    var on by remember { mutableStateOf(afm?.hasEnabledAutofillServices() == true) }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        on = afm?.hasEnabledAutofillServices() == true
    }
    var failed by remember { mutableStateOf(false) }
    // Android's page for this may be missing on some phones: said here, with the way round, never a crash or a dead button.
    val ask = {
        failed = runCatching { chooser.launch(Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).setData(Uri.parse("package:${activity.packageName}"))) }.isFailure
    }
    when {
        afm == null || !afm.isAutofillSupported -> Warning("This phone doesn't let apps fill passwords in other apps. Copy them from eusafe instead: each login has copy buttons.")
        on -> {
            Text("Autofill is on", style = MaterialTheme.typography.titleMedium)
            Hint("In apps and browsers, eubrowser among them, a login box offers \"Fill with eusafe\". Your logins appear only after you unlock. " +
                "When you sign in somewhere new, Android offers to save it here.")
            Hint("A form that asks for an address or a payment card offers the same: you pick the identity or the card after unlocking, and only the boxes in view are filled. " +
                "A card is filled on a web page only over https.")
            Hint("Some browsers also need it switched on in their own settings (\"autofill using another service\").")
            TextButton(onClick = ask) { Label("Change in Android settings") }
        }
        else -> {
            Text("Have your logins filled in for you", style = MaterialTheme.typography.titleMedium)
            Hint("In apps and browsers, eubrowser among them, a login box then offers \"Fill with eusafe\". Nothing is filled until you unlock eusafe and pick the login.")
            Hint("What the button shows: Android's own list, \"Autofill service\". Choose eusafe there. Android then warns that the app you pick " +
                "can see what is on screen to fill it in — that is what filling is; eusafe has no internet and sends nothing anywhere. Press OK, then Back to return here.")
            FilledTonalButton(onClick = ask, modifier = Modifier.fillMaxWidth()) { Label("Open Android's autofill list") }
            Hint("Some browsers also need it switched on in their own settings (\"autofill using another service\").")
        }
    }
    if (failed) Warning("Android's autofill list didn't open. Open the phone's Settings, search for \"Autofill service\", and choose eusafe there.")
}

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
import com.eumeter.keys.core.Matching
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
        model = LockModel(platform, scope, offersQuick = false).also { it.start() }
        // What didn't happen (a chooser that won't open) is said on this sheet, and stays until put away.
        platform.problem = { model.fail(it) }
        val save = if (intent.getStringExtra(EXTRA_MODE) == MODE_SAVE) {
            SaveStash.take(intent.getIntExtra(EXTRA_SAVE_TOKEN, -1)) ?: run { finish(); return }
        } else null
        @Suppress("DEPRECATION")
        val users = intent.getParcelableArrayExtra(EXTRA_USERNAME_IDS)?.filterIsInstance<AutofillId>().orEmpty()
        @Suppress("DEPRECATION")
        val passwords = intent.getParcelableArrayExtra(EXTRA_PASSWORD_IDS)?.filterIsInstance<AutofillId>().orEmpty()
        val domain = save?.webDomain ?: intent.getStringExtra(EXTRA_DOMAIN)
        val pkg = save?.packageName ?: intent.getStringExtra(EXTRA_PACKAGE).orEmpty()

        // eusafe's theme choice (dark unless chosen otherwise), as in the app itself
        com.eumeter.look.EuTheme.keptIn(com.eumeter.seam.ThemePref.get(this)) { com.eumeter.seam.ThemePref.set(this, it) }
        setContent {
            // What was typed into "Save this login?" is held here, above the screens: the sheet locking (30 s away)
            // swaps the screen for the lock and back, and the typing used to be gone. Memory only, never saved state.
            val saveEdits = remember { mutableStateOf<List<String>?>(null) }
            // the bars' icons follow eusafe's own dark or light from the first frame (eu-look EuBars)
            com.eumeter.look.EuBars(this@FillActivity, com.eumeter.look.euDark())
            EuLockTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.safeDrawingPadding().fillMaxSize()) {
                        when (model.screen) {
                            LockModel.Screen.Locked -> LockedScreen(model)
                            LockModel.Screen.Open ->
                                if (save != null) SaveScreen(model, save, saveEdits, onDone = ::finish)
                                else PickScreen(model, domain, pkg, onFill = { e, rememberHere -> fill(e, users, passwords, domain, pkg, rememberHere) },
                                    onCancel = ::finish)
                            LockModel.Screen.Loading -> {}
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
        if (rememberHere) {
            val here = domain?.let { "https://${com.eumeter.keys.core.Import.hostOf(it) ?: it}" } ?: Matching.appRef(pkg)
            model.save(e.uid, EntryDraft.of(e).copy(urls = e.urls + here)) { finish() }
        } else finish()
    }

    override fun onDestroy() { model.closeNow(); scope.cancel(); super.onDestroy() }

    companion object {
        const val EXTRA_MODE = "eulock.mode"
        const val MODE_FILL = "fill"
        const val MODE_SAVE = "save"
        const val EXTRA_USERNAME_IDS = "eulock.usernames"
        const val EXTRA_PASSWORD_IDS = "eulock.passwords"
        const val EXTRA_DOMAIN = "eulock.domain"
        const val EXTRA_PACKAGE = "eulock.package"
        const val EXTRA_SAVE_TOKEN = "eulock.save"
    }
}

@Composable
private fun PickScreen(model: LockModel, domain: String?, pkg: String, onFill: (EntryVersion, Boolean) -> Unit, onCancel: () -> Unit) {
    val where = Matching.label(domain, pkg)
    val (matching, others) = remember(model.vault) { Matching.split(model.vault, domain, pkg) }
    var query by remember { mutableStateOf("") }
    var elsewhere by remember { mutableStateOf<EntryVersion?>(null) }
    Page("Fill $where", onBack = onCancel) {
        if (matching.isEmpty()) Hint("No login saved for $where yet.")
        matching.forEach { h -> LoginRow(h) { onFill(h.current, false) } }
        OutlinedTextField(query, { query = it }, label = { Label("Another login") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        val q = query.trim().lowercase()
        // The most recently used first, never by name; looked for wherever home's search looks.
        if (q.isNotEmpty()) {
            val hits = model.byUse(others.filter { it.matches(q) })
            if (hits.isEmpty()) Hint("No login matches \"$query\".")
            hits.forEach { h -> LoginRow(h) { elsewhere = h.current } }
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
}

@Composable
private fun LoginRow(h: EntryHistory, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(10.dp))
        .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)) {
        Text(h.current.title.ifBlank { "(untitled)" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (h.current.user.isNotBlank()) Text(h.current.user, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SaveScreen(model: LockModel, p: SaveStash.Pending, edits: androidx.compose.runtime.MutableState<List<String>?>, onDone: () -> Unit) {
    val where = Matching.label(p.webDomain, p.packageName)
    val here = p.webDomain?.let { "https://${com.eumeter.keys.core.Import.hostOf(it) ?: it}" } ?: Matching.appRef(p.packageName)
    val existing = remember(model.vault) {
        Matching.split(model.vault, p.webDomain, p.packageName).first.firstOrNull { it.current.user == p.user }
    }
    var title by remember { mutableStateOf(edits.value?.get(0) ?: existing?.current?.title ?: where) }
    var user by remember { mutableStateOf(edits.value?.get(1) ?: p.user) }
    var password by remember { mutableStateOf(edits.value?.get(2) ?: p.password) }
    var show by remember { mutableStateOf(false) }
    edits.value = listOf(title, user, password)
    Page(if (existing != null) "Update the password?" else "Save this login?", onBack = onDone) {
        Hint(if (existing != null) "\"${existing.current.title}\" gets the new password; the old one stays in its history."
            else "For $where.")
        OutlinedTextField(title, { title = it }, label = { Label("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(user, { user = it }, label = { Label("Username or email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(password, { password = it }, label = { Label("Password") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation())
        TextButton(onClick = { show = !show }) { Label(if (show) "Hide" else "Show") }
        if (model.readOnly) Warning("This vault was written by a newer eusafe; update eusafe to save here.")
        FilledTonalButton(onClick = {
            val base = existing?.current?.let { EntryDraft.of(it) } ?: EntryDraft()
            val urls = if (base.urls.any { Matching.matchesUrl(it, p.webDomain, p.packageName) }) base.urls else base.urls + here
            model.save(existing?.uid, base.copy(title = title.trim(), user = user.trim(), password = password, urls = urls)) { onDone() }
        }, enabled = !model.busy && !model.readOnly && password.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Label("Save") }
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

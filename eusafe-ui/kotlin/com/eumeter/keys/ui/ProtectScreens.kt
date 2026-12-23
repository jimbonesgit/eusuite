package com.eumeter.keys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.eumeter.common.EuApps
import com.eumeter.keys.core.protect.BackupStore
import com.eumeter.keys.core.protect.BackupVersion
import com.eumeter.keys.core.protect.Keep
import com.eumeter.keys.core.protect.ProtectKeys
import com.eumeter.keys.core.protect.ProtectState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * eusafe › Protect, for the screens: the runner's state as Compose state,
 * and every action off the main thread. The backup keys are held here while
 * the vault is open, and kept on the device only once an app is switched on.
 */
class ProtectModel(private val lock: LockModel, val runner: ProtectRunner, private val scope: CoroutineScope) {
    var state by mutableStateOf(runner.state); private set
    var installed by mutableStateOf<List<EuApps.App>>(emptyList()); private set
    /** What each app offered when last asked (null = couldn't be asked now). */
    var offers by mutableStateOf<Map<String, Set<String>?>>(emptyMap()); private set
    var running by mutableStateOf<String?>(null); private set

    // (held and let go on different threads: an unlock's work hands them over, a lock takes them; one at a time)
    @Volatile private var openKeys: ProtectKeys? = null

    @Synchronized internal fun opened(k: ProtectKeys) {
        openKeys?.wipe(); openKeys = k
        // a different vault (recovered with other words): the device's kept keys follow it
        val kept = runner.keys()
        if (kept != null && kept.keyId != k.keyId) runner.platform.saveKeys(k.export())
        kept?.wipe()
        handCarryKeys()
    }

    @Synchronized internal fun locked() { openKeys?.wipe(); openKeys = null }

    /**
     * SEALED CARRY (P4): the apps that asked for their carry key are handed it, each its own, while the vault is
     * open ([ProtectPlatform.handCarryKeys]). Derived now, before the keys can be wiped by a lock; handed off the
     * main thread. False when the vault isn't open.
     */
    fun handCarryKeys(): Boolean {
        val k = openKeys ?: return false
        // (wiped by a lock at this very moment: the keys refuse, and that is "not open")
        val keys = try { com.eumeter.common.SealedCarry.KEYED_APPS.mapNotNull { app -> k.carryKey(app)?.let { app to it } }.toMap() } catch (e: IllegalStateException) { return false }
        if (keys.isEmpty()) return false
        scope.launch(Dispatchers.IO) {
            try { runCatching { runner.platform.handCarryKeys(keys) } } finally { keys.values.forEach { it.fill(0) } }
        }
        return true
    }

    internal fun forget() { runner.platform.saveKeys(null) }

    internal fun started(deviceId: String) {
        runner.deviceId = deviceId
        scope.launch(Dispatchers.IO) {
            // A damaged list reads as "nothing switched on": backups would stop without a word.
            if (ProtectState.damaged(runCatching { runner.platform.loadState() }.getOrNull())) {
                lock.fail("eusafe's list of which apps to back up on this ${lock.platform.deviceWord} was damaged and is empty again. " +
                    "Nothing is being backed up until you switch the apps on again: Settings › Protect.")
                runCatching { runner.update { it } }   // written afresh, so it is said once
            }
            runner.reload()
            runner.runDue()
            sayFailures()
            state = runner.state
        }
    }

    private var lastLook = System.currentTimeMillis()

    /** While eusafe keeps running (the desktop in the background, a phone left open): due backups every half hour. */
    internal fun tick() {
        val now = System.currentTimeMillis()
        if (now - lastLook < 30 * 60_000L || runner.deviceId.isEmpty()) return
        lastLook = now
        scope.launch(Dispatchers.IO) { runner.runDue(); state = runner.state }
    }

    /** A failure not yet shown is said once, plainly, as eusafe opens (and stays on its row until a run succeeds). */
    private fun sayFailures() {
        val s = runner.state
        val unshown = s.apps.filter { (_, a) -> a.on && a.lastError.isNotEmpty() && !a.errorShown }
        if (unshown.isEmpty()) return
        lock.fail(unshown.entries.joinToString("\n") { (n, a) -> "eusafe couldn't protect $n ${whenWords(a.lastErrorAt)}: ${a.lastError}." } +
            "\nSettings › Protect has the details.")
        runner.update { st -> unshown.keys.fold(st) { acc, n -> acc.with(n) { it.copy(errorShown = true) } } }
    }

    /** Looks at what is installed and what each app offers (the page opening). Never prompts an app. */
    fun look() = scope.launch {
        val (inst, off) = withContext(Dispatchers.IO) {
            val i = runner.platform.installed()
            i to i.associate { a -> a.name to runner.platform.offers(a) }
        }
        installed = inst
        lookedInstalled = true
        offers = off
        withContext(Dispatchers.IO) {
            runner.update { st ->
                off.entries.fold(st) { acc, (n, o) -> if (o == null) acc else acc.with(n) { it.copy(offers = o) } }
            }
        }
        state = runner.state
    }

    /** True once [installed] has been read at least once (by [look] or [lookInstalled]). */
    var lookedInstalled by mutableStateOf(false); private set

    /**
     * Only what is installed here — no app asked what it offers, nothing written (home's and
     * the welcome's record card: they need to know whether eumeter is on this device, no more).
     */
    fun lookInstalled() = scope.launch {
        val i = withContext(Dispatchers.IO) { runCatching { runner.platform.installed() }.getOrDefault(emptyList()) }
        installed = i
        lookedInstalled = true
    }

    /** The page is left: what was listed is no longer New. */
    fun seen() = scope.launch(Dispatchers.IO) { runner.update { it.copy(seen = it.seen + installed.map { a -> a.name }) }; state = runner.state }

    fun canBackup(app: EuApps.App): Boolean? {
        val o = offers[app.name] ?: state.app(app.name).offers.takeIf { it.isNotEmpty() } ?: return null
        return "backup" in o
    }

    fun setOn(app: EuApps.App, on: Boolean) = scope.launch(Dispatchers.IO) {
        if (on && runner.keys() == null) {
            val k = try { openKeys?.export() } catch (e: IllegalStateException) { null }   // (wiped by a lock at this very moment)
                ?: run { lock.fail("Unlock eusafe to start protecting. Nothing was switched on."); return@launch }
            runner.platform.saveKeys(k)
        }
        runner.update { it.with(app.name) { a -> a.copy(on = on) }.copy(seen = it.seen + app.name) }
        state = runner.state
        if (on && state.hasDestination()) protectNow(app)
    }

    fun setFolder(ref: String, label: String) = scope.launch(Dispatchers.IO) {
        if (runner.platform.folderStore(ref) == null) { lock.fail("That folder can't be written. Backups still go where they went before; choose another."); return@launch }
        runner.update { it.copy(folderRef = ref, folderLabel = label) }; state = runner.state
    }

    fun clearFolder() = scope.launch(Dispatchers.IO) { runner.update { it.copy(folderRef = "", folderLabel = "") }; state = runner.state }

    fun setCarry(on: Boolean) = scope.launch(Dispatchers.IO) {
        runner.platform.setCarry(on)
        runner.update { it.copy(carry = on) }; state = runner.state
    }

    fun setKeep(k: Keep) = scope.launch(Dispatchers.IO) { runner.update { it.copy(keep = k) }; state = runner.state }

    fun protectNow(app: EuApps.App) = scope.launch(Dispatchers.IO) {
        if (running != null) return@launch
        running = app.name
        val ok = try { runner.protect(app) } finally { running = null }
        runner.update { it.with(app.name) { a -> a.copy(errorShown = true) } }
        state = runner.state
        if (ok) lock.notice = "${app.name} is protected." else lock.fail("${app.name} couldn't be protected: ${state.app(app.name).lastError}.")
    }

    // ---- restoring ----------------------------------------------------------

    class Found(val store: BackupStore, val versions: List<BackupVersion>, val problems: List<String>)

    var found by mutableStateOf<Map<String, Found>>(emptyMap()); private set
    var restoring by mutableStateOf(false); private set

    /** Lists what each source holds (needs the open vault: the words' keys). */
    fun findBackups() = scope.launch(Dispatchers.IO) {
        val k = openKeys ?: run { lock.fail("Unlock eusafe to restore."); return@launch }
        val out = LinkedHashMap<String, Found>()
        looked = false
        for (store in runner.sources()) {
            for (app in runCatching { runner.apps(k, store) }.getOrDefault(emptyList())) {
                val l = runCatching { runner.versions(k, store, app) }.getOrNull() ?: continue
                val prev = out[app]
                if (prev == null || prev.versions.size < l.versions.size) out[app] = Found(store, l.versions, l.problems)
            }
        }
        found = out
        looked = true
    }

    /** False while [findBackups] is still looking: "none found" is only said once it has looked. */
    var looked by mutableStateOf(false); private set

    fun restore(v: BackupVersion, store: BackupStore, folderRef: String?) = scope.launch(Dispatchers.IO) {
        val k = openKeys ?: run { lock.fail("Unlock eusafe to restore."); return@launch }
        restoring = true
        try {
            val sink = folderRef?.let { runner.platform.emptyFolder(it) ?: throw java.io.IOException("that folder isn't empty, or can't be written. Choose a new, empty one") }
            lock.notice = runner.restore(k, store, v, sink)
        } catch (e: Exception) { lock.fail("Not restored: ${e.message ?: e.javaClass.simpleName}.") }
        finally { restoring = false }
    }

    companion object {
        fun whenWords(t: Long): String {
            if (t <= 0) return "never"
            val day = 86_400_000L
            val now = System.currentTimeMillis()
            val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(t))
            return when {
                java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).toLocalDate() ==
                    java.time.LocalDate.now() -> com.eumeter.look.EuClock.time(time, "today")
                now - t < 7 * day -> com.eumeter.look.EuClock.fullDate(t, time)
                else -> com.eumeter.look.EuClock.fullDate(t)
            }
        }

        fun sizeWords(b: Long): String = when {
            b >= 1L shl 30 -> "%.1f GB".format(b / 1073741824.0)
            b >= 1L shl 20 -> "%.1f MB".format(b / 1048576.0)
            else -> "${(b + 1023) / 1024} KB"
        }
    }
}

/**
 * eusafe › Protect: the family apps on this device, a switch each, all off
 * until the person turns one on. A newly installed app leads the list as
 * "New: not protected yet". eusafe never prompts another app.
 */
@Composable
fun ProtectPage(model: LockModel, back: () -> Unit, restore: () -> Unit) {
    val pm = model.protect ?: return
    val p = model.platform
    LaunchedEffect(Unit) { pm.look() }
    val s = pm.state
    Page("Protect", onBack = { pm.seen(); back() }) {
        Hint("Backups of your other eu apps on this ${p.deviceWord} (eumeter, eumessages, euweather), locked so that only your 24 words open them. A lost ${p.deviceWord}, a bad sync " +
            "or a mistaken delete can then be undone anywhere, with the words. Nothing about how the apps work changes.")
        if (model.record?.wordsKept == false) Warning("Your recovery words aren't written down yet. Without them these backups can't be opened anywhere but here: write them down first (home, or Settings › Recovery).")

        Section("Where backups go")
        val ref = s.folderRef
        if (ref.isNotEmpty()) Hint("${s.folderLabel}, in its backups folder.")
        p.FolderButton(if (ref.isEmpty()) "Choose a folder (a USB stick, a second cloud)" else "Choose another folder", ref, weighty = false) { r, l -> pm.setFolder(r, l) }
        if (ref.isNotEmpty()) TextButton(onClick = { pm.clearFolder() }) { Label("Stop using ${s.folderLabel}") }
        SwitchRow("Carry with eusync", s.carry, detail = "Into ${pm.runner.platform.carryWhere}, which eusync takes to your other devices. eusync carries them locked and can't open them.") { pm.setCarry(it) }
        if (!s.hasDestination()) Warning("Choose where backups go first (a folder above, or eusync). Until then nothing is protected.")

        Section("Apps")
        val rows = ProtectRunner.rowsFor(pm.installed, s)
        if (rows.isEmpty()) Hint("Looking at what's installed…")
        val newOnes = s.newOnes(pm.installed.map { it.name }).toSet()
        for (app in rows) AppRow(pm, app, isNew = app.name in newOnes, s)

        Section("Versions kept")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (k in ProtectRunner.KEEP_CHOICES) FilterChip(selected = s.keep == k, onClick = { pm.setKeep(k) }, label = { Label(keepWords(k)) })
        }
        Hint("Each day's newest backup for ${s.keep.daily} days, each week's for ${s.keep.weekly} weeks, each month's for ${s.keep.monthly} months. " +
            "Only the pieces that changed are stored again.")

        HorizontalDivider()
        NavRow("Restore", "Bring an app's data back from a backup") { restore() }
        Fold("What this protects against", "And what it doesn't") {
            Hint("Protects: losing a ${p.deviceWord}, a damaged folder, a bad sync or delete, someone reading the backup folder or the cloud it is in. " +
                "Doesn't: someone who has your 24 words, or a program already running as you on this ${p.deviceWord}. " +
                "To make backups while eusafe is locked, this ${p.deviceWord} keeps the backup key in eusafe's own storage; it opens backups only, never your vault. " +
                "Losing the 24 words loses the backups.")
            Hint("Your record itself stays as plain files where it lives: on this ${p.deviceWord} and wherever eusync takes it. " +
                "Sealing it in place is designed and tested but not switched on in any app yet. Until it is, keep truly sensitive things out of the record.")
        }
    }
}

@Composable
private fun AppRow(pm: ProtectModel, app: EuApps.App, isNew: Boolean, s: ProtectState) {
    val a = s.app(app.name)
    val can = pm.canBackup(app)
    val detail = when {
        can == false -> "Can't be protected yet."
        can == null && !a.on -> "Start ${app.name} once so eusafe can see what it offers."
        isNew && !a.on -> "New: not protected yet."
        !a.on -> "Not protected."
        pm.running == app.name -> "Protecting now…"
        a.lastError.isNotEmpty() && a.lastErrorAt >= a.lastOk -> "Failed ${ProtectModel.whenWords(a.lastErrorAt)}: ${a.lastError}" +
            (if (a.lastOk > 0) ". Last protected ${ProtectModel.whenWords(a.lastOk)}" else "")
        a.lastOk > 0 -> "Last protected ${ProtectModel.whenWords(a.lastOk)} · ${a.lastWhere} · ${ProtectModel.sizeWords(a.lastSize)}" +
            (if (a.lastError.isNotEmpty()) " (${a.lastError})" else "")
        else -> "On; the first backup runs next."
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SwitchRow(app.name, a.on, detail = detail, enabled = can == true || a.on) { pm.setOn(app, it) }
        if (a.on && can == true && s.hasDestination()) TextButton(onClick = { pm.protectNow(app) }, enabled = pm.running == null) { Label("Protect now") }
    }
}

private fun keepWords(k: Keep) = "${k.daily} d · ${k.weekly} w · ${k.monthly} m"

/**
 * Restore: choose an app and a version from the backups eusafe can reach
 * (the chosen folder and eusync's). eumeter's record comes back into a NEW,
 * empty folder the person chooses, never over the live record; every other
 * app is handed its backup through its family door and writes its own data.
 */
@Composable
fun RestorePage(model: LockModel, back: () -> Unit) {
    val pm = model.protect ?: return
    val p = model.platform
    LaunchedEffect(Unit) { pm.findBackups() }
    var app by remember { mutableStateOf<String?>(null) }
    var chosen by remember { mutableStateOf<BackupVersion?>(null) }
    Page("Restore", onBack = { if (chosen != null) chosen = null else if (app != null) app = null else back() }) {
        val f = pm.found
        val open = app?.let { f[it] }
        when {
            open == null -> {
                Hint("Backups eusafe can reach on this ${p.deviceWord}: in the folder chosen under Protect, and those eusync has brought.")
                if (!pm.looked) Hint("Looking…")
                else if (f.isEmpty()) {
                    Hint("None found. On a new ${p.deviceWord}, choose the same backups folder under Protect, or let eusync bring them; then come back here.")
                    FilledTonalButton(onClick = back) { Label("Back to Protect") }
                }
                for ((name, fo) in f) NavRow(name, "${counted(fo.versions.size, "version", "versions")}, newest ${ProtectModel.whenWords(fo.versions.firstOrNull()?.created ?: 0)}") { app = name }
            }
            chosen == null -> {
                Text(app!!, style = MaterialTheme.typography.titleMedium)
                open.problems.forEach { Warning(it) }
                if (open.versions.isEmpty()) Hint("No version of it can be read here.")
                // Each version is a row that leads on, with the arrow that says so (it was bare text that happened to be tappable).
                for (v in open.versions) NavRow(com.eumeter.look.EuClock.fullDate(v.created, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(v.created))),
                    "${v.deviceName.ifEmpty { v.device }} · ${ProtectModel.sizeWords(v.size)}") { chosen = v }
            }
            else -> {
                val v = chosen!!
                SelectionContainer { Text("${v.app}, ${com.eumeter.look.EuClock.fullDate(v.created, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(v.created)))}", style = MaterialTheme.typography.titleMedium) }
                if (v.app == EuApps.EUMETER.name) {
                    Hint("The record comes back into a NEW, empty folder, never over the one eumeter uses. Then, in eumeter, choose that folder to use it.")
                    p.FolderButton("Choose a new, empty folder and restore", "", weighty = true) { ref, _ -> pm.restore(v, open.store, ref) }
                } else {
                    Hint("${v.app} is handed this backup and puts it in place itself, the next time it starts. What it has now is set aside, not deleted.")
                    FilledTonalButton(onClick = { pm.restore(v, open.store, null) }, enabled = !pm.restoring) { Label("Restore ${v.app}") }
                }
                if (pm.restoring) Hint("Restoring…")
            }
        }
    }
}

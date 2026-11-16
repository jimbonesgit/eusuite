package com.eumeter.keys.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.keys.core.DeviceRecord
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.core.Phrase
import com.eumeter.keys.core.PhraseReader
import com.eumeter.keys.core.PhraseRepair
import com.eumeter.keys.core.VaultFolder
import com.eumeter.keys.core.VaultKeys
import com.eumeter.keys.core.VaultSession
import com.eumeter.keys.core.VaultState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * What the phone and the desktop each provide. Everything else — every
 * screen and every rule — is shared, so the two apps behave the same.
 */
interface LockPlatform {
    /** "phone" / "computer", for sentences. */
    val deviceWord: String
    /** How quick unlock is described: "fingerprint or screen lock" / "a passphrase for this computer". */
    val quickName: String
    /** True when quick unlock needs a typed secret (the desktop's passphrase). */
    val quickNeedsSecret: Boolean
    /** False when it can't be offered (a phone with no screen lock). */
    fun quickAvailable(): Boolean

    fun loadDevice(): DeviceRecord?
    fun saveDevice(record: DeviceRecord)
    /**
     * Forget this device: its record, its quick unlock and its private copy.
     * The synced folder is never touched.
     */
    fun forgetDevice()

    /** This device's private copy of the vault (app storage). */
    fun localFolder(): VaultFolder
    /**
     * Move a private copy left by an earlier vault out of the way (renamed,
     * never deleted) so a new or recovered vault starts clean.
     */
    fun setAsideLocal()
    /** The chosen synced folder's eulock/ folder, or null if it can't be reached now. */
    fun openFolder(ref: String): VaultFolder?

    /** Wrap the phrase's bytes for quick unlock; null if cancelled or impossible. */
    suspend fun enrolQuick(entropy: ByteArray, deviceId: String, secret: CharArray?): JSONObject?
    /** The phrase's bytes, or null (cancelled, wrong passphrase, key reset). */
    suspend fun unlockQuick(quick: JSONObject, deviceId: String, secret: CharArray?): ByteArray?
    fun dropQuick(quick: JSONObject?)

    /** Copy, marked sensitive where the system allows, cleared again after [CLEAR_SECONDS]. */
    fun copy(text: String, sensitive: Boolean)

    /** A button that lets the person choose a folder; [onPicked] gets a ref and a readable label. */
    @Composable fun FolderButton(text: String, onPicked: (ref: String, label: String) -> Unit)

    /** A button that lets the person choose one file; [onPicked] gets its name and a way to open it. */
    @Composable fun FileButton(text: String, onPicked: (name: String, open: () -> java.io.InputStream) -> Unit)

    /** Platform-only settings (the phone's autofill switch); nothing by default. */
    @Composable fun ExtraSettings(model: LockModel) {}

    companion object { const val CLEAR_SECONDS = 30 }
}

/**
 * eulock's state, shared by both apps. All vault work runs one call at a time
 * (a mutex) off the main thread; the screens only read the snapshot fields.
 */
class LockModel(
    val platform: LockPlatform,
    private val scope: CoroutineScope,
    /** Milliseconds that only go forward; the phone gives one the clock setting can't move. */
    private val clock: () -> Long = System::currentTimeMillis,
    private val hiddenGraceMs: Long = HIDDEN_GRACE_MS,
) {

    sealed interface Screen {
        data object Loading : Screen
        data object Welcome : Screen
        class NewPhrase(val phrase: Phrase) : Screen
        class Confirm(val phrase: Phrase) : Screen
        data object Recover : Screen
        class Folder(val phrase: Phrase) : Screen
        class Quick(val phrase: Phrase) : Screen
        data object Locked : Screen
        data object Open : Screen
    }

    var screen by mutableStateOf<Screen>(Screen.Loading); private set
    var record by mutableStateOf<DeviceRecord?>(null); private set
    var vault by mutableStateOf(VaultState.EMPTY); private set
    var folderStatus by mutableStateOf<VaultSession.FolderStatus>(VaultSession.FolderStatus.NotChosen); private set
    var pending by mutableStateOf(false); private set
    var readOnly by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    /** One line for the person; the screen clears it when shown. */
    var notice by mutableStateOf<String?>(null)

    private var session: VaultSession? = null
    private val mutex = Mutex()
    private var lastActive = clock()
    /** When it went out of sight; null while it is in sight. */
    private var hiddenAt: Long? = null

    val isOpen: Boolean get() = screen == Screen.Open

    fun start() {
        scope.launch {
            val r = withContext(Dispatchers.IO) { platform.loadDevice() }
            record = r
            screen = if (r == null) Screen.Welcome else Screen.Locked
        }
    }

    // ---- setting up -------------------------------------------------------

    fun beginNew() { screen = Screen.NewPhrase(Phrase.generate()) }
    fun writtenDown(p: Phrase) { screen = Screen.Confirm(p) }
    fun confirmed(p: Phrase) { screen = Screen.Folder(p) }
    fun beginNewFrom(p: Phrase) { screen = Screen.NewPhrase(p) }
    fun beginRecover() { screen = Screen.Recover }
    fun backToWelcome() {
        when (val s = screen) {
            is Screen.NewPhrase -> s.phrase.wipe()
            is Screen.Confirm -> s.phrase.wipe()
            is Screen.Folder -> s.phrase.wipe()
            else -> {}
        }
        screen = Screen.Welcome
    }

    /** For screens that need to wait on something (no vault work: that goes through [work]). */
    fun launch(block: suspend CoroutineScope.() -> Unit) = scope.launch(block = block)

    /** A new vault, or a recovered one: this device joins with a fresh device id. */
    fun establish(p: Phrase, folderRef: String, folderLabel: String) = work {
        if (platform.localFolder().vaultFiles().isNotEmpty()) platform.setAsideLocal()
        val deviceId = DeviceRecord.newDeviceId()
        val keys = VaultKeys.of(p)
        val folder = if (folderRef.isEmpty()) null else platform.openFolder(folderRef)
        if (folderRef.isNotEmpty() && folder == null) {
            keys.wipe(); notice = "That folder can't be reached. Choose it again."; return@work
        }
        val s = VaultSession(keys, deviceId, platform.localFolder(), folder)
        s.refresh()
        if (s.folderStatus is VaultSession.FolderStatus.OtherVault) {
            s.lock()
            notice = "That folder already holds a vault made with a different recovery phrase. " +
                "Nothing was changed there. Choose another folder, or recover that vault with its own phrase."
            return@work
        }
        val r = DeviceRecord(deviceId, keys.keyId, folderRef, folderLabel)
        platform.saveDevice(r)
        record = r
        adopt(s)
        screen = if (platform.quickAvailable()) Screen.Quick(p) else { p.wipe(); Screen.Open }
    }

    fun skipQuick(p: Phrase) { p.wipe(); screen = Screen.Open }

    fun enrolQuick(p: Phrase, secret: CharArray?) = work {
        val r = record ?: return@work
        val e = p.entropy()
        val quick = try { platform.enrolQuick(e, r.deviceId, secret) } finally { e.fill(0); secret?.fill(' ') }
        if (quick == null) { notice = "Quick unlock wasn't set up. You can turn it on later in Settings."; return@work }
        val updated = r.copy(quick = quick)
        platform.saveDevice(updated); record = updated
        if (screen is Screen.Quick) { p.wipe(); screen = Screen.Open }
        else notice = "Quick unlock is on."
    }

    // ---- recovering -----------------------------------------------------------

    /** What the words typed so far say, for the live feedback under the field. */
    fun readPhrase(text: String): PhraseReader.Reading = PhraseReader.read(text)

    /**
     * The phrase to use for [text], given the key ids the chosen folder holds:
     * exact, or repaired from one slip (the change is reported), or null.
     */
    fun phraseFor(text: String, keyIds: Set<String>): Pair<Phrase, String?>? {
        val r = PhraseReader.read(text)
        val exact = r.phrase
        if (exact != null && (keyIds.isEmpty() || VaultKeys.of(exact).keyId in keyIds)) return exact to null
        return when (val fix = PhraseRepair.repair(text, keyIds)) {
            is PhraseRepair.Result.Found -> fix.phrase to fix.change
            PhraseRepair.Result.NotFound -> null
        }
    }

    /** The key ids a folder's vault uses (its header and its lines). */
    suspend fun keyIdsIn(ref: String): Set<String> = withContext(Dispatchers.IO) {
        val f = platform.openFolder(ref) ?: return@withContext emptySet()
        runCatching {
            val ids = sortedSetOf<String>()
            com.eumeter.keys.core.Layout.parseHeader(f.readText(com.eumeter.keys.core.Layout.HEADER))?.keyId?.let { ids += it }
            for (n in f.vaultFiles()) f.readVault(n)?.lineSequence()?.forEach { l -> com.eumeter.keys.core.Seal.keyIdOf(l)?.let { ids += it } }
            ids
        }.getOrDefault(emptySet())
    }

    // ---- unlocking --------------------------------------------------------

    fun unlockQuick(secret: CharArray?) = work {
        val r = record ?: return@work
        val q = r.quick ?: return@work
        val e = try { platform.unlockQuick(q, r.deviceId, secret) } finally { secret?.fill(' ') }
        if (e == null) { notice = if (platform.quickNeedsSecret) "That passphrase didn't open it." else null; return@work }
        openWith(e)
    }

    fun unlockPhrase(text: String) = work {
        val r = record ?: return@work
        val found = phraseFor(text, setOf(r.keyId))
        if (found == null) { notice = "Those words don't open this vault."; return@work }
        val (p, change) = found
        if (change != null) notice = "Opened — one slip fixed: $change."
        val e = p.entropy(); p.wipe()
        openWith(e)
    }

    private suspend fun openWith(entropy: ByteArray) {
        val r = record ?: return
        val keys = try { VaultKeys.of(entropy) } finally { entropy.fill(0) }
        if (keys.keyId != r.keyId) { keys.wipe(); notice = "That opens a different vault."; return }
        val folder = r.folderRef.takeIf { it.isNotEmpty() }?.let { platform.openFolder(it) }
        val s = VaultSession(keys, r.deviceId, platform.localFolder(), folder)
        s.refresh()
        if (folder == null && r.folderRef.isNotEmpty()) {
            notice = "Your vault folder can't be reached right now; changes wait on this ${platform.deviceWord}."
        }
        adopt(s)
        screen = Screen.Open
        attention = null
        if (hiddenAt != null) armHidden()   // opened while out of sight: the grace still counts
        val waiting = whenOpened.toList(); whenOpened.clear()
        // Off the main thread: a waiting save takes the vault's lock, which the
        // unlock that called this still holds until the main thread is free.
        scope.launch(Dispatchers.IO) { waiting.forEach { runCatching(it) } }
    }

    // ---- the open vault -----------------------------------------------------

    fun refresh() = work { session?.let { it.refresh(); adopt(it) } }

    fun save(uid: String?, draft: EntryDraft, then: (String) -> Unit = {}) = work {
        val s = session ?: return@work
        val id = s.save(uid, draft)
        adopt(s)
        withContext(Dispatchers.Main) { then(id) }
    }

    // ---- bringing a vault in -------------------------------------------------

    /** What a chosen export holds, shown before anything is written. */
    var importPreview by mutableStateOf<com.eumeter.keys.core.Import.Batch?>(null); private set

    fun readImport(name: String, open: () -> java.io.InputStream) = work {
        importPreview = try { com.eumeter.keys.core.Import.read(name, open) } catch (e: Exception) {
            notice = "Couldn't read that file: ${e.message ?: e.javaClass.simpleName}."; null
        }
    }

    fun cancelImport() { importPreview = null }

    fun runImport() = work {
        val s = session ?: return@work
        val b = importPreview ?: return@work
        val r = s.importItems(b.items)
        adopt(s)
        importPreview = null
        notice = "From ${b.source}: ${r.added} new, ${r.updated} updated, ${r.unchanged} already here."
        importDone = true
    }

    /** Set after an import, so the screen keeps reminding to delete the plain-text export. */
    var importDone by mutableStateOf(false)

    fun delete(uid: String) = work { session?.let { it.delete(uid); adopt(it) } }
    fun undelete(uid: String) = work { session?.let { it.undelete(uid); adopt(it) } }
    fun restore(v: EntryVersion) = work { session?.let { it.restore(v); adopt(it) } }

    fun changeFolder(ref: String, label: String) = work {
        val r = record ?: return@work
        val old = session ?: return@work
        val folder = platform.openFolder(ref)
        if (folder == null) { notice = "That folder can't be reached."; return@work }
        // The same keys on the new folder: refresh copies every vault file this
        // device holds into it (its own, and others' that the folder lacks).
        val s = old.withFolder(folder)
        s.refresh()
        if (s.folderStatus is VaultSession.FolderStatus.OtherVault) {
            notice = "That folder holds a different vault. Nothing was changed there."; return@work
        }
        val updated = r.copy(folderRef = ref, folderLabel = label)
        platform.saveDevice(updated); record = updated
        session = s
        adopt(s)
        notice = "Your vault is now kept in $label."
    }

    fun setLockMinutes(m: Int) = work {
        val r = record ?: return@work
        val updated = r.copy(lockMinutes = m); platform.saveDevice(updated); record = updated
    }

    fun turnOffQuick() = work {
        val r = record ?: return@work
        platform.dropQuick(r.quick)
        val updated = r.copy(quick = null); platform.saveDevice(updated); record = updated
        notice = "Quick unlock is off. The recovery phrase opens eulock on this ${platform.deviceWord}."
    }

    /** Re-check quick unlock, then hand back the words to show; null if not confirmed. */
    suspend fun revealWords(secret: CharArray?): List<String>? {
        val r = record ?: return null
        val q = r.quick ?: return null
        val e = try { platform.unlockQuick(q, r.deviceId, secret) } finally { secret?.fill(' ') } ?: return null
        return try {
            if (VaultKeys.keyIdOf(e) != r.keyId) null else Phrase(e).let { p -> p.words().also { p.wipe() } }
        } finally { e.fill(0) }
    }

    /** The practice check: do these words open this vault? */
    fun checkWords(text: String): String {
        val r = record ?: return ""
        val exact = PhraseReader.read(text).phrase
        if (exact != null && VaultKeys.of(exact).keyId == r.keyId) return "Correct — these words open your vault."
        return when (val fix = PhraseRepair.repair(text, setOf(r.keyId))) {
            is PhraseRepair.Result.Found -> "Nearly: ${fix.change}. Correct what you wrote down."
            PhraseRepair.Result.NotFound -> "These words don't open this vault."
        }
    }

    /** Leave this device. Refused while changes haven't reached the folder. */
    fun forget() = work {
        if (pending || record?.folderRef.isNullOrEmpty() && vault.versionCount > 0) {
            notice = "Not yet: this ${platform.deviceWord} holds changes that aren't in your vault folder. " +
                "Choose a folder (Settings) first, or they would be lost."
            return@work
        }
        session?.lock(); session = null
        platform.dropQuick(record?.quick)
        platform.forgetDevice()
        record = null; vault = VaultState.EMPTY
        screen = Screen.Welcome
    }

    fun lock() {
        // At once, so nothing of the vault is drawn again; the keys are wiped
        // as soon as running vault work lets go.
        if (isOpen && record != null) { vault = VaultState.EMPTY; screen = Screen.Locked }
        importPreview = null
        scope.launch {
            mutex.withLock { session?.lock(); session = null }
            vault = VaultState.EMPTY; pending = false; importPreview = null
            if (record != null) screen = Screen.Locked
        }
    }

    // ---- other apps asking (the desktop's eubrowser bridge) -------------------

    /** Why eulock was brought forward ("eubrowser asks to fill … — unlock"); shown on the lock screen. */
    var attention by mutableStateOf<String?>(null)

    /** A browser asking to be allowed to fill; the screen answers [answer]. */
    class PairAsk(val name: String, val answer: kotlinx.coroutines.CompletableDeferred<Boolean>)
    var pairAsk by mutableStateOf<PairAsk?>(null)

    private val whenOpened = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    /** Run [f] the next time the vault is unlocked (a save that waited for it). */
    fun onNextOpen(f: () -> Unit) { whenOpened += f }

    /** The open vault, or null while locked. */
    fun openState(): VaultState? = if (isOpen && session != null) vault else null

    /** Save now and return the uid (null while locked) — for callers that need the answer. */
    suspend fun saveNow(uid: String?, draft: EntryDraft): String? = mutex.withLock {
        withContext(Dispatchers.IO) { session?.let { s -> s.save(uid, draft).also { adopt(s) } } }
    }

    // ---- locking by itself ------------------------------------------------

    fun touched() { lastActive = clock() }

    fun tick() {
        val minutes = record?.lockMinutes ?: 5
        if (isOpen && clock() - lastActive > minutes * 60_000L) lock()
    }

    private var hiddenJob: kotlinx.coroutines.Job? = null

    /**
     * Out of sight — by Back, Home or Recents alike: lock once the grace has
     * passed, even if it never comes back. Counted from the FIRST moment out
     * of sight; saying it again never starts the grace over.
     */
    fun hidden() {
        if (hiddenAt == null) hiddenAt = clock()
        armHidden()
    }

    private fun armHidden() {
        val at = hiddenAt ?: return
        hiddenJob?.cancel()
        hiddenJob = scope.launch {
            kotlinx.coroutines.delay((hiddenGraceMs - (clock() - at)).coerceAtLeast(0))
            if (hiddenAt != null && isOpen) lock()
        }
    }

    fun shown() {
        hiddenJob?.cancel(); hiddenJob = null
        val at = hiddenAt; hiddenAt = null
        // Also here: a sleeping phone runs no timers, so the one above may not have had its turn.
        if (at != null && isOpen && clock() - at > hiddenGraceMs) lock()
        touched()
    }

    /**
     * The window is gone but the app lives on (the phone's Back key ends the
     * screen, not the process). An open vault stays open for its grace — the
     * timer [hidden] started keeps running — so coming straight back needs no
     * unlock. A set-up left half-way doesn't wait in memory: its words are
     * wiped and it starts again, as it always did.
     */
    fun windowGone() {
        when (val s = screen) {
            is Screen.NewPhrase -> s.phrase.wipe()
            is Screen.Confirm -> s.phrase.wipe()
            is Screen.Folder -> s.phrase.wipe()
            is Screen.Quick -> { s.phrase.wipe(); lock() }   // the vault exists by now: locked, not open unseen
            else -> {}
        }
        if (screen != Screen.Open && screen != Screen.Loading) screen = if (record == null) Screen.Welcome else Screen.Locked
    }

    /** The app is closing: wipe the keys now, without waiting for running work. */
    fun closeNow() { session?.lock(); session = null; vault = VaultState.EMPTY; importPreview = null }

    // ---- plumbing -------------------------------------------------------------

    private fun adopt(s: VaultSession) {
        session = s
        vault = s.state
        folderStatus = s.folderStatus
        pending = s.pending
        readOnly = s.readOnly
    }

    private fun work(block: suspend () -> Unit) {
        scope.launch {
            mutex.withLock {
                busy = true
                try {
                    withContext(Dispatchers.IO) { block() }
                } catch (e: Exception) {
                    // Said plainly: a failed save means the change was NOT saved
                    // (the editor stays open with it); stored entries are untouched.
                    notice = "That didn't work: ${e.message ?: e.javaClass.simpleName}. Anything not yet saved is still on screen."
                } finally {
                    busy = false
                }
            }
        }
    }

    companion object { const val HIDDEN_GRACE_MS = 30_000L }
}

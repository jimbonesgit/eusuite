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
    /** How quick unlock is described: "fingerprint" / "a passphrase for this computer". */
    val quickName: String
    /** The Settings switch: "Unlock with fingerprint" / "Unlock with a passphrase". */
    val quickSwitchLabel: String
    /**
     * Whether quick unlock may SHOW the recovery phrase again. Not on the
     * phone: a fingerprint opens the vault, but the words are shown once, at
     * set-up, and after that only typed.
     */
    val quickRevealsPhrase: Boolean
    /** One sentence about quick unlock on this device that the person should know before choosing; may be empty. */
    val quickNote: String get() = ""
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
    /**
     * False once the device itself has thrown the wrapping key away (the
     * phone does when a fingerprint is added or the screen lock removed):
     * quick unlock is then switched off and the words open the vault.
     */
    fun quickUsable(quick: JSONObject): Boolean = true

    /**
     * Copy. A [sensitive] copy is marked so where the system allows and is
     * cleared again after [clearSeconds] if the clipboard still holds it.
     */
    fun copy(text: String, sensitive: Boolean, clearSeconds: Int)

    /**
     * A button that lets the person choose a folder, opening at [startAt] (a
     * ref this platform gave before) where it can; [onPicked] gets a ref and
     * a readable label. [weighty]: choosing is all that is left before a
     * whole vault moves, so the button is filled (docs/FAMILY_UI.md §10).
     */
    @Composable fun FolderButton(text: String, startAt: String, weighty: Boolean = false, onPicked: (ref: String, label: String) -> Unit)

    /**
     * A way to read a QR code (a one-time-code key), or null where this
     * device has none: calling the result starts a scan, and [onScanned] gets
     * the code's text. Text may also arrive later through [LockModel.offerCode]
     * (the phone's own scanner hands the link back that way).
     */
    @Composable fun codeScanner(onScanned: (String) -> Unit): (() -> Unit)? = null

    /** A button that lets the person choose one file; [onPicked] gets its name and a way to open it. */
    @Composable fun FileButton(text: String, onPicked: (name: String, open: () -> java.io.InputStream) -> Unit)

    /**
     * What on this device uses eulock (the phone's filling in other apps, the
     * desktop's eubrowser bridge), for the Family page; nothing by default.
     */
    @Composable fun ExtraSettings(model: LockModel) {}

    /** Where passwords get filled in on this device, for the welcome page's sentence. */
    val fillWhere: String get() = "apps and the browser"

    /** eulock › Protect on this device (sealed backups of the family's apps); null where it isn't built. */
    val protect: ProtectPlatform? get() = null

    companion object { const val CLEAR_SECONDS = DeviceRecord.DEFAULT_CLIP_SECONDS }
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
    /**
     * Whether this model may offer quick unlock after an unlock with the
     * words. Not the one behind autofill's sheet: that is no place for it.
     */
    private val offersQuick: Boolean = true,
) {

    sealed interface Screen {
        data object Loading : Screen
        data object Welcome : Screen
        /** Why there are words, before any are shown. */
        data object Intro : Screen
        class NewPhrase(val phrase: Phrase) : Screen
        class Confirm(val phrase: Phrase) : Screen
        data object Recover : Screen
        class Folder(val phrase: Phrase) : Screen
        /** [settingUp]: the last step of set-up, not the later offer after an unlock with the words. */
        class Quick(val phrase: Phrase, val settingUp: Boolean = false) : Screen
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

    @Volatile private var session: VaultSession? = null
    private val mutex = Mutex()
    private var lastActive = clock()
    /** When it went out of sight; null while it is in sight. */
    private var hiddenAt: Long? = null

    val isOpen: Boolean get() = screen == Screen.Open

    /** Sealed backups (eulock › Protect); null where the platform has none. */
    val protect: ProtectModel? = platform.protect?.let { ProtectModel(this, ProtectRunner(it, clock = System::currentTimeMillis), scope) }

    fun start() {
        scope.launch {
            val r = withContext(Dispatchers.IO) { platform.loadDevice()?.let(::withoutDeadQuick) }
            record = r
            screen = if (r == null) Screen.Welcome else Screen.Locked
            // backups that are due run now, vault locked or not; a failure since last time is said once
            if (r != null) protect?.started(r.deviceId)
        }
    }

    // ---- setting up -------------------------------------------------------

    /**
     * The door the first run was started from ([EntryVersion.KIND_LOGIN] or
     * [EntryVersion.KIND_NOTE]), so that set-up ends where the person meant to
     * go: adding that thing. Taken once by the open vault; null otherwise.
     */
    private var startDoor: String? = null
    fun takeStartDoor(): String? = startDoor.also { startDoor = null }

    /** A door on the welcome page: first why there are words, then the words. */
    fun begin(door: String?) { startDoor = door; screen = Screen.Intro }
    /** How many steps set-up has on this device (the last, quick unlock, only where it can be offered). */
    val setupSteps: Int get() = if (platform.quickAvailable()) 5 else 4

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
        startDoor = null
        screen = Screen.Welcome
    }

    /** For screens that need to wait on something (no vault work: that goes through [work]). */
    fun launch(block: suspend CoroutineScope.() -> Unit) = scope.launch(block = block)

    /** A new vault, or a recovered one: this device joins with a fresh device id. */
    fun establish(p: Phrase, folderRef: String, folderLabel: String) = work {
        if (platform.localFolder().vaultFiles().isNotEmpty()) platform.setAsideLocal()
        parked = null
        val deviceId = DeviceRecord.newDeviceId()
        val keys = VaultKeys.of(p)
        protect?.opened(com.eumeter.keys.core.protect.ProtectKeys.of(p))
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
        val offer = platform.quickAvailable()
        val r = DeviceRecord(deviceId, keys.keyId, folderRef, folderLabel, quickOffered = offer)
        platform.saveDevice(r)
        record = r
        protect?.started(deviceId)
        adopt(s)
        confirmedAt = clock()
        screen = if (offer) Screen.Quick(p, settingUp = true) else { p.wipe(); Screen.Open }
    }

    fun skipQuick(p: Phrase) { p.wipe(); screen = Screen.Open }

    fun enrolQuick(p: Phrase, secret: CharArray?) = work {
        val r = record ?: return@work
        val e = p.entropy()
        val quick = try { platform.enrolQuick(e, r.deviceId, secret) } finally { e.fill(0); secret?.fill(' ') }
        if (quick == null) {
            if (screen !is Screen.Quick) p.wipe()
            notice = "${platform.quickSwitchLabel} wasn't turned on. You can turn it on later in Settings › This ${platform.deviceWord}."; return@work
        }
        val updated = (record ?: r).copy(quick = quick, quickOffered = true)
        platform.saveDevice(updated); record = updated
        confirmedAt = clock()
        if (screen is Screen.Quick) { p.wipe(); screen = Screen.Open }
        else { p.wipe(); notice = "${platform.quickSwitchLabel} is on." }
    }

    /**
     * A record whose quick unlock the device has thrown away, with it switched
     * off — and offered again after the next unlock with the words.
     */
    private fun withoutDeadQuick(r: DeviceRecord): DeviceRecord {
        val q = r.quick ?: return r
        if (platform.quickUsable(q)) return r
        platform.dropQuick(q)
        val updated = r.copy(quick = null, quickOffered = false)
        platform.saveDevice(updated)
        notice = "This ${platform.deviceWord} reset ${platform.quickName} unlock (a fingerprint was added, or the screen lock changed). " +
            "Open with the 24 words; eulock will offer it again."
        return updated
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
        val r = record?.let(::withoutDeadQuick)?.also { record = it } ?: return@work
        val q = r.quick ?: run { secret?.fill(' '); return@work }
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
        openWith(p.entropy(), p)
    }

    /** [typed]: the phrase when it was typed for this unlock; wiped here, or handed to the offer screen. */
    private suspend fun openWith(entropy: ByteArray, typed: Phrase? = null) {
        val r = record ?: run { entropy.fill(0); typed?.wipe(); return }
        // the backup keys, from the same words, held while open (Protect keeps them on the device only once switched on)
        val pk = if (protect != null && VaultKeys.keyIdOf(entropy) == r.keyId) com.eumeter.keys.core.protect.ProtectKeys.of(entropy) else null
        val keys = try { VaultKeys.of(entropy) } finally { entropy.fill(0) }
        pk?.let { protect?.opened(it) }
        if (keys.keyId != r.keyId) { keys.wipe(); typed?.wipe(); notice = "That opens a different vault."; return }
        val folder = r.folderRef.takeIf { it.isNotEmpty() }?.let { platform.openFolder(it) }
        val s = VaultSession(keys, r.deviceId, platform.localFolder(), folder)
        s.refresh()
        if (folder == null && r.folderRef.isNotEmpty()) {
            notice = "Your vault folder can't be reached right now; changes wait on this ${platform.deviceWord}."
        }
        adopt(s)
        confirmedAt = clock()
        // The one unasked offer of quick unlock: right after the words were
        // typed here for the first time, while they are in hand. Accepted or
        // not, it is never offered by itself again (Settings has the switch).
        if (typed != null && offersQuick && r.quick == null && !r.quickOffered && !platform.quickNeedsSecret && platform.quickAvailable()) {
            val updated = r.copy(quickOffered = true)
            platform.saveDevice(updated); record = updated
            screen = Screen.Quick(typed)
        } else {
            typed?.wipe()
            screen = Screen.Open
        }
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

    /** How long a copied secret stays on the clipboard; one of [DeviceRecord.CLIP_CHOICES]. */
    fun setClipSeconds(s: Int) = work {
        val r = record ?: return@work
        if (s !in DeviceRecord.CLIP_CHOICES) return@work
        val updated = r.copy(clipSeconds = s); platform.saveDevice(updated); record = updated
    }

    /**
     * An entry was opened here: home leads with what is used. Kept on this
     * device only, as random ids — it says nothing without the vault.
     */
    fun used(uid: String) {
        val r = record ?: return
        if (r.recent.firstOrNull() == uid) return
        work {
            val now = record ?: return@work
            val updated = now.copy(recent = (listOf(uid) + (now.recent - uid)).take(DeviceRecord.RECENT_KEPT))
            platform.saveDevice(updated); record = updated
        }
    }

    /**
     * Entries as home shows them: the ones opened here most recently first,
     * then the most recently changed. Never by name.
     */
    fun byUse(entries: List<com.eumeter.keys.core.EntryHistory>): List<com.eumeter.keys.core.EntryHistory> {
        val rank = record?.recent.orEmpty().withIndex().associate { (i, uid) -> uid to i }
        return entries.sortedWith(compareBy<com.eumeter.keys.core.EntryHistory> { rank[it.uid] ?: Int.MAX_VALUE }.thenByDescending { it.current.at })
    }

    /** Switching quick unlock off takes the 24 words, as switching it on does. */
    fun turnOffQuick(words: String) = work {
        val r = record ?: return@work
        val p = phraseFor(words, setOf(r.keyId))?.first
        if (p == null) { notice = "Those words don't open this vault. Nothing was changed."; return@work }
        p.wipe()
        platform.dropQuick(r.quick)
        val updated = r.copy(quick = null, quickOffered = true); platform.saveDevice(updated); record = updated
        confirmedAt = null
        notice = "${platform.quickSwitchLabel} is off. The recovery phrase opens eulock on this ${platform.deviceWord}."
    }

    /** Switching quick unlock on from Settings: the 24 words, then the platform's ceremony. */
    fun turnOnQuick(words: String, secret: CharArray?) {
        val r = record
        val p = r?.let { phraseFor(words, setOf(it.keyId))?.first }
        if (p == null) { secret?.fill(' '); notice = "Those words don't open this vault. Nothing was changed."; return }
        enrolQuick(p, secret)
    }

    // ---- secrets on show --------------------------------------------------------

    /** When quick unlock (or the words) was last given; null while locked. */
    private var confirmedAt: Long? = null

    /**
     * Before a password is shown or copied: where a fingerprint opens the
     * vault, a fingerprint is asked again unless one was given in the last
     * [CONFIRM_MS]. It is a real check — the wrapped phrase must come back
     * out of the keystore and be this vault's. Where the vault is opened by
     * typing (the words, the desktop's passphrase), being open is the answer.
     */
    suspend fun confirmSecret(): Boolean {
        val r = record ?: return false
        if (!isOpen) return false
        val q = r.quick
        if (q == null || platform.quickNeedsSecret) return true
        confirmedAt?.let { if (clock() - it in 0..CONFIRM_MS) return true }
        val e = platform.unlockQuick(q, r.deviceId, null) ?: return false
        val ok = try { VaultKeys.keyIdOf(e) == r.keyId } finally { e.fill(0) }
        if (ok && isOpen) confirmedAt = clock()
        return ok && isOpen
    }

    /** Copy [text]; a secret one is cleared again, which is said once on each device. */
    fun copy(text: String, sensitive: Boolean, what: String = "Copied") {
        val r = record
        val seconds = r?.clipSeconds ?: LockPlatform.CLEAR_SECONDS
        platform.copy(text, sensitive, seconds)
        if (sensitive && r != null && !r.clipTold) {
            notice = "$what. eulock clears it from the clipboard after ${clipWords(seconds)}."
            work { (record ?: r).copy(clipTold = true).let { platform.saveDevice(it); record = it } }
        } else notice = "$what."
    }

    // ---- a one-time-code key from a QR code -------------------------------------

    /** A scanned key waiting for the person to say where it goes; memory only. */
    var scannedCode by mutableStateOf<com.eumeter.keys.core.OtpScan.Result.Key?>(null)

    /** What a scan (ours, or a link another app handed over) read. */
    fun offerCode(text: String) {
        when (val r = com.eumeter.keys.core.OtpScan.read(text)) {
            is com.eumeter.keys.core.OtpScan.Result.Key -> scannedCode = r
            is com.eumeter.keys.core.OtpScan.Result.No -> notice = r.why
        }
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
        if (exact != null && VaultKeys.of(exact).keyId == r.keyId) return "Correct. These words open your vault."
        return when (val fix = PhraseRepair.repair(text, setOf(r.keyId))) {
            is PhraseRepair.Result.Found -> "Nearly: ${fix.change}. Correct what you wrote down."
            PhraseRepair.Result.NotFound -> "These words don't open this vault."
        }
    }

    /** Leave this device. Refused while changes haven't reached the folder. */
    fun forget() = work {
        if (pending || record?.folderRef.isNullOrEmpty() && vault.versionCount > 0) {
            notice = "Not yet: this ${platform.deviceWord} holds changes that aren't in your vault folder. " +
                "Choose a folder first (Settings › Recovery), or they would be lost."
            return@work
        }
        session?.lock(); session = null
        platform.dropQuick(record?.quick)
        protect?.forget()
        editor = null; parked = null
        platform.forgetDevice()
        record = null; vault = VaultState.EMPTY
        screen = Screen.Welcome
    }

    fun lock() {
        // An editor with unsaved changes is sealed first, while the keys are still here.
        park()
        // At once, so nothing of the vault is drawn again; the keys are wiped
        // as soon as running vault work lets go.
        if (isOpen && record != null) { vault = VaultState.EMPTY; screen = Screen.Locked }
        importPreview = null
        confirmedAt = null
        protect?.locked()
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
        protect?.tick()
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
        // Sealed to disk now too: Android may end the process while it is out of sight.
        park()
        if (hiddenAt == null) hiddenAt = clock()
        armHidden()
    }

    /** The grace of the absence now beginning; back to [hiddenGraceMs] once it is over. */
    private var graceMs = hiddenGraceMs

    /**
     * eulock itself is sending the person out for something it waits on (the
     * camera for a QR code, the folder or file chooser): this one absence may
     * last [ms] before it locks. Without it the 30 s grace locked the vault
     * mid-errand and the answer came back to a screen that was gone.
     */
    fun expectBack(ms: Long = ERRAND_MS) { if (hiddenAt == null) graceMs = maxOf(hiddenGraceMs, ms) }

    private fun armHidden() {
        val at = hiddenAt ?: return
        hiddenJob?.cancel()
        hiddenJob = scope.launch {
            kotlinx.coroutines.delay((graceMs - (clock() - at)).coerceAtLeast(0))
            if (hiddenAt != null && isOpen) lock()
        }
    }

    fun shown() {
        hiddenJob?.cancel(); hiddenJob = null
        // Back to a live editor: it holds the text, the copy put away is stale.
        if (editor != null && isOpen) dropParked()
        val at = hiddenAt; hiddenAt = null
        val grace = graceMs; graceMs = hiddenGraceMs
        // Also here: a sleeping phone runs no timers, so the one above may not have had its turn.
        if (at != null && isOpen && clock() - at > grace) lock()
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
        if (screen != Screen.Open) startDoor = null
        if (screen != Screen.Open && screen != Screen.Loading) screen = if (record == null) Screen.Welcome else Screen.Locked
    }

    /** The app is closing: wipe the keys now, without waiting for running work. */
    fun closeNow() { park(); protect?.locked(); session?.lock(); session = null; vault = VaultState.EMPTY; importPreview = null; confirmedAt = null; scannedCode = null }

    // ---- an unsaved editor, kept through a lock ---------------------------------

    /** What the editor on screen holds: its entry (null = new) and its text as typed. */
    class EditorNow(val uid: String?, val draft: EntryDraft)

    /** The editor on screen; it answers null when nothing was changed (nothing to keep). */
    private var editor: (() -> EditorNow?)? = null
    /** The sealed line of an editor put away (also in the private copy, [Layout.DRAFT]); null when none. */
    @Volatile private var parked: String? = null

    /** The editor is on screen; [now] reads it. */
    fun editorOpened(now: () -> EditorNow?) { editor = now }

    /**
     * The editor left the screen without being closed (the vault locked, the
     * window went): put it away if it can still be sealed.
     */
    fun editorGone(now: () -> EditorNow?) { if (editor === now) { park(); editor = null } }

    /** The person closed the editor (saved, or left it): nothing of it is kept. */
    fun editorClosed() { editor = null; dropParked() }

    /**
     * Seal the editor's unsaved text with the vault's key, exactly as an entry
     * is, and keep the sealed line in memory and in this device's private copy.
     * Only while the vault is open: after the keys are wiped nothing can be
     * sealed, and an earlier sealed copy is kept as it is. Plain text is never
     * written anywhere.
     */
    private fun park() {
        val read = editor ?: return
        val s = session ?: return
        val now = runCatching { read() }.getOrNull()
        if (now == null) { dropParked(); return }
        val line = runCatching { s.sealDraft(com.eumeter.keys.core.ParkedEditor(now.uid, now.draft, clock())) }.getOrNull() ?: return
        parked = line
        runCatching { platform.localFolder().writeText(com.eumeter.keys.core.Layout.DRAFT, line) }
    }

    private fun dropParked() {
        val had = parked != null
        parked = null
        if (had || record != null) runCatching { platform.localFolder().deleteText(com.eumeter.keys.core.Layout.DRAFT) }
    }

    /**
     * The editor put away before the vault locked (in this process, or before
     * Android ended it), opened with the vault's key; taken once. Null when
     * there is none, or it isn't this vault's.
     */
    fun takeParked(): com.eumeter.keys.core.ParkedEditor? {
        val s = session ?: return null
        val line = parked ?: runCatching { platform.localFolder().readText(com.eumeter.keys.core.Layout.DRAFT) }.getOrNull()
        dropParked()
        if (line.isNullOrBlank()) return null
        return runCatching { s.openDraft(line) }.getOrNull()
    }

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

    companion object {
        const val HIDDEN_GRACE_MS = 30_000L
        /** How long one fingerprint stands for showing and copying passwords. */
        const val CONFIRM_MS = 30_000L
        /** How long an errand eulock itself started (camera, chooser) may take. */
        const val ERRAND_MS = 120_000L

        /** "45 s", "2 min": a clearing time as it is said. */
        fun clipWords(seconds: Int): String = if (seconds % 60 == 0) "${seconds / 60} min" else "$seconds s"
    }
}

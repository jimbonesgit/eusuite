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
/** [idleMs]: since anyone last touched the device (null: not known); [screenLocked]: its own lock screen is up; [sleptAt]: when it last woke, by eusafe's clock (0: not seen). */
class DeviceUse(val idleMs: Long?, val screenLocked: Boolean = false, val sleptAt: Long = 0)

interface LockPlatform {
    /** "phone" / "computer", for sentences. */
    val deviceWord: String
    /** How quick unlock is described: "fingerprint" / "a passphrase for this computer". */
    val quickName: String
    /** The Settings switch: "Unlock with fingerprint" / "Unlock with a passphrase". */
    val quickSwitchLabel: String
    /** One sentence about quick unlock on this device that the person should know before choosing; may be empty. */
    val quickNote: String get() = ""
    /** True when quick unlock needs a typed secret (the desktop's passphrase). */
    val quickNeedsSecret: Boolean
    /** False when it can't be offered (a phone with no screen lock). */
    fun quickAvailable(): Boolean

    /**
     * A PIN or passphrase for eusafe, typed, BESIDE quick unlock (2026-11-22,
     * Jim: "fingerprint is easiest, phone pin/password fine for most cases").
     * The phone: its fingerprint can't be typed, and a phone may have no
     * reader at all. Not the desktop, whose quick unlock is a typed passphrase
     * already.
     */
    val offersPin: Boolean get() = false
    /** The fewest characters a PIN or passphrase typed on this device may have. */
    val typedMin: Int get() = 8

    /**
     * Wrap the phrase's bytes with a typed PIN or passphrase: the desktop's own
     * wrap ([PassphraseWrap]) — same stretching, same cipher — which a platform
     * may seal once more with a key the device holds. Null if it can't be done.
     */
    suspend fun wrapPin(entropy: ByteArray, deviceId: String, secret: CharArray): JSONObject? =
        withContext(Dispatchers.Default) { com.eumeter.keys.core.PassphraseWrap.wrap(entropy, secret, deviceId) }
    /** The phrase's bytes, or null for a wrong PIN or passphrase. */
    suspend fun unwrapPin(pin: JSONObject, deviceId: String, secret: CharArray): ByteArray? =
        withContext(Dispatchers.Default) { com.eumeter.keys.core.PassphraseWrap.unwrap(pin, secret, deviceId) }
    fun dropPin(pin: JSONObject?) {}
    /**
     * True when the wrap a typed secret opens here ([typed]: the desktop's passphrase wrap, the phone's PIN wrap)
     * was stretched by less than eusafe writes now (PBKDF2 until 2026-12-15, or Argon2id at a lower cost). It
     * still opens; the next right try makes it again while the secret is in hand ([LockModel]'s typed try).
     */
    fun typedStale(typed: JSONObject): Boolean = com.eumeter.keys.core.PassphraseWrap.stale(typed)
    /** False once the device has lost the key it sealed the PIN's wrap with: no PIN can open it any more. */
    fun pinUsable(pin: JSONObject): Boolean = true

    /**
     * WHAT THE DEVICE ITSELF SAYS ABOUT BEING USED (2026-12-20): a computer counts the time since anyone touched it at
     * all, its screen locks, it sleeps. Null where it cannot be known: eusafe then counts its own use alone, as before.
     */
    fun deviceUse(): DeviceUse? = null
    /** How long without use before a vault made on this device locks, until the person picks. */
    val lockMinutesFirst: Int get() = 5
    /** True where closing the window leaves eusafe running, so the person may want that to lock it ([lockOnClose]). */
    val staysWhenClosed: Boolean get() = false
    var lockOnClose: Boolean
        get() = false
        set(_) {}
    /** A computer: what closing the window does there now (quits, or stays in the tray), in plain words; null where there is nothing to say. */
    val closeWords: String? get() = null
    /** A computer: whether eusafe starts with it (in the tray, locked); null where the system starts its apps itself (the phone). */
    val startsWithDevice: Boolean? get() = null
    /** False where it cannot be switched on: this eusafe is not an installed one. */
    val canStartWithDevice: Boolean get() = false
    /** The person's own word on it; gives how it stands after. */
    fun startWithDevice(on: Boolean): Boolean = false
    /** A computer: ends eusafe, locked or not, at once ([quitEusafe]); null where the system ends its apps itself (the phone). */
    val quitWay: (() -> Unit)? get() = null

    fun loadDevice(): DeviceRecord?
    /**
     * True when this device's record is there but can't be read. It is then
     * not a first run: what was kept is still in the private copy, and the
     * words open it ([LockModel.repairDevice]).
     */
    fun deviceDamaged(): Boolean = false
    /**
     * eusafe's own carry folder already holds a vault eusync brought (its header is there), read without opening
     * anything to anyone; null where there is none. The first page then leads with that vault, never with a new one.
     */
    fun vaultBroughtHere(): Boolean = false
    fun saveDevice(record: DeviceRecord)
    /**
     * Forget this device: its record, its quick unlock and its private copy.
     * The synced folder is never touched.
     */
    fun forgetDevice()

    /** Only the record (and its copy): what a failed bring-in wrote, while this device's private copy stays. */
    fun forgetRecord() {}

    /** This device's private copy of the vault (app storage). */
    fun localFolder(): VaultFolder
    /**
     * Move a private copy left by an earlier vault out of the way (renamed,
     * never deleted) so a new or recovered vault starts clean.
     */
    fun setAsideLocal()
    /**
     * The chosen synced folder's eusafe/ folder, or null if it can't be reached now. The ref [EUSYNC_REF] is no
     * folder of the person's: it is eusafe's own carry folder, which eusync takes to their other devices
     * (docs/EUSAFE.md §14.11), as a [com.eumeter.keys.core.CarryFolder].
     */
    fun openFolder(ref: String): VaultFolder?

    /**
     * True when eusync is on this device: then "Keep it with eusync" is the plain way to keep the vault somewhere
     * else too, and a folder of the person's choosing is behind More. eusafe itself still has no internet: it
     * writes locked files into its own carry folder, and eusync, which cannot open them, carries them.
     */
    val eusyncHere: Boolean get() = false

    /** `with/` in eusafe's own carry folder, where eusync says which shared rooms it carries and takes collections to them ([VaultSession.roomsDir]); null without eusync. */
    fun roomsDir(): java.io.File? = null

    /**
     * `handover/` in eusafe's own carry folder, which eusync takes between the person's devices with the vault
     * ([com.eumeter.keys.core.Handover]); null without eusync. Asking for it lets eusync carry the folder, as
     * opening [LockModel.EUSYNC_REF] does: a device with no vault yet asks through it.
     */
    fun handoverDir(): java.io.File? = null

    /**
     * WHETHER EUSYNC MAY CARRY WHAT IS SHARED WITH PEOPLE (Jim, 2026-12-15: people are informed first). Null:
     * never asked on this device; the person answers a plain question once, and can change it under Sharing.
     * Until it is true nothing of `with/` is there for eusync, and [roomsDir] is null.
     */
    val peopleCarry: Boolean? get() = null
    fun setPeopleCarry(on: Boolean) {}
    /**
     * Off, and as if never asked on this device ([peopleCarry] null again): Travel, which may leave no "no" behind
     * that a person never said. The plain question is then asked again when there is someone to share with.
     */
    fun forgetPeopleCarry() = setPeopleCarry(false)
    /**
     * Remove `with/` whole ([com.eumeter.keys.core.CarryFolder.dropRooms]), whether eusync is here now or not: Travel
     * must not leave a folder that an eusync since removed once filled. True when nothing of it is left.
     */
    fun dropRooms(): Boolean = carryDir()?.let { com.eumeter.keys.core.CarryFolder.dropRooms(it) } ?: true

    /**
     * Ask eusync about the vault kept with it ([com.eumeter.common.VaultCarry]): [carry] it now, both ways, or only how
     * that stands. Null: eusync gave no answer (not running, or one too old to know the question). Asking to carry may
     * start eusync where this device can do that. Only these words pass between the two, nothing of the vault.
     */
    suspend fun eusyncVault(carry: Boolean): com.eumeter.common.VaultCarry.State? = null

    /**
     * The same question with any of its words ([com.eumeter.common.VaultCarry.LEAVE], TAKE: eusync lets go of what it
     * keeps of the vault on this device, or carries it again; Travel). By default the plain question, whose answer
     * then does not say [com.eumeter.common.VaultCarry.State.left]: eusync was not asked to let go.
     */
    suspend fun eusyncVaultAct(act: String): com.eumeter.common.VaultCarry.State? = eusyncVault(act == com.eumeter.common.VaultCarry.CARRY)

    /** eusafe's own carry folder as a plain folder, with nothing switched on by asking; null without eusync. For Travel, which empties it of the vault. */
    fun carryDir(): java.io.File? = null

    /** Bring eusync to the front, where the host can (to make a room). False: it cannot; the page says how in words. */
    fun openEusync(): Boolean = false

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
    /** eusafe locks: a secret it copied is taken off the clipboard now, where it is still there and the app may look (docs/EUSAFE.md §14.13). */
    fun clearCopied() {}

    /**
     * A button that lets the person choose a folder, opening at [startAt] (a
     * ref this platform gave before) where it can; [onPicked] gets a ref and
     * a readable label. [weighty]: choosing is all that is left before a
     * whole vault moves, so the button is filled (docs/FAMILY_UI.md §10).
     * No default for it: an override compiled in another module (the tests'
     * stand-in phone) then gets a different shape and can't be called.
     */
    @Composable fun FolderButton(text: String, startAt: String, weighty: Boolean, onPicked: (ref: String, label: String) -> Unit)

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
     * The file [FileButton] handed over last, beyond its name: where it lies, in words the person would
     * recognise, and a way to delete it for good ([delete] gives null when it is gone, else why it is not;
     * null where this device cannot delete it). For the reminder after an import: the export still lies
     * there unencrypted. eusafe never deletes it unasked.
     */
    class PickedFile(val where: String, val delete: (() -> String?)?)
    fun pickedFile(): PickedFile? = null

    /**
     * True where this device can print. [printSheet] then hands the recovery sheet to the system's own print
     * dialog (the person chooses the printer there); [onDone] gets null once it was handed over, or why not
     * ("" for a dialog closed without printing). The sheet is drawn straight to the printer: eusafe writes no
     * file for it, though a print system keeps a job in its own queue until it is printed.
     */
    val canPrint: Boolean get() = false
    fun printSheet(sheet: com.eumeter.keys.core.RecoverySheet, onDone: (error: String?) -> Unit) { onDone("this device cannot print") }

    /**
     * A button that asks where to save a file named [name], then writes what
     * [make] gives (null: nothing to write, and [make] has said why).
     * [onDone] gets where it went, or (null, why not). Nothing by default.
     */
    @Composable fun SaveButton(text: String, name: String, weighty: Boolean, enabled: Boolean, make: () -> ByteArray?, onDone: (where: String?, error: String?) -> Unit) {}

    /**
     * [SaveButton] for what may be large (a file kept with an entry, an export with its files): [write] is handed
     * the chosen file's stream and never holds the whole in memory. It throws to say why not (the half-written
     * file is then removed). Here: through [SaveButton], whole in memory; both apps write straight to the file.
     */
    @Composable fun SaveStreamButton(text: String, name: String, weighty: Boolean, enabled: Boolean, write: (java.io.OutputStream) -> Unit, onDone: (where: String?, error: String?) -> Unit) =
        SaveButton(text, name, weighty, enabled, make = { java.io.ByteArrayOutputStream().also(write).toByteArray() }, onDone = onDone)

    /**
     * OPEN A FILE KEPT WITH AN ENTRY in whatever app the person's own system opens such a file with (never a
     * family app by force). [write] gives the file's bytes, unsealed, to a place only eusafe owns: a private
     * temporary folder (the desktop: memory-backed where the system has one, owner-only) or eusafe's own cache
     * lent to the one app for the one read (the phone: never shared storage). Null once it was handed over, else
     * why not. Everything opened this way is removed by [clearOpened]: when the vault locks, when eusafe quits and
     * when it next starts. False [opensFiles]: this device has no such way, and only "Save a copy" is offered.
     */
    val opensFiles: Boolean get() = false
    fun openFile(name: String, type: String, write: (java.io.OutputStream) -> Unit): String? = "this device cannot open files from here"
    /** Remove every unsealed copy [openFile] made. Safe to call at any time, on any thread. */
    fun clearOpened() {}

    /** True where there is a real keyboard: search takes the focus as home opens, and the shortcuts are said. */
    val hasKeyboard: Boolean get() = false

    /** What filling logins in elsewhere is called on this device ("Autofill"), or null where there is none to switch on. */
    val fillName: String? get() = null
    /** One line under that name: what it does. */
    val fillAbout: String get() = ""
    /** Whether it is switched on now. */
    fun fillOn(): Boolean = false

    /**
     * The page behind [fillName]: the phone's filling in other apps, the
     * desktop's eubrowser bridge; nothing by default.
     */
    @Composable fun ExtraSettings(model: LockModel) {}

    /** Where passwords get filled in on this device, for the welcome page's sentence. */
    val fillWhere: String get() = "apps and the browser"

    /** eusafe › Protect on this device (backups of the family's apps that only the words open); null where it isn't built. */
    val protect: ProtectPlatform? get() = null

    /**
     * The family app that asks the known-breach service for eusafe on this device ([BreachCarrier]); null where
     * there is none, and the check is then not offered (eusafe itself has no internet and gets none for it).
     */
    val breachCarrier: BreachCarrier? get() = null

    companion object { const val CLEAR_SECONDS = DeviceRecord.DEFAULT_CLIP_SECONDS }
}

/**
 * eusafe's state, shared by both apps. All vault work runs one call at a time
 * (a mutex) off the main thread; the screens only read the snapshot fields.
 */
class LockModel(
    val platform: LockPlatform,
    private val scope: CoroutineScope,
    /**
     * Milliseconds that only go forward and that no clock setting moves, time asleep included: the phone gives
     * its time since start, the desktop its own (SteadyClock). The waits after wrong tries and both ways of
     * locking by itself count by it; with the settable clock here, setting the clock forward ended a wait and
     * setting it back kept the vault open.
     */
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
        /**
         * The one step of a first run (2026-11-22): how eusafe opens on this
         * device. The vault's words are made already ([phrase]); writing them
         * down is offered once the vault is open, and may wait.
         */
        class Start(val phrase: Phrase) : Screen
        data object Recover : Screen
        /**
         * The offer of an easier way in, to someone who has just typed the
         * words. [settingUp]: right after bringing a vault here, not the later
         * offer after an unlock with the words.
         */
        /** [renew]: opened with the words while a PIN or passphrase exists (forgotten, or its key gone): a new one is offered. */
        class Quick(val phrase: Phrase, val settingUp: Boolean = false, val renew: Boolean = false) : Screen
        data object Locked : Screen
        data object Open : Screen
        /** This device's own record can't be read: not a first run ([LockPlatform.deviceDamaged]). */
        data object Damaged : Screen
    }

    private var screenNow by mutableStateOf<Screen>(Screen.Loading)
    var screen: Screen
        get() = screenNow
        private set(v) { val opens = v == Screen.Open && screenNow != Screen.Open; screenNow = v; if (opens) oldCodeGoes() }
    var record by mutableStateOf<DeviceRecord?>(null); private set
    var vault by mutableStateOf(VaultState.EMPTY); private set
    var folderStatus by mutableStateOf<VaultSession.FolderStatus>(VaultSession.FolderStatus.NotChosen); private set
    var pending by mutableStateOf(false); private set
    var readOnly by mutableStateOf(false); private set
    /** Where each file kept with an entry stands on this device ([VaultSession.filesHere]), by file id. */
    var filesHere by mutableStateOf<Map<String, VaultSession.FileHere>>(emptyMap()); private set
    var busy by mutableStateOf(false); private set
    private var noticeText by mutableStateOf<String?>(null)
    /**
     * True while [notice] is something that did NOT happen: it then stays
     * until the person puts it away (2026-11-22: a failed save vanished after
     * 8 s, seen or not).
     */
    var noticeStays by mutableStateOf(false); private set
    /** One line for the person. Set here it is a passing word; [fail] makes one that stays. */
    var notice: String?
        get() = noticeText
        // (a passing word over one that stays: the one that stays comes back after it, [nextNotice])
        set(v) = synchronized(noticeQueue) { val was = noticeText; if (v != null && noticeStays && was != null && was != v) wait(was, first = true); noticeStays = false; noticeText = v }
    /**
     * Something did not happen: said until the person has seen it. NONE TAKES THE PLACE OF ANOTHER (2026-12-26, the
     * eighth read): two that came at one unlock left only the last on the page, and the first was never said. The one
     * on the page stays, the next waits its turn ([nextNotice]).
     */
    fun fail(text: String) = synchronized(noticeQueue) {
        val on = noticeText
        if (noticeStays && on != null && on != text) wait(text, first = false)
        else { noticeStays = true; noticeText = text }   // (the mark first: whoever sees the words sees that they stay)
    }
    private val noticeQueue = java.util.ArrayDeque<String>()
    /** How many wait their turn (a page looks again when this moves). */
    var noticesWaiting by mutableStateOf(0); private set
    private fun wait(text: String, first: Boolean) {
        if (text in noticeQueue) return
        if (first) noticeQueue.addFirst(text) else if (noticeQueue.size < MAX_NOTICES) noticeQueue.addLast(text)
        noticesWaiting = noticeQueue.size
    }
    /** Nothing is on the page: the next that waits, if one does. */
    fun nextNotice() { synchronized(noticeQueue) { if (noticeText == null) noticeQueue.pollFirst()?.let { noticeStays = true; noticeText = it }; noticesWaiting = noticeQueue.size } }

    /** The keys a real keyboard gives the page on screen (Esc, Ctrl+F …): see [KeyDoors]. */
    val keys = KeyDoors()

    /** Where a launcher shortcut asked to go ("search", "codes"); taken by home once the vault is open. */
    var wanted by mutableStateOf<String?>(null)

    @Volatile private var session: VaultSession? = null
        set(v) { field = v; keyHeld = v != null }
    /**
     * THE VAULT'S KEY IS IN MEMORY NOW (2026-12-23): true from the moment an unlock puts the vault in place until the
     * lock's wipe has taken it, which is a moment AFTER the page says locked when vault work was still running. What
     * shows the state outside the window (the computer's tray icon and its menu, docs/EUSAFE.md §14.35) reads this
     * and never the page: it must not say "locked" while the key is here, nor "unlocked" once it is gone. Set in
     * one place only, where [session] itself is set.
     */
    var keyHeld by mutableStateOf(false); private set
    private val mutex = Mutex()
    private var lastActive = clock()
    /** When it went out of sight; null while it is in sight. (Read by the grace's timer on another thread.) */
    @Volatile private var hiddenAt: Long? = null

    val isOpen: Boolean get() = screen == Screen.Open

    /** Sealed backups (eusafe › Protect); null where the platform has none. */
    val protect: ProtectModel? = platform.protect?.let { ProtectModel(this, ProtectRunner(it, clock = System::currentTimeMillis), scope) }

    fun start() {
        // whatever an earlier run opened and could not remove (it was killed) goes, but NOBODY WAITS FOR IT AT THE UNLOCK (2026-12-27,
        // docs/EUSAFE.md §14.59): it stood before the reading of the record, and so before the first page. What waits for it is only what it
        // could take away: a file opened now ([openFile]).
        // (not the model behind autofill's sheet: it opens no file, and the app's own vault may be open beside it)
        if (offersQuick) kotlinx.coroutines.CompletableDeferred<Unit>().let { s ->
            sweep = s
            scope.launch { try { withContext(Dispatchers.IO) { runCatching { platform.clearOpened() } } } finally { s.complete(Unit) } }
        }
        scope.launch {
            val r = withContext(Dispatchers.IO) { platform.loadDevice()?.let(::withoutDeadQuick) }
            record = r
            lastFailAt = clock()
            // No record, but something was kept here (or the record is there and unreadable): that is damage, not a first run.
            val damaged = r == null && withContext(Dispatchers.IO) {
                platform.deviceDamaged() || runCatching { platform.localFolder().vaultFiles().isNotEmpty() }.getOrDefault(false)
            }
            screen = if (damaged) Screen.Damaged else if (r == null) Screen.Welcome else Screen.Locked
            // backups that are due run now, vault locked or not; a failure since last time is said once
            if (r != null) protect?.started(r.deviceId)
        }
    }

    /** What an earlier run left open is being removed ([start]); null: nothing to wait for. */
    @Volatile private var sweep: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    // ---- setting up -------------------------------------------------------

    /**
     * The door the first run was started from ([EntryVersion.KIND_LOGIN] or
     * [EntryVersion.KIND_NOTE]), so that set-up ends where the person meant to
     * go: adding that thing. Taken once by the open vault; null otherwise.
     */
    private var startDoor: String? = null
    fun takeStartDoor(): String? = startDoor.also { startDoor = null }

    /** A door on the welcome page: the vault's words are made now, and the one step left is how eusafe opens here. */
    fun begin(door: String?) { startDoor = door; screen = Screen.Start(Phrase.generate()) }

    /** Where the recovering page starts: [EUSYNC_REF] when the vault is known to be in eusync or already here; null: it asks. */
    var recoverVia by mutableStateOf<String?>(null); private set

    fun beginRecover() {
        val here = runCatching { platform.vaultBroughtHere() }.getOrDefault(false)
        recoverVia = if (here || vaultElsewhere == Elsewhere.HERE) EUSYNC_REF else null
        // what eusync said on the first page is not taken for an answer to this page's question
        eusync = null; eusyncAsked = false
        screen = Screen.Recover
    }

    /**
     * A VAULT OF THIS PERSON'S EXISTS ALREADY (2026-12-21, Jim: "It should know I synced on other device ... If I
     * didn't know better it would have led to me creating separate vaults on phone and computer"): eusync has
     * brought one to this device, or says the record's storage holds one. Never a confident "no" from a question that
     * got no answer: eusync not answering, not set up, or not yet through its first pass is [Elsewhere.UNKNOWN], and
     * the first page keeps asking ([WelcomeScreen]) while every door to a new vault asks the person first.
     */
    enum class Elsewhere { LOOKING, HERE, NONE, UNKNOWN }
    var vaultElsewhere by mutableStateOf(Elsewhere.LOOKING); private set

    /**
     * [carry]: ask eusync to carry the vault now (once per visit of a page: the answer that follows is then fresh).
     * NONE only on a plain, fresh "no": eusync carries a record here, a vault pass has finished ([VaultCarry.State.at]),
     * nothing is running and nothing failed, and its storage holds no vault. eusync absent, silent, not set up, older,
     * mid-pass or failing is UNKNOWN (2026-12-21 recheck: an installed eusync never opened read as "absent" = NONE, and
     * a cut-short first pass read as "no vault": both went straight to a second vault without a question).
     */
    suspend fun lookForVaultElsewhere(carry: Boolean = false) {
        if (withContext(Dispatchers.IO) { runCatching { platform.vaultBroughtHere() }.getOrDefault(false) }) { vaultElsewhere = Elsewhere.HERE; return }
        if (vaultElsewhere == Elsewhere.HERE) return   // once seen, never taken back by a later silence
        var s: com.eumeter.common.VaultCarry.State? = null
        if (platform.eusyncHere) {
            if (carry) {
                // NONE only for a pass that ended after THIS ask (third pass: an old "none" let the question go)
                val first = askEusync(carry = false)
                s = askEusync(carry = true)
                noneAfter = first?.at ?: if (s?.running == true) s.at else Long.MAX_VALUE
            } else s = askEusync(carry = false)
        }
        vaultElsewhere = when {
            s?.stored == true -> Elsewhere.HERE
            s != null && plainNo(s) && s.at > noneAfter -> Elsewhere.NONE
            else -> Elsewhere.UNKNOWN
        }
    }
    /** A "none" counts only from a vault pass that ended after this: the page's own ask to carry. */
    private var noneAfter = Long.MAX_VALUE
    /** eusync said, freshly and without a fault, that the record's storage holds no vault. */
    private fun plainNo(s: com.eumeter.common.VaultCarry.State) = s.carrying && s.stored == false && s.why == null && !s.running && s.at > 0
    fun backToWelcome() {
        if (vaultElsewhere != Elsewhere.HERE) { vaultElsewhere = Elsewhere.LOOKING; noneAfter = Long.MAX_VALUE }
        (screen as? Screen.Start)?.phrase?.wipe()
        startDoor = null
        // A damaged record is still damaged: Back from recovering returns there, never to a "first run".
        screen = if (record == null && wasDamaged) Screen.Damaged else Screen.Welcome
    }
    private val wasDamaged: Boolean get() = platform.deviceDamaged() || runCatching { platform.localFolder().vaultFiles().isNotEmpty() }.getOrDefault(false)

    // ---- the typed PIN or passphrase ---------------------------------------------

    /** The wrap a typed secret opens on this device: the desktop's passphrase (its quick unlock), the phone's PIN. */
    private fun typedOf(r: DeviceRecord): JSONObject? = if (platform.quickNeedsSecret) r.quick else r.pin
    private fun DeviceRecord.withTyped(w: JSONObject?) = (if (platform.quickNeedsSecret) copy(quick = w) else copy(pin = w)).let { if (w != null) it.copy(wordsByChoice = false) else it }

    /** True when a PIN or passphrase opens eusafe here. */
    val hasTyped: Boolean get() = record?.let(::typedOf) != null
    /** No way in here but the words, and not by the person's choice: the locked page sets one with them. */
    val needsWayIn: Boolean get() = record?.let { it.quick == null && it.pin == null && !it.wordsByChoice } == true
    /** True when a fingerprint does. */
    val hasFinger: Boolean get() = !platform.quickNeedsSecret && record?.quick != null
    /** True when the PIN in use is digits only: its field then brings up the number pad. */
    val typedIsDigits: Boolean get() = record?.let(::typedOf)?.optBoolean("digits", false) == true
    /** "passphrase" on the desktop, "PIN or passphrase" on the phone. */
    val typedWord: String get() = if (platform.quickNeedsSecret) "passphrase" else "PIN or passphrase"
    /** The field it is typed into. */
    val typedLabel: String get() = if (platform.quickNeedsSecret) "This computer's passphrase" else "PIN or passphrase"

    private suspend fun wrapTyped(e: ByteArray, deviceId: String, secret: CharArray): JSONObject? {
        val digits = secret.all { it.isDigit() }
        val w = if (platform.quickNeedsSecret) platform.enrolQuick(e, deviceId, secret) else platform.wrapPin(e, deviceId, secret)
        return w?.put("digits", digits)
    }

    private suspend fun openTyped(r: DeviceRecord, secret: CharArray): ByteArray? {
        val w = typedOf(r) ?: return null
        return if (platform.quickNeedsSecret) platform.unlockQuick(w, r.deviceId, secret) else platform.unwrapPin(w, r.deviceId, secret)
    }

    /** The PIN's guarding key is gone: the locked page opens on the words. */
    var pinDead by mutableStateOf(false); private set

    /** When the last wrong PIN or passphrase was typed (this run; the count itself is in the record). */
    private var lastFailAt = clock()

    /** How long the next typed try must still wait (ms); 0 = now. See [com.eumeter.keys.core.Tries]. */
    fun waitLeft(): Long {
        val r = record ?: return 0
        val whole = com.eumeter.keys.core.Tries.waitMs(r.fails)
        // (never more than the whole wait, whatever the clock did: a clock that went back must not lock the person out for longer)
        return (whole - (clock() - lastFailAt)).coerceIn(0, whole)
    }

    /**
     * One typed try: the phrase's bytes when it is right (and this vault's),
     * else null with the reason said — and counted, so a PIN can't be tried
     * through. Runs the slow stretching; never on the main thread's time.
     */
    private suspend fun tryTyped(secret: CharArray): ByteArray? = TRIES.withLock { tryTypedAlone(secret) }

    private suspend fun tryTypedAlone(secret: CharArray): ByteArray? {
        // One source of truth for wrong tries (2026-12-25, docs/EUSAFE.md §14.47): the record ON DISK, read here,
        // inside the one lock every screen of this program tries under. Two eusafe screens in sight (the app and a
        // fill prompt in split screen) are two models; each used to count from its own copy, so each had its own
        // five tries and the later wrote its smaller count over the other's.
        val r = triedRecord() ?: run { secret.fill(' '); return null }
        if (typedOf(r) == null) { secret.fill(' '); return null }
        val wait = waitLeft()
        if (wait > 0) {
            secret.fill(' ')
            fail("Too many wrong tries. Wait ${waitWords(wait)} and try again, or use the 24 words.")
            return null
        }
        // The key that guards the PIN is gone (kept only because no other way in was certain): the right PIN can't
        // open it, so no try is counted against the person, and the words are said plainly.
        if (!platform.quickNeedsSecret && r.pin?.let { !platform.pinUsable(it) } == true) {
            secret.fill(' ')
            pinDead = true
            fail("This ${platform.deviceWord} can no longer open your PIN (it lost the key that guards it). Use your 24 words below; then choose a new PIN.")
            return null
        }
        // COUNTED BEFORE IT IS JUDGED (2026-12-25, docs/EUSAFE.md §14.48). The count was written after a wrong
        // answer, and a write that failed was passed over: with the storage full (a long video fills it) every
        // try was judged and none counted, so a six-figure PIN stood on patience alone. Now the try is written
        // as what is on disk + 1 (r was read from the disk a moment ago, under the same lock) and read back; a
        // try whose count did not land is not judged at all, and that is said. The right answer sets it to nought.
        val updated = (record ?: r).copy(fails = r.fails + 1)
        val landed = runCatching { saveRecord(updated); platform.loadDevice()?.takeIf { it.deviceId == r.deviceId }?.fails == updated.fails }.getOrDefault(false)
        if (!landed) {
            secret.fill(' ')
            fail(TRY_NOT_COUNTED)
            return null
        }
        record = updated
        val e = try { openTyped(r, secret) } catch (x: Throwable) {
            secret.fill(' ')
            // (never judged: the stretching itself failed, as with too little memory. The try is taken off again where that can be written.)
            runCatching { record = saveRecord(updated.copy(fails = r.fails)) }
            throw x
        }
        if (e != null && VaultKeys.keyIdOf(e) == r.keyId) {
            try {
                // (the count back to nought. Where THAT cannot be written, the storage filling between the two
                //  writes, the vault opens all the same and the count stays one too high on disk: the safe side,
                //  and the next unlock that can write sets it right. Swallowed for that reason alone.)
                runCatching { record = saveRecord((record ?: r).copy(fails = 0), clearTries = true) }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                restretch(e, secret)
            } finally { secret.fill(' ') }
            return e
        }
        secret.fill(' ')
        e?.fill(0)
        lastFailAt = clock()
        LAST_FAIL[r.deviceId] = lastFailAt
        val next = com.eumeter.keys.core.Tries.waitMs(updated.fails)
        fail("That $typedWord didn't open it." + if (next > 0) " Too many wrong tries: wait ${waitWords(next)} before the next." else "")
        return null
    }

    /**
     * The record as it stands on disk, taken as this model's own before a try is judged: the count of wrong tries,
     * and the PIN's wrap (a PIN changed on another screen is the one that opens here too). A count that grew
     * elsewhere starts this model's wait at that try's time when another screen of this program made it, and now
     * when it cannot be known (never earlier: a wait is never made shorter by guessing).
     */
    private suspend fun triedRecord(): DeviceRecord? {
        val mine = record ?: return null
        val disk = withContext(Dispatchers.IO) { runCatching { platform.loadDevice() }.getOrNull() } ?: return mine
        if (disk.deviceId != mine.deviceId || disk.keyId != mine.keyId) return mine
        if (disk.toJson() == mine.toJson()) return mine
        if (disk.fails > mine.fails) lastFailAt = (LAST_FAIL[disk.deviceId] ?: clock()).coerceAtMost(clock())
        val now = withContext(Dispatchers.IO) { withoutDeadQuick(disk) }
        record = now
        return now
    }

    /**
     * The one way this model writes the record (2026-12-25, docs/EUSAFE.md §14.47). A model may be stale: another
     * screen of eusafe (the app, a fill prompt, a passkey sheet: three models on a phone) may have written since
     * this one read. So only what this model CHANGED is written: every part of [updated] that differs from the
     * record this model holds goes to disk, every other part stays as the disk has it. A stale model can no longer
     * write an old PIN or fingerprint wrap back, nor a smaller count of wrong tries. [clearTries]: the right PIN or
     * the words were just given, the count is nought whatever this model thought it was.
     */
    private fun saveRecord(updated: DeviceRecord, clearTries: Boolean = false): DeviceRecord {
        val base = record
        val disk = runCatching { platform.loadDevice() }.getOrNull()
        if (base == null || disk == null || disk.deviceId != updated.deviceId || disk.keyId != updated.keyId) {
            platform.saveDevice(updated)
            return updated
        }
        val u = org.json.JSONObject(updated.toJson()); val b = org.json.JSONObject(base.toJson())
        val d = org.json.JSONObject(disk.toJson())
        for (k in u.keys().asSequence().toList()) if (u.get(k).toString() != b.opt(k)?.toString()) d.put(k, u.get(k))
        if (clearTries) d.put("fails", 0)
        val merged = DeviceRecord.parse(d.toString()) ?: updated
        if (merged.toJson() != disk.toJson()) platform.saveDevice(merged)
        return merged
    }

    /**
     * As [saveRecord], where NOTHING STANDS OR FALLS WITH IT: the vault is opened by what was typed, and a record that
     * cannot be written (the storage is full) must not keep it shut (2026-12-25, docs/EUSAFE.md §14.51). Then the record
     * stays as the disk has it, so that the next write puts right what this one could not; false: it did not land.
     */
    private fun saveIfItCan(updated: DeviceRecord, clearTries: Boolean = false): Boolean = try {
        record = saveRecord(updated, clearTries); true
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { false }

    /**
     * A wrap stretched the old way (PBKDF2), or by less than is written now, made again with the secret that
     * just opened it (2026-12-15, docs/EUSAFE.md §14.5). The old wrap is replaced only by one that has been
     * opened again with the same secret, and by the record's safe write: killed anywhere, the record holds the
     * old wrap or the new one and the same secret opens either. Anything going wrong here leaves the old wrap,
     * which still opens, and is tried again at the next unlock; it never stands in the way of this one.
     */
    private suspend fun restretch(e: ByteArray, secret: CharArray) {
        val r = record ?: return
        val old = typedOf(r) ?: return
        if (!platform.typedStale(old)) return
        try {
            val again = wrapTyped(e, r.deviceId, secret) ?: return
            val with = (record ?: r).withTyped(again)
            val back = openTyped(with, secret) ?: return
            val same = back.contentEquals(e); back.fill(0)
            if (!same || platform.typedStale(again)) return
            saveRecord(with); record = with
        } catch (x: kotlinx.coroutines.CancellationException) {
            throw x
        } catch (_: Exception) {
            // the old wrap stays
        }
    }

    /**
     * A new vault. The words exist (every key is derived from them) and are
     * wrapped by the PIN or passphrase chosen here, and by the fingerprint's
     * key when [finger]. They are the next thing shown (2026-12-20, Jim:
     * "if the recovery phrase is so important should be presented earlier"),
     * handed over once through [takeFirstWords]. Until they are written down
     * that wrap is the only way in, which home says plainly.
     */
    fun startVault(p: Phrase, secret: CharArray, finger: Boolean) {
        val e = p.entropy()   // now, on the caller's thread: the page's own may be wiped before the work has its turn
        work { startVaultOf(p, e, secret, finger) }
    }

    private suspend fun startVaultOf(p: Phrase, e: ByteArray, secret: CharArray, finger: Boolean) {
        val deviceId = DeviceRecord.newDeviceId()
        // Its own copy from here on: the window closing wipes the one on screen ([windowGone]), at any moment.
        // Wiped before this began, there is nothing to make a vault of (a key of zeros would be anyone's).
        if (e.all { it == 0.toByte() }) { secret.fill(' '); if (screen is Screen.Start) screen = Screen.Welcome; return }
        val mine = Phrase(e)
        var handed = false
        try {
            val typed = try { wrapTyped(e, deviceId, secret) } finally { secret.fill(' ') }
            if (typed == null) { fail("That couldn't be set on this ${platform.deviceWord}. Nothing was made; try again."); return }
            val keys = VaultKeys.of(e)
            run {
                val localIds = runCatching { keyIdsOf(platform.localFolder()) }.getOrDefault(emptySet())
                if (localIds.isNotEmpty() && keys.keyId !in localIds) platform.setAsideLocal()
            }
            parked = null
            protect?.opened(com.eumeter.keys.core.protect.ProtectKeys.of(mine))
            val s = VaultSession(keys, deviceId, platform.localFolder(), null).also { it.roomsDir = platform.roomsDir() }
            s.refresh()
            val canFinger = !platform.quickNeedsSecret && platform.quickAvailable()
            var r = DeviceRecord(deviceId, keys.keyId, quickOffered = canFinger, wordsKept = false, lockMinutes = platform.lockMinutesFirst).withTyped(typed)
            saveRecord(r)
            record = r
            protect?.started(deviceId)
            adopt(s)
            confirmedAt = clock(); freshAt = clock()
            if (finger && canFinger) {
                val q = platform.enrolQuick(e, deviceId, null)
                if (q != null) { r = r.copy(quick = q, wordsByChoice = false); saveRecord(r); record = r }
                else notice = "Fingerprint wasn't turned on. Your $typedWord opens eusafe; the fingerprint can be turned on in Settings › This ${platform.deviceWord}."
            }
            p.wipe()
            dropFirstWords(); firstWords = mine; handed = true; justMade = true
            screen = Screen.Open
            if (hiddenAt != null) armHidden()   // set up as the window went out of sight: the grace still counts
        } finally { e.fill(0); if (!handed) mine.wipe() }
    }

    /**
     * The new vault's words, in hand from [startVault] so that its passphrase is not asked for again seconds
     * after it was chosen. Memory only, taken once by the words step, which wipes them when it goes; wiped here
     * by a lock, by the window going, by closing. For [FRESH_MS] at most: [firstWordsStand].
     */
    @Volatile private var firstWords: Phrase? = null
    /** A vault was made in this run and its words have not been come to yet (cleared by a lock and once taken): the words step shows even where nothing is in hand. */
    @Volatile var justMade = false; private set
    fun takeFirstWords(): Phrase? {
        justMade = false
        val p = firstWords ?: return null
        firstWords = null
        val r = record
        if (!isOpen || r == null || r.wordsKept || !opens(p, r)) { p.wipe(); return null }
        onShow?.wipe(); onShow = p
        return p
    }

    /**
     * The words a page has in its hands now ([takeFirstWords], [wordsOf]). The page wipes them as it goes; a lock, the
     * window going and a close wipe them here too, because a window out of sight draws nothing and so leaves no page.
     */
    @Volatile private var onShow: Phrase? = null
    private fun dropShown() { onShow?.wipe(); onShow = null }

    /** True when [p] is the phrase of the vault kept here: what a page shows as "your words" is never another vault's, nor a wiped one's. */
    private fun opens(p: Phrase, r: DeviceRecord): Boolean { val e = p.entropy(); return try { VaultKeys.keyIdOf(e) == r.keyId } finally { e.fill(0) } }
    private fun dropFirstWords() { firstWords?.wipe(); firstWords = null }

    /** True while the passphrase chosen at set-up still stands for seeing the words; after it, a fresh one is asked as everywhere. */
    fun firstWordsStand(): Boolean = isFresh()

    /** [p], the words the person copied, are on paper and four of them were typed back: the standing task on home is done. Only for this vault's own words. */
    fun wordsWritten(p: Phrase) {
        val r0 = record ?: return
        if (!opens(p, r0)) { fail("Those were not this vault's words. Show them again and check your paper."); return }
        wordsAreKept()
    }

    private val PROOF_OLD get() = "That was too long ago, or eusafe's window was closed in between. Nothing was changed: show it is you again."

    private fun wordsAreKept() = work {
        val r = record ?: return@work
        if (!r.wordsKept) r.copy(wordsKept = true).let { saveRecord(it); record = it }
    }

    /** Set (or change) the PIN or passphrase, given a fresh proof ([fresh]); [e] is wiped here. */
    fun setTyped(e: ByteArray, secret: CharArray) = work {
        try {
            val r = record ?: return@work
            if (VaultKeys.keyIdOf(e) != r.keyId) return@work
            if (!proofStands()) { secret.fill(' '); fail(PROOF_OLD); return@work }
            val w = try { wrapTyped(e, r.deviceId, secret) } finally { secret.fill(' ') }
            if (w == null) { fail("That couldn't be set on this ${platform.deviceWord}. Nothing was changed."); return@work }
            val old = typedOf(r)
            val updated = (record ?: r).withTyped(w).copy(fails = 0)
            saveRecord(updated); record = updated
            if (!platform.quickNeedsSecret && old != null && old.optString("alias") != w.optString("alias")) platform.dropPin(old)
            notice = "Your $typedWord is set."
        } finally { e.fill(0) }
    }

    /**
     * Stop opening with a PIN or passphrase. Refused until the words are
     * written down: it would leave nothing that can be typed to open the vault.
     */
    fun removeTyped() = work {
        val r = record ?: return@work
        if (!r.wordsKept) { fail("Not yet: write down your recovery words first. Without them, your $typedWord is the only way into this vault."); return@work }
        val old = typedOf(r) ?: return@work
        val updated = r.withTyped(null).copy(fails = 0, wordsByChoice = r.quick == null || platform.quickNeedsSecret)
        saveRecord(updated); record = updated
        if (platform.quickNeedsSecret) platform.dropQuick(old) else platform.dropPin(old)
        notice = "Off. " + (if (hasFinger) "The fingerprint and the 24 words open eusafe" else "The 24 words open eusafe") + " on this ${platform.deviceWord}."
    }

    /** Turn the fingerprint on, given a fresh proof ([fresh]); [e] is wiped here. */
    fun fingerOn(e: ByteArray) = work {
        try {
            val r = record ?: return@work
            if (VaultKeys.keyIdOf(e) != r.keyId) return@work
            if (!proofStands()) { fail(PROOF_OLD); return@work }
            val q = platform.enrolQuick(e, r.deviceId, null)
            if (q == null) { fail("${platform.quickSwitchLabel} wasn't turned on."); return@work }
            val updated = (record ?: r).copy(quick = q, quickOffered = true, wordsByChoice = false)
            saveRecord(updated); record = updated
            confirmedAt = clock()
            notice = "${platform.quickSwitchLabel} is on."
        } finally { e.fill(0) }
    }

    /**
     * Turn the fingerprint off. It takes nothing: it only removes a way in —
     * and is refused when it is the last one that isn't the paper not yet written.
     */
    fun fingerOff() = work {
        val r = record ?: return@work
        if (platform.quickNeedsSecret || r.quick == null) return@work
        if (r.pin == null && !r.wordsKept) { fail("Not yet: write down your recovery words first, or set a PIN. The fingerprint is the only way into this vault."); return@work }
        platform.dropQuick(r.quick)
        val updated = r.copy(quick = null, quickOffered = true, wordsByChoice = r.pin == null); saveRecord(updated); record = updated
        confirmedAt = null
        notice = "${platform.quickSwitchLabel} is off. " + (if (r.pin != null) "Your PIN or passphrase opens eusafe." else "The 24 words open eusafe.")
    }

    /** For screens that need to wait on something (no vault work: that goes through [work]). */
    fun launch(block: suspend CoroutineScope.() -> Unit) = scope.launch(block = block)

    /** A new vault, or a recovered one: this device joins with a fresh device id. */
    /**
     * The vault brought to this device. [secret]: the PIN or passphrase chosen on the same page BEFORE the words
     * (2026-12-21, Jim: "Ask for the [PIN] before ... don't ask after"), and the fingerprint with it when [finger]:
     * set in the same step as the vault, so nothing can leave a device holding the vault with only the 24 words to
     * open it. Without a secret (a device that offers none), the offer comes after, as before.
     */
    fun establish(p: Phrase, folderRef: String, folderLabel: String, secret: CharArray? = null, finger: Boolean = false) = work {
        val deviceId = DeviceRecord.newDeviceId()
        val keys = VaultKeys.of(p)
        fun refuse(why: String) { keys.wipe(); secret?.fill(' '); fail(why) }
        // EVERY CHECK BEFORE ANYTHING IS MOVED OR MADE (2026-12-21, two hostile passes): the folder is reached and
        // holds this vault (header, or lines only), or nothing here is touched, no record and no keystore key either.
        val folder = if (folderRef.isEmpty()) null else platform.openFolder(folderRef)
        if (folderRef.isNotEmpty() && folder == null) {
            refuse(if (folderRef == EUSYNC_REF) "eusafe's place for eusync can't be reached on this ${platform.deviceWord}. Nothing was changed." else "That folder can't be reached. Choose it again. Nothing was changed."); return@work
        }
        when (folder?.let { holds(it, keys.keyId) }) {
            Holds.OTHER -> { refuse(if (folderRef == EUSYNC_REF) "The vault eusync brought here was made with other 24 words. Nothing was changed. Do you have another sheet of words?"
                else "That folder already holds a vault made with a different recovery phrase. Nothing was changed. Choose another folder, or recover that vault with its own phrase."); return@work }
            Holds.NEWER -> { refuse("That vault was written by a newer eusafe. Update eusafe on this ${platform.deviceWord} first. Nothing was changed."); return@work }
            // nothing of a vault in eusync's place yet: a vault is written there only on eusync's plain, fresh "none"
            // AND A VAULT EUSYNC SAYS IS ON ITS WAY IS WAITED FOR, as changing the folder waits (2026-12-24: a second device
            // joined in the moment before eusync had brought the vault was refused at once and sent to try again)
            Holds.NOTHING -> if (folderRef == EUSYNC_REF) eusyncRefusal(keys.keyId)?.let { refuse(it); return@work }
            else -> {}
        }
        // this device's own copy too, as refresh reads it (third pass: a newer eusafe's copy here was found only after the record was written)
        if (runCatching { holds(platform.localFolder(), keys.keyId) }.getOrNull() == Holds.NEWER) {
            refuse("What is kept on this ${platform.deviceWord} was written by a newer eusafe. Update eusafe here first. Nothing was changed."); return@work
        }
        // the way in next: if it can't be set, nothing at all is changed
        val typedWrap = if (secret == null) null else {
            val e = p.entropy()
            val w = try { wrapTyped(e, deviceId, secret) } finally { e.fill(0); secret.fill(' ') }
            if (w == null) { keys.wipe(); fail("That ${typedWord} couldn't be set on this ${platform.deviceWord}. Nothing was changed; try again."); return@work }
            w
        }
        // What this device kept of the SAME vault stays and joins the folder's (its newest work may be only here);
        // only another vault's copy is set aside.
        val localIds = runCatching { keyIdsOf(platform.localFolder()) }.getOrDefault(emptySet())
        if (localIds.isNotEmpty() && keys.keyId !in localIds) platform.setAsideLocal()
        parked = null
        protect?.opened(com.eumeter.keys.core.protect.ProtectKeys.of(p))
        // The record FIRST (with its way in): a process ended during the copy below leaves a device that opens with
        // its PIN and fills itself from the folder, never "damaged" and asking for the words again.
        val offer = platform.quickAvailable() || platform.offersPin
        var r = DeviceRecord(deviceId, keys.keyId, folderRef, folderLabel, quickOffered = platform.quickAvailable(), lockMinutes = platform.lockMinutesFirst)
            .let { if (typedWrap != null) it.withTyped(typedWrap) else it }
        saveRecord(r)
        record = r
        val s = VaultSession(keys, deviceId, platform.localFolder(), folder).also { it.roomsDir = platform.roomsDir() }
        s.refresh()
        if (s.folderStatus is VaultSession.FolderStatus.OtherVault || s.folderStatus is VaultSession.FolderStatus.Newer) {
            // (changed between the check above and now: nothing of this try is left behind)
            s.lock()
            // only what this try wrote: the record and its key; this device's own copy is never deleted here
            runCatching { platform.forgetRecord() }
            typedWrap?.let { w -> runCatching { if (platform.quickNeedsSecret) platform.dropQuick(w) else platform.dropPin(w) } }
            record = null
            fail("That folder already holds a vault made with a different recovery phrase. " +
                "Choose another folder, or recover that vault with its own phrase.")
            return@work
        }
        protect?.started(deviceId)
        adopt(s)
        attention = null
        confirmedAt = clock(); freshAt = clock()
        if (typedWrap != null && finger && !platform.quickNeedsSecret && platform.quickAvailable()) {
            val e = p.entropy()
            val q = try { platform.enrolQuick(e, deviceId, null) } finally { e.fill(0) }
            if (q != null) { r = r.copy(quick = q, wordsByChoice = false); saveRecord(r); record = r }
            else notice = "Fingerprint wasn't turned on. Your $typedWord opens eusafe; the fingerprint can be turned on in Settings › This ${platform.deviceWord}."
        }
        if (folderRef == EUSYNC_REF) sendWithEusync()   // this device has joined: the others hear of it, and what was still on its way comes
        // said, not left to be guessed: it is here, how much, and how it opens from now on
        if (notice == null) {
            val n = vault.live.size
            notice = "Your vault is on this ${platform.deviceWord}" + (if (n > 0) ": $n ${if (n == 1) "thing" else "things"} in it" else "") + "." +
                (if (typedWrap != null) " From now on it opens with your $typedWord." else "") +
                (if (folderRef == EUSYNC_REF) " eusync keeps it in step with your other devices." else "")
        }
        screen = if (offer && typedWrap == null) Screen.Quick(p, settingUp = true) else { p.wipe(); Screen.Open }
    }

    fun skipQuick(p: Phrase) { p.wipe(); screen = Screen.Open }

    /** From the offer: the platform's quick unlock (the phone's fingerprint; the desktop's passphrase, [secret]). */
    fun enrolQuick(p: Phrase, secret: CharArray?) = work {
        val r = record ?: return@work
        val e = p.entropy()
        // (the words were wiped by a lock that came between the press and this turn: nothing is made of them, 2026-12-24)
        if (e.all { it == 0.toByte() }) { secret?.fill(' '); return@work }
        val quick = try {
            if (platform.quickNeedsSecret && secret != null) wrapTyped(e, r.deviceId, secret) else platform.enrolQuick(e, r.deviceId, secret)
        } finally { e.fill(0); secret?.fill(' ') }
        if (quick == null) {
            if (screen !is Screen.Quick) p.wipe()
            val stuck = (screen as? Screen.Quick)?.settingUp == true && !hasTyped && !hasFinger
            fail("${platform.quickSwitchLabel} wasn't turned on. " + (if (stuck) "Try again, or choose a PIN above." else "You can turn it on later in Settings › This ${platform.deviceWord}.")); return@work
        }
        val updated = (record ?: r).copy(quick = quick, quickOffered = true, wordsByChoice = false)
        saveRecord(updated); record = updated
        confirmedAt = clock()
        if (screen is Screen.Quick) { p.wipe(); screen = Screen.Open }
        else { p.wipe(); notice = "${platform.quickSwitchLabel} is on." }
    }

    /** From the offer, on the phone: a PIN or passphrase, and the fingerprint with it when [finger]. */
    fun enrolPin(p: Phrase, secret: CharArray, finger: Boolean) = work {
        val r = record ?: run { secret.fill(' '); return@work }
        val e = p.entropy()
        if (e.all { it == 0.toByte() }) { secret.fill(' '); return@work }   // (wiped by a lock meanwhile, as above)
        try {
            val w = try { wrapTyped(e, r.deviceId, secret) } finally { secret.fill(' ') }
            if (w == null) { fail("That couldn't be set on this ${platform.deviceWord}. Nothing was changed."); return@work }
            val old = (record ?: r).pin
            var updated = (record ?: r).withTyped(w).copy(fails = 0)
            saveRecord(updated); record = updated
            pinDead = false
            if (old != null && old.optString("alias") != w.optString("alias")) runCatching { platform.dropPin(old) }
            if (finger && !platform.quickNeedsSecret && platform.quickAvailable() && updated.quick == null) {
                val q = platform.enrolQuick(e, r.deviceId, null)
                if (q != null) { updated = updated.copy(quick = q, quickOffered = true, wordsByChoice = false); saveRecord(updated); record = updated }
                else notice = "Fingerprint wasn't turned on. Your $typedWord opens eusafe; the fingerprint can be turned on in Settings › This ${platform.deviceWord}."
            }
            confirmedAt = clock()
            p.wipe()
            if (screen is Screen.Quick) screen = Screen.Open
        } finally { e.fill(0) }
    }

    /**
     * A record whose fingerprint key the device has thrown away, with it
     * switched off — and offered again after the next unlock. The PIN or
     * passphrase is what opens eusafe then (2026-11-22: it used to be "type
     * the 24 words", which stranded whoever had lost the paper); only without
     * one do the words take over. The same for a PIN whose device key is gone.
     */
    private fun withoutDeadQuick(r: DeviceRecord): DeviceRecord {
        var now = r
        val q = now.quick
        if (q != null && !platform.quickUsable(q)) {
            platform.dropQuick(q)
            now = now.copy(quick = null, quickOffered = false)
            saveRecord(now)
            fail("This ${platform.deviceWord} reset ${platform.quickName} unlock (a fingerprint was added, or the screen lock changed). " +
                (if (now.pin != null) "Open with your PIN or passphrase; eusafe will offer it again."
                 else if (now.wordsByChoice) "Open with the 24 words; eusafe will offer it again."
                 else "Choose a PIN below and type your 24 words once; the fingerprint can come back in the same step."))
        }
        val pin = now.pin
        if (pin != null && !platform.pinUsable(pin)) {
            // Only where another way in is certain; otherwise the wrap is left for a keystore that may yet answer.
            if (now.quick != null || now.wordsKept) {
                platform.dropPin(pin)
                now = now.copy(pin = null, fails = 0)
                saveRecord(now)
            }
            if (now.pin != null) pinDead = true
            fail("This ${platform.deviceWord} lost the key that guards your PIN or passphrase. " +
                (if (now.quick != null) "Open with the fingerprint, then set a new one in Settings › This ${platform.deviceWord}."
                 else if (now.pin == null) "Choose a new one below and type your 24 words once."
                 else "Open with the 24 words below; a new one is offered right after."))
        }
        return now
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

    /** The key ids a folder's vault uses (its header and its lines); null when the folder couldn't be read at all. */
    suspend fun keyIdsIn(ref: String): Set<String>? = withContext(Dispatchers.IO) {
        val f = platform.openFolder(ref) ?: return@withContext null
        runCatching { keyIdsOf(f) }.getOrNull()
    }

    /** What a folder holds against this vault's key id, read as [VaultSession.refresh] reads it. */
    internal enum class Holds { THIS, NOTHING, OTHER, NEWER }
    private fun holds(f: VaultFolder, keyId: String): Holds {
        val header = runCatching { com.eumeter.keys.core.Layout.parseHeader(f.readText(com.eumeter.keys.core.Layout.HEADER)) }.getOrNull()
        if (header != null && header.format > com.eumeter.keys.core.Layout.FORMAT) return Holds.NEWER
        header?.keyId?.let { return if (it == keyId) Holds.THIS else Holds.OTHER }
        val seen = com.eumeter.keys.core.Layout.idsIn(f)
        if (seen.later) return Holds.NEWER
        val ids = seen.keyIds
        return when { ids.isEmpty() -> Holds.NOTHING; keyId in ids -> Holds.THIS; else -> Holds.OTHER }
    }

    // (eusync's place holds nothing of a vault: may this vault be written there? Only on eusync's plain, FRESH "the
    // record holds none" (2026-12-21 recheck: a silent, older or stale eusync let a second vault's header be written and
    // sent over the first), and a vault it says is on its way is waited for: [eusyncRefusal], for a new vault and a
    // changed folder alike.)

    /** Why eusync can't say now, in words a person can act on; null when nothing stands in its way. */
    private fun eusyncCannot(s: com.eumeter.common.VaultCarry.State): String? = when {
        !s.carrying -> "eusync isn't syncing your record on this ${platform.deviceWord} yet: open eusync and join your record, then try again. Nothing was changed."
        s.why != null -> "eusync couldn't sync just now (${s.why}). Nothing was changed; try again when it can."
        else -> null
    }

    /**
     * eusync asked to carry now, and its answer once that pass has ended (its [VaultCarry.State.at] moved past the one
     * it gave when asked), or as soon as it says the record holds a vault. Null: no answer, or no pass ended in
     * [EUSYNC_WAIT_MS]: nothing it said is fresh.
     */
    private suspend fun freshEusync(stopWhen: () -> Boolean = { false }): com.eumeter.common.VaultCarry.State? {
        if (!platform.eusyncHere) return null
        // when the last pass ended, asked before the carry (an eusync that carries before answering is fresh at once);
        // an eusync not running answers only the carry, which starts it: then its own "running" marks the new pass
        val first = askEusync(carry = false)
        var s = askEusync(carry = true) ?: return null
        val before = first?.at ?: if (s.running) s.at else return null
        val start = clock()
        while (true) {
            if (s.stored == true || stopWhen()) return s
            if (eusyncCannot(s) != null) return s          // it said why it can't: no point waiting (third pass)
            if (!s.running && s.at > before) return s
            if (clock() - start >= EUSYNC_WAIT_MS) return null
            kotlinx.coroutines.delay(EUSYNC_POLL_MS)
            s = askEusync(carry = false) ?: return null
        }
    }
    // (2026-12-25: a wait a person can meet, back from a trip while eusync is busy with the record, slow or only just
    // started. The words say what it is: eusafe is waiting, nothing was done, and the same press again is safe.)
    private val eusyncUnsure get() = "eusafe is still waiting on eusync: it hasn't said yet whether your record already holds an eusafe vault " +
        "(eusync may be busy syncing, or only just started). Nothing was changed and nothing was written there. " +
        "Trying again is safe: let eusync finish, then press this again."

    private fun keyIdsOf(f: VaultFolder): Set<String> {
        val ids = sortedSetOf<String>()
        com.eumeter.keys.core.Layout.parseHeader(f.readText(com.eumeter.keys.core.Layout.HEADER))?.keyId?.let { ids += it }
        ids += com.eumeter.keys.core.Layout.idsIn(f).keyIds
        return ids
    }

    /**
     * This device's record is damaged, but what was kept is still in its
     * private copy: the 24 words open it again, on a new record. Nothing is
     * set aside or deleted; the folder is chosen again afterwards (home asks).
     */
    fun repairDevice(words: String, secret: CharArray? = null, finger: Boolean = false) = work {
        val local = platform.localFolder()
        val ids = runCatching { keyIdsOf(local) }.getOrDefault(emptySet())
        if (ids.isEmpty()) { fail("Nothing readable is left on this ${platform.deviceWord}. If your vault has a backup folder, bring it back from there."); return@work }
        val found = phraseFor(words, ids)
        if (found == null) { fail("Those words don't open what is kept on this ${platform.deviceWord}. Check them against your paper, one by one."); return@work }
        val (p, change) = found
        val deviceId = DeviceRecord.newDeviceId()
        val keys = VaultKeys.of(p)
        // the way in first, as everywhere the words are typed to bring a vault in (2026-12-21)
        val typedWrap = if (secret == null) null else {
            val e = p.entropy()
            val w = try { wrapTyped(e, deviceId, secret) } finally { e.fill(0); secret.fill(' ') }
            if (w == null) { keys.wipe(); fail("That $typedWord couldn't be set on this ${platform.deviceWord}. Nothing was changed; try again."); return@work }
            w
        }
        protect?.opened(com.eumeter.keys.core.protect.ProtectKeys.of(p))
        // Kept with eusync before the damage: still kept with it (it used to leave eusync silently, "choose your folder again").
        // (the folder's own header says whose vault it is: lines alone could be anyone's, 2026-12-21 recheck)
        var carried = runCatching { platform.vaultBroughtHere() &&
            com.eumeter.keys.core.Layout.parseHeader(platform.openFolder(EUSYNC_REF)!!.readText(com.eumeter.keys.core.Layout.HEADER))?.keyId == keys.keyId }.getOrDefault(false)
        val folder = if (carried) platform.openFolder(EUSYNC_REF) else null
        var r = DeviceRecord(deviceId, keys.keyId, if (carried) EUSYNC_REF else "", if (carried) EUSYNC_LABEL else "", quickOffered = platform.quickAvailable(), lockMinutes = platform.lockMinutesFirst)
            .let { if (typedWrap != null) it.withTyped(typedWrap) else it }
        saveRecord(r)
        record = r
        var s = VaultSession(keys, deviceId, local, folder).also { it.roomsDir = platform.roomsDir() }
        s.refresh()
        var otherThere = false
        if (carried && s.folderStatus !is VaultSession.FolderStatus.Ok) {
            // changed under us: never said to be "kept in step" with a folder that refused it
            carried = false; otherThere = s.folderStatus is VaultSession.FolderStatus.OtherVault
            s.lock(); r = r.copy(folderRef = "", folderLabel = ""); saveRecord(r); record = r
            s = VaultSession(keys, deviceId, local, null).also { it.roomsDir = platform.roomsDir() }
            s.refresh()
        }
        protect?.started(deviceId)
        adopt(s)
        attention = null
        confirmedAt = clock(); freshAt = clock()
        if (typedWrap != null && finger && !platform.quickNeedsSecret && platform.quickAvailable()) {
            val e = p.entropy()
            val q = try { platform.enrolQuick(e, deviceId, null) } finally { e.fill(0) }
            if (q != null) { r = r.copy(quick = q, wordsByChoice = false); saveRecord(r); record = r }
        }
        if (carried) sendWithEusync()
        if (otherThere) { notice = "Opened. What you kept is here, but the copy in eusync now holds a different vault (other 24 words), so this one is not kept with eusync."
            screen = if (typedWrap == null && (platform.quickAvailable() || platform.offersPin)) Screen.Quick(p, settingUp = true) else { p.wipe(); Screen.Open }; return@work }
        notice = "Opened" + (if (change != null) ", one slip fixed: $change" else "") + ". What you kept is here" +
            (if (carried) ", still kept in step by eusync." else if (folder == null) "; choose your backup folder again." else ".") +
            (if (typedWrap != null) " From now on it opens with your $typedWord." else "")
        screen = if (typedWrap == null && (platform.quickAvailable() || platform.offersPin)) Screen.Quick(p, settingUp = true) else { p.wipe(); Screen.Open }
    }

    // ---- unlocking --------------------------------------------------------

    /** The platform's quick unlock: the phone's fingerprint, or (with [secret]) the desktop's passphrase. */
    fun unlockQuick(secret: CharArray?) {
        if (secret != null) { unlockTyped(secret); return }
        quickAsked = true
        work { try {
            val r = record?.let(::withoutDeadQuick)?.also { record = it } ?: return@work
            val q = r.quick ?: return@work
            if (platform.quickNeedsSecret) return@work
            // A cancelled prompt says nothing (the person did that); a finger the phone refused, the phone itself has said.
            val e = platform.unlockQuick(q, r.deviceId, null) ?: return@work
            openWith(e)
        } finally { quickAsked = false } }
    }
    @Volatile private var quickAsked = false

    /**
     * THE FINGERPRINT ASKED FOR BY ITSELF, WHENEVER THE LOCKED PAGE IS IN FRONT OF SOMEBODY (2026-12-27, docs/EUSAFE.md §14.54).
     * It was asked for once, as the page came up; and where eusafe locked because the phone's screen went off, that was with
     * the screen dark: Android refused it, and whoever came back found the page without the question. So it is asked again
     * each time eusafe comes into sight ([timesShown]), and never twice at once.
     */
    fun askQuick() { if (!quickAsked) unlockQuick(null) }
    /** How many times eusafe's screen has come into sight ([shown]); not [cameFront], which is a computer's window and holds an Enter back. */
    var timesShown by mutableStateOf(0); private set

    /** A typed PIN or passphrase. */
    fun unlockTyped(secret: CharArray) = work {
        record?.let(::withoutDeadQuick)?.also { record = it }
        val e = tryTyped(secret) ?: return@work
        // The phone threw the fingerprint's key away (or a reader has appeared since): offered once more, now.
        val r = record
        val offer = r != null && offersQuick && r.quick == null && !r.quickOffered && !platform.quickNeedsSecret && platform.quickAvailable()
        openWith(e, if (offer) Phrase(e) else null)
    }

    fun unlockPhrase(text: String) = work {
        val r = record ?: return@work
        val found = phraseFor(text, setOf(r.keyId))
        if (found == null) { fail("Those words don't open this vault."); return@work }
        val (p, change) = found
        if (change != null) notice = "Opened, one slip fixed: $change."
        // JUDGED WITHOUT A WRITE (2026-12-25, docs/EUSAFE.md §14.51): 256 bits need no count of tries, and this is the last
        // way in on a device too full to write one. Typed whole and right, the words are plainly kept, and the PIN's
        // wrong tries count for nothing after them: written afterwards where that can be.
        saveIfItCan((record ?: r).copy(fails = 0, wordsKept = true), clearTries = true)
        lastFailAt = 0
        openWith(p.entropy(), p, byWords = true)
    }

    /**
     * The 24 words AND a PIN or passphrase (and the fingerprint), typed on the same locked page by a device that has no
     * other way in yet (2026-12-21, Jim: "I enter[ed] the 24 words once ... next day find absolutely no sign of that
     * no progress no access and no way to bypass the full thing"). The way in is set first, from the words just
     * checked; then the vault opens. The words are never needed here again.
     */
    /** The locked page's "Keep opening with my 24 words": the person's choice, kept, and the vault opened with them. */
    fun unlockPhraseByChoice(text: String) = work {
        val r = record ?: return@work
        val found = phraseFor(text, setOf(r.keyId))
        if (found == null) { fail("Those words don't open this vault."); return@work }
        val (p, change) = found
        val kept = saveIfItCan((record ?: r).copy(wordsByChoice = true, fails = 0, wordsKept = true), clearTries = true)
        if (change != null) notice = "Opened, one slip fixed: $change."
        if (!kept) notice = "Opened" + (change?.let { ", one slip fixed: $it" } ?: "") + ". That you want to go on with the 24 words could not be written down (is this ${platform.deviceWord}'s storage full?), so eusafe asks again next time."
        openWith(p.entropy(), null)
    }

    fun unlockPhraseSetting(text: String, secret: CharArray, finger: Boolean) = work {
        withContext(Dispatchers.IO) { runCatching { platform.loadDevice() }.getOrNull() }?.let { record = it }
        val r = record ?: run { secret.fill(' '); return@work }
        val found = phraseFor(text, setOf(r.keyId))
        if (found == null) { secret.fill(' '); fail("Those words don't open this vault."); return@work }
        val (p, change) = found
        val e = p.entropy()
        try {
            val w = try { wrapTyped(e, r.deviceId, secret) } finally { secret.fill(' ') }
            // (the words are right: the vault opens whether or not the new way in can be made and written, and which it is is said)
            if (w == null || !saveIfItCan((record ?: r).withTyped(w).copy(fails = 0, wordsKept = true), clearTries = true)) {
                openWith(e.copyOf(), null)
                if (isOpen) notice = "Opened. Your $typedWord could NOT be set: this ${platform.deviceWord} would not take it (is its storage full?). Free some space, then set it in Settings › This ${platform.deviceWord}."
                return@work
            }
            if (finger && !platform.quickNeedsSecret && platform.quickAvailable()) {
                val q = platform.enrolQuick(e, r.deviceId, null)
                if (q == null || !saveIfItCan(record!!.copy(quick = q, quickOffered = true, wordsByChoice = false))) notice = "Fingerprint wasn't turned on; it can be turned on in Settings › This ${platform.deviceWord}."
            }
            notice = listOfNotNull("Your $typedWord is set: from now on it opens eusafe here, not the 24 words.", notice,
                change?.let { "One slip in the words was fixed: $it." }).joinToString(" ")
            openWith(e.copyOf(), null)
        } finally { e.fill(0); p.wipe() }
    }

    /** [typed]: the phrase when it was typed for this unlock; wiped here, or handed to the offer screen. */
    private suspend fun openWith(entropy: ByteArray, typed: Phrase? = null, byWords: Boolean = false) {
        val r = record ?: run { entropy.fill(0); typed?.wipe(); return }
        // the backup keys, from the same words, held while open (Protect keeps them on the device only once switched on)
        val pk = if (protect != null && VaultKeys.keyIdOf(entropy) == r.keyId) com.eumeter.keys.core.protect.ProtectKeys.of(entropy) else null
        val keys = try { VaultKeys.of(entropy) } finally { entropy.fill(0) }
        pk?.let { protect?.opened(it) }
        if (keys.keyId != r.keyId) { keys.wipe(); typed?.wipe(); fail("That opens a different vault."); return }
        val folder = r.folderRef.takeIf { it.isNotEmpty() }?.let { platform.openFolder(it) }
        val s = VaultSession(keys, r.deviceId, platform.localFolder(), folder).also { it.roomsDir = platform.roomsDir() }
        carrySeen = carryNow(r); carrySent = carryAll(r)
        if (r.folderRef == EUSYNC_REF) askCarryQuietly()
        s.refresh()
        if (folder == null && r.folderRef.isNotEmpty()) {
            fail("Your backup folder can't be reached right now; changes wait on this ${platform.deviceWord}.")
        }
        // (a vault still open here, with a key of its own, is wiped before the new one takes its place: an unlock asked
        // in the middle of a lock on another thread found the old one still there, and its key then stayed in memory
        // with nothing left that would ever wipe it; 2026-12-23)
        session?.lock()
        adopt(s)
        confirmedAt = clock(); freshAt = clock()
        // NO EASIER WAY IN HERE AT ALL (no PIN, no fingerprint, no passphrase): the 24 words were the only way, so
        // the page to choose one comes EVERY time they open it, until one is chosen (2026-12-21, Jim: "can't need
        // the full recovery phrase every f***ing time that's insane"). The set-up's offer came once and was marked
        // as made whether or not it was taken; left half-way (the app put away, a fingerprint not taken), the phone
        // asked for all 24 words at every opening and never offered anything again.
        val noWayIn = r.quick == null && r.pin == null && !r.wordsByChoice
        if (typed != null && offersQuick && noWayIn && (platform.quickAvailable() || platform.offersPin)) {
            screen = Screen.Quick(typed, settingUp = true)
        }
        // The words typed while a PIN or passphrase exists: it was forgotten, or its key is gone. A new one now, with
        // the words in hand (it used to mean the words at every opening, or a trick through Settings).
        else if (typed != null && byWords && offersQuick && typedOf(r) != null && (platform.quickNeedsSecret || platform.offersPin)) {
            // (the fingerprint is offered on the same page, beside the new PIN: that counts as its one offer)
            if (!r.quickOffered && r.quick == null && !platform.quickNeedsSecret && platform.quickAvailable()) {
                saveIfItCan((record ?: r).copy(quickOffered = true))
            }
            screen = Screen.Quick(typed, renew = true)
        }
        // The one unasked offer of quick unlock beside a PIN: right after the words (or the
        // PIN) were typed here for the first time, while they are in hand.
        // Accepted or not, it is never offered by itself again (Settings has the switch).
        else if (typed != null && offersQuick && r.quick == null && !r.quickOffered && !platform.quickNeedsSecret && platform.quickAvailable()) {
            saveIfItCan(r.copy(quickOffered = true))
            screen = Screen.Quick(typed)
        } else {
            typed?.wipe()
            screen = Screen.Open
        }
        attention = null
        if (hiddenAt != null) armHidden()   // opened while out of sight: the grace still counts
        dropWaitedLong()
        val waiting = whenOpened.map { it.f }; whenOpened.clear()
        // Off the main thread: a waiting save takes the vault's lock, which the
        // unlock that called this still holds until the main thread is free.
        // (what waited says for itself how it went, [onNextOpen]; one that throws is said here, never swallowed)
        scope.launch(Dispatchers.IO) { waiting.forEach { w -> runCatching(w).onFailure { fail("Something that waited for eusafe to be unlocked was not done: ${it.message ?: it.javaClass.simpleName}.") } } }
    }

    // ---- the open vault -----------------------------------------------------

    fun refresh() = work { session?.let { it.refresh(); adopt(it) } }

    /**
     * [openedIn]: where the entry was when its editor was opened ([com.eumeter.keys.core.EntryHistory.place]); null for a
     * new one. A save never lands anywhere else (2026-12-25, docs/EUSAFE.md §14.48): if the entry has since come to
     * stand in another place, nothing is written and the person is told.
     */
    fun save(uid: String?, draft: EntryDraft, openedIn: String? = null, then: (String) -> Unit = {}) = work {
        val s = session ?: run { fail(LOCKED_FIRST); return@work }
        val id = try { s.save(uid, draft, openedIn = openedIn) } catch (x: VaultSession.MovedSinceOpened) { fail(x.message ?: "This entry is no longer where it was. Nothing was saved."); return@work }
        adopt(s)
        withContext(Dispatchers.Main) { then(id) }
    }

    // ---- bringing a vault in -------------------------------------------------

    /** What a chosen export holds, shown before anything is written. */
    var importPreview by mutableStateOf<com.eumeter.keys.core.Import.Batch?>(null); private set

    /** What bringing [importPreview] in would do, item by item ([VaultSession.planImport]); nothing is written by looking. */
    var importPlan by mutableStateOf<List<VaultSession.Planned>>(emptyList()); private set
    /** The file the preview was read from, for the reminder afterwards. */
    private var importFile: LockPlatform.PickedFile? = null

    /**
     * Read a chosen file for what it is: told from its own bytes, never from its name and never asked
     * ([com.eumeter.keys.core.Import.readAny]). eusafe's own encrypted export waits for its passphrase.
     */
    fun readImport(name: String, open: () -> java.io.InputStream) = work {
        importSealed = null; importSealedFiles = null; importLocked = null; importCodes = null; importPlan = emptyList(); lastImport = null
        importFile = platform.pickedFile()
        val batch = try {
            when (val r = com.eumeter.keys.core.Import.readAny(name, open)) {
                is com.eumeter.keys.core.Import.Read.Plain -> r.batch
                // eusafe's own encrypted export: its passphrase is asked for first (openImport).
                is com.eumeter.keys.core.Import.Read.Sealed -> { importSealed = r.text; importSealedFiles = r.files; null }
                // another app's file with a password of its own (an authenticator's backup): asked for first (openLocked)
                is com.eumeter.keys.core.Import.Read.Locked -> { importLocked = r; null }
            }
        } catch (e: Exception) {
            fail("Couldn't read that file: ${e.message ?: e.javaClass.simpleName}."); null
        }
        look(batch)
    }

    private fun look(given: com.eumeter.keys.core.Import.Batch?) {
        // an authenticator's codes are placed by their keys first: what is here already, what goes into a login here
        val placed = given?.takeIf { it.codes }?.let { com.eumeter.keys.core.Authenticators.place(it, vault) }
        val batch = placed?.fresh ?: given
        importCodes = placed
        importPlan = batch?.let { b -> session?.planImport(b.items, strangers = true) }.orEmpty()
        importPreview = batch
    }

    /** Where the codes of an authenticator's file go ([com.eumeter.keys.core.Authenticators.place]); null for any other file. */
    var importCodes by mutableStateOf<com.eumeter.keys.core.Authenticators.Placing?>(null); private set

    /** Another app's protected file that was chosen (an authenticator's backup), waiting for its password; memory only. */
    var importLocked by mutableStateOf<com.eumeter.keys.core.Import.Read.Locked?>(null); private set

    fun openLocked(password: CharArray) = work {
        val l = importLocked ?: run { password.fill(' '); return@work }
        val b = try { l.open(password) } catch (e: OutOfMemoryError) {
            fail("Couldn't open that file: it asks for more memory than this device has free."); return@work
        } catch (e: StackOverflowError) {
            fail("Couldn't open that file: what is inside is nested too deeply to be a list of codes."); return@work
        } catch (e: Exception) {
            fail("Couldn't open that file: ${e.message ?: e.javaClass.simpleName}."); return@work
        } finally { password.fill(' ') }
        if (b == null) { fail("That password doesn't open this file."); return@work }
        importLocked = null
        look(b)
    }

    /** An encrypted eusafe export that was chosen, waiting for its passphrase; memory only. */
    var importSealed by mutableStateOf<String?>(null); private set
    /** The sealed files that came in the same archive as [importSealed] (an export "with its files"); read again from the chosen file when brought in. */
    private var importSealedFiles: com.eumeter.keys.core.Import.Files? = null

    fun openImport(passphrase: CharArray) = work {
        val text = importSealed ?: run { passphrase.fill(' '); return@work }
        val b = try { com.eumeter.keys.core.Export.openSealed(text, passphrase, importSealedFiles) } catch (e: Exception) {
            fail("Couldn't read that export: ${e.message ?: e.javaClass.simpleName}."); return@work
        } finally { passphrase.fill(' ') }
        if (b == null) { fail("That passphrase doesn't open this export."); return@work }
        importSealed = null; importSealedFiles = null
        look(b)
    }

    fun cancelImport() { importPreview = null; importSealed = null; importSealedFiles = null; importLocked = null; importCodes = null; importPlan = emptyList() }

    // ---- taking a vault out ---------------------------------------------------

    /** When a FRESH proof was last given ([fresh], or the unlock itself); null while locked. */
    private var freshAt: Long? = null
    private fun isFresh(): Boolean = isOpen && freshAt?.let { clock() - it in 0..FRESH_MS } == true

    /**
     * Every live entry as CSV — plain text, which the screen has said. Only
     * within [FRESH_MS] of a fresh unlock; null (and why) otherwise.
     */
    fun exportCsv(): ByteArray? {
        // (from the open vault itself, taken BEFORE the look at the lock: what the pages show is emptied by a lock at
        // once, and an export made at that moment was an empty file, said to be saved; 2026-12-23)
        val vault = session?.state
        if (vault == null || !isFresh()) { fail("Unlock again to export."); return null }
        // a site's password settings hold nothing to export as a row; a made password does (a site may have it).
        // Every kind is a row, archived ones too (marked so in eusafe's own column).
        return com.eumeter.keys.core.Export.csv(vault.live.filter { it.current.kind != EntryVersion.KIND_SITE && it.current.kind != com.eumeter.keys.core.Breach.KIND && !com.eumeter.keys.core.Sharing.inner(it.current.kind) }.map { it.current }).toByteArray(Charsets.UTF_8)
    }

    /** Everything, sealed with [passphrase] (wiped here). The same rule as [exportCsv]. */
    fun exportSealed(passphrase: CharArray): ByteArray? = try {
        val vault = session?.state
        if (vault == null || !isFresh()) { fail("Unlock again to export."); null }
        else com.eumeter.keys.core.Export.sealed(vault.entries, passphrase, System.currentTimeMillis()).toByteArray(Charsets.UTF_8)
    } finally { passphrase.fill(' ') }

    /** How many files are on entries (not those taken off), and their size together: what an export "with its files" carries. */
    val keptFiles: Pair<Int, Long> get() = vault.entries.flatMap { it.files }.filter { it.usable }.distinctBy { it.id }.let { it.size to it.sumOf { f -> f.size } }

    /**
     * Everything WITH the files kept with entries, as one archive written straight to [out]
     * ([com.eumeter.keys.core.Export.withFiles]): the sealed export and, beside it, each file still sealed as it
     * lies in the vault. Called off the main thread by the save button; throws to say why not. The same rule as
     * [exportCsv]. [passphrase] is wiped here. Files whose bytes are not on this device are named afterwards.
     */
    fun exportWithFiles(passphrase: CharArray, out: java.io.OutputStream) {
        try {
            val vault = session?.state
            if (vault == null || !isFresh()) { fail("Unlock again to export."); throw IllegalStateException("unlock again to export") }
            val local = platform.localFolder()
            val missing = com.eumeter.keys.core.Export.withFiles(vault.entries, passphrase, System.currentTimeMillis(), out, open = { ref -> runCatching { local.openBlob(ref.blobName) }.getOrNull() })
            if (missing.isNotEmpty()) fail("The copy is saved, but WITHOUT ${counted(missing.size, "file", "files")} whose contents are not on this ${platform.deviceWord}: " +
                missing.take(5).joinToString(", ") { it.name } + (if (missing.size > 5) ", …" else "") + ". Their entries are in it.")
        } finally { passphrase.fill(' ') }
    }

    // ---- files kept with entries ------------------------------------------------

    /** Why a file is not here, in words ([VaultSession.whyNotHere]); "" while locked. */
    fun whyNotHere(ref: com.eumeter.keys.core.FileRef): String = session?.whyNotHere(ref).orEmpty()

    /** Add the chosen file to an entry: sealed as it is read, never held whole. */
    fun addFile(uid: String, name: String, open: () -> java.io.InputStream, replacing: String? = null) = work {
        val s = session ?: run { fail(LOCKED_FIRST); return@work }
        try {
            val ref = open().use { s.addFile(uid, name, java.io.BufferedInputStream(it, 64 * 1024), replacing = replacing) }
            notice = if (replacing == null) "\"${ref.name}\" is kept with this entry." else "Replaced by \"${ref.name}\". The earlier file is among the removed files below."
        } catch (e: Exception) {
            fail("Not added: ${e.message ?: e.javaClass.simpleName}.")
        } finally { adopt(s) }
    }

    fun removeFile(uid: String, fileId: String) = fileChange("Not removed") { it.removeFile(uid, fileId) }
    fun putBackFile(uid: String, fileId: String) = fileChange("Not put back") { it.putBackFile(uid, fileId) }
    fun eraseFile(uid: String, fileId: String) = fileChange("Not erased") { it.eraseFile(uid, fileId) }

    private fun fileChange(notDone: String, block: (VaultSession) -> Unit) = work {
        val s = session ?: run { fail(LOCKED_FIRST); return@work }
        try { block(s) } catch (e: Exception) { fail("$notDone: ${e.message ?: e.javaClass.simpleName}.") } finally { adopt(s) }
    }

    /**
     * [ref]'s bytes are on this device and whole, or this throws with why not in words. A copy here that does not
     * check is fetched again from the folder once ([VaultSession.mendFile]) before giving up. Checked BEFORE a
     * byte is handed anywhere: what is opened or saved is the whole file or nothing.
     */
    private fun whole(s: VaultSession, ref: com.eumeter.keys.core.FileRef) {
        try { s.readFile(ref, null) } catch (e: com.eumeter.keys.core.BlobException) {
            if (!s.mendFile(ref)) throw e
            s.readFile(ref, null)
        }
    }

    /** The file's bytes into [out], for "Save a copy": called off the main thread by the save button; throws to say why not. */
    fun writeFile(ref: com.eumeter.keys.core.FileRef, out: java.io.OutputStream) {
        val s = session ?: throw IllegalStateException("eusafe is locked")
        try { whole(s, ref); s.readFile(ref, out) } finally { filesHere = s.filesHere }
    }

    /** True once a file was opened in another app since the last lock: its unsealed copy lies in eusafe's temporary place until the lock. */
    var filesOpened by mutableStateOf(false); private set

    /** Open [ref] with the person's own app for such files ([LockPlatform.openFile]). The caller has asked [confirmSecret]. */
    fun openFile(ref: com.eumeter.keys.core.FileRef) = work {
        val s = session ?: return@work
        val why = try {
            whole(s, ref)
            sweep?.await(); sweep = null   // (it removes everything in the place this file goes to)
            openedAny = true
            platform.openFile(ref.name, ref.type) { out -> s.readFile(ref, out) }.also { if (it == null) filesOpened = true }
        } catch (e: Exception) { e.message ?: e.javaClass.simpleName } finally { filesHere = s.filesHere }
        if (why != null) fail("\"${ref.name}\" was not opened: ${why.trimEnd('.')}.")
    }

    /** True from the first file this model handed to [LockPlatform.openFile] until its copies were removed. */
    @Volatile private var openedAny = false

    /** No unsealed copy of a file outlives the open vault. (Only a model that opened one clears: autofill's has none to clear.) */
    private fun clearOpened() {
        filesOpened = false
        if (openedAny) Thread({ runCatching { platform.clearOpened() } }, "eusafe-clear-opened").start()
    }

    /** What the last import of this sitting did, with the file it came from: shown until the page is left or another file chosen. */
    class ImportDone(val source: String, val report: VaultSession.ImportReport, val file: LockPlatform.PickedFile?, val fileGone: Boolean = false, val undone: VaultSession.UndoReport? = null,
                     /** From an authenticator's file: codes put into logins that were here, and codes left alone because they were here. */
                     val codesPlaced: Int = 0, val codesHere: Int = 0,
                     /** By name: what the file held and was not brought in, with why; and what was skipped as already here. Names only, never what they hold. */
                     val missed: List<com.eumeter.keys.core.Import.Missed> = emptyList(), val skipped: List<String> = emptyList(),
                     /** What the look before the yes warned of and said stays behind, said again on the result. */
                     val warnings: List<String> = emptyList(), val left: List<String> = emptyList())
    var lastImport by mutableStateOf<ImportDone?>(null); private set

    /** The yes after the look: one write ([VaultSession.importItems]), exactly what [importPlan] said. */
    fun runImport() = work {
        val s = session ?: run { fail(LOCKED_FIRST); return@work }
        val b = importPreview ?: return@work
        val codes = importCodes
        var placed = 0
        val r = try {
            (if (b.items.isEmpty() && codes != null) VaultSession.ImportReport(0, 0, 0) else s.importItems(b.items, from = b.source, strangers = true, files = b.files)).also {
                // a code that plainly belongs to a login here goes into it, as an edit of that login (its history keeps how it was)
                codes?.into?.forEach { (h, item) ->
                    val cur = s.state.entry(h.uid)?.takeIf { !it.deleted && it.share == null }?.current
                    if (cur != null && cur.totp.isBlank()) { s.save(h.uid, EntryDraft.of(cur).copy(totp = item.draft.totp), openedIn = h.place); placed++ }
                }
            }
        } finally { adopt(s) }
        val skipped = importPlan.filter { it.doing == VaultSession.Doing.SAME || it.doing == VaultSession.Doing.TWIN }.map { it.item.draft.title.ifBlank { "(no name)" } }
        val notTaken = importPlan.filter { it.doing == VaultSession.Doing.NOT_TAKEN }.map { com.eumeter.keys.core.Import.Missed(it.item.draft.title.ifBlank { "(no name)" }, it.why ?: "one of eusafe's own records") }
        importPreview = null; importPlan = emptyList(); importCodes = null
        lastImport = ImportDone(b.source, r, importFile, codesPlaced = placed, codesHere = codes?.already ?: 0, missed = b.missed + notTaken, skipped = skipped, warnings = b.warnings, left = b.left)
        notice = "From ${b.source}: " + listOfNotNull("${r.added} new", "$placed put into logins you have".takeIf { placed > 0 }, "${r.updated} updated".takeIf { r.updated > 0 }, "${r.unchanged + r.twins + (codes?.already ?: 0)} already here",
            counted(r.files, "file", "files").takeIf { r.files > 0 }).joinToString(", ") + "."
        // (said to stay: something the file held is not in eusafe)
        if (b.missed.isNotEmpty()) fail("Brought in from ${b.source}, but ${counted(b.missed.size, "item was", "items were")} NOT. This page names ${if (b.missed.size == 1) "it" else "them"} and says why.")   // (no names here: a notice can outlast the lock)
        if (r.filesLeft.isNotEmpty()) fail("Brought in from ${b.source}, but ${counted(r.filesLeft.size, "file was", "files were")} not: ${r.filesLeft.take(3).joinToString("; ")}${if (r.filesLeft.size > 3) "; …" else ""}. The entries themselves are in.")
        importDone = true
    }

    /** Take an import back as a whole ([VaultSession.undoImport]): what it added goes to Deleted, what it changed says again what it said before. */
    fun undoImport(id: String) = work {
        val s = session ?: run { fail(LOCKED_FIRST); return@work }
        val r = try { s.undoImport(id) } catch (e: Exception) { fail("Couldn't undo that import: ${e.message ?: e.javaClass.simpleName}."); return@work }
        adopt(s)
        lastImport = lastImport?.takeIf { it.report.id == id }?.let { ImportDone(it.source, it.report, it.file, it.fileGone, r, it.codesPlaced, it.codesHere, it.missed, it.skipped, it.warnings, it.left) } ?: lastImport
        notice = "Import undone: ${counted(r.removed, "entry", "entries")} moved to Deleted" + (if (r.putBack > 0) ", ${r.putBack} put back as before" else "") +
            (if (r.leftChanged > 0) ", ${r.leftChanged} changed since and left as ${if (r.leftChanged == 1) "it is" else "they are"}" else "") + "."
    }

    /** Delete the export file the last import was read from. Only ever called from the person's own yes. */
    fun deleteImportFile() = work {
        val d = lastImport ?: return@work
        val delete = d.file?.delete ?: return@work
        val why = withContext(Dispatchers.IO) { try { delete() } catch (e: Exception) { e.message ?: e.javaClass.simpleName } }
        if (why == null) { lastImport = ImportDone(d.source, d.report, d.file, true, d.undone, d.codesPlaced, d.codesHere, d.missed, d.skipped, d.warnings, d.left); notice = "The export file is deleted." }
        else fail("Couldn't delete ${d.file.where}: $why. Delete it yourself.")
    }

    /** Set after an import, so the screen keeps reminding to delete the plain-text export. */
    var importDone by mutableStateOf(false)

    // ---- how entries are organised (2026-12-14) -----------------------------------

    /** Favourite, tags, archived: a new version of the entry with the marks [change] gives; [then] once it is written. */
    fun mark(uid: String, then: () -> Unit = {}, change: (com.eumeter.keys.core.Marks) -> com.eumeter.keys.core.Marks) = work {
        val s = session ?: return@work
        s.mark(uid, change); adopt(s)
        withContext(Dispatchers.Main) { then() }
    }

    /** Out of the lists and out of filling, or back. Said, since the entry leaves the list it was in. */
    fun archive(uid: String, on: Boolean) = mark(uid, then = { notice = if (on) "Archived. It is under Archived on home, and can be put back." else "Put back among your entries." }) { it.copy(archived = on) }

    /** Every tag in use on what is kept, the most used first (then the most recently used entry's). Never by name. */
    fun tagsInUse(): List<String> {
        val count = LinkedHashMap<String, Int>()
        for (h in byUse(vault.kept)) for (t in h.current.tags) count.merge(t, 1, Int::plus)
        return count.entries.sortedByDescending { it.value }.map { it.key }
    }

    /** The kinds' lists folded shut on home (their ids); memory only, so home is as it was left until eusafe closes. */
    var foldedKinds by mutableStateOf(emptySet<String>())

    /** After how many years without a change Password health calls a password old; 0 = age is not looked at. */
    fun setHealthOldYears(y: Int) = work {
        val r = record ?: return@work
        if (y !in com.eumeter.keys.core.Health.OLD_CHOICES) return@work
        val updated = r.copy(healthOldYears = y); saveRecord(updated); record = updated
    }

    /** The known-breach check (docs/EUSAFE.md §14.9): its switch is this device's, off until the person turns it on. */
    val breach = BreachCheck(this)

    fun setBreachOn(on: Boolean) = work {
        val r = record ?: return@work
        val updated = r.copy(breachOn = on); saveRecord(updated); record = updated
        if (!on) breach.off()
    }

    /** A run of the check began here at [at]: kept in this device's record, so a quiet run starts at most once a day. */
    internal fun breachRan(at: Long) = work {
        val r = record ?: return@work
        val updated = r.copy(breachRunAt = at); saveRecord(updated); record = updated
    }

    /** A Wi-Fi network read from a QR code, waiting to be opened in a new entry's editor; memory only. */
    var scannedWifi by mutableStateOf<com.eumeter.keys.core.WifiQr.Network?>(null)

    /** [openedIn]: as [restore]'s. */
    fun delete(uid: String, openedIn: String? = null) = work { session?.let { it.delete(uid, openedIn); adopt(it) } ?: fail(LOCKED_FIRST) }
    fun undelete(uid: String, openedIn: String? = null) = work { session?.let { it.undelete(uid, openedIn); adopt(it) } ?: fail(LOCKED_FIRST) }
    /** [openedIn]: where the entry whose history was open is ([com.eumeter.keys.core.EntryHistory.place]); the version goes back there and nowhere else. */
    fun restore(v: EntryVersion, openedIn: String? = null) = work { session?.let { it.restore(v, openedIn); adopt(it) } ?: fail(LOCKED_FIRST) }

    /** eusafe is asking eusync whether the record already holds a vault (shown where Keep it with eusync was pressed). */
    var eusyncChecking by mutableStateOf(false); private set

    private val otherInEusync get() = "eusync already holds a different eusafe vault (made with other 24 words, most likely on your other device). " +
        "This vault was not sent, so nothing of that one is changed. To use that vault here instead: keep what is in this one " +
        "(Settings › Export), then Settings › Recovery › Keep a copy outside this ${platform.deviceWord} › Choose a backup folder (so nothing is only here), then Settings › Remove " +
        "from this ${platform.deviceWord}, and choose Open your vault on the first page."

    /**
     * eusync's place: this vault goes there only if it holds this vault already, or on eusync's plain, FRESH "the
     * record holds none" (2026-12-21 recheck: a silent or stale eusync let a second vault be written and sent over the
     * first; a vault of the record not yet brought here was taken for "a different vault" without a look). Asked
     * OUTSIDE the vault's lock (third pass: held for up to a minute, it stopped eubrowser's saves and the lock's wipe);
     * the short write after it takes the lock and looks again.
     */
    fun changeFolder(ref: String, label: String) {
        if (ref != EUSYNC_REF) { work { changeFolderNow(ref, label) }; return }
        if (eusyncChecking || busy) return
        val keyId = record?.keyId ?: return
        eusyncChecking = true
        scope.launch {
            // back from a trip (Travel): eusync carries the vault on this device again. Said every time; it costs nothing where it already does.
            val why = try { eusyncAct(com.eumeter.common.VaultCarry.TAKE); withContext(Dispatchers.IO) { eusyncRefusal(keyId) } } finally { eusyncChecking = false }
            if (why != null) fail(why) else work { changeFolderNow(ref, label) }
        }
    }

    /** Null: eusync's place may take this vault. Otherwise why not, in words. */
    private suspend fun eusyncRefusal(keyId: String): String? {
        val folder = platform.openFolder(EUSYNC_REF) ?: return "eusafe's place for eusync can't be reached on this ${platform.deviceWord}. Nothing was changed."
        fun now() = runCatching { holds(folder, keyId) }.getOrDefault(Holds.NOTHING)
        var h = now()
        if (h == Holds.NOTHING) {
            val st = freshEusync(stopWhen = { now() != Holds.NOTHING })
            h = now()
            if (h == Holds.NOTHING && st != null) eusyncCannot(st)?.let { return it }
            if (h == Holds.NOTHING && st?.stored == true) {
                // the record holds a vault that has not reached this device yet: wait for it, then compare
                val start = clock()
                while (h == Holds.NOTHING && clock() - start < EUSYNC_WAIT_MS) { kotlinx.coroutines.delay(EUSYNC_POLL_MS); h = now() }
                if (h == Holds.NOTHING) return "eusync says your record holds an eusafe vault, and it hasn't reached this ${platform.deviceWord} yet: " +
                    "eusafe is still waiting on eusync. Nothing was changed. Trying again is safe: let eusync finish syncing, then press this again."
            } else if (h == Holds.NOTHING && (st == null || !plainNo(st))) return eusyncUnsure
        }
        return when (h) {
            Holds.OTHER -> otherInEusync
            Holds.NEWER -> "eusync holds a vault written by a newer eusafe. Update eusafe on this ${platform.deviceWord} first. Nothing was changed."
            else -> null
        }
    }

    private suspend fun changeFolderNow(ref: String, label: String) {
        val r = record ?: return
        val old = session ?: run { fail("eusafe locked first; nothing was changed."); return }   // locked meanwhile: nothing is written, and it is said
        val folder = platform.openFolder(ref)
        if (folder == null) { fail("That folder can't be reached. Nothing was changed."); return }
        // looked at again under the lock: what eusync's place holds may have changed during the question
        if (ref == EUSYNC_REF) when (runCatching { holds(folder, r.keyId) }.getOrDefault(Holds.NOTHING)) {
            Holds.OTHER -> { fail(otherInEusync); return }
            Holds.NEWER -> { fail("eusync holds a vault written by a newer eusafe. Update eusafe on this ${platform.deviceWord} first. Nothing was changed."); return }
            else -> {}
        }
        // The same keys on the new folder: refresh copies every vault file this
        // device holds into it (its own, and others' that the folder lacks).
        val s = old.withFolder(folder)
        s.refresh()
        if (s.folderStatus is VaultSession.FolderStatus.OtherVault) {
            fail(if (ref == EUSYNC_REF) otherInEusync else "That folder holds a different vault (made with other 24 words). Nothing was changed there. " +
                "To use that vault here instead, recover it from that folder with its own words."); return
        }
        if (s.folderStatus !is VaultSession.FolderStatus.Ok) {
            fail("That folder couldn't be written" + ((s.folderStatus as? VaultSession.FolderStatus.Unavailable)?.let { " (${it.reason})" } ?: "") + ". Nothing was changed.")
            return
        }
        val updated = (record ?: r).copy(folderRef = ref, folderLabel = label)
        saveRecord(updated); record = updated
        session = s
        adopt(s)
        // (eusync: nothing is "kept" until eusync says it took it; the page follows that, [EusyncStanding])
        if (ref == EUSYNC_REF) sendWithEusync() else notice = "A copy of your vault is now kept in $label."
    }

    /** The vault kept with eusync ([LockPlatform.eusyncHere]): the same change as any folder, in its own words. */
    fun keepWithEusync() = changeFolder(EUSYNC_REF, EUSYNC_LABEL)
    val withEusync: Boolean get() = record?.folderRef == EUSYNC_REF

    /** How the vault stands with eusync, as eusync last said; null: it has not answered. [eusyncAsked]: it was asked at least once. */
    var eusync by mutableStateOf<com.eumeter.common.VaultCarry.State?>(null); private set
    var eusyncAsked by mutableStateOf(false); private set
    /** The person (or a page for them) asked for the vault to be carried, and eusync has not answered yet. */
    var eusyncAsking by mutableStateOf(false); private set

    suspend fun askEusync(carry: Boolean): com.eumeter.common.VaultCarry.State? {
        if (carry) eusyncAsking = true
        try {
            val s = withContext(Dispatchers.IO) { runCatching { platform.eusyncVault(carry) }.getOrNull() }
            eusync = s; eusyncAsked = true
            return s
        } finally { if (carry) eusyncAsking = false }
    }

    /** Ask eusync to carry the vault now, both ways. */
    fun sendWithEusync() { scope.launch { askEusync(carry = true) } }

    /** While a page shows how it stands: asked again and again, closely while something is happening. */
    suspend fun followEusync() {
        while (true) {
            if (!eusyncAsking) askEusync(carry = false)
            var waited = 0L
            while (waited < 8_000) { kotlinx.coroutines.delay(1_500); waited += 1_500; if (eusync?.running == true || eusyncAsking) break }
        }
    }

    // ---- the way in, handed from one device to another (docs/EUSAFE.md §14.24) -------------------------

    /** The new device's side, as its page shows it. */
    sealed interface HandNew {
        data object Off : HandNew
        /** Asked; nothing came back yet. */
        data object Waiting : HandNew
        /** The six figures to type into the other device. */
        data class Figures(val figures: String) : HandNew
        data class Failed(val why: String) : HandNew
    }
    var handNew by mutableStateOf<HandNew>(HandNew.Off); private set
    private var handNewJob: kotlinx.coroutines.Job? = null

    /** The side that has the vault. */
    sealed interface HandHave {
        data object Off : HandHave
        data object Waiting : HandHave
        /** The other device has shown its figures: they are typed here. */
        data object Typing : HandHave
        data object Done : HandHave
        data class Failed(val why: String) : HandHave
    }
    var handHave by mutableStateOf<HandHave>(HandHave.Off); private set
    private var handHaveJob: kotlinx.coroutines.Job? = null
    @Volatile private var handTyped: String? = null
    internal var handPollMs = 2_000L
    internal var handCarryMs = 10_000L
    internal var handSessionMs = com.eumeter.keys.core.Handover.SESSION_MS
    internal var handFiguresMs = com.eumeter.keys.core.Handover.FIGURES_MS

    private fun handRead(dir: java.io.File, name: String): JSONObject? = runCatching {
        val f = java.io.File(dir, name)
        if (!f.isFile || f.length() > com.eumeter.keys.core.Handover.MAX_FILE) null else com.eumeter.keys.core.Handover.parse(f.readText())
    }.getOrNull()
    /** Always later, by the file's own time, than what it replaces: eusync tells a changed file by its size and time ([com.eumeter.keys.core.CarriedFile]). */
    private fun handWrite(dir: java.io.File, name: String, text: String) { com.eumeter.keys.core.CarriedFile.write(java.io.File(dir, name), text) }
    /**
     * eusync has had one run going, or one waiting to start, for longer than a run takes ([handSlowMs]) while a
     * hand-over waits on it: the page says so and what to do, never "waiting" alone (docs/EUSAFE.md §14.36).
     */
    var handSlow by mutableStateOf(false); private set
    private var handBusySince = 0L
    private var handLookedAt = 0L
    internal var handSlowMs = 45_000L
    /** How long after the last message a hand-over asks eusync every [handCarryMs]; after that, half as often. */
    internal var handKeenMs = 3 * 60_000L
    private fun handEvery(news: Long) = if (clock() - news > handKeenMs) handCarryMs * 2 else handCarryMs

    /**
     * eusync is asked to carry now, unless it is at a run this moment. True: it was asked. False: it is busy, and is
     * looked at again at the next turn.
     *
     * WHAT IT SAID LAST IS NOT WHAT IT IS DOING NOW. Every answer to "carry" says "running" (the run was just queued),
     * and that answer stayed in [eusync] until some page asked again. The page that brings a vault to a new device
     * stops asking once the vault is there, so on it the first ask of a hand-over was also the last: each later step
     * waited for a sync nobody had asked for (Jim, 2026-12-23, on his phone: every step needed a Quick sync pressed
     * in eusync). So a "running" is asked about again before it is believed.
     */
    private suspend fun handCarry(): Boolean {
        if (eusyncAsking) return false
        if (eusync?.running == true) {
            // (a run in flight is looked at once a turn at most, also while the figures are typed and the turns are short)
            if (clock() - handLookedAt < handPollMs) return false
            handLookedAt = clock()
            askEusync(carry = false)
        }
        if (eusyncAsking) return false
        if (eusync?.running == true) {
            if (handBusySince == 0L) handBusySince = clock()
            handSlow = clock() - handBusySince > handSlowMs
            return false
        }
        handBusySince = 0L; handSlow = false
        askEusync(carry = true)
        return true
    }
    private fun handQuiet() { handBusySince = 0L; handLookedAt = 0L; handSlow = false }

    /**
     * THE NEW DEVICE asks the one that has the vault for its way in. [keyIds]: the vault eusync brought here; what
     * arrives must be that vault's. [then] gets the words' bytes as a phrase (the caller opens the vault with it, with
     * the PIN it chose before). Runs until it has them, fails, or [stopBringing].
     */
    fun bringFromOtherDevice(keyIds: () -> Set<String>, then: (Phrase) -> Unit) {
        handNewJob?.cancel()
        val dir = platform.handoverDir()
        if (dir == null) { handNew = HandNew.Failed("This works where eusync carries your vault, and eusync is not on this ${platform.deviceWord}. Type your 24 words instead."); return }
        handNew = HandNew.Waiting
        handNewJob = scope.launch {
            val h = com.eumeter.keys.core.Handover
            val mine = h.begin(System.currentTimeMillis())
            var leftWhy: String? = "left"
            try {
                withContext(Dispatchers.IO) { handWrite(dir, h.NEW, mine.ask) }
                handQuiet()
                val start = clock(); var carried = if (handCarry()) clock() else 0L; var revealed = false; var news = clock()
                while (true) {
                    if (clock() - start > handSessionMs) { leftWhy = "late"; handNew = HandNew.Failed("Your other device did not answer in time. Nothing was handed over. Check that eusync runs on both, then try again."); return@launch }
                    val m = withContext(Dispatchers.IO) { handRead(dir, h.HAVE) }
                    mine.ended(m)?.let { why ->
                        leftWhy = null
                        handNew = HandNew.Failed(when (why) {
                            "wrong" -> "The figures typed on your other device were not these. Nothing was handed over. Start again on both devices."
                            "late" -> "The figures were not typed in time. Nothing was handed over. Start again on both devices."
                            "other" -> "Another device asked at the same time, so your other device stopped. Nothing was handed over. Start again on both devices."
                            else -> "Your other device stopped. Nothing was handed over."
                        }); return@launch
                    }
                    val figures = mine.keyArrived(m)
                    if (figures != null && !revealed) {
                        withContext(Dispatchers.IO) { handWrite(dir, h.NEW, mine.reveal) }
                        revealed = true; handNew = HandNew.Figures(figures); carried = 0; news = clock()
                    }
                    val e = if (revealed) mine.sealedArrived(m) else null
                    if (e != null) {
                        // the same check the typed words get: it must be the vault that is here
                        val ok = try { VaultKeys.keyIdOf(e) in keyIds() } catch (t: Exception) { false }
                        if (!ok) { e.fill(0); leftWhy = "other"; handNew = HandNew.Failed("What your other device sent opens a different vault than the one eusync brought here. Nothing was changed."); return@launch }
                        leftWhy = null
                        withContext(Dispatchers.IO) { handWrite(dir, h.NEW, "{}") }
                        handNew = HandNew.Off
                        val p = try { Phrase(e) } finally { e.fill(0) }
                        then(p)
                        return@launch
                    }
                    if (clock() - carried >= handEvery(news) && handCarry()) carried = clock()
                    kotlinx.coroutines.delay(handPollMs)
                }
            } finally {
                handQuiet()
                mine.wipe()
                // what was asked is taken back, so nothing answers it later (the keys are gone with this in any case)
                leftWhy?.let { why -> runCatching { handWrite(dir, com.eumeter.keys.core.Handover.NEW, com.eumeter.keys.core.Handover.end(mine.id, why)) }; if (handNew !is HandNew.Failed) handNew = HandNew.Off }
            }
        }
    }
    fun stopBringing() { handNewJob?.cancel(); handNewJob = null; if (handNew !is HandNew.Failed) handNew = HandNew.Off }
    fun clearBringing() { handNewJob?.cancel(); handNewJob = null; handNew = HandNew.Off }

    /** Why a hand-over cannot start from this device; null: it can. */
    fun handHaveRefusal(): String? = when {
        !isOpen -> "eusafe is locked."
        !withEusync -> "This works where eusync carries your vault to your other devices. Here it is kept ${if (record?.folderRef.isNullOrEmpty()) "on this ${platform.deviceWord} only" else "in a folder of your choosing"}: on the other device, type your 24 words."
        platform.handoverDir() == null -> "eusync is not on this ${platform.deviceWord}."
        else -> null
    }

    /**
     * THE DEVICE THAT HAS THE VAULT waits for a new device to ask, then for the six figures. [entropy]: a fresh proof
     * ([fresh]); kept only until this ends, and wiped then, however it ends.
     */
    fun giveToOtherDevice(entropy: ByteArray) {
        handHaveJob?.cancel()
        val dir = platform.handoverDir()
        val no = handHaveRefusal()
        if (no != null || dir == null) { entropy.fill(0); handHave = HandHave.Failed(no ?: "eusync is not on this ${platform.deviceWord}."); return }
        handHave = HandHave.Waiting; handTyped = null
        handHaveJob = scope.launch {
            val h = com.eumeter.keys.core.Handover
            var mine: com.eumeter.keys.core.Handover.Have? = null
            var answered = 0
            var leftWhy: String? = "left"
            // an ask or an ending already lying there was not made for this: only one that comes, or one fresh enough
            val before = withContext(Dispatchers.IO) { handRead(dir, h.NEW) }?.takeIf { it.optString("t") != "ask" }?.optString("id")
            try {
                handQuiet()
                val start = clock(); var carried = if (handCarry()) clock() else 0L; var figuresAt = 0L; var news = clock()
                while (true) {
                    if (!isOpen) { handHave = HandHave.Off; return@launch }
                    if (clock() - start > handSessionMs) { leftWhy = "late"; handHave = HandHave.Failed("No device asked in time. Nothing was handed over."); return@launch }
                    val m = withContext(Dispatchers.IO) { handRead(dir, h.NEW) }
                    val cur = mine
                    if (cur == null) {
                        if (m != null && m.optString("id") != before) h.answer(m, System.currentTimeMillis())?.let { a ->
                            mine = a; answered = 1
                            withContext(Dispatchers.IO) { handWrite(dir, h.HAVE, a.key) }
                            carried = 0; news = clock()
                        }
                    } else {
                        // Before any figures are on a screen, a newer ask takes the place of the one answered (the person
                        // started again on the new device), but only Handover.MAX_ASKS times in one hand-over: every answer
                        // is one more blind try for someone in the middle, who reveals only for the ask whose figures
                        // suit them (2026-12-25, the fifth read's finding 3; docs/EUSAFE.md §14.47).
                        if (m != null && m.optString("id") != cur.id && m.optString("t") == "ask" && figuresAt == 0L && answered >= h.MAX_ASKS) {
                            leftWhy = "other"; handHave = HandHave.Failed(HAND_TOO_MANY); return@launch
                        } else if (m != null && m.optString("id") != cur.id && m.optString("t") == "ask" && figuresAt == 0L) {
                            h.answer(m, System.currentTimeMillis())?.let { a ->
                                cur.wipe(); mine = a; answered++
                                withContext(Dispatchers.IO) { handWrite(dir, h.HAVE, a.key) }
                                carried = 0; news = clock()
                            }
                        } else if (m != null && m.optString("id") != cur.id && m.optString("t") == "ask") {
                            leftWhy = "other"; handHave = HandHave.Failed("Another device asked at the same time. Nothing was handed over. Start again, with only the one device asking."); return@launch
                        }
                        if (m != null && m.optString("id") == cur.id && m.optString("t") == "end") {
                            leftWhy = null; handHave = HandHave.Failed("The other device stopped. Nothing was handed over."); return@launch
                        }
                        if (cur.revealIsFalse(m)) {
                            leftWhy = "other"; handHave = HandHave.Failed("What arrived from the other device had been changed on the way. Nothing was handed over. Start again on both devices."); return@launch
                        }
                        if (figuresAt == 0L && cur.revealArrived(m)) { figuresAt = clock(); news = clock(); handHave = HandHave.Typing }
                        if (figuresAt != 0L) {
                            if (clock() - figuresAt > handFiguresMs) { leftWhy = "late"; handHave = HandHave.Failed("The figures were not typed in time. Nothing was handed over. Start again on both devices."); return@launch }
                            val typed = handTyped
                            if (typed != null) {
                                handTyped = null
                                val sealed = if (isOpen) cur.seal(typed, entropy) else null
                                if (sealed == null) { leftWhy = "wrong"; handHave = HandHave.Failed("Those are not the figures your other device shows. Nothing was handed over. Start again on both devices."); return@launch }
                                leftWhy = null
                                withContext(Dispatchers.IO) { handWrite(dir, h.HAVE, sealed) }
                                handHave = HandHave.Done
                                askEusync(carry = true)
                                return@launch
                            }
                        }
                    }
                    if (clock() - carried >= handEvery(news) && handCarry()) carried = clock()
                    kotlinx.coroutines.delay(if (figuresAt != 0L) 200 else handPollMs)
                }
            } finally {
                handQuiet()
                entropy.fill(0); handTyped = null
                val a = mine
                a?.wipe()
                if (leftWhy != null && a != null) { runCatching { handWrite(dir, com.eumeter.keys.core.Handover.HAVE, com.eumeter.keys.core.Handover.end(a.id, leftWhy!!)) }; scope.launch { handCarry() } }
                if (leftWhy == "left" && handHave !is HandHave.Failed) handHave = HandHave.Off
            }
        }
    }
    /** The six figures, typed: one try. */
    fun handFigures(text: String): Boolean { val f = com.eumeter.keys.core.Handover.typed(text) ?: return false; if (handHave != HandHave.Typing) return false; handTyped = f; return true }
    fun stopGiving() { handHaveJob?.cancel(); handHaveJob = null; if (handHave !is HandHave.Failed && handHave != HandHave.Done) handHave = HandHave.Off }
    fun clearGiving() { handHaveJob?.cancel(); handHaveJob = null; handHave = HandHave.Off }

    /** The carry folder as it was last read ([com.eumeter.keys.core.CarryFolder.stamp]). */
    @Volatile private var carrySeen: String? = null
    private fun carryNow(r: DeviceRecord): String? = if (r.folderRef != EUSYNC_REF) null
        else runCatching { (platform.openFolder(EUSYNC_REF) as? com.eumeter.keys.core.CarryFolder)?.stamp(r.deviceId) }.getOrNull()

    /**
     * What eusync brought while the vault is open is read at once: a password changed on another device is here after a
     * Quick sync, with no lock and unlock (2026-12-20). Not under an open editor, whose text stays as it is.
     */
    suspend fun lookForNews() {
        val r = record ?: return
        if (!isOpen || busy || editor != null || !withEusync) return
        val now = withContext(Dispatchers.IO) { carryNow(r) } ?: return
        // (what eusync brought is not this device's change: taken as sent, so that it is not asked to carry it back)
        if (now != carrySeen) { carrySeen = now; withContext(Dispatchers.IO) { carrySent = carryAll(r) }; refresh() }
        else withContext(Dispatchers.IO) { sendWhatChanged() }
    }

    /** Everything of the vault in the carry folder ([com.eumeter.keys.core.CarryFolder.stampAll]), as it was when eusync was last asked to take it. */
    @Volatile private var carrySent: String? = null
    private var carrySendJob: kotlinx.coroutines.Job? = null
    internal var carrySettleMs = 1_500L
    private fun carryAll(r: DeviceRecord): String? = if (r.folderRef != EUSYNC_REF) null
        else runCatching { (platform.openFolder(EUSYNC_REF) as? com.eumeter.keys.core.CarryFolder)?.stampAll() }.getOrNull()

    /**
     * A CHANGE MADE HERE IS SENT AT ONCE (Jim, 2026-12-23, decisions B19.1: "all recs ok"). Until then eusafe asked
     * eusync only when the vault was first kept with it; a changed password left with eusync's next run of its own,
     * up to a quarter of an hour later on a phone, and the together guide had a Quick sync pressed for it.
     *
     * Called after every piece of work on the open vault, and by the look that runs while it is open. Where the vault
     * in eusync's folder is not what it was at the last ask, eusync is asked to carry it now: a moment later
     * ([carrySettleMs]), so several saves close together make one ask. QUIET: only where the vault is kept with
     * eusync, eusync is on this device, is running and carries a record. Asked how it stands first; an eusync that
     * does not answer (not running on a computer) or carries nothing is not started, set up or mentioned: what was
     * saved leaves with its next run, as before. Never while locked. Local reads only; call it off the main thread.
     */
    private fun sendWhatChanged() {
        val r = record ?: return
        if (session == null || !platform.eusyncHere) return
        val now = carryAll(r) ?: return
        val was = carrySent; carrySent = now
        if (was == null || was == now) return
        askCarryQuietly()
    }
    /**
     * eusync is asked to carry the vault now, both ways, by the quiet rule of [sendWhatChanged]. Also once at every
     * unlock: what another device sent since is then here a few seconds after eusafe is opened ([lookForNews]), with
     * no Quick sync pressed on this device either.
     */
    private fun askCarryQuietly() {
        if (!platform.eusyncHere) return
        carrySendJob?.cancel()
        carrySendJob = scope.launch {
            kotlinx.coroutines.delay(carrySettleMs)
            // (an ask already on its way may have been for the state before this save: it is waited for, not counted)
            var waited = 0; while (eusyncAsking && waited < 50) { kotlinx.coroutines.delay(200); waited++ }
            if (session == null) return@launch
            if (askEusync(carry = false)?.carrying == true && session != null) askEusync(carry = true)
        }
    }

    // ---- travel (docs/EUSAFE.md §14.19) --------------------------------------

    /** What can go on a trip, the most recently used first. */
    fun travelChoices(): List<com.eumeter.keys.core.EntryHistory> = byUse(session?.travelChoices().orEmpty())

    /**
     * Why most of the vault can't be taken off this device now, as a whole sentence; null when it can. Asked
     * of eusync too where eusync is here: a device on which eusync keeps the locked vault hides nothing by
     * travelling, and is refused rather than half done.
     */
    suspend fun travelRefusal(): String? = travelEusync() ?: mutex.withLock { withContext(Dispatchers.IO) { travelVault() } }

    private suspend fun travelEusync(): String? {
        val d = platform.deviceWord
        if (!platform.eusyncHere) return null
        // eusync keeps a locked copy of the whole vault in its own storage here. It is asked to let go of it for the trip
        // (Jim, 2026-12-21: yes to the per-device "does not carry the vault"); one that cannot be asked is not travelled with.
        val st = askEusync(carry = false)
        return when {
            st == null -> "eusync on this $d did not answer, so eusafe cannot ask it to let go of the locked copy of your vault it keeps. Open eusync, then come back here."
            st.left == null -> "eusync on this $d is an older one: it keeps a locked copy of your whole vault in its own storage and cannot be asked to let go of it. Update eusync, then come back here."
            withEusync && !st.sent && !st.running -> "Not yet: eusync has not sent all of your vault to your record's folder" + (st.why?.let { " ($it)" } ?: "") +
                ". What you leave behind must be there first. Press Send it now under Your other devices, then come back here."
            else -> null
        }
    }

    private suspend fun eusyncAct(act: String): com.eumeter.common.VaultCarry.State? =
        withContext(Dispatchers.IO) { runCatching { platform.eusyncVaultAct(act) }.getOrNull() }?.also { eusync = it; eusyncAsked = true }   // (no answer: what it last said stands)

    /** eusync's answer once it is no longer in the middle of carrying (at most [EUSYNC_WAIT_MS]). */
    private suspend fun eusyncSettled(first: com.eumeter.common.VaultCarry.State?): com.eumeter.common.VaultCarry.State? {
        var s = first; val start = clock()
        while (s?.running == true && clock() - start < EUSYNC_WAIT_MS) { kotlinx.coroutines.delay(EUSYNC_POLL_MS); s = askEusync(carry = false) }
        return s
    }

    /** eusync lets go of the vault on this device: asked, waited for a pass that was under way, asked again. True: it says nothing of it is kept. */
    private suspend fun eusyncLeaves(): Boolean {
        eusyncSettled(eusyncAct(com.eumeter.common.VaultCarry.LEAVE))
        val s = eusyncAct(com.eumeter.common.VaultCarry.LEAVE)
        return s?.left == true
    }

    /**
     * TRAVEL ON A DEVICE THAT SHARES THROUGH A ROOM (Jim, 2026-12-22; docs/EUSAFE.md §14.30). eusync carries what is
     * shared with people through `with/` in eusafe's carry folder; left there, that folder said that this device
     * shared something. Travel takes it off too: eusync is first asked to send what waits there for the room, then
     * "through a room" is switched off as if never asked, and the folder is removed.
     */
    val sharesThroughRooms: Boolean get() = platform.eusyncHere && peopleCarry == true

    /**
     * Travel stopped because what is shared through a room could not be sent first: why, as whole sentences, for the
     * page to show beside the person's choice to go on all the same. Null otherwise. Nothing was taken off.
     */
    var travelWaits: String? by mutableStateOf(null); private set
    fun clearTravelWaits() { travelWaits = null }

    /**
     * Sharing through a room is not on here though people of this vault have a room chosen: this device is back from a
     * trip, or new to the vault. Read from the vault itself, never from a note kept about a trip (a travelling vault
     * holds no people, so this is false there). The home page and the plain question say it.
     */
    val roomsToSwitchOn: Boolean get() = platform.eusyncHere && peopleCarry == null && !readOnly &&
        (session?.let { s -> s.people().any { (_, p) -> s.roomOf(p.eKey).isNotEmpty() } } ?: false)

    private suspend fun roomsBack(s: com.eumeter.keys.core.VaultSession) = withContext(Dispatchers.IO) {
        runCatching { platform.setPeopleCarry(true); s.roomsDir = platform.roomsDir(); s.refresh() }
    }.also { peopleCarry = platform.peopleCarry }

    /** (under the vault's lock) */
    private fun travelVault(): String? {
        val r = record ?: return "eusafe is locked."
        val s = session ?: return "eusafe is locked."
        if (!r.wordsKept) return "Not yet: you haven't written down your 24 words. If your backup folder were lost while you are away, nothing else opens what you leave behind. Write them down first (Settings › Recovery)."
        runCatching { s.refresh() }
        adopt(s)
        return s.travelRefusal()?.let { "Not yet: $it. " + (if (r.folderRef.isEmpty() && platform.eusyncHere) "Keep your vault with eusync first (Home › Your other devices): that is where everything you leave behind stays, and where it comes back from." else if (r.folderRef.isEmpty()) "Keep a copy of your vault in a backup folder first: that is where everything you leave behind stays, and where it comes back from." else "Open eusafe where the folder can be reached, wait for it to be in step, then try again.") }
    }

    /**
     * Take everything but [keep] off this device ([VaultSession.travel]). The record lets go of the folder
     * FIRST; if the vault then refuses (nothing was removed), the record is put back as it was.
     */
    fun travel(keep: Set<String>, leaveWaiting: Boolean = false, then: () -> Unit) = work {
        val s = session ?: run { fail(LOCKED_FIRST); return@work }
        val r = record ?: return@work
        travelWaits = null
        (travelEusync() ?: travelVault())?.let { fail(it); return@work }
        val eusyncToo = platform.eusyncHere
        val rooms = sharesThroughRooms
        if (eusyncToo) {
            // everything must be in the record's folder, said freshly by eusync, before anything is let go of
            if (withEusync) {
                val st = eusyncSettled(askEusync(carry = true))
                if (st?.sent != true) { fail("Not done, and nothing was taken off: eusync could not send all of your vault just now" + (st?.why?.let { " ($it)" } ?: "") + ". Try again when it can."); return@work }
                travelVault()?.let { fail(it); return@work }
            }
            // WHAT IS SHARED THROUGH A ROOM is sent before its folder goes: what this device wrote for the people it
            // shares with must be in their room's storage, said freshly by eusync. After the last look of the vault
            // above (a look can set a line down for the room), and nothing looks again before the folder is removed.
            // [leaveWaiting]: the person was told it could not be sent and chose to go on; the lines are in the
            // vault's folder (checked above) and go to the room when sharing through it is on again.
            if (rooms && !leaveWaiting) {
                val st = eusyncSettled(eusyncAct(com.eumeter.common.VaultCarry.PEOPLE))
                val no = when {
                    st == null -> "eusync on this ${platform.deviceWord} did not answer, so eusafe cannot tell whether everything you share through a room has reached the people you share with"
                    st.people == null -> "eusync on this ${platform.deviceWord} is an older one and cannot say whether everything you share through a room has reached the people you share with"
                    st.people == true -> "eusync could not send everything you share through a room just now" + (st.why?.let { " ($it)" } ?: "")
                    else -> null
                }
                if (no != null) {
                    travelWaits = "$no. Nothing was taken off. Something you changed in what you share may not have reached the others yet. " +
                        "It is not lost: it is in your vault's folder, and it reaches them when you are back and sharing through a room is on again. Until then they do not have it."
                    fail("Not done, and nothing was taken off: $no."); return@work
                }
            }
            if (!eusyncLeaves()) {
                eusyncAct(com.eumeter.common.VaultCarry.TAKE)
                fail("Not done, and nothing was taken off: eusync could not let go of the locked copy of your vault it keeps on this ${platform.deviceWord}."); return@work
            }
        }
        // THROUGH A ROOM: off for the trip, as if never asked here, and its folder removed, BEFORE the vault is cut
        // down. A stop between the two leaves a whole vault with sharing through a room off, which the home page
        // says and one press puts right; the other order could leave a small vault beside a folder that says more.
        // (Also where eusync is gone and the folder it once filled is still here, or the switch is off and an old folder
        // stayed: the folder goes on every Travel. Only a switch that was ON is forgotten: a "no" said here stays a no.)
        val wasOn = platform.peopleCarry == true
        val gone = withContext(Dispatchers.IO) { runCatching {
            if (wasOn) platform.forgetPeopleCarry()
            s.roomsDir = null
            platform.dropRooms()
        }.getOrDefault(false) }
        peopleCarry = platform.peopleCarry
        if (!gone || peopleCarry == true) {
            if (wasOn) { roomsBack(s); adopt(s) }
            if (eusyncToo) eusyncAct(com.eumeter.common.VaultCarry.TAKE)
            fail("Not done, and nothing was taken off: eusafe could not remove the folder of what you share through a room from this ${platform.deviceWord}."); return@work
        }
        // eusync is told once more that this device has let go: it now finds that folder closed to it, and forgets its
        // own list of the shared files it carried here (it does the same at its next run if this ask does not reach it)
        if (eusyncToo && wasOn) eusyncAct(com.eumeter.common.VaultCarry.LEAVE)
        val again = if (r.folderRef == EUSYNC_REF || (eusyncToo && r.folderRef.isEmpty())) "Keep it with eusync again (Home › Your other devices)" else "Choose the folder again (Settings › Recovery)"
        val away = r.copy(folderRef = "", folderLabel = "", recent = r.recent.filter { it in keep })
        saveRecord(away); record = away
        val t = try { s.travel(keep) } catch (e: IllegalStateException) {
            saveRecord(r); record = r
            if (wasOn) { roomsBack(s); adopt(s) }
            if (eusyncToo) eusyncAct(com.eumeter.common.VaultCarry.TAKE)
            fail("Not done, and nothing was taken off: ${e.message}."); return@work
        } catch (e: Exception) {
            adopt(s)
            fail("Not finished: ${e.message ?: e.javaClass.simpleName}. This ${platform.deviceWord} may still hold more than you chose, and is no longer joined to your backup folder. " +
                "$again and start over."); return@work
        }
        // (how far this computer's own sealed files had counted goes on the trip: eusafe-core LocalSeals.carry)
        runCatching { com.eumeter.keys.core.LocalSeals.carry(vault, t) }
        // eusafe's own folder for eusync held the whole vault too: emptied of it, now that eusync neither reads nor fills it
        // (the folder of what is shared through a room once more: a pass of eusync's that was under way when it was removed may have set a file down since)
        run {
            val left = withContext(Dispatchers.IO) { runCatching { (platform.carryDir()?.let { !eusyncToo || com.eumeter.keys.core.CarryFolder.dropVault(it) } ?: true) && platform.dropRooms() }.getOrDefault(false) }
            if (!left) { session = t; adopt(t); fail("Not finished: eusafe could not empty its own folder for eusync, so this ${platform.deviceWord} still holds more than you chose. $again and start over."); return@work }
        }
        session = t
        dropParked(); clearOpened()
        importPreview = null; importPlan = emptyList(); lastImport = null; importFile = null; scannedCode = null; scannedBatch = null
        adopt(t)
        notice = "Done. This ${platform.deviceWord} now holds ${counted(t.state.kept.size + t.state.archived.size, "entry", "entries")}."
        withContext(Dispatchers.Main) { then() }
    }

    // ---- sharing (docs/EUSAFE.md §14.11) ------------------------------------

    /** This person's own code (what the QR picture holds), their ten check words and the name they give themselves. */
    fun myCode(): String = session?.myCode().orEmpty()
    fun myWords(): List<String> = session?.me?.words.orEmpty()
    fun myName(): String = session?.myName.orEmpty()
    fun myKey(): String = session?.me?.eKey.orEmpty()
    /** The people kept, the most recently added first (never by name). */
    fun people(): List<Pair<com.eumeter.keys.core.EntryHistory, com.eumeter.keys.core.Person>> = session?.people().orEmpty().sortedByDescending { it.first.versions.first().at }
    fun checkedHow(h: com.eumeter.keys.core.EntryHistory): Pair<String, Long> = session?.checkedHow(h) ?: ("" to 0L)
    /** The name this vault's owner knows a member by: their own name for them, else what the member calls themselves, else three of their words. */
    fun nameOf(p: com.eumeter.keys.core.Person): String =
        if (p.eKey == myKey()) "You" else people().firstOrNull { it.second.eKey == p.eKey }?.first?.current?.title?.takeIf { it.isNotBlank() } ?: p.name.ifBlank { p.words.take(3).joinToString(" ") }

    /** The shared rooms eusync carries on this device, the room chosen for a person, and through which a collection goes now. */
    fun rooms(): List<VaultSession.Room> = session?.rooms().orEmpty()
    fun roomOf(p: com.eumeter.keys.core.Person): String = session?.roomOf(p.eKey).orEmpty()
    fun roomAsked(p: com.eumeter.keys.core.Person): Boolean = session?.roomAsked(p.eKey) == true

    /** What the person said to eusync carrying what they share ([LockPlatform.peopleCarry]); null: not asked yet. */
    var peopleCarry: Boolean? by mutableStateOf(platform.peopleCarry); private set

    /** Yes or no to that, now or later from the Sharing page. Off: what was carried stays where it is; nothing more goes. */
    fun setPeopleCarry(on: Boolean) = work {
        val was = peopleCarry
        platform.setPeopleCarry(on)
        peopleCarry = on
        session?.let { s -> s.roomsDir = platform.roomsDir(); runCatching { s.refresh() }; adopt(s) }
        if (was == true && !on) notice = "eusync no longer carries what you share. What it already carried stays where it is, locked. From now on a collection goes as a file you hand over."
    }
    fun roomsCarrying(cid: String): List<String> = session?.roomsCarrying(cid).orEmpty()
    /** The longest line of the vault in bytes when it is over what the phone's door to eusync hands (512 KB); 0 otherwise. */
    fun tooLongForEusync(): Int = if (!withEusync) 0 else runCatching { platform.openFolder(EUSYNC_REF)?.let { com.eumeter.keys.core.CarryFolder.longestLine(it) } ?: 0 }.getOrDefault(0).takeIf { it > com.eumeter.keys.core.CarryFolder.DOOR } ?: 0

    /** A collection's lines as a file to hand over (sealed: only its members open it). */
    fun exportShare(cid: String): ByteArray? = try { session?.exportShare(cid)?.toByteArray(Charsets.UTF_8) } catch (e: Exception) { fail("Not made: ${e.message}."); null }

    /** Take a hand-over file in. [then] gets the collection's id. */
    fun importShare(open: () -> java.io.InputStream, then: (String) -> Unit = {}) = work {
        val s = session ?: run { fail(LOCKED_FIRST); return@work }
        val text = open().use { it.readNBytes(64 * 1024 * 1024 + 1) }.toString(Charsets.UTF_8)
        val (cid, n) = try { s.importShare(text) } catch (e: IllegalArgumentException) { fail(e.message ?: "That is not a shared collection's file."); return@work } finally { adopt(s) }
        val v = s.shares.views[cid]
        notice = when {
            v?.tip == null -> "Taken in, but nothing in it was sealed for you. Whoever made it has to add you first: send them your code."
            n == 0 -> "Nothing new in that file: you have all of it."
            else -> "Taken in: \u201c${v.name}\u201d."
        }
        withContext(Dispatchers.Main) { then(cid) }
    }

    /** A sealed page for someone without eusafe ([com.eumeter.keys.core.Outsider]): the same check as an export, since it takes passwords out. */
    fun sealedPage(uids: List<String>, note: String, until: Long?): com.eumeter.keys.core.Outsider.Made? {
        if (!isFresh()) { fail("Unlock again to make a sealed page."); return null }
        val entries = uids.mapNotNull { vault.entry(it)?.takeIf { h -> !h.deleted }?.current }
        return try { com.eumeter.keys.core.Outsider.make(entries, note, myName(), until, clock(), java.security.SecureRandom()) }
        catch (e: Exception) { fail("Not made: ${e.message}"); null }
    }

    /** Filling in other apps was offered on home and answered (taken or not): not offered there again. */
    fun fillAnswered() = work {
        val r = record ?: return@work
        if (!r.fillAsked) r.copy(fillAsked = true).let { saveRecord(it); record = it }
    }

    fun setLockMinutes(m: Int) = work {
        val r = record ?: return@work
        val updated = r.copy(lockMinutes = m); saveRecord(updated); record = updated
    }

    /** How long a copied secret stays on the clipboard; one of [DeviceRecord.CLIP_CHOICES]. */
    fun setClipSeconds(s: Int) = work {
        val r = record ?: return@work
        if (s !in DeviceRecord.CLIP_CHOICES) return@work
        val updated = r.copy(clipSeconds = s); saveRecord(updated); record = updated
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
            saveRecord(updated); record = updated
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

    /**
     * A FRESH proof that the person at the device is its owner, for what
     * matters more than reading one password: seeing the 24 words, changing
     * how eusafe opens, exporting. One of a typed [secret] (the PIN or
     * passphrase), the [words], or — both null — the fingerprint. Gives the
     * phrase's bytes (the caller wipes them), or null having said why.
     */
    suspend fun fresh(secret: CharArray? = null, words: String? = null): ByteArray? {
        val r = record ?: run { secret?.fill(' '); return null }
        if (!isOpen) { secret?.fill(' '); return null }
        val e: ByteArray? = when {
            words != null -> {
                val p = withContext(Dispatchers.Default) { phraseFor(words, setOf(r.keyId))?.first }
                if (p == null) fail("Those words don't open this vault. Nothing was changed.")
                p?.let { it.entropy().also { _ -> it.wipe() } }
            }
            secret != null -> tryTyped(secret)
            else -> r.quick?.takeIf { !platform.quickNeedsSecret }?.let { platform.unlockQuick(it, r.deviceId, null) }
        }
        if (e == null) return null
        if (VaultKeys.keyIdOf(e) != r.keyId || !isOpen) { e.fill(0); return null }
        confirmedAt = clock(); freshAt = clock()
        return e
    }

    /** The 24 words of a fresh proof, to show; [e] is wiped here. */
    fun wordsOf(e: ByteArray): Phrase = try { Phrase(e).also { onShow?.wipe(); onShow = it } } finally { e.fill(0) }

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
            notice = "$what. eusafe clears it from the clipboard after ${clipWords(seconds)}."
            work { (record ?: r).copy(clipTold = true).let { saveRecord(it); record = it } }
        } else notice = "$what."
    }

    // ---- a one-time-code key from a QR code -------------------------------------

    /** A scanned key waiting for the person to say where it goes; memory only. */
    var scannedCode by mutableStateOf<com.eumeter.keys.core.OtpScan.Result.Key?>(null)

    /** An authenticator app's export that was scanned (several keys), waiting to be added or dropped; memory only. */
    var scannedBatch by mutableStateOf<com.eumeter.keys.core.OtpScan.Result.Many?>(null)

    /**
     * WHO HANDED OVER what waits in [scannedCode] or [scannedBatch], where it was not the person's own scan from
     * inside eusafe: words for "from …" ("another app", or the app's id where Android says it). Null: their own scan.
     * A KEY THAT CAME FROM OUTSIDE NEVER ENTERS A FIELD BY ITSELF (2026-12-24, docs/EUSAFE.md §14.46): any app can
     * open eusafe with a one-time-code link, and until this date a login's editor that stood open took the link's
     * key into its box unasked, with a hint that read as if the person had scanned it. Now it is offered, said to
     * come from outside, and taken only by a yes; and it never takes the place of an editor that is open.
     */
    var codeFrom by mutableStateOf<String?>(null)
    /** When it came, by the device's clock: said on the page, since a key that comes while eusafe is locked is met later. */
    var codeAt by mutableStateOf(0L); private set
    private var codeSince = 0L
    private var codeWhileLocked = false
    /**
     * A KEY THAT CAME WHILE EUSAFE WAS LOCKED WAITS A MINUTE, NOT FOR EVER (2026-12-26, the ninth read's finding 3): a
     * stranger's link lay there until the next unlock, days later, stood on the page as the person's own would, and kept
     * their own from being taken. Asked as the vault opens.
     */
    private fun oldCodeGoes() {
        if (codeWhileLocked && codeFrom != null && clock() - codeSince !in 0..CODE_WAITS_MS) { dropCode(); fail(CodeWords.LATE) }
        codeWhileLocked = false
    }

    /** What a scan of ours read ([from] null), or what a link handed over from outside ([from]: who, in words). */
    fun offerCode(text: String, from: String? = null) {
        // the same scan takes a network's "join" code: it becomes a new Wi-Fi entry, saved only by Save
        // (never from outside: a link is taken for a one-time-code key only)
        if (from == null) com.eumeter.keys.core.WifiQr.parse(text)?.let { scannedWifi = it; return }
        val r = com.eumeter.keys.core.OtpScan.read(text)
        // NOTHING FROM OUTSIDE TAKES THE PLACE OF WHAT WAITS (2026-12-26, docs/EUSAFE.md §14.54): another app's link could
        // slip in between the reading of the page and the press on it. What is on the page is answered first; the
        // person's own new scan still takes its place.
        // (WHILE LOCKED nobody has seen a page: the newest is the one just opened, and takes the place of any before it)
        if (from != null && isOpen && (scannedCode != null || scannedBatch != null) && r !is com.eumeter.keys.core.OtpScan.Result.No) {
            if ((r as? com.eumeter.keys.core.OtpScan.Result.Key)?.text != scannedCode?.text) fail(CodeWords.SECOND)
            return
        }
        if (r !is com.eumeter.keys.core.OtpScan.Result.No) { codeAt = System.currentTimeMillis(); codeSince = clock(); codeWhileLocked = !isOpen }
        when (r) {
            is com.eumeter.keys.core.OtpScan.Result.Key -> { scannedCode = r; scannedBatch = null; codeFrom = from }
            is com.eumeter.keys.core.OtpScan.Result.Many -> { scannedBatch = r; scannedCode = null; codeFrom = from }
            is com.eumeter.keys.core.OtpScan.Result.No -> fail(r.why)
        }
    }

    /** What waited to be placed is dropped (placed, or said no to). */
    fun dropCode() { scannedCode = null; scannedBatch = null; codeFrom = null; codeAt = 0L; codeWhileLocked = false }

    /** The keys of [scannedBatch] that no login here holds yet (by the key itself, whatever it is named). */
    fun newInBatch(b: com.eumeter.keys.core.OtpScan.Result.Many): List<com.eumeter.keys.core.OtpScan.Result.Key> {
        val have = vault.live.mapNotNull { com.eumeter.keys.core.Totp.parse(it.current.totp)?.secret }
        return b.keys.filter { k -> have.none { it.contentEquals(k.spec.secret) } }.distinctBy { it.spec.secret.toList() }
    }

    /** Each new key of the scanned export becomes a login of its own (name and account from the code), in one write. */
    fun addScannedBatch() = work {
        val s = session ?: run { fail(LOCKED_FIRST); return@work }
        val b = scannedBatch ?: return@work
        val fresh = newInBatch(b)
        val items = fresh.map { k ->
            com.eumeter.keys.core.Import.Item(
                sourceKey = "otp:" + java.security.MessageDigest.getInstance("SHA-256").digest(k.spec.secret).joinToString("") { "%02x".format(it) },
                draft = EntryDraft(title = k.title, user = k.account, totp = k.text), category = "Login")
        }
        s.importItems(items)
        adopt(s)
        scannedBatch = null
        notice = "${fresh.size} authenticator code${if (fresh.size == 1) "" else "s"} added" +
            (if (b.keys.size > fresh.size) ", ${b.keys.size - fresh.size} already here" else "") + ". Each is a login of its own: add its password when you like."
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
    // eusync is asked first, OUTSIDE the vault's lock (starting it can take 20 s on a computer; third pass)
    fun forget() {
        if (busy || eusyncChecking) return
        if (record?.folderRef != EUSYNC_REF || (session?.state ?: vault).versionCount == 0 || !platform.eusyncHere) { work { forgetNow(null) }; return }
        eusyncChecking = true
        scope.launch {
            val st = try {
                // the pass this starts is waited for (a moment ago it was refused as "not sent" while it ran)
                var s = askEusync(carry = true); val start = clock()
                while (s != null && s.running && !s.sent && clock() - start < EUSYNC_WAIT_MS) { kotlinx.coroutines.delay(EUSYNC_POLL_MS); s = askEusync(carry = false) }
                s
            } finally { eusyncChecking = false }
            work { forgetNow(st) }
        }
    }

    /**
     * LOCKED FIRST: NOTHING IS REMOVED, and what is here is judged from the open vault itself (2026-12-23). The three
     * refusals below used to read what the pages show ([vault], [pending]), which a lock empties at once. A lock
     * asked while eusync was being waited for (up to 30 s), or while this waited behind other work, made a full
     * vault look empty with nothing waiting: every refusal passed, and this device's record and its vault were
     * deleted, changes eusync had not taken and a vault whose words were never written down among them.
     */
    private suspend fun forgetNow(asked: com.eumeter.common.VaultCarry.State?) {
        val open = session
        if (open == null || !isOpen) { fail("eusafe locked first; nothing was removed."); return }
        val vault = open.state; val pending = open.pending
        if (record?.folderRef == EUSYNC_REF && vault.versionCount > 0) {
            val st = asked
            if (st == null || !st.sent) {
                // eusync gone, or this device removed from the record: it will never send, so the way out is named
                // (2026-12-21 recheck: "Open eusync" could be impossible, and Remove refused for good)
                val cannot = !platform.eusyncHere || st?.why?.contains("removed") == true
                fail(if (cannot) "Not yet: eusync " + (if (!platform.eusyncHere) "isn't on this ${platform.deviceWord}" else "no longer syncs this ${platform.deviceWord}") +
                    ", so it can't take what is only here. Keep it first: choose a backup folder (Settings › Recovery) or Export it (Settings › Export), then Remove."
                else "Not yet: eusync hasn't taken everything of your vault" + (st?.why?.let { " ($it)" } ?: if (st == null) " (it didn't answer)" else "") +
                    ". Removing it now could lose what is only on this ${platform.deviceWord}. Open eusync, let it send, then try again.")
                return
            }
        }
        if (pending || record?.folderRef.isNullOrEmpty() && vault.versionCount > 0) {
            fail("Not yet: this ${platform.deviceWord} holds changes that aren't in a backup folder. " +
                "Set one up first (Settings › Recovery), or they would be lost.")
            return
        }
        // (also an empty vault whose words lock the backups of other apps: Protect's copies open with them alone)
        if (record?.wordsKept == false && (vault.versionCount > 0 || protect?.state?.let { s -> com.eumeter.common.EuApps.ALL.any { s.app(it.name).let { a -> a.on || a.lastOk > 0 } } } == true)) {
            fail("Not yet: you haven't written down your recovery words. Without them nothing could open this vault again, " +
                "here or anywhere. Write them down first (Settings › Recovery).")
            return
        }
        session?.lock(); session = null
        platform.dropQuick(record?.quick)
        platform.dropPin(record?.pin)
        protect?.forget()
        editor = null; parked = null
        platform.forgetDevice()
        record = null; this.vault = VaultState.EMPTY
        screen = Screen.Welcome
    }

    /** The questions another program waits on: with eusafe locked or going nobody can answer them here, so each is a no, at once. */
    private fun closeAsks() {
        beforeAsk?.answer?.complete(null); beforeAsk = null   // (not an answer: asked again at the next unlock)
        pairAsk?.answer?.complete(false); passkeyAsk?.answer?.complete(false); fillAsk?.answer?.complete(false); sshAsk?.answer?.complete(false); secretAsk?.answer?.complete(false)
        pairAsk = null; passkeyAsk = null; fillAsk = null; sshAsk = null; secretAsk = null
        locks++
        clearGiving()   // a hand-over to another device ends with the lock: the proof it held is wiped
    }

    /** Why it locked, in the person's words; null when they locked it themselves or eusafe has only just started. */
    var lockedWhy by mutableStateOf<String?>(null); private set
    /** True in the last half minute before it locks by itself: said on the page, and any touch keeps it open. */
    var locksSoon by mutableStateOf(false); private set
    /** Counts up each time eusafe's window comes to the front: the locked page puts the caret in its field again. */
    var cameFront by mutableStateOf(0); private set
    fun front(now: Long = System.nanoTime() / 1_000_000) { frontAt = now; cameFront++; rereadRecord() }

    /**
     * ONE ARMING RULE FOR EVERY FIELD A RAISE CAN PUT UNDER THE PERSON'S HANDS (2026-12-24): eusafe's windows come to
     * the front by themselves (a browser asks, ssh asks, the key), with the caret in a passphrase field, and take the
     * keyboard from whatever the person was typing. An Enter that lands within [ASK_ARM_MS] of a window of eusafe's
     * coming in front ([front], [askFront]) is the end of that other line: it is not a try, and is not counted as a
     * wrong one. The locked page, the small unlock box and the proof asked inside a question all ask here.
     */
    @Volatile private var frontAt = 0L
    fun enterArmed(now: Long = System.nanoTime() / 1_000_000): Boolean = now - maxOf(frontAt, askFrontAt) >= ASK_ARM_MS

    /**
     * Locked, the record is read again: autofill's sheet (its own model, the same files) may have set a PIN with the
     * words a minute ago, and this page would otherwise ask for all 24 words again and write over it.
     */
    private fun rereadRecord() {
        if (screen != Screen.Locked || busy) return
        scope.launch {
            if (!mutex.tryLock()) return@launch   // a work is on its way: it reads the record itself
            try {
                if (screen != Screen.Locked) return@launch
                val r = withContext(Dispatchers.IO) { runCatching { platform.loadDevice() }.getOrNull() } ?: return@launch
                val was = record
                if (r.toJson() == was?.toJson()) return@launch
                // the sheet's failed tries count here too, with their wait
                if (r.fails > (was?.fails ?: 0)) lastFailAt = clock()
                val now = withContext(Dispatchers.IO) { withoutDeadQuick(r) }
                record = now
                // a PIN set elsewhere since: no longer the words by default
                pinDead = now.pin?.let { !platform.pinUsable(it) } == true
            } finally { mutex.unlock() }
        }
    }

    fun lock(why: String? = null) {
        if (isOpen) lockedWhy = why
        locksSoon = false; openSince = 0
        closeAsks()
        runCatching { platform.clearCopied() }
        dropFirstWords(); dropShown()
        // An editor with unsaved changes is sealed first, while the keys are still here.
        park()
        // At once, so nothing of the vault is drawn again; the keys are wiped
        // as soon as running vault work lets go.
        // (and the page's keys with it: a window out of sight draws nothing, so its page would answer for its entry until shown)
        if (isOpen && record != null) { vault = VaultState.EMPTY; screen = Screen.Locked; keys.page = null; keys.back = null }
        // THE PAGE THAT HOLDS THE 24 WORDS WITH THE VAULT UNLOCKED BEHIND IT (the offer of an easier way in) is left
        // with the words wiped (2026-12-24). Until then a lock there dropped the page and left the words' bytes in
        // memory. (A first set-up's page, [Screen.Start], has no vault yet and is not left by a lock: its words go
        // when its window does, [windowGone].)
        (screen as? Screen.Quick)?.let { at -> at.phrase.wipe(); screen = if (record != null) Screen.Locked else Screen.Welcome }
        importPreview = null; importSealed = null; importLocked = null; importCodes = null; importPlan = emptyList(); lastImport = null; importFile = null; scannedWifi = null
        confirmedAt = null; freshAt = null
        // (a key that waited to be placed does not outlive the lock: after it, whoever unlocks would be asked about a
        // key they never saw arrive; §14.46)
        dropCode()
        protect?.locked()
        breach.locked()
        clearOpened()
        lockAsked()
        scope.launch { mutex.withLock { wipeIfLocked() } }
    }

    /**
     * A LOCK AND WHAT IS ASKED AFTER IT KEEP THEIR ORDER (2026-12-23). The wipe waits for running vault work, in a turn
     * of its own; until this date nothing said that turn came before the turn of an unlock asked AFTER the lock. Where
     * it came later, the unlock opened the vault and the lock's wipe then closed it again: the right passphrase, a
     * locked page, and not a word. (The windows give the model one thread, on which turns keep the order they were
     * asked in; the tests give it several and met it. It is no longer left to the thread.) Every lock and every work
     * takes a number as it is asked; [lockDueAt] is the number of the latest lock whose wipe has not been done. A
     * work asked after that lock does the wipe first, in the model's own turn ([work]). A save that answers its
     * caller ([saveNow], [changeNow]) and was asked after that lock writes nothing and answers "locked" (null): it
     * runs on its caller's thread (the browser's bridge, a sheet), and the wipe is NOT done there but left to the
     * model's own turns, where everything else that touches the key and the pages runs. What was asked BEFORE the
     * lock still ends first, as it always did: no save is dropped. The whole wipe is done inside the vault's turn;
     * its last part (what is shown emptied, the page locked) used to come after the turn was given up, where it
     * could land on a vault opened in between.
     *
     * THE NUMBER AND THE MARK ARE ONE STEP ([order]). Taken in two, a lock on one thread could take its number, a
     * later lock on another thread take and set a higher one, and the first then set its lower number over it: an
     * unlock asked between the two did the wipe, cleared the mark and opened, and the later lock was lost, the
     * vault open and its key in memory after a lock. The mark only ever goes up, and is cleared only by the wipe
     * that saw it.
     */
    private val order = Any()
    private var askCount = 0L      // (only inside [order])
    private var lockDueAt = 0L     // (only inside [order]) 0: no wipe is due
    private var lastLockAt = 0L    // (only inside [order]) the latest lock ever asked
    private fun askNumber(): Long = synchronized(order) { ++askCount }
    private fun lockAsked() { synchronized(order) { lockDueAt = ++askCount; lastLockAt = lockDueAt } }
    /**
     * AN UNLOCK ASKED BEFORE A LOCK DOES NOT OUTLAST IT. Where the lock's own turn came first (several threads), it
     * wiped, and the unlock asked before it then opened the vault with nothing left to lock it: open, after a lock.
     * A work that put a vault in place though a lock was asked after it marks that lock's wipe as due again; the
     * work does it as it ends ([work]).
     */
    private fun lockedSince(asked: Long): Boolean = synchronized(order) { if (lastLockAt > asked) { if (lockDueAt == 0L) lockDueAt = lastLockAt; true } else false }
    /** The number of a lock asked before [asked] whose wipe is not done; 0: none. */
    private fun lockDueBefore(asked: Long): Long = synchronized(order) { if (lockDueAt != 0L && lockDueAt <= asked) lockDueAt else 0L }

    /**
     * The wipe a lock asked for, if one is due and was asked before [asked]. Only ever with the vault's turn ([mutex])
     * held, and only in the model's own turns (never on a caller's thread: [saveNow]).
     */
    private suspend fun wipeIfLocked(asked: Long = Long.MAX_VALUE) {
        val due = lockDueBefore(asked)
        if (due == 0L) return
        // (the words too: a set-up that was still running when the lock was asked for hands them over as it ends)
        session?.lock(); session = null; dropFirstWords(); dropShown()
        // (again: an unlock that was still running when the lock was asked for handed Protect its keys, and the
        // breach check its run, AFTER the lock had taken them; they stayed in memory behind the locked page)
        protect?.locked(); breach.locked()
        confirmedAt = null; freshAt = null
        // (again, after running work let go: a file that was being opened as the vault locked)
        if (openedAny) withContext(Dispatchers.IO) { runCatching { platform.clearOpened() }; openedAny = false }
        vault = VaultState.EMPTY; pending = false; filesHere = emptyMap(); importPreview = null; importSealed = null; importLocked = null; importCodes = null; importPlan = emptyList(); lastImport = null; importFile = null
        if (record != null) screen = Screen.Locked
        // (a lock asked while this ran keeps its own number, and its own wipe)
        synchronized(order) { if (lockDueAt == due) lockDueAt = 0L }
    }

    // ---- other apps asking (the desktop's eubrowser bridge) -------------------

    /** Why eusafe was brought forward ("eubrowser asks to fill … — unlock"); shown on the lock screen. */
    var attention by mutableStateOf<String?>(null)

    /**
     * A browser asking to be allowed to fill; the screen answers [answer]. [name] is what the program calls itself,
     * which any program can do. [program] is which program is at the other end, as the computer says it (its file
     * and process number: the program cannot choose those); null where that could not be told.
     */
    class PairAsk(val name: String, val answer: kotlinx.coroutines.CompletableDeferred<Boolean>, val program: String? = null,
        /** The filling is off: this yes switches it on as well, and the question says so. */ val switchesOn: Boolean = false)
    var pairAsk by mutableStateOf<PairAsk?>(null)

    /**
     * A QUESTION'S YES IS LIVE ONLY A MOMENT AFTER THE QUESTION CAME IN FRONT (2026-12-24). On the computer a question
     * comes over whatever the person was doing, with the keyboard, at a place they did not choose: a click or a key
     * meant for the program underneath must not land on Allow, Sign, Give it or Fill. As the browser's own panel
     * does, every answer that gives something waits [ASK_ARM_MS] from the moment the question was put in front, and
     * again each time it is brought forward. The answers that give nothing are live at once.
     */
    var askFrontAt by mutableStateOf(0L); private set
    fun askFront(now: Long = System.nanoTime() / 1_000_000) { askFrontAt = now }
    fun askArmed(now: Long = System.nanoTime() / 1_000_000): Boolean = now - askFrontAt >= ASK_ARM_MS

    /**
     * A program asking eusafe's SSH agent to sign with a key kept here (the desktop; docs/EUSAFE.md §14.21). [key] is
     * the entry's name, [program] which program is at the other end as the computer says it (null: it could not be
     * told), [what] what the request says is being signed. [untilLock]: the person's tick, read after a yes; offered
     * only when [mayRemember] (one program, named by the computer).
     */
    class SshAsk(val key: String, val kind: String, val fingerprint: String, val program: String?, val what: String, val mayRemember: Boolean,
        val answer: kotlinx.coroutines.CompletableDeferred<Boolean>) { @Volatile var untilLock = false }
    var sshAsk by mutableStateOf<SshAsk?>(null)

    /**
     * A command in the terminal asks for one value of one entry (the computer's SecretDoor, docs/EUSAFE.md §14.27).
     * Asked on EVERY call: there is nothing to tick that would stop it asking. [entry]: the entry's name; null when
     * what was asked for ([asked]) names no single entry of the person's own, or no such value: then there is
     * nothing to give and the person is only told (the command gets the same refusal as for a no, after the same
     * wait). [what]: which value, in words. [asker]: what ran the command, as the computer says; null when it could
     * not be told. A command that asks over and over would hold the window: every question can end that.
     */
    class SecretAsk(val entry: String?, val asked: String, val what: String, val asker: String?, val answer: kotlinx.coroutines.CompletableDeferred<Boolean>) {
        /** The person's "and switch this off", read after a no: the command's way in is closed until Settings opens it again. */
        @Volatile var switchOff = false
    }
    var secretAsk by mutableStateOf<SecretAsk?>(null)

    /**
     * After an update, once: the switches that were on before it, from a file that nothing vouches for (2026-12-26,
     * docs/EUSAFE.md §14.53). [lines]: each in words; [program]: the browser's file they would let fill, where there is one.
     * The answer: true, switch them on; false, leave them off; null, not answered (locked, or the window closed): asked again.
     */
    class BeforeAsk(val lines: List<String>, val program: String?, val answer: kotlinx.coroutines.CompletableDeferred<Boolean?>)
    var beforeAsk by mutableStateOf<BeforeAsk?>(null)
    /** Counts every lock and close: what was allowed "until eusafe locks" is void once this has moved. */
    @Volatile var locks = 0; private set

    /**
     * A browser asking for a login the asking site has no claim to (docs/EUSAFE.md §14.12): one saved for another
     * site ([elsewhere]), one saved for https asked for on the site's http page ([plain]), or one more after many
     * within a short time ([many]). Asked in eusafe's own window, which no page and no browser can draw or answer.
     * [title] and [user] name the entry; [site] is the asking page's scheme and host; [savedFor] the hosts it is
     * saved for; [shared]: with whom it is shared, null when it is the person's own. [remember] is the person's
     * tick "offer it there from now on" (only offered where [mayRemember]). [what] is the kind of entry in words.
     * For a payment card [card] says the rest (§14.13).
     */
    class FillAsk(val from: String, val title: String, val user: String, val site: String, val savedFor: List<String>, val elsewhere: Boolean, val plain: Boolean,
        val many: Boolean, val mayRemember: Boolean, val shared: String?, val answer: kotlinx.coroutines.CompletableDeferred<Boolean>,
        val what: String = "login", val card: CardAsk? = null,
        /** Asked because of how much this browser has had since the unlock ([Since]); null: not for that. */
        val since: Since? = null) {
        @Volatile var remember: Boolean = false
        /** A card, filled without its security code: the person's other yes. */
        @Volatile var withoutCode: Boolean = false
    }
    /**
     * A card asked for (§14.13). [line]: its network and last four figures. [code]: its security code is asked for
     * too. [inside]: where the boxes come from when that is not the page's own site (a payment firm's frame).
     * [another]: another card was already filled since eusafe started.
     */
    class CardAsk(val line: String, val code: Boolean, val inside: String?, val another: Boolean)
    var fillAsk by mutableStateOf<FillAsk?>(null)

    /**
     * THE LONGER MEMORY OF WHAT A BROWSER WAS GIVEN (2026-12-24, docs/EUSAFE.md §14.35): [count] different entries
     * (logins, made passwords, identities, passkey sign-ins) went to it since eusafe was unlocked, and it asks for one
     * more. Asked once each time that many more have gone; [program] is which program asks, as the computer says it
     * (null where that could not be told).
     */
    class Since(val count: Int, val program: String?)

    /**
     * A site asking for a passkey to be made, or for a sign-in it wants the person checked for (docs/EUSAFE.md §14.10).
     * [site] is the site's id as eusafe checked it against the page; [siteName] and [account] are the site's own words,
     * cleaned, and only shown. [prove]: the person must be checked now ([Reconfirm]); [sign]: a sign-in, not a new passkey.
     */
    class PasskeyAsk(val from: String, val site: String, val siteName: String, val account: String, val into: String?, val prove: Boolean, val sign: Boolean,
        val answer: kotlinx.coroutines.CompletableDeferred<Boolean>,
        /** A sign-in the site only PREFERS checked, with a passkey that was made unchecked: the person may sign in without the proof, and is told what that means. */
        val mayWeak: Boolean = false,
        /** Asked only because the browser has had many sign-ins and passwords in a short time (the computer's bound, docs/EUSAFE.md §14.35). */
        val many: Boolean = false,
        /** Asked because of how much this browser has had since the unlock ([Since]); null: not for that. */
        val since: Since? = null) {
        /** The person chose to sign in without the proof ([mayWeak]); the signature then says "not verified", which is the truth. */
        @Volatile var weak: Boolean = false
    }
    var passkeyAsk by mutableStateOf<PasskeyAsk?>(null)

    /**
     * Whether the person PROVED THEMSELVES TO EUSAFE within the last [ms]: the unlock itself (always a passphrase, a PIN,
     * a fingerprint or the 24 words: nothing opens eusafe without one) or a fresh proof since. This is the only thing a
     * passkey's "user verified" is ever set from.
     */
    fun provedWithin(ms: Long): Boolean = isOpen && freshAt?.let { clock() - it in 0..ms } == true

    /** Whether this vault is also written to a backup folder: what a passkey's "backed up" says to the site. */
    val keptInAFolder: Boolean get() = record?.folderRef?.isNotEmpty() == true

    fun removePasskey(uid: String, id: String) = fileChange("Not removed") { it.removePasskey(uid, id) }
    fun putBackPasskey(uid: String, id: String) = fileChange("Not put back") { it.putBackPasskey(uid, id) }

    private class Waiting(val at: Long, val f: () -> Unit)
    private val whenOpened = java.util.concurrent.CopyOnWriteArrayList<Waiting>()

    /**
     * Run [f] the next time the vault is unlocked (a save that waited for it). [f] itself sees to how it went: locked
     * again before its turn, it asks to be run at the next opening; refused, it says so ([fail]). Memory only: what
     * waits holds a password, and nothing of it is written to this device while there is no key to seal it with, so
     * it does not outlive eusafe being quit (the locked page says what waits, [attention]).
     *
     * WHAT WAITS IS FEW AND DOES NOT WAIT FOR EVER (2026-12-24, docs/EUSAFE.md §14.35). Each is a password held in
     * memory on a browser's word while eusafe is locked, and there was no end to how many or for how long. No more
     * than [MAX_WAITING] wait: one more is not taken (false), and its asker is told "locked", as before there was a
     * queue. One that has waited [WAITING_MS] is let go, with its password, and said ([waitedTooLong]); one that
     * waits again after a lock that came before its turn counts from when it first waited ([since]). They are let go
     * when eusafe is quit. (Let go: nothing refers to the password any more. Java gives no way to overwrite it.)
     */
    fun onNextOpen(since: Long = clock(), f: () -> Unit): Boolean {
        dropWaitedLong()
        if (whenOpened.size >= MAX_WAITING) return false
        whenOpened += Waiting(since, f)
        scope.launch { kotlinx.coroutines.delay(WAITING_MS + 1_000); dropWaitedLong() }
        return true
    }

    /** The model's own clock, for what counts by it from outside ([onNextOpen]'s since). */
    fun steady(): Long = clock()

    /** How many things wait for the next unlock (the tests). */
    val waiting: Int get() = whenOpened.size

    private fun dropWaitedLong() {
        val old = whenOpened.filter { clock() - it.at > WAITING_MS }
        if (old.isEmpty()) return
        whenOpened.removeAll(old.toSet())
        fail(waitedTooLong(old.size))
    }

    /** The open vault, or null while locked. */
    fun openState(): VaultState? = if (isOpen && session != null) vault else null

    /** Save now and return the uid (null while locked) — for callers that need the answer. */
    suspend fun saveNow(uid: String?, draft: EntryDraft, openedIn: String? = null): String? {
        val asked = askNumber()
        return mutex.withLock {
            if (lockDueBefore(asked) != 0L) return null   // locked before this was asked: nothing is written ([lockDueAt])
            withContext(Dispatchers.IO) { session?.let { s -> s.save(uid, draft, openedIn = openedIn).also { adopt(s); sendWhatChanged() } } }
        }
    }

    /**
     * Several saves as one piece of work on the open vault, with the answer (null while locked): what the
     * shared rules in eusafe-core do to it (holding a made password, a site's settings, a sign-in; [com.eumeter.keys.core.Made]).
     */
    suspend fun <T> changeNow(block: (VaultSession) -> T): T? {
        val asked = askNumber()
        return mutex.withLock {
            if (lockDueBefore(asked) != 0L) return null   // locked before this was asked: nothing is written ([lockDueAt])
            withContext(Dispatchers.IO) { session?.let { s -> try { block(s) } finally { adopt(s); sendWhatChanged() } } }
        }
    }

    /** [changeNow] from a screen: failures are said as every save's are; [then] runs once it is written. */
    fun change(then: () -> Unit = {}, block: (VaultSession) -> Unit) = work {
        val s = session ?: run { fail(LOCKED_FIRST); return@work }
        try { block(s) } finally { adopt(s) }
        withContext(Dispatchers.Main) { then() }
    }

    // ---- locking by itself ------------------------------------------------

    fun touched() { lastActive = clock(); ownTouch = lastActive; if (locksSoon) locksSoon = false }

    /** When eusafe's own window was last used (not a fill in the browser). */
    @Volatile private var ownTouch = clock()

    /**
     * The person picked a login in eubrowser's list: that is use, as a click here is, so someone signing in all morning is
     * not asked to unlock every few minutes. For [FILL_KEEPS_MS] at most since eusafe itself was last touched: a browser's
     * word alone never keeps the vault open for longer (docs/EUSAFE.md §14.15).
     */
    fun filled() { if (isOpen && clock() - ownTouch in 0..FILL_KEEPS_MS) lastActive = clock() }

    fun tick() {
        protect?.tick()
        // WHAT LOCKS BY ITSELF IS THE KEY, not the page (2026-12-24): the offer of an easier way in ([Screen.Quick])
        // stands with the vault unlocked behind it. Counted only for the open page, that page with its window closed
        // kept the key for ever, through the idle time, the computer's screen lock and its sleep.
        if (!isOpen && !(keyHeld && screen is Screen.Quick)) { openSince = 0; locksSoon = false; return }
        if (openSince == 0L) openSince = maxOf(1L, clock())
        val minutes = record?.lockMinutes ?: 5
        // (a clock that went BACK is no reason to stay open: with nothing to count by, it locks)
        val own = clock() - lastActive
        if (own < 0) { lock("Locked: the time without use could not be counted."); return }
        // The whole computer's use counts, as in 1Password: someone working in another program is there. Its own lock
        // screen, and sleep, lock eusafe with it. (docs/EUSAFE.md §14.16)
        val use = platform.deviceUse()
        val d = platform.deviceWord
        if (use != null && use.screenLocked) { lock("Locked together with the $d's screen."); return }
        if (use != null && use.sleptAt > openSince) { lock("Locked because the $d went to sleep."); return }
        val idle = minOf(own, use?.idleMs?.coerceAtLeast(0) ?: own)
        val left = minutes * 60_000L - idle
        if (left < 0) lock(if (use?.idleMs != null) "Locked: the $d was not used for ${lockWords(minutes)}." else "Locked: eusafe was not used for ${lockWords(minutes)}.")
        else locksSoon = left <= SOON_MS
    }

    /** When [tick] first saw this unlocking; 0 while locked. */
    @Volatile private var openSince = 0L

    @Volatile private var hiddenJob: kotlinx.coroutines.Job? = null

    /**
     * Out of sight — by Back, Home or Recents alike: lock once the grace has
     * passed, even if it never comes back. Counted from the FIRST moment out
     * of sight; saying it again never starts the grace over.
     */
    fun hidden() {
        // Sealed to disk now too: Android may end the process while it is out of sight.
        park()
        if (hiddenAt == null) {
            val now = clock()
            hiddenAt = now
            graceMs = errandAt?.takeIf { (now - it) in 0..ERRAND_START_MS }?.let { errandMs } ?: hiddenGraceMs
            errandAt = null
        }
        armHidden()
    }

    /** The grace of the absence now beginning; back to [hiddenGraceMs] once it is over. */
    @Volatile private var graceMs = hiddenGraceMs

    /**
     * eusafe itself is sending the person out for something it waits on (the
     * camera for a QR code, the folder or file chooser): this one absence may
     * last [ms] before it locks. Without it the 30 s grace locked the vault
     * mid-errand and the answer came back to a screen that was gone.
     */
    fun expectBack(ms: Long = ERRAND_MS) { if (hiddenAt == null) { errandMs = maxOf(hiddenGraceMs, ms); errandAt = clock() } }

    /**
     * THE LONGER GRACE IS FOR THE ERRAND AND NOTHING ELSE (2026-12-24, docs/EUSAFE.md §14.46). Until this date
     * [expectBack] set the grace of "the next absence", whenever that came: an errand that never left the screen (no
     * camera app, a chooser that would not open) left two minutes standing for whatever absence came next, an hour
     * later. Now the longer grace is taken only by an absence that begins within [ERRAND_START_MS] of the asking, and
     * it ends with that absence ([shown]); [errandOver] ends it where the errand failed at once. And nothing is
     * served to another app on it: [stillOpen] counts the plain half minute whatever the errand's grace is.
     */
    @Volatile private var errandAt: Long? = null
    @Volatile private var errandMs = 0L

    /** The errand asked for did not start, or is done: the next absence is an ordinary one. */
    fun errandOver() { errandAt = null }

    private fun armHidden() {
        val at = hiddenAt ?: return
        hiddenJob?.cancel()
        hiddenJob = scope.launch {
            // The same rule as [shown]: it locks once MORE than the grace has passed on the clock, and the clock
            // is asked again after every wait. (It used to wait once for what was left and then lock unasked:
            // a timer that got its turn late, with exactly the grace gone, locked a vault that coming back at
            // that same moment keeps open. 2026-12-14, the test that failed under load.)
            while (true) {
                val left = graceMs - (clock() - at)
                if (left < 0) break
                kotlinx.coroutines.delay(left + 1)
            }
            // …and only for the absence it was started for: a timer that outlived its absence locks nothing.
            if (hiddenAt == at && unlocked) lock(AWAY)
        }
    }

    fun shown() {
        rereadRecord()
        hiddenJob?.cancel(); hiddenJob = null
        // Back to a live editor: it holds the text, the copy put away is stale.
        if (editor != null && isOpen) dropParked()
        val at = hiddenAt; hiddenAt = null
        val grace = graceMs; graceMs = hiddenGraceMs; errandAt = null
        // Also here: a sleeping phone runs no timers, so the one above may not have had its turn.
        if (at != null && unlocked && (clock() - at).let { it > grace || it < 0 }) lock(AWAY)
        touched()
        timesShown++
    }

    /**
     * Open, AND not out of sight for longer than its grace by the clock: for whoever is served from an open vault
     * without bringing its window back (the phone's fill in other apps). [isOpen] alone says what the timer has got
     * round to, and a sleeping phone runs no timers: a vault left open with seconds of its half minute to go was
     * still "open" hours later, for whoever woke the phone (2026-12-24, docs/EUSAFE.md §14.41). Past the grace, or
     * with a clock that went back, it locks here and now. It starts nothing over: only [shown] ends an absence.
     */
    fun stillOpen(): Boolean {
        if (!stillUnlocked() || !isOpen) return false
        // An errand's longer grace keeps the vault for the errand's own answer, never for a fill in another app:
        // out of sight for more than the plain grace, nothing is served (and nothing is locked: the errand goes on).
        val at = hiddenAt ?: return true
        return (clock() - at) in 0..hiddenGraceMs
    }

    /**
     * THE KEY IS HERE, whatever page shows: the open page, or the offer of an easier way in after the 24 words
     * ([Screen.Quick]), which stands with the vault unlocked behind it. What locks by being away is the key, not
     * the page (as [tick] counts it since 2026-12-24): [shown], the grace's timer and [stillOpen] looked at the open
     * page only, so that offer left by Home stayed unlocked for good, and whoever came back set a new way in
     * (docs/EUSAFE.md §14.44).
     */
    val unlocked: Boolean get() = isOpen || (keyHeld && screen is Screen.Quick)

    /** As [stillOpen], for the key: unlocked, and not out of sight for longer than the grace by the clock (past it, locked here and now). */
    fun stillUnlocked(): Boolean {
        if (!unlocked) return false
        val at = hiddenAt ?: return true
        if ((clock() - at).let { it > graceMs || it < 0 }) { lock(AWAY); return false }
        return true
    }

    /**
     * The window is gone but the app lives on (the phone's Back key ends the
     * screen, not the process). An open vault stays open for its grace — the
     * timer [hidden] started keeps running — so coming straight back needs no
     * unlock. A set-up left half-way doesn't wait in memory: its words are
     * wiped and it starts again, as it always did.
     */
    fun windowGone() {
        dropFirstWords(); dropShown()
        when (val s = screen) {
            is Screen.Start -> s.phrase.wipe()
            is Screen.Quick -> { s.phrase.wipe(); lock() }   // the vault exists by now: locked, not open unseen
            else -> {}
        }
        if (screen != Screen.Open) startDoor = null
        if (screen != Screen.Open && screen != Screen.Loading) screen = when {
            record != null -> Screen.Locked
            screen == Screen.Damaged || wasDamaged -> Screen.Damaged
            else -> Screen.Welcome
        }
    }

    /**
     * THE PAGES ARE LEFT (the computer: its window was closed or put away while eusafe goes on in the tray; 2026-12-24).
     * A page can hold what must not wait behind a closed window for whoever opens it next: the 24 words on show, a
     * proof just given (which sets a new passphrase), words or a passphrase typed and not sent. One rule for all of
     * them, whatever the page and whether the vault is open or locked: every page is built anew ([pagesLeft]; what a
     * page remembered is dropped, and what it wipes when it goes is wiped), the words last shown are wiped, and a
     * proof given before no longer stands. An unsaved editor is put away sealed first and comes back with the new
     * pages, as after a lock. The vault itself stays as it is: whether closing locks is the person's switch.
     * [proofStays]: the window went away by itself a moment after the unlock another program asked for (a passkey
     * sign-in, a login box): that unlock is the proof the program waits for, and nobody has been at the pages since.
     */
    fun leavePages(proofStays: Boolean = false) {
        dropShown()
        if (!proofStays) { confirmedAt = null; freshAt = null }
        if (editor != null) { park(); editor = null }
        pagesLeft++
    }
    /** How many times the pages were left ([leavePages]): what draws them is keyed on it. */
    var pagesLeft by mutableStateOf(0); private set

    /**
     * How long the 24 words stay on show, and how long a proof is held for what follows it (a new passphrase, the
     * fingerprint), before the page lets them go by itself (ms). Short: long enough to write 24 words down once.
     */
    @Volatile var shownMs: Long = 5 * 60_000L
    /** A proof given for a change of how eusafe opens still stands: given within [shownMs], and the pages not left since. */
    private fun proofStands(): Boolean = provedWithin(shownMs)

    /** The app is closing: wipe the keys now, without waiting for running work. */
    fun closeNow() {
        closeAsks(); dropFirstWords(); dropShown()
        whenOpened.clear()   // (what waited for an unlock is let go with eusafe)
        runCatching { platform.clearCopied() }   // (a secret eusafe copied does not outlive it on the clipboard)
        park(); protect?.locked(); session?.lock(); session = null; vault = VaultState.EMPTY; filesHere = emptyMap(); filesOpened = false
        // at once and on this thread: the process may be gone before another thread runs
        if (openedAny) runCatching { platform.clearOpened(); openedAny = false }
        importPreview = null; importSealed = null; importLocked = null; importCodes = null; importPlan = emptyList(); lastImport = null; importFile = null; confirmedAt = null; freshAt = null; scannedCode = null; scannedBatch = null; scannedWifi = null
    }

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
        val line = runCatching { s.sealDraft(com.eumeter.keys.core.ParkedEditor(now.uid, now.draft, clock())) }.getOrNull()
        // Not sealed (the keys went first): an earlier sealed copy, if any, is the best there is and stays.
        if (line == null) { if (parked == null) fail("What you were typing couldn't be put away before eusafe locked. If it is gone, it has to be typed again."); return }
        parked = line
        // In memory it survives the lock; on disk it survives the process too. A disk that refuses is said, not hidden.
        runCatching { platform.localFolder().writeText(com.eumeter.keys.core.Layout.DRAFT, line) }
            .onFailure { fail("What you were typing is kept only while eusafe stays running (it couldn't be written to this ${platform.deviceWord}: ${it.message ?: it.javaClass.simpleName}).") }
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
        filesHere = s.filesHere
    }

    /** Works asked for and not finished: [busy] is true from the tap itself, so a second tap queues nothing unseen. */
    private val queued = java.util.concurrent.atomic.AtomicInteger()
    private fun work(block: suspend () -> Unit) {
        val asked = askNumber()
        // (counted and said as one step: a work ending on another thread at this moment said "not busy" over the new one)
        synchronized(queued) { queued.incrementAndGet(); busy = true }
        scope.launch {
            mutex.withLock {
                try {
                    wipeIfLocked(asked)   // a lock asked before this work: its wipe first ([lockDueAt])
                    val before = session
                    withContext(Dispatchers.IO) { block(); sendWhatChanged() }
                    // this work opened a vault, and a lock was asked after it was: that lock holds ([lockedSince])
                    if (session != null && session !== before && lockedSince(asked)) wipeIfLocked()
                } catch (e: Exception) {
                    // Said plainly: a failed save means the change was NOT saved
                    // (the editor stays open with it); stored entries are untouched.
                    fail("That didn't work: ${e.message ?: e.javaClass.simpleName}. Anything not yet saved is still on screen.")
                } catch (e: OutOfMemoryError) {
                    // (said, and eusafe goes on: a vault or a folder too large for this device ended the whole program; 2026-12-25, §14.51)
                    fail("That didn't work: this ${platform.deviceWord} has too little free memory for it. Anything not yet saved is still on screen.")
                } finally {
                    synchronized(queued) { busy = queued.decrementAndGet() > 0 }
                }
            }
        }
    }

    /** Waits, [ms] at most, until no work on the vault runs or stands in line (a save, an import, a browser's); true: none does. Never on the window's thread. */
    fun finished(ms: Long): Boolean {
        val until = System.nanoTime() + ms * 1_000_000
        while (queued.get() > 0 || mutex.isLocked) { if (System.nanoTime() > until) return false; Thread.sleep(10) }
        return true
    }

    companion object {
        /** The vault's folder when eusync carries it: eusafe's own carry folder ([LockPlatform.openFolder]). */
        const val EUSYNC_REF = "eusync:"
        const val EUSYNC_LABEL = "eusync"
        /** A typed try whose count could not be written is not judged ([tryTypedAlone]). */
        const val TRY_NOT_COUNTED = "eusafe could not keep count of this try, so it was not judged: free some space on this device and try again."
        /** The device that has the vault was asked more often than one hand-over answers ([com.eumeter.keys.core.Handover.MAX_ASKS]). */
        const val HAND_TOO_MANY = "The other device asked again too many times for one hand-over. Nothing was handed over. " +
            "Start again on both devices, with only the one device asking."
        /** One typed try at a time in this program, whichever screen it is typed on ([tryTyped]). */
        private val TRIES = Mutex()
        /** When the last wrong try was typed on any screen of this program, by device (each model's own clock). */
        private val LAST_FAIL = java.util.concurrent.ConcurrentHashMap<String, Long>()
        /** How long eusafe waits for eusync's pass before writing nothing into eusync's place ([freshEusync]). */
        internal var EUSYNC_WAIT_MS = 30_000L
        internal var EUSYNC_POLL_MS = 1_000L
        /** How long a key handed over while eusafe was locked waits for the unlock. */
        const val CODE_WAITS_MS = 60_000L
        const val HIDDEN_GRACE_MS = 30_000L
        /** How long after a question came in front its giving answers stay dead ([askArmed]). */
        const val ASK_ARM_MS = 600L
        /** How long one fingerprint stands for showing and copying passwords. */
        const val CONFIRM_MS = 30_000L
        /** How long an errand eusafe itself started (camera, chooser) may take. */
        const val ERRAND_MS = 120_000L
        /** How soon after eusafe sent the person out the absence must begin to be that errand's. */
        const val ERRAND_START_MS = 5_000L
        /** How long a fresh proof stands for an export. */
        const val FRESH_MS = 300_000L
        const val FILL_KEEPS_MS = 3_600_000L
        /** The most notices that wait their turn. */
        const val MAX_NOTICES = 12
        /** How long before locking by itself it says so. */
        const val SOON_MS = 30_000L
        private const val AWAY = "Locked: eusafe was left for a while."
        /** Something the person pressed (a save, a delete, an import), and the lock came first: it used to end without a word, the page simply locked. */
        const val LOCKED_FIRST = "eusafe locked before that was done; nothing was changed. Unlock it and do it again."
        /** The most saves that wait, in memory, for the next unlock, and how long one waits ([onNextOpen]). */
        const val MAX_WAITING = 8
        internal var WAITING_MS = 15 * 60_000L
        fun waitedTooLong(n: Int): String = (if (n == 1) "A login that waited for eusafe to be unlocked was let go" else "$n logins that waited for eusafe to be unlocked were let go") +
            " after ${waitWords(WAITING_MS)}: nothing was saved. Save again from the page."

        /** "40 s", "5 min": a wait as it is said. */
        fun waitWords(ms: Long): String = if (ms >= 120_000) "${(ms + 59_999) / 60_000} min" else "${(ms + 999) / 1000} s"

        /** "45 s", "2 min": a clearing time as it is said. */
        fun clipWords(seconds: Int): String = if (seconds % 60 == 0) "${seconds / 60} min" else "$seconds s"
    }
}

package com.eumeter.keys.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.core.Choice
import com.eumeter.keys.core.Forms
import com.eumeter.keys.core.Import
import com.eumeter.keys.core.Kinds
import com.eumeter.keys.core.Limits
import com.eumeter.keys.core.Made
import com.eumeter.keys.core.Matching
import com.eumeter.keys.core.Passkeys
import com.eumeter.keys.core.SiteMemory
import com.eumeter.keys.core.SiteRules
import com.eumeter.keys.core.Suggest
import com.eumeter.keys.core.Totp
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * What the person chose about filling in eubrowser, in ~/.config/eusafe/bridge.json (0600).
 * [clients] are the browsers they allowed, by a hash of the token each holds.
 */
data class BridgeSettings(
    val enabled: Boolean = false,
    val offerSave: Boolean = true,
    val inline: Boolean = true,
    /** Suggest a password in a new-password box (2026-12-14). */
    val suggest: Boolean = true,
    /** Offer identities and cards in address and card fields, and offer to save new ones (2026-12-15). */
    val forms: Boolean = true,
    /** Make and use passkeys for sites in the browser (2026-12-15, docs/EUSAFE.md §14.10). */
    val passkeys: Boolean = true,
    /**
     * What the person CHOSE for "Closing the window locks it" (2026-12-20), or null where they never chose: then
     * [lockOnClose] goes by what eusafe is on for. A value already in the file counts as their choice, on or off.
     */
    val closeLocks: Boolean? = null,
    val clients: List<Client> = emptyList(),
    /** eusafe is this computer's SSH agent (2026-12-21, docs/EUSAFE.md §14.21). Off until switched on. */
    val sshAgent: Boolean = false,
    /** A command in the terminal may ask for a secret, each time with a question in the window (2026-12-21, docs/EUSAFE.md §14.27). Off until switched on. */
    val terminal: Boolean = false,
    /**
     * eusafe itself switched all this off, because the file it had was not its own ([Bridge.trusted]): the person did
     * not. Said to a browser that asks how things stand, so that it offers to connect instead of keeping still as it
     * does where the person switched the filling off (2026-12-26).
     */
    val putBack: Boolean = false,
) {
    /**
     * A browser the person allowed. [exe]: the program file that asked, as the kernel named it when the person said
     * yes (2026-12-25): the token counts only from that file ([Bridge.handle], [Who]). "": allowed from inside this
     * program (the tests), never through the door.
     */
    data class Client(val name: String, val tokenHash: String, val added: Long, val exe: String = "")

    /**
     * Everything here that decides what another program may do, in one fixed line: what eusafe's seal is made over
     * ([Bridge.trusted]). Each client by its name, token hash, day and program file, in the order kept. SINCE
     * 2026-12-25 THE LINE ALSO SAYS WHERE AND WHICH WRITING IT IS: the [device] it was sealed on and a count [n] that
     * goes up with every writing, whose last value the vault keeps (eusafe-core LocalSeals), so that an older file
     * with its own good seal, or one from another computer of the same vault, is not believed.
     */
    fun sealText(device: String = "", n: Long = 0): String = "v2|device=$device|n=$n|enabled=$enabled|offerSave=$offerSave|inline=$inline|suggest=$suggest|forms=$forms|passkeys=$passkeys|lockOnClose=$closeLocks|sshAgent=$sshAgent|terminal=$terminal|" +
        clients.joinToString(";") { it.name.replace("|", "").replace(";", "") + ":" + it.tokenHash + ":" + it.added + ":" + it.exe.replace("|", "").replace(";", "") } + (if (putBack) "|putBack=true" else "")

    /**
     * The filling switched on, by a yes to a browser or in Settings. Where every choice under it is off, as eusafe
     * leaves them after a file it did not believe, it comes on with a new eusafe's own choices (2026-12-26: a browser
     * connected then filled nothing by itself and offered to save nothing, with no word why).
     */
    fun switchedOn(): BridgeSettings = (if (offerSave || inline || suggest || forms || passkeys) this
        else copy(offerSave = true, inline = true, suggest = true, forms = true, passkeys = true)).copy(enabled = true, putBack = false)

    /** The line as it was sealed before 2026-12-25 (no device, no count, no program file), read once where the vault has never counted ([Bridge.trusted]). */
    fun sealTextV1(): String = "v1|enabled=$enabled|offerSave=$offerSave|inline=$inline|suggest=$suggest|forms=$forms|passkeys=$passkeys|lockOnClose=$closeLocks|sshAgent=$sshAgent|terminal=$terminal|" +
        clients.joinToString(";") { it.name.replace("|", "").replace(";", "") + ":" + it.tokenHash + ":" + it.added }

    /**
     * Nothing here reaches further than [o] does: every switch on is on there, every browser is allowed there, and
     * closing the window locks wherever it does there. (What the person may always do, also while a change cannot be
     * counted: [Bridge.trusted].)
     */
    fun noMoreThan(o: BridgeSettings): Boolean = (!enabled || o.enabled) && (!offerSave || o.offerSave) && (!inline || o.inline) && (!suggest || o.suggest) &&
        (!forms || o.forms) && (!passkeys || o.passkeys) && (!sshAgent || o.sshAgent) && (!terminal || o.terminal) && (lockOnClose || !o.lockOnClose) && o.clients.containsAll(clients)

    /** Something is switched on that other programs reach eusafe for: closing its window then puts it away, and does not end it. */
    val staysOn: Boolean get() = enabled || sshAgent || terminal

    /**
     * Closing eusafe's window locks it at once, rather than by its own rules. As the person chose; where they never
     * did, ON while nothing reaches eusafe from outside (no filling, no SSH agent, no terminal command): an unlocked
     * eusafe with no window would then serve nobody but quick find (Jim, 2026-12-24, docs/EUSAFE.md §14.35), and off
     * while something does, so the tray's quick lock and unlock stand as they are.
     */
    val lockOnClose: Boolean get() = closeLocks ?: !staysOn

    fun toJson(seal: String? = null, n: Long = 0): String = JSONObject().put("enabled", enabled).put("offerSave", offerSave).put("inline", inline).put("suggest", suggest).put("forms", forms).put("passkeys", passkeys).put("sshAgent", sshAgent).put("terminal", terminal)
        .also { o -> closeLocks?.let { o.put("lockOnClose", it) } }   // (written only once chosen)
        .also { o -> if (putBack) o.put("putBack", true) }
        .also { o -> seal?.let { o.put("seal", it).put("n", n) } }    // (eusafe's mark that this is its own writing, and which writing: [Bridge.trusted])
        .put("clients", JSONArray(clients.map { JSONObject().put("name", it.name).put("tokenHash", it.tokenHash).put("added", it.added).put("exe", it.exe) }))
        .toString(2) + "\n"

    companion object {
        fun parse(text: String?): BridgeSettings = runCatching {
            val o = JSONObject(text ?: return BridgeSettings())
            val a = o.optJSONArray("clients") ?: JSONArray()
            BridgeSettings(o.optBoolean("enabled"), o.optBoolean("offerSave", true), o.optBoolean("inline", true), o.optBoolean("suggest", true), o.optBoolean("forms", true), o.optBoolean("passkeys", true), if (o.has("lockOnClose")) o.optBoolean("lockOnClose") else null,
                List(a.length()) { a.getJSONObject(it).let { c -> Client(c.getString("name"), c.getString("tokenHash"), c.optLong("added"), c.optString("exe")) } }, o.optBoolean("sshAgent"), o.optBoolean("terminal"), o.opt("putBack") == true)
        }.getOrDefault(BridgeSettings())

        /**
         * EVERYTHING OFF: what stands after a file was not believed ([Bridge.trusted]). Until 2026-12-25 the five
         * choices under the filling (offer to save, suggestions, made passwords, identities and cards, passkeys) were
         * kept from the file that was not believed and then sealed as eusafe's own. Nothing of such a file stands now:
         * the person switches on what they use.
         */
        val OFF = BridgeSettings(enabled = false, offerSave = false, inline = false, suggest = false, forms = false, passkeys = false, putBack = true)

        /** As kept on this computer, read without starting anything (a start at login asks before it makes a window). */
        fun kept(configDir: File = DesktopPlatform.xdg("XDG_CONFIG_HOME", ".config").resolve("eusafe")): BridgeSettings =
            parse(File(configDir, "bridge.json").takeIf { it.isFile }?.let { f -> runCatching { f.readText() }.getOrNull() })
    }
}

/**
 * eusafe's door for eubrowser on this computer (the 1Password model: the
 * browser asks, the unlocked app answers). A Unix socket in the person's
 * runtime folder (0700), one JSON request and one JSON answer per connection.
 *
 * What it will and won't do:
 *  - nothing at all unless the person switched it on (Settings), or said yes
 *    in eusafe's own window to the one question a browser may ask while it is
 *    off: to be connected ("pair", 2026-12-20, docs/EUSAFE.md §14.15). That
 *    yes switches the filling on and allows that one browser, nothing else.
 *    A no while it is off is not asked again for [AGAIN_MS];
 *  - nothing for a browser the person hasn't allowed (pairing, in eusafe);
 *  - nothing while eusafe is locked except bring eusafe forward to unlock;
 *  - a password only for an entry saved for the asking site. Another entry
 *    (one saved for another site, or saved for https where the page is http)
 *    ONLY ON THE PERSON'S YES IN EUSAFE'S OWN WINDOW, which names the entry
 *    and the asking site (2026-12-15, docs/EUSAFE.md §14.12). Until then the
 *    browser's word "elsewhere" was enough, and a paired program could read
 *    any login by saying it. The browser's word now only makes eusafe ask;
 *  - never a list of the whole vault: a search returns names, not secrets,
 *    needs [MIN_QUERY] characters, returns at most [MAX_SEARCH_ROWS] rows and
 *    is answered [MAX_SEARCHES] times a minute ("slow-down" after that);
 *  - more than [MAX_RELEASED] different logins within [RELEASED_MS] is not
 *    what a person does: each further one is asked about in eusafe's window,
 *    even one saved for the asking site (the browser alone says which site
 *    it is on, so this bound is what stands against a program that names
 *    each login's own site in turn);
 *  - an entry shared with other people is marked as that in every list
 *    ("shared": with whom), and what a person types on a page is never put
 *    into it unless they say so knowingly ("check" answers "shared");
 *  - a SUGGESTED password is made here (SecureRandom), never in the browser.
 *    While it is only a suggestion it protects nothing and is shown as it
 *    is; the moment the person fills or copies it, it is HELD in the vault
 *    ("hold", before the browser fills). From then on it is a secret like
 *    any other: lists say only that it exists and when it was made, and it
 *    travels again only for the site it was made for, when the person asks
 *    ("held": fill again, show, copy).
 *  - IDENTITIES AND CARDS (2026-12-15, docs/EUSAFE.md §14.7) belong to no
 *    site, so the site rule cannot guard them. What does: a list ("forms")
 *    says an entry's name and one telling line (a card: its network and last
 *    four figures), never a value; the values ("form") go out for ONE entry
 *    the browser says the person picked in its own list, and only for the
 *    form fields the browser names; a card's number and security code only
 *    when the frame being filled AND the page it is in are both https; and
 *    nothing is saved ("formSave") but on the person's yes in the browser's
 *    bar, the security code only when they asked for that too.
 *    "The browser says" was all that stood between a paired program and every
 *    card (until 2026-12-15, §14.13). Now EUSAFE'S OWN WINDOW ASKS, naming
 *    the card and the asking site, before a card's SECURITY CODE goes out
 *    (once for that card on that site, good for [CODE_YES_MS], so a checkout
 *    asks once) and before a SECOND card goes out since eusafe started.
 *    Identities count among the [MAX_RELEASED] different entries. A shared
 *    entry is marked as that in the list, and "formCheck" answers "shared"
 *    for one: "formSave" must name it back in "shared" to write into it.
 *    A save while eusafe is locked is NOT kept for later: it answers
 *    "locked", and the browser asks again once eusafe is open, when it can
 *    say what the save would change.
 *  - THE KNOWN-BREACH CHECK (2026-12-15, docs/EUSAFE.md §14.9) turns the
 *    direction round without opening anything new: eusafe has no internet and
 *    never connects to anything, so an allowed browser ASKS FOR WORK
 *    ("breachWork") and is handed, only while the person has the check
 *    switched on and the vault is open, five-character beginnings of SHA-1
 *    hashes to fetch from the breach service. It brings back what the service
 *    said ("breachAnswer"), which is read as hostile text. The browser is
 *    never told a password, a whole hash, which entry a beginning belongs to,
 *    or whether anything was found; eusafe never tells it an address to fetch.
 *  - PASSKEYS (2026-12-15, docs/EUSAFE.md §14.10). The private key never
 *    leaves eusafe: the browser is handed a signature, and at a creation the
 *    public key. Every request names the page and the top page; eusafe works
 *    out the origin itself, refuses any that is not https (or this machine),
 *    any frame of another origin than its top page, and any site id the page
 *    may not use ([Passkeys.refusal], the Public Suffix List eusafe carries),
 *    whatever the browser already checked. The client data the site verifies
 *    is written HERE from that origin, so a browser cannot have one site's
 *    challenge signed under another's name. A list ("passkeys") names the
 *    passkeys for exactly that site id, never a key. A passkey is MADE only
 *    on the person's yes in eusafe's own window. "User verified" is said only
 *    when eusafe itself checked the person within [Passkeys.UV_FRESH_MS];
 *    where the site requires OR PREFERS it and that is not so, eusafe's window
 *    asks, and nothing is made without the proof (2026-12-23, §14.37).
 *
 * On Linux any program running as you could talk to it while eusafe is
 * unlocked, just as it could read your keystrokes (docs/EUSAFE.md §2).
 * The question "Let … fill your logins?" therefore shows, beside the name the
 * program gives itself (which any program can give), WHICH PROGRAM is at the
 * other end of the socket as the kernel says it ([peers]): its file and its
 * process number, which the program cannot choose.
 */
class Bridge(
    private val model: LockModel,
    private val configDir: File,
    val socketPath: Path,
    private val raise: () -> Unit,
    /** Brought forward only to be unlocked for eubrowser: the window may go out of the way again after. */
    raiseToUnlock: () -> Unit = raise,
    /** The browser's "Open eusafe": the whole window. ([raise] is for a question, which may come in a small window of its own.) */
    private val show: () -> Unit = raise,
    /** The one rest for every door's questions ([AskRest]); the running program gives all three doors the same one. */
    private val rest: AskRest = AskRest(),
    /** Said before an unlock or a question comes up: where on the screen the browser says it was asked from ([asked]); null: it did not. */
    private val place: (com.eumeter.desk.PopPlace.Edge?) -> Unit = {},
) {
    // (on the thread of the request it is for)
    private val asked = ThreadLocal<com.eumeter.desk.PopPlace.Edge?>()
    private val raiseToUnlock = { place(asked.get()); raiseToUnlock() }
    private val file get() = File(configDir, "bridge.json")
    private val keptText: String? = runCatching { File(configDir, "bridge.json").takeIf { it.isFile }?.readText() }.getOrNull()
    /** Seen live by its page in Settings: a browser allowed meanwhile shows there at once. */
    var settings: BridgeSettings by mutableStateOf(BridgeSettings.parse(keptText)); private set
    private var server: ServerSocketChannel? = null
    private val random = SecureRandom()

    /**
     * A change of eusafe's own (the person, in Settings; a yes to a browser). False: not made, and said, because it
     * would let more in than now while the vault cannot be written ([NOT_KEPT]); a disk that turns out to refuse the
     * count is found a moment later, by the sealing, with the same end ([trusted]).
     */
    @Synchronized fun update(f: (BridgeSettings) -> BridgeSettings): Boolean {
        val next = f(settings)
        if (cannotCount(next)) { model.fail(NOT_KEPT); return false }
        // (a change eusafe itself makes to settings that are its own is its own; one made on top of settings not yet
        // seen to be its own is not: [trusted])
        if (own) ownText = next.sealText()
        write(next, null, 0)
        settings = next
        sealSoon()
        return true
    }

    /** [next] lets more in than what stands, and it is known already that nothing can be counted: the open vault can only be read. */
    private fun cannotCount(next: BridgeSettings): Boolean = own && model.openState() != null && model.readOnly && !next.noMoreThan(counted?.settings ?: BridgeSettings.OFF)

    private fun write(s: BridgeSettings, seal: String?, n: Long) {
        if (!configDir.exists()) { configDir.mkdirs(); runCatching { Files.setPosixFilePermissions(configDir.toPath(), PosixFilePermissions.fromString("rwx------")) } }
        com.eumeter.common.SafeFile.writeText(file, s.toJson(seal, n), ownerOnly = true)
        fileSeal = seal; fileN = n
    }

    // ---- what this computer keeps about other programs is eusafe's own writing, or counts for nothing -------------

    /** The seal the file carried, or carries now; null: none. */
    @Volatile private var fileSeal: String? = runCatching { JSONObject(keptText ?: "{}").optString("seal").takeIf { it.isNotEmpty() } }.getOrNull()
    /** The count the file's seal was made with ([BridgeSettings.sealText]); 0: none. */
    @Volatile private var fileN: Long = runCatching { JSONObject(keptText ?: "{}").optLong("n") }.getOrDefault(0L)
    /** What was kept has been seen to be eusafe's own in this run (or was put back to nothing). */
    @Volatile private var own = false
    /** The settings as eusafe itself last wrote them, in their sealing line, where the seal could not be made yet (locked). */
    @Volatile private var ownText: String? = null
    /** The last settings whose count the vault has taken, as their file stood: what a file must be for an older one never to pass ([trusted]). */
    private class Counted(val settings: BridgeSettings, val seal: String?, val n: Long)
    @Volatile private var counted: Counted? = null
    /** The settings of this run let less in than the file says, and the vault could not count that: tried again after the next unlock ([LockModel.locks] then). */
    @Volatile private var heldAt = -1
    /** What else is ended when settings are put back to less than they were: the SSH agent, the terminal command's door, where they are off now (the running program sets it). */
    @Volatile var onReset: () -> Unit = {}
    /** Where what an eusafe from before the seal kept is set aside, to be asked about once ([BeforeUpdate]); the running program sets it. */
    @Volatile internal var before: BeforeUpdate? = null
    /** eusafe starts when the person logs in, looked at before a reset takes that away (the running program sets it). */
    @Volatile internal var atLogin: () -> Boolean = { false }

    /** The person's yes to [BeforeUpdate]'s question: as it was, the browser's old permission bound to [program]; without one it is offered anew. True: kept. */
    internal fun restore(old: BridgeSettings, program: String?): Boolean =
        update { old.copy(clients = if (program == null) emptyList() else old.clients.take(MAX_OLD).map { it.copy(name = com.eumeter.keys.core.Shown.name(it.name, 60).ifEmpty { "A browser" }, exe = program) },
            putBack = program == null && old.enabled) } && trusted() && settings.sshAgent == old.sshAgent && settings.enabled == old.enabled

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun macOf(s: com.eumeter.keys.core.VaultSession, set: BridgeSettings, n: Long): String = hex(s.localMac(LABEL, set.sealText(s.deviceId, n).toByteArray(Charsets.UTF_8)))

    /**
     * [set] written as eusafe's own, with the next count: the file first, then the vault's memory of the count (a
     * stop between the two leaves a file one ahead of the vault, which is believed; the other order would leave a
     * good file behind the vault, which is not).
     *
     * FALSE: THE VAULT DID NOT TAKE THE COUNT (it can only be read, or the disk refuses), AND NOTHING WAS CHANGED: the
     * file is as it was before. Until 2026-12-25 the file was written all the same and the vault kept its old count,
     * so that every file sealed in that time passed for the newest: a browser removed then came back with the file
     * from before it (the seventh read's finding 7). The file on disk never runs ahead of what the vault has counted.
     */
    private fun sealed(s: com.eumeter.keys.core.VaultSession, set: BridgeSettings, last: Long): Boolean {
        if (s.readOnly) return false
        val before = runCatching { file.takeIf { it.isFile }?.readText() }.getOrNull(); val seal = fileSeal; val at = fileN
        val n = maxOf(last, fileN) + 1
        val mac = macOf(s, set, n)
        val ok = runCatching { write(set, mac, n); com.eumeter.keys.core.LocalSeals.reached(s, LABEL, n) }.getOrDefault(false)
        if (ok) { counted = Counted(set, mac, n); heldAt = -1 }
        else { runCatching { if (before != null) com.eumeter.common.SafeFile.writeText(file, before, ownerOnly = true) else file.delete() }; fileSeal = seal; fileN = at }
        return ok
    }

    /** As soon as it can be (the vault open), off the caller's thread: see [trusted]. */
    private fun sealSoon() { runCatching { watch.execute { runCatching { trusted() } } } }

    /**
     * WHAT THIS COMPUTER KEEPS ABOUT OTHER PROGRAMS IS EUSAFE'S OWN WRITING, OR IT COUNTS FOR NOTHING (2026-12-24,
     * docs/EUSAFE.md §14.35). `bridge.json` (which browsers may fill, whether the SSH agent and the terminal command
     * are on, what closing the window does) is a file any program of this account can write; it was read and
     * believed, so a program that added a line of its own was an allowed browser at the next start, with no question.
     *
     * Now the file carries a SEAL: a MAC over [BridgeSettings.sealText] under a key only the open vault can make
     * (eusafe-core `VaultKeys.localMac`). Before anything of the vault is given through any of the three doors, with
     * the vault open, the seal is looked at once:
     *  - it fits, or the settings are the ones this run of eusafe wrote itself while locked ([ownText]), or nothing
     *    in them reaches eusafe at all (nothing switched on, no browser, the close switch never chosen): they are
     *    eusafe's own, sealed where they were not, and stand;
     *  - it was sealed by the eusafe from before the count: believed once PER VAULT, where no computer of this vault
     *    has ever counted (2026-12-25: it was once per device, and a computer set up again from the 24 words is a new
     *    device: it believed a kept old file once more);
     *  - otherwise (no seal, as every file from before this date; or one that does not fit): NOTHING IN THE FILE IS
     *    BELIEVED. Filling, the SSH agent and the terminal command go off, no browser is allowed, the close switch
     *    is as if never chosen; the file is written so and sealed; eusafe's window says it, and the words stay. Each
     *    browser then asks to be allowed again, in the question that names the program as the computer says it.
     * While the vault is locked nothing can be checked and nothing of the vault is given; what a door does then
     * (bring up the unlock box, ask to be allowed) it does as before. A change made while locked is sealed at the
     * next unlock; quitting eusafe before that leaves it unsealed, and it is then not believed.
     * WHILE THE VAULT CANNOT BE WRITTEN no count can rise, and a new file could not be told from an older one later. So
     * then: a file is believed only where its count is exactly the vault's last; a change that lets less in holds for
     * this run and is said not to outlast it (the file stays as it was); one that lets MORE in is not made at all, and
     * said. Refused rather than everything off, because the person switched nothing on that was not believed already,
     * and a switch that goes off by itself at every start would teach them to switch it on without looking.
     * False: this request is refused. Never called on the window's own thread (it waits for the vault).
     */
    fun trusted(): Boolean {
        // ([fileSeal] null: a writing of eusafe's own waits to be sealed)
        if (own && fileSeal != null && heldAt.let { it < 0 || it == model.locks }) return true
        val now = settings
        // (one piece of work on the open vault: the count it keeps, the seal as it must be, and the writing)
        val did = runCatching { runBlocking { model.changeNow { s ->
            val last = com.eumeter.keys.core.LocalSeals.last(s.state, s.deviceId, LABEL)
            // the file's own seal fits what it says, made on this device, and is not an older writing than the vault knows of
            // (one AHEAD of the vault's count, a stop between the two writings, is taken only where the vault then counts it)
            val fits = heldAt < 0 && fileSeal != null && fileN >= last && fileSeal == macOf(s, now, fileN) && com.eumeter.keys.core.LocalSeals.reached(s, LABEL, fileN)
            synchronized(this@Bridge) {
                when {
                    settings !== now -> AGAIN             // (changed meanwhile: looked at again)
                    fits -> { own = true; ownText = null; counted = Counted(now, fileSeal, fileN); STANDS }
                    // sealed by the eusafe from before the count, on a vault that has never counted for ANY computer:
                    // believed this once and sealed anew, counted from here on (after which such a file is an old one).
                    // The browsers in it were allowed before eusafe kept which program each is: each asks once more ([from]).
                    !own && !com.eumeter.keys.core.LocalSeals.ever(s.state, LABEL) && fileN == 0L && fileSeal != null && now.clients.all { it.exe.isEmpty() } &&
                        fileSeal == hex(s.localMac(LABEL, now.sealTextV1().toByteArray(Charsets.UTF_8))) && sealed(s, now, last) -> { own = true; ownText = null; STANDS }
                    // eusafe's own writing of this run, sealed now that it can be; or a new eusafe's, with no file before it
                    // (the last: nothing is kept but what a new eusafe starts with: there is nothing in it to believe or not)
                    own || now.sealText() == ownText || now == BridgeSettings() -> { val first = heldAt < 0; own = true; ownText = null; if (sealed(s, now, last)) STANDS else hold(now, first) }
                    // (an older eusafe's file with nothing in it that is on: there is nothing to believe, and nothing to say)
                    last == 0L && BeforeUpdate.lines(BeforeUpdate.Old(now, false, false)).isEmpty() && sealed(s, BridgeSettings(), last) -> { settings = BridgeSettings(); own = true; ownText = null; STANDS }
                    // (where even that cannot be counted the file is left as it lies: it is not believed at the next start either)
                    // (and where this device never counted, the file may be an older eusafe's honest one: set aside, to be asked about)
                    else -> {
                        val aside = last == 0L && !s.readOnly && BeforeUpdate.lines(BeforeUpdate.Old(now, false, false)).isNotEmpty() && before?.keep(s, now, runCatching(atLogin).getOrDefault(false)) == true
                        if (aside) before?.standing = true
                        sealed(s, BridgeSettings.OFF, last); settings = BridgeSettings.OFF; own = true; ownText = null
                        if (fileSeal == null) fileSeal = ""; if (counted == null) counted = Counted(BridgeSettings.OFF, null, 0); if (aside) SET_ASIDE else PUT_BACK }
                }
            }
        } } }.getOrNull() ?: return true                  // locked: nothing to check with, and nothing of the vault to give
        if (did == AGAIN) return trusted()
        if (did == STANDS) return true
        if (did == HELD) { model.fail(FOR_NOW); return true }
        runCatching { onReset() }
        // (the question that follows says it, [BeforeUpdate])
        if (did == SET_ASIDE) return false
        model.fail(if (did == REFUSED) NOT_KEPT else NOT_OWN)
        return false
    }
    private val AGAIN = 0; private val STANDS = 1; private val PUT_BACK = 2; private val HELD = 3; private val REFUSED = 4; private val SET_ASIDE = 5

    /**
     * [now], eusafe's own change, could not be counted: the file goes back to the last one that was, and the change
     * holds for this run where it lets no more in than that, else it is undone. [first]: not said yet.
     */
    private fun hold(now: BridgeSettings, first: Boolean): Int {
        val c = counted
        if (c == null && now == BridgeSettings()) { fileSeal = ""; return STANDS }          // (a new eusafe's: nothing in it)
        val was = c?.settings ?: BridgeSettings.OFF
        if (c != null) runCatching { if (c.seal != null) write(c.settings, c.seal, c.n) else file.delete() }
        fileSeal = c?.seal ?: ""; fileN = c?.n ?: 0
        if (now.sealText() == was.sealText()) { heldAt = -1; return STANDS }
        if (now.noMoreThan(was)) { heldAt = model.locks; return if (first) HELD else STANDS }
        settings = was; heldAt = -1
        return REFUSED
    }

    /** Listen (always: "show" must reach a hidden eusafe); every other request needs [BridgeSettings.enabled]. */
    @Synchronized fun start() {
        if (server != null) return
        // Who connects is asked of the kernel for every connection: where that cannot be asked, nothing listens. And
        // the folder is what keeps every other account out: if it is not this account's own and closed to all others
        // (it was there before, someone else's, or its permissions would not change), nothing listens. One start for
        // all three doors ([Peer.listen]).
        val s = Peer.listen(socketPath, "filling in eubrowser")
        server = s
        Thread({
            while (s.isOpen) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                // No more at once than a browser ever needs: the rest are closed unanswered, so that nothing
                // can use up threads and memory by opening connections and saying nothing.
                if (!Peer.own(c)) { runCatching { c.close() }; continue }
                if (serving.incrementAndGet() > MAX_CONNECTIONS) { serving.decrementAndGet(); runCatching { c.close() }; continue }
                runCatching { Thread({ try { serve(c) } finally { serving.decrementAndGet() } }, "eusafe-bridge-client").apply { isDaemon = true }.start() }
                    .onFailure { serving.decrementAndGet(); runCatching { c.close() } }
            }
        }, "eusafe-bridge").apply { isDaemon = true }.start()
    }

    private val serving = java.util.concurrent.atomic.AtomicInteger()
    private val watch = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "eusafe-bridge-watch").apply { isDaemon = true } }

    @Synchronized fun stop() {
        server?.close(); server = null
        runCatching { Files.deleteIfExists(socketPath) }
    }

    private fun serve(c: SocketChannel) = try {
        c.use {
            // The request must be here, whole, within [REQUEST_MS]: a connection that sends half a line and
            // waits is closed, not kept. (Closing the channel ends the read that waits on it.)
            val late = watch.schedule({ runCatching { c.close() } }, requestMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            val request = try { readLine(c) } finally { late.cancel(false) } ?: return@use
            val answer = if (request === TOO_LONG) err("too-long") else
                // (WHICH PROCESS made this connection, asked of the kernel while it still waits: [Who])
                try { Who.of(c).let { w -> handle(JSONObject(request), w) { w?.line } } } catch (e: Throwable) { err("bad request") }
            val bytes = (answer.toString() + "\n").toByteArray(Charsets.UTF_8)
            val buf = ByteBuffer.wrap(bytes)
            // …and the answer must be taken as promptly: one that is never read does not hold a thread for ever
            val slow = watch.schedule({ runCatching { c.close() } }, requestMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            try { while (buf.hasRemaining()) c.write(buf) } finally { slow.cancel(false) }
        }
    } catch (_: Throwable) {}      // a connection that broke, was closed for being late, or asked what cannot be answered: nothing to say to it

    private fun readLine(c: SocketChannel): String? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteBuffer.allocate(4096)
        while (true) {
            buf.clear()
            val n = c.read(buf)
            if (n < 0) break
            for (i in 0 until n) {
                val b = buf.get(i)
                if (b == '\n'.code.toByte()) return out.toString(Charsets.UTF_8)
                // A request longer than any real one is refused as that, not read on and not read as far as it got.
                if (out.size() >= MAX_REQUEST) return TOO_LONG
                out.write(b.toInt())
            }
        }
        return out.takeIf { it.size() > 0 }?.toString(Charsets.UTF_8)
    }

    /** How long a connection has to send its request, and to take its answer (ms). */
    @Volatile internal var requestMs: Long = REQUEST_MS

    // ---- the requests ---------------------------------------------------------

    /**
     * The programs connected to this socket right now, as the kernel says: "/path/to/program (process 1234)", several
     * when several are connected; null where that cannot be told (no `ss` on this computer, or it is not allowed to
     * look). Asked of `ss -Hxp`, which reads the kernel's own table of sockets: each connection to [socketPath] names
     * the socket at its other end, and that socket the process that holds it. `/proc/<pid>/exe` is the file that
     * process runs. None of this is said by the program itself. Run only when a browser asks to be allowed.
     */
    internal fun peers(): String? = Peers.of(socketPath.toString())

    /** One request as its handler gets it: what was asked, the page it names, and who is at the other end (asked only when needed). */
    private class Call(val req: JSONObject, val url: String, val host: String?, val peer: () -> String?, val who: Who? = Who.INSIDE)

    /**
     * EVERY VERB THE BRIDGE ANSWERS, EACH BESIDE ITS ROW IN [VERBS] (2026-12-24). A verb with no row, or a row with
     * no verb, and no bridge is made (the check under this, and BridgeVerbsTest): what a verb gives, what it writes,
     * its bound, its question and what eusafe's window says of it are written down before it can be asked for.
     */
    private val handlers: Map<String, (Call) -> JSONObject> = linkedMapOf(
        "show" to { _ -> show(); ok() },
        "status" to { c -> status(c.req, c.who) },
        "pair" to { c -> pair(c.req, c.peer, c.who) },
        "logins" to { c -> logins(c) },
        "search" to { c -> search(c) },
        "secret" to { c -> secret(c) },
        "check" to { c -> check(c) },
        "save" to { c -> save(c.req, c.url, c.host) },
        "suggest" to { c -> suggest(c.req, c.url, c.host) },
        "hold" to { c -> hold(c.req, c.url, c.host) },
        "held" to { c -> held(c) },
        "keep" to { c -> keep(c.req, c.url) },
        "forms" to { c -> forms(c.req, c.url, c.host) },
        "form" to { c -> form(c) },
        "formCheck" to { c -> formCheck(c.req) },
        "formSave" to { c -> formSave(c.req) },
        "breachWork" to { c -> breachWork(c.req) },
        "breachAnswer" to { c -> breachAnswer(c.req) },
        "passkeys" to { c -> passkeys(c.req, c.url) },
        "passkeyGet" to { c -> passkeyGet(c) },
        "passkeyCreate" to { c -> passkeyCreate(c.req, c.url) },
    )
    init { check(handlers.keys == VERBS.keys) { "the bridge's verbs and their table differ: " + ((handlers.keys - VERBS.keys) + (VERBS.keys - handlers.keys)) } }
    /** The verbs this bridge answers (the tests). */
    internal val handled: Set<String> get() = handlers.keys

    /**
     * [who]: the process that made the connection ([Who]); null where the kernel could not be asked; [Who.INSIDE] for
     * a call made inside this program. A TOKEN COUNTS ONLY FROM THE PROGRAM FILE IT WAS GIVEN TO (2026-12-25): the
     * token lies in the browser's own settings file, where any program of the account can read it, and was the whole
     * proof. Sent by another file, it is "not-allowed" for every verb, and eusafe's window says which file tried.
     */
    fun handle(req: JSONObject, who: Who? = Who.INSIDE, peer: () -> String? = { null }): JSONObject {
        val op = req.optString("op")
        val verb = VERBS[op]
        atLock()
        if (model.openState() != null) rest.unlocked()
        // (the three that an unpaired program may ask: to bring eusafe up, how things stand, and to be allowed)
        if (verb != null && !verb.paired) return handlers.getValue(op)(Call(req, "", null, peer, who))
        val s = settings
        if (!s.enabled) return err("off")
        if (!known(req)) return err("not-allowed")
        if (!from(req, who)) return err("not-allowed")
        if (verb == null) return err("unknown")
        // what this computer keeps about other programs must be eusafe's own writing before any of it counts ([trusted])
        if (!trusted()) return err("off")
        // (a layer from before what this eusafe can work with: no half fill, and the one line it can show says what to do)
        if (req.optInt("door", 0) < NEEDS) return err(TOO_OLD)
        // (looking may have undone a change that could not be kept: a browser of that change is not allowed after all)
        if (!settings.enabled || !known(req)) return err("off")
        val url = (req.opt("url") as? String).orEmpty()
        // (only the browser allowed here is listened to about that, and it is kept on a screen: eu-desk PopPlace.under)
        asked.set(placeOf(req))
        val answer = try { handlers.getValue(op)(Call(req, url, Import.hostOf(url), peer, who)) } finally { asked.remove() }
        // THE ANSWER GOES TO WHOM IT WAS MADE FOR (2026-12-25): a request can stand two minutes while the person is asked.
        // Whoever asked must be that same process, still running the browser's file, at the moment the answer leaves.
        return if (who?.still() == true) answer else err("not-allowed")
    }

    /** `at` of a request: a place on an X11 screen, in its pixels, as AWT counts them. */
    internal fun placeOf(req: JSONObject, scale: Double = runCatching { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.defaultTransform.scaleX }.getOrDefault(1.0)): com.eumeter.desk.PopPlace.Edge? {
        val at = req.optJSONObject("at") ?: return null
        val x = at.optDouble("x"); val y = at.optDouble("y")
        return if (x.isFinite() && y.isFinite() && scale > 0) com.eumeter.desk.PopPlace.Edge((x / scale).toInt(), (y / scale).toInt(), at.optBoolean("end")) else null
    }

    /** The browser the token of [req] was given to; null: none. */
    private fun client(req: JSONObject): BridgeSettings.Client? {
        val token = req.optString("token").takeIf { it.isNotEmpty() } ?: return null
        val h = hash(token).toByteArray()
        return settings.clients.firstOrNull { MessageDigest.isEqual(it.tokenHash.toByteArray(), h) }
    }

    /** The token of [req] comes from the program file it was given to. Said in eusafe's window, once per file, where it does not. */
    private fun from(req: JSONObject, who: Who?): Boolean {
        val c = client(req) ?: return false
        // (by the file it runs, looked up here, and not by the name that is read of it: [Who.runs])
        if (who != null && who.runs(c.exe)) return true
        // (allowed by an eusafe that did not yet keep which program a browser is: nothing is given on the token alone,
        // and the browser's next "connect" is the one question that binds it, keeping its place in the list: [pair])
        if (c.exe.isEmpty()) {
            if (strangers.add("unbound " + c.name)) model.fail("${c.name} was allowed before eusafe kept which program it is. Connect it once more from the browser: eusafe asks you in a question that names the program.")
            return false
        }
        // the browser itself, its file replaced under it by an update: nothing to be afraid of, and nothing it can be told by
        if (who?.replaced == c.exe) {
            if (strangers.add("replaced " + c.exe)) model.fail("${c.name} was updated, or its file replaced, while it is running, so eusafe cannot tell any more that it is ${c.name}. It is given nothing until you close it and start it again.")
            return false
        }
        if (who?.apart == true) {
            if (strangers.add("apart " + who.exe)) model.fail("${c.name}'s permission to fill was used by another program: ${who.line}. ${Who.APART}")
            return false
        }
        val line = who?.line ?: "a program eusafe could not find out"
        if (strangers.add(line.substringBefore(" (process"))) model.fail("${c.name}'s permission to fill was used by another program: $line. It was given nothing. " +
            "${c.name} was allowed as ${com.eumeter.keys.core.Shown.name(c.exe, 200).ifEmpty { "a program inside eusafe" }}. If you did not start that program, find out what did; removing ${c.name} in Settings and allowing it again gives it a new permission.")
        return false
    }
    private val strangers = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * WHAT A YES ONCE GIVEN LEAVES IN MEMORY ENDS WITH THE LOCK (2026-12-25): the yes to a card's code for a site
     * (it stood for its own half hour, through a lock and the next unlock), the cards already given, and the passwords
     * suggested and not yet used. With [Released]'s count and the SSH agent's ticks, which always ended there, that is
     * every yes this door remembers. Looked at as each request comes in.
     */
    private fun atLock() {
        val n = model.locks
        if (n == locksSeen) return
        locksSeen = n
        synchronized(cardsOut) { cardsOut.clear(); codeYes.clear() }
        synchronized(candidates) { candidates.clear() }
    }
    @Volatile private var locksSeen = model.locks
    /** How many suggestions, cards given and yeses to a card's code are remembered just now (the tests). */
    internal val remembered: Int get() = synchronized(cardsOut) { cardsOut.size + codeYes.size } + synchronized(candidates) { candidates.size }

    private fun status(req: JSONObject, who: Who? = Who.INSIDE): JSONObject {
        // (to a browser that gives a token, with the vault open: what is kept is looked at before it is called allowed, [trusted])
        if (settings.enabled && known(req)) trusted()
        val s = settings
        // (allowed: its token, from the program file the token was given to; a token from another file is told nothing more than a stranger)
        val allowed = s.enabled && known(req) && client(req)?.let { who?.runs(it.exe) } == true
        return ok().put("enabled", s.enabled).put("locked", model.openState() == null)
            // (switched off by eusafe itself, not by the person: the browser says so and offers to connect)
            .also { if (s.putBack && !s.enabled) it.put("asks", true) }
            // (which door this is: what a browser's layer must know to work with it, [DOOR])
            .put("door", DOOR).put("needs", NEEDS)
            .put("paired", allowed).put("offerSave", s.offerSave).put("inline", s.inline).put("suggest", s.suggest).put("forms", s.forms)
            // (whether the known-breach check is on is said only to a browser the person allowed: to anyone else the word is not there at all)
            // (and so with passkeys)
            .also { if (allowed) it.put("breach", model.breach.on).put("passkeys", s.passkeys)
                // (how long a secret eusafe copied stays on the clipboard: the browser clears what it copied after the same time)
                .put("clipSeconds", model.record?.clipSeconds ?: com.eumeter.keys.ui.LockPlatform.CLEAR_SECONDS) }
    }

    /**
     * The logins saved for the page's own address: names and usernames, never a secret. A LISTING IS PACED TOO
     * (2026-12-24): asked of address after address it draws the map of the vault, so it is answered [MAX_LISTS]
     * times a minute and [MAX_LISTS_HOUR] an hour, as often as a person opens pages with a sign-in box and no oftener.
     */
    private fun logins(c: Call): JSONObject {
        val state = model.openState() ?: return locked("${clientName(c.req)} asks to fill a login for ${c.host ?: "a page"}. Unlock to continue.", c.req)
        if (!lists.allow()) return err("slow-down")
        return ok().put("host", c.host).put("items", rows(state, Matching.split(state, c.url, null).first, true))
    }

    private fun search(c: Call): JSONObject {
        val req = c.req
        val state = model.openState() ?: return locked("${clientName(req)} asks for a login. Unlock to continue.", req)
        // A SEARCH IS WHAT A PERSON TYPES, and is bounded as that (docs/EUSAFE.md §14.12): no list of everything
        // for an empty question, a few rows, and only so many questions a minute. AND ONLY SO MANY DIFFERENT NAMES AN
        // HOUR (2026-12-24): at sixty searches a minute of eight rows each, two letters at a time named most of a
        // vault in a minute or two. A login of another address than the page's counts once when a search first names
        // it; past [MAX_NAMED] of those in an hour a search answers "slow-down".
        val q = req.optString("query").trim().lowercase()
        if (q.length < MIN_QUERY) return ok().put("items", JSONArray())
        if (!searches.allow()) return err("slow-down")
        val found = state.logins
            .filter { it.current.title.lowercase().contains(q) || it.current.user.lowercase().contains(q) ||
                it.current.urls.any { u -> u.lowercase().contains(q) } }
            .take(MAX_SEARCH_ROWS)
        if (!named.allow(found.filter { !Matching.matches(it.current, c.url, null) }.map { it.uid })) return err("slow-down")
        return ok().put("items", JSONArray(found.map { row(state, it).put("matches", Matching.matches(it.current, c.url, null)) }))
    }

    private fun check(c: Call): JSONObject {
        val req = c.req; val url = c.url
        val state = model.openState() ?: return locked(null)
        // the shared rules (eusafe-core Made): a sign-in with a held password becomes or updates the login
        // (exact: a login is "known" or offered for update only when it is saved for exactly this host; one saved for
        // another host of the same site stays as it is and this sign-in is offered as its own. docs/EUSAFE.md §14.41, 7d)
        // A CHECK CONFIRMS A PASSWORD, so it is paced like everything that gives one (2026-12-24): "known"
        // against "update" tells a right guess from a wrong one. A person sends a sign-in form a few times a
        // minute at most; and a password that differs from the saved one a handful of times in five minutes.
        if (!checks.allow()) return err("slow-down")
        // (the user name as "save" will keep it: one cleaner, so what is asked about is what would be saved)
        return when (val x = Made.onSubmit(state, url, null, keptWord(req.optString("user")), req.optString("password"), exact = true)) {
            Made.Submit.Known -> ok().put("known", true)
            is Made.Submit.Update -> if (!differing.allow()) err("slow-down") else ok().put("update", x.login.current.title)
            // only an entry SHARED with other people has this site and name: said as that, with whom, and with
            // its id, which "save" must name back for the typed password to go into it (never by default)
            is Made.Submit.Shared -> ok().put("shared", x.login.current.title.ifBlank { "(untitled)" }).put("with", state.sharedWithWords(x.login)).put("id", x.login.uid)
            is Made.Submit.FromHeld -> ok().put("new", true).put("held", true)
            // the person's yes was given when it was filled; only the username was missing
            is Made.Submit.Complete -> ok().put("complete", true)
            Made.Submit.New -> ok().put("new", true)
        }
    }

    /**
     * A PROGRAM ASKS TO BE ALLOWED. Since 2026-12-25:
     *  - THE QUESTION IS ASKED WITH THE VAULT OPEN, after an unlock where eusafe was locked. A yes given while locked
     *    could not be sealed (the seal is the open vault's), so the unlock that followed found settings without
     *    eusafe's seal, switched everything off and said they had been changed from outside, of eusafe's own yes.
     *  - THE QUESTION NAMES THE PROCESS THAT MADE THE CONNECTION, and the yes counts only if that process still runs
     *    the file the question named ([Who.still]): a program could ask and then turn into another, which the
     *    question then named. What is allowed is that FILE: the token it is given counts from no other ([handle]).
     */
    private fun pair(req: JSONObject, peer: () -> String?, who: Who? = Who.INSIDE): JSONObject {
        if (who == null) return err("declined")       // (the kernel does not say who asks: nobody is allowed unseen)
        // What is shown to the person is letters and figures only: a name cannot bring line breaks or signs of its own.
        val name = req.optString("name", "A browser").filter { it.isLetterOrDigit() || it in " .-_" }.trim().take(60).ifEmpty { "A browser" }
        // A YES IS FOR A FILE, so only a program whose file can be told is asked about (2026-12-25): one in a sandbox or
        // container of its own carries whatever name it was given there, and one whose file was replaced is no file here.
        if (!who.named) {
            if (strangers.add("pair " + who.line.substringBefore(" (process"))) model.fail(
                if (who.apart) "$name asked to be connected, and was not: ${who.line}. ${Who.APART} A browser installed as a Flatpak or a Snap cannot be connected to this eusafe."
                else if (who.replaced != null) "$name asked to be connected, and was not: its file was replaced or deleted since it was started. Close it, start it again, and connect it then."
                else "$name asked to be connected, and was not: the computer does not say which program it is (${who.line}).")
            return err(if (who.apart) "sandboxed" else if (who.replaced != null) "replaced" else "declined")
        }
        if (model.openState() == null) {
            // (no vault here yet, or one being set up: there is nothing a yes could be sealed with)
            if (model.screen !is LockModel.Screen.Locked) return err(if (model.record == null) "no-vault" else "locked")
            if (!settings.enabled && declinedAt?.let { System.nanoTime() - it < againMs * 1_000_000 } == true) return err("declined")
            if (rest.resting(WHO_PAIR)) { rest.say(model); return err("declined") }
            if (!rest.unlockAsked(WHO_PAIR)) { rest.say(model); return err("locked") }
            val why = "$name asks to be connected to eusafe. Unlock, and eusafe asks you about it."; model.attention = why
            raiseToUnlock()
            val until = System.nanoTime() + pairMs * 1_000_000
            while (model.openState() == null && System.nanoTime() < until && model.screen is LockModel.Screen.Locked) Thread.sleep(100)
            if (model.attention === why) model.attention = null
            if (model.openState() == null) return err("locked")
            rest.unlocked()
        }
        // (what is kept is looked at first, so that a yes is not given on top of settings that are then not believed: [trusted])
        trusted()
        // THE ONE QUESTION AFTER AN UPDATE GOES FIRST ([BeforeUpdate]): its yes gives this browser its permission back,
        // and then there is nothing left to ask here.
        before?.let { b ->
            if (b.standing) { place(asked.get()); raise() }
            val until = System.nanoTime() + pairMs * 1_000_000
            while (b.standing && model.openState() != null && System.nanoTime() < until) Thread.sleep(50)
            if (model.openState() == null) return err("locked")
            if (b.standing) return err("busy")
        }
        // (what a yes allows could not be counted while the vault can only be read: not asked at all, [trusted])
        if (model.readOnly) { model.fail(NOT_KEPT); return err("read-only") }
        val off = !settings.enabled
        // (a token from the program it was given to: allowed already. From any other, or from a browser allowed before
        // eusafe kept which program it is, it is a program asking to be allowed, and the question names it.)
        if (!off && known(req) && from(req, who)) return ok()
        // (a no to being switched on stands a while: a program that asks over and over brings no window forward each time)
        if (off && declinedAt?.let { System.nanoTime() - it < againMs * 1_000_000 } == true) return err("declined")
        // (and with the filling ON there was no rest at all: a program could ask to be allowed without end. Three noes
        // rest the question, as every door's: [AskRest]. Whoever asks to be allowed has no name of its own yet.)
        if (rest.resting(WHO_PAIR)) { rest.say(model); return err("declined") }
        // One question at a time. A second asker gets "busy" at once: it cannot put its own name over the
        // question the person is reading, nor hold a thread each for two minutes.
        if (!pairing.compareAndSet(false, true)) return err("busy")
        val answer = CompletableDeferred<Boolean>()
        val yes = try {
            // (the one process that made this connection, where the kernel says it; inside this program, what the caller names)
            place(asked.get())
            model.pairAsk = LockModel.PairAsk(name, answer, if (who === Who.INSIDE) runCatching(peer).getOrNull() else who.line, switchesOn = off)
            raise()
            runBlocking { withTimeoutOrNull(pairMs) { answer.await() } } == true
        } finally {
            if (model.pairAsk?.answer === answer) model.pairAsk = null
            pairing.set(false)
        }
        if (!yes) { if (off) declinedAt = System.nanoTime(); if (rest.no(WHO_PAIR)) rest.say(model); return err("declined") }
        rest.yes(WHO_PAIR)
        // THE YES WAS FOR WHAT THE QUESTION NAMED: the same process, still running that file. One that became another
        // while the question stood is allowed nothing, and eusafe says so.
        if (!who.still() || who.exe == null) {
            model.fail("$name was not allowed: the program that asked (${who.line}) was no longer the same program when you answered. Ask again from the browser itself.")
            return err("declined")
        }
        // (locked while the question stood: a yes that cannot be sealed is not kept)
        if (model.openState() == null) return err("locked")
        // a browser allowed before the filling was switched off keeps its token: one browser, one line in the list
        // ([kept]: the change is sealed and counted before the browser is told yes)
        fun kept(answer: JSONObject) = if (trusted() && settings.enabled) answer else err("read-only")
        if (known(req) && client(req)?.exe == who.exe) { update { it.switchedOn() }; return kept(ok()) }
        // (a browser allowed before eusafe kept which program it is: bound now, to the one the question named)
        client(req)?.takeIf { it.exe.isEmpty() }?.let { old ->
            update { it.switchedOn().copy(clients = it.clients.map { c -> if (c === old || c == old) c.copy(exe = who.exe.orEmpty()) else c }) }; return kept(ok())
        }
        val token = ByteArray(32).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        update { it.switchedOn().copy(clients = it.clients + BridgeSettings.Client(name, hash(token), System.currentTimeMillis(), who.exe.orEmpty())) }
        return kept(ok().put("token", token))
    }

    private val pairing = java.util.concurrent.atomic.AtomicBoolean(false)
    /** How long the person has to answer a browser asking to be allowed (ms). */
    @Volatile internal var pairMs: Long = 120_000
    @Volatile private var declinedAt: Long? = null
    /** How long a no given while the filling is off stands without asking again (ms). */
    @Volatile internal var againMs: Long = AGAIN_MS

    private fun secret(c: Call): JSONObject {
        val req = c.req; val url = c.url; val host = c.host
        val state = model.openState() ?: return locked("${clientName(req)} asks to fill a login. Unlock to continue.", req)
        val h = state.entry(req.optString("id"))?.takeIf { !it.deleted && !it.current.archived && it.current.kind == EntryVersion.KIND_LOGIN }
            ?: return err("no-such-login")
        var e = h.current
        val matches = Matching.matches(e, url, null)
        if (!matches && !req.optBoolean("elsewhere")) return err("not-for-this-site")
        // The browser's "elsewhere" only makes eusafe ASK; what it says of "remember" is not read at all.
        val want = released.wants(e.uid)
        val many = want?.many == true
        if (!matches || want != null) {
            if (host == null) return err("no-site")
            val site = (Matching.schemeOf(url) ?: "https") + "://" + host
            // saved for this very site's https address, asked for on its http page
            val plain = !matches && Matching.schemeOf(url) == "http" && Matching.matches(e, "https://$host", null)
            var asked: LockModel.FillAsk? = null
            val yes = fillAsk(req) { answer ->
                LockModel.FillAsk(clientName(req), e.title.ifBlank { "(untitled)" }, e.user, site,
                    e.urls.mapNotNull { Import.hostOf(it) }.distinct().take(3), elsewhere = !matches, plain = plain, many = many,
                    mayRemember = !matches && h.share == null && !model.readOnly, shared = if (h.share != null) state.sharedWithWords(h) else null, answer = answer,
                    since = since(want, c.peer)).also { asked = it }
            } ?: return err("busy")
            if (!yes) return err("declined")
            released.granted(want)
            // (the vault may have locked, and the entry gone, while the window asked)
            e = model.openState()?.entry(e.uid)?.takeIf { !it.deleted && !it.current.archived && it.current.kind == EntryVersion.KIND_LOGIN }?.current ?: return err("declined")
            val a = asked
            // (the tick is a save the person asked for: not kept, it is said; it used to be lost without a word)
            if (a != null && a.mayRemember && a.remember && !Matching.matches(e, url, null)) {
                betweenLookAndWrite?.invoke()
                val kept = runCatching { runBlocking { model.saveNow(e.uid, EntryDraft.of(e).copy(urls = e.urls + site), openedIn = h.place) } }
                if (kept.getOrNull() == null) model.fail("The login was filled, but \"Offer it on $site from now on\" was not kept: " +
                    (kept.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName } ?: "eusafe locked first") + ".")
            }
        }
        released.note(e.uid); model.filled()
        val code = Totp.parse(e.totp)?.let { Totp.code(it, System.currentTimeMillis() / 1000) }.orEmpty()
        return ok().put("user", e.user).put("password", e.password).put("totp", code)
    }

    /** How long the person has to answer eusafe's window about a login for another site (ms). */
    @Volatile internal var fillMs: Long = 120_000
    private val fillAsking = java.util.concurrent.atomic.AtomicBoolean(false)

    /** eusafe's own window asks about a login; the answer, false when the time is up, null when another question of this kind is already open. */
    private fun fillAsk(req: JSONObject, make: (CompletableDeferred<Boolean>) -> LockModel.FillAsk): Boolean? {
        // (a browser whose questions were refused three times is not asked about again for a while: nothing comes to
        // the front and the answer is no, [AskRest]. "elsewhere" asked every time, without end, until 2026-12-24.)
        val who = whoOf(req)
        if (rest.resting(who)) { rest.say(model); return false }
        if (!fillAsking.compareAndSet(false, true)) return null
        val answer = CompletableDeferred<Boolean>()
        return try {
            place(asked.get())
            model.fillAsk = make(answer)
            raise()
            (runBlocking { withTimeoutOrNull(fillMs) { answer.await() } } == true).also { yes ->
                if (yes) rest.yes(who) else if (rest.no(who)) rest.say(model)
            }
        } finally {
            if (model.fillAsk?.answer === answer) model.fillAsk = null
            fillAsking.set(false)
        }
    }

    /** The asker a request stands for, to the one rest ([AskRest]): the browser it was allowed as, by its token. */
    private fun whoOf(req: JSONObject?): String = "browser:" + (req?.optString("token")?.takeIf { it.isNotEmpty() }?.let { hash(it).take(16) } ?: "")

    /** The longer memory's part of a question, where that is why it is asked: how many, and which program ([Released.wants]). */
    private fun since(want: Want?, peer: () -> String?): LockModel.Since? =
        want?.count?.takeIf { it > 0 }?.let { LockModel.Since(it, runCatching(peer).getOrNull()) }

    /** So many times within so long, and no more ([allow] counts one); and, where given, so many within a longer time. */
    private class Paced(private val max: Int, private val ms: Long, private val maxLong: Int = Int.MAX_VALUE, private val msLong: Long = HOUR_MS) {
        private val at = java.util.ArrayDeque<Long>()
        @Synchronized fun allow(now: Long = clock()): Boolean {
            while (at.isNotEmpty() && now - at.first() > maxOf(ms, if (maxLong == Int.MAX_VALUE) 0 else msLong)) at.removeFirst()
            if (at.count { now - it <= ms } >= max || at.size >= maxLong) return false
            at.addLast(now); return true
        }
    }

    /** So many DIFFERENT things within an hour ([allow] counts those not counted yet; all of them or none). */
    private class Different(private val max: Int) {
        private val at = LinkedHashMap<String, Long>()
        @Synchronized fun allow(ids: List<String>, now: Long = clock()): Boolean {
            at.entries.removeAll { now - it.value > HOUR_MS }
            val fresh = ids.filter { it !in at }
            if (at.size + fresh.size > max) return false
            fresh.forEach { at[it] = now }; return true
        }
    }
    private val searches = Paced(MAX_SEARCHES, 60_000)
    /** The different logins of other addresses that searches named within the hour. */
    private val named = Different(MAX_NAMED)
    /** Listings: the logins of a page, the passkeys of a site; and the identities and cards (which belong to no site). */
    private val lists = Paced(MAX_LISTS, 60_000, MAX_LISTS_HOUR)
    private val passkeyLists = Paced(MAX_LISTS, 60_000, MAX_LISTS_HOUR)
    private val formLists = Paced(MAX_FORM_LISTS, 60_000, MAX_LISTS_HOUR)
    /** New things put into the vault on the browser's word: logins, held passwords, identities and cards. */
    private val news = Paced(MAX_NEW, RELEASED_MS, MAX_NEW_HOUR)
    private val formChecks = Paced(MAX_SEARCHES, 60_000)
    private val checks = Paced(MAX_CHECKS, 60_000)
    /** Sign-ins sent with a password other than the saved one: each tells "not that one". */
    private val differing = Paced(MAX_DIFFERING, RELEASED_MS)
    /** Passkey signatures given with no question of eusafe's own. */
    private val signs = Paced(MAX_RELEASED, RELEASED_MS)
    /** Saved passwords written over on the browser's word. */
    private val overwrites = Paced(MAX_DIFFERING, RELEASED_MS)

    /** Why eusafe asks before one more entry goes: [many] in a short time, and/or [count] different ones since the unlock (0: not for that). */
    private class Want(val many: Boolean, val count: Int)

    /**
     * The different logins, made passwords, identities and passkey sign-ins that went to a browser.
     * LATELY: past [MAX_RELEASED] of them within [RELEASED_MS], eusafe asks about each further one.
     * AND SINCE THE UNLOCK (2026-12-24): the short window alone forgot, so twelve every five minutes went for ever with
     * no question, some two hundred logins in an hour and a half. Past [MAX_SINCE] different entries since eusafe
     * was unlocked it asks once, with the count and the program; a yes lets that many more go ([granted]). A lock
     * starts the count again ([locks]).
     */
    private class Released(private val locks: () -> Int) {
        private val at = LinkedHashMap<String, Long>()
        private val since = HashSet<String>()
        private var sinceLock = -1
        private var upTo = MAX_SINCE
        private fun trim(now: Long) {
            at.entries.removeAll { now - it.value > RELEASED_MS }
            if (sinceLock != locks()) { since.clear(); upTo = MAX_SINCE; sinceLock = locks() }
        }
        @Synchronized fun wants(uid: String): Want? {
            trim(clock())
            val many = uid !in at && at.size >= MAX_RELEASED
            val long = uid !in since && since.size >= upTo
            return if (many || long) Want(many, if (long) since.size else 0) else null
        }
        @Synchronized fun note(uid: String) { val now = clock(); trim(now); at.putIfAbsent(uid, now); since += uid }
        /** The person said yes to the question [want] was: where it was the longer memory's, as many more may go before it asks again. */
        @Synchronized fun granted(want: Want?) { if (want != null && want.count > 0) { trim(clock()); upTo = since.size + MAX_SINCE } }
    }
    private val released = Released { model.locks }

    /** For the tests: run between a save's look at the lock and its write, the moment a lock can land in (nothing sets it in the program). */
    @Volatile internal var betweenLookAndWrite: (() -> Unit)? = null

    private fun save(req: JSONObject, url: String, host: String?): JSONObject {
        if (host == null) return err("no-site")
        // WHAT A PAGE'S FORM SAID IS KEPT CLEANED AND NOT ENDLESS (2026-12-25): a user name and a title go through the
        // one cleaner for another's words (eusafe-core Shown.kept: by code point, no control or steering marks, cut at a
        // length); it used to be kept as sent, 300 000 characters with a line break and a mark that turns text round.
        // The password is kept exactly as typed, and one longer than any site takes is refused, not cut.
        val user = keptWord(req.optString("user")); val password = req.optString("password")
        if (password.isEmpty()) return err("no-password")
        if (password.length > MAX_PASSWORD) return err("too-long")
        val title = keptWord(req.optString("title")).ifBlank { host }
        // "shared": the id "check" gave for an entry shared with other people, said back only when the person chose
        // "Update the shared one". Without it nothing typed on a page ever goes into a shared entry (eusafe-core Made).
        val intoShared = (req.opt("shared") as? String)?.takeIf { it.isNotEmpty() }
        // A SAVED PASSWORD IS WRITTEN OVER ON THE BROWSER'S WORD ALONE (the person's yes was given in the browser, which
        // eusafe cannot see), so (2026-12-24): the one it replaces stays in the entry's history, where it can be read and
        // put back; eusafe's own window says that it happened, naming the entry; and only [MAX_DIFFERING] are written
        // over within [RELEASED_MS], the next is refused ("slow-down") and nothing is changed.
        fun doSave(): String {
            var over: String? = null
            val r = runBlocking { model.changeNow<List<Made.Saved?>> { s ->
                val x = Made.onSubmit(s.state, url, null, user, password, exact = true)
                val writesOver = when (x) { is Made.Submit.Update -> x.login; is Made.Submit.Shared -> x.login.takeIf { intoShared == it.uid }; else -> null }
                if (writesOver != null && !overwrites.allow()) return@changeNow listOf(null)
                // (and a NEW login is not put in without end either: a browser's word could fill the vault, which
                // eusync then carries to every device; 2026-12-24)
                if (x is Made.Submit.New && !news.allow()) return@changeNow listOf(null)
                over = writesOver?.current?.title?.ifBlank { host }
                listOf(Made.save(s, url, null, user, password, title, intoShared, exact = true))
            } } ?: return "locked"
            return when (r[0]) {
                null -> "slow-down"
                Made.Saved.KNOWN -> "known"
                Made.Saved.UPDATED -> { over?.let { model.notice = "${clientName(req)} saved a new password for \"$it\". The one before is kept in its history." }; "updated" }
                Made.Saved.ADDED -> "added"
            }
        }
        // WHAT WAITS SEES TO ITSELF (2026-12-23). Its answer used to be thrown away: locked again before its turn
        // (a lock asked while the unlock was still working), or refused, the login was dropped and nobody was told,
        // after the browser had been answered "queued". Locked again, it waits for the next opening; refused, it says so.
        val waited = object : () -> Unit {
            // (when it first waited: locked again before its turn, it waits on from then, not from now; LockModel.onNextOpen)
            val since = model.steady()
            override fun invoke() {
                // (it waited through a lock, when nothing could be checked: the browser it came from must be one eusafe itself allowed, [trusted])
                if (!trusted() || !known(req)) { model.fail("Your login for $host, which waited for eusafe to be unlocked, was not saved: the browser it came from is no longer allowed. Save it again from the page."); return }
                val r = try { doSave() } catch (e: Exception) {
                    model.fail("Your login for $host, which waited for eusafe to be unlocked, was not saved: ${e.message ?: e.javaClass.simpleName}. Save it again from the page."); return
                }
                when (r) {
                    "locked" -> if (!model.onNextOpen(since, this)) model.fail("Your login for $host, which waited for eusafe to be unlocked, was not saved: too many others wait. Save it again from the page.")
                    "slow-down" -> model.fail("Your login for $host, which waited for eusafe to be unlocked, was not saved: too many logins were saved or changed from the browser in a short time. Save it again from the page.")
                    else -> model.notice = "Your login for $host, which waited for eusafe to be unlocked, is saved."
                }
            }
        }
        fun queue(): JSONObject {
            // (no more wait than [LockModel.MAX_WAITING]: one more is not kept, and the browser is told "locked", as
            // it is for a card or an address, and asks again once eusafe is open)
            if (!model.onNextOpen(waited.since, waited)) return locked("Unlock eusafe to save your login for $host.", req)
            locked("Unlock eusafe to save your login for $host.", req)
            return ok().put("queued", true)
        }
        if (model.openState() == null) return queue()
        betweenLookAndWrite?.invoke()
        val saved = try { doSave() } catch (e: IllegalStateException) { return err("read-only") }
        // (locked between the look above and the write: the same as locked before it, never "eusafe did not take it")
        return when (saved) { "locked" -> queue(); "slow-down" -> err("slow-down"); else -> ok().put("saved", saved) }
    }

    // ---- suggested passwords (docs/EUSAFE.md, "Suggested passwords") -------------

    /** A suggestion shown in the browser and not yet used: memory only, briefly. Nothing is held until "hold". */
    private class Candidate(val site: String, val password: String, val choice: Choice, val adjusted: Boolean, val at: Long)
    private val candidates = LinkedHashMap<String, Candidate>()

    private fun remember(c: Candidate): String = synchronized(candidates) {
        val now = System.currentTimeMillis()
        candidates.entries.removeAll { now - it.value.at > CANDIDATE_MS }
        while (candidates.size >= MAX_CANDIDATES) candidates.remove(candidates.keys.first())
        val id = ByteArray(12).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        candidates[id] = c
        id
    }

    /**
     * What the dropdown at a password box shows: what is held for this site
     * (that it exists and when it was made; never the password), and, when
     * asked ("make"), a new suggestion shaped by the box's own limits, then by
     * what the person last set for this site, then by what they set now.
     */
    private fun suggest(req: JSONObject, url: String, host: String?): JSONObject {
        // the switch stops new suggestions; what is already held stays said and reachable
        if (req.optBoolean("make") && !settings.suggest) return err("suggest-off")
        if (host == null) return err("no-site")
        val state = model.openState() ?: return locked("${clientName(req)} asks to suggest a password for $host. Unlock to continue.", req)
        val out = ok().put("host", host)
        // ONLY WHAT WAS MADE FOR EXACTLY THIS HOST IS SAID HERE (2026-12-24, eusafe-core Matching.exact, as the phone
        // does, docs/EUSAFE.md §14.45): the dropdown of a page at evil.example.com is not where the password made
        // for example.com is offered. It was taken by site, so any host of the site was told of it.
        val held = Made.held(state, url, null).firstOrNull { Matching.exact(it.current, url) }
        // (that a password is held for a site, and its id, is counted among what goes to a browser: asked of site
        // after site it would list them all. Past the bound nothing is said, "slow-down"; 2026-12-24)
        if (held != null) {
            if (released.wants(held.uid) != null) return err("slow-down")
            released.note(held.uid)
            out.put("held", JSONObject().put("id", held.uid).put("at", held.current.at).put("length", held.current.password.length)
                .put("earlier", Made.earlier(held).size))
        }
        if (!req.optBoolean("make")) return out
        val rules = SiteRules(
            req.optInt("max", -1).takeIf { it > 0 }, req.optInt("min", -1).takeIf { it > 0 },
            req.optString("rules").takeIf { it.isNotBlank() },
        )
        val limits = Limits.of(rules)
        val remembered = SiteMemory.choice(state, url, null)
        val base = remembered ?: Choice()
        // the person's own hand on the controls: said by the browser, and what makes the choice worth remembering
        val adjusted = req.optBoolean("adjusted")
        val choice = if (!adjusted) base else Choice(
            req.optInt("length", base.length), req.optBoolean("upper", base.upper), req.optBoolean("digits", base.digits), req.optBoolean("symbols", base.symbols))
        val recipe = Suggest.recipe(choice, limits)
        val password = Suggest.make(recipe, random)
        val id = remember(Candidate(host, password, recipe.choice, adjusted, System.currentTimeMillis()))
        return out.put("candidate", JSONObject().put("id", id).put("password", password)
            .put("length", recipe.length).put("upper", recipe.upper).put("digits", recipe.digits).put("symbols", recipe.symbols)
            .put("min", limits.min).put("max", limits.max)
            // which sets the site leaves to the person (the others are not offered as switches)
            .put("free", JSONObject().put("upper", limits.upper == null).put("digits", limits.digits == null)
                .put("symbols", limits.symbols == null && limits.symbolSet.isNotEmpty()))
            .put("note", limits.note() ?: "").put("remembered", remembered != null))
    }

    /**
     * HELD AT ONCE: the browser says the person filled (or copied) suggestion
     * [id]; it is in the vault before the browser fills. Only a suggestion
     * this eusafe made, and only for the site it was made for. What the person
     * set on it is remembered for that site.
     */
    private fun hold(req: JSONObject, url: String, host: String?): JSONObject {
        if (host == null) return err("no-site")
        val c = synchronized(candidates) { candidates[req.optString("id")] } ?: return err("no-such-suggestion")
        if (c.site != host) return err("not-for-this-site")
        if (model.openState() == null) return locked("${clientName(req)} asks to keep the password made for $host. Unlock to continue.", req)
        betweenLookAndWrite?.invoke()
        // HOLDING IS A WRITE ON THE BROWSER'S WORD, and is paced as one (2026-12-24; there was no bound, and each hold
        // is an entry or a version in the vault): [MAX_NEW] within [RELEASED_MS], [MAX_NEW_HOUR] an hour, then
        // "slow-down" and nothing is held. It is held under exactly this host (eusafe-core Made.hold).
        if (!news.allow()) return err("slow-down")
        // (a list of one, so that "locked before the write" (null) is told from "not held" (a null inside it))
        val uid = (try {
            runBlocking { model.changeNow { s ->
                val uid = Made.hold(s, url, null, c.password)
                if (uid != null && c.adjusted) SiteMemory.remember(s, url, null, c.choice)
                listOf(uid)
            } }
        } catch (e: IllegalStateException) { return err("read-only") } ?: return locked("${clientName(req)} asks to keep the password made for $host. Unlock to continue.", req))[0] ?: return err("not-held")
        val state = model.openState() ?: return err("not-held")
        val h = state.entry(uid) ?: return err("not-held")
        return ok().put("held", JSONObject().put("id", uid).put("at", h.current.at).put("length", c.password.length))
            .put("logins", rows(state, Matching.split(state, url, null).first, true))
    }

    /** The held password itself, for the site it was made for, when the person asks (fill again, show, copy). */
    private fun held(c: Call): JSONObject {
        val req = c.req; val url = c.url
        val state = model.openState() ?: return locked("${clientName(req)} asks for the password made for this site. Unlock to continue.", req)
        val h = state.entry(req.optString("id"))?.takeIf { !it.deleted && !it.current.archived && it.current.kind == EntryVersion.KIND_MADE } ?: return err("no-such-password")
        if (!Matching.matches(h.current, url, null)) return err("not-for-this-site")
        // A MADE PASSWORD IS A PASSWORD: it counts among the different entries given to a browser, and past the bound
        // eusafe's own window asks about each further one, as for a login (2026-12-24; it was given uncounted).
        // MADE FOR ANOTHER HOST OF THE SITE: never given by the browser's word alone. eusafe's own window says which
        // host it was made for and which one asks, every time (2026-12-24; the phone's "Fill it here?").
        var e = h.current
        val other = !Matching.exact(h.current, url)
        val want = released.wants(h.uid)
        val many = want?.many == true
        if (other || want != null) {
            val host = Import.hostOf(url) ?: return err("no-site")
            val site = (Matching.schemeOf(url) ?: "https") + "://" + host
            val madeFor = Made.madeFor(h).ifBlank { host }
            val yes = fillAsk(req) { answer -> LockModel.FillAsk(clientName(req), "the password made for $madeFor", "", site, madeFor.split(", "), elsewhere = other, plain = false,
                many = many, mayRemember = false, shared = null, answer = answer, what = "password", since = since(want, c.peer)) } ?: return err("busy")
            if (!yes) return err("declined")
            released.granted(want)
            e = model.openState()?.entry(h.uid)?.takeIf { !it.deleted && !it.current.archived && it.current.kind == EntryVersion.KIND_MADE }?.current ?: return err("declined")
        }
        released.note(h.uid); model.filled()
        return ok().put("password", e.password).put("at", e.at)
    }

    /**
     * The person's yes to "Save as a login?" (or "Update …"): never without it. A login already there gets the made
     * password only when it is saved for exactly this host (eusafe-core Made.mayUpdate, the one rule; 2026-12-24).
     */
    private fun keep(req: JSONObject, url: String): JSONObject {
        if (model.openState() == null) return locked("${clientName(req)} asks to save the password made for this site as a login. Unlock to continue.", req)
        val into = req.optString("into").takeIf { it.isNotEmpty() }
        betweenLookAndWrite?.invoke()
        // WITH "into" THIS WRITES OVER A SAVED PASSWORD ON THE BROWSER'S WORD, exactly as "save" does, and is held to
        // the same (2026-12-24; it was neither paced nor said): suggest, hold, keep{into} replaced the password of any
        // login "logins" names, as often as asked, with nothing in eusafe's window. Now it shares "save"'s bound
        // ([overwrites]: [MAX_DIFFERING] within [RELEASED_MS], then "slow-down" and nothing is changed), eusafe's
        // window says which login got it, and the password before stays in that login's history.
        var over: String? = null; var slow = false
        // (locked between the look above and the write is "locked", as before it; it used to answer "no-such-password")
        val r = (try {
            runBlocking { model.changeNow { s ->
                val login = into?.let { s.state.entry(it) }
                if (login != null && !overwrites.allow()) { slow = true; return@changeNow listOf(null) }
                over = login?.current?.title?.ifBlank { Import.hostOf(url) ?: "(untitled)" }
                listOf(Made.keep(s, req.optString("id"), url, null, keptWord(req.optString("user")), into, exact = true))
            } }
        } catch (e: IllegalStateException) { return err("read-only") }
            ?: return locked("${clientName(req)} asks to save the password made for this site as a login. Unlock to continue.", req))[0] ?: return err(if (slow) "slow-down" else "no-such-password")
        if (r == Made.Saved.UPDATED) over?.let { model.notice = "${clientName(req)} put the password eusafe made into \"$it\". The one before is kept in its history." }
        return ok().put("saved", if (r == Made.Saved.UPDATED) "updated" else "added")
    }

    // ---- identities and cards in forms (docs/EUSAFE.md §14.7; the rules are eusafe-core's Forms) ------

    /**
     * Both the frame that would be filled ("url") and the page it sits in ("top") are https: what a card's number
     * and code need. Both must be said: a request that leaves the page out is not taken to be its own page.
     */
    private fun secure(req: JSONObject, url: String): Boolean {
        fun https(u: String) = u.startsWith("https://") && Import.hostOf(u) != null
        return https(url) && https((req.opt("top") as? String).orEmpty())
    }

    /** The form field names a request carries: only names eusafe knows, each once, no more than a form has. */
    private fun names(req: JSONObject, key: String = "fields"): List<String> {
        val a = req.optJSONArray(key) ?: return emptyList()
        return (0 until minOf(a.length(), 4 * Forms.MAX_FIELDS)).mapNotNull { a.opt(it) as? String }.filter { Forms.kindOf(it) != null }.distinct().take(Forms.MAX_FIELDS)
    }

    /** What a submitted form held, as the request says it: text values under names eusafe knows, cut to what a field may hold. */
    private fun said(req: JSONObject, kind: String): Map<String, String> {
        val o = req.optJSONObject("values") ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (name in Forms.namesOf(kind)) (o.opt(name) as? String)?.take(Forms.MAX_VALUE)?.let { out[name] = it }
        return out
    }

    private fun kindOf(req: JSONObject): String? = req.optString("kind").takeIf { it == Forms.IDENTITY || it == Forms.CARD }

    /**
     * The identities and cards the list under an address or card field may show: a name and one telling line each,
     * the most recently used first. Cards only for an https frame in an https page ("cards":"not-https" otherwise,
     * so the browser can say why there are none).
     */
    private fun forms(req: JSONObject, url: String, host: String?): JSONObject {
        if (!settings.forms) return err("forms-off")
        val state = model.openState() ?: return locked("${clientName(req)} asks to fill a form on ${host ?: "a page"}. Unlock to continue.", req)
        // (identities and cards belong to no site, so this list cannot be kept to the page's own: it is paced; 2026-12-24)
        if (!formLists.allow()) return err("slow-down")
        val wanted = req.optJSONArray("kinds")?.let { a -> (0 until minOf(a.length(), 8)).mapNotNull { a.opt(it) as? String } } ?: listOf(Forms.IDENTITY, Forms.CARD)
        val out = ok().put("host", host)
        val items = JSONArray()
        for (kind in listOf(Forms.IDENTITY, Forms.CARD)) {
            if (kind !in wanted) continue
            if (kind == Forms.CARD && !secure(req, url)) { out.put("cards", "not-https"); continue }
            for (h in model.byUse(Forms.offered(state, kind)).take(MAX_FORM_ROWS))
                items.put(JSONObject().put("id", h.uid).put("kind", kind).put("title", h.current.title.ifBlank { "(untitled)" }).put("line", Forms.line(h.current))
                    .also { if (h.share != null) it.put("shared", state.sharedWithWords(h)) })
        }
        return out.put("items", items)
    }

    /**
     * What ONE identity or card puts into the form fields the browser names, each with the other shapes a box may
     * want it in. The browser asks only after the person picked the entry in its list. A card: https only; its
     * security code, and any other card than the first, only on the person's yes in eusafe's window ([mayCard]).
     */
    private fun form(c: Call): JSONObject {
        val req = c.req; val url = c.url
        if (!settings.forms) return err("forms-off")
        val state = model.openState() ?: return locked("${clientName(req)} asks to fill a form. Unlock to continue.", req)
        val h = state.entry(req.optString("id"))?.takeIf { !it.deleted && !it.current.archived && (it.current.kind == Forms.IDENTITY || it.current.kind == Forms.CARD) }
            ?: return err("no-such-entry")
        if (h.current.kind == Forms.CARD && !secure(req, url)) return err("not-https")
        val site = siteOf((req.opt("top") as? String).orEmpty()) ?: siteOf(url) ?: return err("no-site")
        val inside = siteOf(url)?.takeIf { it != site }
        val shared = if (h.share != null) state.sharedWithWords(h) else null
        var withoutCode = false
        if (h.current.kind == Forms.CARD) when (mayCard(req, h, site, inside, shared)) {
            null -> return err("busy")
            CardYes.NO -> return err("declined")
            CardYes.WITHOUT_CODE -> withoutCode = true
            CardYes.YES -> Unit
        } else released.wants(h.uid)?.let { want ->
            val yes = fillAsk(req) { answer -> LockModel.FillAsk(clientName(req), h.current.title.ifBlank { "(untitled)" }, "", site, emptyList(), elsewhere = false, plain = false, many = want.many,
                mayRemember = false, shared = shared, answer = answer, what = "identity", since = since(want, c.peer)) } ?: return err("busy")
            if (!yes) return err("declined")
            released.granted(want)
        }
        // (the vault may have locked, and the entry gone, while the window asked)
        if (model.openState()?.entry(h.uid)?.takeIf { !it.deleted && !it.current.archived } == null) return err("declined")
        released.note(h.uid); model.filled()
        model.used(h.uid)
        val values = JSONObject()
        // "present": boxes the form has but that are not to be filled (one that already holds something). They shape
        // what is asked for (a street stays one line when the form has a second line of its own) and get no value.
        val asked = names(req)
        for ((name, v) in Forms.values(h.current, (asked + names(req, "present")).distinct())) if (name in asked && !(withoutCode && name == "cc-csc"))
            values.put(name, JSONObject().put("v", v.value).put("alt", JSONArray(v.forms)))
        return ok().put("kind", h.current.kind).put("values", values)
    }

    private fun siteOf(u: String): String? = Import.hostOf(u)?.let { (Matching.schemeOf(u) ?: "https") + "://" + it }

    private enum class CardYes { YES, WITHOUT_CODE, NO }
    /** The cards that went to a browser since eusafe started, and when the person said yes to a card's code for a site. Memory only. */
    private val cardsOut = HashSet<String>()
    private val codeYes = HashMap<String, Long>()

    /**
     * May this card go out? THE FIRST card since eusafe started, without its code: yes, the pick in the browser's
     * list is enough (its number is on every receipt of a shop she buys at). ITS CODE, or ANOTHER CARD than those
     * already given: the person says so in eusafe's own window. A yes to the code holds for that card on that site
     * for [CODE_YES_MS]: one checkout, with a second try and a payment firm's frame, asks once. Null: another
     * question is open.
     */
    private fun mayCard(req: JSONObject, h: EntryHistory, site: String, inside: String?, shared: String?): CardYes? {
        val key = h.uid + "|" + site + "|" + inside.orEmpty()
        val now = System.currentTimeMillis()
        val (another, code) = synchronized(cardsOut) {
            codeYes.entries.removeAll { now - it.value !in 0..CODE_YES_MS }
            (cardsOut.isNotEmpty() && h.uid !in cardsOut) to ("cc-csc" in names(req) && h.current.field(Forms.CSC).isNotBlank() && key !in codeYes)
        }
        var asked: LockModel.FillAsk? = null
        if (another || code) {
            val yes = fillAsk(req) { answer -> LockModel.FillAsk(clientName(req), h.current.title.ifBlank { "(untitled)" }, "", site, emptyList(), elsewhere = false, plain = false, many = false,
                mayRemember = false, shared = shared, answer = answer, what = "card", card = LockModel.CardAsk(Forms.line(h.current), code, inside, another)).also { asked = it } } ?: return null
            if (!yes) return CardYes.NO
        }
        val without = code && asked?.withoutCode == true
        synchronized(cardsOut) {
            cardsOut += h.uid
            if (code && !without) codeYes[key] = System.currentTimeMillis()
        }
        return if (without) CardYes.WITHOUT_CODE else CardYes.YES
    }

    /**
     * A form was sent with an address or a card in it: is that known here, an update of an entry of the person's own,
     * one of a SHARED entry ("shared": its name, "with": whom), or new? "changes" names the fields that would differ,
     * "was" what the entry holds in them and "now" what the form says, so that the bar can say old and new. Never a card's number or a code, and
     * "was" only within the bound on different entries ([released]): it is a value going out.
     */
    private fun formCheck(req: JSONObject): JSONObject {
        if (!settings.forms) return err("forms-off")
        val kind = kindOf(req) ?: return err("no-kind")
        val state = model.openState() ?: return locked(null)
        if (!formChecks.allow()) return err("slow-down")
        fun was(e: EntryHistory, changes: List<String>): JSONObject {
            val o = JSONObject()
            if (released.wants(e.uid) != null) return o
            for (n in changes) if (n != Kinds.CARD_NUMBER && n != Forms.CSC && e.current.fields.none { it.name == n && it.hidden }) o.put(n, e.current.field(n))
            if (changes.isNotEmpty() && kind == Forms.IDENTITY) released.note(e.uid)
            return o
        }
        val form = said(req, kind)
        val read = Forms.read(kind, form).orEmpty()
        // the form's own values as eusafe would keep them: what the browser itself just said, under eusafe's field names
        fun now(changes: List<String>) = JSONObject().also { o -> for (n in changes) if (n != Kinds.CARD_NUMBER && n != Forms.CSC) o.put(n, read[n]) }
        return when (val c = Forms.check(state, kind, form)) {
            Forms.Check.Nothing -> ok().put("nothing", true)
            is Forms.Check.Known -> ok().put("known", true)
            is Forms.Check.Update -> ok().put("update", c.entry.current.title.ifBlank { "(untitled)" }).put("id", c.entry.uid).put("changes", JSONArray(c.changes)).put("was", was(c.entry, c.changes)).put("now", now(c.changes)).put("moved", c.moved)
            is Forms.Check.Shared -> ok().put("shared", c.entry.current.title.ifBlank { "(untitled)" }).put("with", state.sharedWithWords(c.entry)).put("id", c.entry.uid)
                .put("changes", JSONArray(c.changes)).put("was", was(c.entry, c.changes)).put("now", now(c.changes))
            Forms.Check.New -> ok().put("new", true)
        }
    }

    /** The person's yes to "Save this address / card in eusafe?" (or "Update …"). The security code only with "code". Locked: eusafe comes forward to be unlocked and NOTHING is kept; see the class's words. */
    private fun formSave(req: JSONObject): JSONObject {
        if (!settings.forms) return err("forms-off")
        val kind = kindOf(req) ?: return err("no-kind")
        val code = req.optBoolean("code")
        val form = said(req, kind)
        if (Forms.read(kind, form, code) == null) return err("nothing-to-save")
        val into = req.optString("into").takeIf { it.isNotEmpty() }
        val intoShared = (req.opt("shared") as? String)?.takeIf { it.isNotEmpty() }
        val fresh = req.optBoolean("fresh")
        // A SAVE OVER A SAVED IDENTITY OR CARD ("into", "shared") IS HELD TO WHAT A SAVE OVER A PASSWORD IS (2026-12-24;
        // it was neither paced nor said: the Home address could be rewritten from the browser without a word): the
        // same bound ([overwrites]), eusafe's window says which entry was changed, and what it held stays in its
        // history. A NEW one is paced with the new logins ([news]).
        var over: String? = null
        val what = if (kind == Forms.CARD) "card" else "address"
        fun doSave(): String = when (runBlocking { model.changeNow<List<Forms.Saved?>> { s ->
            val target = if (fresh) null else (into ?: intoShared)
            if (target != null) {
                if (!overwrites.allow()) return@changeNow listOf(null)
                over = s.state.entry(target)?.current?.title?.ifBlank { "(untitled)" }
            } else if (!news.allow()) return@changeNow listOf(null)
            listOf(Forms.save(s, kind, form, into, fresh, code, intoShared))
        } }.let { if (it == null) "locked" else it[0] }) {
            "locked" -> "locked"
            null -> "slow-down"
            Forms.Saved.NOTHING -> "nothing"
            Forms.Saved.KNOWN -> "known"
            Forms.Saved.UPDATED -> { over?.let { model.notice = "${clientName(req)} changed your $what \"$it\". What it held before is kept in its history." }; "updated" }
            Forms.Saved.ADDED -> "added"
            else -> "nothing"
        }
        if (model.openState() == null) return locked(if (kind == Forms.CARD) "Unlock eusafe to save the card." else "Unlock eusafe to save the address.", req)
        betweenLookAndWrite?.invoke()
        val saved = try { doSave() } catch (e: IllegalStateException) { return err("read-only") }
        // (locked between the look above and the write: the same as locked before it, never "eusafe did not take it")
        return when (saved) {
            "locked" -> locked(if (kind == Forms.CARD) "Unlock eusafe to save the card." else "Unlock eusafe to save the address.", req)
            "slow-down" -> err("slow-down")
            else -> ok().put("saved", saved)
        }
    }

    // ---- the known-breach check (docs/EUSAFE.md §14.9; the rules are eusafe-core's Breach) ----------

    /** When an allowed browser last asked for work (ms, this bridge's own run); 0: not yet. For the page's "waiting for eubrowser". */
    @Volatile var breachAskedAt = 0L; private set
    /** How long "breachWork" with "wait" is held open for work to come (ms). */
    @Volatile internal var breachWaitMs: Long = BREACH_WAIT_MS

    /**
     * The browser asks whether there is anything to fetch. The answer is a job's name and up to [BREACH_BATCH]
     * beginnings, each exactly five capital hex characters, or "none". With "wait" the question is held up to
     * [breachWaitMs] for work to come (the person pressing Check now), so that it starts at once and the browser
     * need not ask every second. Off: "breach-off", at once. Locked: there is no work (and nobody is asked to
     * unlock for it: nothing here brings eusafe forward).
     */
    private fun breachWork(req: JSONObject): JSONObject {
        if (!model.breach.on) return err("breach-off")
        breachAskedAt = System.currentTimeMillis()
        val until = System.nanoTime() + (if (req.optBoolean("wait")) breachWaitMs else 0) * 1_000_000
        while (true) {
            val w = model.breach.work(BREACH_BATCH)
            if (w != null) return ok().put("job", w.job).put("prefixes", JSONArray(w.prefixes))
            if (System.nanoTime() >= until || !model.breach.on || server == null) return ok().put("none", true)
            Thread.sleep(250)
        }
    }

    /**
     * What the service said for one beginning ("body": its answer as text), or that it could not be fetched
     * ("error": why, in words). Only for a beginning of that job that was handed out and is not answered yet;
     * the reply says "taken" or why not, never what was found.
     */
    private fun breachAnswer(req: JSONObject): JSONObject {
        if (!model.breach.on) return err("breach-off")
        val job = (req.opt("job") as? String).orEmpty()
        val prefix = (req.opt("prefix") as? String).orEmpty()
        if (!com.eumeter.keys.core.Breach.isPrefix(prefix)) return err("not-a-prefix")
        val body = req.opt("body") as? String
        if (body == null) {
            // (the words are the browser's: shown to the person as its words, cut short, letters and plain signs only)
            val why = (req.opt("error") as? String).orEmpty().filter { it.isLetterOrDigit() || it in " .,:-_()'" }.trim().take(120).ifEmpty { "it could not be fetched" }
            return if (model.breach.failed(job, prefix, "eubrowser: $why")) ok().put("taken", true) else err("not-asked")
        }
        return when (val refused = model.breach.answer(job, prefix, body)) {
            null -> ok().put("taken", true)
            com.eumeter.keys.ui.BreachCheck.NO_JOB, com.eumeter.keys.core.Breach.Run.NOT_ASKED -> err(refused)
            else -> err("not-a-range")
        }
    }

    private fun rows(state: com.eumeter.keys.core.VaultState, list: List<EntryHistory>, matches: Boolean) = JSONArray(list.map { row(state, it).put("matches", matches) })

    // ---- passkeys (docs/EUSAFE.md §14.10; the rules and the bytes are eusafe-core's Passkeys) ------------

    /** How long the person has to answer eusafe's window about a passkey (ms). */
    @Volatile internal var passkeyMs: Long = 120_000
    private val passkeyAsking = java.util.concurrent.atomic.AtomicBoolean(false)

    private class Site(val origin: Passkeys.Origin, val rpId: String)

    /**
     * The page and the site id of a passkey request, checked by eusafe: null and the refusal otherwise. The frame must be
     * the top page's own origin (v1: no passkeys in another site's frame, whatever the page's permissions say).
     */
    private fun site(req: JSONObject, url: String): Pair<Site?, JSONObject?> {
        val origin = Passkeys.origin(url) ?: return null to err("not-for-this-site")
        val top = (req.opt("top") as? String)?.let { Passkeys.origin(it) } ?: return null to err("cross-origin")
        if (top != origin) return null to err("cross-origin")
        val rpId = (req.opt("rpId") as? String)?.takeIf { it.isNotEmpty() } ?: origin.host
        if (Passkeys.refusal(origin, rpId) != null) return null to err("not-for-this-site")
        return Site(origin, rpId) to null
    }

    private fun ids(req: JSONObject, name: String): List<String> =
        req.optJSONArray(name)?.let { a -> (0 until minOf(a.length(), MAX_PASSKEY_IDS)).mapNotNull { a.opt(it) as? String }.filter { Passkeys.isId(it) } }.orEmpty()

    private fun challenge(req: JSONObject): ByteArray? = (req.opt("challenge") as? String)?.let { Passkeys.unb64(it) }?.takeIf { it.size in 16..1024 }

    /**
     * What the site said about checking the person (WebAuthn Level 3 §5.8.6, UserVerificationRequirement): "required",
     * "discouraged", and everything else is "preferred", which is also what the standard reads when nothing is said
     * (§5.4.4, §5.5). Until 2026-12-23 only "required" made eusafe ask. Google and most large sites say "preferred":
     * a passkey made then, with nobody checked in the last two minutes, was made "not verified", and the site
     * rightly kept asking for the password beside it (Jim's first one). Now eusafe asks for the proof whenever the
     * site requires OR prefers it; only "discouraged" skips it. THE FLAG ITSELF IS NEVER SET FROM THIS WORD: only
     * from [LockModel.provedWithin].
     */
    private fun uvWanted(req: JSONObject): String = Passkeys.uvWord(req.opt("uv"))   // (one reading for the computer and the phone: eusafe-core)

    /** Three noes rest the question: the rule is eusafe-core's [com.eumeter.keys.core.PasskeyRest], the same on the phone. The browser is told "resting", and says so. */
    @Volatile internal var passkeyClock: () -> Long = { System.currentTimeMillis() }
    private val passkeyRest = com.eumeter.keys.core.PasskeyRest { passkeyClock() }
    private fun saidNo(rpId: String) = passkeyRest.saidNo(rpId)
    private fun askedEnough(rpId: String): Boolean = passkeyRest.resting(rpId).also { if (it) model.notice = passkeyRest.words(rpId) }
    /** The sites whose answers are remembered just now (the tests). */
    internal val passkeyRests: Set<String> get() = passkeyRest.sites

    private fun clientName(req: JSONObject): String {
        val h = hash(req.optString("token"))
        return settings.clients.firstOrNull { it.tokenHash == h }?.name ?: "A browser"
    }

    /**
     * The passkeys eusafe keeps for this site id: each one's id, its login, the account. Never a key. Locked: says so and
     * does NOT bring eusafe forward (a page asks this by itself; the person has done nothing yet).
     */
    private fun passkeys(req: JSONObject, url: String): JSONObject {
        if (!settings.passkeys) return err("passkeys-off")
        val (site, no) = site(req, url); if (site == null) return no!!
        val state = model.openState() ?: return ok().put("locked", true)
        if (!passkeyLists.allow()) return err("slow-down")
        val held = Passkeys.forSite(state, site.rpId, ids(req, "allow")).take(MAX_PASSKEY_ROWS)
        return ok().put("rpId", site.rpId).put("items", JSONArray(held.map { JSONObject().put("id", it.passkey.id).put("entry", it.entry.uid)
            .put("title", it.entry.current.title.ifBlank { site.rpId }).put("user", it.passkey.account).put("name", it.passkey.displayName).put("created", it.passkey.created) }))
    }

    /** eusafe's own window asks; the answer, or false when the time is up or another question is already open. */
    @Volatile private var ranOut = false
    private fun ask(req: JSONObject, make: (CompletableDeferred<Boolean>) -> LockModel.PasskeyAsk): Boolean? {
        // (the one rest of every door, beside the passkey question's own per site: a browser refused three times,
        // whatever it asked, brings nothing to the front for a while. Answered as a question that ran out.)
        val who = whoOf(req)
        if (rest.resting(who)) { rest.say(model); ranOut = true; return false }
        if (!passkeyAsking.compareAndSet(false, true)) return null
        val answer = CompletableDeferred<Boolean>()
        return try {
            place(asked.get())
            model.passkeyAsk = make(answer)
            raise()
            // (run out with no answer: not a yes, and not a no either, [saidNo])
            val said = runBlocking { withTimeoutOrNull(passkeyMs) { answer.await() } }
            ranOut = said == null
            if (said == true) rest.yes(who) else if (rest.no(who)) rest.say(model)
            said == true
        } finally {
            if (model.passkeyAsk?.answer === answer) model.passkeyAsk = null
            passkeyAsking.set(false)
        }
    }

    /**
     * SIGN IN with the passkey [id] the person chose in the browser's own list. The signature is over eusafe's own
     * authenticator data and the hash of client data eusafe wrote itself from the origin it checked.
     */
    private fun passkeyGet(c: Call): JSONObject {
        val req = c.req; val url = c.url
        if (!settings.passkeys) return err("passkeys-off")
        val (site, no) = site(req, url); if (site == null) return no!!
        val ch = challenge(req) ?: return err("bad request")
        val id = (req.opt("id") as? String)?.takeIf { Passkeys.isId(it) } ?: return err("bad request")
        val state = model.openState() ?: return locked("${clientName(req)} asks to sign in to ${site.rpId} with a passkey. Unlock to continue.", req)
        val held = Passkeys.forSite(state, site.rpId, ids(req, "allow")).firstOrNull { it.passkey.id == id } ?: return err("no-such-passkey")
        // THE PROOF, where the site requires or prefers one and nobody was checked in the last two minutes: asked in
        // eusafe's own window, which comes to the front. No proof, no signature. The one way round it: a site that only
        // PREFERS the check, and a passkey that was made unchecked (so the site took it that way): the person may then
        // choose, in that window, to sign in without, told that the site will ask for the password too.
        val want = uvWanted(req)
        var asked = false
        if (want != "discouraged" && !model.provedWithin(Passkeys.UV_FRESH_MS)) {
            asked = true
            if (askedEnough(site.rpId)) return err("resting")
            val mayWeak = want == "preferred" && !held.passkey.madeVerified
            var shown: LockModel.PasskeyAsk? = null
            val yes = ask(req) { LockModel.PasskeyAsk(clientName(req), site.rpId, held.passkey.rpName, held.passkey.account, null, prove = true, sign = true, answer = it, mayWeak = mayWeak).also { a -> shown = a } } ?: return err("busy")
            if (!yes) { if (!ranOut) saidNo(site.rpId); return err("declined") }
            if (!model.provedWithin(Passkeys.UV_FRESH_MS) && !(mayWeak && shown?.weak == true)) return err("declined")
        }
        // A SIGNATURE GIVEN WITH NO QUESTION OF EUSAFE'S OWN IS A SIGN-IN, and is counted as a password given is
        // (2026-12-24; it was neither counted nor bounded). The person chose the passkey in the browser's list, which
        // eusafe cannot see, so the browser's word is taken up to a bound and no further: the passkey's entry counts
        // among the [MAX_RELEASED] different entries within [RELEASED_MS], and no more than [MAX_RELEASED] such
        // signatures are given in that time. Past either, eusafe's own window asks about this one.
        if (!asked) {
            val over = !signs.allow()
            val want = released.wants(held.entry.uid)
            if (over || want != null) {
                if (askedEnough(site.rpId)) return err("resting")
                val yes = ask(req) { LockModel.PasskeyAsk(clientName(req), site.rpId, held.passkey.rpName, held.passkey.account, null, prove = false, sign = true, answer = it,
                    many = over || want?.many == true, since = since(want, c.peer)) } ?: return err("busy")
                if (!yes) { if (!ranOut) saidNo(site.rpId); return err("declined") }
                released.granted(want)
            }
        }
        // (the vault may have locked while the window asked)
        if (model.openState() == null) return err("declined")
        released.note(held.entry.uid)
        val uv = model.provedWithin(Passkeys.UV_FRESH_MS)
        val client = Passkeys.clientData(Passkeys.TYPE_GET, ch, site.origin.text)
        val signed = Passkeys.sign(held.passkey, Passkeys.sha256(client), uv, model.keptInAFolder) ?: return err("no-such-passkey")
        // "last used", to the day; a vault that cannot be written (a newer eusafe's) still signs
        runCatching { runBlocking { model.changeNow { s -> s.usedPasskey(held.entry.uid, id) } } }
        return ok().put("id", id).put("clientDataJSON", Passkeys.b64(client)).put("authenticatorData", Passkeys.b64(signed.authData))
            .put("signature", Passkeys.b64(signed.signature)).put("userHandle", held.passkey.userHandle).put("uv", uv)
    }

    /**
     * MAKE A PASSKEY for this site, on the person's yes in eusafe's own window. Kept with the one login for this site
     * and account name when there is exactly one, else as a login of its own. What goes back is public: the id, the
     * public key, the attestation "none".
     */
    private fun passkeyCreate(req: JSONObject, url: String): JSONObject {
        if (!settings.passkeys) return err("passkeys-off")
        val (site, no) = site(req, url); if (site == null) return no!!
        val ch = challenge(req) ?: return err("bad request")
        val handle = (req.opt("userId") as? String)?.let { Passkeys.unb64(it) }?.takeIf { it.size in 1..Passkeys.MAX_HANDLE } ?: return err("bad request")
        val algs = req.optJSONArray("algs")?.let { a -> (0 until minOf(a.length(), 64)).map { a.optInt(it, 0) } }.orEmpty()
        if (Passkeys.OFFERED.none { it in algs }) return err("no-algorithm")
        val userName = Passkeys.clean(req.optString("userName")); val shown = Passkeys.clean(req.optString("displayName")); val rpName = Passkeys.clean(req.optString("rpName"))
        val state = model.openState() ?: return locked("${clientName(req)} asks to make a passkey for ${site.rpId}. Unlock to continue.", req)
        val exclude = ids(req, "exclude").toSet()
        val home = Passkeys.home(state, site.rpId, userName)
        // A passkey is NEVER made weaker than the site asked without a word: where the site requires or prefers the
        // check, it is made only with the proof ("user verified", the truth); without the proof, nothing is made.
        val want = uvWanted(req)
        if (askedEnough(site.rpId)) return err("resting")
        val prove = want != "discouraged" && !model.provedWithin(Passkeys.UV_FRESH_MS)
        val yes = ask(req) { LockModel.PasskeyAsk(clientName(req), site.rpId, rpName, userName.ifBlank { shown }, home?.current?.title?.ifBlank { site.rpId }, prove, sign = false, answer = it) } ?: return err("busy")
        if (!yes) { if (!ranOut) saidNo(site.rpId); return err("declined") }
        if (want != "discouraged" && !model.provedWithin(Passkeys.UV_FRESH_MS)) return err("declined")
        val uv = model.provedWithin(Passkeys.UV_FRESH_MS)
        var made: Passkeys.Made? = null
        val saved = try {
            runBlocking { model.changeNow { s ->
                // judged again on the vault as it is now, in the same piece of work as the save
                if (Passkeys.forSite(s.state, site.rpId, exclude).isNotEmpty() && exclude.isNotEmpty()) return@changeNow "already-there"
                val m = Passkeys.make(site.rpId, rpName, handle, userName, shown, uv, model.keptInAFolder, System.currentTimeMillis(), random)
                val into = Passkeys.home(s.state, site.rpId, userName)
                s.addPasskey(into?.uid, m.passkey, if (into == null) Passkeys.newLogin(site.rpId, rpName, userName.ifBlank { shown }) else null)
                made = m
                "made"
            } }
        } catch (e: IllegalStateException) { return err("read-only") }
        val m = made
        if (saved == "already-there") { model.notice = "eusafe already keeps a passkey for this account at ${site.rpId}. Nothing was made."; return err("already-there") }
        if (saved == null || m == null) return err("declined")
        val client = Passkeys.clientData(Passkeys.TYPE_CREATE, ch, site.origin.text)
        model.notice = "Passkey for ${site.rpId} kept."
        return ok().put("id", m.passkey.id).put("clientDataJSON", Passkeys.b64(client)).put("attestationObject", Passkeys.b64(m.attestationObject))
            .put("authenticatorData", Passkeys.b64(m.authData)).put("publicKey", Passkeys.b64(m.spki)).put("publicKeyAlgorithm", Passkeys.ES256)
            .put("transports", JSONArray(listOf("internal"))).put("uv", uv)
    }

    /** One login in a list: its name and username, never a secret. One that is in a shared collection says so: "shared" holds with whom ("" when with nobody yet). */
    private fun row(state: com.eumeter.keys.core.VaultState, h: EntryHistory) = JSONObject().put("id", h.uid).put("title", h.current.title.ifBlank { "(untitled)" })
        .put("user", h.current.user).put("totp", h.current.totp.isNotBlank()).also { if (h.share != null) it.put("shared", state.sharedWithWords(h)) }

    private fun locked(why: String?, req: JSONObject? = null): JSONObject {
        // no record yet: never set up (no window pulled up over a login page for it), still starting, or damaged
        // (said truly, 2026-12-21 recheck: a damaged one was called "no vault", and its repair page never came up)
        if (model.record == null) return when (model.screen) {
            is LockModel.Screen.Damaged -> { if (why != null && rest.unlockAsked(whoOf(req))) { model.attention = "eusafe needs your 24 words once on this computer"; raiseToUnlock() }
                ok().put("locked", true).put("why", "eusafe needs your 24 words once on this computer") }
            is LockModel.Screen.Welcome, is LockModel.Screen.Start, is LockModel.Screen.Recover -> ok().put("locked", true).put("why", "eusafe has no vault on this computer yet")
            else -> ok().put("locked", true).put("why", "eusafe is starting")
        }
        // THE UNLOCK BOX IS NOT BROUGHT UP WITHOUT END (2026-12-24): it comes to the front with the keyboard each time,
        // and a browser could ask for it in a loop. Three boxes of one browser that nobody unlocked rest it, as three
        // noes do ([AskRest]); the browser is still told "locked".
        // (and where it rests the browser is told so, "resting": it says where to unlock instead of waiting for a box that does not come)
        if (why != null) { if (rest.unlockAsked(whoOf(req))) { model.attention = why; raiseToUnlock() } else { rest.say(model); return ok().put("locked", true).put("resting", true) } }
        return ok().put("locked", true)
    }

    private fun known(req: JSONObject): Boolean {
        val token = req.optString("token").takeIf { it.isNotEmpty() } ?: return false
        val h = hash(token).toByteArray()
        return settings.clients.any { MessageDigest.isEqual(it.tokenHash.toByteArray(), h) }
    }

    private fun hash(token: String) = MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun ok() = JSONObject().put("ok", true)
    private fun err(what: String) = JSONObject().put("ok", false).put("error", what)

    companion object {
        /**
         * The longest request read. 64 KB until 2026-12-15; a range answer carried back for the known-breach check is
         * up to 256 KB of text ([com.eumeter.keys.core.Breach.MAX_BODY]) before JSON's escapes, hence 384 KB.
         */
        const val MAX_REQUEST = 384 * 1024
        /** The most beginnings handed to a browser at one asking. */
        const val BREACH_BATCH = 16
        const val BREACH_WAIT_MS = 25_000L
        /** Connections answered at one time; eubrowser opens one per request and closes it. */
        const val AGAIN_MS = 60_000L
        const val MAX_CONNECTIONS = 32
        const val REQUEST_MS = 10_000L
        private val TOO_LONG = String(charArrayOf('t', 'o', 'o'))
        /**
         * THE DOOR'S NUMBER (2026-12-26, docs/EUSAFE.md §14.55): goes up when a browser's layer from before it could no longer
         * work with this eusafe, or this layer with an eusafe from before it. Each side says its own (`status`, both ways); an
         * eubrowser that was running through an update carries the layer from before, until it is closed and opened again.
         */
        const val DOOR = 1
        /** The oldest layer this eusafe can work with. 0: one that says no number, as every eubrowser before 2026-12-26 (tried with the one of 23 December). */
        const val NEEDS = 0
        /** What such a layer shows as eusafe's word ("eusafe said: …"). */
        const val TOO_OLD = "eubrowser was updated while it was open. Close it and open it again to fill."
        /** The clock the bounds count by. (A test puts another here to let an hour pass; nothing else does.) */
        @Volatile internal var clock: () -> Long = System::currentTimeMillis
        const val HOUR_MS = 60 * 60_000L
        /** Said, and kept in the window, when what was kept about other programs was not eusafe's own writing ([trusted]). */
        const val NOT_OWN = "What this computer kept about other programs (which browsers may fill, the SSH agent, the terminal command, what closing the window does) " +
            "did not carry eusafe's own seal as it stood last: it was changed from outside eusafe, or put back from an older copy or another computer, or kept by an eusafe " +
            "from before the seal counted its writings. None of it is believed, so every switch under it is off and no browser is allowed. Switch on again what you use, in Settings. " +
            "eubrowser offers to connect again when you next click a login box in it."
        /** A change that lets more in, while its count cannot be kept: not made ([trusted]). */
        const val NOT_KEPT = "Not switched on: your vault can only be read just now (it was written by a newer eusafe, or this computer's disk refuses to write), so eusafe could not note this change where " +
            "no other program can undo it. It is as it was before. Update eusafe, or make room on the disk, and switch it on again."
        /** A change that lets less in, while its count cannot be kept: it holds, but not past this run. */
        const val FOR_NOW = "Switched off for now, until eusafe is quit: your vault can only be read just now (it was written by a newer eusafe, or this computer's disk refuses to write), so eusafe cannot keep this change. " +
            "The next start has it as it was before. Update eusafe, or make room on the disk, and switch it off again to keep it."
        /** A user name or a title as a browser's request gives it, as it is kept: [com.eumeter.keys.core.Shown.kept], at most [MAX_WORD] long. */
        internal fun keptWord(raw: String): String = com.eumeter.keys.core.Shown.kept(raw, MAX_WORD)
        const val MAX_WORD = 256
        /** The longest password taken from a page's form. */
        const val MAX_PASSWORD = 4096
        /** The seal's name for what this file keeps ([com.eumeter.keys.core.VaultKeys.localMac], [com.eumeter.keys.core.LocalSeals]). */
        const val LABEL = "bridge.json"
        /** Whoever asks to be allowed, to the one rest ([AskRest]). */
        const val WHO_PAIR = "pair"
        /** The most browsers taken over from an eusafe from before the seal. */
        const val MAX_OLD = 8

        /**
         * ONE ROW FOR EVERY VERB (2026-12-24, docs/EUSAFE.md §14.35, where the same table stands). [paired]: only an
         * allowed browser may ask it. [over]: it can write over something that is saved, on the browser's word; such
         * a verb is paced, said in eusafe's window, and leaves what was there in the entry's history. [gives]: what
         * goes out. [writes]: what changes in the vault or on this computer. [bound]: how often, how much.
         * [question]: what eusafe's own window asks before. [notice]: what eusafe's window says after.
         */
        class Verb(val paired: Boolean, val over: Boolean, val gives: String, val writes: String, val bound: String, val question: String, val notice: String)
        val VERBS: Map<String, Verb> = linkedMapOf(
            "show" to Verb(false, false, "nothing", "nothing", "none", "none: where eusafe's window was out of sight it is locked first, so what comes up is the locked page", "none"),
            "status" to Verb(false, false, "whether filling is on (and whether eusafe itself switched it off, after a file it did not believe), whether eusafe is locked, whether this browser is allowed; to an allowed one its switches and the clipboard time", "nothing", "none", "none", "none"),
            "pair" to Verb(false, false, "a token, on a yes, that counts only from the program file that asked", "the list of allowed browsers, sealed and counted", "asked with the vault open, after an unlock where it was locked; one question at a time; three noes rest it for 10 minutes; a no while filling is off stands 1 minute", "always: Let ... fill your logins?, naming the process that made the connection; the yes counts only if that process still runs that file", "the question itself; and when a token comes from another program file, which file"),
            "logins" to Verb(true, false, "names and usernames of the logins saved for the page's own address", "nothing", "60 a minute, 600 an hour", "the unlock box while locked (three unused rest it)", "none"),
            "search" to Verb(true, false, "names and usernames of at most 8 logins a search", "nothing", "2 characters or more; 60 a minute; 40 different logins of other addresses named an hour", "the unlock box while locked (three unused rest it)", "none"),
            "secret" to Verb(true, false, "one login's username, password and one-time code", "the address, when the person ticks Offer it there from now on", "12 different entries in 5 minutes; 30 different entries since the unlock", "always for a login of another address or of https on an http page; past the short bound about each one; past the long bound once, with the count and the program", "none"),
            "check" to Verb(true, false, "known, update or new for a typed sign-in", "nothing", "10 a minute; 6 with a password other than the saved one in 5 minutes", "none", "none"),
            "save" to Verb(true, true, "nothing", "a new login, or a new password into the login of exactly this host", "user name and title cleaned and cut at 256 characters, a password over 4096 refused; new: 20 in 5 minutes, 60 an hour; over a saved one: 6 in 5 minutes; waiting while locked: 8, for 15 minutes", "none: the yes was given in the browser's bar", "over a saved one: which login, and that the password before is in its history; one that waited: that it is saved, or why not"),
            "suggest" to Verb(true, false, "a new suggestion; that a password is held for exactly this host (its id, when, its length)", "nothing", "the held one counts among the entries given; 32 suggestions remembered, 30 minutes", "the unlock box while locked (three unused rest it)", "none"),
            "hold" to Verb(true, false, "that it is held (its id, when, its length)", "the made password, an entry of its own for exactly this host; what was set for the site", "20 in 5 minutes, 60 an hour", "the unlock box while locked (three unused rest it)", "none"),
            "held" to Verb(true, false, "the made password", "nothing", "12 different entries in 5 minutes; 30 different entries since the unlock", "always at another host of the site than the one it was made at; past a bound as for secret", "none"),
            "keep" to Verb(true, true, "nothing", "the made entry becomes a login, or its password goes into a login of exactly this host", "over a saved one: 6 in 5 minutes, counted with save and formSave", "none: the yes was given in the browser's bar", "over a saved one: which login got it, and that the password before is in its history"),
            "forms" to Verb(true, false, "names and one telling line of identities and cards (cards on https only)", "nothing", "25 rows of each kind; 30 a minute, 600 an hour", "the unlock box while locked (three unused rest it)", "none"),
            "form" to Verb(true, false, "one identity's or card's values for the fields named", "last used", "an identity counts among the entries given; a card: see the question", "always for a card's security code and for a second card; an identity past a bound as for secret", "none"),
            "formCheck" to Verb(true, false, "known, update (with what differs) or new for a sent form", "nothing", "60 a minute; what an entry held counts among the entries given", "none", "none"),
            "formSave" to Verb(true, true, "nothing", "a new identity or card, or new values into one", "new: 20 in 5 minutes, 60 an hour; over a saved one: 6 in 5 minutes, counted with save and keep", "none: the yes was given in the browser's bar", "over a saved one: which entry was changed, and that what it held is in its history"),
            "breachWork" to Verb(true, false, "five-character beginnings of hashes, 16 at a time", "nothing", "only while the check is on and the vault open", "none", "none"),
            "breachAnswer" to Verb(true, false, "nothing", "what the breach service said, read as hostile text, into the check's own results", "384 KB a request", "none", "none"),
            "passkeys" to Verb(true, false, "the passkeys kept for exactly this site id: ids, login names, accounts", "nothing", "25 rows; 60 a minute, 600 an hour", "none (locked: said, and nothing is brought up)", "none"),
            "passkeyGet" to Verb(true, false, "a signature", "last used", "12 unasked signatures in 5 minutes; the passkey's entry counts among the entries given", "the proof, when the site requires or prefers it; past a bound as for secret; three noes for a site rest it", "none"),
            "passkeyCreate" to Verb(true, false, "the new passkey's id and public key", "a new passkey, in the login for that site and account or a login of its own", "three noes for a site rest it", "always: Make a passkey for ...?", "that the passkey is kept"),
        )
        /** A verb's row as docs/EUSAFE.md §14.35 carries it (BridgeVerbsTest holds the two together). */
        fun docRow(verb: String): String = VERBS.getValue(verb).let { v ->
            "| `$verb` | ${if (v.paired) "an allowed browser" else "any program of this account"} | ${v.gives} | ${v.writes} | ${v.bound} | ${v.question} | ${v.notice} |" }

        /** A search: the fewest characters asked for, the most rows answered, the most answered in a minute, and the most different logins of other addresses named in an hour. */
        const val MIN_QUERY = 2
        const val MAX_SEARCH_ROWS = 8
        const val MAX_SEARCHES = 60
        const val MAX_NAMED = 40
        /** Listings (the logins of a page, the passkeys of a site, the identities and cards): the most answered in a minute and in an hour. */
        const val MAX_LISTS = 60
        const val MAX_FORM_LISTS = 30
        const val MAX_LISTS_HOUR = 600
        /** New things put into the vault on the browser's word (logins, held passwords, identities, cards): the most within [RELEASED_MS], and in an hour. */
        const val MAX_NEW = 20
        const val MAX_NEW_HOUR = 60
        /** The most different entries that go to a browser after an unlock before eusafe asks once; a yes lets as many more go. */
        const val MAX_SINCE = 30
        /** The most different logins whose passwords go to a browser within [RELEASED_MS] before eusafe's window asks about each further one. */
        const val MAX_RELEASED = 12
        /** The most sign-ins a browser may have checked against the vault in a minute. */
        const val MAX_CHECKS = 10
        /** The most sign-ins with a password other than the saved one that are answered, and the most saved passwords written over, within [RELEASED_MS]. */
        const val MAX_DIFFERING = 6
        const val RELEASED_MS = 5 * 60_000L
        /** How long a yes to a card's security code on one site holds. */
        const val CODE_YES_MS = 10 * 60_000L
        const val MAX_CANDIDATES = 32
        const val CANDIDATE_MS = 30 * 60_000L
        /** The most identities or cards one list carries. */
        const val MAX_FORM_ROWS = 25
        /** A passkey question answered no this many times for one site within [PASSKEY_NO_MS] is not asked again until then. */
        const val PASSKEY_NOS = com.eumeter.keys.core.PasskeyRest.NOS
        const val PASSKEY_NO_MS = com.eumeter.keys.core.PasskeyRest.REST_MS
        const val PASSKEY_SITES = com.eumeter.keys.core.PasskeyRest.SITES
        /** The most passkeys one list carries, and the most ids read from a site's allow or exclude list. */
        const val MAX_PASSKEY_ROWS = 25
        const val MAX_PASSKEY_IDS = 256

        /** $XDG_RUNTIME_DIR/eusafe/agent.sock, else ~/.cache/eusafe/agent.sock — eubrowser uses the same rule. */
        fun defaultSocket(): Path {
            val runtime = System.getenv("XDG_RUNTIME_DIR")?.takeIf { it.isNotBlank() }
            val base = runtime?.let { File(it) } ?: File(System.getProperty("user.home"), ".cache")
            return File(base, "eusafe/agent.sock").toPath()
        }
    }
}

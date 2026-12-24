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
) {
    data class Client(val name: String, val tokenHash: String, val added: Long)

    /** Something is switched on that other programs reach eusafe for: closing its window then puts it away, and does not end it. */
    val staysOn: Boolean get() = enabled || sshAgent || terminal

    /**
     * Closing eusafe's window locks it at once, rather than by its own rules. As the person chose; where they never
     * did, ON while nothing reaches eusafe from outside (no filling, no SSH agent, no terminal command): an unlocked
     * eusafe with no window would then serve nobody but quick find (Jim, 2026-12-24, docs/EUSAFE.md §14.35), and off
     * while something does, so the tray's quick lock and unlock stand as they are.
     */
    val lockOnClose: Boolean get() = closeLocks ?: !staysOn

    fun toJson(): String = JSONObject().put("enabled", enabled).put("offerSave", offerSave).put("inline", inline).put("suggest", suggest).put("forms", forms).put("passkeys", passkeys).put("sshAgent", sshAgent).put("terminal", terminal)
        .also { o -> closeLocks?.let { o.put("lockOnClose", it) } }   // (written only once chosen)
        .put("clients", JSONArray(clients.map { JSONObject().put("name", it.name).put("tokenHash", it.tokenHash).put("added", it.added) }))
        .toString(2) + "\n"

    companion object {
        fun parse(text: String?): BridgeSettings = runCatching {
            val o = JSONObject(text ?: return BridgeSettings())
            val a = o.optJSONArray("clients") ?: JSONArray()
            BridgeSettings(o.optBoolean("enabled"), o.optBoolean("offerSave", true), o.optBoolean("inline", true), o.optBoolean("suggest", true), o.optBoolean("forms", true), o.optBoolean("passkeys", true), if (o.has("lockOnClose")) o.optBoolean("lockOnClose") else null,
                List(a.length()) { a.getJSONObject(it).let { c -> Client(c.getString("name"), c.getString("tokenHash"), c.optLong("added")) } }, o.optBoolean("sshAgent"), o.optBoolean("terminal"))
        }.getOrDefault(BridgeSettings())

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
    private val raiseToUnlock: () -> Unit = raise,
    /** The browser's "Open eusafe": the whole window. ([raise] is for a question, which may come in a small window of its own.) */
    private val show: () -> Unit = raise,
) {
    private val file get() = File(configDir, "bridge.json")
    /** Seen live by its page in Settings: a browser allowed meanwhile shows there at once. */
    var settings: BridgeSettings by mutableStateOf(BridgeSettings.parse(file.takeIf { it.isFile }?.readText())); private set
    private var server: ServerSocketChannel? = null
    private val random = SecureRandom()

    @Synchronized fun update(f: (BridgeSettings) -> BridgeSettings) {
        val next = f(settings)
        if (!configDir.exists()) { configDir.mkdirs(); runCatching { Files.setPosixFilePermissions(configDir.toPath(), PosixFilePermissions.fromString("rwx------")) } }
        com.eumeter.common.SafeFile.writeText(file, next.toJson(), ownerOnly = true)
        settings = next
    }

    /** Listen (always: "show" must reach a hidden eusafe); every other request needs [BridgeSettings.enabled]. */
    @Synchronized fun start() {
        if (server != null) return
        // who connects is asked of the kernel for every connection: where that cannot be asked, nothing listens ([Peer])
        Peer.refuse()
        val dir = socketPath.parent.toFile()
        dir.mkdirs()
        runCatching { Files.setPosixFilePermissions(dir.toPath(), PosixFilePermissions.fromString("rwx------")) }
        // The folder is what keeps every other account out. If it is not this account's own and closed to all
        // others (it was there before, someone else's, or its permissions would not change), nothing listens.
        check(closedToOthers(dir)) { "the folder for eusafe's socket (${dir.path}) is open to other accounts: filling in eubrowser stays off" }
        Files.deleteIfExists(socketPath)
        val s = ServerSocketChannel.open(StandardProtocolFamily.UNIX).bind(UnixDomainSocketAddress.of(socketPath))
        runCatching { Files.setPosixFilePermissions(socketPath, PosixFilePermissions.fromString("rw-------")) }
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

    private fun closedToOthers(dir: File): Boolean = runCatching {
        val p = Files.getPosixFilePermissions(dir.toPath())
        p.none { it.name.startsWith("GROUP_") || it.name.startsWith("OTHERS_") } && Files.getOwner(dir.toPath()).name == System.getProperty("user.name")
    }.getOrDefault(false)    // (permissions that cannot be read are not taken for closed: nothing listens, and [start] says why)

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
                try { handle(JSONObject(request)) { peers() } } catch (e: Throwable) { err("bad request") }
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

    fun handle(req: JSONObject, peer: () -> String? = { null }): JSONObject {
        val op = req.optString("op")
        if (op == "show") { show(); return ok() }
        val s = settings
        if (op == "status") return ok().put("enabled", s.enabled).put("locked", model.openState() == null)
            .put("paired", s.enabled && known(req)).put("offerSave", s.offerSave).put("inline", s.inline).put("suggest", s.suggest).put("forms", s.forms)
            // (whether the known-breach check is on is said only to a browser the person allowed: to anyone else the word is not there at all)
            // (and so with passkeys)
            .also { if (s.enabled && known(req)) it.put("breach", model.breach.on).put("passkeys", s.passkeys)
                // (how long a secret eusafe copied stays on the clipboard: the browser clears what it copied after the same time)
                .put("clipSeconds", model.record?.clipSeconds ?: com.eumeter.keys.ui.LockPlatform.CLEAR_SECONDS) }
        if (op == "pair") return pair(req, peer)
        if (!s.enabled) return err("off")
        if (!known(req)) return err("not-allowed")
        val url = (req.opt("url") as? String).orEmpty()
        val host = Import.hostOf(url)
        return when (op) {
            "logins" -> {
                val state = model.openState() ?: return locked("eubrowser asks to fill a login for ${host ?: "a page"}. Unlock to continue.")
                ok().put("host", host).put("items", rows(state, Matching.split(state, url, null).first, true))
            }
            "search" -> {
                val state = model.openState() ?: return locked("eubrowser asks for a login. Unlock to continue.")
                // A SEARCH IS WHAT A PERSON TYPES, and is bounded as that (docs/EUSAFE.md §14.12): no list of everything
                // for an empty question, a few rows, and only so many questions a minute.
                val q = req.optString("query").trim().lowercase()
                if (q.length < MIN_QUERY) return ok().put("items", JSONArray())
                if (!searches.allow()) return err("slow-down")
                val found = state.logins
                    .filter { it.current.title.lowercase().contains(q) || it.current.user.lowercase().contains(q) ||
                        it.current.urls.any { u -> u.lowercase().contains(q) } }
                    .take(MAX_SEARCH_ROWS)
                ok().put("items", JSONArray(found.map { row(state, it).put("matches", Matching.matches(it.current, url, null)) }))
            }
            "secret" -> secret(req, url, host)
            "check" -> {
                val state = model.openState() ?: return locked(null)
                // the shared rules (eusafe-core Made): a sign-in with a held password becomes or updates the login
                // (exact: a login is "known" or offered for update only when it is saved for exactly this host; one saved for
                // another host of the same site stays as it is and this sign-in is offered as its own. docs/EUSAFE.md §14.41, 7d)
                // A CHECK CONFIRMS A PASSWORD, so it is paced like everything that gives one (2026-12-24): "known"
                // against "update" tells a right guess from a wrong one. A person sends a sign-in form a few times a
                // minute at most; and a password that differs from the saved one a handful of times in five minutes.
                if (!checks.allow()) return err("slow-down")
                when (val x = Made.onSubmit(state, url, null, req.optString("user"), req.optString("password"), exact = true)) {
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
            "save" -> save(req, url, host)
            "suggest" -> suggest(req, url, host)
            "hold" -> hold(req, url, host)
            "held" -> held(req, url)
            "keep" -> keep(req, url)
            "forms" -> forms(req, url, host)
            "form" -> form(req, url)
            "formCheck" -> formCheck(req)
            "formSave" -> formSave(req)
            "breachWork" -> breachWork(req)
            "breachAnswer" -> breachAnswer(req)
            "passkeys" -> passkeys(req, url)
            "passkeyGet" -> passkeyGet(req, url)
            "passkeyCreate" -> passkeyCreate(req, url)
            else -> err("unknown")
        }
    }

    private fun pair(req: JSONObject, peer: () -> String?): JSONObject {
        val off = !settings.enabled
        if (!off && known(req)) return ok()
        // (a no to being switched on stands a while: a program that asks over and over brings no window forward each time)
        if (off && declinedAt?.let { System.nanoTime() - it < againMs * 1_000_000 } == true) return err("declined")
        // What is shown to the person is letters and figures only: a name cannot bring line breaks or signs of its own.
        val name = req.optString("name", "A browser").filter { it.isLetterOrDigit() || it in " .-_" }.trim().take(60).ifEmpty { "A browser" }
        // One question at a time. A second asker gets "busy" at once: it cannot put its own name over the
        // question the person is reading, nor hold a thread each for two minutes.
        if (!pairing.compareAndSet(false, true)) return err("busy")
        val answer = CompletableDeferred<Boolean>()
        val yes = try {
            model.pairAsk = LockModel.PairAsk(name, answer, runCatching(peer).getOrNull(), switchesOn = off)
            raise()
            runBlocking { withTimeoutOrNull(pairMs) { answer.await() } } == true
        } finally {
            if (model.pairAsk?.answer === answer) model.pairAsk = null
            pairing.set(false)
        }
        if (!yes) { if (off) declinedAt = System.nanoTime(); return err("declined") }
        // a browser allowed before the filling was switched off keeps its token: one browser, one line in the list
        if (known(req)) { update { it.copy(enabled = true) }; return ok() }
        val token = ByteArray(32).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        update { it.copy(enabled = true, clients = it.clients + BridgeSettings.Client(name, hash(token), System.currentTimeMillis())) }
        return ok().put("token", token)
    }

    private val pairing = java.util.concurrent.atomic.AtomicBoolean(false)
    /** How long the person has to answer a browser asking to be allowed (ms). */
    @Volatile internal var pairMs: Long = 120_000
    @Volatile private var declinedAt: Long? = null
    /** How long a no given while the filling is off stands without asking again (ms). */
    @Volatile internal var againMs: Long = AGAIN_MS

    private fun secret(req: JSONObject, url: String, host: String?): JSONObject {
        val state = model.openState() ?: return locked("eubrowser asks to fill a login. Unlock to continue.")
        val h = state.entry(req.optString("id"))?.takeIf { !it.deleted && !it.current.archived && it.current.kind == EntryVersion.KIND_LOGIN }
            ?: return err("no-such-login")
        var e = h.current
        val matches = Matching.matches(e, url, null)
        if (!matches && !req.optBoolean("elsewhere")) return err("not-for-this-site")
        // The browser's "elsewhere" only makes eusafe ASK; what it says of "remember" is not read at all.
        val many = !released.has(e.uid) && released.full()
        if (!matches || many) {
            if (host == null) return err("no-site")
            val site = (Matching.schemeOf(url) ?: "https") + "://" + host
            // saved for this very site's https address, asked for on its http page
            val plain = !matches && Matching.schemeOf(url) == "http" && Matching.matches(e, "https://$host", null)
            var asked: LockModel.FillAsk? = null
            val yes = fillAsk { answer ->
                LockModel.FillAsk(clientName(req), e.title.ifBlank { "(untitled)" }, e.user, site,
                    e.urls.mapNotNull { Import.hostOf(it) }.distinct().take(3), elsewhere = !matches, plain = plain, many = many,
                    mayRemember = !matches && h.share == null && !model.readOnly, shared = if (h.share != null) state.sharedWithWords(h) else null, answer = answer).also { asked = it }
            } ?: return err("busy")
            if (!yes) return err("declined")
            // (the vault may have locked, and the entry gone, while the window asked)
            e = model.openState()?.entry(e.uid)?.takeIf { !it.deleted && !it.current.archived && it.current.kind == EntryVersion.KIND_LOGIN }?.current ?: return err("declined")
            val a = asked
            // (the tick is a save the person asked for: not kept, it is said; it used to be lost without a word)
            if (a != null && a.mayRemember && a.remember && !Matching.matches(e, url, null)) {
                betweenLookAndWrite?.invoke()
                val kept = runCatching { runBlocking { model.saveNow(e.uid, EntryDraft.of(e).copy(urls = e.urls + site)) } }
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
    private fun fillAsk(make: (CompletableDeferred<Boolean>) -> LockModel.FillAsk): Boolean? {
        if (!fillAsking.compareAndSet(false, true)) return null
        val answer = CompletableDeferred<Boolean>()
        return try {
            model.fillAsk = make(answer)
            raise()
            runBlocking { withTimeoutOrNull(fillMs) { answer.await() } } == true
        } finally {
            if (model.fillAsk?.answer === answer) model.fillAsk = null
            fillAsking.set(false)
        }
    }

    /** So many times within so long, and no more ([allow] counts one). */
    private class Paced(private val max: Int, private val ms: Long) {
        private val at = java.util.ArrayDeque<Long>()
        @Synchronized fun allow(now: Long = System.currentTimeMillis()): Boolean {
            while (at.isNotEmpty() && now - at.first() > ms) at.removeFirst()
            if (at.size >= max) return false
            at.addLast(now); return true
        }
    }
    private val searches = Paced(MAX_SEARCHES, 60_000)
    private val formChecks = Paced(MAX_SEARCHES, 60_000)
    private val checks = Paced(MAX_CHECKS, 60_000)
    /** Sign-ins sent with a password other than the saved one: each tells "not that one". */
    private val differing = Paced(MAX_DIFFERING, RELEASED_MS)
    /** Passkey signatures given with no question of eusafe's own. */
    private val signs = Paced(MAX_RELEASED, RELEASED_MS)
    /** Saved passwords written over on the browser's word. */
    private val overwrites = Paced(MAX_DIFFERING, RELEASED_MS)

    /** The different logins, cards and identities that went to a browser lately: past [MAX_RELEASED] of them within [RELEASED_MS], eusafe asks. */
    private class Released {
        private val at = LinkedHashMap<String, Long>()
        private fun trim(now: Long) { at.entries.removeAll { now - it.value > RELEASED_MS } }
        @Synchronized fun has(uid: String): Boolean { trim(System.currentTimeMillis()); return uid in at }
        @Synchronized fun full(): Boolean { trim(System.currentTimeMillis()); return at.size >= MAX_RELEASED }
        @Synchronized fun note(uid: String) { val now = System.currentTimeMillis(); trim(now); at.putIfAbsent(uid, now) }
    }
    private val released = Released()

    /** For the tests: run between a save's look at the lock and its write, the moment a lock can land in (nothing sets it in the program). */
    @Volatile internal var betweenLookAndWrite: (() -> Unit)? = null

    private fun save(req: JSONObject, url: String, host: String?): JSONObject {
        if (host == null) return err("no-site")
        val user = req.optString("user"); val password = req.optString("password")
        if (password.isEmpty()) return err("no-password")
        val title = req.optString("title").trim().ifBlank { host }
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
            override fun invoke() {
                val r = try { doSave() } catch (e: Exception) {
                    model.fail("Your login for $host, which waited for eusafe to be unlocked, was not saved: ${e.message ?: e.javaClass.simpleName}. Save it again from the page."); return
                }
                when (r) {
                    "locked" -> model.onNextOpen(this)
                    "slow-down" -> model.fail("Your login for $host, which waited for eusafe to be unlocked, was not saved: too many saved passwords were changed from the browser in a short time. Save it again from the page.")
                    else -> model.notice = "Your login for $host, which waited for eusafe to be unlocked, is saved."
                }
            }
        }
        fun queue(): JSONObject {
            model.onNextOpen(waited)
            locked("Unlock eusafe to save your login for $host.")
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
        val state = model.openState() ?: return locked("eubrowser asks to suggest a password for $host. Unlock to continue.")
        val out = ok().put("host", host)
        // ONLY WHAT WAS MADE FOR EXACTLY THIS HOST IS SAID HERE (2026-12-24, eusafe-core Matching.exact, as the phone
        // does, docs/EUSAFE.md §14.45): the dropdown of a page at evil.example.com is not where the password made
        // for example.com is offered. It was taken by site, so any host of the site was told of it.
        val held = Made.held(state, url, null).firstOrNull { Matching.exact(it.current, url) }
        // (that a password is held for a site, and its id, is counted among what goes to a browser: asked of site
        // after site it would list them all. Past the bound nothing is said, "slow-down"; 2026-12-24)
        if (held != null) {
            if (!released.has(held.uid) && released.full()) return err("slow-down")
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
        if (model.openState() == null) return locked("eubrowser asks to keep the password made for $host. Unlock to continue.")
        betweenLookAndWrite?.invoke()
        // (a list of one, so that "locked before the write" (null) is told from "not held" (a null inside it))
        val uid = (try {
            runBlocking { model.changeNow { s ->
                val uid = Made.hold(s, url, null, c.password)
                if (uid != null && c.adjusted) SiteMemory.remember(s, url, null, c.choice)
                listOf(uid)
            } }
        } catch (e: IllegalStateException) { return err("read-only") } ?: return locked("eubrowser asks to keep the password made for $host. Unlock to continue."))[0] ?: return err("not-held")
        val state = model.openState() ?: return err("not-held")
        val h = state.entry(uid) ?: return err("not-held")
        return ok().put("held", JSONObject().put("id", uid).put("at", h.current.at).put("length", c.password.length))
            .put("logins", rows(state, Matching.split(state, url, null).first, true))
    }

    /** The held password itself, for the site it was made for, when the person asks (fill again, show, copy). */
    private fun held(req: JSONObject, url: String): JSONObject {
        val state = model.openState() ?: return locked("eubrowser asks for the password made for this site. Unlock to continue.")
        val h = state.entry(req.optString("id"))?.takeIf { !it.deleted && !it.current.archived && it.current.kind == EntryVersion.KIND_MADE } ?: return err("no-such-password")
        if (!Matching.matches(h.current, url, null)) return err("not-for-this-site")
        // A MADE PASSWORD IS A PASSWORD: it counts among the different entries given to a browser, and past the bound
        // eusafe's own window asks about each further one, as for a login (2026-12-24; it was given uncounted).
        // MADE FOR ANOTHER HOST OF THE SITE: never given by the browser's word alone. eusafe's own window says which
        // host it was made for and which one asks, every time (2026-12-24; the phone's "Fill it here?").
        var e = h.current
        val other = !Matching.exact(h.current, url)
        val many = !released.has(h.uid) && released.full()
        if (other || many) {
            val host = Import.hostOf(url) ?: return err("no-site")
            val site = (Matching.schemeOf(url) ?: "https") + "://" + host
            val madeFor = Made.madeFor(h).ifBlank { host }
            val yes = fillAsk { answer -> LockModel.FillAsk(clientName(req), "the password made for $madeFor", "", site, madeFor.split(", "), elsewhere = other, plain = false,
                many = many, mayRemember = false, shared = null, answer = answer, what = "password") } ?: return err("busy")
            if (!yes) return err("declined")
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
        if (model.openState() == null) return locked("eubrowser asks to save the password made for this site as a login. Unlock to continue.")
        val into = req.optString("into").takeIf { it.isNotEmpty() }
        betweenLookAndWrite?.invoke()
        // (locked between the look above and the write is "locked", as before it; it used to answer "no-such-password")
        val r = (try {
            runBlocking { model.changeNow { s -> listOf(Made.keep(s, req.optString("id"), url, null, req.optString("user"), into, exact = true)) } }
        } catch (e: IllegalStateException) { return err("read-only") }
            ?: return locked("eubrowser asks to save the password made for this site as a login. Unlock to continue."))[0] ?: return err("no-such-password")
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
        val state = model.openState() ?: return locked("eubrowser asks to fill a form on ${host ?: "a page"}. Unlock to continue.")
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
    private fun form(req: JSONObject, url: String): JSONObject {
        if (!settings.forms) return err("forms-off")
        val state = model.openState() ?: return locked("eubrowser asks to fill a form. Unlock to continue.")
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
        } else if (!released.has(h.uid) && released.full()) {
            val yes = fillAsk { answer -> LockModel.FillAsk(clientName(req), h.current.title.ifBlank { "(untitled)" }, "", site, emptyList(), elsewhere = false, plain = false, many = true,
                mayRemember = false, shared = shared, answer = answer, what = "identity") } ?: return err("busy")
            if (!yes) return err("declined")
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
            val yes = fillAsk { answer -> LockModel.FillAsk(clientName(req), h.current.title.ifBlank { "(untitled)" }, "", site, emptyList(), elsewhere = false, plain = false, many = false,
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
            if (!released.has(e.uid) && released.full()) return o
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
        fun doSave(): String = when (runBlocking { model.changeNow { s -> Forms.save(s, kind, form, into, fresh, code, intoShared) } }) {
            null -> "locked"
            Forms.Saved.NOTHING -> "nothing"
            Forms.Saved.KNOWN -> "known"
            Forms.Saved.UPDATED -> "updated"
            Forms.Saved.ADDED -> "added"
        }
        if (model.openState() == null) return locked(if (kind == Forms.CARD) "Unlock eusafe to save the card." else "Unlock eusafe to save the address.")
        betweenLookAndWrite?.invoke()
        val saved = try { doSave() } catch (e: IllegalStateException) { return err("read-only") }
        // (locked between the look above and the write: the same as locked before it, never "eusafe did not take it")
        return if (saved == "locked") locked(if (kind == Forms.CARD) "Unlock eusafe to save the card." else "Unlock eusafe to save the address.") else ok().put("saved", saved)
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
        val held = Passkeys.forSite(state, site.rpId, ids(req, "allow")).take(MAX_PASSKEY_ROWS)
        return ok().put("rpId", site.rpId).put("items", JSONArray(held.map { JSONObject().put("id", it.passkey.id).put("entry", it.entry.uid)
            .put("title", it.entry.current.title.ifBlank { site.rpId }).put("user", it.passkey.account).put("name", it.passkey.displayName).put("created", it.passkey.created) }))
    }

    /** eusafe's own window asks; the answer, or false when the time is up or another question is already open. */
    @Volatile private var ranOut = false
    private fun ask(make: (CompletableDeferred<Boolean>) -> LockModel.PasskeyAsk): Boolean? {
        if (!passkeyAsking.compareAndSet(false, true)) return null
        val answer = CompletableDeferred<Boolean>()
        return try {
            model.passkeyAsk = make(answer)
            raise()
            // (run out with no answer: not a yes, and not a no either, [saidNo])
            val said = runBlocking { withTimeoutOrNull(passkeyMs) { answer.await() } }
            ranOut = said == null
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
    private fun passkeyGet(req: JSONObject, url: String): JSONObject {
        if (!settings.passkeys) return err("passkeys-off")
        val (site, no) = site(req, url); if (site == null) return no!!
        val ch = challenge(req) ?: return err("bad request")
        val id = (req.opt("id") as? String)?.takeIf { Passkeys.isId(it) } ?: return err("bad request")
        val state = model.openState() ?: return locked("eubrowser asks to sign in to ${site.rpId} with a passkey. Unlock to continue.")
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
            val yes = ask { LockModel.PasskeyAsk(clientName(req), site.rpId, held.passkey.rpName, held.passkey.account, null, prove = true, sign = true, answer = it, mayWeak = mayWeak).also { a -> shown = a } } ?: return err("busy")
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
            if (over || (!released.has(held.entry.uid) && released.full())) {
                if (askedEnough(site.rpId)) return err("resting")
                val yes = ask { LockModel.PasskeyAsk(clientName(req), site.rpId, held.passkey.rpName, held.passkey.account, null, prove = false, sign = true, answer = it, many = true) } ?: return err("busy")
                if (!yes) { if (!ranOut) saidNo(site.rpId); return err("declined") }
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
        val state = model.openState() ?: return locked("eubrowser asks to make a passkey for ${site.rpId}. Unlock to continue.")
        val exclude = ids(req, "exclude").toSet()
        val home = Passkeys.home(state, site.rpId, userName)
        // A passkey is NEVER made weaker than the site asked without a word: where the site requires or prefers the
        // check, it is made only with the proof ("user verified", the truth); without the proof, nothing is made.
        val want = uvWanted(req)
        if (askedEnough(site.rpId)) return err("resting")
        val prove = want != "discouraged" && !model.provedWithin(Passkeys.UV_FRESH_MS)
        val yes = ask { LockModel.PasskeyAsk(clientName(req), site.rpId, rpName, userName.ifBlank { shown }, home?.current?.title?.ifBlank { site.rpId }, prove, sign = false, answer = it) } ?: return err("busy")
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

    private fun locked(why: String?): JSONObject {
        // no record yet: never set up (no window pulled up over a login page for it), still starting, or damaged
        // (said truly, 2026-12-21 recheck: a damaged one was called "no vault", and its repair page never came up)
        if (model.record == null) return when (model.screen) {
            is LockModel.Screen.Damaged -> { if (why != null) { model.attention = "eusafe needs your 24 words once on this computer"; raiseToUnlock() }
                ok().put("locked", true).put("why", "eusafe needs your 24 words once on this computer") }
            is LockModel.Screen.Welcome, is LockModel.Screen.Start, is LockModel.Screen.Recover -> ok().put("locked", true).put("why", "eusafe has no vault on this computer yet")
            else -> ok().put("locked", true).put("why", "eusafe is starting")
        }
        if (why != null) { model.attention = why; raiseToUnlock() }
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
        /** A search: the fewest characters asked for, the most rows answered, the most answered in a minute. */
        const val MIN_QUERY = 2
        const val MAX_SEARCH_ROWS = 8
        const val MAX_SEARCHES = 60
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

        /** Ask a running eusafe to come forward; true if one answered. */
        fun showRunning(path: Path = defaultSocket()): Boolean = runCatching {
            if (!Files.exists(path)) return false
            SocketChannel.open(UnixDomainSocketAddress.of(path)).use { c ->
                c.write(ByteBuffer.wrap("{\"op\":\"show\"}\n".toByteArray()))
                val b = ByteBuffer.allocate(256); c.read(b) > 0
            }
        }.getOrDefault(false)
    }
}

package com.eumeter.eumessages.desktop

import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.desk.FamilySocket
import com.eumeter.desk.XdgPaths
import com.eumeter.eumessages.MailView
import com.eumeter.eumessages.Translating
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * EUMAIL, SEEN FROM EUMESSAGES ON THE COMPUTER — the phone's Eumail.kt, with
 * eumail desktop's family door (`$XDG_RUNTIME_DIR/eu/eumail.sock`,
 * eumail/desktop/eumail-family.py) in place of the seam. The rules and the
 * shapes are the phone's own (MailView, compiled here as source).
 *
 * Asked when a screen shows; NOTHING OF IT IS WRITTEN DOWN HERE: eumessages
 * keeps no copy of eumail's mail. eumail closed = null answers, never an
 * error (the inbox says so and offers to open it).
 *
 * Opening, replying and writing are links handed to eumail's launcher
 * (`eumail --link=eu://eumail/…`), which starts eumail when it is closed and
 * passes the link through the door when it runs.
 *
 * The choices (whether eumail's mail shows here, how, which inboxes) live in
 * the store's prefs under the phone's names: mailFromEumail, mailShows,
 * mailPicked, mailInboxes.
 *
 * [door] is the socket file (a test points it at a fake eumail), [launcher]
 * finds eumail's program (null = not installed), [run] starts a command.
 */
class DeskEumail(
    private val store: Store,
    private val door: File = XdgPaths.socket(EuApps.EUMAIL.name),
    private val launcher: () -> File? = ::findLauncher,
    private val run: (List<String>) -> Boolean = ::start,
    private val timeoutMs: Long = ASK_TIMEOUT_MS,
) {
    /** eumail is on this computer (its launcher is there). */
    fun installed(): Boolean = launcher() != null

    /** eumail runs and its door answers. */
    fun running(): Boolean = FamilySocket.ask(door, JSONObject().put("op", "hello"), 800) != null

    // ── the choices ─────────────────────────────────────────────────────────
    fun shows(): MailView.Shows = MailView.Shows.of(store.pref("mailShows", MailView.DEFAULT.key.toString()).toIntOrNull() ?: MailView.DEFAULT.key)
    fun setShows(s: MailView.Shows) { store.setPref("mailShows", s.key.toString()); changed() }

    /**
     * "Show mail from eumail" (Settings › Mail; Jim, 2026-11-22: mail is off here until asked for). Never
     * touched = off — except for whoever already had eumail's mail here on purpose
     * ([MailView.hadEumailOnPurpose]), read once and written down, so nothing they set up goes unasked.
     */
    fun fromEumail(): Boolean {
        if (store.pref(FROM_EUMAIL).isBlank()) {
            val picked = store.pref("mailShows").toIntOrNull()?.let { MailView.Shows.of(it) }
            store.setPrefQuiet(FROM_EUMAIL, if (MailView.hadEumailOnPurpose(picked, store.pref("mailPicked") == "1", installed())) "1" else "0")
        }
        return store.pref(FROM_EUMAIL) == "1"
    }
    fun setFromEumail(on: Boolean) { store.setPref(FROM_EUMAIL, if (on) "1" else "0"); changed() }

    /** eumail's mail shows here: the switch is on and eumail is on this computer. Nothing asks eumail otherwise. */
    fun on(): Boolean = installed() && fromEumail()

    /** The choice in force ([MailView.inForce]): neither switch on = only messages, no Email tab, eumail not asked. */
    fun effective(): MailView.Shows = MailView.inForce(store.mailAlone, on(), shows())

    /**
     * STOP SHOWING MAIL HERE ([MailView.STOP_TITLE], the phone's own act): both of Settings › Mail's switches
     * off at once. Nothing kept is deleted (mail programs' conversations stay in the store, hidden, as with
     * the switch itself) and eumail is no longer asked. Returns the way back: the switches as they stood.
     */
    fun stopShowing(): () -> Unit {
        val alone = store.mailAlone; val eumail = fromEumail()
        if (eumail) setFromEumail(false)
        if (alone) store.mailAlone = false
        return { if (eumail) setFromEumail(true); if (alone) store.mailAlone = true }
    }

    /** The inboxes the person chose ("<account>/<folder>"); null = every account's Inbox. */
    fun picked(): Set<String>? =
        if (store.pref("mailPicked") != "1") null else store.pref("mailInboxes").split('\n').filter { it.isNotBlank() }.toSet()
    fun setPicked(ids: Set<String>?) {
        if (ids == null) { store.setPref("mailPicked", "0"); store.setPref("mailInboxes", "") }
        else { store.setPref("mailInboxes", ids.sorted().joinToString("\n")); store.setPref("mailPicked", "1") }
        changed()
    }

    // ── the door: blocking, call off the window's thread ────────────────────
    /** A message in another language, by eumail's own translator and rules (Translating); null = eumail closed, or one that can't yet. */
    fun translate(text: String, sample: String, asked: Boolean): Translating.Said? =
        FamilySocket.ask(door, JSONObject().put("op", "translate").put("text", text).put("sample", sample).put("asked", asked), 10_000)?.takeIf { it.optBoolean("ok") && it.optString("state").isNotEmpty() }?.let {
            Translating.Said(it.getString("state"), it.optString("from"), it.optString("to"), it.optString("fromName"), it.optString("toName"), it.optString("text"), it.optLong("toFetch"), it.optString("why"))
        }
    fun neverTranslate(language: String): Boolean = ask(JSONObject().put("op", "never").put("language", language)) != null

    private fun ask(req: JSONObject): JSONObject? =
        FamilySocket.ask(door, req, timeoutMs)?.takeIf { it.optBoolean("ok", false) }

    /** eumail's accounts and their folders; null = eumail closed or silent. */
    fun accounts(): List<MailView.Account>? = ask(JSONObject().put("op", "accounts"))?.let { MailView.accounts(it.optString("json")) }

    /** eumail's threads for the chosen inboxes, newest first, and the unread count; null = eumail closed or silent. */
    fun inbox(max: Int = MAX): Pair<List<MailView.Thread>, Int>? {
        if (!on()) return emptyList<MailView.Thread>() to 0
        val req = JSONObject().put("op", "inbox").put("max", max)
        MailView.only(picked())?.let { req.put("only", JSONArray(it)) }
        val r = ask(req) ?: return null
        return heldAsRead(MailView.threads(r.optString("json"))) to r.optInt("unread")
    }

    /** [inbox]'s threads as eumail gave them, before a Mark all read waiting for its Undo is laid over them ([heldAsRead]); null = closed or silent. */
    fun inboxAsIs(max: Int = MAX): List<MailView.Thread>? {
        if (!on()) return emptyList()
        val req = JSONObject().put("op", "inbox").put("max", max)
        MailView.only(picked())?.let { req.put("only", JSONArray(it)) }
        return ask(req)?.let { MailView.threads(it.optString("json")) }
    }

    /** eumail's threads holding [words]; null = eumail closed or silent. */
    fun search(words: String, max: Int = MAX): List<MailView.Thread>? {
        if (words.isBlank() || !on()) return emptyList()
        return ask(JSONObject().put("op", "search").put("words", words.trim()).put("max", max))?.let { heldAsRead(MailView.threads(it.optString("json"))) }
    }

    /** A Mark all read waiting for its Undo ([DeskHeldRead]) already shows its threads read here. */
    fun heldAsRead(threads: List<MailView.Thread>): List<MailView.Thread> {
        val held = DeskHeldRead.of(store).heldMail()
        return if (held.isEmpty()) threads else threads.map { if (it.id in held) it.copy(unread = 0) else it }
    }

    /**
     * MARKING MAIL READ (Jim, 2026-11-21: "why cant eumessage communicate with eumail"): eumail's door
     * offers `read` / `unread` from its extension 1.2. An eumail that doesn't (or is closed) is left as it
     * is, and the chip says so.
     */
    fun canMarkRead(): Boolean =
        FamilySocket.ask(door, JSONObject().put("op", "hello"), 800)?.optJSONArray("offers")?.let { a -> (0 until a.length()).any { a.optString(it) == "read" } } == true

    /** The newest mail of each thread (its id is that mail's Message-ID) unread again in eumail; false = not done. */
    fun markUnread(threads: List<String>): Boolean = threads.isEmpty() || (ask(JSONObject().put("op", "unread").put("ids", JSONArray(threads))) != null).also { changed() }

    /** Every unread mail of these threads (ids as the inbox gave them) read in eumail; false = not done. */
    fun markRead(threads: List<String>): Boolean = threads.isEmpty() || (ask(JSONObject().put("op", "read").put("ids", JSONArray(threads))) != null).also { changed() }

    // ── into eumail: links through its launcher ─────────────────────────────
    fun open(t: MailView.Thread) = hand(MailView.openLink(t))
    fun reply(t: MailView.Thread) = hand(MailView.replyLink(t))
    fun compose(to: String = "") = hand(MailView.composeLink(to))

    /** eumail's window: started when closed, brought forward when it runs. */
    fun openEumail(): Boolean {
        if (ask(JSONObject().put("op", "show")) != null) return true
        val exe = launcher() ?: return false
        return run(listOf(exe.path))
    }

    private fun hand(link: EuLink): Boolean {
        val exe = launcher() ?: return false
        return run(listOf(exe.path, "--link=" + link.format()))
    }

    companion object {
        /**
         * WHEN EUMAIL IS ASKED AGAIN (the phone's rule, MSG-1): not at every change of eumessages' own store, but when
         * something here changes what eumail holds or what is asked of it ([changed]: the switches, the inboxes, a
         * mark read or unread sent to it), when the window comes back to the front, and every minute while a list of
         * mail shows (Main.kt rememberMail).
         */
        val asks = kotlinx.coroutines.flow.MutableStateFlow(0)
        fun changed() { asks.value++ }

        /** How many threads a list asks for (the door's own default). */
        const val MAX = 60
        /** eumail's door hands each question to Thunderbird, which may take a few seconds over many folders. */
        const val ASK_TIMEOUT_MS = 6_000L

        /** eumail's launcher: where its installer puts it, else on the PATH. */
        fun findLauncher(): File? {
            com.eumeter.desk.FamilyOpen.program("eumail")?.let { return it }
            return System.getenv("PATH").orEmpty().split(File.pathSeparatorChar).filter { it.isNotBlank() }
                .map { File(it, "eumail") }.firstOrNull { it.canExecute() }
        }

        private fun start(cmd: List<String>): Boolean = runCatching {
            ProcessBuilder(cmd).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
                .redirectInput(ProcessBuilder.Redirect.from(File("/dev/null"))).start(); true
        }.getOrDefault(false)

        private const val FROM_EUMAIL = "mailFromEumail"

        /** Mail programs: what "Show mail here by itself" takes in, and what the Email side lists of what eumessages holds. */
        val mailSources: Set<String> get() = com.eumeter.common.NotifBell.mailApps + "desktop:thunderbird"
        fun isMailSource(pkg: String) = pkg in mailSources

        /** A conversation as the no-doubles rule reads it (MailView.withoutDoubles): only a mail program's can be a double of eumail's. */
        fun captured(c: Conv): MailView.Captured? =
            if (!isMailSource(c.pkg)) null else MailView.Captured(c.title, c.addr, c.lastText, account = c.context)

        /**
         * THE UNREAD COUNT FOR WHAT IS SELECTED (Jim, 2026-11-21: "the unread number in eumessages isnt
         * aware of if messages or email selected") — the list's own rule: the Messages side counts what is
         * not mail, the Email side mail programs' conversations plus eumail's threads with something unread,
         * one place everything. [sources] = the app of each unread conversation the lists show (mail programs' are
         * not among them while mail is off, and a double of eumail's row is left out before this is asked).
         */
        fun sideUnread(shows: MailView.Shows, emailSide: Boolean, sources: List<String>, threads: List<MailView.Thread>): Int {
            val mailThreads = threads.count { it.unread > 0 }
            return when {
                shows == MailView.Shows.ONE_PLACE -> sources.size + mailThreads
                shows == MailView.Shows.TWO_SIDES && emailSide -> sources.count { isMailSource(it) } + mailThreads
                else -> sources.count { !isMailSource(it) }
            }
        }
    }
}

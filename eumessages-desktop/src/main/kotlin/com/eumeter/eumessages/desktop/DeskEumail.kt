package com.eumeter.eumessages.desktop

import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.desk.FamilySocket
import com.eumeter.desk.XdgPaths
import com.eumeter.eumessages.MailView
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
 * The choices (how mail shows, which inboxes) live in the store's prefs under
 * the phone's names: mailShows, mailPicked, mailInboxes.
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
    fun setShows(s: MailView.Shows) = store.setPref("mailShows", s.key.toString())

    /**
     * The choice in force. Without eumail the inbox stays as it always was
     * here: one list, mail programs' notifications in it — "how mail shows"
     * applies once eumail is on the computer.
     */
    fun effective(): MailView.Shows? = if (!installed()) null else shows()

    /** The inboxes the person chose ("<account>/<folder>"); null = every account's Inbox. */
    fun picked(): Set<String>? =
        if (store.pref("mailPicked") != "1") null else store.pref("mailInboxes").split('\n').filter { it.isNotBlank() }.toSet()
    fun setPicked(ids: Set<String>?) {
        if (ids == null) { store.setPref("mailPicked", "0"); store.setPref("mailInboxes", "") }
        else { store.setPref("mailInboxes", ids.sorted().joinToString("\n")); store.setPref("mailPicked", "1") }
    }

    // ── the door: blocking, call off the window's thread ────────────────────
    private fun ask(req: JSONObject): JSONObject? =
        FamilySocket.ask(door, req, timeoutMs)?.takeIf { it.optBoolean("ok", false) }

    /** eumail's accounts and their folders; null = eumail closed or silent. */
    fun accounts(): List<MailView.Account>? = ask(JSONObject().put("op", "accounts"))?.let { MailView.accounts(it.optString("json")) }

    /** eumail's threads for the chosen inboxes, newest first, and the unread count; null = eumail closed or silent. */
    fun inbox(max: Int = MAX): Pair<List<MailView.Thread>, Int>? {
        val req = JSONObject().put("op", "inbox").put("max", max)
        MailView.only(picked())?.let { req.put("only", JSONArray(it)) }
        val r = ask(req) ?: return null
        return heldAsRead(MailView.threads(r.optString("json"))) to r.optInt("unread")
    }

    /** eumail's threads holding [words]; null = eumail closed or silent. */
    fun search(words: String, max: Int = MAX): List<MailView.Thread>? {
        if (words.isBlank()) return emptyList()
        return ask(JSONObject().put("op", "search").put("words", words.trim()).put("max", max))?.let { heldAsRead(MailView.threads(it.optString("json"))) }
    }

    /** A Mark all read waiting for its Undo ([DeskHeldRead]) already shows its threads read here. */
    private fun heldAsRead(threads: List<MailView.Thread>): List<MailView.Thread> {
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
    fun markUnread(threads: List<String>): Boolean = threads.isEmpty() || ask(JSONObject().put("op", "unread").put("ids", JSONArray(threads))) != null

    /** Every unread mail of these threads (ids as the inbox gave them) read in eumail; false = not done. */
    fun markRead(threads: List<String>): Boolean = threads.isEmpty() || ask(JSONObject().put("op", "read").put("ids", JSONArray(threads))) != null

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
        /** How many threads a list asks for (the door's own default). */
        const val MAX = 60
        /** eumail's door hands each question to Thunderbird, which may take a few seconds over many folders. */
        const val ASK_TIMEOUT_MS = 6_000L

        /** eumail's launcher: where its installer puts it, else on the PATH. */
        fun findLauncher(): File? {
            File(System.getProperty("user.home"), ".local/bin/eumail").takeIf { it.canExecute() }?.let { return it }
            return System.getenv("PATH").orEmpty().split(File.pathSeparatorChar).filter { it.isNotBlank() }
                .map { File(it, "eumail") }.firstOrNull { it.canExecute() }
        }

        private fun start(cmd: List<String>): Boolean = runCatching {
            ProcessBuilder(cmd).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
                .redirectInput(ProcessBuilder.Redirect.from(File("/dev/null"))).start(); true
        }.getOrDefault(false)

        /** What eumessages itself holds that a side lists: mail programs' notifications on the Email side, the rest on Messages. */
        fun isMailSource(pkg: String) = pkg == "desktop:thunderbird" || pkg in com.eumeter.common.NotifBell.mailApps

        /**
         * THE UNREAD COUNT FOR WHAT IS SELECTED (Jim, 2026-11-21: "the unread number in eumessages isnt
         * aware of if messages or email selected") — the list's own rule: the Messages side counts what is
         * not mail, the Email side mail programs' conversations plus eumail's threads with something unread,
         * one place (or no eumail here, [shows] null) everything. [sources] = the app of each unread conversation.
         */
        fun sideUnread(shows: MailView.Shows?, emailSide: Boolean, sources: List<String>, threads: List<MailView.Thread>): Int {
            val mailThreads = threads.count { it.unread > 0 }
            return when {
                shows == null -> sources.size
                shows == MailView.Shows.ONE_PLACE -> sources.size + mailThreads
                shows == MailView.Shows.TWO_SIDES && emailSide -> sources.count { isMailSource(it) } + mailThreads
                else -> sources.count { !isMailSource(it) }
            }
        }
    }
}

package com.eumeter.eumessages

import org.json.JSONArray
import org.json.JSONObject

/**
 * MAIL AS EUMESSAGES SHOWS IT — the rules, free of Android so they can be
 * tested (MailViewTest), and ONE COPY FOR BOTH APPS: this folder (shared/) is
 * compiled by the phone as part of its sources and by eumessages desktop as a
 * source folder (eumessages-desktop/build.gradle.kts). Phone-only rules that
 * lean on the phone's store (which kind a side lists) are in MailSides.kt.
 *
 * Jim, 2026-11-22: "eumessages maybe should focus on messages not email,
 * turn off email stuff by default and stick to messages, eumail for email,
 * but have in settings that can turn on both standalone eumessages and even
 * better via integration with eumail." So MAIL IS OFF UNTIL ASKED FOR, by
 * two switches in Settings › Mail, each its own consent ([inForce]):
 *  - [ALONE_TITLE]: mail apps' notifications, listed here by eumessages itself;
 *  - [EUMAIL_TITLE]: eumail's inboxes, read over the family seam (eumail
 *    installed). ALL OF EUMAIL'S MAIL COMES THROUGH ITS SEAM, read when a
 *    screen asks and never written down: eumessages keeps no copy of it.
 * With both on, a mail both ways tell of shows once, as eumail's ([withoutDoubles]);
 * one item where the mail is turns both off again ([STOP_TITLE]).
 * Once mail shows at all the person chooses how ([Shows]) and which of
 * eumail's inboxes ([Inbox]).
 *
 * The seam (answered by eumail's layer, `EumailFamilyProvider`):
 *  - `accounts` → `json`: [{"id","name","address","folders":[{"id","name","inbox":bool}]}]
 *  - `inbox`    → `unread`: Int, `json`: threads (below). arg = how many;
 *                 extras `only` = ArrayList of "<account id>/<folder id>" (absent = every account's Inbox).
 *  - `search`   → `json`: threads. arg = the words.
 * A thread: {"id","account","folder","subject","from","address","preview","time","unread","count"},
 * and "received" (when the mail arrived, by the server) where eumail gives it: "time" is the date
 * the mail carries, which its sender wrote, and is believed only when it could be true ([MailTime]).
 * Opening, replying and writing are LINKS into eumail (an activity is
 * started from the foreground app, never from a background seam call):
 *  eu://eumail/thread/<id>, eu://eumail/reply/<id>, eu://eumail/compose?to=…
 *
 * ON THE DESKTOP the same ops and shapes come over eumail's family socket
 * (`$XDG_RUNTIME_DIR/eu/eumail.sock`, eumail/desktop/layer/extension):
 * `inbox` takes `max` and `only` (a JSON list), `search` takes `words` and
 * `max`. Two differences: a thread's id is its newest message's Message-ID,
 * and `preview` is empty. Links go to `eumail --link=<link>`.
 */
object MailView {

    /** How mail shows in eumessages (Settings › "How mail shows here"). */
    enum class Shows(val key: Int, val label: String, val about: String) {
        ONE_PLACE(0, "One place", "Chats and mail mixed in one inbox, newest first."),
        TWO_SIDES(1, "Two sides", "Messages and Email side by side in this app, one tab each."),
        MAIL_ELSEWHERE(2, "Mail stays in eumail", "Only messages here. Mail is read in eumail (or in your mail app)."),
        ;
        companion object {
            fun of(key: Int): Shows = entries.firstOrNull { it.key == key } ?: TWO_SIDES
            /** What Settings offers once mail is on: whether mail shows at all is the two switches' business, not a third choice here. */
            val offered = listOf(ONE_PLACE, TWO_SIDES)
        }
    }

    /**
     * THE CHOICE IN FORCE. Neither switch on (or eumail's on with no eumail
     * here) = messages only: no mail rows, no Email tab, nothing asked of
     * eumail. Otherwise the person's [chosen] way; an old "Mail stays in
     * eumail" kept from before the switches reads as the default, since
     * switching mail on is asking to see it.
     */
    fun inForce(alone: Boolean, fromEumail: Boolean, chosen: Shows): Shows = when {
        !alone && !fromEumail -> Shows.MAIL_ELSEWHERE
        chosen == Shows.MAIL_ELSEWHERE -> DEFAULT
        else -> chosen
    }

    /**
     * WHO ALREADY HAD EUMAIL'S MAIL HERE ON PURPOSE (before 2026-11-22 it
     * showed by itself once eumail was installed): the person picked how it
     * shows — anything but "Mail stays in eumail" — with eumail on the
     * device, or picked which inboxes. They keep it on. Never touched = the
     * new default, off.
     */
    fun hadEumailOnPurpose(pickedShows: Shows?, pickedInboxes: Boolean, eumailHere: Boolean): Boolean =
        pickedInboxes || (eumailHere && pickedShows != null && pickedShows != Shows.MAIL_ELSEWHERE)

    /**
     * The choice when the person has made none: TWO SIDES. Mail and chats
     * keep different rhythms (a mail can wait, a chat often can't), so they
     * sit apart by default, but one tab away rather than in another app;
     * the other two are a setting away. The same default with or without
     * eumail, so installing it changes nothing about where things are.
     */
    val DEFAULT = Shows.TWO_SIDES

    /** One of eumail's folders that can show here. [id] = "<account>/<folder>". */
    data class Inbox(val id: String, val account: String, val label: String, val isInbox: Boolean)

    data class Account(val id: String, val name: String, val address: String, val folders: List<Inbox>)

    /** A thread as eumail describes it over the seam. */
    data class Thread(
        val id: String, val account: String, val folder: String, val subject: String, val from: String, val address: String,
        val preview: String, val time: Long, val unread: Int, val count: Int,
    )

    fun accounts(json: String?): List<Account> = runCatching {
        val a = JSONArray(json ?: return emptyList())
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val name = o.optString("name").ifBlank { o.optString("address") }
            val fs = o.optJSONArray("folders") ?: JSONArray()
            Account(id, name, o.optString("address"), (0 until fs.length()).mapNotNull { j ->
                val f = fs.optJSONObject(j) ?: return@mapNotNull null
                val fid = f.optString("id").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                Inbox("$id/$fid", id, f.optString("name").ifBlank { fid }, f.optBoolean("inbox"))
            })
        }
    }.getOrDefault(emptyList())

    /**
     * eumail's threads as it sent them. A thread's time is read by [MailTime]: the date the mail carries
     * ("time") when it could be true, else when it arrived ("received", where eumail gives it), else none;
     * so the list is put in order again here (eumail ordered it by the carried date).
     */
    fun threads(json: String?, now: Long = System.currentTimeMillis()): List<Thread> = runCatching {
        val a = JSONArray(json ?: return emptyList())
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { thread(it, now) } }.sortedWith(MailTime.order(ascending = false) { it.time })
    }.getOrDefault(emptyList())

    private fun thread(o: JSONObject, now: Long): Thread? {
        val id = o.optString("id").takeIf { it.isNotEmpty() } ?: return null
        return Thread(
            id, o.optString("account"), o.optString("folder"), o.optString("subject"), o.optString("from"), o.optString("address"),
            o.optString("preview"), MailTime.shown(o.optLong("time"), o.optLong("received"), now), o.optInt("unread"), o.optInt("count", 1).coerceAtLeast(1),
        )
    }

    /**
     * Which inboxes show: the person's choice, else every account's Inbox
     * (eumail's unified inbox). A chosen folder whose account has gone is
     * dropped, never an error.
     */
    fun chosen(accounts: List<Account>, picked: Set<String>?): List<Inbox> {
        val all = accounts.flatMap { it.folders }
        if (picked == null) return all.filter { it.isInbox }
        return all.filter { it.id in picked }
    }

    /** The `only` list sent with `inbox`: null = eumail's own default (every Inbox). */
    fun only(picked: Set<String>?): ArrayList<String>? = picked?.let { ArrayList(it.sorted()) }

    /** One line of the mixed inbox: a conversation held here ([C], each app's own), or a thread read from eumail. */
    sealed class Row<out C>(val time: Long) {
        class Conv<C>(val item: C, time: Long) : Row<C>(time)
        class Mail(val thread: Thread) : Row<Nothing>(thread.time)
    }

    /**
     * ONE PLACE: conversations and eumail's threads together, newest first;
     * pinned conversations stay on top as they do in the list.
     */
    fun <C> mix(convs: List<C>, threads: List<Thread>, time: (C) -> Long, pinned: (C) -> Boolean, now: Long = System.currentTimeMillis()): List<Row<C>> {
        // a time that cannot be (kept from before MailTime, ahead of now) never puts a row first
        fun row(c: C) = Row.Conv(c, MailTime.kept(time(c), now))
        val top = convs.filter(pinned).map(::row)
        val rest: List<Row<C>> = convs.filterNot(pinned).map(::row) + threads.map { Row.Mail(it) }
        return top + rest.sortedWith(MailTime.order(ascending = false) { it.time })
    }

    // ── both switches on: one mail, one row ─────────────────────────────────

    /**
     * A conversation eumessages itself took from a mail app's notifications, as far as the rule below reads it:
     * who wrote ([name], [address]), the notification's words ([text]) and, where the mail app said it, the
     * account the mail came to ([account]: what it wrote under the notification, when that is an address).
     */
    data class Captured(val name: String, val address: String, val text: String, val account: String = "")

    private fun plain(s: String) = s.trim().lowercase()
    private val anAddress = Regex("[^\\s<>()\",;]+@[^\\s<>()\",;]+")
    private fun addressIn(s: String) = anAddress.find(s)?.value?.let(::plain).orEmpty()

    /** The same sender: by address when both give one (then only the address decides), else by name. */
    fun sameSender(c: Captured, t: Thread): Boolean {
        val a = plain(c.address); val b = plain(t.address)
        if ('@' in a && '@' in b) return a == b
        val n = plain(c.name)
        return n.isNotEmpty() && (n == plain(t.from) || n == b)
    }

    /** A subject long enough to be told from another mail's ("Hi", "Re:" are nobody's). */
    const val SUBJECT_TELLS = 8

    /** The second way to the same mail: the thread's subject stands in the notification's words, and the two do not name different addresses. */
    private fun sameSubject(c: Captured, t: Thread): Boolean {
        val s = plain(t.subject)
        if (s.length < SUBJECT_TELLS || s !in plain(c.text)) return false
        val a = plain(c.address); val b = plain(t.address)
        return !('@' in a && '@' in b && a != b)
    }

    /**
     * The addresses of the accounts whose mail eumail shows here (the chosen inboxes' accounts): what
     * [doubled] holds a notification's account against. Null = eumail didn't say (closed, silent).
     */
    fun heldAddresses(accounts: List<Account>?, picked: Set<String>?): Set<String>? {
        if (accounts.isNullOrEmpty()) return null
        val shown = chosen(accounts, picked).map { it.account }.toSet()
        return accounts.filter { it.id in shown }.map { plain(it.address) }.filter { '@' in it }.toSet()
    }

    /**
     * Is [c] mail that eumail's [threads] already show? (Jim, 2026-11-22: no duplicates.) THE RULE: eumail
     * lists a thread from the same sender — or one whose subject stands in the notification's words. NO
     * CLOCK IN IT: a notification comes whenever the mail app fetched (a laptop asleep all night announces
     * the night's mail in the morning), so any limit in hours let late mail show twice. The one thing that
     * keeps a row: the notification names the account it came to and that is not one of eumail's
     * ([held], [heldAddresses]) — eumail cannot have that mail, so it stays where it can be read.
     */
    fun doubled(c: Captured, threads: List<Thread>, held: Set<String>? = null): Boolean {
        val to = addressIn(c.account)
        if (to.isNotEmpty() && held != null && to !in held) return false
        return threads.any { t -> sameSender(c, t) || sameSubject(c, t) }
    }

    /**
     * NO MAIL TWICE: with both switches on, a conversation taken from a mail
     * app's notifications steps aside for eumail's row of the same sender's mail
     * (eumail's is the real thing: it opens, answers and marks read). It is
     * only left out of the list; nothing kept is deleted. [captured] = null
     * for anything that is not such a conversation (chats, texts).
     */
    fun <C> withoutDoubles(convs: List<C>, threads: List<Thread>, held: Set<String>? = null, captured: (C) -> Captured?): List<C> =
        if (threads.isEmpty()) convs else convs.filterNot { c -> captured(c)?.let { doubled(it, threads, held) } == true }

    // ── stop showing mail, in one act ───────────────────────────────────────
    /**
     * Jim, 2026-11-22: "a way to say unlink email quickly easily, to undo for users who might now want to
     * switch over to eumail and not keep them linked." One item where the mail is (the Email side's gear, a
     * mail row's menu): both of Settings › Mail's switches off at once, a chip that says so with Undo.
     * Nothing kept is deleted, and nothing in eumail or the mail apps changes.
     */
    const val STOP_TITLE = "Stop showing mail here"
    /** The chip after it: what happened and where it is turned back on (a chip with Undo is one line). */
    const val STOP_DONE = "Mail off here · Settings › Mail"
    /** Said once, on the Email side, to whoever's mail was kept on from before mail became off by default ([keptHintDue]). */
    const val KEPT_LINE = "Mail is still shown here, as it was before."

    /**
     * WHO IS TOLD ONCE: an install whose mail was showing when this update first looked — kept on by the
     * keep-what-was-set-up rules, not switched on in Settings › Mail since (there the person has just seen
     * the switches). Judged once and written down by each app; a new install never is.
     */
    fun keptHintDue(alone: Boolean, fromEumail: Boolean): Boolean = alone || fromEumail

    // ── links into eumail ───────────────────────────────────────────────────
    fun openLink(t: Thread) = com.eumeter.common.EuLink(EUMAIL, "thread", t.id, label = t.subject)
    fun replyLink(t: Thread) = com.eumeter.common.EuLink(EUMAIL, "reply", t.id, label = t.subject)
    fun composeLink(to: String = "") = com.eumeter.common.EuLink(EUMAIL, "compose", params = if (to.isBlank()) emptyMap() else mapOf("to" to to.trim()))
    private val EUMAIL get() = com.eumeter.common.EuApps.EUMAIL.name

    // ── the words, one copy for both apps ───────────────────────────────────
    const val SETTINGS_TITLE = "Mail"
    const val ALONE_TITLE = "Show mail here by itself"
    const val ALONE_ABOUT = "Lists what your mail apps announce: sender and first lines, read from their notifications. Off: none is recorded; earlier ones are kept, hidden."
    const val EUMAIL_TITLE = "Show mail from eumail"
    const val EUMAIL_ABOUT = "Lists the inboxes of your eumail accounts, read when you look; eumessages keeps no copy. Opening and answering happen in eumail."
    /** [device] = "phone" / "computer". The row is ghosted; nothing asks for eumail to be installed. */
    fun eumailAbsent(device: String) = "eumail is not on this $device."
    const val HOW_TITLE = "How mail shows here"
    fun whichLabel(picked: Set<String>?) = if (picked == null) "Which inboxes: every account's Inbox" else "Which inboxes: ${picked.size} chosen"
    const val SIDE_MESSAGES = "Messages"
    const val SIDE_EMAIL = "Email"
    const val SEARCH_HEAD = "In eumail"
    const val CAPTURED_HEAD = "From mail apps' notifications"
    const val EMPTY_WITH_EUMAIL = "Mail from the inboxes you chose in eumail shows here."
    const val EMPTY_ALONE = "Mail that your mail apps announce shows here."

    /** eumail's own notifications are never taken in: its mail reaches eumessages through the seam alone. */
    const val EUMAIL_PACKAGE = "com.eumeter.eumail"
}

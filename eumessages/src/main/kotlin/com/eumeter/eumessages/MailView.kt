package com.eumeter.eumessages

import org.json.JSONArray
import org.json.JSONObject

/**
 * MAIL AS EUMESSAGES SHOWS IT — the rules, free of Android so they can be
 * tested (MailViewTest).
 *
 * Jim, 2026-11-20: mail has its own app, eumail (Thunderbird and a thin
 * layer of ours, docs/EUMAIL.md), and eumessages is "flexible, not fixed":
 * the person chooses how mail shows here ([Shows]) and which of eumail's
 * inboxes ([Inbox]). ALL MAIL DATA COMES THROUGH EUMAIL'S SEAM, read when a
 * screen asks and never written down: eumessages keeps no copy of eumail's
 * mail. Without eumail, the mail eumessages itself took from mail apps'
 * notifications follows the same choice.
 *
 * The seam (answered by eumail's layer, `EumailFamilyProvider`):
 *  - `accounts` → `json`: [{"id","name","address","folders":[{"id","name","inbox":bool}]}]
 *  - `inbox`    → `unread`: Int, `json`: threads (below). arg = how many;
 *                 extras `only` = ArrayList of "<account id>/<folder id>" (absent = every account's Inbox).
 *  - `search`   → `json`: threads. arg = the words.
 * A thread: {"id","account","folder","subject","from","address","preview","time","unread","count"}.
 * Opening, replying and writing are LINKS into eumail (an activity is
 * started from the foreground app, never from a background seam call):
 *  eu://eumail/thread/<id>, eu://eumail/reply/<id>, eu://eumail/compose?to=…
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
        }
    }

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

    fun threads(json: String?): List<Thread> = runCatching {
        val a = JSONArray(json ?: return emptyList())
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let(::thread) }
    }.getOrDefault(emptyList())

    private fun thread(o: JSONObject): Thread? {
        val id = o.optString("id").takeIf { it.isNotEmpty() } ?: return null
        return Thread(
            id, o.optString("account"), o.optString("folder"), o.optString("subject"), o.optString("from"), o.optString("address"),
            o.optString("preview"), o.optLong("time"), o.optInt("unread"), o.optInt("count", 1).coerceAtLeast(1),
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

    /** One line of the mixed inbox: a conversation held here, or a thread read from eumail. */
    sealed class Row(val time: Long) {
        class Conv(val hit: Hit) : Row(hit.conv.lastTime)
        class Mail(val thread: Thread) : Row(thread.time)
    }

    /**
     * ONE PLACE: conversations and eumail's threads together, newest first;
     * pinned conversations stay on top as they do in the list.
     */
    fun mix(hits: List<Hit>, threads: List<Thread>): List<Row> {
        val pinned = hits.filter { it.conv.pinned }.map { Row.Conv(it) }
        val rest = hits.filterNot { it.conv.pinned }.map { Row.Conv(it) } + threads.map { Row.Mail(it) }
        return pinned + rest.sortedByDescending { it.time }
    }

    /** Which category of what eumessages itself holds a side lists; null = both (one place). */
    fun kindFor(shows: Shows, emailSide: Boolean): Int? = when (shows) {
        Shows.ONE_PLACE -> null
        Shows.TWO_SIDES -> if (emailSide) Rules.EMAILS else Rules.MESSAGES
        Shows.MAIL_ELSEWHERE -> Rules.MESSAGES
    }

    /** eumail's own notifications are never taken in: its mail reaches eumessages through the seam alone. */
    const val EUMAIL_PACKAGE = "com.eumeter.eumail"
}

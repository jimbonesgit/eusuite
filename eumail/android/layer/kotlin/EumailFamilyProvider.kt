// eumail's layer (eumail/android/apply.py copies this into Thunderbird's app module,
// app-thunderbird/src/main/kotlin/net/thunderbird/android/eumail/). Not compiled in the
// eumeter repo: it is built only inside Thunderbird's source tree.
package net.thunderbird.android.eumail

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import app.k9mail.legacy.di.DI
import app.k9mail.legacy.mailstore.MessageListRepository
import app.k9mail.legacy.mailstore.MessageMapper
import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.controller.MessagingController
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.core.android.account.LegacyAccountDto
import org.json.JSONArray
import org.json.JSONObject

/**
 * EUMAIL'S DOOR TO THE FAMILY (eu-seam's contract, docs/EUMAIL.md §Seam):
 * authority com.eumeter.eumail.family, guarded by the family's signature
 * permission FAMILY_SEAM — only apps signed with the family's key can call.
 *
 *  - `hello`    → version, app, offers
 *  - `accounts` → `json`: [{"id","name","address","folders":[{"id","name","inbox"}]}]
 *  - `inbox`    → `unread`, `json` (threads, newest first). arg = how many;
 *                 extras `only` = ["<account>/<folder>", …] (absent = every account's Inbox)
 *  - `search`   → `json` (threads). arg = the words; EVERY word must be in the subject,
 *                 the sender or the preview (in any order), as the family's other searches
 *  - `read`     → `changed` (the mails' references that went from unread to read).
 *                 extras `ids` = thread ids as `inbox` / `search` gave them: every unread
 *                 mail of each thread is marked read, by Thunderbird's own controller (so
 *                 the server is told as when the person marks it read in eumail). (v2)
 *  - `unread`   → `changed`. extras `ids` = mails' references (what `read` answered):
 *                 each is unread again — the exact way back. (v2)
 *  - `translate` → a message of the asking app, translated by eumail's own translator and by
 *                 eumail's own rules (EumailTranslateLine.ask). extras `text`; `sample` = words
 *                 to tell the language from; `asked` = the person pressed Translate. Answers
 *                 `state` (none | offer | busy | done | failed), `from`, `to`, `fromName`,
 *                 `toName`, `text`, `toFetch` (bytes), `why`. "busy" = ask again. (v3)
 *  - `never`    → arg = a language tag: never translate it, here as in eumail. (v3)
 *
 * A thread: {"id" (Thunderbird's message reference of the thread's newest
 * message), "account", "folder", "subject", "from", "address", "preview",
 * "time", "unread", "count"}. The one change a caller may make is read /
 * unread (Jim, 2026-11-21: "why cant eumessage communicate with eumail");
 * nothing is moved, deleted or sent. Opening, replying and writing are eu://
 * links handled by [EumailLinkActivity].
 *
 * eumessages calls this only while a screen of its shows mail, and keeps no copy.
 */
class EumailFamilyProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = runCatching {
        when (method) {
            "hello" -> Bundle().apply {
                putInt("version", VERSION); putString("app", "eumail")
                putStringArrayList("offers", arrayListOf("accounts", "inbox", "search", "read", "unread", "translate", "never"))
            }
            "accounts" -> Bundle().apply { putString("json", accountsJson().toString()) }
            "inbox" -> inbox(arg?.toIntOrNull()?.coerceIn(1, 200) ?: 60, extras?.getStringArrayList("only"))
            "search" -> Bundle().apply { putString("json", search(arg.orEmpty(), 60).toString()) }
            "read" -> Bundle().apply { putStringArrayList("changed", markThreadsRead(extras?.getStringArrayList("ids").orEmpty())) }
            "unread" -> Bundle().apply { putStringArrayList("changed", markUnread(extras?.getStringArrayList("ids").orEmpty())) }
            "translate" -> context?.let { com.fsck.k9.ui.messageview.EumailTranslateAsk.translate(it, extras) }
            "never" -> context?.let { com.fsck.k9.ui.messageview.EumailTranslateAsk.never(it, arg.orEmpty()); Bundle().apply { putBoolean("ok", true) } }
            // eumeter's "Apply to all family apps" (eu-common TonesFamily: method "tones", "on"/"off", only eumeter
            // may ask); the same switch as Settings › Display › "Tones follow the day and seasons".
            "tones" -> tones(arg)
            else -> null
        }?.apply { putInt("version", VERSION) }
    }.getOrNull()

    private companion object {
        /** 2 = `read` / `unread` (2026-11-21); 3 = `translate` / `never` (2026-12-29). */
        const val VERSION = 3
    }

    /** eu-seam TonesPref.answer's rule, as eumail has no eu-seam: eumeter only, a plain on/off only, else absent. */
    private fun tones(arg: String?): Bundle? {
        if (callingPackage != "com.eumeter.app") return null
        val on = when (arg?.trim()?.lowercase()) {
            "on", "true", "1" -> true
            "off", "false", "0" -> false
            else -> return null
        }
        com.fsck.k9.ui.base.EumailTones.set(context ?: return null, on)
        return Bundle().apply { putBoolean("ok", true); putBoolean("on", on) }
    }

    private val controller get() = DI.get(MessagingController::class.java)

    private fun accountOf(ref: MessageReference): LegacyAccountDto? = accounts.firstOrNull { it.uuid == ref.accountUuid }

    /** Every unread mail in the thread of each [ids] (a thread's newest mail, as the seam names it) read. */
    private fun markThreadsRead(ids: List<String>): ArrayList<String> {
        val changed = ArrayList<String>()
        for (id in ids) {
            val ref = MessageReference.parse(id) ?: continue
            val acct = accountOf(ref) ?: continue
            // the thread's unread mails: the same thread root as the named mail, in its folder
            val unread = repository.getMessages(
                acct.uuid,
                "messages.read = 0 AND messages.deleted = 0 AND messages.empty = 0 AND messages.folder_id = ? AND threads.root = " +
                    "(SELECT t.root FROM threads t JOIN messages m ON t.message_id = m.id WHERE m.folder_id = ? AND m.uid = ?)",
                arrayOf(ref.folderId.toString(), ref.folderId.toString(), ref.uid),
                "date DESC",
                MessageMapper { m -> MessageReference(acct.uuid, m.folderId, m.messageServerId) },
            )
            for (r in unread) {
                controller.setFlag(acct, r.folderId, r.uid, Flag.SEEN, true)
                changed += r.toIdentityString()
            }
        }
        return changed
    }

    /** Each mail [ids] (references) unread again. */
    private fun markUnread(ids: List<String>): ArrayList<String> {
        val changed = ArrayList<String>()
        for (id in ids) {
            val ref = MessageReference.parse(id) ?: continue
            val acct = accountOf(ref) ?: continue
            controller.setFlag(acct, ref.folderId, ref.uid, Flag.SEEN, false)
            changed += id
        }
        return changed
    }

    private val accounts get() = com.fsck.k9.Preferences.getPreferences().getAccounts()
    private val repository get() = DI.get(MessageListRepository::class.java)

    private fun accountsJson(): JSONArray = JSONArray().also { a ->
        for (acct in accounts) a.put(
            JSONObject().put("id", acct.uuid).put("name", acct.name ?: acct.email).put("address", acct.email)
                .put("folders", JSONArray().apply {
                    acct.inboxFolderId?.let { put(JSONObject().put("id", it.toString()).put("name", "Inbox").put("inbox", true)) }
                    acct.archiveFolderId?.let { put(JSONObject().put("id", it.toString()).put("name", "Archive").put("inbox", false)) }
                }),
        )
    }

    /** One row as the seam names it. */
    private fun mapper(acct: LegacyAccountDto) = MessageMapper { m ->
        val from = m.fromAddresses.firstOrNull()
        JSONObject()
            .put("id", MessageReference(acct.uuid, m.folderId, m.messageServerId).toIdentityString())
            .put("account", acct.uuid).put("folder", m.folderId.toString())
            .put("subject", m.subject.orEmpty())
            .put("from", from?.personal ?: from?.address.orEmpty()).put("address", from?.address.orEmpty())
            .put("preview", if (m.preview.isPreviewTextAvailable) m.preview.previewText else "")
            .put("time", m.messageDate)
            // when the server took the mail in: eumessages lists by it where the date the mail carries cannot be true
            .put("received", m.internalDate)
            .put("unread", if (m.isRead) 0 else 1)
            .put("count", m.threadCount.coerceAtLeast(1))
    }

    /** The folders to read, per account: the chosen ones, or each account's Inbox. */
    private fun folders(only: List<String>?): List<Pair<LegacyAccountDto, Long>> = accounts.flatMap { acct ->
        if (only == null) listOfNotNull(acct.inboxFolderId?.let { acct to it })
        else only.mapNotNull { id ->
            val (a, f) = id.split('/', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            if (a == acct.uuid) f.toLongOrNull()?.let { acct to it } else null
        }
    }

    private fun inbox(max: Int, only: List<String>?): Bundle {
        val rows = ArrayList<JSONObject>()
        var unread = 0
        for ((acct, folder) in folders(only)) {
            rows += repository.getThreadedMessages(acct.uuid, "messages.folder_id = ?", arrayOf(folder.toString()), "date DESC", mapper(acct)).take(max)
            // a mail deleted on the server but not yet expunged (deleted = 1) or a thread's placeholder (empty = 1) is not unread mail
            unread += repository.getMessages(acct.uuid, "messages.folder_id = ? AND messages.read = 0 AND messages.deleted = 0 AND messages.empty = 0",
                arrayOf(folder.toString()), "date DESC", MessageMapper { 1 }).size
        }
        val json = JSONArray().apply { rows.sortedByDescending { it.optLong("time") }.take(max).forEach { put(it) } }
        return Bundle().apply { putString("json", json.toString()); putInt("unread", unread) }
    }

    private fun search(words: String, max: Int): JSONArray {
        // "anna invoice" finds "Invoice from Anna": each word anywhere, not the words as one phrase
        val parts = words.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(8)
        if (parts.isEmpty()) return JSONArray()
        val one = "(messages.subject LIKE ? ESCAPE '\\' OR messages.sender_list LIKE ? ESCAPE '\\' OR messages.preview LIKE ? ESCAPE '\\')"
        val selection = parts.joinToString(" AND ") { one }
        // a typed % or _ is that character, not a wildcard
        val args = parts.flatMap { w ->
            val like = "%" + w.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            listOf(like, like, like)
        }.toTypedArray()
        val rows = accounts.flatMap { acct ->
            repository.getThreadedMessages(acct.uuid, selection, args, "date DESC", mapper(acct)).take(max)
        }
        return JSONArray().apply { rows.sortedByDescending { it.optLong("time") }.take(max).forEach { put(it) } }
    }

    // Not a table: everything goes through call().
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?): Int = 0
}

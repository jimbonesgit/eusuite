package com.fsck.k9.activity.compose

import android.content.Context
import app.k9mail.legacy.di.DI
import app.k9mail.legacy.mailstore.FolderMapper
import app.k9mail.legacy.mailstore.MessageListRepository
import app.k9mail.legacy.mailstore.MessageMapper
import app.k9mail.legacy.mailstore.MessageStoreManager
import com.fsck.k9.Preferences
import com.fsck.k9.activity.compose.EumailSearchCore.Mail
import com.fsck.k9.backend.BackendManager
import com.fsck.k9.mail.Address
import com.fsck.k9.mail.FolderType
import com.fsck.k9.view.RecipientSelectView.Recipient
import java.io.File
import java.util.concurrent.Executors
import net.thunderbird.core.android.account.LegacyAccountDto
import net.thunderbird.legacy.logging.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * eumail (layer file; docs/EUMAIL.md §13, §19): the people you have exchanged mail with are suggested in To, Cc and Bcc,
 * not only those saved in the phone's contacts (Thunderbird's own), and the mails on this phone are ready to be searched.
 *
 * THE PHONE HOLDS LITTLE MAIL: the newest 25 of a folder, and Sent only once it was looked at. Suggestions made from that
 * alone knew almost no one (Jim, 2026-12-20: "i went to send an email by first name and no suggestion shows"). So once
 * in a fortnight, for each account, the headers of the newest mails in Sent and the Inbox are read from its own server
 * (about a megabyte, no text of any mail) and WHO is in them is kept here: address, names, how many, how lately. The file
 * lies with eumail's own mail on this phone, goes with the account, and is sent nowhere. No permission is needed.
 */
object EumailPeople {
    private const val NEWEST = 8000
    private const val TEXTS = 300
    private const val FRESH_MS = 60_000L
    private const val SENT = 1500
    private const val INBOX = 500
    private const val LEARN_AGAIN_MS = 14 * 86_400_000L
    private const val TRY_AGAIN_MS = 30 * 60_000L

    internal class Book(val people: EumailPeopleCore.Directory, val mails: List<Mail>)

    private val behind = Executors.newSingleThreadExecutor { r -> Thread(r, "eumail-people").apply { priority = Thread.MIN_PRIORITY + 1; isDaemon = true } }
    private val again = Executors.newSingleThreadExecutor { r -> Thread(r, "eumail-people-again").apply { isDaemon = true } } // (not behind what is learnt from a server)
    @Volatile private var book: Book? = null // (read without waiting for one being made)
    @Volatile private var readAt = 0L
    private val tried = HashMap<String, Long>()

    /** [recipients] (the contacts found for [query]) and the people of the mails, as one list, best first. */
    @JvmStatic
    fun add(query: String, recipients: MutableList<Recipient>, byAddress: MutableMap<String, Recipient>) {
        try {
            val contacts = recipients.associateBy { it.address.address.orEmpty().lowercase() }
            val found = book().people.find(query, contacts.mapValues { it.value.address.personal.orEmpty() }.filterValues { it.isNotEmpty() })
            if (found.isEmpty()) return
            val first = found.map { (address, name) -> contacts[address] ?: Recipient(Address(address, name)) }
            val rest = recipients.filter { r -> first.none { it === r } }
            recipients.clear()
            recipients.addAll(first + rest)
            for (r in first) byAddress.getOrPut(r.address.address) { r }
        } catch (e: Exception) {
            Log.e(e, "eumail: people from the mails") // the contacts stay as they were found
        }
    }

    /** Called as the mail screen and the composer open: read before the first letter is typed, and learnt from the server when it is time. */
    @JvmStatic
    fun warm(context: Context) {
        val app = context.applicationContext
        com.fsck.k9.ui.messageview.EumailTimesPage.ready(app)
        behind.execute {
            runCatching { book(); if (learn(app)) read() }.onFailure { Log.w(it, "eumail: the people of the mails") }
        }
    }

    /** What is known now. Older than a minute: used as it is, and read again behind it. */
    internal fun book(fresh: Long = FRESH_MS, after: (() -> Unit)? = null): Book {
        val have = book ?: return synchronized(this) { book ?: read() }
        if (System.currentTimeMillis() - readAt > fresh) {
            readAt = System.currentTimeMillis()
            again.execute { runCatching { read() }; after?.invoke() }
        }
        return have
    }

    @Synchronized
    private fun read(): Book {
        val accounts = accounts()
        val mine = accounts.flatMap { a -> a.identities.mapNotNull { it.email?.lowercase() } }.toSet()
        val people = EumailPeopleCore.Directory(mine)
        val mails = ArrayList<Mail>()
        val repository = DI.get(MessageListRepository::class.java)
        val learnt = learnt(DI.get(Context::class.java))
        // (a mail read before keeps the words made ready for it: making them for thousands takes a phone seconds)
        val before = book?.mails.orEmpty().associateBy { it.key }
        for (account in accounts) {
            val left = listOfNotNull(account.spamFolderId, account.trashFolderId)
            // (their numbers first: put in order with all their columns, 50,000 mails were written to the disk and back)
            val where = "messages.id IN (SELECT id FROM messages WHERE empty = 0 AND deleted = 0" + (if (left.isEmpty()) "" else " AND folder_id NOT IN (${left.joinToString(",")})") + " ORDER BY date DESC LIMIT $NEWEST)"
            mails += repository.getMessages(account.uuid, where, emptyArray(), "messages.date DESC", MessageMapper { m ->
                (before[EumailSearchCore.key(account.uuid, m.folderId, m.messageServerId)]?.takeIf { it.read == m.isRead && it.at == m.messageDate } ?: mail(account.uuid, m)).also { mail -> for (w in mail.from + mail.to) people.met(w.address, w.name, mail.at) }
            })
            val list = learnt.optJSONObject(account.uuid)?.optJSONArray("who") ?: continue
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                val names = o.optJSONObject("n") ?: JSONObject()
                people.known(o.optString("a"), names.keys().asSequence().associateWith { names.optLong(it) }, o.optInt("m"), o.optLong("l"))
            }
        }
        behind.execute { for (m in mails) m.ready() }
        return Book(people, mails).also { book = it; readAt = System.currentTimeMillis() }
    }

    private fun mail(account: String, m: app.k9mail.legacy.mailstore.MessageDetailsAccessor) = Mail(
        account, m.folderId, m.messageServerId, who(m.fromAddresses), who(m.toAddresses + m.ccAddresses),
        m.subject.orEmpty(), if (m.preview.isPreviewTextAvailable) m.preview.previewText.take(300) else "", m.messageDate, m.isRead, here = true,
    )

    /** The latest mails to come whose whole text on the phone has the words (Thunderbird's own index of it; the list above holds only how a text begins). */
    internal fun withText(query: String): List<Mail> {
        val match = query.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.joinToString(" ") { "$it*" }.ifEmpty { return emptyList() }
        val repository = DI.get(MessageListRepository::class.java)
        return accounts().flatMap { a ->
            repository.getMessages(a.uuid, "messages.id IN (SELECT docid FROM messages_fulltext WHERE fulltext MATCH ? ORDER BY docid DESC LIMIT $TEXTS)", arrayOf(match), "messages.date DESC",
                MessageMapper { m -> if (m.folderId == a.spamFolderId || m.folderId == a.trashFolderId) null else mail(a.uuid, m) }).filterNotNull()
        }
    }

    private fun who(a: List<Address>) = EumailFind.who(a)
    internal fun accounts(): List<LegacyAccountDto> = Preferences.getPreferences().getAccounts()

    /** The folder the server calls everything (Gmail's All Mail), or the ones worth looking in: newest first is the server's. */
    internal fun foldersToSearch(account: LegacyAccountDto): List<Pair<Long, String>> {
        class F(val id: Long, val server: String, val type: FolderType)
        val store = DI.get(MessageStoreManager::class.java).getMessageStore(account.id)
        val folders = store.getFolders(true, FolderMapper { f -> f.serverId?.let { F(f.id, it, f.type) } }).filterNotNull()
        // (Gmail's archive is its All Mail: every mail is in there once; its other folders would only bring copies)
        folders.firstOrNull { it.type == FolderType.ARCHIVE && GMAIL.containsMatchIn(it.server) }?.let { return listOf(it.id to it.server) }
        val order = listOf(FolderType.INBOX, FolderType.SENT, FolderType.ARCHIVE, FolderType.REGULAR)
        return folders.filter { it.type in order && !GMAIL.containsMatchIn(it.server) || it.type == FolderType.SENT }
            .sortedBy { order.indexOf(it.type) }.map { it.id to it.server }
    }

    private val GMAIL = Regex("^\\[(Gmail|Google Mail)]/", RegexOption.IGNORE_CASE)

    // ---- learnt from the server -------------------------------------------

    private fun file(context: Context) = File(context.filesDir, "eumail-people.json")
    private fun learnt(context: Context): JSONObject = runCatching { JSONObject(file(context).readText()) }.getOrDefault(JSONObject())

    /** True when something new was learnt. */
    private fun learn(context: Context): Boolean {
        val accounts = accounts()
        val all = learnt(context)
        var changed = false
        for (gone in all.keys().asSequence().toList().filter { k -> accounts.none { it.uuid == k } }) { all.remove(gone); changed = true }
        val now = System.currentTimeMillis()
        for (account in accounts) {
            if (now - (all.optJSONObject(account.uuid)?.optLong("at") ?: 0L) < LEARN_AGAIN_MS) continue
            if (now - (tried[account.uuid] ?: 0L) < TRY_AGAIN_MS) continue
            tried[account.uuid] = now
            runCatching {
                val store = DI.get(MessageStoreManager::class.java).getMessageStore(account.id)
                val backend = DI.get(BackendManager::class.java).getBackend(account.uuid)
                val met = EumailPeopleCore.Directory(emptySet())
                var any = false
                for ((folder, newest) in listOf(account.sentFolderId to SENT, account.inboxFolderId to INBOX)) {
                    val server = folder?.let { store.getFolderServerId(it) } ?: continue
                    for (h in backend.eumailHeaders(server, newest)) {
                        any = true
                        for (a in h.from + h.to + h.cc) met.met(a.address, a.personal, h.at)
                    }
                }
                if (!any) return@runCatching
                val list = JSONArray()
                for (p in met.all()) list.put(JSONObject().put("a", p.address).put("m", p.mails).put("l", p.last).put("n", JSONObject(p.names.toMap())))
                all.put(account.uuid, JSONObject().put("at", now).put("who", list))
                changed = true
            }.onFailure { Log.w(it, "eumail: the people of an account could not be read from its server") }
        }
        if (changed) {
            val f = file(context); val part = File(f.path + ".part")
            part.writeText(all.toString())
            if (!part.renameTo(f)) part.delete()
        }
        return changed
    }
}

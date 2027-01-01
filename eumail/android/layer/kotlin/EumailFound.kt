package com.fsck.k9.activity

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.lifecycle.MutableLiveData
import app.k9mail.legacy.di.DI
import app.k9mail.legacy.mailstore.MessageListRepository
import app.k9mail.legacy.mailstore.MessageMapper
import app.k9mail.legacy.mailstore.MessageStoreManager
import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.activity.compose.EumailFind
import com.fsck.k9.activity.compose.EumailPeople
import com.fsck.k9.activity.compose.EumailPeopleCore
import com.fsck.k9.activity.compose.EumailSearchCore
import com.fsck.k9.activity.compose.EumailSearchCore.Mail
import com.fsck.k9.backend.BackendManager
import com.fsck.k9.backend.api.EumailKept
import com.fsck.k9.backend.api.EumailQuestion
import com.fsck.k9.helper.MessageHelper
import com.fsck.k9.mail.Address
import com.fsck.k9.mail.EumailTimes
import com.fsck.k9.ui.messagelist.MessageListFragmentBridgeContract.MessageListFragmentListener
import com.fsck.k9.ui.messagelist.MessageListItem
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.feature.search.legacy.LocalMessageSearch
import net.thunderbird.legacy.logging.Log

/**
 * eumail (layer file; docs/EUMAIL.md §27): the search under way and everything it found, for the whole app and as long as it
 * runs: the panel under the search box draws it, a found mail's pages are this list (swiped both ways), "Show as a list" is
 * this list on Thunderbird's own list screen. It used to live in the search box itself, which Android takes off the screen
 * whenever the app is left or a menu is made anew, and the search was thrown away with it (Jim, 2027-01-01).
 */
object EumailFound {
    private const val PAUSE_MS = 350L
    private const val ASK_FROM = 2
    private const val KNOWN_MS = 1_500L
    private const val PEOPLE = 4
    private const val DRAW_MS = 120L
    /** A mail up to this size comes whole in one answer; a larger one as Thunderbird does it: its text, then its files when asked for. */
    private const val WHOLE = 256 * 1024L
    private const val LIST = "eumail-found:"

    private val main = Handler(Looper.getMainLooper())
    private val here = Executors.newSingleThreadExecutor { Thread(it, "eumail-found").apply { isDaemon = true } }
    /** The texts on the phone are looked through apart: a beginning many words share takes seconds, and nothing waits for it. */
    private val texts = Executors.newSingleThreadExecutor { Thread(it, "eumail-found-texts").apply { isDaemon = true } }
    private val ahead = Executors.newCachedThreadPool { Thread(it, "eumail-found-mail").apply { isDaemon = true } }

    class Shown(val query: String, val people: List<Pair<String, String?>>, val mails: List<Mail>, val count: Int, val asking: Boolean, val partly: Boolean) {
        val at: Map<String, Int> by lazy { mails.withIndex().associate { it.value.key to it.index } }
    }

    private val nothing = Shown("", emptyList(), emptyList(), 0, asking = false, partly = false)
    internal val changed = MutableLiveData(nothing)
    @Volatile internal var shown = nothing; private set
    @Volatile internal var query = ""; private set
    /** True while a found mail is being opened: the search box closes for it, and that ends no search. */
    internal var opening = false; private set
    /** Where the panel's list stood. */
    internal var place = 0 to 0

    @Volatile private var find: EumailFind? = null
    private var local: List<Mail> = emptyList()
    private var inTexts: List<Mail> = emptyList()
    /** The words the phone's own people were last asked for. */
    @Volatile private var known = ""
    private var startedAt = 0L
    private var people: List<Pair<String, String?>> = emptyList()
    private var waiting = false
    private var drawing = false
    private var listed = false
    /** Mails opened from here, which are then on the phone; those of them deleted or moved since are left out. */
    private val opened = ConcurrentHashMap.newKeySet<String>()
    private val gone = ConcurrentHashMap.newKeySet<String>()
    private val nowRead = ConcurrentHashMap.newKeySet<String>()

    private val ask = Runnable { askServers() }
    /** How long it takes, step by step (§29); null while nothing is searched for. */
    private var times: EumailTimes.Run? = null
    private var saidHere = false
    private var saidFirst = false

    fun start(words: String) {
        val q = words.trim()
        if (q == query) return
        end()
        query = q
        if (q.isEmpty()) return
        waiting = q.length >= ASK_FROM
        startedAt = System.currentTimeMillis()
        // (the servers wait for nothing on the phone: askServers)
        if (waiting) main.postDelayed(ask, PAUSE_MS)
        val t = EumailTimes.begin("Search: " + (if (EumailQuestion(q).isAddress) "a whole address" else "${q.split(' ').count { it.isNotEmpty() }} words, ${q.length} letters"))
        times = t; saidHere = false; saidFirst = false
        here.execute {
            if (q != query) return@execute
            t.say("looking on the phone begins")
            runCatching { EumailTimes.on(t, "phone") { lookHere(q) } }.onFailure { Log.w(it, "eumail: search on the phone") }
            known = q
            publish(q)
        }
    }

    fun end() {
        main.removeCallbacks(ask)
        if (find == null) EumailTimes.forget(times)
        find?.stop(); find = null; times = null
        query = ""; waiting = false; listed = false; place = 0 to 0
        here.execute { inTexts = emptyList(); if (query.isEmpty()) { local = emptyList(); people = emptyList() } }
        opened.clear(); gone.clear(); nowRead.clear(); EumailKept.clear()
        show(nothing)
    }

    /** Looked at again: what could not be asked is asked now, and mails deleted or moved from their own page are left out. */
    fun seen() {
        if (query.isEmpty()) return
        find?.again()
        val q = query
        here.execute { runCatching { lookAtOpened() }; publish(q) }
    }

    fun readMore() { find?.readMore() }

    private fun lookHere(q: String) {
        val book = EumailPeople.book(20_000L) { if (q == query) here.execute { runCatching { lookHere(q) }; publish(q) } } // (mail that came in since is read, and looked at again)
        EumailTimes.step("its mails are at hand, ${book.mails.size}")
        val asked = EumailPeopleCore.words(q)
        val all = book.people.find(q, most = 12)
        // the addresses that go by the words, also in mails where the name is written otherwise
        val known = all.filter { (a, n) -> asked.isNotEmpty() && asked.all { w -> (EumailPeopleCore.words(n.orEmpty()) + EumailPeopleCore.words(a)).any { it.startsWith(w) } } }.map { it.first }
        people = all.take(PEOPLE)
        local = EumailSearchCore.here(q, book.mails, if (EumailQuestion(q).isAddress) setOf(q.lowercase()) else known.toSet())
        addresses = known.take(PEOPLE)
    }
    private var addresses: List<String> = emptyList()

    private fun askServers() {
        val q = query
        if (q.isEmpty() || find != null) return
        // the addresses a name is known by belong to the question; they are not waited for longer than this
        if (known != q && System.currentTimeMillis() - startedAt < KNOWN_MS) { main.postDelayed(ask, 100); return }
        val t = times
        if (q.length > 2) texts.execute {
            if (q != query) return@execute
            val got = EumailTimes.on(t, "phone") { runCatching { EumailTimes.timed("texts looked through", { l: List<Mail> -> ", ${l.size} found" }) { EumailPeople.withText(q) } } }.getOrDefault(emptyList())
            here.execute { if (q == query && got.isNotEmpty()) { inTexts = got; publish(q) } }
        }
        val sources = runCatching { EumailPeople.accounts() }.getOrNull().orEmpty().map { a ->
            EumailFind.Source(a.uuid, { EumailPeople.foldersToSearch(a) }, { DI.get(BackendManager::class.java).getBackend(a.uuid) })
        }
        times?.say("${sources.size} accounts' servers are asked")
        find = EumailFind(EumailQuestion(q, if (known == q) addresses else emptyList()), sources, times) { draw(q) }.also { it.start() }
        waiting = false
        draw(q)
    }

    /** Pieces come quickly after one another: the list is put together a few times a second at most. */
    private fun draw(q: String) = main.post {
        if (drawing || q != query) return@post
        drawing = true
        main.postDelayed({ drawing = false; here.execute { publish(q) } }, DRAW_MS)
    }.let { }

    private fun publish(q: String) {
        if (q != query) return
        val f = find
        val mine = if (inTexts.isEmpty()) local else (local + inTexts).distinctBy { it.key }
        val more = f?.more(mine.mapTo(HashSet()) { it.key }) ?: 0
        val from = f?.wholeFrom ?: 0L // (the list goes on from there as it is scrolled)
        val all = EumailSearchCore.together(mine, f?.found.orEmpty()).filter { it.key !in gone }.map { if (!it.read && it.key in nowRead) it.asRead() else it }
        val next = Shown(q, people, all.filter { it.at >= from }, all.size + more, waiting || f?.asking == true, f?.partly == true)
        main.post { if (q == query) { show(next); if (listed) tellLists() } }
    }

    private fun show(next: Shown) {
        shown = next
        changed.value = next
        val t = times ?: return
        if (!saidHere) { saidHere = true; t.say("on screen: ${next.mails.size} mails that are on the phone") }
        if (!saidFirst && next.mails.any { !it.here }) { saidFirst = true; t.say("on screen: the first mails from a server, ${next.count} counted so far") }
    }

    private fun tellLists() {
        val accounts = EumailPeople.accounts()
        here.execute { for (a in accounts) DI.get(MessageListRepository::class.java).notifyMessageListChanged(a.uuid) }
    }

    // ---- a found mail --------------------------------------------------------------------------------

    /** Opened over the list it was found in, which stays as it is beneath. */
    internal fun open(activity: AppCompatActivity, mail: Mail) {
        opening = true
        try { (activity as MessageListFragmentListener).openMessage(MessageReference(mail.account, mail.folder, mail.uid)) } finally { opening = false }
    }

    private const val PAGES = "eumail_found_pages"

    /** A found mail's pages are the found list. False: the mail was opened from a folder, and its pages are that folder's. */
    @JvmStatic
    fun pages(pager: Fragment, now: () -> MessageReference, pages: (List<MessageListItem>) -> Unit): Boolean {
        if (opening) pager.arguments?.putBoolean(PAGES, true)
        if (pager.arguments?.getBoolean(PAGES) != true || shown.mails.isEmpty()) return false
        val accounts = accounts()
        var given: List<Mail>? = null
        changed.observe(pager) { s ->
            // while the servers still answer the pages stay as they are: a swipe is not stopped half way
            if (s.mails === given || (given != null && s.asking)) return@observe
            val items = s.mails.mapNotNull { item(it, accounts) }
            if (items.none { it.messageReference == now() }) return@observe
            given = s.mails
            pages(items)
        }
        return true
    }

    private val fetching = ConcurrentHashMap<String, Any>()

    /** Called before a mail is read from the phone (LocalMessageLoader): a found mail that is not on it is fetched first, and its neighbours after it. */
    @JvmStatic
    fun bring(ref: MessageReference) {
        val s = shown
        val at = s.at[EumailSearchCore.key(ref.accountUuid, ref.folderId, ref.uid)] ?: return
        val m = s.mails[at]
        val t = EumailTimes.begin("Found mail opened: ${m.size / 1024} KB")
        reading = t
        EumailFind.tapped.incrementAndGet()
        try { EumailTimes.on(t, "") { bring(m) } } finally { EumailFind.tapped.decrementAndGet() }
        t.say("it is on the phone")
        nowRead += s.mails[at].key
        for (next in listOfNotNull(s.mails.getOrNull(at + 1), s.mails.getOrNull(at - 1))) ahead.execute { bring(next, ifSmall = true) }
        if (at > s.mails.size - 10) readMore()
    }

    @Volatile private var reading: EumailTimes.Run? = null

    /** A mail's text was just put on screen. */
    fun textShown() { reading?.say("its text is on screen"); reading = null }

    private fun bring(m: Mail, ifSmall: Boolean = false) {
        if (m.key in gone || (ifSmall && m.size !in 1..WHOLE)) return
        synchronized(fetching.getOrPut(m.key) { Any() }) {
            try {
                val store = DI.get(MessageStoreManager::class.java).getMessageStore(m.account)
                DI.get(BackendManager::class.java).getBackend(m.account).eumailHold(store.getFolderServerId(m.folder) ?: return, listOf(m.uid))
                if (store.isMessagePresent(m.folder, m.uid)) EumailTimes.step("it was on the phone") else {
                    val server = store.getFolderServerId(m.folder) ?: return
                    val backend = DI.get(BackendManager::class.java).getBackend(m.account)
                    fun get() = if (m.size in 1..WHOLE) backend.eumailWhole(server, m.uid) else backend.downloadMessageStructure(server, m.uid)
                    EumailTimes.timed("fetched") { runCatching { get() }.getOrElse { EumailTimes.step("the line broke: once more"); get() } } // a line can break once
                }
                opened += m.key
            } catch (e: Exception) {
                Log.w(e, "eumail: a found mail could not be fetched")
            }
        }
    }

    /** The mail shown was deleted, archived or moved: it leaves the list. */
    @JvmStatic
    fun took(ref: MessageReference?) {
        val key = ref?.let { EumailSearchCore.key(it.accountUuid, it.folderId, it.uid) } ?: return
        if (key !in shown.at) return
        gone += key; opened += key
        val q = query
        here.execute { publish(q) }
    }

    /** Which of the opened mails are on the phone no more (deleted, moved), or again (that was undone). */
    private fun lookAtOpened() {
        val asked = opened.toList()
        val present = HashSet<String>()
        for ((account, keys) in asked.groupBy { it.substringBefore('|') }) {
            val there = HashSet<String>()
            rows(account, keys.map { it.substringAfter('|') }) { selection ->
                DI.get(MessageListRepository::class.java).getMessages(account, selection, emptyArray(), "messages.date DESC", MessageMapper { m ->
                    EumailSearchCore.key(account, m.folderId, m.messageServerId).also { there += it; if (m.isRead) nowRead += it else nowRead -= it }
                })
            }
            present += there
        }
        for (key in asked) if (key in present) gone -= key else gone += key
    }

    /** [folder|number] as the phone's own list is asked for them, a few hundred at a time. */
    private fun <T> rows(account: String, keys: List<String>, ask: (String) -> List<T>): List<T> = keys
        .map { it.substringBefore('|').toLong() to it.substringAfter('|') }.filter { (_, uid) -> uid.isNotEmpty() && uid.all { c -> c.isLetterOrDigit() || c in "-_:." } }
        .groupBy { it.first }.flatMap { (folder, of) -> of.chunked(400).flatMap { part -> ask("messages.folder_id = $folder AND messages.uid IN (${part.joinToString(",") { "'${it.second}'" }})") } }

    // ---- as a list -----------------------------------------------------------------------------------

    /** Every mail found, of every account, on Thunderbird's own list screen: for selecting, moving, deleting. */
    internal fun openAsList(context: Context) {
        val search = LocalMessageSearch().apply { id = LIST + query; isManualSearch = true }
        context.startActivity(MessageHomeActivity.intentDisplaySearch(context, search, noThreading = true, newTask = false, clearTop = false).setClass(context, MessageSearchActivity::class.java))
        listed = true
        keepHeaders()
    }

    /** [account]'s part of the list when the list is ours, else null. [onPhone]: Thunderbird's own rows for a selection. */
    @JvmStatic
    fun listItems(search: LocalMessageSearch, account: LegacyAccount, onPhone: (String) -> List<MessageListItem>): List<MessageListItem>? {
        if (!search.id.startsWith(LIST)) return null
        val q = search.id.removePrefix(LIST)
        // eumail was ended by Android in between: the same search once more
        if (q != query) { if (query.isEmpty()) main.post { if (query.isEmpty()) { start(q); listed = true } }; return emptyList() }
        val mails = shown.mails.filter { it.account == account.uuid }
        val real = rows(account.uuid, mails.map { it.key.substringAfter('|') }, onPhone)
        val there = real.mapTo(HashSet()) { EumailSearchCore.key(account.uuid, it.folderId, it.messageUid) }
        opened += there
        val accounts = mapOf(account.uuid to account)
        return real + mails.filter { it.key !in there && it.key !in opened }.mapNotNull { item(it, accounts) }
    }

    /** The headers of the mails that are only on the servers are put on the phone, so that the list can move and delete them. */
    private fun keepHeaders() {
        for ((where, mails) in shown.mails.filter { !it.here }.groupBy { it.account to it.folder }) ahead.execute {
            runCatching {
                val store = DI.get(MessageStoreManager::class.java).getMessageStore(where.first)
                val server = store.getFolderServerId(where.second) ?: return@execute
                val wanted = mails.map { it.uid }.filter { !store.isMessagePresent(where.second, it) }
                if (wanted.isNotEmpty()) DI.get(BackendManager::class.java).getBackend(where.first).eumailKeep(server, wanted)
            }.onFailure { Log.w(it, "eumail: found mails could not be put on the phone") }
        }
    }

    private fun accounts() = DI.get(net.thunderbird.core.android.account.LegacyAccountManager::class.java).getAccounts().associateBy { it.uuid }

    private fun item(m: Mail, accounts: Map<String, LegacyAccount>): MessageListItem? {
        val account = accounts[m.account] ?: return null
        val from = m.from.firstOrNull()?.let { Address(it.address, it.name) }
        // (a number of its own for the pager and the list; the phone's own rows count up from one, these down from minus two)
        val id = -2L - (m.key.fold(1125899906842597L) { h, c -> 31 * h + c.code } and Long.MAX_VALUE ushr 2)
        return MessageListItem(
            account = account, subject = m.subject, threadCount = 0, messageDate = m.at, internalDate = m.at,
            displayName = DI.get(MessageHelper::class.java).getSenderDisplayName(from), displayAddress = from, displayMessageDateTime = "",
            previewText = m.text, isMessageEncrypted = false, isRead = m.read, isStarred = false, isAnswered = false, isForwarded = false,
            hasAttachments = false, uniqueId = id, folderId = m.folder, messageUid = m.uid, databaseId = id, threadRoot = id, contactColor = -1,
        )
    }
}

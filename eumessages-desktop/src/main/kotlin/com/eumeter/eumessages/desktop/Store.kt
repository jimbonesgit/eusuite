package com.eumeter.eumessages.desktop

import com.eumeter.common.Reactions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.util.Properties
import kotlin.math.abs

// The same shapes the phone keeps (eumessages/…/Store.kt), so a conversation
// is one thing on both. Here "pkg" names the SERVICE a message came through
// (the phone's own app ids where there is one: Signal on the computer and
// Signal on the phone are the same source).

/** One conversation in one source. */
data class Conv(
    val id: Long, val pkg: String, val key: String, val title: String, val group: Boolean,
    val lastTime: Long, val lastText: String, val lastSender: String, val lastOut: Boolean,
    val unread: Int, val pinned: Boolean, val archived: Boolean,
    /** What the person had typed and not sent. Typed text is never dropped. */
    val draft: String,
    /** The other side's number ("+4912…"), when the person gave it; "" otherwise. */
    val addr: String,
    val context: String, val space: String,
    /** The conversation's own colour (#RRGGBB); "" = the theme's. */
    val color: String,
    /**
     * 0 = as everything does, 1 = quiet (messages arrive, nothing is raised),
     * 2 = always through (notified even while notifications show only in
     * eumeter's bell: the phone's same setting, NotifBell.Through).
     */
    val notify: Int,
    val remindAt: Long, val remindNote: String,
) { val quiet get() = notify == 1; val through get() = notify == 2 }

/** A conversation as the inbox lists it; [snippet] = the message a search matched, when it was not the name. */
data class Hit(val conv: Conv, val snippet: String?)

/** [react] = an app's line telling of a reaction (com.eumeter.common.Reactions): its emoji; [reactTo] = the message it is about, when known (shown as a chip there). */
data class Msg(
    val id: Long, val sender: String, val text: String, val time: Long, val out: Boolean, val media: String?, val star: Boolean = false,
    val react: String? = null, val reactTo: Long? = null,
)

/** A source messages have come from; [included] off = eumessages ignores it from now on. */
data class Source(val pkg: String, val included: Boolean, val lastTime: Long, val hiddenAt: Long)

/** One message as read out of a notification. */
data class Incoming(val sender: String, val text: String, val time: Long, val out: Boolean, val media: String? = null)

/** What one notification says: which conversation, and the messages it carries. */
data class Parsed(val key: String, val title: String, val group: Boolean, val styled: Boolean, val messages: List<Incoming>, val addr: String = "", val context: String = "", val raw: String = "")

/** What landing a notification did: the conversation, and how many of its messages were new and not the person's own. */
data class Landed(val conv: Long, val fresh: Int)

/**
 * EVERYTHING eumessages KEEPS ON THIS COMPUTER: a private SQLite file under
 * the person's own data folder, sent nowhere (the program opens no network
 * connection). The tables are the phone's, column for column.
 */
class Store(val home: File) {

    val mediaDir = File(home, "media").apply { mkdirs() }
    /** One face per conversation, as its program showed it: <conversation id>.png */
    val avatarDir = File(home, "avatars").apply { mkdirs() }
    fun avatarFile(conv: Long) = File(avatarDir, "$conv.png")

    private val db: Connection = DriverManager.getConnection("jdbc:sqlite:" + File(home, "messages.db").absolutePath)
    private val prefsFile = File(home, "prefs.properties")
    private val prefs = Properties().apply { if (prefsFile.exists()) prefsFile.inputStream().use { load(it) } }

    private val _version = MutableStateFlow(0)
    /** Ticks whenever anything a screen shows may have changed. */
    val version: StateFlow<Int> = _version
    fun bump() { _version.value++ }

    /** The conversation on screen right now: what arrives there is already seen. */
    @Volatile var openConv: Long = -1
    /** Told whenever a conversation becomes read, by whatever route (its own notification then goes). */
    @Volatile var onRead: ((Long) -> Unit)? = null

    init {
        home.mkdirs()
        runCatching { java.nio.file.Files.setPosixFilePermissions(home.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")) }
        x("CREATE TABLE IF NOT EXISTS conv(id INTEGER PRIMARY KEY, pkg TEXT NOT NULL, key TEXT NOT NULL, title TEXT NOT NULL, " +
            "grp INTEGER NOT NULL DEFAULT 0, last_time INTEGER NOT NULL DEFAULT 0, last_text TEXT NOT NULL DEFAULT '', " +
            "last_sender TEXT NOT NULL DEFAULT '', last_out INTEGER NOT NULL DEFAULT 0, unread INTEGER NOT NULL DEFAULT 0, " +
            "pinned INTEGER NOT NULL DEFAULT 0, archived INTEGER NOT NULL DEFAULT 0, draft TEXT NOT NULL DEFAULT '', addr TEXT NOT NULL DEFAULT '', context TEXT NOT NULL DEFAULT '', space TEXT NOT NULL DEFAULT '', raw TEXT NOT NULL DEFAULT '', " +
            "color TEXT NOT NULL DEFAULT '', notify INTEGER NOT NULL DEFAULT 0, remind_at INTEGER NOT NULL DEFAULT 0, remind_note TEXT NOT NULL DEFAULT '', UNIQUE(pkg, key))")
        x("CREATE TABLE IF NOT EXISTS msg(id INTEGER PRIMARY KEY, conv INTEGER NOT NULL, sender TEXT NOT NULL, text TEXT NOT NULL, " +
            "time INTEGER NOT NULL, out INTEGER NOT NULL DEFAULT 0, media TEXT, star INTEGER NOT NULL DEFAULT 0, react TEXT, react_to INTEGER)")
        x("CREATE INDEX IF NOT EXISTS msg_conv_time ON msg(conv, time)")
        x("CREATE TABLE IF NOT EXISTS grid(id INTEGER PRIMARY KEY, pos INTEGER NOT NULL, kind TEXT NOT NULL, ref TEXT NOT NULL, size INTEGER NOT NULL DEFAULT 1, UNIQUE(kind, ref))")
        x("CREATE TABLE IF NOT EXISTS outbox(id INTEGER PRIMARY KEY, conv INTEGER NOT NULL, text TEXT NOT NULL, due INTEGER NOT NULL, waiting INTEGER NOT NULL DEFAULT 0)")
        x("CREATE TABLE IF NOT EXISTS source(pkg TEXT PRIMARY KEY, included INTEGER NOT NULL DEFAULT 1, hidden INTEGER NOT NULL DEFAULT 0)")
        // 7: reaction lines kept as they came, marked with their emoji and the message they are about (the phone's v8);
        // a store from before has its lines read the same way, once.
        val cols = q("PRAGMA table_info(msg)") { buildSet { while (it.next()) add(it.getString("name")) } }
        if ("react" !in cols) {
            x("ALTER TABLE msg ADD COLUMN react TEXT"); x("ALTER TABLE msg ADD COLUMN react_to INTEGER")
            placeAllReactions()
        }
        x("PRAGMA user_version=7")
    }

    /** Every conversation's reaction lines, read and placed (the upgrade to 7). */
    private fun placeAllReactions() {
        val convs = q("SELECT DISTINCT conv FROM msg") { buildList { while (it.next()) add(it.getLong(1)) } }
        tx {
            for (conv in convs) {
                val rows = q("SELECT id, text, out, time, media FROM msg WHERE conv=? ORDER BY time, id", conv) {
                    buildList { while (it.next()) add(Reactions.Row(it.getLong(1), it.getString(2), it.getInt(3) != 0, it.getLong(4), it.getString(5) != null)) }
                }
                for ((row, placed) in Reactions.resolveAll(rows)) x("UPDATE msg SET react=?, react_to=? WHERE id=?", placed.first, placed.second, row)
            }
        }
    }

    /** A line just written down that tells of a reaction: marked with its emoji and the message it is about. Its words stay as they came. */
    private fun placeReaction(conv: Long, row: Long, m: Incoming) {
        val r = Reactions.detect(m.text) ?: return
        val earlier = q("SELECT id, text, out, time, media FROM msg WHERE conv=? AND react IS NULL AND id!=? ORDER BY time DESC, id DESC LIMIT 400", conv, row) {
            buildList { while (it.next()) add(Reactions.Row(it.getLong(1), it.getString(2), it.getInt(3) != 0, it.getLong(4), it.getString(5) != null)) }
        }.asReversed()
        x("UPDATE msg SET react=?, react_to=? WHERE id=?", r.emoji, Reactions.target(r, m.out, m.time, earlier), row)
    }

    // ── plumbing ────────────────────────────────────────────────────────────

    @Synchronized private fun x(sql: String, vararg args: Any?): Long {
        db.prepareStatement(sql).use { st ->
            args.forEachIndexed { i, a -> st.setObject(i + 1, if (a is Boolean) (if (a) 1 else 0) else a) }
            st.executeUpdate()
        }
        return db.createStatement().use { s -> s.executeQuery("SELECT last_insert_rowid()").use { it.next(); it.getLong(1) } }
    }

    @Synchronized private fun <T> q(sql: String, vararg args: Any?, read: (ResultSet) -> T): T =
        db.prepareStatement(sql).use { st ->
            args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
            st.executeQuery().use(read)
        }

    private fun long(sql: String, vararg args: Any?, none: Long = -1): Long = q(sql, *args) { if (it.next()) it.getLong(1) else none }

    @Synchronized private fun <T> tx(block: () -> T): T {
        db.autoCommit = false
        try { val r = block(); db.commit(); return r } catch (t: Throwable) { db.rollback(); throw t } finally { db.autoCommit = true }
    }

    // ── choices ─────────────────────────────────────────────────────────────

    @Synchronized fun pref(key: String, default: String = ""): String = prefs.getProperty(key, default)
    @Synchronized fun setPref(key: String, value: String) {
        prefs.setProperty(key, value)
        val tmp = File(home, "prefs.properties.tmp")
        tmp.outputStream().use { prefs.store(it, null) }
        tmp.renameTo(prefsFile)
        bump()
    }

    /** eumessages raises its own notification for each new message (one place, one look, one click into the thread). */
    var deliver: Boolean get() = pref("deliver") == "1"; set(v) = setPref("deliver", if (v) "1" else "0")
    /** …and takes the program's own notification down once it has been read in, so a message shows once, not twice. */
    var takeOver: Boolean get() = pref("takeOver") == "1"; set(v) = setPref("takeOver", if (v) "1" else "0")
    /** Closing the window leaves eumessages listening. */
    var stayListening: Boolean get() = pref("stay", "1") == "1"; set(v) = setPref("stay", if (v) "1" else "0")

    /** The program a source's messages last came from (its executable), for bringing its window forward. */
    fun exeOf(pkg: String): String = pref("exe.$pkg")
    fun noteExe(pkg: String, exe: String) { if (exe.isNotBlank() && exeOf(pkg) != exe) setPref("exe.$pkg", exe) }

    // ── writing ─────────────────────────────────────────────────────────────

    /** Lands what a notification carried. */
    /**
     * [twin] = this message may already be here under another clock (heard
     * from a desktop notification, now told again by the phone): the same
     * words from the same side within three minutes are then one message.
     */
    fun ingest(pkg: String, p: Parsed, twin: Boolean = false): Landed {
        var changed = false
        var fresh = 0
        val id = tx {
            x("INSERT OR IGNORE INTO source(pkg, included) VALUES(?, 1)", pkg)
            var id = long("SELECT id FROM conv WHERE pkg=? AND key=?", pkg, p.key)
            if (id < 0 && !p.key.startsWith("t:")) {
                id = long("SELECT id FROM conv WHERE pkg=? AND key=?", pkg, "t:" + p.title)
                if (id >= 0) x("UPDATE conv SET key=? WHERE id=?", p.key, id)
            }
            // heard by name only (a desktop notification) while the conversation is known by its real id (from the phone)
            if (id < 0 && p.key.startsWith("t:")) id = long("SELECT id FROM conv WHERE pkg=? AND title=? ORDER BY last_time DESC LIMIT 1", pkg, p.title)
            if (id < 0) {
                id = x("INSERT INTO conv(pkg, key, title, grp) VALUES(?, ?, ?, ?)", pkg, p.key, p.title, p.group)
                changed = true
            }
            var newest: Incoming? = null
            for (m in p.messages.sortedBy { it.time }) {
                if (long("SELECT 1 FROM msg WHERE conv=? AND time=? AND sender=? AND text=? LIMIT 1", id, m.time, m.sender, m.text) >= 0) continue
                if (m.out && sentFromHere(id, m)) continue
                if (!p.styled && sameAsLatest(id, m)) continue
                if (twin && long("SELECT 1 FROM msg WHERE conv=? AND out=? AND text=? AND ABS(time-?)<180000 LIMIT 1", id, if (m.out) 1 else 0, m.text, m.time) >= 0) continue
                val row = x("INSERT INTO msg(conv, sender, text, time, out, media) VALUES(?, ?, ?, ?, ?, ?)", id, m.sender, m.text, m.time, m.out, m.media)
                placeReaction(id, row, m)
                changed = true
                if (!m.out) fresh++
                if (newest == null || m.time >= newest.time) newest = m
            }
            if (p.title.isNotBlank()) x("UPDATE conv SET title=? WHERE id=?", p.title, id)
            if (p.group) x("UPDATE conv SET grp=1 WHERE id=?", id)
            if (p.addr.isNotBlank()) x("UPDATE conv SET addr=? WHERE id=? AND addr=''", p.addr, id)
            if (p.context.isNotBlank()) x("UPDATE conv SET context=? WHERE id=?", p.context, id)
            if (p.raw.isNotBlank()) x("UPDATE conv SET raw=? WHERE id=?", p.raw, id)
            val lastTime = long("SELECT last_time FROM conv WHERE id=?", id, none = 0)
            newest?.let { n ->
                if (n.time >= lastTime) x("UPDATE conv SET last_time=?, last_text=?, last_sender=?, last_out=? WHERE id=?", n.time, n.text, n.sender, n.out, id)
            }
            if (fresh > 0) {
                // a quiet conversation takes its messages in without raising anything; news brings any other back out of the archive
                val quiet = long("SELECT notify FROM conv WHERE id=?", id, none = 0) == 1L
                if (quiet) fresh = 0
                else if (id == openConv) x("UPDATE conv SET archived=0 WHERE id=?", id)
                else x("UPDATE conv SET unread=unread+?, archived=0 WHERE id=?", fresh, id)
            }
            id
        }
        if (changed) bump()
        return Landed(id, if (id == openConv) 0 else fresh)
    }

    /** A message written here comes back in the program's own notification moments later: the same message. */
    private fun sentFromHere(conv: Long, m: Incoming): Boolean =
        q("SELECT time FROM msg WHERE conv=? AND out=1 AND text=? ORDER BY time DESC LIMIT 1", conv, m.text) { it.next() && abs(it.getLong(1) - m.time) < 5 * 60_000 }

    private fun sameAsLatest(conv: Long, m: Incoming): Boolean =
        q("SELECT sender, text FROM msg WHERE conv=? ORDER BY time DESC, id DESC LIMIT 1", conv) { it.next() && it.getString(1) == m.sender && it.getString(2) == m.text }

    /** A message written in eumessages and handed to its program, written down at once. */
    fun addOutgoing(conv: Long, text: String, time: Long): Long {
        val row = tx {
            val row = x("INSERT INTO msg(conv, sender, text, time, out) VALUES(?, '', ?, ?, 1)", conv, text, time)
            x("UPDATE conv SET last_time=?, last_text=?, last_sender='', last_out=1, unread=0, draft='', remind_at=0, remind_note='' WHERE id=?", time, text, conv)
            row
        }
        onRead?.invoke(conv)
        bump()
        return row
    }

    /** A message that turned out not to have gone: taken back out, its words returned to the box. */
    fun unsend(conv: Long, row: Long, text: String) {
        tx {
            x("DELETE FROM msg WHERE id=?", row)
            x("UPDATE conv SET draft=? WHERE id=? AND draft=''", text, conv)
            q("SELECT text, time, sender, out FROM msg WHERE conv=? ORDER BY time DESC, id DESC LIMIT 1", conv) {
                if (it.next()) it.getString(1) to Triple(it.getLong(2), it.getString(3), it.getInt(4)) else null
            }?.let { (t, r) -> x("UPDATE conv SET last_text=?, last_time=?, last_sender=?, last_out=? WHERE id=?", t, r.first, r.second, r.third, conv) }
        }
        bump()
    }

    fun convByKey(pkg: String, key: String): Conv? = q("SELECT $convCols FROM conv WHERE pkg=? AND key=?", pkg, key) { if (it.next()) conv(it) else null }

    /** The conversations a held Mark all read keeps read here (set by DeskHeldRead). */
    @Volatile var heldConvs: () -> Set<Long> = { emptySet() }

    /** How things stand on the phone: its unread counts replace this computer's for the sources it carries. */
    fun setUnread(pkgs: Set<String>, counts: Map<Pair<String, String>, Int>) {
        if (pkgs.isEmpty()) return
        val now = q("SELECT id, pkg, key, unread FROM conv") { buildList { while (it.next()) add(Triple(it.getLong(1), it.getString(2) to it.getString(3), it.getInt(4))) } }
        var changed = false
        val read = ArrayList<Long>()
        // a Mark all read waiting for its Undo (DeskHeldRead) hasn't told the phone yet: the phone's old count must not undo it
        val held = heldConvs()
        tx { for ((id, k, unread) in now) if (k.first in pkgs && id != openConv && id !in held) { val n = counts[k] ?: 0; if (n != unread) { x("UPDATE conv SET unread=? WHERE id=?", n, id); changed = true; if (n == 0) read += id } } }
        // read on the phone (or wherever the phone learnt it was read): what this computer still shows for it goes too
        for (id in read) onRead?.invoke(id)
        if (changed) bump()
    }

    /** A program posted a message with its content withheld: remembered so the inbox can say so. */
    fun noteHidden(pkg: String, time: Long) {
        x("INSERT OR IGNORE INTO source(pkg, included) VALUES(?, 1)", pkg)
        x("UPDATE source SET hidden=? WHERE pkg=?", time, pkg)
        bump()
    }

    private fun set(conv: Long, column: String, value: Any) { x("UPDATE conv SET $column=? WHERE id=?", value, conv); bump() }
    fun markRead(conv: Long) { set(conv, "unread", 0); onRead?.invoke(conv) }
    fun markUnread(conv: Long) = set(conv, "unread", 1)
    fun setPinned(conv: Long, on: Boolean) = set(conv, "pinned", on)
    fun setArchived(conv: Long, on: Boolean) = set(conv, "archived", on)
    fun setGroup(conv: Long, on: Boolean) = set(conv, "grp", on)
    fun setAddr(conv: Long, addr: String) = set(conv, "addr", addr.trim())
    fun setColor(conv: Long, hex: String) = set(conv, "color", hex)
    /** Told whenever the person sets a conversation's notifications here (the linked phone hears of it: [Link]). */
    @Volatile var onNotify: ((Long, Int) -> Unit)? = null
    fun setNotify(conv: Long, state: Int) { set(conv, "notify", state); onNotify?.invoke(conv, state) }

    /**
     * The conversations set "always through", as eumeter's bell matches a
     * notification ([com.eumeter.common.NotifBell.Through.id]): by key, and
     * by "t:" + name, so a conversation the phone carries (keyed by its
     * shortcut there) is still known when the computer's own program names it.
     */
    fun throughIds(): Set<String> = q("SELECT pkg, key, title FROM conv WHERE notify=2") {
        buildSet {
            while (it.next()) {
                val pkg = it.getString(1)
                add(com.eumeter.common.NotifBell.Through.id(pkg, it.getString(2)))
                it.getString(3).takeIf { t -> t.isNotBlank() }?.let { t -> add(com.eumeter.common.NotifBell.Through.id(pkg, "t:$t")) }
            }
        }
    }

    /**
     * The phone's notification settings for the conversations it carries
     * ([Link]): [states] = what it holds now (only conversations not "as
     * usual"), [before] = what it held last time, so a conversation turned
     * back to "as usual" there is turned back here too. A conversation this
     * computer alone keeps is never touched; [skip] = changes made here the
     * phone has not heard of yet.
     */
    fun setNotifyFromPhone(states: Map<Pair<String, String>, Int>, before: Set<Pair<String, String>>, skip: Set<Pair<String, String>>) {
        var changed = false
        tx {
            for (k in states.keys + before) {
                if (k in skip) continue
                val want = states[k] ?: 0
                val row = q("SELECT id, notify FROM conv WHERE pkg=? AND key=?", k.first, k.second) { if (it.next()) it.getLong(1) to it.getInt(2) else null } ?: continue
                if (row.second != want) { x("UPDATE conv SET notify=? WHERE id=?", want, row.first); changed = true }
            }
        }
        if (changed) bump()
    }
    fun setStar(msg: Long, on: Boolean) { x("UPDATE msg SET star=? WHERE id=?", on, msg); bump() }
    /** Kept as it is typed; quiet (no screen is told) so typing never re-reads the thread. */
    fun setDraft(conv: Long, text: String) { x("UPDATE conv SET draft=? WHERE id=?", text, conv) }

    /** What the conversation's latest notification carried, field by field — for seeing how a program describes itself. */
    fun raw(conv: Long): String = q("SELECT raw FROM conv WHERE id=?", conv) { if (it.next()) it.getString(1) else "" }

    fun deleteConv(conv: Long) {
        q("SELECT media FROM msg WHERE conv=? AND media IS NOT NULL", conv) { while (it.next()) File(mediaDir, it.getString(1)).delete() }
        avatarFile(conv).delete()
        tx {
            x("DELETE FROM grid WHERE kind='conv' AND ref=?", conv.toString()); x("DELETE FROM outbox WHERE conv=?", conv)
            x("DELETE FROM msg WHERE conv=?", conv); x("DELETE FROM conv WHERE id=?", conv)
        }
        bump()
    }

    fun deleteAll() {
        tx { x("DELETE FROM msg"); x("DELETE FROM conv"); x("DELETE FROM grid"); x("DELETE FROM outbox") }
        mediaDir.listFiles()?.forEach { it.delete() }; avatarDir.listFiles()?.forEach { it.delete() }
        bump()
    }

    fun setIncluded(pkg: String, on: Boolean) {
        x("INSERT OR IGNORE INTO source(pkg, included) VALUES(?, 1)", pkg)
        x("UPDATE source SET included=? WHERE pkg=?", on, pkg)
        bump()
    }

    // ── reading ─────────────────────────────────────────────────────────────

    fun excluded(): Set<String> = q("SELECT pkg FROM source WHERE included=0") { buildSet { while (it.next()) add(it.getString(1)) } }

    private val convCols = "id, pkg, key, title, grp, last_time, last_text, last_sender, last_out, unread, pinned, archived, draft, addr, context, space, color, notify, remind_at, remind_note"
    private fun conv(c: ResultSet) = Conv(
        id = c.getLong(1), pkg = c.getString(2), key = c.getString(3), title = c.getString(4), group = c.getInt(5) != 0,
        lastTime = c.getLong(6), lastText = c.getString(7), lastSender = c.getString(8), lastOut = c.getInt(9) != 0,
        unread = c.getInt(10), pinned = c.getInt(11) != 0, archived = c.getInt(12) != 0, draft = c.getString(13), addr = c.getString(14),
        context = c.getString(15), space = c.getString(16), color = c.getString(17), notify = c.getInt(18), remindAt = c.getLong(19), remindNote = c.getString(20),
    )

    /** Pinned first, then newest first. [query] matches names and message text. */
    fun conversations(pkg: String?, query: String, archived: Boolean, unreadOnly: Boolean): List<Hit> {
        val where = StringBuilder("archived=?"); val args = mutableListOf<Any?>(if (archived) 1 else 0)
        if (pkg != null) { where.append(" AND pkg=?"); args += pkg }
        if (unreadOnly) where.append(" AND unread>0")
        // every word, in any order, in the name or a message (the phone's rule: shared/Search.kt)
        val words = com.eumeter.eumessages.Search.words(query)
        com.eumeter.eumessages.Search.convClause(words).let { (sql, a) -> where.append(sql); args.addAll(a) }
        val convs = q("SELECT $convCols FROM conv WHERE $where ORDER BY pinned DESC, last_time DESC", *args.toTypedArray()) { buildList { while (it.next()) add(conv(it)) } }
        return convs.map { cv ->
            val rest = com.eumeter.eumessages.Search.notInName(cv.title, words)
            Hit(cv, if (rest.isEmpty()) null else snippet(cv.id, rest))
        }
    }

    /** The newest message holding every word in [words]; failing that, the newest holding any. */
    private fun snippet(conv: Long, words: List<String>): String? {
        for ((sql, a) in listOf(com.eumeter.eumessages.Search.snippetAll(words), com.eumeter.eumessages.Search.snippetAny(words)))
            q("SELECT text FROM msg WHERE conv=? AND $sql ORDER BY time DESC LIMIT 1", conv, *a.toTypedArray()) { if (it.next()) it.getString(1) else null }?.let { return it }
        return null
    }

    fun unreadCount(): Int = long("SELECT COUNT(*) FROM conv WHERE unread>0 AND archived=0", none = 0).toInt()
    /** The app of each unread conversation (not archived): a side counts its own ([DeskEumail.sideUnread]). */
    fun unreadSources(): List<String> = q("SELECT pkg FROM conv WHERE unread>0 AND archived=0") { buildList { while (it.next()) add(it.getString(1)) } }
    /** Puts each conversation's unread count back as it was ([com.eumeter.eumessages.ReadSnapshot]): one transaction, one redraw. */
    fun restoreUnread(counts: Map<Long, Int>) {
        if (counts.isEmpty()) return
        tx { for ((id, n) in counts) x("UPDATE conv SET unread=? WHERE id=?", n, id) }
        bump()
    }
    fun archivedCount(): Int = long("SELECT COUNT(*) FROM conv WHERE archived=1", none = 0).toInt()
    fun conv(id: Long): Conv? = q("SELECT $convCols FROM conv WHERE id=?", id) { if (it.next()) conv(it) else null }

    /** The newest messages from the other side that are still unread — what a notification for this conversation shows. Oldest first. */
    fun unreadMessages(conv: Long, max: Int = 4): List<Msg> {
        val n = (conv(conv)?.unread ?: 0).coerceIn(1, max)
        return q("SELECT id, sender, text, time, out, media FROM msg WHERE conv=? AND out=0 ORDER BY time DESC, id DESC LIMIT $n", conv) {
            buildList { while (it.next()) add(Msg(it.getLong(1), it.getString(2), it.getString(3), it.getLong(4), false, it.getString(6))) }
        }.asReversed()
    }

    /** Oldest first. */
    fun messages(conv: Long): List<Msg> = q("SELECT id, sender, text, time, out, media, star, react, react_to FROM msg WHERE conv=? ORDER BY time, id", conv) {
        buildList {
            while (it.next()) add(Msg(
                it.getLong(1), it.getString(2), it.getString(3), it.getLong(4), it.getInt(5) != 0, it.getString(6), it.getInt(7) != 0,
                it.getString(8), it.getLong(9).takeIf { _ -> !it.wasNull() },
            ))
        }
    }

    /** Every source seen, most recently heard from first (never A–Z). */
    fun sources(): List<Source> = q("SELECT s.pkg, s.included, COALESCE((SELECT MAX(last_time) FROM conv WHERE conv.pkg=s.pkg), 0) AS t, s.hidden FROM source s ORDER BY t DESC") {
        buildList { while (it.next()) add(Source(it.getString(1), it.getInt(2) != 0, it.getLong(3), it.getLong(4))) }
    }

    /**
     * Everything kept, as a tar for eulock's sealed backups
     * (docs/EULOCK_PROTECT.md): a consistent snapshot of messages.db (VACUUM
     * INTO, SQLite's own), the pictures, faces and settings — file by file,
     * never whole in memory. Under "data/", which is what a restore puts back.
     */
    fun writeBackup(out: java.io.OutputStream) {
        val snap = File.createTempFile("eumessages-snapshot", ".db", File(home.path + ".restore").apply { mkdirs() })
        try {
            snap.delete()
            synchronized(db) { db.createStatement().use { it.execute("VACUUM INTO '" + snap.absolutePath.replace("'", "''") + "'") } }
            val tar = com.eumeter.common.TarOut(out)
            com.eumeter.common.EuTar.writeTree(home, tar, "data/", skip = { p ->
                p == "lock" || p == "show" || p.startsWith("messages.db") || p.endsWith(".tmp")
            }, replace = mapOf("messages.db" to snap))
            tar.finish()
        } finally { snap.delete() }
    }

    companion object {
        /** Where eumessages keeps its things: the person's data folder, or wherever a test points it. */
        fun defaultHome(): File = System.getProperty("eumessages.home")?.let(::File)
            ?: File((System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.local/share")), "eumessages")
    }
}

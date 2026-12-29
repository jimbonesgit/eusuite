package com.eumeter.eumessages.desktop

import com.eumeter.eumessages.WaPage
import com.eumeter.eumessages.ByApp
import com.eumeter.eumessages.Calls
import com.eumeter.eumessages.Communities
import com.eumeter.eumessages.Kinds
import com.eumeter.eumessages.Tile
import com.eumeter.eumessages.TilePlacement
import com.eumeter.eumessages.ThreadCarry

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
    /** [space] is the group's community (the shared Communities rule); false = a group the person made. */
    val community: Boolean = false,
) { val quiet get() = notify == 1; val through get() = notify == 2 }

/** A conversation as the inbox lists it; [snippet] = the message a search matched, when it was not the name. */
data class Hit(val conv: Conv, val snippet: String?)

/** [react] = an app's line telling of a reaction (com.eumeter.common.Reactions): its emoji; [reactTo] = the message it is about, when known (shown as a chip there). */
data class Msg(
    val id: Long, val sender: String, val text: String, val time: Long, val out: Boolean, val media: String?, val star: Boolean = false,
    val react: String? = null, val reactTo: Long? = null,
    /** How a message written here stands ([SendState]); [note] = why it did not go, or where it was handed. */
    val state: Int = SendState.SENT, val note: String = "",
    /** A CALL, not a message (the shared Calls rules): the call as last seen. Null = a message. */
    val call: com.eumeter.eumessages.Calls.Call? = null,
    /** WhatsApp's page's own id for it, once its page has shown it ([Store.mergePage]); [wreact] = the reactions the page drew under it ("👍 2"). */
    val wid: String? = null, val wreact: String? = null,
    /** One of the person's own: known to have arrived ([got]) / been read ([seen]) there; 0 = not known. WaPage.NO_CLOCK = known, no clock. */
    val got: Long = 0, val seen: Long = 0,
    /** Its translation as Translating wrote it; null = none. */
    val trans: String? = null,
)

/**
 * HOW A MESSAGE WRITTEN HERE STANDS, kept with its row so it is still said
 * after a restart (docs/USABILITY_2026-11-21.md U8: a hand-off was drawn as
 * sent). "Sent" is written only when a route says so — the phone's `sent`,
 * the messenger's own page reporting it went — or when the program itself
 * shows the message back.
 */
object SendState {
    /** Went (and everything that arrived, and every row from before this was kept). */
    const val SENT = 0
    /** Given to a route that will answer; drawn as "Sending…". */
    const val SENDING = 1
    /** The route said no, or never answered: "Not sent · Retry" on the bubble, with why. */
    const val FAILED = 2
    /** Handed to the other program for the person to send there: never drawn as sent. */
    const val HANDED = 3
}

/** A message taken out by Delete, whole, so Undo can put it back ([Store.restoreMsg]). */
class GoneMsg(val conv: Long, val m: Msg)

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
            "time INTEGER NOT NULL, out INTEGER NOT NULL DEFAULT 0, media TEXT, star INTEGER NOT NULL DEFAULT 0, react TEXT, react_to INTEGER, " +
            "send_state INTEGER NOT NULL DEFAULT 0, send_note TEXT NOT NULL DEFAULT '')")
        x("CREATE INDEX IF NOT EXISTS msg_conv_time ON msg(conv, time)")
        x("CREATE TABLE IF NOT EXISTS grid(id INTEGER PRIMARY KEY, pos INTEGER NOT NULL, kind TEXT NOT NULL, ref TEXT NOT NULL, size INTEGER NOT NULL DEFAULT 1, UNIQUE(kind, ref))")
        x("CREATE TABLE IF NOT EXISTS outbox(id INTEGER PRIMARY KEY, conv INTEGER NOT NULL, text TEXT NOT NULL, due INTEGER NOT NULL, waiting INTEGER NOT NULL DEFAULT 0)")
        // notifications that looked like a message and were not taken as one: how the program described them, never their text
        x("CREATE TABLE IF NOT EXISTS skipped(id INTEGER PRIMARY KEY, time INTEGER NOT NULL, pkg TEXT NOT NULL, why TEXT NOT NULL, what TEXT NOT NULL)")
        x("CREATE TABLE IF NOT EXISTS source(pkg TEXT PRIMARY KEY, included INTEGER NOT NULL DEFAULT 1, hidden INTEGER NOT NULL DEFAULT 0)")
        // 7: reaction lines kept as they came, marked with their emoji and the message they are about (the phone's v8);
        // a store from before has its lines read the same way, once.
        val cols = q("PRAGMA table_info(msg)") { buildSet { while (it.next()) add(it.getString("name")) } }
        if ("react" !in cols) {
            x("ALTER TABLE msg ADD COLUMN react TEXT"); x("ALTER TABLE msg ADD COLUMN react_to INTEGER")
            placeAllReactions()
        }
        // 8: how a message written here stands (SendState), with its row. A store from before reads as "sent": true of
        // what arrived, and all that can be said of what was written here back then.
        if ("send_state" !in cols) {
            x("ALTER TABLE msg ADD COLUMN send_state INTEGER NOT NULL DEFAULT 0"); x("ALTER TABLE msg ADD COLUMN send_note TEXT NOT NULL DEFAULT ''")
        }
        // 9: a row that is a CALL carries it (shared Calls, the phone's v13): one row per call, updated as it goes on
        if ("call" !in cols) x("ALTER TABLE msg ADD COLUMN call TEXT")
        // 10: what WhatsApp's own page showed of a message (the phone's v14/v15): its id there, its reactions, its ticks
        if ("wid" !in cols) {
            x("ALTER TABLE msg ADD COLUMN wid TEXT"); x("ALTER TABLE msg ADD COLUMN wreact TEXT")
            x("ALTER TABLE msg ADD COLUMN got INTEGER NOT NULL DEFAULT 0"); x("ALTER TABLE msg ADD COLUMN seen INTEGER NOT NULL DEFAULT 0")
        }
        // a message's translation, with it (Translating; the phone's v17)
        if ("trans" !in cols) x("ALTER TABLE msg ADD COLUMN trans TEXT")
        // 11 (the phone's v9, v10 and v16): a tile has its cell and page on the grid; a group is filed under its community
        // by eumessages (space_auto 1) or by the person (2, never refiled); what was done with a conversation on a day
        val grid = q("PRAGMA table_info(grid)") { buildSet { while (it.next()) add(it.getString("name")) } }
        if ("gcol" !in grid) {
            x("ALTER TABLE grid ADD COLUMN gcol INTEGER NOT NULL DEFAULT -1"); x("ALTER TABLE grid ADD COLUMN grow INTEGER NOT NULL DEFAULT 0")
            x("ALTER TABLE grid ADD COLUMN gcs INTEGER NOT NULL DEFAULT ${TilePlacement.SPAN}"); x("ALTER TABLE grid ADD COLUMN grs INTEGER NOT NULL DEFAULT ${TilePlacement.ROWS}")
            x("ALTER TABLE grid ADD COLUMN gpage INTEGER NOT NULL DEFAULT 0")
        }
        x(ByApp.TABLE)
        if ("space_auto" !in q("PRAGMA table_info(conv)") { buildSet { while (it.next()) add(it.getString("name")) } }) {
            x("ALTER TABLE conv ADD COLUMN space_auto INTEGER NOT NULL DEFAULT 0")
            // (a delete's leftovers from before have the old columns: nothing can be undone across a restart, resume() clears them)
            if (long("SELECT 1 FROM sqlite_master WHERE name='gone_conv'") > 0) x("ALTER TABLE gone_conv ADD COLUMN space_auto INTEGER NOT NULL DEFAULT 0")
            x("UPDATE conv SET space_auto=2 WHERE space!=''")
            fileAllCommunities()
        }
        // conversations deleted and still inside their Undo time (deleteConv); their messages wait under -id
        x("CREATE TABLE IF NOT EXISTS gone_conv AS SELECT * FROM conv WHERE 0")
        // the phone's messages carried sealed by eusync (ThreadCarry; this computer's alone, the phone has no such table):
        // per carried uid, the newest time applied and the row it landed on, so an older line never undoes a newer one
        x("CREATE TABLE IF NOT EXISTS carried(uid TEXT PRIMARY KEY, at INTEGER NOT NULL, msg INTEGER NOT NULL DEFAULT 0, gone INTEGER NOT NULL DEFAULT 0)")
        // a row taken out here, by any path, is no longer the row a carried uid landed on: msg's numbers are used again
        // (no AUTOINCREMENT), and the phone's later deletion or edit of that uid must never reach the message that took
        // the number next (fresh review 2026-12-19, docs/EUSAFE_PROTECT.md P4)
        x("CREATE INDEX IF NOT EXISTS carried_msg ON carried(msg)")
        x("CREATE TRIGGER IF NOT EXISTS carried_unlink AFTER DELETE ON msg BEGIN UPDATE carried SET msg=0 WHERE msg=OLD.id; END")
        x("PRAGMA user_version=11")
    }

    /**
     * ONCE, BY THE COPY OF eumessages THAT HOLDS THE FOLDER (never by a second start, which only asks the first
     * to show itself): what the last run left half-done is put straight.
     *  - a message still "sending" when eumessages ended is not known to have gone: it says so, with Retry;
     *  - a conversation deleted whose Undo was never pressed is gone for good.
     */
    fun resume() {
        val cut = q("SELECT DISTINCT conv FROM msg WHERE send_state=${SendState.SENDING}") { buildList { while (it.next()) add(it.getLong(1)) } }
        if (cut.isNotEmpty()) tx {
            x("UPDATE msg SET send_state=${SendState.FAILED}, send_note=? WHERE send_state=${SendState.SENDING}", CUT_SHORT)
            for (c in cut) relast(c)
        }
        for (g in q("SELECT id FROM gone_conv") { buildList { while (it.next()) add(it.getLong(1)) } }) purgeConv(g)
        settleCalls()
        q("SELECT media FROM msg WHERE conv<0 AND media IS NOT NULL") { while (it.next()) File(mediaDir, it.getString(1)).delete() }
        x("DELETE FROM msg WHERE conv<0")
        // made afresh, so it always has the conversation table's columns of this version
        x("DROP TABLE IF EXISTS gone_conv"); x("CREATE TABLE gone_conv AS SELECT * FROM conv WHERE 0")
        bump()
    }

    /** Every group held, filed under its community (the upgrade to 11). */
    private fun fileAllCommunities() {
        val held = q("SELECT id, pkg, title, context, grp FROM conv WHERE space_auto=0") { buildList { while (it.next()) add(it.getString(2) to Communities.Kept(it.getLong(1), it.getString(3), it.getString(4), it.getInt(5) != 0)) } }
        for ((pkg, of) in held.groupBy({ it.first }, { it.second }).filterKeys { !DeskEumail.isMailSource(it) })
            for ((id, community) in Communities.fileAll(of, Sources.label(pkg))) x("UPDATE conv SET space=?, space_auto=1 WHERE id=?", community, id)
    }

    /** A group filed under its community from its title or the line under it, its sisters with it; the phone's rule (Store.fileUnderCommunity there). */
    private fun fileUnderCommunity(id: Long, pkg: String, p: Parsed) {
        if (!p.group) {
            if (p.context.isNotBlank()) x("UPDATE conv SET space='', space_auto=0 WHERE pkg=? AND space_auto=1 AND space=? COLLATE NOCASE AND instr(title, space)!=1", pkg, p.context.trim())
            return
        }
        if (p.context.isBlank() && Communities.parse(p.title) == null) return
        val others = q("SELECT id, title FROM conv WHERE pkg=? AND grp=1 AND id!=?", pkg, id) { buildList { while (it.next()) add(it.getLong(1) to it.getString(2)) } }
        val alone = q("SELECT DISTINCT context FROM conv WHERE pkg=? AND grp=0 AND context!=''", pkg) { buildList { while (it.next()) add(it.getString(1)) } }
        val community = Communities.fileUnder(p.title, p.context, others.map { it.second }, alone, Sources.label(pkg), p.messages.map { it.sender }.filter { it.isNotEmpty() && it != p.context }) ?: return
        for (c in others.filter { Communities.parse(it.second)?.community == community }.map { it.first } + id) x("UPDATE conv SET space=?, space_auto=1 WHERE id=? AND space_auto=0 AND space=''", community, c)
    }

    /**
     * The communities as the phone files them ([Link]; a computer's notifications never name one): [filed] = (app, key) →
     * community, [before] = what it said last, so a group it no longer files comes out here too. Never one filed by hand here.
     */
    fun fileFromPhone(filed: Map<Pair<String, String>, String>, before: Set<Pair<String, String>>) {
        var changed = false
        tx {
            for (k in filed.keys + before) {
                val want = filed[k].orEmpty()
                val row = q("SELECT id, space, space_auto FROM conv WHERE pkg=? AND key=?", k.first, k.second) { if (it.next()) Triple(it.getLong(1), it.getString(2), it.getInt(3)) else null } ?: continue
                if (row.third != 2 && row.second != want) { x("UPDATE conv SET space=?, space_auto=? WHERE id=?", want, if (want.isEmpty()) 0 else 1, row.first); changed = true }
            }
        }
        if (changed) bump()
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
    fun setPref(key: String, value: String) { keep(key, value); bump() }
    /**
     * Kept without telling any screen: what is being typed (the search box, the New form) is written down at
     * every key so it survives a restart, and a redraw of every list per key would make typing stutter.
     */
    fun setPrefQuiet(key: String, value: String) { if (pref(key) != value) keep(key, value) }
    private fun keepQuietly(key: String, value: String) = setPrefQuiet(key, value)
    @Synchronized private fun keep(key: String, value: String) {
        prefs.setProperty(key, value)
        val tmp = File(home, "prefs.properties.tmp")
        tmp.outputStream().use { prefs.store(it, null) }
        tmp.renameTo(prefsFile)
    }

    /** eumessages raises its own notification for each new message (one place, one look, one click into the thread). */
    var deliver: Boolean get() = pref("deliver") == "1"; set(v) { setPref("deliver", if (v) "1" else "0"); onLater?.invoke() }
    /** …and takes the program's own notification down once it has been read in, so a message shows once, not twice. */
    var takeOver: Boolean get() = pref("takeOver") == "1"; set(v) = setPref("takeOver", if (v) "1" else "0")
    /**
     * Settings › Mail, "Show mail here by itself" (Jim, 2026-11-22: eumessages is for messages; mail is off until
     * asked for): mail programs' notifications ([DeskEumail.isMailSource]) taken in and listed. Off = none is
     * recorded (Bus.take, Link) and what was recorded earlier stays in the store, hidden from every list and count
     * ([mailClause]) — the phone's own rule for its switch. Never touched = off, except where the person had said
     * a browser's notifications are a mail site's (Settings › Browsers): that was setting mail up, so it stays on.
     */
    var mailAlone: Boolean
        get() {
            if (pref("mailAlone").isBlank()) keep("mailAlone", if (saidABrowserIsMail()) "1" else "0")
            return pref("mailAlone") == "1"
        }
        set(v) = setPref("mailAlone", if (v) "1" else "0")
    @Synchronized private fun saidABrowserIsMail(): Boolean =
        prefs.stringPropertyNames().any { it.startsWith("browser.") && DeskEumail.isMailSource(prefs.getProperty(it).orEmpty()) }
    /** " AND …" for a query over conv: mail programs' conversations only while mail shows here by itself. */
    private fun mailClause() = mailSet().let { mail -> (if (mailAlone) "" else " AND pkg NOT IN ($mail)") + (if (showMessages) "" else " AND pkg IN ($mail)") }
    private fun mailSet() = DeskEumail.mailSources.joinToString(",") { "'" + it.replace("'", "''") + "'" }

    /**
     * MESSAGES (Settings › Mail and messages; the phone's switch): chats and texts are recorded and shown. Off:
     * none are recorded, and nothing is filled in when it is switched back on; earlier ones are kept, hidden
     * (the same clause that hides mail hides them, so every list, count and search agrees).
     */
    var showMessages: Boolean
        get() = pref("showMessages", "1") != "0"
        set(v) { setPref("showMessages", if (v) "1" else "0"); bump() }

    /** May a message of [pkg] be recorded now? (Mail has its own switch, asked where mail is taken.) */
    fun records(pkg: String): Boolean = DeskEumail.isMailSource(pkg) || showMessages

    // ── what was passed over (the phone's page) ─────────────────────────────

    class Skipped(val time: Long, val pkg: String, val why: String, val what: String)

    /** Keeps the last forty notifications that looked like messages and were not taken as one, so the person can see how a program described them. */
    fun noteSkipped(pkg: String, why: String, what: String, now: Long = System.currentTimeMillis()) {
        val same = q("SELECT what FROM skipped WHERE pkg=? ORDER BY id DESC LIMIT 1", pkg) { it.next() && it.getString(1) == what }
        if (same) return
        x("INSERT INTO skipped(time, pkg, why, what) VALUES(?, ?, ?, ?)", now, pkg, why, what)
        x("DELETE FROM skipped WHERE id NOT IN (SELECT id FROM skipped ORDER BY id DESC LIMIT 40)")
    }
    fun skipped(): List<Skipped> = q("SELECT time, pkg, why, what FROM skipped ORDER BY id DESC") {
        buildList { while (it.next()) add(Skipped(it.getLong(1), it.getString(2), it.getString(3), it.getString(4))) }
    }

    /** A conversation opened in its own program holds that program's window here (AppFrame ProgramHold); on unless switched off. */
    var holdPrograms: Boolean
        get() = pref("holdPrograms", "1") != "0"
        set(v) { setPref("holdPrograms", if (v) "1" else "0") }

    // ── eumeter (DeskFamily.kt) ─────────────────────────────────────────────

    /** "Let eumeter record these" (Settings › What is kept › Mirror): off until switched on, as on the phone. */
    var shareWithEumeter: Boolean
        get() = pref("shareWithEumeter") == "1"
        set(v) { setPref("shareWithEumeter", if (v) "1" else "0"); bump() }

    /** The last choice of "Also in eumeter's reminders" (Answer later). */
    var laterInEumeter: Boolean
        get() = pref("later.inEumeter") == "1"
        set(v) = setPref("later.inEumeter", if (v) "1" else "0")

    /** Every message that ARRIVED in [from, to): its time and its program, nothing else (the mirror's rows, for eumeter). */
    fun arrivals(from: Long, to: Long): List<Pair<Long, String>> = arrivalRows(from).filter { it.time < to }.map { it.time to it.pkg }

    /** Closing the window leaves eumessages listening. */
    // ("stay", until 2026-12-23 "keep listening when the window is closed", is read once more by StayChoice and no longer written)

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
    fun ingest(pkg: String, p: Parsed, twin: Boolean = false, history: Boolean = false): Landed {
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
                if (m.out && sentFromHere(id, m)) { changed = true; continue }
                if (!p.styled && sameAsLatest(id, m)) continue
                if (twin && long("SELECT 1 FROM msg WHERE conv=? AND out=? AND text=? AND ABS(time-?)<180000 LIMIT 1", id, if (m.out) 1 else 0, m.text, m.time) >= 0) continue
                // WhatsApp's page wrote it down first (to the minute): that row is this message, now to the second (WaPage.twin)
                if (pageTwin(id, m)) { changed = true; continue }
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
            if ((changed || p.context.isNotBlank()) && !DeskEumail.isMailSource(pkg)) fileUnderCommunity(id, pkg, p)
            val lastTime = long("SELECT last_time FROM conv WHERE id=?", id, none = 0)
            newest?.let { n ->
                // listed by a time that could be true (shared MailTime, the phone's rule): an impossible one counts as now
                val now = System.currentTimeMillis()
                val at = com.eumeter.eumessages.MailTime.shown(n.time, now, now)
                if (at >= com.eumeter.eumessages.MailTime.kept(lastTime, now)) x("UPDATE conv SET last_time=?, last_text=?, last_sender=?, last_out=? WHERE id=?", at, n.text, n.sender, n.out, id)
            }
            // [history]: what the phone already had (carried by eusync): kept and found, never news, never counted
            if (history) fresh = 0
            if (fresh > 0) {
                // a quiet conversation takes its messages in without raising anything; news brings any other back out of the archive.
                // It still COUNTS them (2026-12-13, the phone's rule since 2026-11): a grey figure on its row, out of the
                // inbox's total. Here the count was dropped, so a muted chat that had new messages looked as if it had none,
                // while a call in the same chat (below) was counted.
                val quiet = long("SELECT notify FROM conv WHERE id=?", id, none = 0) == 1L
                if (quiet) { if (id != openConv) x("UPDATE conv SET unread=unread+? WHERE id=?", fresh, id); fresh = 0 }
                else if (id == openConv) x("UPDATE conv SET archived=0 WHERE id=?", id)
                else x("UPDATE conv SET unread=unread+?, archived=0 WHERE id=?", fresh, id)
            }
            id
        }
        if (changed) bump()
        return Landed(id, if (id == openConv) 0 else fresh)
    }

    /**
     * A message written here comes back in the program's own notification moments later: the same message.
     * That is also the program saying it went — so a row still "sending", handed over or marked not sent
     * becomes sent ([SendState]).
     */
    private fun sentFromHere(conv: Long, m: Incoming): Boolean {
        val (row, state) = q("SELECT id, time, send_state FROM msg WHERE conv=? AND out=1 AND text=? ORDER BY time DESC LIMIT 1", conv, m.text) {
            if (it.next() && abs(it.getLong(2) - m.time) < 5 * 60_000) it.getLong(1) to it.getInt(3) else null
        } ?: return false
        if (state != SendState.SENT) { x("UPDATE msg SET send_state=${SendState.SENT}, send_note='' WHERE id=?", row); relast(conv) }
        return true
    }

    private fun sameAsLatest(conv: Long, m: Incoming): Boolean =
        q("SELECT sender, text FROM msg WHERE conv=? ORDER BY time DESC, id DESC LIMIT 1", conv) { it.next() && it.getString(1) == m.sender && it.getString(2) == m.text }

    /**
     * A message written in eumessages, written down at once with how it stands ([SendState]): "sending" while
     * a route is asked, "handed" when the other program was only opened for the person to send it there. Only
     * a message that is going (or went) is the conversation's last line; a hand-off is not "You: …".
     */
    fun addOutgoing(conv: Long, text: String, time: Long, state: Int = SendState.SENT, note: String = ""): Long {
        val row = tx {
            val row = x("INSERT INTO msg(conv, sender, text, time, out, send_state, send_note) VALUES(?, '', ?, ?, 1, ?, ?)", conv, text, time, state, note)
            if (state == SendState.HANDED) x("UPDATE conv SET unread=0, draft='', remind_at=0, remind_note='' WHERE id=?", conv)
            else x("UPDATE conv SET last_time=?, last_text=?, last_sender='', last_out=1, unread=0, draft='', remind_at=0, remind_note='' WHERE id=?", time, text, conv)
            row
        }
        onRead?.invoke(conv)
        bump()
        return row
    }

    /** What a route said of a message written here: it went, or it did not and [note] says why (shown on its bubble). */
    fun setSendState(row: Long, state: Int, note: String = "") {
        tx {
            x("UPDATE msg SET send_state=?, send_note=? WHERE id=?", state, note, row)
            val conv = long("SELECT conv FROM msg WHERE id=?", row)
            if (conv > 0) relast(conv)
        }
        bump()
    }

    /** The conversation's last line, from what it holds: a message that did not go, or was only handed over, is not its last word. */
    private fun relast(conv: Long) {
        val last = q("SELECT text, time, sender, out FROM msg WHERE conv=? AND send_state IN (${SendState.SENT}, ${SendState.SENDING}) ORDER BY time DESC, id DESC LIMIT 1", conv) {
            if (it.next()) it.getString(1) to Triple(it.getLong(2), it.getString(3), it.getInt(4)) else null
        }
        if (last != null) x("UPDATE conv SET last_text=?, last_time=?, last_sender=?, last_out=? WHERE id=?", last.first, last.second.first, last.second.second, last.second.third, conv)
        else x("UPDATE conv SET last_text='', last_sender='', last_out=0 WHERE id=?", conv)
    }

    // ── earlier messages, from a file (ImportDesk; the phone's Store.convForImport / importMessages) ──

    /** The conversation an import should land in: an existing one, or a new one known by its name until its program names it. */
    fun convForImport(pkg: String, title: String, group: Boolean, addr: String = ""): Long = tx {
        x("INSERT OR IGNORE INTO source(pkg, included) VALUES(?, 1)", pkg)
        val have = long("SELECT id FROM conv WHERE pkg=? AND (key=? OR title=?) ORDER BY last_time DESC LIMIT 1", pkg, "t:$title", title)
        if (have >= 0) have else x("INSERT INTO conv(pkg, key, title, grp, addr) VALUES(?, ?, ?, ?, ?)", pkg, "t:$title", title, group, addr)
    }

    /**
     * Lands an exported chat's messages in [conv]. The file's clock is coarse (to the minute) and a message
     * already taken from a notification carries its exact time, so "the same message" is the same words from the
     * same side within a minute and a half, one row answering for one message (shared HeldOnce). Nothing becomes
     * unread and nothing is raised: this is history. Returns how many were new.
     */
    fun importMessages(conv: Long, messages: List<Incoming>): Int {
        val added = tx {
            val have = com.eumeter.eumessages.wabackup.HeldOnce()
            q("SELECT id, text, time, out FROM msg WHERE conv=?", conv) { while (it.next()) have.held(it.getLong(1), it.getString(2), it.getLong(3), it.getInt(4) != 0) }
            var n = 0
            var newest: Incoming? = null
            for (m in messages) {
                if (have.find(m.text, m.time, m.out) != null) continue
                x("INSERT INTO msg(conv, sender, text, time, out, media) VALUES(?, ?, ?, ?, ?, ?)", conv, m.sender, m.text, m.time, m.out, m.media)
                n++
                if (newest == null || m.time >= newest.time) newest = m
            }
            val lastTime = long("SELECT last_time FROM conv WHERE id=?", conv, none = 0)
            newest?.takeIf { it.time >= lastTime }?.let { x("UPDATE conv SET last_time=?, last_text=?, last_sender=?, last_out=? WHERE id=?", it.time, it.text, it.sender, it.out, conv) }
            n
        }
        bump()
        return added
    }

    // ── calls (the shared Calls rules: routed, never carried) ───────────────

    /**
     * Lands a call heard on the bus, in the conversation with that person (by name, as the desktop knows them), as
     * ONE row per call (Calls.place): seen again, it updates its row. A missed call is news (unread); one ringing or
     * under way is not (the program rings for itself). Returns the row.
     */
    fun ingestCall(pkg: String, title: String, group: Boolean, c: com.eumeter.eumessages.Calls.Call, at: Long): Long {
        val row = tx {
            x("INSERT OR IGNORE INTO source(pkg, included) VALUES(?, 1)", pkg)
            var conv = long("SELECT id FROM conv WHERE pkg=? AND title=? ORDER BY last_time DESC LIMIT 1", pkg, title)
            if (conv < 0) conv = long("SELECT id FROM conv WHERE pkg=? AND key=?", pkg, "t:$title")
            if (conv < 0) conv = x("INSERT INTO conv(pkg, key, title, grp) VALUES(?, ?, ?, ?)", pkg, "t:$title", title, group)
            val kept = q("SELECT id, time, call FROM msg WHERE conv=? AND call IS NOT NULL ORDER BY time DESC, id DESC LIMIT 6", conv) {
                buildList<Calls.Kept> { while (it.next()) Calls.decode(it.getString(3))?.let { k -> add(Calls.Kept(it.getLong(1), it.getLong(2), k)) } }
            }
            val place = Calls.place(kept, c, at)
            val before = kept.firstOrNull { it.id == place.update }?.call
            val call = place.call
            val sender = if (call.out) "" else call.who
            val row = place.update?.also { x("UPDATE msg SET call=?, text=?, sender=?, out=? WHERE id=?", Calls.encode(call), Calls.line(call), sender, call.out, it) }
                ?: x("INSERT INTO msg(conv, sender, text, time, out, call) VALUES(?, ?, ?, ?, ?, ?)", conv, sender, Calls.line(call), at, call.out, Calls.encode(call))
            relast(conv)
            if (Calls.isNews(before, call) && conv != openConv) {
                val quiet = long("SELECT notify FROM conv WHERE id=?", conv, none = 0) == 1L
                x(if (quiet) "UPDATE conv SET unread=unread+1 WHERE id=?" else "UPDATE conv SET unread=unread+1, archived=0 WHERE id=?", conv)
            }
            row
        }
        bump()
        return row
    }

    /** A call's notification closed: a call still ringing or under way is over; a missed one stays missed. */
    fun endCall(row: Long) {
        val (conv, call) = q("SELECT conv, call FROM msg WHERE id=?", row) { if (it.next()) it.getLong(1) to Calls.decode(it.getString(2)) else null } ?: return
        call ?: return
        val over = Calls.ended(call)
        if (over == call) return
        tx { x("UPDATE msg SET call=?, text=? WHERE id=?", Calls.encode(over), Calls.line(over), row); relast(conv) }
        bump()
    }

    /** At start: a call left ringing or under way by the last run ended while nobody listened. */
    fun settleCalls() {
        val live = q("SELECT id, call FROM msg WHERE call IS NOT NULL AND conv>0") { buildList { while (it.next()) if (Calls.decode(it.getString(2))?.live == true) add(it.getLong(1)) } }
        for (r in live) endCall(r)
    }

    /** The conversations holding a message that did not go, with its words: the inbox says so on their rows. */
    fun notSent(): Map<Long, String> = q("SELECT conv, text FROM msg WHERE send_state=${SendState.FAILED} AND conv>0 ORDER BY time, id") {
        buildMap { while (it.next()) put(it.getLong(1), it.getString(2)) }
    }

    fun setTrans(msg: Long, kept: String) { x("UPDATE msg SET trans=? WHERE id=?", kept, msg) }
    /** Every kept translation from [language] ("de") gone: "Never translate German". */
    fun forgetTrans(language: String) { x("UPDATE msg SET trans=NULL WHERE trans LIKE ? OR trans LIKE ?", "%\"from\":\"$language\"%", "%\"from\":\"$language-%") }

    /** One message, taken out (Delete on its bubble; Retry of one that did not go). What comes back puts it back: [restoreMsg]. */
    fun deleteMsg(id: Long): GoneMsg? {
        val gone = tx {
            val g = q("SELECT conv, id, sender, text, time, out, media, star, react, react_to, send_state, send_note, call, wid, wreact, got, seen FROM msg WHERE id=? AND conv>0", id) {
                if (it.next()) GoneMsg(it.getLong(1), Msg(it.getLong(2), it.getString(3), it.getString(4), it.getLong(5), it.getInt(6) != 0, it.getString(7), it.getInt(8) != 0,
                    it.getString(9), it.getLong(10).takeIf { _ -> !it.wasNull() }, it.getInt(11), it.getString(12), com.eumeter.eumessages.Calls.decode(it.getString(13)),
                    it.getString(14), it.getString(15), it.getLong(16), it.getLong(17))) else null
            } ?: return@tx null
            x("DELETE FROM msg WHERE id=?", id); relast(g.conv)
            g
        }
        if (gone != null) bump()
        return gone
    }

    /** Undo of [deleteMsg]: the message as it was (under its own number while that is free). False = its conversation is gone. */
    fun restoreMsg(g: GoneMsg): Boolean {
        val back = tx {
            if (long("SELECT 1 FROM conv WHERE id=?", g.conv) < 0) return@tx false
            val m = g.m
            val id: Long? = m.id.takeIf { long("SELECT 1 FROM msg WHERE id=?", it) < 0 }
            x("INSERT INTO msg(id, conv, sender, text, time, out, media, star, react, react_to, send_state, send_note, call, wid, wreact, got, seen) VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, g.conv, m.sender, m.text, m.time, m.out, m.media, m.star, m.react, m.reactTo, m.state, m.note, m.call?.let { com.eumeter.eumessages.Calls.encode(it) },
                m.wid, m.wreact, m.got, m.seen)
            relast(g.conv)
            true
        }
        if (back) bump()
        return back
    }

    /**
     * A conversation the person starts here (New): found if this app already has one with that number or
     * name, made otherwise — empty, at the top of the inbox, under the name-only key a later message from
     * that program joins ([ingest]). Nothing is sent by this.
     */
    fun startConv(pkg: String, title: String, addr: String): Long {
        val number = addr.trim(); val digits = number.filter { it.isDigit() }
        val name = title.trim().ifBlank { number }
        val id = tx {
            x("INSERT OR IGNORE INTO source(pkg, included) VALUES(?, 1)", pkg)
            var id = -1L
            if (digits.length >= 7) id = q("SELECT id, addr FROM conv WHERE pkg=? AND grp=0 AND addr!=''", pkg) {
                var found = -1L
                while (found < 0 && it.next()) if (it.getString(2).filter { ch -> ch.isDigit() } == digits) found = it.getLong(1)
                found
            }
            if (id < 0) id = long("SELECT id FROM conv WHERE pkg=? AND grp=0 AND title=? COLLATE NOCASE ORDER BY last_time DESC LIMIT 1", pkg, name)
            if (id < 0) id = long("SELECT id FROM conv WHERE pkg=? AND key=?", pkg, "t:$name")
            if (id < 0) id = x("INSERT INTO conv(pkg, key, title, addr, last_time) VALUES(?, ?, ?, ?, ?)", pkg, "t:$name", name, number, System.currentTimeMillis())
            else { x("UPDATE conv SET archived=0 WHERE id=?", id); if (number.isNotBlank()) x("UPDATE conv SET addr=? WHERE id=? AND addr=''", number, id) }
            id
        }
        bump()
        return id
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
        for (id in read) { noteUse(id, ByApp.ELSEWHERE); onRead?.invoke(id) }
        if (changed) bump()
    }

    /** A program posted a message with its content withheld: remembered so the inbox can say so. */
    fun noteHidden(pkg: String, time: Long) {
        x("INSERT OR IGNORE INTO source(pkg, included) VALUES(?, 1)", pkg)
        x("UPDATE source SET hidden=? WHERE pkg=?", time, pkg)
        bump()
    }

    private fun set(conv: Long, column: String, value: Any) { x("UPDATE conv SET $column=? WHERE id=?", value, conv); bump() }
    /** The page's row for [m], made exact: its time, its sender's name as the notification gives it, its words, its picture. */
    private fun pageTwin(conv: Long, m: Incoming): Boolean {
        val rows = q("SELECT id, wid, out, sender, time, text, media FROM msg WHERE conv=? AND wid IS NOT NULL AND out=? AND time BETWEEN ? AND ? ORDER BY time, id",
            conv, if (m.out) 1 else 0, m.time - 60_000 - WaPage.SLACK, m.time + 1_000) { held(it) }
        val twin = WaPage.twin(rows, m.out, m.text, m.time, m.media != null) ?: return false
        x("UPDATE msg SET time=?, sender=?, text=?, media=COALESCE(media, ?) WHERE id=?", m.time, m.sender, m.text, m.media, twin.id)
        return true
    }

    private fun held(it: ResultSet): List<WaPage.Held> = buildList {
        while (it.next()) add(WaPage.Held(it.getLong(1), it.getString(2), it.getInt(3) != 0, it.getString(4), it.getLong(5), it.getString(6), it.getString(7) != null))
    }

    /**
     * WHAT WHATSAPP'S OWN PAGE SHOWED OF [conv] (Web.read through eubrowser's layer; the shared WaPage rules, the phone's
     * Store.mergePage line for line): each message matched with the one held (from a notification, or an earlier reading)
     * or written down as new; the person's own take the page's ticks, every message the reactions drawn under it.
     * [pictures]: index in [seen] → the picture's bytes (JPEG). Nothing here is news: it raises no count and no sound.
     * Returns how many messages were new.
     */
    fun mergePage(conv: Long, seen: List<WaPage.Seen>, pictures: Map<Int, ByteArray>): Int {
        val c = conv(conv) ?: return 0
        val list = WaPage.fillMinutes(seen)
        val from = list.filter { it.minute >= 0 }.minOfOrNull { it.minute } ?: return 0
        val wrote = tx {
            var wrote = 0
            val held = q("SELECT id, wid, out, sender, time, text, media FROM msg WHERE conv=? AND call IS NULL AND react IS NULL AND time>=? ORDER BY time, id",
                conv, from - WaPage.SLACK - 60_000) { held(it) }
            val plan = WaPage.plan(held, list)
            fun keep(i: Int): String? = pictures[i]?.let { bytes ->
                val name = java.security.MessageDigest.getInstance("SHA-1").digest("wa|$conv|${list[i].wid}".toByteArray()).joinToString("") { "%02x".format(it) } + ".jpg"
                val f = File(mediaDir, name)
                if (!f.exists()) { val tmp = File(mediaDir, "$name.tmp"); tmp.writeBytes(bytes); if (!tmp.renameTo(f)) { tmp.delete(); return@let null } }
                name
            }
            for ((i, row) in plan.matched) {
                val s = list[i]
                x("UPDATE msg SET wid=?, wreact=? WHERE id=?", s.wid, s.reacts, row)
                if (s.out) ticks(row, s.ticks)
                if (held.firstOrNull { it.id == row }?.media == false) keep(i)?.let { x("UPDATE msg SET media=? WHERE id=? AND media IS NULL", it, row) }
            }
            var newest: Pair<Long, WaPage.Seen>? = null
            for (i in plan.fresh) {
                val s = list[i]
                if (s.minute < 0) continue
                val k = (0 until i).count { list[it].minute == s.minute }
                val time = WaPage.timeOf(s.minute, k)
                val sender = if (s.out) "" else if (c.group) s.sender.ifBlank { c.title } else c.title
                val row = x("INSERT INTO msg(conv, sender, text, time, out, media, wid, wreact) VALUES(?, ?, ?, ?, ?, ?, ?, ?)",
                    conv, sender, s.text.ifBlank { if (s.pictures > 0) WaPage.PICTURE else "" }, time, s.out, keep(i), s.wid, s.reacts)
                if (s.out) ticks(row, s.ticks)
                wrote++
                if (newest == null || time >= newest.first) newest = time to s
            }
            newest?.let { (time, s) ->
                x("UPDATE conv SET last_time=?, last_text=?, last_sender=?, last_out=? WHERE id=? AND last_time<?",
                    time, s.text.ifBlank { WaPage.PICTURE }, if (s.out) "" else s.sender, s.out, conv, time)
            }
            wrote
        }
        bump()
        return wrote
    }

    /** The page's ticks on one of the person's own messages: went (a hand-off or a send still going did go), arrived, read. */
    private fun ticks(row: Long, ticks: Int) {
        if (ticks >= WaPage.SENT) x("UPDATE msg SET send_state=${SendState.SENT}, send_note='' WHERE id=? AND send_state IN (${SendState.SENDING}, ${SendState.HANDED})", row)
        if (ticks >= WaPage.DELIVERED) x("UPDATE msg SET got=? WHERE id=? AND got=0", WaPage.NO_CLOCK, row)
        if (ticks >= WaPage.READ) x("UPDATE msg SET seen=? WHERE id=? AND seen=0", WaPage.NO_CLOCK, row)
    }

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

    // ── delete, with a way back ─────────────────────────────────────────────
    // A deleted conversation is out of every list at once, and KEPT ASIDE until its Undo time has passed
    // ([purgeConv]; Deleting.kt holds the clock): its row waits in gone_conv and its messages under -id, where no
    // query looks and their own numbers stay taken. Whatever is still aside at the next start goes then ([resume]).

    private fun goneAvatar(conv: Long) = File(avatarDir, "gone-$conv.png")

    fun deleteConv(conv: Long) {
        // the same number deleted twice inside one Undo time (it was given to a new conversation): the first is final now
        if (long("SELECT 1 FROM gone_conv WHERE id=?", conv) >= 0) purgeConv(conv)
        tx {
            x("INSERT INTO gone_conv SELECT * FROM conv WHERE id=?", conv)
            x("DELETE FROM grid WHERE kind='conv' AND ref=?", conv.toString()); x("DELETE FROM outbox WHERE conv=?", conv)
            x("DELETE FROM used WHERE conv=?", conv)
            x("UPDATE msg SET conv=-conv WHERE conv=?", conv); x("DELETE FROM conv WHERE id=?", conv)
        }
        avatarFile(conv).takeIf { it.exists() }?.renameTo(goneAvatar(conv))
        bump()
    }

    /**
     * Undo of [deleteConv]: the conversation as it was — its messages, name, colour, pin, draft. News that came
     * for it meanwhile (which started a fresh conversation) joins it. Returns its id (its own, unless another
     * conversation was given that number meanwhile); null = it was already final.
     */
    fun restoreConv(gone: Long): Long? {
        var freshId = -1L
        val id = tx {
            val key = q("SELECT pkg, key FROM gone_conv WHERE id=?", gone) { if (it.next()) it.getString(1) to it.getString(2) else null } ?: return@tx null
            val fresh = long("SELECT id FROM conv WHERE pkg=? AND key=?", key.first, key.second)
            val freshUnread = if (fresh >= 0) long("SELECT unread FROM conv WHERE id=?", fresh, none = 0) else 0
            if (fresh >= 0) x("DELETE FROM conv WHERE id=?", fresh)
            val to = if (long("SELECT 1 FROM conv WHERE id=?", gone) < 0) gone
                else maxOf(long("SELECT MAX(id) FROM conv", none = 0), long("SELECT MAX(id) FROM gone_conv", none = 0)) + 1
            if (to != gone) x("UPDATE gone_conv SET id=? WHERE id=?", to, gone)
            x("INSERT INTO conv SELECT * FROM gone_conv WHERE id=?", to); x("DELETE FROM gone_conv WHERE id=?", to)
            x("UPDATE msg SET conv=? WHERE conv=?", to, -gone)
            if (fresh >= 0) {
                if (fresh != to) x("UPDATE msg SET conv=? WHERE conv=?", to, fresh)
                x("UPDATE conv SET unread=?, archived=0 WHERE id=?", freshUnread, to)
                relast(to)
            }
            freshId = fresh
            to
        } ?: return null
        if (freshId >= 0 && freshId != id) avatarFile(freshId).delete()
        goneAvatar(gone).takeIf { it.exists() }?.renameTo(avatarFile(id))
        if (openConv == freshId && freshId >= 0) openConv = id
        bump()
        return id
    }

    /** The Undo time of a deleted conversation has passed: its messages, pictures and face go for good. */
    fun purgeConv(gone: Long) {
        if (long("SELECT 1 FROM gone_conv WHERE id=?", gone) < 0) return
        q("SELECT media FROM msg WHERE conv=? AND media IS NOT NULL", -gone) { while (it.next()) File(mediaDir, it.getString(1)).delete() }
        goneAvatar(gone).delete()
        tx { x("DELETE FROM msg WHERE conv=?", -gone); x("DELETE FROM gone_conv WHERE id=?", gone) }
    }

    fun deleteAll() {
        tx { x("DELETE FROM msg"); x("DELETE FROM conv"); x("DELETE FROM gone_conv"); x("DELETE FROM grid"); x("DELETE FROM outbox"); x("DELETE FROM used"); x("DELETE FROM skipped") }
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

    /** The conversation's group is a community (the phone's communityCol). */
    private val communityCol = "(space!='' AND (space_auto=1 OR EXISTS(SELECT 1 FROM conv x WHERE x.pkg=conv.pkg AND x.space=conv.space AND x.space_auto=1)))"
    private val convCols = "id, pkg, key, title, grp, last_time, last_text, last_sender, last_out, unread, pinned, archived, draft, addr, context, space, color, notify, remind_at, remind_note, $communityCol"
    private fun conv(c: ResultSet) = Conv(
        id = c.getLong(1), pkg = c.getString(2), key = c.getString(3), title = c.getString(4), group = c.getInt(5) != 0,
        lastTime = c.getLong(6), lastText = c.getString(7), lastSender = c.getString(8), lastOut = c.getInt(9) != 0,
        unread = c.getInt(10), pinned = c.getInt(11) != 0, archived = c.getInt(12) != 0, draft = c.getString(13), addr = c.getString(14),
        context = c.getString(15), space = c.getString(16), color = c.getString(17), notify = c.getInt(18), remindAt = c.getLong(19), remindNote = c.getString(20), community = c.getInt(21) != 0,
    )

    // ── sent, reactions, what messages carry (shared Kinds; the phone's queries) ────

    private fun of(pkg: String?) = mailClause().replace(" pkg ", " c.pkg ") + if (pkg == null) "" else " AND c.pkg='${pkg.replace("'", "''")}'"
    private fun carries(kind: String) = when (kind) {
        "pictures" -> "m.media IS NOT NULL"
        "links" -> "(m.text LIKE '%http://%' OR m.text LIKE '%https://%' OR m.text LIKE '%www.%')"
        "files" -> "(m.media IS NULL AND (m.text LIKE '[attachment%' OR m.text IN ('[audio]','[video]','[media]','[picture]')))"
        Kinds.SENT, Kinds.REACTIONS -> "1"
        else -> "m.star=1"
    }
    /** Which kinds any message carries: their chips stand. */
    fun contentKinds(pkg: String? = null): Set<String> = Kinds.all.map { it.first }.filter { k -> long("SELECT EXISTS(SELECT 1 FROM msg m JOIN conv c ON c.id=m.conv WHERE ${carries(k)}${of(pkg)})") == 1L }.toSet()

    /** A message found by what it carries, and where it came from. */
    class Found(val msg: Msg, val conv: Long, val title: String, val pkg: String)
    fun found(kind: String, pkg: String? = null, max: Int = 400): List<Found> =
        q("SELECT m.id, m.sender, m.text, m.time, m.out, m.media, m.star, m.conv, c.title, c.pkg FROM msg m JOIN conv c ON c.id=m.conv WHERE ${carries(kind)}${of(pkg)} ORDER BY m.time DESC LIMIT $max") {
            buildList { while (it.next()) add(Found(Msg(it.getLong(1), it.getString(2), it.getString(3), it.getLong(4), it.getInt(5) != 0, it.getString(6), it.getInt(7) != 0), it.getLong(8), it.getString(9), it.getString(10))) }
        }

    fun sent(max: Int, pkg: String? = null): List<Kinds.Sent> = q(Kinds.sentSql("send_state", of(pkg), max)) {
        buildList { while (it.next()) add(Kinds.sent(it.getLong(1), it.getLong(2), it.getString(3), it.getString(4), it.getString(5), it.getLong(6), it.getInt(7), it.getInt(8) != 0, Sources.label(it.getString(3)))) }
    }

    fun reactions(max: Int, pkg: String? = null): List<Kinds.Reaction> {
        val lines = q(Kinds.reactionSql(of(pkg), max)) {
            buildList { while (it.next()) {
                val target = it.getLong(10).takeIf { _ -> !it.wasNull() }
                add(Kinds.fromLine(it.getLong(1), it.getLong(2), it.getString(3), it.getString(4), it.getString(5), it.getLong(6), it.getInt(7) != 0, it.getString(8), it.getString(9),
                    target, it.getString(11), it.getInt(12) != 0, it.getString(13), it.getInt(14) != 0))
            } }
        }
        val told = lines.filter { it.about != null }.map { it.at to it.emoji }.toSet()
        val page = q(Kinds.pageSql(of(pkg), max)) {
            buildList { while (it.next()) addAll(Kinds.fromPage(it.getLong(1), it.getLong(2), it.getString(3), it.getString(4), it.getString(5), it.getLong(6), it.getInt(7) != 0, it.getString(8), it.getString(9), it.getInt(10) != 0, told)) }
        }
        return Kinds.together(lines, page, max)
    }

    // ── by app (shared ByApp) ───────────────────────────────────────────────

    /** [conv] was opened, or told read by its program: once a day, the most that was done. No screen is told. */
    fun noteUse(conv: Long, how: Int, at: Long = System.currentTimeMillis()) {
        if (conv < 0) return
        val day = ByApp.day(at)
        x(ByApp.NOTE_NEW, conv, day, how); x(ByApp.NOTE_MORE, how, conv, day, how)
    }
    fun uses(apps: List<Pair<String, Long>>, now: Long = System.currentTimeMillis()): List<ByApp.Use> {
        val since = now - ByApp.DAYS * ByApp.DAY
        return ByApp.uses(apps, q(ByApp.USE_SQL, since, now, ByApp.day(since)) { buildList { while (it.next()) add(Triple(it.getString(1), it.getInt(2), it.getInt(3))) } })
    }
    /** Each program's newest line; [only] narrows to one side (messages or mail). */
    fun lastByApp(only: (String) -> Boolean = { true }): List<ByApp.Last> {
        val off = excluded()
        return q(ByApp.lastSql(mailClause())) {
            buildList { while (it.next()) add(ByApp.Last(it.getString(1), it.getString(2), it.getInt(3) != 0, it.getString(4), it.getString(5), it.getLong(6), it.getInt(7) != 0)) }
        }.filter { it.pkg !in off && only(it.pkg) }.sortedByDescending { it.time }
    }
    /** The home's place the person was last at (shared Places): a program, the shared inbox, All apps; "" = never chosen. */
    var place: String get() = pref("place"); set(v) = setPrefQuiet("place", v)
    var byAppHand: ByApp.Hand get() = ByApp.Hand.read(pref("byApp.hand")); set(v) = setPref("byApp.hand", v.write())
    /** Offers to link put away for good (an app, or a kind). */
    var noLink: Set<String> get() = pref("noLink").split('\n').filter { it.isNotBlank() }.toSet(); set(v) = setPref("noLink", v.joinToString("\n"))

    // ── groups, communities, the grid ───────────────────────────────────────

    /** Filed (or taken out) by hand: eumessages never refiles it. */
    fun setSpace(conv: Long, space: String) { x("UPDATE conv SET space=?, space_auto=2 WHERE id=?", space.trim(), conv); bump() }
    fun spaces(own: Boolean = false): List<String> = q("SELECT space FROM conv WHERE space!=''" + (if (own) " AND NOT $communityCol" else "") + mailClause() + " GROUP BY space ORDER BY MAX(last_time) DESC") { buildList { while (it.next()) add(it.getString(1)) } }
    fun hasCommunities(): Boolean = long("SELECT EXISTS(SELECT 1 FROM conv WHERE space_auto=1 AND space!=''" + mailClause() + ")") == 1L
    fun laterCount(): Int = long("SELECT COUNT(*) FROM conv WHERE remind_at>0" + mailClause(), none = 0).toInt()

    // ── what happens later (the phone's Later; DeskLater.kt does it when its time comes) ─────────────────────────

    /** "Answer this later": the conversation comes back at [at] with the line the person left themselves; 0 = dealt with. */
    fun setRemind(conv: Long, at: Long, note: String = "") { x("UPDATE conv SET remind_at=?, remind_note=? WHERE id=?", at, if (at == 0L) "" else note.trim(), conv); bump(); onLater?.invoke() }
    /** Told whenever what is due later may have changed (a time set, a message waiting, the rounds): DeskLater sets its timer again. */
    @Volatile var onLater: (() -> Unit)? = null
    /** Conversations whose "answer this later" time has come. */
    fun dueReminders(now: Long): List<Conv> = q("SELECT $convCols FROM conv WHERE remind_at>0 AND remind_at<=?" + mailClause(), now) { buildList { while (it.next()) add(conv(it)) } }
    fun nextReminder(): Long = long("SELECT MIN(remind_at) FROM conv WHERE remind_at>0" + mailClause(), none = 0)

    /** A message written to go later, or held a few seconds so it can be taken back. [waiting] = its time came and nothing could take it. */
    data class Pending(val id: Long, val conv: Long, val text: String, val due: Long, val waiting: Boolean)
    fun pending(conv: Long? = null): List<Pending> = q("SELECT id, conv, text, due, waiting FROM outbox" + (if (conv != null) " WHERE conv=$conv" else "") + " ORDER BY due, id") {
        buildList { while (it.next()) add(Pending(it.getLong(1), it.getLong(2), it.getString(3), it.getLong(4), it.getInt(5) != 0)) }
    }
    fun addPending(conv: Long, text: String, due: Long): Long {
        val id = tx { val id = x("INSERT INTO outbox(conv, text, due) VALUES(?, ?, ?)", conv, text, due); x("UPDATE conv SET draft='' WHERE id=?", conv); id }
        bump(); onLater?.invoke(); return id
    }
    /** Taken off the waiting list; true only for the one caller that took it (a message is never sent twice). */
    fun removePending(id: Long): Boolean { val had = tx { val had = long("SELECT 1 FROM outbox WHERE id=?", id) >= 0; x("DELETE FROM outbox WHERE id=?", id); had }; bump(); return had }
    fun setWaiting(id: Long) { x("UPDATE outbox SET waiting=1 WHERE id=?", id); bump() }

    /** Seconds every message is held before it goes, with Undo; 0 = goes at once (the phone's Look.holdSeconds). */
    var holdSeconds: Int get() = pref("holdSeconds", "0").toIntOrNull()?.coerceIn(0, 60) ?: 0; set(v) = setPref("holdSeconds", v.toString())

    // ROUNDS (the phone's): the times of day held notifications are brought round; kept while rounds are switched off
    var roundTimes: String get() = pref("rounds"); set(v) = setPref("rounds", v)
    var roundsOn: Boolean get() = pref("roundsOn", "1") == "1"; set(v) { setPref("roundsOn", if (v) "1" else "0"); onLater?.invoke() }
    /** The rounds in force; "" = none, every message is notified as it arrives. */
    var rounds: String
        get() = if (roundsOn) roundTimes else ""
        set(v) { keepQuietly("rounds", v); setPref("roundsOn", "1"); onLater?.invoke() }
    /** Messages that arrived since the last round and were held for the next, and the conversations they were in. */
    var held: Int get() = pref("held", "0").toIntOrNull() ?: 0; set(v) = setPref("held", v.toString())
    var heldPeople: Set<String> get() = pref("heldPeople").split('\n').filter { it.isNotBlank() }.toSet(); set(v) = setPref("heldPeople", v.joinToString("\n"))

    /**
     * The same person's conversations in other programs, newest first: matched by the number (its last nine digits)
     * or the mail address the conversation carries. None for a group, or where no number is known (the phone's rule).
     */
    fun samePerson(c: Conv): List<Conv> {
        if (c.addr.isEmpty() || c.group) return emptyList()
        fun tail(a: String) = if ('@' in a) a.lowercase() else a.filter { it.isDigit() }.takeLast(9).takeIf { it.length == 9 }
        val mine = tail(c.addr) ?: return emptyList()
        return q("SELECT $convCols FROM conv WHERE addr!='' AND grp=0 AND id!=?" + mailClause() + " ORDER BY last_time DESC", c.id) { buildList { while (it.next()) conv(it).let { o -> if (tail(o.addr) == mine) add(o) } } }
    }

    /** What reached the person since [since]: when, through which program, in which conversation; never what it said (the mirror). */
    fun arrivalRows(since: Long): List<com.eumeter.eumessages.Arrival> = q("SELECT m.time, c.pkg, c.id, c.title FROM msg m JOIN conv c ON c.id=m.conv WHERE m.out=0 AND m.conv>0 AND m.call IS NULL AND m.time>=?" + mailClause().replace(" pkg ", " c.pkg "), since) {
        buildList { while (it.next()) add(com.eumeter.eumessages.Arrival(it.getLong(1), it.getString(2), it.getLong(3), it.getString(4))) }
    }
    fun convsIn(space: String): List<Conv> = q("SELECT $convCols FROM conv WHERE space=?" + mailClause() + " ORDER BY last_time DESC", space) { buildList { while (it.next()) add(conv(it)) } }

    fun tiles(): List<Tile> = q("SELECT id, kind, ref, gcol, grow, gcs, grs, gpage FROM grid ORDER BY pos, id") {
        buildList { while (it.next()) add(Tile(it.getLong(1), it.getString(2), it.getString(3), it.getInt(4), it.getInt(5), it.getInt(6), it.getInt(7), it.getInt(8))) }
    }
    fun addTile(kind: String, ref: String, page: Int = 0) {
        val at = TilePlacement.arrival(TilePlacement.place(tiles()).values, page = page)
        x("INSERT OR IGNORE INTO grid(pos, kind, ref, gcol, grow, gcs, grs, gpage) VALUES((SELECT COALESCE(MAX(pos), -1) + 1 FROM grid), ?, ?, ?, ?, ?, ?, ?)", kind, ref, at.col, at.row, at.colSpan, at.rowSpan, at.page)
        bump()
    }
    fun removeTile(id: Long) { x("DELETE FROM grid WHERE id=?", id); bump() }
    fun setTileCells(cells: Map<Long, TilePlacement.Cell>) {
        if (cells.isEmpty()) return
        tx { for ((id, c) in cells) x("UPDATE grid SET gcol=?, grow=?, gcs=?, grs=?, gpage=? WHERE id=?", c.col, c.row, c.colSpan, c.rowSpan, c.page, id) }
        bump()
    }

    /** Pinned first, then newest first. [query] matches names, communities and message text. */
    fun conversations(pkg: String?, query: String, archived: Boolean, unreadOnly: Boolean, space: String? = null, later: Boolean = false, communities: Boolean = false): List<Hit> {
        val where = StringBuilder("archived=?"); val args = mutableListOf<Any?>(if (archived) 1 else 0)
        where.append(mailClause())
        if (pkg != null) { where.append(" AND pkg=?"); args += pkg }
        if (unreadOnly) where.append(" AND unread>0")
        if (space != null) { where.append(" AND space=?"); args += space }
        if (later) where.append(" AND remind_at>0")
        if (communities) where.append(" AND $communityCol")
        // every word, in any order, in the name or a message (the phone's rule: shared/Search.kt)
        val words = com.eumeter.eumessages.Search.words(query)
        com.eumeter.eumessages.Search.convClause(words).let { (sql, a) -> where.append(sql); args.addAll(a) }
        val convs = q("SELECT $convCols FROM conv WHERE $where ORDER BY pinned DESC, CASE WHEN last_time>${System.currentTimeMillis() + com.eumeter.eumessages.MailTime.AHEAD} THEN 0 ELSE last_time END DESC", *args.toTypedArray()) { buildList { while (it.next()) add(conv(it)) } }
        return convs.map { cv ->
            val rest = com.eumeter.eumessages.Search.notInName(cv.title + "\n" + cv.space, words)
            Hit(cv, if (rest.isEmpty()) null else snippet(cv.id, rest))
        // a search lists the people first: who is named so, then where the words were said (the phone's rule, shared Search)
        }.let { hits -> if (words.isEmpty()) hits else com.eumeter.eumessages.Search.peopleFirst(hits) { it.snippet == null } }
    }

    /** The newest message holding every word in [words]; failing that, the newest holding any. */
    private fun snippet(conv: Long, words: List<String>): String? {
        for ((sql, a) in listOf(com.eumeter.eumessages.Search.snippetAll(words), com.eumeter.eumessages.Search.snippetAny(words)))
            q("SELECT text FROM msg WHERE conv=? AND $sql ORDER BY time DESC LIMIT 1", conv, *a.toTypedArray()) { if (it.next()) it.getString(1) else null }?.let { return it }
        return null
    }

    // WHAT IS NEWS: unread, not archived, and not muted. A muted conversation keeps its own grey count and is out of
    // every total, the orb and the Unread list, as on the phone (Store.unreadCount there).
    fun unreadCount(): Int = long("SELECT COUNT(*) FROM conv WHERE unread>0 AND archived=0 AND notify!=1" + mailClause(), none = 0).toInt()
    /** The newest message come in to a conversation still unread (its row, rows only grow), null when nothing is unread: the orb on a lent tab (OnePageTabs.news). */
    fun newestUnread(): Long? = long("SELECT MAX(msg.id) FROM msg JOIN conv ON msg.conv=conv.id WHERE conv.unread>0 AND conv.archived=0 AND conv.notify!=1 AND msg.out=0" + mailClause().replace(" pkg ", " conv.pkg "), none = -1).takeIf { it > 0 }
    /** The app of each unread conversation (not archived): a side counts its own ([DeskEumail.sideUnread]). */
    fun unreadSources(): List<String> = q("SELECT pkg FROM conv WHERE unread>0 AND archived=0 AND notify!=1" + mailClause()) { buildList { while (it.next()) add(it.getString(1)) } }
    /** Puts each conversation's unread count back as it was ([com.eumeter.eumessages.ReadSnapshot]): one transaction, one redraw. */
    fun restoreUnread(counts: Map<Long, Int>) {
        if (counts.isEmpty()) return
        tx { for ((id, n) in counts) x("UPDATE conv SET unread=? WHERE id=?", n, id) }
        bump()
    }
    fun archivedCount(): Int = long("SELECT COUNT(*) FROM conv WHERE archived=1" + mailClause(), none = 0).toInt()
    fun conv(id: Long): Conv? = q("SELECT $convCols FROM conv WHERE id=?", id) { if (it.next()) conv(it) else null }

    /** The newest messages from the other side that are still unread — what a notification for this conversation shows. Oldest first. */
    fun unreadMessages(conv: Long, max: Int = 4): List<Msg> {
        val n = (conv(conv)?.unread ?: 0).coerceIn(1, max)
        return q("SELECT id, sender, text, time, out, media FROM msg WHERE conv=? AND out=0 ORDER BY time DESC, id DESC LIMIT $n", conv) {
            buildList { while (it.next()) add(Msg(it.getLong(1), it.getString(2), it.getString(3), it.getLong(4), false, it.getString(6))) }
        }.asReversed()
    }

    /** Oldest first. */
    fun messages(conv: Long): List<Msg> = q("SELECT $msgCols FROM msg WHERE conv=? ORDER BY time, id", conv) { buildList { while (it.next()) add(msg(it)) } }
    private val msgCols = "id, sender, text, time, out, media, star, react, react_to, send_state, send_note, call, wid, wreact, got, seen, trans"
    private fun msg(it: ResultSet) = Msg(
        it.getLong(1), it.getString(2), it.getString(3), it.getLong(4), it.getInt(5) != 0, it.getString(6), it.getInt(7) != 0,
        it.getString(8), it.getLong(9).takeIf { _ -> !it.wasNull() }, it.getInt(10), it.getString(11), com.eumeter.eumessages.Calls.decode(it.getString(12)),
        it.getString(13), it.getString(14), it.getLong(15), it.getLong(16), it.getString(17),
    )

    /**
     * THE NEWEST [max] MESSAGES a conversation shows as bubbles, oldest first, with the reaction lines that belong
     * under them, and whether older ones are left ([more]); [asked] = the [max] it was read for. The phone's rule
     * (its Store.page): a reaction line whose message is in the conversation is never a bubble of its own, so a page
     * counts bubbles only. The thread shows a screenful and reads further back as it is scrolled; [messages] reads
     * the whole history and is for looking through all of it.
     */
    class Page(val msgs: List<Msg>, val more: Boolean, val asked: Int)
    fun page(conv: Long, max: Int): Page {
        val newest = q(
            "SELECT $msgCols FROM msg WHERE conv=? AND NOT (react IS NOT NULL AND react_to IS NOT NULL AND react_to IN (SELECT id FROM msg WHERE conv=?)) " +
                "ORDER BY time DESC, id DESC LIMIT ${max.toLong() + 1}", conv, conv,
        ) { buildList { while (it.next()) add(msg(it)) } }
        val more = newest.size > max
        val msgs = newest.take(max).asReversed()
        if (msgs.isEmpty()) return Page(msgs, more, max)
        val ids = msgs.mapTo(HashSet()) { it.id }
        val reactions = q(
            "SELECT ${msgCols.split(", ").joinToString(", ") { "r.$it" }} FROM msg r JOIN msg t ON t.id=r.react_to WHERE r.conv=? AND r.react IS NOT NULL AND t.conv=? AND t.time>=? ORDER BY r.time, r.id",
            conv, conv, msgs.first().time,
        ) { buildList { while (it.next()) add(msg(it)) } }.filter { it.reactTo in ids }
        return Page(if (reactions.isEmpty()) msgs else (msgs + reactions).sortedWith(compareBy({ it.time }, { it.id })), more, max)
    }

    /** How many of the conversation's newest rows have to be read for [msg] to be among them (a thread opened at a message). */
    fun countFrom(conv: Long, msg: Long): Int = long("SELECT COUNT(*) FROM msg WHERE conv=? AND time>=(SELECT time FROM msg WHERE id=?)", conv, msg, none = 0).toInt()

    /**
     * Every source seen, most recently heard from first (never A–Z). A mail program is among them only while mail
     * shows here by itself ([mailAlone]): its chip would list nothing and its switch do nothing otherwise.
     */
    fun sources(): List<Source> = q("SELECT s.pkg, s.included, COALESCE((SELECT MAX(last_time) FROM conv WHERE conv.pkg=s.pkg), 0) AS t, s.hidden FROM source s ORDER BY t DESC") {
        val mail = mailAlone
        buildList { while (it.next()) add(Source(it.getString(1), it.getInt(2) != 0, it.getLong(3), it.getLong(4))) }.filter { mail || !DeskEumail.isMailSource(it.pkg) }
    }

    /**
     * Everything kept, as a tar for eusafe's sealed backups
     * (docs/EUSAFE_PROTECT.md): a consistent snapshot of messages.db (VACUUM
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
                p == "lock" || p == "show" || p.startsWith("messages.db") || p.endsWith(".tmp") || p == "carry" || p.startsWith("carry/")
            }, replace = mapOf("messages.db" to snap))
            tar.finish()
        } finally { snap.delete() }
    }

    // ── the phone's messages carried by eusync (ThreadCarry, docs/EUSAFE_PROTECT.md P4) ─────────

    /** Where opened lines land: the same store, the same dedupe as the Bluetooth link's (exact, then the three-minute twin). */
    val carrySink = object : ThreadCarry.Sink {
        override fun appliedAt(uid: String): Long = long("SELECT at FROM carried WHERE uid=?", uid, none = Long.MIN_VALUE)

        override fun msg(uid: String, at: Long, m: ThreadCarry.Msg) {
            var was = long("SELECT msg FROM carried WHERE uid=?", uid, none = 0)
            // the uid now names a message of another conversation (the phone used the row's number again): the message
            // it named is gone there, so its row goes here, and this one lands where it belongs (never in the old one)
            if (was > 0) {
                val at = q("SELECT c.pkg, c.key FROM msg m JOIN conv c ON c.id=m.conv WHERE m.id=? AND m.conv>0", was) { if (it.next()) it.getString(1) to it.getString(2) else null }
                if (at != null && at != (m.pkg to m.key)) { deleteMsg(was); was = 0 }
            }
            val row = if (was > 0 && long("SELECT 1 FROM msg WHERE id=? AND conv>0", was) >= 0) {
                // a message the phone changed (an edit, its time put right): the row it landed on follows
                x("UPDATE msg SET sender=?, text=?, time=?, out=? WHERE id=?", m.sender, m.text, m.time, m.out, was)
                relast(long("SELECT conv FROM msg WHERE id=?", was, none = 0))
                was
            } else if (DeskEumail.isMailSource(m.pkg) && !mailAlone) 0L   // mail only while it shows here by itself (Link's rule)
            else {
                val landed = ingest(m.pkg, Parsed(m.key, m.title, m.group, styled = true, messages = listOf(Incoming(m.sender, m.text, m.time, m.out)), addr = m.addr),
                    twin = true, history = true)
                long("SELECT id FROM msg WHERE conv=? AND time=? AND sender=? AND text=? ORDER BY id LIMIT 1", landed.conv, m.time, m.sender, m.text).takeIf { it > 0 }
                    ?: long("SELECT id FROM msg WHERE conv=? AND out=? AND text=? AND ABS(time-?)<180000 ORDER BY ABS(time-?) LIMIT 1", landed.conv, if (m.out) 1 else 0, m.text, m.time, m.time).coerceAtLeast(0)
            }
            x("INSERT OR REPLACE INTO carried(uid, at, msg, gone) VALUES(?, ?, ?, 0)", uid, at, row)
        }

        override fun msgGone(uid: String, at: Long) {
            val was = long("SELECT msg FROM carried WHERE uid=?", uid, none = 0)
            // deleted on the phone: the row it landed on goes here too (only that row; a message this computer alone heard stays)
            if (was > 0) deleteMsg(was)
            x("INSERT OR REPLACE INTO carried(uid, at, msg, gone) VALUES(?, ?, 0, 1)", uid, at)
        }

        override fun later(uid: String, at: Long, l: ThreadCarry.Later) {
            convByKey(l.pkg, l.key)?.let { x("UPDATE conv SET remind_at=?, remind_note=? WHERE id=?", l.at, l.note, it.id); onLater?.invoke() }
            x("INSERT OR REPLACE INTO carried(uid, at, msg, gone) VALUES(?, ?, 0, 0)", uid, at)
        }

        override fun laterGone(uid: String, at: Long, pkg: String, key: String) {
            convByKey(pkg, key)?.let { x("UPDATE conv SET remind_at=0, remind_note='' WHERE id=?", it.id) }
            x("INSERT OR REPLACE INTO carried(uid, at, msg, gone) VALUES(?, ?, 0, 1)", uid, at)
        }
    }

    /** How many of the phone's messages eusync has brought here (for Settings). */
    fun carriedCount(): Long = long("SELECT COUNT(*) FROM carried WHERE uid LIKE 'm:%' AND gone=0", none = 0)

    companion object {
        /** On the bubble of a message that was still "sending" when eumessages ended. */
        const val CUT_SHORT = "eumessages was closed before it heard whether this went. Look in the other program before sending it again."

        /** Where eumessages keeps its things: the person's data folder, or wherever a test points it. */
        fun defaultHome(): File = System.getProperty("eumessages.home")?.let(::File)
            ?: File((System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.local/share")), "eumessages")
    }
}

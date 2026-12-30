package com.eumeter.eumessages

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.eumeter.common.Reactions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/** One conversation in one source app. */
data class Conv(
    val id: Long, val pkg: String, val key: String, val title: String, val group: Boolean,
    val lastTime: Long, val lastText: String, val lastSender: String, val lastOut: Boolean,
    val unread: Int, val pinned: Boolean, val archived: Boolean,
    /** What the person had typed and not sent. Typed text is never dropped. */
    val draft: String,
    /** The other side's number ("+4912…") or mail address, when a notification gave one away; "" otherwise. */
    val addr: String,
    /** What the app wrote under the conversation in its notification (an account, a parent group), if anything. */
    val context: String,
    /** The group the person filed it under (a community, "family", "work"…); "" = none. */
    val space: String,
    /** The conversation's own colour (#RRGGBB), as a room has one in eumeter; "" = the theme's. */
    val color: String,
    /** How its messages reach the person: 0 = as everything does, 1 = quiet (they arrive, nothing is raised), 2 = always straight through, even between rounds. */
    val notify: Int,
    /** "Answer this later": when to bring it back (0 = not set), and the line the person left themselves about it. */
    val remindAt: Long,
    val remindNote: String,
    /** [Rules.MESSAGES] or [Rules.EMAILS]: what its notifications file themselves under. */
    val kind: Int = Rules.MESSAGES,
    /** [space] is the group's community, as its notifications name it (shared/Communities.kt): the list heads it as one. False = a group the person made. */
    val community: Boolean = false,
) { val quiet get() = notify == 1 }

/** A message found by what it carries (a picture, a link, a file, a star), with where it came from. */
data class Found(val msg: Msg, val conv: Long, val title: String, val pkg: String)

/** A message written and waiting: for its time, or for the few seconds in which it can still be taken back. [waiting] = its time came and it could not go by itself. */
data class Pending(val id: Long, val conv: Long, val text: String, val due: Long, val waiting: Boolean)

/** A conversation as the inbox lists it; [snippet] = the message a search matched, when it was not the name. */
data class Hit(val conv: Conv, val snippet: String?)

/** [media] = a picture kept beside the database (file name under [Store.mediaDir]). */
/** [gone] = its sender deleted it after it arrived (what arrived is kept). [was] = its words before the sender edited it. */
/**
 * [react] = this row is an app's line telling of a reaction ([com.eumeter.common.Reactions]): its emoji. [reactTo] = the
 * message it is about, when that could be told — the thread then shows it as a chip under that message (its words kept).
 */
data class Msg(
    val id: Long, val sender: String, val text: String, val time: Long, val out: Boolean, val media: String?, val star: Boolean = false,
    val gone: Boolean = false, val was: String? = null, val react: String? = null, val reactTo: Long? = null,
    /** How a message written here went ([Sending]): sent, still going, not sent, or handed to its app (which eumessages cannot see sending it). */
    val state: Int = Sending.SENT,
    /** A file it refers to in WhatsApp's own folder, as its backup names it ("Media/WhatsApp Images/IMG-….jpg"): shown inline from there, never copied (wabackup/WaMedia). */
    val ref: String? = null,
    /** A CALL, not a message (shared/Calls.kt): the call as last seen, decoded from the row's `call` column. Null = a message. */
    val call: Calls.Call? = null,
    /** When a message of the person's own reached the other side's phone, and when it was read there (0 = not known). */
    val got: Long = 0, val seen: Long = 0,
    /** The sent times its later wordings carry, oldest first: an edited message is named by its newest. */
    val revs: List<Long> = emptyList(),
    /** WhatsApp's own page's id for this message, once the page has shown it (web/WaWeb, WaPage): later readings match by it. */
    val wid: String? = null,
    /** The reactions WhatsApp's page draws under it, as "👍 2 ❤️ 1" (WaPage.chips); null = the page hasn't shown it. */
    val wreact: String? = null,
    /** Its translation as Translating wrote it; null = none. */
    val trans: String? = null,
) {
    /** The time this message is named by when something is said about it (a reaction, an edit). */
    val stamp: Long get() = revs.lastOrNull() ?: time
}

/** A notification from an app eumessages takes messages from that it did not take as one: why, and how the notification described itself (no message text). */
data class Skipped(val time: Long, val pkg: String, val why: String, val what: String)

/** An app messages have come from; [included] off = eumessages ignores it from now on. */
/** [hiddenAt] = when the app last posted a message notification with its content withheld (a locked chat, a privacy setting). */
data class Source(val pkg: String, val included: Boolean, val lastTime: Long, val hiddenAt: Long, val kind: Int = Rules.MESSAGES)

/** One message as read out of a notification. */
data class Incoming(val sender: String, val text: String, val time: Long, val out: Boolean, val media: String? = null)

/** What one notification says: which conversation, and the messages it carries. */
data class Parsed(
    val key: String, val title: String, val group: Boolean, val styled: Boolean, val messages: List<Incoming>,
    val addr: String = "", val context: String = "", val raw: String = "", val kind: Int = Rules.MESSAGES,
    /**
     * Delivered to eumessages ITSELF (a text as the SMS app, a linked Signal), not read off another app's
     * notification: nothing here is an app showing the person's own reply back, so the echo rule does not apply.
     * (It dropped the other person's "ok" when the person had just sent "ok".)
     */
    val own: Boolean = false,
    /** Its key alone says which conversation this is: one of the same name is never taken for it (a linked Signal, SignalRule). */
    val byKey: Boolean = false,
)

/** What landing a notification did: the conversation, and how many of its messages were new, not the person's own, and to be told about. */
data class Landed(val conv: Long, val fresh: Int, val rows: List<Long> = emptyList())

/**
 * EVERYTHING eumessages KEEPS: a private SQLite file, never backed up, never
 * sent anywhere (the app has no INTERNET). Raw rows — one per message as it
 * arrived — and the views sort and summarise.
 *
 * A message is the same message when its conversation, time, sender and
 * text agree: apps re-post a conversation's whole unread run with every new
 * message, so the same rows arrive again and again and must land once.
 */
class Store private constructor(context: Context) : SQLiteOpenHelper(context, "messages.db", null, 18) {

    private val app = context.applicationContext

    /** Pictures that arrived with messages. */
    val mediaDir = java.io.File(context.filesDir, "media").apply { mkdirs() }
    /** One face per conversation, as its app showed it: <conversation id>.png */
    val avatarDir = java.io.File(context.filesDir, "avatars").apply { mkdirs() }
    fun avatarFile(conv: Long) = java.io.File(avatarDir, "$conv.png")
    /**
     * In a group, each sender's face as their app showed it beside their message (MessagingStyle's person icon), so
     * the thread can show who is speaking: <conversation id>-<sender's name, hashed>.png in [senderDir]. Small (96 px),
     * at most [SENDER_FACES] per conversation (the ones refreshed longest ago go).
     */
    val senderDir = java.io.File(avatarDir, "senders").apply { mkdirs() }
    fun senderFace(conv: Long, sender: String) = java.io.File(senderDir, "$conv-${GroupFaces.key(sender)}.png")
    fun senderFaces(conv: Long): List<java.io.File> = senderDir.listFiles { f -> f.name.startsWith("$conv-") }?.toList().orEmpty()
    private val prefs = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /**
     * eumeter may record what the mirror counts (docs/INTEGRATION.md §3.2):
     * when messages arrived and through which app — never who, never what.
     * Off until the person turns it on; eumeter asks over the family seam.
     */
    var shareWithEumeter: Boolean
        get() = prefs.getBoolean("shareWithEumeter", false)
        set(v) { prefs.edit().putBoolean("shareWithEumeter", v).apply(); bump() }

    // EUMETER'S BELL lived here 2026-11-18..20 (bellKeep, bellEmails, bellOnly,
    // followRooms, roomOnlyInBell, roomHoldName, traySince); it is euhome's
    // now, every switch in eumeter. App.onCreate lets the old keys go.
    /** eumessages turned the phone's do-not-disturb on for the old bell (so it alone turns it off; released when the listener binds). */
    var quietOurs: Boolean
        get() = prefs.getBoolean("quietOurs", false)
        set(v) { prefs.edit().putBoolean("quietOurs", v).apply() }

    /** Reading a conversation here also marks it read in its own app (which clears its notification). Off unless asked. */
    var markReadThere: Boolean
        get() = prefs.getBoolean("markReadThere", false)
        set(v) { prefs.edit().putBoolean("markReadThere", v).apply(); bump() }

    /**
     * DELIVERY REPORTS FOR TEXTS (2026-12-18; Jim: "knowing if a message is read or not instead of always assuming
     * no"): each text sent as the SMS app asks the network to say when it reached the other phone (Sms.handOver,
     * SmsDeliveredReceiver), shown as "Arrived" under it. Off until switched on, as in most phones' messaging apps.
     */
    var smsReports: Boolean
        get() = prefs.getBoolean("smsReports", false)
        set(v) { prefs.edit().putBoolean("smsReports", v).apply(); bump() }

    /** The network's report on one of the person's texts: it reached the other phone at [at]. */
    fun delivered(msg: Long, at: Long) {
        if (msg < 0) return
        writableDatabase.execSQL("UPDATE msg SET got=? WHERE id=? AND got=0", arrayOf(at, msg))
        touchedMsg(msg)
        bump()
    }

    /** eumessages posts its own notification for each new message (one place, one look, one tap into the thread). */
    var deliver: Boolean
        get() = prefs.getBoolean("deliver", false)
        set(v) { prefs.edit().putBoolean("deliver", v).apply(); bump() }

    /** …and takes the app's own notification down once it has been read in, so a message shows once, not twice. */
    var takeOver: Boolean
        get() = prefs.getBoolean("takeOver", false)
        set(v) { prefs.edit().putBoolean("takeOver", v).apply(); bump() }

    // ── messages and emails: two categories, each on or off ─────────────────
    /**
     * Off = that category is NOT RECORDED (InboxService.take, Rules.taken): nothing of it is written while it is
     * off and nothing is filled in afterwards. What was recorded earlier stays in the store, hidden — out of the
     * inbox, the grid, the pictures/links/files lists, the counts and the reminders — until it is switched back on.
     */
    var showMessages: Boolean
        get() = prefs.getBoolean("showMessages", true)
        set(v) { prefs.edit().putBoolean("showMessages", v).apply(); bump() }
    /**
     * "Show emails from notifications" (Jim, 2026-11-20: mail read out of mail apps' notifications is "a bit janky
     * comparatively"; mail proper is eumail's): OFF unless the person turns it on. An install that already holds mail
     * taken that way keeps it on, so nothing it showed vanishes unasked; one switch turns it off.
     * Reviewed 2026-11-22 (Jim on the desktop's default: "turn it off"; on the phone: "a way to say unlink email
     * quickly"): holding mail was never the same as choosing it, but a phone's working list is not emptied
     * silently either. So the rule stands, and those it kept on are told once on the Email side, with "Stop showing
     * mail here" beside the line and in the gear there (Eumail.takeKeptHint, MailView.STOP_TITLE).
     */
    var showEmails: Boolean
        get() {
            if (!prefs.contains("showEmails")) {
                val had = runCatching { readableDatabase.rawQuery("SELECT 1 FROM conv WHERE kind=${Rules.EMAILS} LIMIT 1", null).use { it.moveToFirst() } }.getOrDefault(false)
                prefs.edit().putBoolean("showEmails", had).apply()
            }
            return prefs.getBoolean("showEmails", false)
        }
        set(v) { prefs.edit().putBoolean("showEmails", v).apply(); bump() }
    fun shows(kind: Int) = if (kind == Rules.EMAILS) showEmails else showMessages
    /** " AND …" for a query over conv: only the categories that are in. */
    private fun kindClause(col: String = "kind") = when {
        showMessages && showEmails -> ""
        showMessages -> " AND $col=${Rules.MESSAGES}"
        showEmails -> " AND $col=${Rules.EMAILS}"
        else -> " AND 0"
    }

    // ── the computer (Link.kt) ──────────────────────────────────────────────
    /** Linked with eumessages on a computer, over Bluetooth. Off unless asked. */
    var link: Boolean
        get() = prefs.getBoolean("link", false)
        set(v) { prefs.edit().putBoolean("link", v).apply(); bump() }
    /** The one computer the person chose (its Bluetooth address and name); nothing else is ever answered. */
    var linkPeer: String
        get() = prefs.getString("linkPeer", "") ?: ""
        set(v) { prefs.edit().putString("linkPeer", v).apply(); bump() }
    var linkPeerName: String
        get() = prefs.getString("linkPeerName", "") ?: ""
        set(v) { prefs.edit().putString("linkPeerName", v).apply() }
    /** Names this store: message numbers start again after "delete all" or a reinstall, and the computer must know. */
    val linkEpoch: String
        get() = prefs.getString("linkEpoch", null) ?: java.util.UUID.randomUUID().toString().also { prefs.edit().putString("linkEpoch", it).apply() }

    /** A message as the computer is told it: the row, and the conversation it belongs to. */
    class Row(val id: Long, val pkg: String, val key: String, val title: String, val group: Boolean, val addr: String, val sender: String, val text: String, val time: Long, val out: Boolean)

    /** Messages written down after row [id], in the order they were written. */
    fun msgsAfter(id: Long, max: Int = 200): List<Row> = readableDatabase.rawQuery(
        "SELECT m.id, c.pkg, c.key, c.title, c.grp, c.addr, m.sender, m.text, m.time, m.out FROM msg m JOIN conv c ON c.id=m.conv WHERE m.id>? AND m.call IS NULL ORDER BY m.id LIMIT $max", arrayOf(id.toString()),
    ).use { c -> buildList { while (c.moveToNext()) add(Row(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getInt(4) != 0, c.getString(5), c.getString(6), c.getString(7), c.getLong(8), c.getInt(9) != 0)) } }

    // ── what eusync carries, sealed (ThreadCarry, PhoneCarry; docs/EUSAFE_PROTECT.md P4) ─────────

    /** The phone's store as the carry's writer reads it: the link's own rows and epoch, the answer-later list. */
    val carrySource = object : ThreadCarry.Source {
        override val epoch: String get() = linkEpoch
        override fun msgsAfter(row: Long, max: Int): List<Pair<Long, ThreadCarry.Msg>> = this@Store.msgsAfter(row, max).map { it.id to it.carried() }
        override fun msgRows(): Set<Long> = readableDatabase.rawQuery("SELECT id FROM msg WHERE call IS NULL", null).use { c ->
            HashSet<Long>(c.count * 2).apply { while (c.moveToNext()) add(c.getLong(0)) }
        }
        override fun eachMsg(f: (Long, ThreadCarry.Msg) -> Unit) = readableDatabase.rawQuery(
            "SELECT m.id, c.pkg, c.key, c.title, c.grp, c.addr, m.sender, m.text, m.time, m.out FROM msg m JOIN conv c ON c.id=m.conv WHERE m.call IS NULL ORDER BY m.id", null,
        ).use { c -> while (c.moveToNext()) f(c.getLong(0), ThreadCarry.Msg(c.getString(1), c.getString(2), c.getString(3), c.getInt(4) != 0, c.getString(5), c.getString(6), c.getString(7), c.getLong(8), c.getInt(9) != 0)) }
        override fun later(): List<ThreadCarry.Later> = readableDatabase.rawQuery("SELECT pkg, key, title, remind_at, remind_note FROM conv WHERE remind_at>0", null).use { c ->
            buildList { while (c.moveToNext()) add(ThreadCarry.Later(c.getString(0), c.getString(1), c.getString(2), c.getLong(3), c.getString(4))) }
        }
    }

    private fun Row.carried() = ThreadCarry.Msg(pkg, key, title, group, addr, sender, text, time, out)

    /** Every conversation's (app, key, unread count). */
    /** Conversations set "always through" (notify = 2): app and key, for euhome's "only in the bell" (FamilyOffers `through`). */
    fun throughConvs(): List<Pair<String, String>> = readableDatabase.rawQuery("SELECT pkg, key FROM conv WHERE notify=2", null).use { c ->
        buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) }
    }

    /** Conversations not "as usual" (1 quiet, 2 always through): app, key, state — told to the linked computer (Link). */
    fun notifyConvs(): List<Triple<String, String, Int>> = readableDatabase.rawQuery("SELECT pkg, key, notify FROM conv WHERE notify!=0", null).use { c ->
        buildList { while (c.moveToNext()) add(Triple(c.getString(0), c.getString(1), c.getInt(2))) }
    }

    /** Every group under a community: app, key, community, told to the linked computer (its own programs never name one). */
    fun filedConvs(): List<Triple<String, String, String>> = readableDatabase.rawQuery("SELECT pkg, key, space FROM conv WHERE $communityCol", null).use { c ->
        buildList { while (c.moveToNext()) add(Triple(c.getString(0), c.getString(1), c.getString(2))) }
    }

    fun convStates(): List<Triple<String, String, Int>> = readableDatabase.rawQuery("SELECT pkg, key, unread FROM conv", null).use { c ->
        buildList { while (c.moveToNext()) add(Triple(c.getString(0), c.getString(1), c.getInt(2))) }
    }

    /** Told whenever a conversation becomes read, by whatever route (its own notification then goes). */
    @Volatile var onRead: ((Long) -> Unit)? = null


    private val _version = MutableStateFlow(0)
    /** Ticks whenever anything a screen shows may have changed. */
    val version: StateFlow<Int> = _version
    fun bump() { _version.value++ }

    /**
     * WHICH CONVERSATION'S MESSAGES CHANGED (Jim, 2026-11-23: "responsiveness and like calm flows"). [version]
     * ticks at any change anywhere; an open conversation used to read all its messages again at every tick (a
     * message arriving in another chat, a tap on a chip). Every write to a conversation's messages also counts up
     * that conversation here, so the thread reads again only when [msgsTick] for it moved.
     */
    private val convTicks = java.util.concurrent.ConcurrentHashMap<Long, Int>()
    @Volatile private var allTick = 0
    fun msgsTick(conv: Long): Long = allTick * 1_000_003L + (convTicks[conv] ?: 0)
    private fun touched(conv: Long) { convTicks.merge(conv, 1, Int::plus) }
    private fun touchedAll() { allTick++ }
    private fun touchedMsg(msg: Long) {
        readableDatabase.rawQuery("SELECT conv FROM msg WHERE id=?", arrayOf(msg.toString())).use { if (it.moveToFirst()) touched(it.getLong(0)) }
    }

    /** The conversation on screen right now: what arrives there is already seen. */
    @Volatile var openConv: Long = -1
        set(v) { val left = field; field = v; if (left >= 0 && left != v && leaving) Thread { runCatching { sweep() } }.start() }
    /** Provisional rows of the conversation on screen are over: they go once the person has left it. */
    @Volatile private var leaving = false

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE conv(id INTEGER PRIMARY KEY, pkg TEXT NOT NULL, key TEXT NOT NULL, title TEXT NOT NULL, " +
                "grp INTEGER NOT NULL DEFAULT 0, last_time INTEGER NOT NULL DEFAULT 0, last_text TEXT NOT NULL DEFAULT '', " +
                "last_sender TEXT NOT NULL DEFAULT '', last_out INTEGER NOT NULL DEFAULT 0, unread INTEGER NOT NULL DEFAULT 0, " +
                "pinned INTEGER NOT NULL DEFAULT 0, archived INTEGER NOT NULL DEFAULT 0, draft TEXT NOT NULL DEFAULT '', addr TEXT NOT NULL DEFAULT '', context TEXT NOT NULL DEFAULT '', space TEXT NOT NULL DEFAULT '', raw TEXT NOT NULL DEFAULT '', " +
                "color TEXT NOT NULL DEFAULT '', notify INTEGER NOT NULL DEFAULT 0, remind_at INTEGER NOT NULL DEFAULT 0, remind_note TEXT NOT NULL DEFAULT '', " +
                "kind INTEGER NOT NULL DEFAULT 0, space_auto INTEGER NOT NULL DEFAULT 0, UNIQUE(pkg, key))"
        )
        db.execSQL(
            "CREATE TABLE msg(id INTEGER PRIMARY KEY, conv INTEGER NOT NULL, sender TEXT NOT NULL, text TEXT NOT NULL, " +
                "time INTEGER NOT NULL, out INTEGER NOT NULL DEFAULT 0, media TEXT, star INTEGER NOT NULL DEFAULT 0, gone INTEGER NOT NULL DEFAULT 0, was TEXT, react TEXT, react_to INTEGER, " +
                "state INTEGER NOT NULL DEFAULT 0)"
        )
        db.execSQL("CREATE INDEX msg_conv_time ON msg(conv, time)")
        v6(db)
        v7(db)
        v9(db)
        v10(db)
        v12(db)
        v13(db)
        v14(db)
        v15(db)
        v17(db)
        v18(db)
        db.execSQL("CREATE TABLE source(pkg TEXT PRIMARY KEY, included INTEGER NOT NULL DEFAULT 1, hidden INTEGER NOT NULL DEFAULT 0, reply INTEGER NOT NULL DEFAULT 0)")
        db.execSQL(ByApp.TABLE)
    }

    /**
     * v16 (2026-12-20): what was done with a conversation on a day (ByApp: the order by real use), whether an app's
     * notifications can be answered, and every group held filed under its community again, now that the line under
     * the title counts. An app a message of the person's own is held from can be answered.
     */
    private fun v16(db: SQLiteDatabase) {
        db.execSQL(ByApp.TABLE)
        db.execSQL("ALTER TABLE source ADD COLUMN reply INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE source SET reply=1 WHERE pkg IN (SELECT c.pkg FROM msg m JOIN conv c ON c.id=m.conv WHERE m.out=1)")
        data class G(val pkg: String, val kept: Communities.Kept, val filed: Boolean)
        val held = db.rawQuery("SELECT id, pkg, title, context, grp, raw, space, space_auto FROM conv WHERE kind=${Rules.MESSAGES}", null).use { c ->
            buildList { while (c.moveToNext()) {
                val title = c.getString(2)
                val line = c.getString(3).ifBlank { Communities.lineOf(title, c.getString(5), appLabel(app, c.getString(1))) }
                add(G(c.getString(1), Communities.Kept(c.getLong(0), title, line, c.getInt(4) != 0), c.getString(6).isNotEmpty() || c.getInt(7) != 0))
            } }
        }
        for ((pkg, of) in held.groupBy { it.pkg }) {
            val filed = of.filter { it.filed }.map { it.kept.id }.toSet()
            for ((id, community) in Communities.fileAll(of.map { it.kept }, appLabel(app, pkg))) if (id !in filed) db.execSQL("UPDATE conv SET space=?, space_auto=1 WHERE id=?", arrayOf(community, id))
        }
    }

    /** v12: the file a message from a WhatsApp backup refers to (Msg.ref), read from WhatsApp's folder where it lies. */
    private fun v12(db: SQLiteDatabase) { db.execSQL("ALTER TABLE msg ADD COLUMN ref TEXT") }
    /** v13: a row that is a CALL carries it (shared/Calls.kt, encoded): one row per call, updated as the call goes on. */
    private fun v13(db: SQLiteDatabase) { db.execSQL("ALTER TABLE msg ADD COLUMN call TEXT") }

    /** v15: what WhatsApp's own page shows of a message (WaPage): its id there, and the reactions drawn under it. */
    private fun v15(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE msg ADD COLUMN wid TEXT")
        db.execSQL("ALTER TABLE msg ADD COLUMN wreact TEXT")
    }

    /** v17: a message's translation, with it (Translating), so it goes when the message goes. */
    private fun v17(db: SQLiteDatabase) { db.execSQL("ALTER TABLE msg ADD COLUMN trans TEXT") }

    /**
     * v18, a linked Signal (signal/SignalRule). `heard`: every line its notifications listed, and what became of it
     * ([Heard]). `linked`: every message the link landed, by its conversation, its writer's account and its sent time
     * (Signal's own name for a message), with its row; one that nobody could be named for stands under no key.
     */
    private fun v18(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE heard(id INTEGER PRIMARY KEY AUTOINCREMENT, key TEXT NOT NULL, title TEXT NOT NULL, grp INTEGER NOT NULL, styled INTEGER NOT NULL, " +
            "sender TEXT NOT NULL, text TEXT NOT NULL, time INTEGER NOT NULL, out INTEGER NOT NULL, media TEXT, came INTEGER NOT NULL, state INTEGER NOT NULL DEFAULT 0, msg INTEGER, UNIQUE(key, time, sender, text, out))")
        db.execSQL("CREATE TABLE linked(key TEXT NOT NULL, who TEXT NOT NULL, time INTEGER NOT NULL, msg INTEGER NOT NULL, PRIMARY KEY(key, who, time))")
        db.execSQL("CREATE INDEX linked_msg ON linked(msg)")
        db.execSQL("CREATE INDEX heard_msg ON heard(msg)")
        // a row's number is given again once the row is gone: what pointed at it lets go of it with it
        db.execSQL("CREATE TRIGGER msg_gone AFTER DELETE ON msg BEGIN UPDATE heard SET state=${Heard.OVER}, msg=NULL WHERE msg=OLD.id; UPDATE linked SET msg=-1 WHERE msg=OLD.id; END")
    }

    /** v14: what became of a message that went through a linked Signal (arrived, read), and the sent times of its edits. */
    private fun v14(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE msg ADD COLUMN got INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE msg ADD COLUMN seen INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE msg ADD COLUMN revs TEXT")
    }

    private fun v7(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE skipped(id INTEGER PRIMARY KEY, time INTEGER NOT NULL, pkg TEXT NOT NULL, why TEXT NOT NULL, what TEXT NOT NULL)")
    }

    /** v9: a tile has its cell on eumeter's grid (TilePlacement), in place of an order and a size of the old grid. */
    private fun v9(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE grid ADD COLUMN gcol INTEGER NOT NULL DEFAULT -1")
        db.execSQL("ALTER TABLE grid ADD COLUMN grow INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE grid ADD COLUMN gcs INTEGER NOT NULL DEFAULT ${TilePlacement.SPAN}")
        db.execSQL("ALTER TABLE grid ADD COLUMN grs INTEGER NOT NULL DEFAULT ${TilePlacement.ROWS}")
    }

    /** v10: a tile stands on a page, as eumeter's tiles do (TilePlacement); every tile there was stays on page 0. */
    private fun v10(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE grid ADD COLUMN gpage INTEGER NOT NULL DEFAULT 0")
    }

    /** The old grid's arrangement, carried over cell for cell: every tile keeps its place and its size (TilePlacement.legacy). */
    private fun carryOldGrid(db: SQLiteDatabase) {
        val old = db.rawQuery("SELECT id, size FROM grid ORDER BY pos, id", null).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getInt(1)) } }
        TilePlacement.legacy(old.map { it.second }).forEachIndexed { i, cell ->
            db.update("grid", ContentValues().apply { put("gcol", cell.col); put("grow", cell.row); put("gcs", cell.colSpan); put("grs", cell.rowSpan) }, "id=?", arrayOf(old[i].first.toString()))
        }
    }

    private fun v6(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE grid(id INTEGER PRIMARY KEY, pos INTEGER NOT NULL, kind TEXT NOT NULL, ref TEXT NOT NULL, size INTEGER NOT NULL DEFAULT 1, UNIQUE(kind, ref))")
        db.execSQL("CREATE TABLE outbox(id INTEGER PRIMARY KEY, conv INTEGER NOT NULL, text TEXT NOT NULL, due INTEGER NOT NULL, waiting INTEGER NOT NULL DEFAULT 0)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE msg ADD COLUMN media TEXT")
            db.execSQL("ALTER TABLE conv ADD COLUMN draft TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 3) db.execSQL("ALTER TABLE source ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE conv ADD COLUMN addr TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE conv ADD COLUMN context TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE conv ADD COLUMN space TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE conv ADD COLUMN raw TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE conv ADD COLUMN color TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE conv ADD COLUMN notify INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE conv ADD COLUMN remind_at INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE conv ADD COLUMN remind_note TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE msg ADD COLUMN star INTEGER NOT NULL DEFAULT 0")
            v6(db)
        }
        if (oldVersion < 7) {
            // v7: a message its sender deleted or edited is kept and marked; a conversation is a message or an email;
            // a group filed under its community by eumessages (1) or by the person (2, never refiled).
            db.execSQL("ALTER TABLE msg ADD COLUMN gone INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE msg ADD COLUMN was TEXT")
            db.execSQL("ALTER TABLE conv ADD COLUMN kind INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE conv ADD COLUMN space_auto INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE conv SET kind=${Rules.EMAILS} WHERE pkg IN (${Rules.mailApps.joinToString(",") { "'$it'" }})")
            db.execSQL("UPDATE conv SET space_auto=2 WHERE space!=''")
            v7(db)
        }
        if (oldVersion < 8) {
            // v8: an app's line telling of a reaction is kept as it arrived and marked with its emoji and the message it is
            // about (shown as a chip there). Lines that arrived before are read the same way, once, now.
            db.execSQL("ALTER TABLE msg ADD COLUMN react TEXT")
            db.execSQL("ALTER TABLE msg ADD COLUMN react_to INTEGER")
            placeAllReactions(db)
        }
        if (oldVersion < 9) {
            // v9: the grid is eumeter's (TilePlacement); the old order and sizes become cells, nothing moves
            v9(db)
            carryOldGrid(db)
        }
        if (oldVersion < 10) v10(db)
        // v11: how a message written here went, kept WITH its row (Sending): a failed send stays "Not sent" in the
        // thread through rotation and a restart. Every earlier row reads as sent, which is what it was drawn as.
        if (oldVersion < 11) db.execSQL("ALTER TABLE msg ADD COLUMN state INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 12) v12(db)
        if (oldVersion < 13) v13(db)
        if (oldVersion < 14) v14(db)
        if (oldVersion < 15) v15(db)
        if (oldVersion < 16) v16(db)
        if (oldVersion < 17) v17(db)
        if (oldVersion < 18) v18(db)
    }

    /** Every conversation's reaction lines, read and placed (the v8 upgrade). */
    private fun placeAllReactions(db: SQLiteDatabase) {
        val convs = db.rawQuery("SELECT DISTINCT conv FROM msg", null).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
        for (conv in convs) {
            val rows = db.rawQuery("SELECT id, text, out, time, media FROM msg WHERE conv=? ORDER BY time, id", arrayOf(conv.toString())).use { c ->
                buildList { while (c.moveToNext()) add(Reactions.Row(c.getLong(0), c.getString(1), c.getInt(2) != 0, c.getLong(3), !c.isNull(4))) }
            }
            for ((row, placed) in Reactions.resolveAll(rows)) db.execSQL("UPDATE msg SET react=?, react_to=? WHERE id=?", arrayOf(placed.first, placed.second, row))
        }
    }

    /**
     * A line just written down that tells of a reaction: marked with its emoji and the message it is about
     * ([Reactions.target]), so the thread shows a chip there. Nothing about the row's words changes.
     */
    private fun placeReaction(db: SQLiteDatabase, conv: Long, row: Long, m: Incoming) {
        val r = Reactions.detect(m.text) ?: return
        val earlier = db.rawQuery(
            "SELECT id, text, out, time, media FROM msg WHERE conv=? AND react IS NULL AND id!=? ORDER BY time DESC, id DESC LIMIT 400", arrayOf(conv.toString(), row.toString()),
        ).use { c -> buildList { while (c.moveToNext()) add(Reactions.Row(c.getLong(0), c.getString(1), c.getInt(2) != 0, c.getLong(3), !c.isNull(4))) } }.asReversed()
        db.execSQL("UPDATE msg SET react=?, react_to=? WHERE id=?", arrayOf(r.emoji, Reactions.target(r, m.out, m.time, earlier), row))
    }

    // ── what is said about one message, by its sent time (a linked Signal) ──

    /** The row sent at [stamp] (its own time, or an edit's), by the person ([out]) or the other side. */
    private fun rowAt(db: SQLiteDatabase, conv: Long, stamp: Long, out: Boolean, who: String? = null): Long? = who?.let {
        // two people may write in one instant: the writer's account tells whose it is
        db.rawQuery("SELECT l.msg FROM linked l JOIN conv c ON c.key=l.key JOIN msg m ON m.id=l.msg WHERE c.id=? AND m.conv=c.id AND l.who=? AND l.time=?", arrayOf("$conv", it, "$stamp")).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
    } ?: db.rawQuery(
        "SELECT id FROM msg WHERE conv=? AND out=? AND react IS NULL AND (time=? OR (',' || revs || ',') LIKE ?) ORDER BY id LIMIT 1",
        arrayOf(conv.toString(), if (out) "1" else "0", stamp.toString(), "%,$stamp,%"),
    ).use { if (it.moveToFirst()) it.getLong(0) else null }

    /** The other side's word on the person's own messages: they arrived, or ([read]) were read, at [at]. */
    @Synchronized
    fun receipt(pkg: String, key: String, stamps: List<Long>, read: Boolean, at: Long) {
        val conv = convByKey(pkg, key)?.id ?: return
        val db = writableDatabase
        val column = if (read) "seen" else "got"
        var any = false
        for (s in stamps) rowAt(db, conv, s, out = true)?.let { db.execSQL("UPDATE msg SET $column=? WHERE id=? AND $column=0", arrayOf(at, it)); any = true }
        if (any) { touched(conv); bump() }
    }

    /** New words for the message sent at [stamp]; the earliest ones are kept (Msg.was). [rev] = the sent time the new words carry. */
    @Synchronized
    fun reword(conv: Long, stamp: Long, out: Boolean, text: String, rev: Long, who: String? = null): Boolean {
        val db = writableDatabase
        val row = rowAt(db, conv, stamp, out, who) ?: return false
        val old = db.rawQuery("SELECT text FROM msg WHERE id=?", arrayOf(row.toString())).use { it.moveToFirst(); it.getString(0) }
        db.execSQL("UPDATE msg SET text=?, was=COALESCE(was, text), revs=CASE WHEN revs IS NULL THEN ? ELSE revs || ',' || ? END WHERE id=?", arrayOf(text, rev.toString(), rev.toString(), row))
        db.execSQL("UPDATE conv SET last_text=? WHERE id=? AND last_text=? AND last_time=(SELECT time FROM msg WHERE id=?)", arrayOf(text, conv, old, row))
        touched(conv); bump()
        return true
    }

    /** The message sent at [stamp] was taken back: kept as it was, and marked. */
    @Synchronized
    fun takenBack(conv: Long, stamp: Long, out: Boolean, who: String? = null): Boolean {
        val row = rowAt(writableDatabase, conv, stamp, out, who) ?: return false
        writableDatabase.execSQL("UPDATE msg SET gone=1 WHERE id=?", arrayOf(row))
        touched(conv); bump()
        return true
    }

    /** The group whose own id is [key] is called [title]. (Its key is what it is known by: another of that name is another.) */
    @Synchronized
    fun nameGroup(pkg: String, key: String, title: String) {
        val held = convByKey(pkg, key) ?: return
        if (title.isBlank() || held.title == title) return
        writableDatabase.execSQL("UPDATE conv SET title=? WHERE id=?", arrayOf(title, held.id)); bump()
    }

    // ── a linked Signal: the link's record, and what only a notification said so far (SignalRule) ──

    /** What became of a line of a notification: WAITING for the link to catch up; SHOWN as a provisional row; OVER (the link has it, or the row stays for good); LEAVING, its row is on screen. */
    private object Heard { const val WAITING = 0; const val SHOWN = 1; const val OVER = 2; const val LEAVING = 3 }

    /**
     * Beside the messages, `linked` holds what else must be known of a round without words of anyone's: under no key, an
     * instant of which the link had something it could not lay to its writer's words (its writer, if known); that a
     * round met such a thing at all ([SHUT]); and up to which noted line one left the plain line for something ([LINE]); under "~" and a digest,
     * a notification's line that is over, with when it came.
     */
    private val SHUT = "!shut"; private val LINE = "!line"
    private fun met(what: String, upTo: Long = 0) = writableDatabase.execSQL("INSERT OR IGNORE INTO linked(key, who, time, msg) VALUES('', ?, ?, -1)", arrayOf(what, upTo))
    private fun hasMet(what: String): Long = readableDatabase.rawQuery("SELECT COALESCE(MAX(time), -1) FROM linked WHERE key='' AND who=?", arrayOf(what)).use { it.moveToFirst(); it.getLong(0) }
    private val ofLink = "(l.key GLOB 'aci:*' OR l.key GLOB 'grp:*')"

    /**
     * The link has brought as many messages of a waiting line's very instant as notifications list, and none it could not
     * open: no need to connect afresh for it, nor to show it meanwhile. Only that: whether it is over, the server's word says ([settle]).
     */
    private val brought = "(NOT EXISTS(SELECT 1 FROM linked l WHERE l.key='' AND l.time=heard.time) AND " +
        "(SELECT COUNT(*) FROM linked l WHERE l.time=heard.time AND $ofLink AND (l.key GLOB 'grp:*')=heard.grp) >= (SELECT COUNT(*) FROM heard g WHERE g.time=heard.time AND g.grp=heard.grp))"

    private fun digest(key: String, time: Long, sender: String, text: String, out: Boolean): String = "~" + java.util.Base64.getEncoder().encodeToString(
        java.security.MessageDigest.getInstance("SHA-256").digest(listOf(key, "$time", sender, text, "$out").joinToString("\u0000").toByteArray()))
    private fun finished(digest: String, came: Long) = writableDatabase.execSQL("INSERT OR IGNORE INTO linked(key, who, time, msg) VALUES(?, '', ?, -1)", arrayOf(digest, came))

    /** Lines that are over keep no words: only a digest, so that the same line is known when it is listed again. */
    private fun tidy() {
        val db = writableDatabase
        val over = db.rawQuery("SELECT id, key, time, sender, text, out, came FROM heard WHERE state=${Heard.OVER}", null).use { c ->
            buildList { while (c.moveToNext()) add(Triple(c.getLong(0), digest(c.getString(1), c.getLong(2), c.getString(3), c.getString(4), c.getInt(5) != 0), c.getLong(6))) } }
        for ((id, d, came) in over) { finished(d, came); db.execSQL("DELETE FROM heard WHERE id=?", arrayOf(id)) }
    }

    /** Lands a message of the link's, known by [key], its writer's account [who] and its sent time (the first of [p]'s). One that is here already only gets words where it had none. */
    @Synchronized
    fun land(p: Parsed, who: String, nothing: String): Landed = whole {
        val db = writableDatabase; val m = p.messages.first()
        val known = db.rawQuery("SELECT msg FROM linked WHERE key=? AND who=? AND time=?", arrayOf(p.key, who, "${m.time}")).use { if (it.moveToFirst()) it.getLong(0) else null }
        if (known != null) {
            // (a row the person deleted stays deleted)
            val conv = db.rawQuery("SELECT conv FROM msg WHERE id=? AND text=?", arrayOf("$known", nothing)).use { if (it.moveToFirst()) it.getLong(0) else -1L }
            if (conv < 0 || m.text == nothing) return@whole Landed(convByKey(SIGNAL, p.key)?.id ?: -1, 0)
            db.execSQL("UPDATE conv SET last_text=?, last_sender=? WHERE id=? AND last_text=? AND last_time=?", arrayOf(m.text, m.sender, conv, nothing, m.time))
            db.execSQL("UPDATE msg SET text=?, sender=? WHERE id=?", arrayOf(m.text, m.sender, known))
            db.execSQL("DELETE FROM linked WHERE key='' AND who=? AND time=?", arrayOf(who, m.time))
            placeReaction(db, conv, known, m)
            touched(conv); bump()
            val more = if (p.messages.size > 1) ingest(SIGNAL, p.copy(messages = p.messages.drop(1))).rows else emptyList()
            return@whole Landed(conv, if (!m.out && conv != openConv && conv(conv)?.let { it.unread > 0 && it.notify != 1 } == true) 1 else 0, listOf(known) + more)
        }
        if (m.text == nothing) met(LINE, top("heard"))
        // landed by a version that kept no such list, and handed over once more
        val old = convByKey(SIGNAL, p.key)?.let { c -> db.rawQuery("SELECT id FROM msg WHERE conv=? AND time=? AND sender=? AND text=? AND id NOT IN (SELECT msg FROM linked)", arrayOf("${c.id}", "${m.time}", m.sender, m.text)).use { if (it.moveToFirst()) c.id to it.getLong(0) else null } }
        val l = if (old != null) Landed(old.first, 0) else ingest(SIGNAL, p)
        db.execSQL("INSERT OR IGNORE INTO linked(key, who, time, msg) VALUES(?, ?, ?, ?)", arrayOf(p.key, who, m.time, old?.second ?: l.rows.firstOrNull() ?: -1))
        l
    }

    /** All of [what], or nothing of it. */
    private fun <T> whole(what: () -> T): T {
        val db = writableDatabase; db.beginTransaction()
        try { return what().also { db.setTransactionSuccessful() } } finally { db.endTransaction() }
    }

    /** The line [nothing] standing for what [who] sent at [time], with its conversation's key. */
    fun lineFor(who: String, time: Long, nothing: String): Pair<Long, String>? = readableDatabase.rawQuery(
        "SELECT m.id, l.key FROM linked l JOIN msg m ON m.id=l.msg WHERE l.who=? AND l.time=? AND m.text=?", arrayOf(who, "$time", nothing)).use { if (it.moveToFirst()) it.getLong(0) to it.getString(1) else null }

    /** That line ([row]) goes, if it still says nothing. */
    fun dropLine(row: Long, nothing: String) { readableDatabase.rawQuery("SELECT conv FROM msg WHERE id=? AND text=?", arrayOf("$row", nothing)).use { if (it.moveToFirst()) it.getLong(0) else null }?.let { removeRow(it, row) } }

    /** The link got something sent at [time] (by [who], if it can be told) whose words it does not have: what notifications say of it, and beside it, stays ([settle]). */
    @Synchronized
    fun unplaced(time: Long, who: String = "") {
        writableDatabase.execSQL("INSERT OR IGNORE INTO linked(key, who, time, msg) VALUES('', ?, ?, -1)", arrayOf(who, time)); met(SHUT)
    }
    /** The link landed something sent at [time]. */
    fun landed(time: Long): Boolean = readableDatabase.rawQuery("SELECT 1 FROM linked l WHERE l.time=? AND $ofLink LIMIT 1", arrayOf("$time")).use { it.moveToFirst() }

    /** Takes down what a notification of the linked Signal lists, apart from the conversations: true = there is something in it to be waited for. [over] = only so that it is known. */
    @Synchronized
    fun hear(p: Parsed, came: Long, over: Boolean = false): Boolean {
        val db = writableDatabase; var new = false
        for (m in p.messages) {
            if (db.rawQuery("SELECT 1 FROM heard WHERE key=? AND time=? AND sender=? AND text=? AND out=?", arrayOf(p.key, "${m.time}", m.sender, m.text, if (m.out) "1" else "0")).use { it.moveToFirst() }) {
                new = new || db.rawQuery("SELECT 1 FROM heard WHERE key=? AND time=? AND state=${Heard.WAITING}", arrayOf(p.key, "${m.time}")).use { it.moveToFirst() }
                // listed again: a picture it has only now goes with it
                val at = arrayOf(p.key, "${m.time}", m.sender, m.text)
                if (m.media != null) {
                    db.execSQL("UPDATE heard SET media=? WHERE key=? AND time=? AND sender=? AND text=? AND media IS NULL AND state=${Heard.WAITING}", arrayOf(m.media, *at))
                    db.rawQuery("SELECT msg FROM heard WHERE key=? AND time=? AND sender=? AND text=? AND state=${Heard.SHOWN}", at).use { if (it.moveToFirst()) it.getLong(0) else null }?.let { picture(it, m.media) }
                    dropFile(m.media)
                }
                continue
            }
            val d = digest(p.key, m.time, m.sender, m.text, m.out)
            if (db.rawQuery("SELECT 1 FROM linked WHERE key=?", arrayOf(d)).use { it.moveToFirst() }) { m.media?.let(::dropFile); continue }
            if (over) { finished(d, came); continue }
            db.insert("heard", null, ContentValues().apply {
                put("key", p.key); put("title", p.title); put("grp", if (p.group) 1 else 0); put("styled", if (p.styled) 1 else 0)
                put("sender", m.sender); put("text", m.text); put("time", m.time); put("out", if (m.out) 1 else 0); put("media", m.media); put("came", came); put("state", Heard.WAITING)
            })
            new = true
        }
        db.execSQL("DELETE FROM linked WHERE key GLOB '~*' AND time<?", arrayOf(came - 90 * MailTime.DAY))
        return new
    }

    /** Where the notifications stand now: what [settle] may speak of once a connection begun now has brought all that was queued. */
    @Synchronized
    fun mark(): Long = top("heard")
    private fun top(table: String): Long = readableDatabase.rawQuery("SELECT COALESCE(MAX(id), 0) FROM $table", null).use { it.moveToFirst(); it.getLong(0) }
    /** Something waits for the server's word: a provisional row, or a line the link has not brought. */
    fun unsettled(): Boolean = readableDatabase.rawQuery("SELECT 1 FROM heard WHERE state=${Heard.SHOWN} OR (state=${Heard.WAITING} AND NOT $brought) LIMIT 1", null).use { it.moveToFirst() }
    fun provisional(): Boolean = readableDatabase.rawQuery("SELECT 1 FROM heard WHERE state=${Heard.SHOWN} LIMIT 1", null).use { it.moveToFirst() }

    /** The link is not bringing them: what waited since [before] or longer stands as provisional rows, in the notification's own conversation. */
    @Synchronized
    fun reveal(before: Long = Long.MAX_VALUE): List<Pair<String, Landed>> = show("came<=$before")
    private fun show(which: String): List<Pair<String, Landed>> = whole {
        val db = writableDatabase
        data class W(val id: Long, val key: String, val title: String, val group: Boolean, val styled: Boolean, val m: Incoming)
        val waiting = db.rawQuery("SELECT id, key, title, grp, styled, sender, text, time, out, media FROM heard WHERE state=${Heard.WAITING} AND NOT $brought AND ($which) ORDER BY id", null).use { c ->
            buildList { while (c.moveToNext()) add(W(c.getLong(0), c.getString(1), c.getString(2), c.getInt(3) != 0, c.getInt(4) != 0, Incoming(c.getString(5), c.getString(6), c.getLong(7), c.getInt(8) != 0, c.getString(9)))) }
        }
        waiting.groupBy { it.key }.map { (key, of) ->
            val last = of.last(); val top = top("msg")
            val l = ingest(SIGNAL, Parsed(key, last.title, last.group, last.styled, of.map { it.m }, byKey = true))
            for (w in of) {
                val row = db.rawQuery("SELECT id FROM msg WHERE conv=? AND id>? AND time=? AND sender=? AND text=?", arrayOf("${l.conv}", "$top", "${w.m.time}", w.m.sender, w.m.text)).use { if (it.moveToFirst()) it.getLong(0) else null }
                // (null: it stood there already, from before the link: it stays)
                db.execSQL("UPDATE heard SET state=?, msg=? WHERE id=?", arrayOf(if (row != null) Heard.SHOWN else Heard.OVER, row, w.id))
            }
            key to l
        }.also { tidy() }
    }

    /**
     * The link has brought all there was when [mark] was read. What notifications had said by then is over: the message is in
     * the link's record, or a line in its place. But words that could be read here never go for a line that says to open Signal:
     * where the link met something it could not open or show, the provisional rows of that round stay, all of them (nothing
     * tells for certain which is which), and what waited unseen is shown if it was something it could not open. So does a
     * notification that came so long ago that the server may have let its copy go. An answer written in a provisional
     * conversation stays there: nothing says for certain that Signal has sent it on. Returns the conversations changed.
     */
    @Synchronized
    fun settle(mark: Long, now: Long): Set<Long> {
        val db = writableDatabase
        val shut = hasMet(SHUT) >= 0; val line = hasMet(LINE)
        val keep = if (shut) "1" else "came<${now - 25 * MailTime.DAY} OR time IN (SELECT time FROM linked WHERE key='')"
        show("id<=$mark AND ($keep)")
        db.execSQL("UPDATE heard SET state=${Heard.OVER}, msg=NULL WHERE id<=? AND state=${Heard.SHOWN} AND ($keep OR id<=$line)", arrayOf(mark))
        val pictures = db.rawQuery("SELECT media FROM heard WHERE id<=? AND state=${Heard.WAITING} AND media IS NOT NULL", arrayOf("$mark")).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        db.execSQL("UPDATE heard SET state=${Heard.OVER} WHERE id<=? AND state=${Heard.WAITING}", arrayOf(mark))
        pictures.forEach(::dropFile)
        db.execSQL("UPDATE heard SET state=${Heard.LEAVING} WHERE state=${Heard.SHOWN} AND id<=?", arrayOf(mark))
        // (what came since this connection began may be about the very thing it could not open: the next round still knows of it)
        if (!db.rawQuery("SELECT 1 FROM heard WHERE id>? LIMIT 1", arrayOf("$mark")).use { it.moveToFirst() }) db.execSQL("DELETE FROM linked WHERE key='' AND who='$SHUT'")
        db.execSQL("DELETE FROM linked WHERE key='' AND who='$LINE'")
        return sweep()
    }

    /** Provisional rows that are over go, and a conversation that held nothing else with them; not from under the eyes of who is reading it. */
    @Synchronized
    fun sweep(): Set<Long> {
        val db = writableDatabase
        val rows = db.rawQuery("SELECT h.id, m.id, m.conv, m.media FROM heard h LEFT JOIN msg m ON m.id=h.msg WHERE h.state=${Heard.LEAVING}", null).use { c ->
            buildList { while (c.moveToNext()) add(listOf(c.getLong(0), if (c.isNull(1)) -1L else c.getLong(1), if (c.isNull(2)) -1L else c.getLong(2)) to c.getString(3)) } }
        leaving = rows.any { it.first[2] >= 0 && it.first[2] == openConv }
        val gone = rows.filter { it.first[2] < 0 || it.first[2] != openConv }
        for ((r, media) in gone) {
            if (r[1] >= 0) { removeRow(r[2], r[1]); media?.let(::dropFile) }
            db.execSQL("UPDATE heard SET state=${Heard.OVER}, msg=NULL WHERE id=?", arrayOf(r[0]))
        }
        val convs = gone.mapNotNull { it.first[2].takeIf { c -> c >= 0 } }.toSet()
        for (c in convs) if (db.rawQuery("SELECT 1 FROM conv WHERE id=? AND draft='' AND pinned=0 AND notify=0 AND remind_at=0 AND NOT EXISTS(SELECT 1 FROM outbox WHERE conv=?) AND NOT EXISTS(SELECT 1 FROM msg WHERE conv=?)", arrayOf("$c", "$c", "$c")).use { it.moveToFirst() }) deleteConv(c)
        tidy()
        return convs
    }

    /** Linked anew, or no longer: nothing will bring them now, so every provisional row stays for good. */
    @Synchronized
    fun keepHeard() { reveal(); writableDatabase.execSQL("UPDATE heard SET state=${Heard.OVER}, msg=NULL WHERE state!=${Heard.OVER}"); tidy() }

    /** A row goes, and out of the unread count when it was one of the unread. */
    @Synchronized
    fun removeRow(conv: Long, row: Long) {
        val unread = conv(conv)?.unread ?: 0
        val counted = unread > 0 && writableDatabase.rawQuery("SELECT 1 FROM (SELECT id FROM msg WHERE conv=? AND out=0 ORDER BY time DESC, id DESC LIMIT $unread) WHERE id=?", arrayOf("$conv", "$row")).use { it.moveToFirst() }
        if (counted) writableDatabase.execSQL("UPDATE conv SET unread=unread-1 WHERE id=?", arrayOf(conv))
        deleteMsg(row)
    }
    /** A kept picture goes when neither a row nor a waiting line has it. */
    private fun dropFile(name: String) { if (!readableDatabase.rawQuery("SELECT 1 FROM msg WHERE media=? UNION ALL SELECT 1 FROM heard WHERE media=? AND state=${Heard.WAITING} LIMIT 1", arrayOf(name, name)).use { it.moveToFirst() }) java.io.File(mediaDir, name).delete() }

    /** Row [msg]'s picture has come. */
    @Synchronized
    fun picture(msg: Long, name: String) { writableDatabase.execSQL("UPDATE msg SET media=? WHERE id=? AND media IS NULL", arrayOf(name, msg)); touchedMsg(msg); bump() }

    /** The message sent at [stamp], for the words a reaction's line quotes. */
    fun messageAt(conv: Long, stamp: Long, out: Boolean, who: String? = null): Msg? = rowAt(readableDatabase, conv, stamp, out, who)?.let { r ->
        readableDatabase.rawQuery("SELECT $msgCols FROM msg WHERE id=?", arrayOf(r.toString())).use { if (it.moveToFirst()) msg(it) else null }
    }

    /** A reaction whose message is known for certain: its line placed on [target], not on whichever message its words fit. */
    @Synchronized
    fun placeOn(conv: Long, time: Long, line: String, emoji: String, target: Long) {
        writableDatabase.execSQL("UPDATE msg SET react=?, react_to=? WHERE conv=? AND time=? AND text=? AND id!=?", arrayOf(emoji, target, conv, time, line, target))
        touched(conv); bump()
    }

    // ── writing ─────────────────────────────────────────────────────────────

    /**
     * Lands what a notification carried. [change] = what this posting says
     * happened to messages an earlier posting of the same notification listed
     * ([Rules.compare]): a message its sender took back is KEPT and marked,
     * never removed and never overwritten by the app's "this message was
     * deleted"; an edited one takes its new words and keeps the old.
     */
    @Synchronized
    fun ingest(pkg: String, p: Parsed, change: Rules.Change? = null): Landed {
        val db = writableDatabase
        var changed = false
        var id: Long
        var fresh = 0
        var readNow = false
        val rows = ArrayList<Long>()
        // the link's own: known by its writer and sent time (land), so nothing of what follows is asked about its words
        val certain = p.own && p.byKey
        db.beginTransaction()
        try {
            db.execSQL("INSERT OR IGNORE INTO source(pkg, included) VALUES(?, 1)", arrayOf(pkg))
            id = db.rawQuery("SELECT id FROM conv WHERE pkg=? AND key=?", arrayOf(pkg, p.key)).use { if (it.moveToFirst()) it.getLong(0) else -1L }
            if (id < 0 && !p.byKey && !p.key.startsWith("t:")) {
                // A conversation first known only by its name (an import, an app that named no conversation id yet)
                // is the same conversation once its real id shows up: adopt it rather than start a twin.
                id = db.rawQuery("SELECT id FROM conv WHERE pkg=? AND key=?", arrayOf(pkg, "t:" + p.title)).use { if (it.moveToFirst()) it.getLong(0) else -1L }
                if (id >= 0) db.update("conv", ContentValues().apply { put("key", p.key) }, "id=?", arrayOf(id.toString()))
            }
            if (id < 0) {
                val used = prefs.getLong("convTop", 0)
                id = db.insert("conv", null, ContentValues().apply {
                    if (used >= top("conv")) put("id", used + 1)
                    put("pkg", pkg); put("key", p.key); put("title", p.title); put("grp", if (p.group) 1 else 0); put("kind", p.kind)
                })
                changed = true
            }
            // a group first seen without its community written anywhere is filed once a notification says it
            // (never one the person filed or took out themselves: fileUnderCommunity asks space_auto=0 and no space)
            if (p.kind == Rules.MESSAGES && (changed || p.context.isNotBlank())) fileUnderCommunity(db, id, pkg, p)
            val stoodIn = HashSet<Rules.Sig>()
            if (change != null) {
                for (g in change.gone) if (markGone(db, id, g.time, g.sender, g.text)) changed = true
                for ((old, new) in change.reworded) {
                    db.execSQL(
                        "UPDATE msg SET text=?, was=COALESCE(was, text) WHERE conv=? AND time=? AND sender=? AND text=?",
                        arrayOf(new.text, id, old.time, old.sender, old.text),
                    )
                    changed = true
                }
                stoodIn += change.stoodIn
            }
            var newest: Incoming? = null
            val sorted = p.messages.sortedBy { it.time }
            val sigs = sorted.map { Rules.Sig(it.time, it.sender, it.text, it.out) }
            for ((i, m) in sorted.withIndex()) {
                if (sigs[i] in stoodIn) continue
                // the n-th of several alike (photos sent together): as many messages, not one (Landing.fresh)
                val nth = Landing.nth(sigs, i)
                if (!certain && !has(db, id, m, nth) && Rules.isTombstone(m.text)) {
                    // "This message was deleted" where a message stood: the message we hold stays as it arrived, marked.
                    // (With nothing held for that instant — it came and went while eumessages was not listening — the line is kept as the mark.)
                    val held = db.rawQuery("SELECT COUNT(*) FROM msg WHERE conv=? AND time=? AND sender=?", arrayOf(id.toString(), m.time.toString(), m.sender)).use { it.moveToFirst() && it.getInt(0) > 0 }
                    if (held) db.execSQL("UPDATE msg SET gone=1 WHERE conv=? AND time=? AND sender=?", arrayOf(id, m.time, m.sender))
                    else db.insert("msg", null, ContentValues().apply {
                        put("conv", id); put("sender", m.sender); put("text", m.text); put("time", m.time); put("out", if (m.out) 1 else 0); put("gone", 1)
                    })
                    changed = true
                    continue
                }
                if (!certain && has(db, id, m, nth)) {
                    // the same message, now with its picture (the n-th of several alike takes the n-th's)
                    if (m.media != null) db.execSQL(
                        "UPDATE msg SET media=? WHERE media IS NULL AND id=(SELECT id FROM msg WHERE conv=? AND time=? AND sender=? AND text=? ORDER BY id LIMIT 1 OFFSET $nth)",
                        arrayOf(m.media, id, m.time, m.sender, m.text),
                    ).also { changed = true }
                    continue
                }
                if (!certain && m.out && sentFromHere(db, id, m)) {
                    // the app lists the person's own words: what was handed to it (or was still going) did go
                    db.execSQL("UPDATE msg SET state=${Sending.SENT} WHERE conv=? AND out=1 AND text=? AND state IN (${Sending.SENDING}, ${Sending.HANDED})", arrayOf(id, m.text))
                    changed = true
                    continue
                }
                if (!m.out && !p.own && echoOfMine(db, id, m)) continue
                if (!p.styled && sameAsLatest(db, id, m)) continue
                // WhatsApp's page wrote it down first (to the minute): that row is this message, now to the second (WaPage.twin)
                if (pageTwin(db, id, m)) { changed = true; continue }
                val row = db.insert("msg", null, ContentValues().apply {
                    put("conv", id); put("sender", m.sender); put("text", m.text); put("time", m.time); put("out", if (m.out) 1 else 0); put("media", m.media)
                })
                if (row >= 0) { rows += row; placeReaction(db, id, row, m) }
                changed = true
                if (!m.out) fresh++
                if (newest == null || m.time >= newest.time) newest = m
            }
            val cv = ContentValues()
            if (p.title.isNotBlank()) { cv.put("title", p.title); cv.put("grp", if (p.group) 1 else 0) }
            if (p.addr.isNotBlank()) cv.put("addr", p.addr)
            if (p.context.isNotBlank()) cv.put("context", p.context)
            if (p.raw.isNotBlank()) cv.put("raw", p.raw)
            val lastTime = db.rawQuery("SELECT last_time FROM conv WHERE id=?", arrayOf(id.toString())).use { if (it.moveToFirst()) it.getLong(0) else 0L }
            // the conversation's place in the list goes by a time that could be true (MailTime): a message carrying
            // an impossible one (a mail dated 1970, or next century) counts as arriving now, and a last time
            // kept from before this rule that cannot be never holds newer messages off
            val now = System.currentTimeMillis()
            val newestAt = newest?.let { MailTime.shown(it.time, now, now) } ?: 0L
            if (newest != null && newestAt >= MailTime.kept(lastTime, now)) {
                cv.put("last_time", newestAt); cv.put("last_text", newest.text)
                cv.put("last_sender", newest.sender); cv.put("last_out", if (newest.out) 1 else 0)
            }
            cv.put("kind", p.kind)
            if (cv.size() > 0) db.update("conv", cv, "id=?", arrayOf(id.toString()))
            // The newest thing the app lists is the person's own message: they have answered — here, in the app or on
            // another device — so nothing in this conversation is unread, and nothing in this posting is news.
            if (p.styled && p.messages.maxByOrNull { it.time }?.out == true) {
                fresh = 0
                val unread = db.rawQuery("SELECT unread FROM conv WHERE id=?", arrayOf(id.toString())).use { if (it.moveToFirst()) it.getInt(0) else 0 }
                if (unread > 0) { db.execSQL("UPDATE conv SET unread=0 WHERE id=?", arrayOf(id)); readNow = true; changed = true }
            }
            if (fresh > 0) {
                // news brings a conversation back out of the archive
                // a MUTED conversation takes its messages in without raising anything: no notification, and it stays
                // archived if it was. It still counts them (a grey count on its row, out of the inbox's total), so
                // "muted" never means "I can't tell anything came" (it used to drop the count entirely).
                val quiet = db.rawQuery("SELECT notify FROM conv WHERE id=?", arrayOf(id.toString())).use { it.moveToFirst() && it.getInt(0) == 1 }
                if (quiet) { if (id != openConv) db.execSQL("UPDATE conv SET unread=unread+? WHERE id=?", arrayOf(fresh, id)); fresh = 0 }
                else if (id == openConv) db.execSQL("UPDATE conv SET archived=0 WHERE id=?", arrayOf(id))
                else db.execSQL("UPDATE conv SET unread=unread+?, archived=0 WHERE id=?", arrayOf(fresh, id))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        if (changed) { touched(id); bump() }
        if (readNow) onRead?.invoke(id)
        // (a switched-off category does not get here from a notification; an import into one raises nothing)
        return Landed(id, if (id == openConv || !shows(p.kind)) 0 else fresh, rows)
    }

    private fun markGone(db: SQLiteDatabase, conv: Long, time: Long, sender: String, text: String): Boolean {
        val had = db.rawQuery("SELECT 1 FROM msg WHERE conv=? AND time=? AND sender=? AND text=? AND gone=0 LIMIT 1", arrayOf(conv.toString(), time.toString(), sender, text)).use { it.moveToFirst() }
        if (had) db.execSQL("UPDATE msg SET gone=1 WHERE conv=? AND time=? AND sender=? AND text=?", arrayOf(conv, time, sender, text))
        return had
    }

    /**
     * A group is filed under its community, from its title or the line under it ([Communities.fileUnder]) — and the
     * community's other groups, seen earlier and not yet filed, with it. The same line under a chat of two says it is
     * the account and no community: what was filed by it comes out again.
     * Never touches a conversation the person filed (or unfiled) themselves.
     */
    private fun fileUnderCommunity(db: SQLiteDatabase, id: Long, pkg: String, p: Parsed) {
        if (!p.group) {
            if (p.context.isNotBlank()) db.execSQL(
                "UPDATE conv SET space='', space_auto=0 WHERE pkg=? AND space_auto=1 AND space=? COLLATE NOCASE AND instr(title, space)!=1", arrayOf(pkg, p.context.trim()),
            )
            return
        }
        if (p.context.isBlank() && Communities.parse(p.title) == null) return
        val others = db.rawQuery("SELECT id, title FROM conv WHERE pkg=? AND grp=1 AND id!=?", arrayOf(pkg, id.toString())).use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) }
        }
        val alone = db.rawQuery("SELECT DISTINCT context FROM conv WHERE pkg=? AND grp=0 AND context!=''", arrayOf(pkg)).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        val speakers = p.messages.map { it.sender }.filter { it.isNotEmpty() && it != p.context }
        val community = Communities.fileUnder(p.title, p.context, others.map { it.second }, alone, appLabel(app, pkg), speakers) ?: return
        val siblings = others.filter { Communities.parse(it.second)?.community == community }.map { it.first }
        for (c in siblings + id) db.execSQL("UPDATE conv SET space=?, space_auto=1 WHERE id=? AND space_auto=0 AND space=''", arrayOf(community, c))
    }

    /**
     * The person's own message coming back under somebody's name: an app
     * that lists the reply it was just handed with a sender eumessages could
     * not tell was "the user". The same words within seconds of sending them
     * from here are that reply, not news.
     */
    private fun echoOfMine(db: SQLiteDatabase, conv: Long, m: Incoming): Boolean =
        db.rawQuery("SELECT time FROM msg WHERE conv=? AND out=1 AND text=? ORDER BY time DESC LIMIT 1", arrayOf(conv.toString(), m.text)).use {
            it.moveToFirst() && abs(it.getLong(0) - m.time) < 20_000
        }

    /** The notification of a live conversation dropped these messages without replacing them: marked deleted by their sender, kept. */
    @Synchronized
    fun markGone(pkg: String, key: String, gone: List<Rules.Sig>) {
        val id = readableDatabase.rawQuery("SELECT id FROM conv WHERE pkg=? AND key=?", arrayOf(pkg, key)).use { if (it.moveToFirst()) it.getLong(0) else return }
        var any = false
        for (g in gone) if (markGone(writableDatabase, id, g.time, g.sender, g.text)) any = true
        if (any) { touched(id); bump() }
    }

    // ── what was passed over ────────────────────────────────────────────────

    /** Keeps the last forty notifications that looked like messages and were not taken as one — so the person can see how an app described them. */
    fun noteSkipped(pkg: String, why: String, what: String) {
        val db = writableDatabase
        val same = db.rawQuery("SELECT what FROM skipped WHERE pkg=? ORDER BY id DESC LIMIT 1", arrayOf(pkg)).use { it.moveToFirst() && it.getString(0) == what }
        if (same) return
        db.insert("skipped", null, ContentValues().apply { put("time", System.currentTimeMillis()); put("pkg", pkg); put("why", why); put("what", what) })
        db.execSQL("DELETE FROM skipped WHERE id NOT IN (SELECT id FROM skipped ORDER BY id DESC LIMIT 40)")
    }
    fun skipped(): List<Skipped> = readableDatabase.rawQuery("SELECT time, pkg, why, what FROM skipped ORDER BY id DESC", null).use { c ->
        buildList { while (c.moveToNext()) add(Skipped(c.getLong(0), c.getString(1), c.getString(2), c.getString(3))) }
    }

    // ── calls (shared/Calls.kt: routed, never carried) ───────────────────────

    /**
     * Lands a call seen in [pkg]'s notification: in the conversation with that person (by the app's own id for the
     * chat when the notification gave one, else their number, else their name — a new one when there is none), as
     * ONE row per call (Calls.place): a call seen again updates its row. Returns the row, or -1.
     * A call the person missed is news (unread, the list's top); a call ringing or under way is not — the app rings
     * for itself, and eumessages never raises its own notification for a call.
     */
    @Synchronized
    fun ingestCall(pkg: String, key: String?, title: String, addr: String, group: Boolean, c: Calls.Call, at: Long): Long {
        val db = writableDatabase
        val conv = (key?.let { k -> db.rawQuery("SELECT id FROM conv WHERE pkg=? AND key=?", arrayOf(pkg, k)).use { if (it.moveToFirst()) it.getLong(0) else null } })
            ?: if (group) db.rawQuery("SELECT id FROM conv WHERE pkg=? AND title=? ORDER BY last_time DESC LIMIT 1", arrayOf(pkg, title)).use { if (it.moveToFirst()) it.getLong(0) else null }
                ?: db.insert("conv", null, ContentValues().apply { put("pkg", pkg); put("key", key ?: "t:$title"); put("title", title); put("grp", 1) }).also { db.execSQL("INSERT OR IGNORE INTO source(pkg, included) VALUES(?, 1)", arrayOf(pkg)) }
            else convForPerson(pkg, title, addr)
        if (conv < 0) return -1
        val kept = db.rawQuery("SELECT id, time, call FROM msg WHERE conv=? AND call IS NOT NULL ORDER BY time DESC, id DESC LIMIT 6", arrayOf(conv.toString())).use { cur ->
            buildList { while (cur.moveToNext()) Calls.decode(cur.getString(2))?.let { add(Calls.Kept(cur.getLong(0), cur.getLong(1), it)) } }
        }
        val place = Calls.place(kept, c, at)
        val before = kept.firstOrNull { it.id == place.update }?.call
        val call = place.call
        val line = Calls.line(call)
        val sender = if (call.out) "" else call.who
        var row = place.update ?: -1L
        db.beginTransaction()
        try {
            if (row >= 0) {
                db.update("msg", ContentValues().apply { put("call", Calls.encode(call)); put("text", line); put("sender", sender); put("out", if (call.out) 1 else 0) }, "id=?", arrayOf(row.toString()))
            } else {
                row = db.insert("msg", null, ContentValues().apply {
                    put("conv", conv); put("sender", sender); put("text", line); put("time", at); put("out", if (call.out) 1 else 0); put("call", Calls.encode(call))
                })
            }
            relastCall(db, conv)
            if (Calls.isNews(before, call) && conv != openConv) {
                val quiet = db.rawQuery("SELECT notify FROM conv WHERE id=?", arrayOf(conv.toString())).use { it.moveToFirst() && it.getInt(0) == 1 }
                db.execSQL(if (quiet) "UPDATE conv SET unread=unread+1 WHERE id=?" else "UPDATE conv SET unread=unread+1, archived=0 WHERE id=?", arrayOf(conv))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        touched(conv); touchedMsg(row); bump()
        return row
    }

    /** A call's notification went (Calls.ended): a call still ringing or under way is over; a missed one stays missed. */
    @Synchronized
    fun endCall(row: Long) {
        val db = writableDatabase
        val (conv, call) = db.rawQuery("SELECT conv, call FROM msg WHERE id=?", arrayOf(row.toString())).use { if (it.moveToFirst()) it.getLong(0) to Calls.decode(it.getString(1)) else return }
        call ?: return
        val over = Calls.ended(call)
        if (over == call) return
        db.update("msg", ContentValues().apply { put("call", Calls.encode(over)); put("text", Calls.line(over)) }, "id=?", arrayOf(row.toString()))
        relastCall(db, conv)
        touched(conv); touchedMsg(row); bump()
    }

    /**
     * When the listener (re)binds: a call held as ringing, under way or in a voice channel whose notification is no
     * longer up ([up] = the rows still shown) ended while eumessages was not listening — it is said as over, never
     * left "ringing" for ever.
     */
    @Synchronized
    fun settleCalls(up: Set<Long>) {
        val live = readableDatabase.rawQuery("SELECT id, call FROM msg WHERE call IS NOT NULL AND time>?", arrayOf((System.currentTimeMillis() - 2 * MailTime.DAY).toString())).use { c ->
            buildList { while (c.moveToNext()) if (Calls.decode(c.getString(1))?.live == true && c.getLong(0) !in up) add(c.getLong(0)) }
        }
        for (r in live) endCall(r)
    }

    /** A call row is the conversation's last line when it is the newest thing there (its words as they now stand). */
    private fun relastCall(db: SQLiteDatabase, conv: Long) {
        db.rawQuery("SELECT time, text, sender, out FROM msg WHERE conv=? AND react IS NULL ORDER BY time DESC, id DESC LIMIT 1", arrayOf(conv.toString())).use { c ->
            if (c.moveToFirst()) db.update("conv", ContentValues().apply {
                put("last_time", c.getLong(0)); put("last_text", c.getString(1)); put("last_sender", c.getString(2)); put("last_out", c.getInt(3))
            }, "id=?", arrayOf(conv.toString()))
        }
    }

    /**
     * The thread for a person chosen under New: the conversation already
     * held with that number or address in that app, else the one of that
     * name, else a new, empty one (known by name until the app names it).
     */
    @Synchronized
    fun convForPerson(pkg: String, name: String, addr: String, kind: Int = Rules.MESSAGES): Long {
        val db = writableDatabase
        fun tail(a: String) = if ('@' in a) a.lowercase() else a.filter { it.isDigit() }.takeLast(9).takeIf { it.length == 9 }
        val mine = tail(addr)
        if (mine != null) db.rawQuery("SELECT id, addr FROM conv WHERE pkg=? AND grp=0 AND addr!='' ORDER BY last_time DESC", arrayOf(pkg)).use { c ->
            while (c.moveToNext()) if (tail(c.getString(1)) == mine) return c.getLong(0)
        }
        val title = name.ifBlank { addr }
        db.rawQuery("SELECT id FROM conv WHERE pkg=? AND grp=0 AND (key=? OR title=?) ORDER BY last_time DESC LIMIT 1", arrayOf(pkg, "t:$title", title)).use { c ->
            if (c.moveToFirst()) {
                val id = c.getLong(0)
                if (addr.isNotBlank()) db.execSQL("UPDATE conv SET addr=? WHERE id=? AND addr=''", arrayOf(addr, id))
                return id
            }
        }
        db.execSQL("INSERT OR IGNORE INTO source(pkg, included) VALUES(?, 1)", arrayOf(pkg))
        val id = db.insert("conv", null, ContentValues().apply { put("pkg", pkg); put("key", "t:$title"); put("title", title); put("addr", addr); put("kind", kind) })
        bump()
        return id
    }

    /** More than [nth] rows like [m] are held: the n-th of its like in a posting is one of them (Landing.fresh). */
    private fun has(db: SQLiteDatabase, conv: Long, m: Incoming, nth: Int = 0): Boolean =
        db.rawQuery("SELECT COUNT(*) FROM msg WHERE conv=? AND time=? AND sender=? AND text=?", arrayOf(conv.toString(), m.time.toString(), m.sender, m.text)).use { it.moveToFirst() && it.getInt(0) > nth }

    /** The page's row for [m], made exact: its time, its sender's name as the notification gives it, its words, its picture. */
    private fun pageTwin(db: SQLiteDatabase, conv: Long, m: Incoming): Boolean {
        val rows = db.rawQuery(
            "SELECT id, wid, out, sender, time, text, media FROM msg WHERE conv=? AND wid IS NOT NULL AND out=? AND time BETWEEN ? AND ? ORDER BY time, id",
            arrayOf(conv.toString(), if (m.out) "1" else "0", (m.time - 60_000 - WaPage.SLACK).toString(), (m.time + 1_000).toString()),
        ).use { c -> buildList { while (c.moveToNext()) add(WaPage.Held(c.getLong(0), c.getString(1), c.getInt(2) != 0, c.getString(3), c.getLong(4), c.getString(5), !c.isNull(6))) } }
        val twin = WaPage.twin(rows, m.out, m.text, m.time, m.media != null) ?: return false
        db.execSQL(
            "UPDATE msg SET time=?, sender=?, text=?, media=COALESCE(media, ?) WHERE id=?",
            arrayOf(m.time, m.sender, m.text, m.media, twin.id),
        )
        return true
    }

    /**
     * WHAT WHATSAPP'S OWN PAGE SHOWED OF [conv] (web/WaWeb.read, WaPage): each message matched with the one held
     * (from a notification, or an earlier reading) or written down as new; the person's own take the page's ticks,
     * every message the reactions drawn under it. [pictures]: index in [seen] → the picture's bytes (JPEG). Nothing
     * here is news: the page is read only once the chat is read in WhatsApp, so nothing raises a count or a sound.
     */
    @Synchronized
    fun mergePage(conv: Long, seen: List<WaPage.Seen>, pictures: Map<Int, ByteArray>): Int {
        val c = conv(conv) ?: return 0
        val list = WaPage.fillMinutes(seen)
        val from = list.filter { it.minute >= 0 }.minOfOrNull { it.minute } ?: return 0
        val db = writableDatabase
        var wrote = 0
        db.beginTransaction()
        try {
            val held = db.rawQuery(
                "SELECT id, wid, out, sender, time, text, media FROM msg WHERE conv=? AND call IS NULL AND react IS NULL AND time>=? ORDER BY time, id",
                arrayOf(conv.toString(), (from - WaPage.SLACK - 60_000).toString()),
            ).use { cur -> buildList { while (cur.moveToNext()) add(WaPage.Held(cur.getLong(0), cur.getString(1), cur.getInt(2) != 0, cur.getString(3), cur.getLong(4), cur.getString(5), !cur.isNull(6))) } }
            val plan = WaPage.plan(held, list)
            fun keep(i: Int): String? = pictures[i]?.let { bytes ->
                val name = java.security.MessageDigest.getInstance("SHA-1").digest("wa|$conv|${list[i].wid}".toByteArray()).joinToString("") { "%02x".format(it) }
                val f = java.io.File(mediaDir, name)
                if (!f.exists()) { val tmp = java.io.File(mediaDir, "$name.tmp"); tmp.writeBytes(bytes); if (!tmp.renameTo(f)) { tmp.delete(); return@let null } }
                name
            }
            for ((i, row) in plan.matched) {
                val s = list[i]
                val cv = ContentValues()
                cv.put("wid", s.wid)
                cv.put("wreact", s.reacts)
                db.update("msg", cv, "id=?", arrayOf(row.toString()))
                if (s.out) ticks(db, row, s.ticks)
                if (held.firstOrNull { it.id == row }?.media == false) keep(i)?.let { db.execSQL("UPDATE msg SET media=? WHERE id=? AND media IS NULL", arrayOf(it, row)) }
            }
            var newest: Pair<Long, WaPage.Seen>? = null
            for (i in plan.fresh) {
                val s = list[i]
                if (s.minute < 0) continue
                val k = (0 until i).count { list[it].minute == s.minute }
                val time = WaPage.timeOf(s.minute, k)
                val row = db.insert("msg", null, ContentValues().apply {
                    put("conv", conv); put("sender", if (s.out) "" else s.sender.ifBlank { c.title }.let { if (c.group) it else c.title })
                    put("text", s.text.ifBlank { if (s.pictures > 0) WaPage.PICTURE else "" }); put("time", time); put("out", if (s.out) 1 else 0)
                    put("media", keep(i)); put("wid", s.wid); put("wreact", s.reacts); put("state", Sending.SENT)
                })
                if (row < 0) continue
                if (s.out) ticks(db, row, s.ticks)
                wrote++
                if (newest == null || time >= newest.first) newest = time to s
            }
            newest?.let { (time, s) ->
                db.execSQL(
                    "UPDATE conv SET last_time=?, last_text=?, last_sender=?, last_out=? WHERE id=? AND last_time<?",
                    arrayOf(time, s.text.ifBlank { WaPage.PICTURE }, if (s.out) "" else s.sender, if (s.out) 1 else 0, conv, time),
                )
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        touched(conv); bump()
        return wrote
    }

    /** The page's ticks on one of the person's own messages: went (a hand-off or a send still going did go), arrived, read. */
    private fun ticks(db: SQLiteDatabase, row: Long, ticks: Int) {
        if (ticks >= WaPage.SENT) db.execSQL("UPDATE msg SET state=${Sending.SENT} WHERE id=? AND state IN (${Sending.SENDING}, ${Sending.HANDED})", arrayOf(row))
        if (ticks >= WaPage.DELIVERED) db.execSQL("UPDATE msg SET got=? WHERE id=? AND got=0", arrayOf(WaPage.NO_CLOCK, row))
        if (ticks >= WaPage.READ) db.execSQL("UPDATE msg SET seen=? WHERE id=? AND seen=0", arrayOf(WaPage.NO_CLOCK, row))
    }

    /** A reply typed here comes back in the app's notification moments later, under its own clock: the same message. */
    private fun sentFromHere(db: SQLiteDatabase, conv: Long, m: Incoming): Boolean =
        db.rawQuery("SELECT time FROM msg WHERE conv=? AND out=1 AND text=? ORDER BY time DESC LIMIT 1", arrayOf(conv.toString(), m.text)).use {
            it.moveToFirst() && abs(it.getLong(0) - m.time) < 5 * 60_000
        }

    /** Plain (unstyled) notifications carry no per-message clock; a re-post of the same words is not a new message. */
    private fun sameAsLatest(db: SQLiteDatabase, conv: Long, m: Incoming): Boolean =
        db.rawQuery("SELECT sender, text FROM msg WHERE conv=? ORDER BY time DESC, id DESC LIMIT 1", arrayOf(conv.toString())).use {
            it.moveToFirst() && it.getString(0) == m.sender && it.getString(1) == m.text
        }

    /**
     * A message written in eumessages, written down at once WITH how it went ([state], Sending): sent only when
     * its route said so; still going; or handed to its app. Returns its row, which the route reports back on.
     */
    @Synchronized
    fun addOutgoing(conv: Long, text: String, time: Long, state: Int = Sending.SENT): Long {
        val db = writableDatabase
        val row = db.insert("msg", null, ContentValues().apply { put("conv", conv); put("sender", ""); put("text", text); put("time", time); put("out", 1); put("state", state) })
        db.update("conv", ContentValues().apply {
            put("last_time", time); put("last_text", text); put("last_sender", ""); put("last_out", 1); put("unread", 0); put("draft", "")
            // answered from here: the "answer later" is done (a hand-off is not known to have been sent: it stays)
            if (state != Sending.HANDED) { put("remind_at", 0); put("remind_note", "") }
        }, "id=?", arrayOf(conv.toString()))
        touched(conv)
        onRead?.invoke(conv)
        bump()
        return row
    }

    // ── how a message written here went (Sending) ───────────────────────────

    fun setSendState(msg: Long, state: Int) {
        writableDatabase.update("msg", ContentValues().apply { put("state", state) }, "id=?", arrayOf(msg.toString())); touchedMsg(msg); bump()
    }

    /**
     * The route's word on row [msg]: not sent = marked so, whatever it was; sent = only a row still going (a text
     * in several parts reports once per part, and one part failing is the message not sent).
     */
    fun sendResult(msg: Long, ok: Boolean) {
        if (msg < 0) return
        if (ok) writableDatabase.execSQL("UPDATE msg SET state=${Sending.SENT} WHERE id=? AND state=${Sending.SENDING}", arrayOf(msg))
        else writableDatabase.execSQL("UPDATE msg SET state=${Sending.FAILED} WHERE id=?", arrayOf(msg))
        touchedMsg(msg)
        bump()
    }

    /** The time row [msg] carries; null = no such row. */
    fun setTrans(msg: Long, kept: String) { writableDatabase.execSQL("UPDATE msg SET trans=? WHERE id=?", arrayOf(kept, msg)) }
    /** Every kept translation from [language] ("de") gone: "Never translate German". */
    fun forgetTrans(language: String) { writableDatabase.execSQL("UPDATE msg SET trans=NULL WHERE trans LIKE ? OR trans LIKE ?", arrayOf("%\"from\":\"$language\"%", "%\"from\":\"$language-%")) }
    fun timeOf(msg: Long): Long? = readableDatabase.rawQuery("SELECT time FROM msg WHERE id=?", arrayOf(msg.toString())).use { if (it.moveToFirst()) it.getLong(0) else null }

    /** A message still on its way out, by its row: where it goes and its words. Null = it is no longer waiting to go. */
    fun outgoing(msg: Long): Pair<Conv, String>? {
        val (id, text) = readableDatabase.rawQuery("SELECT conv,text FROM msg WHERE id=? AND state=${Sending.SENDING}", arrayOf(msg.toString())).use { c ->
            if (c.moveToFirst()) c.getLong(0) to c.getString(1) else return null
        }
        return conv(id)?.let { it to text }
    }

    /**
     * Rows still "sending" from before [before]: whatever was sending them is gone (the app was closed mid-send),
     * so they are not known to have gone. Shown as not sent, with Retry, rather than as sending for ever.
     */
    fun failStaleSending(before: Long) {
        writableDatabase.execSQL("UPDATE msg SET state=${Sending.FAILED} WHERE state=${Sending.SENDING} AND time<?", arrayOf(before))
        touchedAll()
    }

    /** Conversations holding a message that did not go: the inbox says so on their rows. */
    fun unsentConvs(): Set<Long> = readableDatabase.rawQuery("SELECT DISTINCT conv FROM msg WHERE state=${Sending.FAILED}", null).use { c ->
        buildSet { while (c.moveToNext()) add(c.getLong(0)) }
    }

    /** One message's row removed (a message that did not go, or a hand-off's line): the conversation's last line follows. */
    @Synchronized
    fun deleteMsg(msg: Long) {
        val db = writableDatabase
        val conv = db.rawQuery("SELECT conv FROM msg WHERE id=?", arrayOf(msg.toString())).use { if (it.moveToFirst()) it.getLong(0) else return }
        db.delete("msg", "id=?", arrayOf(msg.toString())); tidy()
        db.rawQuery("SELECT time, text, sender, out FROM msg WHERE conv=? ORDER BY time DESC, id DESC LIMIT 1", arrayOf(conv.toString())).use { c ->
            db.update("conv", ContentValues().apply {
                if (c.moveToFirst()) { put("last_time", c.getLong(0)); put("last_text", c.getString(1)); put("last_sender", c.getString(2)); put("last_out", c.getInt(3)) }
                else { put("last_text", ""); put("last_sender", ""); put("last_out", 0) }
            }, "id=?", arrayOf(conv.toString()))
        }
        touched(conv)
        bump()
    }

    /** The setup card on the empty inbox was put away ("Not now"); "Set up" there brings it back. */
    var setupPutAway: Boolean
        get() = prefs.getBoolean("setupPutAway", false)
        set(v) { prefs.edit().putBoolean("setupPutAway", v).apply(); bump() }

    /** The thread for a chat known from the home app's list of an app's chats: the one already here, or a new, empty one. */
    @Synchronized
    fun convForShortcut(pkg: String, key: String, title: String): Long {
        val db = writableDatabase
        db.rawQuery("SELECT id FROM conv WHERE pkg=? AND key=?", arrayOf(pkg, key)).use { if (it.moveToFirst()) return it.getLong(0) }
        val byName = db.rawQuery("SELECT id FROM conv WHERE pkg=? AND key=?", arrayOf(pkg, "t:$title")).use { if (it.moveToFirst()) it.getLong(0) else -1L }
        if (byName >= 0) { db.update("conv", ContentValues().apply { put("key", key) }, "id=?", arrayOf(byName.toString())); return byName }
        db.execSQL("INSERT OR IGNORE INTO source(pkg, included) VALUES(?, 1)", arrayOf(pkg))
        val id = db.insert("conv", null, ContentValues().apply { put("pkg", pkg); put("key", key); put("title", title) })
        bump()
        return id
    }

    fun setAddr(conv: Long, addr: String) {
        writableDatabase.update("conv", ContentValues().apply { put("addr", addr) }, "id=?", arrayOf(conv.toString()))
        bump()
    }

    /** An app posted a message with its content withheld: remembered so the inbox can say so. */
    fun noteHidden(pkg: String, time: Long) {
        val db = writableDatabase
        db.execSQL("INSERT OR IGNORE INTO source(pkg, included) VALUES(?, 1)", arrayOf(pkg))
        db.execSQL("UPDATE source SET hidden=? WHERE pkg=?", arrayOf(time, pkg))
        bump()
    }

    /** The conversation an import should land in: an existing one, or a new one known by its name until its app names it. */
    @Synchronized
    fun convForImport(pkg: String, title: String, group: Boolean, addr: String = ""): Long {
        val db = writableDatabase
        db.execSQL("INSERT OR IGNORE INTO source(pkg, included) VALUES(?, 1)", arrayOf(pkg))
        db.rawQuery("SELECT id FROM conv WHERE pkg=? AND (key=? OR title=?) ORDER BY last_time DESC LIMIT 1", arrayOf(pkg, "t:$title", title)).use { if (it.moveToFirst()) return it.getLong(0) }
        return db.insert("conv", null, ContentValues().apply { put("pkg", pkg); put("key", "t:$title"); put("title", title); put("grp", if (group) 1 else 0); put("addr", addr) })
    }

    /**
     * Lands an exported chat's messages in [conv]. The file's clock is coarse
     * (to the minute) and a message already taken from a notification carries
     * its exact time, so "the same message" here is the same words from the
     * same side within a minute and a half. Returns how many were new.
     */
    @Synchronized
    fun importMessages(conv: Long, messages: List<Incoming>): Int {
        val db = writableDatabase
        var added = 0
        db.beginTransaction()
        try {
            // one row answers for one message of the file (HeldOnce): "ok", "ok" a minute apart are two messages
            val have = com.eumeter.eumessages.wabackup.HeldOnce()
            db.rawQuery("SELECT id, text, time, out FROM msg WHERE conv=?", arrayOf(conv.toString())).use { c ->
                while (c.moveToNext()) have.held(c.getLong(0), c.getString(1), c.getLong(2), c.getInt(3) != 0)
            }
            var newest: Incoming? = null
            for (m in messages) {
                if (have.find(m.text, m.time, m.out) != null) continue
                db.insert("msg", null, ContentValues().apply {
                    put("conv", conv); put("sender", m.sender); put("text", m.text); put("time", m.time); put("out", if (m.out) 1 else 0); put("media", m.media)
                })
                added++
                if (newest == null || m.time >= newest.time) newest = m
            }
            val lastTime = db.rawQuery("SELECT last_time FROM conv WHERE id=?", arrayOf(conv.toString())).use { if (it.moveToFirst()) it.getLong(0) else 0L }
            if (newest != null && newest.time >= lastTime) db.update("conv", ContentValues().apply {
                put("last_time", newest.time); put("last_text", newest.text); put("last_sender", newest.sender); put("last_out", if (newest.out) 1 else 0)
            }, "id=?", arrayOf(conv.toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        touched(conv)
        bump()
        return added
    }

    /**
     * One message or reaction read from a WhatsApp backup (wabackup/WaBackup). [ref] = its row in the backup (a
     * reaction names the row it is about in [reactTo]); [match] = the words the same message would carry had a
     * notification brought it, which is what "already here" is judged on; [text] is what is written.
     */
    class BackupItem(val ref: Long, val sender: String, val text: String, val match: String, val time: Long, val out: Boolean, val react: String? = null, val reactTo: Long? = null, val file: String? = null)

    /**
     * Lands a WhatsApp backup's chat in [conv] (MSG-3). A message already here — taken from a notification, or read
     * from an earlier backup — is the same conversation, side and words within a minute and a half: it is kept as
     * it is and nothing is added. A reaction lands as the line a notification would have carried, placed on its
     * message (react / react_to, so the thread shows the chip), unless that same reaction is already there.
     * Nothing becomes unread and nothing is raised: this is history. Returns how many rows were new.
     */
    @Synchronized
    fun importBackupChat(conv: Long, items: List<BackupItem>): Int {
        val db = writableDatabase
        var added = 0
        db.beginTransaction()
        try {
            val merge = com.eumeter.eumessages.wabackup.BackupMerge()
            db.rawQuery("SELECT id, text, time, out FROM msg WHERE conv=? AND react IS NULL", arrayOf(conv.toString())).use { c ->
                while (c.moveToNext()) merge.held(c.getLong(0), c.getString(1), c.getLong(2), c.getInt(3) != 0)
            }
            val rowOf = HashMap<Long, Long>()
            var newest: BackupItem? = null
            for (m in items.filter { it.react == null }) {
                val same = merge.find(m.match, m.time, m.out)
                if (same != null) {
                    rowOf[m.ref] = same
                    // the same message, now with where its file lies (its words untouched; a picture kept here stays)
                    if (m.file != null) db.execSQL("UPDATE msg SET ref=? WHERE id=? AND ref IS NULL AND media IS NULL", arrayOf(m.file, same))
                    continue
                }
                val row = db.insert("msg", null, ContentValues().apply {
                    put("conv", conv); put("sender", m.sender); put("text", m.text); put("time", m.time); put("out", if (m.out) 1 else 0); put("ref", m.file)
                })
                if (row < 0) continue
                rowOf[m.ref] = row
                added++
                if (newest == null || m.time >= newest.time) newest = m
            }
            for (r in items.filter { it.react != null }) {
                val target = r.reactTo?.let { rowOf[it] } ?: continue
                val there = db.rawQuery(
                    "SELECT 1 FROM msg WHERE conv=? AND react=? AND react_to=? AND out=? AND (sender=? OR out=1) LIMIT 1",
                    arrayOf(conv.toString(), r.react, target.toString(), if (r.out) "1" else "0", r.sender),
                ).use { it.moveToFirst() }
                if (there) continue
                db.insert("msg", null, ContentValues().apply {
                    put("conv", conv); put("sender", r.sender); put("text", r.text); put("time", r.time); put("out", if (r.out) 1 else 0)
                    put("react", r.react); put("react_to", target)
                })
                added++
            }
            val lastTime = db.rawQuery("SELECT last_time FROM conv WHERE id=?", arrayOf(conv.toString())).use { if (it.moveToFirst()) it.getLong(0) else 0L }
            if (newest != null && newest.time >= lastTime) db.update("conv", ContentValues().apply {
                put("last_time", newest.time); put("last_text", newest.text); put("last_sender", newest.sender); put("last_out", if (newest.out) 1 else 0)
            }, "id=?", arrayOf(conv.toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        if (added > 0) { touched(conv); bump() }
        return added
    }

    /**
     * The conversation a backup's chat lands in: the one already here under the same WhatsApp id ([key], which is
     * what WhatsApp names its chats in its notifications too), else a one-to-one chat with the same number, else a
     * group of the same name; else a new one under that id.
     */
    @Synchronized
    fun convForBackup(pkg: String, key: String, title: String, group: Boolean, addr: String): Long {
        val db = writableDatabase
        db.execSQL("INSERT OR IGNORE INTO source(pkg, included) VALUES(?, 1)", arrayOf(pkg))
        db.rawQuery("SELECT id FROM conv WHERE pkg=? AND key=?", arrayOf(pkg, key)).use { if (it.moveToFirst()) return it.getLong(0) }
        fun tail(a: String) = a.filter { it.isDigit() }.takeLast(9).takeIf { it.length == 9 }
        if (!group && addr.isNotEmpty()) {
            val mine = tail(addr)
            if (mine != null) db.rawQuery("SELECT id, addr FROM conv WHERE pkg=? AND grp=0 AND addr!='' ORDER BY last_time DESC", arrayOf(pkg)).use { c ->
                while (c.moveToNext()) if (tail(c.getString(1)) == mine) return c.getLong(0)
            }
        }
        if (title.isNotBlank()) db.rawQuery("SELECT id FROM conv WHERE pkg=? AND grp=? AND (key=? OR title=?) ORDER BY last_time DESC LIMIT 1", arrayOf(pkg, if (group) "1" else "0", "t:$title", title)).use {
            if (it.moveToFirst()) return it.getLong(0)
        }
        val id = db.insert("conv", null, ContentValues().apply { put("pkg", pkg); put("key", key); put("title", title); put("grp", if (group) 1 else 0); put("addr", addr) })
        bump()
        return id
    }

    private fun set(conv: Long, column: String, value: Int) {
        writableDatabase.update("conv", ContentValues().apply { put(column, value) }, "id=?", arrayOf(conv.toString()))
        bump()
    }
    fun markRead(conv: Long) { set(conv, "unread", 0); onRead?.invoke(conv) }
    fun markUnread(conv: Long) = set(conv, "unread", 1)
    /** Puts each conversation's unread count back as it was ([ReadSnapshot]); one transaction, one redraw. */
    fun restoreUnread(counts: Map<Long, Int>) {
        if (counts.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((id, n) in counts) db.update("conv", ContentValues().apply { put("unread", n) }, "id=?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        bump()
    }
    fun setSpace(conv: Long, space: String) {
        // filed (or taken out) by hand: eumessages never refiles it
        writableDatabase.update("conv", ContentValues().apply { put("space", space.trim()); put("space_auto", 2) }, "id=?", arrayOf(conv.toString()))
        bump()
    }

    /** The groups and communities there are, the one most recently heard from first; [own] = only the groups the person made. */
    fun spaces(own: Boolean = false): List<String> = readableDatabase.rawQuery("SELECT space FROM conv WHERE space!=''" + (if (own) " AND NOT $communityCol" else "") + kindClause() + " GROUP BY space ORDER BY MAX(last_time) DESC", null).use { c ->
        buildList { while (c.moveToNext()) add(c.getString(0)) }
    }

    /** What the conversation's latest notification carried, field by field — for seeing how an app describes itself. */
    fun raw(conv: Long): String = readableDatabase.rawQuery("SELECT raw FROM conv WHERE id=?", arrayOf(conv.toString())).use { if (it.moveToFirst()) it.getString(0) else "" }

    fun setColor(conv: Long, hex: String) {
        writableDatabase.update("conv", ContentValues().apply { put("color", hex) }, "id=?", arrayOf(conv.toString())); bump()
    }
    fun setNotify(conv: Long, state: Int) = set(conv, "notify", state)
    fun setRemind(conv: Long, at: Long, note: String = "") {
        writableDatabase.update("conv", ContentValues().apply { put("remind_at", at); put("remind_note", if (at == 0L) "" else note) }, "id=?", arrayOf(conv.toString())); bump()
    }
    fun laterCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM conv WHERE remind_at>0" + kindClause(), null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /** The times of day the person chose for rounds ("08:30,13:00,18:30"), kept while rounds are switched off. */
    var roundTimes: String
        get() = prefs.getString("rounds", "") ?: ""
        set(v) { prefs.edit().putString("rounds", v).apply(); bump() }
    /** Rounds on or off, without forgetting their times. */
    var roundsOn: Boolean
        get() = prefs.getBoolean("roundsOn", true)
        set(v) { prefs.edit().putBoolean("roundsOn", v).apply(); bump() }
    /** The rounds in force: the times held messages are brought round; "" = none, everything comes straight through. */
    var rounds: String
        get() = if (roundsOn) roundTimes else ""
        set(v) { prefs.edit().putString("rounds", v).putBoolean("roundsOn", true).apply(); bump() }
    /** Messages that arrived since the last round and were held for the next. */
    var held: Int
        get() = prefs.getInt("held", 0)
        set(v) { prefs.edit().putInt("held", v).apply() }
    var heldPeople: Set<String>
        get() = prefs.getStringSet("heldPeople", emptySet()) ?: emptySet()
        set(v) { prefs.edit().putStringSet("heldPeople", v).apply() }
    fun setStar(msg: Long, on: Boolean) {
        writableDatabase.update("msg", ContentValues().apply { put("star", if (on) 1 else 0) }, "id=?", arrayOf(msg.toString())); touchedMsg(msg); bump()
    }

    // ── what messages carry ─────────────────────────────────────────────────

    private fun carries(kind: String) = when (kind) {
        "pictures" -> "m.media IS NOT NULL"
        "links" -> "(m.text LIKE '%http://%' OR m.text LIKE '%https://%' OR m.text LIKE '%www.%')"
        "files" -> "(m.media IS NULL AND (m.text LIKE '[attachment%' OR m.text IN ('[audio]','[video]','[media]','[picture]')))"
        // Sent and Reactions stand among the kinds as soon as any message is held: empty, they say why
        Kinds.SENT, Kinds.REACTIONS -> "1"
        else -> "m.star=1"
    }

    /**
     * Which kinds of thing any message carries (1 = some, 0 = none) — the content chips show only the kinds that
     * exist. Asked again on every change in the store, so it stops at the first message found: counting every
     * message (four whole-history scans, one of them reading every message's words) made each arrival cost more
     * the longer the history grew.
     */
    fun contentCounts(pkg: String? = null): Map<String, Int> = Kinds.all.map { it.first }.associateWith { k ->
        readableDatabase.rawQuery("SELECT EXISTS(SELECT 1 FROM msg m JOIN conv c ON c.id=m.conv WHERE ${carries(k)}" + of(pkg) + ")", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
    }

    /** Messages carrying [kind], newest first, across every conversation (or within [conv]). */
    fun found(kind: String, conv: Long? = null, max: Int = 400, pkg: String? = null): List<Found> =
        readableDatabase.rawQuery(
            "SELECT m.id, m.sender, m.text, m.time, m.out, m.media, m.star, m.conv, c.title, c.pkg FROM msg m JOIN conv c ON c.id=m.conv " +
                "WHERE ${carries(kind)}" + of(pkg) + (if (conv != null) " AND m.conv=$conv" else "") + " ORDER BY m.time DESC LIMIT $max", null,
        ).use { c ->
            buildList { while (c.moveToNext()) add(Found(Msg(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3), c.getInt(4) != 0, c.getString(5), c.getInt(6) != 0), c.getLong(7), c.getString(8), c.getString(9))) }
        }

    /** Everything the person sent that is held, newest first (shared/Kinds.kt), in conversation [pkg] only when asked. */
    fun sent(max: Int, pkg: String? = null): List<Kinds.Sent> = readableDatabase.rawQuery(Kinds.sentSql("state", of(pkg), max), null).use { c ->
        buildList { while (c.moveToNext()) add(Kinds.sent(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getString(4), c.getLong(5), c.getInt(6), c.getInt(7) != 0, appLabel(app, c.getString(2)))) }
    }

    /** Every reaction held, newest first: each app's line, and what WhatsApp's page drew that no line told of. */
    fun reactions(max: Int, pkg: String? = null): List<Kinds.Reaction> {
        val lines = readableDatabase.rawQuery(Kinds.reactionSql(of(pkg), max), null).use { c ->
            buildList { while (c.moveToNext()) add(Kinds.fromLine(
                c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getString(4), c.getLong(5), c.getInt(6) != 0, c.getString(7), c.getString(8),
                if (c.isNull(9)) null else c.getLong(9), c.getString(10), c.getInt(11) != 0, c.getString(12), c.getInt(13) != 0,
            )) }
        }
        val told = lines.filter { it.about != null }.map { it.at to it.emoji }.toSet()
        val page = readableDatabase.rawQuery(Kinds.pageSql(of(pkg), max), null).use { c ->
            buildList { while (c.moveToNext()) addAll(Kinds.fromPage(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getString(4), c.getLong(5), c.getInt(6) != 0, c.getString(7), c.getString(8), c.getInt(9) != 0, told)) }
        }
        return Kinds.together(lines, page, max)
    }
    private fun of(pkg: String?) = kindClause("c.kind") + if (pkg == null) "" else " AND c.pkg='${pkg.replace("'", "''")}'"

    // ── by app (shared/ByApp.kt) ────────────────────────────────────────────

    /** [conv] was opened (or, told by its app, read elsewhere): kept once a day, the most that was done. Quiet: no screen is told. */
    fun noteUse(conv: Long, how: Int, at: Long = System.currentTimeMillis()) {
        if (conv < 0) return
        val db = writableDatabase; val day = ByApp.day(at)
        db.execSQL(ByApp.NOTE_NEW, arrayOf<Any>(conv, day, how))
        db.execSQL(ByApp.NOTE_MORE, arrayOf<Any>(how, conv, day, how))
    }

    /** Each app's last thirty days. */
    fun uses(apps: List<Pair<String, Long>>, now: Long = System.currentTimeMillis()): List<ByApp.Use> {
        val since = now - ByApp.DAYS * ByApp.DAY
        return ByApp.uses(apps, readableDatabase.rawQuery(ByApp.USE_SQL, arrayOf(since.toString(), now.toString(), ByApp.day(since).toString())).use { c ->
            buildList { while (c.moveToNext()) add(Triple(c.getString(0), c.getInt(1), c.getInt(2))) }
        })
    }

    /** Each app's newest line: the apps messages come from that are switched on (mail apps while mail shows here). */
    fun lastByApp(kind: Int? = null): List<ByApp.Last> {
        val off = excluded()
        return readableDatabase.rawQuery(ByApp.lastSql(kindClause() + if (kind == null) "" else " AND kind=$kind"), null).use { c ->
            buildList { while (c.moveToNext()) if (c.getString(0) !in off) add(ByApp.Last(c.getString(0), c.getString(1), c.getInt(2) != 0, c.getString(3), c.getString(4), c.getLong(5), c.getInt(6) != 0)) }
        }.sortedByDescending { it.time }
    }

    /** What the person set by hand in All apps: pins and places (the strip follows). */
    /** The home's place the person was last at (shared/Places.kt): an app, the shared inbox, All apps; "" = never chosen. */
    var place: String
        get() = prefs.getString("place", "").orEmpty()
        set(v) { prefs.edit().putString("place", v).apply() }

    var byAppHand: ByApp.Hand
        get() = ByApp.Hand.read(prefs.getString("byAppHand", "").orEmpty())
        set(v) { prefs.edit().putString("byAppHand", v.write()).apply(); bump() }
    /** Offers to link put away for good: an app's id on its place and its row in All apps, or a kind ("sent", "reactions"). */
    var noLink: Set<String>
        get() = prefs.getStringSet("noLink", emptySet()) ?: emptySet()
        set(v) { prefs.edit().putStringSet("noLink", v).apply(); bump() }

    @Volatile private var answersCache: Set<String>? = null
    /** Apps whose notifications have been seen with an answer field. */
    fun answers(): Set<String> = answersCache ?: readableDatabase.rawQuery("SELECT pkg FROM source WHERE reply=1", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }.also { answersCache = it }
    fun noteAnswers(pkg: String) {
        if (pkg in answers()) return
        writableDatabase.execSQL("UPDATE source SET reply=1 WHERE pkg=?", arrayOf(pkg))
        answersCache = null
        bump()
    }

    /** When each message from the other side arrived since [since], and through which app — the mirror's raw material. */
    fun arrivals(since: Long): List<Pair<Long, String>> = readableDatabase.rawQuery(
        "SELECT m.time, c.pkg FROM msg m JOIN conv c ON c.id=m.conv WHERE m.out=0 AND m.time>=?" + kindClause("c.kind"), arrayOf(since.toString()),
    ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) } }
    /** The same arrivals, each with its conversation (for the rows behind the mirror's figures). */
    fun arrivalRows(since: Long): List<Arrival> = readableDatabase.rawQuery(
        "SELECT m.time, c.pkg, c.id, c.title FROM msg m JOIN conv c ON c.id=m.conv WHERE m.out=0 AND m.time>=?" + kindClause("c.kind"), arrayOf(since.toString()),
    ).use { c -> buildList { while (c.moveToNext()) add(Arrival(c.getLong(0), c.getString(1), c.getLong(2), c.getString(3))) } }
    fun arrivalConversations(since: Long): Int = readableDatabase.rawQuery("SELECT COUNT(DISTINCT m.conv) FROM msg m JOIN conv c ON c.id=m.conv WHERE m.out=0 AND m.time>=?" + kindClause("c.kind"), arrayOf(since.toString())).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    // ── the grid ────────────────────────────────────────────────────────────

    fun tiles(): List<Tile> = readableDatabase.rawQuery("SELECT id, kind, ref, gcol, grow, gcs, grs, gpage FROM grid ORDER BY pos, id", null).use { c ->
        buildList { while (c.moveToNext()) add(Tile(c.getLong(0), c.getString(1), c.getString(2), c.getInt(3), c.getInt(4), c.getInt(5), c.getInt(6), c.getInt(7))) }
    }

    /** A tile arrives in the first free place of [page] (eumeter's rule for an arrival). */
    @Synchronized
    fun addTile(kind: String, ref: String, page: Int = 0) {
        val db = writableDatabase
        val next = db.rawQuery("SELECT COALESCE(MAX(pos), -1) + 1 FROM grid", null).use { it.moveToFirst(); it.getInt(0) }
        val at = TilePlacement.arrival(TilePlacement.place(tiles()).values, page = page)
        db.insertWithOnConflict("grid", null, ContentValues().apply {
            put("pos", next); put("kind", kind); put("ref", ref); put("gcol", at.col); put("grow", at.row); put("gcs", at.colSpan); put("grs", at.rowSpan); put("gpage", at.page)
        }, SQLiteDatabase.CONFLICT_IGNORE)
        bump()
    }

    fun removeTile(id: Long) { writableDatabase.delete("grid", "id=?", arrayOf(id.toString())); bump() }

    /** Tiles to new cells (a move, its bumps, a resize and its pushes), together. */
    @Synchronized
    fun setTileCells(cells: Map<Long, TilePlacement.Cell>) {
        if (cells.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((id, c) in cells) db.update("grid", ContentValues().apply { put("gcol", c.col); put("grow", c.row); put("gcs", c.colSpan); put("grs", c.rowSpan); put("gpage", c.page) }, "id=?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        bump()
    }

    fun convsIn(space: String): List<Conv> = readableDatabase.rawQuery("SELECT $convCols FROM conv WHERE space=?" + kindClause() + " ORDER BY last_time DESC", arrayOf(space)).use { c ->
        buildList { while (c.moveToNext()) add(conv(c)) }
    }

    // ── written, waiting to go ──────────────────────────────────────────────

    fun pending(conv: Long? = null): List<Pending> = readableDatabase.rawQuery(
        "SELECT id, conv, text, due, waiting FROM outbox" + (if (conv != null) " WHERE conv=$conv" else "") + " ORDER BY due, id", null,
    ).use { c -> buildList { while (c.moveToNext()) add(Pending(c.getLong(0), c.getLong(1), c.getString(2), c.getLong(3), c.getInt(4) != 0)) } }

    fun addPending(conv: Long, text: String, due: Long): Long {
        val id = writableDatabase.insert("outbox", null, ContentValues().apply { put("conv", conv); put("text", text); put("due", due) })
        writableDatabase.update("conv", ContentValues().apply { put("draft", "") }, "id=?", arrayOf(conv.toString()))
        bump(); return id
    }
    fun removePending(id: Long) { writableDatabase.delete("outbox", "id=?", arrayOf(id.toString())); bump() }
    fun setWaiting(id: Long) { writableDatabase.update("outbox", ContentValues().apply { put("waiting", 1) }, "id=?", arrayOf(id.toString())); bump() }

    /** Conversations whose "answer this later" time has come. */
    fun dueReminders(now: Long): List<Conv> = readableDatabase.rawQuery("SELECT $convCols FROM conv WHERE remind_at>0 AND remind_at<=?" + kindClause(), arrayOf(now.toString())).use { c ->
        buildList { while (c.moveToNext()) add(conv(c)) }
    }
    fun nextReminder(): Long = readableDatabase.rawQuery("SELECT MIN(remind_at) FROM conv WHERE remind_at>0" + kindClause(), null).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0 }

    fun setPinned(conv: Long, on: Boolean) = set(conv, "pinned", if (on) 1 else 0)
    fun setArchived(conv: Long, on: Boolean) = set(conv, "archived", if (on) 1 else 0)

    fun markRead(pkg: String, key: String) {
        val id = readableDatabase.rawQuery("SELECT id FROM conv WHERE pkg=? AND key=? AND unread>0", arrayOf(pkg, key)).use { if (it.moveToFirst()) it.getLong(0) else return }
        noteUse(id, ByApp.ELSEWHERE)
        markRead(id)
    }

    /** The conversation's unread count, 0 when it is not held. */
    fun unread(pkg: String, key: String): Int =
        readableDatabase.rawQuery("SELECT unread FROM conv WHERE pkg=? AND key=?", arrayOf(pkg, key)).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /** Some of a conversation was read in its app (one mail of several): at most [left] stays unread; none = read. */
    fun leaveUnread(pkg: String, key: String, left: Int) {
        if (left <= 0) return markRead(pkg, key)
        val id = readableDatabase.rawQuery("SELECT id FROM conv WHERE pkg=? AND key=? AND unread>?", arrayOf(pkg, key, left.toString())).use { if (it.moveToFirst()) it.getLong(0) else return }
        noteUse(id, ByApp.ELSEWHERE)
        set(id, "unread", left)
    }

    /** Kept as it is typed; quiet (no screen is told) so typing never re-reads the thread. */
    fun setDraft(conv: Long, text: String) {
        writableDatabase.update("conv", ContentValues().apply { put("draft", text) }, "id=?", arrayOf(conv.toString()))
    }

    @Synchronized
    fun deleteConv(conv: Long) {
        val db = writableDatabase
        db.rawQuery("SELECT media FROM msg WHERE conv=? AND media IS NOT NULL", arrayOf(conv.toString())).use { c ->
            while (c.moveToNext()) java.io.File(mediaDir, c.getString(0)).delete()
        }
        avatarFile(conv).delete(); senderFaces(conv).forEach { it.delete() }
        db.delete("grid", "kind='conv' AND ref=?", arrayOf(conv.toString())); db.delete("outbox", "conv=?", arrayOf(conv.toString())); db.delete("used", "conv=?", arrayOf(conv.toString()))
        prefs.edit().putLong("convTop", maxOf(prefs.getLong("convTop", 0), top("conv"))).apply()        // (its number is not given to another)
        db.delete("msg", "conv=?", arrayOf(conv.toString())); db.delete("conv", "id=?", arrayOf(conv.toString())); tidy()
        touched(conv)
        bump()
    }

    @Synchronized
    fun deleteAll() {
        val db = writableDatabase
        db.delete("msg", null, null); db.delete("conv", null, null); tidy(); db.delete("heard", null, null); db.delete("grid", null, null); db.delete("outbox", null, null); db.delete("skipped", null, null); db.delete("used", null, null)
        prefs.edit().remove("linkEpoch").apply()
        mediaDir.listFiles()?.forEach { it.delete() }; avatarDir.listFiles()?.forEach { it.delete() }; senderDir.listFiles()?.forEach { it.delete() }; senderDir.mkdirs()
        touchedAll()
        bump()
    }

    fun setIncluded(pkg: String, on: Boolean) {
        writableDatabase.execSQL("INSERT OR IGNORE INTO source(pkg, included) VALUES(?, 1)", arrayOf(pkg))
        writableDatabase.execSQL("UPDATE source SET included=? WHERE pkg=?", arrayOf<Any>(if (on) 1 else 0, pkg))
        excludedCache = null
        bump()
    }

    // ── reading ─────────────────────────────────────────────────────────────

    @Volatile private var excludedCache: Set<String>? = null
    /** Apps the person switched off. */
    fun excluded(): Set<String> = excludedCache ?: readableDatabase.rawQuery("SELECT pkg FROM source WHERE included=0", null).use { c ->
        buildSet { while (c.moveToNext()) add(c.getString(0)) }
    }.also { excludedCache = it }

    private fun conv(c: Cursor) = Conv(
        id = c.getLong(0), pkg = c.getString(1), key = c.getString(2), title = c.getString(3), group = c.getInt(4) != 0,
        lastTime = c.getLong(5), lastText = c.getString(6), lastSender = c.getString(7), lastOut = c.getInt(8) != 0,
        unread = c.getInt(9), pinned = c.getInt(10) != 0, archived = c.getInt(11) != 0, draft = c.getString(12), addr = c.getString(13), context = c.getString(14), space = c.getString(15),
        color = c.getString(16), notify = c.getInt(17), remindAt = c.getLong(18), remindNote = c.getString(19), kind = c.getInt(20), community = c.getInt(21) != 0,
    )
    /** The conversation's group is a community: eumessages filed it from its notifications, or the person put it beside ones so filed. */
    private val communityCol get() = "(space!='' AND (space_auto=1 OR EXISTS(SELECT 1 FROM conv x WHERE x.pkg=conv.pkg AND x.space=conv.space AND x.space_auto=1)))"
    private val convCols get() = "id, pkg, key, title, grp, last_time, last_text, last_sender, last_out, unread, pinned, archived, draft, addr, context, space, color, notify, remind_at, remind_note, kind, $communityCol"

    /** Pinned first, then newest first. [query] matches names and message text. */
    fun conversations(pkg: String?, query: String, archived: Boolean, unreadOnly: Boolean, space: String? = null, later: Boolean = false, kind: Int? = null, communities: Boolean = false): List<Hit> {
        val where = StringBuilder("archived=?"); val args = mutableListOf(if (archived) "1" else "0")
        where.append(kindClause())
        if (kind != null) where.append(" AND kind=$kind")
        if (pkg != null) { where.append(" AND pkg=?"); args += pkg }
        if (unreadOnly) where.append(" AND unread>0")
        if (space != null) { where.append(" AND space=?"); args += space }
        if (later) where.append(" AND remind_at>0")
        if (communities) where.append(" AND $communityCol")
        // every word, in any order, in the name or a message (shared/Search.kt, the desktop's rule too)
        val words = Search.words(query)
        Search.convClause(words).let { (sql, a) -> where.append(sql); args.addAll(a) }
        // newest first; a last time ahead of now (kept from before MailTime) never stands first
        return readableDatabase.rawQuery("SELECT $convCols FROM conv WHERE $where ORDER BY pinned DESC, CASE WHEN last_time>${System.currentTimeMillis() + com.eumeter.eumessages.MailTime.AHEAD} THEN 0 ELSE last_time END DESC", args.toTypedArray()).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val cv = conv(c)
                    val rest = Search.notInName(cv.title + "\n" + cv.space, words)
                    add(Hit(cv, if (rest.isEmpty()) null else snippet(cv.id, rest)))
                }
            }
        // a search lists the people first: who is named so, then where the words were said (shared/Search.kt)
        }.let { hits -> if (words.isEmpty()) hits else Search.peopleFirst(hits) { it.snippet == null } }
    }

    /** The newest message holding every word in [words]; failing that, the newest holding any. */
    private fun snippet(conv: Long, words: List<String>): String? {
        for ((sql, a) in listOf(Search.snippetAll(words), Search.snippetAny(words))) {
            readableDatabase.rawQuery("SELECT text FROM msg WHERE conv=? AND $sql ORDER BY time DESC LIMIT 1", arrayOf(conv.toString()) + a).use {
                if (it.moveToFirst()) return it.getString(0)
            }
        }
        return null
    }

    /** One app's conversations whose name matches, the most recently active first — the people to pick from under New. */
    fun convsOf(pkg: String, query: String, max: Int = 40): List<Conv> =
        readableDatabase.rawQuery("SELECT $convCols FROM conv WHERE pkg=? AND title LIKE ? ORDER BY last_time DESC, id DESC LIMIT $max", arrayOf(pkg, "%${query.trim()}%")).use { c ->
            buildList { while (c.moveToNext()) add(conv(c)) }
        }

    /** Unread conversations, not archived; [kind] = only [Rules.MESSAGES] or [Rules.EMAILS] (a side), null = both. */
    fun unreadCount(kind: Int? = null): Int = readableDatabase.rawQuery(
        "SELECT COUNT(*) FROM conv WHERE unread>0 AND archived=0 AND notify!=1" + kindClause() + (if (kind != null) " AND kind=$kind" else ""), null,
    ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /** Whether any group stands under a community. */
    fun hasCommunities(): Boolean = readableDatabase.rawQuery("SELECT EXISTS(SELECT 1 FROM conv WHERE space_auto=1 AND space!=''" + kindClause() + ")", null).use { it.moveToFirst() && it.getInt(0) == 1 }

    /** Unread conversations per app (not archived, not muted): the strip's orbs. */
    fun unreadBySource(): Map<String, Int> = readableDatabase.rawQuery(
        "SELECT pkg, COUNT(*) FROM conv WHERE unread>0 AND archived=0 AND notify!=1" + kindClause() + " GROUP BY pkg", null,
    ).use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getInt(1)) } }

    fun conv(id: Long): Conv? =
        readableDatabase.rawQuery("SELECT $convCols FROM conv WHERE id=?", arrayOf(id.toString())).use { if (it.moveToFirst()) conv(it) else null }

    fun convByKey(pkg: String, key: String): Conv? =
        readableDatabase.rawQuery("SELECT $convCols FROM conv WHERE pkg=? AND key=?", arrayOf(pkg, key)).use { if (it.moveToFirst()) conv(it) else null }

    fun archivedCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM conv WHERE archived=1" + kindClause(), null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /** The newest messages from the other side that are still unread — what a notification for this conversation shows. Oldest first. */
    fun unreadMessages(conv: Long, max: Int = 8, count: Int? = null): List<Msg> {
        // [count]: how many were unread when that is no longer what the row says (a Mark all read sent later, HeldRead)
        val n = (count ?: conv(conv)?.unread ?: 0).coerceIn(1, max)
        return readableDatabase.rawQuery("SELECT id, sender, text, time, out, media FROM msg WHERE conv=? AND out=0 ORDER BY time DESC, id DESC LIMIT $n", arrayOf(conv.toString())).use { c ->
            buildList { while (c.moveToNext()) add(Msg(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3), false, c.getString(5))) }
        }.asReversed()
    }

    /**
     * The same person in other apps: conversations whose number ends in the
     * same nine digits (one app writes +44 7700…, another 07700…), or whose
     * mail address is the same. Groups never match.
     */
    fun samePerson(c: Conv): List<Conv> {
        if (c.addr.isEmpty() || c.group) return emptyList()
        fun tail(a: String) = if ('@' in a) a.lowercase() else a.filter { it.isDigit() }.takeLast(9).takeIf { it.length == 9 }
        val mine = tail(c.addr) ?: return emptyList()
        return readableDatabase.rawQuery("SELECT $convCols FROM conv WHERE addr!='' AND grp=0 AND id!=? ORDER BY last_time DESC", arrayOf(c.id.toString())).use { cur ->
            buildList { while (cur.moveToNext()) conv(cur).let { if (tail(it.addr) == mine) add(it) } }
        }
    }

    /** Oldest first. */
    fun messages(conv: Long): List<Msg> =
        readableDatabase.rawQuery("SELECT $msgCols FROM msg WHERE conv=? ORDER BY time, id", arrayOf(conv.toString())).use { c ->
            buildList { while (c.moveToNext()) add(msg(c)) }
        }
    private val msgCols = "id, sender, text, time, out, media, star, gone, was, react, react_to, state, ref, call, got, seen, revs, wid, wreact, trans"
    private fun msg(c: Cursor) = Msg(
        c.getLong(0), c.getString(1), c.getString(2), c.getLong(3), c.getInt(4) != 0, c.getString(5), c.getInt(6) != 0, c.getInt(7) != 0, c.getString(8),
        c.getString(9), if (c.isNull(10)) null else c.getLong(10), c.getInt(11), c.getString(12), Calls.decode(c.getString(13)),
        c.getLong(14), c.getLong(15), c.getString(16)?.split(',')?.mapNotNull { it.toLongOrNull() }.orEmpty(), c.getString(17), c.getString(18), c.getString(19),
    )

    /**
     * The newest [max] messages a conversation shows as bubbles ([msgs], oldest first), the reaction lines placed on
     * them ([reactions], by the message they are about) and whether older ones are left ([more]). A reaction line
     * whose message is in the conversation is never a bubble of its own, wherever that message stands, so a page
     * counts bubbles only. (The thread shows a screenful and reads further back as it is scrolled: [messages] read
     * the whole history at every change.)
     */
    class Page(val msgs: List<Msg>, val reactions: Map<Long, List<Msg>>, val more: Boolean)
    fun page(conv: Long, max: Int): Page {
        val c = conv.toString()
        val newest = readableDatabase.rawQuery(
            "SELECT $msgCols FROM msg WHERE conv=? AND NOT (react IS NOT NULL AND react_to IS NOT NULL AND react_to IN (SELECT id FROM msg WHERE conv=?)) " +
                "ORDER BY time DESC, id DESC LIMIT ${max.toLong() + 1}", arrayOf(c, c),
        ).use { cur -> buildList { while (cur.moveToNext()) add(msg(cur)) } }
        val more = newest.size > max
        val msgs = newest.take(max).asReversed()
        if (msgs.isEmpty()) return Page(msgs, emptyMap(), more)
        val ids = msgs.mapTo(HashSet()) { it.id }
        val reactions = readableDatabase.rawQuery(
            "SELECT ${msgCols.split(", ").joinToString(", ") { "r.$it" }} FROM msg r JOIN msg t ON t.id=r.react_to WHERE r.conv=? AND r.react IS NOT NULL AND t.conv=? AND t.time>=? ORDER BY r.time, r.id",
            arrayOf(c, c, msgs.first().time.toString()),
        ).use { cur -> buildList { while (cur.moveToNext()) add(msg(cur)) } }.filter { it.reactTo in ids }.groupBy { it.reactTo!! }
        return Page(msgs, reactions, more)
    }

    /** How many of the conversation's newest rows have to be read for [msg] to be among them (a thread opened at a message). */
    fun countFrom(conv: Long, msg: Long): Int = readableDatabase.rawQuery(
        "SELECT COUNT(*) FROM msg WHERE conv=? AND time>=(SELECT time FROM msg WHERE id=?)", arrayOf(conv.toString(), msg.toString()),
    ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /** How many conversations of each category are held (whether or not the category is in the inbox). */
    fun kindCounts(): Pair<Int, Int> = readableDatabase.rawQuery("SELECT SUM(kind=0), SUM(kind=1) FROM conv", null).use { if (it.moveToFirst()) it.getInt(0) to it.getInt(1) else 0 to 0 }

    /** Every app seen, most recently heard from first (never A–Z). */
    fun sources(): List<Source> =
        readableDatabase.rawQuery(
            "SELECT s.pkg, s.included, COALESCE((SELECT MAX(last_time) FROM conv WHERE conv.pkg=s.pkg), 0) AS t, s.hidden, " +
                "COALESCE((SELECT MIN(kind) FROM conv WHERE conv.pkg=s.pkg), -1) FROM source s ORDER BY t DESC", null
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    // a mail app: every conversation it has is mail, or (none yet) it is one of the known ones
                    val kind = when (c.getInt(4)) { Rules.EMAILS -> Rules.EMAILS; -1 -> Rules.kind(c.getString(0), null); else -> Rules.MESSAGES }
                    add(Source(c.getString(0), c.getInt(1) != 0, c.getLong(2), c.getLong(3), kind))
                }
            }
        }

    companion object {
        @Volatile private var instance: Store? = null
        fun get(context: Context): Store = instance ?: synchronized(this) {
            instance ?: Store(context.applicationContext).also {
                instance = it; OwnRoutes.attach(context); MessagesWidget.follow(context.applicationContext, it)
                // a send the last run of the app never finished (ten minutes: a text's own report may still come in)
                runCatching { it.failStaleSending(System.currentTimeMillis() - 10 * 60_000) }
            }
        }
    }
}

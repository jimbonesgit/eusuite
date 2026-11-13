package com.eumeter.eumessages

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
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
)

/** A conversation as the inbox lists it; [snippet] = the message a search matched, when it was not the name. */
data class Hit(val conv: Conv, val snippet: String?)

/** [media] = a picture kept beside the database (file name under [Store.mediaDir]). */
data class Msg(val id: Long, val sender: String, val text: String, val time: Long, val out: Boolean, val media: String?)

/** An app messages have come from; [included] off = eumessages ignores it from now on. */
/** [hiddenAt] = when the app last posted a message notification with its content withheld (a locked chat, a privacy setting). */
data class Source(val pkg: String, val included: Boolean, val lastTime: Long, val hiddenAt: Long)

/** One message as read out of a notification. */
data class Incoming(val sender: String, val text: String, val time: Long, val out: Boolean, val media: String? = null)

/** What one notification says: which conversation, and the messages it carries. */
data class Parsed(val key: String, val title: String, val group: Boolean, val styled: Boolean, val messages: List<Incoming>)

/**
 * EVERYTHING eumessages KEEPS: a private SQLite file, never backed up, never
 * sent anywhere (the app has no INTERNET). Raw rows — one per message as it
 * arrived — and the views sort and summarise.
 *
 * A message is the same message when its conversation, time, sender and
 * text agree: apps re-post a conversation's whole unread run with every new
 * message, so the same rows arrive again and again and must land once.
 */
class Store private constructor(context: Context) : SQLiteOpenHelper(context, "messages.db", null, 3) {

    /** Pictures that arrived with messages. */
    val mediaDir = java.io.File(context.filesDir, "media").apply { mkdirs() }
    /** One face per conversation, as its app showed it: <conversation id>.png */
    val avatarDir = java.io.File(context.filesDir, "avatars").apply { mkdirs() }
    fun avatarFile(conv: Long) = java.io.File(avatarDir, "$conv.png")
    private val prefs = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /** Reading a conversation here also marks it read in its own app (which clears its notification). Off unless asked. */
    var markReadThere: Boolean
        get() = prefs.getBoolean("markReadThere", false)
        set(v) { prefs.edit().putBoolean("markReadThere", v).apply(); bump() }


    private val _version = MutableStateFlow(0)
    /** Ticks whenever anything a screen shows may have changed. */
    val version: StateFlow<Int> = _version
    fun bump() { _version.value++ }

    /** The conversation on screen right now: what arrives there is already seen. */
    @Volatile var openConv: Long = -1

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE conv(id INTEGER PRIMARY KEY, pkg TEXT NOT NULL, key TEXT NOT NULL, title TEXT NOT NULL, " +
                "grp INTEGER NOT NULL DEFAULT 0, last_time INTEGER NOT NULL DEFAULT 0, last_text TEXT NOT NULL DEFAULT '', " +
                "last_sender TEXT NOT NULL DEFAULT '', last_out INTEGER NOT NULL DEFAULT 0, unread INTEGER NOT NULL DEFAULT 0, " +
                "pinned INTEGER NOT NULL DEFAULT 0, archived INTEGER NOT NULL DEFAULT 0, draft TEXT NOT NULL DEFAULT '', UNIQUE(pkg, key))"
        )
        db.execSQL(
            "CREATE TABLE msg(id INTEGER PRIMARY KEY, conv INTEGER NOT NULL, sender TEXT NOT NULL, text TEXT NOT NULL, " +
                "time INTEGER NOT NULL, out INTEGER NOT NULL DEFAULT 0, media TEXT)"
        )
        db.execSQL("CREATE INDEX msg_conv_time ON msg(conv, time)")
        db.execSQL("CREATE TABLE source(pkg TEXT PRIMARY KEY, included INTEGER NOT NULL DEFAULT 1, hidden INTEGER NOT NULL DEFAULT 0)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE msg ADD COLUMN media TEXT")
            db.execSQL("ALTER TABLE conv ADD COLUMN draft TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 3) db.execSQL("ALTER TABLE source ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
    }

    // ── writing ─────────────────────────────────────────────────────────────

    /** Lands what a notification carried. Returns the conversation's id. */
    @Synchronized
    fun ingest(pkg: String, p: Parsed): Long {
        val db = writableDatabase
        var changed = false
        var id: Long
        db.beginTransaction()
        try {
            db.execSQL("INSERT OR IGNORE INTO source(pkg, included) VALUES(?, 1)", arrayOf(pkg))
            id = db.rawQuery("SELECT id FROM conv WHERE pkg=? AND key=?", arrayOf(pkg, p.key)).use { if (it.moveToFirst()) it.getLong(0) else -1L }
            if (id < 0 && !p.key.startsWith("t:")) {
                // A conversation first known only by its name (an import, an app that named no conversation id yet)
                // is the same conversation once its real id shows up: adopt it rather than start a twin.
                id = db.rawQuery("SELECT id FROM conv WHERE pkg=? AND key=?", arrayOf(pkg, "t:" + p.title)).use { if (it.moveToFirst()) it.getLong(0) else -1L }
                if (id >= 0) db.update("conv", ContentValues().apply { put("key", p.key) }, "id=?", arrayOf(id.toString()))
            }
            if (id < 0) {
                id = db.insert("conv", null, ContentValues().apply {
                    put("pkg", pkg); put("key", p.key); put("title", p.title); put("grp", if (p.group) 1 else 0)
                })
                changed = true
            }
            var fresh = 0
            var newest: Incoming? = null
            for (m in p.messages.sortedBy { it.time }) {
                if (has(db, id, m)) {
                    // the same message, now with its picture
                    if (m.media != null) db.execSQL(
                        "UPDATE msg SET media=? WHERE conv=? AND time=? AND sender=? AND text=? AND media IS NULL",
                        arrayOf(m.media, id, m.time, m.sender, m.text),
                    ).also { changed = true }
                    continue
                }
                if (m.out && sentFromHere(db, id, m)) continue
                if (!p.styled && sameAsLatest(db, id, m)) continue
                db.insert("msg", null, ContentValues().apply {
                    put("conv", id); put("sender", m.sender); put("text", m.text); put("time", m.time); put("out", if (m.out) 1 else 0); put("media", m.media)
                })
                changed = true
                if (!m.out) fresh++
                if (newest == null || m.time >= newest.time) newest = m
            }
            val cv = ContentValues()
            if (p.title.isNotBlank()) { cv.put("title", p.title); cv.put("grp", if (p.group) 1 else 0) }
            val lastTime = db.rawQuery("SELECT last_time FROM conv WHERE id=?", arrayOf(id.toString())).use { if (it.moveToFirst()) it.getLong(0) else 0L }
            if (newest != null && newest.time >= lastTime) {
                cv.put("last_time", newest.time); cv.put("last_text", newest.text)
                cv.put("last_sender", newest.sender); cv.put("last_out", if (newest.out) 1 else 0)
            }
            if (cv.size() > 0) db.update("conv", cv, "id=?", arrayOf(id.toString()))
            if (fresh > 0) {
                // news brings a conversation back out of the archive
                if (id == openConv) db.execSQL("UPDATE conv SET archived=0 WHERE id=?", arrayOf(id))
                else db.execSQL("UPDATE conv SET unread=unread+?, archived=0 WHERE id=?", arrayOf(fresh, id))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        if (changed) bump()
        return id
    }

    private fun has(db: SQLiteDatabase, conv: Long, m: Incoming): Boolean =
        db.rawQuery("SELECT 1 FROM msg WHERE conv=? AND time=? AND sender=? AND text=? LIMIT 1", arrayOf(conv.toString(), m.time.toString(), m.sender, m.text)).use { it.moveToFirst() }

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

    /** A reply sent from eumessages, written down at once. */
    @Synchronized
    fun addOutgoing(conv: Long, text: String, time: Long) {
        val db = writableDatabase
        db.insert("msg", null, ContentValues().apply { put("conv", conv); put("sender", ""); put("text", text); put("time", time); put("out", 1) })
        db.update("conv", ContentValues().apply {
            put("last_time", time); put("last_text", text); put("last_sender", ""); put("last_out", 1); put("unread", 0); put("draft", "")
        }, "id=?", arrayOf(conv.toString()))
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
    fun convForImport(pkg: String, title: String, group: Boolean): Long {
        val db = writableDatabase
        db.execSQL("INSERT OR IGNORE INTO source(pkg, included) VALUES(?, 1)", arrayOf(pkg))
        db.rawQuery("SELECT id FROM conv WHERE pkg=? AND (key=? OR title=?) ORDER BY last_time DESC LIMIT 1", arrayOf(pkg, "t:$title", title)).use { if (it.moveToFirst()) return it.getLong(0) }
        return db.insert("conv", null, ContentValues().apply { put("pkg", pkg); put("key", "t:$title"); put("title", title); put("grp", if (group) 1 else 0) })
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
            val have = HashMap<String, MutableList<Long>>()
            db.rawQuery("SELECT text, time, out FROM msg WHERE conv=?", arrayOf(conv.toString())).use { c ->
                while (c.moveToNext()) have.getOrPut(c.getInt(2).toString() + c.getString(0)) { ArrayList() } += c.getLong(1)
            }
            var newest: Incoming? = null
            for (m in messages) {
                val k = (if (m.out) "1" else "0") + m.text
                val times = have.getOrPut(k) { ArrayList() }
                if (times.any { abs(it - m.time) < 90_000 }) continue
                times += m.time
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
        bump()
        return added
    }

    private fun set(conv: Long, column: String, value: Int) {
        writableDatabase.update("conv", ContentValues().apply { put(column, value) }, "id=?", arrayOf(conv.toString()))
        bump()
    }
    fun markRead(conv: Long) = set(conv, "unread", 0)
    fun markUnread(conv: Long) = set(conv, "unread", 1)
    fun setPinned(conv: Long, on: Boolean) = set(conv, "pinned", if (on) 1 else 0)
    fun setArchived(conv: Long, on: Boolean) = set(conv, "archived", if (on) 1 else 0)

    fun markRead(pkg: String, key: String) {
        val n = writableDatabase.update("conv", ContentValues().apply { put("unread", 0) }, "pkg=? AND key=? AND unread>0", arrayOf(pkg, key))
        if (n > 0) bump()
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
        avatarFile(conv).delete()
        db.delete("msg", "conv=?", arrayOf(conv.toString())); db.delete("conv", "id=?", arrayOf(conv.toString()))
        bump()
    }

    @Synchronized
    fun deleteAll() {
        val db = writableDatabase
        db.delete("msg", null, null); db.delete("conv", null, null)
        mediaDir.listFiles()?.forEach { it.delete() }; avatarDir.listFiles()?.forEach { it.delete() }
        bump()
    }

    fun setIncluded(pkg: String, on: Boolean) {
        writableDatabase.execSQL("INSERT OR REPLACE INTO source(pkg, included) VALUES(?, ?)", arrayOf(pkg, if (on) 1 else 0))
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
        unread = c.getInt(9), pinned = c.getInt(10) != 0, archived = c.getInt(11) != 0, draft = c.getString(12),
    )
    private val convCols = "id, pkg, key, title, grp, last_time, last_text, last_sender, last_out, unread, pinned, archived, draft"

    /** Pinned first, then newest first. [query] matches names and message text. */
    fun conversations(pkg: String?, query: String, archived: Boolean, unreadOnly: Boolean): List<Hit> {
        val where = StringBuilder("archived=?"); val args = mutableListOf(if (archived) "1" else "0")
        if (pkg != null) { where.append(" AND pkg=?"); args += pkg }
        if (unreadOnly) where.append(" AND unread>0")
        val q = query.trim()
        if (q.isNotEmpty()) {
            where.append(" AND (title LIKE ? OR id IN (SELECT conv FROM msg WHERE text LIKE ?))"); args += "%$q%"; args += "%$q%"
        }
        return readableDatabase.rawQuery("SELECT $convCols FROM conv WHERE $where ORDER BY pinned DESC, last_time DESC", args.toTypedArray()).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val cv = conv(c)
                    add(Hit(cv, if (q.isEmpty() || cv.title.contains(q, ignoreCase = true)) null else snippet(cv.id, q)))
                }
            }
        }
    }

    private fun snippet(conv: Long, q: String): String? =
        readableDatabase.rawQuery("SELECT text FROM msg WHERE conv=? AND text LIKE ? ORDER BY time DESC LIMIT 1", arrayOf(conv.toString(), "%$q%")).use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    fun unreadCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM conv WHERE unread>0 AND archived=0", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    fun conv(id: Long): Conv? =
        readableDatabase.rawQuery("SELECT $convCols FROM conv WHERE id=?", arrayOf(id.toString())).use { if (it.moveToFirst()) conv(it) else null }

    fun archivedCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM conv WHERE archived=1", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /** Oldest first. */
    fun messages(conv: Long): List<Msg> =
        readableDatabase.rawQuery("SELECT id, sender, text, time, out, media FROM msg WHERE conv=? ORDER BY time, id", arrayOf(conv.toString())).use { c ->
            buildList { while (c.moveToNext()) add(Msg(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3), c.getInt(4) != 0, c.getString(5))) }
        }

    /** Every app seen, most recently heard from first (never A–Z). */
    fun sources(): List<Source> =
        readableDatabase.rawQuery(
            "SELECT s.pkg, s.included, COALESCE((SELECT MAX(last_time) FROM conv WHERE conv.pkg=s.pkg), 0) AS t, s.hidden FROM source s ORDER BY t DESC", null
        ).use { c -> buildList { while (c.moveToNext()) add(Source(c.getString(0), c.getInt(1) != 0, c.getLong(2), c.getLong(3))) } }

    companion object {
        @Volatile private var instance: Store? = null
        fun get(context: Context): Store = instance ?: synchronized(this) {
            instance ?: Store(context.applicationContext).also { instance = it }
        }
    }
}

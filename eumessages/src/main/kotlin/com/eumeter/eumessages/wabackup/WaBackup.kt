package com.eumeter.eumessages.wabackup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.ContactsContract
import android.provider.DocumentsContract
import android.util.Base64
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.eumeter.eumessages.Contacts
import com.eumeter.eumessages.Store
import com.eumeter.eumessages.signal.Sealer
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * READING THE PERSON'S OWN WHATSAPP BACKUP (MSG-3; Jim asked, docs/ROUND_2026-11-23.md §12.3). Opt-in, phone
 * only. WhatsApp writes an end-to-end encrypted backup every night into Android/media/com.whatsapp/WhatsApp/Databases;
 * with the person's own 64-digit key eumessages opens it ([Crypt15]), reads the database inside read-only ([WaRead])
 * and lands every chat in its store, without doubling what notifications already brought ([Store.importBackupChat]).
 *
 * Nothing is sent anywhere and nothing contacts WhatsApp: the folder is one the person picks in Android's own folder
 * picker (no storage permission is asked), the key is typed or pasted once and kept sealed by Android's keystore
 * ([Sealer], as Signal's account is), and "Forget key" removes it. The database is decrypted into eumessages'
 * private cache only for the time of the read and deleted after, whatever happened.
 */
object WaBackup {
    private fun prefs(context: Context) = context.getSharedPreferences("wabackup", Context.MODE_PRIVATE)

    /** The switch: the whole consent (nothing is read while it is off). */
    fun on(context: Context) = prefs(context).getBoolean("on", false)
    fun setOn(context: Context, v: Boolean) {
        prefs(context).edit().putBoolean("on", v).apply()
        if (v) schedule(context) else WorkManager.getInstance(context).cancelUniqueWork(WORK)
        Store.get(context).bump()
    }

    /** The folder picked (Databases, or the WhatsApp folder above it); null = none yet. */
    fun folder(context: Context): Uri? = prefs(context).getString("tree", null)?.let(Uri::parse)
    fun setFolder(context: Context, tree: Uri) {
        runCatching { context.contentResolver.takePersistableUriPermission(tree, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        // a new folder: whatever was read from the old one is no reason not to read this one
        prefs(context).edit().putString("tree", tree.toString()).remove("lastName").remove("lastModified").remove("lastSize").apply()
        WaMedia.forget()
        Store.get(context).bump()
    }
    /** The folder as a person reads it ("WhatsApp › Databases"). */
    fun folderName(tree: Uri): String = DocumentsContract.getTreeDocumentId(tree).substringAfter(':').split('/').takeLast(2).joinToString(" › ")

    fun hasKey(context: Context) = prefs(context).contains("key")
    /** Kept sealed; false = not 64 hex digits (nothing kept). */
    fun keepKey(context: Context, typed: String): Boolean {
        val root = Crypt15.parseKey(typed) ?: return false
        prefs(context).edit().putString("key", Base64.encodeToString(Sealer.seal(root), Base64.NO_WRAP)).remove("lastName").remove("lastModified").remove("lastSize").apply()
        Store.get(context).bump()
        return true
    }
    fun forgetKey(context: Context) { prefs(context).edit().remove("key").apply(); Store.get(context).bump() }
    private fun key(context: Context): ByteArray? = prefs(context).getString("key", null)?.let { runCatching { Sealer.open(Base64.decode(it, Base64.NO_WRAP)) }.getOrNull() }

    /** The backup last read: when WhatsApp wrote it (0 = none read yet). */
    fun lastBackup(context: Context): Long = prefs(context).getLong("lastModified", 0L)
    /** What the last read said, in a sentence; "" = never read. */
    fun lastResult(context: Context): String = prefs(context).getString("lastResult", "") ?: ""
    /** The app the backup is of (WhatsApp, or WhatsApp Business: com.whatsapp.w4b, whose folder says so). */
    fun pkg(context: Context): String = if (folder(context)?.toString()?.contains("w4b") == true) "com.whatsapp.w4b" else "com.whatsapp"

    private const val WORK = "whatsapp-backup"

    /** Looked for every six hours (WhatsApp writes one a night; it is read once, when it is new). */
    fun schedule(context: Context) {
        if (!on(context)) return
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<Work>(6, TimeUnit.HOURS).setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build()).build(),
        )
    }

    class Work(context: Context, params: WorkerParameters) : Worker(context, params) {
        override fun doWork(): Result { runCatching { read(applicationContext, force = false) }; return Result.success() }
    }

    private class Found(val doc: Uri, val name: String, val modified: Long, val size: Long)

    /** The newest backup in the folder: msgstore.db.crypt15 (tonight's), else the newest dated one. */
    private fun newest(context: Context, tree: Uri): Found? {
        val cr = context.contentResolver
        fun children(parentDoc: String): List<Array<Any?>> = runCatching {
            cr.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentDoc), arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_SIZE,
            ), null, null, null)?.use { c -> buildList { while (c.moveToNext()) add(arrayOf<Any?>(c.getString(0), c.getString(1), c.getString(2), c.getLong(3), c.getLong(4))) } }.orEmpty()
        }.getOrDefault(emptyList())
        val top = DocumentsContract.getTreeDocumentId(tree)
        var list = children(top)
        // the WhatsApp folder picked instead of Databases: look inside it
        list.firstOrNull { it[1] == "Databases" && it[2] == DocumentsContract.Document.MIME_TYPE_DIR }?.let { list = children(it[0] as String) }
        val backups = list.filter { (it[1] as String?)?.let { n -> n.startsWith("msgstore") && n.endsWith(".crypt15") } == true }
        val pick = backups.firstOrNull { it[1] == "msgstore.db.crypt15" } ?: backups.maxByOrNull { it[3] as Long } ?: return null
        return Found(DocumentsContract.buildDocumentUriUsingTree(tree, pick[0] as String), pick[1] as String, pick[3] as Long, pick[4] as Long)
    }

    /**
     * Reads the newest backup if it is one not read yet ([force]: read it again anyway). Returns the sentence that
     * says what happened, which is also kept for Settings. Blocking: off the main thread.
     */
    @Synchronized
    fun read(context: Context, force: Boolean): String {
        if (!on(context)) return ""
        val p = prefs(context)
        val tree = folder(context) ?: return say(context, "Choose WhatsApp's backup folder first.")
        val root = key(context) ?: return say(context, if (hasKey(context)) "The kept key can't be opened on this phone any more: forget it and enter it again." else "Enter your 64-digit key first.")
        val f = newest(context, tree) ?: return say(context, "No WhatsApp backup (msgstore….crypt15) is in that folder.")
        if (!force && f.name == p.getString("lastName", null) && f.modified == p.getLong("lastModified", -1) && f.size == p.getLong("lastSize", -1)) return lastResult(context)
        val tmp = File(context.cacheDir, "wa-${System.nanoTime()}.db")
        try {
            context.contentResolver.openInputStream(f.doc)?.buffered(1 shl 16)?.use { input ->
                tmp.outputStream().buffered(1 shl 16).use { out -> Crypt15.decrypt(input, root, out) }
            } ?: return say(context, "The backup couldn't be opened.")
            val magic = tmp.inputStream().use { s -> ByteArray(16).also { s.read(it) } }
            if (!magic.contentEquals(Crypt15.SQLITE_MAGIC)) return say(context, "That backup opened, but it isn't the messages database.")
            val (chats, added) = SQLiteDatabase.openDatabase(tmp.path, null, SQLiteDatabase.OPEN_READONLY).use { db -> land(context, AndroidSql(db)) }
            p.edit().putString("lastName", f.name).putLong("lastModified", f.modified).putLong("lastSize", f.size).apply()
            return say(context, "Read ${chats} chats, ${added} new messages.")
        } catch (e: Crypt15.WrongKey) {
            return say(context, "The key doesn't open this backup. Check the 64 digits, or the backup may be damaged.")
        } catch (e: Crypt15.NotABackup) {
            return say(context, e.message ?: "That file isn't a WhatsApp backup.")
        } catch (e: WaRead.Unreadable) {
            return say(context, e.message ?: "This backup can't be read yet.")
        } catch (e: Exception) {
            return say(context, "The backup couldn't be read (${e.javaClass.simpleName}).")
        } finally {
            for (suffix in listOf("", "-journal", "-wal", "-shm")) File(tmp.path + suffix).delete()
        }
    }

    private fun say(context: Context, s: String): String {
        prefs(context).edit().putString("lastResult", s).apply()
        Store.get(context).bump()
        return s
    }

    /** Every chat of the backup into the store; (chats, new rows). */
    internal fun land(context: Context, sql: WaSql): Pair<Int, Int> {
        WaRead.check(sql)
        val store = Store.get(context)
        val pkg = pkg(context)
        val names = HashMap<String, String>()
        fun nameOf(jid: String?): String {
            val number = WaRead.numberOf(jid) ?: return jid?.substringBefore('@').orEmpty()
            return names.getOrPut(number) { contactName(context, number) ?: number }
        }
        var chats = 0; var added = 0
        for (chat in WaRead.chats(sql)) {
            val title = chat.subject ?: nameOf(chat.jid)
            val conv = store.convForBackup(pkg, chat.jid, title, chat.group, chat.number.orEmpty())
            added += store.importBackupChat(conv, items(WaRead.messages(sql, chat.row), WaRead.reactions(sql, chat.row), chat, ::nameOf))
            chats++
        }
        return chats to added
    }

    /** The backup's rows as the store takes them ([Store.BackupItem]). */
    internal fun items(msgs: List<WaRead.Msg>, reactions: List<WaRead.Reaction>, chat: WaRead.Chat, nameOf: (String?) -> String): List<Store.BackupItem> {
        val byRow = msgs.associateBy { it.row }
        val out = ArrayList<Store.BackupItem>(msgs.size + reactions.size)
        for (m in msgs) {
            val words = WaRead.words(m) ?: continue
            val sender = when { m.fromMe -> ""; chat.group -> nameOf(m.sender); else -> nameOf(chat.jid) }
            out += Store.BackupItem(m.row, sender, words, WaRead.matchWords(m) ?: words, m.time, m.fromMe, file = m.mediaPath?.takeIf { it.isNotBlank() })
        }
        for (r in reactions) {
            if (r.emoji.isEmpty()) continue        // taken back: the newest standing reaction is what counts
            val target = byRow[r.parent] ?: continue
            val quoted = (WaRead.matchWords(target) ?: "").replace('\n', ' ').let { if (it.length > 40) it.take(39) + "…" else it }
            val sender = if (r.fromMe) "" else nameOf(r.sender ?: chat.jid.takeIf { !chat.group })
            out += Store.BackupItem(-1, sender, "Reacted ${r.emoji} to “$quoted”", "", r.time, r.fromMe, react = r.emoji, reactTo = r.parent)
        }
        return out
    }

    /** A number's name in the phone's contacts, when eumessages may read them (Settings › Contacts); null otherwise. */
    private fun contactName(context: Context, number: String): String? {
        if (!Contacts.allowed(context)) return null
        return runCatching {
            context.contentResolver.query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)), arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /** Android's SQLite as [WaSql]. */
    private class AndroidSql(private val db: SQLiteDatabase) : WaSql {
        override fun tables(): Set<String> = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }
        override fun columns(table: String): Set<String> = db.rawQuery("PRAGMA table_info(\"${table.replace("\"", "")}\")", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(1)) } }
        override fun each(sql: String, args: Array<String>, row: (WaRow) -> Unit) {
            db.rawQuery(sql, args).use { c ->
                val r = object : WaRow {
                    override fun long(i: Int) = if (c.isNull(i)) null else c.getLong(i)
                    override fun str(i: Int) = if (c.isNull(i)) null else c.getString(i)
                }
                while (c.moveToNext()) row(r)
            }
        }
    }
}

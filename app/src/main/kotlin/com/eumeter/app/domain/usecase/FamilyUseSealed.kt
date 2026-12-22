package com.eumeter.app.domain.usecase

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.eumeter.common.UseRows

/**
 * THE SEALED DAILY FILES OF A USE STREAM, READ ON THE PHONE: every writer's, this phone's own and the other
 * devices' (`messages-use/<writerId>/<yyyy-MM-dd>.csv`, carried here with the record).
 *
 * The phone showed only what its own eumessages knew. Since the computer's eumessages records arrivals too
 * (2026-12-22), a message may be in two writers' files, and one heard only on the computer in one: a view on
 * the phone reads all of them and counts each message once (UseRows.folded), which is what the computer does
 * with the same files. So both devices show the same figures for the days that are sealed.
 *
 * Read only, through the folder grant eumeter already has; nothing is written and nothing is copied. A sealed
 * file never changes, so each is read once while the app runs; the folders are listed again at most every
 * [LIST_EVERY_MS]. No folder chosen, or nothing there: no rows, never an error.
 */
object FamilyUseSealed {
    private const val LIST_EVERY_MS = 15 * 60_000L

    /** One entry of a folder: what it is opened by, its name, whether it is a folder. */
    class Child(val id: String, val name: String, val dir: Boolean)

    /** The record folder as this reader needs it (the phone: the storage-folder grant; a test: made-up files). */
    interface Folder {
        /** The entries of [id]; null = the record's top. */
        fun children(id: String?): List<Child>
        fun read(id: String): String?
    }

    /** One stream's files in one folder. */
    class Reader(private val folder: Folder, private val stream: UseRows.Stream, private val now: () -> Long = System::currentTimeMillis) {
        private var listedAt = Long.MIN_VALUE
        private var days: Map<String, List<Child>> = emptyMap()                 // writer → its day files
        private val parsed = HashMap<String, List<UseRows.Row>>()               // file id → its rows

        private fun list() {
            val top = folder.children(null).firstOrNull { it.dir && it.name == stream.dir }
            days = if (top == null) emptyMap() else folder.children(top.id).filter { it.dir }.associate { w ->
                w.name to folder.children(w.id).filter { !it.dir && UseRows.dateOfFile(it.name) != null }
            }
            listedAt = now()
        }

        /** Each writer's rows from the files dated [sinceDate] or later (null = all of them). */
        @Synchronized
        fun byWriter(sinceDate: String?): Map<String, List<UseRows.Row>> {
            if (listedAt == Long.MIN_VALUE || now() - listedAt >= LIST_EVERY_MS) list()
            return days.mapValues { (_, files) ->
                files.filter { sinceDate == null || (UseRows.dateOfFile(it.name) ?: "") >= sinceDate }.flatMap { f ->
                    // a file that could not be read is asked for again next time, never remembered as empty
                    parsed[f.id] ?: (folder.read(f.id)?.let { text -> UseRows.parse(text).also { parsed[f.id] = it } } ?: emptyList())
                }
            }.filterValues { it.isNotEmpty() }
        }
    }

    /**
     * What a view shows: this device's live rows ([live], under its own writer id [own]) with every sealed file,
     * each message once. The device's own sealed days and its live rows are the same rows and fold to one.
     */
    fun shown(stream: UseRows.Stream, own: String, live: List<UseRows.Row>, sealed: Map<String, List<UseRows.Row>>): List<UseRows.Row> =
        UseRows.folded(stream, sealed + (own to (sealed[own].orEmpty() + live)))

    /** The files dated from two days before [since] on: a day's file holds rows by their own clock, up to 14 h either side of UTC. */
    fun sinceDate(since: Long): String? =
        if (since <= 0L) null else java.time.LocalDate.ofEpochDay(Math.floorDiv(since, 86_400_000L)).minusDays(2).toString()

    // ── the phone's folder ──────────────────────────────────────────────────

    private class Saf(ctx: Context, private val tree: Uri) : Folder {
        private val cr = ctx.contentResolver
        override fun children(id: String?): List<Child> = runCatching {
            val out = ArrayList<Child>()
            cr.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id ?: DocumentsContract.getTreeDocumentId(tree)),
                arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE), null, null, null)?.use { c ->
                while (c.moveToNext()) out += Child(c.getString(0) ?: continue, c.getString(1) ?: continue, c.getString(2) == Document.MIME_TYPE_DIR)
            }
            out
        }.getOrDefault(emptyList())
        override fun read(id: String): String? = runCatching {
            cr.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, id))?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull()
    }

    private val readers = java.util.concurrent.ConcurrentHashMap<String, Reader>()

    /** The reader for [stream] in the folder at [folderUri] (kept while the app runs, one per folder and stream). */
    fun reader(ctx: Context, folderUri: String, stream: UseRows.Stream): Reader =
        readers.getOrPut("$folderUri|${stream.dir}") { Reader(Saf(ctx.applicationContext, Uri.parse(folderUri)), stream) }
}

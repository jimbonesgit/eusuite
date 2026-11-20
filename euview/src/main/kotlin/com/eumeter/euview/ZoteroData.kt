package com.eumeter.euview

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import java.io.File

/**
 * ZOTERO, OFFLINE AND READ-ONLY (docs/EUVIEW.md, "Zotero"). Two shapes of
 * library, both a folder the person picked in the system's folder picker:
 *
 *  - **Zotero's data folder** (`zotero.sqlite` + `storage/`), copied to the
 *    phone by the person's own means. euview copies the database into its
 *    own cache and reads THAT copy — the person's copy is never opened for
 *    writing (Zotero itself warns its database must only be changed by
 *    Zotero). When the folder's database changes, the copy is made again.
 *  - **A library export** (Zotero's "Export Library…" as BibTeX with "Export
 *    Files", or Better BibTeX): items and their files; no collections.
 *
 * No network, no account, nothing written back. Zotero's Web API is not
 * touched (that would need INTERNET; EUVIEW_BASE.md §4: eusync could carry it).
 */
data class ZLibrary(val id: Long, val name: String)
data class ZCollection(val id: Long, val libraryId: Long, val parentId: Long?, val name: String)
data class ZItem(
    val id: Long,
    val key: String,
    val type: String,
    val title: String,
    val creators: String,
    val year: String,
    val added: String,
    /** Every creator's name (the line above shortens to "Smith et al."), for search. */
    val names: String = "",
    /** The item's tags, comma-joined, for search. */
    val tags: String = "",
)
data class ZField(val name: String, val value: String)
data class ZAttachment(
    val id: Long,
    val key: String,
    val title: String,
    val contentType: String?,
    /** Where the file lies under the picked folder, as path parts; null = outside it (a linked file elsewhere, a web link). */
    val path: List<String>?,
    /** For a link to the web: the address. */
    val url: String? = null,
)
data class ZAnnotation(val type: String, val text: String, val comment: String, val colour: String?, val page: String)
data class ZDetail(
    val item: ZItem,
    val fields: List<ZField>,
    val creators: List<ZField>,
    val attachments: List<ZAttachment>,
    val notes: List<String>,
    /** Per attachment id: its Zotero annotations, in reading order. */
    val annotations: Map<Long, List<ZAnnotation>>,
)

/** One opened library: its collections and items, read on demand (blocking; off the main thread). */
interface ZoteroSource : AutoCloseable {
    val libraries: List<ZLibrary>
    fun collections(library: Long): List<ZCollection>
    /** [collection] null = all items; [ZoteroRules.UNFILED] = the items in no collection. */
    fun items(library: Long, collection: Long?): List<ZItem>
    fun detail(item: ZItem): ZDetail
    override fun close() {}
}

object ZoteroRules {
    const val UNFILED = -1L

    /**
     * Search over an item: every word of [query] found somewhere in its title, creators (all of
     * them), year or tags, ignoring case — "smith 2019 sleep" finds Smith's 2019 paper tagged sleep.
     */
    fun matches(item: ZItem, query: String): Boolean {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val hay = listOf(item.title, item.creators, item.names, item.year, item.tags).joinToString("\n")
        return words.all { hay.contains(it, ignoreCase = true) }
    }

    /** Zotero's annotation types (itemAnnotations.type). */
    fun annotationType(t: Int): String = when (t) {
        1 -> "Highlight"; 2 -> "Note"; 3 -> "Image"; 4 -> "Ink"; 5 -> "Underline"; 6 -> "Text"; else -> "Annotation"
    }

    /** The year in a Zotero date ("2019-03-00 March 2019") or a BibTeX one. */
    fun year(date: String?): String = date?.let { Regex("(\\d{4})").find(it)?.value }.orEmpty()

    /** "Smith", "Smith & Jones", "Smith et al." from last names in order. */
    fun creatorsLine(lastNames: List<String>): String = when (lastNames.size) {
        0 -> ""
        1 -> lastNames[0]
        2 -> "${lastNames[0]} & ${lastNames[1]}"
        else -> "${lastNames[0]} et al."
    }

    /** A stored attachment's place under the data folder: `storage:<name>` → storage/KEY/name. Linked files outside: null. */
    fun storagePath(key: String, linkMode: Int, path: String?): List<String>? = when {
        path == null -> null
        (linkMode == 0 || linkMode == 1 || linkMode == 4) && path.startsWith("storage:") -> listOf("storage", key, path.removePrefix("storage:"))
        // a linked file relative to Zotero's base folder: tried from the top of the picked folder
        linkMode == 2 && path.startsWith("attachments:") -> path.removePrefix("attachments:").split('/', '\\').filter { it.isNotEmpty() }
        else -> null
    }

    /** A note's text from Zotero's HTML: paragraphs and line breaks kept, tags dropped, entities read. */
    fun noteText(html: String): String {
        var s = html
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</(p|div|h[1-6]|li|tr|blockquote|pre)>"), "\n")
            .replace(Regex("(?i)<li[^>]*>"), "• ")
            .replace(Regex("<[^>]+>"), "")
        s = s.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
        s = Regex("&#(\\d+);").replace(s) { m -> m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value }
        s = s.replace("&amp;", "&")
        return s.lines().joinToString("\n") { it.trimEnd() }.replace(Regex("\n{3,}"), "\n\n").trim()
    }

    // ── BibTeX (a library export) ───────────────────────────────────────

    data class BibEntry(val type: String, val key: String, val fields: Map<String, String>)

    /** The entries of a .bib file: @type{key, field = {value} | "value" | number, …}. Comments and @string/@preamble skipped. */
    fun parseBib(text: String): List<BibEntry> {
        val out = ArrayList<BibEntry>()
        var i = 0
        val n = text.length
        while (true) {
            i = text.indexOf('@', i)
            if (i < 0) break
            val brace = text.indexOf('{', i).takeIf { it >= 0 } ?: break
            val type = text.substring(i + 1, brace).trim().lowercase()
            var j = brace + 1
            if (type == "comment" || type == "string" || type == "preamble" || type.any { !it.isLetter() }) { i = j; continue }
            val comma = text.indexOf(',', j).takeIf { it >= 0 } ?: break
            val key = text.substring(j, comma).trim()
            j = comma + 1
            val fields = LinkedHashMap<String, String>()
            while (j < n) {
                while (j < n && (text[j].isWhitespace() || text[j] == ',')) j++
                if (j >= n || text[j] == '}') { j++; break }
                val eq = text.indexOf('=', j).takeIf { it >= 0 } ?: break
                val name = text.substring(j, eq).trim().lowercase()
                j = eq + 1
                while (j < n && text[j].isWhitespace()) j++
                val value: String
                when {
                    j < n && text[j] == '{' -> {
                        var depth = 0; val start = j + 1
                        while (j < n) { if (text[j] == '\\') { j += 2; continue }; if (text[j] == '{') depth++; if (text[j] == '}') { depth--; if (depth == 0) break }; j++ }
                        value = text.substring(start, j.coerceAtMost(n)); j++
                    }
                    j < n && text[j] == '"' -> {
                        val start = j + 1; j++
                        while (j < n && text[j] != '"') { if (text[j] == '\\') j++; j++ }
                        value = text.substring(start, j.coerceAtMost(n)); j++
                    }
                    else -> {
                        val start = j
                        while (j < n && text[j] != ',' && text[j] != '}') j++
                        value = text.substring(start, j).trim()
                    }
                }
                fields[name] = cleanBib(value)
            }
            out += BibEntry(type, key, fields)
            i = j
        }
        return out
    }

    /** A BibTeX value as words: braces dropped, common escapes read, runs of space joined. */
    fun cleanBib(v: String): String = v.replace(Regex("\\\\([&%$#_{}])"), "$1").replace("{", "").replace("}", "")
        .replace("\\textendash", "–").replace("\\textemdash", "—").replace("--", "–").replace(Regex("\\s+"), " ").trim()

    /**
     * The files of a BibTeX entry's `file` field: Zotero writes
     * `Description:files/12/name.pdf:application/pdf;…`, Better BibTeX the same or a bare path.
     * Returns (description, path parts, mime).
     */
    fun bibFiles(field: String?): List<Triple<String, List<String>, String?>> {
        if (field.isNullOrBlank()) return emptyList()
        return field.split(';').mapNotNull { part ->
            val bits = part.split(':')
            val (desc, path, mime) = when {
                bits.size >= 3 -> Triple(bits[0], bits.subList(1, bits.size - 1).joinToString(":"), bits.last())
                bits.size == 2 -> Triple("", bits[0], bits[1]).let { if ('/' in it.third) it else Triple(bits[0], bits[1], "") }
                else -> Triple("", bits[0], "")
            }
            val parts = path.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
            if (parts.isEmpty()) null else Triple(desc.ifBlank { parts.last() }, parts, mime.ifBlank { null })
        }
    }

    /** "Smith, Jane and Doe, John" → last names in order. */
    fun bibLastNames(authors: String?): List<String> = authors.orEmpty().split(Regex("\\s+and\\s+")).map { a ->
        val t = a.trim()
        if (',' in t) t.substringBefore(',').trim() else t.substringAfterLast(' ').trim()
    }.filter { it.isNotEmpty() }
}

/** Zotero's data folder, read from euview's private copy of its database. */
class ZoteroDatabase private constructor(
    private val ctx: Context,
    private val tree: Uri,
    private val db: SQLiteDatabase,
) : ZoteroSource {

    override val libraries: List<ZLibrary> by lazy {
        val groups = HashMap<Long, String>()
        runCatching { db.rawQuery("SELECT libraryID, name FROM groups", null).use { c -> while (c.moveToNext()) groups[c.getLong(0)] = c.getString(1) ?: "Group" } }
        val out = ArrayList<ZLibrary>()
        db.rawQuery("SELECT libraryID, type FROM libraries ORDER BY libraryID", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                when (c.getString(1)) {
                    "user" -> out.add(0, ZLibrary(id, "My Library"))
                    "group" -> out += ZLibrary(id, groups[id] ?: "Group library")
                    // feeds are not a library to browse
                }
            }
        }
        out
    }

    override fun collections(library: Long): List<ZCollection> =
        db.rawQuery("SELECT collectionID, parentCollectionID, collectionName FROM collections WHERE libraryID = ? AND collectionID NOT IN (SELECT collectionID FROM deletedCollections)", arrayOf(library.toString()))
            .use { c -> buildList { while (c.moveToNext()) add(ZCollection(c.getLong(0), library, if (c.isNull(1)) null else c.getLong(1), c.getString(2) ?: "")) } }

    private fun fieldSub(field: String) =
        "(SELECT v.value FROM itemData d JOIN itemDataValues v ON v.valueID = d.valueID JOIN fields f ON f.fieldID = d.fieldID WHERE d.itemID = i.itemID AND f.fieldName = '$field')"

    override fun items(library: Long, collection: Long?): List<ZItem> {
        val where = StringBuilder("i.libraryID = ? AND t.typeName <> 'annotation' AND i.itemID NOT IN (SELECT itemID FROM deletedItems)")
        // attachments and notes that belong to an item are shown on that item, not as items of their own
        where.append(" AND i.itemID NOT IN (SELECT itemID FROM itemAttachments WHERE parentItemID IS NOT NULL)")
        where.append(" AND i.itemID NOT IN (SELECT itemID FROM itemNotes WHERE parentItemID IS NOT NULL)")
        val args = arrayListOf(library.toString())
        when (collection) {
            null -> {}
            ZoteroRules.UNFILED -> where.append(" AND i.itemID NOT IN (SELECT itemID FROM collectionItems)")
            else -> { where.append(" AND i.itemID IN (SELECT itemID FROM collectionItems WHERE collectionID = ?)"); args += collection.toString() }
        }
        val names = creatorNames(library)
        val tags = tagNames(library)
        val sql = "SELECT i.itemID, i.key, t.typeName, i.dateAdded, ${fieldSub("title")}, ${fieldSub("date")}, (SELECT title FROM itemNotes n WHERE n.itemID = i.itemID) " +
            "FROM items i JOIN itemTypes t ON t.itemTypeID = i.itemTypeID WHERE $where"
        return db.rawQuery(sql, args.toTypedArray()).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    add(ZItem(
                        id = id, key = c.getString(1) ?: "", type = c.getString(2) ?: "",
                        title = (c.getString(4) ?: c.getString(6) ?: "").ifBlank { "Untitled" },
                        creators = ZoteroRules.creatorsLine(names[id].orEmpty()),
                        year = ZoteroRules.year(c.getString(5)),
                        added = c.getString(3) ?: "",
                        names = names[id].orEmpty().joinToString(" "),
                        tags = tags[id].orEmpty().joinToString(", "),
                    ))
                }
            }
        }
    }

    private fun creatorNames(library: Long): Map<Long, List<String>> {
        val out = HashMap<Long, MutableList<String>>()
        db.rawQuery(
            "SELECT ic.itemID, c.lastName, c.firstName FROM itemCreators ic JOIN creators c ON c.creatorID = ic.creatorID " +
                "JOIN items i ON i.itemID = ic.itemID WHERE i.libraryID = ? ORDER BY ic.itemID, ic.orderIndex",
            arrayOf(library.toString()),
        ).use { c -> while (c.moveToNext()) out.getOrPut(c.getLong(0)) { ArrayList() } += (c.getString(1)?.ifBlank { null } ?: c.getString(2) ?: "") }
        return out
    }

    private fun tagNames(library: Long): Map<Long, List<String>> {
        val out = HashMap<Long, MutableList<String>>()
        runCatching {
            db.rawQuery(
                "SELECT it.itemID, t.name FROM itemTags it JOIN tags t ON t.tagID = it.tagID " +
                    "JOIN items i ON i.itemID = it.itemID WHERE i.libraryID = ?",
                arrayOf(library.toString()),
            ).use { c -> while (c.moveToNext()) c.getString(1)?.takeIf { it.isNotBlank() }?.let { out.getOrPut(c.getLong(0)) { ArrayList() } += it } }
        }
        return out
    }

    override fun detail(item: ZItem): ZDetail {
        val id = item.id.toString()
        val fields = db.rawQuery(
            "SELECT f.fieldName, v.value FROM itemData d JOIN fields f ON f.fieldID = d.fieldID JOIN itemDataValues v ON v.valueID = d.valueID WHERE d.itemID = ?",
            arrayOf(id),
        ).use { c -> buildList { while (c.moveToNext()) add(ZField(c.getString(0) ?: "", c.getString(1) ?: "")) } }
        val creators = db.rawQuery(
            "SELECT ct.creatorType, c.firstName, c.lastName FROM itemCreators ic JOIN creators c ON c.creatorID = ic.creatorID " +
                "LEFT JOIN creatorTypes ct ON ct.creatorTypeID = ic.creatorTypeID WHERE ic.itemID = ? ORDER BY ic.orderIndex",
            arrayOf(id),
        ).use { c -> buildList { while (c.moveToNext()) add(ZField(c.getString(0) ?: "author", listOfNotNull(c.getString(1), c.getString(2)).filter { it.isNotBlank() }.joinToString(" "))) } }
        // a standalone attachment is its own attachment
        val parentClause = if (item.type == "attachment") "ia.itemID = ?" else "ia.parentItemID = ?"
        val attachments = db.rawQuery(
            "SELECT ia.itemID, i.key, ia.linkMode, ia.contentType, ia.path, " +
                "(SELECT v.value FROM itemData d JOIN itemDataValues v ON v.valueID = d.valueID JOIN fields f ON f.fieldID = d.fieldID WHERE d.itemID = ia.itemID AND f.fieldName = 'title'), " +
                "(SELECT v.value FROM itemData d JOIN itemDataValues v ON v.valueID = d.valueID JOIN fields f ON f.fieldID = d.fieldID WHERE d.itemID = ia.itemID AND f.fieldName = 'url') " +
                "FROM itemAttachments ia JOIN items i ON i.itemID = ia.itemID WHERE $parentClause AND ia.itemID NOT IN (SELECT itemID FROM deletedItems)",
            arrayOf(id),
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val key = c.getString(1) ?: ""
                    val mode = c.getInt(2)
                    val path = c.getString(4)
                    add(ZAttachment(
                        id = c.getLong(0), key = key,
                        title = c.getString(5)?.ifBlank { null } ?: path?.substringAfterLast(':')?.substringAfterLast('/') ?: "Attachment",
                        contentType = c.getString(3),
                        path = ZoteroRules.storagePath(key, mode, path),
                        url = if (mode == 3) c.getString(6) else null,
                    ))
                }
            }
        }
        val notes = db.rawQuery(
            if (item.type == "note") "SELECT note FROM itemNotes WHERE itemID = ?" else "SELECT n.note FROM itemNotes n WHERE n.parentItemID = ? AND n.itemID NOT IN (SELECT itemID FROM deletedItems)",
            arrayOf(id),
        ).use { c -> buildList { while (c.moveToNext()) add(ZoteroRules.noteText(c.getString(0) ?: "")) } }.filter { it.isNotBlank() }
        val annotations = attachments.associate { a ->
            a.id to runCatching {
                db.rawQuery(
                    "SELECT type, text, comment, color, pageLabel FROM itemAnnotations WHERE parentItemID = ? AND itemID NOT IN (SELECT itemID FROM deletedItems) ORDER BY sortIndex",
                    arrayOf(a.id.toString()),
                ).use { c -> buildList { while (c.moveToNext()) add(ZAnnotation(ZoteroRules.annotationType(c.getInt(0)), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3), c.getString(4) ?: "")) } }
            }.getOrDefault(emptyList()) // a Zotero older than 6 has no annotations table
        }.filterValues { it.isNotEmpty() }
        return ZDetail(item, fields, creators, attachments, notes, annotations)
    }

    override fun close() { runCatching { db.close() } }

    companion object {
        /**
         * Opens the data folder [tree]: copies its `zotero.sqlite` (and a `-wal` beside it, if Zotero
         * left one) into euview's cache when the folder's copy is newer, and opens that.
         */
        fun open(ctx: Context, tree: Uri): ZoteroDatabase {
            val root = Tree.rootId(tree)
            val dbEntry = Tree.child(ctx, tree, root, "zotero.sqlite") ?: throw java.io.IOException("No zotero.sqlite in this folder.")
            val dir = File(ctx.cacheDir, "zotero").apply { mkdirs() }
            val copy = File(dir, "zotero.sqlite")
            val stamp = File(dir, "stamp")
            val want = "${tree}|${dbEntry.size}|${dbEntry.modified}"
            if (!copy.exists() || runCatching { stamp.readText() }.getOrNull() != want) {
                File(dir, "zotero.sqlite-wal").delete(); File(dir, "zotero.sqlite-shm").delete(); File(dir, "zotero.sqlite-journal").delete()
                val tmp = File(dir, "zotero.sqlite.part")
                ctx.contentResolver.openInputStream(dbEntry.uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                    ?: throw java.io.IOException("The folder's database can't be read.")
                tmp.renameTo(copy)
                Tree.child(ctx, tree, root, "zotero.sqlite-wal")?.let { wal ->
                    runCatching { ctx.contentResolver.openInputStream(wal.uri)?.use { i -> File(dir, "zotero.sqlite-wal").outputStream().use { i.copyTo(it) } } }
                }
                stamp.writeText(want)
            }
            // euview's own copy: opened read-write only so SQLite can read a WAL beside it; nothing is ever written
            val db = SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READWRITE)
            return ZoteroDatabase(ctx, tree, db)
        }
    }
}

/** A library export: the first .bib file at the top of the picked folder. */
class ZoteroExport private constructor(private val entries: List<ZoteroRules.BibEntry>, private val name: String) : ZoteroSource {
    override val libraries = listOf(ZLibrary(0, name))
    override fun collections(library: Long): List<ZCollection> = emptyList()

    private val items: List<ZItem> by lazy {
        entries.mapIndexed { i, e ->
            ZItem(
                id = i.toLong(), key = e.key, type = e.type,
                title = e.fields["title"]?.ifBlank { null } ?: e.key,
                creators = ZoteroRules.creatorsLine(ZoteroRules.bibLastNames(e.fields["author"] ?: e.fields["editor"])),
                year = ZoteroRules.year(e.fields["year"] ?: e.fields["date"]),
                added = "",
                names = ZoteroRules.bibLastNames(e.fields["author"] ?: e.fields["editor"]).joinToString(" "),
                tags = e.fields["keywords"].orEmpty(),
            )
        }
    }

    override fun items(library: Long, collection: Long?): List<ZItem> = if (collection == null) items else emptyList()

    override fun detail(item: ZItem): ZDetail {
        val e = entries[item.id.toInt()]
        val fields = e.fields.filterKeys { it != "file" && it != "author" && it != "editor" }.map { (k, v) -> ZField(k, v) }
        val creators =
            (e.fields["author"]?.split(Regex("\\s+and\\s+"))?.map { ZField("author", it.trim()) } ?: emptyList()) +
            (e.fields["editor"]?.split(Regex("\\s+and\\s+"))?.map { ZField("editor", it.trim()) } ?: emptyList())
        val files = ZoteroRules.bibFiles(e.fields["file"]).mapIndexed { i, (desc, parts, mime) -> ZAttachment(i.toLong(), e.key, desc, mime, parts) }
        val notes = listOfNotNull(e.fields["annote"], e.fields["note"]).filter { it.isNotBlank() }
        return ZDetail(item, fields, creators, files, notes, emptyMap())
    }

    companion object {
        fun open(ctx: Context, tree: Uri): ZoteroExport {
            val bib = Tree.children(ctx, tree, Tree.rootId(tree)).filter { !it.isDir && it.name.endsWith(".bib", ignoreCase = true) }
                .maxByOrNull { it.size ?: 0 } ?: throw java.io.IOException("No .bib file at the top of this folder.")
            val text = ctx.contentResolver.openInputStream(bib.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: throw java.io.IOException("The export can't be read.")
            return ZoteroExport(ZoteroRules.parseBib(text), bib.name.removeSuffix(".bib"))
        }
    }
}

object Zotero {
    /** What the picked folder is: Zotero's data folder (true), a library export (false), or neither (null). */
    fun kindOf(ctx: Context, tree: Uri): Boolean? {
        val kids = Tree.children(ctx, tree, Tree.rootId(tree))
        return when {
            kids.any { it.name == "zotero.sqlite" } -> true
            kids.any { !it.isDir && it.name.endsWith(".bib", ignoreCase = true) } -> false
            else -> null
        }
    }

    fun open(ctx: Context, setup: ZoteroSetup): ZoteroSource {
        val tree = Uri.parse(setup.uri)
        return if (setup.export) ZoteroExport.open(ctx, tree) else ZoteroDatabase.open(ctx, tree)
    }

    /** The attachment's file under the picked folder, or null when it isn't there. */
    fun locate(ctx: Context, setup: ZoteroSetup, a: ZAttachment): DocEntry? =
        a.path?.let { Tree.resolve(ctx, Uri.parse(setup.uri), it) }
}

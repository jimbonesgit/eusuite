package com.eumeter.eureferences

import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException

/**
 * THE PERSON'S ZOTERO, READ FROM ITS OWN FOLDER (Jim, 2026-12-23: "NONE of the organization or folders … its not
 * communicating with zotero well clearly … its not showing that i have pdfs").
 *
 * Until then the library came over Zotero's local API, which answers only while Zotero is open and a switch deep in its
 * settings is ticked, and only when "Read my Zotero library" was pressed: a library brought in once, by an earlier and
 * poorer reading, stayed as it was. Zotero keeps everything in one folder (`zotero.sqlite`, and `storage/<key>/` for the
 * files it stores), and that folder is there whether Zotero runs or not. This reads it:
 *
 * - **Only ever read.** Nothing is opened for writing in Zotero's folder and nothing is made there. `zotero.sqlite` is
 *   copied (with its `-journal` or `-wal`, as they stand) into a folder of eureferences' own, and the COPY is opened.
 *   Zotero holds its database locked while it runs; a plain copy needs no lock and takes none, so Zotero is never made to
 *   wait. A copy made while Zotero was writing is noticed (the files changed meanwhile) and made again.
 * - **What comes**: every regular item of the person's own library and of each group library as a CSL item (the fields
 *   as Zotero's own CSL export names them), the collections as they nest and in the order Zotero shows them, which works
 *   are in which, tags (automatic ones told apart) and their colours, child notes, notes standing alone, attachments of
 *   every kind with where their file is, related items, what was marked in a PDF, the day each was added and changed.
 * - **What does not**: the trash (counted and said), saved searches (named and said), feeds, "My Publications" as a
 *   place, ink annotations.
 *
 * The reader is JDBC's; the driver for SQLite is the host's to bring (eureferences-desktop), since this module depends on
 * nothing. Where a table or a column is not as expected, [Unreadable] says which, in a sentence a person can pass on.
 */
object ZoteroData {
    /** Zotero's folder could not be read. The message is for the person, whole. */
    class Unreadable(message: String) : Exception(message)
    /** What the database said, in its own plain words: without the code in brackets the driver puts before them ("[SQLITE_NOTADB] File opened that is not a database file (file is not a database)" is "file is not a database"). */
    internal fun plain(e: Exception): String {
        val first = e.message?.lineSequence()?.firstOrNull()?.trim().orEmpty().replace(Regex("""^\[[A-Z_0-9]+]\s*"""), "")
        val inner = Regex("""\(([^()]+)\)\s*$""").find(first)?.groupValues?.get(1)
        return (inner ?: first).ifEmpty { "it could not be read" }
    }

    /** Where a Zotero keeps its data, and how that was found. */
    class Place(val dir: File, /** "Zotero's own settings name it", for the person. */ val how: String, /** The folder linked files are relative to (Zotero's "base directory"), or "". */ val base: String = "") {
        val database: File get() = File(dir, "zotero.sqlite")
        val storage: File get() = File(dir, "storage")
        val there: Boolean get() = database.isFile
    }

    /**
     * Every Zotero data folder that can be found from [home] by rule, the likeliest first: the folder a profile's own
     * settings name, `~/Zotero`, and where the Flatpak and the Snap keep theirs. Only folders that hold a `zotero.sqlite`.
     * Nothing but `profiles.ini` and `prefs.js` is read to find them.
     */
    fun places(home: File): List<Place> {
        val out = LinkedHashMap<String, Place>()
        fun add(dir: File, how: String, base: String = "") { val d = runCatching { dir.canonicalFile }.getOrDefault(dir); if (File(d, "zotero.sqlite").isFile && d.path !in out) out[d.path] = Place(d, how, base) }
        val roots = listOf(
            Triple(File(home, ".zotero/zotero"), File(home, "Zotero"), ""),
            Triple(File(home, ".var/app/org.zotero.Zotero/.zotero/zotero"), File(home, ".var/app/org.zotero.Zotero/Zotero"), " (Flatpak)"),
            Triple(File(home, "snap/zotero-snap/common/.zotero/zotero"), File(home, "snap/zotero-snap/common/Zotero"), " (Snap)"),
        )
        var base = ""
        for ((profiles, _, kind) in roots) for (p in profileDirs(profiles)) {
            val prefs = prefs(File(p, "prefs.js"))
            val b = prefs["extensions.zotero.baseAttachmentPath"].orEmpty(); if (base.isEmpty()) base = b
            if (prefs["extensions.zotero.useDataDir"] == "true") prefs["extensions.zotero.dataDir"]?.takeIf { it.isNotEmpty() }?.let { add(File(it), "Zotero's own settings name this folder$kind", b) }
        }
        for ((_, data, kind) in roots) add(data, "Zotero's usual folder$kind", base)
        // the Flatpak may also keep it under its own data folder
        add(File(home, ".var/app/org.zotero.Zotero/data/Zotero"), "Zotero's usual folder (Flatpak)", base)
        return out.values.toList()
    }

    /** The profiles under [root] (`profiles.ini`), the default one first; a root without the file has none. */
    private fun profileDirs(root: File): List<File> {
        val ini = File(root, "profiles.ini"); if (!ini.isFile) return emptyList()
        val out = ArrayList<Pair<File, Boolean>>(); var path = ""; var relative = true; var default = false
        fun close() { if (path.isNotEmpty()) out += (if (relative) File(root, path) else File(path)) to default; path = ""; relative = true; default = false }
        for (l in runCatching { ini.readLines() }.getOrDefault(emptyList())) { val t = l.trim()
            when { t.startsWith("[") -> close(); t.startsWith("Path=") -> path = t.substringAfter('='); t.startsWith("IsRelative=") -> relative = t.substringAfter('=') != "0"; t.startsWith("Default=") -> default = t.substringAfter('=') == "1" } }
        close()
        return out.sortedByDescending { it.second }.map { it.first }.filter { it.isDirectory }
    }

    /** `user_pref("name", value);` lines as name → value, strings unquoted. */
    internal fun prefs(file: File): Map<String, String> {
        if (!file.isFile) return emptyMap()
        val line = Regex("""^\s*user_pref\(\s*"([^"]+)"\s*,\s*(.*?)\s*\)\s*;\s*$""")
        val out = HashMap<String, String>()
        for (l in runCatching { file.readLines() }.getOrDefault(emptyList())) { val m = line.find(l) ?: continue; val v = m.groupValues[2]
            out[m.groupValues[1]] = if (v.startsWith("\"") && v.endsWith("\"") && v.length >= 2) runCatching { Json.text(Json.parse(v)) }.getOrDefault(v.substring(1, v.length - 1)) else v }
        return out
    }

    /** What tells one state of Zotero's database from the next without opening it: the sizes and times of its files. */
    fun stamp(place: Place): String = listOf("", "-journal", "-wal").joinToString(" ") { s -> File(place.dir, "zotero.sqlite$s").let { if (it.isFile) "${it.length()}:${it.lastModified()}" else "-" } }

    /** What one reading came to. */
    class Read(
        val gathered: Gathered, /** [stamp] of the state that was read. */ val stamp: String,
        val works: Int, val folders: Int, val files: Int, /** Files Zotero names that are not on this computer. */ val filesAway: Int,
        val trashed: Int, val searches: List<String>, /** Group libraries, by name. */ val groups: List<String>, /** Zotero's own number for the shape of its database. */ val schema: Int?,
        /** Each library as Zotero counts it, the person's own first: so the figures here can be held against Zotero's own. */ val counts: List<Count> = emptyList(),
    ) {
        /**
         * One library of Zotero's in Zotero's own terms. Zotero's middle pane counts every top row of a library: items,
         * files that stand alone, and notes that stand alone, without the trash. Here the first two are works and the
         * third are notes on their own.
         */
        class Count(/** "" for My Library, else the group's name. */ val library: String, val items: Int, val filesAlone: Int, val notesAlone: Int, val trashed: Int) {
            val rows: Int get() = items + filesAlone + notesAlone
            fun words(): String = (if (library.isEmpty()) "My Library" else "Group library “$library”") + ": $rows" +
                (if (filesAlone + notesAlone > 0) " (" + listOfNotNull("$items ${if (items == 1) "item" else "items"}", filesAlone.takeIf { it > 0 }?.let { "$it ${if (it == 1) "file" else "files"} on ${if (it == 1) "its" else "their"} own" }, notesAlone.takeIf { it > 0 }?.let { "$it ${if (it == 1) "note" else "notes"} on ${if (it == 1) "its" else "their"} own" }).joinToString(", ") + ")" else "") +
                (if (trashed > 0) ", and $trashed in its trash" else "")
        }
        /** "As Zotero counts them: My Library 5003 (…); Group library “X”: 8". */
        fun counted(): String = if (counts.isEmpty()) "" else "As Zotero counts them, without its trash: " + counts.joinToString("; ") { it.words() } + "."
        /** One line for the person about what was left where it is. */
        fun left(): List<String> = gathered.left
    }

    /**
     * Reads [place] whole. [scratch] is a folder of eureferences' own for the copy (made, and emptied again before this
     * returns). Throws [Unreadable].
     */
    fun read(place: Place, scratch: File, said: (String) -> Unit = {}): Read {
        if (!place.there) throw Unreadable("There is no Zotero library in ${place.dir.path} (no zotero.sqlite there). Nothing was read.")
        try { Class.forName("org.sqlite.JDBC") } catch (e: Throwable) { throw Unreadable("This eureferences cannot read Zotero's database: its SQLite reader is missing from the program. Nothing was read.") }
        val mine = File(scratch, "zotero-copy"); mine.deleteRecursively()
        try {
            if (!mine.mkdirs()) throw Unreadable("eureferences could not make a folder for its copy of Zotero's database (${mine.path}). Nothing was read.")
            val stamp = copy(place, mine, said)
            said("Reading Zotero's library…")
            val url = "jdbc:sqlite:" + File(mine, "zotero.sqlite").path
            val c = try { DriverManager.getConnection(url) } catch (e: SQLException) { throw Unreadable("The copy of Zotero's database could not be opened (${plain(e)}). Zotero's folder was not touched. Nothing was read.") }
            return c.use { Reader(it, place, stamp).read() }
        } finally { mine.deleteRecursively() }
    }

    /** Copies the database and what belongs to it, until a copy is made during which nothing changed there. Returns its [stamp]. */
    private fun copy(place: Place, to: File, said: (String) -> Unit): String {
        var last = ""
        for (attempt in 1..4) {
            val before = stamp(place)
            said(if (attempt == 1) "Copying Zotero's database to read it…" else "Zotero was writing; copying its database again…")
            try {
                for (s in listOf("", "-journal", "-wal")) { val from = File(place.dir, "zotero.sqlite$s"); val f = File(to, "zotero.sqlite$s"); f.delete()
                    if (from.isFile) from.inputStream().use { i -> f.outputStream().use { o -> i.copyTo(o, 1 shl 20) } } }
            } catch (e: java.io.IOException) { throw Unreadable("Zotero's database could not be copied to be read (${e.message}). Zotero's folder was not touched. Nothing was read.") }
            last = stamp(place)
            if (before == last) return last
            Thread.sleep(400L * attempt)
        }
        // still being written: what was copied is opened anyway (SQLite puts a half-written change back), and said
        return last
    }

    private class Reader(val c: Connection, val place: Place, val stamp: String) {
        private val left = ArrayList<String>()
        private var schema: Int? = null

        private fun bad(what: String, e: SQLException): Nothing = throw Unreadable(
            "Zotero's database is not as eureferences expects ($what: ${plain(e)}" +
                "${schema?.let { "; Zotero's database is in its form $it" }.orEmpty()}). Nothing was read and nothing was changed, in Zotero or here. Please pass this sentence on.")

        private fun has(table: String): Boolean = c.prepareStatement("SELECT 1 FROM sqlite_master WHERE type IN ('table','view') AND name = ?").use { s -> s.setString(1, table); s.executeQuery().use { it.next() } }
        private fun columns(table: String): Set<String> = runCatching { c.createStatement().use { s -> s.executeQuery("PRAGMA table_info($table)").use { r -> val out = HashSet<String>(); while (r.next()) out += r.getString("name"); out } } }.getOrDefault(emptySet())

        /** Every row of [sql]; [what] names the part for the sentence when it cannot be read. */
        private inline fun rows(what: String, sql: String, each: (java.sql.ResultSet) -> Unit) {
            try { c.createStatement().use { s -> s.executeQuery(sql).use { r -> while (r.next()) each(r) } } } catch (e: SQLException) { bad(what, e) }
        }
        /** The same for a part Zotero has not always had: when the table is not there, [gone] is said and nothing is read. */
        private inline fun maybe(table: String, gone: String, sql: String, each: (java.sql.ResultSet) -> Unit) {
            if (!has(table)) { if (gone.isNotEmpty()) left += gone; return }
            try { c.createStatement().use { s -> s.executeQuery(sql).use { r -> while (r.next()) each(r) } } } catch (e: SQLException) { if (gone.isNotEmpty()) left += "$gone (${plain(e)})" }
        }

        private class Lib(val id: Int, val type: String, val prefix: String, val group: Int?, val name: String)
        private class It(val id: Int, val lib: Lib, val key: String, val type: String, val added: String, val modified: String) {
            val fields = LinkedHashMap<String, String>(); val creators = ArrayList<Triple<String, String, Map<String, String>>>()
            val uri: String get() = lib.prefix + key
        }

        fun read(): Read {
            try { c.createStatement().use { it.executeQuery("PRAGMA quick_check(1)").use { r -> if (r.next() && r.getString(1) != "ok") throw Unreadable("eureferences' copy of Zotero's database is not whole (${r.getString(1).take(120)}): Zotero was most likely writing to it. Nothing was read; it is tried again at the next start, or press Read Zotero again.") } } }
            catch (e: SQLException) { throw Unreadable("eureferences' copy of Zotero's database cannot be read as a database (${plain(e)}). Zotero's folder was not touched. Nothing was read.") }
            if (!has("items") || !has("itemData")) throw Unreadable("The zotero.sqlite in ${place.dir.path} is not a Zotero library eureferences can read: it has no table of items. Nothing was read and nothing was changed.")
            maybe("version", "", "SELECT version FROM version WHERE schema = 'userdata'") { schema = it.getInt(1) }

            // ── the libraries: the person's own, and each group's ──
            var user = ""; var local = ""
            maybe("settings", "", "SELECT key, value FROM settings WHERE setting = 'account'") { r -> when (r.getString(1)) { "userID" -> user = r.getString(2).orEmpty().trim(); "localUserKey" -> local = r.getString(2).orEmpty().trim() } }
            val groups = HashMap<Int, Pair<Int, String>>()
            maybe("groups", "", "SELECT libraryID, groupID, name FROM groups") { groups[it.getInt(1)] = it.getInt(2) to it.getString(3).orEmpty() }
            val libs = HashMap<Int, Lib>()
            val mine = if (user.isNotEmpty() && user != "0") "http://zotero.org/users/$user/items/" else "http://zotero.org/users/local/${local.ifEmpty { "eureferences" }}/items/"
            if (has("libraries")) rows("the list of libraries", "SELECT libraryID, type FROM libraries") { r ->
                val id = r.getInt(1); val g = groups[id]
                when (r.getString(2)) { "user" -> libs[id] = Lib(id, "user", mine, null, ""); "group" -> if (g != null) libs[id] = Lib(id, "group", "http://zotero.org/groups/${g.first}/items/", g.first, g.second.ifEmpty { "Group ${g.first}" }) }
            } else libs[1] = Lib(1, "user", mine, null, "")
            if (libs.values.none { it.type == "user" }) libs[1] = Lib(1, "user", mine, null, "")

            // ── the trash ──
            val trashed = HashSet<Int>()
            maybe("deletedItems", "", "SELECT itemID FROM deletedItems") { trashed += it.getInt(1) }
            val trashedFolders = HashSet<Int>()
            maybe("deletedCollections", "", "SELECT collectionID FROM deletedCollections") { trashedFolders += it.getInt(1) }

            // ── items ──
            val typeTable = if (has("itemTypesCombined")) "itemTypesCombined" else "itemTypes"
            val fieldTable = if (has("fieldsCombined")) "fieldsCombined" else "fields"
            val items = LinkedHashMap<Int, It>()
            rows("the items", "SELECT i.itemID, i.libraryID, i.key, t.typeName, i.dateAdded, i.dateModified FROM items i JOIN $typeTable t ON t.itemTypeID = i.itemTypeID ORDER BY i.dateAdded, i.itemID") { r ->
                val lib = libs[r.getInt(2)] ?: return@rows
                items[r.getInt(1)] = It(r.getInt(1), lib, r.getString(3).orEmpty(), r.getString(4).orEmpty(), day(r.getString(5)), day(r.getString(6)))
            }
            rows("the items' fields", "SELECT d.itemID, f.fieldName, v.value FROM itemData d JOIN $fieldTable f ON f.fieldID = d.fieldID JOIN itemDataValues v ON v.valueID = d.valueID") { r ->
                items[r.getInt(1)]?.fields?.put(r.getString(2).orEmpty(), r.getString(3).orEmpty())
            }
            val mode = "fieldMode" in columns("creators")
            rows("the items' authors", "SELECT ic.itemID, ct.creatorType, c.lastName, c.firstName${if (mode) ", c.fieldMode" else ", 0"} FROM itemCreators ic JOIN creators c ON c.creatorID = ic.creatorID JOIN creatorTypes ct ON ct.creatorTypeID = ic.creatorTypeID ORDER BY ic.itemID, ic.orderIndex") { r ->
                val last = r.getString(3).orEmpty().trim(); val first = r.getString(4).orEmpty().trim()
                val name: Map<String, String> = if (r.getInt(5) == 1 || first.isEmpty()) mapOf("literal" to last) else linkedMapOf("family" to last, "given" to first)
                if (last.isNotEmpty() || first.isNotEmpty()) items[r.getInt(1)]?.creators?.add(Triple(r.getString(2).orEmpty(), last, name))
            }

            // ── notes and attachments ──
            class NoteRow(val item: It, val parent: Int?, val html: String)
            val notes = ArrayList<NoteRow>()
            rows("the notes", "SELECT itemID, parentItemID, note FROM itemNotes") { r -> val i = items[r.getInt(1)] ?: return@rows; val p = r.getInt(2).takeIf { !r.wasNull() }; notes += NoteRow(i, p, r.getString(3).orEmpty()) }
            class FileRow(val item: It, val parent: Int?, val mode: Int, val type: String, val path: String)
            val attached = ArrayList<FileRow>()
            rows("the attachments", "SELECT itemID, parentItemID, linkMode, contentType, path FROM itemAttachments") { r ->
                val i = items[r.getInt(1)] ?: return@rows; val p = r.getInt(2).takeIf { !r.wasNull() }
                attached += FileRow(i, p, r.getInt(3), r.getString(4).orEmpty(), r.getString(5).orEmpty())
            }
            val children = HashSet<Int>(); notes.forEach { children += it.item.id }; attached.forEach { children += it.item.id }
            val marked = HashMap<Int, ArrayList<Mark>>(); val kinds = mapOf(1 to "highlight", 2 to "note", 3 to "image", 4 to "ink", 5 to "underline", 6 to "text")
            maybe("itemAnnotations", "This Zotero keeps no table of what was marked in PDFs: marks were not read.", "SELECT itemID, parentItemID, type, text, comment, color, pageLabel, position FROM itemAnnotations") { r ->
                val i = items[r.getInt(1)] ?: return@maybe; children += i.id; if (i.id in trashed) return@maybe
                MarkFile.zotero(mapOf("key" to i.key, "annotationType" to (kinds[r.getInt(3)] ?: ""), "annotationText" to r.getString(4).orEmpty(), "annotationComment" to r.getString(5).orEmpty(), "annotationColor" to r.getString(6).orEmpty(),
                    "annotationPageLabel" to r.getString(7).orEmpty(), "annotationPosition" to r.getString(8).orEmpty(), "dateAdded" to i.added, "dateModified" to i.modified))?.let { marked.getOrPut(r.getInt(2)) { ArrayList() } += it }
            }

            // ── collections, in the order Zotero shows them: by name, at every level ──
            class Coll(val id: Int, val lib: Lib, val key: String, val name: String, val parent: Int?)
            val colls = LinkedHashMap<Int, Coll>()
            rows("the collections", "SELECT collectionID, libraryID, key, collectionName, parentCollectionID FROM collections") { r ->
                val lib = libs[r.getInt(2)] ?: return@rows; val p = r.getInt(5).takeIf { !r.wasNull() }
                colls[r.getInt(1)] = Coll(r.getInt(1), lib, r.getString(3).orEmpty(), r.getString(4).orEmpty(), p)
            }
            fun inTrash(x: Coll): Boolean { var at: Coll? = x; var n = 0; while (at != null && n++ < 80) { if (at.id in trashedFolders) return true; at = at.parent?.let { colls[it] } }; return false }
            val live = colls.values.filter { !inTrash(it) }
            val holders = ArrayList<Gathered.Holder>(); val folderKey = HashMap<Int, String>()
            val groupRoot = HashMap<Int, String>()
            // (a group stands after the person's own collections, as in Zotero's own side pane: "My Library", then "Group Libraries")
            val groupHolder = HashMap<Int, Gathered.Holder>()
            for (l in libs.values.filter { it.type == "group" }.sortedWith { a, b -> order.compare(a.name, b.name) }) { val k = "zotero/group-${l.group}"; groupRoot[l.id] = k; groupHolder[l.id] = Gathered.Holder(k, l.name) }
            val byParent = live.groupBy { it.lib.id to it.parent }
            fun lay(lib: Int, parent: Int?, depth: Int) {
                if (depth > 80) return
                for (x in byParent[lib to parent].orEmpty().sortedWith { a, b -> order.compare(a.name, b.name) }) {
                    val k = "zotero/${x.key}"; folderKey[x.id] = k
                    holders += Gathered.Holder(k, x.name, parent?.let { folderKey[it] } ?: groupRoot[lib].orEmpty()); lay(lib, x.id, depth + 1)
                }
            }
            for (l in libs.values.sortedWith(compareBy<Lib> { if (it.type == "user") 0 else 1 }.thenComparator { a, b -> order.compare(a.name, b.name) })) { groupHolder[l.id]?.let { holders += it }; lay(l.id, null, 0) }
            val inFolders = HashMap<Int, ArrayList<String>>()
            rows("which items are in which collections", "SELECT collectionID, itemID FROM collectionItems ORDER BY collectionID, orderIndex") { r -> folderKey[r.getInt(1)]?.let { inFolders.getOrPut(r.getInt(2)) { ArrayList() } += it } }

            // ── tags, their colours, related items ──
            val tags = HashMap<Int, ArrayList<Tag>>()
            rows("the tags", "SELECT it.itemID, t.name, it.type FROM itemTags it JOIN tags t ON t.tagID = it.tagID ORDER BY it.itemID, t.name") { r -> val n = r.getString(2).orEmpty().trim(); if (n.isNotEmpty()) tags.getOrPut(r.getInt(1)) { ArrayList() } += Tag(n, true) }
            val colours = LinkedHashMap<String, String>()
            maybe("syncedSettings", "", "SELECT value FROM syncedSettings WHERE setting = 'tagColors'") { r ->
                runCatching { for (o in Json.list(Json.parse(r.getString(1).orEmpty()))) { val m = Json.obj(o) ?: continue; val n = Json.text(m["name"]); val col = Json.text(m["color"]); if (n.isNotEmpty() && Regex("#[0-9A-Fa-f]{6}").matches(col)) colours.putIfAbsent(n, col.uppercase()) } }
            }
            val related = HashMap<Int, ArrayList<String>>()
            maybe("itemRelations", "This Zotero keeps no table of related items: they were not read.", "SELECT r.itemID, r.object FROM itemRelations r JOIN relationPredicates p ON p.predicateID = r.predicateID WHERE p.predicate = 'dc:relation'") { r ->
                ZoteroAddress.key(r.getString(2).orEmpty())?.let { related.getOrPut(r.getInt(1)) { ArrayList() } += it }
            }
            val searches = ArrayList<String>()
            maybe("savedSearches", "", "SELECT savedSearchName FROM savedSearches ORDER BY savedSearchName") { searches += it.getString(1).orEmpty() }

            // ── put together ──
            fun gone(i: It, parent: Int?): Boolean = i.id in trashed || (parent != null && (parent in trashed || parent !in items))
            val noteOf = HashMap<Int, ArrayList<Note>>(); val loose = ArrayList<Loose>(); var emptyNotes = 0
            // per library, as Zotero's own middle pane counts: items, files alone, notes alone, and what is in the trash
            val tally = HashMap<Int, IntArray>(); fun tally(lib: Int, what: Int) { tally.getOrPut(lib) { IntArray(4) }[what]++ }
            for (n in notes) {
                if (n.parent == null) { if (n.item.id in trashed) { tally(n.item.lib.id, 3); continue } else tally(n.item.lib.id, 2) }
                if (gone(n.item, n.parent)) continue
                val text = NoteText.plain(n.html); if (text.isEmpty()) { emptyNotes++; continue }
                val note = Note("", text, n.item.modified, n.html, "zotero/" + n.item.key)
                if (n.parent != null) noteOf.getOrPut(n.parent) { ArrayList() } += note
                else loose += Loose(note, inFolders[n.item.id].orEmpty() + listOfNotNull(groupRoot[n.item.lib.id]), tags[n.item.id].orEmpty().map { it.name })
            }
            var fileCount = 0; var away = 0
            fun linked(f: FileRow): Linked {
                val title = f.item.fields["title"].orEmpty()
                val path = when {
                    // a link to a page: there is no file, the address is what is kept
                    f.mode == 3 -> f.item.fields["url"].orEmpty()
                    f.path.startsWith("storage:") -> File(File(place.storage, f.item.key), f.path.removePrefix("storage:")).path
                    f.path.startsWith("attachments:") -> if (place.base.isEmpty()) f.path else File(place.base, f.path.removePrefix("attachments:")).path
                    f.path.isEmpty() -> File(place.storage, f.item.key).path + File.separator
                    else -> f.path
                }
                fileCount++; if (f.mode != 3 && !File(path).isFile) away++
                return Linked(path, if (title.isNotEmpty() && title != File(path).name) title else "", "zotero/" + f.item.key)
            }
            val filesOf = HashMap<Int, ArrayList<FileRow>>(); val alone = ArrayList<FileRow>()
            for (f in attached) { if (gone(f.item, f.parent) || f.mode == 4) continue; if (f.parent != null) filesOf.getOrPut(f.parent) { ArrayList() } += f else alone += f }
            // the file a double click opens comes first, as Zotero picks it: a PDF before anything else, the oldest of them
            fun sorted(l: List<FileRow>) = l.sortedWith(compareBy<FileRow> { if (it.type == "application/pdf" && it.mode != 3) 0 else if (it.mode == 3) 2 else 1 }.thenBy { it.item.added })

            val works = ArrayList<Gathered.One>(); var inTrash = 0
            fun custom(i: It) = mapOf("custom" to mapOf(Carried.OURS to linkedMapOf("added" to i.added, "modified" to i.modified)))
            for (i in items.values) {
                if (i.id in children || i.type == "annotation") continue
                if (i.id in trashed) { inTrash++; tally(i.lib.id, 3); continue }
                tally(i.lib.id, 0)
                val folders = inFolders[i.id].orEmpty() + listOfNotNull(groupRoot[i.lib.id])
                val files = sorted(filesOf[i.id].orEmpty())
                val marks = files.mapNotNull { f -> marked[f.item.id]?.let { ("zotero/" + f.item.key) to it.toList() } }.toMap()
                works += Gathered.One(ZoteroCsl.item(i.uri, i.type, i.fields, i.creators.map { it.first to it.third }) + custom(i), i.key, folders, tags[i.id].orEmpty(), noteOf[i.id].orEmpty(), files.map(::linked), related[i.id].orEmpty(), marks)
            }
            // a file dropped into Zotero by itself is an item there, and a work here: named by its title, with itself as its file
            for (f in alone) {
                tally(f.item.lib.id, 1)
                val i = f.item; val title = i.fields["title"].orEmpty().ifEmpty { File(f.path.substringAfter(':')).name }.ifEmpty { "(a file)" }
                val csl = linkedMapOf<String, Any?>("id" to i.uri, "type" to if (f.mode == 3 || f.type == "text/html") "webpage" else "document", "title" to title)
                i.fields["url"]?.takeIf { it.isNotEmpty() }?.let { csl["URL"] = it }
                val marks = marked[i.id]?.let { mapOf(("zotero/" + i.key) to it.toList()) } ?: emptyMap()
                works += Gathered.One(csl + custom(i), i.key, inFolders[i.id].orEmpty() + listOfNotNull(groupRoot[i.lib.id]), tags[i.id].orEmpty(), emptyList(), listOf(linked(f)), related[i.id].orEmpty(), marks)
            }
            fun n(k: Int, one: String, many: String) = "$k ${if (k == 1) one else many}"
            if (inTrash > 0) left += "${n(inTrash, "item is", "items are")} in Zotero's trash and ${if (inTrash == 1) "was" else "were"} left there."
            if (searches.isNotEmpty()) left += "${n(searches.size, "saved search of Zotero's was", "saved searches of Zotero's were")} not brought (${searches.take(6).joinToString(", ") { "“$it”" }}${if (searches.size > 6) ", …" else ""}): a saved search can be made here from the search box."
            if (away > 0) left += "${n(away, "file that Zotero names is", "files that Zotero names are")} not on this computer: Zotero has not downloaded ${if (away == 1) "it" else "them"} from its file sync, or ${if (away == 1) "it was" else "they were"} moved. ${if (away == 1) "It is" else "They are"} listed on ${if (away == 1) "its work" else "their works"} and said to be away."
            if (emptyNotes > 0) left += "${n(emptyNotes, "empty note was", "empty notes were")} left out."
            val uris = libs.values.map { it.prefix }.toSet()
            return Read(Gathered(works, holders, whole = true, left = left, colours = colours, loose = loose, looseWhole = true, covers = uris), stamp,
                works.size, holders.size, fileCount, away, inTrash, searches, libs.values.filter { it.type == "group" }.map { it.name }, schema,
                libs.values.sortedWith(compareBy<Lib> { if (it.type == "user") 0 else 1 }.thenComparator { a, b -> order.compare(a.name, b.name) }).map { l -> val t = tally[l.id] ?: IntArray(4); Read.Count(l.name, t[0], t[1], t[2], t[3]) })
        }

        /** "2026-12-23 10:20:30" (Zotero's, in UTC) as 2026-12-23T10:20:30Z. */
        private fun day(v: String?): String = v.orEmpty().trim().let { if (Regex("""\d{4}-\d\d-\d\d \d\d:\d\d:\d\d.*""").matches(it)) it.take(10) + "T" + it.substring(11, 19) + "Z" else it }
    }

    /**
     * The order Zotero shows names in: by letters whatever their case or accents, and a number inside a name by its
     * value ("Chapter 2" before "Chapter 10").
     */
    val order: Comparator<String> = run {
        val letters = java.text.Collator.getInstance(java.util.Locale.ROOT).apply { strength = java.text.Collator.PRIMARY }
        val part = Regex("""\d+|\D+""")
        Comparator { a, b ->
            val x = part.findAll(a).map { it.value }.toList(); val y = part.findAll(b).map { it.value }.toList()
            for (i in 0 until minOf(x.size, y.size)) {
                val p = x[i]; val q = y[i]
                val c = if (p[0].isDigit() && q[0].isDigit()) (p.trimStart('0').length.compareTo(q.trimStart('0').length).takeIf { it != 0 } ?: p.trimStart('0').compareTo(q.trimStart('0'))) else letters.compare(p, q)
                if (c != 0) return@Comparator c
            }
            (x.size - y.size).takeIf { it != 0 } ?: a.compareTo(b)
        }
    }
}

/**
 * ONE OF ZOTERO'S ITEMS AS A CSL ITEM: the kinds and the fields as Zotero's own CSL export names them (its `schema.json`,
 * "csl"), written down here from that list. A field Zotero has and CSL has no name for stays out, as in Zotero's export;
 * "Extra" is CSL's `note`, where the rest of the program already reads its lines.
 */
object ZoteroCsl {
    private val kinds = mapOf(
        "artwork" to "graphic", "attachment" to "document", "audioRecording" to "song", "bill" to "bill", "blogPost" to "post-weblog", "book" to "book", "bookSection" to "chapter",
        "case" to "legal_case", "computerProgram" to "software", "conferencePaper" to "paper-conference", "dataset" to "dataset", "dictionaryEntry" to "entry-dictionary", "document" to "document",
        "email" to "personal_communication", "encyclopediaArticle" to "entry-encyclopedia", "film" to "motion_picture", "forumPost" to "post", "hearing" to "hearing", "instantMessage" to "personal_communication",
        "interview" to "interview", "journalArticle" to "article-journal", "letter" to "personal_communication", "magazineArticle" to "article-magazine", "manuscript" to "manuscript", "map" to "map",
        "newspaperArticle" to "article-newspaper", "patent" to "patent", "podcast" to "broadcast", "preprint" to "article", "presentation" to "speech", "radioBroadcast" to "broadcast", "report" to "report",
        "standard" to "standard", "statute" to "legislation", "thesis" to "thesis", "tvBroadcast" to "broadcast", "videoRecording" to "motion_picture", "webpage" to "webpage",
    )
    private val texts: Map<String, String> = LinkedHashMap<String, String>().also { m ->
        fun to(csl: String, vararg zotero: String) { for (z in zotero) m[z] = csl }
        to("title", "title", "caseName", "nameOfAct", "subject"); to("title-short", "shortTitle"); to("abstract", "abstractNote")
        to("container-title", "publicationTitle", "bookTitle", "proceedingsTitle", "encyclopediaTitle", "dictionaryTitle", "websiteTitle", "blogTitle", "forumTitle", "programTitle", "reporter", "code")
        to("container-title-short", "journalAbbreviation"); to("collection-title", "seriesTitle", "series"); to("collection-number", "seriesNumber")
        to("volume", "volume", "codeVolume", "reporterVolume", "codeNumber"); to("issue", "issue", "priorityNumbers"); to("page", "pages", "firstPage", "codePages")
        to("number-of-pages", "numPages"); to("number-of-volumes", "numberOfVolumes"); to("edition", "edition"); to("publisher-place", "place")
        to("publisher", "publisher", "label", "studio", "network", "university", "institution", "company", "distributor", "repository")
        to("DOI", "DOI"); to("ISBN", "ISBN"); to("ISSN", "ISSN"); to("URL", "url"); to("language", "language"); to("archive", "archive"); to("archive_location", "archiveLocation")
        to("source", "libraryCatalog"); to("call-number", "callNumber"); to("license", "rights"); to("note", "extra")
        to("number", "number", "reportNumber", "patentNumber", "billNumber", "docketNumber", "documentNumber", "episodeNumber", "publicLawNumber", "archiveID", "applicationNumber")
        to("genre", "type", "reportType", "thesisType", "manuscriptType", "websiteType", "letterType", "mapType", "presentationType", "postType", "genre", "programmingLanguage")
        to("medium", "medium", "artworkMedium", "audioRecordingFormat", "videoRecordingFormat", "interviewMedium", "audioFileType", "system")
        to("dimensions", "artworkSize", "runningTime"); to("scale", "scale"); to("section", "section", "committee"); to("event-title", "conferenceName", "meetingName")
        to("authority", "court", "legislativeBody", "issuingAuthority", "organization"); to("references", "history", "references"); to("chapter-number", "session")
        to("version", "versionNumber"); to("status", "status", "legalStatus"); to("jurisdiction", "country"); to("citation-key", "citationKey")
    }
    private val dates = mapOf("date" to "issued", "dateDecided" to "issued", "dateEnacted" to "issued", "issueDate" to "issued", "accessDate" to "accessed", "filingDate" to "submitted")
    private val roles = mapOf(
        "author" to "author", "editor" to "editor", "translator" to "translator", "contributor" to "contributor", "bookAuthor" to "container-author", "seriesEditor" to "collection-editor",
        "reviewedAuthor" to "reviewed-author", "director" to "director", "interviewee" to "author", "interviewer" to "interviewer", "recipient" to "recipient", "composer" to "composer",
        "performer" to "performer", "inventor" to "author", "programmer" to "author", "artist" to "author", "podcaster" to "author", "presenter" to "author", "sponsor" to "author",
        "cartographer" to "author", "castMember" to "performer", "producer" to "producer", "scriptwriter" to "script-writer", "guest" to "guest", "wordsBy" to "composer",
        "commenter" to "contributor", "counsel" to "contributor", "cosponsor" to "contributor", "attorneyAgent" to "contributor",
    )

    /** [uri] is the item's own address, which stays its id here; [fields] by Zotero's names; [creators] in their order, each with its role. */
    fun item(uri: String, type: String, fields: Map<String, String>, creators: List<Pair<String, Map<String, String>>>): Map<String, Any?> {
        val o = LinkedHashMap<String, Any?>(); o["id"] = uri; o["type"] = kinds[type] ?: "document"
        for ((k, v) in fields) { if (v.isBlank()) continue
            val d = dates[k]
            if (d != null) { date(v)?.let { o.putIfAbsent(d, it) }; continue }
            texts[k]?.let { o.putIfAbsent(it, v.trim()) }
        }
        // a film's director is who it is cited by, as Zotero's export has it: the first kind of creator an item has leads
        for ((role, name) in creators) { val r = roles[role] ?: "contributor"; @Suppress("UNCHECKED_CAST") ((o.getOrPut(r) { ArrayList<Map<String, String>>() }) as MutableList<Map<String, String>>).add(name) }
        if ("author" !in o && type in setOf("film", "videoRecording", "tvBroadcast", "radioBroadcast")) o.remove("director")?.let { o["author"] = it; o["director"] = it }
        return o
    }

    /**
     * Zotero keeps a date as "2019-03-04 4 March 2019": what it could read, with 00 for what it could not, then the words
     * as typed. An access date is a plain moment.
     */
    internal fun date(v: String): Map<String, Any?>? {
        val t = v.trim(); val m = Regex("""^(-?\d{4})-(\d\d)-(\d\d)(?:[ T].*)?$""").find(t)
        if (m == null) return if (t.isEmpty()) null else mapOf("raw" to t)
        val (y, mo, d) = m.destructured; val year = y.toInt()
        if (year == 0) return t.substringAfter(' ', "").trim().takeIf { it.isNotEmpty() }?.let { mapOf("raw" to it) }
        val parts = ArrayList<Int>(); parts += year; if (mo.toInt() in 1..12) { parts += mo.toInt(); if (d.toInt() in 1..31) parts += d.toInt() }
        return mapOf("date-parts" to listOf(parts))
    }
}

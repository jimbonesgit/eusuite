package com.eumeter.eureferences

import java.io.File

/**
 * THE LIBRARY OF OUR OWN (Jim, 2026-12-15: go ahead): plain files in one folder.
 *
 * - `library.json`: the works, in CSL-JSON, the format Zotero and most reference managers read, so the person can take it
 *   elsewhere on any day without asking this program. Every item is kept whole as it came (abstract, exact dates, fields
 *   nobody here reads).
 * - `arrangement.json`: folders, tags, notes, files, related works ([Arrangement]; 2026-12-20).
 * - `bin.json`: what was deleted, whole, with its place in the library, until the bin is emptied.
 * - `removed.json`: the names of what was deleted, so bringing Zotero in again does not bring that back.
 * - `brought.json`: what Zotero last said of each folder and work. Only what changed THERE since is changed here, so a
 *   later bringing in never undoes what the person arranged here.
 *
 * Every change is a [Change] that [undo] takes back, also after others came in between. Not safe for two threads at once: a
 * host calls it from one place. [save] writes a file whole or not at all (hosts pass eu-common's SafeFile, this module
 * has no dependencies).
 */
class Shelf(private val dir: File, private val save: (File, String) -> Unit) {
    /** One work of the library: [csl] as it is kept, [work] what matching and writing read of it. */
    class Item(val csl: Map<String, Any?>) {
        val id: String = Json.text(csl["id"])
        val work: Work = CslJson.sourced(listOf(csl)).first().first
        /** When it came in here, as 2026-12-15T10:20:30Z; empty when unknown. */
        val added: String get() = mark("added")
        /** The person changed it here: what comes in again does not write over it. */
        val edited: Boolean get() = Json.obj(Json.obj(csl["custom"])?.get(OURS))?.get("edited") == true
        private fun mark(n: String) = Json.text(Json.obj(Json.obj(csl["custom"])?.get(OURS))?.get(n))
    }

    /** A deleted work: all of it, when, and where it stood. */
    class Binned(val item: Item, val at: String, val about: About)

    /** What a place said last time of one work and of its folders. */
    private data class Heard(val folders: List<String> = emptyList(), val tags: List<String> = emptyList(), val notes: Map<String, String> = emptyMap(), val files: Map<String, String> = emptyMap(), val related: List<String> = emptyList())
    private data class HeardFolder(val id: String, val name: String, val parent: String)

    /** Everything as it stood at one moment. */
    class State internal constructor(internal val items: Map<String, Item>, val arrangement: Arrangement, internal val bin: Map<String, Binned>, internal val removed: Set<String>, heard: Any) { internal val heard: Any = heard }
    /** What one act did; [undo] takes back just that. */
    class Change internal constructor(internal val before: State, internal val after: State) { val nothing: Boolean get() = before === after }

    /** What [bringIn] did, for a person. */
    class Brought(val added: Int, val updated: Int, val same: Int, val keptYours: Int, val alreadyHere: Int, val removedBefore: Int, val notWorks: Int, val folders: Int = 0, val rearranged: Int = 0, val left: List<String> = emptyList(), val change: Change? = null, /** Notes that stand alone, added or brought up to date. */ val notes: Int = 0,
        /** Works that were here already and are now known to be Zotero's own (by DOI, ISBN, or title, year and first name): they carry Zotero's key from now on. */ val adopted: Int = 0,
        /** Fields the person changed here that Zotero has changed too: theirs stand, each said as a line. */ val yours: List<String> = emptyList(),
        /** Folders that place renamed, moved under another, deleted (gone here too), or deleted while the person had put works of their own in them (kept here). */
        val foldersRenamed: Int = 0, val foldersMoved: Int = 0, val foldersGone: Int = 0, val foldersKept: Int = 0,
        /** Works Zotero had at the last reading and has no longer (deleted there or in its trash; they stay here, listed), and works it has again. */
        val worksGone: Int = 0, val worksBack: Int = 0,
        /** Each thing that changed, named, one line each: which folder, which work. Empty at a first reading, where everything is new. */
        val details: List<String> = emptyList(),
        /** Works the file itself held more than once: taken once. */ val twice: Int = 0) {
        /** Why a file brought nothing, where that can be said ([whyNothing]); said in place of "There was nothing in it." */
        var why: String = ""
        /** Entries of the file that could not be read at all; each stands in [left] with its line. */
        var unread: Int = 0
        /** Of [added]: works whose citation key another, unlike work here has already. Both are kept (a key is not a work). */
        var beside: Int = 0
        /** Whether this reading found anything at all that is different from the last: a change here, or a work that left or came back there. */
        val news: Boolean get() = change != null || added > 0 || worksGone > 0 || worksBack > 0
        fun words(): String {
            fun n(k: Int, one: String, many: String) = if (k == 0) null else "$k ${if (k == 1) one else many}"
            val parts = listOfNotNull(
                n(added, "work added", "works added"), n(adopted, "work you already had recognised as Zotero's", "works you already had recognised as Zotero's"), n(folders, "folder added", "folders added"),
                n(foldersRenamed, "folder renamed", "folders renamed"), n(foldersMoved, "folder moved", "folders moved"), n(foldersGone, "folder no longer in Zotero, gone here too", "folders no longer in Zotero, gone here too"),
                n(foldersKept, "folder no longer in Zotero, kept here because it is not empty", "folders no longer in Zotero, kept here because they are not empty"),
                n(worksGone, "work no longer in Zotero", "works no longer in Zotero"), n(worksBack, "work back in Zotero", "works back in Zotero"), n(notes, "note of its own brought in", "notes of their own brought in"), n(updated, "updated", "updated"), n(same, "already here, unchanged", "already here, unchanged"),
                n(rearranged, "work's folders, tags, notes or files brought up to date", "works' folders, tags, notes or files brought up to date"),
                n(keptYours, "kept as you changed it", "kept as you changed them"), n(beside, "of them kept beside another work that has the same citation key", "of them kept beside other works that have the same citation keys"), n(twice, "appeared more than once in the file", "appeared more than once in the file"), n(alreadyHere, "the same as a work you have", "the same as works you have"),
                n(removedBefore, "left out because you deleted it here", "left out because you deleted them here"), n(notWorks, "note or file that is not a work", "notes or files that are not works"),
                n(unread, "entry could not be read", "entries could not be read"),
            )
            // (nothing came at all: the reason is the sentence, which names the line; "1 entry could not be read" alone says less)
            if (unread > 0 && parts.size == 1 && why.isNotEmpty()) return why
            return if (parts.isEmpty()) why.ifEmpty { "There was nothing in it." } else parts.joinToString(", ").replaceFirstChar { it.uppercase() } + "."
        }
    }

    /** The library could not be read. It is never written over in that state. */
    class Damaged(message: String) : Exception(message)

    private val file = File(dir, "library.json"); private val removedFile = File(dir, "removed.json")
    private val arrangementFile = File(dir, "arrangement.json"); private val binFile = File(dir, "bin.json"); private val heardFile = File(dir, "brought.json")
    private var items: Map<String, Item> = emptyMap(); private var arranged = Arrangement(); private var bin: Map<String, Binned> = emptyMap(); private var removed: Set<String> = emptySet()
    private class AllHeard(val works: Map<String, Heard> = emptyMap(), val folders: Map<String, HeardFolder> = emptyMap(), /** Notes standing alone: what each said, by where it came from. */ val loose: Map<String, String> = emptyMap(),
        /** Each work as Zotero's folder gave it at the last reading, by its id here: what a later reading is held against, field by field ([ThreeWay]). */ val said: Map<String, Map<String, Any?>> = emptyMap(),
        /** Works that were Zotero's, are no longer there, and that the person keeps as their own: no longer listed as gone. */ val mine: Set<String> = emptySet(),
        /** Whether Zotero's own folder was ever read whole: a reading that found no work at all is still a reading (everything that was Zotero's is then no longer there). */ val read: Boolean = false) {
        val wasRead: Boolean get() = read || said.isNotEmpty() }
    private var heard = AllHeard()
    private var held: ListLibrary? = null
    /** What was marked in the files the person read here (`annotations.json`). */
    val marks = MarkFile(dir, save)

    init {
        if (file.exists()) {
            val list = read(file) { CslJson.items(it) }
            val m = LinkedHashMap<String, Item>()
            for (o in list) { val i = Json.obj(o)?.let { Item(LiveField.strings(it)) } ?: continue; if (i.id.isNotEmpty()) m[i.id] = i }
            if (m.size != list.size) throw Damaged("${file.path} holds ${list.size} entries and only ${m.size} of them can be told apart. Nothing was changed in it.")
            items = m
        }
        if (arrangementFile.exists()) arranged = Arrangement.of(read(arrangementFile) { Json.obj(Json.parse(it)) ?: throw Json.Bad("it is not an object") })
        // a work in the library is not in the bin: what a stop halfway through a deletion or a restoring left is settled here
        if (binFile.exists()) bin = read(binFile) { Json.list(Json.parse(it)) }.mapNotNull { Json.obj(it) }.mapNotNull { o -> Json.obj(o["work"])?.let { w -> Binned(Item(LiveField.strings(w)), Json.text(o["deleted"]), Arrangement.about(o["arranged"])) } }.filter { it.item.id !in items }.associateBy { it.item.id }
        if (removedFile.exists()) removed = try { Json.list(Json.parse(removedFile.readText())).map { Json.text(it) }.toSet() } catch (e: Json.Bad) { emptySet() }
        // what was heard last can be heard again: a broken one is simply not known
        if (heardFile.exists()) runCatching {
            val o = Json.obj(Json.parse(heardFile.readText()))!!
            fun map(v: Any?) = Json.obj(v)?.entries?.associate { it.key.toString() to Json.text(it.value) } ?: emptyMap()
            val folders = Json.obj(o["folders"])?.entries?.associate { (k, v) -> k.toString() to Json.obj(v)!!.let { HeardFolder(Json.text(it["id"]), Json.text(it["name"]), Json.text(it["in"])) } } ?: emptyMap()
            val works = Json.obj(o["works"])?.entries?.associate { (k, v) -> k.toString() to Json.obj(v)!!.let { Heard(Arrangement.texts(it["folders"]), Arrangement.texts(it["tags"]), map(it["notes"]), map(it["files"]), Arrangement.texts(it["related"])) } } ?: emptyMap()
            val said = Json.obj(o["said"])?.entries?.mapNotNull { (k, v) -> Json.obj(v)?.let { k.toString() to LiveField.strings(it) } }?.toMap() ?: emptyMap()
            heard = AllHeard(works, folders, map(o["notes"]), said, Arrangement.texts(o["mine"]).toSet(), o["read"] == true)
        }
    }
    private fun <T> read(f: File, of: (String) -> T): T = try { of(f.readText()) } catch (e: Json.Bad) { throw Damaged("${f.path} cannot be read (${e.message}). Nothing was changed in it.") }

    /** Newest first. */
    fun all(): List<Item> = items.values.reversed()
    fun item(id: String): Item? = items[id]
    val size: Int get() = items.size
    val arrangement: Arrangement get() = arranged
    /** Deleted last, first. */
    fun bin(): List<Binned> = bin.values.reversed()

    /** The whole of it as a library to match against, made once and held until something changes. A live citation of a work that was merged into another finds that other. */
    fun library(): ListLibrary = held ?: ListLibrary(items.values.map { it.work }, items.values.associate { it.work to it.csl },
        published = if (!preferPublished) emptyMap() else versions().filter { !it.version.citePreprint }.associate { it.preprint.work to Published(it.published.work, Preprints.reason(it.preprint.work, it.published.work, it.preprint.csl)) }, known = true).also { held = it }

    /**
     * Whether a document that cites a preprint is told of its published version (the general choice; a work's own is
     * [Version.citePreprint]). A host sets it from the person's settings.
     */
    var preferPublished: Boolean = true
        set(v) { if (field != v) { field = v; held = null } }

    // ── changing it ──────────────────────────────────────────────────────

    private fun state() = State(items, arranged, bin, removed, heard)
    private fun change(items: Map<String, Item> = this.items, arranged: Arrangement = this.arranged, bin: Map<String, Binned> = this.bin, removed: Set<String> = this.removed, heard: AllHeard = this.heard): Change {
        val before = state()
        val (oi, oa, ob, or) = listOf(items !== this.items, arranged != this.arranged, bin !== this.bin, removed != this.removed)
        val oh = heard !== this.heard; this.heard = heard
        if (!oi && !oa && !ob && !or) { if (oh) writeHeard(); return Change(before, before) }
        val grows = bin.size > this.bin.size
        // what a document is told to cite follows the preprints that are one work with their article
        if (arranged.versions != this.arranged.versions) held = null
        this.items = items; this.arranged = arranged; this.bin = bin; this.removed = removed
        if (oi) held = null
        if (quiet) return Change(before, state())
        dir.mkdirs()
        // a deletion is in the bin before it leaves the library, and a restoring back in the library before it leaves the bin
        fun writeBin() { if (ob) save(binFile, Json.write(bin.values.map { mapOf("work" to it.item.csl, "deleted" to it.at, "arranged" to Arrangement.about(it.about)) })) }
        if (grows) writeBin()
        if (oi) save(file, Json.write(items.values.map { it.csl }))
        if (oa) save(arrangementFile, Json.write(arranged.json()))
        if (!grows) writeBin()
        if (or || oi && !removedFile.exists()) save(removedFile, Json.write(removed.toList()))
        if (oh) writeHeard()
        return Change(before, state())
    }

    /** Takes [c] back and nothing else: what was changed since stays as it is now. */
    fun undo(c: Change): Change {
        val b = c.before; val a = c.after
        fun <V> back(before: Map<String, V>, after: Map<String, V>, now: Map<String, V>): Map<String, V> {
            if (before === after) return now
            if (now === after) return before
            val out = LinkedHashMap<String, V>()
            for ((k, v) in before) { val n = now[k]; val x = after[k]; if (n === x || n == x) out[k] = v else if (n != null) out[k] = n }
            for ((k, v) in now) if (k !in before && !(k in after && (after[k] === v || after[k] == v))) out[k] = v
            return out
        }
        val ba = b.arrangement; val aa = a.arrangement; val now = arranged
        val folders = if (ba.folders == aa.folders) now.folders else if (now.folders == aa.folders) ba.folders
            else back(ba.folders.associateBy { it.id }, aa.folders.associateBy { it.id }, now.folders.associateBy { it.id }).values.toList()
        val there = folders.map { it.id }.toSet()
        val about = back(ba.about, aa.about, now.about).let { m -> if (m.values.none { x -> x.folders.any { it !in there } }) m else m.mapValues { (_, x) -> x.copy(folders = x.folders.filter { it in there }) } }
        val loose = (if (ba.loose == aa.loose) now.loose else if (now.loose == aa.loose) ba.loose
            else back(ba.loose.associateBy { it.note.id }, aa.loose.associateBy { it.note.id }, now.loose.associateBy { it.note.id }).values.toList()).map { l -> if (l.folders.all { it in there }) l else l.copy(folders = l.folders.filter { it in there }) }
        return change(back(b.items, a.items, items), Arrangement(folders.map { if (it.parent.isEmpty() || it.parent in there) it else it.copy(parent = "") }, about, back(ba.colours, aa.colours, now.colours), back(ba.same, aa.same, now.same), loose, back(ba.names, aa.names, now.names),
                back(ba.versions, aa.versions, now.versions), now.apart - (aa.apart - ba.apart) + (ba.apart - aa.apart)),
            back(b.bin, a.bin, bin), removed - (a.removed - b.removed) + (b.removed - a.removed),
            // what was brought in and taken back was never heard
            if (a.heard !== b.heard && heard === a.heard) b.heard as AllHeard else heard)
    }

    /** Everything [LibrarySync] reads, as it stands now. */
    internal class SyncView(val items: Map<String, Item>, val arranged: Arrangement, val bin: Map<String, Binned>, val removed: Set<String>)
    internal fun syncView() = SyncView(items, arranged, bin, removed)
    /** What another device changed, put in place as one change like any other. */
    internal fun synced(items: Map<String, Item>, arranged: Arrangement, bin: Map<String, Binned>, removed: Set<String>): Change = change(items, arranged, bin, removed)

    /** Folders, tags, notes, files: whatever [with] makes of the arrangement. */
    fun arrange(with: (Arrangement) -> Arrangement): Change = change(arranged = with(arranged))

    /**
     * A linked file's content has been read: [hash] and [size] are kept with the link, and what was marked in it stands
     * under that name from now on ([MarkFile.moved]), so it follows the file to another device.
     */
    fun hashed(work: String, path: String, hash: String, size: Long, /** The file was copied into eureferences' own folder: the link points there from now on, under the name it had. */ movedTo: String? = null): Change {
        val x = arranged.of(work); val f = x.files.firstOrNull { it.path == path } ?: return change()
        if (f.hash == hash && f.size == size && movedTo == null) return change()
        marks.moved(work, MarkFile.keys(f), hash)
        return change(arranged = arranged.with(work, x.copy(files = x.files.map { if (it.path == path) it.copy(hash = hash, size = size, path = movedTo ?: it.path, title = if (movedTo == null) it.title else it.name) else it })))
    }

    /** The next free name for a folder, a note. */
    fun newId(letter: String, taken: (String) -> Boolean): String = generateSequence { letter + (1..8).map { "23456789abcdefghijkmnpqrstuvwxyz"[Platform.randomBelow(32)] }.joinToString("") }.first { !taken(it) }
    fun newFolder(name: String, parent: String = "", find: Find? = null): Pair<Folder, Change> {
        val f = Folder(newId("f-") { arranged.folder(it) != null }, name.trim(), parent, find)
        // at the top it stands among the person's own folders, before Zotero's group libraries, which close the list under their own word
        val groups = if (parent.isEmpty()) groupFolders() else emptySet(); val at = arranged.folders.indexOfFirst { it.parent.isEmpty() && it.id in groups }
        return f to change(arranged = arranged.copy(folders = if (at < 0) arranged.folders + f else arranged.folders.subList(0, at) + f + arranged.folders.subList(at, arranged.folders.size)))
    }

    // ── bringing in ──────────────────────────────────────────────────────

    fun bringIn(from: List<Map<String, Any?>>, now: String, again: Boolean = false): Brought = bringIn(Gathered.of(from), now, again)

    /**
     * Works from a file or from Zotero, with their folders, tags, notes, files and related works where that place has them. A
     * work with the id of one here is that work, and is brought up to date unless the person changed it here; one that is
     * plainly the same work under another id is not added twice. [again]: what was deleted here comes back too. [into]: a
     * folder of ours that everything brought in is put into as well.
     */
    fun bringIn(from: Gathered, now: String, again: Boolean = false, into: String = ""): Brought {
        var added = 0; var updated = 0; var same = 0; var kept = 0; var here = 0; var gone = 0; var none = 0; var twice = 0
        val items = LinkedHashMap(this.items); var removed = this.removed; val bin = LinkedHashMap(this.bin); var changed = false
        fun put(csl: Map<String, Any?>): Item = Item(csl).also { items[it.id] = it; changed = true }
        val byDoi = HashMap<String, Item>(); val byTitle = HashMap<String, ArrayList<Item>>()
        fun index(i: Item) { if (i.work.doi.isNotEmpty()) byDoi[normalDoi(i.work.doi)] = i; byTitle.getOrPut(Names.fold(i.work.title)) { ArrayList() } += i }
        items.values.forEach(::index)
        val ours = HashMap<String, String>(); val placed = ArrayList<Pair<String, Gathered.One>>(); val fresh = HashSet<String>()
        /* the ids this file's entries were taken as, and the works kept beside another of the same key */ val met = HashSet<String>(); var beside = 0; val besideT = ArrayList<String>()
        // Zotero's own folder, read whole: a work here that is Zotero's is known for it, and each is taken field by field
        val zotero = from.covers.isNotEmpty(); val said = if (zotero) LinkedHashMap(heard.said) else null; var adopted = 0; val yours = ArrayList<String>(); val claimed = HashSet<String>()
        val coming = if (zotero) from.works.mapTo(HashSet()) { Json.text(it.csl["id"]) } else emptySet<String>()
        val known = if (zotero) ZoteroKnown(items.values, coming) else null
        // what is said of this reading, thing by thing; a first reading names nothing, everything in it is new
        val again2 = zotero && heard.wasRead; val sameIds = HashSet<String>(); val addedT = ArrayList<String>(); val updatedT = ArrayList<String>(); val backT = ArrayList<String>(); var mine = heard.mine
        fun label(i: Item): String = listOf(i.work.authors.firstOrNull()?.family.orEmpty() + (if (i.work.authors.size > 1) " and others" else ""), i.work.year?.toString().orEmpty(), i.work.title.let { if (it.length > 90) it.take(88) + "…" else it }).filter { it.isNotEmpty() }.joinToString(", ")
        for (one in from.works) {
            var raw = one.csl
            val w = CslJson.sourced(listOf(raw)).first().first
            if (w.title.isEmpty() && w.authors.isEmpty() && "title" !in raw) { none++; continue }
            var id = Json.text(raw["id"]).takeIf { it.isNotEmpty() && !Regex("""\d+|work-\d+""").matches(it) } ?: ("eureferences/" + ZoteroAddress.made(w))
            fun at(x: String) { if (one.key.isNotEmpty()) ours[one.key] = x; placed += x to one }
            // A CITATION KEY IS NOT A WORK (the fourth walk: a second person's .bib whose keys met the first's replaced those works,
            // and said "2 updated"). A name that is an address (Zotero's, ours) is the work; a key from a file is the work only while
            // what stands under it here is plainly that work ([like]). Else the one coming is another work: it is kept beside, under
            // the key and a number, where the same file brought in again finds it, and a newer export of it still brings it up to date.
            var twinInFile = false
            if (!zotero && !address(id)) {
                val key = id; var n = 1
                while (true) {
                    val to = arranged.same[id]?.takeIf { it in items }; val o = items[id] ?: to?.let { items[it] } ?: bin[id]?.item?.takeIf { id in removed }
                    if (o == null) break
                    // the very same entry a second time in the one file: taken once, and said as that
                    if (id in met) { if (entry(o.csl) == entry(raw)) break; twinInFile = true }
                    else if (like(o, w)) break
                    n++; id = "$key/$n"
                }
                if (id != key) { if ("citation-key" !in raw) raw = raw + ("citation-key" to key); if (id !in items) { beside++; besideT += "$key: " + w.label() } }
            }
            val merged = arranged.same[id]
            if (merged != null && merged in items) { here++; at(merged); continue }
            var old = items[id]
            if (old != null && id in met && !zotero) { twice++; at(id); continue }
            if (!zotero) met += id
            // a work Zotero had, lost and has again (out of its trash): said, and no longer the person's alone
            if (again2 && old != null && id !in heard.said && ZoteroKnown.address(old) != null) { backT += label(old); if (id in mine) mine = mine - id }
            if (known != null && old != null) claimed += id
            else if (known != null && !(id in removed && !again)) {
                // a work that was here before Zotero's folder was read (an older bringing in, a file) and is this one of Zotero's
                val t = known.find(id, w, raw)?.takeIf { it.id !in claimed }
                if (t != null) { claimed += t.id; if (known.marked(t) != id) adopted++; raw = ThreeWay.marked(raw, id); id = t.id; old = t }
            }
            if (old != null && zotero) {
                val m = ThreeWay.merge(said!![id], raw, old.csl, old.edited)
                val next = m.csl + ("id" to id) + ("custom" to custom(raw + ("custom" to ThreeWay.custom(raw, old.csl)), old.added, old.edited))
                if (m.kept.isNotEmpty()) { kept++; yours += ThreeWay.words(old.work, old.csl, raw, m.kept) }
                if (ThreeWay.line(next) != ThreeWay.line(old.csl)) { index(put(next)); if (m.kept.isEmpty()) { updated++; if (again2) updatedT += label(Item(next)) } } else if (m.kept.isEmpty()) sameIds += id
                // a field that stands as the person made it against a change of Zotero's is held against what Zotero said BEFORE that
                // change, so the difference is said at every reading for as long as it stands, and no longer once the two agree
                val was = said[id]; said[id] = if (m.kept.isEmpty() || was == null) raw - "custom" else (raw - "custom").toMutableMap().also { n -> for (k in m.kept) { val b = was[k]; if (b != null) n[k] = b else n.remove(k) } }
                at(id); continue
            }
            if (old != null) {
                // (what the file called it stays with it ([came]); a work that came before that was kept is not "updated" for it alone)
                val next = raw + ("id" to id) + ("custom" to custom(raw, old.added, false, came(old)))
                when {
                    old.edited -> kept++
                    Json.line(next) == Json.line(old.csl) -> sameIds += id
                    else -> { index(put(raw + ("id" to id) + ("custom" to custom(raw, old.added, false, cameMark(w))))); updated++ }
                }
                at(id); continue
            }
            if (id in removed && !again) { gone++; continue }
            val twin = if (twinInFile) null else (if (w.doi.isNotEmpty()) byDoi[normalDoi(w.doi)] else null)
                ?: byTitle[Names.fold(w.title)]?.firstOrNull { w.title.isNotEmpty() && it.work.year == w.year && it.work.kind() == w.kind() && Works.same(it.work, w, 0.95) }
            // a twin INSIDE the file under another key is a duplicate to look at (Duplicates lists the two), never a silent drop;
            // only the very same entry again is taken once
            if (twin != null && (zotero || twin.id !in fresh || entry(twin.csl) == entry(raw))) { if (twin.id in fresh) twice++ else here++; at(twin.id); continue }
            index(put(raw + ("id" to id) + ("custom" to custom(raw, now, false, if (zotero) "" else cameMark(w))))); if (id in removed) removed = removed - id; bin.remove(id); added++; fresh += id; at(id)
            said?.put(id, raw - "custom"); if (again2) addedT += label(items.getValue(id))
        }
        // what Zotero no longer has is no longer said by it: such a work stays here, and is listed ([goneFromZotero])
        val goneT = ArrayList<String>()
        if (said != null) { val there = placed.mapTo(HashSet()) { it.first }; val was = said.keys.toList(); said.keys.retainAll { it in there || from.covers.none { c -> (ZoteroKnown.address(items[it]) ?: it).startsWith(c) } }
            for (k in was) if (k !in said) items[k]?.let { goneT += label(it) } }
        val p = placing(from, placed, ours, now, again, into, fresh)
        // a work whose folders, tags, notes or files were brought up to date is not also "unchanged"
        same = (sameIds - p.movedIds).size
        val details = ArrayList<String>()
        fun some(what: String, l: List<String>) { for (x in l.take(200)) details += "$what: $x"; if (l.size > 200) details += "$what: and ${l.size - 200} more" }
        details += p.details; some("Kept beside another work that has the same citation key", besideT); some("No longer in Zotero", goneT); some("Back in Zotero", backT); some("Added", addedT); some("Changed in Zotero", updatedT)
        if (again2) some("Folders, tags, notes or files brought up to date", p.movedIds.mapNotNull { (if (changed) items[it] else this.items[it])?.let(::label) })
        // what that place marked in its files, as it stands there now
        // (Zotero's own are shown and replaced whole; the person's own from another device are merged in, mark by mark)
        for ((id, one) in placed) {
            val mine = p.arranged.of(id).files
            for (f in one.files) {
                val l = MarkFile.keys(f).flatMap { one.marks[it].orEmpty() }.distinctBy { it.id }; val (theirs, own) = l.partition { it.theirs }
                val k = MarkFile.key(mine.firstOrNull { it.same(f) } ?: f)
                if (theirs.isNotEmpty() || (from.whole && marks.of(id, k).any { it.theirs })) marks.theirs(id, k, theirs)
                if (own.isNotEmpty()) marks.merge(id, k, own)
            }
        }
        val c = change(if (changed) items else this.items, p.arranged, if (bin.size == this.bin.size) this.bin else bin, removed,
            // (what Zotero said goes with the change, so a reading taken back was never heard)
            if (said != null && (said != heard.said || mine != heard.mine || !heard.read)) AllHeard(p.heard.works, p.heard.folders, p.heard.loose, said, mine, true) else p.heard)
        // (a work that only left Zotero changes nothing that is shown here but the list of those; it is said all the same)
        return Brought(added, updated, same, kept, here, gone, none, p.made, p.moved, from.left, c.takeIf { !it.nothing }, p.notes, adopted, yours,
            p.renamed, p.reparented, p.goneFolders, p.keptFolders, goneT.size, backT.size, details, twice).also { it.unread = from.unread; it.beside = beside }
    }

    private class Placing(val arranged: Arrangement, val made: Int, val moved: Int, val heard: AllHeard, val notes: Int, val movedIds: Set<String> = emptySet(),
        val renamed: Int = 0, val reparented: Int = 0, val goneFolders: Int = 0, val keptFolders: Int = 0, val details: List<String> = emptyList())
    /** What [from] says of folders, tags, notes, files and related works, taken over as far as it is news since last time. */
    private fun placing(from: Gathered, placed: List<Pair<String, Gathered.One>>, ours: Map<String, String>, now: String, again: Boolean, into: String, fresh: Set<String> = emptySet()): Placing {
        var a = arranged; var made = 0; var moved = 0; val movedIds = HashSet<String>()
        var renamed = 0; var reparented = 0; var goneFolders = 0; var keptFolders = 0; val details = ArrayList<String>(); val madeNames = ArrayList<String>(); val first = heard.folders.isEmpty()
        val folders = ArrayList(a.folders); val hf = LinkedHashMap(heard.folders); val own = HashMap<String, String>(); val by = from.folders.associateBy { it.key }
        fun path(h: Gathered.Holder): List<String> { val out = ArrayList<String>(); var x: Gathered.Holder? = h; while (x != null && out.size < 60) { out += x.name; x = by[x.parent] }; return out.reversed() }
        fun folder(h: Gathered.Holder, depth: Int = 0): String? {
            own[h.key]?.let { return it.ifEmpty { null } }
            val parent = by[h.parent]?.takeIf { depth < 60 }?.let { p -> folder(p, depth + 1) }
            val known = hf[h.key]; val at = known?.let { k -> folders.indexOfFirst { it.id == k.id } } ?: -1
            val id: String? = when {
                at >= 0 -> {
                    val f = folders[at]
                    // renamed or moved there since, and left alone here
                    var n = f
                    if (h.name != known!!.name && f.name == known.name) { n = n.copy(name = h.name); renamed++; details += "Folder renamed: “${f.name}” is now “${h.name}”" }
                    if (h.parent != known.parent && f.parent == (hf[known.parent]?.id ?: "")) { val p = parent ?: ""; if (p !in Arrangement(folders).within(f.id)) { n = n.copy(parent = p); reparented++
                        details += "Folder moved: “${n.name}” is now " + (folders.firstOrNull { it.id == p }?.let { "in “${it.name}”" } ?: "at the top") } }
                    folders[at] = n; f.id
                }
                // deleted here: it does not come back by itself
                known != null && !again -> null
                else -> (Arrangement(folders).byPath(path(h))?.takeIf { h.find == null } ?: Folder(newId("f-") { i -> folders.any { it.id == i } }, h.name, parent ?: "", h.find).also { folders += it; made++; madeNames += path(h).joinToString(" / ") }).id
            }
            own[h.key] = id ?: ""; if (id != null || known != null) hf[h.key] = HeardFolder(id ?: known!!.id, h.name, h.parent)
            return id
        }
        from.folders.forEach { folder(it) }
        // a folder deleted there goes here too once nothing of the person's is in it (below, when it is known what is)
        val goneThere = if (from.whole) hf.filter { (k, _) -> k !in by && k.startsWith("zotero/") } else emptyMap()
        a = a.copy(folders = folders)
        val about = LinkedHashMap(a.about); val hw = LinkedHashMap(heard.works)
        for ((id, one) in placed) {
            val was = about[id] ?: About()
            // kept under the name that place gives the work: two of its works may be one here
            val hk = Json.text(one.csl["id"]).ifEmpty { id }; val h = hw[hk] ?: Heard()
            val f = one.folders.mapNotNull { own[it]?.ifEmpty { null } }.distinct(); val t = one.tags.map { it.name }; val r = one.related.mapNotNull { ours[it] }.filter { it != id }.distinct()
            fun news(there: List<String>, before: List<String>, here: List<String>): List<String> = ((if (from.whole) here.filter { it !in before || it in there } else here) + there.filter { it !in before || again }).distinct()
            val tags = was.tags.filter { x -> !from.whole || !x.zotero || x.name !in h.tags || x.name in t } + one.tags.filter { x -> !was.tagged(x.name) && (x.name !in h.tags || again) }
            val notes = ArrayList(was.notes); val hn = LinkedHashMap(h.notes)
            for (n in one.notes) {
                val mark = mark(n.text); val i = notes.indexOfFirst { it.from == n.from && n.from.isNotEmpty() }
                if (i >= 0) { if (mark != hn[n.from] && mark(notes[i].text) == hn[n.from]) notes[i] = notes[i].copy(text = n.text, html = n.html, changed = n.changed) }
                else if ((n.from !in hn || again) && notes.none { it.text == n.text }) notes += n.copy(id = n.id.ifEmpty { newId("n-") { x -> notes.any { it.id == x } } }, changed = n.changed.ifEmpty { now })
                if (n.from.isNotEmpty()) hn[n.from] = mark
            }
            if (from.whole) { val there = one.notes.map { it.from }.toSet(); notes.removeAll { it.from in hn && it.from !in there && mark(it.text) == hn[it.from] }; hn.keys.retainAll { it in there } }
            val files = ArrayList(was.files); val hp = LinkedHashMap(h.files)
            for (x in one.files) {
                val k = x.from.ifEmpty { x.path }; val i = files.indexOfFirst { it.from.ifEmpty { it.path } == k }
                if (i >= 0) {
                    if (x.path != hp[k] && files[i].path == hp[k]) files[i] = files[i].copy(path = x.path)
                    // what names its content comes over where this device cannot read the file itself (a phone: the path is the computer's)
                    if (x.hash.isNotEmpty() && x.hash != files[i].hash && (files[i].hash.isEmpty() || !java.io.File(files[i].path).isFile)) files[i] = files[i].copy(hash = x.hash, size = x.size)
                } else if ((k !in hp || again) && files.none { it.path == x.path }) files += x
                hp[k] = x.path
            }
            if (from.whole) { val there = one.files.map { it.from.ifEmpty { it.path } }.toSet(); files.removeAll { val k = it.from.ifEmpty { it.path }; k in hp && k !in there && it.path == hp[k] }; hp.keys.retainAll { it in there } }
            val next = About(news(f, h.folders, was.folders) + (if (into.isNotEmpty() && into !in was.folders && into !in f) listOf(into) else emptyList()), tags.distinctBy { it.name }, notes, files, news(r, h.related, was.related))
            if (next != was) { /* a work that has only just come in is said as added, not as brought up to date too */ if (id !in fresh) { moved++; movedIds += id }; if (next.isEmpty) about.remove(id) else about[id] = next }
            if (f.isNotEmpty() || t.isNotEmpty() || hn.isNotEmpty() || hp.isNotEmpty() || r.isNotEmpty() || hk in hw)
                hw[hk] = if (from.whole) Heard(f, t, hn, hp, r) else Heard((h.folders + f).distinct(), (h.tags + t).distinct(), hn, hp, (h.related + r).distinct())
        }
        // notes standing alone: one that is news comes in, one changed there and left alone here is brought up to date,
        // one deleted here stays deleted, and one gone there goes here while nobody changed it
        val loose = ArrayList(a.loose); val hl = LinkedHashMap(heard.loose); var notes = 0
        for (l in from.loose) {
            val n = l.note; val k = n.from; val mark = mark(n.text); val i = if (k.isEmpty()) -1 else loose.indexOfFirst { it.note.from == k }
            val f = l.folders.mapNotNull { own[it]?.ifEmpty { null } }.distinct()
            if (i >= 0) { if (mark != hl[k] && mark(loose[i].note.text) == hl[k]) { loose[i] = loose[i].copy(note = loose[i].note.copy(text = n.text, html = n.html, changed = n.changed)); notes++ } }
            else if ((k !in hl || again) && loose.none { it.note.text == n.text }) { loose += Loose(n.copy(id = newId("n-") { x -> loose.any { it.note.id == x } }, changed = n.changed.ifEmpty { now }), f, l.tags); notes++ }
            if (k.isNotEmpty()) hl[k] = mark
        }
        if (from.looseWhole) { val there = from.loose.map { it.note.from }.toSet(); loose.removeAll { val k = it.note.from; k in hl && k !in there && mark(it.note.text) == hl[k] }; hl.keys.retainAll { it in there } }
        if (loose != a.loose) a = a.copy(loose = loose)
        // preprints that are one work with their article there are one here too, unless the person said here that they are two
        if (from.versions.isNotEmpty() || from.apart.isNotEmpty()) {
            val v = LinkedHashMap(a.versions); var apart = a.apart
            for (p in from.apart) p.split('\t').mapNotNull { ours[it] }.takeIf { it.size == 2 }?.let { (x, y) -> if (v[x]?.of != y && v[y]?.of != x) apart = apart + Version.apart(x, y) }
            for ((k, x) in from.versions) { val pre = ours[k] ?: continue; val pub = ours[x.of] ?: continue
                if (pre == pub || pre in v || Version.apart(pre, pub) in apart) continue
                v[pre] = x.copy(of = pub, gaveFolders = x.gaveFolders.mapNotNull { own[it]?.ifEmpty { null } }) }
            if (v != a.versions || apart != a.apart) a = a.copy(versions = v, apart = apart)
        }
        // (the deepest first, so a folder deleted there with the folders inside it goes whole)
        for ((k, g) in goneThere.entries.sortedByDescending { a.path(it.value.id).size }) { hf.remove(k); val f = a.folder(g.id) ?: continue
            if (a.inside(g.id).isEmpty() && about.values.none { g.id in it.folders } && a.loose.none { g.id in it.folders }) { a = a.copy(folders = a.folders.filter { it.id != g.id }); goneFolders++; details += "Folder no longer in Zotero, gone here too: “${f.name}”" }
            else { keptFolders++; details += "Folder no longer in Zotero, kept here because it is not empty: “${f.name}”" } }
        if (!first) for (x in madeNames.take(200)) details += "Folder added: “$x”"
        return Placing(a.copy(about = if (about == a.about) a.about else about, colours = if (from.colours.keys.all { it in a.colours }) a.colours else a.colours + from.colours.filterKeys { it !in a.colours }), made, moved,
            if (hw == heard.works && hf == heard.folders && hl == heard.loose) heard else AllHeard(hw, hf, hl, heard.said, heard.mine, heard.read), notes, movedIds, renamed, reparented, goneFolders, keptFolders, details)
    }
    private fun mark(text: String): String = Platform.sha256(text).take(6).joinToString("") { ((it.toInt() and 0xff) + 0x100).toString(16).substring(1) }
    private fun writeHeard() {
        dir.mkdirs()
        save(heardFile, Json.write(linkedMapOf("read" to heard.wasRead, "said" to heard.said, "mine" to heard.mine.toList(), "notes" to heard.loose, "folders" to heard.folders.mapValues { (_, f) -> linkedMapOf("id" to f.id, "name" to f.name, "in" to f.parent) }, "works" to heard.works.mapValues { (_, h) -> LinkedHashMap<String, Any?>().also { o ->
            if (h.folders.isNotEmpty()) o["folders"] = h.folders; if (h.tags.isNotEmpty()) o["tags"] = h.tags; if (h.notes.isNotEmpty()) o["notes"] = h.notes; if (h.files.isNotEmpty()) o["files"] = h.files; if (h.related.isNotEmpty()) o["related"] = h.related } })))
    }

    /** An id that is an address, of Zotero's or of ours: it names one work for good, where a citation key from a file does not. */
    private fun address(id: String) = id.startsWith("eureferences/") || "://" in id
    /** An entry as a file gave it, without what only names it here. */
    private fun entry(csl: Map<String, Any?>) = Json.line(csl - "id" - "custom" - "citation-key")
    /** What a file called a work when it came, in six letters: by it the same file brought in again knows the work it gave, whatever was changed here since. */
    private fun cameMark(w: Work) = mark(Names.fold(w.title))
    private fun came(i: Item) = Json.text(Json.obj(Json.obj(i.csl["custom"])?.get(OURS))?.get("came"))
    /**
     * Whether [o], which stands here under the key [w] comes with, is plainly the work [w]: what the file called it then, the
     * same DOI, or the same title (a typing mistake put right, a subtitle added) by the same first name. Two works that only
     * share a key (smith2020 in two people's files) are not.
     */
    private fun like(o: Item, w: Work): Boolean {
        val came = came(o)
        if (came.isNotEmpty() && came == cameMark(w)) return true
        if (o.work.doi.isNotEmpty() && w.doi.isNotEmpty()) return normalDoi(o.work.doi) == normalDoi(w.doi)
        // changed here, before what a file called a work was kept with it: it is taken for the work it was
        if (o.edited && came.isEmpty()) return true
        val fa = o.work.authors.firstOrNull()?.family; val fb = w.authors.firstOrNull()?.family
        val who = fa == null || fb == null || Names.sameFamily(fa, fb)
        val a = Names.fold(o.work.title); val b = Names.fold(w.title)
        if (a.isEmpty() || b.isEmpty()) return a == b && who && (o.work.year == null || w.year == null || o.work.year == w.year)
        if (!who) return false
        if (a == b || Names.titleSimilarity(o.work.title, w.title) >= 0.8) return true
        val (small, big) = if (a.length <= b.length) a to b else b to a
        if (small.length >= 12 && big.startsWith(small)) return true
        // a title put right (a letter, a word's ending): nearly every letter is where it was
        return small.length >= 12 && big.length <= 400 && edits(small, big, big.length / 10) <= big.length / 10
    }
    /** How many letters must change to make [a] into [b], counted up to [most] (more than that: most + 1). */
    private fun edits(a: String, b: String, most: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > most) return most + 1
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) { val next = IntArray(b.length + 1); next[0] = i; var least = i
            for (j in 1..b.length) { next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1); if (next[j] < least) least = next[j] }
            if (least > most) return most + 1; row = next }
        return row[b.length]
    }

    private fun custom(raw: Map<String, Any?>, added: String, edited: Boolean, came: String = ""): Map<String, Any?> {
        val old = Json.obj(raw["custom"])?.let { LiveField.strings(it) } ?: emptyMap()
        // what Zotero says of it stays with it: the day it was added there (the earlier day stands), the day it was changed there, its address in Zotero
        val theirs = Json.obj(old[OURS]); val day = Json.text(theirs?.get("added")).takeIf { it.isNotEmpty() && (added.isEmpty() || it < added) } ?: added
        return old + (OURS to (linkedMapOf<String, Any?>("added" to day).also { if (edited) it["edited"] = true; (came.ifEmpty { Json.text(theirs?.get("came")) }).let { c -> if (c.isNotEmpty()) it["came"] = c }; for (k in ThreeWay.MARKS) theirs?.get(k)?.let { v -> it[k] = v } }))
    }

    /**
     * Works that are Zotero's (their id is an address there, or they were known for one of Zotero's) and that Zotero's
     * folder did not have at the last reading: deleted there, or put in its trash. They stay here until the person
     * deletes them. Empty while Zotero's folder was never read.
     */
    fun goneFromZotero(): List<Item> = if (!heard.wasRead) emptyList() else items.values.filter { it.id !in heard.said && it.id !in heard.mine && ZoteroKnown.address(it) != null }
    /** [ids], gone from Zotero, are the person's own from now on: they stay as they are and are no longer listed as gone. Should Zotero have one again, it is Zotero's again. */
    fun keepAsMine(ids: Set<String>) { val m = heard.mine + ids.filter { it in items }; if (m != heard.mine) change(heard = AllHeard(heard.works, heard.folders, heard.loose, heard.said, m, heard.read)) }
    /** [keepAsMine] taken back: they are listed as no longer in Zotero again. */
    fun unkeepMine(ids: Set<String>) { val m = heard.mine - ids; if (m != heard.mine) change(heard = AllHeard(heard.works, heard.folders, heard.loose, heard.said, m, heard.read)) }
    /** Works that were Zotero's and are kept as the person's own ([keepAsMine]). */
    fun keptAsMine(): Set<String> = heard.mine
    /**
     * How many works here are of each of Zotero's libraries, the person's own first, then each group by its folder's name,
     * then those that are not Zotero's at all: what "All works" adds up to, to hold against Zotero's own figures.
     */
    fun zoteroHere(): List<Pair<String, Int>> {
        if (!heard.wasRead) return emptyList()
        var mine = 0; var other = 0; val groups = LinkedHashMap<String, Int>()
        for (i in items.values) { val a = ZoteroKnown.address(i)?.takeIf { i.id in heard.said }
            when { a == null -> other++; "/groups/" in a -> a.substringAfter("/groups/").substringBefore('/').let { groups[it] = (groups[it] ?: 0) + 1 }; else -> mine++ } }
        return listOf("My Library" to mine) + groups.map { (g, n) -> ("Group library “" + (heard.folders["zotero/group-$g"]?.let { f -> arranged.folder(f.id)?.name ?: f.name } ?: g) + "”") to n } + (if (other > 0) listOf("Not in Zotero" to other) else emptyList())
    }
    /** The folders that are a group library of Zotero's (each stands for one whole library there), by their id here. */
    fun groupFolders(): Set<String> = heard.folders.entries.filter { it.key.startsWith("zotero/group-") }.mapTo(HashSet()) { it.value.id }
    /** Works Zotero's folder did not have at the last reading, whatever they came from: typed here, from a file, or gone there. Empty while it was never read. */
    fun notInZotero(): List<Item> = if (!heard.wasRead) emptyList() else items.values.filter { it.id !in heard.said }
    /** Whether anything here is Zotero's: its folder was read, or a work stands under an address of Zotero's (an older bringing in). */
    /** How many works here Zotero's folder had at the last reading: what a new reading that holds next to nothing is held against before anything is changed. */
    fun zoteroHad(): Int = items.values.count { it.id in heard.said && ZoteroKnown.address(it) != null }
    fun hasZoteroWorks(): Boolean = heard.wasRead || items.values.any { ZoteroKnown.address(it) != null }
    /** Whether Zotero's own folder was ever read into this library. */
    val zoteroRead: Boolean get() = heard.wasRead

    // ── one work, or several ─────────────────────────────────────────────

    /** A work the person typed ([id] null), or changed. What the form does not show of it stays as it was. */
    fun keep(id: String?, work: Work, now: String): Item = keepCsl(id, id?.let { items[it] }?.let { CslJson.changed(it.csl, work) } ?: (CslJson.item(work) - "citation-key"), now)

    /** What the last [keepCsl] (and so [keep]) did, to hand to [undo]: a field changed by hand can be taken back like anything else. */
    var keptChange: Change? = null; private set

    /** The same for a whole CSL item, every field of it. [about] is how a new one is arranged from the start. */
    fun keepCsl(id: String?, csl: Map<String, Any?>, now: String, about: About = About()): Item {
        val old = id?.let { items[it] }; val work = CslJson.sourced(listOf(csl)).first().first
        val at = old?.id ?: generateSequence(0) { it + 1 }.map { "eureferences/" + ZoteroAddress.made(work.copy(key = "")) + if (it == 0) "" else "-$it" }.first { it !in items && it !in bin }
        val item = Item(csl + ("id" to at) + ("custom" to custom(csl, old?.added ?: now, old != null)))
        keptChange = change(LinkedHashMap(items).also { it[at] = item }, if (about.isEmpty) arranged else arranged.with(at, about), removed = removed - at)
        return item
    }

    /** Puts works in the bin, with their folders, tags and notes; [undo] with what this returns, or [restore], brings them back. */
    fun remove(ids: Collection<String>, now: String = ""): Change {
        val gone = ids.filter { it in items }; if (gone.isEmpty()) return Change(state(), state())
        val bin = LinkedHashMap(bin); for (i in gone) { bin.remove(i); bin[i] = Binned(items.getValue(i), now, arranged.of(i)) }
        val set = gone.toSet()
        return change(LinkedHashMap(items).also { m -> set.forEach { m.remove(it) } }, arranged.copy(about = arranged.about - set), bin, removed + set)
    }
    fun putBack(c: Change) { undo(c) }

    /** Out of the bin and back where they stood; a folder that is gone since is left out. */
    fun restore(ids: Collection<String>): Change {
        val back = ids.mapNotNull { bin[it] }; val there = arranged.folders.map { it.id }.toSet(); val set = back.map { it.item.id }.toSet()
        var a = arranged.copy(same = arranged.same - set)
        for (b in back) b.about.copy(folders = b.about.folders.filter { it in there }).let { if (!it.isEmpty) a = a.with(b.item.id, it) }
        return change(LinkedHashMap(items).also { m -> for (b in back) m[b.item.id] = b.item }, a, bin - set, removed - set)
    }
    /** Out of the bin for good ([ids] null: all of it). They stay out when their library is brought in again. */
    fun empty(ids: Collection<String>? = null): Change = change(bin = if (ids == null) emptyMap() else bin - ids.toSet())

    /** [others] become one with [into]: what only they know goes to it, they go to the bin, and what comes in under their names finds it. */
    fun merge(into: String, others: Collection<String>, now: String = ""): Change {
        val keep = items[into] ?: return Change(state(), state()); val gone = others.filter { it != into && it in items }; if (gone.isEmpty()) return Change(state(), state())
        fun placed(i: String) = items.getValue(i).let { Placed(it.csl, it.work, arranged.of(i)) }
        val (csl, about) = Doubles.merged(placed(into), gone.map(::placed))
        val set = gone.toSet(); val bin = LinkedHashMap(bin); for (i in gone) { bin.remove(i); bin[i] = Binned(items.getValue(i), now, arranged.of(i)) }
        val item = Item(csl + ("custom" to custom(csl, gone.map { items.getValue(it).added }.plus(keep.added).filter { it.isNotEmpty() }.minOrNull() ?: "", true)))
        val related = arranged.about.mapValues { (k, a) -> if (a.related.none { it in set }) a else a.copy(related = a.related.map { if (it in set) into else it }.distinct().filter { it != k }) }
        return change(LinkedHashMap(items).also { m -> m[into] = item; set.forEach { m.remove(it) } }, arranged.copy(about = related - set, same = arranged.same.mapValues { if (it.value in set) into else it.value } + gone.associateWith { into },
            // a preprint or an article that was one of the doubles is the work that stays
            versions = if (arranged.versions.none { it.key in set || it.value.of in set }) arranged.versions else LinkedHashMap<String, Version>().also { m -> for ((k, v) in arranged.versions) { val pre = if (k in set) into else k; val pub = if (v.of in set) into else v.of; if (pre != pub && pre !in m) m[pre] = v.copy(of = pub) } }).with(into, about), bin, removed)
    }

    // ── a preprint and its published version, as one work ────────────────

    /** A preprint kept inside its published version: both are works of the library still. */
    class Versions(val preprint: Item, val published: Item, val version: Version)

    /** Every preprint that is one work with its published version, where both are in the library now. */
    fun versions(): List<Versions> = arranged.versions.mapNotNull { (k, v) -> val pre = items[k] ?: return@mapNotNull null; val pub = items[v.of] ?: return@mapNotNull null; if (pre === pub) null else Versions(pre, pub, v) }
    /** The published version [preprint] is kept inside, when it is. */
    fun publishedOf(preprint: String): Versions? = arranged.versions[preprint]?.let { v -> val pre = items[preprint]; val pub = items[v.of]; if (pre == null || pub == null) null else Versions(pre, pub, v) }
    fun preprintsOf(published: String): List<Versions> = versions().filter { it.published.id == published }

    /** As search and a list read the works: each with what is arranged about it. */
    fun placed(): List<Placed> = items.values.map { Placed(it.csl, it.work, arranged.of(it.id)) }

    /**
     * Preprints with what looks like, or is, their published version, among works that are not one yet and were not said
     * to be two. [VersionPair.sure] ones are stated by the works themselves; the rest are guesses by rule, to be asked.
     */
    fun versionPairs(): List<VersionPair> = Preprints.pairs(placed()) { pre, pub -> pre in arranged.versions || pub in arranged.versions || Version.apart(pre, pub) in arranged.apart }

    /**
     * [preprint] and [published] become one work: the published one is what a list shows and a document is told to cite,
     * the preprint is kept whole inside it with its own numbers, date, notes and files. The published work takes the
     * folders and tags only the preprint had. Nothing is deleted and nothing is changed in either item; [undo] with what
     * this returns, or [split], makes them two again. [how]: [Version.how].
     */
    fun linkVersions(preprint: String, published: String, how: String, now: String = ""): Change {
        if (preprint == published || preprint !in items || published !in items || arranged.versions[preprint]?.of == published) return change()
        // an article is never kept inside its own preprint, and a preprint inside one work only
        if (arranged.versions[published]?.of == preprint) return change()
        val a = arranged.of(preprint); val b = arranged.of(published)
        val folders = a.folders.filter { it !in b.folders }; val tags = a.tags.filter { !b.tagged(it.name) }
        val v = Version(published, how, now, gaveFolders = folders, gaveTags = tags.map { it.name })
        return change(arranged = arranged.copy(versions = arranged.versions - preprint + (preprint to v), apart = arranged.apart - Version.apart(preprint, published)).with(published, b.copy(folders = b.folders + folders, tags = b.tags + tags)))
    }

    /** Every pair the works themselves state, made one at once: shown and undoable like any change, never a guess. */
    fun linkStated(now: String = ""): Pair<List<VersionPair>, Change> {
        val sure = versionPairs().filter { it.sure }; if (sure.isEmpty()) return sure to change()
        val before = state(); held = null; quiet = true
        try { for (p in sure) linkVersions(p.preprint.id, p.published.id, "data", now) } finally { quiet = false }
        val after = state(); items = before.items; arranged = before.arrangement; bin = before.bin; removed = before.removed
        return sure to change(after.items, after.arrangement, after.bin, after.removed)
    }

    /**
     * Two works again, exactly: the folders and tags the published work got from the preprint are taken off it (where
     * the preprint still has them and the person did not put them there too), and the pair is not made one again by
     * itself nor proposed ([Arrangement.apart]); linking them by hand still works.
     */
    fun split(preprint: String): Change {
        val v = arranged.versions[preprint] ?: return change()
        val b = arranged.of(v.of)
        val back = b.copy(folders = b.folders.filter { it !in v.gaveFolders }, tags = b.tags.filter { it.name !in v.gaveTags })
        return change(arranged = arranged.copy(versions = arranged.versions - preprint, apart = arranged.apart + Version.apart(preprint, v.of)).with(v.of, back))
    }

    /** The person said [a] and [b] are two works: the pair is never proposed again. */
    fun notVersions(a: String, b: String): Change = if (arranged.versions[a]?.of == b) split(a) else if (arranged.versions[b]?.of == a) split(b) else change(arranged = arranged.copy(apart = arranged.apart + Version.apart(a, b)))

    /** For this one work: cite the preprint on purpose ([preprint] true), or the published version again. */
    fun citePreprint(preprint: String, cite: Boolean): Change {
        val v = arranged.versions[preprint] ?: return change(); if (v.citePreprint == cite) return change()
        held = null
        return change(arranged = arranged.copy(versions = arranged.versions + (preprint to v.copy(citePreprint = cite))))
    }

    /** Several groups merged as one change: each pair is the work that stays and those that go into it. */
    fun mergeAll(groups: List<Pair<String, List<String>>>, now: String = ""): Change {
        val before = state(); var after = before
        // the files are written once, after the last
        held = null; quiet = true
        try { for ((into, others) in groups) after = merge(into, others, now).let { if (it.nothing) after else it.after } } finally { quiet = false }
        if (after === before) return Change(before, before)
        items = before.items; arranged = before.arrangement; bin = before.bin; removed = before.removed
        return change(after.items, after.arrangement, after.bin, after.removed)
    }
    private var quiet = false

    // ── taking it elsewhere ──────────────────────────────────────────────

    /**
     * The library, or [ids] of it, as a file another program reads; by [name]: .bib is BibTeX, anything else CSL-JSON,
     * without our own marks. [arranged]: with folders, tags, notes and files too, for eureferences elsewhere ([Carried]).
     */
    fun export(name: String, ids: Collection<String>? = null, arranged: Boolean = false): String {
        val some = if (ids == null) items.values.toList() else ids.mapNotNull { items[it] }
        if (name.lowercase().let { it.endsWith(".bib") || it.endsWith(".bibtex") }) return BibTex.write(some.map { if (it.work.key == it.id) it.work.copy(key = "") else it.work })
        val plain = some.map { i -> (Json.obj(i.csl["custom"])?.let { LiveField.strings(it) - OURS } ?: emptyMap()).let { c -> if (c.isEmpty()) i.csl - "custom" else i.csl + ("custom" to c) } }
        return Json.write(if (arranged) Carried.write(plain, if (ids == null) this.arranged else this.arranged.copy(loose = emptyList()), added = { items[it]?.added.orEmpty() }) { marks.of(it) } else plain)
    }

    /** The library, or [ids] of it, in the form [how] names. */
    fun export(how: Out, ids: Collection<String>? = null): String {
        val json = export("x.json", ids, arranged = how == Out.EVERYTHING); if (how == Out.EVERYTHING) return json
        val items = CslJson.items(json).mapNotNull { Json.obj(it) }.map { LiveField.strings(it) }
        // the works alone, with their tags where CSL has a place for them
        if (how == Out.CSL) return Json.write(items.map { Carried.withKeywords(it, arranged.of(Json.text(it["id"])).tags) })
        // only the folders that hold something of it, and those they stand in
        val a = if (ids == null) arranged else { val set = ids.toSet(); val used = arranged.about.filterKeys { it in set }.values.flatMap { it.folders }.toSet(); val keep = HashSet<String>(); for (f in used) { var x = arranged.folder(f); while (x != null && keep.add(x.id)) x = arranged.folder(x.parent) }; arranged.copy(folders = arranged.folders.filter { it.id in keep }) }
        return when (how) { Out.RDF -> ZoteroRdf.write(items, a); Out.RIS -> RisFull.write(items, a); Out.BIBTEX -> BibLatex.write(items, a, old = true); else -> BibLatex.write(items, a) }
    }

    /** A file that set out to be [kind] and cannot be read as that: [why], with the line where one can be named. */
    class Unread(val kind: String, val why: String) : Json.Bad("it does not read as $kind ($why)")

    companion object {
        private const val OURS = Carried.OURS

        /**
         * What a file, or text the person pasted, holds, as items for [bringIn]: CSL-JSON whole as it is, BibTeX, RIS, and
         * else each line read as one entry of a reference list ("Okafor, J. A. (2019). Tidal memory…").
         * [name] may be empty. Throws [Json.Bad] for JSON that is broken; an empty list when nothing was found.
         */
        fun itemsOf(name: String, text: String): List<Map<String, Any?>> = gathered(name, text).works.map { it.csl }

        /** The same with the folders, tags, notes and files the file carries. [beside]: the folder the file stands in, which the paths in a Zotero export start from. */
        fun gathered(name: String, text: String, beside: String = ""): Gathered {
            val start = text.removePrefix("\uFEFF").trimStart()
            val lower = name.lowercase()
            // (each kind of file says what it is when it cannot be read: an RDF export is never told it "does not read as JSON")
            fun <T> kind(what: String, read: () -> T): T = try { read() } catch (e: XmlTree.Bad) { throw Unread(what, e.message ?: "it is not XML") } catch (e: Unread) { throw e } catch (e: Json.Bad) { throw Unread(what, e.message ?: "it cannot be read") }
            if (lower.endsWith(".rdf") || (start.startsWith("<") && "<rdf:RDF" in start.take(3000))) return kind("a Zotero RDF export") { ZoteroRdf.read(text, beside) }
            if (lower.endsWith(".xml") || EndNote.looksXml(start)) return kind("an EndNote XML export") { EndNote.xml(text) }
            if (lower.endsWith(".json") || (start.startsWith("[") && start.endsWithJson()) || start.startsWith("{")) return kind("JSON") { json(text) }
            if (lower.endsWith(".bib") || lower.endsWith(".bibtex") || Regex("""(?m)^\s*@\w+\s*[{(]""").containsMatchIn(text)) return BibTex.gathered(text, beside)
            if (lower.endsWith(".enw") || EndNote.looksTagged(text)) return EndNote.tagged(text)
            if (lower.endsWith(".nbib") || Medline.looks(text)) return Medline.read(text)
            val works = when {
                lower.endsWith(".ris") || Regex("""(?m)^TY\s\s?-""").containsMatchIn(text) -> return Ris.gathered(text)
                else -> start.lines().map { it.trim() }.filter { it.length > 20 }.map { RefList.parse(it).work }
            }
            val read = works.filter { it.title.isNotEmpty() && (it.authors.isNotEmpty() || it.year != null) }; val not = works.size - read.size
            // a work that came without a key gets its name from what it is, never from its place in the file
            return Gathered(read.map { w -> Gathered.One(CslJson.item(w).let { if (w.key.isEmpty()) it - "id" else it }) },
                left = if (not == 0 || read.isEmpty()) emptyList() else listOf(if (not == 1) "1 line was not recognised as a reference (a reference has a name or a year, and a title) and was left out." else "$not lines were not recognised as references (a reference has a name or a year, and a title) and were left out."),
                unread = if (read.isEmpty()) 0 else not, guessed = true)
        }

        /**
         * CSL-JSON, as other programs really write it. A name or a date given as plain words is read ([CslLoose]); what is in the
         * list and is no work is called that and left out; and a file that is cut off or broken somewhere gives the whole
         * entries before that place, with the line where the reading stopped.
         */
        private fun json(text: String): Gathered {
            var cut: String? = null
            val all: List<*> = try { CslJson.items(text) } catch (e: Json.Bad) {
                val (whole, bad) = Json.listBefore(text) ?: throw e
                if (whole.none { Json.obj(it) != null }) throw e
                cut = "The file cannot be read from ${bad.message?.substringBefore(':') ?: "some line"} on (${bad.message?.substringAfter(": ")}): it may be cut off there. ${if (whole.size == 1) "The 1 whole entry" else "The ${whole.size} whole entries"} before that ${if (whole.size == 1) "was" else "were"} read; what comes after was not."
                whole
            }
            val objects = all.mapNotNull { Json.obj(it) }.map { LiveField.strings(it) }; val not = all.size - objects.size
            val works = objects.filter(CslLoose::isWork).map(CslLoose::normal); val empty = objects.size - works.size
            val said = ArrayList<String>()
            if (not > 0) said += if (not == 1) "1 entry of the list is not a work (a work stands in { }): it could not be read." else "$not entries of the list are not works (a work stands in { }): they could not be read."
            if (empty > 0) said += if (empty == 1) "1 entry has neither a title nor an author: it is not a work, and was left out." else "$empty entries have neither a title nor an author: they are not works, and were left out."
            val odd = works.count { it["title"].let { t -> t != null && t !is String } }
            if (odd > 0) said += if (odd == 1) "1 work's title is not written as text (a number, or a list): it was taken as it reads." else "$odd works' titles are not written as text (a number, or a list): they were taken as they read."
            cut?.let { said += it }
            val g = Carried.read(works)
            return if (said.isEmpty()) g else g.with(said, not + empty + if (cut != null) 1 else 0)
        }
        /**
         * Why [gathered] found no work in a file or in pasted text, in a sentence for the person; null where there is nothing more to
         * say than that. It reads nothing in: it only looks at what kind of file this set out to be and where that stops.
         */
        fun whyNothing(name: String, text: String): String? {
            val start = text.removePrefix("\uFEFF").trimStart(); val lower = name.lowercase(); val what = if (name.isEmpty()) "This" else "“$name”"
            fun line(at: Int) = text.take(at.coerceIn(0, text.length)).count { it == '\n' } + 1
            if (start.isEmpty()) return if (name.isEmpty()) null else "$what is empty."
            if (lower.endsWith(".json") || start.startsWith("{") || (start.startsWith("[") && '{' in start)) return "$what reads as JSON but not as a library: a library is a list of works, each with a type and a title (CSL-JSON)."
            if (lower.endsWith(".bib") || lower.endsWith(".bibtex") || Regex("""(?m)^\s*@\w+\s*[{(]""").containsMatchIn(text)) {
                val first = Regex("""@\w+\s*[{(]""").find(text) ?: return "$what does not read as BibTeX: no entry was found (an entry begins with @article{, @book{ and the like)."
                // each entry must close the brace it opens: the first that does not is where the reading stopped
                var i = first.range.first
                while (i >= 0) { val open = text.indexOfAny(charArrayOf('{', '('), i); if (open < 0) break
                    var depth = 0; var j = open; var closed = false
                    while (j < text.length) { val ch = text[j]; if (ch == '{' || (ch == '(' && j == open)) depth++ else if (ch == '}' || (ch == ')' && depth == 1 && text[open] == '(')) { depth--; if (depth == 0) { closed = true; break } }; j++ }
                    if (!closed) return "$what does not read as BibTeX: the entry that begins at line ${line(i)} is never closed (the file stops at line ${line(text.length)})."
                    i = Regex("""@\w+\s*[{(]""").find(text, j)?.range?.first ?: -1 }
                return "$what reads as BibTeX, but no entry in it has a title."
            }
            if (lower.endsWith(".ris")) return "$what does not read as RIS: no line begins with “TY  -”."
            if (lower.endsWith(".enw")) return "$what does not read as an EndNote export: no line begins a work with “%0”."
            if (lower.endsWith(".nbib")) return "$what does not read as a PubMed export: no line begins a work with “PMID-”."
            if (lower.endsWith(".xml") || EndNote.looksXml(start)) return "$what does not read as an EndNote XML export: no work was found in it."
            if (lower.endsWith(".rdf") || start.startsWith("<")) return "$what does not read as a Zotero RDF export: no work was found in it."
            return "No reference was recognised in ${if (name.isEmpty()) "it" else what}: a list of references is read one to a line, each with a name or a year and a title."
        }
        // "[1] Okafor, …" is a numbered list, not JSON
        private fun String.endsWithJson() = trimEnd().endsWith("]") && '{' in this
    }
}

/** The kinds of file a library is written as. */
enum class Out(val label: String, val ending: String, val about: String) {
    EVERYTHING("eureferences, everything", "json", "With folders, tags, notes and links to files, for eureferences on another device. Other programs read the works in it."),
    RDF("Zotero, with folders", "rdf", "Zotero RDF: Zotero brings it in with its folders, tags and notes."),
    CSL("CSL JSON", "json", "The works alone, with tags as keywords, for Zotero, Pandoc and others."),
    BIBLATEX("BibLaTeX", "bib", "For LaTeX with biber, with tags as keywords."),
    BIBTEX("BibTeX", "bib", "For older LaTeX and older programs."),
    RIS("RIS", "ris", "For EndNote, Mendeley and databases."),
}

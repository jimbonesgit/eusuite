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
 * - `brought.json`: what Zotero last said of each folder and work, apart from what files said. Only what changed
 *   THERE since is changed here, and each can take back only what it said itself (docs/EUREFERENCES.md "What a work is").
 * - `said.json`: each work as Zotero gave it last; `came.json`: what files said of each work, field by field.
 *
 * Every change is a [Change] that [undo] takes back, also after others came in between. Not safe for two threads at once: a
 * host calls it from one place. [save] writes a file whole or not at all (hosts pass eu-common's SafeFile, this module
 * has no dependencies).
 */
class Shelf(private val dir: File, /** Writes a file that may be long, as it is made, whole or not at all; where a host has none, it goes through [save] as one text. */ private val long: ((File, (Appendable) -> Unit) -> Unit)? = null, private val save: (File, String) -> Unit) {
    private fun saveLong(f: File, write: (Appendable) -> Unit) { val l = long; if (l != null) l(f, write) else save(f, StringBuilder().also(write).toString()) }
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

    /**
     * What ZOTERO said last of one work, by the address it says it under. [gaveFolders], [gaveRelated]: those of them that its saying
     * put here, where they were not before: only these can go again when it no longer says them.
     */
    private data class Heard(val folders: List<String> = emptyList(), val tags: List<String> = emptyList(), val notes: Map<String, String> = emptyMap(), val files: Map<String, String> = emptyMap(), val related: List<String> = emptyList(), val gaveFolders: Set<String> = emptySet(), val gaveRelated: Set<String> = emptySet())
    /** What a file said last of a work under one [key], field by field, and the entries themselves it came in ([marks], in twelve letters each). */
    private data class Said(val key: String, val csl: Map<String, Any?>, val marks: List<String>)
    /**
     * What FILES said of one work of ours, whatever file it was: apart from what Zotero says, always, so that Zotero can never take
     * back what came in a file. [zotero]: what Zotero had said of it, where a file of our own told ([ThreeWay.told]).
     */
    private data class FromFiles(val said: List<Said> = emptyList(), val folders: Set<String> = emptySet(), val tags: Set<String> = emptySet(), val notes: Map<String, String> = emptyMap(), val files: Map<String, String> = emptyMap(), val related: Set<String> = emptySet(), val zotero: Map<String, Any?>? = null,
        /** The fields the person took from a file by answering its question ([answer]): theirs from then on, though they read as the file says. */ val took: Set<String> = emptySet())
    private data class HeardFolder(val id: String, val name: String, val parent: String)

    /** Everything as it stood at one moment. */
    class State internal constructor(internal val items: Map<String, Item>, val arrangement: Arrangement, internal val bin: Map<String, Binned>, internal val removed: Set<String>, heard: Any) { internal val heard: Any = heard }
    /** What one act did; [undo] takes back just that. */
    class Change internal constructor(internal val before: State, internal val after: State) { val nothing: Boolean get() = before === after }

    /**
     * WHAT A FILE RAISED AND ONLY THE PERSON CAN SAY, kept until they do (`brought.json`): an entry that stands here as the work
     * [new] and may be [old]; or, [new] empty, fields of [old] the file [says] otherwise. [maybe]: it was only alike and is
     * shown among the works that may be the same; else it came under the very key of [old].
     */
    internal data class Question(val old: String, val new: String = "", val says: Map<String, Any?> = emptyMap(), val maybe: Boolean = false)
    /** A [Question] as it is shown: the work it is about, and what the file says beside what stands, line by line. */
    class Correction internal constructor(val old: String, val new: String, val title: String, val lines: List<String>, internal val question: Question) { /** The same question asked again is the same one. */ val name: String get() = "$old|$new|" + question.says.keys.joinToString(",") }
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
        /** Of [added]: works that may be one that is here, and are not certainly it: kept apart, and shown in Duplicates. */
        var maybe: Int = 0
        /** Of [added]: entries that may be works here put right in the file since; both are kept until the person says ([Shelf.putRight]). */
        var asks: List<Correction> = emptyList()
        /** Of [asks]: those that [maybe] does not count, too unlike for Duplicates. */
        var reworded: Int = 0
        /** Of [added]: items of Zotero's that an earlier version had left out as "the same" as another work. */
        var missed: Int = 0
        /** Whether this reading found anything at all that is different from the last: a change here, or a work that left or came back there. */
        val news: Boolean get() = change != null || added > 0 || worksGone > 0 || worksBack > 0
        fun words(): String {
            fun n(k: Int, one: String, many: String) = if (k == 0) null else "$k ${if (k == 1) one else many}"
            val parts = listOfNotNull(
                n(added, "work added", "works added"), n(missed, "of them left out by an earlier version", "of them left out by an earlier version"), n(maybe, "of them kept apart because it may be a work you have (see Duplicates)", "of them kept apart because they may be works you have (see Duplicates)"), n(reworded, "of them may be a work you have, put right in the file since", "of them may be works you have, put right in the file since"), n(adopted, "work you already had recognised as Zotero's", "works you already had recognised as Zotero's"), n(folders, "folder added", "folders added"),
                n(foldersRenamed, "folder renamed", "folders renamed"), n(foldersMoved, "folder moved", "folders moved"), n(foldersGone, "folder no longer in Zotero, gone here too", "folders no longer in Zotero, gone here too"),
                n(foldersKept, "folder no longer in Zotero, kept here because it is not empty", "folders no longer in Zotero, kept here because they are not empty"),
                n(worksGone, "work no longer in Zotero", "works no longer in Zotero"), n(worksBack, "work back in Zotero", "works back in Zotero"), n(notes, "note of its own brought in", "notes of their own brought in"), n(updated, "updated", "updated"),  n(same, "already here, unchanged", "already here, unchanged"),
                n(rearranged, "work's folders, tags, notes or files brought up to date", "works' folders, tags, notes or files brought up to date"),
                n(keptYours, "kept as you have it here", "kept as you have them here"), n(beside, "of them kept beside another work that has the same citation key", "of them kept beside other works that have the same citation keys"), n(twice, "appeared more than once in the file", "appeared more than once in the file"), n(alreadyHere, "the same as a work you have", "the same as works you have"),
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
    private val arrangementFile = File(dir, "arrangement.json"); private val binFile = File(dir, "bin.json"); private val heardFile = File(dir, "brought.json"); private val cameFile = File(dir, "came.json"); private var cameKept: Any? = null; private val saidFile = File(dir, "said.json"); private var saidKept: Any? = null
    private var items: Map<String, Item> = emptyMap(); private var arranged = Arrangement(); private var bin: Map<String, Binned> = emptyMap(); private var removed: Set<String> = emptySet()
    private data class AllHeard(val works: Map<String, Heard> = emptyMap(), val folders: Map<String, HeardFolder> = emptyMap(), /** Zotero's notes standing alone: what each said, by Zotero's name for it. */ val loose: Map<String, String> = emptyMap(),
        /** Each work as Zotero's folder gave it at the last reading, by its id here: what a later reading is held against, field by field ([ThreeWay]). */ val said: Map<String, Map<String, Any?>> = emptyMap(),
        /** Works that were Zotero's, are no longer there, and that the person keeps as their own: no longer listed as gone. */ val mine: Set<String> = emptySet(),
        /** Whether Zotero's own folder was ever read whole: a reading that found no work at all is still a reading (everything that was Zotero's is then no longer there). */ val read: Boolean = false,
        /** What files said, by the work here ([Came]). */ val came: Came = Came(emptyMap()), /** The same of notes standing alone. */ val looseFiles: Map<String, String> = emptyMap(),
        /** Zotero was last read by a version that joined its items with one another. */ val old: Boolean = false,
        /** What a file raised and nobody has answered yet ([questions]). */ val asked: List<Question> = emptyList()) {
        val wasRead: Boolean get() = read || said.isNotEmpty()
        val files: Map<String, FromFiles> get() = came.map }
    /** What files said, in a file of its own (`came.json`) that is read only when a file is brought in or the works get their identities: a start does not wait for it. */
    private class Came(read: () -> Map<String, FromFiles>) { constructor(m: Map<String, FromFiles>) : this({ m }); val map: Map<String, FromFiles> by lazy(LazyThreadSafetyMode.NONE, read) }
    private var heard = AllHeard()
    private var held: ListLibrary? = null
    /** What was marked in the files the person read here (`annotations.json`). */
    val marks = MarkFile(dir, save)

    init {
        if (file.exists()) {
            // (read work by work, so a library is never held twice; a file that is an object with its items in it, as one text)
            val m = LinkedHashMap<String, Item>(); var count = 0
            fun take(o: Any?) { count++; val i = Json.obj(o)?.let { Item(LiveField.strings(it)) } ?: return; if (i.id.isNotEmpty()) m[i.id] = i }
            if (file.bufferedReader().use { r -> var c = r.read(); while (c >= 0 && (c == 0xFEFF || c.toChar().isWhitespace())) c = r.read(); c == '['.code }) try { file.bufferedReader().use { LibraryStream.items(it, ::take) } } catch (e: Json.Bad) { throw Damaged("${file.path} cannot be read (${e.message}). Nothing was changed in it.") }
            else read(file) { CslJson.items(it) }.forEach(::take)
            if (m.size != count) throw Damaged("${file.path} holds $count entries and only ${m.size} of them can be told apart. Nothing was changed in it.")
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
            // (the same text is held once: what was said is nearly always what stands here)
            fun csl(id: String, v: Any?): Map<String, Any?>? = Json.obj(v)?.let { m -> val have = items[id]?.csl.orEmpty(); m.entries.associateTo(LinkedHashMap()) { (k, x) -> k.toString() to have[k.toString()].let { h -> if (h == x) h else x } } }
            val folders = Json.obj(o["folders"])?.entries?.associate { (k, v) -> k.toString() to Json.obj(v)!!.let { HeardFolder(Json.text(it["id"]), Json.text(it["name"]), Json.text(it["in"])) } } ?: emptyMap()
            val form = (o["form"] as? Number)?.toInt() ?: 1
            val works = LinkedHashMap<String, Heard>(); val files = LinkedHashMap<String, FromFiles>()
            // Until form 2 what files said stood under the same names as what Zotero said. What carries Zotero's own name (a note, a file) is told
            // apart by it; whose a folder was is known only where no file ever brought folders, and else Zotero takes none of them back.
            val mixed = form < 2 && folders.keys.any { !it.startsWith("zotero/") }
            Json.obj(o["works"])?.forEach { (k0, v) -> val k = k0.toString(); val m = Json.obj(v)!!; val h = Heard(Arrangement.texts(m["folders"]), Arrangement.texts(m["tags"]), map(m["notes"]), map(m["files"]), Arrangement.texts(m["related"]), Arrangement.texts(m["gave"]).toSet(), Arrangement.texts(m["gave-related"]).toSet())
                if (form >= 2) works[k] = h else { fun z(m: Map<String, String>) = m.filterKeys { it.startsWith("zotero/") }
                    works[k] = h.copy(notes = z(h.notes), files = z(h.files), gaveFolders = if (mixed) emptySet() else h.folders.toSet(), gaveRelated = if (mixed) emptySet() else h.related.toSet())
                    if (mixed || h.notes.size + h.files.size > z(h.notes).size + z(h.files).size) files[k] = FromFiles(emptyList(), h.folders.toSet(), h.tags.toSet(), h.notes - z(h.notes).keys, h.files - z(h.files).keys, h.related.toSet()) } }
            fun came(from: Map<*, *>?) = from?.entries?.associateTo(LinkedHashMap()) { (k0, v) -> val k = k0.toString(); val m = Json.obj(v)!!; k to FromFiles(Json.list(m["said"]).mapNotNull { Json.obj(it) }.map { Said(Json.text(it["key"]), csl(k, it["work"]).orEmpty(), Arrangement.texts(it["seen"])) }, Arrangement.texts(m["folders"]).toSet(), Arrangement.texts(m["tags"]).toSet(), map(m["notes"]), map(m["files"]), Arrangement.texts(m["related"]).toSet(), csl(k, m["zotero"]), Arrangement.texts(m["took"]).toSet()) } ?: LinkedHashMap<String, FromFiles>()
            val said = LinkedHashMap<String, Map<String, Any?>>(); Json.obj(o["said"])?.forEach { (k, v) -> csl(k.toString(), v)?.let { said[k.toString()] = it } }
            fun each(f: File, take: (Map<*, *>) -> Unit) { if (f.exists()) runCatching { f.bufferedReader().use { r -> LibraryStream.items(r) { v -> Json.obj(v)?.let(take) } } } }
            if (form >= 2) each(saidFile) { m -> val id = Json.text(m["id"]); csl(id, m)?.let { said[id] = it } }
            val (zoteros, others) = map(o["notes"]).entries.partition { form >= 2 || it.key.startsWith("zotero/") }
            heard = AllHeard(works, folders, zoteros.associate { it.key to it.value }, said, Arrangement.texts(o["mine"]).toSet(), o["read"] == true, if (form < 2) Came(files) else Came { LinkedHashMap<String, FromFiles>().also { all -> each(cameFile) { m -> all.putAll(came(mapOf(Json.text(m["id"]) to m))) } } }, map(o["file-notes"]) + others.associate { it.key to it.value }, old = o["old"] == true || form < 2 && (o["read"] == true || said.isNotEmpty()),
                asked = Json.list(o["asked"]).mapNotNull { Json.obj(it) }.map { q -> Question(Json.text(q["old"]), Json.text(q["new"]), Json.obj(q["says"])?.let { LiveField.strings(it) }.orEmpty(), q["maybe"] == true) })
            if (form >= 2) { cameKept = heard.came; saidKept = heard.said }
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
        published = if (!preferPublished) emptyMap() else versions().filter { !it.version.citePreprint }.associate { it.preprint.work to Published(it.published.work, Preprints.reason(it.preprint.work, it.published.work, it.preprint.csl)) }, known = true, merged = arranged.same, coats = { id, csl -> mark(Same.entry(csl)).let { m -> heard.files[id]?.said?.any { s -> m in s.marks || Same.entry(s.csl) == Same.entry(csl) } == true } }).also { held = it }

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
        val oq = (before.heard as AllHeard).asked != heard.asked
        if (!oi && !oa && !ob && !or) { if (oh) writeHeard(); return Change(before, if (oq) state() else before) }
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
        if (oi) saveLong(file) { Json.write(items.values.asSequence().map { i -> i.csl }, it) }
        if (oa) saveLong(arrangementFile) { Json.write(arranged.json(), it) }
        if (!grows) writeBin()
        if (or || oi && !removedFile.exists()) save(removedFile, Json.write(removed.toList()))
        if (oh) writeHeard()
        return Change(before, state())
    }

    /** How many things the last [undo] left as they are, because they were changed again since: said, never passed over. */
    var undoLeft: Int = 0; private set
    /** What files said of the work [id], as they said it. */
    internal fun saidOf(id: String): List<Map<String, Any?>> = heard.files[id]?.said.orEmpty().map { it.csl }
    /** The work [id] is now: itself, or the one it was made one with; null when it is no longer in the library. */
    fun standing(id: String): String? = standing(id, items)
    private fun standing(id: String, works: Map<String, Item>): String? { var x = id; var n = 0; while (x !in works) { x = arranged.same[x] ?: moved[x] ?: return null; if (n++ > 60) return null }; return x }

    /** Takes [c] back and nothing else: what was changed since stays as it is now. */
    fun undo(c: Change): Change {
        // (made before works got identities of their own ([renamed]): it is read by the names they have now)
        val b = turned(c.before); val a = turned(c.after)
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
        // a work that was changed since stays, and then so does what is arranged about it
        val works = back(b.items, a.items, items); val stays = a.items.keys.filter { it !in b.items && it in works }
        // and what the act did to it is taken off it field by field, where nobody has changed that same field since ([Meanwhile])
        var left = 0
        // (a folder the act had made, changed since: it stays, and that is said as every other thing left is)
        left += folders.count { f -> ba.folders.none { it.id == f.id } && aa.folders.any { it.id == f.id } }
        val fields = LinkedHashMap<String, Item>(); val abouts = LinkedHashMap<String, About>(); val dropped = stays.toSet()
        for ((k, x) in a.items) { val v = b.items[k] ?: continue; if (v === x || v == x) continue; val at = standing(k, works); val n = works[at]; if (n == null) { left++; continue }; if (n === v || n == v) continue
            val f = Meanwhile.fields(x.csl, v.csl, n.csl); left += f.clash.size; if (f.csl != n.csl) fields[at!!] = Item(f.csl) }
        for (k in ba.about.keys + aa.about.keys) { val v = ba.about[k] ?: About(); val x = aa.about[k] ?: About(); if (v == x || k in dropped || k !in a.items || k !in b.items) continue
            val at = standing(k, works); if (at == null) { left++; continue }; val n = (if (at == k) about[k] else now.about[at]) ?: About(); if (n == v && at == k) continue
            val (y, clash) = Meanwhile.about(x, v, n); left += clash; if (y != n) abouts[at] = y.copy(folders = y.folders.filter { it in there }) }
        left += stays.size; undoLeft = left
        // (nothing was taken back: nothing is written, and whoever asked is told)
        fun <V> asIs(x: Map<String, V>, now: Map<String, V>) = if (x !== now && x.size == now.size && x.all { (k, v) -> now[k] === v }) now else x
        val worksNow = asIs(if (fields.isEmpty()) works else LinkedHashMap(works).also { it.putAll(fields) }, items)
        val loose = (if (ba.loose == aa.loose) now.loose else if (now.loose == aa.loose) ba.loose
            else back(ba.loose.associateBy { it.note.id }, aa.loose.associateBy { it.note.id }, now.loose.associateBy { it.note.id }).values.toList()).map { l -> if (l.folders.all { it in there }) l else l.copy(folders = l.folders.filter { it in there }) }
        return change(worksNow, Arrangement(folders.map { if (it.parent.isEmpty() || it.parent in there) it else it.copy(parent = "") }, (if (stays.isEmpty()) about else about - stays.toSet() + now.about.filterKeys { it in stays }).let { if (abouts.isEmpty()) it else (it + abouts).filterValues { x -> !x.isEmpty } }, back(ba.colours, aa.colours, now.colours), back(ba.same, aa.same, now.same), loose, back(ba.names, aa.names, now.names),
                back(ba.versions, aa.versions, now.versions), now.apart - (aa.apart - ba.apart) + (ba.apart - aa.apart)),
            asIs(back(b.bin, a.bin, bin).let { m -> if (m.keys.none { it in works }) m else m - works.keys }, bin), removed - (a.removed - b.removed) + (b.removed - a.removed),
            // what was brought in and taken back was never heard
            if (a.heard !== b.heard && heard === a.heard) b.heard as AllHeard else heard)
    }

    /** Everything [LibrarySync] reads, as it stands now. */
    internal class SyncView(val items: Map<String, Item>, val arranged: Arrangement, val bin: Map<String, Binned>, val removed: Set<String>)
    internal fun syncView() = SyncView(items, arranged, bin, removed)
    /** What another device changed, put in place as one change like any other. */
    internal fun synced(items: Map<String, Item>, arranged: Arrangement, bin: Map<String, Binned>, removed: Set<String>): Change = change(items, arranged, bin, removed)

    /** Whether [id] is one work's for good, whoever says it: Zotero's address, or an identity made here. A file's key is not, nor what was once made of what a file said. */
    internal fun lasting(id: String): Boolean = addressOf(id) != null
    /** Every name a work had in this run of the program, and the identity it has instead; and each such work as it stood, with what it is now. */
    private val moved = HashMap<String, String>(); private val turned = java.util.IdentityHashMap<Item, Item>()
    /** The same of folders, and of notes (by the work they are on and the name they had; a note of no work under ""): [named]. */
    private val movedFolders = HashMap<String, String>(); private val movedNotes = HashMap<String, String>()
    /** [s] with everything under the name it has now. What has no other name is the very same object as before, so what was not changed since is known for that. */
    private fun turned(s: State): State {
        if (moved.isEmpty() && movedFolders.isEmpty() && movedNotes.isEmpty()) return s
        fun n(i: String) = moved[i] ?: i
        fun f(i: String) = movedFolders[i] ?: i
        fun item(i: Item): Item { val x = moved[i.id] ?: return i; return turned.getOrPut(i) { val key = keyOf(i.id); Item((if (key.isEmpty() || key.startsWith(OWN) || Json.text(i.csl["citation-key"]).isNotEmpty()) i.csl else i.csl + ("citation-key" to key)) + ("id" to x)) } }
        fun l(x: List<String>, to: (String) -> String) = if (x.none { to(it) != it }) x else x.map(to).distinct()
        fun notes(work: String, x: List<Note>) = if (movedNotes.isEmpty() || x.none { "$work\t${it.id}" in movedNotes }) x else x.map { o -> movedNotes["$work\t${o.id}"]?.let { o.copy(id = it) } ?: o }
        fun about(work: String, x: About): About { val r = l(x.related, ::n); val fo = l(x.folders, ::f); val no = notes(work, x.notes); return if (r === x.related && fo === x.folders && no === x.notes) x else x.copy(related = r, folders = fo, notes = no) }
        fun <V> keys(m: Map<String, V>, key: (String) -> String, value: (String, V) -> V): Map<String, V> { if (m.all { (k, v) -> key(k) == k && value(k, v) === v }) return m; return m.entries.associateTo(LinkedHashMap()) { (k, v) -> key(k).let { it to value(it, v) } } }
        val a = s.arrangement
        val folders = if (movedFolders.isEmpty() || a.folders.none { it.id in movedFolders || it.parent in movedFolders || it.find?.folder in movedFolders }) a.folders else a.folders.map { x -> x.copy(id = f(x.id), parent = f(x.parent), find = x.find?.let { q -> if (q.folder in movedFolders) q.copy(folder = f(q.folder)) else q }) }
        val loose = if (a.loose.none { x -> "\t${x.note.id}" in movedNotes || x.folders.any { it in movedFolders } }) a.loose else a.loose.map { x -> x.copy(note = movedNotes["\t${x.note.id}"]?.let { x.note.copy(id = it) } ?: x.note, folders = l(x.folders, ::f)) }
        val abouts = keys(a.about, ::n, ::about); val same = if (a.same.none { (k, v) -> k in moved || v in moved }) a.same else a.same.entries.associate { (k, v) -> n(k) to n(v) }
        val versions = keys(a.versions, ::n) { _, v -> if (v.of in moved || v.gaveFolders.any { it in movedFolders }) v.copy(of = n(v.of), gaveFolders = l(v.gaveFolders, ::f)) else v }
        val apart = if (moved.isEmpty() || a.apart.none { p -> p.split('\t').any { it in moved } }) a.apart else a.apart.mapTo(LinkedHashSet()) { p -> p.split('\t').let { if (it.size == 2) Version.apart(n(it[0]), n(it[1])) else p } }
        val arr = if (folders === a.folders && abouts === a.about && same === a.same && loose === a.loose && versions === a.versions && apart === a.apart) a else a.copy(folders = folders, about = abouts, same = same, loose = loose, versions = versions, apart = apart)
        val items = keys(s.items, ::n) { _, i -> item(i) }
        val bin = keys(s.bin, ::n) { k, b -> val i = item(b.item); val x = about(k, b.about); if (i === b.item && x === b.about) b else binned.getOrPut(b) { Binned(i, b.at, x) } }
        val removed = if (s.removed.none { it in moved }) s.removed else s.removed.mapTo(LinkedHashSet(), ::n)
        return if (items === s.items && arr === a && bin === s.bin && removed === s.removed) s else State(items, arr, bin, removed, s.heard)
    }
    private val binned = java.util.IdentityHashMap<Binned, Binned>()
    /** Works that get an identity of their own in place of the name they stood under ([LibrarySync] asks for it before a library first goes to other devices). Everything about them follows. */
    internal fun renamed(ids: Collection<String>): Map<String, String> {
        val to = LinkedHashMap<String, String>(); for (i in ids) if (i in items || i in bin) to[i] = generateSequence { newWork() }.first { it !in to.values }
        return renamedTo(to)
    }
    private fun renamedTo(to: Map<String, String>): Map<String, String> {
        if (to.isEmpty()) return to
        for ((k, v) in moved.entries.toList()) to[v]?.let { moved[k] = it }; moved += to
        val now = turned(state())
        for (w in marks.works.toList()) if (w in to) for ((f, l) in marks.of(w)) { marks.put(to.getValue(w), f, l); marks.put(w, f, emptyList()) }
        change(now.items, now.arrangement, now.bin, now.removed, heard.copy(said = heard.said.mapKeys { to[it.key] ?: it.key }, mine = heard.mine.mapTo(HashSet()) { to[it] ?: it }, came = Came(heard.files.mapKeys { to[it.key] ?: it.key }), asked = heard.asked.map { q -> q.copy(old = to[q.old] ?: q.old, new = to[q.new] ?: q.new) }))
        return to
    }

    /**
     * EVERYTHING GETS THE NAME ITS SOURCE GIVES IT, before a library first goes to other devices (docs/EUREFERENCES.md "The first
     * meeting"): then two devices that brought in the same file, or read the same Zotero, speak of the same works, folders and notes
     * without asking each other, and what either did to one before they met is said of that one.
     *
     * - A work that came as an entry of a file: by that entry ([entryId]). One from before works had identities (it stands under
     *   the file's key) is named by what it says now, which is the entry where nobody changed it. Else it gets a name by chance, as before.
     * - A folder: by Zotero's key for the collection, or by its path where a .bib named it ([sourceId]).
     * - A note: by Zotero's key; one that no source names, by its words ([wordsId]).
     *
     * [stays]: a row (`w/…`, `d/…`) that keeps its name, because this device has written it already or the carried library knows the
     * very same thing under it. Undo and Redo read what they hold under the new names ([turned]).
     */
    internal fun named(stays: (String) -> Boolean) {
        val to = LinkedHashMap<String, String>(); val taken = HashSet<String>()
        fun free(x: String) = x !in items && x !in bin && x !in removed && x !in arranged.same && x !in taken
        for (id in (items.keys + bin.keys + removed + arranged.same.keys + heard.files.keys).toList()) {
            if (id in to || ZoteroAddress.key(id) != null || "://" in id || stays("w/$id")) continue
            val i = items[id] ?: bin[id]?.item
            val mark = heard.files[id]?.said?.lastOrNull()?.marks?.lastOrNull() ?: i?.takeIf { !lasting(id) }?.let { mark(Same.entry(it.csl)) }   // (also one marked as changed that says what the entry said: the released version marked the work others were made one with)
            val want = mark?.let { entryId(it) }; if (want == id) continue
            val x = if (want != null && free(want)) want else if (lasting(id) || i == null) continue else generateSequence { newWork() }.first { it !in taken }
            to[id] = x; taken += x
        }
        renamedTo(to)
        val fto = LinkedHashMap<String, String>(); val have = arranged.folders.mapTo(HashSet()) { it.id }
        fun names(key: String): List<String> { val out = ArrayList<String>(); var k: String? = key; while (k != null && out.size < 60) { val h = heard.folders[k] ?: break; out += h.name; k = h.parent.ifEmpty { null } }; return out.reversed() }
        for ((key, h) in heard.folders.entries.sortedBy { !it.key.startsWith("zotero/") }) { if (h.id !in have || h.id in fto || stays("d/${h.id}")) continue
            val want = sourceId(key, names(key)); if (want.isEmpty() || want == h.id || want in have || want in fto.values) continue; fto[h.id] = want }
        val nto = LinkedHashMap<String, String>()
        fun want(n: Note, work: String = "") = noteName(sourceName(n.from, heard.files[work]?.notes?.get(n.from) ?: mark(n.text)), n.text)
        fun notes(work: String, l: List<Note>) { val used = l.mapTo(HashSet()) { it.id }; for (n in l) { val w = want(n, work); if (w.isNotEmpty() && w != n.id && used.add(w)) nto["$work\t${n.id}"] = w } }
        for ((id, x) in arranged.about) if (!stays("w/$id")) notes(id, x.notes)
        for ((id, b) in bin) if (!stays("w/$id")) notes(id, b.about.notes)
        run { val used = arranged.loose.mapTo(HashSet()) { it.note.id }; for (x in arranged.loose) { val w = want(x.note); if (w.isNotEmpty() && w != x.note.id && !stays("l/${x.note.id}") && used.add(w)) nto["\t${x.note.id}"] = w } }
        if (fto.isEmpty() && nto.isEmpty()) return
        fun f(i: String) = fto[i] ?: i
        for ((k, v) in movedFolders.entries.toList()) fto[v]?.let { movedFolders[k] = it }; movedFolders += fto
        for ((k, v) in movedNotes.entries.toList()) nto[k.substringBefore('\t') + "\t" + v]?.let { movedNotes[k] = it }; movedNotes += nto
        val now = turned(state())
        fun h(x: Heard) = if (x.folders.none { it in fto } && x.gaveFolders.none { it in fto }) x else x.copy(folders = x.folders.map(::f).distinct(), gaveFolders = x.gaveFolders.mapTo(LinkedHashSet(), ::f))
        change(now.items, now.arrangement, now.bin, now.removed, if (fto.isEmpty()) heard else heard.copy(folders = heard.folders.mapValues { (_, x) -> if (x.id in fto) x.copy(id = f(x.id)) else x }, works = heard.works.mapValues { h(it.value) },
            came = Came(heard.files.mapValues { (_, x) -> if (x.folders.none { it in fto }) x else x.copy(folders = x.folders.mapTo(LinkedHashSet(), ::f)) })))
    }

    // ── what the sources said, for the first meeting ([LibrarySync]) ─────

    /**
     * What Zotero and files said of one work, as far as it is remembered ([AllHeard]): each field as any of them said it, the keys
     * files gave it, and the folders, tags, notes (by the id each has, or would have, here; with the twelve letters of its words),
     * files and related works they put on it. THE DIFFERENCE TO WHAT STANDS IS WHAT THE PERSON DID.
     */
    internal class Told(val fields: List<Map<String, Any?>>, val keys: Set<String>, val folders: Set<String>, val tags: Set<String>, val notes: Map<String, String>, val files: Map<String, String>, val related: Set<String>,
        /** Fields the person took from a file by answering its question, and fields a file's question is still open about. */ val took: Set<String> = emptySet(), val asked: Set<String> = emptySet())
    /** Null where nothing is remembered of what a source said of [id]: typed here, or brought in by a version that kept none of it. */
    internal fun toldOf(id: String): Told? {
        val i = items[id] ?: bin[id]?.item; val x = if (id in items) arranged.of(id) else bin[id]?.about ?: About()
        val z = heard.works[ZoteroKnown.address(i) ?: id]; val zs = heard.said[id]; val g = heard.files[id]
        if (z == null && zs == null && g == null) return null
        val notes = LinkedHashMap<String, String>()
        for ((from, m) in z?.notes.orEmpty() + g?.notes.orEmpty()) notes[if (from.startsWith(WORDS)) "n-e" + from.substring(WORDS.length) else x.notes.firstOrNull { it.from == from || it.id == from }?.id ?: noteName(sourceName(from, m), "")] = m
        return Told(listOfNotNull(zs, g?.zotero) + g?.said.orEmpty().map { it.csl }, g?.said.orEmpty().mapNotNullTo(HashSet()) { it.key.ifEmpty { null } }, z?.folders.orEmpty().toSet() + g?.folders.orEmpty(), z?.tags.orEmpty().toSet() + g?.tags.orEmpty(), notes, z?.files.orEmpty() + g?.files.orEmpty(), z?.related.orEmpty().toSet() + g?.related.orEmpty(),
            g?.took.orEmpty(), heard.asked.filter { it.old == id && it.new.isEmpty() }.flatMapTo(HashSet()) { it.says.keys })
    }
    /** What a source called each folder it gave, and the folder it put it in: by the folder's id here. One that is not here any more was deleted here. */
    internal class ToldFolder(val id: String, val name: String, val parent: String)
    internal fun toldFolders(): List<ToldFolder> = heard.folders.values.map { ToldFolder(it.id, it.name, heard.folders[it.parent]?.id.orEmpty()) }
    /** The notes of no work that a source gave, by the id each has or would have here, with the twelve letters of its words. */
    internal fun toldLoose(): Map<String, String> { val out = LinkedHashMap<String, String>(); for ((from, m) in heard.loose + heard.looseFiles) out[arranged.loose.firstOrNull { it.note.from == from || it.note.id == from }?.note?.id ?: zoteroId("n-", from).ifEmpty { from }] = m; return out }
    /** The twelve letters a note's words are remembered by. */
    internal fun wordsOf(text: String): String = mark(text)

    /** Folders, tags, notes, files: whatever [with] makes of the arrangement. */
    fun arrange(with: (Arrangement) -> Arrangement): Change {
        var a = with(arranged)
        // nothing is put on a work that nobody can see: what was meant for one that was made one with another goes to that one,
        // and what was meant for a deleted one changes nothing (and is said so, by whoever asked)
        if (a.about !== arranged.about) for ((k, x) in a.about) { if (k in items || x == arranged.about[k]) continue
            val at = standing(k); a = a.copy(about = arranged.about[k].let { if (it == null) a.about - k else a.about + (k to it) }); if (at != null) a = a.with(at, Meanwhile.about(arranged.of(k), x, a.of(at)).first) }
        return change(arranged = a)
    }

    // ── what was written while something else came ───────────────────────

    /** What came of keeping a form or a note. */
    sealed class Kept {
        /** It is kept, on the work [id] (another than was asked for when that one was made one with it meanwhile). */
        class Done(val id: String, val change: Change) : Kept()
        /** Both sides changed these fields: nothing was written, and the person chooses. */
        class Clash(val fields: List<String>) : Kept()
        /** The note was changed elsewhere to [stands]: nothing was written, and the person chooses. */
        class Other(val stands: Note) : Kept()
        /** The work is no longer in the library; [binned]: it can be put back. */
        class Gone(val binned: Boolean) : Kept()
    }

    /** A form that began from [began] and says [mine] now, kept on the work [id] as it stands ([Meanwhile]). */
    fun keepForm(id: String, began: Map<String, Any?>, mine: Map<String, Any?>, now: String): Kept {
        val at = standing(id) ?: return Kept.Gone(id in bin); val f = Meanwhile.fields(began, mine, items.getValue(at).csl)
        if (f.clash.isNotEmpty()) return Kept.Clash(f.clash)
        keepCsl(at, f.csl, now); return Kept.Done(at, keptChange!!)
    }

    /** A note written on the work [id] ("" for none), begun from [began] (its id empty: a new one). Never put where nobody sees it, and never over words that came meanwhile. */
    fun keepNote(id: String, began: Note, text: String, now: String, /** The id a new note gets, chosen when it was begun: kept a second time it is that note. */ fresh: String = ""): Kept {
        val t = text.trim(); fun made(taken: (String) -> Boolean) = Note(fresh.takeIf { it.isNotEmpty() && !taken(it) } ?: newId("n-", taken), t, now)
        if (began.id.isEmpty() && fresh.isNotEmpty() && t.isNotEmpty()) { if (id.isEmpty()) arranged.looseNote(fresh)?.takeIf { it.note.text == t }?.let { return Kept.Done("", state().let { s -> Change(s, s) }) }
            else standing(id)?.let { at -> if (arranged.of(at).notes.any { it.id == fresh && it.text == t }) return Kept.Done(at, state().let { s -> Change(s, s) }) } }
        if (id.isEmpty()) { val old = began.id.takeIf { it.isNotEmpty() }?.let { arranged.looseNote(it) }
            if (old != null && old.note.text != began.text && old.note.text != t) return Kept.Other(old.note)
            return Kept.Done("", change(arranged = if (t.isEmpty()) (if (old == null) arranged else arranged.withLoose(old.note.id, null)) else if (old != null) arranged.withLoose(old.note.id, old.copy(note = old.note.copy(text = t, changed = now, html = ""))) else arranged.withLoose("", Loose(made { i -> arranged.looseNote(i) != null })))) }
        val at = standing(id) ?: return Kept.Gone(id in bin); val x = arranged.of(at); val old = began.id.takeIf { it.isNotEmpty() }?.let { i -> x.notes.firstOrNull { it.id == i } }
        if (old != null && old.text != began.text && old.text != t) return Kept.Other(old)
        return Kept.Done(at, change(arranged = arranged.with(at, x.copy(notes = if (t.isEmpty()) x.notes.filter { old == null || it.id != old.id } else if (old != null) x.notes.map { if (it.id == old.id) Note(old.id, t, now, from = old.from) else it } else x.notes + made { i -> x.notes.any { it.id == i } }))))
    }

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

    /** What was read of a linked file's content: [hashed], for many at once. */
    class Named(val work: String, val path: String, val hash: String, val size: Long)
    fun hashedAll(l: List<Named>): Change { var a = arranged
        for (n in l) { val x = a.of(n.work); val f = x.files.firstOrNull { it.path == n.path } ?: continue; if (f.hash == n.hash && f.size == n.size) continue
            marks.moved(n.work, MarkFile.keys(f), n.hash); a = a.with(n.work, x.copy(files = x.files.map { if (it.path == n.path) it.copy(hash = n.hash, size = n.size) else it })) }
        return change(arranged = a) }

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
     * Works from a file or from Zotero, with their folders, tags, notes, files and related works where that place has them
     * (docs/EUREFERENCES.md "What a work is"). [again]: what was deleted here comes back too. [into]: a folder of ours that
     * everything brought in is put into as well.
     *
     * - FROM ZOTERO each item is a work here, known by Zotero's address for it: never joined with another item of Zotero's, and
     *   taken field by field ([ThreeWay]).
     * - FROM A FILE an entry is a work here only when it certainly is ([Same.judge]); it then adds what it knows and takes
     *   nothing away ([FileWay]). Else it is a work of its own, and where it may be one that is here that is said, and
     *   Duplicates shows the two.
     */
    fun bringIn(from: Gathered, now: String, again: Boolean = false, into: String = ""): Brought {
        val run = Taking(from, now, again, into)
        return if (from.covers.isNotEmpty() || from.whole) run.zotero() else run.file()
    }

    /** What a file gave, all of it: two entries that say the same here are one entry written twice. */
    private fun all(one: Gathered.One): String = Same.line(listOf(one.csl - "id" - "custom", one.key, one.tags.map { it.name }, one.notes.map { it.text }, one.files.map { it.path }, one.folders))
    /** An address of Zotero's, whole ("1234567/ABCD2345", as Zotero's own interface writes one, made whole), or an identity made here; null for whatever a file calls a work. */
    private fun addressOf(id: String): String? = when {
        id.startsWith(OWN) && id.length >= OWN.length + 16 -> id
        ZoteroAddress.key(id) != null -> ZoteroAddress.of(Work(), mapOf("id" to id)).takeIf { ZoteroAddress.key(it) != null }
        "://" in id -> id
        else -> null
    }
    /** What a file's key is worth keeping: a number that is only the entry's place in its file is none. */
    private fun keyOf(id: String): String = if (addressOf(id) != null || Regex("""\d+|work-\d+""").matches(id)) "" else id.replace(BESIDE, "")
    /** The keys files gave [i] under: remembered, kept with it, or, for a work from before works had an identity of their own, its id. */
    private fun keysOf(i: Item): Set<String> { val out = LinkedHashSet<String>(); heard.files[i.id]?.said?.forEach { if (it.key.isNotEmpty()) out += it.key }; Json.text(i.csl["citation-key"]).let { if (it.isNotEmpty()) out += it }; keyOf(i.id).let { if (it.isNotEmpty()) out += it }; return out }
    /** [i] as it stands, and as each file said it: a work changed here is still known for the one its file gave. */
    private fun sides(i: Item): List<Same.Side> = listOf(Same.Side(i.csl, i.work)) + heard.files[i.id]?.said.orEmpty().map { Same.Side(it.csl) }

    /** One bringing in, from its first work to its last. */
    private inner class Taking(val from: Gathered, val now: String, val again: Boolean, val into: String) {
        var added = 0; var updated = 0; var kept = 0; var here = 0; var none = 0; var twice = 0; var beside = 0; var maybe = 0; var adopted = 0; val raised = ArrayList<Question>(); val unlike = HashSet<String>()
        val items = LinkedHashMap(this@Shelf.items); var removed = this@Shelf.removed; val bin = LinkedHashMap(this@Shelf.bin); var changed = false; var arranged = this@Shelf.arranged
        val ours = HashMap<String, String>(); val placed = ArrayList<Pair<String, Gathered.One>>(); val fresh = HashSet<String>(); val sameIds = HashSet<String>(); val yours = ArrayList<String>()
        val besideT = ArrayList<String>(); val maybeT = ArrayList<String>(); val goneT = ArrayList<String>(); val updatedT = ArrayList<String>(); val addedT = ArrayList<String>(); val backT = ArrayList<String>(); val missedT = ArrayList<String>()
        val files = LinkedHashMap(heard.files)

        fun put(csl: Map<String, Any?>): Item = Item(csl).also { items[it.id] = it; changed = true }
        fun at(x: String, one: Gathered.One) { if (one.key.isNotEmpty()) ours[one.key] = x; placed += x to one }
        fun label(i: Item): String = label(i.work)
        fun label(w: Work): String = listOf(w.authors.firstOrNull()?.family.orEmpty() + (if (w.authors.size > 1) " and others" else ""), w.year?.toString().orEmpty(), w.title.let { if (it.length > 90) it.take(88) + "…" else it }).filter { it.isNotEmpty() }.joinToString(", ")
        fun noWork(w: Work, raw: Map<String, Any?>) = w.title.isEmpty() && w.authors.isEmpty() && "title" !in raw
        /** A deleted work asked back: as it was when it was deleted, with what was arranged about it, and then brought up to date like any other. */
        fun back(id: String): Item? { val b = bin.remove(id) ?: return null; items[id] = b.item; changed = true; removed = removed - id - ZoteroKnown.markOf(b.item)
            val there = arranged.folders.mapTo(HashSet()) { it.id }; arranged = arranged.with(id, b.about.copy(folders = b.about.folders.filter { it in there })); added++; return b.item }

        // ── Zotero's own ──
        fun zotero(): Brought {
            val whole = from.covers.isNotEmpty(); val said = if (whole) LinkedHashMap(heard.said) else null; val claimed = HashSet<String>(); val missed = ArrayList<Pair<String, Heard>>()
            val coming = from.works.mapTo(HashSet()) { Json.text(it.csl["id"]) }; val known = ZoteroKnown(items.values, coming, ::sides)
            // what was one of Zotero's under another id when it was deleted here, or merged into another, is still that
            val binned = HashMap<String, String>(); for (b in bin.values) ZoteroKnown.markOf(b.item).let { if (it.isNotEmpty()) binned[it] = b.item.id }
            // what is said of this reading, thing by thing; a first reading names nothing, everything in it is new
            val again2 = whole && heard.wasRead; var mine = heard.mine
            // (what the first reading by the rules of today finds that shares a DOI or a title with a work here was left out before)
            val shared by lazy(LazyThreadSafetyMode.NONE) { this@Shelf.items.values.flatMapTo(HashSet()) { i -> Same.Side(i.csl, i.work).names().filter { it.startsWith("doi ") || it.startsWith("title ") } } }
            // WHAT A PERSON DELETED OR MADE ONE STAYS SO WHATEVER IS READ (the seventh walk, 4): a library that began with a .bib deleted its works
            // under the file's keys, and Zotero's names for them say nothing of that. So they are known by what they are, as living ones are.
            val thereGone by lazy(LazyThreadSafetyMode.NONE) { if (again) emptyMap() else goneThere() }
            val dead by lazy(LazyThreadSafetyMode.NONE) { val m = HashMap<String, ArrayList<Pair<String, Same.Side>>>()
                fun add(id: String, csl: Map<String, Any?>) { val x = Same.Side(csl); for (n in x.names()) m.getOrPut(n) { ArrayList(1) } += id to x }
                for (b in this@Shelf.bin.values) if (ZoteroKnown.address(b.item) == null) { add(b.item.id, b.item.csl); files[b.item.id]?.said?.forEach { add(b.item.id, it.csl) } }
                for (r in removed) if (r !in this@Shelf.bin && r !in items) files[r]?.said?.forEach { add(r, it.csl) }
                // deleted on another device, and never here: known by what that device says it was
                for ((r, csl) in thereGone) if (r !in items && csl.isNotEmpty() && ZoteroKnown.address(Item(csl + ("id" to r))) == null) add(r, csl); m }
            fun died(raw: Map<String, Any?>, w: Work): String? { val me = Same.Side(raw, w); val key = Json.text(raw["citation-key"])
                if (Json.text(raw["id"]).let { it.isNotEmpty() && it in thereGone }) return Json.text(raw["id"])
                return me.names().flatMap { n -> dead[n].orEmpty().let { l -> if (Same.crowded(n, l.size)) emptyList() else l } }.firstOrNull { (id, x) -> id !in items && Same.judge(x, me, key.isNotEmpty() && (key == keyOf(id) || key == Json.text(x.csl["citation-key"]))) == Same.Is.SAME }?.first
                    // (deleted for good by a version that kept nothing of it but the key it was filed under)
                    ?: key.takeIf { it.isNotEmpty() && (it in removed && files[it] == null || thereGone[it]?.isEmpty() == true) && it !in items && it !in bin } }
            // works here that may be one that comes as new: those are asked about, in Duplicates
            val living by lazy(LazyThreadSafetyMode.NONE) { val m = HashMap<String, ArrayList<Item>>(); for (i in this@Shelf.items.values) if (ZoteroKnown.address(i) == null) for (n in sides(i).flatMapTo(HashSet()) { it.names() } + keysOf(i).map { "key $it" }) m.getOrPut(n) { ArrayList(1) } += i; m }
            fun perhaps(raw: Map<String, Any?>, w: Work): List<Item> { if (living.isEmpty()) return emptyList(); val me = Same.Side(raw, w); val key = Json.text(raw["citation-key"])
                return (me.names() + (if (key.isEmpty()) emptyList() else listOf("key $key"))).flatMap { n -> living[n].orEmpty().let { l -> if (Same.crowded(n, l.size)) emptyList() else l } }.distinct().filter { i -> i.id in items && i.id !in claimed && sides(i).any { x -> val k = key.isNotEmpty() && key in keysOf(i)
                    Same.judge(x, me, k) != Same.Is.TWO || k && (Same.reworded(x, me) || i.edited && Same.judge(Same.Side(x.csl + ("title" to raw["title"])), me, true) == Same.Is.SAME) } } }
            for (one in from.works) {
                var raw = one.csl; val w = CslJson.sourced(listOf(raw)).first().first
                if (noWork(w, raw)) { none++; continue }
                val uri = Json.text(raw["id"]); var id = uri.ifEmpty { newWork() }
                val merged = arranged.same[id] ?: binned[id]?.let { arranged.same[it] }
                var parted = false
                if (merged != null && merged in items) {
                    // An earlier version made works of one DOI one by itself when two devices' libraries met, a book and its chapters too, and a
                    // line does not say whether it or the person did. What is plainly another work stands by itself again, this once; merged by the person after that, it stays merged.
                    if (!heard.old || Same.judge(Same.Side(items.getValue(merged).csl), Same.Side(raw, w)) != Same.Is.TWO) { here++; at(merged, one); continue }
                    arranged = arranged.copy(same = arranged.same - id - listOfNotNull(binned[id]).toSet()); back(binned[id] ?: id)?.let { b -> if (b.id != id) { raw = ThreeWay.marked(raw, id); id = b.id }; backIds += id }; removed = removed - uri; missedT += label(w); parted = true
                }
                var old = items[id]
                // a work Zotero had, lost and has again (out of its trash): said, and no longer the person's alone
                if (again2 && old != null && id !in heard.said && ZoteroKnown.address(old) != null) { backT += label(old); if (id in mine) mine = mine - id }
                val gone = if (id in removed || id in bin) id else binned[id]
                if (old != null) claimed += id
                else if (gone != null) { if (!again) { goneT += label(w); continue }; back(gone)?.let { if (gone != id) raw = ThreeWay.marked(raw, id); old = it; id = gone; claimed += id; backIds += id } }
                else known.find(id, raw, w, claimed)?.let { t -> claimed += t.id; if (known.marked(t) != id) adopted++; raw = ThreeWay.marked(raw, id); id = t.id; old = t }
                val d = if (old == null && !again) died(raw, w) else null
                if (d != null) { val into = arranged.same[d]?.let(::standing)
                    if (into != null && into in items) { arranged = arranged.copy(same = arranged.same + (uri to into)); here++; at(into, one) } else { removed = removed + uri; goneT += label(w) }
                    continue }
                val o = old
                if (o != null) {
                    // (what came in a file, the person's own export or another's, was never Zotero's: a field of it stands against Zotero's, and is said)
                    val file = heard.files[id]; val base = said?.get(id) ?: heard.said[id] ?: file?.zotero
                    val m = ThreeWay.merge(base, raw, o.csl, o.edited || file != null && file.said.isNotEmpty(), tell = file != null)
                    val next = m.csl + ("id" to id) + ("custom" to custom(raw + ("custom" to ThreeWay.custom(raw, o.csl)), o.added, o.edited))
                    if (m.kept.isNotEmpty()) { kept++; yours += ThreeWay.words(o.work, o.csl, raw, m.kept) }
                    if (Same.line(next) != Same.line(o.csl)) { put(next); if (m.kept.isEmpty() && id !in backIds) { updated++; if (again2) updatedT += label(Item(next)) } } else if (m.kept.isEmpty()) sameIds += id
                    // a field that stands as the person made it against a change of Zotero's is held against what Zotero said BEFORE that
                    // change, so the difference is said at every reading for as long as it stands, and no longer once the two agree
                    if (said != null) said[id] = if (m.kept.isEmpty()) raw - "custom" else (raw - "custom").toMutableMap().also { n -> for (k in m.kept) { val b = base?.get(k); if (b != null) n[k] = b else n.remove(k) } }
                    at(id, one); continue
                }
                if (id in removed) removed = removed - id
                put(raw + ("id" to id) + ("custom" to custom(raw, now, false))); added++; fresh += id; at(id, one)
                said?.put(id, raw - "custom")
                perhaps(raw, w).takeIf { it.isNotEmpty() }?.let { l -> maybe++; maybeT += label(w) + "  |  " + l.take(3).joinToString("  |  ") { m -> label(m) }; for (m in l) raised += Question(m.id, id, maybe = true) }
                // read before and never a work here: an earlier version had joined it with another ([apart])
                val was = heard.works[uri]; if (again2 && uri !in heard.said && (was != null || heard.old && Same.Side(raw, w).names().any { it in shared })) { if (was != null) missed += id to was; if (!parted) missedT += label(w) } else if (again2 && !parted) addedT += label(w)
            }
            for ((id, was) in missed) apart(id, was)
            // what Zotero no longer has is no longer said by it: such a work stays here, and is listed ([goneFromZotero])
            val leftT = ArrayList<String>()
            if (said != null) { val there = placed.mapTo(HashSet()) { it.first }; val was = said.keys.toList(); said.keys.retainAll { it in there || from.covers.none { c -> (ZoteroKnown.address(items[it]) ?: it).startsWith(c) } }
                for (k in was) if (k !in said) items[k]?.let { leftT += label(it) } }
            return end(leftT, again2) { h0 -> val h = if (raised.isEmpty()) h0 else h0.copy(asked = h0.asked.filter { q -> raised.none { it.old == q.old && it.new == q.new } } + raised); if (said != null && (said != heard.said || mine != heard.mine || !heard.read)) h.copy(said = said, mine = mine, read = true, old = false) else if (whole && h.old) h.copy(old = false) else h }
        }
        val backIds = HashSet<String>()

        /**
         * [id], an item of Zotero's an earlier version had left out as "the same" as another work, is a work now. What that
         * version put on the other work in its name ([was]: tags, notes, files, folders of Zotero's) is this one's: it is
         * taken off the other, where the other's own item in Zotero does not have it too and the person has not changed it.
         */
        fun apart(id: String, was: Heard) {
            val me = items.getValue(id); val names = Same.Side(me.csl, me.work).names().filter { it.startsWith("doi ") || it.startsWith("title ") }.toSet()
            val mine = placed.filter { it.first != id }.groupBy({ it.first }, { it.second })
            for ((o, i) in items) { if (o == id || o in fresh) continue; val x = arranged.of(o); if (x.isEmpty) continue
                val holds = x.notes.any { it.from in was.notes } || x.files.any { it.from in was.files }
                if (!holds && Same.Side(i.csl, i.work).names().none { it in names }) continue
                val own = mine[o].orEmpty(); val tags = own.flatMap { it.tags }.mapTo(HashSet()) { it.name }; val notes = own.flatMap { it.notes }.mapTo(HashSet()) { it.from }; val linked = own.flatMap { it.files }.mapTo(HashSet()) { it.from }
                val folders = own.flatMap { it.folders }.mapNotNullTo(HashSet()) { heard.folders[it]?.id }; val theirs = heard.works[Json.text(own.firstOrNull()?.csl?.get("id"))]
                val next = x.copy(tags = x.tags.filter { !(it.zotero && it.name in was.tags && it.name !in tags) }, notes = x.notes.filter { !(it.from in was.notes && it.from !in notes && mark(it.text) == was.notes[it.from]) },
                    files = x.files.filter { !(it.from in was.files && it.from !in linked && it.path == was.files[it.from]) }, folders = x.folders.filter { !(it in was.folders && it !in folders && it !in theirs?.folders.orEmpty()) })
                if (next != x) arranged = arranged.with(o, next) }
        }

        // ── a file ──
        fun file(): Brought {
            // everything here is found by what it is called: identifiers, title, the keys files gave it. Deleted works too, so they stay deleted.
            val by = HashMap<String, ArrayList<Item>>(); val side = java.util.IdentityHashMap<Item, List<Same.Side>>(); val marked = HashMap<String, Item>(); /* Zotero's items by their own eight letters, which stay when an account is given to a Zotero that had none */ val lettered = HashMap<String, Item>(); val exact = HashMap<String, ArrayList<Item>>()
            fun index(i: Item, own: Same.Side? = null) { val l = if (own == null) sides(i) else listOf(own); side[i] = l; for (n in l.flatMapTo(HashSet()) { it.names() } + keysOf(i).map { "key $it" }) by.getOrPut(n) { ArrayList(1) } += i; ZoteroKnown.markOf(i).let { if (it.isNotEmpty()) marked[it] = i }; ZoteroKnown.address(i)?.let(ZoteroAddress::key)?.let { if (it !in lettered) lettered[it] = i }
                files[i.id]?.said?.forEach { s -> for (m in s.marks) exact.getOrPut(m) { ArrayList(1) } += i } }
            val deleted = LinkedHashMap<String, Item>(); for (b in this@Shelf.bin.values) deleted[b.item.id] = b.item
            // (deleted for good: what a file had said of it is all that is left to know it by)
            for (id in removed) if (id !in deleted && id !in items) files[id]?.said?.firstOrNull()?.let { deleted[id] = Item(it.csl + ("id" to id)) }
            // (deleted on another device before this one had it: known by what that device says it was)
            val thereGone = if (again) emptyMap() else goneThere(); for ((id, csl) in thereGone) if (id !in deleted && id !in items && csl.isNotEmpty()) deleted[id] = Item(csl + ("id" to id))
            items.values.forEach(::index); deleted.values.forEach(::index)
            val heirs = heirs(by, side)
            val taken = HashMap<String, Gathered.One>(); fun twin(id: String, one: Gathered.One) = taken[id].let { it != null && it.key == one.key && all(it) == all(one) }
            val seen = from.works.map { mark(Same.entry(it.csl)) }
            // an entry a file gave before, letter for letter, is that work whatever else looks like it: those have their works first
            val sure = arrayOfNulls<Item>(from.works.size)
            val used = HashSet<String>(); run { for ((n, one) in from.works.withIndex()) { val l = exact[seen[n]] ?: continue; val k = keyOf(Json.text(one.csl["id"])); (l.filter { it.id !in used }.let { free -> free.firstOrNull { k in keysOf(it) } ?: free.firstOrNull() })?.let { sure[n] = it; used += it.id } } }
            for ((n, one) in from.works.withIndex()) {
                val raw = one.csl; val w = CslJson.sourced(listOf(raw)).first().first
                if (noWork(w, raw)) { none++; continue }
                val given = Json.text(raw["id"]); val address = addressOf(given); val key = keyOf(given).ifEmpty { keyOf(Json.text(raw["citation-key"])) }; val me = Same.Side(raw, w)
                var found: Item? = null; var byName = false; val maybes = ArrayList<Item>(); var met = false; var merged = false; var double: String? = null
                val letters = address?.let(ZoteroAddress::key)
                fun own(i: Item): Boolean = letters != null && ZoteroKnown.address(i).let { a -> a != null && ZoteroAddress.key(a) != letters }
                fun free(i: Item) = i.id !in taken && (i.id !in used || sure[n]?.id == i.id)
                // merged into another here: what it had to say was taken then
                if (address != null) arranged.same[address]?.takeIf { it in items && address !in items }?.let { m -> here++; at(m, one); merged = true }
                if (merged) continue
                if (address != null) (arranged.same[address]?.let { items[it] } ?: items[address] ?: marked[address] ?: letters?.let { lettered[it] } ?: deleted[address])?.let { i -> if (free(i)) found = i else if (twin(i.id, one)) double = i.id }
                if (found == null && double == null) sure[n]?.takeIf { it.id !in taken && !own(it) }?.let { i -> found = i }
                if (found == null && double == null) {
                    val some = (me.names() + (if (key.isEmpty()) emptyList() else listOf("key $key"))).flatMap { n -> by[n].orEmpty().let { l -> if (Same.crowded(n, l.size)) emptyList() else l } }.distinct().filter { !own(it) }
                    val good = ArrayList<Item>()
                    for (i in some) { val same = key.isNotEmpty() && key in keysOf(i); if (same && i.id in items) met = true
                        val l = side[i].orEmpty(); var j = l.map { s -> Same.judge(s, me, same).let { if (it != Same.Is.SAME && s.title == me.title && Same.entry(s.csl) == Same.entry(raw)) Same.Is.SAME else it } }.minOrNull() ?: Same.Is.TWO
                        // changed here in a version from before, which kept of the file's entry only what it called the work: under that key and that title it is the work, if nothing else speaks against it
                        if (j != Same.Is.SAME && same && files[i.id] == null && came(i).isNotEmpty() && came(i) == mark(Names.fold(w.title))) j = minOf(j, Same.judge(Same.Side(i.csl + ("title" to w.title)), me, true))
                        if (j != Same.Is.SAME && i.id in this@Shelf.items && l[0].title == me.title && echoes(i.id).any { e -> Same.entry(e.csl) == Same.entry(raw) }) j = Same.Is.SAME
                        if (j == Same.Is.SAME) good += i else if (j == Same.Is.MAYBE) maybes += i }
                    val (live, dead) = good.partition { it.id in items }
                    val open = live.filter(::free)
                    // it is certainly each of two works that are not one another: which, a person has to say
                    val one1 = open.firstOrNull(); val torn = one1 != null && open.any { o -> o !== one1 && Same.judge(side.getValue(one1)[0], side.getValue(o)[0]) != Same.Is.SAME && Same.entry(one1.csl) != Same.entry(o.csl) }
                    if (torn) { val k = open.filter { o -> key.isNotEmpty() && key in keysOf(o) }; if (k.size == 1) { found = k[0]; byName = true } else maybes += open }
                    else if (one1 != null) { found = one1; byName = key.isEmpty() || key !in keysOf(one1) }
                    else { double = live.firstOrNull { twin(it.id, one) }?.id; if (double == null && live.isNotEmpty()) maybes += live; if (double == null) dead.firstOrNull(::free)?.let { d -> found = d } }
                }
                double?.let { d -> twice++; at(d, one) }; if (double != null) continue
                var i = found
                if (i != null && i.id !in items) {
                    // deleted here: merged into another it is that other; else it stays deleted until it is asked back
                    val into = arranged.same[i.id]?.let { m -> items[m] }
                    if (into != null) { here++; taken[i.id] = one; at(into.id, one); continue }
                    if (!again) { goneT += label(w); taken[i.id] = one; continue }
                    val was = i.id; i = back(was); if (i == null) removed = removed - was else { sameIds += was; backIds += was }
                } else if (i == null && !again && ((address != null && address in removed) || (given in removed && files[given] == null) || (address != null && key.isNotEmpty() && key in removed && files[key] == null) || listOf(address, given, key).any { it != null && thereGone[it]?.isEmpty() == true })) { goneT += label(w); continue }
                if (i == null) {
                    // a work of its own. What the file calls it stays with it as the key it is cited by; its identity is made here
                    val id = address?.takeIf { it !in items && it !in bin } ?: entryId(seen[n]).takeIf { it !in items && it !in bin && it !in removed && it !in arranged.same } ?: newWork(); removed = removed - id
                    val csl = (if (key.isNotEmpty() && "citation-key" !in raw && !key.startsWith(OWN)) raw + ("citation-key" to key) else raw)
                    val told = ThreeWay.told(raw); val x = put(csl + ("id" to id) + ("custom" to custom(raw, now, Json.obj(Json.obj(raw["custom"])?.get(OURS))?.get("edited") == true)))
                    remember(id, key, raw, null, told, seen[n]); added++; fresh += id; taken[id] = one; index(x, me); at(id, one)
                    val heir = heirs[n]?.takeIf { it.id in items }
                    if (heir != null) { raised += Question(heir.id, id); if (maybes.isEmpty()) unlike += id } else maybes.distinct().filter { it.id in items }.forEach { m -> raised += Question(m.id, id, maybe = true) }
                    if (heir != null && maybes.isEmpty()) {} else if (maybes.isNotEmpty()) { maybe++; maybeT += label(w) + "  |  " + maybes.distinct().take(3).joinToString("  |  ") { m -> label(m) } } else if (met) { beside++; besideT += "$key: " + w.label() }
                    continue
                }
                val old = i; val base = files[old.id]?.said?.firstOrNull { it.key == key }?.csl ?: old.csl.takeIf { files[old.id] == null && !old.edited && came(old).isNotEmpty() }
                // (an entry that carries the item's own address is that item, by whoever sends it; any other is only alike or of one key, and what it says otherwise is asked)
                val ask = address == null || address != old.id && address != ZoteroKnown.address(old) && arranged.same[address] != old.id
                var m = FileWay.merge(base, emptyList(), raw, old.csl, ask)
                if ("citation-key" !in old.csl && key.isNotEmpty() && "citation-key" !in m.csl) m = FileWay.Out(m.csl + ("citation-key" to key), m.took, m.kept)
                val named = "citation-key" !in old.csl && "citation-key" in m.csl
                if ((m.took.isNotEmpty() || m.kept.isNotEmpty() || named) && old.id in this@Shelf.items) { val e = echoes(old.id); val k = m.csl["citation-key"]; m = FileWay.merge(base, e.map { it.csl }, raw, old.csl, ask).let { if (named) FileWay.Out(it.csl + ("citation-key" to k), it.took, it.kept) else it }
                    // (the key our own file gave it, for want of one, is none of its own; numbered, where it met another there)
                    if (named && e.any { it.key.isNotEmpty() && Json.text(m.csl["citation-key"]).replace(COUNTED, "") == it.key.replace(COUNTED, "") }) m = FileWay.Out(m.csl - "citation-key", m.took, m.kept) }
                val zotero = address?.takeIf { ZoteroAddress.key(it) != null && it != old.id && ZoteroKnown.address(old) == null }
                val next = (if (zotero == null) m.csl else ThreeWay.marked(m.csl, zotero)).let { c -> val more = Json.obj(raw["custom"])?.let { x -> LiveField.strings(x) - OURS }.orEmpty(); val have = Json.obj(c["custom"])?.let(LiveField::strings).orEmpty(); if (more.keys.all { it in have }) c else c + ("custom" to (more + have)) }
                if (m.kept.isNotEmpty()) { kept++; if (ask) raised += Question(old.id, says = m.kept.associateWith { raw[it] }) else yours += FileWay.words(old.work, old.csl, raw, m.kept) }
                if (m.took.isNotEmpty() || Same.line(next) != Same.line(old.csl)) { val x = put(next); side[x] = side[old].orEmpty(); if (old.id !in backIds) { if (m.took.isNotEmpty()) { updated++; val type = Json.text(next["type"]); updatedT += label(x) + ": " + m.took.joinToString(", ") { k -> Fields.label(type, k) + (old.csl[k]?.let { v -> " (it was “${Fields.show(k, v).take(60)}”)" } ?: "") } } else if (byName) here++ else sameIds += old.id } }
                else if (m.kept.isEmpty()) { if (byName) here++ else sameIds += old.id }
                remember(old.id, key, raw, m.kept.takeIf { !ask }, null, seen[n]); taken[old.id] = one; at(old.id, one)
            }
            // (the work a second entry of the file is, was not put right into another)
            raised.removeAll { !it.maybe && it.new.isNotEmpty() && it.old in taken }; return end(emptyList(), true) { h -> if (raised.isEmpty()) h else h.copy(asked = h.asked.filter { q -> raised.none { it.old == q.old && it.new == q.new } } + raised.map { r -> if (r.new.isNotEmpty()) r else r.copy(says = h.asked.firstOrNull { it.old == r.old && it.new.isEmpty() }?.says.orEmpty() + r.says) }) }
        }
        /**
         * ENTRIES THAT MAY HAVE BEEN PUT RIGHT IN THE FILE ITSELF: a letter, a year or a DOI corrected since it was brought
         * in. The same key, likely the same work, and no other entry of the file that is that work. IT IS NEVER
         * DECIDED HERE (the walk after the fifth, H1): a colleague's file from Google Scholar has the same keys for the same
         * authors, years and first words, and four works in common, and their other paper took the place of the person's.
         * Both are kept, and the person is asked ([Brought.asks], [putRight]).
         */
        private fun heirs(by: Map<String, List<Item>>, side: Map<Item, List<Same.Side>>): Map<Int, Item> {
            val out = LinkedHashMap<Int, Item>(); val mine = from.works.map { Same.Side(it.csl) }; val keys = from.works.map { keyOf(Json.text(it.csl["id"])).ifEmpty { keyOf(Json.text(it.csl["citation-key"])) } }
            val many = keys.groupingBy { it }.eachCount()
            for ((n, k) in keys.withIndex()) { if (k.isEmpty() || (many[k] ?: 0) > 1) continue
                val i = by["key $k"]?.lastOrNull { i -> val l = side[i].orEmpty(); i.id in items && l.none { Same.judge(it, mine[n], true) == Same.Is.SAME } && (l.any { Same.judge(it, mine[n], true) == Same.Is.MAYBE || Same.reworded(it, mine[n]) }
                    // changed here in the released version, which kept nothing of what the file had said: all but the title agrees
                    || i.edited && files[i.id] == null && came(i).isEmpty() && mine[n].csl["title"] != null && Same.judge(Same.Side(i.csl + ("title" to mine[n].csl["title"])), mine[n], true) == Same.Is.SAME) } ?: continue
                out[n] = i }
            return out
        }
        private val echo = HashMap<String, List<Gathered.One>>()
        /** What this library's own file of this kind says of the work [id]: such an entry coming back is no news, whatever the format cannot hold. */
        fun echoes(id: String): List<Gathered.One> = echo.getOrPut(id) { if (id !in this@Shelf.items) emptyList() else when (from.how) { null -> emptyList(); Out.BIBTEX, Out.BIBLATEX -> listOf(Out.BIBLATEX, Out.BIBTEX); Out.CSL, Out.EVERYTHING -> listOf(Out.CSL); else -> listOf(from.how) }
            .mapNotNull { h -> runCatching { gathered("x." + h.ending, export(h, listOf(id))).works.singleOrNull() }.getOrNull() } }
        /** What a file said of the work [id] under [key] is kept, field by field; where the person's stand ([stand]), what was said before is. */
        fun remember(id: String, key: String, raw: Map<String, Any?>, stand: List<String>?, told: Map<String, Any?>?, m: String) {
            val f = files[id] ?: FromFiles(); val was = f.said.firstOrNull { it.key == key }; val have = items[id]?.csl.orEmpty()
            val csl = LinkedHashMap(was?.csl.orEmpty()); for ((k, v) in raw) if (k != "id" && k != "custom" && v != null) { if (stand != null && k in stand) { if (was?.csl?.containsKey(k) != true) csl.remove(k) } else csl[k] = if (have[k] == v) have[k] else v }
            if (was != null && m in was.marks && Same.line(csl) == Same.line(was.csl) && told == null) return
            val s = Said(key, csl, (listOf(m) + was?.marks.orEmpty()).distinct().take(6))
            files[id] = f.copy(said = (listOf(s) + f.said.filter { it.key != key }).take(6), zotero = told ?: f.zotero)
        }

        // ── the end of both ──
        fun end(leftT: List<String>, name: Boolean, with: (AllHeard) -> AllHeard): Brought {
            val before = this@Shelf.arranged
            val p = placing(this, with(if (files == heard.files) heard else heard.copy(came = Came(files))))
            // a work whose folders, tags, notes or files were brought up to date is not also "unchanged"
            val same = (sameIds - p.movedIds - backIds).size
            val details = ArrayList<String>()
            fun some(what: String, l: List<String>) { for (x in l.take(200)) details += "$what: $x"; if (l.size > 200) details += "$what: and ${l.size - 200} more" }
            details += p.details; some("May be a work you have, kept apart (see Duplicates)", maybeT); some("Kept beside another work that has the same citation key", besideT); some("Left out by an earlier version, here now", missedT)
            some("No longer in Zotero", leftT); some("Back in Zotero", backT); some("Added", addedT); some(if (from.whole || from.covers.isNotEmpty()) "Changed in Zotero" else "Brought up to date", updatedT); some("Left out because you deleted it here", goneT)
            if (name) some("Folders, tags, notes or files brought up to date", p.movedIds.mapNotNull { items[it]?.let(::label) })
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
            // (what was said goes with the change, so a reading taken back was never heard)
            val c = change(if (changed) items else this@Shelf.items, if (p.arranged == before) before else p.arranged, if (bin.size == this@Shelf.bin.size) this@Shelf.bin else bin, removed, p.heard)
            // (a work that only left Zotero changes nothing that is shown here but the list of those; it is said all the same)
            return Brought(added, updated, same, kept, here, goneT.size, none, p.made, p.moved, from.left, c.takeIf { !it.nothing }, p.notes, adopted, yours,
                p.renamed, p.reparented, p.goneFolders, p.keptFolders, leftT.size, backT.size, details, twice).also { it.unread = from.unread; it.beside = beside; it.maybe = maybe; it.reworded = raised.count { q -> q.new in unlike }; it.asks = raised.filter { !it.maybe }.mapNotNull(::shown); it.missed = missedT.size }
        }
    }

    private class Placing(val arranged: Arrangement, val made: Int, val moved: Int, val heard: AllHeard, val notes: Int, val movedIds: Set<String> = emptySet(),
        val renamed: Int = 0, val reparented: Int = 0, val goneFolders: Int = 0, val keptFolders: Int = 0, val details: List<String> = emptyList())
    /**
     * What a place says of folders, tags, notes, files and related works, taken over as far as it is news since last time.
     * Zotero can take back only what ZOTERO said, and of a work's folders and related works only what its saying put here;
     * a file takes nothing back. What the person took off stays off, whoever says it again.
     */
    private fun placing(run: Taking, heard: AllHeard): Placing {
        val from = run.from; val again = run.again; val now = run.now; val into = run.into; val fresh = run.fresh; val ours = run.ours; val whole = from.whole
        var a = run.arranged; var made = 0; var moved = 0; val movedIds = HashSet<String>()
        var renamed = 0; var reparented = 0; var goneFolders = 0; var keptFolders = 0; val details = ArrayList<String>(); val madeNames = ArrayList<String>(); val first = heard.folders.isEmpty()
        val folders = ArrayList(a.folders); val hf = LinkedHashMap(heard.folders); val own = HashMap<String, String>(); val by = from.folders.associateBy { it.key }
        fun path(h: Gathered.Holder): List<String> { val out = ArrayList<String>(); var x: Gathered.Holder? = h; while (x != null && out.size < 60) { out += x.name; x = by[x.parent] }; return out.reversed() }
        fun folder(h: Gathered.Holder, depth: Int = 0): String? {
            own[h.key]?.let { return it.ifEmpty { null } }
            val parent = by[h.parent]?.takeIf { depth < 60 }?.let { p -> folder(p, depth + 1) }
            // (two of Zotero's collections that an earlier version took for one folder, having one name, are two again: the second gets its own)
            val known = hf[h.key]?.takeIf { k -> !(h.key.startsWith("zotero/") && own.any { (o, i) -> i == k.id && o != h.key && o.startsWith("zotero/") }) }; val at = known?.let { k -> folders.indexOfFirst { it.id == k.id } } ?: -1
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
                // (our own file names a folder by its identity, which stays the same on every device: that folder, whatever it is called here now)
                h.key.startsWith("f-") && folders.any { it.id == h.key } -> h.key
                // deleted on another device before this one ever read that Zotero: the same
                !again && zoteroId("f-", h.key).let { it.isNotEmpty() && folders.none { f -> f.id == it } && elsewhere("d/$it", "") } -> null
                // (a folder that stands there under that name is that folder, unless this place itself calls it something else: two collections of one name are two)
                else -> (Arrangement(folders).byPath(path(h))?.takeIf { f -> h.find == null && own.none { (_, i) -> i == f.id } && hf.none { (k, x) -> x.id == f.id && k != h.key && sourceOf(k) == sourceOf(h.key) } } ?: Folder(h.key.takeIf { it.startsWith("f-") } ?: sourceId(h.key, path(h)).takeIf { i -> i.isNotEmpty() && folders.none { it.id == i } } ?: newId("f-") { i -> folders.any { it.id == i } }, h.name, parent ?: "", h.find).also { folders += it; made++; madeNames += path(h).joinToString(" / ") }).id
            }
            own[h.key] = id ?: ""; if (id != null || known != null || h.key.startsWith("zotero/")) hf[h.key] = HeardFolder(id ?: known?.id ?: zoteroId("f-", h.key), h.name, h.parent)
            return id
        }
        // (a .bib has no folders of its own, only names on its entries: such a folder is made when a work is put into it)
        val named = from.how == Out.BIBLATEX || from.how == Out.BIBTEX
        if (!named) from.folders.forEach { folder(it) }
        // a folder deleted there goes here too once nothing of the person's is in it (below, when it is known what is)
        val goneThere = if (whole) hf.filter { (k, _) -> k !in by && k.startsWith("zotero/") } else emptyMap()
        val about = LinkedHashMap(a.about); val hw = LinkedHashMap(heard.works); val files = LinkedHashMap(heard.files)
        for ((id, one) in run.placed) {
            val was = about[id] ?: About(); val hk = Json.text(one.csl["id"]).ifEmpty { id }
            // (kept under the name that place gives the work: two of its works may be one here)
            val z = if (id in fresh) Heard() else heard.works[if (whole) hk else ZoteroKnown.address(run.items[id]) ?: id] ?: Heard(); val g = if (id in fresh) FromFiles() else heard.files[id] ?: FromFiles()
            // (or taken off it by the person on another device, before this one read that Zotero)
            fun heardOf(z: Collection<String>, f: Collection<String>, x: String, key: String) = !again && (x in z || x in f || id !in fresh && elsewhere("w/$id", "$key/$x"))
            // what this library's own file says of the work is no news ([Taking.echoes]); asked only where there would be some
            val echo by lazy(LazyThreadSafetyMode.NONE) { if (whole || id in fresh || from.how == null || from.how == Out.EVERYTHING) emptyList() else run.echoes(id) }
            val wants = one.folders.filter { k -> !named || echo.none { e -> k in e.folders } }
            val f = wants.mapNotNull { k -> own[k]?.ifEmpty { null } ?: if (named) by[k]?.let { folder(it) } else null }.distinct(); val t = one.tags.map { it.name }; val r = one.related.mapNotNull { ours[it] }.filter { it != id }.distinct()
            val moreF = f.filter { it !in was.folders && !heardOf(z.folders, g.folders, it, "f") }; val moreR = r.filter { it !in was.related && !heardOf(z.related, g.related, it, "r") }
            fun kept(here: List<String>, gave: Set<String>, there: List<String>) = if (whole) here.filter { it !in gave || it in there } else here
            val tags = was.tags.filter { x -> !whole || !x.zotero || x.name !in z.tags || x.name in t } + one.tags.filter { x -> !was.tagged(x.name) && !heardOf(z.tags, g.tags, x.name, "t") && echo.none { e -> e.tags.any { it.name == x.name } } }
            val notes = ArrayList(was.notes); val hn = LinkedHashMap(if (whole) z.notes else g.notes)
            for (n in one.notes) {
                val mark = mark(n.text); val named1 = n.from.startsWith("zotero/") || n.id.isNotEmpty() && n.from == n.id; val words = WORDS + mark(flat(n.text))
                val i = if (n.from.isEmpty()) -1 else notes.indexOfFirst { it.from == n.from || (named1 && it.id == n.from) }
                val before = hn[n.from] ?: if (whole && i >= 0 && notes[i].html.isNotEmpty() && NoteText.plain(notes[i].html) == notes[i].text) mark(notes[i].text) else null
                if (i >= 0) {
                    // changed there and left alone here. (Written in a file later than it is here, and nobody knows from what: both are kept.)
                    if (mark(notes[i].text) == mark) {} else if (mark != before && mark(notes[i].text) == before) notes[i] = notes[i].copy(text = n.text, html = n.html, changed = n.changed)
                    else if (!whole && before == null && n.changed > notes[i].changed && notes.none { flat(it.text) == flat(n.text) }) notes += n.copy(id = newId("n-") { x -> notes.any { it.id == x } }, from = "", changed = n.changed.ifEmpty { now })
                }
                else if ((if (n.from.isEmpty()) whole || !heardOf(emptySet(), g.notes.keys, words, "-") && !(!again && id !in fresh && elsewhere("w/$id", "n/" + wordsId(n.text))) else !heardOf(z.notes.keys, g.notes.keys, n.from, "-") && !(!again && id !in fresh && elsewhere("w/$id", "n/" + noteName(n.from, n.text)))) && notes.none { flat(it.text) == flat(n.text) } && echo.none { e -> e.notes.any { flat(it.text) == flat(n.text) } }) notes += n.copy(id = n.id.ifEmpty { noteName(n.from, n.text) }.takeIf { x -> x.isNotEmpty() && notes.none { it.id == x } } ?: newId("n-") { x -> notes.any { it.id == x } }, changed = n.changed.ifEmpty { now })
                if (n.from.isNotEmpty()) hn[n.from] = mark else if (!whole) hn[words] = mark
            }
            if (whole) { val there = one.notes.map { it.from }.toSet(); notes.removeAll { it.from in hn && it.from !in there && mark(it.text) == hn[it.from] }; hn.keys.retainAll { it in there } }
            val linked = ArrayList(was.files); val hp = LinkedHashMap(if (whole) z.files else g.files)
            for (x in one.files) {
                val k = x.from.ifEmpty { x.path }; val i = linked.indexOfFirst { it.from.ifEmpty { it.path } == k }
                if (i >= 0) {
                    if (x.path != hp[k] && linked[i].path == hp[k]) linked[i] = linked[i].copy(path = x.path)
                    // what names its content comes over where this device cannot read the file itself (a phone: the path is the computer's)
                    if (x.hash.isNotEmpty() && x.hash != linked[i].hash && (linked[i].hash.isEmpty() || !java.io.File(linked[i].path).isFile)) linked[i] = linked[i].copy(hash = x.hash, size = x.size)
                } else if (!heardOf(z.files.keys, g.files.keys, k, "file") && linked.none { it.path == x.path }) linked += x
                hp[k] = x.path
            }
            if (whole) { val there = one.files.map { it.from.ifEmpty { it.path } }.toSet(); linked.removeAll { val k = it.from.ifEmpty { it.path }; k in hp && k !in there && it.path == hp[k] }; hp.keys.retainAll { it in there } }
            val next = About((kept(was.folders, z.gaveFolders, f) + moreF + (if (into.isNotEmpty() && into !in was.folders && into !in f) listOf(into) else emptyList())).distinct(), tags.distinctBy { it.name }, notes, linked, (kept(was.related, z.gaveRelated, r) + moreR).distinct())
            if (next != was) { /* a work that has only just come in is said as added, not as brought up to date too */ if (id !in fresh) { moved++; movedIds += id }; if (next.isEmpty) about.remove(id) else about[id] = next }
            if (whole) { if (f.isNotEmpty() || t.isNotEmpty() || hn.isNotEmpty() || hp.isNotEmpty() || r.isNotEmpty() || hk in hw) hw[hk] = Heard(f, t, hn, hp, r, z.gaveFolders.filterTo(LinkedHashSet()) { it in f } + moreF, z.gaveRelated.filterTo(LinkedHashSet()) { it in r } + moreR) }
            else { val h = files[id] ?: FromFiles(); val n = h.copy(folders = h.folders + f, tags = h.tags + t, notes = hn, files = hp, related = h.related + r); if (n != h) files[id] = n }
        }
        a = a.copy(folders = folders)
        // notes standing alone: one that is news comes in, one changed there and left alone here is brought up to date,
        // one deleted here stays deleted, and one gone in Zotero goes here while nobody changed it
        val loose = ArrayList(a.loose); val hl = LinkedHashMap(if (whole) heard.loose else heard.looseFiles); val other = if (whole) heard.looseFiles else heard.loose; var notes = 0
        for (l in from.loose) {
            val n = l.note; val k = n.from; val mark = mark(n.text); val i = if (k.isEmpty()) -1 else loose.indexOfFirst { it.note.from == k || it.note.id == k }
            val f = l.folders.mapNotNull { own[it]?.ifEmpty { null } }.distinct()
            if (i >= 0) { if (mark != hl[k] && mark(loose[i].note.text) == hl[k]) { loose[i] = loose[i].copy(note = loose[i].note.copy(text = n.text, html = n.html, changed = n.changed)); notes++ } }
            else if (((k !in hl && k !in other && !elsewhere("l/${zoteroId("n-", k)}", "")) || again) && loose.none { flat(it.note.text) == flat(n.text) }) { loose += Loose(n.copy(id = n.id.ifEmpty { zoteroId("n-", k) }.takeIf { x -> x.isNotEmpty() && loose.none { it.note.id == x } } ?: newId("n-") { x -> loose.any { it.note.id == x } }, changed = n.changed.ifEmpty { now }), f, l.tags); notes++ }
            if (k.isNotEmpty()) hl[k] = mark
        }
        if (from.looseWhole) { val there = from.loose.map { it.note.from }.toSet(); loose.removeAll { val k = it.note.from; k in hl && k !in there && mark(it.note.text) == hl[k] }; hl.keys.retainAll { it in there } }
        if (loose != a.loose) a = a.copy(loose = loose)
        // preprints that are one work with their article there are one here too, unless the person said here that they are two
        if (from.versions.isNotEmpty() || from.apart.isNotEmpty()) {
            val v = LinkedHashMap(a.versions); var apart = a.apart
            for (p in from.apart) p.split('\t').mapNotNull { ours[it] }.takeIf { it.size == 2 }?.let { (x, y) -> if (x != y && v[x]?.of != y && v[y]?.of != x) apart = apart + Version.apart(x, y) }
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
        val h = heard.copy(works = if (hw == heard.works) heard.works else hw, folders = if (hf == heard.folders) heard.folders else hf, came = if (files == heard.files) heard.came else Came(files), loose = if (!whole || hl == heard.loose) heard.loose else hl, looseFiles = if (whole || hl == heard.looseFiles) heard.looseFiles else hl)
        return Placing(a.copy(about = if (about == a.about) a.about else about, colours = if (from.colours.keys.all { it in a.colours }) a.colours else a.colours + from.colours.filterKeys { it !in a.colours }), made, moved,
            if (h == this.heard) this.heard else h, notes, movedIds, renamed, reparented, goneFolders, keptFolders, details)
    }
    /**
     * THE ID OF WHAT IS ZOTERO'S (a collection, a note), made of Zotero's own key for it: two devices that read the same
     * Zotero name it alike without asking each other, as its works are (the seventh walk, 1: ids made by chance on each
     * doubled 31 folders the first time both had read it). "" for what is not Zotero's.
     */
    /** The id of a folder by the key its source has for it: Zotero's collection by Zotero's key, a .bib's group (which has a name and nothing else) by its path; "" for any other. */
    internal fun sourceId(key: String, path: List<String>): String = if (key.startsWith("path/")) "f-p" + hex(Platform.sha256("path\n" + path.joinToString("\n")), 8) else zoteroId("f-", key)
    private fun sourceOf(key: String): String = when { key.startsWith("zotero/") -> "zotero"; key.startsWith("path/") -> "path"; key.startsWith("f-") -> "ours"; else -> key.substringBefore('/') }
    /** The id of a note that no source names: made of its words, so two devices that each hold it name it alike. */
    internal fun wordsId(text: String): String = "n-e" + mark(flat(text))
    /** The id of a note as its source names it: Zotero's key, the name a file gave it (a .bib's or a RIS file's note is named by the words it came with), or its words. The same on every device that reads the same source. */
    internal fun noteName(from: String, text: String): String = zoteroId("n-", from).ifEmpty { if (from.isEmpty()) wordsId(text) else "n-s" + hex(Platform.sha256("note\n$from"), 8) }
    /** The name a file's reader gives a note today, for one read by the released version, which called every note of a .bib alike ("bib/annotation"): by its words as the file had them ([words]: their mark). */
    private fun sourceName(from: String, words: String): String = if (from == "bib/annotation") "bib/$words" else from
    private fun hex(b: ByteArray, n: Int): String = b.take(n).joinToString("") { ((it.toInt() and 0xff) + 0x100).toString(16).substring(1) }
    internal fun zoteroId(letter: String, key: String): String = if (!key.startsWith("zotero/") || key.length < 8) "" else letter + "z" + Platform.sha256(key).take(8).joinToString("") { ((it.toInt() and 0xff) + 0x100).toString(16).substring(1) }
    /** Works another device deleted or merged that are not here, by id, each with what it was (empty where nobody kept that) ([LibrarySync] sets it). */
    internal var goneThere: () -> Map<String, Map<String, Any?>> = { emptyMap() }
    /** Whether the other devices' lines say that a row was deleted, or [key] taken off it, by a person ([LibrarySync] sets it). */
    internal var elsewhere: (row: String, key: String) -> Boolean = { _, _ -> false }
    /** Zotero's collections by its key for each, and the folder each is here: said to the other devices, who may have made another of it. */
    internal fun zoteroHeard(): Map<String, String> = heard.folders.filterKeys { it.startsWith("zotero/") }.mapValues { it.value.id }

    /**
     * WHAT TWO DEVICES EACH MADE OF ONE THING OF ZOTERO'S IS ONE ([LibrarySync]): folders ([into]: the one that goes and the one
     * that stays), with everything filed in either, the folders inside, and what a saved search names; and notes with one key
     * of Zotero's, on a work or alone. Of two notes that say the same one stays; one that only repeats what Zotero says
     * gives way to the one that was written on; two that were both written on both stay, the second as the person's own.
     */
    internal fun oneOfEach(into: Map<String, String>): Pair<Int, Int> {
        val a = arranged; fun f(i: String) = into[i] ?: i
        val here = a.folders.map { it.id }.toSet(); val gone = into.filter { (k, v) -> k in here && v in here && k != v }.keys
        fun l(x: List<String>) = if (x.none { it in gone }) x else x.map(::f).distinct()
        fun <T> twice(all: List<T>, note: (T) -> Note, own: (T) -> T, heardOf: (String) -> String?): List<T> {
            val by = all.groupBy { note(it).from }.filter { (k, v) -> k.startsWith("zotero/") && v.size > 1 }; if (by.isEmpty()) return all
            val out = ArrayList<T>(all.size)
            for (x in all) { val g = by[note(x).from]; if (g == null) { out += x; continue }
                val said = heardOf(note(x).from); fun plain(n: Note) = mark(n.text) == said || n.html.isNotEmpty() && flat(NoteText.plain(n.html)) == flat(n.text)
                val sorted = g.sortedWith(compareBy({ plain(note(it)) }, { note(it).id != zoteroId("n-", note(it).from) }, { note(it).id })); val stay = sorted.first()
                if (x === stay) out += x else if (!plain(note(x)) && g.none { it !== x && flat(note(it).text) == flat(note(x).text) && sorted.indexOf(it) < sorted.indexOf(x) }) out += own(x) }
            return out }
        // (and what says the same words twice on one work, from before notes of a file were named alike on every device: the one a source names stays, else the smaller name)
        fun once(l: List<Note>): List<Note> { if (l.size < 2 || l.map { mark(it.text) }.let { it.size == it.toSet().size }) return l
            val stay = l.groupBy { mark(it.text) }.values.mapTo(HashSet()) { g -> g.minWith(compareBy({ it.id != noteName(it.from, it.text) }, { it.id })).id }; return l.filter { it.id in stay } }
        var notes = 0; val about = LinkedHashMap<String, About>(a.about.size)
        for ((id, x) in a.about) { val n = if (x.notes.size < 2) x.notes else once(twice(x.notes, { it }, { it.copy(from = "") }) { k -> heard.works[id]?.notes?.get(k) }).let { if (it == x.notes) x.notes else it }; notes += x.notes.size - n.size
            about[id] = if (n === x.notes && l(x.folders) === x.folders) x else x.copy(folders = l(x.folders), notes = n) }
        val loose = twice(a.loose, { it.note }, { it.copy(note = it.note.copy(from = "")) }) { heard.loose[it] }.map { if (l(it.folders) === it.folders) it else it.copy(folders = l(it.folders)) }; notes += a.loose.size - loose.size
        if (gone.isEmpty() && notes == 0 && about.all { (k, v) -> a.about[k] === v } && loose == a.loose) { val hf = heard.folders.mapValues { (_, h) -> if (h.id in into) h.copy(id = f(h.id)) else h }; if (hf != heard.folders) change(heard = heard.copy(folders = hf)); return 0 to 0 }
        // the name a person gave to one of the two is the name; the folders inside go with it
        val heardName = heard.folders.values.associate { it.id to it.name }
        val folders = a.folders.filter { it.id !in gone }.map { x -> val named = if (x.name != heardName[x.id] && heardName[x.id] != null) x.name else a.folders.firstOrNull { o -> o.id in gone && f(o.id) == x.id && heardName[x.id] != null && o.name != heardName[x.id] }?.name ?: x.name
            x.copy(name = named, parent = f(x.parent).takeIf { it != x.id }.orEmpty(), find = x.find?.let { q -> if (q.folder in gone) q.copy(folder = f(q.folder)) else q }) }
        fun h(x: Heard) = if (l(x.folders) === x.folders && x.gaveFolders.none { it in into }) x else x.copy(folders = l(x.folders), gaveFolders = x.gaveFolders.mapTo(LinkedHashSet(), ::f))
        change(arranged = a.copy(folders = folders, about = about, loose = loose, versions = a.versions.mapValues { (_, v) -> if (v.gaveFolders.any { it in gone }) v.copy(gaveFolders = l(v.gaveFolders)) else v }),
            heard = heard.copy(folders = heard.folders.mapValues { (_, x) -> if (x.id in into) x.copy(id = f(x.id)) else x }, works = heard.works.mapValues { h(it.value) }))
        return gone.size to notes
    }

    private fun mark(text: String): String = Platform.sha256(text).take(6).joinToString("") { ((it.toInt() and 0xff) + 0x100).toString(16).substring(1) }
    /** The words of a note without how its lines were broken: a file that cannot hold paragraphs brings back the same note, not a second one. */
    private fun flat(text: String): String = text.filter { !it.isWhitespace() }
    private fun writeHeard() {
        dir.mkdirs()
        fun work(folders: Collection<String>, tags: Collection<String>, notes: Map<String, String>, files: Map<String, String>, related: Collection<String>) = LinkedHashMap<String, Any?>().also { o ->
            if (folders.isNotEmpty()) o["folders"] = folders.toList(); if (tags.isNotEmpty()) o["tags"] = tags.toList(); if (notes.isNotEmpty()) o["notes"] = notes; if (files.isNotEmpty()) o["files"] = files; if (related.isNotEmpty()) o["related"] = related.toList() }
        // (last the one that says the others are there: a stop in between leaves what was heard before, not half of what is heard now)
        if (cameKept !== heard.came) { cameKept = heard.came; if (heard.files.isNotEmpty() || cameFile.exists()) saveLong(cameFile) { to -> Json.write(heard.files.entries.asSequence().map { (id, h) -> linkedMapOf<String, Any?>("id" to id) + work(h.folders, h.tags, h.notes, h.files, h.related).also { o -> if (h.said.isNotEmpty()) o["said"] = h.said.map { linkedMapOf("key" to it.key, "work" to it.csl, "seen" to it.marks) }; h.zotero?.let { o["zotero"] = it }; if (h.took.isNotEmpty()) o["took"] = h.took.toList() } }, to) } }
        if (saidKept !== heard.said) { saidKept = heard.said; if (heard.said.isNotEmpty() || saidFile.exists()) saveLong(saidFile) { to -> Json.write(heard.said.entries.asSequence().map { (id, c) -> if (Json.text(c["id"]) == id) c else c + ("id" to id) }, to) } }
        saveLong(heardFile) { Json.write(linkedMapOf("form" to 2, "read" to heard.wasRead, "old" to heard.old, "mine" to heard.mine.toList(), "notes" to heard.loose, "file-notes" to heard.looseFiles, "folders" to heard.folders.mapValues { (_, f) -> linkedMapOf("id" to f.id, "name" to f.name, "in" to f.parent) },
            "asked" to heard.asked.map { q -> linkedMapOf<String, Any?>("old" to q.old).also { o -> if (q.new.isNotEmpty()) o["new"] = q.new; if (q.says.isNotEmpty()) o["says"] = q.says; if (q.maybe) o["maybe"] = true } },
            "works" to Json.Entries(heard.works.entries.asSequence().map { (k, h) -> k to work(h.folders, h.tags, h.notes, h.files, h.related).also { o -> if (h.gaveFolders.isNotEmpty()) o["gave"] = h.gaveFolders.toList(); if (h.gaveRelated.isNotEmpty()) o["gave-related"] = h.gaveRelated.toList() } })), it) }
    }

    /** What an earlier version kept of what a file called a work when it came: such a work came from a file, and is as that file gave it while [Item.edited] is not said. */
    private fun came(i: Item) = Json.text(Json.obj(Json.obj(i.csl["custom"])?.get(OURS))?.get("came"))
    /** An identity for a work: made here, by chance alone, for good. Nothing about the work is in it. */
    private fun newWork(): String = generateSequence { OWN + (1..16).map { "23456789abcdefghijkmnpqrstuvwxyz"[Platform.randomBelow(32)] }.joinToString("") }.first { it !in items && it !in bin && it !in removed }

    private fun custom(raw: Map<String, Any?>, added: String, edited: Boolean): Map<String, Any?> {
        val old = Json.obj(raw["custom"])?.let { LiveField.strings(it) } ?: emptyMap()
        // what Zotero says of it stays with it: the day it was added there (the earlier day stands), the day it was changed there, its address in Zotero
        val theirs = Json.obj(old[OURS]); val day = Json.text(theirs?.get("added")).takeIf { it.isNotEmpty() && (added.isEmpty() || it < added) } ?: added
        return old + (OURS to (linkedMapOf<String, Any?>("added" to day).also { if (edited) it["edited"] = true; Json.text(theirs?.get("came")).let { c -> if (c.isNotEmpty()) it["came"] = c }; for (k in ThreeWay.MARKS) theirs?.get(k)?.let { v -> it[k] = v } }))
    }

    /**
     * Works that are Zotero's (their id is an address there, or they were known for one of Zotero's) and that Zotero's
     * folder did not have at the last reading: deleted there, or put in its trash. They stay here until the person
     * deletes them. Empty while Zotero's folder was never read.
     */
    fun goneFromZotero(): List<Item> = if (!heard.wasRead) emptyList() else items.values.filter { it.id !in heard.said && it.id !in heard.mine && ZoteroKnown.address(it) != null }
    /** [ids], gone from Zotero, are the person's own from now on: they stay as they are and are no longer listed as gone. Should Zotero have one again, it is Zotero's again. */
    fun keepAsMine(ids: Set<String>) { val m = heard.mine + ids.filter { it in items }; if (m != heard.mine) change(heard = heard.copy(mine = m)) }
    /** [keepAsMine] taken back: they are listed as no longer in Zotero again. */
    fun unkeepMine(ids: Set<String>) { val m = heard.mine - ids; if (m != heard.mine) change(heard = heard.copy(mine = m)) }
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
    /** The folders that are Zotero's collections or libraries, by their id here. */
    internal fun zoteroFolders(): Set<String> = heard.folders.entries.filter { it.key.startsWith("zotero/") }.mapTo(HashSet()) { it.value.id }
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
    fun keepCsl(id: String?, csl: Map<String, Any?>, now: String, about: About = About(), /** The id a new one gets, chosen when it was begun ([freshId]); one that is here already under it is that one. */ fresh: String = ""): Item {
        val old = id?.let { items[it] } ?: if (id == null) items[fresh] else null
        val at = old?.id ?: fresh.takeIf { ZoteroAddress.lasting(it) != null && it !in bin && it !in removed } ?: newWork()
        val item = Item(csl + ("id" to at) + ("custom" to custom(csl, old?.added ?: now, old != null)))
        keptChange = change(LinkedHashMap(items).also { it[at] = item }, if (about.isEmpty) arranged else arranged.with(at, about), removed = removed - at)
        return item
    }

    /** Puts works in the bin, with their folders, tags and notes; [undo] with what this returns, or [restore], brings them back. */
    fun remove(ids: Collection<String>, now: String = ""): Change {
        val gone = ids.filter { it in items }; if (gone.isEmpty()) return Change(state(), state())
        val bin = LinkedHashMap(bin); for (i in gone) { bin.remove(i); bin[i] = Binned(items.getValue(i), now, arranged.of(i)) }
        val set = gone.toSet()
        return change(LinkedHashMap(items).also { m -> set.forEach { m.remove(it) } }, arranged.copy(about = arranged.about - set), bin, removed + set + marksOf(set))
    }
    /** The addresses in Zotero of works that stand here under a name of their own: deleted, they are deleted under both. */
    private fun marksOf(ids: Collection<String>): Set<String> = ids.mapNotNullTo(HashSet()) { i -> items[i]?.let(ZoteroKnown::markOf)?.takeIf { it.isNotEmpty() } }
    fun putBack(c: Change) { undo(c) }

    /** Out of the bin and back where they stood; a folder that is gone since is left out. */
    fun restore(ids: Collection<String>): Change {
        val back = ids.mapNotNull { bin[it] }; val there = arranged.folders.map { it.id }.toSet(); val set = back.map { it.item.id }.toSet()
        var a = arranged.copy(same = arranged.same - set)
        for (b in back) b.about.copy(folders = b.about.folders.filter { it in there }).let { if (!it.isEmpty) a = a.with(b.item.id, it) }
        return change(LinkedHashMap(items).also { m -> for (b in back) m[b.item.id] = b.item }, a, bin - set, removed - set - back.mapTo(HashSet()) { ZoteroKnown.markOf(it.item) })
    }
    /** Out of the bin for good ([ids] null: all of it). They stay out when their library is brought in again. */
    fun empty(ids: Collection<String>? = null): Change = change(bin = if (ids == null) emptyMap() else bin - ids.toSet())

    /** What a file raised and nobody has answered: each as long as both works stand, were not said to be two, and it still makes a difference. */
    fun questions(): List<Correction> = if (heard.asked.isEmpty()) emptyList() else heard.asked.filter { !it.maybe }.mapNotNull(::shown).distinctBy { it.name }
    /** The pairs among them that are shown with the works that may be the same ([Doubles.groups]). */
    fun askedPairs(): List<Pair<String, String>> = heard.asked.filter { it.maybe }.mapNotNull { q -> val a = standing(q.old); val b = standing(q.new); if (a == null || b == null || a == b) null else a to b }
    private fun shown(q: Question): Correction? {
        val at = standing(q.old) ?: return null; val was = items.getValue(at); val type = Json.text(was.csl["type"]); fun say(k: String, v: Any?) = Fields.show(k, v).take(120)
        fun line(k: String, v: Any?) = "${Fields.label(type, k)}: ${was.csl[k]?.let { "“${say(k, it)}”" } ?: "nothing"}, the file says “${say(k, v)}”"
        if (q.new.isEmpty()) { val l = q.says.filter { (k, v) -> v != null && Same.line(v) != was.csl[k]?.let(Same::line) }; return if (l.isEmpty()) null else Correction(at, "", was.work.label(), l.map { (k, v) -> line(k, v) }, q) }
        val to = standing(q.new) ?: return null; if (to == at || Version.apart(at, to) in arranged.apart) return null
        val now = items.getValue(to); val m = corrected(heard.files, was, now)
        return Correction(at, to, was.work.label(), m.took.map { line(it, now.csl[it]) } + m.kept.map { k -> "${Fields.label(type, k)}: stays “${say(k, was.csl[k])}” as you have it, the file says “${say(k, now.csl[k])}”" }, q)
    }

    /**
     * The person has said: [take], and each of [some] is put right as the file says, else all stands as it is. Either way it is
     * not asked again; as one act, which can be taken back.
     */
    fun answer(some: List<Correction>, take: Boolean, now: String = ""): Change {
        val before = state(); val said = some.map { it.question }.toSet(); val (pairs, fields) = some.partition { it.new.isNotEmpty() }
        held = null; quiet = true
        try {
            if (take) { putRight(pairs.map { it.old to it.new }, now)
                for (c in fields) { val i = items[c.old] ?: continue; keepCsl(c.old, i.csl + c.question.says.filterValues { it != null }, now) } }
            else arranged = arranged.copy(apart = arranged.apart + pairs.map { Version.apart(it.old, it.new) })
        } finally { quiet = false }
        val after = state(); items = before.items; arranged = before.arrangement; bin = before.bin; removed = before.removed; val h = after.heard as AllHeard; heard = before.heard as AllHeard
        // (what the person took from the file is theirs from now on: it reads as the file says, and at the first meeting of devices it must
        // stand over what another device still holds from the older file, as everything the person did does)
        val took = if (!take) emptyMap() else fields.filter { it.old in after.items && it.old in h.files }.groupBy({ it.old }, { it.question.says.filterValues { v -> v != null }.keys })
        val came = if (took.isEmpty()) h.came else Came(HashMap(h.files).also { m -> for ((id, l) in took) m[id] = m.getValue(id).let { f -> f.copy(took = f.took + l.flatten()) } })
        return change(after.items, after.arrangement, after.bin, after.removed, h.copy(asked = h.asked.filter { it !in said }, came = came))
    }

    /** What the entry [now] makes of the work [was], as a file that comes again does: what was changed here stays. */
    private fun corrected(files: Map<String, FromFiles>, was: Item, now: Item): FileWay.Out { val key = files[now.id]?.said?.firstOrNull()?.key
        return FileWay.merge(files[was.id]?.said?.firstOrNull { it.key == key }?.csl ?: was.csl.takeIf { !was.edited }, emptyList(), now.csl, was.csl) }
    /**
     * The person said it: each second work is the first, put right in the file ([Brought.asks]). The first keeps its place,
     * its notes, tags and folders and what was changed on it here, and takes what the file says now; the second goes.
     */
    fun putRight(pairs: List<Pair<String, String>>, now: String = ""): Change {
        if (pairs.isEmpty()) return state().let { Change(it, it) }
        val outer = quiet; val before = state(); val files = HashMap(heard.files); held = null; quiet = true
        try { for ((o, w) in pairs) { val a = items[o] ?: continue; val b = items[w] ?: continue; if (o == w) continue
            val csl = corrected(files, a, b).csl; merge(o, listOf(w), now); items = LinkedHashMap(items).also { it[o] = Item(csl) }; bin = bin - w
            files.remove(w)?.let { x -> val f = files[o] ?: FromFiles(); val keys = x.said.map { it.key }.toSet()
                files[o] = f.copy(said = (x.said.map { s -> s.copy(marks = (s.marks + f.said.filter { it.key == s.key }.flatMap { it.marks }).distinct().take(6)) } + f.said.filter { it.key !in keys }).take(6)) }
            // (what the answer changed in the first is what the person took from the file: theirs, as in [answer], also once the second is no longer known as one with it)
            val took = csl.keys.filter { k -> k != "id" && k != "custom" && csl[k] != a.csl[k] }; if (took.isNotEmpty()) files[o]?.let { f -> files[o] = f.copy(took = f.took + took) } } }
        finally { quiet = outer }
        val after = state(); items = before.items; arranged = before.arrangement; bin = before.bin; removed = before.removed
        return change(after.items, after.arrangement, after.bin, after.removed, heard.copy(came = Came(files)))
    }

    /** [others] become one with [into]: what only they know goes to it, they go to the bin, and what comes in under their names finds it. */
    fun merge(into: String, others: Collection<String>, now: String = ""): Change {
        val keep = items[into] ?: return Change(state(), state()); val gone = others.filter { it != into && it in items }; if (gone.isEmpty()) return Change(state(), state())
        fun placed(i: String) = items.getValue(i).let { Placed(it.csl, it.work, arranged.of(i)) }
        val (csl, about) = Doubles.merged(placed(into), gone.map(::placed))
        val set = gone.toSet(); val bin = LinkedHashMap(bin); for (i in gone) { bin.remove(i); bin[i] = Binned(items.getValue(i), now, arranged.of(i)) }
        val item = Item(csl + ("custom" to custom(csl, gone.map { items.getValue(it).added }.plus(keep.added).filter { it.isNotEmpty() }.minOrNull() ?: "", true)))
        val related = arranged.about.mapValues { (k, a) -> if (a.related.none { it in set }) a else a.copy(related = a.related.map { if (it in set) into else it }.distinct().filter { it != k }) }
        return change(LinkedHashMap(items).also { m -> m[into] = item; set.forEach { m.remove(it) } }, arranged.copy(about = related - set, same = arranged.same.mapValues { if (it.value in set) into else it.value } + gone.associateWith { into } + marksOf(gone).associateWith { into },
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
    fun placed(): List<Placed> { val had = placedAs; val out = LinkedHashMap<String, Placed>(items.size * 4 / 3 + 1)
        for ((id, i) in items) { val a = arranged.of(id); out[id] = had[id]?.takeIf { it.csl === i.csl && it.about == a } ?: Placed(i.csl, i.work, a) }
        placedAs = out; return out.values.toList() }
    private var placedAs: Map<String, Placed> = emptyMap(); private var pairsAt: Triple<Any, Any, List<VersionPair>>? = null

    /**
     * Preprints with what looks like, or is, their published version, among works that are not one yet and were not said
     * to be two. [VersionPair.sure] ones are stated by the works themselves; the rest are guesses by rule, to be asked.
     */
    fun versionPairs(): List<VersionPair> { pairsAt?.let { (i, a, l) -> if (i === items && a === arranged) return l }
        return Preprints.pairs(placed()) { pre, pub -> pre in arranged.versions || pub in arranged.versions || Version.apart(pre, pub) in arranged.apart }.also { pairsAt = Triple(items, arranged, it) } }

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
        val some = some(ids)
        if (name.lowercase().let { it.endsWith(".bib") || it.endsWith(".bibtex") }) return BibTex.write(some.map { if (it.work.key == it.id) it.work.copy(key = "") else it.work })
        return Json.write(if (arranged) carried(some, ids == null) else some.map(::plain))
    }
    private fun some(ids: Collection<String>?): List<Item> = if (ids == null) items.values.toList() else ids.mapNotNull { items[it] }
    private fun plain(i: Item): Map<String, Any?> = (Json.obj(i.csl["custom"])?.let { LiveField.strings(it) - OURS } ?: emptyMap()).let { c -> if (c.isEmpty()) i.csl - "custom" else i.csl + ("custom" to c) }
    private fun carried(some: List<Item>, whole: Boolean) = Carried.write(some.map(::plain), if (whole) this.arranged else this.arranged.copy(loose = emptyList()), added = { items[it]?.added.orEmpty() }, more = ::told) { marks.of(it) }

    /** What a file of our own says of a work beyond the work: that the person changed it, which item of Zotero's it is, and what Zotero said where they did, so that Zotero read on another computer takes back nothing of theirs there. */
    private fun told(id: String): Map<String, Any?> { val i = items[id] ?: return emptyMap(); val o = LinkedHashMap<String, Any?>(); if (i.edited) o["edited"] = true
        ZoteroKnown.markOf(i).let { if (it.isNotEmpty()) o["zotero"] = it }
        heard.said[id]?.let { s -> o[ThreeWay.SAID] = (s.keys + i.csl.keys).filter { it != "id" && it != "custom" && Json.line(s[it]) != Json.line(i.csl[it]) }.associateWith { s[it] ?: "" } }
        return o }
    /** The library, or [ids] of it, in the form [how] names. */
    fun export(how: Out, ids: Collection<String>? = null): String = StringBuilder().also { export(how, ids, it) }.toString()
    /** The same, written to [out] as it is made: a library of any size goes out in the memory one work takes. */
    fun export(how: Out, ids: Collection<String>?, out: Appendable) {
        val some = some(ids)
        if (how == Out.EVERYTHING) return Json.write(carried(some, ids == null), out)
        val items = some.map(::plain)
        // the works alone, with their tags where CSL has a place for them
        if (how == Out.CSL) return Json.write(items.map { Carried.withKeywords(it, arranged.of(Json.text(it["id"])).tags) }, out)
        // only the folders that hold something of it, and those they stand in
        val a = if (ids == null) arranged else { val set = ids.toSet(); val used = set.flatMap { arranged.of(it).folders }.toSet(); val keep = HashSet<String>(); for (f in used) { var x = arranged.folder(f); while (x != null && keep.add(x.id)) x = arranged.folder(x.parent) }; arranged.copy(folders = arranged.folders.filter { it.id in keep }) }
        when (how) { Out.RDF -> ZoteroRdf.write(items, a, out); Out.RIS -> RisFull.write(items, a, out); Out.BIBTEX -> BibLatex.write(items, a, true, out); else -> BibLatex.write(items, a, false, out) }
    }

    /** A file that set out to be [kind] and cannot be read as that: [why], with the line where one can be named. */
    class Unread(val kind: String, val why: String) : Json.Bad("it does not read as $kind ($why)")

    companion object {
        /** An id for a work whose form is only begun. */
        fun freshId(): String = OWN + (1..16).map { "23456789abcdefghijkmnpqrstuvwxyz"[Platform.randomBelow(32)] }.joinToString("")
        private const val OURS = Carried.OURS
        /** How the identities made here begin; what follows is sixteen letters by chance ([newWork]), or, from before 2026-12-25, eight made of what a file said. */
        internal const val OWN = "eureferences/"
        /** How what a file said of a note without a name of its own is kept ([FromFiles.notes]): by its words. */
        private const val WORDS = "text/"
        /**
         * THE IDENTITY OF A WORK THAT CAME AS AN ENTRY OF A FILE: made of the entry itself ([mark], the twelve letters every entry a
         * file gave is remembered by), so two devices that bring in the same file name its works alike without asking each other, as
         * Zotero's address does for Zotero's. Sixteen letters like one made by chance; nothing of it is read back.
         */
        internal fun entryId(mark: String): String { val b = Platform.sha256("entry $mark"); var bits = 0L; var have = 0; var at = 0; val out = StringBuilder(OWN)
            while (out.length < OWN.length + 16) { if (have < 5) { bits = (bits shl 8) or (b[at++].toLong() and 0xff); have += 8 }; out.append("23456789abcdefghijkmnpqrstuvwxyz"[((bits shr (have - 5)) and 31).toInt()]); have -= 5 }
            return out.toString() }
        /** From before works had an identity: a second work of one key stood under the key and a number. */
        private val BESIDE = Regex("/\\d+$")
        private val COUNTED = Regex("-\\d+$")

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
            if (lower.endsWith(".rdf") || (start.startsWith("<") && "<rdf:RDF" in start.take(3000))) return kind("a Zotero RDF export") { ZoteroRdf.read(text, beside).of(Out.RDF) }
            if (lower.endsWith(".xml") || EndNote.looksXml(start)) return kind("an EndNote XML export") { EndNote.xml(text) }
            if (lower.endsWith(".json") || (start.startsWith("[") && start.endsWithJson()) || start.startsWith("{")) return kind("JSON") { json(text) }
            if (lower.endsWith(".bib") || lower.endsWith(".bibtex") || Regex("""(?m)^\s*@\w+\s*[{(]""").containsMatchIn(text)) return BibTex.gathered(text, beside).of(Out.BIBLATEX)
            if (lower.endsWith(".enw") || EndNote.looksTagged(text)) return EndNote.tagged(text)
            if (lower.endsWith(".nbib") || Medline.looks(text)) return Medline.read(text)
            if (lower.endsWith(".ris") || Regex("""(?m)^TY\s\s?-""").containsMatchIn(text)) return Ris.gathered(text).of(Out.RIS)
            // a table of a program's own is no list of references, though each of its lines has a name, a year and a title in it
            tableOf(start)?.let { throw Unread("a list of references", it) }
            // (an entry that goes on over lines set in, as a list printed in a paper stands, is one entry)
            val lines = ArrayList<String>(); for (l in start.lines()) if (l.isNotBlank()) { if (lines.isNotEmpty() && l[0].isWhitespace()) lines[lines.lastIndex] += " " + l.trim() else lines += l.trim() }
            val works = lines.filter { it.length > 20 }.map { it to RefList.parse(it).work }
            val (read, rest) = works.partition { (_, it) -> it.title.isNotEmpty() && (it.authors.isNotEmpty() || it.year != null) }; val not = rest.size
            // a work that came without a key gets its name from what it is, never from its place in the file
            return Gathered(read.map { (_, w) -> Gathered.One(CslJson.item(w).let { if (w.key.isEmpty()) it - "id" else it }) },
                left = if (not == 0 || read.isEmpty()) emptyList() else listOf(if (not == 1) "1 line was not recognised as a reference (a reference has a name or a year, and a title) and was left out." else "$not lines were not recognised as references (a reference has a name or a year, and a title) and were left out."),
                unread = if (read.isEmpty()) 0 else not, guessed = true, lines = read.map { it.first })
        }
        private fun tableOf(start: String): String? { val head = start.lineSequence().first(); val cells = head.split(if ('\t' in head) '\t' else ',').map { it.trim().trim('"').lowercase() }
            return if (cells.size >= 4 && "title" in cells && cells.any { it == "author" || it == "authors" || it == "item type" || it == "year" || it == "publication year" }) "it is a table (its first line names columns: ${cells.take(4).joinToString(", ") { "“$it”" }}…). The program that wrote it can export BibTeX, RIS or CSL JSON too, which say more and are read" else null }

        /**
         * CSL-JSON, as other programs really write it. A name or a date given as plain words is read ([CslLoose]); what is in the
         * list and is no work is called that and left out; and a file that is cut off or broken somewhere gives the whole
         * entries before that place, with the line where the reading stopped.
         */
        private fun json(text: String): Gathered {
            var cut: String? = null
            // Better BibTeX's own JSON has Zotero's fields, not CSL's: read as CSL each work would have a title and nothing else
            if (Regex("\"itemType\"\\s*:").containsMatchIn(text.take(20_000)) && Regex("\"creators\"\\s*:|\"itemKey\"\\s*:").containsMatchIn(text.take(20_000))) throw Unread("CSL JSON", "it is Better BibTeX's own JSON, which has Zotero's names for the fields. Export the same works as “Better CSL JSON” or “CSL JSON”, or read Zotero's folder")
            val all: List<*> = try { CslJson.items(text) } catch (e: Json.Bad) {
                val (whole, bad) = Json.listBefore(text) ?: throw e
                if (whole.none { Json.obj(it) != null }) throw e
                cut = cutOff(bad, whole.size)
                whole
            }
            return entries(all, cut)
        }
        /** The entries of a list as works, with what is said of those that are none; [bad]: where the reading of the file stopped. */
        internal fun entries(all: List<*>, bad: Json.Bad?): Gathered = entries(all, bad?.let { cutOff(it, all.size) })
        private fun cutOff(bad: Json.Bad, whole: Int) = "The file cannot be read from ${bad.message?.substringBefore(':') ?: "some line"} on (${bad.message?.substringAfter(": ")}): it may be cut off there. ${if (whole == 1) "The 1 whole entry" else "The $whole whole entries"} before that ${if (whole == 1) "was" else "were"} read; what comes after was not."
        private fun entries(all: List<*>, cut: String?): Gathered {
            val objects = all.mapNotNull { Json.obj(it) }.map { LiveField.strings(it) }; val not = all.size - objects.size
            val works = objects.filter(CslLoose::isWork).map(CslLoose::normal); val empty = objects.size - works.size
            val said = ArrayList<String>()
            if (not > 0) said += if (not == 1) "1 entry of the list is not a work (a work stands in { }): it could not be read." else "$not entries of the list are not works (a work stands in { }): they could not be read."
            if (empty > 0) said += if (empty == 1) "1 entry has neither a title nor an author: it is not a work, and was left out." else "$empty entries have neither a title nor an author: they are not works, and were left out."
            val odd = works.count { it["title"].let { t -> t != null && t !is String } }
            if (odd > 0) said += if (odd == 1) "1 work's title is not written as text (a number, or a list): it was taken as it reads." else "$odd works' titles are not written as text (a number, or a list): they were taken as they read."
            if (cut != null) said += cut
            val g = Carried.read(works).of(if (Carried.ofOurs(works)) Out.EVERYTHING else Out.CSL)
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

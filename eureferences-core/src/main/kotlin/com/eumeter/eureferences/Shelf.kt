package com.eumeter.eureferences

import java.io.File

/**
 * THE LIBRARY OF OUR OWN (Jim, 2026-12-15: go ahead): one file, `library.json`, in CSL-JSON, the format Zotero
 * and most reference managers read, so the person can take it elsewhere on any day without asking this program.
 * Every item is kept whole as it came (abstract, exact dates, fields nobody here reads). Beside it
 * `removed.json` names what the person deleted, so bringing Zotero in again does not bring that back.
 *
 * Not safe for two threads at once: a host calls it from one place. [save] writes a file whole or not at all
 * (hosts pass eu-common's SafeFile, this module has no dependencies).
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

    /** What [bringIn] did, for a person. */
    class Brought(val added: Int, val updated: Int, val same: Int, val keptYours: Int, val alreadyHere: Int, val removedBefore: Int, val notWorks: Int) {
        fun words(): String {
            fun n(k: Int, one: String, many: String) = if (k == 0) null else "$k ${if (k == 1) one else many}"
            val parts = listOfNotNull(
                n(added, "work added", "works added"), n(updated, "updated", "updated"), n(same, "already here, unchanged", "already here, unchanged"),
                n(keptYours, "kept as you changed it", "kept as you changed them"), n(alreadyHere, "the same as a work you have", "the same as works you have"),
                n(removedBefore, "left out because you deleted it here", "left out because you deleted them here"), n(notWorks, "note or file that is not a work", "notes or files that are not works"),
            )
            return if (parts.isEmpty()) "There was nothing in it." else parts.joinToString(", ").replaceFirstChar { it.uppercase() } + "."
        }
    }

    /** The library could not be read. It is never written over in that state. */
    class Damaged(message: String) : Exception(message)

    private val file = File(dir, "library.json")
    private val removedFile = File(dir, "removed.json")
    private val items = LinkedHashMap<String, Item>()
    private val removed = LinkedHashSet<String>()
    private var held: ListLibrary? = null

    init {
        if (file.exists()) {
            val list = try { CslJson.items(file.readText()) } catch (e: Json.Bad) { throw Damaged("${file.path} cannot be read (${e.message}). Nothing was changed in it.") }
            for (o in list) { val m = Json.obj(o) ?: continue; put(m.entries.associate { it.key.toString() to it.value }) }
            if (items.size != list.size) throw Damaged("${file.path} holds ${list.size} entries and only ${items.size} of them can be told apart. Nothing was changed in it.")
        }
        if (removedFile.exists()) removed += try { Json.list(Json.parse(removedFile.readText())).map { Json.text(it) } } catch (e: Json.Bad) { emptyList() }
    }

    private fun put(csl: Map<String, Any?>): Item = Item(csl).also { require(it.id.isNotEmpty()) { "an item without an id" }; items[it.id] = it }

    /** Newest first. */
    fun all(): List<Item> = items.values.reversed()
    fun item(id: String): Item? = items[id]
    val size: Int get() = items.size

    /** The whole of it as a library to match against, made once and held until something changes. */
    fun library(): ListLibrary = held ?: ListLibrary(items.values.map { it.work }, items.values.associate { it.work to it.csl }).also { held = it }

    private fun write() {
        held = null
        dir.mkdirs()
        save(file, Json.write(items.values.map { it.csl }))
        save(removedFile, Json.write(removed.toList()))
    }

    /**
     * Works from a file or from Zotero. One with the id of a work here is that work, and is brought up to date unless
     * the person changed it here; one that is plainly the same work under another id is not added twice. [again]:
     * what was deleted here comes back too.
     */
    fun bringIn(from: List<Map<String, Any?>>, now: String, again: Boolean = false): Brought {
        var added = 0; var updated = 0; var same = 0; var kept = 0; var here = 0; var gone = 0; var none = 0
        val byDoi = HashMap<String, Item>(); val byTitle = HashMap<String, ArrayList<Item>>()
        fun index(i: Item) { if (i.work.doi.isNotEmpty()) byDoi[normalDoi(i.work.doi)] = i; byTitle.getOrPut(Names.fold(i.work.title)) { ArrayList() } += i }
        items.values.forEach(::index)
        for (raw in from) {
            val w = CslJson.sourced(listOf(raw)).first().first
            if (w.title.isEmpty() && w.authors.isEmpty()) { none++; continue }
            val id = Json.text(raw["id"]).takeIf { it.isNotEmpty() && !Regex("""\d+|work-\d+""").matches(it) } ?: ("eureferences/" + ZoteroAddress.made(w))
            val old = items[id]
            if (old != null) {
                val next = raw + ("id" to id) + ("custom" to custom(raw, old.added, false))
                when {
                    old.edited -> kept++
                    Json.line(next) == Json.line(old.csl) -> same++
                    else -> { index(put(next)); updated++ }
                }
                continue
            }
            if (id in removed && !again) { gone++; continue }
            val twin = (if (w.doi.isNotEmpty()) byDoi[normalDoi(w.doi)] else null)
                ?: byTitle[Names.fold(w.title)]?.firstOrNull { w.title.isNotEmpty() && it.work.year == w.year && it.work.kind() == w.kind() && Works.same(it.work, w, 0.95) }
            if (twin != null) { here++; continue }
            index(put(raw + ("id" to id) + ("custom" to custom(raw, now, false)))); removed -= id; added++
        }
        if (added + updated > 0) write()
        return Brought(added, updated, same, kept, here, gone, none)
    }

    private fun custom(raw: Map<String, Any?>, added: String, edited: Boolean): Map<String, Any?> {
        val old = Json.obj(raw["custom"])?.let { LiveField.strings(it) } ?: emptyMap()
        return old + (OURS to (linkedMapOf<String, Any?>("added" to added).also { if (edited) it["edited"] = true }))
    }

    /** A work the person typed ([id] null), or changed. What the form does not show of it stays as it was. */
    fun keep(id: String?, work: Work, now: String): Item {
        val old = id?.let { items[it] }
        val raw = if (old == null) CslJson.item(work) - "citation-key" else CslJson.changed(old.csl, work)
        val at = old?.id ?: generateSequence(0) { it + 1 }.map { "eureferences/" + ZoteroAddress.made(work) + if (it == 0) "" else "-$it" }.first { it !in items }
        val item = put(raw + ("id" to at) + ("custom" to custom(raw, old?.added ?: now, old != null)))
        removed -= at
        write()
        return item
    }

    /** Takes works out; [putBack] with what this returns undoes it. */
    fun remove(ids: Collection<String>): List<Map<String, Any?>> {
        val before = items.values.map { it.csl }
        for (id in ids) if (items.remove(id) != null) removed += id
        write()
        return before
    }

    /** The library as it was before a [remove]; what came in since stays. */
    fun putBack(before: List<Map<String, Any?>>) {
        val now = items.values.map { it.csl }
        items.clear()
        for (c in before) put(now.firstOrNull { it["id"] == c["id"] } ?: c)
        for (c in now) if (Json.text(c["id"]) !in items) put(c)
        removed -= items.keys
        write()
    }

    /** The library, or [ids] of it, as a file another program reads; by [name]: .bib is BibTeX, anything else CSL-JSON, without our own marks. */
    fun export(name: String, ids: Collection<String>? = null): String {
        val some = if (ids == null) items.values.toList() else ids.mapNotNull { items[it] }
        if (name.lowercase().let { it.endsWith(".bib") || it.endsWith(".bibtex") }) return BibTex.write(some.map { if (it.work.key == it.id) it.work.copy(key = "") else it.work })
        return Json.write(some.map { i -> (Json.obj(i.csl["custom"])?.let { LiveField.strings(it) - OURS } ?: emptyMap()).let { c -> if (c.isEmpty()) i.csl - "custom" else i.csl + ("custom" to c) } })
    }

    companion object {
        private const val OURS = "eureferences"

        /**
         * What a file, or text the person pasted, holds, as items for [bringIn]: CSL-JSON whole as it is, BibTeX, RIS, and
         * else each line read as one entry of a reference list ("Okafor, J. A. (2019). Tidal memory…").
         * [name] may be empty. Throws [Json.Bad] for JSON that is broken; an empty list when nothing was found.
         */
        fun itemsOf(name: String, text: String): List<Map<String, Any?>> {
            val start = text.removePrefix("\uFEFF").trimStart()
            val lower = name.lowercase()
            if (lower.endsWith(".json") || (start.startsWith("[") && start.endsWithJson()) || start.startsWith("{")) return CslJson.items(text).mapNotNull { Json.obj(it) }.map { LiveField.strings(it) }
            val works = when {
                lower.endsWith(".bib") || lower.endsWith(".bibtex") || Regex("""(?m)^\s*@\w+\s*[{(]""").containsMatchIn(text) -> BibTex.parse(text)
                lower.endsWith(".ris") || Regex("""(?m)^TY\s\s?-""").containsMatchIn(text) -> Ris.parse(text)
                else -> start.lines().map { it.trim() }.filter { it.length > 20 }.map { RefList.parse(it).work }.filter { it.title.isNotEmpty() && (it.authors.isNotEmpty() || it.year != null) }
            }
            // a work that came without a key gets its name from what it is, never from its place in the file
            return works.map { w -> CslJson.item(w).let { if (w.key.isEmpty()) it - "id" else it } }
        }
        // "[1] Okafor, …" is a numbered list, not JSON
        private fun String.endsWithJson() = trimEnd().endsWith("]") && '{' in this
    }
}

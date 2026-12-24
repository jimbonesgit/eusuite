package com.eumeter.eureferences

/**
 * A WORK THAT COMES FROM ZOTERO AGAIN, TAKEN FIELD BY FIELD (Jim, 2026-12-23: a library brought in by an older build
 * "locked in"). Three things are held against each other: what Zotero said at the last reading, what it says now, and
 * what stands here.
 *
 * - A field the person did not change here takes what Zotero says now (also when Zotero emptied it).
 * - A field the person changed here stays as they made it. Where Zotero changed that same field too, theirs still
 *   stands, and it is said ([Out.kept]): nothing typed here is ever written over by a reading.
 * - Where it is not known what Zotero said last (a library from before Zotero's folder was read): a work never changed
 *   here takes everything Zotero says and keeps what only it had; one that was changed here keeps every field it has and
 *   gets the fields it lacks.
 */
object ThreeWay {
    class Out(val csl: Map<String, Any?>, /** Fields changed both here and in Zotero: the person's stand. */ val kept: List<String>)

    /** What Zotero says of a work, kept with it under `custom.eureferences`. */
    val MARKS = listOf("modified", "zotero")
    private val NOT = setOf("id", "custom")

    fun merge(base: Map<String, Any?>?, theirs: Map<String, Any?>, mine: Map<String, Any?>, edited: Boolean): Out {
        val out = LinkedHashMap<String, Any?>(); val kept = ArrayList<String>()
        fun l(v: Any?) = if (v == null) "" else Json.line(v)
        // (in the order the work has here, so a work that did not change is written the same and is not taken for changed)
        val keys = LinkedHashSet<String>().also { s -> s += mine.keys; s += theirs.keys; base?.let { b -> s += b.keys } }
        for (k in keys) {
            if (k in NOT) { mine[k]?.let { out[k] = it }; continue }
            val t = theirs[k]; val m = mine[k]
            val v: Any? = if (base == null) { if (!edited) (t ?: m) else { if (m != null && t != null && l(m) != l(t)) kept += k; m ?: t } }
            else { val b = base[k]
                when { l(m) == l(b) -> t; l(t) == l(b) || l(t) == l(m) -> m; else -> { kept += k; m } } }
            if (v != null) out[k] = v
        }
        // (where nothing is known of last time, a difference is not a change there: only what both truly changed is said)
        return Out(out, if (base == null) emptyList() else kept)
    }

    /** A work as one line whatever order its fields stand in: two that say the same are the same line. */
    fun line(v: Any?): String = Json.line(sorted(v))
    private fun sorted(v: Any?): Any? = when (v) { is Map<*, *> -> v.entries.sortedBy { it.key.toString() }.associateTo(LinkedHashMap()) { it.key.toString() to sorted(it.value) }; is List<*> -> v.map(::sorted); else -> v }

    /** [raw] with Zotero's address for it among our marks: it is kept here under another id. */
    fun marked(raw: Map<String, Any?>, uri: String): Map<String, Any?> {
        val custom = Json.obj(raw["custom"])?.let { LiveField.strings(it) } ?: emptyMap(); val ours = Json.obj(custom[Carried.OURS])?.let { LiveField.strings(it) } ?: emptyMap()
        return raw + ("custom" to (custom + (Carried.OURS to (ours + ("zotero" to uri)))))
    }

    /** The `custom` a work keeps: its own, with what Zotero says of it now ([MARKS], the day it was added there). */
    fun custom(raw: Map<String, Any?>, mine: Map<String, Any?>): Map<String, Any?> {
        val old = Json.obj(mine["custom"])?.let { LiveField.strings(it) } ?: emptyMap(); val was = Json.obj(old[Carried.OURS])?.let { LiveField.strings(it) } ?: emptyMap()
        val theirs = Json.obj(Json.obj(raw["custom"])?.get(Carried.OURS))?.let { LiveField.strings(it) } ?: emptyMap()
        return old + (Carried.OURS to (was + theirs.filterKeys { it in MARKS || it == "added" }))
    }

    /** "“Tidal memory”: Year, Pages stay as you changed them; Zotero now says 2020 and 45-70." */
    fun words(w: Work, mine: Map<String, Any?>, theirs: Map<String, Any?>, kept: List<String>): String {
        val type = Json.text(mine["type"])
        return "“${w.title.ifEmpty { "(no title)" }.take(80)}”: " + kept.joinToString("; ") { k -> "${Fields.label(type, k)} stays “${Fields.show(k, mine[k]).take(60)}” as you changed it, Zotero now says “${Fields.show(k, theirs[k]).take(60)}”" } + "."
    }
}

/**
 * WHICH WORK HERE IS THIS ONE OF ZOTERO'S: for a library that was brought in before Zotero's folder was read, whose
 * works may stand under other ids (a citation key, an address from another account, a name made here). By Zotero's own
 * address kept with the work, by the item's key, by DOI, by ISBN, then by title with year and first name. A work that is
 * itself one of the items Zotero has now is never taken for another.
 */
internal class ZoteroKnown(items: Collection<Shelf.Item>, private val coming: Set<String>) {
    private val byMark = HashMap<String, Shelf.Item>(); private val byKey = HashMap<String, ArrayList<Shelf.Item>>()
    private val byDoi = HashMap<String, ArrayList<Shelf.Item>>(); private val byIsbn = HashMap<String, ArrayList<Shelf.Item>>(); private val byTitle = HashMap<String, ArrayList<Shelf.Item>>()

    init {
        for (i in items) {
            if (i.id in coming) continue
            val m = marked(i); if (m.isNotEmpty()) { byMark[m] = i; if (m in coming) continue }
            ZoteroAddress.key(i.id)?.let { byKey.getOrPut(it) { ArrayList() } += i }
            if (i.work.doi.isNotEmpty()) byDoi.getOrPut(normalDoi(i.work.doi)) { ArrayList() } += i
            for (n in Isbn.all(Json.text(i.csl["ISBN"]))) byIsbn.getOrPut(n) { ArrayList() } += i
            if (i.work.title.isNotEmpty()) byTitle.getOrPut(Names.fold(i.work.title)) { ArrayList() } += i
        }
    }

    fun marked(i: Shelf.Item): String = Json.text(Json.obj(Json.obj(i.csl["custom"])?.get(Carried.OURS))?.get("zotero"))

    fun find(uri: String, w: Work, raw: Map<String, Any?>): Shelf.Item? {
        byMark[uri]?.let { return it }
        ZoteroAddress.key(uri)?.let { k -> byKey[k]?.singleOrNull()?.let { return it } }
        if (w.doi.isNotEmpty()) byDoi[normalDoi(w.doi)]?.singleOrNull()?.let { return it }
        val kind = Json.text(raw["type"])
        fun fits(i: Shelf.Item) = i.work.year == w.year && (i.work.doi.isEmpty() || w.doi.isEmpty())
        // an ISBN names an edition, and a chapter carries its book's: only works of the same kind and title are one
        for (n in Isbn.all(Json.text(raw["ISBN"]))) byIsbn[n]?.filter { fits(it) && Json.text(it.csl["type"]) == kind && Names.fold(it.work.title) == Names.fold(w.title) }?.singleOrNull()?.let { return it }
        if (w.title.isEmpty() || w.authors.isEmpty()) return null
        return byTitle[Names.fold(w.title)]?.filter { fits(it) && Works.same(it.work, w, 0.95) }?.singleOrNull()
    }

    companion object {
        /** Zotero's address of [i], when it is one of Zotero's: its id, or the address kept with it. */
        fun address(i: Shelf.Item?): String? { if (i == null) return null
            if (ZoteroAddress.key(i.id) != null && i.id.startsWith("http")) return i.id
            return Json.text(Json.obj(Json.obj(i.csl["custom"])?.get(Carried.OURS))?.get("zotero")).takeIf { it.isNotEmpty() } }
    }
}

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
    /** Under our marks: what Zotero said of each field the person changed, for a file of our own ([Carried]); "" for a field Zotero left empty. */
    const val SAID = "zotero-said"
    /** What Zotero said last of [mine], where the file it came in told: [mine] with the person's changes put back. Null when nothing is known. */
    fun told(mine: Map<String, Any?>): Map<String, Any?>? { val o = Json.obj(Json.obj(Json.obj(mine["custom"])?.get(Carried.OURS))?.get(SAID)) ?: return null
        val out = LinkedHashMap(mine - "custom"); for ((k, v) in o) if (v == null || v == "") out.remove(k.toString()) else out[k.toString()] = v; return out }
    private val NOT = setOf("id", "custom")

    fun merge(base: Map<String, Any?>?, theirs: Map<String, Any?>, mine: Map<String, Any?>, edited: Boolean, /** Say a difference though it is not known what Zotero said before. */ tell: Boolean = false): Out {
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
        return Out(out, if (base == null && !tell) emptyList() else kept)
    }

    /** A work as one line whatever order its fields stand in: two that say the same are the same line. */
    fun line(v: Any?): String = Same.line(v)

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
 * A WORK THAT COMES IN A FILE AGAIN, FIELD BY FIELD (the fifth walk: a co-author's three-line .bib took the abstract, the
 * DOI and the second author with it, and a work edited here was closed to every file for good). As [ThreeWay], but a file
 * is not a whole library: WHAT IT DOES NOT SAY IT DOES NOT TAKE AWAY, and what it says more poorly ("Okafor, J." for
 * "Okafor, Jane A.", 2019 for 2019/03/04, a cut abstract) changes nothing.
 *
 * [base] is what a file said last of the work under this key (null: none did), [echo] what this library itself would
 * have written of the work into a file of this kind ([Shelf.echoes]): a field that comes back as we wrote it is no news,
 * however much the format lost.
 */
object FileWay {
    class Out(val csl: Map<String, Any?>, /** Fields taken from the file. */ val took: List<String>, /** Fields that stand as they are here though the file says something else. */ val kept: List<String>)
    private val NOT = setOf("id", "custom", "citation-key")

    /**
     * [ask]: what the file says otherwise than what stands is not taken, it is among [Out.kept] and the person is asked
     * ([Shelf.questions]); a file is known to be the one that said it before only by its entries' own addresses, never by a key.
     */
    fun merge(base: Map<String, Any?>?, echo: List<Map<String, Any?>>, theirs: Map<String, Any?>, mine: Map<String, Any?>, ask: Boolean = false): Out {
        val out = LinkedHashMap(mine); val took = ArrayList<String>(); val kept = ArrayList<String>()
        fun l(v: Any?) = if (v == null) "" else Same.line(v)
        for ((k, t) in theirs) {
            if (k in NOT || t == null || t == "") continue
            val m = mine[k]; val b = base?.get(k)
            if (l(m) == l(t) || echo.any { it.containsKey(k) && l(it[k]) == l(t) }) continue
            fun take() { out[k] = t; took += k }
            when {
                // never said here, or taken off here since the file said it (then it stays off, unless the file has something new to say)
                m == null || m == "" -> if (b == null) take() else if (l(b) != l(t)) kept += k
                b != null && l(t) == l(b) -> {}
                !ask && base != null && b != null && l(m) == l(b) -> if (!poorer(k, t, m)) take()
                poorer(k, t, m) -> {}
                poorer(k, m, t) -> if (!ask || fuller(k, m, t)) take() else kept += k
                m is String && t is String && (Names.fold(m) == Names.fold(t) || k == "DOI" && normalDoi(m) == normalDoi(t)) -> {}      // (capitals alone: as they are here)
                else -> kept += k
            }
        }
        if ("citation-key" !in mine) theirs["citation-key"]?.let { out["citation-key"] = it }
        return Out(out, took, kept)
    }

    /**
     * Whether [t] only says the same more fully than [m] did: a whole first name for a letter, a day for a year, the letters
     * under a title's italics, an abstract that was cut short. More WORDS in a title or a name (": erratum", ": a reply"), and
     * more people, are something else, and are asked (the seventh walk, 5).
     */
    private fun fuller(key: String, m: Any?, t: Any?): Boolean = when {
        m is List<*> || t is List<*> -> CslJson.people(m).size == CslJson.people(t).size
        m is Map<*, *> || t is Map<*, *> || key == "type" || key == "abstract" || key == "note" -> true
        else -> { val a = Json.text(m).trim(); val b = Json.text(t); bare(TAGS.replace(a, "")).trimEnd() == bare(TAGS.replace(b, "")) || a.endsWith("…") || a.endsWith("...") || key == "container-title" && Same.container(a, b) }
    }

    private val TAGS = Regex("</?[A-Za-z][^>]*>")
    private fun bare(s: String) = s.filter { it.isLetterOrDigit() }
    /** Whether [t] says the same of field [key] as [m] does, and no more: then [m] stands. */
    fun poorer(key: String, t: Any?, m: Any?): Boolean {
        if (key == "type") { val a = Json.text(t); val b = Json.text(m); return a == "document" || a.isEmpty() || Same.Side(mapOf("type" to a)).kind == Same.Side(mapOf("type" to b)).kind }
        if (t is List<*> && t.any { it is Map<*, *> } || m is List<*> && m.any { it is Map<*, *> }) return names(t, m)
        if (t is Map<*, *> || m is Map<*, *>) { val a = CslDate.parts(t); val b = CslDate.parts(m)
            if (b.isEmpty()) return a.isEmpty() && Names.fold(CslDate.show(t)) == Names.fold(CslDate.show(m))
            if (a.isEmpty()) return true
            return a.size <= b.size && a.indices.all { i -> val x = a[i].dropLastWhile { it == 0 }; b[i].take(x.size) == x } }
        val a = Json.text(t).trim(); val b = Json.text(m).trim(); if (a.isEmpty()) return true
        if (a == b) return true
        if ('<' in b && '<' !in a && bare(TAGS.replace(b, "")) == bare(a)) return true
        val x = bare(a); val y = bare(b)
        // the same letters: the one with more between them (a comma put in, paragraphs) says more
        if (x == y) return a.count { !it.isLetterOrDigit() && !it.isWhitespace() } <= b.count { !it.isLetterOrDigit() && !it.isWhitespace() } && a.count { it == '\n' } <= b.count { it == '\n' }
        if (key == "container-title" && x.length < y.length && Same.container(a, b)) return true
        // cut short: the beginning of it, the same letters in the same writing
        return x.length < y.length && y.startsWith(x)
    }
    private fun names(t: Any?, m: Any?): Boolean {
        val a = CslJson.people(t); val b = CslJson.people(m); if (a.size > b.size) return false
        val ra = Json.list(t).mapNotNull { Json.obj(it) }; val rb = Json.list(m).mapNotNull { Json.obj(it) }
        for (i in a.indices) { val x = a[i]; val y = b[i]
            if (Names.familyFull(x.family) != Names.familyFull(y.family) || x.family.count { it.code > 127 } > y.family.count { it.code > 127 }) return false
            if (!Same.given(x, y) || x.given.count { it.isLetter() } > y.given.count { it.isLetter() }) return false
            val gx = Names.fold(x.given); val gy = Names.fold(y.given); if (gx.length == gy.length && gx != gy) return false
            if (Json.text(ra.getOrNull(i)?.get("suffix")).length > Json.text(rb.getOrNull(i)?.get("suffix")).length) return false }
        return true
    }

    /** "“Tidal memory”: Publisher stays “Hull Press”, the file says “Quay Books”." */
    fun words(w: Work, mine: Map<String, Any?>, theirs: Map<String, Any?>, kept: List<String>): String { val type = Json.text(mine["type"])
        return "“${w.title.ifEmpty { "(no title)" }.take(80)}”: " + kept.joinToString("; ") { k -> "${Fields.label(type, k)} stays “${Fields.show(k, mine[k]).take(60)}” as you have it, the file says “${Fields.show(k, theirs[k]).take(60)}”" } + "." }
}

/**
 * WHICH WORK HERE IS THIS ONE OF ZOTERO'S: by Zotero's own address for it, its id here or kept with the work; by the
 * item's key where Zotero's account changed; else a work here that is no item of Zotero's at all (typed, or from a file)
 * and is certainly this one ([Same.judge]). A work that is itself another item of Zotero's is never taken for it: Zotero's
 * own items are never joined with each other, whatever they share.
 */
internal class ZoteroKnown(items: Collection<Shelf.Item>, private val coming: Set<String>, private val side: (Shelf.Item) -> List<Same.Side>) {
    private val byMark = HashMap<String, Shelf.Item>(); private val byKey = HashMap<String, ArrayList<Shelf.Item>>(); private val byName = HashMap<String, ArrayList<Shelf.Item>>()

    init {
        for (i in items) {
            if (i.id in coming) continue
            val m = marked(i); if (m.isNotEmpty()) { byMark[m] = i; if (m in coming) continue }
            val k = ZoteroAddress.key(i.id) ?: ZoteroAddress.key(m)
            if (k != null) { byKey.getOrPut(k) { ArrayList() } += i; continue }
            for (s in side(i)) for (n in s.names()) byName.getOrPut(n) { ArrayList(1) }.let { if (i !in it) it += i }
        }
    }

    fun marked(i: Shelf.Item): String = markOf(i)

    fun find(uri: String, raw: Map<String, Any?>, w: Work, taken: Set<String>): Shelf.Item? {
        byMark[uri]?.let { return it }
        ZoteroAddress.key(uri)?.let { k -> byKey[k]?.singleOrNull()?.let { return it } }
        if (byName.isEmpty()) return null
        val me = Same.Side(raw, w)
        return me.names().flatMap { n -> byName[n].orEmpty().let { l -> if (Same.crowded(n, l.size)) emptyList() else l } }.distinct().firstOrNull { i -> i.id !in taken && side(i).any { Same.entry(it.csl) == Same.entry(raw) || Same.judge(it, me) == Same.Is.SAME } }
    }

    companion object {
        fun markOf(i: Shelf.Item): String = Json.text(Json.obj(Json.obj(i.csl["custom"])?.get(Carried.OURS))?.get("zotero"))
        /** Zotero's address of [i], when it is one of Zotero's: its id, or the address kept with it. */
        fun address(i: Shelf.Item?): String? { if (i == null) return null
            if (ZoteroAddress.key(i.id) != null && i.id.startsWith("http")) return i.id
            return markOf(i).takeIf { it.isNotEmpty() } }
    }
}

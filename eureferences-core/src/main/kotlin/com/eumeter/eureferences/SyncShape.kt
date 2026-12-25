package com.eumeter.eureferences

/** The library as rows of keys ([SyncFold]) and back. Every value is as [SyncJson.norm] leaves it, so two of them are compared as they are. */
internal typealias Flat = HashMap<String, Map<String, Any?>>

/** Which tag a name means: a tag keeps the name it was made under as its id, whatever it is called now. */
internal class TagNames(val names: Map<String, String>) {
    private val by: Map<String, List<String>> = names.entries.groupBy({ it.value }, { it.key })
    fun name(id: String): String = names[id] ?: id
    /** Every tag called [name] now. */
    fun ids(name: String): List<String> = (if (name in names) emptyList() else listOf(name)) + by[name].orEmpty()
    /** The tags a work that shows [name] has: those it had, else the first there is. */
    fun of(name: String, had: Map<String, Any?>?): List<String> { val all = ids(name); return all.filter { had != null && "t/$it" in had }.ifEmpty { listOfNotNull(all.minOrNull()) } }
}

internal object SyncShape {
    const val GONE = SyncFold.GONE
    const val AT = SyncFold.GONE_AT
    fun markRow(work: String, file: String) = "m/$work\t$file"

    private fun note(n: Note): Map<String, Any?> = SyncJson.norm(linkedMapOf("text" to n.text, "changed" to n.changed.ifEmpty { null }, "html" to n.html.ifEmpty { null }, "from" to n.from.ifEmpty { null })) as Map<String, Any?>
    internal fun note(id: String, v: Any?): Note? = Json.obj(v)?.let { Note(id, Json.text(it["text"]), Json.text(it["changed"]), Json.text(it["html"]), Json.text(it["from"])) }?.takeIf { it.text.isNotEmpty() }
    fun fileKey(f: Linked): String = "file/${f.from.ifEmpty { f.path }}"
    private fun file(f: Linked): Map<String, Any?> = SyncJson.norm(linkedMapOf("path" to f.path, "title" to f.title.ifEmpty { null }, "from" to f.from.ifEmpty { null }, "hash" to f.hash.ifEmpty { null }, "size" to f.size.takeIf { f.hash.isNotEmpty() })) as Map<String, Any?>
    private fun file(v: Any?): Linked? = Json.obj(v)?.let { Linked(Json.text(it["path"]), Json.text(it["title"]), Json.text(it["from"]), Json.text(it["hash"]).takeIf(PdfCarry::isHash).orEmpty(), (it["size"] as? Number)?.toLong() ?: 0) }?.takeIf { it.path.isNotEmpty() }

    fun work(i: Shelf.Item, a: About, goneAt: String?, had: Map<String, Any?>?, tags: TagNames): Map<String, Any?> {
        val o = HashMap<String, Any?>()
        for ((k, v) in i.csl) if (k != "id" && v != null) o["c/$k"] = SyncJson.norm(v)
        for (f in a.folders) o["f/$f"] = true
        for (t in a.tags) for (id in tags.of(t.name, had)) o["t/$id"] = if (t.zotero) "z" else true
        for (n in a.notes) o["n/${n.id}"] = note(n)
        for (f in a.files) o[fileKey(f)] = file(f)
        for (r in a.related) o["r/$r"] = true
        if (goneAt != null) { o[GONE] = true; if (goneAt.isNotEmpty()) o[AT] = goneAt }
        return o
    }

    /** [was] in the order it had, then what is new in [now], in a fixed order. */
    private fun <T> ordered(was: List<T>, now: Collection<T>, key: (T) -> String): List<T> { val by = now.associateBy(key); val seen = was.map(key).toSet(); return was.mapNotNull { by[key(it)] } + now.filter { key(it) !in seen }.sortedBy(key) }

    /** A work and what is arranged about it, out of its row. [old]: as it stands here, kept as it is where nothing differs. */
    fun work(id: String, row: Map<String, Any?>, old: Shelf.Item?, was: About?, folders: Set<String>, tags: TagNames): Pair<Shelf.Item, About> {
        val fields = HashMap<String, Any?>(); for ((k, v) in row) if (k.startsWith("c/")) fields[k.substring(2)] = v
        val item = if (old != null && SyncJson.norm(old.csl - "id") == fields) old else {
            val csl = LinkedHashMap<String, Any?>(); csl["id"] = id
            if (old != null) for (k in old.csl.keys) if (k in fields) csl[k] = fields[k]
            for (k in fields.keys.sorted()) if (k !in csl) csl[k] = fields[k]
            Shelf.Item(csl)
        }
        // in a fixed order: where two keys would be one thing (two links to one path), every device keeps the same one
        fun keys(p: String) = row.keys.filter { it.startsWith(p) }.map { it.substring(p.length) }.sorted()
        val about = About(
            ordered(was?.folders.orEmpty(), keys("f/").filter { it in folders }) { it },
            ordered(was?.tags.orEmpty(), keys("t/").groupBy { tags.name(it) }.map { (n, ids) -> Tag(n, ids.all { row["t/$it"] == "z" }) }) { it.name },
            ordered(was?.notes.orEmpty(), keys("n/").mapNotNull { note(it, row["n/$it"]) }) { it.id },
            ordered(was?.files.orEmpty(), keys("file/").mapNotNull { file(row["file/$it"]) }.distinctBy { it.path }) { it.from.ifEmpty { it.path } },
            ordered(was?.related.orEmpty(), keys("r/").filter { it != id }) { it })
        return item to (if (was != null && was == about) was else about)
    }

    fun folder(f: Folder, ord: Double): Map<String, Any?> = SyncJson.norm(linkedMapOf("name" to f.name, "parent" to f.parent.ifEmpty { null }, "find" to f.find?.let(Arrangement::find), "ord" to ord)) as Map<String, Any?>
    fun folder(id: String, row: Map<String, Any?>): Folder = Folder(id, Json.text(row["name"]), Json.text(row["parent"]), Arrangement.find(row["find"]))

    fun loose(l: Loose, had: Map<String, Any?>?, tags: TagNames): Map<String, Any?> {
        val o = HashMap<String, Any?>(note(l.note))
        for (f in l.folders) o["f/$f"] = true
        for (t in l.tags) for (id in tags.of(t, had)) o["t/$id"] = true
        return o
    }
    fun loose(id: String, row: Map<String, Any?>, folders: Set<String>, tags: TagNames): Loose? = note(id, row)?.let { n ->
        Loose(n, row.keys.filter { it.startsWith("f/") }.map { it.substring(2) }.filter { it in folders }.sorted(), row.keys.filter { it.startsWith("t/") }.map { tags.name(it.substring(2)) }.distinct().sorted()) }

    /** Every mark in a file, Zotero's too: those are only shown, and reach a phone this way. */
    fun marks(l: List<Mark>): Map<String, Any?> = l.associate { it.id to SyncJson.norm(MarkFile.write(it)) }
    fun marks(row: Map<String, Any?>): List<Mark> = row.values.mapNotNull(MarkFile::read)

    /**
     * Places in a list as numbers that keep their order: [order] is the list as it stands, [had] the number each had.
     * As many as can keep theirs do (the longest run already in order), and only what was moved gets a new one between
     * its neighbours, so moving one folder is one change.
     */
    fun ords(order: List<String>, had: (String) -> Double?): Map<String, Double> {
        val n = order.size; val o = order.map(had); val len = IntArray(n) { 1 }; val prev = IntArray(n) { -1 }; var best = -1
        for (i in 0 until n) { val x = o[i] ?: continue
            for (j in 0 until i) { val y = o[j] ?: continue; if (y < x && len[j] + 1 > len[i]) { len[i] = len[j] + 1; prev[i] = j } }
            if (best < 0 || len[i] > len[best]) best = i }
        val keep = BooleanArray(n); var at = best; while (at >= 0) { keep[at] = true; at = prev[at] }
        val out = HashMap<String, Double>(); var i = 0; var lo: Double? = null
        while (i < n) {
            if (keep[i]) { lo = o[i]; out[order[i]] = o[i]!!; i++; continue }
            var j = i; while (j < n && !keep[j]) j++
            val hi = if (j < n) o[j] else null; val k = j - i
            for (m in 0 until k) out[order[i + m]] = when { lo != null && hi != null -> lo + (hi - lo) * (m + 1) / (k + 1); lo != null -> lo + m + 1; hi != null -> hi - (k - m); else -> (m + 1).toDouble() }
            i = j
        }
        return out
    }
}

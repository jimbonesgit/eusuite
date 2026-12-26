package com.eumeter.eureferences

import java.io.File

/**
 * THE SAME LIBRARY ON EVERY DEVICE, WITHOUT A FILE CARRIED BY HAND (docs/EUREFERENCES.md "The same library on every
 * device"; Jim, 2026-12-21: "references structure will too").
 *
 * eureferences opens no connection. It writes what this device changed as lines into ITS OWN file in the carry folder
 * (`log/<device>.00001.jsonl`, a new one every 300 KB so a file never changes once it is full), and reads the files of
 * the other devices that eusync, the family's carrier, puts there. No two devices write one file, so the carrier never
 * has two versions of a file to choose between; the merge is here ([SyncFold]).
 *
 * One [step]:
 * 1. [note]: what the library holds that the lines do not say yet is written as this device's lines. It is found by
 *    comparing the library with what the lines read so far say, so a change is never missed, however it was made, and a
 *    stop halfway only means it is written the next time.
 * 2. the other devices' new lines are read, folded, and what they change is put into the library as ONE change.
 * 3. a note two devices both changed is kept twice; a field two devices both changed keeps the later and lists the
 *    other ([conflicts]); works both devices had that are certainly one ([Same]) become one.
 *
 * THE FIRST TIME on a device ([join]): what it holds is written as what it began with, which every real change made
 * anywhere stands over, and of two devices' beginnings the earlier. So on a device that begins while others carry
 * already, the carried library stands: what only this device has is added to it (works, and a work's folders, tags,
 * notes, files); where a field differs, the carried one is kept and this device's is listed, never written over the
 * other's. And it comes out the same whether the others' files were all there when it began, or some, or none.
 *
 * Not safe for two threads: a host calls it where it calls [Shelf].
 */
class LibrarySync(
    private val shelf: Shelf, private val home: File, private val carry: File, private val save: (File, String) -> Unit,
    private val deviceName: String, private val stamp: () -> String, private val clock: () -> Long = System::currentTimeMillis,
    /** Where this library is kept, as the host knows it (a computer's name); empty when it has no word for it. Kept with the state: a copy of the folder that turns up in another place is another device. */
    private val place: String = "",
) {
    /** A field two devices changed, or that this device had otherwise when it joined: what stands, and the other. */
    class Differ(val row: String, val key: String, val kept: Any?, val other: Any?, val keptBy: String, val otherBy: String, val joined: Boolean, internal val otherId: String = "") {
        val work: String get() = row.substring(2)
        val field: String get() = key.substring(2)
        internal val name: String get() = if (joined) "$row\t$key" else "$row\t$key\t$otherBy"
    }
    class News(val at: String, val lines: List<String>)
    class Device(val id: String, val name: String, /** Changes made here that it has not said it has. */ val waiting: Int, /** When its last change was made, by its own clock; 0: none yet. */ val heard: Long)

    /** The linked files whose path came from another device: never lent on that word alone. */
    private val links = LinksFromElsewhere(home, save)
    private val stateFile = File(home, "sync.json"); private val logDir = File(carry, DIR)
    val me: String
    private var joined = false
    private val applied = HashMap<String, Int>(); private val sizes = HashMap<String, Long>()
    private val had = LinkedHashMap<String, Differ>(); private val both = LinkedHashMap<String, Differ>()
    private var fold = SyncFold(); private var base = Flat(); private var loaded = false; private var last = 0L
    private val ownAts = ArrayList<Long>(); private val heardAt = HashMap<String, Long>()
    private var segment = 1; private var current = StringBuilder(); private var bytes = 0
    /** How many lines this device has written, as its own state knows it and as its files hold. */
    private var wrote = 0; private var ownLines = 0
    /** When this device began carrying, by its clock: the time its first library is written with ([SyncFold.began]). */
    private var since = 0L
    private var knewGone = false
    /** Lines older than this may hold what an earlier version took away; 0: none do, or the person has settled it. */
    private var mended = 0L
    /** Lines being put into the library when the state was last saved: a stop in the middle is mended from them ([note]). */
    private var pending: Map<String, Int>? = null; private var mend = false
    /** Values too large for a line (a note with pictures in it): they stay on this device, and are counted. */
    var tooLarge = 0; private set
    /** A file of another device is shorter than what was already read from it: nothing is done until the carrier has it whole again. */
    var waitingForFile = false; private set
    private class Cached(val about: About, val goneAt: String?, val names: Map<String, String>, val had: Map<String, Any?>?, val row: Map<String, Any?>)
    private val cache = java.util.IdentityHashMap<Shelf.Item, Cached>()
    var news: News? = null; private set

    init {
        shelf.elsewhere = { row, key -> loaded && joined && (if (key.isEmpty()) fold.gone(row) else fold.taken(row, key) != null && !fold.gone(row)) }
        shelf.goneThere = { if (loaded && joined) goneThere() else emptyMap() }
        var o = runCatching { Json.obj(Json.parse(stateFile.readText())) }.getOrNull()
        // the folder was copied to another computer (a backup put back there, a home moved): this is a new device, which
        // joins. Two devices writing one device's files would each be missing the other's lines for good.
        val was = Json.text(o?.get("place")); val moved = was.isNotEmpty() && place.isNotEmpty() && was != place
        if (moved) o = null
        me = Json.text(o?.get("device")).ifEmpty { (1..8).map { "23456789abcdefghijkmnpqrstuvwxyz"[Platform.randomBelow(32)] }.joinToString("") }
        joined = o?.get("joined") == true; wrote = (o?.get("wrote") as? Number)?.toInt() ?: 0; since = (o?.get("since") as? Number)?.toLong() ?: 0
        Json.obj(o?.get("applied"))?.forEach { (k, v) -> applied[k.toString()] = (v as? Number)?.toInt() ?: 0 }
        Json.obj(o?.get("pending"))?.let { m -> pending = m.entries.associate { (k, v) -> k.toString() to ((v as? Number)?.toInt() ?: 0) } }
        for (d in Json.list(o?.get("had")).mapNotNull { Json.obj(it) }) Differ(Json.text(d["row"]), Json.text(d["key"]), d["kept"], d["other"], Json.text(d["keptBy"]), deviceName, true).let { had[it.name] = it }
        Json.obj(o?.get("news"))?.let { n -> news = News(Json.text(n["at"]), Json.list(n["lines"]).map { Json.text(it) }) }
        // (a library that was carried by a version from before 2026-12-25: what a reading of Zotero took away then can be looked for in its lines, [lost])
        mended = (o?.get("mended") as? Number)?.toLong() ?: if (joined) clock() else 0
        if (o == null) persist()
    }
    private fun persist() {
        home.mkdirs(); if (loaded) wrote = ownLines
        save(stateFile, Json.write(linkedMapOf("device" to me, "place" to place, "joined" to joined, "since" to since.toDouble(), "wrote" to wrote, "mended" to mended.toDouble(), "applied" to applied.toSortedMap(), "pending" to pending?.toSortedMap(),
            "had" to had.values.map { linkedMapOf("row" to it.row, "key" to it.key, "kept" to it.kept, "other" to it.other, "keptBy" to it.keptBy) },
            "news" to news?.let { linkedMapOf("at" to it.at, "lines" to it.lines) })))
    }

    // ── the files ────────────────────────────────────────────────────────

    private fun mine(name: String) = name.startsWith("$me.")
    private fun deviceOf(name: String) = name.substringBefore('.')
    private fun files(): List<File> = logDir.listFiles { f -> f.isFile && f.name.endsWith(".jsonl") }.orEmpty().sortedBy { it.name }
    /** The whole lines of a file: one cut short by a stop is not one yet. */
    private fun lines(f: File): List<String> = runCatching { f.readText() }.getOrDefault("").let { t -> t.substring(0, t.lastIndexOf('\n') + 1) }.split('\n').dropLast(1)

    /**
     * Reads what is in the folder. False while a file of another device holds less than was already taken from it (the
     * carrier put an older one there for a moment): nothing is written until it is whole again, or this device would
     * say again, as its own and as new, what it had from there.
     */
    private fun load(): Boolean {
        if (loaded) return true
        fold = SyncFold(); base = Flat(); both.clear(); ownAts.clear(); heardAt.clear(); sizes.clear(); ownLines = 0; segment = 1; current = StringBuilder(); bytes = 0; cache.clear()
        // a stop while lines were being put into the library: they count as read, and the library is made to say what
        // the lines say before anything is written from it ([note]), or the half that got in would be said as news
        pending?.let { for ((k, v) in it) if (v > (applied[k] ?: 0)) applied[k] = v; mend = true }
        waitingForFile = files().any { !mine(it.name) && lines(it).size < (applied[it.name] ?: 0) }
        if (waitingForFile) return false
        for (f in files()) {
            if (mine(f.name)) {
                val n = f.name.removePrefix("$me.").substringBefore('.').toIntOrNull() ?: continue
                val text = runCatching { f.readText() }.getOrDefault("")
                for (l in text.split('\n')) SyncLine.parse(l)?.let { fold.add(it); ownLines++; if (!it.row.startsWith("dev/")) ownAts += it.at }
                if (n >= segment) { segment = n; current = StringBuilder(text); bytes = text.toByteArray().size }
            } else lines(f).take(applied[f.name] ?: 0).forEach { l -> SyncLine.parse(l)?.let { fold.add(it); heard(it) } }
        }
        ownAts.sort()
        // this device's own file says more than this device remembers writing: the library here was put back from an
        // earlier day (a backup). It joins again, so what it wrote since stands and is not taken back everywhere.
        if (ownLines > wrote) joined = false
        for (r in fold.rows()) rowOf(r)?.let { base[r] = it }
        for (r in fold.rows()) differs(r)
        // the first time the list is kept: of the links that are here, those another device wrote last
        if (!links.begun) links.came(if (!joined) emptyList() else shelf.syncView().arranged.about.flatMap { (id, a) -> a.files.filter { f -> fold.top("w/$id", SyncShape.fileKey(f))?.by.let { it != null && it != me } }.map { it.path } })
        loaded = true   // last: a reading that stopped halfway is done again whole, never used as it is
        return true
    }
    /**
     * Whatever goes wrong in the middle (no room, no memory), nothing half done is built on: what was read is read
     * again from the files the next time, and the state is as it was saved.
     */
    private inline fun <T> whole(f: () -> T): T {
        val j = joined; val a = HashMap(applied)
        try { return f() } catch (t: Throwable) { loaded = false; joined = j; applied.clear(); applied.putAll(a); throw t }
    }
    private fun heard(l: SyncLine) { if (!l.row.startsWith("dev/") && l.by != me && l.at > (heardAt[l.by] ?: 0)) heardAt[l.by] = l.at }

    /** Lines of other devices that were not read yet, and how far each file is read once they are in. */
    private fun read(): Pair<List<SyncLine>, Map<String, Int>> {
        val out = ArrayList<SyncLine>(); val upTo = HashMap<String, Int>()
        for (f in files()) {
            if (mine(f.name)) continue
            val size = f.length(); if (sizes[f.name] == size) continue
            val l = lines(f); val done = applied[f.name] ?: 0
            if (l.size > done) { for (i in done until l.size) SyncLine.parse(l[i])?.let { out += it }; upTo[f.name] = l.size }
            sizes[f.name] = size
        }
        return out to upTo
    }

    /** The time of the next line: later than every line read, whatever the clock says, and above what devices began with. */
    private fun next(): Long { last = maxOf(maxOf(clock(), fold.maxAt + 1), maxOf(last + 1, SyncFold.FLOOR + 1)); return last }
    /** The time of what this device held when it began. */
    private fun began(): Long { if (since <= 0) since = maxOf(clock(), 1); return SyncFold.began(since) }

    /** Appends [lines] to this device's file, a new file when the one in use is full, and takes them in. */
    private fun write(lines: List<SyncLine>) {
        if (lines.isEmpty()) return
        logDir.mkdirs(); var dirty = false
        // a small change is not added to a file that is already long: the carrier sends a file whole, and one line should not cost 300 KB
        if (bytes > SMALL && lines.sumOf { it.set.size } < 400) { segment++; current = StringBuilder(); bytes = 0 }
        fun flush() { if (dirty) save(File(logDir, "$me.${segment.toString().padStart(5, '0')}.jsonl"), current.toString()); dirty = false }
        for (l in lines) {
            val t = l.text() + "\n"; val n = t.toByteArray().size
            if (bytes > 0 && bytes + n > SEGMENT) { flush(); segment++; current = StringBuilder(); bytes = 0 }
            current.append(t); bytes += n; dirty = true
            fold.add(l); ownLines++; if (!l.row.startsWith("dev/")) ownAts += l.at
        }
        flush(); persist(); refresh(lines.map { it.row }.toSet())
    }

    // ── what the lines say ───────────────────────────────────────────────

    /** A folder that was deleted stands again when a work was put into it after that: the filing is not lost. */
    private fun rowOf(row: String): Map<String, Any?>? {
        val r = fold.row(row) ?: return null
        if (!row.startsWith("d/") || SyncFold.GONE !in r) return r
        val g = fold.goneBy(row) ?: return r; val key = "f/" + row.substring(2)
        val filed = fold.rows().any { w -> (w.startsWith("w/") || w.startsWith("l/")) && fold.top(w, key).let { it != null && it.value == true && it.at > g.at } && !fold.gone(w) }
        return if (filed) r - SyncFold.GONE - SyncFold.GONE_AT else r
    }
    private fun refresh(touched: Set<String>) {
        val rows = if (touched.any { it.startsWith("w/") || it.startsWith("l/") }) touched + fold.rows().filter { it.startsWith("d/") && fold.top(it, SyncFold.GONE)?.value == true } else touched
        for (r in rows) { val now = rowOf(r); if (now == null) base.remove(r) else base[r] = now; differs(r) }
    }
    private fun differs(row: String) {
        if (!row.startsWith("w/")) return
        both.keys.removeAll { it.startsWith("$row\t") }
        if (fold.gone(row)) return
        for (k in fold.keys(row)) if (k.startsWith("c/") && k != "c/custom") fold.conflict(row, k)?.let { (x, l) -> for (y in l) Differ(row, k, x.value, y.value, x.by, y.by, false, y.id).let { both[it.name] = it } }
    }

    private fun local(): Flat {
        val v = shelf.syncView(); val a = v.arranged; val tags = TagNames(a.names); val out = Flat()
        fun work(i: Shelf.Item, about: About, goneAt: String?, row: String): Map<String, Any?> {
            // with tags that were renamed, which tag a name means depends on what the lines say of this work
            val had = if (a.names.isEmpty()) null else base[row]
            cache[i]?.let { if (it.about === about && it.goneAt == goneAt && it.names === a.names && it.had === had) return it.row }
            return SyncShape.work(i, about, goneAt, had, tags).also { cache[i] = Cached(about, goneAt, a.names, had, it) }
        }
        for ((id, i) in v.items) out["w/$id"] = work(i, a.of(id), null, "w/$id")
        for ((id, b) in v.bin) if (id !in v.items) out["w/$id"] = work(b.item, b.about, b.at, "w/$id")
        if (cache.size > (v.items.size + v.bin.size) * 2 + 64) cache.keys.retainAll((v.items.values + v.bin.values.map { it.item }).toSet())
        val ords = SyncShape.ords(a.folders.map { it.id }) { base["d/$it"]?.get("ord") as? Double }
        for (f in a.folders) out["d/${f.id}"] = SyncShape.folder(f, ords.getValue(f.id))
        val g = HashMap<String, HashMap<String, Any?>>()
        for ((id, n) in a.names) g.getOrPut(id) { HashMap() }["name"] = n
        val coloured = a.colours.keys.associateWith { tags.ids(it).minOrNull() ?: it }
        val cords = SyncShape.ords(coloured.values.distinct()) { base["g/$it"]?.get("ord") as? Double }
        for ((n, c) in a.colours) { val id = coloured.getValue(n); g.getOrPut(id) { HashMap() }.also { it["colour"] = c; it["ord"] = cords.getValue(id) } }
        for ((id, m) in g) out["g/$id"] = m
        for (l in a.loose) out["l/${l.note.id}"] = SyncShape.loose(l, base["l/${l.note.id}"], tags)
        for ((id, into) in a.same) out["s/$id"] = mapOf("into" to into)
        // a preprint that is one work with its published version, and pairs said to be two works
        for ((id, v) in a.versions) out["v/$id"] = SyncJson.norm(v.json()) as Map<String, Any?>
        for (p in a.apart) out["x/$p"] = mapOf("apart" to true)
        // marks that cannot be read here are not "no marks": nothing is said of them, and the other devices keep theirs
        if (shelf.marks.damaged != null) { for ((r, b) in base) if (r.startsWith("m/")) out[r] = b }
        else for (w in shelf.marks.works) for ((file, l) in shelf.marks.of(w)) SyncShape.marks(l).takeIf { it.isNotEmpty() }?.let { out[SyncShape.markRow(w, file)] = it }
        return out
    }

    /** A tag name in use that no tag is called (its own name went to another by a rename): it gets a name of its own to be known by. */
    private fun nameTags() {
        val a = shelf.arrangement; if (a.names.isEmpty()) return
        val tags = TagNames(a.names); val used = HashSet<String>(a.colours.keys)
        for (x in a.about.values) for (t in x.tags) used += t.name
        for (l in a.loose) used += l.tags
        val lost = used.filter { tags.ids(it).isEmpty() }; if (lost.isEmpty()) return
        shelf.arrange { x -> x.copy(names = x.names + lost.associate { n -> generateSequence(2) { it + 1 }.map { "$n~$it" }.first { it !in x.names && !fold.has("g/$it") } to n }) }
    }

    /** What the library holds that the lines do not say yet, as lines. */
    private fun edits(local: Flat, restored: MutableList<String>): List<SyncLine> {
        val out = ArrayList<SyncLine>()
        tooLarge = 0
        fun line(row: String, set: Map<String, Any?>) { out += asLines(row, set) { next() } }
        for ((row, l) in local) {
            // a folder that stands again because a work was put into it after it was deleted is said to stand, once:
            // else it would go again the day that work is taken out of it
            if (row.startsWith("d/") && SyncFold.GONE !in l && fold.top(row, SyncFold.GONE)?.value == true && base[row]?.containsKey(SyncFold.GONE) == false) line(row, mapOf(SyncFold.GONE to null, SyncFold.GONE_AT to null))
            val b = base[row]; if (b == l) continue
            // A WORK IN THE BIN SAYS NOTHING BUT THAT IT IS THERE. What the bin here holds of it may be older than what
            // another device wrote before it was deleted; said as this device's news, it would take that back.
            val binned = SyncFold.GONE in l; val gone = b != null && SyncFold.GONE in b
            if (binned && gone) continue
            if (binned && b != null) { line(row, l.filterKeys { it == SyncFold.GONE || it == SyncFold.GONE_AT }); continue }
            // put back here: only that is said, and the work then stands as the lines have it ([note])
            if (gone) { line(row, mapOf(SyncFold.GONE to null, SyncFold.GONE_AT to null)); restored += row; continue }
            val set = LinkedHashMap<String, Any?>()
            for ((k, v) in l) if (b?.get(k) != v) set[k] = v
            if (b != null) for (k in b.keys) if (k !in l) set[k] = null
            line(row, set)
        }
        for ((row, b) in base) if (row !in local && !row.startsWith("dev/") && SyncFold.GONE !in b) {
            // what was emptied out of the bin here is gone HERE; elsewhere it is still in the bin, which is that device's to empty
            if (row.startsWith("w/") || row.startsWith("d/") || row.startsWith("l/")) line(row, mapOf(SyncFold.GONE to true)) else line(row, b.keys.associateWith { null })
        }
        return out
    }

    /**
     * [set] of [row] as lines: one, or several when it is long, so no file of lines outgrows what one file may be on
     * its way through the phone's door. One value too large for any line is left out and counted ([tooLarge]).
     */
    private fun asLines(row: String, set: Map<String, Any?>, at: () -> Long): List<SyncLine> {
        val out = ArrayList<SyncLine>(1); var part = LinkedHashMap<String, Any?>(); var size = 0
        fun flush() { if (part.isNotEmpty()) out += SyncLine(row, at(), me, part, part.keys.mapNotNull { k -> fold.top(row, k)?.let { k to listOf(it.id) } }.toMap()); part = LinkedHashMap(); size = 0 }
        for ((k, v) in set) {
            val n = big(v)
            if (n > VALUE) { tooLarge++; continue }
            if (size + n > LINE) flush()
            part[k] = v; size += n + k.length
        }
        flush(); return out
    }

    /** About how long [v] is when written, without writing it. */
    private fun big(v: Any?): Int = when (v) { is String -> v.length + 2; is Map<*, *> -> v.entries.sumOf { (k, x) -> k.toString().length + 4 + big(x) }; is List<*> -> v.sumOf { big(it) + 1 }; else -> 12 }

    /** Writes this device's changes since the last time. How many lines; 0 when there was nothing. Cheap when nothing changed. */
    fun note(): Int = whole { noted() }
    private fun noted(): Int {
        if (!load() || !joined) return 0
        if (mend) { apply(base.keys + local().keys, local(), base, true); mend = false; pending = null; persist() }
        nameTags()
        val restored = ArrayList<String>(); val l = edits(local(), restored)
        if (!fold.has("dev/$me")) write(listOf(SyncLine("dev/$me", next(), me, mapOf("name" to deviceName))))
        claim()
        write(l)
        if (restored.isNotEmpty()) apply(restored, local(), base, false)
        return l.size
    }

    /**
     * WHICH FOLDER EACH COLLECTION OF ZOTERO'S IS HERE, said on this device's own row (`zf/<Zotero's key>`), which older
     * versions pass over. Two devices that read one Zotero before 2026-12-27 each made folders of their own of it; from
     * what each says, every device finds the same pairs and keeps the same one of the two ([onlyOne]).
     */
    private fun claim() {
        val row = "dev/$me"; val mine = shelf.zoteroHeard(); val set = LinkedHashMap<String, Any?>()
        for ((k, id) in mine) if (fold.top(row, "$CLAIM$k")?.value != id) set["$CLAIM$k"] = id
        // what was deleted for good, or made one with another, before anything was carried: no line says so, and another device that
        // reads the same Zotero would bring it all back (the seventh walk, 4)
        val v = shelf.syncView(); val buried = (v.removed + v.arranged.same.keys).filter { it !in v.items && it !in v.bin && !fold.has("w/$it") }.toSet()
        for (id in buried) if (fold.top(row, "$BURIED$id")?.value == null) set["$BURIED$id"] = shelf.saidOf(id).firstOrNull().orEmpty().filterKeys { it in KNOWN_BY }
        for (k in fold.keys(row)) if (k.startsWith(BURIED) && k.substring(BURIED.length).let { it in v.items || it in v.bin } && fold.top(row, k)?.value != null) set[k] = null
        for (k in fold.keys(row)) if (k.startsWith(CLAIM) && k.substring(CLAIM.length) !in mine && fold.top(row, k)?.value != null) set[k] = null
        if (set.isNotEmpty()) write(asLines(row, set) { next() })
    }
    /** Works another device deleted, or made one with another, that are not here, with what each was ([Shelf.goneThere]). */
    private fun goneThere(): Map<String, Map<String, Any?>> {
        val v = shelf.syncView(); val out = HashMap<String, Map<String, Any?>>(); val none = TagNames(emptyMap())
        for ((row, t) in base) if (row.startsWith("w/") && SyncFold.GONE in t) row.substring(2).let { id -> if (id !in v.items && id !in v.bin) out[id] = SyncShape.work(id, t, null, null, emptySet(), none).first.csl }
        for (d in fold.rows()) if (d.startsWith("dev/") && d != "dev/$me") for (k in fold.keys(d)) if (k.startsWith(BURIED)) k.substring(BURIED.length).let { id -> if (id !in v.items && id !in v.bin && id !in out && (!fold.has("w/$id") || fold.gone("w/$id"))) Json.obj(fold.top(d, k)?.value)?.let { m -> out[id] = m.entries.associate { it.key.toString() to it.value } } }
        return out
    }
    /** Folders and notes that two devices each made of one thing of Zotero's, one again ([Shelf.oneOfEach]). How many of each went. */
    private fun onlyOne(): Pair<Int, Int> {
        val by = HashMap<String, HashSet<String>>(); val live = shelf.arrangement.folders.map { it.id }.toSet()
        for (d in fold.rows()) if (d.startsWith("dev/")) for (k in fold.keys(d)) if (k.startsWith(CLAIM)) (fold.top(d, k)?.value as? String)?.takeIf { it in live }?.let { by.getOrPut(k.substring(CLAIM.length)) { HashSet() } += it }
        val into = HashMap<String, String>()
        for ((k, ids) in by) { if (ids.size < 2) continue; val stay = shelf.zoteroId("f-", k).takeIf { it in ids } ?: ids.min(); for (i in ids) if (i != stay) into[i] = stay }
        // (a folder that is two collections' at once, adopted by its name, is left as it is)
        for (k in into.keys.toList()) { var x = into.getValue(k); var n = 0; while (x in into && n++ < 40) x = into.getValue(x); if (n >= 40 || x == k) into.remove(k) else into[k] = x }
        return shelf.oneOfEach(into)
    }

    // ── putting it into the library ──────────────────────────────────────

    private class Seen { val by = LinkedHashMap<String, IntArray>(); fun add(dev: String, what: Int) { by.getOrPut(dev) { IntArray(8) }[what]++ } }

    /** Makes the library say what [target] says, for [rows] (or for everything, [all]); what it changed, by device. */
    private fun apply(rows: Collection<String>, local: Flat, target: Flat, all: Boolean): Seen {
        val v = shelf.syncView(); val a = v.arranged; val seen = Seen()
        // whose change it is: the last to write one of the things that differ here (not the last to write anything in the row)
        fun who(row: String): String {
            val l = local[row].orEmpty(); val t = target[row].orEmpty()
            return (l.keys + t.keys).filter { l[it] != t[it] }.mapNotNull { fold.top(row, it) }.maxWithOrNull(compareBy<Reg> { it.at }.thenBy { it.by })?.by ?: fold.last(row)?.by.orEmpty()
        }
        // what is too large to be carried is in no line: it stays in the library as it is here
        fun tgt(row: String): Map<String, Any?>? { val t = target[row] ?: return null; val l = local[row] ?: return t; val keep = l.filter { (k, x) -> k !in t && big(x) > VALUE }; return if (keep.isEmpty()) t else t + keep }
        val differ = rows.filter { local[it] != tgt(it) }
        if (differ.isEmpty() && !all) return seen
        // folders: whole, in the person's order; one that would stand inside itself (moved two ways at once) goes to the top
        val live = target.filter { it.key.startsWith("d/") && SyncFold.GONE !in it.value }
        val parent = HashMap<String, String>(); for ((k, r) in live) parent[k.substring(2)] = Json.text(r["parent"]).takeIf { "d/$it" in live }.orEmpty()
        for (id in parent.keys.sorted()) { var p = parent[id]; var n = 0; while (!p.isNullOrEmpty() && p != id && n++ < 200) p = parent[p]; if (p == id) parent[id] = "" }
        val folders = if (!all && differ.none { it.startsWith("d/") }) a.folders else live.entries.sortedWith(compareBy({ (it.value["ord"] as? Double) ?: Double.MAX_VALUE }, { it.key })).map { (k, r) -> SyncShape.folder(k.substring(2), r).let { f -> f.copy(parent = parent[f.id].orEmpty()) } }
        if (folders != a.folders) for (d in differ) if (d.startsWith("d/")) seen.add(who(d), FOLDER)
        val alive = folders.map { it.id }.toSet()
        val names = LinkedHashMap<String, String>(); val coloured = ArrayList<Triple<Double, String, String>>()
        for ((k, r) in target) if (k.startsWith("g/")) { val id = k.substring(2); (r["name"] as? String)?.let { names[id] = it }; (r["colour"] as? String)?.let { coloured += Triple((r["ord"] as? Double) ?: Double.MAX_VALUE, id, it) } }
        val tags = TagNames(if (names == a.names) a.names else names)
        val colours = LinkedHashMap<String, String>(); for ((_, id, c) in coloured.sortedWith(compareBy({ it.first }, { it.second }))) colours.putIfAbsent(tags.name(id), c)
        val same = target.filter { it.key.startsWith("s/") }.mapNotNull { (k, r) -> (r["into"] as? String)?.let { k.substring(2) to it } }.toMap()
        val versions = target.filter { it.key.startsWith("v/") }.mapNotNull { (k, r) -> Version.of(r)?.let { k.substring(2) to it } }.toMap().let { if (it == a.versions) a.versions else it }
        val apart = target.filter { it.key.startsWith("x/") && it.value["apart"] == true }.map { it.key.substring(2) }.toSet()
        val every = all || names != a.names || alive != a.folders.map { it.id }.toSet()

        val items = LinkedHashMap(v.items); val bin = LinkedHashMap(v.bin); var removed = v.removed; val about = LinkedHashMap(a.about); val fresh = ArrayList<Shelf.Item>()
        for (row in if (every) target.keys.filter { it.startsWith("w/") } else differ.filter { it.startsWith("w/") }) {
            val t = tgt(row) ?: continue; val id = row.substring(2); val changed = local[row] != t
            if (SyncFold.GONE in t) {
                val it = items.remove(id)
                // never here, and deleted there: it is not brought in here either, when this device reads the same Zotero or the same file
                if (it == null) { if (id !in bin) removed = removed + id + markOf(t); continue }
                bin[id] = Shelf.Binned(it, Json.text(t[SyncFold.GONE_AT]).ifEmpty { stamp() }, a.of(id)); about.remove(id); removed = removed + id + markOf(t); seen.add(who(row), DELETED)
                continue
            }
            val here = id in items; val old = items[id] ?: bin[id]?.item
            val (item, ab) = SyncShape.work(id, t, old, if (here) a.of(id) else bin[id]?.about, alive, tags)
            if (here) { if (items[id] !== item) items[id] = item } else { fresh += item; removed = removed - id - markOf(t); seen.add(who(row), if (bin.remove(id) != null) BACK else ADDED) }
            if (here && changed) seen.add(who(row), CHANGED)
            if (ab.isEmpty) about.remove(id) else if (about[id] !== ab) about[id] = ab
        }
        for (i in fresh.sortedWith(compareBy({ it.added }, { it.id }))) items[i.id] = i
        val looseRows = target.keys.filter { it.startsWith("l/") }.mapNotNull { k -> tgt(k)?.takeIf { SyncFold.GONE !in it }?.let { k to it } }.toMap()
        val loose = if (!every && differ.none { it.startsWith("l/") }) a.loose else {
            val now = looseRows.mapNotNull { (k, r) -> SyncShape.loose(k.substring(2), r, alive, tags) }.associateBy { it.note.id }; val was = a.loose.map { it.note.id }.toSet()
            a.loose.mapNotNull { now[it.note.id]?.let { n -> if (n == it) it else n } } + now.values.filter { it.note.id !in was }.sortedWith(compareBy({ it.note.changed }, { it.note.id }))
        }
        for (d in differ) if (d.startsWith("l/")) seen.add(who(d), NOTE)
        for (d in differ) if (d.startsWith("m/")) { val (w, f) = d.substring(2).split('\t', limit = 2).let { it[0] to it.getOrElse(1) { "" } }; shelf.marks.put(w, f, SyncShape.marks(target[d].orEmpty())); seen.add(who(d), MARKS) }
        // a path that was not in the library here, its bin included, came with these lines. Written down BEFORE it is in the library.
        val had = (a.about.values + v.bin.values.map { it.about }).flatMapTo(HashSet()) { x -> x.files.map { it.path } }
        links.came(about.values.flatMap { x -> x.files.map { it.path } }.filter { it !in had })
        shelf.synced(if (items == v.items && items.keys.toList() == v.items.keys.toList()) v.items else items, Arrangement(folders, about, colours, same, loose, tags.names, versions, apart), if (bin == v.bin) v.bin else bin, removed)
        return seen
    }

    /** Zotero's address of a work's row that stands under another name, as a set of one or none. */
    private fun markOf(row: Map<String, Any?>): Set<String> = setOfNotNull(Json.text(Json.obj(Json.obj(row["c/custom"])?.get(Carried.OURS))?.get("zotero")).ifEmpty { null })

    /** A note two or more devices changed without knowing of each other is kept once for each, as lines every device makes alike. */
    private fun copies(rows: Collection<String>): Int {
        val out = ArrayList<SyncLine>(); var n = 0
        for (row in rows) {
            // a work that was deleted after the note was changed stays deleted: its note is in the bin with it
            if (fold.gone(row)) continue
            val keys = if (row.startsWith("w/")) fold.keys(row).filter { it.startsWith("n/") } else if (row.startsWith("l/")) listOf("text") else continue
            for (k in keys.toList()) {
                val (x, others) = fold.conflict(row, k) ?: continue
                val set = LinkedHashMap<String, Any?>(); set[k] = x.value
                for (y in others) {
                    val tail = "~" + y.hash.take(6)
                    if (y.value != null && row.startsWith("w/") && fold.top(row, k + tail) == null) Json.obj(y.value)?.let { m -> set[k + tail] = SyncJson.norm(m.filterKeys { it != "from" }); n++ }
                    if (y.value is String && row.startsWith("l/") && !fold.has(row + tail)) { out += SyncLine(row + tail, next(), me, base[row].orEmpty().filterKeys { it != "from" && it != "html" && it != SyncFold.GONE && it != SyncFold.GONE_AT } + ("text" to y.value)); n++ }
                }
                out += SyncLine(row, next(), me, set, mapOf(k to fold.ids(row, k)))
            }
        }
        write(out); return n
    }

    /**
     * Works two devices each brought in for themselves become one, the same one everywhere, where they are certainly one
     * ([Same.judge]; Jim, 2026-12-23: a phone that had made a copy of its own from a file must join "one library", with
     * nothing twice). Two of Zotero's own items never do, nor does anything where one device alone has two that fit: that
     * is the person's to settle, in Duplicates. The one that stays is Zotero's when one of them is (so a later reading of
     * Zotero still knows it), else the smaller id. What only the other knew is given to it; where this device had changed
     * the other by hand and a field differs, the difference is listed with the fields that differ ([conflicts]).
     */
    private fun twins(touched: Set<String>): Int {
        val v = shelf.syncView(); if (v.items.isEmpty()) return 0
        val by = HashMap<String, ArrayList<Shelf.Item>>(); for (i in v.items.values) for (n in names.getOrPut(i) { Same.Side(i.csl, i.work).names() }) by.getOrPut(n) { ArrayList(1) } += i
        if (names.size > v.items.size * 2 + 64) names.keys.retainAll(v.items.values.toSet())
        var first = 0
        // WHAT THIS DEVICE DID TO A WORK BEFORE THE LIBRARIES MET holds when the other brings the same work of the same file (the seventh walk, 8).
        // Deleted here: the other's copy, held since before and with nothing written on it, goes to the bin as well, where it can be put
        // back. Changed here: it is known by what the file had said of it, and is one work with what was changed here on it.
        fun met(csl: Map<String, Any?>) = Same.Side(csl).let { x -> x.names().flatMap { by[it].orEmpty().let { l -> if (l.size > 200) emptyList() else l } }.distinct().filter { "w/${it.id}" in touched && fold.maker("w/${it.id}") != me && fold.begun("w/${it.id}") && Same.judge(x, Same.Side(it.csl, it.work)) == Same.Is.SAME } }
        val bye = v.bin.values.filter { ZoteroKnown.address(it.item) == null && it.item.id !in v.arranged.same }.flatMap { met(it.item.csl) }.filter { fold.untouched("w/${it.id}") && v.arranged.of(it.id).let { a -> a.notes.isEmpty() && a.files.isEmpty() } }.map { it.id }.distinct()
        if (bye.isNotEmpty()) shelf.remove(bye, stamp())
        for (i in v.items.values) { if (!i.edited || ZoteroKnown.address(i) != null || i.id in bye) continue
            for (said in shelf.saidOf(i.id)) { val o = met(said).singleOrNull { it.id != i.id && it.id !in bye } ?: continue; val f = Meanwhile.fields(said, i.csl, o.csl); if (f.clash.isNotEmpty() || Same.judge(Same.Side(i.csl, i.work), Same.Side(o.csl, o.work)) == Same.Is.SAME) continue
                shelf.keepCsl(o.id, f.csl, stamp()); shelf.merge(minOf(o.id, i.id), listOf(maxOf(o.id, i.id)), stamp()); shelf.item(minOf(o.id, i.id))?.let { x -> shelf.keepCsl(x.id, f.csl + ("id" to x.id), stamp()) }; first++; break } }
        val near = LinkedHashSet<Shelf.Item>(); for ((n, l) in by) if (l.size > 1 && !Same.crowded(n, l.size) && l.any { "w/${it.id}" in touched }) near += l
        if (near.isEmpty()) return first
        var n = 0
        for (g in Doubles.groups(near.sortedBy { it.id }.map { Placed(it.csl, it.work, About()) }, v.arranged.apart)) {
            if (!g.sure) continue
            // one that was made one with another before and stands again was put back by the person: it is left alone
            val items = shelf.syncView().items; val here = g.works.map { it.id }.filter { it in items && !fold.has("s/$it") }
            if (here.size < 2 || here.none { "w/$it" in touched } || here.mapNotNull { ZoteroKnown.address(items[it]) }.distinct().size > 1 || here.map { fold.maker("w/$it") }.distinct().size < here.size) continue
            val into = here.filter { ZoteroKnown.address(items[it]) != null }.minOrNull() ?: here.min()
            val keep = items.getValue(into)
            for (o in here - into) { val other = items.getValue(o); if (!other.edited) continue
                var listed = 0
                for ((k, x) in other.csl) { if (k == "id" || k == "custom" || k == "type" || k == "citation-key" || listed >= 12) continue; val mine = keep.csl[k] ?: continue
                    if (Json.line(SyncJson.norm(mine)) != Json.line(SyncJson.norm(x))) { Differ("w/$into", "c/$k", SyncJson.norm(mine), SyncJson.norm(x), name(fold.maker("w/$into")), name(fold.maker("w/$o")), true).let { had[it.name] = it }; listed++ } }
            }
            shelf.merge(into, here - into, stamp()); n += here.size - 1
        }
        return n + first
    }
    private val names = java.util.IdentityHashMap<Shelf.Item, List<String>>()

    /**
     * One round: this device's changes written, the others' read and put in place. What it brought, in words for a
     * person; null when nothing came.
     */
    fun step(): News? = whole { stepped() }
    private fun stepped(): News? {
        if (!load()) return null
        if (!joined) return join()
        // (once a start: what the lines say was deleted and is not here, for a library from before that was remembered)
        if (!knewGone) { knewGone = true; val v = shelf.syncView(); val gone = base.filter { (k, r) -> k.startsWith("w/") && SyncFold.GONE in r && k.substring(2) !in v.items }.flatMap { (k, r) -> markOf(r) + k.substring(2) }.toSet() - v.removed
            if (gone.isNotEmpty()) shelf.synced(v.items, v.arranged, v.bin, v.removed + gone) }
        noted()
        val (fresh, upTo) = read()
        // nothing new, but a forgetting read before a stop was never answered: it is answered now
        if (fresh.isEmpty()) return forgottenBy()?.let { said(Seen(), 0, 0, returned(it)) }
        val before = local(); val touched = fresh.map { it.row }.toSet()
        for (l in fresh) { fold.add(l); heard(l) }
        val off = forgottenBy()
        refresh(touched)
        val rows = touched + base.keys.filter { it.startsWith("d/") }
        pending = upTo; persist()
        val seen = apply(rows, before, base, false)
        val kept = copies(touched); if (kept > 0) apply(touched + base.keys.filter { it.startsWith("l/") }, local(), base, false)
        val one = twins(touched); val (folders, notes) = onlyOne()
        applied.putAll(upTo); pending = null
        noted(); acks(fresh)
        return said(seen, kept, one, returned(off), folders, notes)
    }

    private fun acks(fresh: List<SyncLine>) {
        val from = fresh.filter { !it.row.startsWith("dev/") && it.by != me }.map { it.by }.toSet(); if (from.isEmpty()) return
        write(listOf(SyncLine("dev/$me", next(), me, linkedMapOf<String, Any?>("name" to deviceName).also { m -> for (d in from) m["saw/$d"] = (heardAt[d] ?: 0).toDouble() })))
    }

    private fun said(seen: Seen, kept: Int, one: Int, back: String? = null, folders: Int = 0, notes: Int = 0): News? {
        val lines = ArrayList<String>()
        if (back != null) lines += back
        fun n(k: Int, a: String, b: String) = if (k == 1) "1 $a" else "$k $b"
        for ((dev, c) in seen.by) {
            val on = "on ${name(dev)}"; val parts = ArrayList<String>()
            if (c[ADDED] > 0) parts += n(c[ADDED], "work added", "works added")
            if (c[CHANGED] > 0) parts += n(c[CHANGED], "work changed", "works changed")
            if (c[DELETED] > 0) parts += n(c[DELETED], "work deleted (it is in the bin here)", "works deleted (they are in the bin here)")
            if (c[BACK] > 0) parts += n(c[BACK], "work you deleted is back: it was changed there after you deleted it", "works you deleted are back: they were changed there after you deleted them")
            if (c[FOLDER] > 0) parts += n(c[FOLDER], "folder changed", "folders changed")
            if (c[NOTE] > 0) parts += n(c[NOTE], "note of its own changed", "notes of their own changed")
            if (c[MARKS] > 0) parts += n(c[MARKS], "PDF's marks changed", "PDFs' marks changed")
            if (parts.isNotEmpty()) lines += parts.joinToString(", ").replaceFirstChar { it.uppercase() } + " $on."
        }
        if (kept > 0) lines += if (kept == 1) "A note was changed on two devices at once: both are kept." else "$kept notes were changed on two devices at once: both are kept."
        if (one > 0) lines += if (one == 1) "A work that two devices each had is one now." else "$one works that two devices each had are one now."
        if (folders > 0) lines += if (folders == 1) "A folder of Zotero's that two devices each had is one now." else "$folders folders of Zotero's that two devices each had are one each now."
        if (notes > 0) lines += if (notes == 1) "A note of Zotero's that was here twice is here once now." else "$notes notes of Zotero's that were here twice are here once now."
        if (both.isNotEmpty()) lines += n(both.size, "field was changed on two devices at once: the later is kept, the other is shown", "fields were changed on two devices at once: the later is kept, the others are shown") + "."
        val out = if (lines.isEmpty()) null else News(stamp(), lines)
        if (out != null) news = out
        persist(); return out
    }

    // ── the first time ───────────────────────────────────────────────────

    /**
     * This device begins (or begins again, its library put back from an earlier day). What it holds is written as what
     * it began with, below every real change ([SyncFold.began]) and only where it would stand: so what the other
     * devices changed stands over it, what only this device has is added, and the end is the same in whatever order the
     * others' files arrive. Then the library is made to say what the lines say.
     */
    private fun join(): News? {
        val (fresh, upTo) = read()
        for (l in fresh) { fold.add(l); heard(l) }
        val off = forgottenBy()
        base = Flat(); for (r in fold.rows()) rowOf(r)?.let { base[r] = it }
        identities()
        val mine = local(); for (r in shelf.syncView().removed) if (shelf.lasting(r) && "w/$r" !in mine) mine["w/$r"] = mapOf(SyncFold.GONE to true)
        val a = shelf.arrangement; val at = began(); val low = Reg(null, at, me, emptyList())
        // a folder here that stands where one of the carried library stands is that folder
        val theirs = base.filter { it.key.startsWith("d/") && SyncFold.GONE !in it.value }
        fun path(id: String): List<String> { val out = ArrayList<String>(); var x: String? = id; while (x != null && out.size < 60) { val r = theirs["d/$x"] ?: break; out += Json.text(r["name"]); x = Json.text(r["parent"]).ifEmpty { null } }; return out.reversed() }
        val byPath = theirs.filter { it.value["find"] == null }.keys.map { it.substring(2) }.associateBy { path(it) }
        val to = a.folders.filter { it.find == null && "d/${it.id}" !in base }.mapNotNull { f -> byPath[a.path(f.id)]?.let { f.id to it } }.toMap()
        fun key(k: String) = if (k.startsWith("f/")) to[k.substring(2)]?.let { "f/$it" } ?: k else k
        var added = 0; val came = base.count { (k, r) -> k.startsWith("w/") && SyncFold.GONE !in r && mine[k]?.containsKey(SyncFold.GONE) != false }
        val looseTexts = base.filter { it.key.startsWith("l/") }.values.map { it["text"] }.toSet()
        fun wins(row: String, k: String) = fold.top(row, k).let { it == null || low.after(it) }
        val out = ArrayList<SyncLine>(); tooLarge = 0
        for ((row0, m0) in mine) {
            val row = if (row0.startsWith("d/")) to[row0.substring(2)]?.let { "d/$it" } ?: row0 else row0
            val m = if (to.isEmpty()) m0 else m0.entries.associate { (k, v) -> key(k) to (if (k == "parent") to[v] ?: v else v) }
            val t = base[row]; val known = fold.has(row); val set = LinkedHashMap<String, Any?>()
            when {
                // the carried library knows it, deleted or standing, and here it is the other: the carried one stands
                known && row.startsWith("w/") && ((t != null && SyncFold.GONE in t) != (SyncFold.GONE in m)) -> {}
                known && row.startsWith("w/") && SyncFold.GONE in m -> {}
                row.startsWith("w/") -> {
                    val texts = t.orEmpty().filter { it.key.startsWith("n/") }.values.map { Json.obj(it)?.get("text") }.toSet()
                    for ((k, v) in m) when {
                        t != null && v == t[k] -> {}
                        k.startsWith("n/") -> if (Json.obj(v)?.get("text") !in texts) { if (wins(row, k)) set[k] = v else if (wins(row, "$k~j")) set["$k~j"] = v }
                        wins(row, k) -> set[k] = v
                        k.startsWith("c/") && k != "c/custom" && t != null && k in t && fold.top(row, k)?.by != me -> Differ(row, k, t[k], v, fold.top(row, k)?.by.orEmpty(), deviceName, true).let { had[it.name] = it }
                    }
                    if (!known && SyncFold.GONE !in m) added++
                }
                row.startsWith("l/") -> if (m["text"] !in looseTexts) { if (!known) set.putAll(m) else if (m["text"] != t?.get("text") && !fold.has("$row~j")) out += asLines("$row~j", m) { at } }
                else -> for ((k, v) in m) if ((t == null || v != t[k]) && wins(row, k)) set[k] = v
            }
            out += asLines(row, set) { at }
        }
        joined = true; pending = upTo
        if (!fold.has("dev/$me")) out += SyncLine("dev/$me", next(), me, mapOf("name" to deviceName))
        val alone = fold.size == 0 && to.isEmpty()
        write(out); persist()
        if (!alone) apply(base.keys + mine.keys, mine, base, true)
        // a library this device had made for itself (a file opened here before): the works both have are one, not two
        val one = if (alone) 0 else twins(base.keys + mine.keys); claim(); onlyOne()
        applied.putAll(upTo); pending = null
        noted(); acks(fresh)
        val back = returned(off)
        if (fresh.isEmpty() && came == 0 && had.isEmpty() && back == null && one == 0) { persist(); return null }
        val lines = ArrayList<String>()
        if (back != null) lines += back
        lines += "This device now holds the library your other devices carry" + (if (came > 0) ": ${if (came == 1) "1 work came" else "$came works came"}" else "") + (if (added - one > 0) ", ${if (added - one == 1) "1 work of this device was added to it" else "${added - one} works of this device were added to it"}" else "") + "."
        if (one > 0) lines += if (one == 1) "A work that two devices each had is one now." else "$one works that two devices each had are one now."
        if (had.isNotEmpty()) lines += (if (had.size == 1) "1 field was different here: the carried one is kept, and yours is shown." else "${had.size} fields were different here: the carried ones are kept, and yours are shown.")
        news = News(stamp(), lines); persist(); return news
    }

    /**
     * A WORK GOES TO OTHER DEVICES UNDER AN IDENTITY OF ITS OWN (docs/EUREFERENCES.md "What a work is"). A library from
     * before 2026-12-25 calls a work from a file by the file's key, and two people's files, or two of one person's
     * devices, both have a smith2020. So before anything of this library is written for the others, each such work gets an
     * identity made by chance, unless the carried library has a work under that very name that is certainly the same one,
     * or that this device wrote itself: then the name is what the devices have agreed on, and it stays. Works both have
     * under two identities are found by what they are ([twins]).
     */
    private fun identities() {
        val v = shelf.syncView(); val tags = TagNames(emptyMap())
        shelf.renamed((v.items.values + v.bin.values.map { it.item }).filter { i ->
            if (shelf.lasting(i.id)) false else if (fold.wrote("w/${i.id}", me)) false else {
                val t = base["w/${i.id}"]; t == null || SyncShape.work(i.id, t, null, null, emptySet(), tags).first.let { o -> Same.entry(o.csl) != Same.entry(i.csl) && Same.judge(Same.Side(o.csl, o.work), Same.Side(i.csl, i.work), sameKey = true) != Same.Is.SAME } }
        }.map { it.id })
    }

    // ── for the screens ──────────────────────────────────────────────────

    fun name(device: String): String = if (device == me) deviceName else (fold.top("dev/$device", "name")?.value as? String)?.ifEmpty { null } ?: "another device"
    /** The other devices that carry this library, each with what it has not said it has. One that was forgotten is not among them. */
    fun devices(): List<Device> { load(); return fold.rows().filter { it.startsWith("dev/") && it != "dev/$me" }.map { it.substring(4) }.filter { !forgotten(it) }.sorted().map { d ->
        val saw = (fold.top("dev/$d", "saw/$me")?.value as? Number)?.toLong() ?: 0
        Device(d, name(d), ownAts.count { it > saw }, heardAt[d] ?: 0) } }
    // ── a device no longer used ──────────────────────────────────────────
    //
    // "FORGET THIS DEVICE" (Jim, 2026-12-22) takes a device out of the list, on every device, and does nothing else. It
    // is one line on the device's own row, `dev/<id>` `forgot`. NOT ONE LINE THE DEVICE WROTE IS TAKEN AWAY OR PASSED
    // OVER, before or after: its lines are part of what the library is (a device that joins next year reads them), and
    // a line of it that only arrives later (a change it had made and not sent) is folded like any other, by its own
    // time, so it stands only where nothing later was changed, shows where two differ, and is named in what came.
    //
    // A device is forgotten while the forgetting is LATER than everything the device itself has said. So old lines of
    // it that turn up do not bring it back, and the day it is used again they do: it reads the line, a device never
    // writes a time that is not later than every line it has read, and it says its name again ([returned]). It is then
    // in the list everywhere, says here that it had been forgotten, and goes on as a device that was away for weeks:
    // what it holds is not written over anyone, because what it holds was never a change.

    /** The latest thing [d] said itself, in any line of it read here. */
    private fun lastOf(d: String): Long = maxOf(if (d == me) ownAts.lastOrNull() ?: 0 else heardAt[d] ?: 0, fold.keys("dev/$d").mapNotNull { fold.top("dev/$d", it) }.filter { it.by == d }.maxOfOrNull { it.at } ?: 0)
    /** [d] was taken out of the list, and has said nothing since. */
    fun forgotten(d: String): Boolean = fold.top("dev/$d", FORGOT).let { it != null && it.value == true && it.by != d && it.at > lastOf(d) }
    /**
     * Takes [device] out of the list of devices, here and (once the line is carried) on every device. Nothing of the
     * library changes and nothing the device wrote is dropped. False when there is nothing to do: it is not a device of
     * this library, it is this device, it is forgotten already, or this device does not carry yet.
     */
    fun forget(device: String): Boolean = whole {
        if (!load() || !joined || device == me || !fold.has("dev/$device") || forgotten(device)) false
        else { write(listOf(SyncLine("dev/$device", next(), me, mapOf(FORGOT to true)))); true }
    }
    /** Who took this device out of the list, as the lines just read say, before anything is written in answer; null when nobody has. */
    private fun forgottenBy(): String? = if (forgotten(me)) fold.top("dev/$me", FORGOT)?.by else null
    /** This device had been forgotten ([by]) and is in use: it says its name again, later than the forgetting. What to tell the person; null when it was not. */
    private fun returned(by: String?): String? {
        if (by == null || !joined) return null
        write(listOf(SyncLine("dev/$me", next(), me, mapOf("name" to deviceName))))
        return "This device had been taken off the list of devices on ${name(by)}. It carries the library again and is back on the list; nothing it changed was lost."
    }

    /** Notes of the person's own, and works out of folders of theirs, that an earlier version took away when it read Zotero after an export had been brought in. */
    class Lost(val work: String, val notes: List<Note>, val folders: List<String>)
    /**
     * What the lines still hold of that. A line does not say whether a reading or a person took a thing off, so it is only
     * what such a reading left behind: notes that had come in one of our own files, and works taken out of a folder of the
     * person's, two or more at one moment. It is offered, once, and never put back unasked.
     */
    fun lost(): List<Lost> {
        if (mended <= 0 || !load()) return emptyList()
        val v = shelf.syncView(); val a = v.arranged; val zotero = shelf.zoteroFolders(); val live = a.folders.mapTo(HashSet()) { it.id }
        class Gone(val work: String, val at: Long, val by: String, val folder: String)
        val notes = LinkedHashMap<String, ArrayList<Note>>(); val out = ArrayList<Gone>()
        for (id in v.items.keys) { val row = "w/$id"; for (k in fold.keys(row)) {
            if (!k.startsWith("n/") && !k.startsWith("f/")) continue
            val (x, was) = fold.taken(row, k) ?: continue; if (x.at >= mended) continue
            if (k.startsWith("n/")) { val n = SyncShape.note(k.substring(2), was) ?: continue; if (n.from.isNotEmpty() && !n.from.startsWith("zotero/") && a.of(id).notes.none { it.text == n.text }) notes.getOrPut(id) { ArrayList() } += n }
            else { val f = k.substring(2); if (f in live && f !in zotero && f !in a.of(id).folders) out += Gone(id, x.at, x.by, f) } } }
        val folders = LinkedHashMap<String, ArrayList<String>>()
        for (l in out.groupBy { it.by to it.folder }.values) { val s = l.sortedBy { it.at }; var from = 0
            for (i in 1..s.size) if (i == s.size || s[i].at - s[i - 1].at > 1000) { if (i - from > 1) for (g in s.subList(from, i)) folders.getOrPut(g.work) { ArrayList() } += g.folder; from = i } }
        return (notes.keys + folders.keys).distinct().map { Lost(it, notes[it].orEmpty(), folders[it].orEmpty()) }
    }
    /** [lost] is settled: put back ([yes]), as one change that can be taken back, or left; it is not offered again. */
    fun settleLost(yes: Boolean): Shelf.Change? = whole {
        val l = if (yes) lost() else emptyList(); mended = 0; persist()
        if (l.isEmpty()) null else shelf.arrange { a -> var x = a; for (g in l) x = x.with(g.work, x.of(g.work).let { o -> o.copy(notes = o.notes + g.notes.filter { n -> o.notes.none { it.id == n.id } }, folders = (o.folders + g.folders).distinct()) }); x }
    }

    /** Changes written here, all told. */
    val written: Int get() { load(); return ownAts.size }
    /** Fields that stand one way and were another: on two devices at once, or here when this device joined. */
    fun conflicts(): List<Differ> { load(); val shown = both.values.map { it.row + "\t" + it.key }.toSet(); return (both.values + had.values.filter { h -> h.name !in shown && (fold.top(h.row, h.key)?.let { SyncJson.norm(it.value) != SyncJson.norm(h.other) } ?: false) }).toList() }

    /** [d] is settled: [takeOther] puts the other value in the field, else what stands is kept. Every device learns it. */
    fun settle(d: Differ, takeOther: Boolean) = whole {
        if (load()) {
            if (d.joined) had.remove(d.name)
            val top = fold.top(d.row, d.key)
            // taken: a change that says it knew the one that stood and the one it takes, and no other, so a third
            // device's change of the same field stays shown. Let be: only that this one was seen, which changes no value.
            val knew = if (d.joined) fold.ids(d.row, d.key) else listOfNotNull(top?.id, d.otherId.ifEmpty { null })
            if (takeOther) { write(listOf(SyncLine(d.row, next(), me, mapOf(d.key to SyncJson.norm(d.other)), mapOf(d.key to knew)))); apply(listOf(d.row), local(), base, false) }
            else if (!d.joined && d.otherId.isNotEmpty()) write(listOf(SyncLine(d.row, next(), me, mapOf(SyncFold.OK + d.otherId to true))))
            persist()
        }
    }

    companion object {
        const val DIR = "log"
        /** On a device's row: a work deleted for good, or made one with another, before the lines knew it ([claim]), with what it is known by. */
        const val BURIED = "gz/"
        private val KNOWN_BY = setOf("type", "title", "author", "issued", "DOI", "ISBN", "PMID", "container-title", "volume", "issue", "page", "publisher", "URL", "citation-key", "edition")
        /** On a device's row: which folder a collection of Zotero's is on it ([claim]). */
        const val CLAIM = "zf/"
        /** On a device's row: it was taken out of the list ([forget]). It stands while it is later than all the device has said. */
        const val FORGOT = "forgot"
        /** A file of lines is closed at this size: under the 512 KB one file may have on its way through the phone's door. */
        const val SEGMENT = 300 * 1024
        /** A file this long gets no more small changes; the next one starts a new file. */
        const val SMALL = 32 * 1024
        /** A line is closed at about this many characters, and a row that says more goes on in the next. */
        const val LINE = 96 * 1024
        /** One value longer than this is not carried. */
        const val VALUE = 160 * 1024
        private const val ADDED = 0; private const val CHANGED = 1; private const val DELETED = 2; private const val BACK = 3; private const val FOLDER = 4; private const val NOTE = 5; private const val MARKS = 6
    }
}

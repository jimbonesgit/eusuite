package com.eumeter.eubooks.core

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * KINDLE'S KFX (what Kindle for PC and the newer e-readers download), WITHOUT A
 * LOCK, read into an EPUB of our own (docs/EUBOOKS.md §6, "KFX").
 *
 * Amazon publishes no description of KFX. What is here was written from the
 * public Ion specification ([IonReader]) and from public accounts of the
 * container (MobileRead's wiki and forum threads on KFX; the layout as the
 * Calibre "KFX Input" plugin by jhowell understands it was read to learn the
 * numbers below, and none of its code is copied). The numbers are Amazon's own
 * names in its table "YJ_symbols", which is not in the file: a name there is
 * known only by its number, written here as "$260".
 *
 * A book is one container or several (a Kindle download folder: the book's
 * .azw, its .azw.res with the pictures, its .azw.md with its names; an
 * e-reader's .kfx with a .sdr folder; or all of them in one zip). A container:
 *
 *     "CONT"  version u16  header length u32  info at u32  info length u32      (little-endian)
 *     info (Ion): $410 packing, $411 lock, $413/$414 the index, $415/$416 the names of this file
 *     index: 24 bytes a piece: id u32, kind u32, at u64 (from the header's end), length u64
 *     a piece: "ENTY" version u16 header length u32, its info (Ion: $410, $411), then Ion data,
 *              or for $417 the bytes of a picture as they are
 *
 * The pieces used: $538 / $258 reading order → $260 sections → $259 storylines
 * → their content, whose words stand in $145; $157 styles (bold, slanted,
 * centred); $164 + $417 pictures; $266 anchors for links; $389 the contents and
 * the printed pages; $490 the book's names; $550 where each Kindle location
 * begins, which is how a Kindle highlight's location becomes a place here.
 *
 * A locked book is said to be locked and nothing more is read. Every length is
 * checked against the file; work is bounded ([MAX_PARSED], [MAX_NODES]).
 *
 * PROVEN ONLY ON FILES WRITTEN BY OUR OWN TESTS: no real KFX file was at hand.
 * A real one may be made in a way this doesn't know; it then says so ([unknown]).
 */
internal class Kfx private constructor() {
    private class Raw(val f: RandomAccessFile, val at: Long, val n: Long)
    private class Ev(val start: Int, val end: Int, val bold: Boolean, val italic: Boolean, val link: String?)
    private class Blk(val text: String?, var level: Int = 0, val bold: Boolean = false, val italic: Boolean = false, val center: Boolean = false,
                      val events: List<Ev> = emptyList(), val picture: String? = null, val alt: String = "", val rule: Boolean = false) {
        val marks = ArrayList<Pair<Int, String>>()
    }
    private class Sec { val blocks = ArrayList<Blk>(); val stories = HashSet<String>() }

    private val frags = HashMap<String, LinkedHashMap<String, Any?>>()
    private val media = HashMap<String, Raw>()
    private val secs = ArrayList<Sec>()
    /** A content's id → the section it is in and the block it starts at. */
    private val where = HashMap<Any, Pair<Int, Int>>()
    private var parsed = 0L
    private var nodes = 0
    private var pieces = 0
    private var containers = 0
    var locked = false

    // ── a container ─────────────────────────────────────────────────────────

    private fun container(f: RandomAccessFile) {
        val size = f.length()
        fun read(at: Long, n: Long): ByteArray {
            if (at < 0 || n < 0 || n > MAX_ION || at > size - n) throw IonException()
            parsed += n + 64
            if (parsed > MAX_PARSED) throw BookException(TOO_LARGE)
            return ByteArray(n.toInt()).also { f.seek(at); f.readFully(it) }
        }
        val head = read(0, 18)
        if (!isContainer(head)) throw IonException()
        val version = u16(head, 4)
        if (version !in 1..2) throw BookException(unknown("its container is version $version, newer than eubooks knows"), keep = true)
        val headerLen = u32(head, 6)
        val info = st(IonReader(read(u32(head, 10), u32(head, 14))) { base(it) }.top().firstOrNull()) ?: throw IonException()
        if ((num(info["$411"]) ?: 0L) != 0L) { locked = true; return }
        if ((num(info["$410"]) ?: 0L) != 0L) throw BookException(unknown("it is packed in a way eubooks doesn't know"), keep = true)
        containers++

        // this file's own names follow Amazon's (numbers 10 up to the table's end)
        var locals: List<String> = emptyList(); var localStart = Long.MAX_VALUE
        val symLen = num(info["$416"]) ?: 0L
        if (symLen > 0) for (v in IonReader(read(num(info["$415"]) ?: -1, symLen)) { base(it) }.top()) {
            val m = st(v) ?: continue
            if (m["imports"] == null && m["symbols"] == null) continue
            localStart = 10 + list(m["imports"]).sumOf { (num(st(it)?.get("max_id")) ?: 0L).coerceIn(0, 1L shl 24) }
            locals = list(m["symbols"]).map { it as? String ?: "" }
        }
        val symbol = { sid: Int -> if (sid >= localStart && sid - localStart < locals.size) locals[(sid - localStart).toInt()].ifEmpty { "$$sid" } else base(sid) }

        val tabLen = num(info["$414"]) ?: 0L
        if (tabLen % 24 != 0L || tabLen / 24 > MAX_PIECES) throw IonException()
        val table = read(num(info["$413"]) ?: -1, tabLen)
        for (i in 0 until (tabLen / 24).toInt()) {
            val o = i * 24
            val id = symbol(u32(table, o).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            val type = symbol(u32(table, o + 4).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            val off = u64(table, o + 8); val len = u64(table, o + 16)
            if (off < 0 || len < 10 || off > size || len > size || headerLen + off > size - len) throw IonException()
            pieces++
            val isMedia = type == "$417"
            if (!isMedia && type !in USED) continue
            val at = headerLen + off
            val eh = read(at, 10)
            // a piece's own header is usual; one without it is its data from the first byte
            val bare = String(eh, 0, 4, Charsets.ISO_8859_1) != "ENTY"
            val hl = if (bare) 0L else u32(eh, 6)
            if (!bare && (hl < 10 || hl > len)) throw IonException()
            val einfo = if (bare) null else st(IonReader(read(at + 10, hl - 10)) { base(it) }.top().firstOrNull())
            if ((num(einfo?.get("$411")) ?: 0L) != 0L) { locked = true; return }
            if ((num(einfo?.get("$410")) ?: 0L) != 0L) throw BookException(unknown("a part of it is packed in a way eubooks doesn't know"), keep = true)
            if (isMedia) { media.putIfAbsent(id, Raw(f, at + hl, len - hl)); continue }
            val v = IonReader(read(at + hl, len - hl), symbol).top().firstOrNull()
            frags.getOrPut(type) { LinkedHashMap() }.putIfAbsent(if (id == "$348") type else id, v)
        }
    }

    // ── the book in it ──────────────────────────────────────────────────────

    @Suppress("UNCHECKED_CAST")
    private fun st(v: Any?): Map<String, Any?>? = v as? Map<String, Any?>
    @Suppress("UNCHECKED_CAST")
    private fun list(v: Any?): List<Any?> = v as? List<Any?> ?: emptyList()
    private fun nm(v: Any?): String? = when (v) { is Sym -> v.name; is String -> v; else -> null }
    private fun num(v: Any?): Long? = v as? Long ?: (v as? Double)?.toLong()
    private fun key(v: Any?): Any? = num(v) ?: nm(v)
    private fun one(type: String): Any? = frags[type]?.values?.firstOrNull()
    private fun frag(type: String, id: String?): Any? = id?.let { frags[type]?.get(it) }
    /** A list of things, or the one thing itself. */
    private fun each(v: Any?): List<Any?> = if (v is List<*>) list(v) else listOfNotNull(v)

    private fun bold(s: Map<String, Any?>?) = nm(s?.get("$13")) == "$361"
    private fun italic(s: Map<String, Any?>?) = nm(s?.get("$12")) == "$382"

    private fun walk(n: Any?, sec: Sec, k: Int, depth: Int, path: HashSet<String>) {
        if (depth > 40) return
        if (++nodes > MAX_NODES) throw BookException(TOO_LARGE)
        val ref = (n as? Sym)?.name
        if (ref != null && !path.add(ref)) return               // a piece that holds itself
        try {
            val m = st(if (ref != null) frag("$608", ref) else n) ?: return
            key(m["$155"] ?: m["$598"])?.let { where.putIfAbsent(it, k to sec.blocks.size) }
            val type = nm(m["$159"])
            val c = st(m["$145"])
            when {
                c != null -> text(m, c)?.let { sec.blocks += it }
                type == "$271" || m["$175"] != null && m["$146"] == null -> sec.blocks += Blk(null, picture = nm(m["$175"]).orEmpty(), alt = m["$584"] as? String ?: "")
                type == "$596" -> sec.blocks += Blk(null, rule = true)
            }
            for (child in list(m["$146"])) walk(child, sec, k, depth + 1, path)
            // a page's frame names the story that fills it
            nm(m["$176"])?.takeIf { sec.stories.add(it) }?.let { story -> for (child in list(st(frag("$259", story))?.get("$146"))) walk(child, sec, k, depth + 1, path) }
        } finally { if (ref != null) path.remove(ref) }
    }

    private fun text(m: Map<String, Any?>, c: Map<String, Any?>): Blk? {
        val t = list(st(frag("$145", nm(c["name"])))?.get("$146")).getOrNull((num(c["$403"]) ?: -1L).coerceIn(-1, Int.MAX_VALUE.toLong()).toInt()) as? String ?: return null
        if (t.isBlank()) return null
        val look = st(frag("$157", nm(m["$157"])))
        val events = list(m["$142"]).take(1000).mapNotNull { e ->
            val s = st(e) ?: return@mapNotNull null
            val a = num(s["$143"]) ?: return@mapNotNull null; val len = num(s["$144"]) ?: return@mapNotNull null
            if (a < 0 || len <= 0 || a > t.length) return@mapNotNull null
            val es = st(frag("$157", nm(s["$157"])))
            Ev(a.toInt(), (a + len).coerceAtMost(t.length.toLong()).toInt(), bold(es), italic(es), nm(s["$179"])).takeIf { it.bold || it.italic || it.link != null }
        }
        return Blk(t, (num(m["$790"]) ?: 0L).coerceIn(0, 6).toInt(), bold(look), italic(look), nm(look?.get("$34")) == "$320", events)
    }

    private fun build() {
        // the order to read in: the one called "default" ($351), else the first that names any sections
        val orders = listOf(one("$538"), one("$258")).flatMap { list(st(it)?.get("$169")) }.mapNotNull { st(it) }.filter { list(it["$170"]).isNotEmpty() }
        val names = LinkedHashSet<String>()
        for (s in list((orders.firstOrNull { nm(it["$178"]) == "$351" } ?: orders.firstOrNull())?.get("$170"))) nm(s)?.let { names += it }
        if (names.isEmpty()) frags["$260"]?.keys?.let { names += it }
        for (name in names) {
            val s = st(frag("$260", name)) ?: continue
            val sec = Sec(); secs += sec
            for (t in list(s["$141"])) walk(t, sec, secs.size - 1, 0, HashSet())
        }
        // no sections at all: each storyline is one
        if (secs.none { it.blocks.isNotEmpty() }) for ((story, v) in frags["$259"].orEmpty()) {
            val sec = Sec(); secs += sec; sec.stories += story
            for (child in list(st(v)?.get("$146"))) walk(child, sec, secs.size - 1, 0, HashSet())
        }
    }

    /** Section [k], block [i] as a place in the book we write; null when nothing stands there or after. */
    private fun settle(k: Int, i: Int): Pair<Int, Int>? {
        if (k in secs.indices && i < secs[k].blocks.size) return k to i
        for (j in (k + 1).coerceAtLeast(0) until secs.size) if (secs[j].blocks.isNotEmpty()) return j to 0
        return null
    }
    private val partNo: IntArray by lazy { var n = 0; IntArray(secs.size) { if (secs[it].blocks.isEmpty()) 0 else ++n } }
    private fun part(k: Int) = "part${partNo[k]}.xhtml"
    private fun place(pos: Map<String, Any?>?): Pair<Int, Int>? {
        val (k, i) = where[key(pos?.get("$155") ?: pos?.get("$598")) ?: return null] ?: return null
        return settle(k, i)
    }
    private fun target(pos: Map<String, Any?>?): String? = place(pos)?.let { (a, b) -> "${part(a)}#b$b" }

    private fun link(anchor: String?): String? {
        val a = st(frag("$266", anchor)) ?: return null
        (a["$186"] as? String)?.let { u -> return u.takeIf { it.startsWith("http://") || it.startsWith("https://") || it.startsWith("mailto:") } }
        return target(st(a["$183"]))
    }

    private fun inline(b: Blk): String {
        val t = b.text!!
        val cps = t.codePointCount(0, t.length)
        // Kindle counts whole characters; we count Java's, which are two for a few (emoji, rare letters)
        val at: IntArray? = if (cps == t.length) null else IntArray(cps + 1).also { a -> var c = 0; var i = 0; while (i < t.length) { a[c++] = i; i += Character.charCount(t.codePointAt(i)) }; a[cps] = t.length }
        fun ci(cp: Int) = at?.get(cp) ?: cp
        val events = b.events.map { Ev(it.start.coerceIn(0, cps), it.end.coerceIn(0, cps), it.bold, it.italic, it.link) }.filter { it.end > it.start }.sortedBy { it.start }
        val marks = b.marks.groupBy({ it.first.coerceIn(0, cps) }, { it.second })
        val cuts = java.util.TreeSet<Int>().apply { add(0); add(cps); events.forEach { add(it.start); add(it.end) }; addAll(marks.keys) }.toList()
        val sb = StringBuilder()
        val active = ArrayList<Ev>(); var next = 0
        for ((j, c) in cuts.withIndex()) {
            marks[c]?.forEach { sb.append("<a id=\"").append(it).append("\"/>") }
            if (j + 1 >= cuts.size) break
            active.removeAll { it.end <= c }
            while (next < events.size && events[next].start <= c) active += events[next++]
            val seg = EpubWriter.esc(t.substring(ci(c), ci(cuts[j + 1]))).replace("\n", "<br/>")       // a line's end inside a paragraph is kept
            val href = active.lastOrNull { it.link != null }?.let { link(it.link) }
            val bo = active.any { it.bold }; val itl = active.any { it.italic }
            if (href != null) sb.append("<a href=\"").append(EpubWriter.esc(href)).append("\">")
            if (bo) sb.append("<b>"); if (itl) sb.append("<i>")
            sb.append(seg)
            if (itl) sb.append("</i>"); if (bo) sb.append("</b>")
            if (href != null) sb.append("</a>")
        }
        return sb.toString()
    }

    private val pictures = HashMap<String, String?>()
    private fun picture(res: String?, w: EpubWriter): String? {
        if (res == null) return null
        if (pictures.containsKey(res)) return pictures[res]
        val r = st(frag("$164", res))
        val raw = (nm(r?.get("$165")) ?: res).let { media[it] ?: media["resource/$it"] ?: media[it.removePrefix("resource/")] } ?: media[res]
        val path = raw?.takeIf { it.n in 1..MAX_PICTURE }?.let { x ->
            val bytes = ByteArray(x.n.toInt()).also { x.f.seek(x.at); x.f.readFully(it) }
            EpubWriter.extOf(bytes)?.let { w.file("img/k${pictures.size + 1}.$it", bytes) }
        }
        pictures[res] = path
        return path
    }

    private fun write(w: EpubWriter, called: String) {
        build()
        val counts = "found in it: " + listOf("$260" to "sections", "$259" to "stories", "$145" to "texts", "$608" to "pieces").joinToString(", ") { (k, n) -> "${frags[k]?.size ?: 0} $n" }
        if (secs.none { it.blocks.isNotEmpty() }) {
            if (frags["$259"].isNullOrEmpty() && frags["$260"].isNullOrEmpty()) throw BookException(SIDE)
            throw BookException(unknown("nothing to read came out of it; $counts"), keep = true)
        }

        // the book's names
        val meta = LinkedHashMap<String, MutableList<String>>()
        for (c in list(st(one("$490"))?.get("$491"))) for (e in list(st(c)?.get("$258"))) {
            val s = st(e) ?: continue
            for (v in each(s["$307"])) nm(v)?.trim()?.takeIf { it.isNotEmpty() }?.let { meta.getOrPut(s["$492"] as? String ?: return@let) { ArrayList() } += it }
        }
        val old = st(one("$258"))
        w.title = meta["title"]?.firstOrNull() ?: (old?.get("$153") as? String)?.trim().orEmpty().ifEmpty { called }
        w.authors = meta["author"] ?: listOfNotNull((old?.get("$222") as? String)?.trim()?.takeIf { it.isNotEmpty() })
        w.language = meta["language"]?.firstOrNull() ?: (old?.get("$10") as? String).orEmpty()

        // where each Kindle location begins: a mark in the words there
        val locs = frags["$550"]?.values.orEmpty().flatMap { each(it) }.map { list(st(it)?.get("$182")) }.firstOrNull { it.isNotEmpty() }.orEmpty()
        val step = maxOf(1, locs.size / MAX_MARKS)
        for (i in locs.indices step step) {
            val p = st(locs[i]) ?: continue
            val at = where[key(p["$155"] ?: p["$598"]) ?: continue] ?: continue
            val (k, b) = settle(at.first, at.second) ?: continue
            val blk = secs[k].blocks[b]
            w.locations += (i + 1) to if (blk.text != null && k == at.first) { blk.marks += (num(p["$143"]) ?: 0L).coerceIn(0, Int.MAX_VALUE.toLong()).toInt() to "k${i + 1}"; "${part(k)}#k${i + 1}" } else "${part(k)}#b$b"
        }

        // the contents and the printed pages; a line of words the contents point at by its own name is a heading, whatever the book calls it
        var entries = 0
        val printed = ArrayList<Pair<String, String>>()
        fun units(us: List<Any?>, depth: Int, toc: Boolean) {
            for (u in us) {
                val s = st(u) ?: continue
                if (++entries > 50_000) return
                val label = ((st(s["$241"])?.get("$244") ?: s["$244"]) as? String)?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                val at = place(st(s["$246"]))
                if (label.isNotEmpty() && at != null) {
                    val href = "${part(at.first)}#b${at.second}"
                    if (toc) {
                        w.contents += EpubWriter.Entry(label, href, depth)
                        secs[at.first].blocks[at.second].let { b -> if (b.level == 0 && b.text != null && Fold.key(b.text) == Fold.key(label)) b.level = (depth + 1).coerceAtMost(6) }
                    } else printed += label to href
                }
                if (depth < 12) units(list(s["$247"]), depth + 1, toc)
            }
        }
        for (nav in frags["$389"]?.values.orEmpty()) for (order in each(nav)) for (c in list(st(order)?.get("$392"))) {
            val cont = st(if (c is Sym) frag("$391", c.name) else c) ?: continue
            when (nm(cont["$235"])) { "$212" -> units(list(cont["$247"]), 0, true); "$237" -> units(list(cont["$247"]), 0, false) }
        }

        // the chapters
        val anyWords = secs.any { s -> s.blocks.any { it.text != null } }
        var shown = 0; var lost = 0
        for ((k, s) in secs.withIndex()) {
            if (s.blocks.isEmpty()) continue
            val body = StringBuilder()
            for ((i, b) in s.blocks.withIndex()) when {
                b.rule -> body.append("<hr id=\"b$i\"/>")
                b.text != null -> {
                    val tag = if (b.level in 1..6) "h${b.level}" else "p"
                    var inner = inline(b)
                    if (b.italic) inner = "<i>$inner</i>"; if (b.bold && b.level == 0) inner = "<b>$inner</b>"
                    body.append("<$tag id=\"b$i\"").append(if (b.center) " style=\"text-align:center\"" else "").append(">").append(inner).append("</$tag>\n")
                }
                else -> {
                    val path = picture(b.picture, w)
                    if (path != null) { shown++; body.append("<div id=\"b$i\"><img src=\"$path\" alt=\"${EpubWriter.esc(b.alt)}\"/></div>\n"); if (!anyWords) w.pages += "$shown" to "${part(k)}#b$i" }
                    else { lost++; body.append("<p id=\"b$i\">").append(if (b.alt.isBlank()) "" else "<i>${EpubWriter.esc(b.alt)}</i>").append("</p>\n") }
                }
            }
            w.part(part(k), body.toString())
        }
        if (!anyWords && shown == 0) throw BookException(unknown("its pages are pictures in a form eubooks can't show (JPEG XR or PDF pages); $counts"), keep = true)
        w.fixed = !anyWords
        if (anyWords) w.pages += printed
        w.cover = (meta["cover_image"]?.firstOrNull() ?: nm(old?.get("$424")))?.let { picture(it, w) }
            ?: secs.firstOrNull { it.blocks.isNotEmpty() }?.blocks?.singleOrNull()?.picture?.let { picture(it, w) }

        if (w.contents.isEmpty()) for ((k, s) in secs.withIndex()) for ((i, b) in s.blocks.withIndex()) if (b.text != null && b.level in 1..2) w.contents += EpubWriter.Entry(b.text.replace(Regex("\\s+"), " ").trim().take(200), "${part(k)}#b$i", b.level - 1)
    }

    companion object {
        private const val MAX_ION = 64L shl 20
        private const val MAX_PARSED = 768L shl 20
        private const val MAX_PICTURE = 64L shl 20
        private const val MAX_PIECES = 1_000_000
        private const val MAX_NODES = 3_000_000
        private const val MAX_MARKS = 2000
        private const val MAX_PART = 1L shl 30
        private val USED = setOf("$145", "$157", "$164", "$258", "$259", "$260", "$266", "$389", "$391", "$490", "$538", "$550", "$608")
        const val TOO_LARGE = "This Kindle book is too large for eubooks to read."
        const val SIDE = KindleParts.SIDE

        /** Said of a KFX file that isn't locked and still can't be read: honest about why that can happen, and that nothing is lost. */
        fun unknown(why: String) = "This Kindle KFX file could not be read ($why). eubooks reads KFX from public descriptions of it and was proven only on files made for its own tests, so a real one can be made in a way it doesn't know yet. " +
            "The file stays in your library, nothing is lost, and it is tried again when eubooks learns more. The same book as AZW3, MOBI or EPUB opens now."

        private fun base(sid: Int): String = if (sid in 1..9) IonReader.SYSTEM[sid - 1] else "$$sid"
        private fun u16(b: ByteArray, o: Int) = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8)
        private fun u32(b: ByteArray, o: Int): Long = u16(b, o).toLong() or (u16(b, o + 2).toLong() shl 16)
        private fun u64(b: ByteArray, o: Int): Long = u32(b, o) or (u32(b, o + 4) shl 32)

        fun isContainer(head: ByteArray) = head.size >= 6 && head[0] == 'C'.code.toByte() && head[1] == 'O'.code.toByte() && head[2] == 'N'.code.toByte() && head[3] == 'T'.code.toByte() && head[5] == 0.toByte()
        fun isLocked(head: ByteArray) = head.size >= 8 && head[0] == 0xEA.toByte() && String(head, 1, 6, Charsets.ISO_8859_1) == "DRMION" && head[7] == 0xEE.toByte()

        private fun head(s: InputStream): ByteArray { val b = ByteArray(8); var n = 0; while (n < 8) { val r = s.read(b, n, 8 - n); if (r < 0) break; n += r }; return b.copyOf(n) }

        /** [file]: one container, or a zip of a book's containers. Throws [BookException]. */
        fun convert(file: File, out: File, called: String) {
            val k = Kfx(); val temps = ArrayList<File>(); val open = ArrayList<RandomAccessFile>()
            try {
                try {
                    if (isContainer(file.inputStream().use { head(it) })) k.container(RandomAccessFile(file, "r").also { open += it })
                    else ZipFile(file).use { z ->
                        var total = 0L
                        for (e in z.entries().asSequence().filter { !it.isDirectory }.take(5000)) {
                            val h = z.getInputStream(e).use { head(it) }
                            if (isLocked(h)) k.locked = true
                            if (!isContainer(h)) continue
                            out.parentFile?.mkdirs()
                            val tmp = File(out.parentFile, ".${out.name}.k${temps.size}"); temps += tmp
                            z.getInputStream(e).use { s -> cantWrite { Outward(tmp.outputStream()) }.use { o -> val buf = ByteArray(1 shl 16); while (true) { val n = s.read(buf); if (n < 0) break; total += n; if (total > MAX_PART) throw BookException(TOO_LARGE); o.write(buf, 0, n) } } }
                            k.container(RandomAccessFile(tmp, "r").also { open += it })
                        }
                    }
                    if (k.locked) throw BookException(BookFiles.LOCKED)
                    if (k.containers == 0) throw IonException()
                    EpubWriter.write(out) { w -> k.write(w, called) }
                } catch (e: BookException) { if (k.locked) throw BookException(BookFiles.LOCKED) else throw e }
                catch (e: CantWrite) { throw e }
                catch (e: OutOfMemoryError) { throw BookException(TOO_LARGE) }
                catch (e: StackOverflowError) { throw BookException(unknown("its parts are nested deeper than a book's are"), keep = true) }
                catch (e: Exception) {
                    if (k.locked) throw BookException(BookFiles.LOCKED)
                    throw BookException(unknown(if (e is IonException || e is java.io.IOException) "it is cut short, damaged, or laid out in a way eubooks doesn't know" else (e.message ?: e.javaClass.simpleName)), keep = true)
                }
            } finally { open.forEach { runCatching { it.close() } }; temps.forEach { it.delete() } }
        }
    }
}

/**
 * A KINDLE BOOK IN SEVERAL FILES (a Kindle download folder, an e-reader's
 * documents): which files belong to which book, and all of them made one file
 * for the library, so the book is whole wherever it is carried.
 */
object KindleParts {
    const val SIDE = "This is a file a Kindle keeps beside a book (its pictures, or its names), not the book itself. Add the book's own file together with it, or the whole folder, and eubooks puts them together."
    private fun inSdr(path: String) = path.substringBeforeLast('/', "").split('/').any { it.endsWith(".sdr", true) }
    private fun low(path: String) = path.substringAfterLast('/').lowercase()

    /** A file that is never a book by itself: a Kindle's side file (the .azw.res, the .azw.md, whatever is in a .sdr folder). */
    fun isSide(path: String): Boolean = low(path).let { it.endsWith(".azw.res") || it.endsWith(".azw.md") || it.endsWith(".kfx.res") || it.endsWith(".kfx.md") || it.endsWith(".voucher") } || inSdr(path)

    /** The side files of the book at [main] among [all] (paths with "/"). */
    fun sides(main: String, all: Collection<String>): List<String> {
        val dir = main.substringBeforeLast('/', "")
        val name = main.substringAfterLast('/')
        if (listOf(".azw", ".kfx", ".azw8").none { name.endsWith(it, true) } || isSide(main)) return emptyList()
        val stem = name.substringBeforeLast('.')
        val sdr = (if (dir.isEmpty()) "" else "$dir/") + "$stem.sdr/"
        return all.filter { p ->
            val n = low(p)
            p != main && (p.substringBeforeLast('/', "") == dir && n.startsWith(stem.lowercase() + ".") && (n.endsWith(".res") || n.endsWith(".md"))
                || p.startsWith(sdr, true) && (n.endsWith(".kfx") || n.endsWith(".res") || n.endsWith(".md")))
        }.sorted()
    }

    /** True when [head] (a file's first bytes) begins a KFX container: only then are side files packed with it. */
    fun isKfx(head: ByteArray) = Kfx.isContainer(head)

    /** [parts] (the book's own file first) as one zip, the same bytes whenever it is made of the same files. */
    fun pack(to: OutputStream, parts: List<Pair<String, () -> InputStream>>) {
        ZipOutputStream(to).use { z ->
            val buf = ByteArray(1 shl 16)
            for ((i, p) in parts.withIndex()) {
                // kept as they are, not pressed: the zip is then the same bytes on every device
                val crc = java.util.zip.CRC32(); var size = 0L
                p.second().use { s -> while (true) { val n = s.read(buf); if (n < 0) break; crc.update(buf, 0, n); size += n } }
                z.putNextEntry(ZipEntry("$i-" + p.first.substringAfterLast('/')).apply { method = ZipEntry.STORED; this.size = size; compressedSize = size; this.crc = crc.value; time = 315_619_200_000L })
                p.second().use { s -> while (true) { val n = s.read(buf); if (n < 0) break; z.write(buf, 0, n) } }
                z.closeEntry()
            }
        }
    }
}

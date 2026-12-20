package com.eumeter.eubooks.core

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile

/**
 * MOBI, PRC, AZW AND AZW3 (and the file that holds both), read into an EPUB of
 * our own. The format's reading follows foliate-js' `mobi.js` (MIT, John
 * Factotum), which euview shows these books with, rewritten in Kotlin: the
 * Palm database, its two compressions, its index tables, MOBI 6's one long
 * page with byte positions for links, and KF8's skeletons and fragments.
 *
 * A book locked to Amazon's apps is named as such and never opened: no lock is
 * ever touched.
 */
internal class Mobi private constructor(private val f: RandomAccessFile) : AutoCloseable {
    private val offsets: LongArray
    private val records: Int
    private val type: String

    init {
        val head = read(0, 78)
        type = str(head, 60, 8)
        records = u16(head, 76)
        val table = read(78, records * 8)
        offsets = LongArray(records + 1) { i -> if (i == records) f.length() else u32(table, i * 8) }
    }

    private fun read(at: Long, n: Int): ByteArray {
        if (n < 0 || at < 0 || at + n > f.length()) throw BookException(BROKEN)
        return ByteArray(n).also { f.seek(at); f.readFully(it) }
    }

    private fun raw(i: Int): ByteArray {
        if (i < 0 || i >= records) throw BookException(BROKEN)
        val n = offsets[i + 1] - offsets[i]
        if (n < 0 || n > 64L * 1024 * 1024) throw BookException(BROKEN)
        return read(offsets[i], n.toInt())
    }

    // ── the header ──────────────────────────────────────────────────────────

    private inner class Head(val at: Int) {
        val b = raw(at)
        val compression = u16(b, 0)
        val textRecords = u16(b, 8)
        val locked = u16(b, 12) != 0
        val isMobi = b.size > 132 && str(b, 16, 4) == "MOBI"
        val length = if (isMobi) u32(b, 20).toInt() else 0
        val charset = if (isMobi && u32(b, 28) == 65001L) Charsets.UTF_8 else CP1252
        val version = if (isMobi) u32(b, 36).toInt() else 0
        fun field(o: Int): Long = if (isMobi && o + 4 <= b.size && o < length + 16) u32(b, o) else NONE
        val resourceStart = field(108).let { if (it == NONE) records else it.toInt() }
        val huff = field(112); val huffCount = field(116)
        val trailing = if (length >= 228) field(240).let { if (it == NONE) 0 else it.toInt() } else 0
        val ncx = field(244)
        val fdst = field(192); val frag = field(248); val skel = field(252); val guide = field(260)
        val exth: Map<Int, List<ByteArray>> = if (isMobi && (u32(b, 128) and 0x40L) != 0L) runCatching { readExth(b, length + 16) }.getOrDefault(emptyMap()) else emptyMap()
        fun text(k: Int) = exth[k].orEmpty().map { String(it, charset).trim() }.filter { it.isNotEmpty() }
        fun number(k: Int) = exth[k]?.firstOrNull()?.takeIf { it.size >= 4 }?.let { u32(it, 0) } ?: NONE
        val title: String get() = text(503).firstOrNull() ?: runCatching { val o = u32(b, 84).toInt(); String(b, o, u32(b, 88).toInt(), charset).trim() }.getOrDefault("")
        val language: String get() = text(524).firstOrNull() ?: LANG[(u32(b, 92) and 0xff).toInt()].orEmpty()
    }

    private fun readExth(b: ByteArray, at: Int): Map<Int, List<ByteArray>> {
        if (str(b, at, 4) != "EXTH") return emptyMap()
        val out = LinkedHashMap<Int, MutableList<ByteArray>>()
        var o = at + 12
        repeat(u32(b, at + 8).toInt().coerceAtMost(2000)) {
            if (o + 8 > b.size) return out
            val k = u32(b, o).toInt(); val n = u32(b, o + 4).toInt()
            if (n < 8 || o + n > b.size) return out
            out.getOrPut(k) { ArrayList() } += b.copyOfRange(o + 8, o + n)
            o += n
        }
        return out
    }

    // ── the two compressions ────────────────────────────────────────────────

    private fun trim(a: ByteArray, flags: Int): Int {
        var end = a.size
        repeat(Integer.bitCount(flags ushr 1)) {
            var v = 0
            for (i in maxOf(0, end - 4) until end) { val x = a[i].toInt() and 0xff; if (x and 0x80 != 0) v = 0; v = (v shl 7) or (x and 0x7f) }
            end = (end - v).coerceAtLeast(0)
        }
        if (flags and 1 != 0 && end > 0) end = (end - ((a[end - 1].toInt() and 3) + 1)).coerceAtLeast(0)
        return end
    }

    private fun palmDoc(a: ByteArray, end: Int): ByteArray {
        var out = ByteArray(maxOf(8192, end * 3)); var n = 0
        fun put(x: Int) { if (n == out.size) out = out.copyOf(n * 2); out[n++] = x.toByte() }
        var i = 0
        while (i < end) {
            val c = a[i++].toInt() and 0xff
            when {
                c == 0 || c in 9..0x7f -> put(c)
                c <= 8 -> repeat(c) { if (i < end) put(a[i++].toInt()) }
                c <= 0xbf -> {
                    if (i >= end) break
                    val two = (c shl 8) or (a[i++].toInt() and 0xff)
                    val back = (two and 0x3fff) ushr 3
                    if (back == 0 || back > n) continue
                    repeat((two and 7) + 3) { put(out[n - back].toInt()) }
                }
                else -> { put(32); put(c xor 0x80) }
            }
        }
        return out.copyOf(n)
    }

    private inner class Huff(h: Head) {
        val t1 = LongArray(256)
        val min = LongArray(33); val max = LongArray(33)
        val words = ArrayList<ByteArray>(); val plain = ArrayList<Boolean>()

        init {
            val r = raw(h.at + h.huff.toInt())
            if (str(r, 0, 4) != "HUFF") throw BookException(BROKEN)
            val o1 = u32(r, 8).toInt(); val o2 = u32(r, 12).toInt()
            for (i in 0 until 256) t1[i] = u32(r, o1 + i * 4)
            for (i in 1..32) { min[i] = u32(r, o2 + (i - 1) * 8); max[i] = u32(r, o2 + (i - 1) * 8 + 4) }
            for (k in 1 until h.huffCount.toInt()) {
                val c = raw(h.at + h.huff.toInt() + k)
                if (str(c, 0, 4) != "CDIC") throw BookException(BROKEN)
                val start = u32(c, 4).toInt(); val all = u32(c, 8).toInt(); val bits = u32(c, 12).toInt()
                val n = minOf(1 shl bits, all - words.size)
                for (j in 0 until n) {
                    val o = start + u16(c, start + j * 2)
                    val x = u16(c, o)
                    words += c.copyOfRange(o + 2, o + 2 + (x and 0x7fff)); plain += (x and 0x8000) != 0
                }
            }
        }

        fun unpack(a: ByteArray, end: Int = a.size, deep: Int = 0): ByteArray {
            if (deep > 32) throw BookException(BROKEN)
            val out = ByteArrayOutputStream()
            val total = end * 8L
            var at = 0L
            while (at < total) {
                var bits = 0L
                val first = (at ushr 3).toInt()
                for (k in 0..4) bits = (bits shl 8) or (if (first + k < end) (a[first + k].toLong() and 0xff) else 0L)
                bits = (bits ushr (8 - (at and 7).toInt())) and 0xffffffffL
                val e = t1[(bits ushr 24).toInt()]
                var len = (e and 0x1f).toInt(); var value = e ushr 8
                if (e and 0x80L == 0L) {
                    if (len == 0) len = 1
                    while (len < 32 && (bits ushr (32 - len)) < min[len]) len++
                    value = max[len]
                }
                if (len == 0) throw BookException(BROKEN)
                at += len
                if (at > total) break
                val code = (value - (bits ushr (32 - len))).toInt()
                if (code < 0 || code >= words.size) throw BookException(BROKEN)
                if (!plain[code]) { plain[code] = true; val packed = words[code]; words[code] = ByteArray(0); words[code] = unpack(packed, packed.size, deep + 1) }
                out.write(words[code])
            }
            return out.toByteArray()
        }
    }

    private fun text(h: Head): ByteArray {
        val huff = if (h.compression == 17480) Huff(h) else null
        if (h.compression != 1 && h.compression != 2 && huff == null) throw BookException(BROKEN)
        val out = ByteArrayOutputStream()
        for (i in 1..h.textRecords) {
            if (h.at + i >= records) break
            val a = raw(h.at + i); val end = trim(a, h.trailing)
            when { huff != null -> out.write(huff.unpack(a, end)); h.compression == 2 -> out.write(palmDoc(a, end)); else -> out.write(a, 0, end) }
            if (out.size() > 300_000_000) throw BookException("This book is too large to open.")
        }
        return out.toByteArray()
    }

    // ── the index tables ────────────────────────────────────────────────────

    private class Row(val name: String, val tags: Map<Int, List<Int>>)
    private class Index(val rows: List<Row>, val words: Map<Int, String>)

    private fun index(h: Head, at: Long): Index? {
        if (at == NONE) return null
        val base = h.at + at.toInt()
        val r = raw(base)
        if (str(r, 0, 4) != "INDX") return null
        val start = u32(r, 4).toInt(); val count = u32(r, 24).toInt(); val nWords = u32(r, 52).toInt()
        val cs = if (u32(r, 28) == 65001L) Charsets.UTF_8 else CP1252
        if (str(r, start, 4) != "TAGX") return null
        val control = u32(r, start + 8).toInt()
        val tagx = (0 until (u32(r, start + 4).toInt() - 12) / 4).map { k -> IntArray(4) { r[start + 12 + k * 4 + it].toInt() and 0xff } }
        val words = HashMap<Int, String>()
        for (i in 0 until nWords) {
            val w = raw(base + count + i + 1)
            var p = 0
            while (p < w.size) {
                val (n, l) = varLen(w, p)
                if (p + l + n > w.size) break
                words[i * 0x10000 + p] = String(w, p + l, n, cs)
                p += l + n
            }
        }
        val rows = ArrayList<Row>()
        for (i in 0 until count) {
            val b = raw(base + 1 + i)
            if (str(b, 0, 4) != "INDX") return null
            val idxt = u32(b, 20).toInt()
            for (j in 0 until u32(b, 24).toInt()) {
                val o = u16(b, idxt + 4 + 2 * j)
                val n = b[o].toInt() and 0xff
                val from = o + 1 + n
                var c = 0; var p = from + control
                // tag, how many times, or how many bytes of values, and values each time
                val todo = ArrayList<IntArray>()
                for ((tag, each, mask, end) in tagx.map { listOf(it[0], it[1], it[2], it[3]) }) {
                    if (end and 1 != 0) { c++; continue }
                    val v = (b[from + c].toInt() and 0xff) and mask
                    if (v == mask && Integer.bitCount(mask) > 1) { val (x, l) = varLen(b, p); p += l; todo += intArrayOf(tag, -1, x, each) }
                    else if (v == mask) todo += intArrayOf(tag, 1, 0, each)
                    else if (mask != 0) todo += intArrayOf(tag, v shr Integer.numberOfTrailingZeros(mask), 0, each)
                }
                val tags = HashMap<Int, List<Int>>()
                for ((tag, times, size, each) in todo.map { listOf(it[0], it[1], it[2], it[3]) }) {
                    val vs = ArrayList<Int>()
                    if (times >= 0) repeat(times * each) { if (p < b.size) { val (x, l) = varLen(b, p); vs += x; p += l } }
                    else { var done = 0; while (done < size && p < b.size) { val (x, l) = varLen(b, p); vs += x; p += l; done += l } }
                    tags[tag] = vs
                }
                rows += Row(str(b, o + 1, n), tags)
            }
        }
        return Index(rows, words)
    }

    private class Nav(val title: String, val depth: Int, val offset: Int, val fid: Int, val off: Int)

    /** The contents, in their own order: a child after its parent. */
    private fun contents(h: Head): List<Nav> {
        val ix = runCatching { index(h, h.ncx) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Nav>()
        val rows = ix.rows
        val seen = HashSet<Int>()
        fun add(i: Int, depth: Int) {
            if (!seen.add(i) || depth > 12) return
            val t = rows[i].tags
            val pos = t[6]
            out += Nav(Jsoup.parse(ix.words[t[3]?.firstOrNull() ?: -1].orEmpty()).text().trim(), depth, t[1]?.firstOrNull() ?: -1, pos?.getOrNull(0) ?: -1, pos?.getOrNull(1) ?: 0)
            if (t[22] != null) for (k in rows.indices) if (rows[k].tags[21]?.firstOrNull() == i) add(k, depth + 1)
        }
        for (i in rows.indices) if ((rows[i].tags[4]?.firstOrNull() ?: 0) == 0) add(i, 0)
        return out.filter { it.title.isNotEmpty() }
    }

    // ── pictures ────────────────────────────────────────────────────────────

    /** The [n]th picture (from 1) into the book; its path, or null when it is none we can show. */
    private fun picture(w: EpubWriter, first: Head, n: Int): String? {
        for (ext in listOf("jpg", "png", "gif", "webp", "bmp")) if (w.has("img/$n.$ext")) return "img/$n.$ext"
        val b = runCatching { raw(first.resourceStart + n - 1) }.getOrNull() ?: return null
        val ext = EpubWriter.extOf(b) ?: return null
        return w.file("img/$n.$ext", b)
    }

    private fun about(w: EpubWriter, h: Head, first: Head) {
        w.title = Jsoup.parse(h.title).text(); w.language = h.language
        w.authors = h.text(100).flatMap { it.split(';') }.map { a -> Jsoup.parse(a).text().trim().let { if (it.count { c -> c == ',' } == 1) it.substringAfter(',').trim() + " " + it.substringBefore(',').trim() else it } }.filter { it.isNotBlank() }
        val c = h.number(201).let { if (it == NONE) first.number(201) else it }
        if (c != NONE) w.cover = picture(w, first, c.toInt() + 1)
    }

    // ── MOBI 6 ──────────────────────────────────────────────────────────────

    private fun mobi6(h: Head, w: EpubWriter) {
        val bytes = text(h)
        // one character to a byte, so a position in the string is a position in the file
        val s = String(bytes, Charsets.ISO_8859_1)
        about(w, h, h)
        val nav = contents(h).filter { it.offset in 0 until bytes.size }
        val goals = java.util.TreeSet<Int>()
        Regex("""(?i)filepos\s*=\s*["']?(\d+)""").findAll(s).forEach { m -> m.groupValues[1].toIntOrNull()?.takeIf { it in bytes.indices }?.let { goals += it } }
        nav.forEach { goals += it.offset }
        val cuts = listOf(0) + Regex("(?i)<\\s*mbp:pagebreak[^>]*>").findAll(s).map { it.range.first } + bytes.size
        val where = HashMap<Int, String>()            // position → "part3.xhtml#f123"
        class Section(val path: String, val doc: Document)
        val sections = ArrayList<Section>()
        for (k in 0 until cuts.size - 1) {
            val a = cuts[k]; val z = cuts[k + 1]
            if (z <= a) continue
            val out = ByteArrayOutputStream()
            var p = a
            val here = goals.subSet(a, z).toList()
            for (g in here) { val at = outside(s, g, z); if (at >= p) { out.write(bytes, p, at - p); p = at }; out.write("<span id=\"f$g\"></span>".toByteArray()) }
            out.write(bytes, p, z - p)
            val doc = Jsoup.parse(String(out.toByteArray(), h.charset).replace(Regex("(?i)<\\s*/?\\s*mbp:pagebreak[^>]*>"), ""))
            val path = "part${sections.size + 1}.xhtml"
            if (doc.body().text().isBlank() && doc.select("img[recindex], [id]").isEmpty()) continue
            for (g in here) where[g] = "$path#f$g"
            sections += Section(path, doc)
        }
        var list = nav.mapNotNull { n -> where[n.offset]?.let { EpubWriter.Entry(n.title, it, n.depth) } }
        if (list.isEmpty()) {
            // no table of its own: the book's own page of contents, which the guide names
            val goal = Regex("""(?is)<reference\b[^>]*>""").findAll(s).map { it.value }.firstOrNull { Regex("""(?i)type\s*=\s*["']?toc""").containsMatchIn(it) }
                ?.let { Regex("""(?i)filepos\s*=\s*["']?(\d+)""").find(it)?.groupValues?.get(1)?.toIntOrNull() }
            val page = goal?.let { where[it]?.substringBefore('#') }?.let { p -> sections.firstOrNull { it.path == p } }
            list = page?.doc?.select("a[filepos]").orEmpty().mapNotNull { a ->
                val t = a.text().trim(); val g = a.attr("filepos").toIntOrNull()
                if (t.isEmpty()) null else where[g]?.let { EpubWriter.Entry(t, it, 0) }
            }
        }
        for (sec in sections) {
            val d = sec.doc
            for (e in list) if (e.target.startsWith(sec.path + "#")) heading(d, e.target.substringAfter('#'), e.title)
            for (a in d.select("[filepos]")) { where[a.attr("filepos").toIntOrNull()]?.let { a.attr("href", it) }; a.removeAttr("filepos") }
            for (i in d.select("img[recindex], img[hirecindex], img[lowrecindex]")) {
                val n = listOf("hirecindex", "recindex", "lowrecindex").firstNotNullOfOrNull { i.attr(it).toIntOrNull() }
                val path = n?.let { picture(w, h, it) }
                if (path == null) i.remove() else i.attr("src", path)
            }
            w.part(sec.path, Html.body(d))
        }
        w.contents += list
    }

    /** [at], moved out of a tag it lies inside of. */
    private fun outside(s: String, at: Int, end: Int): Int {
        if (at >= end || s[at] == '<') return at
        val open = s.lastIndexOf('<', at); val shut = s.lastIndexOf('>', at - 1)
        return if (open > shut) (s.indexOf('>', at) + 1).let { if (it in 1..end) it else at } else at
    }

    /** MOBI 6 has big letters and no headings: the words the contents name become one. */
    private fun heading(d: Document, id: String, title: String) {
        val from = d.getElementById(id) ?: return
        val key = Fold.key(title)
        if (key.isEmpty()) return
        var seen = false; var looked = 0
        for (e in d.body().allElements) {
            if (e === from) { seen = true; continue }
            if (!seen || e.tagName() !in setOf("p", "div", "center", "h1", "h2", "h3", "h4", "h5", "h6") || e.text().isBlank()) continue
            if (e.select("p, div").any { it !== e && it.hasText() }) continue
            if (Fold.key(e.text()) == key) { if (e.tagName()[0] != 'h') { e.tagName("h2"); e.select("b, strong, font").unwrap() }; return }
            if (++looked >= 3) return
        }
    }

    // ── KF8 (AZW3, and the second half of a file that holds both) ───────────

    private fun kf8(h: Head, first: Head, w: EpubWriter) {
        val all = text(h)
        about(w, h, first)
        val flows: List<IntRange> = runCatching {
            val b = raw(h.at + h.fdst.toInt())
            check(str(b, 0, 4) == "FDST")
            (0 until u32(b, 8).toInt()).map { u32(b, 12 + it * 8).toInt() until u32(b, 16 + it * 8).toInt() }
        }.getOrDefault(listOf(0 until all.size))
        fun flow(i: Int): String? = flows.getOrNull(i)?.takeIf { it.first >= 0 && it.last < all.size }?.let { String(all, it.first, it.last - it.first + 1, h.charset) }
        val skels = index(h, h.skel)?.rows ?: throw BookException(BROKEN)
        val frags = index(h, h.frag)?.rows.orEmpty()
        val nav = contents(h)

        // every place something points at: (fragment, offset in it)
        val links = Regex("""kindle:pos:fid:([0-9A-Va-v]+):off:([0-9A-Va-v]+)""")
        val goals = HashMap<Int, java.util.TreeSet<Int>>()
        fun want(fid: Int, off: Int) { goals.getOrPut(fid) { java.util.TreeSet() } += off }
        links.findAll(String(all, Charsets.ISO_8859_1)).forEach { m -> want(m.groupValues[1].toInt(32), m.groupValues[2].toLong(32).toInt()) }
        nav.forEach { if (it.fid >= 0) want(it.fid, it.off) }

        class Section(val path: String, val text: String)
        val sections = ArrayList<Section>()
        val partOf = HashMap<Int, String>()
        var fi = 0
        for (sk in skels) {
            val count = sk.tags[1]?.firstOrNull() ?: 0
            val off = sk.tags[6]?.getOrNull(0) ?: continue; val len = sk.tags[6]?.getOrNull(1) ?: continue
            if (off + len > all.size) break
            var body = all.copyOfRange(off, off + len)
            val at = LinkedHashMap<Int, Int>()         // fragment → where it stands in body
            var p = off + len
            repeat(count) {
                val fr = frags.getOrNull(fi++) ?: return@repeat
                val n = fr.tags[6]?.getOrNull(1) ?: return@repeat
                val idx = fr.tags[4]?.firstOrNull() ?: (fi - 1)
                val put = ((fr.name.trim().toIntOrNull() ?: 0) - off).coerceIn(0, body.size)
                if (p + n > all.size) return@repeat
                for (k in at.keys.toList()) if (at.getValue(k) >= put) at[k] = at.getValue(k) + n
                body = body.copyOf(put) + all.copyOfRange(p, p + n) + body.copyOfRange(put, body.size)
                at[idx] = put; p += n
            }
            val path = "part${sections.size + 1}.xhtml"
            val marks = ArrayList<Pair<Int, String>>()
            val asLatin = String(body, Charsets.ISO_8859_1)
            for ((fid, start) in at) { partOf[fid] = path; goals[fid]?.forEach { o -> marks += outside(asLatin, (start + o).coerceAtMost(body.size), body.size) to "p${fid}_$o" } }
            val out = ByteArrayOutputStream(); var q = 0
            for ((m, id) in marks.sortedBy { it.first }) { if (m > q) { out.write(body, q, m - q); q = m }; out.write("<span id=\"$id\"></span>".toByteArray()) }
            out.write(body, q, body.size - q)
            sections += Section(path, String(out.toByteArray(), h.charset))
        }
        fun target(fid: Int, off: Int) = partOf[fid]?.let { "$it#p${fid}_$off" }
        val embed = Regex("""kindle:embed:([0-9A-Va-v]+)(\?mime=[^"'\s)<>&]*)?""")
        val flowed = Regex("""kindle:flow:([0-9A-Va-v]+)(\?mime=[^"'\s)<>&]*)?""")
        fun inCss(css: String) = css.replace(embed, "").replace(flowed, "")
        for (sec in sections) {
            var t = sec.text
            t = links.replace(t) { m -> target(m.groupValues[1].toInt(32), m.groupValues[2].toLong(32).toInt()) ?: "#" }
            t = flowed.replace(t) { m ->
                val i = m.groupValues[1].toInt(32); val mime = m.groupValues[2]
                if ("css" in mime) { flow(i)?.let { w.file("css/$i.css", inCss(it).toByteArray(), "text/css") } ?: "none.css" }
                // a drawing that only wraps a picture: the picture
                else flow(i)?.let { embed.find(it)?.value } ?: "none"
            }
            t = embed.replace(t) { m -> picture(w, first, m.groupValues[1].toInt(32)) ?: "none" }
            val d = Html.xml(t)
            d.select("img[src=none], image[xlink:href=none]").remove()
            val sheets = d.allElements.filter { it.tagName().lowercase() == "link" && it.attr("href").endsWith(".css") }.joinToString("") { """<link rel="stylesheet" href="${it.attr("href")}"/>""" }
            w.part(sec.path, Html.body(d), sheets)
        }
        w.contents += nav.mapNotNull { n -> target(n.fid, n.off)?.let { EpubWriter.Entry(n.title, it, n.depth) } }
    }

    // ── which one it is ─────────────────────────────────────────────────────

    /** Writes the book into [w], or returns the PDF it only wraps (a "print replica", AZW4). */
    private fun make(w: () -> EpubWriter, name: String): ByteArray? {
        if (type == "TEXtREAd") {
            val h = Head(0)
            if (h.locked) throw BookException(LOCKED)
            PlainBooks.txt(text(h), name, w()); return null
        }
        if (type != "BOOKMOBI") throw BookException("This isn't a MOBI or AZW book eubooks knows.")
        val first = Head(0)
        if (first.locked) throw BookException(LOCKED)
        if (!first.isMobi) throw BookException(BROKEN)
        if (first.version >= 8) { kf8(first, first, w()); return null }
        val second = first.number(121).takeIf { it != NONE && it < records }?.let { b -> runCatching { Head(b.toInt()) }.getOrNull() }?.takeIf { it.isMobi && it.version >= 8 && !it.locked }
        if (second != null) {
            val good = runCatching { index(second, second.skel) != null && index(second, second.frag) != null }.getOrDefault(false)
            if (good) { kf8(second, first, w()); return null }
        }
        if (first.b.size > 40 && raw(minOf(1, records - 1)).let { str(it, 0, 4) } == "%MOP") {
            val t = text(first); val s = String(t, Charsets.ISO_8859_1)
            val a = s.indexOf("%PDF-"); val z = s.lastIndexOf("%%EOF")
            if (a < 0 || z < a) throw BookException(BROKEN)
            return t.copyOfRange(a, z + 5)
        }
        mobi6(first, w()); return null
    }

    override fun close() = f.close()

    companion object {
        private const val NONE = 0xffffffffL
        private val CP1252 = charset("windows-1252")
        private const val BROKEN = "This book's file is damaged, or of a kind eubooks doesn't know: it couldn't be read."
        const val LOCKED = "This book is locked to Amazon's apps (DRM), and eubooks opens no locks. Highlights from it can still come over: you need a copy of the book without a lock."
        private val LANG = mapOf(1 to "ar", 4 to "zh", 5 to "cs", 6 to "da", 7 to "de", 8 to "el", 9 to "en", 10 to "es", 11 to "fi", 12 to "fr", 13 to "he", 14 to "hu", 15 to "is", 16 to "it",
            17 to "ja", 18 to "ko", 19 to "nl", 20 to "no", 21 to "pl", 22 to "pt", 24 to "ro", 25 to "ru", 26 to "hr", 27 to "sk", 29 to "sv", 30 to "th", 31 to "tr", 34 to "uk", 42 to "vi")

        /** Writes [file] as an EPUB into [out]; a PDF it only wraps is given back instead, and nothing is written. */
        fun convert(file: File, out: File, name: String): ByteArray? = RandomAccessFile(file, "r").use { r ->
            var inside: ByteArray? = null
            try {
                Mobi(r).use { m ->
                    var wrote = false
                    EpubWriter.write(out) { w -> inside = m.make({ wrote = true; w }, name) }
                    if (!wrote || inside != null) out.delete()
                }
            } catch (e: BookException) { out.delete(); throw e }
            catch (e: IndexOutOfBoundsException) { out.delete(); throw BookException(BROKEN) }
            inside
        }

        private fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 0xff) shl 8) or (b[o + 1].toInt() and 0xff)
        private fun u32(b: ByteArray, o: Int) = (u16(b, o).toLong() shl 16) or u16(b, o + 2).toLong()
        private fun str(b: ByteArray, o: Int, n: Int) = if (o < 0 || o + n > b.size) "" else String(b, o, n, Charsets.ISO_8859_1)
        private fun varLen(b: ByteArray, at: Int): Pair<Int, Int> {
            var v = 0; var n = 0
            while (n < 4 && at + n < b.size) { val x = b[at + n].toInt() and 0xff; v = (v shl 7) or (x and 0x7f); n++; if (x and 0x80 != 0) break }
            return v to n
        }
    }
}

/** HTML as books write it, made well-formed. */
internal object Html {
    fun xml(s: String): Document = Jsoup.parse(s, "", org.jsoup.parser.Parser.xmlParser())

    /** What is between <body> and </body>, well-formed, nothing that runs. */
    fun body(d: Document): String {
        d.outputSettings().syntax(Document.OutputSettings.Syntax.xml).escapeMode(org.jsoup.nodes.Entities.EscapeMode.xhtml).prettyPrint(false).charset(Charsets.UTF_8)
        d.select("script, style, noscript, iframe, object, embed, form").remove()
        val b = d.allElements.firstOrNull { it.tagName().substringAfter(':').lowercase() == "body" } ?: d
        return b.html().filter { it >= ' ' || it == '\n' || it == '\t' }
    }
}

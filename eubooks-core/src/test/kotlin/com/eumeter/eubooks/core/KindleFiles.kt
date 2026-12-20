package com.eumeter.eubooks.core

import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Made-up Kindle books, written from the format's public description (MobileRead's
 * wiki) and not with the reader's own code, so a mistake in the reader shows.
 */
object KindleFiles {
    class Bytes { val o = ByteArrayOutputStream()
        fun u8(v: Int) = apply { o.write(v) }
        fun u16(v: Int) = apply { u8(v shr 8 and 0xff); u8(v and 0xff) }
        fun u32(v: Long) = apply { u16((v shr 16 and 0xffff).toInt()); u16((v and 0xffff).toInt()) }
        fun s(t: String) = apply { o.write(t.toByteArray()) }
        fun b(x: ByteArray) = apply { o.write(x) }
        fun pad(to: Int) = apply { while (o.size() < to) o.write(0) }
        val size get() = o.size(); fun get(): ByteArray = o.toByteArray() }

    /** A forward variable-length number: seven bits a byte, the last one marked. */
    fun vl(v: Int): ByteArray { val p = ArrayList<Int>(); var x = v; do { p.add(0, x and 0x7f); x = x ushr 7 } while (x > 0); p[p.size - 1] = p.last() or 0x80; return p.map { it.toByte() }.toByteArray() }

    fun pdb(type: String, records: List<ByteArray>): ByteArray {
        val h = Bytes().s("made_up").pad(60).s(type).u32(0).u32(0).u16(records.size)
        var at = 78 + records.size * 8 + 2L
        for ((i, r) in records.withIndex()) { h.u32(at).u32(i.toLong() * 2); at += r.size }
        h.u16(0); for (r in records) h.b(r)
        return h.get()
    }

    class Entry(val name: String, val tags: Map<Int, List<Int>>)
    /** An index: its head, one record of entries, and its words. [tagx]: tag to values each, in mask order 1, 2, 4… (a mask of two bits for [many]). */
    fun indx(tagx: List<Pair<Int, Int>>, entries: List<Entry>, words: ByteArray? = null): List<ByteArray> {
        val t = Bytes(); var m = 1
        val masks = tagx.map { (tag, n) -> val k = m; m = m shl 1; Triple(tag, n, k) }
        for ((tag, n, k) in masks) t.u8(tag).u8(n).u8(k).u8(0)
        t.u8(0).u8(0).u8(0).u8(1)
        val head = Bytes().s("INDX").u32(192).pad(24).u32(1).u32(65001).pad(52).u32(if (words != null) 1 else 0).pad(192)
            .s("TAGX").u32(12L + t.size).u32(1).b(t.get()).get()
        val body = Bytes().s("INDX").pad(192); val offs = ArrayList<Int>()
        for (e in entries) {
            offs += body.size
            body.u8(e.name.length).s(e.name).u8(masks.filter { it.first in e.tags }.sumOf { it.third })
            for ((tag, _, _) in masks) e.tags[tag]?.forEach { body.b(vl(it)) }
        }
        val idxt = body.size
        body.s("IDXT"); offs.forEach { body.u16(it) }
        val b = body.get()
        for ((at, v) in listOf(20 to idxt, 24 to entries.size)) for (i in 0..3) b[at + i] = (v shr (24 - 8 * i)).toByte()
        return listOfNotNull(head, b, words)
    }

    fun exth(rows: List<Pair<Int, ByteArray>>): ByteArray {
        val d = Bytes(); for ((k, v) in rows) d.u32(k.toLong()).u32(v.size + 8L).b(v)
        val pad = (4 - d.size % 4) % 4
        return Bytes().s("EXTH").u32(12L + d.size).u32(rows.size.toLong()).b(d.get()).b(ByteArray(pad)).get()
    }
    fun n(v: Int) = Bytes().u32(v.toLong()).get()

    fun head(compression: Int, textLength: Int, textRecords: Int, version: Int, title: String, fields: Map<Int, Long>, exth: ByteArray, locked: Boolean = false): ByteArray {
        val length = 248        // with the 16 before it, to the last field used (252)
        val b = Bytes().u16(compression).u16(0).u32(textLength.toLong()).u16(textRecords).u16(4096).u16(if (locked) 2 else 0).u16(0)
            .s("MOBI").u32(length.toLong()).u32(2).u32(65001).u32(7).u32(version.toLong()).get()
        val full = Bytes().b(b).get().copyOf(16 + length)
        for (i in 40 until full.size) full[i] = 0xff.toByte()
        fun put(o: Int, v: Long) { for (i in 0..3) full[o + i] = (v shr (24 - 8 * i)).toByte() }
        put(84, (full.size + exth.size).toLong()); put(88, title.toByteArray().size.toLong()); put(92, 9); put(128, 0x40); put(240, 0)
        for ((o, v) in fields) put(o, v)
        return full + exth + title.toByteArray() + ByteArray(4)
    }

    /** PalmDoc's packing, using each of its ways once and again: literals, a space with its letter, and a copy of what came before. */
    fun palm(a: ByteArray): ByteArray {
        val o = ByteArrayOutputStream(); var i = 0
        while (i < a.size) {
            var best = 0; var dist = 0
            for (d in 1..minOf(i, 2047)) { var k = 0; while (k < 10 && i + k < a.size && a[i - d + k] == a[i + k]) k++; if (k > best) { best = k; dist = d } ; if (best == 10) break }
            val c = a[i].toInt() and 0xff
            if (best >= 3) { val v = 0x8000 or (dist shl 3) or (best - 3); o.write(v shr 8); o.write(v and 0xff); i += best }
            else if (c == 32 && i + 1 < a.size && a[i + 1] in 0x40..0x7f) { o.write((a[i + 1].toInt() and 0xff) or 0x80); i += 2 }
            else if (c in 1..8 || c >= 0x80) { o.write(1); o.write(c); i++ }
            else { o.write(c); i++ }
        }
        return o.toByteArray()
    }

    /** HUFF/CDIC in its plainest form: every byte a code of nine bits; the words 0..255 the bytes, 256.. phrases packed themselves. */
    fun huff(phrases: List<String>): Pair<List<ByteArray>, (String) -> ByteArray> {
        val all = 256 + phrases.size
        // codes of 9 bits: word k has the code 511 - k, as the format counts down from the largest
        fun pack(ks: List<Int>): ByteArray { val o = ByteArrayOutputStream(); var acc = 0; var n = 0
            for (k in ks) { acc = (acc shl 9) or (511 - k); n += 9; while (n >= 8) { o.write(acc shr (n - 8) and 0xff); n -= 8 }; acc = acc and ((1 shl n) - 1) }
            if (n > 0) o.write(acc shl (8 - n) and 0xff); return o.toByteArray() }
        val h = Bytes().s("HUFF").u32(24).u32(24).u32(24 + 1024L).u32(0).u32(0)
        repeat(256) { h.u32((511L shl 8) or 9) }                  // not settled by the first eight bits
        for (len in 1..32) if (len == 9) h.u32(0).u32(511) else h.u32(0x1ffffffffL and 0xffffffffL).u32(0)
        val cdic = { ks: IntRange ->
            val bodies = ks.map { if (it < 256) byteArrayOf(it.toByte()) to true else pack(phrases[it - 256].toByteArray().map { b -> b.toInt() and 0xff }) to false }
            val c = Bytes().s("CDIC").u32(16).u32(all.toLong()).u32(8)
            var o = bodies.size * 2; for ((b, _) in bodies) { c.u16(o); o += 2 + b.size }
            for ((b, plain) in bodies) { c.u16(b.size or (if (plain) 0x8000 else 0)); c.b(b) }
            c.get()
        }
        val recs = listOf(h.get()) + (0 until all).chunked(256).map { cdic(it.first()..it.last()) }
        return recs to { t: String ->
            val ks = ArrayList<Int>(); var i = 0
            while (i < t.length) { val p = phrases.indexOfFirst { t.startsWith(it, i) }; if (p >= 0) { ks += 256 + p; i += phrases[p].length } else { t[i].toString().toByteArray().forEach { ks += it.toInt() and 0xff }; i++ } }
            pack(ks)
        }
    }

    val png: ByteArray = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==")

    /** [compression]: 1 none, 2 PalmDoc, 17480 HUFF. */
    fun mobi6(compression: Int, locked: Boolean = false): ByteArray {
        fun page(one: Int, two: Int, note: Int) = "<html><head><guide></guide></head><body>" +
            "<p>The Keeper's Book</p><p><a filepos=${"%010d".format(one)}>First Light</a></p><mbp:pagebreak/>" +
            "<p><font size=\"6\"><b>First Light</b></font></p><p>The lamp was lit, and the caf\u00e9 closed.<a filepos=${"%010d".format(note)}><sup>1</sup></a></p><img recindex=\"00001\"/><mbp:pagebreak/>" +
            "<p><b>Second Light</b></p><p>Nobody came. <i>Nobody at all.</i></p><p>1. The lamp is made up.</p></body></html>"
        val blank = page(0, 0, 0).toByteArray()
        fun at(s: String) = blank.indexOf(s.toByteArray())
        val one = at("<p><font"); val two = at("<p><b>Second"); val note = at("<p>1. The")
        val text = page(one, two, note)
        val (extra, packed) = when (compression) {
            17480 -> huff(listOf("Light", " the ", "Nobody")).let { (r, f) -> r to listOf(f(text)) }
            else -> emptyList<ByteArray>() to text.toByteArray().toList().chunked(500).map { it.toByteArray().let { b -> if (compression == 2) palm(b) else b } }
        }
        val words = Bytes().b(vl("First Light".length)).s("First Light").get().let { it + vl("Second Light".length) + "Second Light".toByteArray() }
        val ncx = indx(listOf(1 to 1, 2 to 1, 3 to 1, 4 to 1), listOf(
            Entry("000", mapOf(1 to listOf(one), 2 to listOf(two - one), 3 to listOf(0), 4 to listOf(0))),
            Entry("001", mapOf(1 to listOf(two), 2 to listOf(10), 3 to listOf(12), 4 to listOf(0)))), words)
        val after = 1 + packed.size; val res = after + ncx.size + extra.size
        val f = mutableMapOf(108 to res.toLong(), 244 to after.toLong())
        if (extra.isNotEmpty()) { f[112] = (after + ncx.size).toLong(); f[116] = extra.size.toLong() }
        val x = exth(listOf(100 to "Example, Ada".toByteArray(), 503 to "The Keeper's Book".toByteArray(), 201 to n(0)))
        return pdb("BOOKMOBI", listOf(head(compression, text.toByteArray().size, packed.size, 6, "keeper", f, x, locked)) + packed + ncx + extra + listOf(png))
    }

    /** A KF8 book (AZW3): two files cut into skeleton and pieces, a style sheet, a picture, links by place. */
    fun kf8(): ByteArray {
        fun b32(v: Int, n: Int) = v.toString(32).uppercase().padStart(n, '0')
        val sk1 = "<html><head><link rel=\"stylesheet\" href=\"kindle:flow:0001?mime=text/css\"/></head><body></body></html>"
        val fr1 = "<h1>First Light</h1><p class=\"s\">The lamp was lit.</p><p><a href=\"kindle:pos:fid:${b32(2, 4)}:off:${b32(0, 10)}\">On</a></p>"
        val fr2 = "<p><img src=\"kindle:embed:0001?mime=image/png\"/></p>"
        val sk2 = "<html><head></head><body></body></html>"
        val fr3 = "<h1>Second Light</h1><p>Nobody came.</p>"
        val text = sk1 + fr1 + fr2 + sk2 + fr3
        val css = ".s { font-style: italic; color: red }"
        val in1 = sk1.indexOf("</body>"); val off2 = (sk1 + fr1 + fr2).length; val in2 = off2 + sk2.indexOf("</body>")
        val whole = (text + css).toByteArray()
        val recs = whole.toList().chunked(400).map { palm(it.toByteArray()) }
        val skel = indx(listOf(1 to 1, 6 to 2), listOf(Entry("SKEL0000000000", mapOf(1 to listOf(2), 6 to listOf(0, sk1.length))), Entry("SKEL0000000001", mapOf(1 to listOf(1), 6 to listOf(off2, sk2.length)))))
        fun f(at: Int, i: Int, file: Int, n: Int) = Entry("%010d".format(at), mapOf(2 to listOf(0), 3 to listOf(file), 4 to listOf(i), 6 to listOf(0, n)))
        val frag = indx(listOf(2 to 1, 3 to 1, 4 to 1, 6 to 2), listOf(f(in1, 0, 0, fr1.length), f(in1 + fr1.length, 1, 0, fr2.length), f(in2, 2, 1, fr3.length)))
        val words = vl(11) + "First Light".toByteArray() + vl(12) + "Second Light".toByteArray()
        val ncx = indx(listOf(3 to 1, 4 to 1, 6 to 2), listOf(Entry("000", mapOf(3 to listOf(0), 4 to listOf(0), 6 to listOf(0, 0))), Entry("001", mapOf(3 to listOf(12), 4 to listOf(0), 6 to listOf(2, 0)))), words)
        val fdst = Bytes().s("FDST").u32(12).u32(2).u32(0).u32(text.length.toLong()).u32(text.length.toLong()).u32(whole.size.toLong()).get()
        val a = 1 + recs.size
        val fields = mapOf(248 to (a + skel.size).toLong(), 252 to a.toLong(), 244 to (a + skel.size + frag.size).toLong(), 192 to (a + skel.size + frag.size + ncx.size).toLong(), 108 to (a + skel.size + frag.size + ncx.size + 1).toLong())
        val x = exth(listOf(100 to "Ada Example".toByteArray(), 503 to "The Keeper's Book".toByteArray(), 524 to "en".toByteArray(), 201 to n(0)))
        return pdb("BOOKMOBI", listOf(head(2, whole.size, recs.size, 8, "keeper", fields, x)) + recs + skel + frag + ncx + listOf(fdst, png))
    }

    private fun ByteArray.indexOf(x: ByteArray): Int { outer@ for (i in 0..size - x.size) { for (j in x.indices) if (this[i + j] != x[j]) continue@outer; return i }; return -1 }
    fun file(name: String, b: ByteArray): File = File.createTempFile("eubooks", name).apply { deleteOnExit(); writeBytes(b) }
}

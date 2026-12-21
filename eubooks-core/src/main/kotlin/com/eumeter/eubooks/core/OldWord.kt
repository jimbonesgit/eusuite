package com.eumeter.eubooks.core

/**
 * AN OLD WORD FILE (.doc, Word 97 to 2003, and Word 6 / 95 saved plainly), its
 * words taken out. Written from Microsoft's own published descriptions
 * ([MS-CFB] the file of files it sits in, [MS-DOC] the document: its header's
 * fcClx and the "piece table" that says where each run of letters lies and
 * whether it is one byte a letter or two).
 *
 * Only the words of the main text and their paragraphs: an old Word file's
 * looks (bold, the sizes that make a heading) lie in tables this does not read,
 * so the book made of it is a book of plain text, with chapters found as in a
 * text file. Pictures, footnotes' texts and headers are left out. A file locked
 * with a password is said to be.
 */
internal object OldWord {
    private const val BROKEN = "This old Word file (.doc) is damaged or made in a way eubooks doesn't know. Saved as .docx it opens."
    private fun bad(): Nothing = throw BookException(BROKEN)

    private class Cfb(val b: ByteArray) {
        fun u16(o: Int): Int { if (o < 0 || o + 2 > b.size) bad(); return (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) }
        fun u32(o: Int): Long { return u16(o).toLong() or (u16(o + 2).toLong() shl 16) }
        val shift = u16(0x1E)
        val sec: Int
        val cutoff: Long
        val fat: IntArray
        val miniFat: IntArray
        val mini: ByteArray
        class Entry(val name: String, val type: Int, val start: Long, val size: Long)
        val entries = ArrayList<Entry>()

        private fun at(n: Long): Int { val o = (n + 1) shl shift; if (n < 0 || o + sec > b.size) bad(); return o.toInt() }
        private fun chain(start: Long, table: IntArray): List<Int> {
            val out = ArrayList<Int>(); var n = start
            while (n in 0 until table.size.toLong()) { out += n.toInt(); if (out.size > table.size) bad(); n = table[n.toInt()].toLong() and 0xffffffffL; if (n >= 0xFFFFFFFAL) break }
            return out
        }
        private fun big(start: Long, size: Long?): ByteArray {
            val c = chain(start, fat)
            val out = ByteArray(c.size * sec)
            for ((i, s) in c.withIndex()) System.arraycopy(b, at(s.toLong()), out, i * sec, sec)
            return if (size == null) out else { if (size > out.size) bad(); out.copyOf(size.toInt()) }
        }

        init {
            if (shift != 9 && shift != 12 || u16(0x20) != 6) bad()
            sec = 1 shl shift
            cutoff = u32(0x38)
            // where the table of chains lies: 109 places in the header, the rest in a chain of their own
            val places = ArrayList<Long>()
            for (i in 0 until 109) places += u32(0x4C + i * 4)
            var d = u32(0x44); var guard = 0
            while (d < 0xFFFFFFFAL) { if (++guard > b.size / sec + 1) bad(); val o = at(d); for (i in 0 until sec / 4 - 1) places += u32(o + i * 4); d = u32(o + sec - 4) }
            val used = places.filter { it < 0xFFFFFFFAL }
            if (used.size.toLong() * (sec / 4) > b.size) bad()
            fat = IntArray(used.size * (sec / 4))
            for ((k, s) in used.withIndex()) { val o = at(s); for (i in 0 until sec / 4) fat[k * (sec / 4) + i] = u32(o + i * 4).toInt() }
            val dir = big(u32(0x30), null)
            for (o in 0 until dir.size - 127 step 128) {
                val n = ((dir[o + 0x40].toInt() and 0xff) or ((dir[o + 0x41].toInt() and 0xff) shl 8)).coerceIn(2, 64) - 2
                fun d32(p: Int) = (dir[o + p].toLong() and 0xff) or ((dir[o + p + 1].toLong() and 0xff) shl 8) or ((dir[o + p + 2].toLong() and 0xff) shl 16) or ((dir[o + p + 3].toLong() and 0xff) shl 24)
                entries += Entry(String(dir, o, n, Charsets.UTF_16LE), dir[o + 0x42].toInt(), d32(0x74), d32(0x78))
            }
            val root = entries.firstOrNull { it.type == 5 } ?: bad()
            val mf = big(u32(0x3C).takeIf { it < 0xFFFFFFFAL } ?: -1, null)
            miniFat = IntArray(mf.size / 4) { i -> (mf[i * 4].toInt() and 0xff) or ((mf[i * 4 + 1].toInt() and 0xff) shl 8) or ((mf[i * 4 + 2].toInt() and 0xff) shl 16) or ((mf[i * 4 + 3].toInt() and 0xff) shl 24) }
            mini = if (root.size > 0) big(root.start, null) else ByteArray(0)
        }

        fun open(name: String): ByteArray? {
            val e = entries.firstOrNull { it.type == 2 && it.name.equals(name, true) } ?: return null
            if (e.size >= cutoff) return big(e.start, e.size)
            val c = chain(e.start, miniFat)
            if (e.size > c.size * 64L) bad()
            val out = ByteArray(c.size * 64)
            for ((i, s) in c.withIndex()) { if (s * 64 + 64 > mini.size) bad(); System.arraycopy(mini, s * 64, out, i * 64, 64) }
            return out.copyOf(e.size.toInt())
        }
    }

    private val CP1252 = runCatching { java.nio.charset.Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)

    /** The document's paragraphs, in order. */
    fun paragraphs(bytes: ByteArray): List<String> {
        val cfb = try { Cfb(bytes) } catch (e: BookException) { throw e } catch (e: Exception) { bad() }
        val wd = cfb.open("WordDocument") ?: throw BookException("This file is made as an old Word file but holds no Word document (a sheet, slides, or something else).")
        fun u16(o: Int): Int { if (o < 0 || o + 2 > wd.size) bad(); return (wd[o].toInt() and 0xff) or ((wd[o + 1].toInt() and 0xff) shl 8) }
        fun u32(o: Int): Long = u16(o).toLong() or (u16(o + 2).toLong() shl 16)
        val nFib = u16(2); val flags = u16(0x0A)
        if (flags and 0x0100 != 0) throw BookException("This old Word file is locked with a password. eubooks opens it once it is saved without one.")
        val raw = StringBuilder()
        if (nFib < 0xC1) {
            // Word 6 and 95: the words in one stretch, a byte a letter, unless saved "fast" in pieces
            if (flags and 0x0004 != 0) throw BookException("This Word file is older than Word 97 and saved in pieces. Saved again as .docx it opens.")
            val a = u32(0x18); val z = u32(0x1C)
            if (a > z || z > wd.size) bad()
            raw.append(String(wd, a.toInt(), (z - a).toInt(), CP1252))
        } else {
            val table = cfb.open(if (flags and 0x0200 != 0) "1Table" else "0Table") ?: bad()
            fun t16(o: Int): Int { if (o < 0 || o + 2 > table.size) bad(); return (table[o].toInt() and 0xff) or ((table[o + 1].toInt() and 0xff) shl 8) }
            fun t32(o: Int): Long = t16(o).toLong() or (t16(o + 2).toLong() shl 16)
            var left = u32(0x4C)                           // the main text's letters; notes and headers follow and are left
            val clx = u32(0x01A2); val end = clx + u32(0x01A6)
            if (end > table.size || left > wd.size) bad()
            var p = clx.toInt()
            while (p < end) {
                val kind = table[p].toInt()
                if (kind == 1) { p += 3 + t16(p + 1); continue }
                if (kind != 2) break
                val lcb = t32(p + 1); val plc = p + 5
                val n = ((lcb - 4) / 12).toInt()
                if (n < 0 || plc + lcb > table.size) bad()
                for (i in 0 until n) {
                    if (left <= 0) break
                    val count = minOf(t32(plc + 4 * (i + 1)) - t32(plc + 4 * i), left)
                    if (count <= 0) continue
                    val fc = t32(plc + 4 * (n + 1) + 8 * i + 2)
                    val one = fc and 0x40000000L != 0L
                    val at = if (one) (fc and 0x3FFFFFFFL) / 2 else fc and 0x3FFFFFFFL
                    val len = if (one) count else count * 2
                    if (at + len > wd.size) bad()
                    raw.append(String(wd, at.toInt(), len.toInt(), if (one) CP1252 else Charsets.UTF_16LE))
                    left -= count
                }
                break
            }
        }
        // Word's own marks inside the words
        val out = ArrayList<String>(); val cur = StringBuilder()
        val fields = ArrayList<Boolean>()                  // for each open field: are we in what it shows (after its instructions)
        fun par() { val s = cur.toString().replace(Regex("[ \\t]+"), " ").trim(); if (s.isNotEmpty()) out += s; cur.setLength(0) }
        for (c in raw) when (c.code) {
            0x13 -> fields += false
            0x14 -> if (fields.isNotEmpty()) fields[fields.size - 1] = true
            0x15 -> if (fields.isNotEmpty()) fields.removeAt(fields.size - 1)
            else -> if (fields.all { it }) when (c.code) {
                0x0D, 0x0C -> par()
                0x07 -> cur.append("   ")
                0x0B, 0x09 -> cur.append(' ')
                0x1E -> cur.append('-')
                0x1F -> {}
                else -> if (c.code >= 0x20) cur.append(c)
            }
        }
        par()
        return out
    }
}

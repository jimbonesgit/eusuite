package com.eumeter.ui.files.formats

/**
 * AN OLE2 COMPOUND FILE — the container the old Office formats (.doc, .xls,
 * .ppt) live in: a little file system of named streams. Enough of it to
 * pull a stream out by name.
 */
class Cfb(private val b: ByteArray) {
    private fun u16(i: Int) = (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)
    private fun i32(i: Int) = u16(i) or (u16(i + 2) shl 16)

    private class Dir(val name: String, val type: Int, val start: Int, val size: Long)

    private val sector: Int
    private val miniSector: Int
    private val cutoff: Int
    private val fat: IntArray
    private val miniFat: IntArray
    private val dirs: List<Dir>
    private val miniStream: ByteArray

    init {
        if (!looksLike(b) || b.size < 512) throw FormatException("This isn't an old-format Office file.")
        sector = 1 shl u16(0x1E).coerceIn(7, 16)
        miniSector = 1 shl u16(0x20).coerceIn(4, 12)
        cutoff = i32(0x38)
        // the table of sector tables: 109 entries in the header, more in chained sectors
        val difat = ArrayList<Int>()
        for (k in 0 until 109) { val v = i32(0x4C + 4 * k); if (v >= 0) difat += v }
        var next = i32(0x44); var guard = 0
        while (next >= 0 && guard++ < 10_000) {
            val at = offset(next)
            if (at + sector > b.size) break
            for (k in 0 until sector / 4 - 1) { val v = i32(at + 4 * k); if (v >= 0) difat += v }
            next = i32(at + sector - 4)
        }
        val per = sector / 4
        fat = IntArray(difat.size * per) { -1 }
        difat.forEachIndexed { n, sec -> val at = offset(sec); if (at + sector <= b.size) for (k in 0 until per) fat[n * per + k] = i32(at + 4 * k) }
        val dirBytes = chain(i32(0x30), Long.MAX_VALUE)
        val list = ArrayList<Dir>()
        var p = 0
        while (p + 128 <= dirBytes.size) {
            val len = ((dirBytes[p + 0x40].toInt() and 0xFF) or ((dirBytes[p + 0x41].toInt() and 0xFF) shl 8)).coerceIn(0, 64)
            val type = dirBytes[p + 0x42].toInt()
            if (type != 0 && len >= 2) {
                val name = String(dirBytes, p, len - 2, Charsets.UTF_16LE)
                fun d(o: Int) = (dirBytes[p + o].toInt() and 0xFF) or ((dirBytes[p + o + 1].toInt() and 0xFF) shl 8) or ((dirBytes[p + o + 2].toInt() and 0xFF) shl 16) or ((dirBytes[p + o + 3].toInt() and 0xFF) shl 24)
                list += Dir(name, type, d(0x74), d(0x78).toLong() and 0xFFFFFFFFL)
            }
            p += 128
        }
        dirs = list
        val root = list.firstOrNull { it.type == 5 }
        miniStream = if (root != null && root.start >= 0) chain(root.start, root.size) else ByteArray(0)
        val mf = chain(i32(0x3C), Long.MAX_VALUE)
        miniFat = IntArray(mf.size / 4) { k -> (mf[4 * k].toInt() and 0xFF) or ((mf[4 * k + 1].toInt() and 0xFF) shl 8) or ((mf[4 * k + 2].toInt() and 0xFF) shl 16) or ((mf[4 * k + 3].toInt() and 0xFF) shl 24) }
    }

    private fun offset(sec: Int) = (sec + 1) * sector

    private fun chain(start: Int, size: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var s = start; var guard = 0
        while (s >= 0 && s < fat.size && guard++ < fat.size + 1 && out.size() < size) {
            val at = offset(s)
            if (at >= b.size) break
            out.write(b, at, minOf(sector, b.size - at))
            if (out.size() > MAX) throw FormatException("This file is too large to open here.")
            s = fat[s]
        }
        return out.toByteArray().let { if (size < it.size) it.copyOf(size.toInt()) else it }
    }

    val names: List<String> get() = dirs.filter { it.type == 2 }.map { it.name }

    /** The stream called [name], or null. */
    fun stream(name: String): ByteArray? {
        val d = dirs.firstOrNull { it.type == 2 && it.name == name } ?: return null
        if (d.size >= cutoff) return chain(d.start, d.size)
        val out = java.io.ByteArrayOutputStream()
        var s = d.start; var guard = 0
        while (s >= 0 && s < miniFat.size && guard++ <= miniFat.size && out.size() < d.size) {
            val at = s * miniSector
            if (at >= miniStream.size) break
            out.write(miniStream, at, minOf(miniSector, miniStream.size - at))
            s = miniFat[s]
        }
        return out.toByteArray().let { if (d.size < it.size) it.copyOf(d.size.toInt()) else it }
    }

    companion object {
        private const val MAX = 256 * 1024 * 1024
        private val SIG = intArrayOf(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1)
        fun looksLike(b: ByteArray): Boolean = b.size >= 8 && SIG.indices.all { (b[it].toInt() and 0xFF) == SIG[it] }
    }
}

/**
 * OLD WORD DOCUMENTS (.doc, Word 97–2003) — their TEXT, by the format's own
 * map of where the text lies (the piece table), so it comes out in order
 * and whole: paragraphs, line breaks, table rows as rows. Formatting isn't
 * read. Read-only.
 */
object DocLegacy {
    fun read(bytes: ByteArray): RichDoc {
        val cfb = Cfb(bytes)
        val wd = cfb.stream("WordDocument") ?: throw FormatException(
            if (cfb.names.any { it == "Workbook" || it == "Book" }) "This is an old Excel workbook (.xls) — that kind can't be opened here yet."
            else if (cfb.names.any { it == "PowerPoint Document" }) "This is an old PowerPoint deck (.ppt) — that kind can't be opened here yet."
            else "This old-format file isn't a Word document.")
        if (wd.size < 0x200) throw FormatException("This Word document is cut short.")
        fun u16(i: Int) = (wd[i].toInt() and 0xFF) or ((wd[i + 1].toInt() and 0xFF) shl 8)
        fun i32(i: Int) = u16(i) or (u16(i + 2) shl 16)
        val flags = u16(0x0A)
        if (flags and 0x0100 != 0) throw FormatException("This document is locked with a password.")
        val nFib = u16(2)
        val text: String = if (nFib < 0x00C1 && flags and 0x0004 == 0) {
            // Word 6 / 95, saved simply: one run of 8-bit text
            val from = i32(0x18).coerceIn(0, wd.size); val to = i32(0x1C).coerceIn(from, wd.size)
            String(wd, from, to - from, cp1252)
        } else {
            val table = cfb.stream(if (flags and 0x0200 != 0) "1Table" else "0Table") ?: cfb.stream("1Table") ?: cfb.stream("0Table")
                ?: throw FormatException("This Word document is missing its table of contents — it may be damaged.")
            val (fcClx, lcbClx) = if (nFib >= 0x00C1) i32(0x01A2) to i32(0x01A6) else i32(0x0160) to i32(0x0164)
            pieces(wd, table, fcClx, lcbClx, unicode = nFib >= 0x00C1)
        }
        val ccp = i32(0x4C)
        val main = if (ccp in 1 until text.length) text.substring(0, ccp) else text
        return RichDoc(blocks(main), null, listOf("Old Word format: the text is shown, without its formatting, pictures or footnotes."))
    }

    private val cp1252 = runCatching { java.nio.charset.Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)

    private fun pieces(wd: ByteArray, table: ByteArray, fcClx: Int, lcbClx: Int, unicode: Boolean): String {
        fun t32(i: Int) = (table[i].toInt() and 0xFF) or ((table[i + 1].toInt() and 0xFF) shl 8) or ((table[i + 2].toInt() and 0xFF) shl 16) or ((table[i + 3].toInt() and 0xFF) shl 24)
        if (fcClx < 0 || lcbClx <= 0 || fcClx + lcbClx > table.size) throw FormatException("This Word document's text can't be located — it may be damaged.")
        var p = fcClx; val end = fcClx + lcbClx
        // property blocks come first (type 1), then the piece table (type 2)
        while (p < end && table[p].toInt() == 1) p += 3 + ((table[p + 1].toInt() and 0xFF) or ((table[p + 2].toInt() and 0xFF) shl 8))
        if (p >= end || table[p].toInt() != 2) throw FormatException("This Word document's text can't be located — it may be damaged.")
        val lcb = t32(p + 1); p += 5
        val n = (lcb - 4) / 12
        if (n <= 0 || p + lcb > table.size) throw FormatException("This Word document's text can't be located — it may be damaged.")
        val sb = StringBuilder()
        for (k in 0 until n) {
            val cpStart = t32(p + 4 * k); val cpEnd = t32(p + 4 * (k + 1))
            val count = cpEnd - cpStart
            if (count <= 0) continue
            val fc = t32(p + 4 * (n + 1) + 8 * k + 2)
            if (!unicode || fc and 0x40000000 != 0) {
                val at = if (unicode) (fc and 0x3FFFFFFF) / 2 else fc
                if (at < 0 || at + count > wd.size) continue
                sb.append(String(wd, at, count, cp1252))
            } else {
                if (fc < 0 || fc + 2L * count > wd.size) continue
                sb.append(String(wd, fc, 2 * count, Charsets.UTF_16LE))
            }
            if (sb.length > 64 * 1024 * 1024) break
        }
        return sb.toString()
    }

    /** Word's text with its marks (paragraph, cell, field, object) turned into blocks. */
    internal fun blocks(text: String): List<Block> {
        val out = ArrayList<Block>()
        val para = StringBuilder()
        var cells = ArrayList<String>(); val rows = ArrayList<List<String>>()
        var field = 0; var inCode = false
        fun flushTable() {
            if (rows.isEmpty()) return
            val w = rows.maxOf { it.size }
            out += Block.Table(rows.map { if (it.size < w) it + List(w - it.size) { "" } else it }); rows.clear()
        }
        fun endPara() { flushTable(); out += Block.Para(listOf(Span(para.toString()))); para.setLength(0) }
        var lastWasCell = false
        for (c in text) {
            if (inCode) { if (c == '\u0014') inCode = false else if (c == '\u0015') { field--; inCode = field > 0 } else if (c == '\u0013') field++; continue }
            var cellMark = false
            when (c) {
                '\u0013' -> { field++; inCode = true }           // a field begins: its code (e.g. HYPERLINK "…") is not text…
                '\u0014' -> {}
                '\u0015' -> { if (field > 0) field-- }            // …its result is
                '\r' -> endPara()
                '\u0007' -> {
                    cellMark = true
                    // a cell ends; a cell mark straight after one, with nothing in between, ends the row
                    if (lastWasCell && para.isEmpty() && cells.isNotEmpty()) { rows += cells; cells = ArrayList() }
                    else { cells.add(para.toString()); para.setLength(0) }
                }
                '\u000B' -> para.append('\n')
                '\u000C' -> { if (para.isNotEmpty()) endPara(); flushTable(); out += Block.Rule }
                '\u001E' -> para.append('‑')
                '\u001F', '\u0001', '\u0002', '\u0005', '\u0008' -> {}
                else -> if (c >= ' ' || c == '\t') para.append(c)
            }
            lastWasCell = cellMark
        }
        if (cells.isNotEmpty()) rows += cells
        flushTable()
        if (para.isNotBlank()) out += Block.Para(listOf(Span(para.toString())))
        while (out.isNotEmpty() && (out.last() as? Block.Para)?.text?.isBlank() == true) out.removeAt(out.size - 1)
        return out
    }
}

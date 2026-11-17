package com.eumeter.ui.files.formats

import com.eumeter.ui.files.formats.MiniXml.Type

/**
 * WORD DOCUMENTS (.docx) — read with the zip reader and [MiniXml], nothing
 * else: paragraphs, headings, bold / italic / underline / strike, links,
 * lists (bullets and numbers, nested), tables, pictures, text boxes.
 *
 * EDITING, the part that must never cost anything: only the TEXT of
 * paragraphs whose runs all look the same (one formatting, no links, fields,
 * pictures, tracked changes or bookmarks between them) can be changed. Such
 * a paragraph's runs are replaced by one run with the same formatting and
 * the new text; every other character of the document, and every other file
 * in the package, stays byte for byte as it was — and [withEdits] proves
 * that to itself before it hands anything back, or refuses.
 */
object Docx {

    /** Where one editable paragraph's runs sit in document.xml. */
    private class Spot(val key: Int, val from: Int, val to: Int, val runTag: String, val rPr: String, val text: String)

    private class Style(val name: String, val outline: Int?, val basedOn: String?, val numId: String?, val ilvl: Int?)

    private class Parsed(val blocks: List<Block>, val spots: Map<Int, Spot>, val texts: List<String>, val footnotes: Boolean, val skipped: Boolean)

    private class Package(val zip: ZipBytes, val mainPath: String, val xml: String, val bom: Boolean, val utf8: Boolean)

    private fun open(bytes: ByteArray): Package {
        val zip = ZipBytes(bytes)
        val main = zip.text("_rels/.rels")?.let(MiniXml::tree)?.all("Relationship")
            ?.firstOrNull { it.attr("Type").orEmpty().endsWith("/officeDocument") }?.attr("Target")?.trimStart('/')
            ?.takeIf { zip.has(it) } ?: "word/document.xml"
        val raw = zip.read(main) ?: throw FormatException("This doesn't look like a Word document (no document part inside).")
        val bom = raw.size >= 3 && raw[0] == 0xEF.toByte() && raw[1] == 0xBB.toByte() && raw[2] == 0xBF.toByte()
        val xml = MiniXml.decode(raw)
        val back = xml.toByteArray(Charsets.UTF_8)
        val utf8 = if (bom) raw.size == back.size + 3 && raw.copyOfRange(3, raw.size).contentEquals(back) else raw.contentEquals(back)
        return Package(zip, main, xml, bom, utf8)
    }

    fun read(bytes: ByteArray): RichDoc {
        val pkg = open(bytes)
        val p = parse(pkg, withImages = true)
        val title = pkg.zip.text("docProps/core.xml")?.let(MiniXml::tree)?.find("title")?.firstOrNull()?.deepText()?.trim()?.takeIf { it.isNotEmpty() }
        val notes = ArrayList<String>()
        if (pkg.zip.entries.any { it.name.startsWith(pkg.mainPath.substringBeforeLast('/') + "/header") || it.name.startsWith(pkg.mainPath.substringBeforeLast('/') + "/footer") })
            notes += "Headers and footers aren't shown."
        if (p.footnotes) notes += "Footnotes aren't shown."
        if (p.skipped) notes += "Equations and embedded objects aren't shown."
        // a paragraph is offered for editing only when the package can be written back the way it was read
        val blocks = if (pkg.utf8) p.blocks else p.blocks.map { if (it is Block.Para && it.editKey >= 0) it.copy(editKey = -1) else it }
        return RichDoc(blocks, title, notes)
    }

    /**
     * [bytes] with the paragraphs in [edits] (their [Block.Para.editKey] → new
     * text; a line break inside the text becomes a line break in the
     * paragraph) changed and nothing else. Throws [FormatException] rather
     * than return a file it cannot vouch for.
     */
    fun withEdits(bytes: ByteArray, edits: Map<Int, String>): ByteArray {
        val pkg = open(bytes)
        if (!pkg.utf8) throw FormatException("This document isn't stored as UTF-8 — it can't be edited here safely.")
        val before = parse(pkg, withImages = false)
        val changes = edits.filter { (k, v) -> (before.spots[k] ?: throw FormatException("That paragraph can't be edited here.")).text != clean(v) }
        if (changes.isEmpty()) return bytes
        val sb = StringBuilder(pkg.xml)
        for (spot in changes.keys.map { before.spots.getValue(it) }.sortedByDescending { it.from }) {
            sb.replace(spot.from, spot.to, runXml(spot, clean(changes.getValue(spot.key))))
        }
        val xml = sb.toString()
        // PROOF, before anything is handed back: the new document reads as the old one with exactly these texts changed…
        val after = parse(Package(pkg.zip, pkg.mainPath, xml, pkg.bom, true), withImages = false)
        if (after.texts.size != before.texts.size) throw FormatException("The edit would change the document's structure — not saved.")
        var key = -1
        for (i in before.texts.indices) {
            val want = changes[i]?.let(::clean) ?: before.texts[i]
            if (after.texts[i] != want) { key = i; break }
        }
        if (key >= 0) throw FormatException("The edit didn't read back as typed — not saved.")
        val data = xml.toByteArray(Charsets.UTF_8).let { if (pkg.bom) byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + it else it }
        val out = pkg.zip.with(mapOf(pkg.mainPath to data))
        // …and every other part of the package is byte for byte what it was.
        val check = ZipBytes(out)
        if (check.entries.map { it.name } != pkg.zip.entries.map { it.name }) throw FormatException("The package didn't rebuild the same — not saved.")
        for (e in pkg.zip.entries) {
            if (e.isDir) continue
            val a = if (e.name == pkg.mainPath) data else pkg.zip.read(e.name)
            if (a == null || !a.contentEquals(check.read(e.name))) throw FormatException("“${e.name}” didn't carry over unchanged — not saved.")
        }
        return out
    }

    /** What a paragraph's text can hold: no control characters but tab and line break. */
    private fun clean(t: String): String = t.replace("\r\n", "\n").replace('\r', '\n').filter { it == '\n' || it == '\t' || it >= ' ' }

    private fun runXml(spot: Spot, text: String): String {
        val prefix = spot.runTag.substringBeforeLast(':', "").let { if (it.isEmpty()) "" else "$it:" }
        val sb = StringBuilder("<").append(spot.runTag).append('>').append(spot.rPr)
        var i = 0
        while (i <= text.length) {
            val j = text.indexOfAny(charArrayOf('\n', '\t'), i).let { if (it < 0) text.length else it }
            if (j > i || text.isEmpty()) sb.append('<').append(prefix).append("t xml:space=\"preserve\">").append(MiniXml.escape(text.substring(i, j))).append("</").append(prefix).append("t>")
            if (j < text.length) sb.append('<').append(prefix).append(if (text[j] == '\t') "tab/>" else "br/>")
            i = j + 1
        }
        return sb.append("</").append(spot.runTag).append('>').toString()
    }

    // ── reading ──────────────────────────────────────────────────────────────

    private fun parse(pkg: Package, withImages: Boolean): Parsed {
        val zip = pkg.zip
        val dir = pkg.mainPath.substringBeforeLast('/', "")
        val file = pkg.mainPath.substringAfterLast('/')
        val rels = HashMap<String, String>()
        zip.text((if (dir.isEmpty()) "" else "$dir/") + "_rels/$file.rels")?.let(MiniXml::tree)?.all("Relationship")?.forEach { r ->
            val id = r.attr("Id") ?: return@forEach
            val target = r.attr("Target") ?: return@forEach
            rels[id] = if (r.attr("TargetMode") == "External") target else ZipBytes.resolve(pkg.mainPath, target)
        }
        val styles = HashMap<String, Style>()
        zip.text(ZipBytes.resolve(pkg.mainPath, "styles.xml"))?.let(MiniXml::tree)?.all("style")?.forEach { s ->
            val id = s.attr("styleId") ?: return@forEach
            val pPr = s.child("pPr")
            styles[id] = Style(s.child("name")?.attr("val").orEmpty(), pPr?.child("outlineLvl")?.attr("val")?.toIntOrNull(), s.child("basedOn")?.attr("val"),
                pPr?.child("numPr")?.child("numId")?.attr("val"), pPr?.child("numPr")?.child("ilvl")?.attr("val")?.toIntOrNull())
        }
        // numbering: numId → level → format ("bullet", "decimal", …)
        val formats = HashMap<String, Map<Int, String>>()
        zip.text(ZipBytes.resolve(pkg.mainPath, "numbering.xml"))?.let(MiniXml::tree)?.let { root ->
            val abstract = root.all("abstractNum").associate { a ->
                a.attr("abstractNumId").orEmpty() to a.all("lvl").associate { l -> (l.attr("ilvl")?.toIntOrNull() ?: 0) to (l.child("numFmt")?.attr("val") ?: "decimal") }
            }
            root.all("num").forEach { n -> formats[n.attr("numId").orEmpty()] = abstract[n.child("abstractNumId")?.attr("val").orEmpty()].orEmpty() }
        }
        val r = Reader(MiniXml(pkg.xml), zip, rels, styles, formats, withImages)
        val blocks = r.blocks(0)
        return Parsed(blocks, r.spots, r.texts, r.footnotes, r.skipped)
    }

    private class Reader(val x: MiniXml, val zip: ZipBytes, val rels: Map<String, String>, val styles: Map<String, Style>,
                         val formats: Map<String, Map<Int, String>>, val withImages: Boolean) {
        val spots = HashMap<Int, Spot>()
        /** Every paragraph's text, in the order they open in the file — what an edit is checked against. */
        val texts = ArrayList<String>()
        var footnotes = false
        var skipped = false
        private val counters = HashMap<String, IntArray>()
        private var imageBytes = 0L

        /** Blocks until the element open at [until] closes (0 = the whole file). */
        fun blocks(until: Int): List<Block> {
            val out = ArrayList<Block>()
            while (true) {
                val t = x.next()
                if (t == Type.EOF || (t == Type.END && x.depth < until)) return out
                if (t != Type.START) continue
                when (x.name) {
                    "p" -> paragraph(out)
                    "tbl" -> out += table()
                    "sectPr", "tblPr", "tblGrid", "sdtPr", "sdtEndPr", "del", "moveFrom", "Fallback" -> x.skip()
                    else -> {}    // a container (body, sdt, sdtContent, ins, customXml, Choice…): its paragraphs are found inside
                }
            }
        }

        private fun table(): Block.Table {
            val rows = ArrayList<List<String>>()
            val depth = x.depth
            var row: ArrayList<String>? = null
            while (true) {
                val t = x.next()
                if (t == Type.EOF || (t == Type.END && x.depth < depth)) break
                if (t != Type.START) continue
                when (x.name) {
                    "tr" -> { row = ArrayList(); rows += row }
                    "tc" -> {
                        val cell = blocks(x.depth)
                        (row ?: ArrayList<String>().also { row = it; rows += it }) += cell.joinToString("\n") { b ->
                            when (b) {
                                is Block.Para -> (b.marker?.let { "$it " } ?: "") + b.text
                                is Block.Table -> b.rows.joinToString("\n") { it.joinToString("  ") }
                                is Block.Image -> "[picture: ${b.name}]"
                                Block.Rule -> ""
                            }
                        }.trim('\n')
                    }
                    "tblPr", "tblGrid", "trPr", "tblPrEx", "del" -> x.skip()
                    else -> {}
                }
            }
            val w = rows.maxOfOrNull { it.size } ?: 0
            return Block.Table(rows.map { if (it.size < w) it + List(w - it.size) { "" } else it })
        }

        private fun on(): Boolean = x.attr("val").let { it == null || (it != "0" && it != "false" && it != "off" && it != "none") }

        private fun paragraph(out: MutableList<Block>) {
            val key = texts.size
            texts += ""                      // its place is taken now: paragraphs inside it (text boxes) come after
            val depth = x.depth
            var styleId: String? = null; var numId: String? = null; var ilvl: Int? = null; var outline: Int? = null
            val spans = ArrayList<Span>()
            val after = ArrayList<Block>()
            var pageBreak = false
            // what makes its text safely editable
            var simple = !x.empty
            var runs = 0; var from = -1; var to = -1; var runTag = ""; var rPr: String? = null; var gap = false
            var link: String? = null; var linkDepth = -1

            fun run() {
                val rd = x.depth
                val tag = x.qname; val rs = x.start
                var bold = false; var italic = false; var under = false; var strike = false; var hidden = false
                var props = ""; var plain = true
                val sb = StringBuilder()
                while (true) {
                    val t = x.next()
                    if (t == Type.EOF || (t == Type.END && x.depth < rd)) break
                    if (t != Type.START) continue
                    when (x.name) {
                        "rPr" -> {
                            val ps = x.start; val pd = x.depth
                            while (true) {
                                val u = x.next()
                                if (u == Type.EOF || (u == Type.END && x.depth < pd)) break
                                if (u == Type.START) when (x.name) {
                                    "b" -> bold = on(); "i" -> italic = on(); "u" -> under = on(); "strike", "dstrike" -> strike = on(); "vanish" -> hidden = on()
                                }
                            }
                            props = x.src.substring(ps, x.end)
                        }
                        "t" -> sb.append(x.innerText())
                        "tab" -> sb.append('\t')
                        "cr" -> sb.append('\n')
                        "br" -> when (x.attr("type")) { "page" -> { pageBreak = true; plain = false }; "column" -> plain = false; else -> sb.append('\n') }
                        "lastRenderedPageBreak" -> {}
                        "noBreakHyphen" -> { sb.append('‑'); plain = false }
                        "softHyphen" -> plain = false
                        "delText", "instrText" -> { x.skip(); plain = false }
                        "footnoteReference", "endnoteReference" -> { footnotes = true; plain = false }
                        "Fallback" -> { x.skip(); plain = false }
                        "blip" -> { plain = false; image(x.attr("embed") ?: x.attr("link"), after) }
                        "imagedata" -> { plain = false; image(x.attr("id"), after) }
                        "txbxContent" -> { plain = false; after += blocks(x.depth) }
                        "object", "oMath" -> { skipped = true; plain = false; x.skip() }
                        else -> plain = false      // drawings and the like: looked into for pictures and text boxes
                    }
                }
                if (!hidden && sb.isNotEmpty()) spans += Span(sb.toString(), bold, italic, under, strike, link = link)
                if (!plain || hidden || link != null || gap) simple = false
                if (runs == 0) { from = rs; runTag = tag; rPr = props } else if (rPr != props || runTag != tag) simple = false
                runs++; to = x.end
            }

            while (true) {
                val t = x.next()
                if (t == Type.EOF || (t == Type.END && x.depth < depth)) break
                if (t == Type.END && linkDepth >= 0 && x.depth < linkDepth) { link = null; linkDepth = -1 }
                if (t != Type.START) continue
                when (x.name) {
                    "pPr" -> {
                        val pd = x.depth
                        while (true) {
                            val u = x.next()
                            if (u == Type.EOF || (u == Type.END && x.depth < pd)) break
                            if (u == Type.START) when (x.name) {
                                "rPr", "sectPr", "pPrChange" -> x.skip()
                                "pStyle" -> styleId = x.attr("val")
                                "numId" -> numId = x.attr("val")
                                "ilvl" -> ilvl = x.attr("val")?.toIntOrNull()
                                "outlineLvl" -> outline = x.attr("val")?.toIntOrNull()
                            }
                        }
                    }
                    "r" -> run()
                    "hyperlink" -> {
                        simple = false
                        link = x.attr("id")?.let { rels[it] } ?: x.attr("anchor")?.let { "#$it" }
                        linkDepth = x.depth
                    }
                    "proofErr" -> {}                                   // spelling marks: nothing is lost with them
                    "del", "moveFrom" -> { simple = false; x.skip() }
                    "oMath", "oMathPara" -> { simple = false; skipped = true; x.skip() }
                    else -> { if (runs > 0) gap = true; if (x.name != "bookmarkStart" && x.name != "bookmarkEnd") simple = false }
                }
            }

            // heading, list
            var style = styleId?.let { styles[it] }
            var hops = 0
            while (style != null && hops++ < 8) {
                if (outline == null) outline = style.outline
                if (numId == null && style.numId != null) { numId = style.numId; if (ilvl == null) ilvl = style.ilvl }
                style = style.basedOn?.let { styles[it] }
            }
            val named = (styleId?.let { styles[it]?.name?.takeIf { n -> n.isNotEmpty() } } ?: styleId).orEmpty().lowercase().replace(" ", "")
            val heading = when {
                outline != null && outline!! in 0..8 -> (outline!! + 1).coerceAtMost(6)
                named == "title" -> 1
                named == "subtitle" -> 2
                else -> Regex("^heading([1-9])$").find(named)?.groupValues?.get(1)?.toInt()?.coerceAtMost(6) ?: 0
            }
            var marker: String? = null
            val level = ilvl ?: 0
            if (heading == 0 && numId != null && numId != "0") {
                val fmt = formats[numId]?.get(level) ?: "bullet"
                if (fmt == "bullet") marker = "•"
                else if (fmt != "none") {
                    val c = counters.getOrPut(numId!!) { IntArray(9) }
                    val l = level.coerceIn(0, 8)
                    c[l]++
                    for (i in l + 1..8) c[i] = 0
                    marker = ListNumbers.format(c[l], fmt) + "."
                }
            } else if (heading == 0 && named.startsWith("listbullet")) marker = "•"

            val tidy = tidySpans(spans)
            val text = tidy.joinToString("") { it.text }
            texts[key] = text
            val editable = simple && runs > 0 && from >= 0
            if (editable) spots[key] = Spot(key, from, to, runTag, rPr.orEmpty(), text)
            if (tidy.isNotEmpty() || after.isEmpty()) out += Block.Para(tidy, heading, marker, if (marker != null) level else 0, editKey = if (editable) key else -1)
            out += after
            if (pageBreak) out += Block.Rule
        }

        private fun image(id: String?, out: MutableList<Block>) {
            val target = id?.let { rels[it] } ?: return
            val name = target.substringAfterLast('/')
            val showable = name.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "gif", "bmp", "webp")
            val bytes = if (!withImages || !showable || imageBytes > MAX_IMAGES) null
                else runCatching { zip.read(target, 16 * 1024 * 1024) }.getOrNull()?.also { imageBytes += it.size }
            out += Block.Image(name, bytes)
        }
    }

    private const val MAX_IMAGES = 64L * 1024 * 1024
}

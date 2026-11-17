package com.eumeter.ui.files.formats

import com.eumeter.ui.files.formats.MiniXml.Type

/**
 * OPENDOCUMENT — .odt (text), .ods (sheets), .odp (slides): a zip whose
 * `content.xml` holds everything shown. Read-only here.
 */
object Odf {

    private class TextStyle(val bold: Boolean, val italic: Boolean, val underline: Boolean, val strike: Boolean)

    private fun content(zip: ZipBytes): String = zip.text("content.xml") ?: throw FormatException("This doesn't look like an OpenDocument file (no content inside).")

    /** Automatic and named text styles (bold, italic…) and which list styles count. */
    private class Styles(xml: String) {
        val text = HashMap<String, TextStyle>()
        val numbered = HashSet<String>()
        /** Paragraph styles that stand on a heading style ("P1" whose parent is "Heading 1"): name → level. */
        val headings = HashMap<String, Int>()
        init {
            val x = MiniXml(xml)
            var style: String? = null; var list: String? = null
            var inBody = false
            while (!inBody) {
                val t = x.next()
                if (t == Type.EOF) break
                if (t != Type.START) continue
                when (x.name) {
                    "style" -> { style = x.attr("name"); headingOf(x.attr("parent-style-name"))?.let { h -> style?.let { headings[it] = h } } }
                    "text-properties" -> style?.let { n ->
                        val b = x.attr("font-weight").let { it == "bold" || (it?.toIntOrNull() ?: 0) >= 600 }
                        val i = x.attr("font-style").let { it == "italic" || it == "oblique" }
                        val u = x.attr("text-underline-style").let { it != null && it != "none" }
                        val s = x.attr("text-line-through-style").let { it != null && it != "none" }
                        if (b || i || u || s) text[n] = TextStyle(b, i, u, s)
                    }
                    "list-style" -> list = x.attr("name")
                    "list-level-style-number" -> if (x.attr("level") == "1") list?.let { numbered += it }
                    "body" -> inBody = true
                }
            }
        }
    }

    /** "Heading_20_2" → 2, "Title" → 1; null for a style that is no heading. */
    private fun headingOf(styleName: String?): Int? {
        val n = styleName?.lowercase()?.replace("_20_", "")?.replace(" ", "") ?: return null
        return when { n == "title" -> 1; n == "subtitle" -> 2; else -> Regex("^heading([1-9])$").find(n)?.groupValues?.get(1)?.toInt()?.coerceAtMost(6) }
    }

    private class Reader(val x: MiniXml, val zip: ZipBytes, val styles: Styles) {
        private var imageBytes = 0L
        var notes = false

        /** Blocks until the element open at [until] closes. [list]: the enclosing lists' counters (null entry = bullets). */
        fun blocks(until: Int, out: MutableList<Block>, lists: List<IntArray?> = emptyList()) {
            while (true) {
                val t = x.next()
                if (t == Type.EOF || (t == Type.END && x.depth < until)) return
                if (t != Type.START) continue
                when (x.name) {
                    "h" -> para(out, (x.attr("outline-level")?.toIntOrNull() ?: 1).coerceIn(1, 6), null, 0)
                    "p" -> para(out, x.attr("style-name")?.let { styles.headings[it] ?: headingOf(it) } ?: 0, null, 0)
                    "list" -> {
                        val numbered = x.attr("style-name")?.let { it in styles.numbered } ?: (lists.isNotEmpty() && lists.last() != null)
                        listItems(x.depth, out, lists + (if (numbered) IntArray(1) else null))
                    }
                    "table" -> out += table()
                    "tracked-changes", "forms", "sequence-decls", "annotation" -> x.skip()
                    "note" -> { notes = true; x.skip() }
                    else -> {}
                }
            }
        }

        private fun listItems(until: Int, out: MutableList<Block>, lists: List<IntArray?>) {
            while (true) {
                val t = x.next()
                if (t == Type.EOF || (t == Type.END && x.depth < until)) return
                if (t != Type.START) continue
                when (x.name) {
                    "list-item", "list-header" -> {
                        val counter = lists.last()
                        val marker = if (x.name == "list-header") null else if (counter == null) "•" else "${++counter[0]}."
                        val start = out.size
                        blocks(x.depth, out, lists)
                        // the item's first paragraph carries the marker; the rest of it is indented under it
                        var marked = false
                        for (i in start until out.size) {
                            val b = out[i] as? Block.Para ?: continue
                            if (b.marker != null || b.indent > 0) continue      // an inner list's own items
                            out[i] = if (!marked && marker != null) b.copy(marker = marker, indent = lists.size - 1) else b.copy(indent = lists.size)
                            marked = true
                        }
                    }
                    else -> x.skip()
                }
            }
        }

        private fun para(out: MutableList<Block>, heading: Int, marker: String?, indent: Int) {
            val depth = x.depth
            val spans = ArrayList<Span>()
            val after = ArrayList<Block>()
            val stack = ArrayList<Pair<Int, TextStyle?>>()      // open spans: depth → style
            var link: String? = null; var linkDepth = -1
            fun add(s: String) {
                if (s.isEmpty()) return
                var b = false; var i = false; var u = false; var k = false
                for ((_, st) in stack) if (st != null) { b = b || st.bold; i = i || st.italic; u = u || st.underline; k = k || st.strike }
                spans += Span(s, b, i, u, k, link = link)
            }
            while (true) {
                val t = x.next()
                if (t == Type.EOF || (t == Type.END && x.depth < depth)) break
                if (t == Type.TEXT) { add(x.text); continue }
                if (t == Type.END) {
                    while (stack.isNotEmpty() && x.depth < stack.last().first) stack.removeAt(stack.size - 1)
                    if (linkDepth >= 0 && x.depth < linkDepth) { link = null; linkDepth = -1 }
                    continue
                }
                when (x.name) {
                    "span" -> stack += x.depth to x.attr("style-name")?.let { styles.text[it] }
                    "s" -> add(" ".repeat((x.attr("c")?.toIntOrNull() ?: 1).coerceIn(1, 1000)))
                    "tab" -> add("\t")
                    "line-break" -> add("\n")
                    "a" -> { link = x.attr("href"); linkDepth = x.depth }
                    "image" -> image(x.attr("href"), after)
                    "text-box" -> blocks(x.depth, after)
                    "note" -> { notes = true; x.skip() }
                    "annotation", "tracked-changes", "object", "plugin" -> x.skip()
                    else -> {}
                }
            }
            val tidy = tidySpans(spans)
            if (tidy.isNotEmpty() || after.isEmpty()) out += Block.Para(tidy, heading, marker, indent)
            out += after
        }

        private fun image(href: String?, out: MutableList<Block>) {
            val path = href?.removePrefix("./") ?: return
            val name = path.substringAfterLast('/')
            val showable = name.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "gif", "bmp", "webp")
            val bytes = if (!showable || imageBytes > 64L * 1024 * 1024) null else runCatching { zip.read(path, 16 * 1024 * 1024) }.getOrNull()?.also { imageBytes += it.size }
            out += Block.Image(name, bytes)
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
                    "table-row" -> { row = ArrayList(); rows += row }
                    "table-cell", "covered-table-cell" -> {
                        val cell = ArrayList<Block>()
                        blocks(x.depth, cell)
                        (row ?: ArrayList<String>().also { row = it; rows += it }) += cell.filterIsInstance<Block.Para>().joinToString("\n") { (it.marker?.let { m -> "$m " } ?: "") + it.text }
                    }
                    else -> {}
                }
            }
            val w = rows.maxOfOrNull { it.size } ?: 0
            return Block.Table(rows.map { if (it.size < w) it + List(w - it.size) { "" } else it })
        }
    }

    private fun title(zip: ZipBytes): String? = zip.text("meta.xml")?.let(MiniXml::tree)?.find("title")?.firstOrNull()?.deepText()?.trim()?.takeIf { it.isNotEmpty() }

    /** .odt */
    fun readText(bytes: ByteArray): RichDoc {
        val zip = ZipBytes(bytes)
        val xml = content(zip)
        val x = MiniXml(xml)
        val r = Reader(x, zip, Styles(xml))
        val out = ArrayList<Block>()
        while (true) { val t = x.next(); if (t == Type.EOF) break; if (t == Type.START && x.name == "text" && x.qname.startsWith("office:")) { r.blocks(x.depth, out); break } }
        if (out.isEmpty() && !xml.contains("office:text")) throw FormatException("This OpenDocument file isn't a text document.")
        return RichDoc(out, title(zip), listOfNotNull("Footnotes aren't shown.".takeIf { r.notes }, "Headers and footers aren't shown."))
    }

    /** .odp: one section per slide. */
    fun readSlides(bytes: ByteArray): RichDoc {
        val zip = ZipBytes(bytes)
        val xml = content(zip)
        val x = MiniXml(xml)
        val r = Reader(x, zip, Styles(xml))
        val slides = ArrayList<DocSection>()
        while (true) {
            val t = x.next()
            if (t == Type.EOF) break
            if (t == Type.START && x.name == "page" && x.qname.startsWith("draw:")) {
                val blocks = ArrayList<Block>()
                r.blocks(x.depth, blocks)
                slides += DocSection("Slide ${slides.size + 1}", blocks)
            }
        }
        if (slides.isEmpty()) throw FormatException("This OpenDocument file has no slides.")
        return RichDoc(slides, title(zip), listOf("Slides are shown as their text and pictures, not their layout."))
    }

    /** .ods: every sheet as a table. */
    fun readSheets(bytes: ByteArray, maxRows: Int = Xlsx.MAX_ROWS): List<Sheet> {
        val zip = ZipBytes(bytes)
        val x = MiniXml(content(zip))
        val sheets = ArrayList<Sheet>()
        while (true) {
            val t = x.next()
            if (t == Type.EOF) break
            if (t != Type.START || x.name != "table" || !x.qname.startsWith("table:")) continue
            val name = x.attr("name") ?: "Sheet ${sheets.size + 1}"
            val depth = x.depth
            val rows = ArrayList<List<String>>()
            var truncated = false
            var row: ArrayList<String>? = null; var rowRepeat = 1
            fun endRow() {
                val r = row ?: return
                row = null
                while (r.isNotEmpty() && r.last().isEmpty()) r.removeAt(r.size - 1)
                // a run of repeated rows: real ones are kept (bounded); empty filler to the sheet's end is not a million rows
                val times = if (r.isEmpty()) minOf(rowRepeat, 50) else minOf(rowRepeat, 1000)
                repeat(times) { if (rows.size < maxRows) rows += r else truncated = true }
            }
            while (true) {
                val u = x.next()
                if (u == Type.EOF || (u == Type.END && x.depth < depth)) break
                if (u == Type.END && x.name == "table-row") { endRow(); continue }
                if (u != Type.START) continue
                when (x.name) {
                    "table-row" -> { endRow(); row = ArrayList(); rowRepeat = x.attr("number-rows-repeated")?.toIntOrNull() ?: 1 }
                    "table-cell", "covered-table-cell" -> {
                        val repeat = (x.attr("number-columns-repeated")?.toIntOrNull() ?: 1)
                        val cd = x.depth
                        val sb = StringBuilder()
                        var paras = 0
                        while (true) {
                            val v = x.next()
                            if (v == Type.EOF || (v == Type.END && x.depth < cd)) break
                            if (v == Type.TEXT) sb.append(x.text)
                            else if (v == Type.START) when (x.name) {
                                "p" -> { if (paras++ > 0) sb.append('\n') }
                                "s" -> sb.append(" ".repeat((x.attr("c")?.toIntOrNull() ?: 1).coerceIn(1, 1000)))
                                "tab" -> sb.append('\t')
                                "line-break" -> sb.append('\n')
                                "annotation" -> x.skip()
                            }
                        }
                        val text = sb.toString()
                        val r = row ?: ArrayList<String>().also { row = it }
                        val times = if (text.isEmpty()) minOf(repeat, 256) else minOf(repeat, Xlsx.MAX_COLS)
                        repeat(times) { if (r.size < Xlsx.MAX_COLS) r += text }
                    }
                    "table" -> x.skip()      // a sub-table: not part of this sheet's grid
                    else -> {}
                }
            }
            endRow()
            sheets += Sheet(name, rows, truncated)
        }
        if (sheets.isEmpty()) throw FormatException("This OpenDocument file has no sheets.")
        return sheets
    }
}

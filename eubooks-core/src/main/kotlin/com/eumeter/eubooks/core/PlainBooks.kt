package com.eumeter.eubooks.core

import com.eumeter.eubooks.core.EpubWriter.Companion.esc
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.io.File
import java.util.zip.ZipFile

/**
 * THE BOOKS THAT ARE WORDS WITH A LITTLE FORM: text, Markdown, a web page,
 * FB2, Word, OpenDocument, RTF, and a comic's pictures (docs/EUBOOKS.md §6).
 * Each is read for what a reader needs (chapters, headings, emphasis, notes,
 * pictures, who wrote it) and written as an EPUB of our own.
 */
internal object PlainBooks {
    private const val BIG = 64L * 1024 * 1024

    // ── one stream of blocks → chapters ─────────────────────────────────────

    /**
     * Blocks in reading order, cut into chapters at the headings that matter.
     * A heading of the cutting level starts a chapter; deeper ones are in the
     * contents under it.
     */
    class Flow(private val w: EpubWriter) {
        private class B(val html: String, val level: Int, val title: String)
        private val blocks = ArrayList<B>()
        fun add(html: String) { blocks += B(html, 0, "") }
        fun heading(level: Int, html: String, title: String) { val l = level.coerceIn(1, 6); blocks += B(html, l, title.replace(Regex("\\s+"), " ").trim()) }
        val size get() = blocks.size

        /** [links]: ids in the blocks' html that other blocks point at as "#id"; made whole ("part3.xhtml#id") here. */
        fun write(cut: Int? = null) {
            val levels = blocks.filter { it.level > 0 && it.title.isNotEmpty() }.groupingBy { it.level }.eachCount()
            val top = levels.keys.minOrNull()
            // a lone heading above the others is the book's name, not its only chapter
            val at = cut ?: levels.keys.sorted().firstOrNull { (levels[it] ?: 0) >= 2 } ?: top ?: 0
            val parts = ArrayList<ArrayList<B>>()
            for (b in blocks) {
                val starts = b.level in 1..at && !(parts.isNotEmpty() && parts.last().all { it.level in 1 until b.level })
                if (parts.isEmpty() || starts) parts += ArrayList<B>()
                parts.last() += b
            }
            val where = HashMap<String, String>()
            val ids = Regex("""\bid="([^"]+)"""")
            parts.forEachIndexed { i, p -> for (b in p) for (m in ids.findAll(b.html)) where.putIfAbsent(m.groupValues[1], "part${i + 1}.xhtml") }
            var n = 0
            parts.forEachIndexed { i, p ->
                val path = "part${i + 1}.xhtml"
                w.part(path, p.joinToString("") { b ->
                    val html = Regex("""href="#([^"]+)"""").replace(b.html) { m -> where[m.groupValues[1]]?.let { """href="$it#${m.groupValues[1]}"""" } ?: m.value }
                    if (b.level == 0) html else {
                        val id = "h${++n}"
                        if (b.title.isNotEmpty()) w.contents += EpubWriter.Entry(b.title, "$path#$id", (b.level - (top ?: 1)).coerceAtLeast(0))
                        "<h${b.level} id=\"$id\">$html</h${b.level}>"
                    }
                })
            }
        }
    }

    // ── text ────────────────────────────────────────────────────────────────

    /** UTF-8 or UTF-16 where the bytes say so, else the Windows page the letters look like. */
    fun decode(b: ByteArray): String {
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
        runCatching { return Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(b)).toString().removePrefix("\uFEFF") }
        val high = b.count { it < 0 }; val letters = b.count { it < 0 || it.toInt().toChar().isLetter() }.coerceAtLeast(1)
        return String(b, charset(if (high.toDouble() / letters > 0.5) "windows-1251" else "windows-1252"))
    }

    private val CHAPTER = Regex("""^(chapter|book|part|canto|act|letter|prologue|epilogue|preface|foreword|introduction|afterword|appendix|kapitel|teil|buch|vorwort|prolog|epilog|chapitre|livre|partie|préface|avant-propos|capítulo|parte|prólogo|capitolo|prologo|hoofdstuk|глава|часть|пролог|эпилог)\b.{0,70}$""", RegexOption.IGNORE_CASE)
    private val CJK_CHAPTER = Regex("""^\s*第[0-9〇一二三四五六七八九十百千０-９]+[章回部話编編節节].{0,40}$""")
    private val ROMAN = Regex("""^[IVXLC]{1,7}\.?$""")

    fun txt(bytes: ByteArray, name: String, w: EpubWriter) {
        var text = decode(bytes).replace("\r\n", "\n").replace('\r', '\n').replace('\u000C', '\n')
        val head = text.lineSequence().take(60).toList()
        fun field(k: String) = head.firstOrNull { it.startsWith("$k:", true) }?.substringAfter(':')?.trim()
        val gutenberg = text.contains("*** START OF", true)
        w.title = (if (gutenberg) field("Title") else null) ?: name
        (if (gutenberg) field("Author") else null)?.let { w.authors = listOf(it) }
        if (gutenberg) {
            // the licence before and after the book is not the book
            val a = Regex("""(?im)^\*\*\* ?START OF.*$""").find(text)?.range?.last?.plus(1) ?: 0
            val z = Regex("""(?im)^\*\*\* ?END OF.*$""").find(text, a)?.range?.first ?: text.length
            text = text.substring(a, z)
        }
        val lines = text.split('\n').map { it.trimEnd() }
        val full = lines.filter { it.isNotBlank() }
        // lines broken by hand at a width: most paragraphs' lines end near one length
        val wrapped = full.size >= 5 && full.count { it.length in 45..90 } > full.size * 0.45 && full.count { it.length > 120 } < full.size * 0.05
        val groups = ArrayList<List<String>>()
        if (wrapped) {
            var g = ArrayList<String>()
            for (l in lines) {
                if (l.isBlank()) { if (g.isNotEmpty()) groups += g; g = ArrayList() }
                else { if (g.isNotEmpty() && Regex("^(\t| {2,})\\S").containsMatchIn(l) && !Regex("^(\t| {2,})\\S").containsMatchIn(g.last())) { groups += g; g = ArrayList() }; g += l }
            }
            if (g.isNotEmpty()) groups += g
        } else for (l in full) groups += listOf(l)
        val flow = Flow(w)
        for (g in groups) {
            val one = g.joinToString(" ") { it.trim() }
            val short = g.size <= 2 && one.length <= 80
            val isHead = short && (CHAPTER.matches(one) && !one.endsWith(',') && !(one.endsWith('.') && one.length > 45) || CJK_CHAPTER.matches(one) || ROMAN.matches(one) && wrapped ||
                wrapped && one.length >= 4 && one.any { it.isLetter() } && one == one.uppercase() && one != one.lowercase() && one.length <= 60)
            when {
                isHead -> flow.heading(2, inline(one), one)
                Regex("""^[\s*\-_=~#·•]{3,}$""").matches(one) -> flow.add("<hr/>")
                // verse and tables keep their lines
                wrapped && g.size >= 2 && g.dropLast(1).all { it.trim().length < 45 } -> flow.add("<p>" + g.joinToString("<br/>") { inline(it.trim()) } + "</p>")
                else -> flow.add("<p>${inline(one)}</p>")
            }
        }
        flow.write()
    }

    private fun inline(s: String) = Regex("""(?<![\w_])_([^_\n]{1,200}?)_(?![\w_])""").replace(esc(s)) { "<em>${it.groupValues[1]}</em>" }

    // ── Markdown ────────────────────────────────────────────────────────────

    fun markdown(bytes: ByteArray, name: String, w: EpubWriter) {
        val lines = decode(bytes).replace("\r\n", "\n").replace('\t', ' ').split('\n').toMutableList()
        w.title = name
        if (lines.firstOrNull()?.trim() == "---") {
            val end = lines.drop(1).indexOfFirst { it.trim() == "---" || it.trim() == "..." }
            if (end >= 0) {
                for (l in lines.subList(1, end + 1)) { val v = l.substringAfter(':', "").trim().trim('"', '\''); if (l.startsWith("title:") && v.isNotEmpty()) w.title = v; if (l.startsWith("author:") && v.isNotEmpty()) w.authors = listOf(v) }
                repeat(end + 2) { lines.removeAt(0) }
            }
        }
        val flow = Flow(w)
        var i = 0
        fun blockStart(l: String) = l.isBlank() || Regex("""^ {0,3}(#{1,6} |>|```|~~~|[-*+] |\d{1,9}[.)] )""").containsMatchIn(l) || Regex("""^ {0,3}([-*_])( *\1){2,} *$""").matches(l)
        fun blocks(src: List<String>): String {             // what stands inside a quote or an item
            val out = StringBuilder()
            val paras = ArrayList<ArrayList<String>>(); paras += ArrayList<String>()
            for (l in src) if (l.isBlank()) paras += ArrayList<String>() else paras.last() += l
            for (p in paras) if (p.isNotEmpty()) out.append("<p>").append(span(p.joinToString(" ") { it.trim() })).append("</p>")
            return out.toString()
        }
        while (i < lines.size) {
            val l = lines[i]
            val h = Regex("""^ {0,3}(#{1,6}) +(.*?) *#* *$""").find(l)
            when {
                l.isBlank() -> i++
                h != null -> { val t = h.groupValues[2]; flow.heading(h.groupValues[1].length, span(t), Jsoup.parse(span(t)).text()); i++ }
                i + 1 < lines.size && Regex("""^ {0,3}(=+|-{2,}) *$""").matches(lines[i + 1]) && !blockStart(l) -> { flow.heading(if ('=' in lines[i + 1]) 1 else 2, span(l.trim()), Jsoup.parse(span(l.trim())).text()); i += 2 }
                Regex("""^ {0,3}([-*_])( *\1){2,} *$""").matches(l) -> { flow.add("<hr/>"); i++ }
                l.trimStart().startsWith("```") || l.trimStart().startsWith("~~~") -> {
                    val f = l.trimStart().take(3); val b = StringBuilder(); i++
                    while (i < lines.size && !lines[i].trimStart().startsWith(f)) b.append(lines[i++]).append('\n')
                    i++; flow.add("<pre>${esc(b.toString().trimEnd())}</pre>")
                }
                l.trimStart().startsWith(">") -> {
                    val q = ArrayList<String>()
                    while (i < lines.size && lines[i].isNotBlank()) q += lines[i++].trimStart().removePrefix(">").removePrefix(" ")
                    flow.add("<blockquote>${blocks(q)}</blockquote>")
                }
                Regex("""^ *([-*+]|\d{1,9}[.)]) """).containsMatchIn(l) -> {
                    val out = StringBuilder(); val kinds = ArrayList<Pair<Int, String>>()
                    while (i < lines.size) {
                        val m = Regex("""^( *)([-*+]|\d{1,9}[.)]) +(.*)$""").find(lines[i]) ?: break
                        val dent = m.groupValues[1].length; val kind = if (m.groupValues[2][0].isDigit()) "ol" else "ul"
                        while (kinds.isNotEmpty() && dent < kinds.last().first) out.append("</li></${kinds.removeAt(kinds.size - 1).second}>")
                        if (kinds.isEmpty() || dent > kinds.last().first) { kinds += dent to kind; out.append("<$kind>") } else out.append("</li>")
                        val words = StringBuilder(m.groupValues[3]); i++
                        while (i < lines.size && !blockStart(lines[i]) && !Regex("""^ *([-*+]|\d{1,9}[.)]) """).containsMatchIn(lines[i])) words.append(' ').append(lines[i++].trim())
                        out.append("<li>").append(span(words.toString()))
                        if (i + 1 < lines.size && lines[i].isBlank() && Regex("""^ *([-*+]|\d{1,9}[.)]) """).containsMatchIn(lines[i + 1])) i++
                    }
                    while (kinds.isNotEmpty()) out.append("</li></${kinds.removeAt(kinds.size - 1).second}>")
                    flow.add(out.toString())
                }
                else -> {
                    val p = StringBuilder()
                    while (i < lines.size && !blockStart(lines[i]) && !(p.isNotEmpty() && i + 1 < lines.size && Regex("""^ {0,3}=+ *$""").matches(lines[i + 1]))) {
                        val hard = lines[i].endsWith("  ") || lines[i].endsWith("\\")
                        p.append(span(lines[i++].trim().removeSuffix("\\"))).append(if (hard) "<br/>" else " ")
                    }
                    if (p.isEmpty()) { p.append(span(lines[i++])) }
                    flow.add("<p>${p.toString().trim()}</p>")
                }
            }
        }
        flow.write()
    }

    private fun span(s: String): String {
        val code = ArrayList<String>()
        var t = Regex("(`+)(.+?)\\1").replace(s) { code += it.groupValues[2]; "\u0001${code.size - 1}\u0001" }
        t = esc(t.replace("\u0001", "\uE000"))
        t = Regex("""!\[([^\]]*)]\([^)]*\)""").replace(t) { it.groupValues[1] }
        t = Regex("""\[([^\]]+)]\(([^)\s]+)[^)]*\)""").replace(t) { m -> if (Regex("^(https?://|mailto:)").containsMatchIn(m.groupValues[2])) """<a href="${m.groupValues[2]}">${m.groupValues[1]}</a>""" else m.groupValues[1] }
        t = Regex("""(\*\*|__)(?=\S)(.+?)(?<=\S)\1""").replace(t) { "<b>${it.groupValues[2]}</b>" }
        t = Regex("""(?<![\w*])\*(?=\S)(.+?)(?<=\S)\*(?!\*)|(?<!\w)_(?=\S)(.+?)(?<=\S)_(?!\w)""").replace(t) { "<i>${it.groupValues[1]}${it.groupValues[2]}</i>" }
        t = Regex("~~(.+?)~~").replace(t) { "<s>${it.groupValues[1]}</s>" }
        t = Regex("""\\([\\`*_{}\[\]()#+\-.!>])""").replace(t) { it.groupValues[1] }
        return Regex("\uE000(\\d+)\uE000").replace(t) { "<code>${esc(code[it.groupValues[1].toInt()])}</code>" }
    }

    // ── a web page ──────────────────────────────────────────────────────────

    fun html(bytes: ByteArray, name: String, w: EpubWriter) {
        val d = Jsoup.parse(Epub.decode(bytes))
        w.title = d.title().trim().ifEmpty { name }
        d.select("meta[name=author]").attr("content").trim().takeIf { it.isNotEmpty() }?.let { w.authors = listOf(it) }
        w.language = d.select("html").attr("lang")
        pictures(d, w); d.select("img").forEach { if (!it.attr("src").startsWith("img/")) it.remove() }
        d.select("nav, header > ul, footer > ul").remove()
        val flow = Flow(w)
        fun put(e: Element) {
            for (n in e.childNodes()) when {
                n is TextNode -> if (n.text().isNotBlank()) flow.add("<p>${esc(n.text())}</p>")
                n !is Element -> {}
                n.tagName().matches(Regex("h[1-6]")) -> flow.heading(n.tagName()[1] - '0', n.html(), n.text())
                n.tagName() in setOf("div", "section", "article", "main", "body", "header", "footer", "center") && n.select("h1,h2,h3,h4,h5,h6,p,div,section").isNotEmpty() -> { if (n.id().isNotEmpty()) flow.add("<span id=\"${esc(n.id())}\"></span>"); put(n) }
                else -> flow.add(n.outerHtml())
            }
        }
        d.select("script, style, noscript, iframe, object, embed, form").remove()
        d.outputSettings().syntax(Document.OutputSettings.Syntax.xml).escapeMode(org.jsoup.nodes.Entities.EscapeMode.xhtml).prettyPrint(false)
        put(d.body()); flow.write()
    }


    /** Pictures written into the page itself (data:). A picture that lives elsewhere is not fetched. */
    private fun pictures(d: Document, w: EpubWriter) {
        var n = 0
        for (i in d.select("img[src^=data:]")) {
            val b = runCatching { java.util.Base64.getMimeDecoder().decode(i.attr("src").substringAfter("base64,")) }.getOrNull()
            val ext = b?.let { EpubWriter.extOf(it) }
            if (ext == null) i.remove() else i.attr("src", w.file("img/d${++n}.$ext", b))
        }
    }

    // ── FB2 ─────────────────────────────────────────────────────────────────

    fun fb2(bytes: ByteArray, name: String, w: EpubWriter) {
        val d = Html.xml(Epub.decode(bytes))
        val info = d.selectFirst("title-info")
        w.title = info?.selectFirst("book-title")?.text()?.trim().orEmpty().ifEmpty { name }
        w.authors = info?.children().orEmpty().filter { it.tagName() == "author" }.map { a ->
            listOf("first-name", "middle-name", "last-name").mapNotNull { a.selectFirst(it)?.text()?.trim()?.ifEmpty { null } }.joinToString(" ").ifEmpty { a.selectFirst("nickname")?.text().orEmpty() }
        }.filter { it.isNotBlank() }
        w.language = info?.selectFirst("lang")?.text()?.trim().orEmpty()
        val pics = HashMap<String, String>()
        for (b in d.select("binary")) {
            val raw = runCatching { java.util.Base64.getMimeDecoder().decode(b.wholeText()) }.getOrNull() ?: continue
            val ext = EpubWriter.extOf(raw) ?: continue
            pics[b.id()] = w.file("img/b${pics.size + 1}.$ext", raw)
        }
        fun href(e: Element) = e.attributes().firstOrNull { it.key.substringAfter(':') == "href" }?.value.orEmpty()
        w.cover = info?.selectFirst("coverpage image")?.let { pics[href(it).removePrefix("#")] }
        fun image(e: Element) = pics[href(e).removePrefix("#")]?.let { """<img src="$it" alt="${esc(e.attr("alt"))}"/>""" }.orEmpty()
        fun id(e: Element) = if (e.id().isEmpty()) "" else """ id="${esc(e.id())}""""
        fun words(n: Node): String = when (n) {
            is TextNode -> esc(n.wholeText)
            is Element -> {
                val inner = n.childNodes().joinToString("") { words(it) }
                when (n.tagName()) {
                    "strong" -> "<b>$inner</b>"; "emphasis" -> "<i>$inner</i>"; "strikethrough" -> "<s>$inner</s>"; "code" -> "<code>$inner</code>"
                    "sup", "sub" -> "<${n.tagName()}>$inner</${n.tagName()}>"
                    "a" -> { val h = href(n); if (n.attr("type") == "note") """<a href="${esc(h)}"><sup>$inner</sup></a>""" else """<a href="${esc(h)}">$inner</a>""" }
                    "image" -> image(n)
                    else -> inner
                }
            }
            else -> ""
        }
        val flow = Flow(w)
        fun block(e: Element, depth: Int) {
            when (e.tagName()) {
                "title" -> { val t = e.children().filter { it.tagName() == "p" }; flow.heading(depth, t.joinToString("<br/>") { words(it) }, t.joinToString(". ") { it.text().trim().trimEnd('.') }) }
                "section" -> { if (e.id().isNotEmpty()) flow.add("<span${id(e)}></span>"); e.children().forEach { block(it, depth + 1) } }
                "subtitle" -> flow.add("<p${id(e)} style=\"text-align:center\"><b>${words(e)}</b></p>")
                "p" -> flow.add("<p${id(e)}>${words(e)}</p>")
                "empty-line" -> flow.add("<hr/>")
                "image" -> flow.add(image(e))
                "epigraph", "cite", "annotation" -> flow.add("<blockquote${id(e)}>" + e.children().joinToString("") { c ->
                    when (c.tagName()) { "poem" -> c.select("stanza").joinToString("") { s -> "<p>" + s.select("v").joinToString("<br/>") { words(it) } + "</p>" }; else -> "<p>${words(c)}</p>" } } + "</blockquote>")
                "poem" -> { e.children().forEach { c -> when (c.tagName()) { "stanza" -> flow.add("<p>" + c.select("v").joinToString("<br/>") { words(it) } + "</p>"); "title" -> flow.add("<p><b>${words(c)}</b></p>"); else -> flow.add("<p><i>${words(c)}</i></p>") } } }
                "table" -> flow.add("<table>" + e.select("tr").joinToString("") { r -> "<tr>" + r.children().joinToString("") { "<td>${words(it)}</td>" } + "</tr>" } + "</table>")
                else -> if (e.text().isNotBlank()) flow.add("<p>${words(e)}</p>")
            }
        }
        for ((i, b) in d.select("FictionBook > body").withIndex()) {
            if (i > 0) flow.heading(1, esc(b.selectFirst("title")?.text() ?: "Notes"), b.selectFirst("title")?.text() ?: "Notes")
            // in the book's own body its name stands above the chapters; in the notes' body each note is a section
            for (c in b.children()) if (i > 0 && c.tagName() == "title") continue else if (i > 0 && c.tagName() == "section") {
                flow.add("<p${id(c)}><b>${esc(c.selectFirst("title")?.text().orEmpty())}</b></p>"); c.children().filter { it.tagName() != "title" }.forEach { block(it, 6) }
            } else block(c, 1)
        }
        flow.write(cut = if (d.select("FictionBook > body").firstOrNull()?.children().orEmpty().count { it.tagName() == "section" } >= 2) 2 else null)
    }

    // ── zip-kept documents ──────────────────────────────────────────────────

    private fun ZipFile.read(name: String): ByteArray? {
        val e = getEntry(name) ?: return null
        if (e.size > BIG) throw BookException("A file inside this book is too large to open.")
        return getInputStream(e).use { i -> val o = java.io.ByteArrayOutputStream(); val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; o.write(b, 0, n); if (o.size() > BIG) throw BookException("A file inside this book is too large to open.") }; o.toByteArray() }
    }
    private fun ZipFile.xml(name: String) = read(name)?.let { Html.xml(Epub.decode(it)) }

    fun docx(file: File, name: String, w: EpubWriter) = ZipFile(file).use { z ->
        val doc = z.xml("word/document.xml") ?: throw BookException("This Word file has no text in it that could be read.")
        val core = z.xml("docProps/core.xml")
        w.title = core?.getElementsByTag("dc:title")?.text()?.trim().orEmpty().ifEmpty { name }
        core?.getElementsByTag("dc:creator")?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let { w.authors = listOf(it) }
        val rels = z.xml("word/_rels/document.xml.rels")?.getElementsByTag("Relationship").orEmpty().associate { it.attr("Id") to it.attr("Target") }
        // a style's level: its own, or the one it stands on
        val styles = z.xml("word/styles.xml")?.getElementsByTag("w:style").orEmpty().associateBy { it.attr("w:styleId") }
        fun level(id: String, deep: Int = 0): Int {
            val s = styles[id] ?: return Regex("(?i)^heading ?([1-6])$").find(id)?.groupValues?.get(1)?.toInt() ?: 0
            val n = s.getElementsByTag("w:name").attr("w:val")
            if (n.equals("Title", true)) return 1
            Regex("(?i)^heading ([1-6])$").find(n)?.let { return it.groupValues[1].toInt() }
            s.getElementsByTag("w:outlineLvl").firstOrNull()?.attr("w:val")?.toIntOrNull()?.takeIf { it in 0..5 }?.let { return it + 1 }
            return s.getElementsByTag("w:basedOn").attr("w:val").takeIf { it.isNotEmpty() && deep < 8 }?.let { level(it, deep + 1) } ?: 0
        }
        val numbered = HashMap<String, Boolean>()
        z.xml("word/numbering.xml")?.let { nx ->
            val kinds = nx.getElementsByTag("w:abstractNum").associate { it.attr("w:abstractNumId") to (it.getElementsByTag("w:numFmt").firstOrNull()?.attr("w:val") != "bullet") }
            nx.getElementsByTag("w:num").forEach { n -> numbered[n.attr("w:numId")] = kinds[n.getElementsByTag("w:abstractNumId").attr("w:val")] ?: false }
        }
        var pic = 0; val kept = HashMap<String, String?>()
        fun picture(rel: String): String? = kept.getOrPut(rel) { rels[rel]?.let { t -> z.read("word/" + t.removePrefix("/word/"))?.let { b -> EpubWriter.extOf(b)?.let { w.file("img/w${++pic}.$it", b) } } } }
        val notes = ArrayList<Pair<String, String>>()         // kind+id → in order met
        fun on(r: Element?, tag: String) = r?.children()?.firstOrNull { it.tagName() == tag }?.let { it.attr("w:val") !in setOf("0", "false", "none") } ?: false
        fun words(e: Element): String = e.children().joinToString("") { c ->
            when (c.tagName()) {
                "w:r" -> {
                    val pr = c.children().firstOrNull { it.tagName() == "w:rPr" }
                    var t = c.children().joinToString("") { x ->
                        when (x.tagName()) {
                            "w:t" -> esc(x.wholeText()); "w:tab" -> " "; "w:br", "w:cr" -> if (x.attr("w:type") == "page") "" else "<br/>"; "w:noBreakHyphen" -> "\u2011"
                            "w:drawing", "w:pict", "w:object" -> x.allElements.firstNotNullOfOrNull { b -> b.attr("r:embed").ifEmpty { if (b.tagName() == "v:imagedata") b.attr("r:id") else "" }.ifEmpty { null } }?.let { picture(it) }?.let { """<img src="$it"/>""" }.orEmpty()
                            "mc:AlternateContent" -> x.getElementsByTag("a:blip").firstOrNull()?.attr("r:embed")?.let { picture(it) }?.let { """<img src="$it"/>""" }.orEmpty()
                            "w:footnoteReference", "w:endnoteReference" -> { val k = (if (x.tagName()[2] == 'f') "f" else "e") + x.attr("w:id"); notes += k to ""; val n = notes.size; """<a id="back$n" href="#note$n"><sup>$n</sup></a>""" }
                            else -> ""
                        }
                    }
                    if (t.isNotEmpty() && pr != null) {
                        if (on(pr, "w:vanish")) t = ""
                        if (on(pr, "w:b")) t = "<b>$t</b>"; if (on(pr, "w:i")) t = "<i>$t</i>"; if (on(pr, "w:u")) t = "<u>$t</u>"; if (on(pr, "w:strike")) t = "<s>$t</s>"
                        when (pr.children().firstOrNull { it.tagName() == "w:vertAlign" }?.attr("w:val")) { "superscript" -> t = "<sup>$t</sup>"; "subscript" -> t = "<sub>$t</sub>" }
                    }
                    t
                }
                "w:hyperlink" -> { val h = rels[c.attr("r:id")] ?: c.attr("w:anchor").takeIf { it.isNotEmpty() }?.let { "#$it" }; if (h == null) words(c) else """<a href="${esc(h)}">${words(c)}</a>""" }
                "w:bookmarkStart" -> c.attr("w:name").takeIf { it.isNotEmpty() && it != "_GoBack" }?.let { """<span id="${esc(it)}"></span>""" }.orEmpty()
                "w:ins", "w:smartTag", "w:sdt", "w:sdtContent", "w:fldSimple" -> words(c)
                else -> ""
            }
        }
        val flow = Flow(w)
        var list = ""
        val counts = HashMap<String, Int>()
        fun block(e: Element) {
            when (e.tagName()) {
                "w:p" -> {
                    val pr = e.children().firstOrNull { it.tagName() == "w:pPr" }
                    val style = pr?.getElementsByTag("w:pStyle")?.attr("w:val").orEmpty()
                    val html = words(e).trim()
                    if (Regex("(?i)^toc ?[0-9]").containsMatchIn(styles[style]?.getElementsByTag("w:name")?.attr("w:val") ?: style)) return
                    if (html.isEmpty()) return
                    val lv = pr?.getElementsByTag("w:outlineLvl")?.firstOrNull()?.attr("w:val")?.toIntOrNull()?.takeIf { it in 0..5 }?.plus(1) ?: level(style)
                    val num = pr?.children()?.firstOrNull { it.tagName() == "w:numPr" }
                    when {
                        lv > 0 && Jsoup.parse(html).text().isNotBlank() -> {
                            val t = Jsoup.parse(html).text()
                            if (w.title == name && styles[style]?.getElementsByTag("w:name")?.attr("w:val").equals("Title", true)) w.title = t
                            flow.heading(lv, html, t)
                        }
                        num != null -> {
                            val id = num.getElementsByTag("w:numId").attr("w:val"); val dent = num.getElementsByTag("w:ilvl").attr("w:val").toIntOrNull() ?: 0
                            val k = "$id/$dent"; counts.keys.removeAll { it.startsWith("$id/") && it.substringAfter('/').toInt() > dent }
                            val n = (counts[k] ?: 0) + 1; counts[k] = n
                            val tag = if (numbered[id] == true) "ol" else "ul"
                            flow.add("<$tag>".repeat(dent) + """<$tag${if (tag == "ol") " start=\"$n\"" else ""}><li>$html</li></$tag>""" + "</$tag>".repeat(dent))
                        }
                        else -> flow.add("<p${if (pr?.getElementsByTag("w:jc")?.attr("w:val") == "center") " style=\"text-align:center\"" else ""}>$html</p>")
                    }
                }
                "w:tbl" -> flow.add("<table>" + e.children().filter { it.tagName() == "w:tr" }.joinToString("") { r -> "<tr>" + r.children().filter { it.tagName() == "w:tc" }.joinToString("") { c -> "<td>" + c.getElementsByTag("w:p").joinToString(" ") { words(it) } + "</td>" } + "</tr>" } + "</table>")
                "w:sdt", "w:sdtContent", "w:customXml", "w:ins" -> e.children().forEach { block(it) }
            }
        }
        doc.getElementsByTag("w:body").firstOrNull()?.children()?.forEach { block(it) }
        if (notes.isNotEmpty()) {
            val fn = z.xml("word/footnotes.xml"); val en = z.xml("word/endnotes.xml")
            flow.heading(1, "Notes", "Notes")
            var i = 0
            while (i < notes.size && i < 20_000) {
                val k = notes[i].first
                val e = (if (k[0] == 'f') fn?.getElementsByTag("w:footnote") else en?.getElementsByTag("w:endnote"))?.firstOrNull { it.attr("w:id") == k.drop(1) }
                flow.add("""<p id="note${i + 1}"><a href="#back${i + 1}">${i + 1}.</a> """ + e?.getElementsByTag("w:p").orEmpty().joinToString(" ") { words(it).trim() } + "</p>"); i++
            }
        }
        flow.write()
    }

    fun odt(file: File, name: String, w: EpubWriter) = ZipFile(file).use { z ->
        val doc = z.xml("content.xml") ?: throw BookException("This document has no text in it that could be read.")
        val meta = z.xml("meta.xml")
        w.title = meta?.getElementsByTag("dc:title")?.text()?.trim().orEmpty().ifEmpty { name }
        (meta?.getElementsByTag("meta:initial-creator")?.text()?.trim()?.ifEmpty { null } ?: meta?.getElementsByTag("dc:creator")?.text()?.trim())?.takeIf { it.isNotEmpty() }?.let { w.authors = listOf(it) }
        w.language = meta?.getElementsByTag("dc:language")?.text().orEmpty()
        val styles = (doc.getElementsByTag("style:style") + z.xml("styles.xml")?.getElementsByTag("style:style").orEmpty()).associateBy { it.attr("style:name") }
        fun prop(style: String, key: String): String { var s = styles[style]; repeat(6) { val v = s?.children()?.firstNotNullOfOrNull { it.attr(key).ifEmpty { null } }; if (v != null) return v; s = styles[s?.attr("style:parent-style-name") ?: return ""] }; return "" }
        var pic = 0; var n = 0; val notes = ArrayList<String>()
        fun words(e: Node): String = when (e) {
            is TextNode -> esc(e.wholeText)
            is Element -> when (e.tagName()) {
                "text:s" -> " ".repeat((e.attr("text:c").toIntOrNull() ?: 1).coerceAtMost(40)); "text:tab" -> " "; "text:line-break" -> "<br/>"
                "text:span" -> {
                    var t = e.childNodes().joinToString("") { words(it) }; val s = e.attr("text:style-name")
                    if (prop(s, "fo:font-weight") == "bold") t = "<b>$t</b>"; if (prop(s, "fo:font-style") == "italic") t = "<i>$t</i>"
                    val p = prop(s, "style:text-position"); if (p.startsWith("super")) t = "<sup>$t</sup>" else if (p.startsWith("sub")) t = "<sub>$t</sub>"
                    if (prop(s, "style:text-underline-style").let { it.isNotEmpty() && it != "none" }) t = "<u>$t</u>"
                    t
                }
                "text:a" -> """<a href="${esc(e.attr("xlink:href"))}">${e.childNodes().joinToString("") { words(it) }}</a>"""
                "text:bookmark", "text:bookmark-start" -> """<span id="${esc(e.attr("text:name"))}"></span>"""
                "draw:image" -> z.read(e.attr("xlink:href").removePrefix("./"))?.let { b -> EpubWriter.extOf(b)?.let { """<img src="${w.file("img/o${++pic}.$it", b)}"/>""" } }.orEmpty()
                "text:note" -> { val k = ++n; val body = e.getElementsByTag("text:note-body").firstOrNull()?.children().orEmpty().joinToString(" ") { c -> c.childNodes().joinToString("") { words(it) } }; notes += """<p id="note$k"><a href="#back$k">$k.</a> $body</p>"""; """<a id="back$k" href="#note$k"><sup>$k</sup></a>""" }
                "office:annotation", "text:note-citation" -> ""
                else -> e.childNodes().joinToString("") { words(it) }
            }
            else -> ""
        }
        val flow = Flow(w)
        fun block(e: Element, list: Int = 0) {
            when (e.tagName()) {
                "text:h" -> flow.heading(e.attr("text:outline-level").toIntOrNull() ?: 1, words(e), e.text())
                "text:p" -> { val t = words(e); if (t.isNotBlank()) { val s = e.attr("text:style-name"); if (s == "Title" || styles[s]?.attr("style:parent-style-name") == "Title") { if (w.title == name) w.title = e.text().trim(); flow.heading(1, t, e.text()) } else flow.add(if (list > 0) "<ul>".repeat(list) + "<li>$t</li>" + "</ul>".repeat(list) else "<p${if (prop(s, "fo:text-align") == "center") " style=\"text-align:center\"" else ""}>$t</p>") } }
                "text:list" -> e.children().forEach { i -> i.children().forEach { block(it, list + 1) } }
                "table:table" -> flow.add("<table>" + e.getElementsByTag("table:table-row").joinToString("") { r -> "<tr>" + r.getElementsByTag("table:table-cell").joinToString("") { "<td>${words(it)}</td>" } + "</tr>" } + "</table>")
                "text:table-of-content" -> {}
                "text:section", "text:index-body" -> e.children().forEach { block(it) }
            }
        }
        doc.getElementsByTag("office:text").firstOrNull()?.children()?.forEach { block(it) }
        if (notes.isNotEmpty()) { flow.heading(1, "Notes", "Notes"); notes.forEach { flow.add(it) } }
        flow.write()
    }

    // ── RTF ─────────────────────────────────────────────────────────────────

    fun rtf(bytes: ByteArray, name: String, w: EpubWriter) {
        class St(var b: Boolean = false, var i: Boolean = false, var u: Boolean = false, var sup: Boolean = false, var sub: Boolean = false, var size: Int = 24, var skip: Boolean = false, var uc: Int = 1, var info: String = "", var hidden: Boolean = false, var note: Boolean = false, var pict: Boolean = false) {
            fun copy() = St(b, i, u, sup, sub, size, skip, uc, info, hidden, note, pict)
        }
        class P(val html: StringBuilder = StringBuilder(), var chars: Int = 0, var size: Int = 0, var bold: Int = 0, var level: Int = 0, var center: Boolean = false)
        val s = String(bytes, Charsets.ISO_8859_1)
        var cs = Regex("""\\ansicpg(\d+)""").find(s)?.groupValues?.get(1)?.let { runCatching { charset("windows-$it") }.getOrNull() } ?: charset("windows-1252")
        val stack = ArrayList<St>(); var st = St(); val paras = ArrayList<P>(); var p = P()
        val meta = HashMap<String, StringBuilder>()
        val run = StringBuilder(); val raw = java.io.ByteArrayOutputStream()
        fun bytesIn() { if (raw.size() > 0) { run.append(String(raw.toByteArray(), cs)); raw.reset() } }
        fun flush() {
            bytesIn(); if (run.isEmpty()) return
            val t = run.toString(); run.setLength(0)
            if (st.info.isNotEmpty()) { meta.getOrPut(st.info) { StringBuilder() }.append(t); return }
            if (st.skip || st.hidden) return
            p.chars += t.length; p.size = maxOf(p.size, st.size); if (st.b) p.bold += t.length
            var h = esc(t)
            if (st.b) h = "<b>$h</b>"; if (st.i) h = "<i>$h</i>"; if (st.u) h = "<u>$h</u>"; if (st.sup) h = "<sup>$h</sup>"; if (st.sub) h = "<sub>$h</sub>"
            p.html.append(h)
        }
        // a footnote is gathered apart from the paragraph it stands in
        var outside: P? = null; val notes = ArrayList<String>(); val hex = StringBuilder(); var pics = 0
        fun par() { flush(); if (st.note) { if (p.html.isNotBlank()) p.html.append("<br/>"); return }; if (p.html.isNotBlank()) paras += p; p = P(level = p.level, center = p.center) }
        val away = setOf("fonttbl", "colortbl", "stylesheet", "object", "nonshppict", "header", "footer", "headerl", "headerr", "headerf", "footerl", "footerr", "footerf", "listtable", "listoverridetable", "rsidtbl", "generator", "themedata", "datastore", "xmlnstbl", "fldinst", "latentstyles", "bkmkstart", "bkmkend", "info")
        var k = 0; var eat = 0
        while (k < s.length) {
            val c = s[k++]
            when (c) {
                '{' -> { flush(); stack += st; st = st.copy() }
                '}' -> {
                    flush()
                    val was = st; st = stack.removeLastOrNull() ?: St()
                    if (was.note && !st.note) { notes += p.html.toString().trim().removeSuffix("<br/>"); p = outside ?: P(); outside = null }
                    if (was.pict && !st.pict) {
                        val h = hex.toString(); hex.setLength(0)
                        val b = ByteArray(h.length / 2) { i -> (Character.digit(h[i * 2], 16) * 16 + Character.digit(h[i * 2 + 1], 16)).toByte() }
                        // what Windows alone draws (wmf, emf) is left out
                        EpubWriter.extOf(b)?.let { e -> p.html.append("<img src=\"${w.file("img/r${++pics}.$e", b)}\"/>") }
                    }
                }
                '\n', '\r' -> {}
                '\\' -> {
                    if (k >= s.length) break
                    val n = s[k]
                    if (n == '\'') { val v = s.substring(k + 1, minOf(k + 3, s.length)).toIntOrNull(16); k += 3; if (eat > 0) eat-- else if (v != null) raw.write(v); continue }
                    if (!n.isLetter()) { k++; when (n) { '~' -> { bytesIn(); run.append('\u00A0') }; '-' -> {}; '_' -> { bytesIn(); run.append('\u2011') }; '*' -> st.skip = true; '\n', '\r' -> par(); '\\', '{', '}' -> { bytesIn(); run.append(n) } }; continue }
                    val a = k; while (k < s.length && s[k] in 'a'..'z' || k < s.length && s[k] in 'A'..'Z') k++
                    val word = s.substring(a, k)
                    val d = k; if (k < s.length && s[k] == '-') k++; while (k < s.length && s[k].isDigit()) k++
                    val num = s.substring(d, k).toIntOrNull()
                    if (k < s.length && s[k] == ' ') k++
                    when (word) {
                        "u" -> { bytesIn(); if (num != null) run.append((if (num < 0) num + 65536 else num).toChar()); eat = st.uc }
                        "uc" -> st.uc = num ?: 1
                        "par", "sect", "row" -> if (!st.skip) par()
                        "page" -> if (!st.skip) par()
                        "line" -> { flush(); if (!st.skip) p.html.append("<br/>") }
                        "tab", "cell" -> { bytesIn(); run.append(if (word == "cell") "   " else " ") }
                        "pard" -> { flush(); p.level = 0; p.center = false }
                        "plain" -> { flush(); st.b = false; st.i = false; st.u = false; st.sup = false; st.sub = false; st.size = 24; st.hidden = false }
                        "b" -> { flush(); st.b = num != 0 }; "i" -> { flush(); st.i = num != 0 }; "ul" -> { flush(); st.u = num != 0 }; "ulnone" -> { flush(); st.u = false }
                        "v" -> { flush(); st.hidden = num != 0 }
                        "super" -> { flush(); st.sup = num != 0; st.sub = false }; "sub" -> { flush(); st.sub = num != 0; st.sup = false }; "nosupersub" -> { flush(); st.sup = false; st.sub = false }
                        "fs" -> { flush(); st.size = num ?: 24 }
                        "outlinelevel" -> p.level = (num ?: -1) + 1
                        "qc" -> p.center = true
                        "emdash" -> { bytesIn(); run.append('\u2014') }; "endash" -> { bytesIn(); run.append('\u2013') }; "bullet" -> { bytesIn(); run.append('\u2022') }
                        "lquote" -> { bytesIn(); run.append('\u2018') }; "rquote" -> { bytesIn(); run.append('\u2019') }; "ldblquote" -> { bytesIn(); run.append('\u201C') }; "rdblquote" -> { bytesIn(); run.append('\u201D') }
                        "title", "author" -> if (st.skip) { st.info = word }
                        "footnote" -> if (!st.note && stack.lastOrNull()?.skip != true) {
                            st.skip = false; flush(); val n = notes.size + 1
                            p.html.append("<sup><a id=\"r$n\" href=\"#n$n\">$n</a></sup>"); p.chars++
                            outside = p; p = P(); st.note = true; st.sup = false; st.b = false; st.i = false
                        }
                        "shppict" -> st.skip = stack.lastOrNull()?.skip == true
                        "pict" -> { flush(); if (!st.skip) st.pict = true }
                        in away -> st.skip = true
                        "bin" -> k += (num ?: 0).coerceAtLeast(0)
                    }
                }
                else -> if (st.pict) { if (Character.digit(c, 16) >= 0) hex.append(c) } else if (eat > 0) eat-- else if (c.code < 0x80) { bytesIn(); run.append(c) } else raw.write(c.code)
            }
        }
        par()
        w.title = meta["title"]?.toString()?.trim().orEmpty().ifEmpty { name }
        meta["author"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { w.authors = listOf(it) }
        val body = paras.groupBy { it.size }.maxByOrNull { (_, v) -> v.sumOf { it.chars } }?.key ?: 24
        val flow = Flow(w)
        for (q in paras) {
            val t = Jsoup.parse(q.html.toString()).text().trim()
            if (t.isEmpty() && "<img" !in q.html) continue
            val lv = when { t.isEmpty() -> 0; q.level in 1..6 -> q.level; q.chars in 1..100 && q.size >= body * 1.5 -> 1; q.chars in 1..100 && q.size >= body * 1.15 -> 2; q.chars <= 70 && CHAPTER.matches(t) && !t.endsWith('.') -> 2; else -> 0 }
            if (lv > 0) flow.heading(lv, q.html.toString(), t) else flow.add("<p${if (q.center) " style=\"text-align:center\"" else ""}>${q.html}</p>")
        }
        if (notes.isNotEmpty()) {
            flow.heading(1, "Notes", "Notes")
            notes.forEachIndexed { i, h -> flow.add("<p id=\"n${i + 1}\"><a href=\"#r${i + 1}\">${i + 1}</a> $h</p>") }
        }
        flow.write()
    }

    // ── a comic ─────────────────────────────────────────────────────────────

    private val PICTURES = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")
    private fun isPage(n: String) = !n.startsWith("__MACOSX") && !n.substringAfterLast('/').startsWith(".") && n.substringAfterLast('.').lowercase() in PICTURES

    /**
     * A comic, however it is packed. [names]: every file in the pack. [each] hands over the wanted files' bytes
     * in whatever order the pack holds them (a 7z or a tar can only be read from front to back).
     */
    private fun comic(names: List<String>, name: String, w: EpubWriter, each: (wanted: Set<String>, take: (String, ByteArray) -> Unit) -> Unit) {
        val pics = names.filter { isPage(it) }.distinct().sortedWith(BY_NUMBER)
        if (pics.isEmpty()) throw BookException("There are no pages in this comic that could be read.")
        val infoName = names.firstOrNull { it.substringAfterLast('/').equals("ComicInfo.xml", true) }
        val number = pics.withIndex().associate { it.value to it.index + 1 }
        val exts = HashMap<Int, String>(); var info: Document? = null
        each(pics.toSet() + listOfNotNull(infoName)) { n, b ->
            if (n == infoName) info = runCatching { Html.xml(Epub.decode(b)) }.getOrNull()
            else { val i = number[n]; val x = EpubWriter.extOf(b); if (i != null && x != null && i !in exts) { exts[i] = x; w.file("img/p$i.$x", b) } }
        }
        fun f(k: String) = info?.selectFirst(k)?.text()?.trim().orEmpty()
        w.title = listOf(f("Series"), f("Number").let { if (it.isEmpty()) "" else "#$it" }, f("Title")).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { name }
        w.authors = f("Writer").split(',').map { it.trim() }.filter { it.isNotEmpty() }
        w.fixed = true
        var folder: String? = null; var n = 0
        val many = pics.map { it.substringBeforeLast('/', "") }.distinct().size > 1
        for (e in pics) {
            val i = number.getValue(e); val ext = exts[i] ?: continue
            n++
            if (n == 1) w.cover = "img/p$i.$ext"
            w.part("part$n.xhtml", """<img src="img/p$i.$ext"/>""")
            w.pages += "$n" to "part$n.xhtml"
            val dir = e.substringBeforeLast('/', "")
            if (many && dir != folder) { folder = dir; w.contents += EpubWriter.Entry(dir.substringAfterLast('/').ifEmpty { name }, "part$n.xhtml", 0) }
        }
        if (n == 0) throw BookException("There are no pages in this comic that could be read.")
    }

    fun cbz(file: File, name: String, w: EpubWriter) = ZipFile(file).use { z ->
        comic(z.entries().asSequence().filter { !it.isDirectory }.map { it.name }.toList(), name, w) { wanted, take -> for (n in wanted) z.read(n)?.let { take(n, it) } }
    }

    private fun all(s: java.io.InputStream, size: Long): ByteArray? {
        if (size > Epub.MAX_ENTRY) return null
        val out = java.io.ByteArrayOutputStream(if (size > 0) size.toInt() else 8192); val buf = ByteArray(1 shl 16)
        while (true) { val n = s.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > Epub.MAX_ENTRY) return null }
        return out.toByteArray()
    }

    /** A comic packed as 7z (CB7), unpacked by Apache Commons Compress and XZ for Java; the pictures are read one after another. */
    fun cb7(file: File, name: String, w: EpubWriter) {
        val z = try { org.apache.commons.compress.archivers.sevenz.SevenZFile(file, org.apache.commons.compress.archivers.sevenz.SevenZFileOptions.builder().withMaxMemoryLimitInKb(192 * 1024).build()) }
            catch (e: org.apache.commons.compress.PasswordRequiredException) { throw BookException("This 7z is locked with a password. eubooks opens it once it is packed without one.") }
            catch (e: org.apache.commons.compress.MemoryLimitException) { throw BookException("This 7z was packed in a way that needs more memory to unpack than eubooks takes. Unpack it and pack the pictures as a zip named .cbz.") }
            catch (e: java.io.IOException) { throw BookException("This 7z is damaged, or packed in a way eubooks can't unpack (${e.message ?: "unknown"}).") }
        z.use {
            val names = z.entries.filter { !it.isDirectory && it.name != null }.take(50_000).map { it.name.replace('\\', '/') }
            if (names.none { isPage(it) }) throw BookException("This 7z holds no pictures. eubooks opens a 7z as a comic; if a book is inside, unpack it and add the book.")
            try {
                comic(names, name, w) { wanted, take ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        val n = e.name?.replace('\\', '/') ?: continue
                        if (e.isDirectory || n !in wanted) continue
                        all(object : java.io.InputStream() { override fun read() = z.read(); override fun read(b: ByteArray, o: Int, l: Int) = z.read(b, o, l) }, e.size)?.let { take(n, it) }
                    }
                }
            } catch (e: org.apache.commons.compress.PasswordRequiredException) { throw BookException("This 7z is locked with a password. eubooks opens it once it is packed without one.") }
            catch (e: org.apache.commons.compress.MemoryLimitException) { throw BookException("This 7z was packed in a way that needs more memory to unpack than eubooks takes. Unpack it and pack the pictures as a zip named .cbz.") }
        }
    }

    /** A comic packed as tar (CBT). */
    fun cbt(file: File, name: String, w: EpubWriter) {
        fun <T> tar(use: (org.apache.commons.compress.archivers.tar.TarArchiveInputStream) -> T): T = org.apache.commons.compress.archivers.tar.TarArchiveInputStream(file.inputStream().buffered()).use(use)
        val names = tar { t -> val out = ArrayList<String>(); while (out.size < 50_000) { val e = t.nextTarEntry ?: break; if (e.isFile) out += e.name }; out }
        comic(names, name, w) { wanted, take -> tar { t -> while (true) { val e = t.nextTarEntry ?: break; if (e.isFile && e.name in wanted) all(t, e.size)?.let { take(e.name, it) } } } }
    }

    /** "page 2" before "page 10". */
    private val BY_NUMBER = Comparator<String> { a, b ->
        val x = Regex("\\d+|\\D+").findAll(a.lowercase()).map { it.value }.toList(); val y = Regex("\\d+|\\D+").findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val c = if (x[i][0].isDigit() && y[i][0].isDigit()) x[i].toBigInteger().compareTo(y[i].toBigInteger()) else x[i].compareTo(y[i])
            if (c != 0) return@Comparator c
        }
        x.size - y.size
    }
}

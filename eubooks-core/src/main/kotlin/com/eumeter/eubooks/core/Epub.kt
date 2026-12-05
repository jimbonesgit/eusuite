package com.eumeter.eubooks.core

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.io.File
import java.net.URLDecoder
import java.util.zip.ZipFile

/** Told to the person as it is ("This EPUB has no list of its chapters."). */
class BookException(message: String) : Exception(message)

/**
 * AN EPUB (2 or 3), read the way the format says: META-INF/container.xml names
 * the package file; its manifest lists the files, its spine their reading
 * order; the contents come from the EPUB 3 navigation page or the EPUB 2 NCX.
 * Chapters are read when first asked for and kept.
 *
 * Nothing in the book is run or fetched: scripts and styles are left out, an
 * outside link is kept as a link for the person to choose to open.
 */
class Epub private constructor(private val zip: ZipFile) : Book, AutoCloseable {

    private val entries: Map<String, String> =
        zip.entries().asSequence().filter { !it.isDirectory }.associate { it.name.lowercase() to it.name }

    private fun bytes(path: String): ByteArray? {
        val name = entries[path.lowercase()] ?: return null
        val e = zip.getEntry(name) ?: return null
        if (e.size > MAX_ENTRY) throw BookException("A file inside this book is too large to open (${e.size / 1_000_000} MB).")
        // read with a bound (an entry that says it is small may unpack larger); plain reads, for every Android version
        return zip.getInputStream(e).use { input ->
            val out = java.io.ByteArrayOutputStream(if (e.size in 1..MAX_ENTRY) e.size.toInt() else 8192)
            val buf = ByteArray(1 shl 16)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_ENTRY) throw BookException("A file inside this book is too large to open.")
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }

    private val opfPath: String
    private val opfDir: String
    override val title: String
    override val authors: List<String>
    override val language: String
    override val cover: String?
    private val spine: List<String>
    private val manifest: Map<String, Item>
    private val navHref: String?
    private val ncxHref: String?

    private class Item(val href: String, val type: String, val properties: String)

    init {
        val container = bytes("META-INF/container.xml")?.let { String(it, Charsets.UTF_8) }
            ?: throw BookException("This isn't an EPUB: it has no META-INF/container.xml.")
        val c = Jsoup.parse(container, "", Parser.xmlParser())
        opfPath = c.select("rootfile").firstOrNull { it.attr("media-type").contains("oebps-package") || it.hasAttr("full-path") }
            ?.attr("full-path")?.takeIf { it.isNotBlank() }
            ?: throw BookException("This EPUB doesn't say where its package file is.")
        opfDir = opfPath.substringBeforeLast('/', "")
        val opfText = bytes(opfPath)?.let { decode(it) } ?: throw BookException("This EPUB's package file ($opfPath) is missing.")
        val opf = Jsoup.parse(opfText, "", Parser.xmlParser())

        fun local(e: Element) = e.tagName().substringAfter(':').lowercase()
        val all = opf.allElements
        val meta = all.filter { local(it) in setOf("title", "creator", "language", "meta") }
        title = meta.firstOrNull { local(it) == "title" }?.text()?.trim().orEmpty()
        authors = meta.filter { local(it) == "creator" }.map { it.text().trim().trimEnd(';', ',').trim() }.filter { it.isNotEmpty() }
        language = meta.firstOrNull { local(it) == "language" }?.text()?.trim().orEmpty()

        manifest = all.filter { local(it) == "item" }.associate {
            it.attr("id") to Item(resolve(opfDir, it.attr("href")), it.attr("media-type"), it.attr("properties"))
        }
        val spineEl = all.firstOrNull { local(it) == "spine" }
        val refs = all.filter { local(it) == "itemref" }
        // every spine item, linear or not: a "non-linear" one (notes, an answer key) is still part of the book
        spine = refs.mapNotNull { manifest[it.attr("idref")]?.takeIf { m -> m.type.contains("html") || m.type.isEmpty() }?.href }
        if (spine.isEmpty()) throw BookException("This EPUB lists no chapters to read.")
        navHref = manifest.values.firstOrNull { "nav" in it.properties.split(' ') }?.href
        ncxHref = spineEl?.attr("toc")?.let { manifest[it]?.href }
            ?: manifest.values.firstOrNull { it.type == "application/x-dtbncx+xml" }?.href
        cover = manifest.values.firstOrNull { "cover-image" in it.properties.split(' ') }?.href
            ?: meta.firstOrNull { local(it) == "meta" && it.attr("name") == "cover" }?.attr("content")?.let { manifest[it]?.href }
    }

    private val loaded = arrayOfNulls<Chapter>(spine.size)

    override val chapters: List<Chapter> = object : AbstractList<Chapter>() {
        override val size: Int get() = spine.size
        override fun get(index: Int): Chapter = loaded[index] ?: synchronized(loaded) {
            loaded[index] ?: readChapter(spine[index]).also { loaded[index] = it }
        }
    }

    private fun readChapter(href: String): Chapter {
        val raw = bytes(href) ?: return Chapter(href, listOf(Para("(This chapter's file is missing from the book.)")), emptyMap())
        return XhtmlReader.read(decode(raw), href)
    }

    override fun resource(path: String): ByteArray? = runCatching { bytes(path) }.getOrNull()

    override val toc: List<TocEntry> by lazy { (runCatching { readNav() }.getOrNull() ?: emptyList()).ifEmpty { runCatching { readNcx() }.getOrNull() ?: emptyList() } }

    /** A link inside the book ("text/ch2.xhtml#x") → chapter and offset; null when it leads nowhere in the book. */
    fun locate(target: String): Pair<Int, Int>? {
        val path = target.substringBefore('#')
        val frag = target.substringAfter('#', "")
        val i = spine.indexOfFirst { it.equals(path, ignoreCase = true) }
        if (i < 0) return null
        return i to (if (frag.isEmpty()) 0 else chapters[i].ids[frag] ?: 0)
    }

    private fun readNav(): List<TocEntry> {
        val href = navHref ?: return emptyList()
        val doc = Jsoup.parse(decode(bytes(href) ?: return emptyList()), "", Parser.xmlParser())
        val nav = doc.allElements.firstOrNull { it.tagName().endsWith("nav") && it.attr("epub:type").split(' ').contains("toc") }
            ?: doc.allElements.firstOrNull { it.tagName().endsWith("nav") } ?: return emptyList()
        val out = mutableListOf<TocEntry>()
        fun walk(ol: Element, depth: Int) {
            for (li in ol.children().filter { it.tagName().endsWith("li") }) {
                val a = li.children().firstOrNull { it.tagName().endsWith("a") || it.tagName().endsWith("span") }
                val target = a?.attr("href").orEmpty()
                val name = a?.text()?.trim().orEmpty()
                if (name.isNotEmpty() && target.isNotEmpty()) {
                    locate(resolve(href.substringBeforeLast('/', ""), target))?.let { (c, o) -> out += TocEntry(name, c, o, depth) }
                }
                li.children().firstOrNull { it.tagName().endsWith("ol") }?.let { walk(it, depth + 1) }
            }
        }
        nav.children().firstOrNull { it.tagName().endsWith("ol") }?.let { walk(it, 0) }
        return out
    }

    private fun readNcx(): List<TocEntry> {
        val href = ncxHref ?: return emptyList()
        val doc = Jsoup.parse(decode(bytes(href) ?: return emptyList()), "", Parser.xmlParser())
        val out = mutableListOf<TocEntry>()
        fun walk(parent: Element, depth: Int) {
            for (p in parent.children().filter { it.tagName().endsWith("navPoint") || it.tagName().endsWith("navpoint") }) {
                val name = p.children().firstOrNull { it.tagName().lowercase().endsWith("navlabel") }?.text()?.trim().orEmpty()
                val src = p.children().firstOrNull { it.tagName().lowercase().endsWith("content") }?.attr("src").orEmpty()
                if (name.isNotEmpty() && src.isNotEmpty()) {
                    locate(resolve(href.substringBeforeLast('/', ""), src))?.let { (c, o) -> out += TocEntry(name, c, o, depth) }
                }
                walk(p, depth + 1)
            }
        }
        doc.allElements.firstOrNull { it.tagName().lowercase().endsWith("navmap") }?.let { walk(it, 0) }
        return out
    }

    override fun close() = zip.close()

    companion object {
        const val MAX_ENTRY = 64L * 1024 * 1024

        fun open(file: File): Epub {
            val zip = try { ZipFile(file) } catch (e: Exception) { throw BookException("This file isn't a readable EPUB (it isn't a zip).") }
            return try { Epub(zip) } catch (e: Exception) { zip.close(); throw e }
        }

        /** [href] relative to [dir] (both inside the book), with "..", "." and %-escapes resolved; a fragment kept. */
        fun resolve(dir: String, href: String): String {
            if (href.startsWith("http://") || href.startsWith("https://") || href.startsWith("mailto:")) return href
            val frag = href.substringAfter('#', "")
            val path = runCatching { URLDecoder.decode(href.substringBefore('#').replace("+", "%2B"), "UTF-8") }.getOrDefault(href.substringBefore('#'))
            val parts = ArrayList<String>()
            val base = if (path.startsWith("/")) "" else dir
            for (p in ("$base/$path").split('/')) when (p) {
                "", "." -> {}
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts += p
            }
            val joined = parts.joinToString("/")
            return if (frag.isEmpty()) joined else "$joined#$frag"
        }

        /** XML/HTML bytes as text: a byte-order mark, then the declared encoding, then UTF-8. */
        fun decode(b: ByteArray): String {
            if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) return String(b, 3, b.size - 3, Charsets.UTF_8)
            if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
            if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
            val head = String(b, 0, minOf(b.size, 1024), Charsets.ISO_8859_1)
            val named = Regex("""(?i)encoding\s*=\s*["']([A-Za-z0-9._-]+)["']|charset\s*=\s*["']?([A-Za-z0-9._-]+)""").find(head)
                ?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[2] } }
            val cs = named?.let { runCatching { java.nio.charset.Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
            return String(b, cs)
        }
    }
}

/**
 * ONE CHAPTER'S XHTML → blocks. Block elements make paragraphs; inline ones
 * style ranges of them; whitespace is collapsed as a browser would (kept in
 * <pre>); ids are remembered at the offset where their element starts, so
 * links and the contents land on the right words.
 */
internal object XhtmlReader {
    private val SKIP = setOf("script", "style", "head", "title", "noscript", "template", "math", "object", "embed", "iframe", "button", "select", "textarea")
    private val BLOCKS = setOf("p", "div", "section", "article", "header", "footer", "main", "aside", "nav", "figure", "figcaption",
        "address", "blockquote", "ul", "ol", "li", "dl", "dt", "dd", "pre", "h1", "h2", "h3", "h4", "h5", "h6", "table", "tr",
        "thead", "tbody", "tfoot", "caption", "body", "html", "center", "hr", "details", "summary")
    // a table's cells stay on their row's line, apart by spaces

    private class Open(val kind: ParaKind, val depth: Int, val center: Boolean, val marker: String)

    fun read(xhtml: String, href: String): Chapter {
        val doc = Jsoup.parse(xhtml, "", Parser.xmlParser())
        val body = doc.allElements.firstOrNull { name(it) == "body" } ?: doc
        val dir = href.substringBeforeLast('/', "")
        val blocks = ArrayList<Block>()
        val ids = HashMap<String, Int>()
        val text = StringBuilder()
        val styles = ArrayList<Style>()
        var open: Open? = null
        var chapterLength = 0                       // length of text of blocks already closed, with their "\n"s
        // ids met inside the paragraph being gathered, at their place in its untrimmed text; settled by flush()
        val pendingIds = ArrayList<Pair<String, Int>>()

        /** Where the next block will start in the chapter's text. */
        fun nextStart() = chapterLength + (if (blocks.isEmpty()) 0 else 1)

        fun flush() {
            val o = open ?: Open(ParaKind.BODY, 0, false, "")
            // trim the collapsed spaces at both ends, moving the styles with the text
            var s = 0; var e = text.length
            if (o.kind != ParaKind.PRE) {
                while (s < e && text[s] == ' ') s++
                while (e > s && (text[e - 1] == ' ' || text[e - 1] == '\n')) e--
            }
            if (e > s) {
                val t = text.substring(s, e)
                val st = styles.mapNotNull { x ->
                    val a = (x.start - s).coerceIn(0, t.length); val b = (x.end - s).coerceIn(0, t.length)
                    if (b > a) x.copy(start = a, end = b) else null
                }
                val at = nextStart()
                for ((id, pos) in pendingIds) ids.putIfAbsent(id, at + (pos - s).coerceIn(0, t.length))
                pendingIds.clear()
                val p = Para(t, st, o.kind, o.depth, o.center, o.marker)
                chapterLength = at + t.length
                blocks += p
            }
            // an empty paragraph's ids wait for whatever comes next
            text.setLength(0); styles.clear(); open = null
        }

        fun addBlock(b: Block) {
            flush()
            val at = nextStart()
            for ((id, _) in pendingIds) ids.putIfAbsent(id, at)
            pendingIds.clear()
            chapterLength = at + b.text.length
            blocks += b
        }

        fun appendText(s: String, pre: Boolean) {
            if (pre) { text.append(s); return }
            for (ch in s) {
                val c = if (ch == ' ') ' ' else if (ch.isWhitespace()) ' ' else ch
                if (c == ' ' && (text.isEmpty() || text[text.length - 1] == ' ' || text[text.length - 1] == '\n')) continue
                text.append(c)
            }
        }

        fun walk(node: Node, ctx: Ctx) {
            when (node) {
                is TextNode -> {
                    val s = node.wholeText
                    if (s.isBlank() && text.isEmpty() && !ctx.pre) return
                    if (open == null) open = Open(ctx.kind, ctx.depth, ctx.center, ctx.marker.also { ctx.marker = "" })
                    val start = text.length
                    appendText(s, ctx.pre)
                    if (text.length > start && ctx.styled()) styles += ctx.style(start, text.length)
                }
                is Element -> {
                    val n = name(node)
                    if (n in SKIP) return
                    // a block starts a paragraph of its own: the one before closes first, so the block's id lands on its own words
                    if (n in BLOCKS) flush()
                    node.id().takeIf { it.isNotEmpty() }?.let { pendingIds += it to text.length }
                    when {
                        n == "br" -> { if (open == null) open = Open(ctx.kind, ctx.depth, ctx.center, ""); text.append('\n'); return }
                        n == "hr" -> { addBlock(Rule); return }
                        n == "svg" -> {
                            // a cover page is often an <svg> holding one <image>: the picture is what counts
                            node.allElements.firstOrNull { name(it) == "image" }?.let { im ->
                                val src = im.attr("xlink:href").ifEmpty { im.attr("href") }
                                if (src.isNotEmpty()) addBlock(Picture(Epub.resolve(dir, src)))
                            }
                            return
                        }
                        n == "img" || n == "image" -> {
                            val src = node.attr("src").ifEmpty { node.attr("xlink:href").ifEmpty { node.attr("href") } }
                            if (src.isNotEmpty()) addBlock(Picture(Epub.resolve(dir, src), node.attr("alt")))
                            return
                        }
                    }
                    val isBlock = n in BLOCKS
                    val inner = ctx.child(n, node, dir)
                    if (isBlock) {
                        flush()
                        if (n == "ol" || n == "ul") inner.counter = node.attr("start").toIntOrNull()?.minus(1) ?: 0
                        if (n == "li") {
                            ctx.counter++
                            inner.marker = if (ctx.ordered) "${ctx.counter}." else "•"
                        }
                    }
                    for (ch in node.childNodes()) walk(ch, inner)
                    if (n == "td" || n == "th") { if (open != null) text.append("   ") }
                    if (isBlock && n != "td" && n != "th") flush()
                }
            }
        }

        walk(body, Ctx())
        flush()
        for ((id, _) in pendingIds) ids.putIfAbsent(id, chapterLength)
        return Chapter(href, blocks, ids)
    }

    private fun name(e: Element) = e.tagName().substringAfter(':').lowercase()

    private class Ctx {
        var kind = ParaKind.BODY; var depth = 0; var center = false; var pre = false
        var bold = false; var italic = false; var mono = false; var sup = false; var sub = false
        var underline = false; var strike = false; var href: String? = null
        var marker = ""; var counter = 0; var ordered = false

        fun styled() = bold || italic || mono || sup || sub || underline || strike || href != null
        fun style(a: Int, b: Int) = Style(a, b, bold, italic, mono, sup, sub, underline, strike, href)

        fun child(n: String, e: Element, dir: String): Ctx {
            val c = Ctx()
            c.kind = kind; c.depth = depth; c.center = center; c.pre = pre
            c.bold = bold; c.italic = italic; c.mono = mono; c.sup = sup; c.sub = sub
            c.underline = underline; c.strike = strike; c.href = href
            c.ordered = ordered
            // a list item's marker goes to its first paragraph only
            c.marker = marker; marker = ""
            val style = e.attr("style").lowercase().replace(" ", "")
            when (n) {
                "h1" -> c.kind = ParaKind.H1; "h2" -> c.kind = ParaKind.H2; "h3" -> c.kind = ParaKind.H3
                "h4" -> c.kind = ParaKind.H4; "h5" -> c.kind = ParaKind.H5; "h6" -> c.kind = ParaKind.H6
                "blockquote" -> { c.kind = ParaKind.QUOTE; c.depth = depth + 1 }
                "ul" -> { c.ordered = false; c.depth = depth + 1 }
                "ol" -> { c.ordered = true; c.depth = depth + 1 }
                "li" -> c.kind = ParaKind.ITEM
                "pre" -> { c.kind = ParaKind.PRE; c.pre = true; c.mono = true }
                "figcaption", "caption" -> c.kind = ParaKind.CAPTION
                "center" -> c.center = true
                "b", "strong" -> c.bold = true
                "i", "em", "cite", "dfn", "var" -> c.italic = true
                "code", "tt", "kbd", "samp" -> c.mono = true
                "sup" -> c.sup = true
                "sub" -> c.sub = true
                "u", "ins" -> c.underline = true
                "s", "strike", "del" -> c.strike = true
                "a" -> e.attr("href").takeIf { it.isNotEmpty() }?.let { c.href = Epub.resolve(dir, it) }
            }
            if ("text-align:center" in style) c.center = true
            if ("font-weight:bold" in style || "font-weight:700" in style) c.bold = true
            if ("font-style:italic" in style) c.italic = true
            return c
        }
    }
}

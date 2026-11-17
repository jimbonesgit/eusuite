package com.eumeter.ui.files.formats

/**
 * HTML AS A DOCUMENT — a forgiving reader that turns a page (or an e-book
 * chapter, or a mail's HTML part) into the viewer's blocks: headings,
 * paragraphs, emphasis, links, lists, quotes, preformatted text, tables,
 * pictures. Nothing is run and nothing is fetched: scripts and styles are
 * dropped, a picture is shown only when the caller can hand its bytes over
 * (from inside the same book or mail).
 */
object HtmlDoc {

    class Result(val blocks: List<Block>, val title: String?)

    /** HTML bytes as text: a byte-order mark, then a `<meta charset>`, then UTF-8 (Windows-1252 when that isn't valid). */
    fun decode(bytes: ByteArray): String {
        fun at(i: Int) = if (i < bytes.size) bytes[i].toInt() and 0xFF else -1
        if (at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF) return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        if (at(0) == 0xFF && at(1) == 0xFE) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        if (at(0) == 0xFE && at(1) == 0xFF) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        val head = String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1)
        val named = Regex("""(?i)(?:charset|encoding)\s*=\s*["']?\s*([A-Za-z0-9._-]+)""").find(head)?.groupValues?.get(1)
        val cs = named?.let { runCatching { java.nio.charset.Charset.forName(it) }.getOrNull() }
        if (cs != null) return String(bytes, cs)
        return if (com.eumeter.ui.files.TextEdit.isUtf8(bytes)) String(bytes, Charsets.UTF_8)
            else String(bytes, runCatching { java.nio.charset.Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1))
    }

    private val BLOCK = setOf("p", "div", "section", "article", "header", "footer", "main", "aside", "nav", "figure", "figcaption", "address",
        "form", "fieldset", "dl", "dt", "dd", "body", "html", "center", "details", "summary", "caption", "tbody", "thead", "tfoot")
    private val SKIP = setOf("script", "style", "noscript", "template", "svg", "math", "iframe", "object", "embed", "select", "textarea", "button")

    /** [image]: the bytes of a picture named by an `img`'s `src`, or null when it can't be had offline. */
    fun read(html: String, image: ((src: String) -> ByteArray?)? = null): Result {
        val out = ArrayList<Block>()
        var title: String? = null
        val spans = ArrayList<Span>()
        val text = StringBuilder()
        var bold = 0; var italic = 0; var under = 0; var strike = 0; var code = 0; var pre = 0; var quote = 0
        var heading = 0
        val links = ArrayList<String?>()
        class L(val ordered: Boolean, var n: Int)
        val lists = ArrayList<L>()
        var marker: String? = null; var markerIndent = 0
        var inHead = false; var inTitle = false
        // tables: text only, one level (a table inside a cell reads as that cell's text)
        var tableDepth = 0
        var rows: ArrayList<ArrayList<String>>? = null
        var cell: StringBuilder? = null

        fun flushText() {
            if (text.isEmpty()) return
            spans += Span(text.toString(), bold > 0, italic > 0, under > 0, strike > 0, code > 0, links.lastOrNull())
            text.setLength(0)
        }
        fun flush() {
            flushText()
            var tidy = tidySpans(spans)
            spans.clear()
            if (pre == 0) {
                // the space a line break in the source left at either end is not part of the paragraph
                if (tidy.isNotEmpty()) tidy = tidy.toMutableList().also { it[it.size - 1] = it.last().copy(text = it.last().text.trimEnd(' ', '\n')) }.filter { it.text.isNotEmpty() }
            }
            if (tidy.all { it.text.isBlank() }) return
            out += Block.Para(tidy, heading, marker, if (marker != null) markerIndent else if (lists.isNotEmpty()) lists.size else 0, quote > 0 && heading == 0, pre > 0)
            marker = null
        }
        fun append(s: String) {
            if (inHead && !inTitle) return
            if (inTitle) { title = (title.orEmpty() + s); return }
            val c = cell
            if (c != null) { for (ch in s) { if (ch.isWhitespace() && ch != ' ') { if (c.isNotEmpty() && c.last() != ' ' && c.last() != '\n') c.append(' ') } else c.append(ch) }; return }
            if (tableDepth > 0) return          // between cells
            if (pre > 0) { text.append(s); return }
            for (ch in s) {
                if (ch.isWhitespace() && ch != ' ') {
                    val last = if (text.isNotEmpty()) text.last() else spans.lastOrNull()?.text?.lastOrNull()
                    if (last != null && last != ' ' && last != '\n') text.append(' ')
                } else text.append(ch)
            }
        }
        fun breakCell() { cell?.let { c -> while (c.isNotEmpty() && c.last() == ' ') c.setLength(c.length - 1); if (c.isNotEmpty() && c.last() != '\n') c.append('\n') } }
        fun endCell() { val c = cell ?: return; rows?.lastOrNull()?.add(c.toString().trim()); cell = null }

        val s = html
        var i = 0
        while (i < s.length) {
            val lt = s.indexOf('<', i)
            if (lt < 0) { append(MiniXml.decodeEntities(s, i, s.length)); break }
            if (lt > i) append(MiniXml.decodeEntities(s, i, lt))
            if (s.startsWith("<!--", lt)) { i = s.indexOf("-->", lt + 4).let { if (it < 0) s.length else it + 3 }; continue }
            val next = if (lt + 1 < s.length) s[lt + 1] else ' '
            if (next == '!' || next == '?') { i = s.indexOf('>', lt).let { if (it < 0) s.length else it + 1 }; continue }
            if (!(next.isLetter() || next == '/')) { append("<"); i = lt + 1; continue }
            // the tag: its end (quotes may hold a '>')
            var j = lt + 1; var q = 0.toChar()
            while (j < s.length) { val c = s[j]; if (q != 0.toChar()) { if (c == q) q = 0.toChar() } else if (c == '"' || c == '\'') q = c else if (c == '>') break; j++ }
            val inner = s.substring(lt + 1, minOf(j, s.length))
            i = minOf(s.length, j + 1)
            val closing = inner.startsWith("/")
            val name = inner.trimStart('/').takeWhile { it.isLetterOrDigit() || it == ':' || it == '-' }.lowercase()
            fun attr(a: String): String? = Regex("""(?is)(?:^|\s)$a\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+))""").find(inner)?.let { m ->
                (m.groups[1] ?: m.groups[2] ?: m.groups[3])?.value?.let { v -> MiniXml.decodeEntities(v, 0, v.length) } }

            if (!closing && name in SKIP) {
                // everything up to its closing tag is not text
                val close = Regex("(?i)</$name\\s*>").find(s, i)
                i = close?.range?.last?.plus(1) ?: s.length
                continue
            }
            when (name) {
                "head" -> inHead = !closing
                "title" -> inTitle = !closing && inHead
                "br" -> if (cell != null) breakCell() else if (pre > 0) text.append('\n') else { flushText(); if (spans.isNotEmpty()) spans += Span("\n") }
                "hr" -> if (tableDepth == 0) { flush(); out += Block.Rule }
                "b", "strong" -> bold = (bold + if (closing) -1 else 1).coerceAtLeast(0).also { flushText() }
                "i", "em", "cite", "dfn", "var" -> italic = (italic + if (closing) -1 else 1).coerceAtLeast(0).also { flushText() }
                "u", "ins" -> under = (under + if (closing) -1 else 1).coerceAtLeast(0).also { flushText() }
                "s", "strike", "del" -> strike = (strike + if (closing) -1 else 1).coerceAtLeast(0).also { flushText() }
                "code", "kbd", "samp", "tt" -> code = (code + if (closing) -1 else 1).coerceAtLeast(0).also { flushText() }
                "a" -> { flushText(); if (closing) { if (links.isNotEmpty()) links.removeAt(links.size - 1) } else links += attr("href")?.takeIf { it.isNotBlank() && !it.startsWith("javascript:", ignoreCase = true) } }
                "h1", "h2", "h3", "h4", "h5", "h6" -> if (cell != null) breakCell() else { flush(); heading = if (closing) 0 else name[1] - '0' }
                "pre", "listing", "xmp" -> if (cell != null) breakCell() else { flush(); pre = (pre + if (closing) -1 else 1).coerceAtLeast(0) }
                "blockquote" -> if (cell != null) breakCell() else { flush(); quote = (quote + if (closing) -1 else 1).coerceAtLeast(0) }
                "ul", "ol", "menu", "dir" -> if (cell != null) breakCell() else {
                    flush()
                    if (closing) { if (lists.isNotEmpty()) lists.removeAt(lists.size - 1) }
                    else lists += L(name == "ol", (attr("start")?.toIntOrNull() ?: 1) - 1)
                }
                "li" -> if (cell != null) { breakCell(); if (!closing) cell?.append("• ") } else {
                    flush()
                    if (!closing) { val l = lists.lastOrNull(); marker = if (l != null && l.ordered) "${++l.n}." else "•"; markerIndent = (lists.size - 1).coerceAtLeast(0) }
                }
                "img" -> if (!inHead) {
                    val src = attr("src").orEmpty(); val alt = attr("alt")?.trim().orEmpty()
                    val bytes = if (src.isEmpty() || tableDepth > 0) null else runCatching { image?.invoke(src) }.getOrNull()
                    if (bytes != null) { flush(); out += Block.Image(alt.ifEmpty { src.substringAfterLast('/').substringBefore('?') }, bytes) }
                    else if (alt.isNotEmpty()) append("[$alt]")
                }
                "table" -> if (closing) {
                    if (tableDepth == 1) { endCell(); rows?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }?.let { r ->
                        val w = r.maxOf { it.size }
                        // a one-cell table is a layout box, not a table: its text reads as paragraphs
                        if (w == 1 && r.size == 1) r[0][0].split('\n').filter { it.isNotBlank() }.forEach { out += Block.Para(listOf(Span(it))) }
                        else out += Block.Table(r.map { if (it.size < w) it + List(w - it.size) { "" } else it })
                    }; rows = null }
                    tableDepth = (tableDepth - 1).coerceAtLeast(0)
                } else { if (tableDepth == 0) { flush(); rows = ArrayList() } else breakCell(); tableDepth++ }
                "tr" -> if (tableDepth == 1) { endCell(); if (!closing) rows?.add(ArrayList()) } else breakCell()
                "td", "th" -> if (tableDepth == 1) { endCell(); if (!closing) { if (rows?.isEmpty() == true) rows?.add(ArrayList()); cell = StringBuilder() } } else if (closing) breakCell()
                in BLOCK -> if (cell != null) breakCell() else flush()
                else -> {}
            }
        }
        if (tableDepth > 0) { endCell(); rows?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }?.let { r -> val w = r.maxOf { it.size }; out += Block.Table(r.map { if (it.size < w) it + List(w - it.size) { "" } else it }) } }
        flush()
        return Result(out, title?.trim()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() })
    }
}

/**
 * E-BOOKS (.epub): a zip of XHTML chapters with a manifest saying their
 * order. Chapters are read one at a time, when shown. Read-only; a
 * copy-protected book says so instead of showing noise.
 */
object Epub {
    fun read(bytes: ByteArray): RichDoc {
        val zip = ZipBytes(bytes)
        val opfPath = zip.text("META-INF/container.xml")?.let(MiniXml::tree)?.find("rootfile")?.firstOrNull()?.attr("full-path")
            ?: zip.entries.firstOrNull { it.name.endsWith(".opf") }?.name
            ?: throw FormatException("This doesn't look like an e-book (no table of its parts inside).")
        val opf = zip.text(opfPath)?.let(MiniXml::tree) ?: throw FormatException("This e-book's list of parts can't be read.")
        class Item(val href: String, val type: String, val props: String)
        val items = opf.child("manifest")?.all("item")?.associate { it.attr("id").orEmpty() to Item(ZipBytes.resolve(opfPath, decodeHref(it.attr("href").orEmpty())), it.attr("media-type").orEmpty(), it.attr("properties").orEmpty()) }.orEmpty()
        val spine = opf.child("spine")?.all("itemref")?.mapNotNull { items[it.attr("idref").orEmpty()]?.href }?.filter { zip.has(it) }.orEmpty()
        if (spine.isEmpty()) throw FormatException("This e-book has no chapters that can be read.")
        val locked = zip.text("META-INF/encryption.xml")?.let(MiniXml::tree)?.find("CipherReference")?.map { decodeHref(it.attr("URI").orEmpty()) }?.toSet().orEmpty()
        if (spine.any { it in locked }) throw FormatException("This book is copy-protected — it can't be opened here.")

        // chapter names from the book's own contents list (EPUB 2's toc.ncx, EPUB 3's nav page)
        val names = HashMap<String, String>()
        items.values.firstOrNull { it.type == "application/x-dtbncx+xml" }?.let { ncx ->
            zip.text(ncx.href)?.let(MiniXml::tree)?.find("navPoint")?.forEach { np ->
                val src = np.child("content")?.attr("src") ?: return@forEach
                val label = np.child("navLabel")?.deepText()?.trim()?.replace(Regex("\\s+"), " ").orEmpty()
                if (label.isNotEmpty()) names.putIfAbsent(ZipBytes.resolve(ncx.href, decodeHref(src)), label)
            }
        }
        items.values.firstOrNull { "nav" in it.props.split(' ') }?.let { nav ->
            zip.text(nav.href)?.let { html ->
                Regex("""(?is)<a\b[^>]*\bhref\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""").findAll(html).forEach { m ->
                    val label = m.groupValues[2].replace(Regex("<[^>]+>"), "").let { MiniXml.decodeEntities(it, 0, it.length) }.trim().replace(Regex("\\s+"), " ")
                    if (label.isNotEmpty()) names.putIfAbsent(ZipBytes.resolve(nav.href, decodeHref(m.groupValues[1])), label)
                }
            }
        }
        var imageBytes = 0L
        val sections = spine.mapIndexed { i, path ->
            DocSection(names[path] ?: "Part ${i + 1}") {
                val html = zip.read(path)?.let(HtmlDoc::decode).orEmpty()
                HtmlDoc.read(html) { src ->
                    if (src.startsWith("data:") || src.contains("://") || imageBytes > 64L * 1024 * 1024) null
                    else zip.read(ZipBytes.resolve(path, decodeHref(src)), 16 * 1024 * 1024)?.also { imageBytes += it.size }
                }.blocks
            }
        }
        val meta = opf.child("metadata")
        val title = meta?.find("title")?.firstOrNull()?.deepText()?.trim()?.takeIf { it.isNotEmpty() }
        val author = meta?.find("creator")?.firstOrNull()?.deepText()?.trim()?.takeIf { it.isNotEmpty() }
        return RichDoc(sections, listOfNotNull(title, author).joinToString(" — ").takeIf { it.isNotEmpty() }, paged = true)
    }

    private fun decodeHref(h: String): String = runCatching { java.net.URLDecoder.decode(h.replace("+", "%2B"), "UTF-8") }.getOrDefault(h)
}

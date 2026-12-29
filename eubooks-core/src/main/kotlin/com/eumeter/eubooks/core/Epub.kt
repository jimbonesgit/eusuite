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
/** [keep]: the file is no fault of the person's and may open one day, so it stays in the library, said to be unreadable for now. */
class BookException(message: String, val keep: Boolean = false) : Exception(message)

/**
 * AN EPUB (2 or 3), read the way the format says: META-INF/container.xml names
 * the package file; its manifest lists the files, its spine their reading
 * order; the contents come from the EPUB 3 navigation page or the EPUB 2 NCX.
 * Chapters are read when first asked for and kept.
 *
 * Nothing in the book is run or fetched: scripts and styles are left out, an
 * outside link is kept as a link for the person to choose to open.
 */
class Epub private constructor(private val zip: ZipFile) : Book {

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
    override val fixed: Boolean
    /** Right to left: the next page is on the left (Arabic, Hebrew, a Japanese book set in columns). */
    override val rtl: Boolean
    /** What the file says of itself beyond its title, as it stands there ([BookNames] decides what the shelf shows). */
    val details: Details
    /** The series the book's own details name, if any. */
    val series: BookNames.Series?
    private val coverNamed: List<String>
    private val guideCover: String?
    /** Made by eubooks out of another kind of file: by which version of its converters ([EpubWriter.MADE]); 0 for a book that came as an EPUB. */
    val made: Int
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
        val meta = all.filter { local(it) in setOf("title", "creator", "contributor", "language", "meta") }
        language = meta.firstOrNull { local(it) == "language" }?.text()?.trim().orEmpty()
        // EPUB 3 says more about an element in <meta refines="#its-id" property="…">; EPUB 2 in opf: attributes on it
        val refines = meta.filter { local(it) == "meta" && it.hasAttr("refines") }.groupBy { it.attr("refines").removePrefix("#") }
        fun refined(e: Element, property: String) = refines[e.attr("id")].orEmpty().firstOrNull { it.attr("property") == property }?.text()?.trim().orEmpty()
        fun attrOf(e: Element, name: String) = e.attributes().firstOrNull { it.key.substringAfter(':').equals(name, true) }?.value?.trim().orEmpty()
        val titles = meta.filter { local(it) == "title" && it.text().isNotBlank() }
        // of several titles the main one; a subtitle is kept beside it
        val main = titles.firstOrNull { refined(it, "title-type") == "main" } ?: titles.firstOrNull { refined(it, "title-type").isEmpty() } ?: titles.firstOrNull()
        title = main?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        fun creatorsOf(tag: String) = meta.filter { local(it) == tag }.map { e ->
            BookNames.Creator(e.text().trim(), attrOf(e, "file-as").ifEmpty { refined(e, "file-as") }, attrOf(e, "role").ifEmpty { refined(e, "role") })
        }
        // a creator said only in a <meta> (dcterms:creator, or a converter's own "author")
        val inMeta = meta.filter { local(it) == "meta" && !it.hasAttr("refines") && (it.attr("property") in setOf("dcterms:creator", "dc:creator") || it.attr("name").lowercase() in setOf("author", "dc.creator", "dcterms.creator")) }
            .map { BookNames.Creator(it.text().trim().ifEmpty { it.attr("content").trim() }) }
        val creators = creatorsOf("creator").ifEmpty { inMeta } + creatorsOf("contributor").filter { it.role.lowercase() == "aut" }
        fun first(tag: String) = all.firstOrNull { local(it) == tag && it.parent()?.let { p -> local(p) } == "metadata" }?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        details = Details(title, titles.firstOrNull { refined(it, "title-type") == "subtitle" }?.text()?.trim().orEmpty(), creators,
            first("publisher"), first("date"), Jsoup.parse(first("description")).text().trim(), language)
        authors = BookNames.authors(creators, language = language).first
        // A SERIES, where the book's own details name one: EPUB 3's belongs-to-collection (of the kind "series", or of no
        // kind said) with its group-position; calibre's calibre:series and calibre:series_index
        series = meta.filter { local(it) == "meta" && it.attr("property") == "belongs-to-collection" && it.text().isNotBlank() }
            .firstOrNull { refined(it, "collection-type").let { t -> t.isEmpty() || t == "series" } }
            ?.let { BookNames.Series(it.text().replace(Regex("\\s+"), " ").trim(), refined(it, "group-position").trim().removeSuffix(".0")) }
            ?: meta.firstOrNull { local(it) == "meta" && it.attr("name").equals("calibre:series", true) && it.attr("content").isNotBlank() }?.let { s ->
                BookNames.Series(s.attr("content").replace(Regex("\\s+"), " ").trim(),
                    meta.firstOrNull { local(it) == "meta" && it.attr("name").equals("calibre:series_index", true) }?.attr("content")?.trim()?.removeSuffix(".0").orEmpty())
            }

        manifest = all.filter { local(it) == "item" }.associate {
            it.attr("id") to Item(resolve(opfDir, it.attr("href")), it.attr("media-type"), it.attr("properties"))
        }
        fixed = meta.any { local(it) == "meta" && it.attr("property") == "rendition:layout" && it.text().trim() == "pre-paginated" }
        made = meta.firstOrNull { local(it) == "meta" && it.attr("name") == "eubooks-made" }?.attr("content")?.toIntOrNull() ?: 0
        val spineEl = all.firstOrNull { local(it) == "spine" }
        rtl = spineEl?.attr("page-progression-direction").equals("rtl", true)
        val refs = all.filter { local(it) == "itemref" }
        // every spine item, linear or not: a "non-linear" one (notes, an answer key) is still part of the book
        spine = refs.mapNotNull { manifest[it.attr("idref")]?.takeIf { m -> m.type.contains("html") || m.type.isEmpty() }?.href }
        if (spine.isEmpty()) throw BookException("This EPUB lists no chapters to read.")
        navHref = manifest.values.firstOrNull { "nav" in it.properties.split(' ') }?.href
        ncxHref = spineEl?.attr("toc")?.let { manifest[it]?.href }
            ?: manifest.values.firstOrNull { it.type == "application/x-dtbncx+xml" }?.href
        // every way a book names its cover, in the order they are trusted ([cover] takes the first that is a picture)
        val named = ArrayList<String>()
        manifest.values.firstOrNull { "cover-image" in it.properties.split(' ') }?.let { named += it.href }
        meta.filter { local(it) == "meta" && it.attr("name").equals("cover", true) }.map { it.attr("content").trim() }.filter { it.isNotEmpty() }.forEach { c ->
            // the id of a manifest item, as the format says; often its path instead, a common mistake
            (manifest[c] ?: manifest.entries.firstOrNull { it.key.equals(c, true) }?.value)?.let { named += it.href }
            named += resolve(opfDir, c)
        }
        coverNamed = named
        guideCover = all.filter { local(it) == "reference" }.firstOrNull { it.attr("type").lowercase().let { t -> t == "cover" || "coverimage" in t || t == "other.ms-coverimage-standard" } }
            ?.attr("href")?.takeIf { it.isNotBlank() }?.let { resolve(opfDir, it).substringBefore('#') }
    }

    /** What the file says of itself. [said]: its own title; [creators]: everyone it names, with their roles. */
    class Details(val said: String, val subtitle: String, val creators: List<BookNames.Creator>, val publisher: String, val date: String,
        val description: String, val language: String)

    /** The title and author the NCX gives (EPUB 2's contents file): often right where the package's own are a leftover. */
    val docTitle: String? by lazy { ncxWords("doctitle") }
    val docAuthor: String? by lazy { ncxWords("docauthor") }
    private fun ncxWords(tag: String): String? = runCatching {
        val doc = Jsoup.parse(decode(bytes(ncxHref ?: return null) ?: return null), "", Parser.xmlParser())
        doc.allElements.firstOrNull { it.tagName().substringAfter(':').lowercase() == tag }?.text()?.replace(Regex("\\s+"), " ")?.trim()?.ifEmpty { null }
    }.getOrNull()

    /**
     * The heading of the book's title page: among the first four parts, the first that is nearly only a heading
     * (under 600 letters in all, a picture or none). Null where the book has no such page: never a chapter's heading.
     */
    val titlePage: String? by lazy {
        runCatching {
            (0 until minOf(spine.size, 4)).firstNotNullOfOrNull { i ->
                val c = chapters[i]
                if (c.text.length > 600) return@firstNotNullOfOrNull null
                c.blocks.filterIsInstance<Para>().firstOrNull { it.kind == ParaKind.H1 || it.kind == ParaKind.H2 }?.text?.replace('\n', ' ')?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.length in 2..200 }
            }
        }.getOrNull()
    }

    /** The book's names as the shelf shows them ([BookNames]). [fileName]: the person's own file, for a book that does not say. */
    fun named(fileName: String): BookNames.Named {
        val (people, sort) = BookNames.authors(details.creators, listOfNotNull(docAuthor), language)
        val (t, from) = BookNames.title(details.said, people + details.creators.map { it.name }, docTitle, { titlePage }, fileName)
        return BookNames.Named(BookNames.shown(t, language), people, sort, from, details.said)
    }

    // ── the cover ───────────────────────────────────────────────────────────

    /**
     * THE COVER, however the book names it (Jim, 2026-12-23: "some books the front page is not being pulled out as cover
     * as it should despite there being one"). In this order, the first that IS a picture (known by its first bytes, never
     * by its name or the kind the book claims): the manifest's `cover-image` (EPUB 3); `<meta name="cover">` (EPUB 2), its
     * content read as an id and, as many books wrongly write it, as a path; the guide's cover reference; the navigation
     * page's `epub:type="cover"` landmark; a manifest picture whose id or name says cover; a file named cover.jpg / .jpeg /
     * .png / .gif / .webp anywhere in the book; the first part of the book when it is a page of one picture (as Calibre
     * writes it, an <img> or an <svg><image>). Where one of these is a page and not a picture, the page's first picture is
     * taken; where it is an SVG drawing, the picture it holds.
     */
    override val cover: String? by lazy { runCatching { findCover() }.getOrNull() }

    private fun findCover(): String? {
        val tried = HashSet<String>()
        fun picture(path: String?, depth: Int = 0): String? {
            val p = path?.substringBefore('#')?.takeIf { it.isNotEmpty() } ?: return null
            if (!tried.add(p.lowercase()) || depth > 2) return null
            val name = entries[p.lowercase()] ?: return null
            val head = runCatching { zip.getInputStream(zip.getEntry(name)).use { s -> val b = ByteArray(512); var n = 0; while (n < b.size) { val r = s.read(b, n, b.size - n); if (r < 0) break; n += r }; b.copyOf(n) } }.getOrNull() ?: return null
            if (isPicture(head)) return name
            val words = String(head, Charsets.ISO_8859_1).lowercase()
            val low = p.lowercase()
            // a page (or an SVG drawing) that holds the cover: its first picture
            if ("<svg" in words || "<html" in words || "<?xml" in words || low.endsWith("html") || low.endsWith(".htm") || low.endsWith(".svg") || low.endsWith(".xml")) {
                val doc = Jsoup.parse(decode(bytes(name) ?: return null), "", Parser.xmlParser())
                val dir = name.substringBeforeLast('/', "")
                for (e in doc.allElements) {
                    val n = e.tagName().substringAfter(':').lowercase()
                    val src = when (n) { "img" -> e.attr("src"); "image" -> e.attr("xlink:href").ifEmpty { e.attr("href") }; else -> "" }
                    if (src.isNotEmpty() && !src.startsWith("data:")) picture(resolve(dir, src), depth + 1)?.let { return it }
                }
            }
            return null
        }
        for (c in coverNamed) picture(c)?.let { return it }
        picture(guideCover)?.let { return it }
        runCatching { nav("landmarks", false)?.allElements?.firstOrNull { it.tagName() == "a" && it.attr("epub:type").split(' ').contains("cover") }?.attr("href") }.getOrNull()
            ?.let { picture(resolve(navHref.orEmpty().substringBeforeLast('/', ""), it)) }?.let { return it }
        fun stem(path: String) = path.substringAfterLast('/').substringBeforeLast('.').lowercase()
        val pictures = manifest.entries.filter { (_, m) -> m.type.startsWith("image/") || m.href.substringAfterLast('.').lowercase() in PICTURE_KINDS }
        (pictures.firstOrNull { stem(it.value.href) == "cover" } ?: pictures.firstOrNull { it.key.lowercase().let { id -> id == "cover" || id == "cover-image" || id == "coverimage" } }
            ?: pictures.firstOrNull { "cover" in stem(it.value.href) || "cover" in it.key.lowercase() })?.let { picture(it.value.href) }?.let { return it }
        entries.keys.filter { stem(it) == "cover" && it.substringAfterLast('.') in PICTURE_KINDS }.minByOrNull { it.count { c -> c == '/' } }?.let { picture(it) }?.let { return it }
        // the book's first page, when it is one picture and next to no words
        chapters.firstOrNull()?.let { c ->
            val pics = c.blocks.filterIsInstance<Picture>()
            if (pics.size == 1 && c.text.length < 80) picture(pics[0].src)?.let { return it }
        }
        return null
    }

    private val loaded = arrayOfNulls<Chapter>(spine.size)

    override val chapters: List<Chapter> = object : AbstractList<Chapter>() {
        override val size: Int get() = spine.size
        override fun get(index: Int): Chapter = loaded[index] ?: synchronized(loaded) {
            loaded[index] ?: readChapter(spine[index]).also { loaded[index] = it }
        }
    }

    private val sheets = HashMap<String, Css>()

    private fun readChapter(href: String): Chapter {
        val raw = bytes(href) ?: return Chapter(href, listOf(Para("(This chapter's file is missing from the book.)")), emptyMap())
        return XhtmlReader.read(decode(raw), href) { sheets.getOrPut(it) { bytes(it)?.let { b -> Css.read(decode(b)) } ?: Css.NONE } }
    }

    override fun resource(path: String): ByteArray? = runCatching { bytes(path) }.getOrNull()

    private val ownToc: List<TocEntry> by lazy { (runCatching { readNav() }.getOrNull() ?: emptyList()).ifEmpty { runCatching { readNcx() }.getOrNull() ?: emptyList() } }
    override val toc: List<TocEntry> by lazy { ownToc.ifEmpty { headings() } }
    override val tocMade: Boolean get() = ownToc.isEmpty() && toc.isNotEmpty()

    /**
     * A book that brings no list of contents is still got about in: each part's first heading (h1 to h3, a line of
     * at most 120 letters) stands for it. Fewer than two such headings are no list.
     */
    private fun headings(): List<TocEntry> {
        val out = ArrayList<TocEntry>()
        for (c in chapters.indices) {
            val ch = runCatching { chapters[c] }.getOrNull() ?: continue
            val i = ch.blocks.indexOfFirst { it is Para && (it.kind == ParaKind.H1 || it.kind == ParaKind.H2 || it.kind == ParaKind.H3) && it.text.isNotBlank() }
            if (i < 0) continue
            val t = ch.blocks[i].text.replace(Regex("\\s+"), " ").trim()
            if (t.length <= 120) out += TocEntry(t, c, ch.starts[i], 0)
        }
        return if (out.size >= 2) out else emptyList()
    }

    override fun locate(target: String): Pair<Int, Int>? {
        val path = target.substringBefore('#')
        val frag = target.substringAfter('#', "")
        val i = spine.indexOfFirst { it.equals(path, ignoreCase = true) }
        if (i < 0) return null
        return i to (if (frag.isEmpty()) 0 else chapters[i].ids[frag] ?: 0)
    }

    override val pages: List<PageMark> by lazy { runCatching { readPages() }.getOrNull() ?: emptyList() }

    override val locations: List<PageMark> by lazy {
        runCatching {
            val dir = navHref.orEmpty().substringBeforeLast('/', "")
            nav("kindle-locations", false)?.allElements.orEmpty().filter { it.tagName() == "a" && it.text().trim().toIntOrNull() != null }
                .mapNotNull { a -> locate(resolve(dir, a.attr("href")))?.let { (c, o) -> PageMark(a.text().trim(), c, o) } }
        }.getOrNull() ?: emptyList()
    }

    /** The navigation page's list of that kind ("toc", "page-list"), and the folder its links start from. */
    private fun nav(kind: String, orFirst: Boolean): Element? {
        val doc = Jsoup.parse(decode(bytes(navHref ?: return null) ?: return null), "", Parser.xmlParser())
        val navs = doc.allElements.filter { it.tagName().substringAfter(':') == "nav" }
        return navs.firstOrNull { it.attr("epub:type").split(' ').contains(kind) } ?: if (orFirst) navs.firstOrNull() else null
    }

    private fun readPages(): List<PageMark> {
        val dir = navHref.orEmpty().substringBeforeLast('/', "")
        val links = nav("page-list", false)?.allElements.orEmpty().filter { it.tagName() == "a" }.map { it.text().trim() to resolve(dir, it.attr("href")) }
            .ifEmpty {
                // EPUB 2: the NCX's pageList
                val href = ncxHref ?: return emptyList()
                val doc = Jsoup.parse(decode(bytes(href) ?: return emptyList()), "", Parser.xmlParser())
                doc.allElements.filter { it.tagName().endsWith("pageTarget") }.map { t ->
                    t.allElements.firstOrNull { it.tagName().lowercase().endsWith("navlabel") }?.text()?.trim().orEmpty() to
                        resolve(href.substringBeforeLast('/', ""), t.allElements.firstOrNull { it.tagName().lowercase().endsWith("content") }?.attr("src").orEmpty())
                }
            }
        // a chapter's ids are only known once it is read: this reads the whole book, so it is asked for off the screen's thread
        return links.filter { it.first.isNotEmpty() }.mapNotNull { (l, t) -> locate(t)?.let { (c, o) -> PageMark(l, c, o) } }.sortedWith(compareBy({ it.chapter }, { it.offset }))
    }

    private fun readNav(): List<TocEntry> {
        val href = navHref ?: return emptyList()
        val nav = nav("toc", true) ?: return emptyList()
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
        private val PICTURE_KINDS = setOf("jpg", "jpeg", "jpe", "png", "gif", "webp", "bmp")

        /** A raster picture, by how its bytes begin: JPEG, PNG, GIF, WebP, BMP. */
        fun isPicture(b: ByteArray): Boolean {
            fun at(i: Int) = if (i < b.size) b[i].toInt() and 0xFF else -1
            return (at(0) == 0xFF && at(1) == 0xD8) || (at(0) == 0x89 && at(1) == 0x50 && at(2) == 0x4E && at(3) == 0x47) ||
                (at(0) == 0x47 && at(1) == 0x49 && at(2) == 0x46) || (at(0) == 0x42 && at(1) == 0x4D && b.size > 26) ||
                (at(0) == 0x52 && at(1) == 0x49 && at(2) == 0x46 && at(3) == 0x46 && at(8) == 0x57 && at(9) == 0x45 && at(10) == 0x42 && at(11) == 0x50)
        }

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

    fun read(xhtml: String, href: String, sheet: (String) -> Css = { Css.NONE }): Chapter {
        val doc = Jsoup.parse(xhtml, "", Parser.xmlParser())
        val body = doc.allElements.firstOrNull { name(it) == "body" } ?: doc
        val dir = href.substringBeforeLast('/', "")
        // what the book's own styles say of a class: only slant, weight, middle and raised; never the words themselves
        val css = Css.join(doc.allElements.mapNotNull { e ->
            when (name(e)) {
                "link" -> if (e.attr("rel").contains("stylesheet", true) || e.attr("href").endsWith(".css", true)) sheet(Epub.resolve(dir, e.attr("href"))) else null
                "style" -> Css.read(e.wholeText().ifEmpty { e.data() })
                else -> null
            }
        })
        val blocks = ArrayList<Block>()
        val ids = HashMap<String, Int>()
        val text = StringBuilder()
        val styles = ArrayList<Style>()
        // readings over words (ruby), at their place in the paragraph being gathered; where the words they stand over begin
        val rubies = ArrayList<Ruby>()
        var rubyFrom = -1
        var open: Open? = null
        var chapterLength = 0                       // length of text of blocks already closed, with their "\n"s
        // ids met inside the paragraph being gathered, at their place in its untrimmed text; settled by flush()
        val pendingIds = ArrayList<Pair<String, Int>>()
        // TABLES: the outermost table being read, its rows and the cell the words now go to. A table inside a cell is
        // not a table of its own: its rows are lines of that cell.
        val tables = ArrayList<TableShape>()
        var tableDepth = 0; var tableDir: Boolean? = null
        var rows: ArrayList<Pair<ArrayList<CellB>, Boolean>>? = null
        var cell: CellB? = null; var cellFrom = 0
        // cells closed while their row's paragraph is still being gathered, at their place in its untrimmed text
        val pendingParts = ArrayList<Triple<CellB, Int, Int>>()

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
                cell?.let { pendingParts += Triple(it, cellFrom, text.length) }
                for ((c, a0, b0) in pendingParts) {
                    var a = (a0 - s).coerceIn(0, t.length); var b = (b0 - s).coerceIn(0, t.length)
                    while (a < b && t[a] == ' ') a++
                    while (b > a && (t[b - 1] == ' ' || t[b - 1] == '\n')) b--
                    if (b > a) c.parts += CellPart(blocks.size, a, b)
                }
                val rb = rubies.mapNotNull { r -> val a = (r.start - s).coerceIn(0, t.length); val b = (r.end - s).coerceIn(0, t.length); if (b > a) Ruby(a, b, r.text) else null }
                val p = Para(t, st, o.kind, o.depth, o.center, o.marker, rb)
                chapterLength = at + t.length
                blocks += p
            }
            // an empty paragraph's ids wait for whatever comes next
            text.setLength(0); styles.clear(); rubies.clear(); rubyFrom = -1; open = null
            pendingParts.clear(); cellFrom = 0
        }

        fun addBlock(b: Block) {
            flush()
            val at = nextStart()
            for ((id, _) in pendingIds) ids.putIfAbsent(id, at)
            pendingIds.clear()
            chapterLength = at + b.text.length
            cell?.let { it.parts += CellPart(blocks.size, 0, b.text.length) }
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
                        // A READING OVER WORDS (ruby): the reading (rt) is kept beside the text, over the words since the
                        // ruby began or since the reading before it; the brackets a book gives for readers that cannot
                        // draw it (rp) are not words of the book
                        n == "rp" || n == "rtc" && rubyFrom < 0 -> return
                        n == "rt" -> {
                            val reading = node.text().trim()
                            if (rubyFrom in 0 until text.length && reading.isNotEmpty()) rubies += Ruby(rubyFrom, text.length, reading)
                            if (rubyFrom >= 0) rubyFrom = text.length
                            // (a reading outside any ruby is not a reading of anything: it is left out rather than run into the words)
                            return
                        }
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
                    val inner = ctx.child(n, node, dir, css, href)
                    if (isBlock) {
                        flush()
                        if (n == "ol" || n == "ul") inner.counter = node.attr("start").toIntOrNull()?.minus(1) ?: 0
                        if (n == "li") {
                            ctx.counter++
                            inner.marker = if (ctx.ordered) "${ctx.counter}." else "•"
                        }
                    }
                    val outer = tableDepth == (if (n == "table") 0 else 1)
                    var mine: CellB? = null
                    when (n) {
                        "table" -> { if (outer) { rows = ArrayList(); tableDir = dirOf(node) }; tableDepth++ }
                        "tr" -> if (outer) rows?.add(ArrayList<CellB>() to (node.parent()?.let { name(it) } == "thead"))
                        "td", "th" -> if (outer && rows?.isNotEmpty() == true) {
                            mine = CellB(node.attr("colspan").trim().toIntOrNull() ?: 1, node.attr("rowspan").trim().toIntOrNull() ?: 1, n == "th")
                            cell = mine; cellFrom = text.length
                        }
                    }
                    val rubyWas = rubyFrom
                    if (n == "ruby") rubyFrom = text.length
                    for (ch in node.childNodes()) walk(ch, inner)
                    if (n == "ruby") rubyFrom = rubyWas
                    if (mine != null) {
                        pendingParts += Triple(mine, cellFrom, text.length)
                        rows?.lastOrNull()?.first?.add(mine); cell = null
                    }
                    if (n == "td" || n == "th") { if (open != null) text.append("   ") }
                    if (isBlock && n != "td" && n != "th") flush()
                    if (n == "table") {
                        tableDepth--
                        if (tableDepth == 0) { rows?.let { r -> shapeOf(r, tableDir, blocks)?.let { tables += it } }; rows = null }
                    }
                }
            }
        }

        walk(body, Ctx())
        flush()
        for ((id, _) in pendingIds) ids.putIfAbsent(id, chapterLength)
        return Chapter(href, blocks, ids, tables)
    }

    /** A cell while its table is read. */
    private class CellB(val colSpan: Int, val rowSpan: Int, val header: Boolean) { val parts = ArrayList<CellPart>() }

    /** What the table, or what holds it, says of its direction; null when nothing does. */
    private fun dirOf(e: Element): Boolean? {
        var x: Element? = e
        while (x != null) { when (x.attr("dir").lowercase()) { "rtl" -> return true; "ltr" -> return false }; x = x.parent() }
        return null
    }

    /**
     * The table read, as a shape; null when it is no table to draw as one: fewer than two cells side by side anywhere
     * (a table used to set a page out), or a block among its own that is in no cell (words written between the rows),
     * which would otherwise not be shown at all.
     */
    private fun shapeOf(rows: List<Pair<List<CellB>, Boolean>>, dir: Boolean?, blocks: List<Block>): TableShape? {
        val real = rows.filter { it.first.isNotEmpty() }
        if (real.none { it.first.size >= 2 || it.first.sumOf { c -> c.colSpan.coerceAtLeast(1) } >= 2 }) return null
        val covered = real.flatMap { r -> r.first.flatMap { c -> c.parts.map { it.block } } }.toSortedSet()
        if (covered.isEmpty()) return null
        val first = covered.first(); val last = covered.last()
        if (covered.size != last - first + 1) return null
        // its words' own direction where nothing says: the first letter that has one
        val rtl = dir ?: real.asSequence().flatMap { it.first.asSequence() }.flatMap { it.parts.asSequence() }
            .mapNotNull { p -> (blocks[p.block] as? Para)?.text?.substring(p.start, p.end) }
            .flatMap { it.asSequence() }.map { Character.getDirectionality(it) }
            .firstOrNull { it == Character.DIRECTIONALITY_LEFT_TO_RIGHT || it == Character.DIRECTIONALITY_RIGHT_TO_LEFT || it == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC }
            .let { it != null && it != Character.DIRECTIONALITY_LEFT_TO_RIGHT }
        return TableShape(first, last, real.map { (cells, head) ->
            TableRow(cells.map { TableCell(it.parts.toList(), it.colSpan.coerceIn(1, 64), it.rowSpan.coerceIn(1, 256), it.header) }, head || cells.all { it.header })
        }, rtl)
    }

    private fun name(e: Element) = e.tagName().substringAfter(':').lowercase()

    private fun Css.Look.put(c: Ctx) {
        center?.let { c.center = it }; bold?.let { c.bold = it }; italic?.let { c.italic = it }
        sup?.let { c.sup = it }; sub?.let { c.sub = it }; underline?.let { if (it) c.underline = true }
    }

    private class Ctx {
        var kind = ParaKind.BODY; var depth = 0; var center = false; var pre = false
        var bold = false; var italic = false; var mono = false; var sup = false; var sub = false
        var underline = false; var strike = false; var href: String? = null
        var marker = ""; var counter = 0; var ordered = false

        fun styled() = bold || italic || mono || sup || sub || underline || strike || href != null
        fun style(a: Int, b: Int) = Style(a, b, bold, italic, mono, sup, sub, underline, strike, href)

        fun child(n: String, e: Element, dir: String, css: Css, /** The chapter's own file: a link that is only "#place" leads into it. */ self: String): Ctx {
            val c = Ctx()
            c.kind = kind; c.depth = depth; c.center = center; c.pre = pre
            c.bold = bold; c.italic = italic; c.mono = mono; c.sup = sup; c.sub = sub
            c.underline = underline; c.strike = strike; c.href = href
            c.ordered = ordered
            // a list item's marker goes to its first paragraph only
            c.marker = marker; marker = ""
            val style = e.attr("style").lowercase().replace(" ", "")
            if (e.hasAttr("align")) c.center = e.attr("align").equals("center", true)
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
                // (a bare "#n3" is a place in this very file, a note at the chapter's foot and its way back: without the file's
                // name no chapter was found for it and a tap on the note's number did nothing)
                "a" -> e.attr("href").takeIf { it.isNotEmpty() }?.let { c.href = if (it.startsWith("#")) self + it else Epub.resolve(dir, it) }
            }
            css.of(n, e.classNames())?.put(c)
            if (style.isNotEmpty()) Css.Look.read(style).put(c)
            return c
        }
    }
}

/**
 * THE LITTLE OF A BOOK'S STYLE SHEETS THAT CARRIES MEANING: which classes are
 * slanted, bold, in the middle, raised or lowered. Typefaces, sizes, colours
 * and margins are the reader's own. Simple selectors only (".x", "p.x", "p").
 */
internal class Css(private val looks: Map<String, Look>) {
    class Look(val bold: Boolean?, val italic: Boolean?, val center: Boolean?, val sup: Boolean?, val sub: Boolean?, val underline: Boolean?) {
        fun and(o: Look?) = if (o == null) this else Look(o.bold ?: bold, o.italic ?: italic, o.center ?: center, o.sup ?: sup, o.sub ?: sub, o.underline ?: underline)
        val empty get() = bold == null && italic == null && center == null && sup == null && sub == null && underline == null
        companion object {
            fun read(body: String): Look {
                val d = body.lowercase().split(';').mapNotNull { val i = it.indexOf(':'); if (i < 0) null else it.substring(0, i).trim() to it.substring(i + 1).replace("!important", "").trim() }.toMap()
                val w = d["font-weight"]; val v = d["vertical-align"]; val f = d["font"].orEmpty().split(' ')
                return Look(
                    bold = w?.let { it == "bold" || it == "bolder" || (it.toIntOrNull() ?: 0) >= 600 } ?: if ("bold" in f) true else null,
                    italic = d["font-style"]?.let { it == "italic" || it.startsWith("oblique") } ?: if ("italic" in f) true else null,
                    center = d["text-align"]?.let { it == "center" },
                    sup = v?.let { it == "super" }, sub = v?.let { it == "sub" },
                    underline = (d["text-decoration"] ?: d["text-decoration-line"])?.let { "underline" in it })
            }
        }
    }

    fun of(tag: String, classes: Set<String>): Look? {
        if (looks.isEmpty()) return null
        // headings and quotes have their own look here; a sheet's word on a bare tag is heeded for the inline ones only
        var l: Look? = if (tag in INLINE) looks[tag] else null
        for (c in classes) { looks[".$c"]?.let { l = l?.and(it) ?: it }; looks["$tag.$c"]?.let { l = l?.and(it) ?: it } }
        return l
    }

    companion object {
        val NONE = Css(emptyMap())
        private val INLINE = setOf("span", "em", "i", "b", "strong", "cite", "dfn", "small")
        fun join(all: List<Css>): Css = when (all.size) { 0 -> NONE; 1 -> all[0]
            else -> Css(HashMap<String, Look>().also { m -> for (c in all) for ((k, v) in c.looks) m[k] = m[k]?.and(v) ?: v }) }

        fun read(text: String): Css {
            val s = text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            val out = HashMap<String, Look>()
            var i = 0
            while (i < s.length) {
                val open = s.indexOf('{', i); if (open < 0) break
                val head = s.substring(i, open).substringAfterLast(';').trim()
                if (head.startsWith("@media") || head.startsWith("@supports")) { i = open + 1; continue }      // the rules inside are read as any others
                val close = s.indexOf('}', open); if (close < 0) break
                if (!head.startsWith("@")) {
                    val l = Look.read(s.substring(open + 1, close))
                    if (!l.empty) for (sel in head.trimStart('}', ' ', '\n', '\r', '\t').split(',')) sel.trim().takeIf { SIMPLE.matches(it) }?.let { k -> val key = k.substringBefore('.').lowercase() + if ('.' in k) "." + k.substringAfter('.') else ""; out[key] = out[key]?.and(l) ?: l }
                }
                i = close + 1
            }
            return Css(out)
        }
        private val SIMPLE = Regex("[A-Za-z][A-Za-z0-9]*|[A-Za-z][A-Za-z0-9]*\\.[A-Za-z0-9_-]+|\\.[A-Za-z0-9_-]+")
    }
}

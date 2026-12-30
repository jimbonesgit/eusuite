package com.eumeter.eubooks.core

import java.io.File
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * THE DISK REFUSED (full, a folder that cannot be written), which says nothing of the book that was being read: never kept
 * as a fault of the book's, never taken for done (the fourth walk: a book met on such a day was "damaged" for good).
 */
class CantWrite(cause: java.io.IOException) : java.io.IOException(cause.message, cause)

/** What [write] writes to the disk; its failure is the disk's ([CantWrite]). */
inline fun <T> cantWrite(write: () -> T): T = try { write() } catch (e: CantWrite) { throw e } catch (e: java.io.IOException) { throw CantWrite(e) }

/** A stream to the disk whose failures are known for what they are, whoever is reading at the same time. */
class Outward(private val to: java.io.OutputStream) : java.io.OutputStream() {
    override fun write(b: Int) = cantWrite { to.write(b) }
    override fun write(b: ByteArray, off: Int, len: Int) = cantWrite { to.write(b, off, len) }
    override fun flush() = cantWrite { to.flush() }
    override fun close() = cantWrite { to.close() }
}

/**
 * A BOOK OF ANOTHER KIND, MADE INTO AN EPUB OF OUR OWN (docs/EUBOOKS.md §6).
 * Every format is turned into this once, beside the person's file (which is
 * never changed), so one reader, one search, one kind of highlight and one
 * look serve them all.
 *
 * The result depends on the book's bytes only: no clock, no device, nothing
 * random. The same file gives the same book on the phone and the computer, and
 * a highlight's place means the same on both.
 */
class EpubWriter(out: OutputStream) : AutoCloseable {
    class Part(val path: String, val title: String)
    class Entry(val title: String, val target: String, val depth: Int)

    private val zip = ZipOutputStream(out)
    private val parts = ArrayList<String>()
    private val others = LinkedHashMap<String, String>()     // path → media type
    private val written = HashSet<String>()

    var title = ""
    var authors: List<String> = emptyList()
    var language = ""
    var cover: String? = null
    /** Whole pages as pictures and nothing to set anew (a comic, a scan): the reader shows them edge to edge. */
    var fixed = false
    val contents = ArrayList<Entry>()
    /** The printed book's pages: label → where it starts ("part3.xhtml#pg-12"). */
    val pages = ArrayList<Pair<String, String>>()
    /** Where Kindle's own locations begin in this book (a Kindle file knows): location → "part3.xhtml#k120". Read back by [Epub.locations]. */
    val locations = ArrayList<Pair<Int, String>>()

    init {
        val b = "application/epub+zip".toByteArray()
        zip.putNextEntry(ZipEntry("mimetype").apply { method = ZipEntry.STORED; size = b.size.toLong(); compressedSize = size; crc = CRC32().apply { update(b) }.value; time = EPOCH })
        zip.write(b); zip.closeEntry()
        put("META-INF/container.xml", """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""".toByteArray())
    }

    private fun put(path: String, bytes: ByteArray) {
        if (!written.add(path)) return
        zip.putNextEntry(ZipEntry(path).apply { time = EPOCH })
        zip.write(bytes); zip.closeEntry()
    }

    /** A chapter: [body] is what stands between <body> and </body>, well-formed. */
    fun part(path: String, body: String, head: String = "") {
        put(path, """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xmlns:xlink="http://www.w3.org/1999/xlink"><head><title></title>$head</head><body>$body</body></html>""".toByteArray())
        parts += path
    }

    /** A picture or a style sheet. Returns [path], for the chapter that shows it. */
    fun file(path: String, bytes: ByteArray, type: String = typeOf(bytes)): String {
        put(path, bytes); others[path] = type
        return path
    }

    fun has(path: String) = path in written

    override fun close() {
        if (parts.isEmpty()) part("part1.xhtml", "<p>(This book holds nothing that could be read.)</p>")
        val list = StringBuilder()
        // nested as EPUB 3 asks: an entry deeper than the one before it opens a list inside that one
        // (levels are told apart, never counted: under a part may stand chapters two levels down, all of them beside each other)
        val open = ArrayList<Int>()
        for (e in contents) {
            if (open.isEmpty() || e.depth > open.last()) { list.append("<ol>"); open += e.depth }
            else { while (open.size > 1 && open[open.size - 2] >= e.depth) { list.append("</li></ol>"); open.removeAt(open.lastIndex) }; list.append("</li>"); open[open.lastIndex] = e.depth }
            list.append("""<li><a href="${esc(e.target)}">${esc(e.title)}</a>""")
        }
        repeat(open.size) { list.append("</li></ol>") }
        val pageList = if (pages.isEmpty()) "" else pages.joinToString("", """<nav epub:type="page-list" hidden="hidden"><ol>""", "</ol></nav>") { (l, t) -> """<li><a href="${esc(t)}">${esc(l)}</a></li>""" }
        val locationList = if (locations.isEmpty()) "" else locations.joinToString("", """<nav epub:type="kindle-locations" hidden="hidden"><ol>""", "</ol></nav>") { (l, t) -> """<li><a href="${esc(t)}">$l</a></li>""" }
        put("nav.xhtml", """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title></title></head><body><nav epub:type="toc">$list</nav>$pageList$locationList</body></html>""".toByteArray())
        val opf = buildString {
            append("""<?xml version="1.0" encoding="utf-8"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">eubooks</dc:identifier>""")
            append("<dc:title>").append(esc(title)).append("</dc:title>")
            for (a in authors) append("<dc:creator>").append(esc(a)).append("</dc:creator>")
            append("<dc:language>").append(esc(language)).append("</dc:language>")
            append("""<meta name="eubooks-made" content="$MADE"/>""")
            if (fixed) append("""<meta property="rendition:layout">pre-paginated</meta>""")
            append("""</metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>""")
            parts.forEachIndexed { i, p -> append("""<item id="c$i" href="${esc(p)}" media-type="application/xhtml+xml"/>""") }
            others.entries.forEachIndexed { i, (p, t) -> append("""<item id="r$i" href="${esc(p)}" media-type="$t"${if (p == cover) """ properties="cover-image"""" else ""}/>""") }
            append("</manifest><spine>")
            parts.indices.forEach { append("""<itemref idref="c$it"/>""") }
            append("</spine></package>")
        }
        put("book.opf", opf.toByteArray())
        zip.close()
    }

    companion object {
        /** Raised whenever a converter reads better than before: the books it made are then made again. */
        const val MADE = 6
        private const val EPOCH = 315_532_800_000L + 86_400_000L      // a zip's own first day, whatever the time zone

        fun write(file: File, make: (EpubWriter) -> Unit) {
            cantWrite { file.parentFile?.mkdirs() }
            val tmp = File(file.parentFile, ".${file.name}.part")
            try {
                EpubWriter(cantWrite { Outward(tmp.outputStream()) }.buffered()).use(make)
                if (!tmp.renameTo(file)) cantWrite { tmp.copyTo(file, overwrite = true) }
            } finally { tmp.delete() }
        }

        fun esc(s: String): String {
            val sb = StringBuilder(s.length + 16)
            for (c in s) when {
                c == '&' -> sb.append("&amp;"); c == '<' -> sb.append("&lt;"); c == '>' -> sb.append("&gt;"); c == '"' -> sb.append("&quot;")
                c < ' ' && c != '\n' && c != '\t' -> {}                // what XML has no place for
                c == '\uFFFE' || c == '\uFFFF' -> {}
                else -> sb.append(c)
            }
            return sb.toString()
        }

        fun typeOf(b: ByteArray): String = when {
            b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "image/jpeg"
            b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() -> "image/png"
            b.size > 6 && b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte() && b[2] == 'F'.code.toByte() -> "image/gif"
            b.size > 12 && String(b, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "image/webp"
            b.size > 2 && b[0] == 'B'.code.toByte() && b[1] == 'M'.code.toByte() -> "image/bmp"
            else -> "application/octet-stream"
        }
        fun extOf(b: ByteArray): String? = when (typeOf(b)) { "image/jpeg" -> "jpg"; "image/png" -> "png"; "image/gif" -> "gif"; "image/webp" -> "webp"; "image/bmp" -> "bmp"; else -> null }
    }
}

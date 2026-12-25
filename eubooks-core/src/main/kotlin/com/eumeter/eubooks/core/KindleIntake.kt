package com.eumeter.eubooks.core

import org.jsoup.Jsoup
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * EVERYTHING A KINDLE CAN HAND OVER, recognised by what it holds rather than by
 * its name (docs/EUBOOKS.md, "Bring your Kindle"). One door: whatever the person
 * shares, drops or chooses comes through [KindleIntake.read], which says what it
 * is and what is in it.
 *
 * - the Kindle apps' Export notebook (HTML, one book) → [KindleNotebook]
 * - the e-reader's My Clippings.txt (every book on that e-reader) → [MyClippings]
 * - the e-reader's per-book Export Notes, the CSV that Amazon's email links to → [KindleCsv]
 * - the web notebook page (read.amazon.com/notebook) saved by the person from their own
 *   browser, or its words copied and pasted → [KindleWebNotebook]
 * - every book of that page in one file, saved by the helper the person runs on it in their
 *   own browser ("All books at once", off until switched on) → [KindleAllBooks]
 * - one passage shared from a Kindle app's selection → [KindleQuote]
 * - a book file (EPUB, PDF, MOBI, AZW… [BookFiles]) → a book for the library; a zip (a mail's attachments, a folder sent
 *   as one file) → what is inside it
 * - a Kindle book in several files (its .azw with .azw.res and .azw.md beside it) sent as one zip → one book ([KindleParts])
 * - what eubooks can't read is named and explained; no lock on a book is ever touched
 *
 * Nothing here fetches anything.
 */
object KindleIntake {

    enum class Format(val words: String) {
        NOTEBOOK("a Kindle app's export"),
        CLIPPINGS("a Kindle e-reader's My Clippings file"),
        CSV("a Kindle e-reader's notes file"),
        WEB("Kindle's website, one book"),
        WEB_ALL("Kindle's website, all books at once"),
        QUOTE("a passage shared from Kindle"),
        BOOK("a book"),
        NOT_READ("a file eubooks doesn't read"),
    }

    /** One thing that came in. [books] for Kindle notes; [bytes] the file itself, kept as it came. */
    class Piece(val name: String, val format: Format, val books: List<KindleBook>, val bytes: ByteArray, val said: String) {
        val isNotes: Boolean get() = books.isNotEmpty() && format != Format.BOOK && format != Format.NOT_READ
    }

    private const val MAX_ENTRY = 64L shl 20

    fun read(name: String, bytes: ByteArray): List<Piece> {
        val lower = name.lowercase()
        if (isZip(bytes)) return readZip(name, bytes)
        when (lower.substringAfterLast('.', "")) {
            "apnx", "sdr", "res", "voucher", "yjr", "yjf", "phl" -> return listOf(Piece(name, Format.NOT_READ, emptyList(), bytes, "$name is something a Kindle keeps beside a book, not the book itself."))
            "azw", "azw3", "azw4", "mobi", "prc", "pdf", "fb2", "rtf", "kfx", "azw8", "doc", "cb7", "cbt" -> return listOf(Piece(name, Format.BOOK, emptyList(), bytes, "$name: a book."))
        }
        val text = decode(bytes)
        return listOf(readText(name, text, bytes))
    }

    /**
     * WHAT A FILE IS when it is neither a book nor Kindle's, in a word a person knows ("a picture"); empty when eubooks
     * cannot tell. Known by how the file begins first and by its name second. For the sentence that refuses it.
     */
    fun kindOf(name: String, bytes: ByteArray): String {
        val ext = name.lowercase().substringAfterLast('.', "")
        fun starts(vararg b: Int) = bytes.size >= b.size && b.indices.all { bytes[it] == b[it].toByte() }
        return when {
            starts(0xFF, 0xD8, 0xFF) || starts(0x89, 'P'.code, 'N'.code, 'G'.code) || starts('G'.code, 'I'.code, 'F'.code, '8'.code) ||
                ext in setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "tif", "tiff", "svg", "avif", "ico", "raw") -> "a picture"
            starts('I'.code, 'D'.code, '3'.code) || starts('O'.code, 'g'.code, 'g'.code, 'S'.code) || starts('f'.code, 'L'.code, 'a'.code, 'C'.code) ||
                ext in setOf("mp3", "m4a", "m4b", "aac", "ogg", "opus", "flac", "wav", "wma", "aax", "aa") -> "a sound file"
            ext in setOf("mp4", "m4v", "mkv", "mov", "avi", "webm", "wmv", "mpg", "mpeg") -> "a video"
            ext in setOf("xls", "xlsx", "ods", "csv", "tsv") -> "a table of figures"
            ext in setOf("ppt", "pptx", "odp") -> "a set of slides"
            starts(0x7F, 'E'.code, 'L'.code, 'F'.code) || starts('M'.code, 'Z'.code) || ext in setOf("exe", "msi", "apk", "deb", "rpm", "dmg", "appimage", "jar", "so", "dll") -> "a program"
            else -> ""
        }
    }

    /** The sentence for a file given as a book that is none (and is not Kindle's notes either). */
    fun notABook(name: String, bytes: ByteArray): String = kindOf(name, bytes).let { kind ->
        (if (kind.isEmpty()) "$name isn't a kind of book eubooks knows." else "$name is $kind, not a book.") + " Nothing was added. eubooks opens ${BookFiles.WORDS}."
    }

    /** Words the person pasted (the notebook page's text, a shared passage, a whole My Clippings). */
    fun readPasted(text: String): Piece = readText("Pasted", text, text.toByteArray())

    private fun readText(name: String, text: String, bytes: ByteArray): Piece {
        fun piece(f: Format, books: List<KindleBook>): Piece {
            val clips = books.sumOf { b -> b.clips.size }
            val said = when {
                books.isEmpty() || clips == 0 -> "$name looks like ${f.words}, but has no highlights or notes in it."
                books.size == 1 && f != Format.WEB_ALL -> "${books[0].title.ifBlank { "A book" }}: ${count(books[0].clips)} (${f.words})."
                else -> "${plural(books.size, "book")}, ${count(books.flatMap { it.clips })} (${f.words})."
            }
            return Piece(name, f, books, bytes, said)
        }
        val head = text.take(200_000)
        return when {
            KindleAllBooks.looksLike(head) -> piece(Format.WEB_ALL, KindleAllBooks.parse(text))
            head.contains("noteHeading", true) || head.contains("class=\"bookTitle\"", true) || head.contains("class='bookTitle'", true) ->
                piece(Format.NOTEBOOK, listOfNotNull(KindleNotebook.parse(text)))
            head.contains("kp-notebook", true) || head.contains("annotationHighlightHeader") ->
                piece(Format.WEB, listOfNotNull(KindleWebNotebook.parseHtml(text)))
            Regex("""(?m)^\s*={10}\s*$""").containsMatchIn(head) ->
                piece(Format.CLIPPINGS, MyClippings.parse(text))
            KindleCsv.looksLike(head) -> piece(Format.CSV, listOfNotNull(KindleCsv.parse(text)))
            KindleWebNotebook.looksLikeText(head) -> piece(Format.WEB, listOfNotNull(KindleWebNotebook.parseText(text)))
            else -> KindleQuote.parse(text)?.let { piece(Format.QUOTE, listOf(it)) }
                ?: Piece(name, Format.NOT_READ, emptyList(), bytes,
                    "$name isn't something from Kindle that eubooks knows. It reads the Kindle apps' Export notebook, My Clippings.txt, the e-reader's notes CSV, and the notebook page saved from a browser.")
        }
    }

    private fun count(clips: List<KindleClip>): String {
        val h = clips.count { it.kind == Kind.HIGHLIGHT }; val n = clips.count { it.kind == Kind.NOTE || it.note.isNotEmpty() }
        val b = clips.count { it.kind == Kind.BOOKMARK }
        return listOfNotNull(
            plural(h, "highlight"), if (n > 0) plural(n, "note") else null, if (b > 0) plural(b, "bookmark") else null,
        ).joinToString(", ")
    }

    fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

    private fun isZip(b: ByteArray) = b.size > 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte() && b[2] == 3.toByte() && b[3] == 4.toByte()

    private fun readZip(name: String, bytes: ByteArray): List<Piece> {
        val entries = ArrayList<Pair<String, ByteArray>>()
        val large = ArrayList<String>()
        var isEpub = false
        var kindleParts = false
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.name.equals("mimetype", true) || e.name.equals("META-INF/container.xml", true)) isEpub = true
                    if (e.isDirectory || entries.size >= 400) continue
                    val n = e.name.lowercase()
                    if (KindleParts.isSide(e.name) && !n.endsWith(".voucher")) kindleParts = true
                    val wanted = n.endsWith(".html") || n.endsWith(".htm") || n.endsWith(".txt") || n.endsWith(".csv") ||
                        listOf(".epub", ".pdf", ".mobi", ".azw", ".azw3", ".azw4", ".prc", ".fb2", ".docx", ".odt", ".rtf", ".cbz", ".kfx", ".azw8", ".doc", ".cb7", ".cbt").any { n.endsWith(it) }
                    if (!wanted) continue
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(1 shl 16)
                    var total = 0L
                    while (true) { val k = z.read(buf); if (k < 0) break; total += k; if (total > MAX_ENTRY) break; out.write(buf, 0, k) }
                    if (total > MAX_ENTRY) { large += e.name.substringAfterLast('/'); continue }   // never a part of a book
                    entries += e.name to out.toByteArray()
                }
            }
        }
        if (isEpub || name.endsWith(".epub", true)) return listOf(Piece(name, Format.BOOK, emptyList(), bytes, "$name: a book."))
        // a Kindle book in its several files: together they are the book
        if (kindleParts || name.endsWith(".kfx-zip", true)) return listOf(Piece(if (name.endsWith(".kfx-zip", true)) name else name.substringBeforeLast('.') + ".kfx-zip", Format.BOOK, emptyList(), bytes, "$name: a Kindle book in its files."))
        // a book of another kind that is a zip itself
        if (Regex("""\.(docx|docm|odt|cbz|fbz|fb2\.zip)$""").containsMatchIn(name.lowercase())) return listOf(Piece(name, Format.BOOK, emptyList(), bytes, "$name: a book."))
        val tooLarge = large.map { Piece(it, Format.NOT_READ, emptyList(), ByteArray(0), "$it is too large to be read inside $name: take it out of the zip and add it by itself.") }
        val inside = (tooLarge + entries.flatMap { (n, b) -> read(n.substringAfterLast('/'), b) }.filter { it.format != Format.NOT_READ })
            // the e-reader's mail brings the same notes twice, as a CSV and as a PDF: the PDF is no book
            .let { all -> if (all.any { it.isNotes }) all.filter { it.format != Format.BOOK || !it.name.endsWith(".pdf", true) } else all }
        return inside.ifEmpty { listOf(Piece(name, Format.NOT_READ, emptyList(), bytes, "Nothing from Kindle was found inside $name.")) }
    }

    /** UTF-8 (with or without its byte-order mark), or UTF-16 when it starts with one. */
    fun decode(b: ByteArray): String = when {
        b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16LE)
        b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> String(b, 2, b.size - 2, Charsets.UTF_16BE)
        else -> String(b, Charsets.UTF_8).removePrefix("﻿")
    }
}

/**
 * THE E-READER'S PER-BOOK "EXPORT NOTES": Amazon emails links to a PDF and a CSV
 * of that book's notes (capped like the apps' export). The CSV, as written by the
 * e-reader (to be checked against a real one, docs/EUBOOKS.md):
 *
 * ```
 * "Your Kindle Notes For:",,,
 * "Pride and Prejudice",,,
 * "by Jane Austen",,,
 * "Free Kindle instant preview:",,,
 * "https://a.co/…",,,
 * "----------------------------------------------",,,
 * ,,,
 * "Annotation Type","Location","Starred?","Annotation"
 * "Highlight (Yellow)","Location 62","","It is a truth universally acknowledged…"
 * "Note","Location 63","","my note"
 * ```
 * Read by structure: the header row is the one before the rows whose second cell
 * holds a location or page; the title is the first line after the banner.
 */
object KindleCsv {
    const val SOURCE = "kindle-csv"

    fun looksLike(head: String): Boolean =
        (head.contains("Annotation Type", true) || head.contains("\"Your Kindle Notes For", true) || head.contains("Starred?")) &&
            Regex("""",\s*"|^[^\n,]*,[^\n]*,""", RegexOption.MULTILINE).containsMatchIn(head)

    fun parse(text: String): KindleBook? {
        val rows = rows(text.removePrefix("﻿"))
        val header = rows.indexOfFirst { r -> r.size >= 3 && r.any { it.contains("Annotation", true) } && r.any { it.contains("Location", true) || it.contains("Type", true) } }
            .takeIf { it >= 0 } ?: rows.indexOfFirst { r -> r.size >= 3 && r.getOrNull(1)?.let { KindleWords.location(it) != null || KindleWords.page(it) != null } == true } - 1
        if (header < -1) return null
        val banner = rows.take(maxOf(header, 0)).map { it.firstOrNull()?.trim().orEmpty() }.filter { it.isNotEmpty() && !it.startsWith("---") && !it.startsWith("http") }
        // "Your Kindle Notes For:" then the title, then "by …"
        val afterBanner = banner.dropWhile { it.endsWith(":") && it.contains("Kindle", true) }
        val title = afterBanner.firstOrNull { !it.endsWith(":") } ?: ""
        val author = afterBanner.firstOrNull { it.startsWith("by ", true) }?.substring(3)?.trim() ?: ""
        val cols = rows.getOrNull(header).orEmpty().map { it.lowercase() }
        val typeCol = cols.indexOfFirst { it.contains("type") }.takeIf { it >= 0 } ?: 0
        val locCol = cols.indexOfFirst { it.contains("location") || it.contains("page") }.takeIf { it >= 0 } ?: 1
        val textCol = cols.indexOfLast { it.contains("annotation") && !it.contains("type") }.takeIf { it >= 0 } ?: 3
        val clips = ArrayList<KindleClip>()
        for (r in rows.drop(header + 1)) {
            val type = r.getOrNull(typeCol)?.trim().orEmpty()
            val body = r.getOrNull(textCol)?.trim().orEmpty()
            if (type.isEmpty() && body.isEmpty()) continue
            val where = r.getOrNull(locCol).orEmpty()
            val loc = KindleWords.location(where) ?: Regex("""^\s*(\d+)\s*$""").find(where)?.let { it.groupValues[1].toInt() to null }
            val colour = Regex("""\(\s*(\w+)\s*\)""").find(type)?.groupValues?.get(1)?.lowercase() ?: ""
            val kind = KindleWords.kindOf(type, body.isNotEmpty())
            clips += KindleClip(kind = kind, text = body, colour = if (kind == Kind.HIGHLIGHT) colour else "",
                page = KindleWords.page(where) ?: "", locStart = loc?.first, locEnd = loc?.second,
                source = SOURCE, seq = clips.size, maybeCut = kind == Kind.HIGHLIGHT)
        }
        if (title.isEmpty() && clips.isEmpty()) return null
        return KindleBook(title, author, clips)
    }

    /** RFC 4180 rows: quoted cells with "" inside, line ends inside quotes kept. */
    internal fun rows(s: String): List<List<String>> {
        val out = ArrayList<List<String>>()
        var row = ArrayList<String>(); val cell = StringBuilder()
        var quoted = false; var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                quoted && c == '"' && i + 1 < s.length && s[i + 1] == '"' -> { cell.append('"'); i++ }
                c == '"' -> quoted = !quoted
                !quoted && c == ',' -> { row += cell.toString(); cell.clear() }
                !quoted && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && i + 1 < s.length && s[i + 1] == '\n') i++
                    row += cell.toString(); cell.clear(); out += row; row = ArrayList()
                }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); out += row }
        return out
    }
}

/**
 * THE WEB NOTEBOOK (read.amazon.com/notebook): every Kindle-store book with its
 * highlights, one book shown at a time, no export button. eubooks never fetches it
 * (no automated requests, no logged-in page read by us); the person may save the
 * page from their own browser ("Save page as…") or copy its words, and hand that
 * over. The page as it is built (as read by open-source tools that read it; to be
 * checked against a saved page, docs/EUBOOKS.md):
 *
 * ```
 * <h3 class="… kp-notebook-metadata">Pride and Prejudice</h3>
 * <p class="… kp-notebook-metadata">By: Jane Austen</p>
 * <div id="kp-notebook-annotations">
 *   <div class="a-row a-spacing-base">
 *     <span id="annotationHighlightHeader">Yellow highlight | Location: 1,234</span>
 *     <input id="kp-annotation-location" value="1234">
 *     <div class="kp-notebook-highlight kp-notebook-highlight-yellow"><span id="highlight">…</span></div>
 *     <div id="note-…"><span id="note">my note</span></div>
 * ```
 * Copied as words, each entry reads "Yellow highlight | Location: 1,234", "Options",
 * the words, and "Note:" with the note.
 */
object KindleWebNotebook {
    const val SOURCE = "kindle-web"

    private val HEADER = Regex("""(?i)^\s*(?:(\w+)\s+highlight|highlight\s*\((\w+)\)|(note)|(bookmark))\s*\|\s*(location|page)\s*:?\s*([\d.,]+|[ivxlcdm]+)""")

    fun parseHtml(html: String): KindleBook? {
        val doc = Jsoup.parse(html)
        val title = doc.select("h3.kp-notebook-metadata").firstOrNull()?.text()?.trim()
            ?: doc.select(".kp-notebook-metadata").firstOrNull()?.text()?.trim() ?: ""
        val author = doc.select("p.kp-notebook-metadata").firstOrNull { !it.text().startsWith("Last accessed", true) }
            ?.text()?.trim()?.removePrefix("By:")?.removePrefix("by:")?.trim() ?: ""
        val root = doc.getElementById("kp-notebook-annotations") ?: doc.body()
        // each entry is the row around its header (ids repeat on every entry: the page is built that way)
        val rows = root.select("[id=annotationHighlightHeader], [id=annotationNoteHeader]").mapNotNull { h ->
            h.parents().firstOrNull { it.hasClass("a-row") && it.hasClass("a-spacing-base") } ?: h.parent()?.parent()
        }.distinct()
        val clips = ArrayList<KindleClip>()
        for (r in rows) {
            val header = (r.select("[id=annotationHighlightHeader]").firstOrNull() ?: r.select("[id=annotationNoteHeader]").firstOrNull())?.text()
                ?.replace('\u00A0', ' ')?.trim().orEmpty()
            val hl = r.select("[id=highlight]").firstOrNull()?.text()?.trim().orEmpty()
            val note = r.select("[id=note]").firstOrNull()?.text()?.trim().orEmpty()
            val locValue = r.select("[id=kp-annotation-location]").firstOrNull()?.attr("value")?.replace(",", "")?.toIntOrNull()
            val colour = r.select("[class*=kp-notebook-highlight-]").firstOrNull()?.classNames()
                ?.firstNotNullOfOrNull { Regex("""kp-notebook-highlight-(\w+)""").matchEntire(it)?.groupValues?.get(1) }
                ?: HEADER.find(header)?.groupValues?.get(1)?.lowercase().orEmpty()
            val (loc, page) = where(header, locValue)
            if (hl.isNotEmpty()) {
                clips += KindleClip(Kind.HIGHLIGHT, hl, colour = colour, page = page, locStart = loc, source = SOURCE, seq = clips.size, maybeCut = true, note = note)
            } else if (note.isNotEmpty()) {
                clips += KindleClip(Kind.NOTE, note, page = page, locStart = loc, source = SOURCE, seq = clips.size)
            }
        }
        if (title.isEmpty() && clips.isEmpty()) return null
        return KindleBook(title, author, clips)
    }

    fun looksLikeText(head: String): Boolean = head.lineSequence().any { HEADER.containsMatchIn(it) }

    fun parseText(text: String): KindleBook? {
        val lines = text.removePrefix("﻿").replace("\r\n", "\n").replace('\u00A0', ' ').lines().map { it.trim() }
        val first = lines.indexOfFirst { HEADER.containsMatchIn(it) }
        if (first < 0) return null
        // above the first entry: the title, "By: author", "Last accessed on …", "12 Highlights | 2 Notes"
        val top = lines.subList(0, first).filter { it.isNotEmpty() && !Regex("""(?i)^\d+\s+highlights?\b""").containsMatchIn(it) && !it.startsWith("Last accessed", true) }
        val byAt = top.indexOfLast { it.startsWith("By:", true) || it.startsWith("by ", true) }
        val author = if (byAt >= 0) top[byAt].substringAfter(':', top[byAt].substring(3)).trim() else ""
        val title = if (byAt > 0) top[byAt - 1] else if (byAt < 0) top.lastOrNull() ?: "" else ""
        val clips = ArrayList<KindleClip>()
        var i = first
        while (i < lines.size) {
            val m = HEADER.find(lines[i])
            if (m == null) { i++; continue }
            val (loc, page) = where(lines[i], null)
            val colour = (m.groupValues[1].ifEmpty { m.groupValues[2] }).lowercase()
            val isNote = m.groupValues[3].isNotEmpty()
            i++
            val body = StringBuilder(); val note = StringBuilder()
            var inNote = false
            while (i < lines.size && !HEADER.containsMatchIn(lines[i])) {
                val l = lines[i]
                when {
                    l.equals("Options", true) -> {}
                    l.startsWith("Note:", true) -> { inNote = true; l.substring(5).trim().let { if (it.isNotEmpty()) note.append(it) } }
                    l.isEmpty() -> {}
                    inNote -> { if (note.isNotEmpty()) note.append('\n'); note.append(l) }
                    else -> { if (body.isNotEmpty()) body.append('\n'); body.append(l) }
                }
                i++
            }
            if (isNote) {
                val n = (if (note.isNotEmpty()) note else body).toString()
                if (n.isNotEmpty()) clips += KindleClip(Kind.NOTE, n, page = page, locStart = loc, source = SOURCE, seq = clips.size)
            } else if (body.isNotEmpty()) {
                clips += KindleClip(Kind.HIGHLIGHT, body.toString(), colour = colour, page = page, locStart = loc, source = SOURCE,
                    seq = clips.size, maybeCut = true, note = note.toString())
            }
        }
        return KindleBook(title, author, clips)
    }

    /** "Location: 1,234" → 1234; "Page: 12" → page "12". */
    private fun where(header: String, locValue: Int?): Pair<Int?, String> {
        val m = HEADER.find(header)
        val unit = m?.groupValues?.get(5)?.lowercase()
        val v = m?.groupValues?.get(6)?.replace(",", "")?.replace(".", "").orEmpty()
        return when (unit) {
            "location" -> (locValue ?: v.toIntOrNull()) to ""
            "page" -> locValue to v
            else -> locValue to ""
        }
    }
}

/**
 * ONE PASSAGE shared from a Kindle app's selection (Share on the selection bar):
 * the words in quotation marks, then the book ("from Title by Author" or
 * "— Title by Author"), often a link. The exact wording differs between the apps
 * and their versions (docs/EUBOOKS.md: to check), so only that shape is read: a
 * quotation at the start and "by" after it. No location: placed by its words.
 */
object KindleQuote {
    const val SOURCE = "kindle-share"

    private val OPEN = setOf('"', '“', '„', '«', '「', '\'', '‘')

    fun parse(text: String): KindleBook? {
        val t = text.trim()
        if (t.isEmpty() || t[0] !in OPEN) return null
        val close = listOf('"', '”', '“', '»', '」', '\'', '’').map { t.lastIndexOf(it) }.filter { it > 0 }
        val end = close.filter { c -> Regex("""(?i)\bby\b|\bvon\b|\bde\b|\bdi\b|\bpar\b""").containsMatchIn(t.substring(c)) }.minOrNull() ?: close.maxOrNull() ?: return null
        val quote = t.substring(1, end).trim()
        if (quote.length < 12) return null
        val rest = t.substring(end + 1).replace(Regex("""https?://\S+"""), " ").replace(Regex("""\s+"""), " ").trim()
        val m = Regex("""(?i)^(?:[-—–]\s*|from\s+|aus\s+|de\s+|da\s+)?["“]?(.+?)["”]?\s+(?:by|von|de|di|par)\s+(.+?)\.?(?:\s+(?:start reading|read it|leer|lesen|commencer).*)?$""").find(rest)
        val title = m?.groupValues?.get(1)?.trim()?.trimEnd(',').orEmpty()
        val author = m?.groupValues?.get(2)?.trim()?.trimEnd('.', ',').orEmpty()
        return KindleBook(title, author, listOf(KindleClip(Kind.HIGHLIGHT, quote, source = SOURCE, seq = 0)))
    }
}

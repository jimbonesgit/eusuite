package com.eumeter.eubooks.core

/**
 * WHAT COMES IN FROM KINDLE (docs/EUBOOKS.md §5), from either source, before it
 * is matched to a book or placed in it.
 *
 * [seq] is the entry's order in its file. In My Clippings that is the order
 * the person made them (an append-only log, so the newest of two versions is
 * the later one); in an app export it is reading order.
 */
data class KindleClip(
    val kind: Kind,
    val text: String,
    val colour: String = "",
    val page: String = "",
    val locStart: Int? = null,
    val locEnd: Int? = null,
    val added: String = "",
    val source: String,
    val seq: Int,
    /** The text may have been cut short by the publisher's export limit (app exports only). */
    val maybeCut: Boolean = false,
    /** For a highlight: the note the person wrote on it. */
    val note: String = "",
    /** Which of the files that were put together it is from, in the order they came ([KindleImport.merge]). */
    val turn: Int = 0,
    /** The same words at the same location once more in one export: 1, 2… (an export names each highlight once, so they are two). */
    val nth: Int = 0,
    /** What the files that came said of the same words, now and before: notes, colours, the words themselves. By them a later file's change is told from what another device brought. */
    val notes: Set<String> = emptySet(), val colours: Set<String> = emptySet(), val texts: Set<String> = emptySet(),
) {
    /** An export is all there was at that moment; an e-reader's My Clippings is a log that only grows. */
    val snapshot: Boolean get() = source != MyClippings.SOURCE

    val locationText: String get() = when {
        locStart == null -> ""
        locEnd == null || locEnd == locStart -> "$locStart"
        else -> "$locStart-$locEnd"
    }
}

/** [withheld]: highlights Kindle named without their words (the publisher's limit, [KindleWords.limit]). */
data class KindleBook(val title: String, val author: String, val clips: List<KindleClip>, val withheld: Int = 0)

/**
 * The words a Kindle writes, in the languages it speaks. Only the kind of an
 * entry and the page / location labels are read through words; everything else
 * is read from the file's structure, so a language missing here still imports
 * (an entry of unknown kind is a highlight when it has text, a bookmark when not).
 */
internal object KindleWords {
    val HIGHLIGHT = listOf("highlight", "markierung", "subrayado", "surlignement", "evidenziazione", "destaque",
        "markering", "ハイライト", "标注", "標註", "выделение", "zvýraznění", "podkreślenie", "vurgu")
    val NOTE = listOf("note", "notiz", "nota", "notitie", "メモ", "笔记", "筆記", "заметка", "poznámka", "notatka")
    val BOOKMARK = listOf("bookmark", "lesezeichen", "marcador", "signet", "segnalibro", "bladwijzer", "ブックマーク",
        "书签", "書籤", "закладка", "záložka", "zakładka", "yer işareti")
    val LOCATION = listOf("location", "loc.", "position", "posición", "emplacement", "posizione", "posição",
        "locatie", "位置", "позиция", "pozice", "pozycja", "konum")
    val PAGE = listOf("page", "seite", "página", "pagina", "ページ", "页", "頁", "страница", "stránka", "strona", "sayfa")

    fun kindOf(s: String, hasText: Boolean): Kind = named(s) ?: if (hasText) Kind.HIGHLIGHT else Kind.BOOKMARK

    /** The kind [s] names; null when it names none. */
    fun named(s: String): Kind? {
        val l = s.lowercase()
        // THE WORD THAT STANDS FIRST: an entry begins with what it is, and the chapter's name comes after ("Note - Highlights
        // of the Year > Page 5"). Of two at one place the longer.
        return listOf(Kind.HIGHLIGHT to HIGHLIGHT, Kind.BOOKMARK to BOOKMARK, Kind.NOTE to NOTE).flatMap { (k, ws) -> ws.mapNotNull { w -> l.indexOf(w).takeIf { it >= 0 }?.let { Triple(it, -w.length, k) } } }
            .minWithOrNull(compareBy({ it.first }, { it.second }))?.third
    }

    private val LIMITS = listOf("limit", "límite", "grenz", "上限", "制限", "限制")
    /** What a Kindle writes in place of the words past the publisher's limit ("<You have reached the clipping limit for this item>"), in any language: one line in its own brackets. */
    fun limit(s: String): Boolean = s.trim().lowercase().let { it.length in 8..200 && it.startsWith('<') && it.endsWith('>') && '\n' !in it && LIMITS.any { w -> w in it } }

    private val RANGE = Regex("""(\d+)(?:\s*[-–]\s*(\d+))?""")

    /**
     * Location range in [s]: "Location 180-181", "Position 180–81" (an abbreviated end means 180–181).
     * Only read after the location word (a page number can stand before it in the same text).
     */
    fun location(s: String): Pair<Int, Int?>? {
        val l = s.lowercase()
        // (the last such word that a number follows: "The Position of Women > Page 5 · Location 62")
        val at = located(l) ?: return null
        val m = RANGE.find(l, at) ?: return null
        val a = m.groupValues[1].toIntOrNull() ?: return null
        val bText = m.groupValues[2]
        val b = bText.toIntOrNull()?.let { endOf(a, bText) }
        return a to b
    }

    fun page(s: String): String? {
        val l = s.lowercase()
        // before the location word, so "Page 5 · Location 62" gives 5; the last page named with a number, so a chapter's name gives none
        val stop = located(l) ?: l.length
        var best: Pair<Int, String>? = null
        for (w in PAGE) { var i = l.indexOf(w); while (i >= 0 && i < stop) {
            val m = AFTER.find(l.substring(i + w.length, stop))?.groupValues?.get(1)
                // "12ページ", "第 12 页": the number stands before the word
                ?: if (w.any { it.code > 0x2E80 }) BEFORE.find(l.substring(0, i))?.groupValues?.get(1) else null
            if (m != null && (best == null || i > best!!.first)) best = i to m.trim()
            i = l.indexOf(w, i + 1) } }
        return best?.second
    }
    /** Where the last location word stands that a number follows. */
    private fun located(l: String): Int? { var at: Int? = null
        for (w in LOCATION) { var i = l.indexOf(w); while (i >= 0) { if (NUMBERED.containsMatchIn(l.substring(i + w.length)) && i > (at ?: -1)) at = i; i = l.indexOf(w, i + 1) } }
        return at }
    private val NUMBERED = Regex("""^s?[\s:.#°º-]*(?:n[or°º]\.?\s*)?[\s:.#]*\d""")
    private val AFTER = Regex("""(?i)^s?[\s:.#-]*(\d+(?:\s*[-–]\s*\d+)?|[ivxlcdm]+(?:\s*[-–]\s*[ivxlcdm]+)?)(?![\p{L}\d])""")
    private val BEFORE = Regex("""(\d+(?:\s*[-–]\s*\d+)?|\b[ivxlcdm]+)\s*$""")

    /** "180-81" → 181; "1180-9" → 1189; a full end stays as it is. */
    fun endOf(start: Int, endText: String): Int {
        val end = endText.toInt()
        if (end >= start) return end
        val s = start.toString()
        if (endText.length >= s.length) return end
        return (s.substring(0, s.length - endText.length) + endText).toInt()
    }
}

/**
 * THE E-READER'S MY CLIPPINGS.TXT ("Mis recortes.txt", …): entries separated by
 * a line of ten '=', each a title line, a details line, a blank line, the text.
 *
 * ```
 * Pride and Prejudice (Austen, Jane)
 * - Your Highlight on page 12 | Location 180-181 | Added on Monday, 4 March 2019 22:21:12
 *
 * It is a truth universally acknowledged…
 * ==========
 * ```
 * A Kindle in Japanese puts what it names first and the kind last, in a piece of its own or in the location's
 * (`- 12ページ|位置No. 30のメモ |作成日: 2024年3月4日月曜日 22:22:12`; the form as read by a published parser made for
 * such files, kanjieater/Smart-Japanese-Kindle-Highlights): so the kind is looked for in every piece but the date.
 * An append-only log: an extended highlight is written again and the old entry
 * stays, deleted ones stay too. That is sorted out in [KindleImport], not here.
 */
object MyClippings {
    fun parse(content: String): List<KindleBook> {
        val text = content.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n')
        val books = LinkedHashMap<Pair<String, String>, MutableList<KindleClip>>()
        var seq = 0
        for (raw in text.split(Regex("""(?m)^\s*={10}\s*$"""))) {
            val lines = raw.lines().dropWhile { it.isBlank() }.map { it.removePrefix("﻿") }
            if (lines.size < 2) continue
            val (title, author) = splitTitle(lines[0].trim())
            val details = lines[1].trim().removePrefix("-").trim()
            val body = lines.drop(2).joinToString("\n").trim()
            val parts = details.split('|').map { it.trim() }
            val loc = parts.firstNotNullOfOrNull { KindleWords.location(it) }
            val page = parts.firstNotNullOfOrNull { KindleWords.page(it) } ?: ""
            // older Kindles: "- Highlight Loc. 180-81 | Added on…" has no page; a bare number with no label is a location
            val fallbackLoc = if (loc == null && page.isEmpty()) Regex("""(\d+)(?:\s*-\s*(\d+))?""").find(parts.first())
                ?.let { m -> m.groupValues[1].toInt() to m.groupValues[2].toIntOrNull()?.let { KindleWords.endOf(m.groupValues[1].toInt(), m.groupValues[2]) } }
                else null
            val (ls, le) = loc ?: fallbackLoc ?: (null to null)
            val clip = KindleClip(
                kind = (if (parts.size > 1) parts.dropLast(1) else parts).firstNotNullOfOrNull { KindleWords.named(it) } ?: if (body.isNotEmpty()) Kind.HIGHLIGHT else Kind.BOOKMARK,
                text = body, page = page, locStart = ls, locEnd = le,
                added = if (parts.size > 1) parts.last() else "",
                source = SOURCE, seq = seq++,
            )
            books.getOrPut(title to author) { mutableListOf() }.add(clip)
        }
        return books.map { (k, v) -> KindleBook(k.first, k.second, v.filterNot { it.kind == Kind.HIGHLIGHT && KindleWords.limit(it.text) }, v.count { it.kind == Kind.HIGHLIGHT && KindleWords.limit(it.text) }) }
    }

    const val SOURCE = "kindle-clippings"

    /** "Title (Series 2) (Austen, Jane)" → the last bracket is the author; a title with no bracket has none. */
    internal fun splitTitle(line: String): Pair<String, String> {
        if (!line.endsWith(")")) return line to ""
        var depth = 0
        for (i in line.indices.reversed()) {
            when (line[i]) {
                ')' -> depth++
                '(' -> { depth--; if (depth == 0) return line.substring(0, i).trim() to line.substring(i + 1, line.length - 1).trim() }
            }
        }
        return line to ""
    }
}

/**
 * THE KINDLE APPS' "EXPORT NOTEBOOK" (phone and desktop; the e-reader's per-book
 * "Export Notes" is the same file): one book per file, HTML.
 *
 * ```
 * <div class="bookTitle">Pride and Prejudice</div><div class="authors">Jane Austen</div>
 * <div class="sectionHeading">Chapter 1</div>
 * <div class="noteHeading">Highlight (<span class="highlight_yellow">yellow</span>) - Page 5 · Location 62</div>
 * <div class="noteText">It is a truth universally acknowledged…</div>
 * <div class="noteHeading">Note - Page 5 · Location 63</div><div class="noteText">my note</div>
 * ```
 * The real files are often malformed (a noteText closed by &lt;/h3&gt;, unclosed
 * divs), so this reads class markers in order and takes the text up to the next
 * tag that opens a block — never an XML parse.
 */
object KindleNotebook {
    const val SOURCE = "kindle-notebook"

    private val MARK = Regex("""<(?:div|h\d|span)[^>]*class\s*=\s*["']([^"']+)["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val COLOUR = Regex("""highlight_(\w+)""", RegexOption.IGNORE_CASE)

    fun parse(html: String): KindleBook? {
        var title = ""; var author = ""
        val clips = mutableListOf<KindleClip>()
        var heading: String? = null
        var headingColour = ""
        var seq = 0
        val marks = MARK.findAll(html).toList()
        for ((i, m) in marks.withIndex()) {
            val cls = m.groupValues[1].trim()
            val contentEnd = blockEnd(html, m.range.last + 1, marks.getOrNull(i + 1)?.range?.first ?: html.length, cls)
            val raw = html.substring(m.range.last + 1, contentEnd)
            when {
                cls.equals("bookTitle", true) -> title = text(raw)
                cls.equals("authors", true) -> author = text(raw)
                cls.equals("noteHeading", true) -> {
                    heading = raw
                    headingColour = COLOUR.find(raw)?.groupValues?.get(1)?.lowercase() ?: ""
                }
                cls.equals("noteText", true) && heading != null -> {
                    val h = text(heading)
                    val body = text(raw)
                    val loc = KindleWords.location(h)
                    val kind = if (headingColour.isNotEmpty()) Kind.HIGHLIGHT else KindleWords.kindOf(h, body.isNotEmpty())
                    clips += KindleClip(
                        kind = kind, text = body, colour = headingColour,
                        page = KindleWords.page(h) ?: "", locStart = loc?.first, locEnd = loc?.second,
                        source = SOURCE, seq = seq++,
                        // the export limit's cut leaves no reliable mark; an ellipsis at the end is a hint, and every
                        // app highlight is matched by its start when the whole of it is not found (Placer)
                        maybeCut = kind == Kind.HIGHLIGHT,
                    )
                    heading = null
                }
            }
        }
        if (title.isEmpty() && clips.isEmpty()) return null
        return KindleBook(title, author, clips)
    }

    /** Where a block's own text ends: its closing tag, or the next marker, whichever comes first. */
    private fun blockEnd(html: String, from: Int, nextMark: Int, cls: String): Int {
        // a heading holds a <span class="highlight_…"> inside it: read on to its own </div>
        val limit = if (cls.equals("noteHeading", true)) html.indexOf("</div", from, ignoreCase = true).let { if (it < 0) nextMark else it } else nextMark
        val close = Regex("""</(div|h\d)\s*>""", RegexOption.IGNORE_CASE).find(html, from)?.range?.first ?: limit
        return minOf(limit, maxOf(from, close)).coerceAtMost(html.length)
    }

    private fun text(raw: String): String = unescape(raw.replace(Regex("<[^>]*>"), " "))
        .replace(Regex("""[ \t ]+"""), " ").replace(Regex("""\s*\n\s*"""), "\n").trim()

    private fun unescape(s: String): String = s
        .replace(Regex("&#(\\d+);")) { it.groupValues[1].toIntOrNull()?.let { c -> String(Character.toChars(c)) } ?: it.value }
        .replace(Regex("&#x([0-9a-fA-F]+);")) { it.groupValues[1].toIntOrNull(16)?.let { c -> String(Character.toChars(c)) } ?: it.value }
        .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
}

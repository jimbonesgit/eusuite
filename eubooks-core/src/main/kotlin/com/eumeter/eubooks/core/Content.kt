package com.eumeter.eubooks.core

/**
 * A BOOK AS THE READER LAYS IT OUT, whatever its format ([BookFiles]): chapters
 * in reading order, each a run of blocks.
 *
 * Every chapter has one plain [Chapter.text]: its blocks' texts joined with
 * "\n" (a picture counts as one U+FFFC). That text is what highlights point
 * into ([Anchor.start]/[Anchor.end]) and what the Kindle placer searches
 * ([BookText]), so a highlight placed by the import and one made by a finger
 * are the same kind of thing.
 */
class Chapter(
    /** The chapter's file inside the book (for links and the contents). */
    val href: String,
    val blocks: List<Block>,
    /** Element ids → offset in [text]: where a link "chapter.xhtml#note3" lands. */
    val ids: Map<String, Int>,
    /** The tables among [blocks], in order: which blocks, and which part of each, stand in which cell. */
    val tables: List<TableShape> = emptyList(),
) {
    val text: String
    /** Where each block starts in [text]. */
    val starts: IntArray

    init {
        val sb = StringBuilder()
        starts = IntArray(blocks.size)
        for ((i, b) in blocks.withIndex()) {
            if (i > 0) sb.append('\n')
            starts[i] = sb.length
            sb.append(b.text)
        }
        text = sb.toString()
    }

    /** The block holding text offset [offset] (the last one starting at or before it). */
    fun blockAt(offset: Int): Int {
        var lo = 0; var hi = starts.size - 1
        if (hi < 0) return -1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (starts[mid] <= offset) lo = mid else hi = mid - 1
        }
        return lo
    }
}

sealed interface Block {
    val text: String
}

/** How a paragraph stands: its role, nesting, alignment. */
enum class ParaKind { BODY, H1, H2, H3, H4, H5, H6, QUOTE, ITEM, PRE, CAPTION }

/** A styled range of a paragraph's text. */
data class Style(
    val start: Int,
    val end: Int,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val mono: Boolean = false,
    val sup: Boolean = false,
    val sub: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    /** A link: "other.xhtml#id" resolved against the book, or an outside "https://…". */
    val href: String? = null,
)

data class Para(
    override val text: String,
    val styles: List<Style> = emptyList(),
    val kind: ParaKind = ParaKind.BODY,
    /** Nesting: list depth, quote depth. */
    val depth: Int = 0,
    val center: Boolean = false,
    /** A list item's marker ("•", "3.") drawn before it; not part of [text]. */
    val marker: String = "",
    /** Readings written small over words (Japanese furigana); not part of [text]. */
    val rubies: List<Ruby> = emptyList(),
) : Block

/**
 * A READING OVER WORDS (HTML's ruby: the small kana over a kanji). [text] is the reading; [start] until [end] are the
 * words in the paragraph it stands over. It is NOT in the paragraph's text: it ran into it ("漢字かんじ"), so the words
 * could not be read, found by Find, or matched by a highlight from Kindle, whose words carry no readings.
 */
data class Ruby(val start: Int, val end: Int, val text: String)

/** A picture: [src] is the path inside the book. */
data class Picture(val src: String, val alt: String = "") : Block {
    override val text: String get() = "￼"
}

data object Rule : Block {
    override val text: String get() = ""
}

/**
 * A TABLE, AS A SHAPE OVER THE CHAPTER'S BLOCKS. The words of a table stay ordinary paragraphs of the chapter (a row of
 * plain cells is one paragraph, its cells apart by three spaces; a cell holding paragraphs of its own gives a block for
 * each), so the chapter's text, and with it every highlight's place and what the Kindle placer searches, is the same
 * whether a table is drawn as one or not. The shape only says which part of which block stands in which cell.
 */
class TableShape(
    /** The first and the last block of [Chapter.blocks] that the table covers; every block between is in some cell. */
    val first: Int, val last: Int,
    val rows: List<TableRow>,
    /** Written from the right: the first column stands at the right. */
    val rtl: Boolean = false,
)

class TableRow(val cells: List<TableCell>, /** A row of the table's head: kept at the top of each page the table runs over. */ val header: Boolean = false)

class TableCell(val parts: List<CellPart>, val colSpan: Int = 1, val rowSpan: Int = 1, val header: Boolean = false)

/** Some of a block's text ([start] until [end], within the block's own text) standing in a cell; a picture is its whole block. */
data class CellPart(val block: Int, val start: Int, val end: Int)

data class TocEntry(val title: String, val chapter: Int, val offset: Int, val depth: Int)

/** Where a printed page begins, by its label ("xii", "214"). */
data class PageMark(val label: String, val chapter: Int, val offset: Int)

/** What every book format gives the reader. */
interface Book : AutoCloseable {
    val title: String
    val authors: List<String>
    val language: String
    val chapters: List<Chapter>
    val toc: List<TocEntry>
    /** [toc] is not the book's own: it has none, and this one was made from its parts' headings. */
    val tocMade: Boolean get() = false
    /** The bytes of a picture or other file inside the book, by its path; null when there is none. */
    fun resource(path: String): ByteArray?
    /** The cover picture's path, if the book names one. */
    val cover: String?
    /** Whole pages as pictures (a scan, a comic): shown edge to edge. */
    val fixed: Boolean get() = false
    /** Read right to left: the next page lies to the left. */
    val rtl: Boolean get() = false
    /** The printed book's pages, in order; empty when the book doesn't say. */
    val pages: List<PageMark> get() = emptyList()
    /** Where Kindle's own locations begin (label: the location's number), for a book that came from a Kindle file; empty otherwise. */
    val locations: List<PageMark> get() = emptyList()
    /** A link inside the book ("text/ch2.xhtml#x") → chapter and offset; null when it leads nowhere in the book. */
    fun locate(target: String): Pair<Int, Int>? = null
    override fun close() {}

    /** The book's words for searching and for placing imported highlights. */
    fun bookText(): BookText = BookText(chapters.map { it.text }, locations.mapNotNull { m -> m.label.toIntOrNull()?.let { Triple(it, m.chapter, m.offset) } })
}

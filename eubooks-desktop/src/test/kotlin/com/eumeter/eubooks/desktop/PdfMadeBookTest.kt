package com.eumeter.eubooks.desktop

import com.eumeter.eubooks.core.BookFiles
import com.eumeter.eubooks.core.Epub
import com.eumeter.eubooks.core.Para
import com.eumeter.eubooks.core.ParaKind
import com.eumeter.eubooks.core.Picture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * THE BOOK MADE OF A PDF READS AS A BOOK (Jim, 2026-12-28: "finding chapters, subsections, reformatting and making into a
 * proper, readable ebook"). Five made-up PDFs (resources/pdf, written by gen.py there through LibreOffice: a novel with
 * parts, drop caps and spaced capitals, with and without an outline; a handbook with numbered sections, lists, a table,
 * figures, endnotes and an index; a paper in two columns; a French story) are made into books by the computer's own PDF
 * library, and each test names one thing a reader would see wrong.
 */
class PdfMadeBookTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun made(name: String): Epub {
        val pdf = tmp.newFile("$name.pdf").apply { writeBytes(PdfMadeBookTest::class.java.getResourceAsStream("/pdf/$name.pdf")!!.readBytes()) }
        val out = tmp.newFile("$name.epub"); BookFiles.convert(pdf, pdf.name, out, DeskPdf); return Epub.open(out)
    }
    private fun Epub.paras() = chapters.flatMap { it.blocks }.filterIsInstance<Para>()
    private fun Epub.contents() = toc.map { "  ".repeat(it.depth) + it.title }
    private val ParaKind.head get() = this in setOf(ParaKind.H1, ParaKind.H2, ParaKind.H3, ParaKind.H4, ParaKind.H5, ParaKind.H6)

    @Test fun `with no outline in the file, the contents are the book's own parts and chapters`() = made("novel-no-outline").use { b ->
        assertEquals(listOf("Contents", "PART ONE: The Outgoing Water", "  CHAPTER ONE: The Letter from Antwerp", "  CHAPTER TWO: What the Ferryman Knew",
            "  CHAPTER THREE: A Conversation Unfinished", "PART TWO: The Returning Water", "  CHAPTER FOUR: The Observatory", "  CHAPTER FIVE: Kesterholm in Winter",
            "  CHAPTER SIX: The Marguerite Comes Home"), b.contents())
        assertEquals("The Tide at Kesterholm", b.title)
        // each entry lands on its own heading
        for (e in b.toc.drop(1)) assertTrue(e.title, b.chapters[e.chapter].text.drop(e.offset).startsWith(e.title.substringBefore(':')))
    }

    @Test fun `a large first letter begins its paragraph and is no heading`() = made("novel-no-outline").use { b ->
        val ps = b.paras()
        assertTrue(ps.any { it.kind == ParaKind.BODY && it.text.startsWith("Mara remembered the instrument-maker's workshop. \u201CNobody asked the ferryman,\u201D said Mara.") })
        val alone = ps.filter { it.text.length > 100 && Regex("^[\\p{Lu}\u201C] \\p{L}").containsMatchIn(it.text) && !it.text.startsWith("A ") && !it.text.startsWith("I ") }
        assertEquals("a letter left alone", emptyList<String>(), alone.map { it.text.take(40) })
        assertEquals("the headings are the parts, the chapters and Contents", 0, ps.count { it.kind.head && it.text.length > 40 })
    }

    @Test fun `capitals set apart are read as their words`() = made("novel-no-outline").use { b ->
        val heads = b.paras().filter { it.kind.head }.map { it.text }
        assertTrue(heads.toString(), heads.containsAll(listOf("PART ONE", "PART TWO", "CHAPTER ONE", "CHAPTER SIX")))
        assertFalse(b.paras().any { Regex("\\b\\p{Lu} \\p{Lu} \\p{Lu}\\b").containsMatchIn(it.text) || it.text.contains("T WO") })
    }

    @Test fun `the file's outline is the contents, a paragraph runs over its pages, a footnote is a note`() = made("novel").use { b ->
        assertEquals(listOf("PART ONE", "  The Letter from Antwerp", "  What the Ferryman Knew", "  A Conversation Unfinished", "PART TWO", "  The Observatory",
            "  Kesterholm in Winter", "  The Marguerite Comes Home"), b.contents())
        val ps = b.paras()
        // no page's head or number is left among the words, and no line ends a paragraph in the middle of a sentence
        assertFalse(ps.any { it.text.matches(Regex("[0-9]{1,3}")) || it.kind == ParaKind.BODY && it.text == "The Tide at Kesterholm" })
        val body = ps.filter { it.kind == ParaKind.BODY && !it.center && it.text.length > 200 }
        assertTrue(body.size > 80); assertEquals(emptyList<String>(), body.filter { !Regex("[.!?\u201D][0-9]?$").containsMatchIn(it.text.trim()) }.map { it.text.takeLast(30) })
        // the note's number in the text is a link to the note
        val note = ps.first { it.text.contains("back across the water1") }
        assertTrue(note.styles.any { it.sup && it.href != null })
        assertTrue(ps.any { it.text.startsWith("1 The Gazette was printed on Thursdays") })
        // the printed pages' numbers
        assertEquals((1..34).map { "$it" }, b.pages.map { it.label })
    }

    @Test fun `an outline's entry onto a page a paragraph runs over leads into that paragraph, not to the next chapter`() {
        val pdf = tmp.newFile("lights.pdf").also { PdfFixtures.typeset(it) }; val out = tmp.newFile("lights.epub"); BookFiles.convert(pdf, pdf.name, out, DeskPdf)
        Epub.open(out).use { b ->
            assertEquals(listOf("Preface", "1. A chapter about the lamps, part 1", "  The second page of part 1", "2. A chapter about the lamps, part 2", "  The second page of part 2",
                "3. A chapter about the lamps, part 3", "  The second page of part 3"), b.contents())
            val at = b.toc.associate { it.title to (it.chapter to it.offset) }
            val two = at.getValue("2. A chapter about the lamps, part 2"); val second = at.getValue("The second page of part 2"); val three = at.getValue("3. A chapter about the lamps, part 3")
            assertTrue("in chapter 2, past its start: $second", second.first == two.first && second.second > 1000 && second.first < three.first)
            // its printed contents, with dots set apart before the page numbers: each line leads to its chapter
            assertEquals(3, b.paras().count { p -> p.text.endsWith(Regex("part [1-3] +[147]").find(p.text)?.value ?: "\u0000") && p.styles.any { it.href != null } })
        }
    }

    @Test fun `a table in small type is whole, its rows with the lines their cells go on with`() {
        val pdf = tmp.newFile("table.pdf").also { PdfFixtures.smallTable(it) }; val out = tmp.newFile("table.epub"); BookFiles.convert(pdf, pdf.name, out, DeskPdf)
        Epub.open(out).use { b ->
            // (its long cell nearly touches the next column: until 2026-12-29 that made the whole table a picture)
            val one = b.chapters.first { c -> c.blocks.any { it is Para && it.text.startsWith("Table 1 Lamps kept") } }; val t1 = one.tables.first()
            assertEquals("the caption, then the table", "Table 1 Lamps kept on the made-up coast, by who keeps them.", (one.blocks[t1.first - 1] as Para).text)
            assertEquals(listOf("Kind of lamp   Keepers", "Harbour lamps of the older kind, in oil   Fishing families, the harbour board, the pilots in winter", "Leading lights   The pilots",
                "Buoy lamps   The harbour board", "Wall lamps   Fishing families", "Signal lamps   Nobody now"), (t1.first..t1.last).map { (one.blocks[it] as Para).text })
            assertEquals("Source: counted for the test; no such coast exists.", (one.blocks[t1.last + 1] as Para).text)
            // and a page that is all table and notes, its cells' second lines set in as a list's lines are: its rows are a table's rows there too
            val ch = b.chapters.first { c -> c.blocks.any { it is Para && it.text.startsWith("Table 2 Lamps lit and kept") } }; val t = ch.tables.last(); assertEquals("each table is one", 2, b.chapters.sumOf { it.tables.size })
            val rows = (t.first..t.last).map { (ch.blocks[it] as Para).text }
            assertTrue("the head, with what stands over one of its names: $rows", rows.first().endsWith("Northern harbour   Mole   Bar   Outer wall"))
            assertEquals("each row with the lines its first cell goes on with", listOf("Oil lamps", "Lamps lit each night   14   9   3   /   None", "Lamps kept in reserve (counted in March)   1.59   1.48   1.50   /   /",
                "Gas lamps", "Lamps lit each night   2.23   1.63   1.30   1.36   1.15"), rows.drop(1))
            assertEquals("Notes: / = not counted.", (ch.blocks[t.last + 1] as Para).text)
        }
    }

    @Test fun `numbered sections lie under their chapters`() = made("nonfiction").use { b ->
        assertEquals(listOf("Contents", "1 Choosing the Ground", "  1.1 Aspect and Shelter", "    1.1.1 Reading the Slope", "    1.1.2 Planting a Windbreak", "  1.2 Soil and Drainage",
            "    1.2.1 A Simple Drainage Test", "2 Varieties and Rootstocks", "  2.1 What a Rootstock Does", "  2.2 Choosing for a Small Plot", "    2.2.1 Pollination Groups",
            "    2.2.2 Keeping Qualities", "3 The Working Year", "  3.1 Winter", "    3.1.1 Formative Pruning", "  3.2 Spring and Summer", "  3.3 Harvest and Store", "Notes", "Index"), b.contents())
        val ps = b.paras()
        assertEquals(ParaKind.H1, ps.first { it.text == "2 Varieties and Rootstocks" }.kind)
        assertEquals(ParaKind.H2, ps.first { it.text == "2.2 Choosing for a Small Plot" }.kind)
        assertEquals(ParaKind.H3, ps.first { it.text == "2.2.1 Pollination Groups" }.kind)
    }

    @Test fun `the printed contents page is a line for each entry, and the line leads there`() = made("nonfiction").use { b ->
        val page = b.chapters[b.toc.first { it.title == "Contents" }.chapter].blocks.filterIsInstance<Para>()
        assertEquals(listOf("1 Choosing the Ground 3", "1.1 Aspect and Shelter 3", "1.1.1 Reading the Slope 3"), page.drop(1).take(3).map { it.text })
        assertEquals(18, page.count { p -> p.styles.any { it.href != null } })
    }

    @Test fun `a table is a table, a list a list, a figure a picture with its caption, a quotation set apart`() = made("nonfiction").use { b ->
        val ch = b.chapters[b.toc.first { it.title == "2 Varieties and Rootstocks" }.chapter]
        val t = ch.tables.single()
        assertEquals(5, t.rows.size); assertTrue(t.rows.all { it.cells.size == 4 }); assertTrue(t.rows.first().header)
        assertEquals("Kesterholm Russet   Late   March   Moderate", (ch.blocks[t.first + 1] as Para).text)
        val all = b.chapters.flatMap { it.blocks }
        assertEquals(2, all.count { it is Picture && it.src != b.cover })
        for ((i, x) in all.withIndex()) if (x is Picture && x.src != b.cover) assertEquals(ParaKind.CAPTION, (all[i + 1] as Para).kind)
        val ps = b.paras()
        // the text's numbered list, and the notes at the back
        assertEquals(listOf("1.", "2.", "3.", "4.") + listOf("1.", "2.", "3.", "4.", "5."), ps.filter { it.kind == ParaKind.ITEM && it.marker.endsWith(".") }.map { it.marker })
        assertEquals(9, ps.count { it.kind == ParaKind.ITEM && it.marker == "\u2022" })
        assertEquals(1, ps.count { it.kind == ParaKind.QUOTE && it.text.startsWith("He who plants in wet ground plants twice") })
    }

    @Test fun `the pages' heads and feet are gone and their numbers are the page marks`() = made("nonfiction").use { b ->
        val text = b.chapters.joinToString("\n") { it.text }
        assertFalse(text.contains("The Keeping of Small Orchards  \u00B7") || text.contains("Orchards \u00B7")); assertFalse(Regex("Page [0-9]+ of 13").containsMatchIn(text))
        assertEquals((1..13).map { "$it" }, b.pages.map { it.label })
        // chapter 1 begins on the page its contents line names
        val one = b.toc.first { it.title == "1 Choosing the Ground" }; val three = b.pages.first { it.label == "3" }
        assertEquals(one.chapter to one.offset, three.chapter to three.offset)
    }

    @Test fun `an index is read down its columns, an entry to a line`() = made("nonfiction").use { b ->
        val index = b.chapters[b.toc.first { it.title == "Index" }.chapter].blocks.filterIsInstance<Para>().map { it.text }
        assertEquals(listOf("Index", "A", "aspect, 3, 4\u20135", "apple scab, 9", "resistant varieties, 10", "D", "drainage, 5\u20136"), index.take(7))
        assertEquals(listOf("K", "keeping qualities, 10\u201311", "Kesterholm Russet, 10", "P", "pollination groups, 9"), index.subList(index.indexOf("K"), index.indexOf("K") + 5))
        assertEquals("winter, 12", index.last())
    }

    @Test fun `two columns are read one after the other, and a table in a column keeps all its rows`() = made("paper").use { b ->
        assertEquals(listOf("1 Introduction", "2 Methods", "  2.1 The gauges", "  2.2 The friction model", "3 Results", "4 Discussion", "5 Conclusion", "References"), b.contents())
        assertEquals("Tidal Lag in a Made-up Estuary", b.title)
        val ch = b.chapters[b.toc.first { it.title == "3 Results" }.chapter]; val t = ch.tables.single()
        assertEquals(listOf("Tide   Range (m)   Lag (min)   Model", "Spring   4.82   37   36.1", "Mean   3.40   44   45.0", "Neap   2.15   58   55.7"), (t.first..t.last).map { (ch.blocks[it] as Para).text })
        val ps = b.paras()
        // where the writers work stands under their names, and the abstract is no footnote
        val first = b.chapters[0].blocks.filterIsInstance<Para>()
        assertTrue(first[2].text.contains("Kesterholm Harbour Board")); assertTrue(first[3].text.startsWith("Abstract. "))
        // no line of one column is joined to a line of the other: every long paragraph ends as a sentence does
        assertEquals(emptyList<String>(), ps.filter { it.kind == ParaKind.BODY && it.text.length > 300 && !Regex("[.!?\\])][0-9]?$").containsMatchIn(it.text.trim()) }.map { it.text.takeLast(30) })
        assertTrue(ps.any { it.text.startsWith("2 The second gauge was moved once") })
    }

    @Test fun `French letters and joined letters come out as they are written`() = made("french").use { b ->
        assertEquals("L\u2019Office et le Fleuve", b.title)
        assertEquals(listOf("L\u2019Office et le Fleuve", "  i. Le greffier", "  ii. La rive", "  iii. La lettre"), b.contents())
        val text = b.chapters.joinToString("\n") { it.text }
        assertFalse(text.any { it in '\uFB00'..'\uFB06' })
        for (w in listOf("difficile \u00E0 souffrir", "l\u2019office", "s\u0153ur", "des \u0153ufs \u00E0 la coque", "fr\u00E8re a\u00EEn\u00E9", "stup\u00E9fait")) assertTrue(w, text.contains(w))
    }

    @Test fun `no page goes missing, whichever way its lines are written`() {
        val pdf = tmp.newFile("quote.pdf").also { PdfFixtures.quoteLines(it) }; val out = tmp.newFile("quote.epub"); BookFiles.convert(pdf, pdf.name, out, DeskPdf)
        val words = { f: java.io.File, n: Int -> DeskPdf.open(f).use { p -> p.page(n).glyphs.count { it.text.isNotBlank() } } }
        assertTrue("the second page has its letters", words(pdf, 1) > 500)
        Epub.open(out).use { b -> val made = b.chapters.sumOf { c -> c.text.count { !it.isWhitespace() } }; val all = (0..2).sumOf { words(pdf, it) }
            assertTrue("$made of $all", made > all * 0.97) }
    }

    @Test fun `a page that cannot be read stands in the book as its picture`() {
        val pdf = tmp.newFile("hard.pdf").also { PdfFixtures.quoteLines(it) }; val out = tmp.newFile("hard.epub")
        BookFiles.convert(pdf, pdf.name, out, { f -> val s = DeskPdf.open(f); object : com.eumeter.eubooks.core.PdfSource by s { override fun page(i: Int) = if (i == 1) error("a page of some unknown kind") else s.page(i) } })
        Epub.open(out).use { b -> val blocks = b.chapters.flatMap { it.blocks }; val at = blocks.indexOfFirst { it is Picture && it.src != b.cover }
            assertTrue("a picture between the words of page 1 and page 3", at > 0 && blocks.take(at).any { it is Para } && blocks.drop(at).any { it is Para })
            assertEquals(listOf("1", "2", "3"), b.pages.map { it.label }) }
    }
}

package com.eumeter.eubooks.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The real screens, drawn off screen (no window): the library, a book open, a page
 * curled by a real drag held halfway, the page after a turn, words chosen by a hold and
 * highlighted from their menu, the bar and what it opens. Pictures go to EUBOOKS_SHOTS
 * when set, for a person to look at. The book is EUBOOKS_BOOK when set (copied into a
 * throwaway library), else a small one made here.
 */
class ReaderSceneTest {
    @Test fun readTurnHighlight() {
        val book = System.getenv("EUBOOKS_BOOK")?.let(::File)
        Stage(touch = true) { lib -> if (book != null) book.copyTo(File(lib, "book.epub")) else SampleBook.write(File(lib, "sample.epub")) }.use {
            store.chooseHinted()
            pump(60); shot("1-library")
            val id = store.shelf().single().id
            // open the first book
            if (book == null) press("A Sample") else click(60f, 150f)
            until("the book is open") { store.myPlace(id) != null }
            shot("2-open-with-bar")
            // turn to a page with text on it, by taps on the right edge
            repeat(if (book != null) 6 else 1) { click(w - 30f, h / 2f) }
            pump(200); shot("2-page")

            // a finger takes the bottom corner and holds the page halfway
            val from = Offset(w - 20f, h - 60f)
            send(PointerEventType.Press, from.x, from.y, true)
            var p = from
            repeat(12) { i -> p = Offset(from.x - (i + 1) * 30f, from.y - (i + 1) * 9f); send(PointerEventType.Move, p.x, p.y, true); pump(1) }
            shot("3-curl-held")
            repeat(10) { p = Offset(p.x - 26f, p.y - 4f); send(PointerEventType.Move, p.x, p.y, true); pump(1) }
            shot("4-curl-further")
            send(PointerEventType.Release, p.x, p.y); pump(60)
            shot("5-after-turn")

            // press and hold on the words, drag: they are chosen, and nothing is made until Highlight is
            send(PointerEventType.Press, 140f, 300f, true); pump(70)          // past the long-press time
            send(PointerEventType.Move, 520f, 340f, true); pump(5)
            send(PointerEventType.Release, 520f, 340f); pump(20)
            shot("6-chosen")
            assertEquals("choosing makes nothing", 0, store.notes(id).size)
            press("Highlight")
            shot("6-highlighted")
            assertEquals(1, store.notes(id).size)

            // a tap lets go of the highlight's menu; a tap in the middle shows the bar
            click(w / 2f, h / 2f); if (!has("Contents")) click(w / 2f, h / 2f)
            shot("7-bars")
            press("Bookmark this page"); shot("7b-bookmarked")
            press("View"); shot("8-reading-settings")
            press("Back")
            if (!has("Highlights")) click(w / 2f, h / 2f)
            press("Highlights"); shot("9-highlights")
            press("Back"); if (!has("Find in this book")) click(w / 2f, h / 2f)
            press("Find in this book"); shot("10-find")

            // laid out again and again (the keyboard over Find does it too), the book stays where it was read
            val before = store.myPlaces().values.single()
            assertTrue("turned past the first page: $before", before.offset > 0 || before.chapter > 0)
            for (size in listOf(33f, 15f, 27f, 19f)) { store.chooseTextSize(size); pump(40) }
            assertEquals(before.chapter to before.offset, store.myPlaces().values.single().let { it.chapter to it.offset })

            val notes = File(data, "notes").listFiles().orEmpty().flatMap { it.readLines() }
            assertTrue("a highlight row was written: $notes", notes.any { it.contains("\"kind\":\"HIGHLIGHT\"") })
            assertTrue("the place was kept", File(data, "places").listFiles().orEmpty().flatMap { it.readLines() }.isNotEmpty())
        }
    }
}

/** A small EPUB made in the test: a few chapters of plain sentences. */
object SampleBook {
    fun write(f: File) {
        java.util.zip.ZipOutputStream(f.outputStream()).use { z ->
            fun put(n: String, s: String) { z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(s.toByteArray()); z.closeEntry() }
            put("mimetype", "application/epub+zip")
            put("META-INF/container.xml", """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="c.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            val chs = (1..4).map { c -> "ch$c.xhtml" }
            put("c.opf", """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>A Sample</dc:title><dc:creator>Nobody</dc:creator></metadata><manifest>""" +
                chs.joinToString("") { """<item id="$it" href="$it" media-type="application/xhtml+xml"/>""" } + "</manifest><spine>" +
                chs.joinToString("") { """<itemref idref="$it"/>""" } + "</spine></package>")
            for ((i, n) in chs.withIndex()) put(n, """<?xml version="1.0"?><html xmlns="http://www.w3.org/1999/xhtml"><body><h1>Chapter ${i + 1}</h1>""" +
                (1..30).joinToString("") { p -> "<p>Paragraph $p of chapter ${i + 1}: the river ran on past the stone, and the light in the window stayed until morning, when the letter came at last and was read aloud in the garden.</p>" } + "</body></html>")
        }
    }
}

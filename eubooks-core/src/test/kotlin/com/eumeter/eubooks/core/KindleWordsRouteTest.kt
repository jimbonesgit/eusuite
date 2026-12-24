package com.eumeter.eubooks.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * THE SECOND ROUTE for Kindle highlights (Jim, 2026-12-23: a book stood on the shelf as "test" by "test", and he was
 * about to bring his Kindle highlights in): a book whose title says nothing is known by the highlights' own words
 * standing in it; the person can always pair by hand; and nothing is opened twice. Made-up book and clippings.
 */
class KindleWordsRouteTest {
    private val sentences = listOf(
        "The road to the salt pans ran along the grey shore for nine miles before it turned inland at the old customs house.",
        "Nobody in the village remembered who had first carried the white blocks up to the market on their backs.",
        "Her grandmother kept the ledger in a tin box under the stairs, and wrote in it every evening by the one lamp.",
        "When the rains came early that year the pans flooded, and the whole harvest of the summer went back into the sea.",
        "He counted the carts as they passed the window: eleven on Monday, nine on Tuesday, and after that none at all.",
        "It was the schoolmaster who suggested that the children might draw a map of every path the carriers used.")
    private val filler = "A gull stood on the wall and watched the tide go out past the third marker. "
    private val saltRoad = listOf("One\n" + sentences.take(3).joinToString(" $filler"), "Two\n" + sentences.drop(3).joinToString(" $filler"))
    private val other = listOf("One\n" + "The orchard behind the mill had not been pruned since the war, and the apples were small and sharp. ".repeat(12))

    private fun clippings(title: String, texts: List<String>) = texts.mapIndexed { i, t ->
        "$title\r\n- Your Highlight on page ${i + 2} | Location ${30 + i * 40}-${32 + i * 40} | Added on Monday, 2 March 2026 10:1$i:12\r\n\r\n$t\r\n==========\r\n" }.joinToString("")

    private class Rows {
        val lines = ArrayList<String>()
        fun of(book: String): Map<String, Annotation> = Annotation.latest(lines.asSequence()).filterValues { it.book == book }
        fun current(book: String) = Annotation.current(lines.asSequence()).filter { it.book == book }
        fun write(a: Annotation) { lines += a.copy(updatedAt = lines.size.toLong()).toJson().toString() }
    }

    private val wrong = BookMatch.LibraryBook("0000000000000000000000000000aaaa", "test", listOf("test"))
    private val orchard = BookMatch.LibraryBook("0000000000000000000000000000bbbb", "The Orchard", listOf("Ilse Brandt"))
    private fun text(id: String): BookText? = when (id) { wrong.id -> BookText(saltRoad); orchard.id -> BookText(other); else -> null }

    @Test fun aBookCalledTestIsKnownByItsHighlightsWords() {
        val t = KindleTransfer(File(Files.createTempDirectory("kindle-words").toFile(), "kindle"), "computer")
        val rows = Rows(); val lib = listOf(orchard, wrong)
        t.receive("My Clippings.txt", clippings("The Salt Road (Mara Venn)", sentences.take(5)).toByteArray(), now = 1)
        // by its title it would wait for ever
        var st = t.status(lib)
        assertEquals(KindleTransfer.State.WAITING, st.single().state)
        val opened = ArrayList<String>()
        assertFalse("everything was looked at in one go", t.look(st, lib, first = setOf(wrong.id), textOf = { opened += it; text(it) }))
        assertEquals("the poorly named book first", listOf(wrong.id, orchard.id), opened)
        st = t.status(lib)
        assertEquals(KindleTransfer.State.IN_BOOK, st.single().state)
        assertEquals(wrong.id, st.single().book!!.id)
        val ev = st.single().evidence!!
        assertEquals(5, ev.found); assertEquals(5, ev.tried); assertTrue(ev.sure); assertFalse(st.single().byHand)
        assertEquals("5 of 5 of its highlights tried stand word for word in this book", ev.words)
        // and they are placed in it
        t.settle(st, ::text, rows::of, rows::write, now = 2)
        assertEquals(5, rows.current(wrong.id).count { it.placement == Placement.PLACED })
        // nothing is opened a second time
        opened.clear(); t.look(t.status(lib), lib, emptySet(), { opened += it; text(it) })
        assertTrue(opened.isEmpty())
        // "Not my copy" takes them out again, and the words alone do not put them back against the person's word
        t.decide(st.single().incoming, null, now = 3)
        st = t.status(lib)
        assertEquals(KindleTransfer.State.NO_COPY, st.single().state); assertTrue(st.single().byHand)
        t.settle(st, ::text, rows::of, rows::write, now = 4)
        assertEquals(0, rows.current(wrong.id).size)
    }

    @Test fun aFewWordsFoundAreAskedAboutAndTwoBooksThatHoldThemToo() {
        val t = KindleTransfer(File(Files.createTempDirectory("kindle-words").toFile(), "kindle"), "computer")
        // only two of its highlights are long enough to look for: likely, not sure
        t.receive("My Clippings.txt", clippings("The Salt Road (Mara Venn)", sentences.take(2) + "Short one.").toByteArray(), now = 1)
        val lib = listOf(wrong, orchard)
        t.look(t.status(lib), lib, emptySet(), ::text)
        var st = t.status(lib).single()
        assertEquals(KindleTransfer.State.TO_CONFIRM, st.state)
        assertEquals(wrong.id, st.candidates.first().book.id); assertEquals(2, st.evidence!!.found)

        // two copies of the same words on the shelf: neither is taken without the person
        val t2 = KindleTransfer(File(Files.createTempDirectory("kindle-words").toFile(), "kindle"), "computer")
        val twin = BookMatch.LibraryBook("0000000000000000000000000000cccc", "Untitled", emptyList())
        val lib2 = listOf(wrong, twin)
        t2.receive("My Clippings.txt", clippings("The Salt Road (Mara Venn)", sentences).toByteArray(), now = 1)
        t2.look(t2.status(lib2), lib2, emptySet(), { BookText(saltRoad) })
        st = t2.status(lib2).single()
        assertEquals(KindleTransfer.State.TO_CONFIRM, st.state); assertEquals(2, st.candidates.size)
        // the person's word settles it, whatever the title says
        t2.decide(st.incoming, twin.id, now = 2)
        st = t2.status(lib2).single()
        assertEquals(KindleTransfer.State.IN_BOOK, st.state); assertEquals(twin.id, st.book!!.id); assertTrue(st.byHand); assertNull(st.evidence)
    }

    @Test fun pairedByHandWhenNothingElseKnowsIt() {
        val t = KindleTransfer(File(Files.createTempDirectory("kindle-words").toFile(), "kindle"), "computer")
        val rows = Rows(); val lib = listOf(wrong)
        // another edition: not one highlight stands word for word, so the words route finds nothing
        t.receive("My Clippings.txt", clippings("The Salt Road (Mara Venn)", listOf("The way to the salt works followed the grey coast for nine miles and then went inland.")).toByteArray(), now = 1)
        t.look(t.status(lib), lib, emptySet(), ::text)
        var st = t.status(lib).single()
        assertEquals(KindleTransfer.State.WAITING, st.state)
        t.decide(st.incoming, wrong.id, now = 2)
        st = t.status(lib).single()
        assertEquals(KindleTransfer.State.IN_BOOK, st.state)
        t.settle(listOf(st), ::text, rows::of, rows::write, now = 3)
        assertEquals("kept in the book, placed or not", 1, rows.current(wrong.id).size)
    }

    @Test fun lookingIsBounded() {
        val t = KindleTransfer(File(Files.createTempDirectory("kindle-words").toFile(), "kindle"), "computer")
        t.receive("My Clippings.txt", clippings("A Book Nobody Has (Someone Else)", sentences.take(4).map { it.reversed() }).toByteArray(), now = 1)
        val lib = (1..100).map { BookMatch.LibraryBook("%032x".format(it), "Book $it", listOf("A B")) }
        var opened = 0
        // thirty books a call, the rest at the next ones; then never again
        assertTrue(t.look(t.status(lib), lib, emptySet(), { opened++; BookText(other) }))
        assertEquals(30, opened)
        var calls = 1
        while (t.look(t.status(lib), lib, emptySet(), { opened++; BookText(other) })) calls++
        assertEquals(100, opened); assertEquals(3, calls)
        t.look(t.status(lib), lib, emptySet(), { opened++; BookText(other) })
        assertEquals("a book is opened once", 100, opened)
        // the clock runs out: it stops and says there is more
        val t2 = KindleTransfer(File(Files.createTempDirectory("kindle-words").toFile(), "kindle"), "computer")
        t2.receive("My Clippings.txt", clippings("A Book Nobody Has (Someone Else)", sentences.take(4).map { it.reversed() }).toByteArray(), now = 1)
        var clock = 0L; opened = 0
        assertTrue(t2.look(t2.status(lib), lib, emptySet(), { opened++; clock += 2_500; BookText(other) }, now = { clock }))
        assertEquals(3, opened)
        // a Kindle book that comes later is looked for in the books already looked at, once
        t.receive("More.txt", clippings("The Salt Road (Mara Venn)", sentences.take(4)).toByteArray(), now = 5)
        opened = 0
        while (t.look(t.status(lib), lib, emptySet(), { opened++; BookText(if (it == lib[40].id) saltRoad else other) })) { }
        assertEquals("found in the second thirty: the looking stops there, the other Kindle book was tried with every book before", 60, opened)
        val st = t.status(lib).first { it.incoming.book.title.startsWith("The Salt Road") }
        assertEquals(KindleTransfer.State.IN_BOOK, st.state); assertEquals(lib[40].id, st.book!!.id)
        assertNotNull(st.evidence)
    }

    @Test fun whatThePersonSaidOfABookIsTheNewestWord() {
        val a = BookState.Row("b1", BookState.TITLE, "The Salt Road", 10, "phone").toJson()
        val b = BookState.Row("b1", BookState.TITLE, "Salt Road, The", 20, "computer").toJson()
        val c = BookState.Row("b1", BookState.READ, "read", 5, "phone").toJson()
        for (lines in listOf(listOf(a, b, c), listOf(c, b, a), listOf(b, "not a row", "", a, c))) {
            val s = BookState.current(lines.asSequence()).getValue("b1")
            assertEquals("Salt Road, The", s.getValue(BookState.TITLE).value); assertEquals("read", s.getValue(BookState.READ).value)
        }
        // the same moment on two devices: every device takes the same one
        val x = BookState.Row("b1", BookState.READ, "read", 7, "aaa").toJson(); val y = BookState.Row("b1", BookState.READ, "unread", 7, "bbb").toJson()
        assertEquals("unread", BookState.current(sequenceOf(x, y)).getValue("b1").getValue(BookState.READ).value)
        assertEquals("unread", BookState.current(sequenceOf(y, x)).getValue("b1").getValue(BookState.READ).value)
    }
}

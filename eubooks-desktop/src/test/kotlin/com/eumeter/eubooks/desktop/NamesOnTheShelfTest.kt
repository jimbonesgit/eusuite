package com.eumeter.eubooks.desktop

import com.eumeter.eubooks.KindleIn
import com.eumeter.eubooks.Shelved
import com.eumeter.eubooks.Store
import com.eumeter.eubooks.core.BookNames
import com.eumeter.eubooks.core.KindleTransfer
import com.eumeter.eubooks.core.Placement
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * THE BOOK THAT CAME IN AS "test" BY "test" (Jim, 2026-12-23), with the real store and the real Kindle intake in a
 * throwaway folder: its name is taken from somewhere better, a book already on a shelf is read again once, what the
 * person writes by hand stays theirs, and its Kindle highlights reach it: by its words, by the corrected title, or by
 * the person's own pairing (and out again). Made-up books and a made-up notebook only.
 */
class NamesOnTheShelfTest {
    private class Home { val root: File = Files.createTempDirectory("eubooks-names").toFile(); val lib = File(root, "library").apply { mkdirs() }; val data = File(root, "data").apply { mkdirs() }
        init { System.setProperty("eubooks.library", lib.path); System.setProperty("eubooks.data", data.path) }
        val host = DeskHost(DeskBack())
        fun store() = Store(host, "test")
        fun <T> use(body: Home.() -> T): T = try { body() } finally { root.deleteRecursively() } }
    private fun Store.only(): Shelved = shelf().single().let { ready(it) }
    private val line = { c: Int, p: Int -> SENTENCES.getOrNull((c - 1) * 3 + p - 1) ?: "Paragraph $p of chapter $c went by with nothing of note in it, and the afternoon with it." }
    private fun notebook(title: String, n: Int) = """<?xml version="1.0" encoding="UTF-8" ?><html><body><div class="bodyContainer">
<div class="notebookFor">Notebook Export</div><div class="bookTitle">$title
</div><div class="authors">Ann Writer
</div><div class="citation">&nbsp;</div><hr />
<div class="sectionHeading">Chapter 1</div>""" + SENTENCES.take(n).mapIndexed { i, s -> """<div class="noteHeading">Highlight(<span class="highlight_yellow">yellow</span>) - Page ${i + 1} &middot; Location ${7 + i * 9}
</div><div class="noteText">$s
</h3>""" }.joinToString("") + "</div></body></html>"

    @Test fun aPlaceholderTitleIsNotTheBooksName() = Home().use {
        Made.epub(File(lib, "x9.epub"), title = "test", author = "test", ncxTitle = "The Garden Letters", text = line)
        val b = store().only()
        assertEquals("The Garden Letters", b.title); assertEquals(BookNames.From.CONTENTS, b.from); assertEquals("test", b.said)
        assertEquals("a placeholder is nobody's name", emptyList<String>(), b.authors)
    }

    @Test fun aBookAlreadyOnTheShelfIsReadAgainOnceAndTheHandStays() = Home().use {
        Made.epub(File(lib, "x9.epub"), title = "test", author = "test", ncxTitle = "The Garden Letters", text = line)
        val id = store().only().id
        // the row as eubooks wrote it before today: the file's first words, taken as they stood
        val facts = File(data, "books.jsonl")
        val old = JSONObject(facts.readLines().single()).apply { put("title", "test"); put("authors", org.json.JSONArray(listOf("test"))); remove("facts"); remove("from"); remove("said"); remove("sort") }
        facts.writeText("$old\n")
        val s = store()
        assertEquals("as it stood, until it is read again", "test", s.shelf().single().title)
        var again = s.shelf().single(); var n = 0
        while (again.title == "test" && n++ < 200) { Thread.sleep(25); again = s.shelf().single() }      // behind the shelf, by itself
        assertEquals("The Garden Letters", again.title); assertEquals(id, again.id); assertEquals(emptyList<String>(), again.authors)
        assertTrue("read again once, and kept", JSONObject(facts.readLines().single()).optInt("facts") == Store.FACTS)
        // by hand: kept by a store opened afresh, through another reading of the file, and never taken for eubooks' own
        s.rename(again, "Letters from the Garden", listOf("Ann Writer"))
        facts.writeText(JSONObject(facts.readLines().single()).apply { remove("facts") }.toString() + "\n")
        val t = store(); val mine = t.only()
        assertEquals("Letters from the Garden", mine.title); assertEquals(listOf("Ann Writer"), mine.authors); assertEquals(BookNames.From.PERSON, mine.from)
        assertEquals("what the file gives is still known", "The Garden Letters", mine.readTitle)
        // given back: the book's own again
        t.rename(mine, "", emptyList())
        assertEquals("The Garden Letters", store().only().title)
    }

    @Test fun itsKindleHighlightsReachItByTheirWords() = Home().use {
        // nothing in the file says what it is: and still the highlights find it
        Made.epub(File(lib, "x9.epub"), title = "test", author = "test", text = line)
        Made.epub(File(lib, "other.epub"), title = "Another Book", author = "Some One")
        val s = store(); val b = s.shelf().first { it.file.name == "x9.epub" }.let { s.ready(it) }; s.shelf().forEach { s.ready(it) }
        // (a file called only "x9" says no more than "test" does: the book's own word stays, and Check details asks)
        assertEquals(BookNames.From.BOOK, b.from); assertEquals("test", b.title)
        val kindle = KindleIn(s, host)
        runBlocking { kindle.receive(listOf("The Garden Letters - Notebook.html" to { notebook("The Garden Letters", 5).byteInputStream() })); var n = 0; while (kindle.more && n++ < 20) kindle.refresh() }
        val st = kindle.statuses.single()
        assertEquals(st.toString(), KindleTransfer.State.IN_BOOK, st.state); assertEquals(b.id, st.book!!.id)
        assertTrue("known by its words, and said so", st.evidence!!.sure && st.evidence!!.found >= 3)
        assertEquals(5, s.notes(b.id).size); assertTrue(s.notes(b.id).all { it.placement != Placement.UNPLACED })
        // "Not my copy": out again, and not brought back by the next look
        kindle.decide(st, null); runBlocking { kindle.refresh() }
        assertEquals(0, s.notes(b.id).size); assertEquals(KindleTransfer.State.NO_COPY, kindle.statuses.single().state)
        runBlocking { kindle.refresh() }; assertEquals(0, s.notes(b.id).size)
    }

    @Test fun aCorrectedTitleOrThePersonsOwnPairingPlacesThemAtOnce() = Home().use {
        Made.epub(File(lib, "x9.epub"), title = "test", author = "test", text = line)
        val s = store(); val b = s.only()
        val kindle = KindleIn(s, host)
        // two highlights are too few to be sure by words alone
        runBlocking { kindle.receive(listOf("The Garden Letters - Notebook.html" to { notebook("The Garden Letters", 2).byteInputStream() })); kindle.refresh() }
        assertFalse(kindle.statuses.single().toString(), kindle.statuses.single().state == KindleTransfer.State.IN_BOOK)
        assertEquals(0, s.notes(b.id).size)
        // the title put right by hand: placed at the next look, with nothing else asked
        s.rename(b, "The Garden Letters", listOf("Ann Writer")); runBlocking { kindle.refresh() }
        assertEquals(KindleTransfer.State.IN_BOOK, kindle.statuses.single().state); assertEquals(2, s.notes(b.id).size)
        // and without any title at all: "These highlights belong to this book"
        s.rename(s.only(), "", emptyList()); runBlocking { kindle.refresh() }
        kindle.decide(kindle.statuses.single(), null); runBlocking { kindle.refresh() }; assertEquals(0, s.notes(b.id).size)
        kindle.decide(kindle.statuses.single(), b.id); runBlocking { kindle.refresh() }
        assertTrue(kindle.statuses.single().byHand); assertEquals(KindleTransfer.State.IN_BOOK, kindle.statuses.single().state)
        assertEquals(2, s.notes(b.id).size)
        assertEquals(1, kindle.inBook(b.id).size); assertEquals(0, kindle.waiting().size)
    }

    companion object {
        val SENTENCES = listOf(
            "The first letter came on a Tuesday, folded twice and smelling faintly of the apples it had travelled with.",
            "Nobody in the house would admit to having written it, though the hand was plainly one of theirs.",
            "By the end of the week there were four more, each a little longer and a little less polite than the last.",
            "The gardener kept them in a biscuit tin under the bench, where the damp could not reach them and the cat could.",
            "When the tin was full he began to answer them, in pencil, on the backs of seed packets.",
            "It was the answers, not the letters, that were found forty years later and thought worth printing.")
    }
}

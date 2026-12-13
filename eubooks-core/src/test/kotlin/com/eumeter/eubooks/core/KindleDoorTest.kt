package com.eumeter.eubooks.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The door "Bring your Kindle" receives through, with a synthesised sample of every
 * format (src/test/resources/kindle/README.txt), and what eubooks does after:
 * keeping, matching, placing, and never bringing back what the person removed.
 */
class KindleDoorTest {

    private fun sample(name: String): ByteArray = javaClass.getResourceAsStream("/kindle/$name")!!.readBytes()

    private fun one(name: String): KindleIntake.Piece = KindleIntake.read(name, sample(name)).single()

    @Test fun appNotebookFromTheShareSheet() {
        val p = one("notebook-android.html")
        assertEquals(KindleIntake.Format.NOTEBOOK, p.format)
        val b = p.books.single()
        assertEquals("Pride and Prejudice", b.title); assertEquals("Jane Austen", b.author)
        val h = b.clips.filter { it.kind == Kind.HIGHLIGHT }
        assertEquals(listOf("yellow", "blue", "pink"), h.map { it.colour })
        assertTrue(h[1].text.startsWith("“My dear Mr. Bennet,”"))
        assertEquals(7, h[0].locStart); assertEquals("1", h[0].page)
        assertEquals("Pride and Prejudice: 3 highlights, 1 note (a Kindle app notebook).", p.said)
    }

    @Test fun eReaderCsv() {
        val p = one("notes-ereader.csv")
        assertEquals(KindleIntake.Format.CSV, p.format)
        val b = p.books.single()
        assertEquals("Pride and Prejudice", b.title); assertEquals("Jane Austen", b.author)
        assertEquals(4, b.clips.size)
        assertEquals("orange", b.clips[1].colour)
        assertEquals("\"Do you not want to know who has taken it?\" cried his wife impatiently.", b.clips[1].text)
        assertEquals(40, b.clips[1].locStart); assertEquals(41, b.clips[1].locEnd)
        assertEquals(Kind.NOTE, b.clips[2].kind)
    }

    @Test fun webNotebookSavedOrCopied() {
        for (name in listOf("notebook-web.html", "notebook-web.txt")) {
            val p = one(name)
            assertEquals(name, KindleIntake.Format.WEB, p.format)
            val b = p.books.single()
            assertEquals(name, "Pride and Prejudice", b.title); assertEquals(name, "Jane Austen", b.author)
            assertEquals(name, 2, b.clips.size)
            assertEquals(name, listOf("yellow", "blue"), b.clips.map { it.colour })
            assertEquals(name, 1021, b.clips[1].locStart)
            assertEquals(name, "Elizabeth, chapter 5", b.clips[1].note)
            assertEquals(name, "", b.clips[0].note)
        }
    }

    @Test fun onePassageShared() {
        val p = one("share-android.txt")
        assertEquals(KindleIntake.Format.QUOTE, p.format)
        val b = p.books.single()
        assertEquals("Pride and Prejudice", b.title); assertEquals("Jane Austen", b.author)
        assertEquals("I could easily forgive his pride, if he had not mortified mine.", b.clips.single().text)
    }

    @Test fun clippingsAndWhatIsNotRead() {
        val p = one("My Clippings.txt")
        assertEquals(KindleIntake.Format.CLIPPINGS, p.format)
        assertEquals(2, p.books.size)
        // UTF-16 with its mark reads the same
        val utf16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + KindleIntake.decode(sample("My Clippings.txt")).toByteArray(Charsets.UTF_16LE)
        assertEquals(2, KindleIntake.read("My Clippings.txt", utf16).single().books.size)
        assertEquals(KindleIntake.Format.NOT_READ, KindleIntake.read("B00ABC.azw3", byteArrayOf(1, 2, 3)).single().format)
        assertEquals(KindleIntake.Format.NOT_READ, KindleIntake.read("notes.pdf", "%PDF-1.4".toByteArray()).single().format)
        assertEquals(KindleIntake.Format.NOT_READ, KindleIntake.read("shopping.txt", "milk\neggs".toByteArray()).single().format)
    }

    @Test fun zipsOpenAndBooksAreBooks() {
        val zip = zip("notebook-android.html" to sample("notebook-android.html"), "sub/My Clippings.txt" to sample("My Clippings.txt"), "x.jpg" to byteArrayOf(1))
        val pieces = KindleIntake.read("Kindle.zip", zip)
        assertEquals(setOf(KindleIntake.Format.NOTEBOOK, KindleIntake.Format.CLIPPINGS), pieces.map { it.format }.toSet())
        val epub = zip("mimetype" to "application/epub+zip".toByteArray(), "META-INF/container.xml" to "<container/>".toByteArray())
        assertEquals(KindleIntake.Format.BOOK, KindleIntake.read("Pride.epub", epub).single().format)
    }

    // ── the door, kept ──────────────────────────────────────────────────────

    private val chapters = listOf(
        "Chapter 1\nIt is a truth universally acknowledged, that a single man in possession of a good fortune, must be in want of a wife. " +
            "However little known the feelings or views of such a man may be on his first entering a neighbourhood, this truth is so well fixed in the minds of the surrounding families, that he is considered as the rightful property of some one or other of their daughters. " +
            "“My dear Mr. Bennet,” said his lady to him one day, “have you heard that Netherfield Park is let at last?” Mr. Bennet replied that he had not. " +
            "“But it is,” returned she; “for Mrs. Long has just been here, and she told me all about it.” Mr. Bennet made no answer. " +
            "“Do you not want to know who has taken it?” cried his wife impatiently. “You want to tell me, and I have no objection to hearing it.” This was invitation enough.",
        "Chapter 2\nMr. Bennet was among the earliest of those who waited on Mr. Bingley. He had always intended to visit him, though to the last always assuring his wife that he should not go; " +
            "and till the evening after the visit was paid she had no knowledge of it. It was then disclosed in the following manner. Observing his second daughter employed in trimming a hat, he suddenly addressed her with: “I hope Mr. Bingley will like it, Lizzy.”",
        "Chapter 5\n“That is very true,” replied Elizabeth, “and I could easily forgive his pride, if he had not mortified mine.” “Pride,” observed Mary, who piqued herself upon the solidity of her reflections, “is a very common failing, I believe.”",
    )

    private class Rows {
        val lines = ArrayList<String>()
        fun of(book: String): Map<String, Annotation> = Annotation.latest(lines.asSequence()).filterValues { it.book == book }
        fun current(book: String) = Annotation.current(lines.asSequence()).filter { it.book == book }
        fun write(a: Annotation) { lines += a.copy(updatedAt = lines.size.toLong()).toJson().toString() }
    }

    private val pp = BookMatch.LibraryBook("pp", "Pride & Prejudice", listOf("Jane Austen"))

    @Test fun theDoorKeepsMatchesPlacesAndNeverBringsBack() {
        val dir = Files.createTempDirectory("kindle-door").toFile()
        val t = KindleTransfer(File(dir, "kindle"), "phone")
        val rows = Rows()
        fun settle(lib: List<BookMatch.LibraryBook>) =
            t.settle(t.status(lib), { if (it == "pp") BookText(chapters) else null }, rows::of, rows::write, now = 1)

        // the app's notebook arrives before the person's own copy: it waits
        t.receive("Notebook.html", sample("notebook-android.html"), now = 1)
        t.receive("Notebook.html", sample("notebook-android.html"), now = 2)
        assertEquals("the same file twice is one", 1, t.arrivals().size)
        assertEquals(KindleTransfer.State.WAITING, t.status(emptyList()).single().state)
        assertTrue(settle(emptyList()).isEmpty())

        // the copy comes: placed by itself
        val first = settle(listOf(pp))
        assertEquals(1, first.size)
        val placed = rows.current("pp")
        assertEquals("three highlights, the note on the blue one", 3, placed.size)
        assertEquals("the first line of dialogue", placed.first { it.colour == "blue" }.note)
        val cut = placed.first { it.colour == "pink" }
        assertTrue("an export-limit cut has its end set at the sentence's end", cut.endGuessed)
        assertTrue(cut.anchor!!.exact.endsWith("assuring his wife that he should not go;") || cut.anchor!!.exact.contains("assuring his wife"))
        assertTrue("nothing changed, nothing placed again", settle(listOf(pp)).isEmpty())

        // the person removes one imported highlight and recolours another
        val blue = placed.first { it.colour == "blue" }
        rows.write(blue.copy(deleted = true))
        val yellow = placed.first { it.colour == "yellow" }
        rows.write(yellow.copy(colour = "orange"))

        // later the e-reader's uncut words come, and the CSV
        t.receive("My Clippings.txt", sample("My Clippings.txt"), now = 3)
        t.receive("notes.csv", sample("notes-ereader.csv"), now = 4)
        val st = t.status(listOf(pp))
        assertEquals(2, st.size)
        assertEquals(KindleTransfer.State.IN_BOOK, st.first { it.incoming.book.title.startsWith("Pride") }.state)
        assertEquals(KindleTransfer.State.WAITING, st.first { it.incoming.book.title == "Persuasion" }.state)
        settle(listOf(pp))
        val now = rows.current("pp")
        assertFalse("removed stays removed", now.any { it.uid == blue.uid })
        assertEquals("the person's colour stays", "orange", now.first { it.uid == yellow.uid }.colour)
        val uncut = now.first { it.uid == cut.uid }
        assertFalse("the e-reader's uncut words replace the capped ones", uncut.endGuessed)
        assertTrue(uncut.quote.endsWith("she had no knowledge of it."))
        assertEquals("the app's colour kept on the uncut words", "pink", uncut.colour)
        assertTrue(now.any { it.quote.startsWith("\"Do you not want") || it.quote.startsWith("“Do you not want") })

        // the person says this isn't their copy after all: what was imported goes, their own rows stay
        rows.write(Annotation("mine", "pp", Kind.HIGHLIGHT, Anchor("Mr. Bennet made no answer."), Placement.PLACED, quote = "Mr. Bennet made no answer."))
        val inc = t.status(listOf(pp)).first { it.incoming.book.title.startsWith("Pride") }.incoming
        t.decide(inc, null, now = 5)
        assertEquals(KindleTransfer.State.NO_COPY, t.status(listOf(pp)).first { it.incoming == inc }.state)
        settle(listOf(pp))
        assertEquals(listOf("mine"), rows.current("pp").map { it.uid })
        // …and pairs it again: what the re-pairing took out comes back
        t.decide(inc, "pp", now = 6)
        settle(listOf(pp))
        assertTrue(rows.current("pp").size > 1)

        // the rows say what came and how it was paired, readable on another device
        val journal = File(dir, "kindle/phone.jsonl").readLines().map { JSONObject(it).getString("t") }
        assertTrue(journal.containsAll(listOf("arrived", "pair", "placed")))
        assertEquals(3, File(dir, "kindle/arrived").listFiles()!!.size)
    }

    /** A highlight made longer at its start on the Kindle is still one highlight after the next import (2026-12-13). */
    @Test fun aHighlightMadeLongerAtItsStartIsNotDoubled() {
        fun clip(loc: String, words: String, at: String) = "Pride and Prejudice (Austen, Jane)\n- Your Highlight on page 5 | Location $loc | Added on Sunday, 16 November 2026 $at\n\n$words\n==========\n"
        val short = clip("99-100", "He had always intended to visit him, though to the last always assuring his wife that he should not go;", "21:04:11")
        val long = clip("98-100", "Mr. Bennet was among the earliest of those who waited on Mr. Bingley. He had always intended to visit him, though to the last always assuring his wife that he should not go;", "21:09:30")
        for (removedHere in listOf(false, true)) {
            val t = KindleTransfer(File(Files.createTempDirectory("kindle-longer").toFile(), "kindle"), "phone")
            val rows = Rows()
            fun settle() = t.settle(t.status(listOf(pp)), { BookText(chapters) }, rows::of, rows::write, now = 1)
            t.receive("My Clippings.txt", short.toByteArray(), now = 1); settle()
            val first = rows.current("pp").single()
            rows.write(first.copy(colour = "blue"))                  // the person's colour, set here
            if (removedHere) rows.write(first.copy(deleted = true))
            // the e-reader's file is a log: the old entry stays in it and the longer one is added
            t.receive("My Clippings.txt", (short + long).toByteArray(), now = 2); settle()
            val now = rows.current("pp")
            if (removedHere) assertTrue("removed here: the longer one is not brought back", now.isEmpty())
            else {
                assertEquals("one highlight, not two over each other", 1, now.size)
                assertTrue(now.single().quote.startsWith("Mr. Bennet was among")); assertEquals("blue", now.single().colour)
            }
            assertTrue("nothing changed, nothing placed again", settle().isEmpty())
        }
    }

    @Test fun unsureWaitsForAYesAndCopiesAreFound() {
        val dir = Files.createTempDirectory("kindle-door").toFile()
        val t = KindleTransfer(dir, "computer")
        t.receive("My Clippings.txt", sample("My Clippings.txt"))
        val lib = listOf(BookMatch.LibraryBook("pj", "Pride and Joy", listOf("Jane Austin")))
        val pride = t.status(lib).first { it.incoming.book.title.startsWith("Pride") }
        assertEquals(KindleTransfer.State.TO_CONFIRM, pride.state)
        t.decide(pride.incoming, "pj")
        assertEquals(KindleTransfer.State.IN_BOOK, t.status(lib).first { it.incoming.book.title.startsWith("Pride") }.state)

        val waiting = t.status(emptyList()).filter { it.state == KindleTransfer.State.WAITING }.map { it.incoming }
        val found = listOf(
            BookMatch.LibraryBook("/books/persuasion.epub", "Persuasion", listOf("Jane Austen")),
            BookMatch.LibraryBook("/books/emma.epub", "Emma", listOf("Jane Austen")),
        )
        val pairs = CopyFinder.find(waiting, found)
        assertEquals(listOf("/books/persuasion.epub"), pairs.map { it.second.id })
    }

    @Test fun pastedWordsComeThroughTheSameDoor() {
        val dir = Files.createTempDirectory("kindle-door").toFile()
        val t = KindleTransfer(dir, "computer")
        val p = t.receivePasted(String(sample("notebook-web.txt")))
        assertEquals(KindleIntake.Format.WEB, p.format)
        assertNotNull(t.incoming().singleOrNull())
        assertFalse(t.receivePasted("hello").isNotes)
        assertEquals(1, t.arrivals().size)
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> for ((n, b) in entries) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return out.toByteArray()
    }
}

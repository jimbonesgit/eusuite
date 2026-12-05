package com.eumeter.eubooks.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KindleParseTest {

    private val clippings = "﻿" + """
Pride and Prejudice (Penguin Classics) (Austen, Jane)
- Your Highlight on page 1 | Location 7-8 | Added on Monday, 4 March 2019 22:21:12

It is a truth universally acknowledged
==========
Pride and Prejudice (Penguin Classics) (Austen, Jane)
- Your Highlight on page 1 | Location 7-9 | Added on Monday, 4 March 2019 22:21:40

It is a truth universally acknowledged, that a single man in possession of a good fortune
==========
Pride and Prejudice (Penguin Classics) (Austen, Jane)
- Your Note on page 1 | Location 9 | Added on Monday, 4 March 2019 22:22:00

the famous opening
==========
Pride and Prejudice (Penguin Classics) (Austen, Jane)
- Your Bookmark on page 3 | Location 40 | Added on Monday, 4 March 2019 22:30:00


==========
Der Process (Kafka, Franz)
- Ihre Markierung auf Seite 7 | bei Position 1180-89 | Hinzugefügt am Dienstag, 5. März 2019 08:00:00

Jemand mußte Josef K. verleumdet haben
==========
Der Process (Kafka, Franz)
- Ihre Notiz bei Position 1189 | Hinzugefügt am Dienstag, 5. März 2019 08:01:00

Anfang
==========
Some Old Book
- Highlight Loc. 180-81 | Added on Friday, January 6, 2012, 10:00 PM

An old Kindle's way of writing it.
==========
""".trimStart().replace("\n", "\r\n")

    @Test fun myClippingsReadsStructureNotWords() {
        val books = MyClippings.parse(clippings)
        assertEquals(3, books.size)
        val pp = books[0]
        assertEquals("Pride and Prejudice (Penguin Classics)", pp.title)
        assertEquals("Austen, Jane", pp.author)
        assertEquals(4, pp.clips.size)
        assertEquals(Kind.HIGHLIGHT, pp.clips[0].kind)
        assertEquals("1", pp.clips[0].page)
        assertEquals(7, pp.clips[0].locStart); assertEquals(8, pp.clips[0].locEnd)
        assertEquals(Kind.NOTE, pp.clips[2].kind)
        assertEquals(Kind.BOOKMARK, pp.clips[3].kind)
        assertEquals("", pp.clips[3].text)

        val kafka = books[1]
        assertEquals("Kafka, Franz", kafka.author)
        assertEquals(Kind.HIGHLIGHT, kafka.clips[0].kind)
        assertEquals("7", kafka.clips[0].page)
        assertEquals(1180, kafka.clips[0].locStart); assertEquals(1189, kafka.clips[0].locEnd)
        assertEquals(Kind.NOTE, kafka.clips[1].kind)
        assertEquals(1189, kafka.clips[1].locStart)

        val old = books[2]
        assertEquals("", old.author)
        assertEquals(180, old.clips[0].locStart); assertEquals(181, old.clips[0].locEnd)
    }

    @Test fun tidyKeepsTheNewestVersionAndAttachesTheNote() {
        val pp = KindleImport.combine(MyClippings.parse(clippings)).first { it.title.startsWith("Pride") }
        val hs = pp.clips.filter { it.kind == Kind.HIGHLIGHT }
        assertEquals("the extended highlight replaced the first version", 1, hs.size)
        assertTrue(hs[0].text.endsWith("good fortune"))
        assertEquals("the famous opening", hs[0].note)
        assertTrue(pp.clips.none { it.kind == Kind.NOTE })
        assertEquals(1, pp.clips.count { it.kind == Kind.BOOKMARK })
    }

    @Test fun twoHighlightsSideBySideStayTwo() {
        val a = KindleClip(Kind.HIGHLIGHT, "The first sentence, highlighted on its own.", locStart = 10, locEnd = 11, source = MyClippings.SOURCE, seq = 0)
        val b = KindleClip(Kind.HIGHLIGHT, "A different sentence right after it.", locStart = 11, locEnd = 12, source = MyClippings.SOURCE, seq = 1)
        assertEquals(2, KindleImport.tidy(KindleBook("T", "", listOf(a, b))).clips.size)
    }

    private val notebook = """
<html><body><div class="bodyContainer">
<div class="notebookFor">Notebook Export</div>
<div class="bookTitle">Pride and Prejudice
</div>
<div class="authors">
Jane Austen
</div>
<hr />
<div class="sectionHeading">Chapter 1</div>
<div class="noteHeading">Highlight (<span class="highlight_blue">blue</span>) - Page 1 · Location 7</div>
<div class="noteText">It is a truth universally acknowledged, that a single man&#8230;</h3>
<div class="noteHeading">Note - Page 1 · Location 9</div>
<div class="noteText">the famous opening</div>
<div class="noteHeading">Highlight (<span class="highlight_pink">pink</span>) - Page 2 · Location 30</div>
<div class="noteText">Mr. Bennet was so odd a mixture of quick parts, sarcastic humour, reserve, and caprice</div>
</div></body></html>
"""

    @Test fun notebookToleratesItsOwnBrokenHtml() {
        val b = KindleNotebook.parse(notebook)
        assertNotNull(b)
        assertEquals("Pride and Prejudice", b!!.title)
        assertEquals("Jane Austen", b.author)
        assertEquals(3, b.clips.size)
        assertEquals("blue", b.clips[0].colour)
        assertTrue(b.clips[0].text.endsWith("single man…"))
        assertEquals(7, b.clips[0].locStart)
        assertEquals("1", b.clips[0].page)
        assertEquals(Kind.NOTE, b.clips[1].kind)
        assertEquals("pink", b.clips[2].colour)
    }

    @Test fun bothSourcesMakeOneHighlightWithTheFullWordsAndTheAppsColour() {
        val books = KindleImport.combine(MyClippings.parse(clippings) + listOfNotNull(KindleNotebook.parse(notebook)))
        val pp = books.filter { it.title.contains("Pride") }
        assertEquals("one book from two files", 1, pp.size)
        assertEquals("Pride and Prejudice", pp[0].title)
        val first = pp[0].clips.first { it.kind == Kind.HIGHLIGHT && it.locStart == 7 }
        assertTrue("the e-reader's uncut words", first.text.endsWith("good fortune"))
        assertEquals("blue", first.colour)
        assertEquals(false, first.maybeCut)
        assertEquals("the same note from both files is one", "the famous opening", first.note)
        assertEquals(2, pp[0].clips.count { it.kind == Kind.HIGHLIGHT })
    }
}

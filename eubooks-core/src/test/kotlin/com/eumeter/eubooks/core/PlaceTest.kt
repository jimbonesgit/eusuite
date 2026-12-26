package com.eumeter.eubooks.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceTest {

    @Test fun foldIgnoresTypographyAndMapsBack() {
        val s = "“Oﬃce” — it’s­ here…  now"
        val f = Fold.fold(s)
        assertEquals("\"office\" - it's here... now", f.text)
        val i = f.text.indexOf("it's")
        assertEquals("it’s­", s.substring(f.start(i), f.end(i, i + 4)))
        assertEquals(Fold.key("Café"), Fold.key("cafe"))
    }

    @Test fun matchingBooksSeesThroughEditionNoise() {
        val lib = listOf(
            BookMatch.LibraryBook("a", "Pride & Prejudice", listOf("Jane Austen")),
            BookMatch.LibraryBook("b", "Persuasion", listOf("Jane Austen")),
            BookMatch.LibraryBook("c", "Pride and Joy", listOf("Someone Else")),
        )
        val r = BookMatch.match(KindleBook("Pride and Prejudice (Penguin Classics)", "Austen, Jane", emptyList()), lib)
        assertEquals("a", r.best!!.book.id)
        assertTrue(r.sure)
        val unsure = BookMatch.match(KindleBook("Pride", "", emptyList()), lib)
        assertFalse(unsure.sure)
    }

    // A book of 6 chapters, each of 40 distinct sentences. Chapters 2 and 5 hold the same line.
    private val repeated = "The door was open."
    private val chapters = (1..6).map { c ->
        (1..40).joinToString(" ") { s ->
            when {
                (c == 2 || c == 5) && s == 20 -> repeated
                c == 3 && s == 7 -> "She said, “It’s the ﬁnest thing I have ever seen” — and meant it."
                else -> "Chapter $c sentence $s tells of item ${c * 100 + s} and nothing more."
            }
        }
    }
    private val book = BookText(chapters)

    /** Kindle's location for a place: ~140 characters each, after 25 of Kindle's own front matter. */
    private fun loc(chapter: Int, needle: String): Int {
        var before = 0
        for (i in 0 until chapter) before += Fold.fold(chapters[i]).length + 1
        return 25 + (before + Fold.fold(chapters[chapter]).text.indexOf(Fold.key(needle))) / 140
    }

    private fun clip(text: String, chapter: Int, needle: String = text, seq: Int, cut: Boolean = false) =
        KindleClip(Kind.HIGHLIGHT, text, locStart = loc(chapter, needle), locEnd = loc(chapter, needle) + 1,
            source = if (cut) KindleNotebook.SOURCE else MyClippings.SOURCE, seq = seq, maybeCut = cut)

    private fun place(vararg clips: KindleClip) = Placer.place(book, KindleBook("B", "", clips.toList()), "book1", "w", 1)

    // unique highlights across the book, which calibrate it
    private val calibrating = listOf(
        clip("Chapter 1 sentence 10 tells of item 110 and nothing more.", 0, seq = 0),
        clip("Chapter 2 sentence 30 tells of item 230 and nothing more.", 1, seq = 1),
        clip("Chapter 4 sentence 5 tells of item 405 and nothing more.", 3, seq = 2),
        clip("Chapter 6 sentence 33 tells of item 633 and nothing more.", 5, seq = 3),
    )

    @Test fun exactWordsPlaceDespiteTypography() {
        val rows = place(clip("She said, \"It's the finest thing I have ever seen\" - and meant it.", 2, "She said", seq = 9))
        val a = rows.single()
        assertEquals(Placement.PLACED, a.placement)
        assertEquals(2, a.anchor!!.chapter)
        assertEquals("She said, “It’s the ﬁnest thing I have ever seen” — and meant it.", a.anchor!!.exact)
        assertEquals(chapters[2].substring(a.anchor!!.start, a.anchor!!.end), a.anchor!!.exact)
    }

    @Test fun aRepeatedLineGoesWhereItsLocationPoints() {
        val rows = place(*(calibrating + clip(repeated, 4, seq = 5)).toTypedArray())
        val a = rows.last()
        assertEquals(4, a.anchor!!.chapter)
        // (a few words that stand in several places are for the person to check, wherever they go: the fourth walk)
        assertEquals(Placement.CHECK, a.placement)
        val early = place(*(calibrating + clip(repeated, 1, seq = 5)).toTypedArray()).last()
        assertEquals(1, early.anchor!!.chapter)
    }

    @Test fun anotherEditionsWordingStillPlaces() {
        // the person's copy says "item 312 and nothing more"; Kindle's edition said "item 312 and nothing else"
        val rows = place(*(calibrating + clip("Chapter 3 sentence 12 tells of item 312 and nothing else.", 2, "Chapter 3 sentence 12", seq = 6)).toTypedArray())
        val a = rows.last()
        assertTrue(a.placement != Placement.UNPLACED)
        assertTrue(a.score >= Placer.CHECK_AT)
        assertTrue(a.anchor!!.exact.startsWith("Chapter 3 sentence 12 tells of item 312"))
    }

    @Test fun aCutQuoteEndsAtItsSentenceAndAsksToBeChecked() {
        val rows = place(*(calibrating + clip("Chapter 5 sentence 8 tells of item…", 4, "Chapter 5 sentence 8", seq = 7, cut = true)).toTypedArray())
        val a = rows.last()
        assertTrue(a.endGuessed)
        assertEquals(Placement.CHECK, a.placement)
        assertEquals("Chapter 5 sentence 8 tells of item 508 and nothing more.", a.anchor!!.exact)
    }

    @Test fun whatIsNotInTheBookIsKeptUnplaced() {
        val a = place(clip("Words this copy of the book never had in any chapter.", 0, "Chapter 1 sentence 1", seq = 8)).single()
        assertEquals(Placement.UNPLACED, a.placement)
        assertNull(a.anchor)
        assertEquals("Words this copy of the book never had in any chapter.", a.quote)
    }

    @Test fun aBookmarkBecomesAPosition() {
        val mark = KindleClip(Kind.BOOKMARK, "", locStart = loc(3, "Chapter 4 sentence 20 "), source = MyClippings.SOURCE, seq = 10)
        val a = place(*(calibrating + mark).toTypedArray()).last()
        assertEquals(Placement.PLACED, a.placement)
        assertEquals(3, a.anchor!!.chapter)
        assertTrue(kotlin.math.abs(a.anchor!!.start - chapters[3].indexOf("Chapter 4 sentence 20 ")) < 300)
    }

    @Test fun importingTwiceMakesTheSameRowsAndJournalsMerge() {
        val one = place(*calibrating.toTypedArray())
        val two = place(*calibrating.toTypedArray())
        assertEquals(one.map { it.uid }, two.map { it.uid })
        val lines = one.map { it.toJson().toString() } +
            one[0].copy(colour = "pink", updatedAt = 2).toJson().toString() +
            one[1].copy(deleted = true, updatedAt = 2).toJson().toString()
        val now = Annotation.current(lines.asSequence())
        assertEquals(3, now.size)
        assertEquals("pink", now.first { it.uid == one[0].uid }.colour)
        assertEquals(one[2], Annotation.fromJson(JSONObject(one[2].toJson().toString())))
    }
}

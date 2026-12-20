package com.eumeter.eubooks.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookFindTest {
    private val chapters = listOf(
        "The river\nIt ran on past the stone, and Zoë said “don’t look back”, " + "so nobody did. ".repeat(20),
        "Morning\nThe RIVER was gone.",
    )
    private val find = BookFind(chapters.map { { it } })

    @Test fun everyPlaceInReadingOrder() {
        val hits = find.find("river")
        assertEquals(listOf(0, 1), hits.map { it.chapter })
        assertEquals("river", chapters[0].substring(hits[0].start, hits[0].end))
        assertEquals("RIVER", chapters[1].substring(hits[1].start, hits[1].end))
        for (h in hits) assertEquals(chapters[h.chapter].substring(h.start, h.end), h.line.substring(h.from, h.to))
    }

    @Test fun quotesAndAccentsDoNotHideAPlace() {
        assertEquals("don’t look", find.find("DON'T look").single().let { chapters[0].substring(it.start, it.end) })
        assertEquals("Zoë", find.find("zoe").single().let { chapters[0].substring(it.start, it.end) })
    }

    @Test fun theLineStaysInItsParagraph() {
        val h = find.find("stone").single()
        assertTrue(h.line, h.line.startsWith("It ran on")); assertTrue(h.line, h.line.endsWith("…"))
        assertEquals("The RIVER was gone.", find.find("was gone").single().line)
    }

    @Test fun nothingTypedNothingFoundAndALimit() {
        assertTrue(find.find("  ").isEmpty()); assertTrue(find.find("elephant").isEmpty())
        assertEquals(5, find.find("nobody", limit = 5).size)
    }
}

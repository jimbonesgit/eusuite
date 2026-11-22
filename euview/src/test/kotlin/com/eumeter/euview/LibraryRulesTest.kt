package com.eumeter.euview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryRulesTest {
    private fun r(u: String, at: Long = 0) = Recent(u, u, null, null, at)

    @Test fun recentGoesToFrontOnceAndIsCapped() {
        val list = listOf(r("a"), r("b"), r("c"))
        assertEquals(listOf("b", "a", "c"), LibraryRules.addRecent(list, r("b")).map { it.uri })
        val capped = LibraryRules.addRecent(list, r("d"), cap = 3)
        assertEquals(listOf("d", "a", "b"), capped.map { it.uri })
        assertEquals(listOf("c"), LibraryRules.dropped(list, capped).map { it.uri })
    }

    @Test fun placeAddedOnce() {
        val p = Place("t", "T", 1)
        assertEquals(1, LibraryRules.addPlace(listOf(p), p.copy(addedAt = 2)).size)
    }

    @Test fun progressOnRecentRows() {
        assertEquals("p. 42 of 310", LibraryRules.progressLabel(42, 310, null))
        assertEquals("p. 42", LibraryRules.progressLabel(42, null, null))
        assertEquals("37%", LibraryRules.progressLabel(null, null, 37))
        // at the start, or nothing known: nothing said
        assertNull(LibraryRules.progressLabel(null, 310, null))
        assertNull(LibraryRules.progressLabel(1, 310, null))
        assertNull(LibraryRules.progressLabel(null, null, 0))
        // a page count that no longer fits (the file changed): the page alone
        assertEquals("p. 42", LibraryRules.progressLabel(42, 12, null))
    }

    @Test fun engineMimes() {
        assertEquals("text/javascript", Engines.mimeOf("engines/pdfjs/build/pdf.min.mjs"))
        assertEquals("application/wasm", Engines.mimeOf("x/openjpeg.wasm"))
        assertEquals("application/octet-stream", Engines.mimeOf("cmaps/Adobe-GB1-0.bcmap"))
    }

    @Test fun recentsAreSearchedByEveryWordOfTheirName() {
        fun n(name: String) = Recent(name, name, null, null, 0)
        val list = listOf(n("Tax return 2025.pdf"), n("holiday.jpg"), n("return ticket.PDF"))
        assertEquals(list, LibraryRules.search(list, "  "))
        assertEquals(listOf("Tax return 2025.pdf", "return ticket.PDF"), LibraryRules.search(list, "RETURN").map { it.name })
        assertEquals(listOf("return ticket.PDF"), LibraryRules.search(list, "pdf ticket").map { it.name })
        assertEquals(emptyList<Recent>(), LibraryRules.search(list, "nothing"))
    }

    @Test fun aLentFileSaysWhereToAskForItAgain() {
        assertNull(LibraryRules.lentLabel(Recent("u", "a", null, null, 0)))
        assertEquals("Lent for one look: ask for it again in WhatsApp", LibraryRules.lentLabel(Recent("u", "a", null, null, 0, lent = true, from = "WhatsApp")))
        assertEquals("Lent for one look: ask for it again in the app it came from", LibraryRules.lentLabel(Recent("u", "a", null, null, 0, lent = true)))
    }
}

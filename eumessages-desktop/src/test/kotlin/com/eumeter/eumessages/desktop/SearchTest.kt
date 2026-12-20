package com.eumeter.eumessages.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Finding an old message: every word, any order, name or messages (shared/Search.kt), against real SQLite. */
class SearchTest {
    @get:Rule val tmp = TemporaryFolder()
    /** (times that could be true: one from 1970 counts as now, and two landing in the same millisecond have no order) */
    private val T = 1_790_000_000_000L

    private fun store(): Store = Store(tmp.newFolder()).apply {
        ingest("org.signal", Parsed("a", "Anna Berg", false, true, listOf(
            Incoming("Anna Berg", "dinner on Tuesday?", T + 1_000, false),
            Incoming("Anna Berg", "bring the 50% voucher", T + 2_000, false),
        )))
        ingest("org.signal", Parsed("b", "Bob", false, true, listOf(Incoming("Bob", "Tuesday works for dinner with anna", T + 3_000, false))))
        ingest("org.signal", Parsed("c", "Cleo", false, true, listOf(Incoming("Cleo", "dinner", T + 4_000, false))))
    }

    @Test fun everyWordInAnyOrderInNameOrMessages() {
        val s = store()
        val hits = s.conversations(null, "tuesday   anna", false, false).map { it.conv.title }
        assertEquals(listOf("Bob", "Anna Berg"), hits)
    }

    @Test fun theLineShownHoldsTheWordsTheNameLacks() {
        val s = store()
        val anna = s.conversations(null, "anna dinner", false, false).first { it.conv.title == "Anna Berg" }
        assertEquals("dinner on Tuesday?", anna.snippet)
        val byName = s.conversations(null, "berg", false, false).single()
        assertNull(byName.snippet)
    }

    @Test fun percentAndUnderscoreAreThemselves() {
        val s = store()
        assertEquals(listOf("Anna Berg"), s.conversations(null, "50%", false, false).map { it.conv.title })
        assertEquals(emptyList<String>(), s.conversations(null, "%", false, false).map { it.conv.title }.filter { it != "Anna Berg" })
    }
}

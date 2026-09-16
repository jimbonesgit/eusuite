package com.eumeter.ui.cabinet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private object KindRef {
    val DRAWER = DrawerListItem.Kind.DRAWER
    val NOTE = DrawerListItem.Kind.NOTE
    val FILE = DrawerListItem.Kind.FILE
}

class CabinetSearchTest {
    private val k = KindRef
    private val entries = listOf(
        SearchEntry("d1", k.DRAWER, "Tax", place = "Work"),
        SearchEntry("n1", k.NOTE, "Tax return 2025", text = "figures for the accountant", modifiedAt = 10),
        SearchEntry("n2", k.NOTE, "Groceries", text = "milk\neggs\nremember the TAX receipt for the car", modifiedAt = 30),
        SearchEntry("n3", k.NOTE, "Holiday", text = "beach", modifiedAt = 20),
        SearchEntry("f1", k.FILE, "tax-scan.pdf"),
    )

    @Test
    fun `names come first, exact then prefix then contains, text hits below`() {
        val r = CabinetSearch.run("tax", entries)
        assertEquals(listOf("d1", "n1", "f1"), r.byName.map { it.entry.key })
        assertEquals(listOf("n2"), r.inText.map { it.entry.key })
        assertEquals("milk eggs remember the TAX receipt for the car", r.inText.single().snippet)
    }

    @Test
    fun `a note is listed once even when both name and text match`() {
        val r = CabinetSearch.run("accountant", entries + SearchEntry("n4", k.NOTE, "Accountant", text = "the accountant"))
        assertEquals(listOf("n4"), r.byName.map { it.entry.key })
        assertEquals(listOf("n1"), r.inText.map { it.entry.key })
    }

    @Test
    fun `every term must appear, case-insensitively, in either place`() {
        val r = CabinetSearch.run("Return 2025", entries)
        assertEquals(listOf("n1"), r.byName.map { it.entry.key })
        assertTrue(r.inText.isEmpty())
        val t = CabinetSearch.run("receipt car", entries)
        assertEquals(listOf("n2"), t.inText.map { it.entry.key })
    }

    @Test
    fun `text hits are newest first`() {
        val r = CabinetSearch.run("e", listOf(
            SearchEntry("a", k.NOTE, "x", text = "eel", modifiedAt = 1),
            SearchEntry("b", k.NOTE, "y", text = "bee", modifiedAt = 5),
        ))
        assertEquals(listOf("b", "a"), r.inText.map { it.entry.key })
    }

    @Test
    fun `blank query is no search`() {
        assertTrue(CabinetSearch.run("   ", entries).isEmpty)
        assertEquals("", CabinetSearch.run("", entries).query)
    }

    @Test
    fun `snippet is cut with ellipses and folded to one line`() {
        val text = "a".repeat(100) + "\n\nneedle here\n" + "b".repeat(100)
        val s = CabinetSearch.snippet(text, terms = listOf("needle"))
        assertTrue(s.startsWith("…"))
        assertTrue(s.endsWith("…"))
        assertTrue(s.contains("needle here"))
        assertTrue(!s.contains("\n"))
    }
}

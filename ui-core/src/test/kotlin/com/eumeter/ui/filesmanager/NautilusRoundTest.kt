package com.eumeter.ui.filesmanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-11-30's round beside GNOME's Files (docs/EUFILES_VS_NAUTILUS.md): natural order, the path bar's Tab, F2's pick. */
class NautilusRoundTest {

    private fun sorted(vararg names: String) = names.sortedWith { a, b -> NaturalNames.compare(a, b) }

    @Test fun `numbers in names sort as numbers`() {
        assertEquals(listOf("photo-1.jpg", "photo-2.jpg", "photo-10.jpg", "photo-100.jpg"), sorted("photo-10.jpg", "photo-100.jpg", "photo-2.jpg", "photo-1.jpg"))
        assertEquals(listOf("Chapter 9", "chapter 10", "Chapter 11"), sorted("Chapter 11", "chapter 10", "Chapter 9"))
    }

    @Test fun `case aside, and leading zeros only break a tie`() {
        assertEquals(listOf("a", "B", "c"), sorted("c", "B", "a"))
        assertEquals(listOf("v7", "v007", "v8"), sorted("v007", "v8", "v7"))
        assertEquals(listOf("x", "x1", "xa"), sorted("xa", "x1", "x"))
    }

    @Test fun `a huge number neither overflows nor misorders`() {
        assertEquals(listOf("f99999999999999999999", "f100000000000000000000"), sorted("f100000000000000000000", "f99999999999999999999"))
    }

    @Test fun `the list sorts by name naturally, folders first`() {
        val l = listOf("b10", "b9", "a").map { Item(Loc("fs", "/t/$it"), it, false) } + Item(Loc("fs", "/t/z"), "z", true)
        assertEquals(listOf("z", "a", "b9", "b10"), ListColumns.ordered(l, SortBy.NAME, false).map { it.name })
        assertEquals(listOf("z", "b10", "b9", "a"), ListColumns.ordered(l, SortBy.NAME, true).map { it.name })
    }

    @Test fun `Tab completes a folder's name, or as far as the names agree`() {
        val names = listOf("Documents", "Downloads", "Desktop", ".config", "Music")
        assertEquals("/home/j/Music/", completedPath("/home/j/Mu", names))
        assertEquals("/home/j/Do", completedPath("/home/j/D", names.filter { it.startsWith("Do") }))
        assertEquals("/home/j/Documents/", completedPath("/home/j/doc", names))
        assertNull(completedPath("/home/j/Q", names))
        // a dot-name only when a dot was typed
        assertEquals("/home/j/.config/", completedPath("/home/j/.", names))
        assertEquals("/home/j/M", completedPath("/home/j/", listOf("Music", "Movies")))
    }

    @Test fun `F2 picks the name, not its kind`() {
        assertEquals(6, stemEnd("report.pdf", false))
        assertEquals(6, stemEnd("backup.tar.gz", false))
        assertEquals(".bashrc".length, stemEnd(".bashrc", false))
        assertEquals("notes".length, stemEnd("notes", false))
        assertEquals("my.folder".length, stemEnd("my.folder", true))
        assertEquals("v1.2.zip".lastIndexOf('.'), stemEnd("v1.2.zip", false))
    }

    @Test fun `kept listings stay under their budget, the newest always kept`() {
        val big = (1..20_000).map { Item(Loc("fs", "/big/$it"), "$it", false) }
        LastListings.keep(Loc("fs", "/a"), false, 0, big)
        LastListings.keep(Loc("fs", "/b"), false, 0, big.toList())
        assertNull(LastListings.of(Loc("fs", "/a"), false, 0))
        assertTrue(LastListings.of(Loc("fs", "/b"), false, 0) != null)
    }
}

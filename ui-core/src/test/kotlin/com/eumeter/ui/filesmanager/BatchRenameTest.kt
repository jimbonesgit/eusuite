package com.eumeter.ui.filesmanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchRenameTest {
    @Test fun `find and replace changes every name that has the text`() {
        assertEquals(listOf("trip-1.jpg", "trip-2.jpg", "notes.txt"), BatchRename.replaced(listOf("IMG-1.jpg", "IMG-2.jpg", "notes.txt"), "IMG", "trip"))
        assertEquals(listOf("a", "b"), BatchRename.replaced(listOf("a", "b"), "", "x"))
    }

    @Test fun `numbering keeps each ending and pads the numbers`() {
        assertEquals(listOf("Rome 1.jpg", "Rome 2.png", "Rome 3"), BatchRename.numbered(listOf("a.jpg", "b.png", "c"), listOf(false, false, false), " Rome "))
        // a folder's dot is part of its name, not an ending
        assertEquals(listOf("Set 1", "Set 2.txt"), BatchRename.numbered(listOf("v1.2", "x.txt"), listOf(true, false), "Set"))
        assertEquals("N 01.x", BatchRename.numbered((1..12).map { "f$it.x" }, List(12) { false }, "N").first())
    }

    @Test fun `new names that would collide are refused with the reason`() {
        assertNull(BatchRename.problem(listOf("a", "b"), listOf("c", "d"), others = listOf("z")))
        assertNull(BatchRename.problem(listOf("a", "b"), listOf("a", "d"), others = emptyList()))      // one keeps its name
        assertEquals("Two would be called “c”.", BatchRename.problem(listOf("a", "b"), listOf("c", "c"), emptyList()))
        assertEquals("“z” is already here.", BatchRename.problem(listOf("a", "b"), listOf("z", "d"), listOf("z")))
        assertEquals("“b” is one of the names being changed.", BatchRename.problem(listOf("a", "b"), listOf("b", "c"), emptyList()))
        assertNotNull(BatchRename.problem(listOf("a"), listOf(" "), emptyList()))
        assertNotNull(BatchRename.problem(listOf("a"), listOf("x/y"), emptyList()))
        // the phone's storage: names differing only by case are the same
        assertNull(BatchRename.problem(listOf("a"), listOf("Z"), listOf("z")))
        assertNotNull(BatchRename.problem(listOf("a"), listOf("Z"), listOf("z"), ignoreCase = true))
    }

    @Test fun `only the names that change are renamed`() {
        assertEquals(listOf("b" to "c"), BatchRename.changes(listOf("a", "b"), listOf("a", "c")))
    }

    @Test fun `a pattern selects by star, question mark or plain text`() {
        assertTrue(NamePattern.matches("*.png", "Shot.PNG"))
        assertFalse(NamePattern.matches("*.png", "shot.png.bak"))
        assertTrue(NamePattern.matches("IMG_20??.jpg", "img_2024.jpg"))
        assertTrue(NamePattern.matches("report", "Annual Report (final).pdf"))
        assertTrue(NamePattern.matches("a+b*", "a+b.txt"))
        assertFalse(NamePattern.matches("", "anything"))
    }
}

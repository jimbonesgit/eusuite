package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Retiring cabinets/: only folders that are really empty go — a failed listing never deletes a person's files. */
class EmptyFolderSweepTest {

    /** A folder tree; [failing] folders list as empty (as DocumentFile.listFiles does when its query fails). */
    private class Tree(val failing: Set<String> = emptySet()) {
        val kids = mutableMapOf<String, MutableList<String>>()
        val dirs = mutableSetOf<String>()
        val deleted = mutableListOf<String>()
        fun dir(path: String) { dirs += path; kids.getOrPut(path) { mutableListOf() }; parent(path)?.let { kids.getOrPut(it) { mutableListOf() } += path } }
        fun file(path: String) { parent(path)?.let { kids.getOrPut(it) { mutableListOf() } += path } }
        private fun parent(p: String) = p.substringBeforeLast('/', "").ifEmpty { null }
        fun list(p: String): List<String> = if (p in failing) emptyList() else kids[p].orEmpty().toList()
        /** The provider asked directly: a failing folder can't say, so it isn't confirmed. */
        fun confirmsEmpty(p: String): Boolean = p !in failing && kids[p].orEmpty().isEmpty()
        fun sweep(root: String) = EmptyFolderSweep.sweep(root, ::list, { it in dirs }, ::confirmsEmpty, { deleted += it; parent(it)?.let { pa -> kids[pa]?.remove(it) }; true })
    }

    @Test fun `empty folders go, folders with files stay`() {
        val t = Tree()
        t.dir("cabinets"); t.dir("cabinets/A"); t.dir("cabinets/A/B"); t.dir("cabinets/C")
        t.file("cabinets/C/scan.pdf")
        assertFalse(t.sweep("cabinets"))
        assertEquals(listOf("cabinets/A/B", "cabinets/A"), t.deleted)
    }

    @Test fun `a folder whose listing failed is never deleted - its files would go with it`() {
        val t = Tree(failing = setOf("cabinets/C"))
        t.dir("cabinets"); t.dir("cabinets/C")
        t.file("cabinets/C/original.md")
        assertFalse(t.sweep("cabinets"))
        assertTrue("nothing deleted", t.deleted.isEmpty())
    }

    @Test fun `the root itself listing empty by failure is kept`() {
        val t = Tree(failing = setOf("cabinets"))
        t.dir("cabinets"); t.dir("cabinets/C")
        t.file("cabinets/C/original.md")
        assertFalse(t.sweep("cabinets"))
        assertTrue(t.deleted.isEmpty())
    }

    @Test fun `all empty - the root goes too`() {
        val t = Tree()
        t.dir("cabinets"); t.dir("cabinets/A")
        assertTrue(t.sweep("cabinets"))
        assertEquals(listOf("cabinets/A", "cabinets"), t.deleted)
    }

    @Test fun `a listing that says it failed is never taken for empty`() {
        val deleted = mutableListOf<String>()
        val went = EmptyFolderSweep.sweep("cabinets", { null }, { true }, { true }, { deleted += it; true })
        assertFalse(went)
        assertTrue(deleted.isEmpty())
    }
}

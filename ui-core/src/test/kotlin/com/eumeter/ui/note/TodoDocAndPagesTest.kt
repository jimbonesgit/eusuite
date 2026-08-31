package com.eumeter.ui.note

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The document rules both platforms now share. Each case is a thing a
 * person does to a list or a page, and the phone's behaviour is the spec.
 */
class TodoDocAndPagesTest {

    // ── Pages ────────────────────────────────────────────────────────────

    @Test
    fun `pages round-trip through the stored markdown`() {
        val doc = "intro\n\n## Work\n- [ ] a\n\n## Home\n- [x] b"
        val pages = parsePages(doc)
        assertEquals(listOf("", "Work", "Home"), pages.map { it.name })
        assertEquals(doc, buildDoc(pages))
    }

    @Test
    fun `a note without headings is one unnamed page`() {
        val pages = parsePages("just text")
        assertEquals(1, pages.size)
        assertEquals("", pages[0].name)
        assertEquals("just text", pages[0].content)
    }

    // ── Tasks ────────────────────────────────────────────────────────────

    @Test
    fun `a tick flips only that line`() {
        val lines = listOf("- [ ] one", "- [ ] two")
        assertEquals(listOf("- [x] one", "- [ ] two"), TodoDoc.toggle(lines, 0))
        assertNull(TodoDoc.toggle(listOf("plain"), 0))
    }

    @Test
    fun `a new task joins the last task block, a heading opens a section`() {
        var lines = TodoDoc.addTask(emptyList(), "first")
        assertEquals(listOf("- [ ] first"), lines)
        lines = TodoDoc.addTask(lines, "# Later")
        assertEquals(listOf("- [ ] first", "", "# Later"), lines)
        lines = TodoDoc.addTask(lines, "under heading")
        assertEquals(listOf("- [ ] first", "", "# Later", "- [ ] under heading"), lines)
    }

    @Test
    fun `editing keeps the box and a blank edit is a no-op`() {
        val lines = listOf("- [x] done")
        assertEquals(listOf("- [x] renamed"), TodoDoc.editTask(lines, 0, "renamed"))
        assertNull(TodoDoc.editTask(lines, 0, "   "))
        assertNull(TodoDoc.editTask(lines, 0, "done"))
    }

    @Test
    fun `move reshuffles and reports the landing index`() {
        val lines = listOf("- [ ] a", "- [ ] b", "- [ ] c")
        val (moved, at) = TodoDoc.move(lines, 0, 2)
        assertEquals(listOf("- [ ] b", "- [ ] c", "- [ ] a"), moved)
        assertEquals(2, at)
        assertEquals(lines to 1, TodoDoc.move(lines, 1, 1))
    }

    @Test
    fun `completions are the first version where a task turned checked`() {
        val versions = listOf(
            Triple("- [ ] a\n- [ ] b", 1L, null),
            Triple("- [x] a\n- [ ] b", 2L, null),
            Triple("- [x] a\n- [x] b", 3L, null),
            Triple("- [x] a\n- [x] b", 4L, null),
        )
        val done = TodoDoc.completions(versions)
        assertEquals(listOf("b" to 3L, "a" to 2L), done.map { it.label to it.timestamp })
    }

    @Test
    fun `rows skip blank lines and classify the rest`() {
        val rows = TodoDoc.rows(listOf("# Head", "", "- [x] t", "note"))
        assertTrue(rows[0] is TodoDoc.HeadingRow)
        assertTrue(rows[1] is TodoDoc.TaskRow && (rows[1] as TodoDoc.TaskRow).checked)
        assertTrue(rows[2] is TodoDoc.TextRow)
        assertEquals(3, rows.size)
    }
}

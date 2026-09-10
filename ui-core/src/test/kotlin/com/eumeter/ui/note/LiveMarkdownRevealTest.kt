package com.eumeter.ui.note

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The caret-scoped reveal (Obsidian's rule): a line the caret sits on keeps
 * its bullet or checkbox rendered; only a caret INSIDE the marker shows the
 * raw characters.
 */
class LiveMarkdownRevealTest {

    private fun render(source: String, caret: Int?) = renderLiveMarkdown(
        source = source,
        accent = Color.Blue,
        onSurface = Color.Black,
        codeBackground = Color.Gray,
        revealRange = caret?.let {
            val start = if (it == 0) 0 else source.lastIndexOf('\n', it - 1) + 1
            val end = source.indexOf('\n', it).let { e -> if (e == -1) source.length else e }
            start..end
        },
        caretRange = caret?.let { it..it },
    )

    @Test
    fun `marker end is the rendered prefix`() {
        assertEquals(2, markerEndOf("- a bullet"))
        assertEquals(6, markerEndOf("- [ ] a task"))
        assertEquals(6, markerEndOf("- [x] a done task"))
        assertEquals(3, markerEndOf("1. numbered"))
        assertEquals(2, markerEndOf("# heading"))
        assertNull(markerEndOf("plain prose"))
    }

    @Test
    fun `caret in the text keeps the bullet rendered`() {
        val src = "- hello"
        // Caret at the end of "hello" — writing prose, not editing the marker.
        val out = render(src, src.length).text.text
        assertTrue("expected a bullet glyph, got: $out", out.startsWith("•"))
    }

    @Test
    fun `caret inside the marker reveals the raw characters`() {
        val src = "- hello"
        val out = render(src, 1).text.text
        assertTrue("expected raw markdown, got: $out", out.startsWith("- "))
    }

    @Test
    fun `caret in a task's text keeps the checkbox glyph`() {
        val src = "- [ ] milk"
        val out = render(src, src.length).text.text
        assertTrue("expected a checkbox glyph, got: $out", out.startsWith("☐"))
    }

    @Test
    fun `caret inside a task's brackets reveals the source`() {
        val src = "- [ ] milk"
        val out = render(src, 3).text.text
        assertTrue("expected raw markdown, got: $out", out.startsWith("- [ ]"))
    }

    @Test
    fun `inline delimiters stay typeable on the caret's line`() {
        val src = "- some **bold** text"
        // Caret in the prose: bullet renders, but ** must still be there to edit.
        val out = render(src, src.length).text.text
        assertTrue("expected a bullet glyph, got: $out", out.startsWith("•"))
        assertTrue("expected raw inline syntax, got: $out", out.contains("**bold**"))
    }

    @Test
    fun `inline delimiters are hidden on untouched lines`() {
        val out = render("- some **bold** text", null).text.text
        assertTrue("text should survive, got: $out", out.contains("bold"))
        assertTrue("delimiters should be hidden, got: $out", !out.contains("**"))
    }

    /** The mapping must stay total and monotonic whatever is revealed. */
    @Test
    fun `offset mapping round-trips for every caret position`() {
        val src = "# Title\n- [ ] milk\n- some **bold** text\n1. one\n> quote\nplain"
        for (caret in 0..src.length) {
            val r = render(src, caret)
            var prev = -1
            for (o in 0..src.length) {
                val t = r.mapping.originalToTransformed(o)
                assertTrue("not monotonic at $o (caret $caret)", t >= prev)
                prev = t
                assertTrue(
                    "transformed $t out of range at $o (caret $caret)",
                    t in 0..r.text.length,
                )
                // And back again, in range.
                val back = r.mapping.transformedToOriginal(t)
                assertTrue(
                    "original $back out of range (caret $caret)",
                    back in 0..src.length,
                )
            }
        }
    }
}

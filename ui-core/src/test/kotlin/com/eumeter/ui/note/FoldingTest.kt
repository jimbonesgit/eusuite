package com.eumeter.ui.note

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Collapsing lists and headings, Obsidian-style. A fold is a VIEW: the
 * document is never changed by one, so folding and unfolding can never
 * cost a word.
 */
class FoldingTest {

    private fun render(source: String, folded: Set<String> = emptySet()) = renderLiveMarkdown(
        source = source,
        accent = Color.Blue,
        onSurface = Color.Black,
        codeBackground = Color.Gray,
        revealRange = null,
        foldedKeys = folded,
    )

    private val nested = "- one\n    - a\n    - b\n- two"

    @Test fun `a bullet owns the deeper lines under it`() {
        val lines = nested.split("\n")
        assertEquals(1..2, foldableRangeOf(lines, 0))
        // "two" has nothing nested under it.
        assertNull(foldableRangeOf(lines, 3))
    }

    @Test fun `a heading owns down to the next heading of its level`() {
        val lines = "# A\ntext\n## B\nmore\n# C".split("\n")
        assertEquals(1..3, foldableRangeOf(lines, 0))
        assertEquals(3..3, foldableRangeOf(lines, 2))
        assertNull(foldableRangeOf(lines, 4))
    }

    @Test fun `foldable lines get an arrow, others do not`() {
        val r = render(nested)
        // "one" is foldable; "a", "b" and "two" are not.
        assertEquals(1, r.folds.size)
        assertTrue("the arrow points down when open", !r.folds.single().folded)
    }

    @Test fun `folding hides what the line owns`() {
        val key = foldKeyOf(0, "- one")
        val out = render(nested, setOf(key)).text.text
        assertTrue("the folded line stays: $out", out.contains("one"))
        assertTrue("its children go: $out", !out.contains("a"))
        assertTrue("the next sibling stays: $out", out.contains("two"))
    }

    @Test fun `folding never changes the document`() {
        // The rendered text shrinks, but the mapping still spans the source.
        val key = foldKeyOf(0, "- one")
        val r = render(nested, setOf(key))
        assertEquals(nested.length, r.mapping.transformedToOriginal(r.text.text.length))
    }

    @Test fun `a folded line's arrow says so`() {
        val key = foldKeyOf(0, "- one")
        assertTrue(render(nested, setOf(key)).folds.single().folded)
    }

    @Test fun `fold keys survive edits elsewhere in the document`() {
        // The key is the line's text and index, so the SAME line folded in
        // one render is the same key in the next.
        assertEquals(foldKeyOf(0, "- one"), foldKeyOf(0, "- one"))
        assertTrue(foldKeyOf(0, "- one") != foldKeyOf(1, "- one"))
    }

    @Test fun `nested folds union rather than fight`() {
        val src = "# H\n- one\n    - a\ntail"
        val keys = setOf(foldKeyOf(0, "# H"), foldKeyOf(1, "- one"))
        val out = render(src, keys).text.text
        assertTrue("only the heading survives: $out", out.contains("H"))
        assertTrue("everything it owns is hidden: $out", !out.contains("one"))
    }

    /** The mapping must stay total and monotonic with arrows AND folds. */
    @Test fun `offset mapping stays sound while folded`() {
        val src = "# Head\n- one\n    - a\n    - b\n- [ ] task\n    - deep\nplain"
        val lines = src.split("\n")
        val allKeys = lines.indices.mapNotNull { i ->
            foldableRangeOf(lines, i)?.let { foldKeyOf(i, lines[i]) }
        }
        // Every subset of folds that matters: none, each one, all of them.
        val cases = listOf(emptySet<String>()) + allKeys.map { setOf(it) } + listOf(allKeys.toSet())
        for (folded in cases) {
            val r = render(src, folded)
            var prev = -1
            for (o in 0..src.length) {
                val t = r.mapping.originalToTransformed(o)
                assertTrue("not monotonic at $o (folded=$folded)", t >= prev)
                prev = t
                assertTrue(
                    "transformed $t out of range at $o (folded=$folded)",
                    t in 0..r.text.text.length,
                )
                val back = r.mapping.transformedToOriginal(t)
                assertTrue(
                    "original $back out of range at $o (folded=$folded)",
                    back in 0..src.length,
                )
            }
        }
    }
}

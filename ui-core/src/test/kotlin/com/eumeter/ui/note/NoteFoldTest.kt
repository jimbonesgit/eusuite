package com.eumeter.ui.note

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Folding must stay shut with the caret moved out of what it hides. */
class NoteFoldTest {
    private val text = "- a\n  - a1\n  - a2\n- b"

    @Test
    fun `folding a range that holds the caret moves the caret to the head line`() {
        val caret = text.indexOf("a2") // inside what "- a" owns
        val (keys, sel) = toggleFold(text, caret..caret, 0, emptySet())
        assertEquals(setOf(foldKeyOf(0, "- a")), keys)
        assertEquals(3..3, sel) // end of "- a"
        assertTrue("the fold stays shut", foldsToOpen(text, sel, keys).isEmpty())
    }

    @Test
    fun `a caret that later reaches into the fold opens it`() {
        val keys = setOf(foldKeyOf(0, "- a"))
        val inside = text.indexOf("a1")
        assertEquals(keys, foldsToOpen(text, inside..inside, keys))
        val onHead = 1
        assertTrue(foldsToOpen(text, onHead..onHead, keys).isEmpty())
        val below = text.indexOf("- b")
        assertTrue(foldsToOpen(text, below..below, keys).isEmpty())
    }

    @Test
    fun `toggling again unfolds and the arrow target starts at the line and ends at the prose`() {
        val keys = setOf(foldKeyOf(0, "- a"))
        assertEquals(emptySet<String>(), toggleFold(text, 0..0, 0, keys).first)
        val rendered = renderLiveMarkdown(
            text, androidx.compose.ui.graphics.Color.Red, androidx.compose.ui.graphics.Color.Black,
            androidx.compose.ui.graphics.Color.Gray, null, null, emptySet(),
        )
        val f = rendered.folds.single()
        assertEquals(0, f.origLineStart)
        assertEquals(2, f.origProseStart)
    }
}

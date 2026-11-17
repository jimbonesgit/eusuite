package com.eumeter.ui.note

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A tap under the last line writes at the END, however far the note is scrolled. */
class NoteDeadSpaceTest {
    private val textHeight = 5_000          // a long note
    private val viewport = 1_600f

    @Test fun `under the text of an unscrolled short note is the end`() {
        val y = NoteDeadSpace.yInField(tapYInViewport = 900f, fieldTopInViewport = 0f)
        assertTrue(NoteDeadSpace.writesAtEnd(y, textHeight = 400))
    }

    @Test fun `beside a line is not the end`() {
        val y = NoteDeadSpace.yInField(tapYInViewport = 200f, fieldTopInViewport = 0f)
        assertFalse(NoteDeadSpace.writesAtEnd(y, textHeight = 400))
    }

    @Test fun `scrolled to the bottom, a tap just under the last line is still the end`() {
        // Scrolled so the last line ends 600px down the viewport.
        val scroll = textHeight - 600f
        val tapY = 610f                      // 10px under the last line
        val y = NoteDeadSpace.yInField(tapY, fieldTopInViewport = -scroll)
        assertTrue(NoteDeadSpace.writesAtEnd(y, textHeight))
        // The regression: the clipped bounds put the field's top at the
        // viewport's top, and the same tap read as a line near the top.
        val clipped = NoteDeadSpace.yInField(tapY, fieldTopInViewport = 0f)
        assertFalse(NoteDeadSpace.writesAtEnd(clipped, textHeight))
        assertTrue(tapY < viewport)
    }

    @Test fun `scrolled, a tap beside a line stays on that line`() {
        val y = NoteDeadSpace.yInField(300f, fieldTopInViewport = -2_000f)
        assertFalse(NoteDeadSpace.writesAtEnd(y, textHeight))
        assertTrue(y == 2_300f)
    }
}

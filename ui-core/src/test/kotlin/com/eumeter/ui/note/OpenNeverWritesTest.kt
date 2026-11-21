package com.eumeter.ui.note

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * OPENING NEVER WRITES (docs/EUFILES_RECORD_OPS.md §7.5). The note editor is dirty when
 * buildDoc(its pages) differs from what it loaded; loading is parsePages(stored). These are
 * the stored shapes that made an untouched note "dirty", so that leaving it saved a version.
 */
class OpenNeverWritesTest {
    private fun opened(stored: String) = buildDoc(parsePages(stored))

    @Test fun storedFormsThatDoNotRoundTripAreStillTheSameNote() {
        val shapes = listOf(
            "## Monday\n\nwent running\n\n## Tuesday\n\nrest day\n",   // blank line after each heading, trailing newline (the desktop's)
            "intro line\n\n\n## Page\ntext",                            // extra blank lines before the first heading
            "## Only page\n   \nindented?\n\n\n",                         // whitespace-only lines
        )
        for (stored in shapes) {
            assertNotEquals("the old check called this untouched note changed: $stored", stored, opened(stored))
            assertTrue("opened and untouched is the same note: $stored", sameDoc(opened(stored), stored))
        }
    }

    @Test fun aRealEditIsStillAnEdit() {
        val stored = "## Monday\n\nwent running\n"
        val edited = parsePages(stored).map { it.copy(content = it.content + " and swimming") }
        assertFalse(sameDoc(buildDoc(edited), stored))
        // a plain note (no pages) keeps every character, so even a space is an edit there
        assertFalse(sameDoc("a note ", "a note"))
        assertEquals("a note \n", opened("a note \n"))
    }
}

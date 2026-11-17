package com.eumeter.ui.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The person's note on a past firing shares the entry's `note` with the
 *  engine's stamp: line 1 the stamp, the rest the words. Neither side may
 *  ever cost the other its part. */
class ReminderHistoryNoteTest {
    @Test fun `a stamped row has no words until some are written`() {
        assertEquals("", reminderNoteText("🔔 09:00"))
        assertEquals("", reminderNoteText("🔔 09:00 · seen 09:04"))
        assertEquals("", reminderNoteText("✓ done 09:10"))
        assertEquals("", reminderNoteText(null))
    }

    @Test fun `words go under the stamp and come back as written`() {
        val stored = reminderNoteWithText("🔔 09:00 · seen 09:04", "  cancelled, she was ill\nrebooked for Friday  ")
        assertEquals("🔔 09:00 · seen 09:04\ncancelled, she was ill\nrebooked for Friday", stored)
        assertEquals("🔔 09:00 · seen 09:04", reminderNoteStamp(stored))
        assertEquals("cancelled, she was ill\nrebooked for Friday", reminderNoteText(stored))
    }

    @Test fun `rewriting the words replaces only the words`() {
        val one = reminderNoteWithText("✓ done 09:10", "first")
        assertEquals("✓ done 09:10\nsecond", reminderNoteWithText(one, "second"))
    }

    @Test fun `clearing the words leaves the stamp as it was`() {
        assertEquals("🔔 09:00", reminderNoteWithText("🔔 09:00\ncancelled", ""))
        assertEquals("🔔 09:00", reminderNoteWithText("🔔 09:00\ncancelled", "   "))
    }

    @Test fun `a row without a stamp is all the person's`() {
        assertEquals("by hand", reminderNoteText("by hand"))
        assertEquals("changed", reminderNoteWithText("by hand", "changed"))
        assertNull(reminderNoteWithText("by hand", ""))
        assertEquals("new", reminderNoteWithText(null, "new"))
    }

    @Test fun `words that look like a stamp are still words`() {
        val stored = reminderNoteWithText(null, "✓ went fine")
        assertEquals("", reminderNoteStamp(stored))
        assertEquals("✓ went fine", reminderNoteText(stored))
        // And under a real stamp they need no care at all.
        assertEquals("✓ went fine", reminderNoteText(reminderNoteWithText("🔔 09:00", "✓ went fine")))
    }

    @Test fun `seen lands in the stamp and never in the words`() {
        val seen = reminderNoteSeen("🔔 09:00\ncancelled · seen it coming", "09:04")
        assertEquals("🔔 09:00 · seen 09:04\ncancelled · seen it coming", seen)
        assertEquals("🔔 09:00 · seen 09:04", reminderNoteSeen("🔔 09:00", "09:04"))
        assertEquals("🔔 · seen 09:04", reminderNoteSeen(null, "09:04"))
    }

    @Test fun `un-seeing takes it off the stamp and keeps the words whole`() {
        assertEquals(
            "🔔 09:00\ncancelled · seen it coming",
            reminderNoteUnseen("🔔 09:00 · seen 09:04\ncancelled · seen it coming"),
        )
        assertEquals("🔔 09:00", reminderNoteUnseen("🔔 09:00 · seen 09:04"))
        assertEquals("by hand · seen", reminderNoteUnseen("by hand · seen"))
    }
}

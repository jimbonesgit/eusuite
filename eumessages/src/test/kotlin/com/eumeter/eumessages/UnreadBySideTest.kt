package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Test

/** Jim, 2026-11-21: the unread count follows Messages / Email / one place; Mark all read undoes exactly. */
class UnreadBySideTest {
    private fun thread(id: String, unread: Int) = MailView.Thread(id, "a", "INBOX", "s", "f", "f@x", "", 0, unread, 1)

    /** eumessages' own unread conversations: 3 messages, 2 mails announced by mail apps. */
    private val held: (Int?) -> Int = { kind -> when (kind) { Rules.MESSAGES -> 3; Rules.EMAILS -> 2; else -> 5 } }
    private val eumail = listOf(thread("a", 2), thread("b", 0), thread("c", 1))

    @Test fun messagesSideCountsMessagesOnly() {
        assertEquals(3, MailView.unreadShown(MailView.Shows.TWO_SIDES, emailSide = false, held, eumail))
    }

    @Test fun emailSideCountsMailHeldAndEumailsUnreadThreads() {
        assertEquals(2 + 2, MailView.unreadShown(MailView.Shows.TWO_SIDES, emailSide = true, held, eumail))
    }

    @Test fun onePlaceCountsBoth() {
        assertEquals(5 + 2, MailView.unreadShown(MailView.Shows.ONE_PLACE, emailSide = false, held, eumail))
    }

    @Test fun mailKeptInEumailCountsMessagesOnly() {
        assertEquals(3, MailView.unreadShown(MailView.Shows.MAIL_ELSEWHERE, emailSide = false, held, eumail))
        assertEquals(3, MailView.unreadShown(MailView.Shows.MAIL_ELSEWHERE, emailSide = true, held, eumail))
    }

    @Test fun widgetSaysWhatItCounts() {
        assertEquals("unread in Messages", widgetSide(4, Rules.MESSAGES))
        assertEquals("unread conversations", widgetSide(4, null))
        assertEquals("unread conversation", widgetSide(1, null))
    }

    @Test fun snapshotKeepsOnlyWhatWasUnreadWithItsCount() {
        val s = ReadSnapshot.of(listOf(1L to 3, 2L to 0, 3L to 1))
        assertEquals(mapOf(1L to 3, 3L to 1), s.counts)
        assertEquals(2, s.size)
    }

    @Test fun undoPutsEachCountBackExactly() {
        val s = ReadSnapshot.of(listOf(1L to 3, 3L to 1))
        assertEquals(mapOf(1L to 3, 3L to 1), s.toRestore(mapOf(1L to 0, 3L to 0)))
    }

    @Test fun undoAddsWhatArrivedSinceAndSkipsWhatIsGone() {
        val s = ReadSnapshot.of(listOf(1L to 3, 3L to 1))
        // conversation 1 had one new message since; conversation 3 was deleted
        assertEquals(mapOf(1L to 4), s.toRestore(mapOf(1L to 1)))
    }

    @Test fun chipWords() {
        assertEquals("1 conversation marked read", markedWords(1))
        assertEquals("12 conversations marked read", markedWords(12))
    }
}

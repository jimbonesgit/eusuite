package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rules.readElsewhere (a notification going = read in its app or on another device?) and Rules.reactionButton. */
class ReadElsewhereTest {

    @Test fun theAppWithdrawingItOrATapIsReading() {
        assertTrue(Rules.readElsewhere(Rules.REASON_APP_CANCEL, ours = false))
        assertTrue(Rules.readElsewhere(Rules.REASON_APP_CANCEL_ALL, ours = false))
        assertTrue(Rules.readElsewhere(Rules.REASON_CLICK, ours = false))
    }

    @Test fun eumessagesOwnTakingDownNeverIs() {
        for (reason in listOf(Rules.REASON_APP_CANCEL, Rules.REASON_CLICK, Rules.REASON_LISTENER_CANCEL, Rules.REASON_GROUP_SUMMARY_CANCELED))
            assertFalse("reason $reason", Rules.readElsewhere(reason, ours = true, summaryReason = Rules.REASON_APP_CANCEL))
    }

    @Test fun swipesAndOtherListenersAreNot() {
        assertFalse(Rules.readElsewhere(Rules.REASON_CANCEL, ours = false))
        assertFalse(Rules.readElsewhere(Rules.REASON_CANCEL_ALL, ours = false))
        // another listener (a watch's companion app passing on a swipe on the watch) looks exactly the same
        assertFalse(Rules.readElsewhere(Rules.REASON_LISTENER_CANCEL, ours = false))
        assertFalse(Rules.readElsewhere(Rules.REASON_LISTENER_CANCEL_ALL, ours = false))
    }

    @Test fun aGroupGoesAsItsSummaryWent() {
        assertTrue(Rules.readElsewhere(Rules.REASON_GROUP_SUMMARY_CANCELED, false, summaryReason = Rules.REASON_APP_CANCEL))
        assertFalse(Rules.readElsewhere(Rules.REASON_GROUP_SUMMARY_CANCELED, false, summaryReason = Rules.REASON_CANCEL))
        // the summary eumessages took down itself (only in the bell)
        assertFalse(Rules.readElsewhere(Rules.REASON_GROUP_SUMMARY_CANCELED, false, summaryReason = Rules.OURS))
        // not seen at all
        assertFalse(Rules.readElsewhere(Rules.REASON_GROUP_SUMMARY_CANCELED, false, summaryReason = null))
    }

    @Test fun takenDownOnlyToBePostedAfreshIsNotReading() {
        // posted again (under any notification) after it went: re-posting, nothing was read
        assertFalse(Rules.readElsewhere(Rules.REASON_APP_CANCEL, false, removedAt = 10_000, postedSince = 10_400))
        // last posted before it went: read
        assertTrue(Rules.readElsewhere(Rules.REASON_APP_CANCEL, false, removedAt = 10_000, postedSince = 9_000))
        assertTrue(Rules.readElsewhere(Rules.REASON_APP_CANCEL, false, removedAt = 10_000, postedSince = null))
    }

    @Test fun waitingIsOnlyForWhatMayRead() {
        assertTrue(Rules.removalMayRead(Rules.REASON_APP_CANCEL))
        assertTrue(Rules.removalMayRead(Rules.REASON_GROUP_SUMMARY_CANCELED))
        assertFalse(Rules.removalMayRead(Rules.REASON_CANCEL))
        assertFalse(Rules.removalMayRead(Rules.REASON_LISTENER_CANCEL))
    }

    // ── mail: one notification per mail ─────────────────────────────────────

    private fun mail(unread: Int, reason: Int, still: Int, summary: Int? = null, posted: Long? = null, news: Long? = null) =
        Rules.unreadAfterRemoval(unread, reason, ours = false, summaryReason = summary, removedAt = 10_000, postedSince = posted, styled = false, stillListed = still, newsSince = news)

    @Test fun readingTheOnlyMailInItsAppReadsIt() {
        assertEquals(0, mail(1, Rules.REASON_APP_CANCEL, still = 0))
        // read on the computer: the mail app withdrew it, and its group's summary went with it
        assertEquals(0, mail(2, Rules.REASON_GROUP_SUMMARY_CANCELED, still = 0, summary = Rules.REASON_APP_CANCEL))
        assertEquals(0, mail(1, Rules.REASON_CLICK, still = 0))
    }

    @Test fun readingOneOfTwoMailsFromTheSameSenderLeavesTheOther() {
        assertEquals(1, mail(2, Rules.REASON_APP_CANCEL, still = 1))
        // the app refreshing the other mail's notification at the same moment is still that one mail up
        assertEquals(1, mail(2, Rules.REASON_APP_CANCEL, still = 1, posted = 10_300))
        // nothing to lower
        assertNull(mail(1, Rules.REASON_APP_CANCEL, still = 1))
    }

    @Test fun aSwipeOrOurOwnTakingDownReadsNoMail() {
        assertNull(mail(1, Rules.REASON_CANCEL, still = 0))
        assertNull(mail(1, Rules.REASON_CANCEL_ALL, still = 0))
        assertNull(mail(1, Rules.REASON_LISTENER_CANCEL, still = 0))
        assertNull(mail(2, Rules.REASON_GROUP_SUMMARY_CANCELED, still = 0, summary = Rules.REASON_CANCEL))
        assertNull(Rules.unreadAfterRemoval(1, Rules.REASON_APP_CANCEL, ours = true, summaryReason = null, removedAt = 0, postedSince = null, styled = false, stillListed = 0))
    }

    @Test fun anAppThatSwapsTheOldNotificationForANewMessageReadNothing() {
        assertNull(mail(2, Rules.REASON_APP_CANCEL, still = 1, news = 10_200))
        // news from before it went says nothing
        assertEquals(0, mail(1, Rules.REASON_APP_CANCEL, still = 0, news = 9_000))
    }

    @Test fun aChatIsReadWholeOrNotAtAll() {
        fun chat(still: Int, posted: Long?) = Rules.unreadAfterRemoval(5, Rules.REASON_APP_CANCEL, false, null, 10_000, posted, styled = true, stillListed = still)
        assertEquals(0, chat(0, 9_000))
        assertNull(chat(0, 10_400))       // taken down to be posted afresh
        assertNull(chat(3, 9_000))        // another notification of the conversation is still up
    }

    // ── the app's own "mark as read" ────────────────────────────────────────

    @Test fun readButtons() {
        assertTrue(Rules.readButton(null, Rules.SEMANTIC_MARK_AS_READ, takesText = false))
        assertTrue(Rules.readButton("Mark read", Rules.SEMANTIC_NONE, false))           // K-9, Thunderbird
        assertTrue(Rules.readButton("Mark as read", Rules.SEMANTIC_NONE, false))
        assertTrue(Rules.readButton("Seen", Rules.SEMANTIC_NONE, false))                // FairEmail
        assertTrue(Rules.readButton("Als gelesen markieren", Rules.SEMANTIC_NONE, false))
        assertTrue(Rules.readButton("MARQUER COMME LU", Rules.SEMANTIC_NONE, false))
        assertFalse(Rules.readButton("Archive", Rules.SEMANTIC_NONE, false))
        assertFalse(Rules.readButton("Delete", Rules.SEMANTIC_NONE, false))
        assertFalse(Rules.readButton("Read more", Rules.SEMANTIC_NONE, false))
        assertFalse(Rules.readButton("Mark read", Rules.SEMANTIC_NONE, takesText = true))
        assertFalse(Rules.readButton("Mark read", Rules.SEMANTIC_THUMBS_UP, false))
        assertFalse(Rules.readButton(null, Rules.SEMANTIC_NONE, false))
    }

    // ── a digest is nobody's message ────────────────────────────────────────

    @Test fun digests() {
        assertTrue(Rules.isDigest("3 new messages", hasLines = true))
        assertTrue(Rules.isDigest("12 neue E-Mails", hasLines = true))
        assertTrue(Rules.isDigest("2 nouveaux messages", hasLines = true))
        assertFalse(Rules.isDigest("3 new messages", hasLines = false))
        assertFalse(Rules.isDigest("Ada Lovelace", hasLines = true))
        assertFalse(Rules.isDigest("1-800-Flowers", hasLines = true))
        assertFalse(Rules.isDigest("Ada (3)", hasLines = true))
    }

    // ── a notification's own reaction buttons ───────────────────────────────

    @Test fun reactionButtons() {
        assertEquals("👍", Rules.reactionButton("👍", Rules.SEMANTIC_NONE, takesText = false))
        assertEquals("👍", Rules.reactionButton(null, Rules.SEMANTIC_THUMBS_UP, takesText = false))
        assertEquals("Like", Rules.reactionButton("Like", Rules.SEMANTIC_THUMBS_UP, takesText = false))
        assertEquals("👎", Rules.reactionButton("", Rules.SEMANTIC_THUMBS_DOWN, takesText = false))
        assertEquals("Like", Rules.reactionButton("Like", Rules.SEMANTIC_NONE, takesText = false))
        assertEquals("Gefällt mir", Rules.reactionButton("Gefällt mir", Rules.SEMANTIC_NONE, takesText = false))
        // a reply (takes text), mark as read (2), mute, and anything else are not reactions
        assertNull(Rules.reactionButton("👍", Rules.SEMANTIC_NONE, takesText = true))
        assertNull(Rules.reactionButton("Mark as read", 2, takesText = false))
        assertNull(Rules.reactionButton("Like", 2, takesText = false))
        assertNull(Rules.reactionButton("Mute", Rules.SEMANTIC_NONE, takesText = false))
        assertNull(Rules.reactionButton("Reply", Rules.SEMANTIC_NONE, takesText = false))
        assertNull(Rules.reactionButton("Likely spam: block", Rules.SEMANTIC_NONE, takesText = false))
        assertNull(Rules.reactionButton(null, Rules.SEMANTIC_NONE, takesText = false))
    }
}

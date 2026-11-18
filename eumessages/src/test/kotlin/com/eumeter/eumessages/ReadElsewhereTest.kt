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

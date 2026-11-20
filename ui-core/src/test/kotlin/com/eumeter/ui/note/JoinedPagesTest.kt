package com.eumeter.ui.note

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Joined-page binding and merge (docs/SESSIONS_ACROSS_DEVICES.md §3). */
class JoinedPagesTest {

    @Test fun bindingKeepsTheFilingAndNamesTheOriginal() {
        val cfg = JoinedPages.join("""{"drawerUid":"d1","untitled":true}""", "orig")
        assertEquals("orig", JoinedPages.joinedTo(cfg))
        assertTrue(JoinedPages.isPageOf(cfg, "orig"))
        assertFalse(JoinedPages.isPageOf(cfg, "other"))
        assertEquals("d1", JSONObject(cfg).optString("drawerUid"))
    }

    @Test fun mergedPageIsNoLongerAPageButRemembersWhere() {
        val merged = JoinedPages.markMerged(JoinedPages.join("{}", "orig"))
        assertNull(JoinedPages.joinedTo(merged))
        assertFalse(JoinedPages.isPageOf(merged, "orig"))
        assertEquals("orig", JSONObject(merged).optString(JoinedPages.MERGED_INTO))
    }

    @Test fun noBindingOnBlankOrBrokenConfig() {
        assertNull(JoinedPages.joinedTo(null))
        assertNull(JoinedPages.joinedTo("not json"))
        assertFalse(JoinedPages.isPageOf("{}", ""))
    }

    @Test fun mergeInAddsTheWordsAtTheEnd() {
        assertEquals("first\nsecond\n\nfrom the page", JoinedPages.mergeIn("first\nsecond\n", "\nfrom the page\n"))
        assertEquals("only page", JoinedPages.mergeIn("", "only page"))
    }

    @Test fun mergeInTwiceOrBlankChangesNothing() {
        val once = JoinedPages.mergeIn("note", "page")
        assertEquals(once, JoinedPages.mergeIn(once, "page"))
        assertEquals("note\n", JoinedPages.mergeIn("note\n", "  \n"))
    }
}

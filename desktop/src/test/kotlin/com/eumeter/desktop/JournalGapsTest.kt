package com.eumeter.desktop

import com.eumeter.app.domain.sync.Journal
import com.eumeter.desktop.store.EusyncCarried
import com.eumeter.desktop.store.JournalGaps
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JournalGapsTest {
    @Test fun `a since past what was read is a gap, a first read is not`() {
        val head = Journal.headerLine("p", since = 500L)
        val gaps = JournalGaps.find(mapOf("p" to 300L, "q" to 900L), mapOf("p" to head, "q" to head, "r" to head), emptyMap())
        assertEquals(listOf(JournalGaps.Gap("p", 300L, 500L)), gaps)
    }

    @Test fun `a sealed segment read in the same pass closes the gap`() {
        val head = Journal.headerLine("p", since = 500L)
        // The segment holds rows up to 500: nothing was missed.
        assertEquals(emptyList<JournalGaps.Gap>(), JournalGaps.find(mapOf("p" to 300L), mapOf("p" to head), mapOf("p" to 500L)))
    }

    @Test fun `a carried snapshot is the agreed data json's file time`() {
        val agreed = JSONObject().put("data.json", JSONObject()
            .put("localMd5", "abc").put("remoteSig", "abc").put("localStat", "22179788:1793062204184"))
        assertEquals(1793062204184L, EusyncCarried.carriedSnapshotMtime(agreed))
        val moved = JSONObject().put("data.json", JSONObject()
            .put("localMd5", "abc").put("remoteSig", "def").put("localStat", "1:2"))
        assertNull(EusyncCarried.carriedSnapshotMtime(moved))
        assertNull(EusyncCarried.carriedSnapshotMtime(JSONObject()))
    }
}

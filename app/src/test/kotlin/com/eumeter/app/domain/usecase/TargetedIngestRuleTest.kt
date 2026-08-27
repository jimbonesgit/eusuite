package com.eumeter.app.domain.usecase

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rule targeted ingest rests on: a room folder is skipped ONLY when its
 * metadata digest is byte-identical to the one recorded after this device
 * last successfully ingested it. Anything else — a changed digest, no
 * recorded digest, an unreadable folder, or a thorough run — reads.
 *
 * Skipping a folder that DID change would silently strand another
 * participant's writing, so this predicate is written out and pinned rather
 * than left implicit in the sweep.
 */
class TargetedIngestRuleTest {

    /** Mirrors the condition in BackupUseCase's room sweep. */
    private fun skips(thorough: Boolean, digest: String, prior: String?): Boolean =
        !thorough && digest.isNotEmpty() && prior == digest

    @Test
    fun `unchanged folder is skipped`() {
        assertTrue(skips(thorough = false, digest = "abc", prior = "abc"))
    }

    @Test
    fun `changed folder is read`() {
        assertFalse(skips(thorough = false, digest = "def", prior = "abc"))
    }

    @Test
    fun `never-ingested folder is read`() {
        assertFalse(skips(thorough = false, digest = "abc", prior = null))
    }

    /** An unreadable folder yields an empty digest — it must never count as
     *  "unchanged", or a folder we failed to read would be skipped forever. */
    @Test
    fun `unreadable folder is read, never skipped`() {
        assertFalse(skips(thorough = false, digest = "", prior = ""))
        assertFalse(skips(thorough = false, digest = "", prior = null))
    }

    /** The periodic guarantee: a thorough pass re-reads everything, so a
     *  missed change vector costs hours of staleness at worst. */
    @Test
    fun `thorough run reads everything`() {
        assertFalse(skips(thorough = true, digest = "abc", prior = "abc"))
    }

    /** Digests are recorded per room uid, so one room's change never marks
     *  another as seen. */
    @Test
    fun `digests are tracked per room`() {
        val store = JSONObject().put("roomA", "d1").put("roomB", "d2")
        assertTrue(skips(false, "d1", store.optString("roomA")))
        assertFalse(skips(false, "d9", store.optString("roomB")))
        assertEquals("", store.optString("roomC"))
        assertFalse(skips(false, "d3", store.optString("roomC").takeIf { it.isNotEmpty() }))
    }
}

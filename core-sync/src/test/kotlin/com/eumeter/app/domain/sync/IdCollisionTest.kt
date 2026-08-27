package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Two writers, the same next id, the same millisecond.
 *
 * Local row ids are per-writer counters: a device that has not yet seen
 * another device's rows mints the same next id independently. The legacy
 * identity key for a note is (id, timestamp), so two genuinely different
 * captures made on two devices in the same millisecond produce the SAME
 * legacy key while carrying different uids.
 *
 * The retention merge used to treat that as a duplicate and drop one — real,
 * silent loss of a capture that had already reached the folder. It showed up
 * as a ~35% flake in the desktop two-writer test, which is what a data-loss
 * race looks like from the outside. The legacy key is only ever the right
 * identity for rows that predate uids; a row that HAS one is a distinct row.
 */
class IdCollisionTest {

    private fun note(id: Long, ts: Long, uid: String, text: String, updatedAt: Long = ts) =
        JSONObject()
            .put("id", id).put("timestamp", ts).put("uid", uid)
            .put("text", text).put("updatedAt", updatedAt)

    private fun record(vararg notes: JSONObject) = JSONObject()
        .put("notes", JSONArray().also { arr -> notes.forEach { arr.put(it) } })

    private fun textsOf(record: JSONObject): List<String> {
        val arr = record.getJSONArray("notes")
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("text") }
    }

    @Test fun `same id and timestamp from two writers keeps both rows`() {
        // A's world-view, being saved.
        val fresh = record(note(1, 1000, "uid-a1", "note from A"),
                           note(2, 2000, "uid-a2", "second note from A"))
        // B's row landed in the folder meanwhile — same id AND millisecond
        // as A's second note, because neither writer had seen the other.
        val onDisk = record(note(2, 2000, "uid-b1", "note from B"))

        MergeCore.mergeRetainedEntries(fresh, listOf(onDisk))

        val texts = textsOf(fresh)
        assertTrue("A's own rows survive", texts.contains("note from A"))
        assertTrue("A's own rows survive", texts.contains("second note from A"))
        assertTrue("B's row must not be dropped as a duplicate", texts.contains("note from B"))
        assertEquals(3, texts.size)
    }

    @Test fun `the collision is only resolved by uid, not by id and timestamp`() {
        val fresh = record(note(2, 2000, "uid-a2", "A"))
        val onDisk = record(note(2, 2000, "uid-b2", "B"))
        MergeCore.mergeRetainedEntries(fresh, listOf(onDisk))
        assertEquals(setOf("A", "B"), textsOf(fresh).toSet())
    }

    @Test fun `the same uid on both sides still collapses to one row`() {
        // The genuine duplicate case is unchanged: same uid, newer stamp wins.
        val fresh = record(note(2, 2000, "same-uid", "older", updatedAt = 10))
        val onDisk = record(note(2, 2000, "same-uid", "newer", updatedAt = 20))
        MergeCore.mergeRetainedEntries(fresh, listOf(onDisk))
        assertEquals(listOf("newer"), textsOf(fresh))
    }

    @Test fun `a uid-less legacy row still dedupes against its upgraded twin`() {
        // The rule the legacy key WAS written for: a pre-uid row whose
        // identity matches a fresh row is that same row, and fresh wins.
        val fresh = record(note(2, 2000, "uid-upgraded", "upgraded"))
        val onDisk = JSONObject().put(
            "notes",
            JSONArray().put(
                JSONObject().put("id", 2).put("timestamp", 2000).put("text", "pre-uid copy"),
            ),
        )
        MergeCore.mergeRetainedEntries(fresh, listOf(onDisk))
        assertEquals(listOf("upgraded"), textsOf(fresh))
    }

    @Test fun `a uid-less row with no fresh twin is still retained`() {
        val fresh = record(note(1, 1000, "uid-a", "A"))
        val onDisk = JSONObject().put(
            "notes",
            JSONArray().put(
                JSONObject().put("id", 9).put("timestamp", 9000).put("text", "old orphan"),
            ),
        )
        MergeCore.mergeRetainedEntries(fresh, listOf(onDisk))
        assertEquals(setOf("A", "old orphan"), textsOf(fresh).toSet())
    }

    @Test fun `three writers colliding on one id all survive`() {
        val fresh = record(note(1, 5000, "uid-a", "A"))
        val diskB = record(note(1, 5000, "uid-b", "B"))
        val diskC = record(note(1, 5000, "uid-c", "C"))
        MergeCore.mergeRetainedEntries(fresh, listOf(diskB, diskC))
        assertEquals(setOf("A", "B", "C"), textsOf(fresh).toSet())
    }
}

package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ROUTINES (docs/ROUTINES.md) through the sync engine: entry identity that
 * converges across devices, and the routine's own `settings` row surviving
 * the data.json merge untouched — content, unknown fields and tombstone.
 */
class RoutineSyncTest {

    @Test
    fun `two devices firing the same slot derive the same entry uid`() {
        val phone = SyncStamp.routineFireUid("routine-1", "step-a", "t@2026-11-18@17:00")
        val desktop = SyncStamp.routineFireUid("routine-1", "step-a", "t@2026-11-18@17:00")
        assertEquals(phone, desktop)
        assertEquals(32, phone.length)
        assertTrue(SyncStamp.isRoutineUid(phone))
        assertFalse(SyncStamp.isResetUid(phone))
    }

    @Test
    fun `different slot, step or routine is a different row`() {
        val base = SyncStamp.routineFireUid("routine-1", "step-a", "t@2026-11-18@17:00")
        assertNotEquals(base, SyncStamp.routineFireUid("routine-1", "step-a", "t@2026-11-19@17:00"))
        assertNotEquals(base, SyncStamp.routineFireUid("routine-1", "step-b", "t@2026-11-18@17:00"))
        assertNotEquals(base, SyncStamp.routineFireUid("routine-2", "step-a", "t@2026-11-18@17:00"))
        // The separator keeps neighbouring facts apart.
        assertNotEquals(SyncStamp.routineFireUid("a", "bc", "d"), SyncStamp.routineFireUid("ab", "c", "d"))
        assertFalse(SyncStamp.isRoutineUid(SyncStamp.importUid("x", "y")))
    }

    private fun record(vararg rows: JSONObject) = JSONObject().put("settings", JSONArray().also { a -> rows.forEach { a.put(it) } })

    private fun routineRow(uid: String, name: String, at: Long, extra: (JSONObject) -> Unit = {}): JSONObject {
        val value = JSONObject().put("uid", uid).put("name", name).put("enabled", true)
            .put("trigger", JSONObject().put("kind", "time").put("at", "17:00").put("days", JSONArray(listOf(1, 2, 3, 4, 5, 6, 7))))
            .put("steps", JSONArray()).put("createdAt", 1L).put("updatedAt", at)
            .put("guards", JSONObject().put("future", "kept")).also(extra)
        return JSONObject().put("uid", "routine:$uid").put("key", "routine:$uid")
            .put("value", value.toString()).put("updatedAt", at).put("writerId", "w")
    }

    private fun rowsByKey(rec: JSONObject): Map<String, JSONObject> {
        val a = rec.getJSONArray("settings")
        return (0 until a.length()).associate { a.getJSONObject(it).getString("uid") to a.getJSONObject(it) }
    }

    @Test
    fun `a routine row only the folder knows survives this device's export unchanged`() {
        val folderRow = routineRow("r1", "Evening", 500L)
        val fresh = record(JSONObject().put("uid", "weekStartDay").put("key", "weekStartDay").put("value", "MON").put("updatedAt", 0L))
        MergeCore.mergeRetainedEntries(fresh, listOf(record(folderRow)))
        val got = rowsByKey(fresh)["routine:r1"]!!
        assertEquals(folderRow.toString(), got.toString())
        assertEquals("kept", JSONObject(got.getString("value")).getJSONObject("guards").getString("future"))
    }

    @Test
    fun `the newer routine edit wins, one row per routine`() {
        val fresh = record(routineRow("r1", "Evening (old)", 100L))
        MergeCore.mergeRetainedEntries(fresh, listOf(record(routineRow("r1", "Evening", 300L))))
        assertEquals(1, fresh.getJSONArray("settings").length())
        assertEquals("Evening", JSONObject(rowsByKey(fresh)["routine:r1"]!!.getString("value")).getString("name"))
    }

    @Test
    fun `a deletion travels and an older live copy cannot bring it back`() {
        val dead = routineRow("r1", "Evening", 400L).put("deletedAt", 399L)
        val fresh = record(dead)
        MergeCore.mergeRetainedEntries(fresh, listOf(record(routineRow("r1", "Evening", 300L))))
        assertTrue(rowsByKey(fresh)["routine:r1"]!!.has("deletedAt"))
        // And the other way round: this device's stale live row loses to the folder's tombstone.
        val stale = record(routineRow("r1", "Evening", 300L))
        MergeCore.mergeRetainedEntries(stale, listOf(record(dead)))
        assertTrue(rowsByKey(stale)["routine:r1"]!!.has("deletedAt"))
    }
}

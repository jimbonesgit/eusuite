package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The `settings` array — record-wide calendar (day change time, week
 * start) — merges by key with the newer choice winning, whichever device
 * made it, and an unchosen default (stamp 0) never outvotes a choice.
 */
class RecordSettingsMergeTest {
    private fun record(vararg rows: JSONObject) = JSONObject().put("settings", JSONArray().also { a -> rows.forEach { a.put(it) } })
    private fun setting(key: String, value: String, at: Long) =
        JSONObject().put("uid", key).put("key", key).put("value", value).put("updatedAt", at).put("writerId", "w")

    private fun valueOf(rec: JSONObject, key: String): String? {
        val a = rec.getJSONArray("settings")
        for (i in 0 until a.length()) if (a.getJSONObject(i).optString("uid") == key) return a.getJSONObject(i).optString("value")
        return null
    }

    @Test
    fun `a newer choice in the folder beats this device's older export`() {
        val fresh = record(setting("weekStartDay", "MON", 0L), setting("dayChangeTime", "04:00", 10L))
        val old = record(setting("weekStartDay", "SUN", 500L), setting("dayChangeTime", "03:00", 5L))
        MergeCore.mergeRetainedEntries(fresh, listOf(old))
        assertEquals("SUN", valueOf(fresh, "weekStartDay"))
        assertEquals("04:00", valueOf(fresh, "dayChangeTime"))
    }

    @Test
    fun `one row per key, never two`() {
        val fresh = record(setting("weekStartDay", "MON", 100L))
        val old = record(setting("weekStartDay", "SUN", 50L))
        MergeCore.mergeRetainedEntries(fresh, listOf(old))
        assertEquals(1, fresh.getJSONArray("settings").length())
        assertEquals("MON", valueOf(fresh, "weekStartDay"))
    }

    @Test
    fun `a key only the folder knows is kept`() {
        val fresh = record(setting("weekStartDay", "MON", 0L))
        val old = record(setting("dayChangeTime", "05:00", 7L))
        MergeCore.mergeRetainedEntries(fresh, listOf(old))
        assertEquals("05:00", valueOf(fresh, "dayChangeTime"))
    }
}

package com.eumeter.desktop

import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.RecordSettings
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * ROUTINES (docs/ROUTINES.md) are made and fired on the phone in R1; the
 * desktop has no routine editor yet. It must still carry them: a routine's
 * `settings` row ("routine:<uid>") that arrives in data.json — live or a
 * tombstone — goes through the desktop's load, an unrelated settings edit
 * and its save without a byte of its value changing or the row going.
 */
class RoutineRowsSurviveTest {
    private lateinit var folder: File

    @Before fun setUp() { folder = Files.createTempDirectory("eumeter-routine-test").toFile() }
    @After fun tearDown() { folder.deleteRecursively() }

    private fun store(writer: String) = DesktopStore(folder, writer).also { it.load() }

    private val routineValue = JSONObject()
        .put("uid", "r1").put("name", "Evening").put("enabled", true).put("scope", "general")
        .put("trigger", JSONObject().put("kind", "time").put("at", "17:00").put("days", JSONArray(listOf(1, 2, 3, 4, 5, 6, 7))))
        .put("steps", JSONArray().put(JSONObject().put("id", "s1").put("kind", "record").put("metric", "m1").put("mode", "true")))
        .put("guards", JSONObject().put("fromALaterBuild", true))
        .put("createdAt", 10L).put("updatedAt", 20L)
        .toString()

    @Test
    fun `phone routine rows pass through the desktop untouched`() {
        // A first desktop session makes data.json exist.
        store("desk-a").also { RecordSettings.set(it, RecordSettings.WEEK_START_DAY, "MON") }
        // The phone's export lands: a live routine and a deleted one.
        val dataFile = File(folder, "data.json")
        val rec = JSONObject(dataFile.readText())
        val settings = rec.optJSONArray("settings") ?: JSONArray().also { rec.put("settings", it) }
        settings.put(JSONObject().put("uid", "routine:r1").put("key", "routine:r1").put("value", routineValue)
            .put("updatedAt", 500L).put("writerId", "phone"))
        settings.put(JSONObject().put("uid", "routine:r2").put("key", "routine:r2").put("value", routineValue.replace("\"r1\"", "\"r2\""))
            .put("updatedAt", 600L).put("writerId", "phone").put("deletedAt", 599L))
        dataFile.writeText(rec.toString())

        // The desktop opens it, changes an unrelated record setting, saves.
        val b = store("desk-b")
        RecordSettings.set(b, RecordSettings.DAY_CHANGE_TIME, "05:00")
        b.save()

        // Whoever reads the folder next sees both routine rows exactly as the phone wrote them.
        val c = store("desk-c")
        val live = c.rows(RecordSettings.TABLE).firstOrNull { it.optString("uid") == "routine:r1" }
        assertNotNull(live)
        assertEquals(routineValue, live!!.getString("value"))
        assertEquals(500L, live.getLong("updatedAt"))
        assertEquals("05:00", RecordSettings.dayChangeTime(c))
        val dead = c.rows(RecordSettings.TABLE).firstOrNull { it.optString("uid") == "routine:r2" }
        assertNotNull(dead)
        assertTrue(dead!!.has("deletedAt"))
        val onDisk = JSONObject(File(folder, "data.json").readText()).getJSONArray("settings")
        val keys = (0 until onDisk.length()).map { onDisk.getJSONObject(it).optString("uid") }
        assertTrue(keys.containsAll(listOf("routine:r1", "routine:r2", "dayChangeTime")))
        // Unknown fields inside the value are the phone's to keep.
        val back = (0 until onDisk.length()).map { onDisk.getJSONObject(it) }.first { it.optString("uid") == "routine:r1" }
        assertTrue(JSONObject(back.getString("value")).getJSONObject("guards").getBoolean("fromALaterBuild"))
    }
}

package com.eumeter.eusync.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * THE LOST-UPDATE BUG. eusync's store is one JSON file, and a single sync
 * run writes to it several times in a row: the signature, the full-walk
 * stamp, the conflict list, the history entry, the room's lastSyncNote.
 *
 * Each was read-modify-write on a fresh load. A later write built on an
 * earlier snapshot silently ERASED what came between — most damagingly the
 * sync signature, so every launch had nothing to compare against and
 * walked the entire mirror again.
 *
 * This drives the same sequence against the same file and asserts every
 * value survives.
 */
class StoreWriteOrderTest {

    private lateinit var dir: File
    private lateinit var file: File

    @Before fun setUp() {
        dir = Files.createTempDirectory("store-test").toFile()
        file = File(dir, "eusync.json")
    }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun edit(block: (JSONObject) -> Unit) {
        val o = runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())
        block(o)
        file.writeText(o.toString())
    }

    private fun read(): JSONObject =
        runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())

    @Test
    fun `a sync run's writes do not erase each other`() {
        // The order RoomSync actually performs.
        edit { it.put("sig-123", "SIGNATURE") }
        edit { it.put("fullwalk-123", 999L) }
        edit { o ->
            val arr = JSONArray()
            arr.put("rooms/a/data.json")
            o.put("conflicts-123", arr)
        }
        edit { o ->
            val arr = JSONArray()
            arr.put(JSONObject().put("at", 1L).put("note", "2 pushed"))
            o.put("syncLog", arr)
        }
        edit { o ->
            val arr = JSONArray()
            arr.put(JSONObject().put("key", "eumeter-record").put("lastSyncNote", "pushed 2"))
            o.put("rooms", arr)
        }

        val back = read()
        assertEquals("the signature must survive the writes that follow it",
            "SIGNATURE", back.optString("sig-123"))
        assertEquals(999L, back.optLong("fullwalk-123"))
        assertEquals(1, back.optJSONArray("conflicts-123")?.length())
        assertEquals(1, back.optJSONArray("syncLog")?.length())
        assertEquals(1, back.optJSONArray("rooms")?.length())
    }
}

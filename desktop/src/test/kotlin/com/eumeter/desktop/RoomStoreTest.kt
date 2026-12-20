package com.eumeter.desktop

import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Desktop ROOM MODE (SYNC_ENGINE_SPEC.md §10): a DesktopStore over a room
 * folder speaks the room record — kind v2, room tables only, no layouts, no
 * strip — and two writers (two people, or a phone and this desktop)
 * converge over it exactly like the main folder. Captures recorded in room
 * mode are stamped INTO the room.
 */
class RoomStoreTest {

    private lateinit var folder: File

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("eumeter-room-store-test").toFile()
        // Seed the folder like a phone's export would: a v2 room record.
        File(folder, "data.json").writeText(
            JSONObject().apply {
                put("version", 2)
                put("kind", "eumeter-room-data")
                put("rooms", org.json.JSONArray().put(JSONObject().apply {
                    put("id", 1L)
                    put("uid", "room-uid-1")
                    put("name", "Study")
                    put("updatedAt", 5L)
                    put("writerId", "phone")
                    put("createdAt", 1L)
                }))
            }.toString(),
        )
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun roomStore(writer: String) =
        DesktopStore(folder, writer, deviceName = "desk-$writer", roomMode = true)
            .also {
                it.load()
                it.roomUid = it.rows("rooms").firstOrNull()?.optString("uid") ?: ""
            }

    @Test
    fun `room store speaks the v2 record and stamps captures into the room`() {
        val a = roomStore("writer-a")
        assertEquals("room-uid-1", a.roomUid)
        val note = Ops.addQuickNote(a, "recorded in the room", null)

        // The capture belongs to the room.
        assertEquals("room-uid-1", note.optString("roomUid"))
        assertTrue(note.optBoolean("inRoomOnly"))

        // The record on disk stays a v2 room record — kind kept, no layouts,
        // no general passthrough arrays.
        val disk = JSONObject(File(folder, "data.json").readText())
        assertEquals("eumeter-room-data", disk.optString("kind"))
        assertEquals(2, disk.optInt("version"))
        assertFalse(disk.has("layouts"))
        assertFalse(disk.has("panels"))
        assertEquals("recorded in the room",
            disk.getJSONArray("notes").getJSONObject(0).optString("text"))
        // Its own journal exists.
        assertTrue(File(folder, "journal/writer-a.jsonl").exists())
    }

    @Test
    fun `two participants converge over one room folder`() {
        val a = roomStore("writer-a")
        Ops.addQuickNote(a, "from A", null)
        val b = roomStore("writer-b")
        assertNotNull(b.rows("notes").firstOrNull { it.optString("text") == "from A" })
        Ops.addQuickNote(b, "from B", null)

        a.load()
        val texts = a.rows("notes").map { it.optString("text") }.toSet()
        assertEquals(setOf("from A", "from B"), texts)
        // Both writers' journals live side by side — no shared-file races.
        assertTrue(File(folder, "journal/writer-a.jsonl").exists())
        assertTrue(File(folder, "journal/writer-b.jsonl").exists())
    }

    /** A tile added inside a room was kept in the room's layout without the
     *  room's uid, so the room's own page filtered it away: added, never seen. */
    @Test
    fun `a tile added in a room is on the room's page`() {
        val a = roomStore("writer-a")
        a.ensureOwnRoomLayout()
        assertTrue(com.eumeter.desktop.store.PanelOps.addPanelForMetric(a, "metric-1", 7L))
        val tile = a.ownRoomLayout()!!.getJSONArray("panels").getJSONObject(0)
        assertEquals("room-uid-1", tile.optString("roomUid"))
        a.load()
        assertEquals("room-uid-1",
            a.ownRoomLayout()!!.getJSONArray("panels").getJSONObject(0).optString("roomUid"))
    }
}

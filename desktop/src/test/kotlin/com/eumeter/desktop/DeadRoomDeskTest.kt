package com.eumeter.desktop

import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.RoomOps
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A DELETED ROOM KEEPS WHAT IT HOLDS (Jim, 2026-12-14: "tied to dead room
 * and restorable"). The phone and the desktop must agree on that over one
 * folder: what the phone writes for a deleted room is read and saved by the
 * desktop with the room's content still out of the main record and still in
 * the room's folder; the desktop's own delete touches nothing but the room's
 * row, and its restore brings the room back.
 */
class DeadRoomDeskTest {

    private lateinit var folder: File

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("eumeter-dead-room-test").toFile()
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun row(uid: String, more: JSONObject.() -> Unit = {}) = JSONObject().apply {
        put("uid", uid)
        put("id", 1L)
        put("updatedAt", 10L)
        put("writerId", "phone-writer")
        put("timestamp", 1000L)
        more()
    }

    private fun uids(record: JSONObject, table: String): Set<String> {
        val arr = record.optJSONArray(table) ?: return emptySet()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("uid") }.toSet()
    }

    private fun roomNote() = row("noteInRoom") {
        put("text", "room note")
        put("roomUid", "roomStudy")
        put("inRoomOnly", true)
    }

    /** The folder as the phone leaves it: the room's record under rooms/, the room's row in main. */
    private fun seed(roomDeleted: Boolean, roomRecordHasItsRow: Boolean = true, contentAlsoInMain: Boolean = false) {
        File(folder, "rooms/Study").mkdirs()
        File(folder, "rooms/Study/data.json").writeText(
            JSONObject().apply {
                put("version", 2)
                put("kind", "eumeter-room-data")
                put("rooms", JSONArray().apply { if (roomRecordHasItsRow) put(row("roomStudy") { put("name", "Study") }) })
                put("notes", JSONArray().put(roomNote()))
                put("metrics", JSONArray().put(row("metStudy") { put("name", "Focus") }))
                put("metricEntries", JSONArray().put(row("entStudy") { put("metricUid", "metStudy") }))
            }.toString(),
        )
        File(folder, "data.json").writeText(
            JSONObject().apply {
                put("version", 1)
                put("notes", JSONArray().put(row("noteGeneral") { put("text", "general note") }).apply {
                    if (contentAlsoInMain) put(roomNote())
                })
                put("metrics", JSONArray().apply {
                    if (contentAlsoInMain) put(row("metStudy") { put("name", "Focus") })
                })
                put("rooms", JSONArray().put(row("roomStudy") {
                    put("name", "Study")
                    if (roomDeleted) { put("deletedAt", 500L); put("updatedAt", 500L) }
                }))
            }.toString(),
        )
    }

    private fun store() = DesktopStore(folder, "desk-writer", "desk", 1L).also { it.load() }

    @Test
    fun `a deleted room's content stays out of main and in its folder across a desktop save`() {
        // A main record that still carries the room's things (what a build
        // before this one wrote back after a delete).
        seed(roomDeleted = true, contentAlsoInMain = true)
        val store = store()
        Ops.addQuickNote(store, "fresh desk note", null)

        val main = JSONObject(File(folder, "data.json").readText())
        assertEquals("the tombstone stays in main", setOf("roomStudy"), uids(main, "rooms"))
        assertFalse("a deleted room's note is not general", "noteInRoom" in uids(main, "notes"))
        assertFalse("a deleted room's metric is not general", "metStudy" in uids(main, "metrics"))
        assertTrue("noteGeneral" in uids(main, "notes"))

        val room = JSONObject(File(folder, "rooms/Study/data.json").readText())
        assertEquals(setOf("noteInRoom"), uids(room, "notes"))
        assertEquals(setOf("metStudy"), uids(room, "metrics"))
        assertEquals(setOf("entStudy"), uids(room, "metricEntries"))
    }

    @Test
    fun `a room record that carries no row of the room is still a room record`() {
        // The phone writes a deleted room's record without the room's row
        // (the tombstone is never put in a folder others may sync).
        seed(roomDeleted = true, roomRecordHasItsRow = false, contentAlsoInMain = true)
        val store = store()
        Ops.addQuickNote(store, "fresh desk note", null)
        val main = JSONObject(File(folder, "data.json").readText())
        assertFalse("noteInRoom" in uids(main, "notes"))
        assertFalse("metStudy" in uids(main, "metrics"))
    }

    @Test
    fun `delete touches the room's row and nothing the room holds`() {
        seed(roomDeleted = false)
        val before = File(folder, "rooms/Study/data.json").readText()
        val store = store()
        RoomOps.deleteRoom(store, "roomStudy")

        assertFalse("the room is deleted", store.row("rooms", "roomStudy")!!.isNull("deletedAt"))
        assertEquals("its folder record is as it was", before, File(folder, "rooms/Study/data.json").readText())
        val main = JSONObject(File(folder, "data.json").readText())
        assertFalse("nothing of the room entered main", "noteInRoom" in uids(main, "notes"))
        assertFalse("metStudy" in uids(main, "metrics"))

        val held = RoomOps.deletedRooms(store).single()
        assertEquals("Study", held.name)
        assertTrue(held.figuresKnown)
        assertEquals(1, held.entries)
        assertFalse(held.wasShared)
    }

    @Test
    fun `restore lifts the tombstone under a newer stamp and the inside is as it was`() {
        seed(roomDeleted = false)
        val store = store()
        RoomOps.deleteRoom(store, "roomStudy")
        val deletedStamp = store.row("rooms", "roomStudy")!!.optLong("updatedAt")
        val before = File(folder, "rooms/Study/data.json").readText()

        assertTrue(RoomOps.restoreRoom(store, "roomStudy"))
        val row = store.row("rooms", "roomStudy")!!
        assertTrue("live again", row.isNull("deletedAt"))
        assertTrue("the restore wins the merge over the delete", row.optLong("updatedAt") >= deletedStamp)
        assertTrue(RoomOps.deletedRooms(store).isEmpty())
        assertEquals(before, File(folder, "rooms/Study/data.json").readText())
        assertFalse("restoring a live room does nothing", RoomOps.restoreRoom(store, "roomStudy"))

        // What another of the person's devices reads from the folder: the room, live.
        val main = JSONObject(File(folder, "data.json").readText())
        val saved = main.getJSONArray("rooms").getJSONObject(0)
        assertTrue(saved.isNull("deletedAt"))
        assertFalse("noteInRoom" in uids(main, "notes"))
    }
}

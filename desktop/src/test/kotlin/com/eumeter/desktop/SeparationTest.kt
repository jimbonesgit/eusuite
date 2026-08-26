package com.eumeter.desktop

import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * FULL PHYSICAL SEPARATION at the file level (SYNC_ENGINE_SPEC.md §10):
 * a room's sole machine record is its room folder — a main data.json still
 * carrying room content from before the change (or re-learned from old
 * journal lines) converges to a stripped one on the next save, while the
 * user's own room DEFINITIONS and general data stay.
 */
class SeparationTest {

    private lateinit var folder: File

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("eumeter-separation-test").toFile()
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun row(uid: String, table: JSONObject.() -> Unit = {}) = JSONObject().apply {
        put("uid", uid)
        put("id", 1L)
        put("updatedAt", 10L)
        put("writerId", "phone-writer")
        put("timestamp", 1000L)
        table()
    }

    @Test
    fun `an unshared room explicitly opted into the personal record is NOT stripped`() {
        // Room record whose definition carries the explicit opt-in.
        File(folder, "rooms/Journal").mkdirs()
        File(folder, "rooms/Journal/data.json").writeText(
            JSONObject().apply {
                put("version", 2)
                put("kind", "eumeter-room-data")
                put("rooms", JSONArray().put(row("roomJournal") {
                    put("name", "Journal")
                    put("config", JSONObject().put("personalRecord", true).toString())
                }))
                put("notes", JSONArray().put(row("noteOptIn") {
                    put("text", "kept personal by choice")
                    put("roomUid", "roomJournal")
                    put("inRoomOnly", true)
                }))
            }.toString(),
        )
        File(folder, "data.json").writeText(
            JSONObject().apply {
                put("version", 1)
                put("notes", JSONArray().put(row("noteOptIn") {
                    put("text", "kept personal by choice")
                    put("roomUid", "roomJournal")
                    put("inRoomOnly", true)
                }))
                put("rooms", JSONArray().put(row("roomJournal") {
                    put("name", "Journal")
                    put("config", JSONObject().put("personalRecord", true).toString())
                }))
            }.toString(),
        )
        val store = DesktopStore(folder, "desk-writer", "desk", 1L).also { it.load() }
        Ops.addQuickNote(store, "general note", null)
        val main = JSONObject(File(folder, "data.json").readText())
        val noteUids = (0 until main.getJSONArray("notes").length())
            .map { main.getJSONArray("notes").getJSONObject(it).getString("uid") }.toSet()
        assertTrue("explicit opt-in keeps the row in the personal record", "noteOptIn" in noteUids)
    }

    @Test
    fun `pre-separation main record converges - room content out, definitions and general stay`() {
        // The room's own record, as the phone writes it into rooms/<name>/.
        File(folder, "rooms/Study").mkdirs()
        File(folder, "rooms/Study/data.json").writeText(
            JSONObject().apply {
                put("version", 2)
                put("kind", "eumeter-room-data")
                put("rooms", JSONArray().put(row("roomStudy") { put("name", "Study") }))
                put("notes", JSONArray().put(row("noteInRoom") {
                    put("text", "room note")
                    put("roomUid", "roomStudy")
                    put("inRoomOnly", true)
                }))
                put("metrics", JSONArray().put(row("metStudy") { put("name", "Focus") }))
            }.toString(),
        )
        // A pre-separation main data.json: room content still woven in.
        File(folder, "data.json").writeText(
            JSONObject().apply {
                put("version", 1)
                put("notes", JSONArray()
                    .put(row("noteGeneral") { put("text", "general note") })
                    .put(row("noteInRoom") {
                        put("text", "room note")
                        put("roomUid", "roomStudy")
                        put("inRoomOnly", true)
                    }))
                put("metrics", JSONArray().put(row("metStudy") { put("name", "Focus") }))
                put("rooms", JSONArray().put(row("roomStudy") { put("name", "Study") }))
            }.toString(),
        )

        val store = DesktopStore(folder, "desk-writer", "desk", 1L).also { it.load() }
        Ops.addQuickNote(store, "fresh desk note", null)

        val main = JSONObject(File(folder, "data.json").readText())
        fun uids(t: String): Set<String> {
            val arr = main.optJSONArray(t) ?: return emptySet()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("uid") }.toSet()
        }
        // Room content left the main record; general data and the user's own
        // room definition stayed.
        assertEquals(setOf("roomStudy"), uids("rooms"))
        assertTrue("room note must leave main", "noteInRoom" !in uids("notes"))
        assertTrue("general note stays", "noteGeneral" in uids("notes"))
        assertTrue("fresh desk note stays", uids("notes").size == 2)
        assertTrue("room-owned metric leaves main", "metStudy" !in uids("metrics"))
        // And the room's own record still holds its content untouched.
        val room = JSONObject(File(folder, "rooms/Study/data.json").readText())
        val roomNotes = room.getJSONArray("notes")
        assertEquals("noteInRoom", roomNotes.getJSONObject(0).getString("uid"))
    }
}

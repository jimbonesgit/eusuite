package com.eumeter.desktop

import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.ui.HomeAdapter
import com.eumeter.desktop.ui.LogAdapter
import com.eumeter.ui.model.doorRoomId
import com.eumeter.ui.model.isSpacer
import com.eumeter.ui.model.liveEntryOf
import com.eumeter.ui.model.onSurface
import com.eumeter.ui.model.pagesOf
import com.eumeter.ui.model.spacerColorHex
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The desktop end of the shared home surface: export rows in, shared models
 * out. Each test below corresponds to something the old desktop home got
 * visibly wrong, so a regression here shows up as the reported symptom
 * rather than as an abstract failure.
 */
class HomeAdapterTest {

    private lateinit var folder: File
    private lateinit var store: DesktopStore

    private fun metric(
        id: Long, uid: String, name: String, type: String = "NUMERIC",
        archived: Boolean = false, complete: String? = null,
    ) = JSONObject().apply {
        put("id", id); put("uid", uid); put("name", name)
        put("inputType", type); put("isArchived", archived)
        complete?.let { put("completeColorHex", it) }
        put("updatedAt", 5L); put("writerId", "phone"); put("createdAt", 1L)
    }

    /**
     * [ts] is the entry's DISPLAY time and may sit anywhere the test needs.
     * updatedAt is its SYNC stamp and deliberately does NOT follow it:
     * DesktopStore.load() feeds the max stamp to SyncStamp.observe(), whose
     * clock is process-global and monotonic, so a far-future display
     * timestamp here would drag every later test in the same JVM forward
     * and starve them of distinguishable stamps.
     */
    private fun entry(uid: String, metricUid: String, ts: Long, text: String? = null, reset: Boolean = false) =
        JSONObject().apply {
            put("uid", uid); put("metricUid", metricUid); put("timestamp", ts)
            text?.let { put("valueText", it) }
            put("isReset", reset); put("isSummary", false)
            put("updatedAt", 5L); put("writerId", "phone"); put("createdAt", 1L)
        }

    private fun panel(
        id: Long, col: Int = 0, row: Int = 0, page: Int = 0,
        cfg: String = "{}", doorRoomUid: String? = null, roomUid: String? = null,
    ) = JSONObject().apply {
        put("id", id); put("gridCol", col); put("gridRow", row)
        put("gridColSpan", 1); put("gridRowSpan", 1); put("gridPage", page)
        put("displayConfig", cfg)
        doorRoomUid?.let { put("doorRoomUid", it) }
        roomUid?.let { put("roomUid", it) }
    }

    private fun layout(panels: JSONArray, panelMetrics: JSONArray = JSONArray()) =
        JSONObject().put("panels", panels).put("panelMetrics", panelMetrics)

    private fun seed(build: JSONObject.() -> Unit) {
        File(folder, "data.json").writeText(
            JSONObject().apply {
                put("version", 2)
                put("kind", "eumeter-data")
                build()
            }.toString(),
        )
        store = DesktopStore(folder, "desk", deviceName = "desk").also { it.load() }
    }

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("eumeter-home-adapter-test").toFile()
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    // ── Resets ──────────────────────────────────────────────────────────────

    @Test
    fun `a reset metric shows nothing rather than its stale pre-reset value`() {
        seed {
            put("metrics", JSONArray().put(metric(1, "m1", "Water", "STRING")))
            put("metricEntries", JSONArray()
                .put(entry("e1", "m1", 100L, text = "before the reset"))
                .put(entry("e2", "m1", 200L, reset = true)))
        }
        val panels = HomeAdapter(store).panels(
            layout(
                JSONArray().put(panel(1)),
                JSONArray().put(JSONObject().put("panelId", 1).put("metricUid", "m1").put("position", 0)),
            ),
        )
        // The reset must survive INTO the model — the shared rule needs to
        // see it to know the period was cleared.
        assertTrue("the reset must reach the model", panels[0].latestEntries[1L]!!.isReset)
        assertNull("nothing displayable after a reset", panels[0].liveEntryOf(1L))
    }

    @Test
    fun `a value logged after a reset displays again`() {
        seed {
            put("metrics", JSONArray().put(metric(1, "m1", "Water", "STRING")))
            put("metricEntries", JSONArray()
                .put(entry("e1", "m1", 100L, text = "old"))
                .put(entry("e2", "m1", 200L, reset = true))
                .put(entry("e3", "m1", 300L, text = "fresh")))
        }
        val panels = HomeAdapter(store).panels(
            layout(
                JSONArray().put(panel(1)),
                JSONArray().put(JSONObject().put("panelId", 1).put("metricUid", "m1").put("position", 0)),
            ),
        )
        assertEquals("fresh", panels[0].liveEntryOf(1L)?.valueText)
    }

    // ── Doors ───────────────────────────────────────────────────────────────

    @Test
    fun `a door panel is re-pointed from room uid back to the local id`() {
        // The export rewrites roomDoorFor -> doorRoomUid so layouts travel;
        // the renderer reads roomDoorFor, so the return trip must happen.
        seed {
            put("rooms", JSONArray().put(JSONObject().apply {
                put("id", 7L); put("uid", "room-a"); put("name", "Study")
                put("updatedAt", 5L); put("writerId", "phone"); put("createdAt", 1L)
            }))
        }
        val panels = HomeAdapter(store).panels(
            layout(JSONArray().put(panel(1, doorRoomUid = "room-a", cfg = """{"roomDoorFor":999}"""))),
        )
        assertEquals(7L, panels[0].panel.doorRoomId)
    }

    @Test
    fun `a door to a room this install cannot reach is dropped, not drawn dead`() {
        seed { put("rooms", JSONArray()) }
        val panels = HomeAdapter(store).panels(
            layout(JSONArray().put(panel(1, doorRoomUid = "room-elsewhere", cfg = """{"roomDoorFor":42}"""))),
        )
        assertNull(panels[0].panel.doorRoomId)
    }

    @Test
    fun `door panels carry the room name and colour`() {
        seed {
            put("rooms", JSONArray().put(JSONObject().apply {
                put("id", 7L); put("uid", "room-a"); put("name", "Study")
                // The real export carries a room's colour INSIDE its config
                // blob, never as a column. Seeding it flat is what let the
                // old top-level read pass here while failing on real data.
                put("config", """{"bannerColorHex":"#3AA6A0"}""")
                put("updatedAt", 5L); put("writerId", "phone"); put("createdAt", 1L)
            }))
        }
        val info = HomeAdapter(store).roomDoorInfo()[7L]
        assertNotNull(info)
        assertEquals("Study", info!!.name)
        assertEquals("#3AA6A0", info.bannerColorHex)
    }

    // ── Spacers ─────────────────────────────────────────────────────────────

    @Test
    fun `spacers survive with their colour and hold their grid slot`() {
        seed { put("metrics", JSONArray().put(metric(1, "m1", "Reps"))) }
        val panels = HomeAdapter(store).panels(
            layout(
                JSONArray()
                    .put(panel(1, col = 0, cfg = """{"spacer":true,"spacerColor":"#3AA6A0"}"""))
                    .put(panel(2, col = 1)),
                JSONArray().put(JSONObject().put("panelId", 2).put("metricUid", "m1").put("position", 0)),
            ),
        )
        val spacer = panels.first { it.panel.id == 1L }
        assertTrue(spacer.panel.isSpacer)
        assertEquals("#3AA6A0", spacer.panel.spacerColorHex)
        // And it stays on the surface — dropping it reflows everything after.
        assertEquals(2, panels.onSurface(null).size)
    }

    // ── Archive invariant ───────────────────────────────────────────────────

    @Test
    fun `an all-archived panel is not on the home surface`() {
        seed { put("metrics", JSONArray().put(metric(1, "m1", "Old", archived = true))) }
        val panels = HomeAdapter(store).panels(
            layout(
                JSONArray().put(panel(1)),
                JSONArray().put(JSONObject().put("panelId", 1).put("metricUid", "m1").put("position", 0)),
            ),
        )
        assertTrue("archived metrics take their panel with them", panels.onSurface(null).isEmpty())
    }

    // ── Surfaces and pages ──────────────────────────────────────────────────

    @Test
    fun `room panels do not bleed onto the home surface`() {
        seed {
            put("metrics", JSONArray().put(metric(1, "m1", "Reps")).put(metric(2, "m2", "Sets")))
            put("rooms", JSONArray().put(JSONObject().apply {
                put("id", 7L); put("uid", "room-a"); put("name", "Study")
                put("updatedAt", 5L); put("writerId", "phone"); put("createdAt", 1L)
            }))
        }
        val panels = HomeAdapter(store).panels(
            layout(
                JSONArray().put(panel(1)).put(panel(2, roomUid = "room-a")),
                JSONArray()
                    .put(JSONObject().put("panelId", 1).put("metricUid", "m1").put("position", 0))
                    .put(JSONObject().put("panelId", 2).put("metricUid", "m2").put("position", 0)),
            ),
        )
        assertEquals(listOf(1L), panels.onSurface(null).map { it.panel.id })
        assertEquals(listOf(2L), panels.onSurface(7L).map { it.panel.id })
    }

    @Test
    fun `pages come from the home surface only, and always include page zero`() {
        seed {
            put("metrics", JSONArray().put(metric(1, "m1", "Reps")).put(metric(2, "m2", "Sets")))
            put("rooms", JSONArray().put(JSONObject().apply {
                put("id", 7L); put("uid", "room-a"); put("name", "Study")
                put("updatedAt", 5L); put("writerId", "phone"); put("createdAt", 1L)
            }))
        }
        val panels = HomeAdapter(store).panels(
            layout(
                JSONArray()
                    .put(panel(1, page = 0))
                    // A room panel on page 5 must not invent a home page 5.
                    .put(panel(2, page = 5, roomUid = "room-a")),
                JSONArray()
                    .put(JSONObject().put("panelId", 1).put("metricUid", "m1").put("position", 0))
                    .put(JSONObject().put("panelId", 2).put("metricUid", "m2").put("position", 0)),
            ),
        )
        assertEquals(listOf(0), pagesOf(panels.onSurface(null)))
    }

    // ── Colour and metric fidelity ──────────────────────────────────────────

    @Test
    fun `per-metric colours survive the trip from the record`() {
        seed { put("metrics", JSONArray().put(metric(1, "m1", "Reps", complete = "#8FD46A"))) }
        val panels = HomeAdapter(store).panels(
            layout(
                JSONArray().put(panel(1)),
                JSONArray().put(JSONObject().put("panelId", 1).put("metricUid", "m1").put("position", 0)),
            ),
        )
        assertEquals("#8FD46A", panels[0].metrics[0].completeColorHex)
    }

    @Test
    fun `panel metrics keep the order the phone placed them in`() {
        seed {
            put("metrics", JSONArray()
                .put(metric(1, "m1", "First"))
                .put(metric(2, "m2", "Second"))
                .put(metric(3, "m3", "Third")))
        }
        val panels = HomeAdapter(store).panels(
            layout(
                JSONArray().put(panel(1)),
                // Deliberately out of order in the array.
                JSONArray()
                    .put(JSONObject().put("panelId", 1).put("metricUid", "m3").put("position", 2))
                    .put(JSONObject().put("panelId", 1).put("metricUid", "m1").put("position", 0))
                    .put(JSONObject().put("panelId", 1).put("metricUid", "m2").put("position", 1)),
            ),
        )
        assertEquals(listOf("First", "Second", "Third"), panels[0].metrics.map { it.name })
    }

    @Test
    fun `child panels hang off their parent, not the top level`() {
        seed {
            put("metrics", JSONArray().put(metric(1, "m1", "Inner")))
        }
        val panels = HomeAdapter(store).panels(
            layout(
                JSONArray()
                    .put(panel(1))
                    .put(panel(2).put("parentPanelId", 1L)),
                JSONArray().put(JSONObject().put("panelId", 2).put("metricUid", "m1").put("position", 0)),
            ),
        )
        assertEquals(listOf(1L), panels.map { it.panel.id })
        assertEquals(listOf(2L), panels[0].childPanels.map { it.panel.id })
    }

    @Test
    fun `an unknown input type does not crash the grid`() {
        seed { put("metrics", JSONArray().put(metric(1, "m1", "Odd", type = "SOMETHING_NEW"))) }
        val panels = HomeAdapter(store).panels(
            layout(
                JSONArray().put(panel(1)),
                JSONArray().put(JSONObject().put("panelId", 1).put("metricUid", "m1").put("position", 0)),
            ),
        )
        assertEquals(1, panels.size)
    }

    // ── Sessions live in room folders, not the main record ──────────────

    @Test
    fun `sessions are read from the room's own folder`() {
        // SYMPTOM: rooms with visits showed no sessions at all. A room
        // folder is the sole machine record of that room (separation is
        // physical), so the main record holds NONE — reading only the main
        // record finds nothing no matter how many visits happened.
        seed {
            put("rooms", JSONArray().put(JSONObject().apply {
                put("id", 3L); put("uid", "room-a"); put("name", "Study")
                put("updatedAt", 5L); put("writerId", "phone"); put("createdAt", 1L)
            }))
        }
        val roomDir = File(File(folder, "rooms"), "study").apply { mkdirs() }
        File(roomDir, "data.json").writeText(
            JSONObject().apply {
                put("version", 2)
                put("kind", "eumeter-room-data")
                put("rooms", JSONArray().put(JSONObject().apply {
                    put("id", 3L); put("uid", "room-a"); put("name", "Study")
                    put("updatedAt", 5L); put("writerId", "phone"); put("createdAt", 1L)
                }))
                put("roomSessions", JSONArray()
                    .put(JSONObject().apply {
                        put("id", 1L); put("uid", "s1"); put("roomUid", "room-a")
                        put("startedAt", 1000L); put("endedAt", 2000L)
                        put("updatedAt", 5L); put("writerId", "phone"); put("createdAt", 1L)
                    })
                    .put(JSONObject().apply {
                        put("id", 2L); put("uid", "s2"); put("roomUid", "room-a")
                        put("startedAt", 3000L)
                        put("deletedAt", 4000L)   // tombstoned: must not show
                        put("updatedAt", 5L); put("writerId", "phone"); put("createdAt", 1L)
                    }))
            }.toString(),
        )

        val sessions = LogAdapter(store).source().sessions
        assertEquals("only the live session is listed", 1, sessions.size)
        assertEquals("s1", sessions[0].uid)
        assertEquals("and it knows which room it belongs to", "Study", sessions[0].roomName)
    }

    @Test
    fun `a room folder with no record is skipped rather than failing`() {
        seed { put("rooms", JSONArray()) }
        File(File(folder, "rooms"), "empty").mkdirs()
        LogAdapter(store).source()   // must not throw
    }

    @Test
    fun `a missing layout yields an empty grid rather than an error`() {
        seed { put("metrics", JSONArray()) }
        assertTrue(HomeAdapter(store).panels(null).isEmpty())
    }
}

package com.eumeter.desktop

import com.eumeter.common.FamilyCapture
import com.eumeter.desk.FamilySocket
import com.eumeter.desktop.model.T
import com.eumeter.desktop.store.DesktopCapture
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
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
 * THE CAPTURE DOOR ON THE DESKTOP (DESKTOP_PARITY #3): the first `entry` waits
 * for the person; "without asking" then adds straight into the metric it
 * names; "not now" writes nothing.
 */
class DesktopCaptureTest {
    private lateinit var folder: File

    @Before fun setUp() { folder = Files.createTempDirectory("eumeter-capture").toFile(); DesktopCapture.allowed.value.keys.forEach { DesktopCapture.revoke(it) } }
    @After fun tearDown() { folder.deleteRecursively(); DesktopCapture.allowed.value.keys.forEach { DesktopCapture.revoke(it) } }

    private fun answer(store: DesktopStore, req: JSONObject) =
        DesktopCapture.answer(store, "euclock", req, { FamilySocket.ok() }, { FamilySocket.err(it) })

    @Test fun `asked once, then without asking`() {
        val s = DesktopStore(folder, "desk").also { it.load() }
        val runs = Ops.createMetric(s, "Runs", "DURATION")
        val req = FamilyCapture.Entry(secs = 90, at = 1_000_000L, name = "Stopwatch").toJson("euclock")

        // the person says not now: nothing written
        val declined = Thread { while (DesktopCapture.asks.value.isEmpty()) Thread.sleep(5); DesktopCapture.done(DesktopCapture.asks.value.first(), FamilySocket.err("declined")) }
        declined.start()
        assertFalse(answer(s, req).optBoolean("ok"))
        declined.join()
        assertTrue(s.entriesOf(runs.getString("uid")).isEmpty())

        // the person picks Runs and allows it from now on (what the dialog does)
        val picked = Thread {
            while (DesktopCapture.asks.value.isEmpty()) Thread.sleep(5)
            val a = DesktopCapture.asks.value.first()
            val (uid, name) = DesktopCapture.addEntry(s, a.entry!!, runs.getString("uid"))!!
            DesktopCapture.allowEntries(a.app)
            DesktopCapture.done(a, FamilySocket.ok().put(FamilyCapture.KEY_METRIC, uid).put(FamilyCapture.KEY_METRIC_NAME, name))
        }
        picked.start()
        val r = answer(s, req)
        picked.join()
        assertEquals(runs.getString("uid"), r.getString(FamilyCapture.KEY_METRIC))
        assertEquals(90L, s.entriesOf(runs.getString("uid")).single().optLong("valueInt"))

        // the next names the metric: added at once, no ask
        val again = answer(s, FamilyCapture.Entry(secs = 30, at = 2_000_000L, metricUid = runs.getString("uid")).toJson("euclock"))
        assertTrue(again.optBoolean("ok"))
        assertEquals(2, s.entriesOf(runs.getString("uid")).size)
        assertTrue(DesktopCapture.asks.value.isEmpty())
        assertEquals(0, s.rows(T.METRICS).count { it.optString("inputType") == "DURATION" && it.optString("uid") != runs.getString("uid") })
    }

    @Test fun `a reminder lands in the tile allowed`() {
        val s = DesktopStore(folder, "desk").also { it.load() }
        val tile = Ops.createMetric(s, "Reminders", "REMINDER")
        DesktopCapture.allowReminders("eumessages", tile.getString("uid"))
        val r = DesktopCapture.answer(s, "eumessages", FamilyCapture.Reminder("Answer Ada", null, "").toJson("eumessages"), { FamilySocket.ok() }, { FamilySocket.err(it) })
        assertTrue(r.optBoolean("ok"))
        val cfg = JSONObject(s.row(T.METRICS, tile.getString("uid"))!!.getString("config"))
        assertEquals("Answer Ada", cfg.getJSONArray("reminders").getJSONObject(0).getString("text"))
    }

    /**
     * ROOMS (the phone's LogMetricEntryUseCase): while the room in view runs
     * the person's session, its metrics are offered and an entry into one
     * goes into the ROOM'S record, stamped with the session; the main record
     * never sees it. A general metric stays general recording. With the
     * session over, the room's metric takes nothing.
     */
    @Test fun `in a room's session an entry goes into the room's record`() {
        val main = DesktopStore(File(folder, "main").apply { mkdirs() }, "desk").also { it.load() }
        val general = Ops.createMetric(main, "Runs", "DURATION")
        val roomDir = File(folder, "room").apply { mkdirs() }
        File(roomDir, "data.json").writeText(JSONObject().put("version", 2).put("kind", "eumeter-room-data")
            .put("rooms", org.json.JSONArray().put(JSONObject().put("id", 1L).put("uid", "room-1").put("name", "Study")
                .put("updatedAt", 5L).put("writerId", "desk").put("createdAt", 1L))).toString())
        val room = DesktopStore(roomDir, "desk", deviceName = "desk", roomMode = true).also { it.load(); it.roomUid = "room-1" }
        val reading = Ops.createMetric(room, "Reading", "DURATION")

        // no session yet: the room's metrics are not offered, and naming one writes nothing
        assertTrue(DesktopCapture.roomDurationMetrics(room).isEmpty())
        assertEquals(null, DesktopCapture.addEntry(main, FamilyCapture.Entry(secs = 60, at = 1_000L), reading.getString("uid"), room))

        val session = Ops.startSession(room, "room-1")
        assertEquals(listOf(reading.getString("uid")), DesktopCapture.roomDurationMetrics(room).map { it.getString("uid") })
        // into the room's metric: the room's record, with the session
        DesktopCapture.addEntry(main, FamilyCapture.Entry(secs = 60, at = 2_000L), reading.getString("uid"), room)
        val e = room.entriesOf(reading.getString("uid")).single()
        assertEquals(session.getString("uid"), e.getString("sessionUid"))
        assertTrue(main.rows(T.ENTRIES).none { it.optString("metricUid") == reading.getString("uid") })
        // into a general metric during the session: general recording, in the main record
        DesktopCapture.addEntry(main, FamilyCapture.Entry(secs = 30, at = 3_000L), general.getString("uid"), room)
        assertEquals(1, main.entriesOf(general.getString("uid")).size)
        assertTrue(room.rows(T.ENTRIES).none { it.optString("metricUid") == general.getString("uid") })
        // without asking, by the door, during the session
        DesktopCapture.allowEntries("euclock")
        val r = DesktopCapture.answer(main, "euclock", FamilyCapture.Entry(secs = 45, at = 4_000L, metricUid = reading.getString("uid")).toJson("euclock"),
            { FamilySocket.ok() }, { FamilySocket.err(it) }, room)
        assertTrue(r.optBoolean("ok"))
        assertEquals(2, room.entriesOf(reading.getString("uid")).size)
        assertTrue(main.rows(T.ENTRIES).none { it.optString("metricUid") == reading.getString("uid") })

        // the session ends: the room's metric is gone from the offer
        Ops.endSession(room, Ops.activeSession(room)!!)
        assertTrue(DesktopCapture.roomDurationMetrics(room).isEmpty())
    }
}

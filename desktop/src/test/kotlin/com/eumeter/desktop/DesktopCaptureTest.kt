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
}

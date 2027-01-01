package com.eumeter.desktop

import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.EusyncCall
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.SessionsHere
import com.eumeter.ui.room.StartPrompts
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** A room's session on the computer does what the phone's does (T86), and keeps up with it (T87). Made-up rooms only. */
class SessionsAsOnThePhoneTest {
    private lateinit var folder: File
    private lateinit var s: DesktopStore
    private lateinit var room: JSONObject

    @Before fun setUp() {
        folder = Files.createTempDirectory("eumeter-parity-test").toFile()
        s = DesktopStore(folder, "desk-1", "desk", roomMode = true).also { it.load() }
        room = s.newRow(T.ROOMS) { put("name", "Writing room"); put("config", "{}") }
        s.roomUid = room.optString("uid")
    }
    @After fun tearDown() { folder.deleteRecursively() }

    private fun tiled(vararg metrics: JSONObject) {
        s.newRow("roomLayouts") {
            put("roomUid", s.roomUid)
            put("panelMetrics", JSONArray(metrics.map { JSONObject().put("metricUid", it.optString("uid")) }))
        }
    }
    private fun resets(m: JSONObject) = s.entriesOf(m.optString("uid")).filter { it.optBoolean("isReset") }
    private fun latest(m: JSONObject) = s.entriesOf(m.optString("uid")).maxByOrNull { it.optLong("timestamp") }!!
    private fun row(uid: String) = s.row(T.SESSIONS, uid)!!
    private fun config(c: String) = s.editRow(T.ROOMS, s.roomUid) { put("config", c) }

    @Test fun `a session starts and ends on a blank desk, and what was written stays in it`() {
        val note = Ops.createMetric(s, "Draft", "NOTE"); val yes = Ops.createMetric(s, "Warm", "BOOLEAN"); val loose = Ops.createMetric(s, "Loose", "NOTE")
        tiled(note, yes)
        val uid = Ops.startSession(s, s.roomUid).optString("uid")
        assertEquals(1, resets(note).size)
        assertEquals(false, resets(yes).single().opt("valueBool"))
        assertEquals("no tile in the room: not the room's desk", 0, resets(loose).size)
        Ops.appendStandingVersion(s, note, "written here")
        Ops.endSession(s, row(uid))
        assertEquals(2, resets(note).size)
        assertTrue("the desk is blank", latest(note).optBoolean("isReset"))
        assertEquals("written here", s.entriesOf(note.optString("uid")).single { !it.optBoolean("isReset") }.strOrNull("valueText"))
    }

    @Test fun `ended a second time, the first end stands and nothing is cleared again`() {
        val note = Ops.createMetric(s, "Draft", "NOTE"); tiled(note)
        val uid = Ops.startSession(s, s.roomUid).optString("uid")
        val held = JSONObject(row(uid).toString())
        Ops.endSession(s, held)
        val end = row(uid).optLong("endedAt"); val n = resets(note).size
        Thread.sleep(3)
        Ops.endSession(s, held)
        assertEquals(end, row(uid).optLong("endedAt")); assertEquals(n, resets(note).size)
    }

    @Test fun `a discarded session leaves the desk blank too`() {
        val note = Ops.createMetric(s, "Draft", "NOTE"); tiled(note)
        val uid = Ops.startSession(s, s.roomUid).optString("uid")
        Ops.appendStandingVersion(s, note, "thrown away")
        Ops.discardSession(s, row(uid))
        assertTrue(latest(note).optBoolean("isReset"))
        assertFalse(row(uid).isNull("deletedAt")); assertFalse(row(uid).isNull("endedAt"))
    }

    @Test fun `switched off in the room's settings, nothing is cleared`() {
        config("""{"sessionCleanSlate":false}""")
        val note = Ops.createMetric(s, "Draft", "NOTE"); tiled(note)
        Ops.endSession(s, row(Ops.startSession(s, s.roomUid).optString("uid")))
        assertEquals(0, resets(note).size)
    }

    @Test fun `a second start while one runs is the same session`() {
        val a = Ops.startSession(s, s.roomUid).optString("uid")
        assertEquals(a, Ops.startSession(s, s.roomUid).optString("uid"))
        assertEquals(1, s.rows(T.SESSIONS).size)
    }

    @Test fun `a tile records nothing with no session running, and the last session is offered`() {
        assertFalse(SessionsHere.gateOk(s))
        val uid = Ops.startSession(s, s.roomUid).optString("uid")
        assertTrue(SessionsHere.gateOk(s)); assertNull(SessionsHere.lastEnded(s))
        Ops.endSession(s, row(uid))
        assertFalse(SessionsHere.gateOk(s)); assertEquals(uid, SessionsHere.lastEnded(s)?.optString("uid"))
        config("""{"requireSession":false}""")
        assertTrue("a room without sessions is never gated", SessionsHere.gateOk(s))
    }

    @Test fun `a pause already there is not moved`() {
        val uid = Ops.startSession(s, s.roomUid).optString("uid")
        val held = JSONObject(row(uid).toString())
        Ops.pauseSession(s, held)
        val at = row(uid).optLong("pauseStartedAt")
        Thread.sleep(3)
        Ops.pauseSession(s, held)
        assertEquals(at, row(uid).optLong("pauseStartedAt"))
    }

    @Test fun `start questions are read from the room, and the answers kept with the session`() {
        assertEquals(listOf("Mood: low|ok", "Aim"), StartPrompts.of("""{"prompts":["Mood: low|ok","","Aim"]}"""))
        assertEquals(emptyList<String>(), StartPrompts.of(null))
        assertNotNull(Ops.startSession(s, s.roomUid, paramsJson = """{"Aim":"finish"}""").strOrNull("paramsJson"))
    }

    // ── T87 ──

    @Test fun `writing on and on never holds the sync back more than twenty seconds`() {
        assertEquals(8_000L, EusyncCall.pokeTime(0, 0, 8_000))
        assertEquals(18_000L, EusyncCall.pokeTime(10_000, 0, 8_000))
        assertEquals(20_000L, EusyncCall.pokeTime(15_000, 0, 8_000))
        assertEquals(20_000L, EusyncCall.pokeTime(19_900, 0, 8_000))
    }
}

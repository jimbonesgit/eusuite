package com.eumeter.eumessages.desktop

import com.eumeter.common.DeskBell
import com.eumeter.common.FamilyContext
import com.eumeter.common.HouseRules
import com.eumeter.common.NotifBell
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** eumeter's bell on a computer: kept as eumeter's switches say, taken down while only in the bell, one line when it ends. */
class BellTest {
    @get:Rule val tmp = TemporaryFolder()

    private val msg = DeskBell.facts("org.thoughtcrime.securesms", "im.received", 1, false, message = true)
    private val notice = DeskBell.facts("desktop:updates", null, 1, false, message = false)

    @Test fun keepsAndTakesDownAsEumeterSays() {
        val told = mutableListOf<String>()
        var clock = 1_000L
        val ctxFile = File(tmp.root, "context.json")
        val b = DeskBellKeeper(tmp.newFolder("home"), post = { t, _ -> told += t }, contextFile = { ctxFile }, now = { clock })
        // off: nothing read, nothing taken
        assertEquals(null to false, b.heard("p", "Signal", "Ada", "hi", msg, family = false))
        // keeping messages: kept, not taken
        b.setSettings(NotifBell.Settings(keep = NotifBell.KEEP_MESSAGES))
        assertTrue(b.heard("p", "Signal", "Ada", "hi", msg, family = false).let { it.first != null && !it.second })
        assertEquals(null to false, b.heard("u", "Updates", "New version", "", notice, family = false))
        // a room asks: everything keepable kept and taken down, the family's own never taken
        clock = 2_000L
        b.follow(FamilyContext("room1", "Work", inSession = true, rulesOn = true, since = 2_000L, rules = HouseRules(onlyInBell = true)))
        assertTrue(b.onlyInBell())
        clock = 3_000L
        assertTrue(b.heard("u", "Updates", "New version", "", notice, family = false).second)
        assertFalse(b.heard("eumeter", "eumeter", "Alarm", "07:00", notice, family = true).second)
        // the session ends: one line says what came
        clock = 4_000L
        b.follow(FamilyContext.NONE)
        assertFalse(b.onlyInBell())
        assertEquals(listOf("2 notifications came while you were in Work"), told)
        // read by eumeter desktop over the socket, switches told on the way
        val r = b.answer(DeskBell.OP_BELL, JSONObject().put(DeskBell.KEY_SETTINGS, NotifBell.Settings(keep = NotifBell.KEEP_ALL).format()), true, "") { true }!!
        val o = JSONObject(r.getString(DeskBell.KEY_JSON))
        assertEquals(3, o.getJSONArray("items").length())
        assertEquals(NotifBell.KEEP_ALL, b.settings().keep)
        val first = o.getJSONArray("items").getJSONObject(0).getLong("id")
        assertTrue(b.answer(DeskBell.OP_OPEN, JSONObject().put("id", first), true, "") { true }!!.optBoolean("ok"))
        assertEquals(2, b.items().size)
        b.answer(DeskBell.OP_CLEAR, JSONObject(), true, "") { true }
        assertEquals(0, b.items().size)
    }

    @Test fun onlyInTheBellIsTakenDownOnTheBus() {
        val home = tmp.newFolder("eumessages")
        val store = Store(home)
        val bus = Bus(store).also { it.closer = {} }
        val b = DeskBellKeeper(tmp.newFolder("bellhome"), post = { _, _ -> }, contextFile = { File(tmp.root, "none.json") })
        b.setSettings(NotifBell.Settings(always = true))
        bus.bell = b
        bus.take(Note("Signal", "Ada", "see you at 7", ":1.5", 7, exe = "/opt/Signal/signal-desktop", category = "im.received"))
        assertEquals(1, b.items().size)
        assertTrue(b.items().first().ref.startsWith("conv:"))
        // the desktop names the notification: closed at once
        bus.line("""{"type":"method_return","destination":":1.5","reply_cookie":7,"payload":{"type":"u","data":[42]}}""")
        assertTrue(42L in bus.closed)
    }
}

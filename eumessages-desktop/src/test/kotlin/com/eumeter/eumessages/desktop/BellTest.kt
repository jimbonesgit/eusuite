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

    @Test fun anAlwaysThroughConversationStaysUp() {
        val store = Store(tmp.newFolder("eumessages"))
        val bus = Bus(store).also { it.closer = {} }
        val b = DeskBellKeeper(tmp.newFolder("bellhome"), post = { _, _ -> }, contextFile = { File(tmp.root, "none.json") })
        b.setSettings(NotifBell.Settings(always = true))
        bus.bell = b
        bus.take(Note("Signal", "Ada", "first", ":1.5", 1, exe = "/opt/Signal/signal-desktop", category = "im.received"))
        val ada = store.conversations(null, "", false, false).single().conv
        assertFalse(bus.mayDeliver(ada.id))
        store.setNotify(ada.id, 2)
        assertTrue(bus.mayDeliver(ada.id))
        // kept in the bell like everything else, but never closed
        bus.take(Note("Signal", "Ada", "second", ":1.5", 2, exe = "/opt/Signal/signal-desktop", category = "im.received"))
        assertEquals(2, b.items().size)
        bus.line("""{"type":"method_return","destination":":1.5","reply_cookie":2,"payload":{"type":"u","data":[43]}}""")
        assertFalse(43L in bus.closed)
        // a group, named "<who> in <group>" by Signal, matches by the group
        bus.take(Note("Signal", "Bo in Family", "hi all", ":1.5", 3, exe = "/opt/Signal/signal-desktop", category = "im.received"))
        val fam = store.conversations(null, "", false, false).first { it.conv.title == "Family" }.conv
        store.setNotify(fam.id, 2)
        bus.take(Note("Signal", "Cy in Family", "and me", ":1.5", 4, exe = "/opt/Signal/signal-desktop", category = "im.received"))
        bus.line("""{"type":"method_return","destination":":1.5","reply_cookie":4,"payload":{"type":"u","data":[44]}}""")
        assertFalse(44L in bus.closed)
        // anyone else is still closed
        bus.take(Note("Signal", "Dee", "yo", ":1.5", 5, exe = "/opt/Signal/signal-desktop", category = "im.received"))
        bus.line("""{"type":"method_return","destination":":1.5","reply_cookie":5,"payload":{"type":"u","data":[45]}}""")
        assertTrue(45L in bus.closed)
    }

    private class Wire1 : Wire {
        val written = ArrayList<String>(); lateinit var hear: (String) -> Unit
        override fun start(onLine: (String) -> Unit) { hear = onLine }
        override fun write(line: String) { written += line }
        override fun stop() {}
    }

    @Test fun notificationsSettingIsOneOnPhoneAndComputer() {
        val store = Store(tmp.newFolder("eumessages")); val bus = Bus(store); val wire = Wire1()
        store.setPref("link.addr", "AA:BB"); store.setPref("link.name", "Phone")
        val link = Link(store, bus, eusync = { null }, recheckMs = 0) { wire }.also { it.start() }
        val sig = Sources.SIGNAL
        wire.hear("""{"t":"hello","v":1,"epoch":"e1","name":"Pixel"}""")
        val t = System.currentTimeMillis() - 60_000
        wire.hear("""{"t":"msg","id":1,"pkg":"$sig","key":"sig-ada","title":"Ada","group":false,"addr":"","sender":"Ada","text":"hi","time":$t,"out":false}""")
        wire.hear("""{"t":"msg","id":2,"pkg":"$sig","key":"sig-bo","title":"Bo","group":false,"addr":"","sender":"Bo","text":"hey","time":$t,"out":false}""")
        // set always through on the phone: here too
        wire.hear("""{"t":"state","convs":[],"label":{"$sig":"Signal"},"notify":[{"pkg":"$sig","key":"sig-ada","n":2}]}""")
        val ada = store.convByKey(sig, "sig-ada")!!
        assertEquals(2, ada.notify)
        // set here: the phone is told
        store.setNotify(store.convByKey(sig, "sig-bo")!!.id, 1)
        val told = JSONObject(wire.written.last())
        assertEquals("notify", told.getString("t")); assertEquals("sig-bo", told.getString("key")); assertEquals(1, told.getInt("n"))
        wire.hear("""{"t":"state","convs":[],"label":{},"notify":[{"pkg":"$sig","key":"sig-ada","n":2},{"pkg":"$sig","key":"sig-bo","n":1}]}""")
        assertEquals(1, store.convByKey(sig, "sig-bo")!!.notify)
        // back to as usual on the phone: here too
        wire.hear("""{"t":"state","convs":[],"label":{},"notify":[{"pkg":"$sig","key":"sig-bo","n":1}]}""")
        assertEquals(0, store.convByKey(sig, "sig-ada")!!.notify)
        // out of reach: a change here waits, is not undone by an old word, and goes first at the next hello
        wire.hear("#down")
        store.setNotify(ada.id, 2)
        wire.written.clear()
        wire.hear("""{"t":"hello","v":1,"epoch":"e1","name":"Pixel"}""")
        assertEquals(listOf("notify", "since"), wire.written.map { JSONObject(it).getString("t") })
        wire.hear("""{"t":"state","convs":[],"label":{},"notify":[{"pkg":"$sig","key":"sig-ada","n":2},{"pkg":"$sig","key":"sig-bo","n":1}]}""")
        assertEquals(2, store.convByKey(sig, "sig-ada")!!.notify)
        assertEquals("", store.pref("link.notify.out"))
        // a phone too old to tell notify changes nothing
        wire.hear("""{"t":"state","convs":[],"label":{}}""")
        assertEquals(2, store.convByKey(sig, "sig-ada")!!.notify)
    }

    /** A desktop's do-not-disturb, in memory (never the person's real one). */
    private class FakeDnd(var on: Boolean? = true) : DeskDnd {
        var sets = 0
        override fun banners() = on
        override fun setBanners(on: Boolean): Boolean { sets++; this.on = on; return true }
    }

    @Test fun onlyInTheBellHoldsDoNotDisturbAndPutsItBack() {
        val home = tmp.newFolder("dnd")
        val marker = File(home, "held")
        val desk = FakeDnd(true)
        val hold = DndHold(File(home, "dnd.json"), desk, marker)
        val b = DeskBellKeeper(tmp.newFolder("bellhome"), post = { _, _ -> }, contextFile = { File(tmp.root, "none.json") }, dnd = hold)
        b.start()
        assertEquals(true, desk.on); assertEquals(0, desk.sets)
        // always only in the bell: banners off, held, the family told
        b.setSettings(NotifBell.Settings(always = true))
        assertEquals(false, desk.on); assertTrue(hold.held()); assertTrue(marker.exists()); assertTrue(b.quietHeld())
        // a room asking as well changes nothing more
        b.follow(FamilyContext("room1", "Work", inSession = true, rulesOn = true, since = 2_000L, rules = HouseRules(onlyInBell = true)))
        assertEquals(1, desk.sets)
        b.follow(FamilyContext.NONE)
        assertEquals(false, desk.on)
        // off: put back as it was
        b.setSettings(NotifBell.Settings())
        assertEquals(true, desk.on); assertFalse(hold.held()); assertFalse(marker.exists())
    }

    @Test fun doNotDisturbIsNeverLeftChanged() {
        val home = tmp.newFolder("dnd")
        val file = File(home, "dnd.json")
        // the person had it on already: never ours, never touched
        val already = FakeDnd(false)
        DndHold(file, already, null).hold(true)
        assertEquals(0, already.sets); assertFalse(file.exists())
        // a run turns it on, then crashes (nothing put back); the next start puts it back
        val desk = FakeDnd(true)
        DndHold(file, desk, null).hold(true)
        assertEquals(false, desk.on); assertTrue(file.exists())
        DndHold(file, desk, null).recover()
        assertEquals(true, desk.on); assertFalse(file.exists())
        // the person turned banners back on while it held: theirs, left as it is
        DndHold(file, desk, null).also { it.hold(true) }
        desk.on = true
        val sets = desk.sets
        DndHold(file, desk, null).hold(false)
        assertEquals(sets, desk.sets); assertFalse(file.exists())
        // a desktop we can't reach: nothing changes, nothing written
        DndHold(file, null, null).hold(true)
        assertFalse(file.exists())
        val unknown = FakeDnd(null)
        DndHold(file, unknown, null).hold(true)
        assertEquals(0, unknown.sets)
        // only GNOME is switched; elsewhere nothing is even asked
        assertEquals(null, DeskDnd.detect(mapOf("XDG_CURRENT_DESKTOP" to "KDE")))
        val asked = ArrayList<List<String>>()
        val gnome = GnomeDnd { asked += it; if (it[0] == "get") "true\n" else "" }
        assertEquals(true, gnome.banners())
        assertEquals(listOf("get", GnomeDnd.SCHEMA, GnomeDnd.KEY), asked.first())
    }
}

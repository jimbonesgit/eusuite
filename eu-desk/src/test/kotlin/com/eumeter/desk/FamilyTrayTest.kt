package com.eumeter.desk

import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.Introspectable
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The family tray against a REAL bus: a private dbus-daemon started for the
 * test (never the session's), a stand-in watcher on it, and the calls the
 * desktop's tray host makes (GetAll, Introspect, GetLayout, Event, Activate).
 * Skipped where there is no dbus-daemon.
 */
class FamilyTrayTest {
    private var daemon: Process? = null
    private val opened = ArrayList<AutoCloseable>()

    private fun bus(): String {
        val p = runCatching { ProcessBuilder("dbus-daemon", "--session", "--print-address", "--nofork").redirectError(ProcessBuilder.Redirect.DISCARD).start() }.getOrNull()
        assumeTrue("no dbus-daemon here", p != null)
        daemon = p
        return p!!.inputStream.bufferedReader().readLine().trim()
    }

    @After fun end() {
        opened.reversed().forEach { runCatching { it.close() } }
        daemon?.destroy(); daemon?.waitFor(5, TimeUnit.SECONDS); daemon?.destroyForcibly()
    }

    private fun connect(addr: String): DBusConnection = DBusConnectionBuilder.forAddress(addr).withShared(false).build().also { opened += it }

    /** A watcher as GNOME's extension is one: owns the name, keeps what is registered. */
    private class FakeWatcher : Watcher, Properties {
        val got = CopyOnWriteArrayList<String>()
        override fun getObjectPath() = FamilyTray.WATCHER_PATH
        override fun RegisterStatusNotifierItem(service: String) { got += service }
        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(iface: String, name: String): A = when (name) {
            "RegisteredStatusNotifierItems" -> Variant(got.toList(), "as")
            else -> Variant(true)
        } as A
        override fun <A : Any?> Set(iface: String, name: String, value: A) = Unit
        override fun GetAll(iface: String): Map<String, Variant<*>> = mapOf("RegisteredStatusNotifierItems" to Variant(got.toList(), "as"))
    }

    private fun watcherOn(addr: String): FakeWatcher {
        val c = connect(addr)
        val w = FakeWatcher()
        c.exportObject(FamilyTray.WATCHER_PATH, w)
        c.requestBusName(FamilyTray.WATCHER)
        return w
    }

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!cond()) { assertTrue("timed out: $what", System.currentTimeMillis() < until); Thread.sleep(20) }
    }

    @Test fun registersAtOnceAndAnswersWhatTheHostAsks() {
        val addr = bus()
        val w = watcherOn(addr)
        val activated = CountDownLatch(1)
        val clicked = CountDownLatch(1)
        val states = CopyOnWriteArrayList<FamilyTray.State>()
        val t0 = System.currentTimeMillis()
        val tray = FamilyTray("euweather", "euweather", onActivate = { x, y -> if (x == 100 && y == 5) activated.countDown() }, onState = { states += it }, address = addr)
        opened += tray
        assertEquals(FamilyTray.State.STARTING, tray.state)
        tray.start()
        waitFor("up") { tray.state == FamilyTray.State.UP }
        assertTrue("registered within seconds, not a minute", System.currentTimeMillis() - t0 < 5_000)
        assertEquals(listOf(FamilyTray.State.UP), states.toList())
        assertEquals(1, w.got.size)
        val name = w.got.single()

        val img = BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB).apply { for (y in 10..50) for (x in 10..50) setRGB(x, y, 0xFFFC8C34.toInt()) }
        tray.setIcon(TrayMark.pixmaps(img, white = true))
        tray.setLabel("12°", "-00°")
        tray.setMenu(listOf(FamilyTray.Item.Line("Leipzig · 12°"), FamilyTray.Item.Separator, FamilyTray.Item.Action("Open euweather") { clicked.countDown() }))

        val c = connect(addr)
        val props = c.getRemoteObject(name, FamilyTray.ITEM_PATH, Properties::class.java)
        val all = props.GetAll(FamilyTray.SNI)
        assertEquals("euweather", all["Id"]?.value)
        assertEquals(false, all["ItemIsMenu"]?.value)
        assertEquals("12°", all["XAyatanaLabel"]?.value)
        assertEquals(TrayMark.SIZES.size, (all["IconPixmap"]?.value as List<*>).size)
        val xml = c.getRemoteObject(name, FamilyTray.ITEM_PATH, Introspectable::class.java).Introspect()
        assertTrue("Activate offered (GNOME looks for it)", xml.contains("\"Activate\""))

        val menu = c.getRemoteObject(name, FamilyTray.MENU_PATH, DbusMenu::class.java)
        val layout = menu.GetLayout(0, -1, emptyList())
        assertEquals(3, layout.b.children.size)
        menu.Event(3, "clicked", Variant(0), UInt32(0))
        assertTrue(clicked.await(5, TimeUnit.SECONDS))
        c.getRemoteObject(name, FamilyTray.ITEM_PATH, SniActivatable::class.java).Activate(100, 5)
        assertTrue(activated.await(5, TimeUnit.SECONDS))
    }

    @Test fun menuOnlyItemOffersNoActivate() {
        val addr = bus()
        val w = watcherOn(addr)
        val tray = FamilyTray("eusync", "eusync", address = addr).start().also { opened += it }
        waitFor("up") { tray.state == FamilyTray.State.UP }
        val c = connect(addr)
        val xml = c.getRemoteObject(w.got.single(), FamilyTray.ITEM_PATH, Introspectable::class.java).Introspect()
        assertFalse(xml.contains("\"Activate\""))
        assertEquals(true, c.getRemoteObject(w.got.single(), FamilyTray.ITEM_PATH, Properties::class.java).GetAll(FamilyTray.SNI)["ItemIsMenu"]?.value)
    }

    @Test fun noWatcherIsNoTrayAndAWatcherComingLaterTakesIt() {
        val addr = bus()
        val tray = FamilyTray("euweather", "euweather", address = addr).start().also { opened += it }
        waitFor("no tray") { tray.state == FamilyTray.State.NO_TRAY }
        val w = watcherOn(addr)
        waitFor("up once a watcher came") { tray.state == FamilyTray.State.UP }
        assertEquals(1, w.got.size)
    }

    @Test fun theMarkIsBitoneAtEverySize() {
        // the family's dark tile with an orange disc and a dark knockout ring inside: soft edges everywhere
        val img = BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = java.awt.Color(13, 10, 8); g.fillRoundRect(0, 0, 512, 512, 120, 120)
        g.color = java.awt.Color(252, 140, 52); g.fillOval(100, 140, 300, 300)
        g.color = java.awt.Color(13, 10, 8); g.fillOval(220, 260, 60, 60)
        g.dispose()
        for (white in listOf(true, false)) for (s in TrayMark.SIZES) {
            val b = TrayMark.bitone(img, s, white)
            val seen = HashSet<Int>()
            for (y in 0 until s) for (x in 0 until s) seen += b.getRGB(x, y)
            val tone = if (white) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
            assertTrue("only tone and transparent at $s: $seen", seen.all { it == tone || it == 0 })
            assertTrue(tone in seen); assertTrue(0 in seen)
        }
        // trimmed: the disc fills the square, the tile is gone
        val box = TrayMark.box(img)
        assertNotNull(box)
        assertEquals(300, box!![2], 2f)
        val big = TrayMark.bitone(img, 64, true)
        assertEquals(0xFFFFFFFF.toInt(), big.getRGB(32, 2))
        assertEquals(0, big.getRGB(1, 1))
        assertEquals("the knockout stays open", 0, big.getRGB(32, 32))
    }

    private fun assertEquals(expected: Int, actual: Int, tol: Float) = assertTrue("$actual ≈ $expected", kotlin.math.abs(expected - actual) <= tol)

    @Test fun panelToneAndHeldEntries() {
        assertFalse(PanelTone.light(mapOf("XDG_CURRENT_DESKTOP" to "ubuntu:GNOME")))
        assertTrue(PanelTone.light(mapOf("EU_TRAY_TONE" to "light")))
        assertTrue(PanelTone.kdeLight(listOf("[Colors:View]", "BackgroundNormal=20,20,20", "[Colors:Window]", "BackgroundNormal=239,240,241")))
        assertFalse(PanelTone.kdeLight(listOf("[Colors:Window]", "BackgroundNormal=32,35,38")))
        assertTrue(FamilyTray.held(":1.78@/StatusNotifierItem", "org.kde.StatusNotifierItem-1-1", ":1.78"))
        assertFalse(FamilyTray.held(":1.781@/StatusNotifierItem", "org.kde.StatusNotifierItem-1-1", ":1.78"))
        assertTrue(FamilyTray.held("org.kde.StatusNotifierItem-1-1", "org.kde.StatusNotifierItem-1-1", ":1.9"))
    }
}

package com.eumeter.desk

import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Never out of sight (docs/FAMILY_UI.md §22): closing hides only while the icon is in the tray; with no tray the
 * window comes back; Open and Quit are in the menu. Against a private dbus-daemon and a stand-in watcher, never the
 * session's. The bus tests are skipped where there is no dbus-daemon.
 */
class StayTrayTest {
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

    private class FakeWatcher : Watcher, Properties {
        val got = CopyOnWriteArrayList<String>()
        override fun getObjectPath() = FamilyTray.WATCHER_PATH
        override fun RegisterStatusNotifierItem(service: String) { got += service }
        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(iface: String, name: String): A = Variant(got.toList(), "as") as A
        override fun <A : Any?> Set(iface: String, name: String, value: A) = Unit
        override fun GetAll(iface: String): Map<String, Variant<*>> = mapOf("RegisteredStatusNotifierItems" to Variant(got.toList(), "as"))
    }

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!cond()) { assertTrue("timed out: $what", System.currentTimeMillis() < until); Thread.sleep(20) }
    }

    private fun mark() = BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB).also { g -> for (y in 20 until 44) for (x in 20 until 44) g.setRGB(x, y, 0xFFFFA040.toInt()) }

    @Test fun theWaitCountsOnlyUnlockedTimeOutOfSight() {
        val g = TrayGone(firstMs = 3_000, goneMs = 2_000, stepMs = 1_000)
        // a start at login: the longer wait, once
        assertFalse(g.step(hidden = true, up = false) { false })
        assertFalse(g.step(hidden = true, up = false) { false })
        assertTrue(g.step(hidden = true, up = false) { false })
        // after that the ordinary one
        assertFalse(g.step(hidden = true, up = false) { false })
        assertTrue(g.step(hidden = true, up = false) { false })
        // the screen locked: GNOME's tray is away, and that is not the tray going
        assertFalse(g.step(hidden = true, up = false) { false })
        assertFalse(g.step(hidden = true, up = false) { true })
        assertFalse(g.step(hidden = true, up = false) { false })
        assertTrue(g.step(hidden = true, up = false) { false })
        // in the tray, or with a window: nothing to bring back, and the count starts over
        assertFalse(g.step(hidden = true, up = false) { false })
        assertFalse(g.step(hidden = true, up = true) { false })
        assertFalse(g.step(hidden = false, up = false) { false })
        assertFalse(g.step(hidden = true, up = false) { false })
        assertTrue(g.step(hidden = true, up = false) { false })
    }

    @Test fun offMeansClosingQuits() {
        val t = StayTray("eutest", ::mark, onOpen = {}, onQuit = {}, hidden = { false }, locked = { false }, address = "unix:path=/nonexistent/eu-test-bus")
        opened += t
        assertNull(t.state); assertFalse(t.closeHides)
    }

    @Test fun noTrayMeansClosingQuitsAndAHiddenProgramGetsItsWindowBack() {
        val addr = bus()   // a bus with no watcher on it: a desktop without a tray
        val hidden = java.util.concurrent.atomic.AtomicBoolean(true)
        val shown = AtomicInteger()
        val t = StayTray("eutest", ::mark, onOpen = { shown.incrementAndGet(); hidden.set(false) }, onQuit = {}, hidden = { hidden.get() }, locked = { false },
            address = addr, goneMs = 300, lookMs = 100)
        opened += t
        t.set(true)
        waitFor("no tray seen") { t.state == FamilyTray.State.NO_TRAY }
        assertFalse(t.closeHides)
        waitFor("the window came back") { shown.get() == 1 }
        // and only once: it is in sight now
        Thread.sleep(600); assertEquals(1, shown.get())
    }

    @Test fun inTheTrayClosingHidesAndTheMenuOpensAndQuits() {
        val addr = bus()
        val wc = connect(addr); val w = FakeWatcher()
        wc.exportObject(FamilyTray.WATCHER_PATH, w); wc.requestBusName(FamilyTray.WATCHER)
        val opens = AtomicInteger(); val quits = AtomicInteger()
        val t = StayTray("eutest", ::mark, onOpen = { opens.incrementAndGet() }, onQuit = { quits.incrementAndGet() }, hidden = { true }, locked = { false },
            address = addr, goneMs = 300, lookMs = 100)
        opened += t
        t.set(true)
        waitFor("in the tray") { t.up && w.got.size == 1 }
        assertTrue(t.closeHides)
        // hidden with the icon up: the window is NOT brought back
        Thread.sleep(700); assertEquals(0, opens.get())
        // the menu the desktop draws: Open and Quit, by their own words
        val c = connect(addr)
        val menu = c.getRemoteObject(w.got[0], FamilyTray.MENU_PATH, DbusMenu::class.java)
        assertEquals(2, menu.GetLayout(0, -1, emptyList()).b.children.size)
        assertEquals("Open eutest", menu.GetProperty(1, "label").value)
        assertEquals("Quit eutest", menu.GetProperty(2, "label").value)
        menu.Event(1, "clicked", Variant(0), UInt32(0))
        waitFor("Open ran") { opens.get() == 1 }
        menu.Event(2, "clicked", Variant(0), UInt32(0))
        waitFor("Quit ran") { quits.get() == 1 }
        // switched off: the icon leaves, and closing quits again
        t.set(false)
        assertNull(t.state); assertFalse(t.closeHides)
        waitFor("a hidden program with the icon off gets its window back") { opens.get() == 2 }
    }
}

package com.eumeter.desk

import java.awt.Rectangle
import java.awt.datatransfer.DataFlavor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** The small bus client against a bus of its own, the follower's arithmetic, and what a drag carries. */
class BusLineTest {
    @Test fun `asks a real bus of its own and is refused by nobody there`() {
        val daemon = File("/usr/bin/dbus-daemon")
        assumeTrue(daemon.canExecute())
        val dir = java.nio.file.Files.createTempDirectory("eub").toFile()
        val sock = File(dir, "b")
        val p = ProcessBuilder(daemon.path, "--session", "--nofork", "--nopidfile", "--address=unix:path=${sock.path}").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        try {
            repeat(50) { if (!sock.exists()) Thread.sleep(50) }
            val line = BusLine(sock)
            // a string in, a string out: the bus's own answer to "who has this name"
            assertTrue(line.ask("org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus", "GetNameOwner", "org.freedesktop.DBus") == "org.freedesktop.DBus")
            assertNull("nobody has the name, and nothing is started", line.ask(EuShell.NAME, EuShell.PATH, EuShell.NAME, "Say", "{}"))
            assertEquals("org.freedesktop.DBus", line.ask("org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus", "GetNameOwner", "org.freedesktop.DBus"))
            // a yes or no, and a number, from a method that takes nothing or answers text
            assertNull("a method that does not exist", line.number("org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus", "GetIdletime"))
            assertNull("nobody there", line.number("org.gnome.Mutter.IdleMonitor", "/org/gnome/Mutter/IdleMonitor/Core", "org.gnome.Mutter.IdleMonitor", "GetIdletime"))
            assertNull("text is no number", line.number("org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus", "GetId"))
            line.close()
        } finally { p.destroy() }
    }

    @Test fun `no bus is no answer`() = assertNull(BusLine(File("/nowhere/bus")).ask("a.b", "/a", "a.b", "C", ""))

    @Test fun `the page is the host's inside, less its sides`() {
        val p = TabWire.Place(1, left = 200, top = 40, right = 0, bottom = 10, shown = true)
        assertEquals(Rectangle(500, 180, 1600, 1100), WindowFollow.over(Rectangle(100, 100, 2000, 1200), p, 2.0))
        assertEquals(1, WindowFollow.over(Rectangle(0, 0, 100, 100), p, 2.0).width)
    }

    @Test fun `a drag carries one kind and no text`() {
        val t = TabDragKind(TabWire.Drag("euview", "tab-1", TabWire.key()))
        assertEquals(1, t.transferDataFlavors.size)
        assertFalse(t.isDataFlavorSupported(DataFlavor.stringFlavor))
        assertTrue(TabDragKind.carried(t))
        assertEquals("tab-1", TabDragKind.read(t)!!.tab)
        assertNull(TabDragKind.read(java.awt.datatransfer.StringSelection("eu://euview/file/x")))
    }
}

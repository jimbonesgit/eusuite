package com.eumeter.eufiles.desktop

import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * eufiles in GNOME Files' place, against a PRIVATE dbus-daemon started for the test (never the session's bus), with
 * xdg-mime and nautilus stood in for (never the computer's defaults). Skipped where there is no dbus-daemon.
 */
class SystemFilesTest {
    private var daemon: Process? = null
    private val opened = ArrayList<AutoCloseable>()
    private val tmp: File = Files.createTempDirectory("eufiles-role").toFile()

    private fun bus(): String {
        val p = runCatching { ProcessBuilder("dbus-daemon", "--session", "--print-address", "--nofork").redirectError(ProcessBuilder.Redirect.DISCARD).start() }.getOrNull()
        assumeTrue("no dbus-daemon here", p != null)
        daemon = p
        return p!!.inputStream.bufferedReader().readLine().trim()
    }

    @After fun end() {
        opened.reversed().forEach { runCatching { it.close() } }
        daemon?.destroy(); daemon?.waitFor(5, TimeUnit.SECONDS); daemon?.destroyForcibly()
        tmp.deleteRecursively()
    }

    private fun connect(addr: String): DBusConnection = DBusConnectionBuilder.forAddress(addr).withShared(false).build().also { opened += it }

    /** The computer's commands as a test sees them: what was run, and a default for folders that changes. */
    private class Commands {
        val ran = CopyOnWriteArrayList<List<String>>()
        var folders = "org.gnome.Nautilus.desktop"
        var onQuit: () -> Unit = {}
        fun run(c: List<String>): String? {
            ran += c
            return when {
                c.take(3) == listOf("xdg-mime", "query", "default") -> folders + "\n"
                c.take(2) == listOf("xdg-mime", "default") -> { folders = c[2]; "" }
                c == listOf("nautilus", "--quit") -> { onQuit(); "" }
                else -> null
            }
        }
    }

    private fun role(addr: String, cmds: Commands) =
        SystemFiles(File(tmp, "config"), File(tmp, "data"), addr, launcher = { "/opt/eufiles/bin/eufiles" }, run = cmds::run).also { opened += AutoCloseable { it.release() } }

    @Test fun offUntilTurnedOnAndBackAsItWasWhenTurnedOff() {
        val addr = bus()
        val cmds = Commands()
        val r = role(addr, cmds)
        assertFalse(r.on)
        assertFalse(r.serviceFile.exists())

        val said = r.turn(true)
        assertTrue(said, said.contains("now open in eufiles"))
        assertTrue(r.on)
        assertEquals("eufiles.desktop", cmds.folders)
        assertEquals("[D-BUS Service]\nName=org.freedesktop.FileManager1\nExec=/opt/eufiles/bin/eufiles --file-manager1\n", r.serviceFile.readText())
        assertTrue(r.owner())

        // turned on twice: the default before eufiles is still GNOME's Files, never eufiles itself
        r.turn(true)
        val off = r.turn(false)
        assertFalse(r.on)
        assertFalse(r.serviceFile.exists())
        assertFalse(r.owner())
        assertEquals("org.gnome.Nautilus.desktop", cmds.folders)
        assertTrue(off, off.contains("GNOME's Files again"))
    }

    @Test fun showInFolderOpensTheFolderWithTheFilePicked() {
        val addr = bus()
        val r = role(addr, Commands())
        val asks = LinkedBlockingQueue<SystemFiles.Ask>()
        r.onAsk = { asks += it }
        r.turn(true)
        val fm = connect(addr).getRemoteObject(SystemFiles.NAME, SystemFiles.PATH, FileManager1::class.java)

        fm.ShowItems(listOf("file:///home/someone/Downloads/a%20b.pdf"), "")
        val a = asks.poll(5, TimeUnit.SECONDS)!!
        assertEquals(listOf(File("/home/someone/Downloads")), a.folders)
        assertEquals(File("/home/someone/Downloads/a b.pdf"), a.pick)

        fm.ShowFolders(listOf("file:///home/someone/Music", "https://example.org/not-a-folder"), "")
        val b = asks.poll(5, TimeUnit.SECONDS)!!
        assertEquals(listOf(File("/home/someone/Music")), b.folders)
        assertEquals(null, b.pick)

        fm.ShowItemProperties(listOf("file:///etc/hosts"), "")
        assertEquals(File("/etc/hosts"), asks.poll(5, TimeUnit.SECONDS)!!.pick)
    }

    @Test fun gnomeFilesHoldingTheNameIsAskedToCloseOnceAndEufilesTakesOver() {
        val addr = bus()
        val cmds = Commands()
        // GNOME's Files as it is: holds the name and does not give it up when asked for it
        val gnome = connect(addr)
        gnome.requestBusName(SystemFiles.NAME)
        cmds.onQuit = { gnome.close() }
        val r = role(addr, cmds)
        val said = r.turn(true)
        assertTrue(cmds.ran.contains(listOf("nautilus", "--quit")))
        assertTrue(said, said.contains("GNOME's Files was closed"))
        assertTrue(r.owner())
    }

    @Test fun startedAgainWhenOnItAnswersAtOnce() {
        val addr = bus()
        val cmds = Commands()
        role(addr, cmds).turn(true)
        // a later start of the program (the first copy gone)
        opened.reversed().forEach { runCatching { it.close() } }; opened.clear()
        val again = role(addr, cmds)
        assertTrue(again.on)
        again.startIfOn()
        val until = System.currentTimeMillis() + 5_000
        while (!again.owner() && System.currentTimeMillis() < until) Thread.sleep(20)
        assertTrue(again.owner())
    }

    @Test fun notInstalledSaysSoAndChangesNothing() {
        val addr = bus()
        val cmds = Commands()
        val r = SystemFiles(File(tmp, "config"), File(tmp, "data"), addr, launcher = { null }, run = cmds::run)
        val said = r.turn(true)
        assertTrue(said, said.contains("isn't installed"))
        assertFalse(r.on)
        assertTrue(cmds.ran.isEmpty())
    }
}

package com.eumeter.eusync.desktop

import androidx.compose.ui.ImageComposeScene
import com.eumeter.desk.FamilyTray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * THE SCREEN LOCKED AND UNLOCKED: NOTHING COMES FORWARD (Jim, 2026-12-26: "eusync also seems to bringing itself up to
 * front on every unlock recently"). GNOME takes its tray away at the lock and gives it back at the unlock. The real
 * [DeskTray] on a bus of the test's own, where the watcher goes and comes as GNOME's does; "locked" is the test's
 * word. [DeskTray]'s "this desktop has no tray" is what brings the window up. Skipped where there is no dbus-daemon.
 */
class TrayAtTheLockTest {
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

    @Volatile private var locked = false
    /** What [DeskTray] said, in order: true = no tray here, the window must come. */
    private val said = CopyOnWriteArrayList<Boolean>()

    private fun start(addr: String): ImageComposeScene = ImageComposeScene(10, 10) {
        DeskTray(
            face = { TrayFace("tray-idle.png", "record carried") }, patience = 1_000,
            onQuickSync = {}, onFullCheck = {}, onToggleWindow = {}, onQuit = {}, onSendClipboard = {}, onSendFile = {},
            onNoTray = { said += it }, goneMs = 1_000, lookMs = 100, locked = { locked }, address = addr,
        )
    }.also { s -> opened += AutoCloseable { s.close() } }

    /** Draws for [ms], or until [done]. */
    private fun run(s: ImageComposeScene, ms: Long, done: () -> Boolean = { false }): Boolean {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) { if (done()) return true; s.render(System.nanoTime()); Thread.sleep(20) }
        return done()
    }

    @Test fun `the tray away while the screen is locked is not a tray that went`() {
        val addr = bus()
        var gnome = HostLikeUbuntu(addr)
        val s = start(addr)
        assertTrue("in the tray", run(s, 15_000) { said.lastOrNull() == false })
        repeat(3) {
            locked = true; gnome.close()
            run(s, 3_000)                                       // locked for three times what a tray that went is given
            gnome = HostLikeUbuntu(addr)
            // the desktop's tray comes back a moment after the screen is open, as GNOME's does
            locked = false
            run(s, 1_500)
        }
        opened += gnome
        assertEquals("the window was asked for at an unlock", emptyList<Boolean>(), said.filter { it })
    }

    @Test fun `unlocked, a tray that went is said, and said to be back when it is`() {
        val addr = bus()
        val gnome = HostLikeUbuntu(addr)
        val s = start(addr)
        assertTrue("in the tray", run(s, 15_000) { said.lastOrNull() == false })
        gnome.close()
        assertTrue("no icon can be seen: said", run(s, 15_000) { said.lastOrNull() == true })
        opened += HostLikeUbuntu(addr)
        assertTrue("and taken back", run(s, 15_000) { said.lastOrNull() == false })
    }
}

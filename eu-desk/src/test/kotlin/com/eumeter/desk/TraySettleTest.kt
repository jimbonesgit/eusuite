package com.eumeter.desk

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.util.concurrent.TimeUnit

/**
 * THE LAST STATE ALWAYS WINS, in a tray that listens as Ubuntu's does ([HostLikeUbuntu]): a change told while the
 * tray is still asking about the one before is only noted there, and used to stay unseen until the next change
 * (Jim, 2026-12-24: eusync's icon "frozen incomplete while saying sync carried"). On a private bus; skipped where
 * there is no dbus-daemon.
 */
class TraySettleTest {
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

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!cond()) { assertTrue("timed out: $what", System.currentTimeMillis() < until); Thread.sleep(10) }
    }

    /** A made-up picture: a square of [side] points, so each differs from the others. */
    private fun picture(side: Int): List<Pixmap> =
        TrayMark.pixmaps(BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB).apply { for (y in 0 until side) for (x in 0 until side) setRGB(x, y, 0xFFFFFFFF.toInt()) }, white = true, trim = false)

    private val frame = picture(20)
    private val whole = picture(60)

    /** A frame, and the finished picture and its words told while the tray is still asking about the frame. */
    private fun burst(settle: List<Long>): HostLikeUbuntu {
        val addr = bus()
        val host = HostLikeUbuntu(addr).also { opened += it }
        val tray = FamilyTray("eusync", "eusync", address = addr, settle = settle).also { opened += it }
        tray.setIcon(whole); tray.setTooltip("idle")
        tray.start()
        waitFor("in the tray, shown whole") { tray.state == FamilyTray.State.UP && host.quiet && host.shows(whole) && host.tooltip == "idle" }
        // (past any telling-again of the start, so the burst is all that is under way)
        Thread.sleep((settle.maxOrNull() ?: 0) + 200); waitFor("at rest") { host.quiet }
        val before = host.asks.get()
        tray.setTooltip("carrying"); tray.setIcon(frame)
        waitFor("the tray asks about the frame") { host.asks.get() > before }
        tray.setIcon(whole); tray.setTooltip("record carried")
        return host
    }

    @Test fun `after a burst the tray shows the last picture and the last words`() {
        val host = burst(settle = listOf(400, 1_200))
        waitFor("the finished picture under the finished words") { host.shows(whole) && host.tooltip == "record carried" }
        // and it stays so
        Thread.sleep(1_500)
        assertTrue(host.shows(whole)); assertEquals("record carried", host.tooltip)
    }

    @Test fun `as every program has it, the same`() {
        val host = burst(settle = FamilyTray.SETTLE)
        waitFor("the finished picture under the finished words") { host.shows(whole) && host.tooltip == "record carried" }
    }

    /** What this is for: told once only, such a tray is left on the frame, under words of the moment before. */
    @Test fun `told once only, the frame stays up`() {
        val host = burst(settle = emptyList())
        Thread.sleep(2_000)   // (long past anything the tray was asking)
        assertTrue("the frame is still up", host.shows(frame))
        assertEquals("carrying", host.tooltip)
    }
}

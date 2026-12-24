package com.eumeter.eusync.desktop

import com.eumeter.desk.FamilyTray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * WHEN A SYNC ENDS THE TRAY SHOWS HOW IT ENDED, picture and words alike (Jim, 2026-12-24: "eusyncs tray icon now has
 * frozen incomplete while saying sync carried, seen twice now").
 *
 * A run as the program has it: SyncManager's own begin and end, the faces made from its state ([trayFace]), handed
 * down the tray's one lane ([TrayLane]) to the family's tray icon on a bus of the test's own, where a tray that
 * listens as Ubuntu's does ([HostLikeUbuntu]) says what it SHOWS. The run's last beats come while that tray is still
 * asking about the one before, which is when the end used to go unseen. Skipped where there is no dbus-daemon.
 */
class TrayLandsTest {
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
        val until = System.currentTimeMillis() + 15_000
        while (!cond()) { assertTrue("timed out: $what", System.currentTimeMillis() < until); Thread.sleep(10) }
    }

    private var menuSays = ""
    private var lastFrame = ""
    private val rest = (FamilyTray.SETTLE.maxOrNull() ?: 0L) + 500

    /** One run that ends as [outcome], its end told while the tray is still asking about the last frame: the tray that listened. */
    private fun run(outcome: Outcome, settle: List<Long> = FamilyTray.SETTLE): HostLikeUbuntu {
        val addr = bus()
        val host = HostLikeUbuntu(addr).also { opened += it }
        val tray = FamilyTray("eusync", "eusync", address = addr, settle = settle).also { opened += it }
        val lane = TrayLane(tray) { f -> menuSays = f.statusLine; trayMenu(f.statusLine, f.nearby, {}, {}, {}, {}, {}, {}) }
        val manager = SyncManager(reachable = { true })
        var frame = 1
        fun show() = lane.show(trayFace(manager.kind.value, manager.status.value, frame))

        show(); tray.start()
        waitFor("in the tray, at rest") { tray.state == FamilyTray.State.UP && host.quiet && host.shows(TrayPictures.of("tray-idle.png")!!) }
        Thread.sleep(rest); waitFor("at rest") { host.quiet }

        // the run: the plane's four frames with a line of progress at each, as fast as they come
        manager.begin("quick sync…"); show()
        for (step in 1..7) {
            frame = frame % 4 + 1
            manager.status.value = "record: step $step of 7"
            show(); Thread.sleep(15)
        }
        // its last frame, and the end while the tray is still asking about that frame
        Thread.sleep(700)   // (the burst is taken, or noted and left: either way the tray is asking nothing now)
        val before = host.asks.get()
        frame = frame % 4 + 1; show()
        lastFrame = trayPicture(TrayKind.SYNCING, frame)
        waitFor("the tray asks about the last frame") { host.asks.get() > before }
        manager.end(outcome); show()
        return host
    }

    private fun lands(outcome: Outcome, picture: String, words: String) {
        val host = run(outcome)
        waitFor("$picture under \"$words\"") { host.shows(TrayPictures.of(picture)!!) && host.tooltip == "eusync: $words" }
        assertEquals("the menu's first line says the same", words, menuSays)
        // and nothing told afterwards takes it back
        Thread.sleep(rest)
        assertTrue("$picture stays up", host.shows(TrayPictures.of(picture)!!))
        assertEquals("eusync: $words", host.tooltip)
    }

    @Test fun `a sync that carried ends on the whole mark under its note`() =
        lands(Outcome("record carried"), "tray-idle.png", "record carried")

    @Test fun `a sync that failed ends on the X under its error`() =
        lands(Outcome("record FAILED: no network", failed = true), "tray-error.png", "Error: record FAILED: no network")

    @Test fun `a sync that found no connection ends at rest under the offline line`() =
        lands(Outcome(OFFLINE_NOTE, offline = true), "tray-idle.png", OFFLINE_NOTE)

    /** What Jim saw, and what the three above are for: told once only, the last frame stays up while the menu says it is done. */
    @Test fun `told once only, the same run is left on a frame under a menu that says carried`() {
        val host = run(Outcome("record carried"), settle = emptyList())
        Thread.sleep(2_000)   // (long past anything the tray was asking)
        assertEquals("record carried", menuSays)
        assertTrue("$lastFrame is still up", host.shows(TrayPictures.of(lastFrame)!!))
    }

    @Test fun `every state has one picture and one line, and only a sync under way moves`() {
        assertEquals(TrayFace("tray-sync-3.png", "record: files"), trayFace(TrayKind.SYNCING, "record: files", 3))
        for (frame in 1..4) {
            assertEquals(TrayFace("tray-idle.png", "record carried"), trayFace(TrayKind.IDLE, "record carried", frame))
            assertEquals(TrayFace("tray-error.png", "Error: no network"), trayFace(TrayKind.ERROR, "no network", frame))
            assertEquals(TrayFace("tray-idle.png", OFFLINE_NOTE), trayFace(TrayKind.OFFLINE, "", frame))
        }
    }
}

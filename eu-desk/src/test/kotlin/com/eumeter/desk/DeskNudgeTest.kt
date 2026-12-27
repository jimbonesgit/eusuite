package com.eumeter.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ServerSocketChannel
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * A family app's nudge to the update helper on the computer (docs/EUINSTALLER.md, "A nudge from the family"). The
 * helper's side is scripts/desktop-updates/test_fetch.sh. The socket here is the test's own, in its own folder.
 */
class DeskNudgeTest {
    @get:Rule val tmp = TemporaryFolder()
    private val h = 60 * 60_000L
    private val now = 1_800_000_000_000L

    /** A stand-in for systemd's socket: counts who connects, and what they send (nothing, it should be). */
    private class Helper(val file: File) : AutoCloseable {
        val came = AtomicInteger(); val bytes = AtomicInteger()
        private val s = ServerSocketChannel.open(StandardProtocolFamily.UNIX).bind(UnixDomainSocketAddress.of(file.toPath()))
        private val t = Thread {
            while (s.isOpen) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                c.use { val b = ByteBuffer.allocate(64); var n: Int; while (c.read(b).also { n = it } > 0) { bytes.addAndGet(n); b.clear() } }
                came.incrementAndGet()
            }
        }.apply { isDaemon = true; start() }
        fun wait(n: Int) { val end = System.nanoTime() + 5_000_000_000; while (came.get() < n && System.nanoTime() < end) Thread.sleep(10) }
        override fun close() { s.close(); file.delete() }
    }

    @Test fun aNudgeIsOneConnectionThatSaysNothing() {
        val dir = tmp.newFolder()
        Helper(File(dir, "n.sock")).use { helper ->
            assertTrue(DeskNudge.nudge(helper.file, File(dir, "state/eu/nudged"), now))
            helper.wait(1)
            assertEquals(1, helper.came.get()); assertEquals(0, helper.bytes.get())
        }
    }

    @Test fun thisPersonsAppsNudgeOnceInSixHoursBetweenThem() {
        val dir = tmp.newFolder(); val mark = File(dir, "nudged")
        Helper(File(dir, "n.sock")).use { helper ->
            assertTrue(DeskNudge.nudge(helper.file, mark, now))
            // twenty more apps start
            repeat(20) { assertFalse(DeskNudge.nudge(helper.file, mark, now + it * 60_000L)) }
            assertFalse(DeskNudge.nudge(helper.file, mark, now + 6 * h - 1))
            assertTrue(DeskNudge.nudge(helper.file, mark, now + 6 * h))
            helper.wait(2); Thread.sleep(100)
            assertEquals(2, helper.came.get())
        }
    }

    @Test fun withoutAHelperNothingHappensAndNothingIsKept() {
        val dir = tmp.newFolder(); val mark = File(dir, "state/eu/nudged")
        assertFalse(DeskNudge.nudge(File(dir, "none.sock"), mark, now))
        assertFalse(mark.exists()); assertFalse(mark.parentFile.exists())
    }

    @Test fun aSocketNobodyAnswersOnIsNoFault() {
        val dir = tmp.newFolder(); val dead = File(dir, "dead.sock")
        Helper(dead).let { it.close(); dead.writeText("") }   // a file of that name, and nobody behind it
        assertFalse(DeskNudge.nudge(dead, File(dir, "nudged"), now))
    }

    @Test fun aTimeAheadOfTheClockHoldsNothingBack() {
        assertTrue(DeskNudge.due(now, 0)); assertFalse(DeskNudge.due(now, now - 1)); assertTrue(DeskNudge.due(now, now - 6 * h))
        assertTrue(DeskNudge.due(now, now + 24 * h))
    }

    @Test fun onlyAnInstalledProgramNudges() {
        assertTrue(DeskNudge.installed("/opt/eumeter/bin/eumeter"))
        assertTrue(DeskNudge.installed("/opt/euruntime/21a/bin/java"))
        // a test's Java, an app run from its source, a program of another name
        assertFalse(DeskNudge.installed("/usr/lib/jvm/java-17-openjdk-amd64/bin/java"))
        assertFalse(DeskNudge.installed("/home/someone/.gradle/jdks/x/bin/java"))
        assertFalse(DeskNudge.installed("/opt/other/bin/other"))
        assertFalse(DeskNudge.installed(null))
        // and this very test is none: whatever it starts never reaches the computer's real helper
        assertFalse(DeskNudge.installed())
    }

    @Test fun theStartDoesNotWaitForIt() {
        val done = CountDownLatch(1)
        val at = System.nanoTime()
        val t = DeskNudge.later(300) { Thread.sleep(200); done.countDown() }
        val took = (System.nanoTime() - at) / 1_000_000
        assertTrue("starting it took $took ms", took < 100)
        assertTrue(t.isDaemon)
        assertFalse("it had not run yet", done.await(100, TimeUnit.MILLISECONDS))
        assertTrue(done.await(5, TimeUnit.SECONDS))
    }

    @Test fun theMarkIsInTheTestsOwnHome() {
        assertTrue(DeskNudge.mark().path.startsWith(System.getProperty("eu.test.home")))
    }
}

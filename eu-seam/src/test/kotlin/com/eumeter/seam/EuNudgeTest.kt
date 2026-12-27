package com.eumeter.seam

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The app's side of a nudge (docs/EUINSTALLER.md, "A nudge from the family"): how often, who, and that the start
 * of an app does not wait for it. euinstaller's side is its own `NudgeTest`.
 */
class EuNudgeTest {
    private val h = 60 * 60_000L
    private val now = 1_800_000_000_000L

    @Test fun anAppNudgesOnceInSixHoursHoweverOftenItStarts() {
        assertTrue(EuNudge.due(now, 0))                       // never yet
        assertFalse(EuNudge.due(now, now - 1))
        assertFalse(EuNudge.due(now, now - 6 * h + 1))
        assertTrue(EuNudge.due(now, now - 6 * h))
        assertTrue(EuNudge.due(now, now - 30 * h))
    }

    @Test fun aTimeAheadOfTheClockHoldsNothingBack() {
        // the clock was set back: the mark says "tomorrow", and would keep the app quiet until then
        assertTrue(EuNudge.due(now, now + 24 * h))
    }

    @Test fun euinstallerDoesNotNudgeItself() {
        assertFalse(EuNudge.mayAsk("com.eumeter.euinstaller"))
        assertTrue(EuNudge.mayAsk("com.eumeter.app"))
        assertTrue(EuNudge.mayAsk("com.eumeter.keys"))
    }

    @Test fun theStartDoesNotWaitForIt() {
        // the work is slow and late; whoever asked for it is on their way at once
        val done = CountDownLatch(1)
        val at = System.nanoTime()
        val t = EuNudge.later(300) { Thread.sleep(200); done.countDown() }
        val took = (System.nanoTime() - at) / 1_000_000
        assertTrue("starting it took $took ms", took < 100)
        assertTrue(t.isDaemon)
        assertFalse("it had not run yet", done.await(100, TimeUnit.MILLISECONDS))
        assertTrue(done.await(5, TimeUnit.SECONDS))
    }

    @Test fun whatTheWorkThrowsReachesNobody() {
        // (on a phone, what a thread lets out ends the whole app)
        val before = Thread.getDefaultUncaughtExceptionHandler()
        val out = java.util.concurrent.atomic.AtomicReference<Throwable?>()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> out.set(e) }
        try {
            val t = EuNudge.later(0) { throw IllegalStateException("no euinstaller") }
            t.join(5_000)
            assertFalse(t.isAlive)
            assertTrue("it let out ${out.get()}", out.get() == null)
        } finally { Thread.setDefaultUncaughtExceptionHandler(before) }
    }
}

package com.eumeter.euclock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StopwatchTest {
    // a phone that booted at wall 1_000_000 (boot 7): mono = wall - 1_000_000
    private fun at(wall: Long, boot: Int = 7, bootWall: Long = 1_000_000) = Mark(wall, wall - bootWall, boot)

    // ── the two clocks ──

    @Test fun sameBootUsesTheMonotonicClock() {
        // the wall clock is set back an hour between the two moments; the watch must not lose it
        val a = Mark(wall = 5_000_000, mono = 4_000_000, boot = 3)
        val b = Mark(wall = 5_000_000 - 3_600_000 + 10_000, mono = 4_010_000, boot = 3)
        assertEquals(10_000, Mark.between(a, b))
    }

    @Test fun acrossARebootUsesTheWallClock() {
        val a = Mark(wall = 5_000_000, mono = 4_000_000, boot = 3)
        val b = Mark(wall = 5_090_000, mono = 20_000, boot = 4)
        assertEquals(90_000, Mark.between(a, b))
    }

    @Test fun neverNegative() {
        val a = Mark(wall = 5_000_000, mono = 4_000_000, boot = 3)
        val b = Mark(wall = 4_000_000, mono = 5_000, boot = 4)   // rebooted AND the clock went back
        assertEquals(0, Mark.between(a, b))
    }

    @Test fun unknownBootCountJudgedByTheClocks() {
        val a = Mark(wall = 5_000_000, mono = 4_000_000, boot = -1)
        // same boot: mono went on, the phone's start agrees (a 2-minute clock nudge is forgiven)
        val same = Mark(wall = 5_000_000 + 60_000 + 120_000, mono = 4_060_000, boot = -1)
        assertTrue(Mark.sameBoot(a, same))
        assertEquals(60_000, Mark.between(a, same))
        // rebooted: mono started again
        val after = Mark(wall = 5_300_000, mono = 30_000, boot = -1)
        assertFalse(Mark.sameBoot(a, after))
        assertEquals(300_000, Mark.between(a, after))
        // rebooted long ago enough that mono is already past a's: the phone's start moved
        val later = Mark(wall = 50_000_000, mono = 4_500_000, boot = -1)
        assertFalse(Mark.sameBoot(a, later))
    }

    // ── running, pausing, laps ──

    @Test fun countsUpFromItsStart() {
        val sw = Stopwatch.start("a", at(2_000_000))
        assertTrue(sw.running)
        assertEquals(0, sw.elapsed(at(2_000_000)))
        assertEquals(65_400, sw.elapsed(at(2_065_400)))
    }

    @Test fun pausedSpansDoNotCount() {
        val sw = Stopwatch.start("a", at(2_000_000))
            .pause(at(2_010_000))          // 10 s on
            .resume(at(2_040_000))         // 30 s paused
            .pause(at(2_045_000))          // 5 s on
        assertTrue(sw.paused)
        assertEquals(15_000, sw.elapsed(at(2_100_000)))
        assertEquals(30_000 + 55_000, sw.pausedMs(at(2_100_000)))
        val back = sw.resume(at(2_100_000))
        assertEquals(17_000, back.elapsed(at(2_102_000)))
    }

    @Test fun lapsWithoutStopping() {
        val sw = Stopwatch.start("a", at(2_000_000))
            .lap(at(2_030_000))
            .pause(at(2_040_000)).resume(at(2_100_000))
            .lap(at(2_115_000))
        val laps = sw.laps()
        assertEquals(2, laps.size)
        assertEquals(Lap(1, at(2_030_000), 30_000, 30_000), laps[0])
        // lap 2: 10 s before the pause + 15 s after it
        assertEquals(Lap(2, at(2_115_000), 55_000, 25_000), laps[1])
        assertTrue(sw.running)
        assertEquals(3 to 5_000L, sw.currentLap(at(2_120_000)))
    }

    @Test fun nonsenseChangesAreNoOps() {
        val sw = Stopwatch.start("a", at(2_000_000)).pause(at(2_001_000))
        assertSame(sw, sw.lap(at(2_002_000)))      // no lap while paused
        assertSame(sw, sw.pause(at(2_002_000)))    // already paused
        val running = Stopwatch.start("b", at(2_000_000))
        assertSame(running, running.resume(at(2_001_000)))
        val ended = running.end(at(2_005_000))
        assertSame(ended, ended.end(at(2_009_000)))
        assertSame(ended, ended.lap(at(2_009_000)))
    }

    @Test fun anEndedWatchKeepsItsTime() {
        val sw = Stopwatch.start("a", at(2_000_000)).end(at(2_012_000))
        assertTrue(sw.ended)
        assertEquals(12_000, sw.elapsed(at(9_000_000)))
    }

    @Test fun endedWhilePausedCountsThePauseAsPaused() {
        val sw = Stopwatch.start("a", at(2_000_000)).pause(at(2_010_000)).end(at(2_050_000))
        assertEquals(10_000, sw.elapsed(at(2_050_000)))
        assertEquals(40_000, sw.pausedMs(at(9_000_000)))
    }

    @Test fun survivesARebootWhileRunning() {
        // started in boot 7; the phone restarts; read in boot 8 with mono near zero
        val sw = Stopwatch.start("a", at(2_000_000)).lap(at(2_010_000))
        val afterBoot = Mark(wall = 2_100_000, mono = 15_000, boot = 8)
        assertEquals(100_000, sw.elapsed(afterBoot))
        val lapped = sw.lap(afterBoot)
        assertEquals(90_000, lapped.laps()[1].splitMs)
        // and once back in one boot, the steady clock carries on from there
        val later = Mark(wall = 2_100_000 + 3_600_000 /* clock set forward */ + 5_000, mono = 20_000, boot = 8)
        val paused = lapped.pause(Mark(2_100_000, 15_000, 8)).resume(Mark(2_100_000, 15_000, 8))
        assertEquals(105_000, paused.elapsed(later))
    }
}

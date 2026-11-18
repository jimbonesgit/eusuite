package com.eumeter.euclock.core

import kotlin.math.abs

/**
 * ONE MOMENT, AS EUCLOCK WRITES IT DOWN. A stopwatch never keeps a ticking
 * counter: it keeps the moments things happened (start, pause, resume, lap,
 * end) and works the time out from them whenever it is asked. So nothing is
 * lost when Android stops the process, and nothing drifts while the screen is
 * off.
 *
 * Each moment is written with BOTH of the phone's clocks, because each one
 * alone is wrong somewhere:
 *  - [wall]: the time of day (`System.currentTimeMillis`). It survives a
 *    reboot, but it JUMPS when the clock is set — by hand, by the network,
 *    on a flight — and a stopwatch read from it alone would gain or lose
 *    that jump.
 *  - [mono]: time since the phone started (`SystemClock.elapsedRealtime`,
 *    which keeps counting in deep sleep). It never jumps, but it starts again
 *    from zero at every boot, so on its own a reboot would wreck every
 *    running stopwatch.
 *  - [boot]: which boot the [mono] belongs to (`Settings.Global.BOOT_COUNT`;
 *    -1 where the phone doesn't say).
 *
 * The time between two moments of the SAME boot is the difference of their
 * [mono]s (immune to clock changes). Across a reboot it is the difference of
 * their [wall]s — the only clock that spans it — never below zero. A run
 * that never sees a reboot is therefore exact; one that spans a reboot is
 * exact except for a clock change made in the very stretch the phone was off,
 * which nothing on the phone can see.
 */
data class Mark(val wall: Long, val mono: Long, val boot: Int) {

    companion object {
        /** How far apart the two "phone started at" readings may be and still be one boot, when the boot count is unknown. */
        const val SAME_BOOT_SLACK_MS = 5 * 60_000L

        /**
         * True when [a] and [b] were written in the same boot. With the boot
         * count known on both, that decides. Without it: the time-since-boot
         * must not have gone backwards, and both must put the phone's start
         * at about the same time of day (a clock change of a few minutes is
         * forgiven; a reboot resets [mono] and moves that start far away).
         */
        fun sameBoot(a: Mark, b: Mark): Boolean {
            if (a.boot >= 0 && b.boot >= 0) return a.boot == b.boot
            if (b.mono < a.mono) return false
            return abs((a.wall - a.mono) - (b.wall - b.mono)) <= SAME_BOOT_SLACK_MS
        }

        /** Milliseconds from [a] to [b] (never negative). See the class note. */
        fun between(a: Mark, b: Mark): Long =
            (if (sameBoot(a, b)) b.mono - a.mono else b.wall - a.wall).coerceAtLeast(0L)
    }
}

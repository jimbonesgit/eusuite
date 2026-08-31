package com.eumeter.eusync.core

import java.util.Calendar

/**
 * WHEN THE FULL WALK RUNS: at night, unless it can't wait.
 *
 * A thorough walk lists every file on both sides — minutes against a real
 * record — and while one runs, a person's "get my one note across" queues
 * behind it (Jim: "getting stuck behind a full sync when you have a minor
 * change is annoying, so full syncs should default to a time few are
 * awake"). The daily reconciliation is a backstop, not a freshness
 * mechanism — the quick exchanges carry every real change — so there is no
 * reason for it to land in the middle of someone's afternoon.
 *
 * The rule, shared by both platforms so they reconcile on the same rhythm:
 *  - under a day since the last full walk → never due;
 *  - a day overdue → due only in the NIGHT WINDOW (02:00–06:00 local);
 *  - well overdue ([HARD_MS]) → due regardless, because a phone that is
 *    off every night must still reconcile eventually.
 *
 * A HAND-ASKED full check ignores all of this: someone pressing the button
 * has said "now".
 */
object WalkSchedule {

    /** The ordinary cadence — one full walk a day. */
    const val EVERY_MS: Long = 24 * 60 * 60_000L

    /** Overdue enough that waiting for a night that never comes is worse
     *  than walking in daylight. */
    const val HARD_MS: Long = 40 * 60 * 60_000L

    /** Is [hour] (0–23) inside the quiet window? */
    fun isNight(hour: Int): Boolean = hour in 2..5

    /**
     * Should an UNATTENDED run walk in full, given when the last full walk
     * happened? Pure so it can be tested; callers pass the local hour.
     */
    fun due(lastFullWalkAt: Long, now: Long, hourOfDay: Int): Boolean {
        val age = now - lastFullWalkAt
        if (age < EVERY_MS) return false
        if (age >= HARD_MS) return true
        return isNight(hourOfDay)
    }

    /** [due] with the device's own clock. */
    fun due(lastFullWalkAt: Long): Boolean = due(
        lastFullWalkAt,
        System.currentTimeMillis(),
        Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
    )
}

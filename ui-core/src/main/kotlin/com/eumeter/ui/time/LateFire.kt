package com.eumeter.ui.time

/**
 * AN ARMED ALARM WHOSE TIME PASSED WITHOUT ITS SIGNAL: one rule for every
 * engine that rings (eumeter's, and eutime's own plain one; moved here from
 * eumeter's AlarmEngine 2026-12-13, when eutime alone was found to ring an
 * undated one-off a day late where eumeter wrote it off).
 *
 * A phone that was OFF at the alarm's time never rings late: found at boot,
 * it is recorded and announced, nothing more (Jim, 2026-11-17). A phone
 * that was running and lost the signal rings late within [LATE_FIRE_RING_MS];
 * later than that it too is only recorded and announced.
 */
enum class LateFire { RING_LATE, PHONE_WAS_OFF, TOO_LATE }

/** An armed alarm's signal is given this long to land before it counts as lost. */
const val FIRE_GRACE_MS = 90_000L

/** A lost alarm signal found this soon after its time still rings (late), on a phone that was running then. */
const val LATE_FIRE_RING_MS = 30 * 60_000L

/**
 * WAS THE PHONE OFF AT [at]? It was when the phone has been up ([upForMs],
 * time since boot, sleep included) for less long than [at] is ago: this run
 * of the phone began after that moment.
 */
fun phoneWasOffAt(at: Long, now: Long, upForMs: Long): Boolean = upForMs >= 0 && now - at > upForMs

fun lateFireVerdict(dueAt: Long, now: Long, upForMs: Long): LateFire = when {
    phoneWasOffAt(dueAt, now, upForMs) -> LateFire.PHONE_WAS_OFF
    now - dueAt <= LATE_FIRE_RING_MS   -> LateFire.RING_LATE
    else                               -> LateFire.TOO_LATE
}

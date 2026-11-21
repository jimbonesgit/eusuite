package com.eumeter.euclock.core

import com.eumeter.common.FamilyTriggers

/**
 * EUCLOCK'S ROUTINE TRIGGERS (docs/ROUTINES.md §7) — "A stopwatch starts",
 * "A stopwatch stops" — one definition for the phone (FamilyOffers, through
 * eu-seam) and the desktop (euclock-desktop, through eu-desk DeskTriggers).
 * A firing carries only the moment and the run's own id: never its name,
 * tags or laps.
 */
object ClockTriggerOffers {
    const val START = "start"
    const val STOP = "stop"

    /** What euclock offers eumeter's routines; [device] = "this phone" / "this computer". */
    fun offers(device: String) = FamilyTriggers.Offers("euclock", listOf(
        FamilyTriggers.Offer(START, "A stopwatch starts", note = "Fires on $device the moment a stopwatch is started in euclock."),
        FamilyTriggers.Offer(STOP, "A stopwatch stops", note = "Fires on $device when a stopwatch is stopped in euclock (Stop, not Pause)."),
    ))

    /** One firing: [run] = the stopwatch's own id, so a re-delivery is the same firing. */
    fun fire(trigger: String, run: String, at: Long) = FamilyTriggers.Fire("euclock", trigger, emptyMap(), at, "$trigger:$run",
        if (trigger == START) "Stopwatch started" else "Stopwatch stopped")
}

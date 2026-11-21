package com.eumeter.euclock.core

import com.eumeter.common.FamilyTriggers

/**
 * EUCLOCK'S ROUTINE TRIGGERS (docs/ROUTINES.md §7) — "A stopwatch starts",
 * "A stopwatch stops" — one definition for the phone (FamilyOffers, through
 * eu-seam) and the desktop (euclock-desktop, through eu-desk DeskTriggers).
 * A firing carries the moment, the run's own id (so a re-delivery is the
 * same firing) and, in its words, the stopwatch's name.
 */
object ClockTriggerOffers {
    const val START = "start"
    const val STOP = "stop"

    /** What euclock offers eumeter's routines; [device] = "this phone" / "this computer". */
    fun offers(device: String) = FamilyTriggers.Offers("euclock", listOf(
        FamilyTriggers.Offer(START, "A stopwatch starts", note = "Fires on $device the moment a stopwatch is started in euclock."),
        FamilyTriggers.Offer(STOP, "A stopwatch stops", note = "Fires on $device when a stopwatch is stopped in euclock (Stop, not Pause)."),
    ))

    /** One firing: [run] = the run's own id, so a re-delivery is the same firing; [name] = the stopwatch's, said in the words. */
    fun fire(trigger: String, run: String, at: Long, name: String = "") = FamilyTriggers.Fire("euclock", trigger, emptyMap(), at, "$trigger:$run",
        name.ifBlank { "Stopwatch" } + if (trigger == START) " started" else " stopped")
}

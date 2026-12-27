package com.eumeter.euinstaller.core

/**
 * A NUDGE (docs/EUINSTALLER.md, "A nudge from the family"; Jim, 2026-12-27: "apps can even ping euinstaller to check
 * for updates and trigger it if it wasn't for any reason").
 *
 * The daily check can fail to happen for reasons outside euinstaller: Android stopped it and with it its job, the
 * phone's battery rules put the job off for days, euinstaller was put on and never opened. So a family app that
 * starts says "check, if you have not lately" through the family's door (eu-seam `EuNudge`). The app fetches
 * nothing and learns nothing. What follows is decided here, and it is never more than the daily check itself: the
 * same job, under the same conditions (an unmetered network, battery not low), putting on what the daily check
 * would have put on and asking what it would have asked.
 */
object Nudge {
    /** A daily check that went well this long ago, or less, is fresh: a nudge does nothing. */
    const val FRESH_MS = 24 * 60 * 60_000L
    /** After a nudge was taken, the next one is taken this much later at the soonest, however the check went. */
    const val TRY_MS = 60 * 60_000L
    /** An update left because its app was in use is looked at again this much later, [LATER_TIMES] times at most. */
    const val LATER_MS = 3 * 60 * 60_000L
    const val LATER_TIMES = 3

    enum class Says {
        /** The daily check is run, once its conditions are met. */
        CHECKS,
        /** The last daily check that went well is less than [FRESH_MS] old. */
        FRESH,
        /** A nudge was taken less than [TRY_MS] ago. */
        JUST_TRIED,
        /** "Update by itself" is off: the person's choice, and no app's to change. */
        OFF,
        /** Whoever asks is not an app of the family. */
        STRANGER,
    }

    /**
     * What a nudge at [now] comes to. [lastGood]: when the daily check last read its list (0: never). A check that
     * failed never moves it, so a failed check is not a fresh one. [lastTaken]: when a nudge was last taken.
     * A time that lies ahead of [now] (the clock was set back) counts for nothing: it would otherwise hold every
     * nudge off until the clock caught up.
     */
    fun says(now: Long, family: Boolean, auto: Boolean, lastGood: Long, lastTaken: Long): Says = when {
        !family -> Says.STRANGER
        !auto -> Says.OFF
        lastGood in 1..now && now - lastGood < FRESH_MS -> Says.FRESH
        lastTaken in 1..now && now - lastTaken < TRY_MS -> Says.JUST_TRIED
        else -> Says.CHECKS
    }

    /**
     * Is whoever asks the family's? [caller] is the package as Android names it, never what the caller says of
     * itself. The door already lets in only holders of FAMILY_SEAM (signed as the family); this is the second lock,
     * the same one eumeter puts on a routine's firing: a family package, signed as euinstaller is.
     */
    fun family(caller: String?, signedAlike: (String) -> Boolean): Boolean =
        caller != null && Family.isFamilyPackage(caller) && signedAlike(caller)

    /**
     * A run with [left] later looks to go left an update behind: how many are to go after the next look, or null
     * when there is no next one. Never more than [LATER_TIMES] in a row, whatever a job was handed.
     */
    fun again(left: Int): Int? = if (left <= 0) null else left.coerceAtMost(LATER_TIMES) - 1
}

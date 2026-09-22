package com.eumeter.eusync.core

/**
 * A cooperative "stop this run" — the one thing a person could not do to
 * a sync before this: a long first walk, or a full check started by
 * mistake, could only be waited out ("only thing available is stop
 * carrying, which is far too strong" — Jim).
 *
 * Cooperative because blocking IO cannot be cancelled honestly: the engine
 * asks [check] between files and between folder listings, which is the
 * granularity at which stopping is safe. Every agreement already made is
 * checkpointed as it is made (see MirrorSync's onCheckpoint), so a stopped
 * run loses nothing — the next run carries on from where this one left off.
 *
 * Process-wide on purpose: there is one sync at a time (RoomSync.LOCK /
 * the desktop's syncLock), so one flag is exactly enough, and the UI that
 * sets it never needs a handle on the run it is stopping.
 */
object SyncInterrupt {
    @Volatile private var requested = false
    @Volatile private var reason: String = STOPPED_BY_YOU

    /** The wording for a hand-pressed Stop — the default and the common case. */
    const val STOPPED_BY_YOU = "stopped by you"

    /**
     * Ask the running sync to stop at its next safe point.
     *
     * [why] is what the history will say. It is "stopped by you" for the
     * button, and something else when it was not a person: on the phone
     * the OS stops a plain background job after ten minutes, and the
     * worker asks the engine to stop cleanly rather than run on as a
     * zombie holding the lock.
     */
    fun request(why: String = STOPPED_BY_YOU) {
        reason = why
        requested = true
    }

    /** Called at the start of every run, so a stale request from the
     *  previous run cannot kill this one before it begins. */
    fun reset() {
        requested = false
        reason = STOPPED_BY_YOU
    }

    val isRequested: Boolean get() = requested

    /** Throw if a stop was asked for. Cheap: one volatile read. */
    fun check() {
        if (requested) throw SyncInterruptedException(reason)
    }
}

/** The run was stopped at a safe point — by the person, or by the
 *  platform. Not a failure; the message says which. */
class SyncInterruptedException(
    why: String = SyncInterrupt.STOPPED_BY_YOU,
) : RuntimeException(why)

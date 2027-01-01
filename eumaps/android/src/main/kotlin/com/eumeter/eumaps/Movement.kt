package com.eumeter.eumaps

import com.eumeter.common.PlaceWatch

/**
 * IS THE PERSON ON THE MOVE? Read from the fixes themselves, nothing else (no sensor, no extra permission):
 * "Record where I go" asks for satellite quality while they are and for next to nothing while they are not
 * ([LocationRecorder]). Pure, so a made-up day can be replayed through it (MovementTest).
 */
object Movement {
    /** One fix. [accuracy] in metres, null when the phone did not say. */
    data class Fix(val at: Long, val lat: Double, val lon: Double, val accuracy: Double?)

    /** Where the person last got to ([lat], [lon], known to [accuracy] metres), when ([since]), and whether they are still going. */
    data class State(val moving: Boolean, val lat: Double, val lon: Double, val since: Long, val accuracy: Double)

    /** Somewhere else: this far from where they last were, and well more than the two fixes may be wrong by. */
    const val AWAY_M = 40.0
    /** This long in one spot is being at rest (a red light and a bus stop are not). */
    const val REST_MS = 5 * 60_000L

    fun step(s: State?, f: Fix): State {
        val acc = f.accuracy ?: 100.0
        if (s == null) return State(false, f.lat, f.lon, f.at, acc)
        if (f.at < s.since) return s
        if (PlaceWatch.distanceM(s.lat, s.lon, f.lat, f.lon) > maxOf(AWAY_M, 1.5 * (acc + s.accuracy))) return State(true, f.lat, f.lon, f.at, acc)
        return if (s.moving && f.at - s.since >= REST_MS) s.copy(moving = false) else s
    }

    /**
     * Whether a fix is news after the [last] one kept: the same one is heard twice (by both requests), and a map
     * app beside eumaps may cause one every second. Everything else is kept exactly as it came.
     */
    fun news(last: Fix?, f: Fix): Boolean {
        if (last == null) return true
        val dt = kotlin.math.abs(f.at - last.at)
        return dt >= 2_000 && !(dt < 30_000 && PlaceWatch.distanceM(last.lat, last.lon, f.lat, f.lon) < 3.0)
    }
}

package com.eumeter.common

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sqrt
import kotlin.math.sin

/**
 * ARRIVING AT AND LEAVING SAVED PLACES, from a stream of location fixes —
 * plain maths, no Android, so it is tested on the JVM. eumaps feeds it the
 * fixes the map receives while it follows the person (◎) and, with "Record
 * where I go" on, its background fixes (a longer [gapMs] then: they are
 * sparse while nobody moves). Nothing here leaves the app that runs it.
 *
 * Rules:
 *  - A fix less precise than [maxAccuracyM] is ignored (a cell-tower guess
 *    500 m wide says nothing about a doorstep).
 *  - IN when within [radiusM] of the place; OUT only beyond radius +
 *    [hysteresisM] — so standing near the edge never flickers in and out.
 *  - A watch that resumes after a gap longer than [gapMs] starts again from
 *    what it sees, without events: opening the map at home hours later is
 *    not "arrived at home" — nobody knows when that happened.
 *  - The state (which places it is in, the last fix's time) is plain JSON,
 *    so the app keeps it between runs.
 */
class PlaceWatch(
    val radiusM: Double = 100.0,
    val hysteresisM: Double = 60.0,
    val maxAccuracyM: Double = 150.0,
    val gapMs: Long = 30 * 60_000L,
) {
    data class Place(val key: String, val name: String, val lat: Double, val lon: Double)

    enum class Kind { ARRIVE, LEAVE }

    data class Event(val kind: Kind, val place: Place, val at: Long)

    /** Places the person is in, and when the last usable fix came. */
    data class State(val inside: Set<String> = emptySet(), val lastFixAt: Long = 0L) {
        fun toJson(): String = JSONObject().put("inside", JSONArray(inside.sorted())).put("lastFixAt", lastFixAt).toString()

        companion object {
            fun parse(text: String?): State = runCatching {
                val o = JSONObject(text ?: return State())
                val a = o.optJSONArray("inside") ?: JSONArray()
                State((0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }.toSet(), o.optLong("lastFixAt", 0L))
            }.getOrDefault(State())
        }
    }

    /**
     * One fix at [at]: the new state and the events it caused (none when the
     * fix is too vague, or when it re-starts the watch after a gap). A place
     * no longer saved simply drops out of the state, silently.
     */
    fun step(state: State, places: List<Place>, lat: Double, lon: Double, accuracyM: Double, at: Long): Pair<State, List<Event>> {
        if (accuracyM.isNaN() || accuracyM > maxAccuracyM || lat.isNaN() || lon.isNaN()) return state to emptyList()
        val keys = places.map { it.key }.toSet()
        val known = state.inside.filter { it in keys }.toSet()
        val fresh = state.lastFixAt <= 0L || at - state.lastFixAt > gapMs || at < state.lastFixAt
        val now = LinkedHashSet<String>()
        val events = ArrayList<Event>()
        for (p in places) {
            val d = distanceM(lat, lon, p.lat, p.lon)
            val wasIn = p.key in known
            val isIn = if (wasIn) d <= radiusM + hysteresisM else d <= radiusM
            if (isIn) now += p.key
            if (!fresh && isIn != wasIn) events += Event(if (isIn) Kind.ARRIVE else Kind.LEAVE, p, at)
        }
        return State(now, at) to events
    }

    companion object {
        /** Great-circle distance in metres. */
        fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6_371_000.0
            val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
            val dp = p2 - p1; val dl = Math.toRadians(lon2 - lon1)
            val h = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
            return 2 * r * asin(sqrt(h.coerceIn(0.0, 1.0)))
        }
    }
}

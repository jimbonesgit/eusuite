package com.eumeter.desktop.ui

/**
 * WHERE YOU HAVE BEEN, so back can take you where you actually came from.
 *
 * The phone learned this case by case, and every case it learned is a time
 * a back button dropped someone somewhere they had never been. The rules
 * that came out of it, and that this holds:
 *
 *  - a PLACE is a tab AND the room it was seen in. The same Home tab is a
 *    different screen inside a room than outside one, so restoring only the
 *    tab leaves you standing in the wrong home;
 *  - going nowhere is not a move. Re-selecting the tab you are already on
 *    must not grow the trail, or back appears to do nothing;
 *  - LEAVING A ROOM winds back past everything that happened inside it.
 *    Tab-hopping within a room leaves entries too, so popping one would
 *    just move you to another room tab, still inside the room;
 *  - the trail is capped. It exists to walk back a few steps, not to hold
 *    a whole session's wandering.
 *
 * A plain class, not composable state, so the rules can be tested — this is
 * the part that keeps regressing, and a regression here is invisible until
 * someone reports being dropped on the wrong screen.
 */
class BackTrail(private val limit: Int = 32) {

    /** A place is the tab plus the room key it was seen in (null = main),
     *  and the drawer whose surface was open there (null = the room's or
     *  home's own grid) — FILING_CABINET_SPEC.md §8. */
    data class Place(val tab: Tab, val roomKey: String?, val drawerUid: String? = null)

    private val trail = ArrayDeque<Place>()

    /** Newest last — for the UI's "is there anywhere behind us" check. */
    val size: Int get() = trail.size
    fun isEmpty(): Boolean = trail.isEmpty()

    /** Everything recorded, oldest first. For tests and diagnostics. */
    fun places(): List<Place> = trail.toList()

    /**
     * Record leaving [from] for [to]. Returns true if it counted as a move.
     *
     * Same place means no entry: navigating to where you already are is not
     * travel, and recording it would make the first back press a no-op.
     */
    fun push(from: Place, to: Place): Boolean {
        if (from == to) return false
        trail.addLast(from)
        while (trail.size > limit) trail.removeFirst()
        return true
    }

    /** One step back, or null when there is nowhere behind us. */
    fun pop(): Place? = trail.removeLastOrNull()

    /**
     * The place to land on when leaving a room: the newest place that was
     * NOT inside a room, with everything inside the room dropped.
     *
     * Null when the trail holds nothing outside a room — a session that
     * began inside one — and the caller falls back to the main home.
     */
    fun popOutOfRoom(): Place? {
        while (trail.isNotEmpty()) {
            val prev = trail.removeLast()
            if (prev.roomKey == null) return prev
        }
        return null
    }

    fun clear() = trail.clear()
}

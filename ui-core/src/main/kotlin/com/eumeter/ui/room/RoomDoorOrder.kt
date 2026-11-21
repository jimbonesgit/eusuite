package com.eumeter.ui.room

// ROOMS WHERE THEY LIVE — the one ordering of rooms, shared by the phone
// (widget choosers, Manage › Rooms) and the desktop (Rooms tab, the window
// picker). Pure Kotlin: each platform adapts its own room and panel models
// to [RoomDoorSpot] at the edge and gets its own rows back, so the order
// itself is never forked.
//
// Jim, 2026-09-30: "Navigation should never by default be alphabetical."
// A room is found where its door stands, so that is the order.

/**
 * One room door as it stands on a home surface. [K] is however the platform
 * names a room (the phone's local id, the desktop's uid).
 *
 * Only top-level panels on a room surface count — a door inside a drawer is
 * not where the room lives; callers leave those out.
 */
data class RoomDoorSpot<K>(
    /** The room this door opens. */
    val doorFor: K,
    /** The room whose home the door stands on; null = the main home. */
    val onRoom: K?,
    val page: Int,
    val row: Int,
    val col: Int,
    /** The door panel's title — only breaks a tie between doors in one cell. */
    val tie: String = "",
    val id: Long = 0L,
)

/** Reading order on the grid: page, then top to bottom, then left to right. */
private fun <K> spotOrder(): Comparator<RoomDoorSpot<K>> =
    compareBy<RoomDoorSpot<K>>({ it.page }, { it.row }, { it.col })
        .thenBy { it.tie.lowercase() }
        .thenBy { it.id }

/**
 * Each room after the room it is inside, siblings in the order their doors
 * stand on that surface (page, row, column), the doorless after by name —
 * never one A–Z run. Each comes with its chain title ("Work › Lab").
 *
 * A room whose [parentOf] is null, or names a room not in [rooms], is at the
 * top. A room whose parent chain loops is never reached from the top: it is
 * kept, last.
 */
fun <R, K> roomsInDoorOrder(
    rooms: List<R>,
    keyOf: (R) -> K,
    parentOf: (R) -> K?,
    nameOf: (R) -> String,
    doors: List<RoomDoorSpot<K>>,
): List<Pair<R, String>> {
    val keys = rooms.map(keyOf).toSet()
    val order = spotOrder<K>()
    val out = ArrayList<Pair<R, String>>()
    val placed = HashSet<K>()
    fun walk(parent: K?, chain: String, depth: Int) {
        if (depth > 32) return
        val kids = rooms.filter { r ->
            val p = parentOf(r)
            if (parent == null) p == null || p !in keys else p == parent
        }
        val surface = doors.filter { it.onRoom == parent }
        val doorOf = kids.associateWith { r ->
            val k = keyOf(r)
            surface.filter { it.doorFor == k }.minWithOrNull(order)
        }
        kids.sortedWith(
            compareBy<R>({ doorOf[it] == null })
                .then(Comparator { a, b ->
                    val da = doorOf[a]; val db = doorOf[b]
                    if (da == null || db == null) 0 else order.compare(da, db)
                })
                .thenBy { nameOf(it).lowercase() },
        ).forEach { r ->
            val k = keyOf(r)
            if (!placed.add(k)) return@forEach
            val title = if (chain.isEmpty()) nameOf(r) else "$chain › ${nameOf(r)}"
            out += r to title
            walk(k, title, depth + 1)
        }
    }
    walk(null, "", 0)
    rooms.filter { keyOf(it) !in placed }.forEach { out += it to nameOf(it) }
    return out
}

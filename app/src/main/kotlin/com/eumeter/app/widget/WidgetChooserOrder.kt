package com.eumeter.app.widget

import com.eumeter.app.domain.model.Metric

// The ORDER of the widget choosers — pure Kotlin, so it can be pinned by a
// JVM test.
//
// The choosers were flat lists: panels in storage order with every room's
// and cabinet's panels mixed in, metrics A–Z with every note and every room
// among them. Jim, 2026-09-30: "Navigation should never by default be
// alphabetical, we've had this issue before, technical note names stack up
// that aren't useful; using home grid arrangements and other navigators is
// better." So the chooser IS the home, in its own order: where a thing
// lives, then its page, then its place on the grid. A name only ever breaks
// a tie.

/** Which widget is being set up: one panel, or one metric. */
enum class ChooserMode { PANEL, METRIC }

data class ChooserMetric(
    val id: Long,
    val name: String,
    val type: Metric.InputType,
    /** Latest entry the person made — orders the things that are on no panel. */
    val lastUsedAt: Long? = null,
    val createdAt: Long = 0L,
    /** Uid of the drawer a note is filed in, when it is. */
    val filedIn: String? = null,
)

/** One top-level panel as the home grid holds it. */
data class ChooserPanel(
    val id: Long,
    /** The panel's own name; blank when it was never given one. */
    val name: String = "",
    val page: Int = 0,
    val row: Int = 0,
    val col: Int = 0,
    /** Room whose surface it is on; null = the main home. */
    val roomId: Long? = null,
    /** Drawer whose surface it is on; null = a home surface. */
    val drawerUid: String? = null,
    /** Every metric the widget would show — compound panels flattened, in
     *  their in-panel order. */
    val metrics: List<ChooserMetric> = emptyList(),
    val isSpacer: Boolean = false,
    val doorRoomId: Long? = null,
    val doorDrawerUid: String? = null,
)

data class ChooserRoom(val id: Long, val uid: String, val name: String, val parentUid: String? = null)

/** A drawer; one with no [parentUid] is a cabinet, in [roomUid]'s record (null = home). */
data class ChooserDrawer(val uid: String, val name: String, val parentUid: String? = null, val roomUid: String? = null)

data class ChooserRow(
    val key: String,
    /** What a tap picks: the panel id, or the metric id. */
    val pickId: Long,
    val title: String,
    /** The quiet second line — what kind of thing it is. */
    val detail: String,
    /** Everything the find field matches against. */
    val search: String,
)

/** One page of a surface. [number] is set only when the section shows more
 *  than one page — a lone page needs no "Page 1" over it. */
data class ChooserPage(val number: Int?, val rows: List<ChooserRow>)

data class ChooserSection(
    val key: String,
    val title: String,
    val pages: List<ChooserPage>,
    /** Home is always open; everything else folds. */
    val foldable: Boolean = true,
    val startsFolded: Boolean = false,
) {
    val rowCount: Int get() = pages.sumOf { it.rows.size }
}

internal const val CHOOSER_HOME_KEY = "home"
internal const val CHOOSER_LOOSE_KEY = "loose"

/** Rooms and cabinets open out by themselves up to this many rows between
 *  them; past it they start folded, so Home is not pushed off the screen. */
internal const val CHOOSER_FOLD_ABOVE = 12

/** The kind hint under a name — the same words the app's add chooser uses. */
internal fun chooserKind(type: Metric.InputType): String = when (type) {
    Metric.InputType.NOTE -> "note"
    Metric.InputType.TODO -> "to-do"
    else                  -> type.displayName
}

private fun ChooserMetric.isOffered(): Boolean =
    type != Metric.InputType.SPACER && type != Metric.InputType.WIDGET && type != Metric.InputType.ROOM

private fun ChooserPanel.offered(): List<ChooserMetric> = metrics.filter { it.isOffered() }

/** A panel's name, or for an unnamed one its first few metrics. */
private fun ChooserPanel.title(): String {
    if (name.isNotBlank()) return name
    val names = offered().map { it.name }
    return if (names.size <= 3) names.joinToString(", ")
    else names.take(3).joinToString(", ") + " +${names.size - 3}"
}

/** Reading order on the grid: page, then top to bottom, then left to right. */
private val gridOrder: Comparator<ChooserPanel> =
    compareBy<ChooserPanel>({ it.page }, { it.row }, { it.col })
        .thenBy { it.title().lowercase() }
        .thenBy { it.id }

/**
 * Siblings in the order their DOORS stand on the surface that leads to
 * them — the order the person walks past them — and only the doorless ones
 * by name, after.
 */
private fun <T> List<T>.inDoorOrder(door: (T) -> ChooserPanel?, name: (T) -> String): List<T> {
    val doors = associateWith(door)
    return sortedWith(
        compareBy<T>({ doors[it] == null })
            .then(Comparator { a, b ->
                val da = doors[a]; val db = doors[b]
                if (da == null || db == null) 0 else gridOrder.compare(da, db)
            })
            .thenBy { name(it).lowercase() }
    )
}

/**
 * ROOMS WHERE THEY LIVE: each room after the room it is inside, siblings in
 * the order their doors stand on that surface (page, row, column), the
 * doorless after by name — never one A–Z run. Each comes with its chain
 * title ("Work › Lab"). Shared by the widget choosers and Manage › Rooms.
 */
fun roomsInDoorOrder(panels: List<ChooserPanel>, rooms: List<ChooserRoom>): List<Pair<ChooserRoom, String>> {
    val roomUids = rooms.map { it.uid }.toSet()
    fun roomSurface(roomId: Long?) = panels.filter { it.roomId == roomId && it.drawerUid == null }
    val orderedRooms = ArrayList<Pair<ChooserRoom, String>>()
    fun walkRooms(parent: ChooserRoom?, chain: String, depth: Int) {
        if (depth > 32) return
        val kids = rooms.filter { r ->
            if (parent == null) r.parentUid == null || r.parentUid !in roomUids
            else r.parentUid == parent.uid
        }
        val surface = roomSurface(parent?.id)
        kids.inDoorOrder(
            door = { r -> surface.filter { it.doorRoomId == r.id }.minWithOrNull(gridOrder) },
            name = { it.name },
        ).forEach { r ->
            if (orderedRooms.any { it.first.id == r.id }) return@forEach
            val title = if (chain.isEmpty()) r.name else "$chain › ${r.name}"
            orderedRooms += r to title
            walkRooms(r, title, depth + 1)
        }
    }
    walkRooms(null, "", 0)
    // A room whose parent chain loops is never reached from the top: kept, last.
    rooms.filter { r -> orderedRooms.none { it.first.id == r.id } }
        .forEach { orderedRooms += it to it.name }
    return orderedRooms
}

/**
 * The chooser's whole list: "Home", then each room, then each cabinet with
 * its drawers beneath it, each in grid order; in [ChooserMode.METRIC] a last
 * folded "Not on home" holds what is on no panel, most recently used first.
 *
 * [panels] are the top-level panels of every surface; [metrics] is every
 * live metric (only read in metric mode). Doors and spacers are never
 * offered, nor are ROOM and SPACER metrics.
 */
fun chooserSections(
    mode: ChooserMode,
    panels: List<ChooserPanel>,
    rooms: List<ChooserRoom> = emptyList(),
    drawers: List<ChooserDrawer> = emptyList(),
    metrics: List<ChooserMetric> = emptyList(),
): List<ChooserSection> {
    val drawersByUid = drawers.associateBy { it.uid }

    fun roomSurface(roomId: Long?) = panels.filter { it.roomId == roomId && it.drawerUid == null }
    // A drawer inside a room carries the room's id as well; the drawer uid
    // alone names its surface.
    fun drawerSurface(uid: String) = panels.filter { it.drawerUid == uid }

    // ── Rooms, each under the room it is inside ─────────────────────────
    val orderedRooms = roomsInDoorOrder(panels, rooms)

    // ── Cabinets: home's first, then each room's; drawers under their parent ──
    val orderedDrawers = ArrayList<Pair<ChooserDrawer, String>>()
    fun walkDrawers(parent: ChooserDrawer, chain: String, depth: Int) {
        if (depth > 32) return
        val surface = drawerSurface(parent.uid)
        drawers.filter { it.parentUid == parent.uid }.inDoorOrder(
            door = { d -> surface.filter { it.doorDrawerUid == d.uid }.minWithOrNull(gridOrder) },
            name = { it.name },
        ).forEach { d ->
            if (orderedDrawers.any { it.first.uid == d.uid }) return@forEach
            val title = "$chain › ${d.name}"
            orderedDrawers += d to title
            walkDrawers(d, title, depth + 1)
        }
    }
    (listOf<Pair<ChooserRoom, String>?>(null) + orderedRooms).forEach { owner ->
        val surface = roomSurface(owner?.first?.id)
        drawers.filter { it.parentUid == null && it.roomUid == owner?.first?.uid }.inDoorOrder(
            door = { d -> surface.filter { it.doorDrawerUid == d.uid }.minWithOrNull(gridOrder) },
            name = { it.name },
        ).forEach { cabinet ->
            val title = if (owner == null) cabinet.name else "${owner.second} › ${cabinet.name}"
            orderedDrawers += cabinet to title
            walkDrawers(cabinet, title, 1)
        }
    }

    // ── Rows ────────────────────────────────────────────────────────────
    fun rowsOf(p: ChooserPanel): List<ChooserRow> {
        val inside = p.offered()
        if (p.isSpacer || p.doorRoomId != null || p.doorDrawerUid != null || inside.isEmpty()) return emptyList()
        return when (mode) {
            ChooserMode.PANEL -> listOf(
                ChooserRow(
                    key    = "p:${p.id}",
                    pickId = p.id,
                    title  = p.title(),
                    detail = if (inside.size > 1) "${inside.size} metrics" else chooserKind(inside[0].type),
                    search = (listOf(p.title()) + inside.map { it.name }).joinToString(" "),
                )
            )
            ChooserMode.METRIC -> inside.mapIndexed { i, m ->
                ChooserRow(
                    key    = "m:${p.id}:$i",
                    pickId = m.id,
                    title  = m.name,
                    // Inside a named compound panel, say which — two panels
                    // may each hold a "Notes".
                    detail = chooserKind(m.type) +
                        if (inside.size > 1 && p.name.isNotBlank()) " · ${p.name}" else "",
                    search = m.name,
                )
            }
        }
    }

    fun section(key: String, title: String, surface: List<ChooserPanel>): ChooserSection? {
        // A page's number is its place among ALL the surface's pages (page
        // 0 always exists), so "Page 3" here is the third page in the app.
        val allPages = (surface.map { it.page } + 0).distinct().sorted()
        val pages = surface.sortedWith(gridOrder).groupBy { it.page }.toSortedMap()
            .map { (page, list) -> ChooserPage(allPages.indexOf(page) + 1, list.flatMap(::rowsOf)) }
            .filter { it.rows.isNotEmpty() }
        if (pages.isEmpty()) return null
        return ChooserSection(key, title, if (pages.size > 1) pages else pages.map { it.copy(number = null) })
    }

    val placed = buildList {
        section(CHOOSER_HOME_KEY, "Home", roomSurface(null))?.let(::add)
        orderedRooms.forEach { (r, title) -> section("room:${r.id}", title, roomSurface(r.id))?.let(::add) }
        orderedDrawers.forEach { (d, title) -> section("drawer:${d.uid}", title, drawerSurface(d.uid))?.let(::add) }
    }

    val loose = if (mode != ChooserMode.METRIC) null else {
        val onAPanel = placed.flatMap { s -> s.pages.flatMap { pg -> pg.rows.map { it.pickId } } }.toSet()
        val drawerTitles = orderedDrawers.associate { it.first.uid to it.second }
        metrics.filter { it.isOffered() && it.id !in onAPanel }
            // Most recently used first; the never-used after, newest made
            // first. A–Z would bury the few that matter under every note
            // the record has ever held.
            .sortedWith(
                compareByDescending<ChooserMetric> { it.lastUsedAt ?: Long.MIN_VALUE }
                    .thenByDescending { it.createdAt }
                    .thenBy { it.name.lowercase() }
                    .thenBy { it.id }
            )
            .map { m ->
                val where = m.filedIn?.let { drawerTitles[it] ?: drawersByUid[it]?.name }
                ChooserRow(
                    key    = "u:${m.id}",
                    pickId = m.id,
                    title  = m.name,
                    detail = chooserKind(m.type) + if (where != null) " · $where" else "",
                    search = m.name,
                )
            }
            .takeIf { it.isNotEmpty() }
            ?.let { ChooserSection(CHOOSER_LOOSE_KEY, "Not on home", listOf(ChooserPage(null, it))) }
    }

    val all = placed + listOfNotNull(loose)
    val outsideHome = placed.filter { it.key != CHOOSER_HOME_KEY }.sumOf { it.rowCount }
    return all.map { s ->
        when {
            s.key == CHOOSER_HOME_KEY -> s.copy(foldable = false, startsFolded = false)
            // A lone section has nothing to be folded out of the way of.
            all.size == 1             -> s.copy(startsFolded = false)
            s.key == CHOOSER_LOOSE_KEY -> s.copy(startsFolded = true)
            else                      -> s.copy(startsFolded = outsideHome > CHOOSER_FOLD_ABOVE)
        }
    }
}

/** [sections] narrowed to the rows whose name contains [query] — same
 *  sections, same order, the empty ones gone. A blank query changes nothing. */
fun filterChooserSections(sections: List<ChooserSection>, query: String): List<ChooserSection> {
    val q = query.trim()
    if (q.isEmpty()) return sections
    return sections.mapNotNull { s ->
        val pages = s.pages
            .map { pg -> pg.copy(rows = pg.rows.filter { it.search.contains(q, ignoreCase = true) }) }
            .filter { it.rows.isNotEmpty() }
        if (pages.isEmpty()) null else s.copy(pages = pages)
    }
}

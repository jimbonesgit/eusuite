package com.eumeter.ui.files.core

import com.eumeter.ui.files.core.RecordAsk.Item
import com.eumeter.ui.files.core.RecordAsk.Kind
import com.eumeter.ui.files.core.RecordMap.Model

/**
 * THE PLACES OF EUMETER'S RECORD AND WHAT EACH HOLDS — the navigator's
 * listings, pure over a [RecordMap.Model]. A place is a short string:
 *
 *   ""               eumeter (the top)
 *   "home:<rec>"     a record's home ("" = main, else the room's uid)
 *   "cabs:<rec>"     a record's cabinets
 *   "cab:<uid>"      inside a cabinet or drawer
 *   "rooms:<rec>"    the rooms of a record (main: its rooms; a room: the rooms in it)
 *   "room:<uid>"     a room: its home, cabinets, Unsorted, rooms
 *   "tidy"           tidy up, and "tidy:<group>" for each of its groups
 *
 * Everything a person can act on carries a [RecordAsk.Item] — what eufiles
 * names when it asks eumeter.
 */
object RecordNav {
    const val TOP = ""
    fun home(rec: String) = "home:$rec"
    fun cabs(rec: String) = "cabs:$rec"
    fun cab(uid: String) = "cab:$uid"
    fun rooms(rec: String) = "rooms:$rec"
    fun room(uid: String) = "room:$uid"
    const val TIDY = "tidy"
    val TIDY_GROUPS = listOf("archived", "removed", "notile", "doorless", "empty", "leftover")

    enum class RowKind { PLACE, THING, CABINET, ROOM, REMOVED }
    /** A place row's picture. */
    enum class Glyph { HOME, CABINETS, CABINET, UNSORTED, ROOMS, ROOM, TIDY, ARCHIVED, REMOVED, NOTILE, DOORLESS, EMPTY, LEFTOVER }

    data class Row(
        val key: String,
        val kind: RowKind,
        val title: String,
        /** The quiet second line's facts, joined by the UI with the date. */
        val facts: List<String>,
        /** When it last changed (0 = unknown). */
        val changed: Long = 0L,
        /** A thing's stored kind (inputType), for its icon. */
        val type: String? = null,
        val glyph: Glyph? = null,
        /** The place it opens; null when it opens nothing in the navigator. */
        val opens: String? = null,
        /** What eumeter is asked about; null when nothing can be asked (a removed tile, a room's left-behind folder). */
        val item: Item? = null,
        val archived: Boolean = false,
    )

    private fun counted(n: Int, one: String, many: String = one + "s") = "%,d %s".format(n, if (n == 1) one else many)
    private fun recOf(r: String) = r.ifEmpty { null }

    fun thingItem(t: RecordMap.Thing) = Item(Kind.THING, t.uid, recOf(t.record), t.name)
    fun cabinetItem(m: Model, c: RecordMap.Cabinet) = Item(Kind.CABINET, c.uid, recOf(c.record), m.label(c))
    fun roomItem(r: RecordMap.Room) = Item(Kind.ROOM, r.uid, null, r.name)

    private fun thingRow(m: Model, t: RecordMap.Thing, where: Boolean) = Row(
        "t:" + t.uid, RowKind.THING, t.name.ifBlank { "Untitled" },
        listOfNotNull(
            t.noun.replaceFirstChar { it.uppercase() },
            if (where) m.whereOf(t.record, t.drawerUid) else null,
            if (t.type.equals("WIDGET", true) || t.type.equals("SPACER", true)) null else counted(t.entries, if (t.type.equals("NOTE", true) || t.type.equals("TODO", true)) "version" else "entry", if (t.type.equals("NOTE", true) || t.type.equals("TODO", true)) "versions" else "entries"),
            if (t.archived) "archived" else if (!m.hasTile(t)) "no tile" else null,
        ),
        t.changed, t.type, item = thingItem(t), archived = t.archived,
    )

    private fun cabinetRow(m: Model, c: RecordMap.Cabinet, where: Boolean): Row {
        val inside = m.thingsIn(c).size
        val drawers = m.children(c).size
        return Row("c:" + c.uid, RowKind.CABINET, m.label(c),
            listOfNotNull(
                if (m.isUnsorted(c)) "Unsorted" else if (c.isTop) "Cabinet" else "Drawer",
                if (where) m.whereOf(c.record, c.parentUid).let { if (c.parentUid == null) m.whereOf(c.record, null).replace("Home", "Cabinets") else it } else null,
                if (inside + drawers == 0) "empty" else listOfNotNull(
                    drawers.takeIf { it > 0 }?.let { counted(it, "drawer") }, inside.takeIf { it > 0 }?.let { counted(it, "thing") }).joinToString(", "),
                if (m.cabinetDoor(c) == null && !m.isUnsorted(c)) "no door" else null,
            ),
            c.updatedAt, glyph = if (m.isUnsorted(c)) Glyph.UNSORTED else Glyph.CABINET, opens = cab(c.uid), item = cabinetItem(m, c))
    }

    private fun roomRow(m: Model, r: RecordMap.Room): Row {
        val things = m.things.count { it.record == r.uid && !it.archived }
        return Row("r:" + r.uid, RowKind.ROOM, r.name.ifBlank { "Room" },
            listOfNotNull(
                "Room",
                when {
                    r.deleted -> "deleted — only its folder is left"
                    r.archived -> "archived"
                    !m.hasDoor(r) -> "no door"
                    else -> null
                },
                if (!r.deleted) counted(things, "thing") else null,
                r.parentRoom?.let { p -> "in " + (m.roomBy[p]?.name ?: "a room") },
            ),
            r.updatedAt, glyph = Glyph.ROOM, opens = if (r.deleted) null else room(r.uid), item = if (r.deleted) null else roomItem(r), archived = r.archived)
    }

    private fun place(key: String, title: String, glyph: Glyph, facts: List<String>, opens: String) =
        Row("p:$key", RowKind.PLACE, title, facts, glyph = glyph, opens = opens)

    /** Things housed at a record's home (no cabinet). */
    fun homeThings(m: Model, rec: String) = m.things.filter { it.record == rec && it.drawerUid == null && !it.archived }

    /** What a record holds, as places: its home, cabinets, Unsorted, rooms. */
    private fun overview(m: Model, rec: String): List<Row> = buildList {
        val home = homeThings(m, rec)
        add(place(home(rec), "Home", Glyph.HOME, listOf(counted(home.size, "thing")), home(rec)))
        val cabs = m.topCabinets(rec).filter { !m.isUnsorted(it) }
        add(place(cabs(rec), "Cabinets", Glyph.CABINETS, listOf(counted(cabs.size, "cabinet")), cabs(rec)))
        m.topCabinets(rec).firstOrNull { m.isUnsorted(it) }?.let { u ->
            add(place(cab(u.uid), "Unsorted", Glyph.UNSORTED, listOf(counted(m.thingsIn(u).size, "thing")), cab(u.uid)).copy(item = cabinetItem(m, u)))
        }
        val rooms = m.roomsIn(rec)
        if (rec.isEmpty() || rooms.isNotEmpty()) add(place(rooms(rec), "Rooms", Glyph.ROOMS, listOf(counted(rooms.size, "room")), rooms(rec)))
    }

    private fun tidyCount(m: Model, g: String) = when (g) {
        "archived" -> m.archived.size; "removed" -> m.removed.size; "notile" -> m.noTile.size
        "doorless" -> m.doorless.size; "empty" -> m.empty.size; else -> m.leftovers.size
    }
    fun tidyTitle(g: String) = when (g) {
        "archived" -> "Archived"; "removed" -> "Removed tiles"; "notile" -> "No tile anywhere"
        "doorless" -> "Rooms with no door"; "empty" -> "Empty cabinets"; else -> "Leftovers"
    }
    private fun tidyGlyph(g: String) = when (g) {
        "archived" -> Glyph.ARCHIVED; "removed" -> Glyph.REMOVED; "notile" -> Glyph.NOTILE
        "doorless" -> Glyph.DOORLESS; "empty" -> Glyph.EMPTY; else -> Glyph.LEFTOVER
    }
    private fun tidyBlurb(g: String) = when (g) {
        "archived" -> "Out of view; history kept"
        "removed" -> "Tiles taken off a grid in the last 30 days — restore them in eumeter (gear › Removed tiles)"
        "notile" -> "Housed, but shown nowhere"
        "doorless" -> "No door leads to them — archived, forgotten, or a folder left behind"
        "empty" -> "Nothing inside"
        else -> "Old default cabinets, notes never written in, things filed in a cabinet that's gone"
    }

    fun rows(m: Model, place: String): List<Row> = when {
        place == TOP -> overview(m, "") + listOf(
            place(TIDY, "Tidy up", Glyph.TIDY, listOf(counted(TIDY_GROUPS.sumOf { tidyCount(m, it) }, "thing") + " to look at"), TIDY))
        place.startsWith("home:") -> place.removePrefix("home:").let { rec -> m.ordered(homeThings(m, rec), RecordMap.surfaceKey(rec.ifEmpty { null }, null)).map { thingRow(m, it, false) } }
        place.startsWith("cabs:") -> m.orderedCabinets(m.topCabinets(place.removePrefix("cabs:")).filter { !m.isUnsorted(it) }).map { cabinetRow(m, it, false) }
        place.startsWith("cab:") -> m.cabinetBy[place.removePrefix("cab:")]?.let { c ->
            m.orderedCabinets(m.children(c)).map { cabinetRow(m, it, false) } +
                m.ordered(m.thingsIn(c), RecordMap.surfaceKey(null, c.uid)).map { thingRow(m, it, false) }
        }.orEmpty()
        place.startsWith("rooms:") -> m.orderedRooms(m.roomsIn(place.removePrefix("rooms:"))).map { roomRow(m, it) }
        place.startsWith("room:") -> place.removePrefix("room:").let { uid -> if (uid in m.roomBy) overview(m, uid) else emptyList() }
        place == TIDY -> TIDY_GROUPS.map { g -> place("$TIDY:$g", tidyTitle(g), tidyGlyph(g), listOf(counted(tidyCount(m, g), "thing"), tidyBlurb(g)), "$TIDY:$g") }
        place == "$TIDY:archived" -> m.archived.map { thingRow(m, it, true) }
        place == "$TIDY:notile" -> m.noTile.map { thingRow(m, it, true) }
        place == "$TIDY:doorless" -> m.doorless.map { roomRow(m, it) }
        place == "$TIDY:empty" -> m.empty.map { cabinetRow(m, it, true) }
        place == "$TIDY:leftover" -> m.leftovers.map { x -> if (x is RecordMap.Cabinet) cabinetRow(m, x, true) else thingRow(m, x as RecordMap.Thing, true) }
        place == "$TIDY:removed" -> m.removed.map { r ->
            Row("x:" + r.uid, RowKind.REMOVED, r.name, listOfNotNull(r.kind.replaceFirstChar { it.uppercase() },
                r.count.takeIf { it > 0 }?.let { counted(it, "thing") }, r.roomUid?.let { u -> "in " + (m.roomBy[u]?.name ?: "a room") }), r.removedAt)
        }
        else -> emptyList()
    }

    fun title(m: Model?, place: String): String = when {
        place == TOP -> "eumeter"
        place.startsWith("home:") -> "Home"
        place.startsWith("cabs:") -> "Cabinets"
        place.startsWith("cab:") -> m?.cabinetBy?.get(place.removePrefix("cab:"))?.let { m.label(it) } ?: "Cabinet"
        place.startsWith("rooms:") -> "Rooms"
        place.startsWith("room:") -> m?.roomBy?.get(place.removePrefix("room:"))?.name?.ifBlank { "Room" } ?: "Room"
        place == TIDY -> "Tidy up"
        place.startsWith("$TIDY:") -> tidyTitle(place.removePrefix("$TIDY:"))
        else -> "eumeter"
    }

    /** The place above [place] (Up); null above the top. */
    fun parent(m: Model?, place: String): String? = when {
        place == TOP -> null
        place.startsWith("home:") || place.startsWith("cabs:") -> place.substringAfter(':').let { rec -> if (rec.isEmpty()) TOP else room(rec) }
        place.startsWith("cab:") -> m?.cabinetBy?.get(place.removePrefix("cab:"))?.let { c ->
            c.parentUid?.let { cab(it) } ?: if (m.isUnsorted(c)) (if (c.record.isEmpty()) TOP else room(c.record)) else cabs(c.record)
        } ?: TOP
        place.startsWith("rooms:") -> place.removePrefix("rooms:").let { rec -> if (rec.isEmpty()) TOP else room(rec) }
        place.startsWith("room:") -> m?.roomBy?.get(place.removePrefix("room:"))?.let { rooms(it.parentRoom.orEmpty()) } ?: rooms("")
        place == TIDY -> TOP
        place.startsWith("$TIDY:") -> TIDY
        else -> TOP
    }

    /** From the top down to [place]: (title, place). */
    fun crumbs(m: Model?, place: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        var p: String? = place; var hops = 0
        while (p != null && hops++ < 64) { out += title(m, p) to p; p = parent(m, p) }
        return out.reversed()
    }

    // ── what can be done to a selection ──

    enum class Act { OPEN_IN_EUMETER, RENAME, MOVE, ARCHIVE, UNARCHIVE, DELETE }

    fun acts(m: Model, items: List<Item>): List<Act> {
        if (items.isEmpty()) return emptyList()
        val one = items.singleOrNull()
        val things = items.mapNotNull { if (it.kind == Kind.THING) m.thingBy[it.uid] else null }
        val allThings = things.size == items.size
        return buildList {
            if (one?.kind == Kind.THING) add(Act.OPEN_IN_EUMETER)
            if (one != null && when (one.kind) {
                    Kind.THING -> true
                    Kind.CABINET -> m.cabinetBy[one.uid]?.let { !m.isUnsorted(it) } == true
                    Kind.ROOM -> m.roomBy[one.uid]?.deleted == false
                }) add(Act.RENAME)
            if (destinations(m, items).isNotEmpty()) add(Act.MOVE)
            if (allThings && things.none { it.archived }) add(Act.ARCHIVE)
            if (allThings && things.all { it.archived }) add(Act.UNARCHIVE)
            add(Act.DELETE)
        }
    }

    /** Where a selection can be moved to: one record only, things and drawers (a cabinet stays a cabinet). */
    data class Dest(val to: String, val label: String, val depth: Int)

    fun destinations(m: Model, items: List<Item>): List<Dest> {
        if (items.isEmpty() || items.map { it.room }.toSet().size != 1) return emptyList()
        if (items.any { it.kind == Kind.ROOM }) return emptyList()
        val cabs = items.filter { it.kind == Kind.CABINET }.map { m.cabinetBy[it.uid] ?: return emptyList() }
        if (cabs.any { it.isTop }) return emptyList()
        val things = items.filter { it.kind == Kind.THING }.map { m.thingBy[it.uid] ?: return emptyList() }
        val rec = items.first().room.orEmpty()
        val barred = cabs.flatMap { m.subtree(it) }.map { it.uid }.toSet()
        val currentParents = (cabs.map { it.parentUid } + things.map { it.drawerUid }).toSet()
        val unsorted = m.topCabinets(rec).firstOrNull { m.isUnsorted(it) }
        return buildList {
            if (cabs.isEmpty() && currentParents != setOf(null)) add(Dest(RecordAsk.TO_HOME, "Home", 0))
            if (currentParents != setOf(unsorted?.uid ?: RecordMap.unsortedUid(rec.ifEmpty { null })))
                add(Dest(if (cabs.isEmpty() && unsorted == null) RecordAsk.TO_UNSORTED else (unsorted?.uid ?: RecordAsk.TO_UNSORTED), "Unsorted", 0))
            fun walk(c: RecordMap.Cabinet, depth: Int) {
                if (c.uid in barred) return
                if (setOf(c.uid) != currentParents) add(Dest(c.uid, m.label(c), depth))
                m.orderedCabinets(m.children(c)).forEach { walk(it, depth + 1) }
            }
            m.orderedCabinets(m.topCabinets(rec).filter { !m.isUnsorted(it) }).forEach { walk(it, 0) }
        }.filter { !(it.to == RecordAsk.TO_UNSORTED && cabs.isNotEmpty()) }
    }
}

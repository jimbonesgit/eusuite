package com.eumeter.ui.files.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * EUMETER'S RECORD, BY EUMETER'S OWN MODEL (Jim, 2026-11-20: "we want to
 * navigate whole record, anything in it"). Not its folder: the record's
 * tables, read as eumeter reads them — the house model
 * (project_house_model): rooms separate, cabinets house, home is the top of
 * the tree, Unsorted is a cabinet, a tile is where a thing is shown.
 *
 *     eumeter
 *       Home        — things housed at home (no cabinet), every kind
 *       Cabinets    — the record's cabinets, nested
 *       Unsorted
 *       Rooms       — each room: its home, cabinets, Unsorted, its rooms
 *       Tidy up     — archived, removed tiles, no tile anywhere, rooms with
 *                     no door, empty cabinets, leftovers
 *
 * Built from the record's small tables (metrics, drawers, rooms, layouts,
 * roomLayouts, removedPanels) and a tally of metricEntries, streamed out of
 * each data.json ([RecordScan]) — the record is never loaded whole. Pure
 * once the tables are in ([build]); [load] reads and caches.
 *
 * Order (feedback_no_alphabetical_navigation): where things sit — the
 * newest layout's page, row, column — then the most recently changed;
 * names only as the last tie-break.
 */
object RecordMap {

    // ── eumeter's derived uids (core-sync SyncStamp — kept identical; RecordMapTest pins them) ──
    const val HOME_UNSORTED_UID = "c0unsorted0000000000000000000000"
    const val HOME_LEGACY_UID = "c0standingnotes00000000000000000"
    private fun derived(seed: String): String {
        var h1 = -0x340d631b_7bdd_2c77L
        var h2 = 0x100000001b3L
        for (c in seed) {
            h1 = (h1 xor c.code.toLong()) * 0x100000001b3L
            h2 = (h2 + c.code.toLong()) * -0x61c8864680b583ebL
        }
        return "c0" + "%016x%016x".format(h1, h2).substring(0, 30)
    }
    fun unsortedUid(roomUid: String?) = if (roomUid.isNullOrBlank()) HOME_UNSORTED_UID else derived("unsorted-cabinet@$roomUid")
    fun legacyUid(roomUid: String?) = if (roomUid.isNullOrBlank()) HOME_LEGACY_UID else derived("default-cabinet@$roomUid")

    // ── the pieces ──

    /** A metric of any kind (a note, a to-do, a counter, an alarm, an app…). [record]: "" = main, else the room's uid. */
    data class Thing(
        val uid: String, val name: String, val type: String, val archived: Boolean, val drawerUid: String?,
        val createdAt: Long, val updatedAt: Long, val entries: Int, val lastEntryAt: Long, val untitled: Boolean,
        val record: String,
    ) {
        val changed: Long get() = maxOf(updatedAt, lastEntryAt, createdAt)
        val noun: String get() = RecordAsk.noun(type)
    }

    data class Cabinet(val uid: String, val name: String, val parentUid: String?, val record: String, val updatedAt: Long) {
        val isTop: Boolean get() = parentUid == null
    }

    data class Room(
        val uid: String, val name: String,
        /** Its folder relative to the eumeter folder ("rooms/Band", "rooms/A/rooms/B"); null when the room has none here. */
        val folder: String?,
        val archived: Boolean, val deleted: Boolean,
        /** The room it sits in (a nested room); null = the main record. */
        val parentRoom: String?,
        val updatedAt: Long,
    )

    data class Removed(val uid: String, val name: String, val kind: String, val count: Int, val removedAt: Long, val roomUid: String?)

    /** Where a tile sits in the newest layout that has one: the order things are listed in. */
    data class Spot(val page: Int, val row: Int, val col: Int, val stamp: Long) : Comparable<Spot> {
        override fun compareTo(other: Spot) = compareValuesBy(this, other, { it.page }, { it.row }, { it.col })
    }

    /** A record's raw tables, as text (a data.json's arrays) — the input of [build]. */
    class Tables(
        val metrics: String? = null, val drawers: String? = null, val rooms: String? = null,
        val layouts: String? = null, val roomLayouts: String? = null, val removedPanels: String? = null,
        /** metricUid → live entry count and newest timestamp. */
        val entries: Map<String, RecordScan.Tally> = emptyMap(),
    )

    /** A room folder's tables, with where it is. */
    class RoomFolder(val folder: String, val parentFolder: String?, val tables: Tables)

    class Model(
        val things: List<Thing>,
        val cabinets: List<Cabinet>,
        val rooms: List<Room>,
        val removed: List<Removed>,
        /** thing uid → surface key ([surfaceKey]) → its spot there. */
        private val tiles: Map<String, Map<String, Spot>>,
        /** cabinet uid → its door's spot; room uid → its door's spot. */
        private val cabinetDoors: Map<String, Spot>,
        private val roomDoors: Map<String, Spot>,
    ) {
        val thingBy = things.associateBy { it.uid }
        val cabinetBy = cabinets.associateBy { it.uid }
        val roomBy = rooms.associateBy { it.uid }
        private val kids = cabinets.groupBy { it.parentUid }

        fun hasTile(t: Thing) = tiles[t.uid].orEmpty().isNotEmpty()
        fun spotOn(t: Thing, surface: String) = tiles[t.uid]?.get(surface)
        fun hasDoor(r: Room) = r.uid in roomDoors
        fun cabinetDoor(c: Cabinet) = cabinetDoors[c.uid]
        fun roomDoor(r: Room) = roomDoors[r.uid]

        fun children(c: Cabinet) = kids[c.uid].orEmpty()
        fun topCabinets(record: String) = cabinets.filter { it.isTop && it.record == record }
        /** The cabinet chain from the top down to [uid]. */
        fun chain(uid: String): List<Cabinet> = generateSequence(cabinetBy[uid]) { c -> c.parentUid?.let { cabinetBy[it] } }.take(32).toList().reversed()
        fun subtree(c: Cabinet): List<Cabinet> = listOf(c) + children(c).flatMap { subtree(it) }
        fun thingsIn(c: Cabinet, live: Boolean = true) = things.filter { it.drawerUid == c.uid && (!live || !it.archived) }
        fun isEmpty(c: Cabinet) = subtree(c).all { d -> things.none { it.drawerUid == d.uid && !it.archived } }
        fun isUnsorted(c: Cabinet) = c.isTop && c.uid == unsortedUid(c.record.ifEmpty { null })
        fun isLegacy(c: Cabinet) = c.isTop && c.uid == legacyUid(c.record.ifEmpty { null })
        fun roomsIn(record: String) = rooms.filter { (it.parentRoom ?: "") == record && !it.deleted }

        /** "Home", "Cabinet › Drawer", "Room Band › Unsorted"… — where a thing (or cabinet) is housed, as a person says it. */
        fun whereOf(record: String, drawerUid: String?): String {
            val room = record.takeIf { it.isNotEmpty() }?.let { roomBy[it]?.name?.ifBlank { "Room" } ?: "A room" }
            val inside = drawerUid?.let { d -> chain(d).takeIf { it.isNotEmpty() }?.joinToString(" › ") { label(it) } ?: "a cabinet that's gone" } ?: "Home"
            return if (room != null) "$room › $inside" else inside
        }

        fun label(c: Cabinet) = c.name.ifBlank { if (isUnsorted(c)) "Unsorted" else if (c.isTop) "Cabinet" else "Drawer" }

        /** Things in place order: tiles on [surface] first by page/row/col, then the newest changed; names break ties. */
        fun ordered(ts: List<Thing>, surface: String): List<Thing> = ts.sortedWith(
            compareBy<Thing>({ spotOn(it, surface) == null }, { spotOn(it, surface) })
                .thenByDescending { it.changed }.thenBy { it.name.lowercase() })

        fun orderedCabinets(cs: List<Cabinet>): List<Cabinet> = cs.sortedWith(
            compareBy<Cabinet>({ cabinetDoors[it.uid] == null }, { cabinetDoors[it.uid] })
                .thenByDescending { it.updatedAt }.thenBy { it.name.lowercase() })

        fun orderedRooms(rs: List<Room>): List<Room> = rs.sortedWith(
            compareBy<Room>({ roomDoors[it.uid] == null }, { roomDoors[it.uid] })
                .thenByDescending { it.updatedAt }.thenBy { it.name.lowercase() })

        // ── tidy up ──
        val archived: List<Thing> get() = things.filter { it.archived }.sortedByDescending { it.changed }
        val noTile: List<Thing> get() = things.filter { !it.archived && !hasTile(it) }.sortedByDescending { it.changed }
        /** Rooms no door leads to (archived ones included) and folders of rooms eumeter deleted. */
        val doorless: List<Room> get() = rooms.filter { it.deleted || !hasDoor(it) }.sortedByDescending { it.updatedAt }
        /** Cabinets and drawers with nothing in them, topmost only; Unsorted (made again on demand) left out. */
        val empty: List<Cabinet> get() = cabinets.filter { c ->
            !isUnsorted(c) && isEmpty(c) && (c.parentUid?.let { p -> cabinetBy[p]?.let { !isEmpty(it) } } ?: true)
        }.sortedByDescending { it.updatedAt }
        /** Legacy "Standing notes" cabinets, untitled notes never written in, things filed in a cabinet that's gone. */
        val leftovers: List<Any> get() =
            cabinets.filter { isLegacy(it) } +
                things.filter { !it.archived && ((it.untitled && it.entries == 0) || (it.drawerUid != null && it.drawerUid !in cabinetBy)) }
                    .sortedByDescending { it.changed }
    }

    /** The surface a tile stands on: a cabinet's inside, a room's floor, or home. */
    fun surfaceKey(roomUid: String?, drawerUid: String?) = when {
        !drawerUid.isNullOrBlank() -> "d:$drawerUid"
        !roomUid.isNullOrBlank() -> "r:$roomUid"
        else -> "home"
    }

    // ── building it ──

    private fun objects(text: String?): List<JSONObject> {
        val a = text?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }
    private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k).takeIf { it.isNotBlank() }
    private fun JSONObject.dead() = !isNull("deletedAt") && optLong("deletedAt", 0) > 0
    private fun JSONObject.stamp() = optLong("updatedAt", 0L).takeIf { it > 0 } ?: optLong("createdAt", 0L)

    private fun configOf(o: JSONObject): JSONObject? = o.str("config")?.let { runCatching { JSONObject(it) }.getOrNull() }

    fun build(main: Tables, roomFolders: List<RoomFolder>, now: Long = System.currentTimeMillis()): Model {
        val things = LinkedHashMap<String, Thing>()
        val cabinets = LinkedHashMap<String, Cabinet>()
        val rooms = LinkedHashMap<String, Room>()
        val tiles = HashMap<String, HashMap<String, Spot>>()
        val cabinetDoors = HashMap<String, Spot>()
        val roomDoors = HashMap<String, Spot>()
        val tiledSurfaces = HashMap<String, MutableSet<String>>()   // thing uid → surface keys, every layout

        // every layout row there is, newest first: the first one to place a thing decides its spot
        val layoutRows = ArrayList<JSONObject>()
        layoutRows += objects(main.layouts)
        layoutRows += objects(main.roomLayouts)
        roomFolders.forEach { layoutRows += objects(it.tables.roomLayouts) }
        layoutRows.sortByDescending { it.stamp() }
        for (row in layoutRows) {
            val panels = objects(row.optJSONArray("panels")?.toString())
            val byId = panels.associateBy { it.optLong("id") }
            fun top(p: JSONObject): JSONObject {
                var cur = p; var hops = 0
                while (hops++ < 16 && !cur.isNull("parentPanelId") && cur.has("parentPanelId")) cur = byId[cur.optLong("parentPanelId")] ?: break
                return cur
            }
            val rowRoom = row.str("roomUid")
            fun spotOf(p: JSONObject) = top(p).let { t -> Spot(t.optInt("gridPage"), t.optInt("gridRow"), t.optInt("gridCol"), row.stamp()) }
            fun surfaceOf(p: JSONObject) = top(p).let { t -> surfaceKey(t.str("roomUid") ?: rowRoom, t.str("drawerUid")) }
            for (p in panels) {
                p.str("doorRoomUid")?.let { roomDoors.putIfAbsent(it, spotOf(p)) }
                runCatching { JSONObject(p.optString("displayConfig", "{}")).optString("drawerDoorFor", "") }.getOrNull()
                    ?.takeIf { it.isNotBlank() }?.let { cabinetDoors.putIfAbsent(it, spotOf(p)) }
            }
            for (link in objects(row.optJSONArray("panelMetrics")?.toString())) {
                val uid = link.str("metricUid") ?: continue
                val p = byId[link.optLong("panelId")] ?: continue
                val s = surfaceOf(p)
                tiles.getOrPut(uid) { HashMap() }.putIfAbsent(s, spotOf(p))
                tiledSurfaces.getOrPut(uid) { HashSet() } += s
            }
        }

        fun addThings(t: Tables, record: (JSONObject) -> String) {
            for (o in objects(t.metrics)) {
                if (o.dead()) continue
                val uid = o.str("uid") ?: continue
                val cfg = configOf(o)
                val drawer = o.str("drawerUid") ?: cfg?.optString("drawerUid")?.takeIf { it.isNotBlank() }
                val tally = t.entries[uid]
                things[uid] = Thing(uid, o.optString("name"), o.optString("inputType"), o.optBoolean("isArchived", false), drawer,
                    o.optLong("createdAt"), o.optLong("updatedAt"), tally?.count ?: 0, tally?.newest ?: 0L,
                    cfg?.optBoolean("untitled", false) == true, record(o))
            }
        }
        fun addCabinets(t: Tables, record: String?) {
            val rows = objects(t.drawers).filter { !it.dead() && it.str("uid") != null }
            val byUid = rows.associateBy { it.str("uid")!! }
            fun topOf(o: JSONObject): JSONObject {
                var cur = o; var hops = 0
                while (hops++ < 32) cur = cur.str("parentUid")?.let { byUid[it] } ?: break
                return cur
            }
            for (o in rows) {
                val uid = o.str("uid")!!
                cabinets[uid] = Cabinet(uid, o.optString("name"), o.str("parentUid"), record ?: topOf(o).str("roomUid").orEmpty(), o.stamp())
            }
        }

        // the rooms: the main record's rows, then each folder's own row (a shared room's lives only there)
        val folderOf = HashMap<String, RoomFolder>()
        for (f in roomFolders) objects(f.tables.rooms).firstOrNull { !it.dead() }?.str("uid")?.let { folderOf[it] = f }
        val folderUid = folderOf.entries.associate { it.value.folder to it.key }
        for (o in objects(main.rooms)) {
            val uid = o.str("uid") ?: continue
            val f = folderOf[uid]
            rooms[uid] = Room(uid, o.optString("name"), f?.folder, o.optBoolean("isArchived", false), o.dead(),
                f?.parentFolder?.let { folderUid[it] } ?: o.str("parentRoomUid"), o.stamp())
        }
        for ((uid, f) in folderOf) if (uid !in rooms) {
            val o = objects(f.tables.rooms).first { it.str("uid") == uid }
            rooms[uid] = Room(uid, o.optString("name").ifBlank { f.folder.substringAfterLast('/') }, f.folder, o.optBoolean("isArchived", false),
                false, f.parentFolder?.let { folderUid[it] } ?: o.str("parentRoomUid"), o.stamp())
        }
        // a folder whose room row is a tombstone in the main record and has none of its own: left behind
        for (f in roomFolders) {
            if (f.folder in folderUid) continue
            val o = objects(f.tables.rooms).firstOrNull() ?: continue
            val uid = o.str("uid") ?: continue
            if (uid !in rooms) rooms[uid] = Room(uid, o.optString("name").ifBlank { f.folder.substringAfterLast('/') }, f.folder, false, true,
                f.parentFolder?.let { folderUid[it] }, o.stamp())
        }
        val deadFolderRooms = rooms.values.filter { it.deleted }.map { it.uid }.toSet()

        // MAIN RECORD: cabinets by their top cabinet's roomUid (an in-record room's), things by housing, then by tiles
        addCabinets(main, null)
        addThings(main) { o ->
            val drawer = o.str("drawerUid") ?: configOf(o)?.optString("drawerUid")?.takeIf { it.isNotBlank() }
            val cab = drawer?.let { cabinets[it] }
            when {
                cab != null -> cab.record
                drawer != null -> ""
                else -> {
                    // on the floor: a thing whose every tile stands in one room belongs to that room (roomOwned)
                    val surfaces = tiledSurfaces[o.str("uid")].orEmpty()
                    val roomsOf = surfaces.map { s -> if (s.startsWith("r:")) s.removePrefix("r:") else "" }.toSet()
                    roomsOf.singleOrNull()?.takeIf { it.isNotEmpty() && it in rooms } ?: ""
                }
            }
        }
        // EACH ROOM FOLDER: everything in it is the room's (its own record) — a live room only
        for ((uid, f) in folderOf) {
            if (uid in deadFolderRooms) continue
            addCabinets(f.tables, uid)
            addThings(f.tables) { uid }
        }

        val removed = objects(main.removedPanels)
            .filter { it.isNull("deletedAt") && it.isNull("restoredAt") && now - it.optLong("removedAt") < 30L * 24 * 3600_000 }
            .sortedByDescending { it.optLong("removedAt") }
            .map { o ->
                val kind = o.optString("kind").let { k -> if (k != "door") k else if (o.optString("sig").startsWith("drawer:")) "cabinet door" else "room door" }
                val name = o.optString("name").let { n -> when {
                    n == "Door" && o.optString("kind") == "door" -> kind.replaceFirstChar { it.uppercase() }
                    n.isBlank() || (n == "Panel" && o.optString("kind") == "panel") -> "Tile"
                    else -> n
                } }
                Removed(o.optString("uid"), name, kind.replace("panel", "tile"), o.optInt("count"), o.optLong("removedAt"), o.str("roomUid"))
            }

        return Model(things.values.toList(), cabinets.values.toList(), rooms.values.toList(), removed, tiles, cabinetDoors, roomDoors)
    }

    // ── reading it from the folder ──

    private val MAIN_ARRAYS = setOf("metrics", "drawers", "rooms", "layouts", "roomLayouts", "removedPanels")
    private val ROOM_ARRAYS = setOf("metrics", "drawers", "rooms", "roomLayouts")
    private val ENTRIES = mapOf("metricEntries" to RecordScan.TallySpec("metricUid", "timestamp"))

    fun tablesOf(access: RecordAccess, rel: String, arrays: Set<String>): Tables? {
        val res = access.open(rel)?.use { RecordScan.scan(it.bufferedReader(), arrays, ENTRIES) } ?: return null
        val a = res.arrays
        return Tables(a["metrics"], a["drawers"], a["rooms"], a["layouts"], a["roomLayouts"], a["removedPanels"], res.tallies["metricEntries"].orEmpty())
    }

    /** Every room folder, nested ones too (rooms/A/rooms/B), to a depth of 8. */
    fun roomFolders(access: RecordAccess, under: String = "rooms", parent: String? = null, depth: Int = 1): List<Pair<String, String?>> {
        if (depth > 8) return emptyList()
        return access.list(under).orEmpty().filter { it.isDir && !it.name.startsWith(".") }.flatMap { d ->
            val f = "$under/${d.name}"
            val own = if (access.list(f).orEmpty().any { it.name == "data.json" }) listOf(f to parent) else emptyList()
            own + roomFolders(access, "$f/rooms", f, depth + 1)
        }
    }

    private class Cached(val stamp: String, val model: Model)
    @Volatile private var cached: Cached? = null

    private fun stampOf(access: RecordAccess, folders: List<Pair<String, String?>>): String =
        (listOf("") + folders.map { it.first }).joinToString("|") { dir ->
            access.list(dir).orEmpty().firstOrNull { it.name == "data.json" }?.let { "$dir:${it.size}:${it.modified}" } ?: "$dir:-"
        }

    /** The record as it is now (cached until a data.json changes). Reads files: call off the main thread. */
    fun load(access: RecordAccess): Model {
        val folders = roomFolders(access)
        val stamp = stampOf(access, folders)
        cached?.takeIf { it.stamp == stamp }?.let { return it.model }
        val main = tablesOf(access, "data.json", MAIN_ARRAYS) ?: Tables()
        val rooms = folders.mapNotNull { (f, p) -> tablesOf(access, "$f/data.json", ROOM_ARRAYS)?.let { RoomFolder(f, p, it) } }
        val m = build(main, rooms)
        cached = Cached(stamp, m)
        return m
    }

    /** The last model read, without looking (a first frame). */
    val last: Model? get() = cached?.model
}

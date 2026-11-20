package com.eumeter.ui.files.core

import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.ui.files.core.RecordAsk.Item
import com.eumeter.ui.files.core.RecordAsk.Kind
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

/** Fixture records only — never a real one. */
class RecordMapTest {

    private val now = 1_800_000_000_000L
    private val ROOM = "room-band-uid"
    private val DEAD = "room-old-uid"
    private val GONE = "room-gone-uid"
    private val NESTED = "room-inner-uid"

    private fun metric(uid: String, name: String, type: String = "NOTE", drawer: String? = null, archived: Boolean = false,
                       updated: Long = 1000, config: JSONObject? = null) = JSONObject()
        .put("uid", uid).put("name", name).put("inputType", type).put("isArchived", archived)
        .put("drawerUid", drawer ?: JSONObject.NULL).put("createdAt", 10).put("updatedAt", updated)
        .put("config", config?.toString() ?: JSONObject.NULL).put("deletedAt", JSONObject.NULL)

    private fun drawer(uid: String, name: String, parent: String? = null, room: String? = null) = JSONObject()
        .put("uid", uid).put("name", name).put("parentUid", parent ?: JSONObject.NULL).put("roomUid", room ?: JSONObject.NULL)
        .put("deletedAt", JSONObject.NULL).put("updatedAt", 5)

    private fun panel(id: Long, page: Int, row: Int, col: Int, drawerUid: String? = null, roomUid: String? = null,
                      doorRoom: String? = null, cabinetDoor: String? = null, parent: Long? = null) = JSONObject()
        .put("id", id).put("gridPage", page).put("gridRow", row).put("gridCol", col)
        .put("drawerUid", drawerUid ?: JSONObject.NULL).put("roomUid", roomUid ?: JSONObject.NULL)
        .put("parentPanelId", parent ?: JSONObject.NULL)
        .put("displayConfig", JSONObject().apply { cabinetDoor?.let { put("drawerDoorFor", it) } }.toString())
        .apply { doorRoom?.let { put("doorRoomUid", it) } }

    private fun link(panel: Long, uid: String) = JSONObject().put("panelId", panel).put("metricUid", uid).put("position", 0)

    private fun entry(uid: String, metric: String, ts: Long, dead: Boolean = false) = JSONObject()
        .put("uid", uid).put("metricUid", metric).put("timestamp", ts).put("value", "{\"x\":[1,2,\"]\"]}")
        .put("deletedAt", if (dead) 99 else JSONObject.NULL)

    private fun arr(vararg o: JSONObject) = JSONArray().apply { o.forEach { put(it) } }

    /** The main record: home things, a cabinet with a drawer, Unsorted, the legacy cabinet, rooms. */
    private fun mainRecord() = JSONObject()
        .put("version", 2)
        .put("pulses", arr(JSONObject().put("x", "{[\"")))
        .put("metrics", arr(
            metric("m-walk", "Walks", "BOOLEAN", updated = 500),
            metric("m-diary", "Diary", updated = 400),
            metric("m-loose", "Loose idea", updated = 900),                       // at home, no tile
            metric("m-plan", "Plan", drawer = "c-work"),
            metric("m-deep", "Deep", drawer = "d-sub"),
            metric("m-unsorted", "Stray", drawer = SyncStamp.HOME_UNSORTED_UID),
            metric("m-old", "Old test", "NUMERIC", archived = true, updated = 300),
            metric("m-untitled", "Untitled note", config = JSONObject().put("untitled", true)),
            metric("m-orphan", "Lost", drawer = "c-vanished"),
            metric("m-floor", "Room floor thing", "INTEGER"),                       // tiles only in the in-record room
            metric("m-gone", "Deleted", "NUMERIC").put("deletedAt", 77),
        ))
        .put("metricEntries", arr(
            entry("e1", "m-walk", 2000), entry("e2", "m-walk", 3000), entry("e3", "m-walk", 9000, dead = true),
            entry("e4", "m-diary", 1500),
        ))
        .put("drawers", arr(
            drawer("c-work", "Work"), drawer("d-sub", "Sub", parent = "c-work"),
            drawer("c-empty", "Nothing here"),
            drawer(SyncStamp.HOME_UNSORTED_UID, "Unsorted"),
            drawer(SyncStamp.HOME_CABINET_UID, "Standing notes"),
            drawer("c-inroom", "Room cabinet", room = "room-personal"),
        ))
        .put("rooms", arr(
            JSONObject().put("uid", ROOM).put("name", "Band").put("deletedAt", JSONObject.NULL).put("updatedAt", 50),
            JSONObject().put("uid", DEAD).put("name", "Old test room").put("isArchived", true).put("deletedAt", JSONObject.NULL).put("updatedAt", 40),
            JSONObject().put("uid", GONE).put("name", "Gone").put("deletedAt", 123).put("updatedAt", 30),
            JSONObject().put("uid", "room-personal").put("name", "Personal").put("deletedAt", JSONObject.NULL).put("updatedAt", 20),
        ))
        .put("layouts", arr(
            // an older device's layout: the diary first
            JSONObject().put("writerId", "old").put("updatedAt", 10)
                .put("panels", arr(panel(1, 0, 0, 0), panel(2, 0, 0, 2)))
                .put("panelMetrics", arr(link(1, "m-diary"), link(2, "m-walk"))),
            // the newest: walks before the diary; a compound holding the diary; doors
            JSONObject().put("writerId", "new").put("updatedAt", 20)
                .put("panels", arr(panel(1, 0, 0, 0), panel(2, 0, 2, 0), panel(3, 0, 0, 0, parent = 2),
                    panel(4, 0, 4, 0, doorRoom = ROOM), panel(5, 1, 0, 0, cabinetDoor = "c-work"),
                    panel(6, 0, 0, 0, drawerUid = "c-work"), panel(7, 0, 6, 0, doorRoom = "room-personal")))
                .put("panelMetrics", arr(link(1, "m-walk"), link(3, "m-diary"), link(6, "m-plan"))),
        ))
        .put("roomLayouts", arr(
            JSONObject().put("writerId", "new").put("roomUid", "room-personal").put("updatedAt", 20)
                .put("panels", arr(panel(1, 0, 0, 0, roomUid = "room-personal")))
                .put("panelMetrics", arr(link(1, "m-floor"))),
        ))
        .put("removedPanels", arr(
            JSONObject().put("uid", "rp1").put("name", "Panel").put("kind", "panel").put("count", 2).put("removedAt", now - 3600_000)
                .put("deletedAt", JSONObject.NULL).put("restoredAt", JSONObject.NULL),
            JSONObject().put("uid", "rp-old").put("name", "Ancient").put("kind", "drawer").put("removedAt", now - 40L * 24 * 3600_000)
                .put("deletedAt", JSONObject.NULL).put("restoredAt", JSONObject.NULL),
        ))

    private fun roomRecord(uid: String, name: String, metrics: JSONArray = JSONArray(), drawers: JSONArray = JSONArray()) = JSONObject()
        .put("kind", "eumeter-room-data")
        .put("rooms", arr(JSONObject().put("uid", uid).put("name", name).put("deletedAt", JSONObject.NULL)))
        .put("metrics", metrics).put("drawers", drawers)
        .put("metricEntries", arr(entry("re1", "rm-song", 10)))

    /** An in-memory eumeter folder. */
    private class Fake(val files: Map<String, String>) : RecordAccess {
        override fun open(rel: String): InputStream? = files[rel]?.let { ByteArrayInputStream(it.toByteArray()) }
        override fun list(rel: String): List<RecordAccess.Child>? {
            val pre = if (rel.isEmpty()) "" else "$rel/"
            val under = files.keys.filter { it.startsWith(pre) }.map { it.removePrefix(pre) }
            if (under.isEmpty()) return null
            return under.map { it.substringBefore('/') }.distinct().map { n ->
                val dir = under.any { it.startsWith("$n/") }
                RecordAccess.Child(n, dir, if (dir) 0 else files["$pre$n"]!!.length.toLong(), 1)
            }
        }
    }

    private fun folder() = Fake(mapOf(
        "data.json" to mainRecord().toString(2),
        "rooms/Band/data.json" to roomRecord(ROOM, "Band",
            arr(metric("rm-song", "Songs", "STRING"), metric("rm-note", "Setlist", drawer = "rc-gigs")),
            arr(drawer("rc-gigs", "Gigs", room = ROOM), drawer(RecordMap.unsortedUid(ROOM), "Unsorted", room = ROOM))).toString(),
        "rooms/Band/rooms/Inner/data.json" to roomRecord(NESTED, "Inner").toString(),
        "rooms/Old/data.json" to roomRecord(DEAD, "Old test room").toString(),
        "rooms/Gone/data.json" to roomRecord(GONE, "Gone").toString(),
        "cabinets/Diary.md" to "x",
    ))

    private fun model() = RecordMap.build(
        RecordMap.tablesOf(folder(), "data.json", setOf("metrics", "drawers", "rooms", "layouts", "roomLayouts", "removedPanels"))!!,
        RecordMap.roomFolders(folder()).map { (f, p) -> RecordMap.RoomFolder(f, p, RecordMap.tablesOf(folder(), "$f/data.json", setOf("metrics", "drawers", "rooms", "roomLayouts"))!!) },
        now,
    )

    @Test fun derivedUidsMatchEumeters() {
        assertEquals(SyncStamp.HOME_UNSORTED_UID, RecordMap.unsortedUid(null))
        assertEquals(SyncStamp.HOME_CABINET_UID, RecordMap.legacyUid(null))
        assertEquals(SyncStamp.unsortedCabinetUid("abc"), RecordMap.unsortedUid("abc"))
        assertEquals(SyncStamp.defaultCabinetUid("abc"), RecordMap.legacyUid("abc"))
    }

    @Test fun scanTalliesEntriesWithoutKeepingThem() {
        val r = RecordScan.scan(mainRecord().toString().reader(), setOf("rooms"), mapOf("metricEntries" to RecordScan.TallySpec("metricUid", "timestamp")))
        assertEquals(4, JSONArray(r.arrays["rooms"]).length())
        assertNull(r.arrays["metricEntries"])
        val t = r.tallies["metricEntries"]!!
        assertEquals(2, t["m-walk"]!!.count)              // the tombstoned one isn't counted
        assertEquals(3000L, t["m-walk"]!!.newest)
        assertEquals(1, t["m-diary"]!!.count)
    }

    @Test fun homeHoldsEveryKindHousedAtHomeInTileOrder() {
        val m = model()
        val home = RecordNav.rows(m, RecordNav.home("")).map { it.key }
        // newest layout: walks (0,0) before the diary (inside the compound at row 2); untiled things after, newest first
        assertEquals(listOf("t:m-walk", "t:m-diary", "t:m-untitled", "t:m-loose"), home)
        assertFalse("archived things are not at home", "t:m-old" in home)
        assertFalse("a deleted metric is nowhere", m.thingBy.containsKey("m-gone"))
        assertFalse("a room's floor thing is the room's", "t:m-floor" in home)
        assertEquals("room-personal", m.thingBy["m-floor"]!!.record)
        assertEquals(2, m.thingBy["m-walk"]!!.entries)
    }

    /** SHOWN THE WAY HOME IS (2026-11-20): the top lists what home holds — things, each cabinet (Unsorted
     *  too), each room — in home's order; no Home, Cabinets or Rooms screen between. */
    @Test fun topIsWhatHomeHoldsInHomesOrder() {
        val m = model()
        val top = RecordNav.rows(m, RecordNav.TOP)
        val keys = top.map { it.key }
        assertFalse("no Cabinets or Rooms node", top.any { it.title == "Cabinets" || it.title == "Rooms" || it.title == "Home" })
        // by where each tile and door stands: walks (0,0), diary (0,2), Band's door (0,4), Personal's (0,6), Work's door (page 1)
        assertEquals(listOf("t:m-walk", "t:m-diary", "r:$ROOM", "r:room-personal", "c:c-work"), keys.take(5))
        // then what has no tile or door: things, cabinets (Unsorted among them), rooms; Tidy up last
        assertEquals(listOf("t:m-untitled", "t:m-loose"), keys.drop(5).take(2))
        assertEquals(setOf("c:c-empty", "c:" + SyncStamp.HOME_UNSORTED_UID, "c:" + SyncStamp.HOME_CABINET_UID), keys.drop(7).take(3).toSet())
        assertEquals("r:$DEAD", keys[10])
        assertEquals("Tidy up", top.last().title)
        assertFalse("archived things are not at home", "t:m-old" in keys)
        assertFalse("a room's cabinet isn't the main record's", "c:c-inroom" in keys)
        assertFalse("a deleted room is not at home", "r:$GONE" in keys)
        assertFalse("a nested room is inside its room", "r:$NESTED" in keys)
        assertTrue("nothing folded: few cabinets and rooms", top.none { it.group != null || it.kind == RecordNav.RowKind.GROUP })
        // entering a cabinet: its drawers, then its things
        assertEquals(listOf("c:d-sub", "t:m-plan"), RecordNav.rows(m, RecordNav.cab("c-work")).map { it.key })
        // up from a top cabinet is home (its record's place), not a Cabinets list
        assertEquals(RecordNav.TOP, RecordNav.parent(m, RecordNav.cab("c-work")))
        assertEquals(RecordNav.TOP, RecordNav.parent(m, RecordNav.cab(SyncStamp.HOME_UNSORTED_UID)))
        assertEquals(RecordNav.cab("c-work"), RecordNav.parent(m, RecordNav.cab("d-sub")))
    }

    /** Many cabinets (or rooms) gather in one inline section that opens in place — never a second screen. */
    @Test fun manyCabinetsFoldInline() {
        val base = model()
        val many = (1..RecordNav.FOLD_AT + 1).map { RecordMap.Cabinet("cx$it", "Cab $it", null, "", it.toLong()) }
        val m = RecordMap.Model(base.things, base.cabinets + many, base.rooms, base.removed, emptyMap(), emptyMap(), emptyMap())
        val top = RecordNav.rows(m, RecordNav.TOP)
        val header = top.single { it.kind == RecordNav.RowKind.GROUP }
        assertEquals("Cabinets", header.title)
        val members = top.filter { it.group == header.key }
        assertEquals(base.topCabinets("").size + many.size, members.size)
        assertTrue(members.all { it.kind == RecordNav.RowKind.CABINET })
        assertTrue("rooms are few: shown directly", top.any { it.key == "r:$ROOM" && it.group == null })
        // closed: only the header shows; open: its rows, in place right after it
        val closed = RecordNav.visible(top, emptySet())
        assertTrue(closed.none { it.group != null } && header in closed)
        val open = RecordNav.visible(top, setOf(header.key))
        assertEquals(top.size, open.size)
        assertEquals(open.indexOf(header) + 1, open.indexOfFirst { it.group == header.key })
    }

    @Test fun roomsHaveTheSameStructureInsideAndNest() {
        val m = model()
        // a room's place: what its home holds, the same way — its things, its cabinets (Unsorted too), its rooms
        val band = RecordNav.rows(m, RecordNav.room(ROOM)).map { it.key }
        assertEquals(setOf("t:rm-song", "c:rc-gigs", "c:" + RecordMap.unsortedUid(ROOM), "r:$NESTED"), band.toSet())
        assertEquals(1, m.thingBy["rm-song"]!!.entries)
        assertEquals(RecordNav.room(ROOM), RecordNav.parent(m, RecordNav.room(NESTED)))
        assertEquals(RecordNav.TOP, RecordNav.parent(m, RecordNav.room(ROOM)))
        assertEquals(listOf("eumeter", "Band", "Inner"), RecordNav.crumbs(m, RecordNav.room(NESTED)).map { it.first })
        assertEquals(RecordNav.room(ROOM), RecordNav.parent(m, RecordNav.cab("rc-gigs")))
        // the old separate lists still answer a remembered place
        assertEquals(listOf("r:$NESTED"), RecordNav.rows(m, RecordNav.rooms(ROOM)).map { it.key })
    }

    @Test fun tidyUpFindsForgottenThings() {
        val m = model()
        assertEquals(listOf("m-old"), m.archived.map { it.uid })
        assertTrue(m.noTile.map { it.uid }.containsAll(listOf("m-loose", "m-deep", "m-unsorted", "rm-song")))
        assertFalse(m.noTile.any { it.uid == "m-walk" || it.uid == "m-diary" || it.uid == "m-floor" })
        val doorless = m.doorless.map { it.uid }.toSet()
        assertEquals(setOf(DEAD, GONE, NESTED), doorless)
        assertTrue(m.roomBy[GONE]!!.deleted)
        val gone = RecordNav.rows(m, "tidy:doorless").first { it.key == "r:$GONE" }
        assertNull("a left-behind folder can't be asked about", gone.item)
        assertNull(gone.opens)
        assertTrue(m.empty.map { it.uid }.containsAll(listOf("c-empty", "c-inroom", SyncStamp.HOME_CABINET_UID)))
        assertFalse("Unsorted is made again on demand: never listed as empty", m.empty.any { m.isUnsorted(it) })
        val left = RecordNav.rows(m, "tidy:leftover").map { it.key }.toSet()
        assertEquals(setOf("c:" + SyncStamp.HOME_CABINET_UID, "t:m-untitled", "t:m-orphan"), left)
        assertEquals(listOf("rp1"), m.removed.map { it.uid })          // the 40-day-old one has expired
        assertEquals("Tile", m.removed.single().name)
    }

    @Test fun whatASelectionCanDo() {
        val m = model()
        val walk = RecordNav.thingItem(m.thingBy["m-walk"]!!)
        val old = RecordNav.thingItem(m.thingBy["m-old"]!!)
        val acts = RecordNav.acts(m, listOf(walk))
        assertTrue(RecordNav.Act.OPEN_IN_EUMETER in acts && RecordNav.Act.RENAME in acts && RecordNav.Act.ARCHIVE in acts)
        assertTrue(RecordNav.Act.UNARCHIVE in RecordNav.acts(m, listOf(old)))
        assertFalse(RecordNav.Act.ARCHIVE in RecordNav.acts(m, listOf(walk, old)))
        // a selection across records can't be moved; a top cabinet can't be moved
        val song = RecordNav.thingItem(m.thingBy["rm-song"]!!)
        assertTrue(RecordNav.destinations(m, listOf(walk, song)).isEmpty())
        assertTrue(RecordNav.destinations(m, listOf(RecordNav.cabinetItem(m, m.cabinetBy["c-work"]!!))).isEmpty())
        // a home thing: Unsorted and the cabinets, not Home (it's there)
        val dest = RecordNav.destinations(m, listOf(walk)).map { it.to }
        assertFalse(RecordAsk.TO_HOME in dest)
        assertTrue(dest.containsAll(listOf(SyncStamp.HOME_UNSORTED_UID, "c-work", "d-sub", "c-empty")))
        assertFalse("another record's cabinet is never offered", "c-inroom" in dest)
        // a drawer: never into itself or below itself, never home
        val sub = RecordNav.destinations(m, listOf(RecordNav.cabinetItem(m, m.cabinetBy["d-sub"]!!))).map { it.to }
        assertFalse("d-sub" in sub || "c-work" in sub || RecordAsk.TO_HOME in sub)
        assertTrue("c-empty" in sub)
        // the left-behind room: delete is offered only for live things (no item to ask about)
        assertTrue(RecordNav.Act.DELETE in RecordNav.acts(m, listOf(RecordNav.roomItem(m.roomBy[DEAD]!!))))
    }

    @Test fun asksCarryAndVet() {
        val items = listOf(Item(Kind.THING, "a", null, "A “quoted” & odd/name"), Item(Kind.ROOM, "r", "ignored", "Room"))
        val req = RecordAsk.Request(RecordAsk.DELETE, items)
        val link = RecordAsk.link(req)
        val back = RecordAsk.request(com.eumeter.common.EuLink.parse(link.format()))
        assertNotNull(back)
        assertEquals(RecordAsk.DELETE, back!!.op)
        assertEquals("A “quoted” & odd/name", back.items[0].name)
        assertNull("a room carries no record", back.items[1].room)
        assertEquals(back, RecordAsk.request(RecordAsk.DELETE) { RecordAsk.args(req)[it] })
        // the old delete asks are not this
        assertNull(RecordAsk.request(com.eumeter.common.EuLink.parse("eu://eumeter/note/x?do=delete")))
        assertEquals(link.format(), EumeterAsks.askLink(RecordAsk.DELETE, RecordAsk.args(req))!!.format())

        fun vet(op: String, vararg i: Item, to: String? = null) = RecordAsk.vet(RecordAsk.Request(op, i.toList(), to))
        val t = Item(Kind.THING, "t"); val c = Item(Kind.CABINET, "c"); val r = Item(Kind.ROOM, "r")
        assertEquals("rename-one", vet(RecordAsk.RENAME, t, c, to = "x"))
        assertEquals("no-name", vet(RecordAsk.RENAME, t, to = " "))
        assertNull(vet(RecordAsk.RENAME, r, to = "New"))
        assertEquals("rooms-dont-move", vet(RecordAsk.MOVE, r, to = "c"))
        assertEquals("one-record", vet(RecordAsk.MOVE, t, Item(Kind.THING, "u", "room"), to = "c"))
        assertEquals("cabinet-home", vet(RecordAsk.MOVE, c, to = RecordAsk.TO_HOME))
        assertEquals("into-itself", vet(RecordAsk.MOVE, c, to = "c"))
        assertEquals("things-only", vet(RecordAsk.ARCHIVE, c))
        assertEquals("named-twice", vet(RecordAsk.DELETE, t, t))
        assertEquals("nothing-named", vet(RecordAsk.DELETE))
        assertEquals("unknown-op", vet("wipe", t))
        assertNull(RecordAsk.request(RecordAsk.DELETE) { if (it == RecordAsk.ARG_ITEMS) "[]" else null })
    }

    @Test fun eumetersWordsNameEveryThingAndWhatsMissing() {
        val found = (1..14).map { RecordAsk.Found(Item(Kind.ROOM, "r$it", null, "Room $it"), "room") }
        val a = RecordAsk.ask(RecordAsk.DELETE, found, missing = 2)
        assertTrue(a.destructive)
        assertEquals("Delete 14", a.confirm)
        assertTrue(a.body.contains("“Room 12”") && !a.body.contains("“Room 13”") && a.body.contains("and 2 more"))
        assertTrue(a.body.contains("2 named things aren't here any more"))
        assertTrue(a.body.contains("every device"))
        val leave = RecordAsk.ask(RecordAsk.DELETE, listOf(RecordAsk.Found(Item(Kind.ROOM, "r"), "room", sharedWithYou = true)))
        assertEquals("Leave", leave.confirm)
        assertFalse(RecordAsk.ask(RecordAsk.MOVE, found.take(1), toLabel = "Work").destructive)
    }
}

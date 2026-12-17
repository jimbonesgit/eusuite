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

    /** BY KIND (2026-11-21, docs/EUFILES_RECORD_OPS.md §7.3): the top lists what home holds — cabinets,
     *  rooms, notes, tracking… each under its header, home's order inside each; no Home, Cabinets or Rooms
     *  SCREEN between. */
    @Test fun topIsWhatHomeHoldsGroupedByKindInHomesOrder() {
        val m = model()
        val top = RecordNav.rows(m, RecordNav.TOP)
        val keys = top.map { it.key }
        assertFalse("no Home node", top.any { it.kind == RecordNav.RowKind.PLACE && it.title == "Home" })
        assertEquals(listOf("Cabinets", "Rooms", "Notes & to-dos", "Tracking"),
            top.filter { it.kind == RecordNav.RowKind.SECTION }.map { it.title })
        fun under(title: String): List<String> {
            val at = top.indexOfFirst { it.kind == RecordNav.RowKind.SECTION && it.title == title }
            return top.drop(at + 1).takeWhile { it.kind != RecordNav.RowKind.SECTION && it.kind != RecordNav.RowKind.PLACE }.map { it.key }
        }
        // cabinets: Work's door first (it has one), then the doorless ones (Unsorted among them)
        assertEquals("c:c-work", under("Cabinets").first())
        assertEquals(setOf("c:c-work", "c:c-empty", "c:" + SyncStamp.HOME_UNSORTED_UID, "c:" + SyncStamp.HOME_CABINET_UID), under("Cabinets").toSet())
        // rooms by their doors (Band's at (0,4), Personal's at (0,6)), the doorless one after
        assertEquals(listOf("r:$ROOM", "r:room-personal", "r:$DEAD"), under("Rooms"))
        // notes: the tiled diary first, then the untiled newest first
        assertEquals(listOf("t:m-diary", "t:m-untitled", "t:m-loose"), under("Notes & to-dos"))
        assertEquals(listOf("t:m-walk"), under("Tracking"))
        assertEquals("Tidy up", top.last().title)
        assertFalse("archived things are not at home", "t:m-old" in keys)
        assertFalse("a room's cabinet isn't the main record's", "c:c-inroom" in keys)
        assertFalse("a deleted room is not at home", "r:$GONE" in keys)
        assertFalse("a nested room is inside its room", "r:$NESTED" in keys)
        // a note's line: its versions, and "edited"; a counter's: its kind and entries, and "last"
        val diary = top.single { it.key == "t:m-diary" }
        assertEquals(listOf("1 version"), diary.facts); assertEquals("edited", diary.whenWord)
        val walk = top.single { it.key == "t:m-walk" }
        assertEquals(listOf("Yes / no", "2 entries"), walk.facts); assertEquals("last", walk.whenWord)
        // entering a cabinet: its drawers, then its things — two kinds, so each under its header
        assertEquals(listOf("s:cab:c-work:CABINETS", "c:d-sub", "s:cab:c-work:NOTES", "t:m-plan"), RecordNav.rows(m, RecordNav.cab("c-work")).map { it.key })
        assertEquals("Drawers", RecordNav.rows(m, RecordNav.cab("c-work")).first().title)
        // one kind only: no header at all
        assertEquals(listOf("t:m-deep"), RecordNav.rows(m, RecordNav.cab("d-sub")).map { it.key })
        // up from a top cabinet is home (its record's place), not a Cabinets list
        assertEquals(RecordNav.TOP, RecordNav.parent(m, RecordNav.cab("c-work")))
        assertEquals(RecordNav.TOP, RecordNav.parent(m, RecordNav.cab(SyncStamp.HOME_UNSORTED_UID)))
        assertEquals(RecordNav.cab("c-work"), RecordNav.parent(m, RecordNav.cab("d-sub")))
    }

    /**
     * THE BLUETOOTH TILES (Jim, 2026-11-21: "tiny icons for control like bluetooth at the top burying
     * anything meaningful"): home's first row is controls, but the list leads with what is kept; the
     * controls fold, closed, at the end — still there to archive or delete.
     */
    @Test fun homeOnlyControlsFoldLastEvenWhenTheyLeadHome() {
        fun t(uid: String, type: String, changed: Long = 1) = RecordMap.Thing(uid, uid, type, false, null, 1, changed, 3, changed, false, "")
        fun spot(row: Int, col: Int) = RecordMap.Spot(0, row, col, 1)
        val m = RecordMap.Model(
            things = listOf(t("bluetooth", "WIDGET"), t("torch", "WIDGET"), t("gap", "SPACER"), t("journal", "NOTE"),
                t("weight", "NUMERIC"), t("wake", "ALARM"), t("todo", "TODO", changed = 50)),
            cabinets = emptyList(), rooms = emptyList(), removed = emptyList(),
            tiles = mapOf("bluetooth" to mapOf("home" to spot(0, 0)), "torch" to mapOf("home" to spot(0, 1)),
                "gap" to mapOf("home" to spot(0, 2)), "journal" to mapOf("home" to spot(2, 0)),
                "weight" to mapOf("home" to spot(3, 0)), "wake" to mapOf("home" to spot(1, 0))),
            cabinetDoors = emptyMap(), roomDoors = emptyMap(),
        )
        val rows = RecordNav.rows(m, RecordNav.TOP)
        val shown = RecordNav.visible(rows, emptySet()).filter { it.kind != RecordNav.RowKind.PLACE }
        assertEquals(listOf("Notes & to-dos", "t:journal", "t:todo", "Tracking", "t:weight", "Alarms, timers & reminders", "t:wake", "On home only"),
            shown.map { if (it.kind == RecordNav.RowKind.THING) it.key else it.title })
        val fold = rows.single { it.kind == RecordNav.RowKind.GROUP }
        assertEquals(listOf("t:bluetooth", "t:torch", "t:gap"), rows.filter { it.group == fold.key }.map { it.key })
        assertTrue("a control's line names it and nothing else", rows.single { it.key == "t:bluetooth" }.let { it.facts == listOf("App") && it.whenWord == null })
        // opened in place, right after its header
        val open = RecordNav.visible(rows, setOf(fold.key))
        assertEquals(open.indexOf(fold) + 1, open.indexOfFirst { it.key == "t:bluetooth" })
    }

    @Test fun roomsHaveTheSameStructureInsideAndNest() {
        val m = model()
        // a room's place: what its home holds, the same way — its things, its cabinets (Unsorted too), its rooms
        val band = RecordNav.rows(m, RecordNav.room(ROOM)).filter { it.item != null }.map { it.key }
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
        assertEquals("a deleted room is eumeter's Deleted rooms' to show, not a row nothing can be done with", setOf(DEAD, NESTED), doorless)
        assertTrue(m.roomBy[GONE]!!.deleted)
        // Deleted rooms can be found here and put back from here, and nothing else can be asked of one
        val gone = RecordNav.rows(m, "tidy:rooms").single { it.item?.uid == GONE }
        assertEquals(listOf(RecordNav.Act.RESTORE), RecordNav.acts(m, listOf(gone.item!!)))
        assertTrue(m.empty.map { it.uid }.containsAll(listOf("c-empty", "c-inroom", SyncStamp.HOME_CABINET_UID)))
        assertFalse("Unsorted is made again on demand: never listed as empty", m.empty.any { m.isUnsorted(it) })
        val left = RecordNav.rows(m, "tidy:leftover").map { it.key }.toSet()
        assertEquals(setOf("c:" + SyncStamp.HOME_CABINET_UID, "t:m-untitled", "t:m-orphan"), left)
        assertEquals(listOf("rp1"), m.removed.map { it.uid })          // the 40-day-old one has expired
        assertEquals("Tile", m.removed.single().name)
    }

    /** GONE IN EUMETER, GONE HERE (Jim, 2026-12-17: "if its gone it shouldnt show, dont show dead stuff"), each way it lingered. */
    @Test fun whatEumeterDeletedIsListedNowhere() {
        val dead = { o: JSONObject -> JSONObject(o.toString()).put("deletedAt", 9000).put("updatedAt", 9000) }
        fun line(table: String, row: JSONObject) = com.eumeter.app.domain.sync.Journal.line(table, row)
        val f = Fake(folder().files + mapOf(
            // deleted a moment ago: only the journal says so yet
            "journal/desk.jsonl" to listOf(line("metrics", dead(metric("m-plan", "Plan", drawer = "c-work"))), line("drawers", dead(drawer("c-empty", "Nothing here")))).joinToString("\n"),
            // deleted in its room, while the main record still holds an old copy of it
            "rooms/Band/data.json" to roomRecord(ROOM, "Band", arr(metric("rm-song", "Songs", "STRING"), dead(metric("m-loose", "Loose idea")))).toString(),
            "home/Work/Plan.md" to "x", "home/Nothing here/note.txt" to "mine", "home/Diary.md" to "x", "home/Who knows.md" to "x",
        ))
        val m = RecordMap.load(f)
        assertFalse("m-plan" in m.thingBy); assertFalse("c-empty" in m.cabinetBy); assertFalse("m-loose" in m.thingBy)
        assertTrue("m-diary" in m.thingBy && "c-work" in m.cabinetBy)
        val scopes = RecordView.scopes(f)
        assertFalse("a deleted room is no place, though its folder is kept", scopes.any { it.key == "Gone" })
        assertTrue(scopes.any { it.key == "Band" } && scopes.any { it.key == "Old" })
        assertNull(scopes.first { it.key.isEmpty() }.byUid("c-empty"))
        assertEquals(setOf("rooms/Gone"), RecordMap.deadRoomFolders(f))
        // the copies eumeter wrote: a gone note's is gone, one in use and one nobody can place are shown
        assertTrue(RecordRefs.isGoneCopy(f, "", "Plan.md"))
        assertFalse(RecordRefs.isGoneCopy(f, "", "Diary.md")); assertFalse(RecordRefs.isGoneCopy(f, "", "Who knows.md"))
        // a gone cabinet's folder with a file of the person's own in it stays in sight
        assertFalse(RecordRefs.isGoneCabinet(f, scopes, "home/Nothing here")); assertFalse(RecordRefs.isGoneCabinet(f, scopes, "home/Work"))
    }

    @Test fun whatASelectionCanDo() {
        val m = model()
        val walk = RecordNav.thingItem(m.thingBy["m-walk"]!!)
        val old = RecordNav.thingItem(m.thingBy["m-old"]!!)
        val acts = RecordNav.acts(m, listOf(walk))
        assertTrue(RecordNav.Act.OPEN_IN_EUMETER in acts && RecordNav.Act.RENAME in acts && RecordNav.Act.ARCHIVE in acts)
        assertTrue(RecordNav.Act.UNARCHIVE in RecordNav.acts(m, listOf(old)))
        // a note's versions are one step from its row; a counter has entries, not versions
        assertTrue(RecordNav.Act.VERSIONS in RecordNav.acts(m, listOf(RecordNav.thingItem(m.thingBy["m-diary"]!!))))
        assertFalse(RecordNav.Act.VERSIONS in acts)
        // a cabinet's tile shows its inside: drawers, then things
        val work = RecordNav.rows(m, RecordNav.TOP).single { it.key == "c:c-work" }
        assertEquals(listOf("Sub", "Plan"), RecordNav.inside(m, work))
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
        assertTrue("a room is restorable, and that is said: no second choice, nothing wiped", a.body.contains("Deleted rooms brings it back") && a.forGood == null && !a.wipes)
        val note = RecordAsk.Found(Item(Kind.THING, "n", null, "Diary"), "note", "312 entries")
        RecordAsk.ask(RecordAsk.DELETE, listOf(note)).let { assertEquals("Archive", it.confirm); assertEquals(RecordAsk.FOR_GOOD, it.forGood); assertFalse(it.destructive) }
        RecordAsk.ask(RecordAsk.DELETE, listOf(note.copy(archived = true))).let { assertEquals(RecordAsk.FOR_GOOD, it.confirm); assertTrue(it.wipes && it.destructive); assertNull(it.forGood) }
        assertTrue(RecordAsk.undoable(RecordAsk.DELETE, listOf(note), wiped = false))
        assertFalse(RecordAsk.undoable(RecordAsk.DELETE, listOf(note), wiped = true))
        assertEquals("rooms-only", RecordAsk.vet(RecordAsk.Request(RecordAsk.RESTORE, listOf(note.item))))
        val leave = RecordAsk.ask(RecordAsk.DELETE, listOf(RecordAsk.Found(Item(Kind.ROOM, "r"), "room", sharedWithYou = true)))
        assertEquals("Leave", leave.confirm)
        assertFalse(RecordAsk.ask(RecordAsk.MOVE, found.take(1), toLabel = "Work").destructive)
    }

    /**
     * WHAT IS STRAIGHT THERE (Jim, 2026-12-17: "maybe users want to see like on home not counting buried in buried in buried
     * in right, just straight?"): a record nested three deep. Each place's own count is the rows its page lists; the whole is
     * said apart.
     */
    @Test fun aPlacesCountIsWhatItsPageListsNotWhatIsBuriedInIt() {
        val f = Fake(mapOf(
            "data.json" to JSONObject().put("version", 2)
                .put("metrics", arr(metric("h1", "Home one"), metric("h2", "Home two", "NUMERIC"), metric("gone", "Archived", archived = true),
                    metric("a1", "In A", drawer = "A"), metric("b1", "In B", drawer = "B"), metric("b2", "In B too", drawer = "B"),
                    metric("c1", "In C", drawer = "C"), metric("c2", "In C too", drawer = "C"), metric("c3", "In C also", drawer = "C")))
                .put("drawers", arr(drawer("A", "A"), drawer("B", "B", parent = "A"), drawer("C", "C", parent = "B")))
                .put("rooms", arr(JSONObject().put("uid", ROOM).put("name", "Band").put("deletedAt", JSONObject.NULL))).toString(),
            "rooms/Band/data.json" to roomRecord(ROOM, "Band", arr(metric("r1", "On the room's home"), metric("r2", "In its cabinet", drawer = "RC")),
                arr(drawer("RC", "Gigs", room = ROOM))).toString(),
            "rooms/Band/rooms/Inner/data.json" to roomRecord(NESTED, "Inner", arr(metric("i1", "Deep one"), metric("i2", "Deep two"))).toString(),
        ))
        val m = RecordMap.load(f)
        fun listed(place: String) = RecordNav.rows(m, place).count { it.kind in setOf(RecordNav.RowKind.THING, RecordNav.RowKind.CABINET, RecordNav.RowKind.ROOM) }
        for ((place, here) in listOf(RecordNav.TOP to 4, RecordNav.cab("A") to 2, RecordNav.cab("B") to 3, RecordNav.cab("C") to 3, RecordNav.room(ROOM) to 3)) {
            assertEquals("$place: as many as its page lists", listed(place), RecordNav.holds(m, place).all); assertEquals(place, here, listed(place))
        }
        assertEquals("1 cabinet, 1 room, 2 things", RecordNav.holds(m, RecordNav.TOP).words())
        fun facts(place: String, key: String) = RecordNav.rows(m, place).single { it.key == key }.facts
        assertTrue("2 rows inside, not the 8 below it", "1 drawer, 1 thing" in facts(RecordNav.TOP, "c:A"))
        assertTrue(facts(RecordNav.TOP, "r:$ROOM").toString(), "1 cabinet, 1 room, 1 thing" in facts(RecordNav.TOP, "r:$ROOM"))
        // the whole, where the place itself is looked at: never to be taken for the other
        assertEquals("2 here, 8 with everything inside", RecordNav.holdsWords(m, RecordNav.cab("A")))
        assertEquals("3 here", RecordNav.holdsWords(m, RecordNav.cab("C")))
        assertEquals("4 here, 18 with everything inside", RecordNav.holdsWords(m, RecordNav.TOP))
    }
}

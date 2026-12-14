package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.entity.DrawerEntity
import com.eumeter.app.data.local.entity.MetricEntity
import com.eumeter.app.data.local.entity.MetricEntryEntity
import com.eumeter.app.data.local.entity.NoteEntity
import com.eumeter.app.data.local.entity.NoteType
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.data.local.entity.PanelMetricEntity
import com.eumeter.app.data.local.entity.PulseEntity
import com.eumeter.app.data.local.entity.RoomEntity
import com.eumeter.app.data.local.entity.RoomSessionEntity
import com.eumeter.app.data.local.entity.SurveyEntity
import com.eumeter.app.domain.model.Filing
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.sync.RoomScope
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.sql.DriverManager

/**
 * A DELETED ROOM KEEPS ITS CONTENT (Jim, 2026-12-14: "tied to dead room
 * and restorable"; the day before, of metrics falling into the main record:
 * "rooms are nested, they are NOT equivalent to just a subfolder… why would
 * metrics go from a room to the main record like that??").
 *
 * The export is run here the way BackupUseCase runs it, through the same
 * functions (RoomSyncSupport.scopeRooms / roomOwned / roomRecords /
 * personalRoomUids, RoomScope.stripRoomScope), on made-up rows.
 */
class DeadRoomTest {

    private var next = 1L
    private fun id() = next++

    private fun room(name: String, parent: RoomEntity? = null, deletedAt: Long? = null, config: String = "{}") = RoomEntity(
        id = id(), name = name, createdAt = 0L, uid = "room-$name", parentRoomUid = parent?.uid, deletedAt = deletedAt,
        config = config, updatedAt = deletedAt ?: 1L, writerId = "me",
    )
    private fun metric(name: String, type: String = "NUMERIC", surveyId: Long? = null, config: String? = null, archived: Boolean = false, updatedAt: Long = 1L) =
        MetricEntity(id = id(), name = name, inputType = type, surveyId = surveyId, config = config, isArchived = archived, uid = "met-$name", updatedAt = updatedAt, writerId = "me")
    private fun panel(roomId: Long? = null, drawerUid: String? = null, display: String = "{}") =
        PanelEntity(id = id(), gridCol = 0, gridRow = 0, displayConfig = display, roomId = roomId, drawerUid = drawerUid)
    private fun entry(name: String, m: MetricEntity, session: RoomSessionEntity? = null, writer: String = "me") =
        MetricEntryEntity(id = id(), metricId = m.id, timestamp = 1L, sessionId = session?.id, uid = "ent-$name", updatedAt = 1L, writerId = writer)
    private fun session(name: String, r: RoomEntity) =
        RoomSessionEntity(id = id(), roomId = r.id, startedAt = 1L, endedAt = 2L, uid = "sess-$name", updatedAt = 1L, writerId = "me")
    private fun pulse(name: String, r: RoomEntity?, roomOnly: Boolean, updatedAt: Long = 1L) =
        PulseEntity(id = id(), score = 3, timestamp = 1L, roomId = r?.id, inRoomOnly = roomOnly, uid = "pul-$name", updatedAt = updatedAt, writerId = "me")
    private fun note(name: String, r: RoomEntity?, roomOnly: Boolean, updatedAt: Long = 1L) =
        NoteEntity(id = id(), text = name, timestamp = 1L, type = NoteType.FREE_NOTE.name, roomId = r?.id, inRoomOnly = roomOnly, uid = "note-$name", updatedAt = updatedAt, writerId = "me")
    private fun drawer(name: String, r: RoomEntity?, parent: DrawerEntity? = null) =
        DrawerEntity(id = id(), name = name, parentUid = parent?.uid, roomUid = if (parent == null) r?.uid else null, createdAt = 0L, uid = "drw-$name", updatedAt = 1L, writerId = "me")

    private class World(
        val rooms: List<RoomEntity>,
        val metrics: List<MetricEntity> = emptyList(),
        val panels: List<PanelEntity> = emptyList(),
        val joins: List<PanelMetricEntity> = emptyList(),
        val drawers: List<DrawerEntity> = emptyList(),
        val sessions: List<RoomSessionEntity> = emptyList(),
        val entries: List<MetricEntryEntity> = emptyList(),
        val pulses: List<PulseEntity> = emptyList(),
        val notes: List<NoteEntity> = emptyList(),
        val surveys: List<SurveyEntity> = emptyList(),
    )

    private class Exported(val main: JSONObject, val rooms: Map<String, JSONObject>) {
        fun main(table: String) = uids(main, table)
        fun room(uid: String, table: String) = uids(rooms.getValue(uid), table)
        private fun uids(o: JSONObject, table: String): Set<String> {
            val arr = o.optJSONArray(table) ?: return emptySet()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("uid") }.toSet()
        }
    }

    /** The full pass's records, as BackupUseCase.exportRecords cuts them. */
    private fun export(
        w: World,
        linked: Set<String> = emptySet(),
        sharedMarks: Set<String> = emptySet(),
        foreignWriters: Set<String> = emptySet(),
    ): Exported {
        val main = RoomSyncSupport.scopeSkeleton(
            RoomSyncSupport.LocalEntities(
                pulses = w.pulses, notes = w.notes, hues = emptyList(), audios = emptyList(), metrics = w.metrics,
                entries = w.entries, rooms = w.rooms, sessions = w.sessions, surveys = w.surveys, questions = emptyList(),
                responses = emptyList(), answers = emptyList(), versions = emptyList(), annotations = emptyList(),
                goalHist = emptyList(), drawers = w.drawers,
            ),
        )
        // What the skeleton leaves out and the strip reads: the scope flag and the writer.
        fun patch(table: String, n: Int, f: (Int, JSONObject) -> Unit) { val arr = main.getJSONArray(table); for (i in 0 until n) f(i, arr.getJSONObject(i)) }
        patch("pulses", w.pulses.size) { i, o -> o.put("inRoomOnly", w.pulses[i].inRoomOnly).put("writerId", w.pulses[i].writerId) }
        patch("notes", w.notes.size) { i, o -> o.put("inRoomOnly", w.notes[i].inRoomOnly).put("writerId", w.notes[i].writerId) }
        patch("metricEntries", w.entries.size) { i, o -> o.put("writerId", w.entries[i].writerId) }
        patch("rooms", w.rooms.size) { i, o -> w.rooms[i].deletedAt?.let { o.put("deletedAt", it) } }

        val scope = RoomSyncSupport.scopeRooms(w.rooms)
        val owned = RoomSyncSupport.roomOwned(w.panels, w.joins, w.metrics, scope, w.drawers)
        val recs = RoomSyncSupport.roomRecords(main, scope, owned, w.metrics.associate { it.id to it.uid })
        val personal = RoomSyncSupport.personalRoomUids(scope, linked, sharedMarks)
        val uidOf = w.rooms.associate { it.id to it.uid }
        RoomScope.stripRoomScope(main, recs.filterKeys { uidOf[it] !in personal }.values, linked, foreignWriters)
        return Exported(main, recs.mapKeys { uidOf.getValue(it.key) })
    }

    /** One general metric, a live room and [band] (deleted or not), each with every kind of content a room can hold. */
    private fun bandWorld(deleted: Boolean, interiorTiles: Boolean = true): World {
        val work = room("Work")
        val band = room("Band", deletedAt = if (deleted) 500L else null, config = """{"startSurveyId":900}""")
        val general = metric("Steps")
        val inWork = metric("Focus")
        val inBand = metric("Tempo")
        val cabinet = drawer("Songs", band)
        val shelf = drawer("Drafts", null, parent = cabinet)
        val filed = metric("Lyrics", type = "NOTE", config = Filing.file(null, shelf.uid))
        val startSurveyMetric = metric("Before we play", type = "SURVEY", surveyId = 900)
        val home = panel()
        val pWork = panel(roomId = work.id)
        val pBand = panel(roomId = band.id)
        val sitting = session("rehearsal", band)
        return World(
            rooms = listOf(work, band),
            metrics = listOf(general, inWork, inBand, filed, startSurveyMetric),
            panels = if (interiorTiles) listOf(home, pWork, pBand) else listOf(home, pWork),
            joins = listOf(PanelMetricEntity(home.id, general.id), PanelMetricEntity(pWork.id, inWork.id)) +
                if (interiorTiles) listOf(PanelMetricEntity(pBand.id, inBand.id)) else emptyList(),
            drawers = listOf(cabinet, shelf),
            sessions = listOf(sitting),
            entries = listOf(
                entry("steps", general), entry("focus", inWork), entry("tempo", inBand), entry("lyrics", filed),
                entry("steps-at-rehearsal", general, session = sitting),
            ),
            pulses = listOf(pulse("general", null, false), pulse("band-only", band, true)),
            notes = listOf(note("band-both", band, false), note("band-only", band, true)),
            surveys = listOf(SurveyEntity(id = 900, title = "Before we play", createdAt = 0L, uid = "survey-band", updatedAt = 1L, writerId = "me")),
        )
    }

    // ── delete ────────────────────────────────────────────────────────────

    @Test fun `a deleted room's content is in its own record and nowhere in the main one`() {
        val x = export(bandWorld(deleted = true))
        // The main record: the general things, and the room DEFINITIONS (the tombstone travels to the person's devices).
        assertEquals(setOf("room-Work", "room-Band"), x.main("rooms"))
        assertEquals(setOf("met-Steps"), x.main("metrics"))
        assertEquals(setOf("ent-steps"), x.main("metricEntries"))
        assertEquals(emptySet<String>(), x.main("roomSessions"))
        assertEquals(emptySet<String>(), x.main("drawers"))
        assertEquals(emptySet<String>(), x.main("surveys"))
        assertEquals(setOf("pul-general"), x.main("pulses"))
        // a capture the person kept as "both" is general by their choice; the room-only one is the room's
        assertEquals(setOf("note-band-both"), x.main("notes"))
        // The deleted room's record: all of it.
        assertEquals(setOf("met-Tempo", "met-Lyrics", "met-Before we play"), x.room("room-Band", "metrics"))
        assertEquals(setOf("ent-tempo", "ent-lyrics", "ent-steps-at-rehearsal"), x.room("room-Band", "metricEntries"))
        assertEquals(setOf("sess-rehearsal"), x.room("room-Band", "roomSessions"))
        assertEquals(setOf("drw-Songs", "drw-Drafts"), x.room("room-Band", "drawers"))
        assertEquals(setOf("survey-band"), x.room("room-Band", "surveys"))
        assertEquals(setOf("pul-band-only"), x.room("room-Band", "pulses"))
        assertEquals(setOf("note-band-both", "note-band-only"), x.room("room-Band", "notes"))
        // ...but never the tombstone: that is the person's own and stays out of a folder others may sync.
        assertEquals(emptySet<String>(), x.room("room-Band", "rooms"))
        // The live room beside it is as it was.
        assertEquals(setOf("met-Focus"), x.room("room-Work", "metrics"))
        assertEquals(setOf("room-Work"), x.room("room-Work", "rooms"))
    }

    @Test fun `deleting changes nothing but the room's row - the records are the ones it had alive`() {
        val alive = export(bandWorld(deleted = false))
        next = 1L
        val dead = export(bandWorld(deleted = true))
        for (t in RoomScope.ROOM_TABLES - "rooms") {
            assertEquals("main $t", alive.main(t), dead.main(t))
            assertEquals("Band $t", alive.room("room-Band", t), dead.room("room-Band", t))
            assertEquals("Work $t", alive.room("room-Work", t), dead.room("room-Work", t))
        }
    }

    @Test fun `delete then restore - the room, its tiles and its content exactly as before`() {
        val before = bandWorld(deleted = false)
        // The delete: the row tombstoned (LeaveRoomUseCase touches nothing inside). The restore: the tombstone lifted.
        val deleted = before.rooms.map { if (it.name == "Band") it.copy(deletedAt = 500L, config = LeaveRoomUseCase.deletedConfig(it.config, wasShared = true)) else it }
        assertTrue(RoomSyncSupport.leftShared(deleted.first { it.name == "Band" }.config))
        val restored = deleted.map { if (it.name == "Band") it.copy(deletedAt = null, config = LeaveRoomUseCase.restoredConfig(it.config)) else it }
        assertEquals("the room's own settings come back as they were", before.rooms.map { JSONObject(it.config).toString() }, restored.map { JSONObject(it.config).toString() })
        val a = export(before)
        val b = export(World(restored, before.metrics, before.panels, before.joins, before.drawers, before.sessions, before.entries, before.pulses, before.notes, before.surveys))
        for (t in RoomScope.ROOM_TABLES) {
            assertEquals("main $t", a.main(t), b.main(t))
            assertEquals("Band $t", a.room("room-Band", t), b.room("room-Band", t))
        }
        // its tiles: the same panels own the same metrics
        assertEquals(
            RoomSyncSupport.roomOwned(before.panels, before.joins, before.metrics, before.rooms, before.drawers),
            RoomSyncSupport.roomOwned(before.panels, before.joins, before.metrics, restored, before.drawers),
        )
    }

    @Test fun `a restored shared room comes back unshared`() {
        val cfg = LeaveRoomUseCase.deletedConfig("""{"sharedLive":true,"requireSession":false}""", wasShared = true)
        assertTrue(RoomSyncSupport.leftShared(cfg))
        val back = JSONObject(LeaveRoomUseCase.restoredConfig(cfg))
        assertFalse(back.has(RoomSyncSupport.LEFT_SHARED))
        assertFalse(back.has("sharedLive"))
        assertFalse("what the room is otherwise stays", back.optBoolean("requireSession", true))
    }

    // ── what earlier deletions let go of ──────────────────────────────────

    @Test fun `a room deleted before - what is tied to it by session and room is its own again with no tile left`() {
        // The old delete took the tiles inside away: Tempo is on no tile now.
        val x = export(bandWorld(deleted = true, interiorTiles = false))
        assertEquals(setOf("sess-rehearsal"), x.room("room-Band", "roomSessions"))
        assertTrue("an entry made in a session of the room", "ent-steps-at-rehearsal" in x.room("room-Band", "metricEntries"))
        assertTrue("ent-steps-at-rehearsal" !in x.main("metricEntries"))
        assertEquals(setOf("pul-band-only"), x.room("room-Band", "pulses"))
        assertEquals(setOf("pul-general"), x.main("pulses"))
        // a note filed in the room's cabinet, and the room's start survey, need no tile to be the room's
        assertTrue("met-Lyrics" in x.room("room-Band", "metrics") && "met-Lyrics" !in x.main("metrics"))
        assertTrue("met-Before we play" in x.room("room-Band", "metrics") && "met-Before we play" !in x.main("metrics"))
        // a metric the room owned only through its tile is what tieMetricsBack is for
        assertTrue("met-Tempo" in x.main("metrics"))
    }

    private fun cap(id: Long, r: RoomEntity?, roomOnly: Boolean, updatedAt: Long, kind: String = "notes") =
        DeadRoomContentUseCase.Capture(id, r?.id, roomOnly, updatedAt, deleted = false, kind = kind)

    @Test fun `released captures of a deleted room are made room-only again, a both capture never`() {
        val keepsNotes = room("Band", deletedAt = 500L, config = """{"captureScope":{"notes":"room","pulses":"both"}}""")
        val live = room("Work", config = """{"captureScope":{"notes":"room"}}""")
        val released = cap(1, keepsNotes, roomOnly = false, updatedAt = 900)       // the repair's stamp, after the deletion
        val chosenBoth = cap(2, keepsNotes, roomOnly = false, updatedAt = 900, kind = "pulses")
        val olderThanTheDelete = cap(3, keepsNotes, roomOnly = false, updatedAt = 400) // general before the room went: the person's own doing
        val alreadyRoomOnly = cap(4, keepsNotes, roomOnly = true, updatedAt = 900)
        val ofALiveRoom = cap(5, live, roomOnly = false, updatedAt = 900)
        val general = cap(6, null, roomOnly = false, updatedAt = 900)
        val all = listOf(released, chosenBoth, olderThanTheDelete, alreadyRoomOnly, ofALiveRoom, general)
        val rooms = listOf(keepsNotes, live)
        assertEquals(listOf(1L), DeadRoomContentUseCase.capturesToTieBack(all, rooms).map { it.id })
        // done once, it finds nothing more
        val after = all.map { if (it.id == 1L) it.copy(inRoomOnly = true, updatedAt = 1000) else it }
        assertEquals(emptyList<Long>(), DeadRoomContentUseCase.capturesToTieBack(after, rooms).map { it.id })
        // a room kept with the old single switch reads as "room" for every kind
        val legacy = room("Old", deletedAt = 500L, config = """{"roomCaptures":true}""")
        assertEquals(listOf(7L), DeadRoomContentUseCase.capturesToTieBack(listOf(cap(7, legacy, false, 900, kind = "hues")), listOf(legacy)).map { it.id })
    }

    @Test fun `metrics the old delete archived get their tie back, one on a home tile is left and counted`() {
        val band = room("Band", deletedAt = 50_000_000L)
        val archivedByTheDelete = metric("Tempo", archived = true, updatedAt = 49_999_990L)
        val onHomeNow = metric("Setlist", updatedAt = 49_000_000L)
        val archivedLongBefore = metric("Old tuning", archived = true, updatedAt = 5_000L)
        val noTileNotArchived = metric("Loose", updatedAt = 49_999_990L)
        val neverTheRooms = metric("Steps", archived = true, updatedAt = 49_999_990L)
        val home = panel()
        val metrics = listOf(archivedByTheDelete, onHomeNow, archivedLongBefore, noTileNotArchived, neverTheRooms)
        val listed = setOf("met-Tempo", "met-Setlist", "met-Old tuning", "met-Loose", "met-not-here")
        val panels = listOf(home)
        val joins = listOf(PanelMetricEntity(home.id, onHomeNow.id))
        val plan = DeadRoomContentUseCase.metricsToTieBack(band, listed, metrics, panels, joins, listOf(band), emptyList())
        assertEquals(listOf(archivedByTheDelete.id), plan.tie)
        assertEquals(1, plan.onATile)
        assertEquals(2, plan.unsure)
        // The tie is a tile inside the deleted room: the metric is the room's again, out of main...
        val tile = panel(roomId = band.id)
        val tied = joins + PanelMetricEntity(tile.id, archivedByTheDelete.id)
        assertEquals(band.id, RoomSyncSupport.roomOwned(panels + tile, tied, metrics, listOf(band))[archivedByTheDelete.id])
        // ...and running it again changes nothing. Nothing was archived, unarchived or deleted on the way.
        val again = DeadRoomContentUseCase.metricsToTieBack(band, listed, metrics, panels + tile, tied, listOf(band), emptyList())
        assertEquals(emptyList<Long>(), again.tie)
        // a live room is never pulled into
        assertEquals(emptyList<Long>(), DeadRoomContentUseCase.metricsToTieBack(band.copy(deletedAt = null), listed, metrics, panels, joins, listOf(band), emptyList()).tie)
    }

    // ── nested ────────────────────────────────────────────────────────────

    @Test fun `a deleted parent with a live child, a deleted child in a live parent`() {
        val deadParent = room("Lab", deletedAt = 500L)
        val liveChild = room("Bench", parent = deadParent)
        val liveParent = room("Studio")
        val deadChild = room("Booth", parent = liveParent, deletedAt = 600L)
        val rooms = listOf(deadParent, liveChild, liveParent, deadChild)
        val ms = rooms.map { metric("in-${it.name}") }
        val ps = rooms.map { panel(roomId = it.id) }
        // the live child's door stands inside its deleted parent, as it did
        val door = panel(roomId = deadParent.id, display = """{"roomDoorFor":${liveChild.id}}""")
        val w = World(
            rooms, ms, ps + door, ps.zip(ms).map { (p, m) -> PanelMetricEntity(p.id, m.id) },
            entries = ms.map { entry(it.name, it) },
        )
        val x = export(w)
        assertEquals(emptySet<String>(), x.main("metrics"))
        assertEquals(emptySet<String>(), x.main("metricEntries"))
        for (r in rooms) {
            assertEquals("each room holds its own and nothing of the others", setOf("met-in-${r.name}"), x.room(r.uid, "metrics"))
            assertEquals(setOf("ent-in-${r.name}"), x.room(r.uid, "metricEntries"))
        }
        val paths = RoomSyncSupport.scopeDirPaths(rooms)
        // a deleted child stays inside its parent's folder
        assertEquals(listOf("Studio", "Booth"), paths[deadChild.id])
        assertEquals(listOf("Lab"), paths[deadParent.id])
        // a live room's folder is where it is today: what the live rooms alone give
        val live = RoomSyncSupport.liveRooms(rooms)
        assertEquals(RoomSyncSupport.roomDirPath(liveChild.id, live), paths[liveChild.id])
        assertEquals(RoomSyncSupport.roomDirPath(liveParent.id, live), paths[liveParent.id])
    }

    @Test fun `a metric standing in a live room and a deleted one is the live room's`() {
        val dead = room("Band", deletedAt = 500L)
        val live = room("Work")
        val m = metric("Shared tile")
        val pd = panel(roomId = dead.id)
        val pl = panel(roomId = live.id)
        val owned = RoomSyncSupport.roomOwned(listOf(pd, pl), listOf(PanelMetricEntity(pd.id, m.id), PanelMetricEntity(pl.id, m.id)), listOf(m), listOf(dead, live))
        assertEquals(live.id, owned[m.id])
    }

    // ── a left joined room ────────────────────────────────────────────────

    @Test fun `a left joined room - nothing goes to the other person's folder, their rows never reach main, mine stay with the room`() {
        val joined = room("Choir", deletedAt = 500L, config = LeaveRoomUseCase.deletedConfig("{}", wasShared = true))
        val theirs = metric("Attendance")
        val p = panel(roomId = joined.id)
        val w = World(
            listOf(joined), listOf(theirs), listOf(p), listOf(PanelMetricEntity(p.id, theirs.id)),
            entries = listOf(entry("mine", theirs), entry("theirs", theirs, writer = "peer")),
        )
        // The link is severed at the leave; whatever a registry still held, a deleted room's link is not written.
        assertEquals(emptySet<String>(), RoomSyncSupport.writableLinkUids(listOf(joined.uid), w.rooms))
        assertEquals(setOf("room-Live"), RoomSyncSupport.writableLinkUids(listOf("room-Live", joined.uid), w.rooms + room("Live")))
        val x = export(w, linked = emptySet(), foreignWriters = setOf("peer"))
        assertEquals(emptySet<String>(), x.main("metricEntries"))
        assertEquals(emptySet<String>(), x.main("metrics"))
        assertEquals("my own rows made in it stay with the room", setOf("ent-mine", "ent-theirs"), x.room("room-Choir", "metricEntries"))
        // had the leave been cut short before the link went: the room's row stays out of main too
        assertEquals(emptySet<String>(), export(w, linked = setOf(joined.uid), foreignWriters = setOf("peer")).main("rooms"))
    }

    // ── personalRecord ────────────────────────────────────────────────────

    @Test fun `a deleted room kept in the personal record stays there, and is still not general`() {
        val diary = room("Diary", deletedAt = 500L, config = """{"personalRecord":true}""")
        val m = metric("Mood")
        val p = panel(roomId = diary.id)
        val w = World(listOf(diary), listOf(m), listOf(p), listOf(PanelMetricEntity(p.id, m.id)), entries = listOf(entry("mood", m)))
        val x = export(w)
        assertEquals("by the person's choice it is in the personal file", setOf("met-Mood"), x.main("metrics"))
        assertEquals(setOf("ent-mood"), x.main("metricEntries"))
        assertEquals("and in the room's own record", setOf("met-Mood"), x.room("room-Diary", "metrics"))
        // not general in any view: the room owns it, and the lists and engines leave it out
        assertEquals(setOf(m.id), RoomSyncSupport.deadOwnedMetricIds(w.panels, w.joins, w.metrics, w.rooms))
        // a room that was shared when it went never reads as opted in
        val wasShared = diary.copy(config = LeaveRoomUseCase.deletedConfig(diary.config, wasShared = true))
        assertEquals(emptySet<String>(), RoomSyncSupport.personalRoomUids(listOf(wasShared), emptySet(), emptySet()))
        assertEquals(emptySet<String>(), export(World(listOf(wasShared), listOf(m), listOf(p), w.joins, entries = w.entries)).main("metrics"))
    }

    // ── the repairs ───────────────────────────────────────────────────────

    @Test fun `the orphan repair leaves a deleted room's captures room-only, and releases those of a room with no row`() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            c.createStatement().use { s ->
                s.execute("CREATE TABLE rooms (id INTEGER PRIMARY KEY, deletedAt INTEGER)")
                s.execute("CREATE TABLE notes (id INTEGER PRIMARY KEY, roomId INTEGER, inRoomOnly INTEGER NOT NULL, updatedAt INTEGER NOT NULL, writerId TEXT NOT NULL)")
                s.execute("INSERT INTO rooms VALUES (1, NULL), (2, 500)")
                s.execute(
                    "INSERT INTO notes VALUES (10, 1, 1, 1, 'me'), (11, 2, 1, 1, 'me'), (12, 99, 1, 1, 'me'), (13, NULL, 1, 1, 'me'), (14, 2, 0, 1, 'me')",
                )
                // NoteDao.releaseOrphanRoomCapturesRaw, word for word but for the bound values.
                val released = s.executeUpdate(
                    "UPDATE notes SET inRoomOnly = 0, updatedAt = 7, writerId = 'me' WHERE inRoomOnly = 1 AND " +
                        RepairOrphanRoomCapturesUseCase.ORPHAN_WHERE,
                )
                assertEquals("the room with no row, and no room at all", 2, released)
                val state = HashMap<Int, Int>()
                s.executeQuery("SELECT id, inRoomOnly FROM notes").use { rs -> while (rs.next()) state[rs.getInt(1)] = rs.getInt(2) }
                assertEquals(1, state[10]) // a live room's
                assertEquals("a deleted room's capture stays the room's", 1, state[11])
                assertEquals(0, state[12])
                assertEquals(0, state[13])
            }
        }
    }

    @Test fun `no home tile is laid for a deleted room's metric`() {
        val w = bandWorld(deleted = true)
        val dead = RoomSyncSupport.deadOwnedMetricIds(w.panels, w.joins, w.metrics, w.rooms, w.drawers)
        assertEquals(setOf("Tempo", "Lyrics", "Before we play"), w.metrics.filter { it.id in dead }.map { it.name }.toSet())
        // The repair reads the live, unarchived metrics the lists read (MetricRepositoryImpl leaves a deleted room's out)...
        fun domain(m: MetricEntity) = Metric(id = m.id, name = m.name, inputType = Metric.InputType.valueOf(m.inputType), config = m.config)
        val active = w.metrics.filter { it.id !in dead }.map(::domain)
        val onPanels = w.joins.map { it.metricId }.toSet()
        assertEquals(emptyList<Long>(), RepairArchiveInvariantUseCase.orphansOf(active, onPanels, emptySet()).map { it.id })
        // ...and even read whole, a deleted room's metric that kept its tile is on a tile: not an orphan.
        val tempo = w.metrics.first { it.name == "Tempo" }
        assertTrue(RepairArchiveInvariantUseCase.orphansOf(w.metrics.map(::domain), onPanels, emptySet()).none { it.id == tempo.id })
        // No live room: nothing is anyone's "dead" content.
        val alive = bandWorld(deleted = false)
        assertEquals(emptySet<Long>(), RoomSyncSupport.deadOwnedMetricIds(alive.panels, alive.joins, alive.metrics, alive.rooms, alive.drawers))
    }

    // ── folders ───────────────────────────────────────────────────────────

    @Test fun `no live room's folder is renamed or moved by the deleted rooms beside it`() {
        val a = room("A")
        val b = room("Session", parent = a)
        val c = room("Session", parent = a)          // live siblings sharing a name: suffixed, as today
        val d = room("a b")
        val e = room("a/b")                          // sanitise to the same thing
        val f = room("Deep", parent = b)
        val orphan = room("Orphan", parent = room("Gone", deletedAt = 5L))
        val live = listOf(a, b, c, d, e, f, orphan)
        val today = live.associate { it.id to RoomSyncSupport.roomDirPath(it.id, live, RoomSyncSupport.roomDirNames(live)) }
        val deadOnes = listOf(
            room("A", deletedAt = 1L), room("Session", parent = a, deletedAt = 2L), room("Session", deletedAt = 3L),
            room("Deep", parent = b, deletedAt = 4L), room("a b", deletedAt = 5L), room("Other", parent = f, deletedAt = 6L),
            room("Orphan", deletedAt = 7L),
        )
        val paths = RoomSyncSupport.scopeDirPaths(live + deadOnes)
        for (r in live) assertEquals("live room ${r.name} (${r.id})", today[r.id], paths[r.id])
        assertEquals(today.mapValues { it.value.last() }, RoomSyncSupport.scopeDirNames(paths).filterKeys { it in today })
        // every room has a folder of its own
        assertEquals(paths.size, paths.values.map { it.joinToString("/").lowercase() }.toSet().size)
        assertEquals(live.size + deadOnes.size, paths.size)
    }

    @Test fun `a deleted room keeps its own name unless a room already has it`() {
        val liveWork = room("Work")
        val deadBand = room("Band", deletedAt = 1L)
        val deadWork = room("Work", deletedAt = 2L)
        val deadTwinA = room("Twin", deletedAt = 3L)
        val deadTwinB = room("Twin", deletedAt = 4L)
        val paths = RoomSyncSupport.scopeDirPaths(listOf(liveWork, deadBand, deadWork, deadTwinA, deadTwinB))
        assertEquals(listOf("Work"), paths[liveWork.id])
        assertEquals(listOf("Band"), paths[deadBand.id])
        assertEquals(listOf("Work-${deadWork.id}"), paths[deadWork.id])
        assertEquals(listOf("Twin-${deadTwinA.id}"), paths[deadTwinA.id])
        assertEquals(listOf("Twin-${deadTwinB.id}"), paths[deadTwinB.id])
        // nested in a deleted parent, itself nested: the whole chain, not the top level
        val top = room("Top")
        val mid = room("Mid", parent = top, deletedAt = 5L)
        val leaf = room("Leaf", parent = mid, deletedAt = 6L)
        assertEquals(listOf("Top", "Mid", "Leaf"), RoomSyncSupport.scopeDirPaths(listOf(top, mid, leaf))[leaf.id])
    }

    @Test fun `what a deleted room holds, in plain figures`() {
        val w = bandWorld(deleted = true)
        val band = w.rooms.first { it.name == "Band" }
        val owned = RoomSyncSupport.roomOwned(w.panels, w.joins, w.metrics, w.rooms, w.drawers)
        val counts = w.entries.groupingBy { it.metricId }.eachCount()
        val held = DeadRoomContentUseCase.heldOf(band, owned, w.metrics, w.panels, { counts[it] ?: 0 }, looseNotes = 2, sessions = 1, rooms = w.rooms)
        assertEquals(1, held.tiles)
        assertEquals(2, held.entries)   // Tempo's and Lyrics'
        assertEquals(3, held.notes)     // the filed note and two quick notes
        assertEquals(1, held.sessions)
        assertEquals("1 tile · 2 entries · 3 notes · 1 session", com.eumeter.ui.room.DeletedRooms.heldLine(held))
        assertEquals("Nothing was recorded in it", com.eumeter.ui.room.DeletedRooms.heldLine(held.copy(tiles = 0, entries = 0, notes = 0, sessions = 0)))
    }
}

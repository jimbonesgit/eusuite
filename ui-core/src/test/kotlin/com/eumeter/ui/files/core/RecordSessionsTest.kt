package com.eumeter.ui.files.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

/**
 * A ROOM WITH SESSIONS, AS EUMETER KEEPS IT (Jim, 2026-11-26: eufiles showed a room's note as "just a bunch of
 * versions, no awareness like no session active so currently empty"). Fixture records only — never a real one.
 */
class RecordSessionsTest {

    private val h = 3_600_000L
    private val now = 1_800_000_000_000L
    private val LAB = "room-lab-uid"

    private fun arr(vararg o: JSONObject) = JSONArray().apply { o.forEach { put(it) } }

    private fun entry(uid: String, metric: String, ts: Long, session: String? = null, reset: Boolean = false, updated: Long = ts, dead: Boolean = false) =
        JSONObject().put("uid", uid).put("metricUid", metric).put("timestamp", ts).put("valueText", if (reset) JSONObject.NULL else "text $uid")
            .put("isReset", reset).put("sessionUid", session ?: JSONObject.NULL).put("updatedAt", updated)
            .put("deletedAt", if (dead) updated else JSONObject.NULL)

    private fun session(uid: String, start: Long, end: Long?, writer: String = "w-phone", updated: Long = end ?: start) = JSONObject()
        .put("uid", uid).put("roomUid", LAB).put("startedAt", start).put("endedAt", end ?: JSONObject.NULL)
        .put("pausedAccumMs", 0).put("pauseStartedAt", JSONObject.NULL).put("deletedAt", JSONObject.NULL)
        .put("writerId", writer).put("updatedAt", updated)

    private fun metric(uid: String, name: String, type: String = "NOTE") = JSONObject()
        .put("uid", uid).put("name", name).put("inputType", type).put("isArchived", false).put("drawerUid", JSONObject.NULL)
        .put("createdAt", 10).put("updatedAt", 10).put("config", JSONObject.NULL).put("deletedAt", JSONObject.NULL)

    /** Two ended sessions, each a clean slate: the note was written in both, blanked at each start and end. */
    private val s1 = now - 50 * h
    private val s2 = now - 26 * h
    private fun labRecord() = JSONObject()
        .put("kind", "eumeter-room-data")
        .put("rooms", arr(JSONObject().put("uid", LAB).put("name", "Lab").put("deletedAt", JSONObject.NULL)
            .put("config", JSONObject().put("requireSession", true).put("sessionCleanSlate", true).toString())))
        .put("metrics", arr(metric("n-lab", "Lab notes"), metric("c-cups", "Cups", "INTEGER")))
        .put("roomSessions", arr(session("s1", s1, s1 + 2 * h), session("s2", s2, s2 + h)))
        .put("writers", arr(JSONObject().put("writerId", "w-phone").put("name", "Pixel").put("updatedAt", 1)))
        .put("metricEntries", arr(
            entry("r1", "n-lab", s1, reset = true), entry("v1", "n-lab", s1 + 10 * 60_000, "s1"), entry("v2", "n-lab", s1 + h, "s1"),
            entry("r2", "n-lab", s1 + 2 * h, reset = true),
            entry("r3", "n-lab", s2, reset = true), entry("v3", "n-lab", s2 + 30 * 60_000, "s2"),
            entry("r4", "n-lab", s2 + h, reset = true),
            entry("k1", "c-cups", s1 + h, "s1"), entry("k2", "c-cups", s1 + h + 1, "s1"),
            entry("old", "n-lab", 100), // before sessions were on: outside any session
        ))

    private fun mainRecord() = JSONObject()
        .put("rooms", arr(JSONObject().put("uid", LAB).put("name", "Lab").put("deletedAt", JSONObject.NULL).put("updatedAt", 5)))
        .put("metrics", JSONArray()).put("drawers", JSONArray())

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

    private fun journal(vararg rows: Pair<String, JSONObject>) = buildString {
        appendLine(JSONObject().put("kind", "eumeter-journal").put("writer", "w-desk").toString())
        rows.forEach { (t, r) -> appendLine(JSONObject().put("table", t).put("row", r).toString()) }
    }

    private fun model(extra: Map<String, String> = emptyMap()): RecordMap.Model {
        val files = mapOf("data.json" to mainRecord().toString(), "rooms/Lab/data.json" to labRecord().toString()) + extra
        val f = Fake(files)
        val main = RecordMap.tablesOf(f, "data.json", setOf("metrics", "drawers", "rooms", "layouts", "roomLayouts", "removedPanels", "roomSessions", "writers"))!!
        val rooms = RecordMap.roomFolders(f).map { (d, p) -> RecordMap.RoomFolder(d, p, RecordMap.tablesOf(f, "$d/data.json", setOf("metrics", "drawers", "rooms", "roomLayouts", "roomSessions", "writers"))!!) }
        return RecordMap.build(main, rooms, now)
    }

    @Test fun resetsAreBlankSlatesNotVersions() {
        val m = model()
        val n = m.thingBy["n-lab"]!!
        assertEquals("three written versions and the old one; the four resets are not versions", 4, n.entries)
        assertTrue("its newest row is the reset at the last session's end: empty now", n.emptyNow)
        assertEquals(2, n.bySession["s1"]!!.count)
        assertEquals(1, n.bySession["s2"]!!.count)
        assertEquals(1, n.bySession[""]!!.count)
        assertEquals(setOf("s1", "s2"), n.sessionUids)
    }

    @Test fun theRoomSaysNoSessionIsOpenAndWhatThatMeans() {
        val m = model()
        val lab = m.roomBy[LAB]!!
        assertTrue(lab.usesSessions); assertTrue(lab.cleanSlate)
        assertEquals(listOf("s2", "s1"), lab.sessions.map { it.uid })
        assertEquals("Pixel", lab.sessions.first().device)
        val rows = RecordNav.rows(m, RecordNav.room(LAB), now)
        val status = rows.first()
        assertEquals(RecordNav.RowKind.STATUS, status.kind)
        assertEquals("No session open now", status.title)
        assertTrue(status.facts.first().contains("empty until the next one"))
        assertEquals(RecordNav.sessions(LAB), rows[1].opens)
        assertEquals(listOf("2 sessions", "last " + RecordNav.whenWords(s2)), rows[1].facts)
        // the note: told by its sessions, empty now, and a tap shows its sessions here
        val note = rows.single { it.key == "t:n-lab" }
        assertEquals(listOf("2 sessions", "4 versions", "empty now — no session open", "no tile"), note.facts)
        assertEquals(RecordNav.per("n-lab"), note.opens)
        assertTrue("its menu still opens it in eumeter", RecordNav.Act.OPEN_IN_EUMETER in RecordNav.acts(m, listOf(note.item!!)))
        // the room's row in the main record counts its sessions
        assertTrue(RecordNav.rows(m, RecordNav.TOP, now).single { it.key == "r:$LAB" }.facts.contains("2 sessions"))
    }

    @Test fun aNotesVersionsAreGroupedBySession() {
        val m = model()
        val rows = RecordNav.rows(m, RecordNav.per("n-lab"), now)
        assertEquals("t:n-lab", rows[0].key)
        assertNull("the thing itself, on its own page, opens in eumeter", rows[0].opens)
        assertEquals("No session open now", rows[1].title)
        assertTrue(rows[1].facts.single().startsWith("empty until the next one"))
        val sessions = rows.filter { it.kind == RecordNav.RowKind.SESSION }
        assertEquals(listOf(RecordNav.whenWords(s2), RecordNav.whenWords(s1)), sessions.map { it.title })
        assertEquals("1 version", sessions[0].facts.last())
        assertEquals("2 versions", sessions[1].facts.last())
        assertTrue(sessions[1].facts.contains("on Pixel"))
        assertTrue(sessions[1].facts.first().startsWith("2 h"))
        assertEquals(RecordNav.session("s1"), sessions[1].opens)
        assertEquals("Outside sessions", rows.last().title)
        assertEquals("Lab notes", RecordNav.title(m, RecordNav.per("n-lab")))
        assertEquals(RecordNav.room(LAB), RecordNav.parent(m, RecordNav.per("n-lab")))
        assertEquals("Lab › Home", RecordNav.subtitle(m, RecordNav.per("n-lab")))
    }

    @Test fun aSessionShowsWhatWasWrittenInItByName() {
        val m = model()
        val rows = RecordNav.rows(m, RecordNav.session("s1"), now)
        assertEquals("Ended", rows[0].title)
        val things = rows.filter { it.kind == RecordNav.RowKind.THING }
        assertEquals(setOf("Lab notes", "Cups"), things.map { it.title }.toSet())
        assertEquals(listOf("2 versions in this session"), things.single { it.title == "Lab notes" }.facts)
        assertEquals(listOf("2 entries in this session"), things.single { it.title == "Cups" }.facts)
        assertEquals(RecordNav.sessions(LAB), RecordNav.parent(m, RecordNav.session("s1")))
        assertEquals(listOf("eumeter", "Lab", "Sessions", "Session " + RecordNav.whenWords(s1)), RecordNav.crumbs(m, RecordNav.session("s1")).map { it.first })
        // the room's sessions list: the status, then each session, newest first
        val list = RecordNav.rows(m, RecordNav.sessions(LAB), now)
        assertEquals(listOf(RecordNav.RowKind.STATUS, RecordNav.RowKind.SESSION, RecordNav.RowKind.SESSION), list.map { it.kind })
        assertEquals("1 thing", list[1].facts.last())
        assertEquals("2 things", list[2].facts.last())
    }

    @Test fun aSessionStartedMinutesAgoIsReadFromTheJournal() {
        // the desktop started s3 and wrote in it; data.json hasn't been written since — only the journal has it
        val s3 = now - 20 * 60_000
        val m = model(mapOf("rooms/Lab/journal/w-desk.jsonl" to journal(
            "roomSessions" to session("s3", s3, null, writer = "w-desk"),
            "writers" to JSONObject().put("writerId", "w-desk").put("name", "Desk").put("updatedAt", 2),
            "metricEntries" to entry("r5", "n-lab", s3, reset = true),
            "metricEntries" to entry("v4", "n-lab", s3 + 5 * 60_000, "s3"),
            // v2 deleted on the desktop after the snapshot: the journal's newer copy wins
            "metricEntries" to entry("v2", "n-lab", s1 + h, "s1", updated = now - 60_000, dead = true),
        )))
        val lab = m.roomBy[LAB]!!
        assertEquals(listOf("s3"), lab.openSessions.map { it.uid })
        assertEquals("Desk", lab.openSessions.single().device)
        val n = m.thingBy["n-lab"]!!
        assertFalse(n.emptyNow)
        assertEquals(1, n.bySession["s1"]!!.count)
        assertEquals(1, n.bySession["s3"]!!.count)
        val rows = RecordNav.rows(m, RecordNav.room(LAB), now)
        assertEquals("Session open now", rows[0].title)
        assertTrue(rows[0].facts.contains("20 min so far"))
        assertTrue(rows.single { it.key == "t:n-lab" }.facts.contains("this session: 1 version"))
        val per = RecordNav.rows(m, RecordNav.per("n-lab"), now)
        assertEquals("Session open now", per[1].title)
        assertEquals(listOf("written in it: 1 version"), per[1].facts)
        assertEquals(RecordNav.whenWords(s3), per.first { it.kind == RecordNav.RowKind.SESSION }.title)
    }

    @Test fun anOpenSessionWithNothingWrittenSaysSo() {
        val s3 = now - 5 * 60_000
        val m = model(mapOf("rooms/Lab/journal/w-phone.jsonl" to journal(
            "roomSessions" to session("s3", s3, null),
            "metricEntries" to entry("r5", "n-lab", s3, reset = true),
        )))
        val per = RecordNav.rows(m, RecordNav.per("n-lab"), now)
        assertEquals(listOf("nothing written in it yet — empty so far"), per[1].facts)
        assertTrue(RecordNav.rows(m, RecordNav.room(LAB), now).single { it.key == "t:n-lab" }.facts.contains("empty in this session so far"))
    }

    @Test fun aRoomThatNeverHeldASessionSaysNothingOfThem() {
        val rec = labRecord().put("roomSessions", JSONArray())
        val f = Fake(mapOf("data.json" to mainRecord().toString(), "rooms/Lab/data.json" to rec.toString()))
        val m = RecordMap.load(f)
        assertTrue(RecordNav.rows(m, RecordNav.room(LAB), now).none { it.kind == RecordNav.RowKind.STATUS || it.title == "Sessions" })
        assertEquals(listOf("4 versions", "no tile"), RecordNav.rows(m, RecordNav.room(LAB), now).single { it.key == "t:n-lab" }.facts)
    }

    @Test fun readingNeverWrites() {
        // the access offers no way to write; loading twice reads the same and caches until a file moves
        val files = mapOf("data.json" to mainRecord().toString(), "rooms/Lab/data.json" to labRecord().toString())
        val f = Fake(files)
        val a = RecordMap.load(f)
        assertTrue(a === RecordMap.load(f))
        assertEquals(files, f.files)
    }
}

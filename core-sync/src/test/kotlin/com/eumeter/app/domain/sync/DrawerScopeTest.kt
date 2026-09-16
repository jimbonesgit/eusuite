package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Filing cabinets through the room scope (FILING_CABINET_SPEC.md §3, §11). */
class DrawerScopeTest {

    private fun row(uid: String, stamp: Long = 1L, writer: String = "w1", vararg refs: Pair<String, Any?>) =
        JSONObject().apply {
            put("uid", uid)
            put("updatedAt", stamp)
            put("writerId", writer)
            refs.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) }
        }

    private fun JSONObject.uids(table: String): Set<String> {
        val arr = optJSONArray(table) ?: return emptySet()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("uid") }.toSet()
    }

    private fun full(vararg tables: Pair<String, List<JSONObject>>) = JSONObject().apply {
        tables.forEach { (name, rows) ->
            put(name, JSONArray().also { arr -> rows.forEach { arr.put(it) } })
        }
    }

    private val drawers = listOf(
        row("cabHome", 1, "w1", "parentUid" to null, "roomUid" to null),
        row("cabA", 1, "w1", "parentUid" to null, "roomUid" to "roomA"),
        row("drA1", 1, "w1", "parentUid" to "cabA", "roomUid" to null),
        row("drA1x", 1, "w1", "parentUid" to "drA1", "roomUid" to null),
        row("drHome1", 1, "w1", "parentUid" to "cabHome", "roomUid" to null),
    )

    @Test fun `drawers is a merged, ingested, room-scoped table`() {
        assertTrue("drawers" in MergeCore.MERGE_IDENTITY.keys)
        assertTrue("drawers" in IngestPlanner.APPLY_ORDER)
        assertTrue("drawers" in RoomScope.ROOM_TABLES)
    }

    @Test fun `a room's drawers are its cabinets and everything beneath them`() {
        assertEquals(setOf("cabA", "drA1", "drA1x"), RoomScope.roomDrawerUids(drawers, "roomA"))
        assertEquals(emptySet<String>(), RoomScope.roomDrawerUids(drawers, "roomZ"))
    }

    @Test fun `filterRecord carries the room's drawers and the notes filed in them`() {
        val rec = full(
            "rooms" to listOf(row("roomA")),
            "drawers" to drawers,
            "metrics" to listOf(
                row("noteDeep", 1, "w1", "drawerUid" to "drA1x"),
                row("noteHome", 1, "w1", "drawerUid" to "drHome1"),
                row("placed", 1, "w1"),
            ),
            "metricEntries" to listOf(
                row("entDeep", 1, "w1", "metricUid" to "noteDeep"),
                row("entHome", 1, "w1", "metricUid" to "noteHome"),
            ),
        )
        val out = RoomScope.filterRecord(rec, "roomA", roomMetricUids = setOf("placed"))
        assertEquals(setOf("cabA", "drA1", "drA1x"), out.uids("drawers"))
        assertEquals(setOf("noteDeep", "placed"), out.uids("metrics"))
        assertEquals(setOf("entDeep"), out.uids("metricEntries"))
    }

    @Test fun `stripRoomScope removes the room's drawers and filed notes from main`() {
        val main = full(
            "rooms" to listOf(row("roomA")),
            "drawers" to drawers,
            "metrics" to listOf(
                row("noteDeep", 1, "w1", "drawerUid" to "drA1x"),
                row("noteHome", 1, "w1", "drawerUid" to "drHome1"),
            ),
        )
        val roomRec = RoomScope.filterRecord(main, "roomA", emptySet())
        RoomScope.stripRoomScope(main, listOf(roomRec), emptySet(), emptySet())
        assertEquals(setOf("cabHome", "drHome1"), main.uids("drawers"))
        assertEquals(setOf("noteHome"), main.uids("metrics"))
    }

    @Test fun `guardForeign accepts drawers that chain to the room and rejects the rest`() {
        val foreign = mapOf(
            "drawers" to listOf(
                row("cabA", 2, "w2", "parentUid" to null, "roomUid" to "roomA"),
                row("drNew", 2, "w2", "parentUid" to "cabA", "roomUid" to null),
                row("drKnownChild", 2, "w2", "parentUid" to "drA1", "roomUid" to null),
                row("cabOther", 2, "w2", "parentUid" to null, "roomUid" to "roomB"),
                row("drOrphan", 2, "w2", "parentUid" to "nowhere", "roomUid" to null),
            ),
        )
        val g = RoomScope.guardForeign(
            foreign, "roomA",
            localInScopeUids = mapOf("drawers" to setOf("cabA", "drA1")),
            localOutsideUids = mapOf("drawers" to setOf("cabHome")),
        )
        val accepted = g.accepted["drawers"].orEmpty().map { it.optString("uid") }.toSet()
        assertEquals(setOf("cabA", "drNew", "drKnownChild"), accepted)
        assertTrue(g.rejected.any { it.startsWith("drawers cabOther") })
        assertTrue(g.rejected.any { it.startsWith("drawers drOrphan") })
    }

    @Test fun `default cabinet uids converge and look like every other uid`() {
        val a = SyncStamp.defaultCabinetUid("room-1")
        assertEquals(a, SyncStamp.defaultCabinetUid("room-1"))
        assertEquals(32, a.length)
        assertEquals(32, SyncStamp.HOME_CABINET_UID.length)
        assertFalse(a == SyncStamp.defaultCabinetUid("room-2"))
        assertFalse(a == SyncStamp.HOME_CABINET_UID)
    }

    @Test fun `unsorted cabinet uids converge, differ per record, and never collide with legacy defaults`() {
        val a = SyncStamp.unsortedCabinetUid("room-1")
        assertEquals(a, SyncStamp.unsortedCabinetUid("room-1"))
        assertEquals(32, a.length)
        assertEquals(32, SyncStamp.HOME_UNSORTED_UID.length)
        assertFalse(a == SyncStamp.unsortedCabinetUid("room-2"))
        assertFalse(a == SyncStamp.defaultCabinetUid("room-1"))
        assertFalse(SyncStamp.HOME_UNSORTED_UID == SyncStamp.HOME_CABINET_UID)
        assertEquals(SyncStamp.HOME_UNSORTED_UID, SyncStamp.unsortedUidFor(null))
        assertEquals(SyncStamp.HOME_UNSORTED_UID, SyncStamp.unsortedUidFor(""))
        assertEquals(a, SyncStamp.unsortedUidFor("room-1"))
        assertTrue(SyncStamp.isUnsortedUid(a, "room-1"))
        assertFalse(SyncStamp.isUnsortedUid(a, null))
        assertTrue(SyncStamp.isLegacyDefaultUid(SyncStamp.HOME_CABINET_UID, null))
        assertTrue(SyncStamp.isLegacyDefaultUid(SyncStamp.defaultCabinetUid("room-1"), "room-1"))
        assertFalse(SyncStamp.isLegacyDefaultUid(a, "room-1"))
    }
}

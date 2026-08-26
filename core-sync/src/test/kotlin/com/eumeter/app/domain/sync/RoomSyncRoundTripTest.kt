package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Two PEOPLE sharing one room folder (SYNC_ENGINE_SPEC.md §10), simulated at
 * the pure layer: each participant is a full record + a room-scope view; the
 * shared folder is a room record (v2) + per-writer journals. Proves the whole
 * chain composes: filterRecord → merge → guardForeign → plan → converged
 * records, with general data never crossing and clobbers rejected.
 */
class RoomSyncRoundTripTest {

    private fun row(uid: String, stamp: Long, writer: String, vararg refs: Pair<String, Any?>) =
        JSONObject().apply {
            put("uid", uid)
            put("updatedAt", stamp)
            put("writerId", writer)
            refs.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) }
        }

    /** A participant: full main-format record + which metrics their layout puts in the room. */
    private class Person(val writerId: String) {
        val tables = mutableMapOf<String, MutableList<JSONObject>>()
        val roomMetricUids = mutableSetOf<String>()
        fun add(table: String, row: JSONObject) {
            tables.getOrPut(table) { mutableListOf() } += row
        }
        fun fullRecord(): JSONObject = JSONObject().apply {
            put("exportedAt", 1L)
            RoomScope.ROOM_TABLES.forEach { t ->
                put(t, JSONArray().also { arr -> tables[t].orEmpty().forEach { arr.put(it) } })
            }
        }
        fun uids(table: String) = tables[table].orEmpty().mapNotNull { MergeCore.uidOf(it) }.toSet()

        /** Ingest a guarded foreign set the way the applier does: LWW/insert. */
        fun apply(accepted: Map<String, List<JSONObject>>) {
            for ((table, rows) in accepted) {
                val local = tables.getOrPut(table) { mutableListOf() }
                for (row in rows) {
                    val uid = MergeCore.uidOf(row) ?: continue
                    val at = local.indexOfFirst { MergeCore.uidOf(it) == uid }
                    if (at < 0) local += row
                    else if (MergeCore.stampOf(row) > MergeCore.stampOf(local[at])) local[at] = row
                }
            }
        }

        fun inScope(roomUid: String): Map<String, Set<String>> {
            val rec = RoomScope.filterRecord(fullRecord(), roomUid, roomMetricUids)
            return RoomScope.ROOM_TABLES.associateWith { t ->
                val arr = rec.optJSONArray(t) ?: return@associateWith emptySet()
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("uid") }.toSet()
            }
        }
        fun outside(roomUid: String): Map<String, Set<String>> {
            val ins = inScope(roomUid)
            return RoomScope.ROOM_TABLES.associateWith { t -> uids(t) - ins.getValue(t) }
        }
    }

    /** The shared folder: a room record + per-writer journal texts. */
    private class RoomFolder {
        var dataJson: JSONObject? = null
        val journals = mutableMapOf<String, StringBuilder>()

        fun publish(person: Person, roomUid: String) {
            val fresh = RoomScope.filterRecord(person.fullRecord(), roomUid, person.roomMetricUids)
            dataJson?.let { MergeCore.mergeRetainedEntries(fresh, listOf(it)) }
            dataJson = fresh
            // Journal: this writer's room-scoped rows (full-state lines).
            val j = journals.getOrPut(person.writerId) {
                StringBuilder(Journal.headerLine(person.writerId)).append('\n')
            }
            RoomScope.ROOM_TABLES.forEach { t ->
                val arr = fresh.optJSONArray(t) ?: return@forEach
                for (i in 0 until arr.length()) {
                    val r = arr.optJSONObject(i) ?: continue
                    if (r.optString("writerId") == person.writerId) {
                        j.append(Journal.line(t, r)).append('\n')
                    }
                }
            }
        }

        fun foreignRows(): Map<String, List<JSONObject>> {
            val out = mutableMapOf<String, MutableList<JSONObject>>()
            dataJson?.let { d ->
                RoomScope.ROOM_TABLES.forEach { t ->
                    val arr = d.optJSONArray(t) ?: return@forEach
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { out.getOrPut(t) { mutableListOf() } += it }
                    }
                }
            }
            journals.values.forEach { j ->
                Journal.parse(j.toString()).forEach { (t, r) ->
                    if (t in RoomScope.ROOM_TABLES) out.getOrPut(t) { mutableListOf() } += r
                }
            }
            return out
        }
    }

    private fun pull(person: Person, folder: RoomFolder, roomUid: String): RoomScope.Guarded {
        val g = RoomScope.guardForeign(
            folder.foreignRows(), roomUid,
            person.inScope(roomUid), person.outside(roomUid),
        )
        person.apply(g.accepted)
        return g
    }

    @Test
    fun `host and joiner converge, general data never crosses, clobbers rejected`() {
        val roomUid = "room1"
        // ── Alice hosts: a room with one owned metric, plus PRIVATE data.
        val alice = Person("wA").apply {
            add("rooms", row(roomUid, 1, "wA"))
            add("metrics", row("metShared", 1, "wA"))
            roomMetricUids += "metShared"
            add("metricEntries", row("entA1", 2, "wA", "metricUid" to "metShared"))
            add("metrics", row("metPrivate", 1, "wA"))
            add("pulses", row("pulPrivateA", 1, "wA"))
        }
        val folder = RoomFolder()
        folder.publish(alice, roomUid)

        // Privacy: nothing outside the room's scope reached the folder.
        val published = folder.dataJson!!
        val pubMetricUids = (0 until published.getJSONArray("metrics").length())
            .map { published.getJSONArray("metrics").getJSONObject(it).getString("uid") }
        assertEquals(listOf("metShared"), pubMetricUids)
        assertEquals(0, published.getJSONArray("pulses").length())

        // ── Bob joins: pulls the folder into an empty record.
        val bob = Person("wB")
        val joined = pull(bob, folder, roomUid)
        assertTrue(joined.rejected.isEmpty())
        bob.roomMetricUids += "metShared"   // interior placement claims it
        assertEquals(setOf(roomUid), bob.uids("rooms"))
        assertEquals(setOf("entA1"), bob.uids("metricEntries"))

        // ── Bob records in the room (plus private data of his own) and publishes.
        bob.add("metricEntries", row("entB1", 3, "wB", "metricUid" to "metShared"))
        bob.add("notes", row("notePrivateB", 3, "wB"))
        folder.publish(bob, roomUid)

        // Bob's private note never entered the folder.
        assertEquals(0, folder.dataJson!!.getJSONArray("notes").length())

        // ── Alice pulls: sees Bob's entry; her private rows are untouched.
        val alicePull = pull(alice, folder, roomUid)
        assertTrue(alicePull.rejected.isEmpty())
        assertEquals(setOf("entA1", "entB1"), alice.uids("metricEntries"))
        assertEquals(setOf("metShared", "metPrivate"), alice.uids("metrics"))

        // ── Concurrent edit of the same entry: higher stamp wins on both sides.
        bob.tables["metricEntries"]!!.replaceAll {
            if (MergeCore.uidOf(it) == "entA1") row("entA1", 9, "wB", "metricUid" to "metShared") else it
        }
        folder.publish(bob, roomUid)
        pull(alice, folder, roomUid)
        val aliceEntA1 = alice.tables["metricEntries"]!!.first { MergeCore.uidOf(it) == "entA1" }
        assertEquals(9L, MergeCore.stampOf(aliceEntA1))
        assertEquals("wB", aliceEntA1.optString("writerId"))

        // ── A malicious folder row aimed at Alice's PRIVATE metric is rejected.
        folder.dataJson!!.getJSONArray("metrics").put(row("metPrivate", 99, "wB"))
        val guarded = pull(alice, folder, roomUid)
        assertTrue(guarded.rejected.any { "metPriva" in it && "outside this room" in it })
        val privately = alice.tables["metrics"]!!.first { MergeCore.uidOf(it) == "metPrivate" }
        assertEquals("wA", privately.optString("writerId"))
        assertEquals(1L, MergeCore.stampOf(privately))
    }

    @Test
    fun `leaving keeps history and stops the flow without tombstoning the folder`() {
        val roomUid = "room1"
        val alice = Person("wA").apply {
            add("rooms", row(roomUid, 1, "wA"))
            add("metrics", row("metShared", 1, "wA"))
            roomMetricUids += "metShared"
        }
        val folder = RoomFolder()
        folder.publish(alice, roomUid)
        val bob = Person("wB")
        pull(bob, folder, roomUid)
        bob.roomMetricUids += "metShared"

        // Bob leaves: local tombstone; his app drops the link BEFORE exporting,
        // so the folder never sees his tombstone (nothing published after).
        bob.tables["rooms"]!!.replaceAll {
            if (MergeCore.uidOf(it) == roomUid) row(roomUid, 5, "wB", "deletedAt" to 5L) else it
        }
        // Folder record still carries the LIVE room row.
        val roomRow = folder.dataJson!!.getJSONArray("rooms").getJSONObject(0)
        assertTrue(roomRow.isNull("deletedAt"))
        // Bob keeps what he had from his membership.
        assertEquals(setOf("metShared"), bob.uids("metrics"))

        // Even if a tombstoned room row somehow lands in the folder, Alice's
        // guard refuses it — one person's leave can never kill the room.
        folder.dataJson!!.getJSONArray("rooms").put(row(roomUid, 9, "wB", "deletedAt" to 9L))
        val g = pull(alice, folder, roomUid)
        assertTrue(g.rejected.any { "leave is local-only" in it })
        val aliceRoom = alice.tables["rooms"]!!.first { MergeCore.uidOf(it) == roomUid }
        assertTrue(aliceRoom.isNull("deletedAt"))
    }
}

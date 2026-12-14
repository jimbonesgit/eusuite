package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Full physical separation (SYNC_ENGINE_SPEC.md §10, Jim 2026-08-25):
 * main data.json = the user's GENERAL record only. Room content lives solely
 * in room folders; foreign-authored rows never enter the main record at all.
 */
class StripRoomScopeTest {

    private fun row(uid: String, writer: String = "wMine", vararg refs: Pair<String, Any?>) =
        JSONObject().apply {
            put("uid", uid)
            put("updatedAt", 1L)
            put("writerId", writer)
            refs.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) }
        }

    private fun JSONObject.uids(table: String): Set<String> {
        val arr = optJSONArray(table) ?: return emptySet()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("uid") }.toSet()
    }

    private fun mainRecord() = JSONObject().apply {
        put("rooms", JSONArray()
            .put(row("roomMine", "wMine"))
            .put(row("roomJoined", "wPeer"))
            .put(row("roomDead", "wMine", "deletedAt" to 5L)))
        put("roomSessions", JSONArray()
            .put(row("sessMine", "wMine", "roomUid" to "roomMine"))
            .put(row("sessDead", "wMine", "roomUid" to "roomDead")))
        put("metrics", JSONArray()
            .put(row("metGeneral"))
            .put(row("metRoom"))
            .put(row("metDead")))
        put("metricEntries", JSONArray()
            .put(row("entGeneral", "wMine", "metricUid" to "metGeneral"))
            .put(row("entRoom", "wMine", "metricUid" to "metRoom"))
            .put(row("entDead", "wMine", "metricUid" to "metDead"))
            .put(row("entPeer", "wPeer", "metricUid" to "metGeneral")))
        put("pulses", JSONArray()
            .put(row("pulGeneral"))
            .put(row("pulRoomOnly", "wMine", "roomUid" to "roomMine").put("inRoomOnly", true))
            .put(row("pulBoth", "wMine", "roomUid" to "roomMine").put("inRoomOnly", false)))
        put("notes", JSONArray())
        put("hues", JSONArray())
        put("audioRecordings", JSONArray())
        put("goalExprHistory", JSONArray())
        put("surveys", JSONArray())
        put("surveyQuestions", JSONArray())
        put("surveyVersions", JSONArray())
        put("surveyResponses", JSONArray())
        put("answers", JSONArray())
        put("annotations", JSONArray()
            .put(row("annRoom", "wMine", "entryUid" to "entRoom"))
            .put(row("annGeneral", "wMine", "entryUid" to "entGeneral")))
    }

    /** The live room's record — its uid sets ARE the closure. */
    private fun liveRoomRecord() = JSONObject().apply {
        put("rooms", JSONArray().put(row("roomMine")))
        put("roomSessions", JSONArray().put(row("sessMine", "wMine", "roomUid" to "roomMine")))
        put("metrics", JSONArray().put(row("metRoom")))
        put("metricEntries", JSONArray().put(row("entRoom", "wMine", "metricUid" to "metRoom")))
        put("pulses", JSONArray()
            .put(row("pulRoomOnly", "wMine", "roomUid" to "roomMine").put("inRoomOnly", true))
            .put(row("pulBoth", "wMine", "roomUid" to "roomMine").put("inRoomOnly", false)))
        put("annotations", JSONArray().put(row("annRoom", "wMine", "entryUid" to "entRoom")))
    }

    @Test
    fun `room content leaves main - general data, definitions, and BOTH captures stay`() {
        val main = mainRecord()
        val removed = RoomScope.stripRoomScope(
            main,
            roomRecords = listOf(liveRoomRecord()),
            linkedRoomUids = setOf("roomJoined"),
            foreignWriterIds = setOf("wPeer"),
        )
        // Definitions of MY rooms stay (deletion propagates between my
        // devices); the joined room's row leaves entirely.
        assertEquals(setOf("roomMine", "roomDead"), main.uids("rooms"))
        // The strip takes out exactly what the records it is given list.
        // Given the live room's record ALONE, the deleted room's content is
        // left in main: which is why the caller must pass a record for
        // every room that has a row (the next test).
        assertEquals(setOf("sessDead"), main.uids("roomSessions"))
        assertEquals(setOf("metGeneral", "metDead"), main.uids("metrics"))
        assertEquals(setOf("entGeneral", "entDead"), main.uids("metricEntries"))
        // Captures honor the user's per-kind choice: room-only leaves,
        // "both" stays general too.
        assertEquals(setOf("pulGeneral", "pulBoth"), main.uids("pulses"))
        // Annotations follow their target.
        assertEquals(setOf("annGeneral"), main.uids("annotations"))
        // The foreign net: another person's row never sits in my record,
        // even attached to a general metric.
        assertEquals(false, main.uids("metricEntries").contains("entPeer"))
        assertEquals(2, removed["metricEntries"]) // entRoom (closure) + entPeer (foreign)
    }

    /**
     * NOTHING REVERTS (Jim, 2026-12-14: a deleted room's content is "tied
     * to dead room and restorable"). The deleted room's record is cut like
     * any room's and passed with the others: its content leaves main exactly
     * as a live room's does, and the record holds it. The record carries no
     * row of the room itself (its tombstone stays the owner's own, in main).
     */
    @Test
    fun `a deleted room's content leaves main like a live room's, and its record holds it`() {
        val main = mainRecord()
        val dead = RoomScope.filterRecord(main, "roomDead", setOf("metDead")).put("rooms", JSONArray())
        assertEquals(setOf("sessDead"), dead.uids("roomSessions"))
        assertEquals(setOf("metDead"), dead.uids("metrics"))
        assertEquals(setOf("entDead"), dead.uids("metricEntries"))
        RoomScope.stripRoomScope(
            main,
            roomRecords = listOf(liveRoomRecord(), dead),
            linkedRoomUids = setOf("roomJoined"),
            foreignWriterIds = setOf("wPeer"),
        )
        assertEquals("the tombstone stays in main: how the deletion reaches my devices", setOf("roomMine", "roomDead"), main.uids("rooms"))
        assertEquals(emptySet<String>(), main.uids("roomSessions"))
        assertEquals(setOf("metGeneral"), main.uids("metrics"))
        assertEquals(setOf("entGeneral"), main.uids("metricEntries"))
        assertEquals(setOf("pulGeneral", "pulBoth"), main.uids("pulses"))
    }

    @Test
    fun `no rooms means nothing changes`() {
        val main = mainRecord()
        val before = main.toString()
        // No live rooms, nothing linked, no foreigners: only nothing-to-strip
        // paths run — general content must be untouched.
        val removed = RoomScope.stripRoomScope(main, emptyList(), emptySet(), emptySet())
        assertEquals(emptyMap<String, Int>(), removed)
        assertEquals(before, main.toString())
    }
}

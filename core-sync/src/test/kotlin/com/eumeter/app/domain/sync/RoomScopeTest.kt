package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomScopeTest {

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
        put("exportedAt", 99L)
        tables.forEach { (name, rows) ->
            put(name, JSONArray().also { arr -> rows.forEach { arr.put(it) } })
        }
    }

    // ── filterRecord ─────────────────────────────────────────────────────

    private fun sampleFull() = full(
        "rooms" to listOf(
            row("roomA", 5, "w1", "startSurveyUid" to "srvA"),
            row("roomB", 5, "w1"),
        ),
        "roomSessions" to listOf(
            row("sessA1", 6, "w1", "roomUid" to "roomA", "startSurveyResponseUid" to "respStart"),
            row("sessB1", 2, "w1", "roomUid" to "roomB"),
        ),
        "metrics" to listOf(
            row("metA", 3, "w1", "surveyUid" to "srvM"),
            row("metGeneral", 3, "w1"),
        ),
        "metricEntries" to listOf(
            row("entA", 7, "w2", "metricUid" to "metA"),
            row("entSess", 4, "w1", "metricUid" to "metGeneral", "sessionUid" to "sessA1"),
            row("entOther", 4, "w1", "metricUid" to "metGeneral"),
        ),
        "pulses" to listOf(
            row("pulRoom", 1, "w1", "roomUid" to "roomA"),
            row("pulSess", 1, "w1", "sessionUid" to "sessA1"),
            row("pulFree", 1, "w1"),
        ),
        "notes" to listOf(row("noteB", 1, "w1", "roomUid" to "roomB")),
        "hues" to emptyList(),
        "audioRecordings" to emptyList(),
        "goalExprHistory" to listOf(
            row("ghA", 1, "w1", "metricUid" to "metA"),
            row("ghG", 1, "w1", "metricUid" to "metGeneral"),
        ),
        "surveys" to listOf(row("srvA", 1, "w1"), row("srvM", 1, "w1"), row("srvX", 1, "w1")),
        "surveyQuestions" to listOf(
            row("qA", 1, "w1", "surveyUid" to "srvA"),
            row("qX", 1, "w1", "surveyUid" to "srvX"),
        ),
        "surveyVersions" to listOf(row("svA", 1, "w1", "surveyUid" to "srvM")),
        "surveyResponses" to listOf(
            row("respStart", 1, "w1"),
            row("respMet", 1, "w1", "metricUid" to "metA"),
            row("respX", 1, "w1"),
        ),
        "answers" to listOf(
            row("ansA", 1, "w1", "responseUid" to "respMet"),
            row("ansX", 1, "w1", "responseUid" to "respX"),
        ),
        "annotations" to listOf(
            row("annA", 8, "w2", "entryUid" to "entA"),
            row("annX", 1, "w1", "entryUid" to "entOther"),
        ),
    ).put("writers", JSONArray().put(JSONObject().put("writerId", "w1").put("name", "Phone")))

    @Test
    fun `filterRecord takes exactly the room's closure`() {
        val rec = RoomScope.filterRecord(sampleFull(), "roomA", setOf("metA"))
        assertEquals(2, rec.optInt("version"))
        assertEquals("eumeter-room-data", rec.optString("kind"))
        assertEquals(setOf("roomA"), rec.uids("rooms"))
        assertEquals(setOf("sessA1"), rec.uids("roomSessions"))
        assertEquals(setOf("metA"), rec.uids("metrics"))
        assertEquals(setOf("entA", "entSess"), rec.uids("metricEntries"))
        assertEquals(setOf("pulRoom", "pulSess"), rec.uids("pulses"))
        assertEquals(emptySet<String>(), rec.uids("notes"))
        assertEquals(setOf("ghA"), rec.uids("goalExprHistory"))
        assertEquals(setOf("srvA", "srvM"), rec.uids("surveys"))
        assertEquals(setOf("qA"), rec.uids("surveyQuestions"))
        assertEquals(setOf("svA"), rec.uids("surveyVersions"))
        assertEquals(setOf("respStart", "respMet"), rec.uids("surveyResponses"))
        assertEquals(setOf("ansA"), rec.uids("answers"))
        assertEquals(setOf("annA"), rec.uids("annotations"))
        // Writers registry passes through; watermarks cover exactly the rows.
        assertEquals(1, rec.optJSONArray("writers")?.length())
        val marks = rec.getJSONObject("journalWatermarks")
        assertEquals(6L, marks.optLong("w1"))   // sessA1 is w1's highest included stamp
        assertEquals(8L, marks.optLong("w2"))   // annA
    }

    /** T77: a room that asks another survey now kept its old sittings' answers and lost the questions they answered. */
    private fun changedSurvey() = full(
        "rooms" to listOf(row("roomA", 5, "w1", "startSurveyUid" to "srvNew")),
        "roomSessions" to listOf(row("sess", 6, "w1", "roomUid" to "roomA", "startSurveyResponseUid" to "resp")),
        "metrics" to emptyList(),
        "surveys" to listOf(row("srvNew"), row("srvOld"), row("srvX")),
        "surveyQuestions" to listOf(row("qNew", 1, "w1", "surveyUid" to "srvNew"), row("qOld", 1, "w1", "surveyUid" to "srvOld"), row("qX", 1, "w1", "surveyUid" to "srvX")),
        "surveyResponses" to listOf(row("resp", 1, "w1", "surveyUid" to "srvOld")),
        "answers" to listOf(row("ans", 1, "w1", "responseUid" to "resp", "questionUid" to "qOld")),
    )

    @Test
    fun `a past session's answers travel with the questions they answered`() {
        val rec = RoomScope.filterRecord(changedSurvey(), "roomA", emptySet())
        assertEquals(setOf("srvNew", "srvOld"), rec.uids("surveys"))
        assertEquals(setOf("qNew", "qOld"), rec.uids("surveyQuestions"))
    }

    @Test
    fun `a survey a room only holds for its past answers stays in the main record too`() {
        val main = changedSurvey()
        RoomScope.stripRoomScope(main, listOf(RoomScope.filterRecord(changedSurvey(), "roomA", emptySet())), setOf("roomA"), emptySet())
        assertEquals(setOf("srvOld", "srvX"), main.uids("surveys"))
        assertEquals(setOf("qOld", "qX"), main.uids("surveyQuestions"))
    }

    @Test
    fun `another device takes in the questions of a past session's answers`() {
        val f = changedSurvey()
        val foreign = listOf("roomSessions", "surveys", "surveyQuestions", "surveyResponses", "answers").associateWith { t ->
            val arr = f.getJSONArray(t); (0 until arr.length()).map { arr.getJSONObject(it) }
        }
        val g = RoomScope.guardForeign(foreign + ("rooms" to listOf(row("roomA", 9, "w1", "startSurveyUid" to "srvNew"))), "roomA", mapOf("rooms" to setOf("roomA")), emptyMap())
        assertEquals(setOf("srvNew", "srvOld"), g.accepted["surveys"].orEmpty().map { it.getString("uid") }.toSet())
        assertEquals(setOf("qNew", "qOld"), g.accepted["surveyQuestions"].orEmpty().map { it.getString("uid") }.toSet())
    }

    /**
     * CONTAINMENT is FILESYSTEM-structural, never JSON-referential: room B
     * living inside room A means B's FOLDER sits inside A's folder, so
     * whoever can reach A reaches B. A's own record must still contain only
     * A's rows — if B's content were folded into A's data.json, B would
     * lose its separate identity and its own separate audience.
     */
    @Test
    fun `a nested room's rows never enter its parent's record`() {
        val fullRec = full(
            "rooms" to listOf(
                row("roomA", 5, "w1"),
                row("roomB", 5, "w1", "parentRoomUid" to "roomA"),
            ),
            "roomSessions" to emptyList(),
            "metrics" to listOf(row("metB", 3, "w1")),
            "metricEntries" to listOf(row("entB", 7, "w1", "metricUid" to "metB")),
            "pulses" to listOf(
                row("pulA", 1, "w1", "roomUid" to "roomA"),
                row("pulB", 1, "w1", "roomUid" to "roomB"),
            ),
            "notes" to emptyList(),
            "hues" to emptyList(),
            "audioRecordings" to emptyList(),
            "goalExprHistory" to emptyList(),
            "surveys" to emptyList(),
            "surveyQuestions" to emptyList(),
            "surveyVersions" to emptyList(),
            "surveyResponses" to emptyList(),
            "answers" to emptyList(),
            "annotations" to emptyList(),
        )
        val recA = RoomScope.filterRecord(fullRec, "roomA", emptySet())
        assertEquals(setOf("roomA"), recA.uids("rooms"))
        assertEquals("parent must not carry the child's captures", setOf("pulA"), recA.uids("pulses"))

        val recB = RoomScope.filterRecord(fullRec, "roomB", setOf("metB"))
        assertEquals(setOf("roomB"), recB.uids("rooms"))
        assertEquals(setOf("pulB"), recB.uids("pulses"))
        assertEquals(setOf("entB"), recB.uids("metricEntries"))
    }

    /** The parent pointer must survive the round trip into the room's own
     *  record — it is how a joining device learns where the room belongs. */
    @Test
    fun `a nested room's record carries its parent pointer`() {
        val fullRec = full(
            "rooms" to listOf(row("roomB", 5, "w1", "parentRoomUid" to "roomA")),
            "roomSessions" to emptyList(),
            "metrics" to emptyList(),
            "metricEntries" to emptyList(),
            "pulses" to emptyList(),
            "notes" to emptyList(),
            "hues" to emptyList(),
            "audioRecordings" to emptyList(),
            "goalExprHistory" to emptyList(),
            "surveys" to emptyList(),
            "surveyQuestions" to emptyList(),
            "surveyVersions" to emptyList(),
            "surveyResponses" to emptyList(),
            "answers" to emptyList(),
            "annotations" to emptyList(),
        )
        val recB = RoomScope.filterRecord(fullRec, "roomB", emptySet())
        val roomRow = recB.optJSONArray("rooms")?.optJSONObject(0)
        assertEquals("roomA", roomRow?.optString("parentRoomUid"))
    }

    /**
     * Room layouts are per participant PER ROOM, and a room's record must
     * carry only its own — otherwise joining one shared room would reveal
     * how you arranged a different one.
     */
    @Test
    fun `a room record carries only its own room's layouts`() {
        val fullRec = full(
            "rooms" to listOf(row("roomA", 5, "w1"), row("roomB", 5, "w1")),
            "roomSessions" to emptyList(),
            "metrics" to emptyList(),
            "metricEntries" to emptyList(),
            "pulses" to emptyList(),
            "notes" to emptyList(),
            "hues" to emptyList(),
            "audioRecordings" to emptyList(),
            "goalExprHistory" to emptyList(),
            "surveys" to emptyList(),
            "surveyQuestions" to emptyList(),
            "surveyVersions" to emptyList(),
            "surveyResponses" to emptyList(),
            "answers" to emptyList(),
            "annotations" to emptyList(),
        ).apply {
            put(
                "roomLayouts",
                JSONArray()
                    .put(row("w1:roomA", 9, "w1", "roomUid" to "roomA"))
                    .put(row("w1:roomB", 9, "w1", "roomUid" to "roomB"))
                    .put(row("w2:roomA", 9, "w2", "roomUid" to "roomA")),
            )
        }
        val recA = RoomScope.filterRecord(fullRec, "roomA", emptySet())
        val layouts = recA.optJSONArray("roomLayouts")
        val uids = (0 until (layouts?.length() ?: 0))
            .mapNotNull { layouts?.optJSONObject(it)?.optString("uid") }.toSet()
        assertEquals(setOf("w1:roomA", "w2:roomA"), uids)
    }

    @Test
    fun `filterRecord for the other room is disjoint`() {
        val rec = RoomScope.filterRecord(sampleFull(), "roomB", emptySet())
        assertEquals(setOf("roomB"), rec.uids("rooms"))
        assertEquals(setOf("sessB1"), rec.uids("roomSessions"))
        assertEquals(setOf("noteB"), rec.uids("notes"))
        assertEquals(emptySet<String>(), rec.uids("metrics"))
        assertEquals(emptySet<String>(), rec.uids("pulses"))
    }

    // ── guardForeign ─────────────────────────────────────────────────────

    @Test
    fun `guard accepts the room's chain and new metrics`() {
        val g = RoomScope.guardForeign(
            foreign = mapOf(
                "rooms" to listOf(row("roomA", 9, "wPeer")),
                "roomSessions" to listOf(row("sessNew", 9, "wPeer", "roomUid" to "roomA")),
                "metrics" to listOf(row("metNew", 9, "wPeer")),
                "metricEntries" to listOf(
                    row("entNew", 9, "wPeer", "metricUid" to "metNew"),
                    row("entSessNew", 9, "wPeer", "sessionUid" to "sessNew"),
                ),
                "pulses" to listOf(row("pulNew", 9, "wPeer", "sessionUid" to "sessNew")),
                "annotations" to listOf(row("annNew", 9, "wPeer", "entryUid" to "entNew")),
            ),
            roomUid = "roomA",
            localInScopeUids = mapOf("rooms" to setOf("roomA")),
            localOutsideUids = mapOf("metrics" to setOf("metGeneral")),
        )
        assertTrue(g.rejected.isEmpty())
        assertEquals(1, g.accepted["rooms"]?.size)
        assertEquals(1, g.accepted["metrics"]?.size)
        assertEquals(2, g.accepted["metricEntries"]?.size)
        assertEquals(1, g.accepted["pulses"]?.size)
        assertEquals(1, g.accepted["annotations"]?.size)
    }

    @Test
    fun `guard rejects clobbers of rows outside the room`() {
        val g = RoomScope.guardForeign(
            foreign = mapOf(
                "metrics" to listOf(row("metGeneral", 99, "wPeer")),
                "pulses" to listOf(row("pulPrivate", 99, "wPeer", "roomUid" to "roomA")),
            ),
            roomUid = "roomA",
            localInScopeUids = emptyMap(),
            localOutsideUids = mapOf(
                "metrics" to setOf("metGeneral"),
                "pulses" to setOf("pulPrivate"),
            ),
        )
        assertTrue(g.accepted["metrics"].isNullOrEmpty())
        assertTrue(g.accepted["pulses"].isNullOrEmpty())
        assertEquals(2, g.rejected.size)
        assertTrue(g.rejected.all { "outside this room" in it })
    }

    @Test
    fun `guard rejects other rooms, room tombstones, and unchained rows`() {
        val g = RoomScope.guardForeign(
            foreign = mapOf(
                "rooms" to listOf(
                    row("roomB", 9, "wPeer"),
                    row("roomA", 9, "wPeer", "deletedAt" to 123L),
                ),
                "roomSessions" to listOf(row("sessB", 9, "wPeer", "roomUid" to "roomB")),
                "pulses" to listOf(row("pulLoose", 9, "wPeer")),
                "annotations" to listOf(row("annLoose", 9, "wPeer", "entryUid" to "nowhere")),
            ),
            roomUid = "roomA",
            localInScopeUids = emptyMap(),
            localOutsideUids = emptyMap(),
        )
        assertTrue(g.accepted.values.all { it.isEmpty() })
        assertEquals(5, g.rejected.size)
        assertTrue(g.rejected.any { "leave is local-only" in it })
    }

    @Test
    fun `guard chains captures through locally known sessions`() {
        val g = RoomScope.guardForeign(
            foreign = mapOf("notes" to listOf(row("noteNew", 9, "wPeer", "sessionUid" to "sessLocal"))),
            roomUid = "roomA",
            localInScopeUids = mapOf("roomSessions" to setOf("sessLocal")),
            localOutsideUids = emptyMap(),
        )
        assertTrue(g.rejected.isEmpty())
        assertEquals(1, g.accepted["notes"]?.size)
    }
}

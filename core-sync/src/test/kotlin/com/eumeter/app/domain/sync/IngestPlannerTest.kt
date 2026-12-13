package com.eumeter.app.domain.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IngestPlannerTest {

    private fun row(uid: String?, stamp: Long, id: Long, ts: Long, note: String? = null, deletedAt: Long? = null) =
        JSONObject().apply {
            put("id", id)
            put("timestamp", ts)
            put("score", 50)
            if (uid != null) put("uid", uid)
            put("updatedAt", stamp)
            if (note != null) put("note", note)
            if (deletedAt != null) put("deletedAt", deletedAt)
        }

    private fun localOf(vararg rows: JSONObject): Map<String, List<IngestPlanner.LocalRow>> =
        mapOf("pulses" to rows.mapIndexed { i, r ->
            IngestPlanner.LocalRow(
                id = r.optLong("id"),
                uid = r.optString("uid"),
                updatedAt = r.optLong("updatedAt"),
                legacyKey = MergeCore.identityKey(r, MergeCore.MERGE_IDENTITY.getValue("pulses")),
            )
        })

    private fun planPulses(
        foreign: List<JSONObject>,
        local: Map<String, List<IngestPlanner.LocalRow>> = emptyMap(),
    ) = IngestPlanner.plan(mapOf("pulses" to foreign), local).tables.first { it.table == "pulses" }

    @Test
    fun `bootstrap - empty database ingests everything as inserts`() {
        val p = planPulses(listOf(row("aa", 100, 1, 10), row("bb", 200, 2, 20)))
        assertEquals(setOf("aa", "bb"), p.inserts.map { it.uid }.toSet())
        assertTrue(p.updates.isEmpty() && p.adoptions.isEmpty())
    }

    @Test
    fun `known uid - strictly newer foreign stamp updates, older or equal leaves local standing`() {
        val local = localOf(row("aa", 100, 5, 10))
        assertEquals(1, planPulses(listOf(row("aa", 150, 9, 10)), local).updates.size)
        assertTrue(planPulses(listOf(row("aa", 100, 9, 10)), local).isEmpty)
        assertTrue(planPulses(listOf(row("aa", 50, 9, 10)), local).isEmpty)
    }

    @Test
    fun `update carries the local row id so the applier edits in place`() {
        val local = localOf(row("aa", 100, 5, 10))
        val u = planPulses(listOf(row("aa", 150, 99, 10, note = "edited")), local).updates.single()
        assertEquals(5L, u.localId)
        assertEquals("aa", u.uid)
        assertEquals("edited", u.row.optString("note"))
    }

    @Test
    fun `tombstone is an ordinary LWW update`() {
        val local = localOf(row("aa", 100, 5, 10))
        val u = planPulses(listOf(row("aa", 150, 9, 10, deletedAt = 149)), local).updates.single()
        assertEquals(149L, u.row.optLong("deletedAt"))
    }

    @Test
    fun `same uid in several sources - the highest stamp is the single candidate`() {
        val p = planPulses(listOf(row("aa", 100, 1, 10, "snapshot"), row("aa", 300, 1, 10, "journal")))
        assertEquals("journal", p.inserts.single().row.optString("note"))
    }

    @Test
    fun `uid-less foreign rows are skipped and counted, never inserted`() {
        val plan = IngestPlanner.plan(mapOf("pulses" to listOf(row(null, 100, 1, 10))), emptyMap())
        assertTrue(plan.tables.first { it.table == "pulses" }.isEmpty)
        assertEquals(1, plan.skippedNoUid["pulses"])
    }

    @Test
    fun `legacy adoption - same legacy key with different uids converges to the smaller uid`() {
        // Local row (id=5, ts=10) got uid "zz" from backfill; the other
        // device backfilled the same logical row as "aa".
        val local = localOf(row("zz", 100, 5, 10))
        // Foreign version older → local content wins but adopts "aa" (smaller).
        val p1 = planPulses(listOf(row("aa", 50, 5, 10)), local)
        assertEquals(listOf(IngestPlanner.Adopt(5L, "aa")), p1.adoptions)
        assertTrue(p1.inserts.isEmpty() && p1.updates.isEmpty())
        // Foreign version newer → foreign content wins under the adopted uid.
        val p2 = planPulses(listOf(row("aa", 150, 5, 10)), local)
        val u = p2.updates.single()
        assertEquals(5L, u.localId)
        assertEquals("aa", u.uid)
        // Foreign uid LARGER than local's → local uid is the adopted one.
        val local2 = localOf(row("aa", 100, 5, 10))
        val p3 = planPulses(listOf(row("zz", 150, 5, 10)), local2)
        assertEquals("aa", p3.updates.single().uid)
    }

    @Test
    fun `maxForeignStamp reports the highest stamp for the clock floor`() {
        val plan = IngestPlanner.plan(
            mapOf("pulses" to listOf(row("aa", 123, 1, 10), row("bb", 999, 2, 20))),
            emptyMap(),
        )
        assertEquals(999L, plan.maxForeignStamp)
    }

    // ── two-device convergence simulation ────────────────────────────────

    private data class SimRow(val uid: String, val stamp: Long, val note: String)

    private fun simApply(state: MutableMap<Long, SimRow>, plan: IngestPlanner.TablePlan): MutableMap<Long, SimRow> {
        var nextId = (state.keys.maxOrNull() ?: 0L) + 1
        plan.inserts.forEach { ins ->
            state[nextId++] = SimRow(ins.uid, ins.row.optLong("updatedAt"), ins.row.optString("note"))
        }
        plan.updates.forEach { u ->
            state[u.localId] = SimRow(u.uid, u.row.optLong("updatedAt"), u.row.optString("note"))
        }
        plan.adoptions.forEach { a ->
            state[a.localId] = state.getValue(a.localId).copy(uid = a.uid)
        }
        return state
    }

    private fun exportOf(state: Map<Long, SimRow>): List<JSONObject> =
        state.map { (id, r) ->
            row(r.uid, r.stamp, id, ts = r.uid.hashCode().toLong(), note = r.note)
        }

    private fun indexOf(state: Map<Long, SimRow>): Map<String, List<IngestPlanner.LocalRow>> =
        mapOf("pulses" to state.map { (id, r) ->
            IngestPlanner.LocalRow(
                id, r.uid, r.stamp,
                legacyKey = MergeCore.identityKey(
                    row(r.uid, r.stamp, id, ts = r.uid.hashCode().toLong()),
                    MergeCore.MERGE_IDENTITY.getValue("pulses"),
                ),
            )
        })

    @Test
    fun `two devices exchanging exports converge to identical uid-stamp-content state`() {
        // Device A: its own row + an edit of the shared row.
        val a = mutableMapOf(
            1L to SimRow("shared", stamp = 300, note = "A's newer edit"),
            2L to SimRow("only-a", stamp = 100, note = "a only"),
        )
        // Device B: an older version of the shared row + its own row.
        val b = mutableMapOf(
            1L to SimRow("shared", stamp = 200, note = "B's older edit"),
            2L to SimRow("only-b", stamp = 150, note = "b only"),
        )

        // B ingests A's export, then A ingests B's (post-ingest) export —
        // the same round-trip a shared folder produces.
        simApply(b, IngestPlanner.plan(mapOf("pulses" to exportOf(a)), indexOf(b)).tables.first { it.table == "pulses" })
        simApply(a, IngestPlanner.plan(mapOf("pulses" to exportOf(b)), indexOf(a)).tables.first { it.table == "pulses" })

        fun canon(s: Map<Long, SimRow>) = s.values.map { it.uid to (it.stamp to it.note) }.toMap()
        assertEquals(canon(a), canon(b))
        assertEquals(300L to "A's newer edit", canon(a)["shared"])
        assertEquals(3, canon(a).size)

        // Idempotence: re-ingesting the other side again changes nothing.
        val before = canon(a)
        simApply(a, IngestPlanner.plan(mapOf("pulses" to exportOf(b)), indexOf(a)).tables.first { it.table == "pulses" })
        assertEquals(before, canon(a))
    }

    @Test
    fun `legacy twins - the larger uid is never inserted even when the snapshot carries both`() {
        // Local holds twin "bb"; the foreign snapshot (our own rows come
        // back to us) carries BOTH "aa" and "bb" with the same legacy key.
        val local = localOf(row("bb", 100, 5, 10))
        val p = planPulses(listOf(row("aa", 100, 5, 10), row("bb", 100, 5, 10)), local)
        assertTrue("no duplicate insert", p.inserts.isEmpty())
        assertEquals(listOf("aa"), p.adoptions.map { it.uid })
    }

    @Test
    fun `legacy twins - a larger foreign uid is never inserted, its newer content lands under ours`() {
        val local = localOf(row("aa", 100, 5, 10))
        val p = planPulses(listOf(row("bb", 500, 5, 10, note = "newer")), local)
        assertTrue(p.inserts.isEmpty() && p.adoptions.isEmpty())
        val u = p.updates.single()
        assertEquals("aa", u.uid)
        assertEquals("newer", u.row.optString("note"))
        // Older content: nothing at all — ours stands, nothing is inserted.
        assertTrue(planPulses(listOf(row("bb", 50, 5, 10)), local).isEmpty)
    }

    // ── Two devices answer the same survey before they meet ──────────────
    //
    // Both mint the same next response id and the same next answer ids, and
    // the answers' legacy key (id, responseId, questionId) has no time in
    // it: the other device's answers matched ours and were taken for OUR
    // rows under another uid. One sitting's answers were overwritten by the
    // other's, on every device after the next export.

    private fun answer(uid: String, stamp: Long, id: Long, responseId: Long, responseUid: String, text: String) =
        JSONObject().put("id", id).put("uid", uid).put("updatedAt", stamp)
            .put("responseId", responseId).put("responseUid", responseUid)
            .put("questionId", 3L).put("questionUid", "q3").put("valueText", text)

    private fun response(uid: String, stamp: Long, id: Long, completedAt: Long) =
        JSONObject().put("id", id).put("uid", uid).put("updatedAt", stamp)
            .put("surveyId", 1L).put("surveyUid", "s1").put("completedAt", completedAt)

    private fun local(table: String, r: JSONObject, vararg parents: String?) = IngestPlanner.LocalRow(
        id = r.optLong("id"), uid = r.optString("uid"), updatedAt = r.optLong("updatedAt"),
        legacyKey = MergeCore.identityKey(r, MergeCore.MERGE_IDENTITY.getValue(table)),
        parentUids = parents.toList(),
    )

    @Test
    fun `answers of another sitting that share id and question are inserted, never taken for ours`() {
        val mineR = response("r-mine", 1_000, 7, completedAt = 1_000)
        val mineA = answer("zz-mine", 1_000, 40, 7, "r-mine", "mine")
        val theirR = response("r-theirs", 2_000, 7, completedAt = 2_000)
        val theirA = answer("aa-theirs", 2_000, 40, 7, "r-theirs", "theirs")
        val plan = IngestPlanner.plan(
            mapOf("surveyResponses" to listOf(theirR, mineR), "answers" to listOf(theirA, mineA)),
            mapOf(
                "surveyResponses" to listOf(local("surveyResponses", mineR, "s1")),
                "answers" to listOf(local("answers", mineA, "r-mine", "q3")),
            ),
        )
        val answers = plan.tables.first { it.table == "answers" }
        assertEquals(listOf("aa-theirs"), answers.inserts.map { it.uid })
        assertTrue("ours is left as it is", answers.updates.isEmpty() && answers.adoptions.isEmpty())
    }

    @Test
    fun `a twin whose parent is the same row under its other uid is still a twin`() {
        // The pre-uid case the legacy key exists for: the response AND its
        // answer were each given two uids; the stale pair still comes back
        // in the snapshot and must not grow a second answer.
        val mineR = response("r-aa", 1_000, 7, completedAt = 1_000)
        val mineA = answer("a-aa", 1_000, 40, 7, "r-aa", "same")
        val staleR = response("r-bb", 1_000, 7, completedAt = 1_000)
        val staleA = answer("a-bb", 1_000, 40, 7, "r-bb", "same")
        val plan = IngestPlanner.plan(
            mapOf("surveyResponses" to listOf(staleR, mineR), "answers" to listOf(staleA, mineA)),
            mapOf(
                "surveyResponses" to listOf(local("surveyResponses", mineR, "s1")),
                "answers" to listOf(local("answers", mineA, "r-aa", "q3")),
            ),
        )
        assertTrue(plan.tables.all { it.inserts.isEmpty() })
    }

    @Test
    fun `a legacy match with nothing said about parents is a twin, as before`() {
        val mineA = answer("a-aa", 1_000, 40, 7, "r-aa", "same")
        val stale = JSONObject(mineA.toString()).put("uid", "a-bb").apply { remove("responseUid"); remove("questionUid") }
        val plan = IngestPlanner.plan(
            mapOf("answers" to listOf(stale)),
            mapOf("answers" to listOf(local("answers", mineA, "r-aa", "q3"))),
        )
        assertTrue(plan.tables.all { it.inserts.isEmpty() })
    }
}

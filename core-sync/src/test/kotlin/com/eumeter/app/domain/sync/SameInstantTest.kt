package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Two devices that stamped ONE row in the same millisecond (Jim,
 * 2026-12-13): before, each kept the version it held, for good. Every
 * newer-wins comparison now asks [MergeCore.newer], which gives an equal
 * stamp to the greater writer id, so both pick the same winner whichever
 * way the versions arrive, and a second look changes nothing.
 */
class SameInstantTest {

    private fun row(writer: String?, note: String, stamp: Long = 500) = JSONObject().apply {
        put("id", 1); put("timestamp", 10); put("score", 50)
        put("uid", "aa"); put("updatedAt", stamp); put("note", note)
        if (writer != null) put("writerId", writer)
    }

    @Test
    fun `the rule - later stamp, then greater writer, never the same version`() {
        assertTrue(MergeCore.newer(row("w1", "x", 501), row("w9", "y", 500)))
        assertFalse(MergeCore.newer(row("w9", "x", 500), row("w1", "y", 501)))
        assertTrue(MergeCore.newer(row("w9", "x"), row("w1", "y")))
        assertFalse(MergeCore.newer(row("w1", "x"), row("w9", "y")))
        assertTrue("a version with a writer beats one without", MergeCore.newer(row("w1", "x"), row(null, "y")))
        assertFalse(MergeCore.newer(row(null, "x"), row("w1", "y")))
        assertFalse("the same version is not newer than itself", MergeCore.newer(row("w1", "x"), row("w1", "x")))
    }

    /** One device's merge of its own file with what the other wrote. */
    private fun retained(mine: JSONObject, theirs: JSONObject): JSONObject {
        val fresh = JSONObject().put("pulses", JSONArray().put(JSONObject(mine.toString())))
        MergeCore.mergeRetainedEntries(fresh, listOf(JSONObject().put("pulses", JSONArray().put(theirs))))
        return fresh.getJSONArray("pulses").getJSONObject(0)
    }

    @Test
    fun `the record file - both devices end with the same version, and stay there`() {
        val a = row("w1", "from the phone")
        val b = row("w9", "from the computer")
        val onA = retained(a, b)
        val onB = retained(b, a)
        assertEquals("from the computer", onA.getString("note"))
        assertEquals(onA.toString(), onB.toString())
        assertEquals(onA.toString(), retained(onA, a).toString())
        assertEquals(onA.toString(), retained(onA, b).toString())
    }

    private fun local(r: JSONObject) = mapOf("pulses" to listOf(IngestPlanner.LocalRow(
        id = 1, uid = "aa", updatedAt = MergeCore.stampOf(r),
        legacyKey = MergeCore.identityKey(r, MergeCore.MERGE_IDENTITY.getValue("pulses")),
        writerId = MergeCore.writerOf(r),
    )))

    private fun plan(mine: JSONObject, vararg foreign: JSONObject) =
        IngestPlanner.plan(mapOf("pulses" to foreign.toList()), local(mine)).tables.first { it.table == "pulses" }

    @Test
    fun `the phone's database - the lesser writer takes the greater's version, the greater keeps its own`() {
        val a = row("w1", "from the phone")
        val b = row("w9", "from the other phone")
        val onA = plan(a, b)
        assertEquals(listOf("from the other phone"), onA.updates.map { it.row.getString("note") })
        assertTrue("the greater writer leaves its own standing", plan(b, a).isEmpty)
        // settled: A now holds b's version; its own old version coming back (the snapshot always carries it) changes nothing
        assertTrue(plan(b, a, b).isEmpty)
    }

    @Test
    fun `several sources - the same winner whatever order they are read in`() {
        val a = row("w1", "one"); val b = row("w9", "two"); val c = row("w5", "three")
        val mine = row("w0", "mine", stamp = 400)
        for (order in listOf(listOf(a, b, c), listOf(c, b, a), listOf(b, a, c), listOf(b, c, a))) {
            assertEquals(listOf("two"), plan(mine, *order.toTypedArray()).updates.map { it.row.getString("note") })
        }
    }

    @Test
    fun `the streamed export - the same winner as the merge in memory`() {
        val a = row("w1", "from the phone")
        val b = row("w9", "from the computer")
        for ((mine, theirs) in listOf(a to b, b to a)) {
            val view = RecordExport.BulkView(listOf(RecordExport.lightOf("pulses", mine))) { JSONObject(mine.toString()) }
            val merge = RecordExport.Retainer("pulses", view)
            merge.offer(theirs)
            assertEquals("from the computer", merge.merged().row(0).getString("note"))
        }
    }
}

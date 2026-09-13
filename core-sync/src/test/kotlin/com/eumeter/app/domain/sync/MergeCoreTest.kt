package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression net for the extracted merge core (sync engine stage 0 —
 * docs/SYNC_ENGINE_SPEC.md §9). These tests encode the CURRENT, shipped
 * behavior of the data.json merge: retention, fresh-wins, tombstone
 * propagation, layout non-merge, and the file-level convergence of two
 * devices sharing a folder. They must stay green through the uid/journal
 * work — any deliberate behavior change extends them first.
 */
class MergeCoreTest {

    // ── helpers ──────────────────────────────────────────────────────────

    private fun pulse(id: Long, ts: Long, note: String? = null, deletedAt: Long? = null) =
        JSONObject().apply {
            put("id", id)
            put("timestamp", ts)
            put("score", 50)
            if (note != null) put("note", note)
            if (deletedAt != null) put("deletedAt", deletedAt)
        }

    private fun export(vararg arrays: Pair<String, List<JSONObject>>) =
        JSONObject().apply {
            put("version", 1)
            put("exportedAt", 1_000L)
            arrays.forEach { (name, rows) ->
                put(name, JSONArray().also { arr -> rows.forEach { arr.put(it) } })
            }
        }

    private fun rows(o: JSONObject, array: String): List<JSONObject> {
        val arr = o.optJSONArray(array) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    private fun keysOf(o: JSONObject, array: String): Set<String> =
        rows(o, array).map {
            MergeCore.identityKey(it, MergeCore.MERGE_IDENTITY.getValue(array))
        }.toSet()

    // ── retention & fresh-wins ───────────────────────────────────────────

    @Test
    fun `entry present only in old copy is retained`() {
        val fresh = export("pulses" to listOf(pulse(1, 100)))
        val old = export("pulses" to listOf(pulse(1, 100), pulse(2, 200)))
        MergeCore.mergeRetainedEntries(fresh, listOf(old))
        assertEquals(setOf("1\u0000100", "2\u0000200"), keysOf(fresh, "pulses"))
    }

    @Test
    fun `same identity - fresh database version wins so edits propagate`() {
        val fresh = export("pulses" to listOf(pulse(1, 100, note = "edited")))
        val old = export("pulses" to listOf(pulse(1, 100, note = "original")))
        MergeCore.mergeRetainedEntries(fresh, listOf(old))
        val merged = rows(fresh, "pulses")
        assertEquals(1, merged.size)
        assertEquals("edited", merged[0].optString("note"))
    }

    @Test
    fun `same id different companion field - both kept (reinstall protection)`() {
        // A reinstall resets autoincrement: new pulse id=1 must not replace
        // the old backed-up pulse id=1 with a different timestamp.
        val fresh = export("pulses" to listOf(pulse(1, 999)))
        val old = export("pulses" to listOf(pulse(1, 100)))
        MergeCore.mergeRetainedEntries(fresh, listOf(old))
        assertEquals(2, rows(fresh, "pulses").size)
    }

    @Test
    fun `tombstone that only the folder remembers is retained`() {
        // The DB lost a row entirely (e.g. old bug); the folder's tombstone
        // must survive the merge so no device ever resurrects the entry.
        val fresh = export("pulses" to emptyList())
        val old = export("pulses" to listOf(pulse(7, 700, deletedAt = 800)))
        MergeCore.mergeRetainedEntries(fresh, listOf(old))
        val merged = rows(fresh, "pulses")
        assertEquals(1, merged.size)
        assertEquals(800L, merged[0].optLong("deletedAt"))
    }

    @Test
    fun `olds are newest-first - first occurrence among olds wins`() {
        val fresh = export("pulses" to emptyList())
        val newer = export("pulses" to listOf(pulse(1, 100, note = "newer")))
        val older = export("pulses" to listOf(pulse(1, 100, note = "older")))
        MergeCore.mergeRetainedEntries(fresh, listOf(newer, older))
        val merged = rows(fresh, "pulses")
        assertEquals(1, merged.size)
        assertEquals("newer", merged[0].optString("note"))
    }

    @Test
    fun `panels and panelMetrics are never merged - layout mirrors current state`() {
        val freshPanel = JSONObject().put("id", 1).put("gridCol", 0)
        val stalePanel = JSONObject().put("id", 99).put("gridCol", 3)
        val fresh = export("panels" to listOf(freshPanel))
        val old = export("panels" to listOf(stalePanel))
        MergeCore.mergeRetainedEntries(fresh, listOf(old))
        val merged = rows(fresh, "panels")
        assertEquals(1, merged.size)
        assertEquals(1L, merged[0].optLong("id"))
    }

    @Test
    fun `every MERGE_IDENTITY array participates in retention`() {
        // One old-only row per mergeable array; all must survive.
        val oldArrays = MergeCore.MERGE_IDENTITY.map { (array, fields) ->
            array to listOf(JSONObject().apply {
                fields.forEachIndexed { i, f -> put(f, "v$i") }
            })
        }.toTypedArray()
        val fresh = export(*MergeCore.MERGE_IDENTITY.keys.map { it to emptyList<JSONObject>() }.toTypedArray())
        val old = export(*oldArrays)
        MergeCore.mergeRetainedEntries(fresh, listOf(old))
        MergeCore.MERGE_IDENTITY.keys.forEach { array ->
            assertEquals("array $array", 1, rows(fresh, array).size)
        }
    }

    // ── two-device simulation (file-level convergence) ───────────────────

    @Test
    fun `two devices sharing a folder converge to the union and stay stable`() {
        // Device A backs up {A1}; device B backs up {B1} merging A's file;
        // A backs up again merging B's file. Both must hold the union, and
        // re-merging must change nothing (idempotence).
        val a1 = pulse(1, 100, note = "from A")
        val b1 = pulse(1, 555, note = "from B") // same autoincrement id on B!

        val folderAfterA = export("pulses" to listOf(a1))

        val bExport = export("pulses" to listOf(b1))
        MergeCore.mergeRetainedEntries(bExport, listOf(folderAfterA))
        assertEquals(2, rows(bExport, "pulses").size)

        val aSecondExport = export("pulses" to listOf(a1))
        MergeCore.mergeRetainedEntries(aSecondExport, listOf(bExport))
        assertEquals(keysOf(bExport, "pulses"), keysOf(aSecondExport, "pulses"))

        // Idempotence: merging the converged file into itself adds nothing.
        val before = keysOf(aSecondExport, "pulses")
        MergeCore.mergeRetainedEntries(aSecondExport, listOf(JSONObject(aSecondExport.toString())))
        assertEquals(before, keysOf(aSecondExport, "pulses"))
        assertEquals(2, rows(aSecondExport, "pulses").size)
    }

    // ── uid-first identity (sync stage 2) ────────────────────────────────

    private fun pulseU(uid: String, stamp: Long, id: Long, ts: Long, note: String? = null) =
        pulse(id, ts, note).put("uid", uid).put("updatedAt", stamp).put("writerId", "w")

    @Test
    fun `same uid - newer folder version replaces the fresh copy in place`() {
        val fresh = export("pulses" to listOf(pulseU("aa", stamp = 100, id = 1, ts = 10, note = "mine")))
        val old = export("pulses" to listOf(pulseU("aa", stamp = 200, id = 7, ts = 10, note = "theirs, newer")))
        MergeCore.mergeRetainedEntries(fresh, listOf(old))
        val merged = rows(fresh, "pulses")
        assertEquals(1, merged.size)
        assertEquals("theirs, newer", merged[0].optString("note"))
    }

    @Test
    fun `same uid - older folder version does not clobber a newer fresh edit`() {
        val fresh = export("pulses" to listOf(pulseU("aa", stamp = 300, id = 1, ts = 10, note = "mine, newer")))
        val old = export("pulses" to listOf(pulseU("aa", stamp = 200, id = 7, ts = 10, note = "stale")))
        MergeCore.mergeRetainedEntries(fresh, listOf(old))
        val merged = rows(fresh, "pulses")
        assertEquals(1, merged.size)
        assertEquals("mine, newer", merged[0].optString("note"))
    }

    @Test
    fun `distinct uids never collapse - both rows kept`() {
        val fresh = export("pulses" to listOf(pulseU("aa", 100, id = 1, ts = 10)))
        val old = export("pulses" to listOf(pulseU("bb", 100, id = 1, ts = 20)))
        MergeCore.mergeRetainedEntries(fresh, listOf(old))
        assertEquals(2, rows(fresh, "pulses").size)
    }

    @Test
    fun `pre-uid duplicate of an upgraded row converges away by legacy key`() {
        // The folder retains an old uid-less copy of a row the device has
        // since stamped with a uid — legacy identity says same row: no dup.
        val fresh = export("pulses" to listOf(pulseU("aa", 100, id = 1, ts = 10, note = "upgraded")))
        val old = export("pulses" to listOf(pulse(1, 10, note = "pre-uid copy")))
        MergeCore.mergeRetainedEntries(fresh, listOf(old))
        val merged = rows(fresh, "pulses")
        assertEquals(1, merged.size)
        assertEquals("upgraded", merged[0].optString("note"))
    }

    @Test
    fun `uid rows converge across two devices regardless of merge order`() {
        val mine = pulseU("aa", stamp = 100, id = 1, ts = 10, note = "v1")
        val theirs = pulseU("aa", stamp = 250, id = 9, ts = 10, note = "v2")
        val other = pulseU("cc", stamp = 50, id = 2, ts = 30)

        val a = export("pulses" to listOf(mine))
        MergeCore.mergeRetainedEntries(a, listOf(export("pulses" to listOf(theirs, other))))
        val b = export("pulses" to listOf(theirs, other))
        MergeCore.mergeRetainedEntries(b, listOf(export("pulses" to listOf(mine))))

        fun winners(o: JSONObject) = rows(o, "pulses").associate {
            it.optString("uid") to (it.optLong("updatedAt") to it.optString("note"))
        }
        assertEquals(winners(a), winners(b))
        assertEquals(250L to "v2", winners(a)["aa"])
    }

    // ── identity keys ────────────────────────────────────────────────────

    @Test
    fun `identity key uses NUL separator so field boundaries cannot collide`() {
        val x = JSONObject().put("id", "1").put("timestamp", "23")
        val y = JSONObject().put("id", "12").put("timestamp", "3")
        val fields = listOf("id", "timestamp")
        assertFalse(MergeCore.identityKey(x, fields) == MergeCore.identityKey(y, fields))
    }

    @Test
    fun `missing identity field maps to the string null`() {
        val entry = JSONObject().put("id", 4)
        assertEquals("4\u0000null", MergeCore.identityKey(entry, listOf("id", "timestamp")))
    }

    // ── snapshot change detection ────────────────────────────────────────

    @Test
    fun `snapshots differing only in exportedAt are unchanged`() {
        val a = """{"version": 1, "exportedAt": 111, "pulses": []}"""
        val b = """{"version": 1, "exportedAt": 999, "pulses": []}"""
        assertFalse(MergeCore.snapshotChanged(a, b))
    }

    @Test
    fun `real content difference is detected`() {
        val a = """{"version": 1, "exportedAt": 111, "pulses": []}"""
        val b = """{"version": 1, "exportedAt": 111, "pulses": [{"id": 1}]}"""
        assertTrue(MergeCore.snapshotChanged(a, b))
    }

    /**
     * The streaming comparison must agree with the old materialising one in
     * every case — it replaced `a.replace(R,"") != b.replace(R,"")`, which
     * allocated ~24MB per side on a real record and was crashing the app
     * with OutOfMemoryError on every backup run. Same answers, no copies.
     */
    private fun byCopying(a: String, b: String): Boolean =
        a.replace(MergeCore.EXPORTED_AT_LINE, "") != b.replace(MergeCore.EXPORTED_AT_LINE, "")

    @Test
    fun `streaming comparison matches the materialising one`() {
        val cases = listOf(
            // identical, volatile line absent entirely
            """{"a":1}""" to """{"a":1}""",
            // volatile line differs in DIGIT COUNT — the lengths of the two
            // sides then disagree, which a naive index walk gets wrong.
            """{"exportedAt": 1,"a":1}""" to """{"exportedAt": 123456789,"a":1}""",
            // volatile line present on one side only
            """{"exportedAt": 5,"a":1}""" to """{"a":1}""",
            // trailing comma variant the regex optionally eats
            """{"exportedAt":5,"a":1}""" to """{"exportedAt":77,"a":1}""",
            // several occurrences, differing counts
            """{"exportedAt":1,"x":{"exportedAt":2,"y":3}}""" to
                """{"exportedAt":9,"x":{"exportedAt":8,"y":3}}""",
            // real difference hiding after the volatile line
            """{"exportedAt":1,"a":1}""" to """{"exportedAt":1,"a":2}""",
            // one side a strict prefix of the other
            """{"a":1}""" to """{"a":1,"b":2}""",
            // empty
            "" to "",
            "" to """{"a":1}""",
            // volatile line is the ENTIRE content
            """"exportedAt": 42,""" to """"exportedAt": 7,""",
        )
        cases.forEach { (a, b) ->
            assertEquals(
                "streaming disagreed with copying for:\n  a=$a\n  b=$b",
                byCopying(a, b),
                MergeCore.snapshotChanged(a, b),
            )
            // Symmetry: the comparison must not depend on argument order.
            assertEquals(
                "asymmetric for:\n  a=$a\n  b=$b",
                byCopying(b, a),
                MergeCore.snapshotChanged(b, a),
            )
        }
    }

    @Test
    fun `a large unchanged record is still recognised as unchanged`() {
        // Shaped like the real thing: big body, volatile line at the front.
        val body = buildString {
            append("""{"exportedAt": 1000,"rows":[""")
            repeat(20_000) { append("""{"id":$it,"v":"row $it"},""") }
            append("""{"id":-1}]}""")
        }
        val other = body.replaceFirst(""""exportedAt": 1000""", """"exportedAt": 987654321""")
        assertFalse(
            "only the volatile line differs, so this must not re-upload",
            MergeCore.snapshotChanged(body, other),
        )
        assertTrue(
            "a genuine edit in a large record must still be caught",
            MergeCore.snapshotChanged(body, other.replace(""""v":"row 19999"""", """"v":"edited"""")),
        )
    }

    // ── volatile-line normalization ──────────────────────────────────────

    @Test
    fun `header-zone date and updated lines are stripped`() {
        val v1 = "tags: x\ndate: 2026-05-29 08:15:00 +02:00\n\nbody"
        val v2 = "tags: x\ndate: 2026-05-29 07:15:00 +01:00\n\nbody"
        assertEquals(MergeCore.normalizeVolatileText(v1), MergeCore.normalizeVolatileText(v2))
    }

    @Test
    fun `a body line starting with date is user content and is preserved`() {
        val v1 = "tags: x\n\ndate: my wedding day\nbody"
        val v2 = "tags: x\n\ndate: some other day\nbody"
        assertFalse(
            MergeCore.normalizeVolatileText(v1) == MergeCore.normalizeVolatileText(v2),
        )
    }

    @Test
    fun `trailing whitespace does not make files distinct`() {
        assertEquals(
            MergeCore.normalizeVolatileText("a  \nb\t\n\nc"),
            MergeCore.normalizeVolatileText("a\nb\n\nc"),
        )
    }

    // ── conflict names ───────────────────────────────────────────────────

    @Test
    fun `conflict name goes before the extension and takes the first free N`() {
        assertEquals("data.conflict-1.json", MergeCore.conflictNameFor("data.json", emptySet()))
        assertEquals(
            "data.conflict-2.json",
            MergeCore.conflictNameFor("data.json", setOf("data.conflict-1.json")),
        )
    }

    @Test
    fun `taken names are compared case-insensitively`() {
        assertEquals(
            "data.conflict-2.json",
            MergeCore.conflictNameFor("data.json", setOf("Data.Conflict-1.JSON")),
        )
    }

    @Test
    fun `extension-less files append the conflict marker`() {
        assertEquals("README.conflict-1", MergeCore.conflictNameFor("README", emptySet()))
    }

    @Test
    fun `data json conflict pattern matches own healing names and Syncthing conflict names`() {
        assertTrue("data.conflict-1.json".matches(MergeCore.DATA_JSON_CONFLICT))
        assertTrue("data.conflict-12.json".matches(MergeCore.DATA_JSON_CONFLICT))
        assertTrue("data.sync-conflict-20260824-123456-ABCDEFG.json".matches(MergeCore.DATA_JSON_CONFLICT))
        assertFalse("data.json".matches(MergeCore.DATA_JSON_CONFLICT))
        assertFalse("data.json.backup".matches(MergeCore.DATA_JSON_CONFLICT))
        assertFalse("notes.sync-conflict-x.json".matches(MergeCore.DATA_JSON_CONFLICT))
    }

    @Test
    fun `conflict sibling regex matches its own conflict names and nothing else`() {
        val r = MergeCore.conflictSiblingRegex("note.md")
        assertTrue("note.conflict-1.md".matches(r))
        assertTrue("note.conflict-12.md".matches(r))
        assertFalse("note.md".matches(r))
        assertFalse("other.conflict-1.md".matches(r))
        assertFalse("note.conflict-1.txt".matches(r))
        // conflictNameFor output must round-trip through the sibling regex
        assertTrue(MergeCore.conflictNameFor("note.md", emptySet()).matches(r))
    }
}

package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.StringWriter
import kotlin.random.Random

/**
 * The streamed export must produce EXACTLY what the whole-tree export does:
 * merge old copies (MergeCore.mergeRetainedEntries) → cut each room record
 * (RoomScope.filterRecord) → strip room content from main
 * (RoomScope.stripRoomScope) → watermarks → toString(2); and per room, merge
 * the room folder's copies → watermarks → toString(2). Generated records with
 * rooms, sessions, drawers, filed and placed metrics, captures in and out of
 * rooms ("both" included), foreign writers, linked rooms, and old copies
 * holding newer versions, unknown rows and uid-less legacy rows.
 */
class RecordExportTest {

    private val bulk = RecordExport.BULK_TABLES

    private class Gen(seed: Int) {
        val r = Random(seed)
        var stamp = 1_000L
        var id = 0L
        fun uid(p: String) = "$p-${r.nextInt(1_000_000)}-${id++}"
        fun next() = ++stamp + r.nextInt(5)
        fun <T> pick(xs: List<T>): T? = if (xs.isEmpty() || r.nextInt(5) == 0) null else xs[r.nextInt(xs.size)]
    }

    private fun row(g: Gen, uid: String?, writer: String, vararg kv: Pair<String, Any?>) = JSONObject().apply {
        put("id", g.id++)
        put("uid", uid ?: JSONObject.NULL)
        put("updatedAt", g.next())
        put("writerId", writer)
        put("timestamp", g.r.nextLong(1, 99_999))
        kv.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) }
    }

    private fun record(seed: Int): Triple<JSONObject, List<Pair<String, Set<String>>>, Pair<Set<String>, Set<String>>> {
        val g = Gen(seed)
        val writers = listOf("me", "me", "me", "desk", "friend")
        fun w() = writers[g.r.nextInt(writers.size)]
        val rooms = (0 until 3).map { row(g, g.uid("room"), w(), "name" to "R$it", "startSurveyUid" to null) }
        val roomUids = rooms.map { it.getString("uid") }
        val sessions = (0 until 6).map { row(g, g.uid("ses"), w(), "roomUid" to g.pick(roomUids), "startSurveyResponseUid" to null) }
        val sessionUids = sessions.map { it.getString("uid") }
        val cabinets = roomUids.map { ru -> row(g, g.uid("drw"), w(), "roomUid" to ru, "parentUid" to null) }
        val drawers = cabinets + cabinets.map { c -> row(g, g.uid("drw"), w(), "roomUid" to null, "parentUid" to c.getString("uid")) }
        val drawerUids = drawers.map { it.getString("uid") }
        val surveys = (0 until 2).map { row(g, g.uid("srv"), w(), "title" to "s") }
        val surveyUids = surveys.map { it.getString("uid") }
        val metrics = (0 until 12).map {
            row(g, g.uid("met"), w(), "name" to "m$it", "drawerUid" to g.pick(drawerUids), "surveyUid" to g.pick(surveyUids), "createdAt" to it)
        }
        val metricUids = metrics.map { it.getString("uid") }
        val entries = (0 until 80).map {
            row(g, g.uid("ent"), w(), "metricId" to it, "metricUid" to g.pick(metricUids), "sessionUid" to g.pick(sessionUids),
                "valueText" to "text $it ".repeat(g.r.nextInt(1, 5)))
        }
        fun captures(p: String) = (0 until 20).map {
            row(g, g.uid(p), w(), "roomUid" to g.pick(roomUids), "sessionUid" to g.pick(sessionUids), "inRoomOnly" to g.r.nextBoolean(), "text" to "c$it")
        }
        val pulses = captures("pul"); val notes = captures("not"); val hues = captures("hue"); val audios = captures("aud")
        val goal = (0 until 10).map { row(g, g.uid("goal"), w(), "metricId" to it, "metricUid" to g.pick(metricUids), "effectiveFrom" to it) }
        val responses = (0 until 10).map { row(g, g.uid("rsp"), w(), "surveyId" to 1, "completedAt" to it, "metricUid" to g.pick(metricUids), "surveyUid" to g.pick(surveyUids)) }
        val responseUids = responses.map { it.getString("uid") }
        val answers = (0 until 20).map { row(g, g.uid("ans"), w(), "responseId" to it, "questionId" to 1, "responseUid" to g.pick(responseUids)) }
        val annotatable = entries.map { it.getString("uid") } + notes.map { it.getString("uid") } + sessionUids
        val annotations = (0 until 12).map { row(g, g.uid("ann"), w(), "entryKind" to "NOTE", "entryId" to it, "entryUid" to g.pick(annotatable)) }
        val full = JSONObject().put("version", 1).put("exportedAt", 42)
        fun arr(xs: List<JSONObject>) = JSONArray().also { a -> xs.forEach { a.put(it) } }
        full.put("pulses", arr(pulses)).put("notes", arr(notes)).put("audioRecordings", arr(audios)).put("hues", arr(hues))
        full.put("metrics", arr(metrics)).put("metricEntries", arr(entries)).put("tags", arr(emptyList()))
        full.put("goalExprHistory", arr(goal)).put("surveys", arr(surveys)).put("surveyQuestions", arr(emptyList()))
        full.put("surveyResponses", arr(responses)).put("answers", arr(answers)).put("rooms", arr(rooms))
        full.put("drawers", arr(drawers)).put("roomSessions", arr(sessions)).put("annotations", arr(annotations))
        full.put("surveyVersions", arr(emptyList()))
        full.put("writers", arr(writers.distinct().map { JSONObject().put("uid", it).put("writerId", it).put("updatedAt", 5) }))
        val roomSpecs = roomUids.map { ru -> ru to metricUids.filter { g.r.nextInt(4) == 0 }.toSet() }
        val linked = setOf(roomUids[2])
        return Triple(full, roomSpecs, linked to setOf("friend"))
    }

    /** An old copy: some rows at older and newer versions, some unknown rows,
     *  some uid-less legacy rows (some matching a fresh row's legacy key). */
    private fun oldCopyOf(full: JSONObject, seed: Int, tables: Collection<String>): JSONObject {
        val r = Random(seed)
        val out = JSONObject()
        for (t in tables) {
            val src = full.optJSONArray(t) ?: continue
            val arr = JSONArray()
            for (i in 0 until src.length()) {
                if (r.nextInt(3) != 0) continue
                val row = JSONObject(src.getJSONObject(i).toString())
                row.put("updatedAt", row.getLong("updatedAt") + r.nextInt(-3, 4))
                row.put("changed", r.nextInt(100))
                arr.put(row)
            }
            repeat(r.nextInt(0, 4)) {
                val base = if (src.length() > 0) JSONObject(src.getJSONObject(r.nextInt(src.length())).toString()) else JSONObject()
                base.put("uid", "unknown-$seed-$t-$it").put("updatedAt", r.nextLong(1, 9_000)).put("writerId", "desk")
                arr.put(base)
            }
            if (src.length() > 0 && r.nextBoolean()) {
                val legacy = JSONObject(src.getJSONObject(0).toString()).put("uid", JSONObject.NULL).put("legacy", true)
                arr.put(legacy)
                arr.put(JSONObject(legacy.toString()).put("id", -7).put("timestamp", -7))
            }
            out.put(t, arr)
        }
        return out
    }

    /** Same content, same row order. Byte layout is org.json's own: the
     *  JVM reference library lays out single-element arrays differently from
     *  Android's, and the phone is where byte-identity is checked. */
    private fun assertSame(what: String, expected: String, actual: String) {
        val a = JSONObject(expected)
        val b = JSONObject(actual)
        assertEquals("$what: keys", a.keySet(), b.keySet())
        for (k in a.keySet()) {
            assertEquals("$what: $k", a.get(k).toString(), b.get(k).toString())
        }
    }

    private fun marksOf(o: JSONObject): JSONObject {
        val marks = JSONObject()
        for (table in MergeCore.MERGE_IDENTITY.keys) {
            val arr = o.optJSONArray(table) ?: continue
            for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i) ?: continue
                val w = (row.opt("writerId") as? String)?.takeIf { it.isNotBlank() } ?: continue
                val s = MergeCore.stampOf(row)
                if (s > marks.optLong(w, 0L)) marks.put(w, s)
            }
        }
        return marks
    }

    @Test fun streamedExportEqualsWholeTreeExport() {
        repeat(40) { seed ->
            val (full, roomSpecs, rest) = record(seed)
            val (linked, foreign) = rest
            val olds = listOf(oldCopyOf(full, seed * 7 + 1, MergeCore.MERGE_IDENTITY.keys), oldCopyOf(full, seed * 7 + 2, MergeCore.MERGE_IDENTITY.keys))
            val roomOlds = roomSpecs.mapIndexed { i, _ -> listOf(oldCopyOf(full, seed * 7 + 3 + i, RoomScope.ROOM_TABLES)) }

            // ── Classic: the whole tree. ──
            val fresh = JSONObject(full.toString())
            MergeCore.mergeRetainedEntries(fresh, olds.map { JSONObject(it.toString()) })
            val roomRecs = roomSpecs.map { (ru, owned) -> RoomScope.filterRecord(fresh, ru, owned) }
            RoomScope.stripRoomScope(fresh, roomRecs, linked, foreign)
            fresh.put("journalWatermarks", marksOf(fresh))
            val classicMain = fresh.toString(2)
            val classicRooms = roomRecs.mapIndexed { i, rec ->
                MergeCore.mergeRetainedEntries(rec, roomOlds[i].map { JSONObject(it.toString()) })
                rec.put("journalWatermarks", marksOf(rec))
                rec.toString(2)
            }

            // ── Streamed: bulk rows one at a time. ──
            val source = JSONObject(full.toString())
            val small = JSONObject()
            for (k in source.keys()) small.put(k, if (k in bulk) JSONArray() else source.get(k))
            val retainers = bulk.associateWith { t ->
                val arr = source.getJSONArray(t)
                RecordExport.Retainer(t, RecordExport.BulkView.of(t, arr.length()) { arr.getJSONObject(it) })
            }
            for (old in olds.map { JSONObject(it.toString()) }) {
                for (t in old.keys()) {
                    val rows = old.getJSONArray(t)
                    val keyFields = MergeCore.MERGE_IDENTITY[t] ?: continue
                    val retain = retainers[t]
                    val smallRetain = if (retain == null) small.optJSONArray(t)?.let { MergeCore.Retention(it, keyFields) } else null
                    for (i in 0 until rows.length()) {
                        val row = rows.getJSONObject(i)
                        retain?.offer(row) ?: smallRetain?.offer(row)
                    }
                }
            }
            val merged = retainers.mapValues { it.value.merged() }
            val skel = RecordExport.skeleton(small, merged)
            val sRooms = roomSpecs.map { (ru, owned) -> RoomScope.filterRecord(skel, ru, owned) }
            RoomScope.stripRoomScope(skel, sRooms, linked, foreign)
            skel.put("journalWatermarks", JSONObject())
            val mainBulk = bulk.associateWith { RecordExport.BulkView.selected(skel.getJSONArray(it), merged.getValue(it)) }
            val streamedMain = StringWriter().also { RecordExport.write(skel, mainBulk, it) }.toString()
            assertSame("main, seed $seed", classicMain, streamedMain)

            sRooms.forEachIndexed { i, rec ->
                val roomBulk = RoomScope.ROOM_TABLES.filter { it in bulk }.associateWith { t ->
                    RecordExport.Retainer(t, RecordExport.BulkView.selected(rec.getJSONArray(t), merged.getValue(t)))
                }
                for (old in roomOlds[i].map { JSONObject(it.toString()) }) {
                    for (t in old.keys()) {
                        val rows = old.getJSONArray(t)
                        val keyFields = MergeCore.MERGE_IDENTITY[t] ?: continue
                        val retain = roomBulk[t]
                        val smallRetain = if (retain == null) rec.optJSONArray(t)?.let { MergeCore.Retention(it, keyFields) } else null
                        for (j in 0 until rows.length()) {
                            val row = rows.getJSONObject(j)
                            retain?.offer(row) ?: smallRetain?.offer(row)
                        }
                    }
                }
                val out = StringWriter().also { RecordExport.write(rec, roomBulk.mapValues { it.value.merged() }, it) }.toString()
                assertSame("room $i, seed $seed", classicRooms[i], out)
            }
        }
    }
}

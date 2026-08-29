package com.eumeter.desktop

import com.eumeter.app.domain.sync.Journal
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * END-TO-END sync verification on real files: two independent writers
 * sharing one folder — exactly what a phone and a desktop (or two phones)
 * do through Drive. Everything flows through the production code paths:
 * DesktopStore load/save, Journal, MergeCore. This is the two-device test
 * the sync engine needed.
 */
class TwoWriterSyncTest {

    private lateinit var folder: File

    @Before
    fun setUp() {
        folder = Files.createTempDirectory("eumeter-sync-test").toFile()
    }

    @After
    fun tearDown() {
        folder.deleteRecursively()
    }

    private fun store(writer: String) = DesktopStore(folder, writer).also { it.load() }

    @Test
    fun `two writers converge - create, edit, tombstone, journals, watermarks`() {
        // ── Writer A captures ────────────────────────────────────────────
        val a = store("writer-a")
        val pulse = Ops.logPulse(a, 72, "felt groggy but coffee helped", "morning")
        val note = Ops.addQuickNote(a, "started the day slowly", "morning,focus")
        val metric = a.newRow(T.METRICS) {
            put("name", "Sleep")
            put("inputType", "NUMERIC")
            put("createdAt", System.currentTimeMillis())
            put("editLockMode", "GRACE_WINDOW")
            put("isArchived", false)
        }

        assertTrue(File(folder, "data.json").exists())
        assertTrue(File(folder, "journal/writer-a.jsonl").exists())

        // ── Writer B opens the same folder and sees everything ──────────
        val b = store("writer-b")
        assertEquals(72, b.row(T.PULSES, pulse.getString("uid"))!!.optInt("score"))
        assertEquals(
            "started the day slowly",
            b.row(T.NOTES, note.getString("uid"))!!.optString("text"),
        )

        // ── B logs against A's metric, and edits A's note ───────────────
        val entry = Ops.logEntry(b, b.row(T.METRICS, metric.getString("uid"))!!, valueNumeric = 7.5)
        assertEquals(
            "the entry must carry the metric's uid twin so ingestion never guesses",
            metric.getString("uid"),
            entry.optString("metricUid"),
        )
        b.editRow(T.NOTES, note.getString("uid")) { put("text", "started slowly, better after 10am") }

        // ── A refreshes: B's edit wins LWW; B's entry arrived ───────────
        a.load()
        assertEquals(
            "started slowly, better after 10am",
            a.row(T.NOTES, note.getString("uid"))!!.optString("text"),
        )
        assertEquals(7.5, a.row(T.ENTRIES, entry.getString("uid"))!!.optDouble("valueNumeric"), 0.0)

        // ── A deletes the pulse; the tombstone reaches B ────────────────
        a.tombstone(T.PULSES, pulse.getString("uid"))
        b.load()
        val bPulse = b.row(T.PULSES, pulse.getString("uid"))!!
        assertFalse("tombstone must propagate, not resurrect", bPulse.isLive)

        // ── The folder itself is coherent ───────────────────────────────
        val snapshot = JSONObject(File(folder, "data.json").readText())
        assertEquals(1, snapshot.optInt("version"))
        val marks = snapshot.optJSONObject("journalWatermarks")
        assertNotNull(marks)
        assertTrue(marks!!.has("writer-a"))
        assertTrue(marks.has("writer-b"))
        assertTrue(File(folder, "journal/writer-b.jsonl").exists())

        // Journals parse and carry only their own writer's rows.
        for (w in listOf("writer-a", "writer-b")) {
            val rows = Journal.parse(File(folder, "journal/$w.jsonl").readText())
            assertTrue(rows.isNotEmpty())
            assertTrue(rows.all { (_, row) -> row.optString("writerId") == w })
        }

        // ── Convergence + idempotence: both sides identical, reload = no-op ──
        a.load(); b.load()
        for (t in listOf(T.PULSES, T.NOTES, T.METRICS, T.ENTRIES)) {
            val ofA = a.rows(t).associate { it.optString("uid") to it.optLong("updatedAt") }
            val ofB = b.rows(t).associate { it.optString("uid") to it.optLong("updatedAt") }
            assertEquals("table $t must converge", ofA, ofB)
        }
    }

    @Test
    fun `concurrent standing-note edits surface as a fork on both sides until a merge save resolves it`() {
        val a = DesktopStore(folder, "writer-a", deviceName = "Phone", deviceNameStamp = 1L).also { it.load() }
        val metric = a.newRow(T.METRICS) {
            put("name", "Journal")
            put("inputType", "NOTE")
            put("createdAt", System.currentTimeMillis())
            put("editLockMode", "GRACE_WINDOW")
            put("isArchived", false)
        }
        val mUid = metric.getString("uid")
        val v1 = Ops.appendStandingVersion(a, metric, "base text")

        // B opens the folder, then BOTH edit from v1 without seeing each other.
        val b = DesktopStore(folder, "writer-b", deviceName = "Laptop", deviceNameStamp = 1L).also { it.load() }
        val v2a = Ops.appendStandingVersion(
            a, a.row(T.METRICS, mUid)!!, "base text\nA's line", parents = listOf(v1.getString("uid")),
        )
        val v2b = Ops.appendStandingVersion(
            b, b.row(T.METRICS, mUid)!!, "base text\nB's line", parents = listOf(v1.getString("uid")),
        )
        a.load(); b.load()

        fun versionsOf(s: DesktopStore) = s.rows(T.ENTRIES)
            .filter { it.isLive && it.strOrNull("metricUid") == mUid }
        fun analyze(s: DesktopStore) = com.eumeter.app.domain.sync.VersionGraph.analyze(
            versionsOf(s).map { v ->
                com.eumeter.app.domain.sync.VersionGraph.V(
                    uid = v.optString("uid"),
                    parents = com.eumeter.app.domain.sync.VersionGraph.parentsOf(v.strOrNull("basedOnUids")),
                    stamp = v.optLong("timestamp"),
                    writerId = v.strOrNull("writerId") ?: "",
                    syncStamp = v.optLong("updatedAt"),
                )
            },
        )

        // Both sides agree: B's later save is current, A's line is a buried fork.
        for (s in listOf(a, b)) {
            val an = analyze(s)
            assertEquals(v2b.getString("uid"), an.currentUid)
            assertEquals(listOf(v2a.getString("uid")), an.buriedTipUids)
        }
        // Attribution is by friendly device name, not codes.
        assertEquals("Phone", b.displayNameFor("writer-a"))
        assertEquals("Laptop", a.displayNameFor("writer-b"))

        // A merge save on B (both tips as parents) resolves the fork everywhere.
        Ops.appendStandingVersion(
            b, b.row(T.METRICS, mUid)!!, "base text\nA's line\nB's line",
            parents = listOf(v2b.getString("uid"), v2a.getString("uid")),
        )
        a.load()
        val resolved = analyze(a)
        assertTrue(resolved.buriedTipUids.isEmpty())
        assertEquals(
            "base text\nA's line\nB's line",
            versionsOf(a).maxByOrNull { it.optLong("timestamp") }!!.optString("valueText"),
        )
    }

    /** org.json does not preserve key order — compare layouts canonically. */
    private fun canonPanels(arr: org.json.JSONArray): List<Map<String, Any?>> =
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            o.keys().asSequence().sorted().associateWith { k -> o.get(k).toString() }
        }

    private fun canonPanels(json: String): List<Map<String, Any?>> =
        canonPanels(org.json.JSONArray(json))

    @Test
    fun `layout adoption copies once then diverges - phone rearranging never touches the desktop grid`() {
        val phone = DesktopStore(folder, "phone-w", deviceName = "Phone", deviceNameStamp = 1L).also { it.load() }
        // The phone publishes its layout (what BackupUseCase does on backup).
        val originalPanels = """[{"id":1,"gridCol":0,"gridRow":0,"gridColSpan":2,"gridRowSpan":2,"gridPage":0}]"""
        phone.adoptLayout(
            JSONObject().put("panels", org.json.JSONArray(originalPanels))
                .put("panelMetrics", org.json.JSONArray()),
        )

        // Desktop links the folder: the phone's layout is offered…
        val desktop = DesktopStore(folder, "desk-w", deviceName = "Laptop", deviceNameStamp = 1L).also { it.load() }
        val offered = desktop.otherLayouts().single()
        assertEquals("phone-w", offered.optString("writerId"))
        // …and adoption copies it under the desktop's own identity.
        desktop.adoptLayout(offered)
        val own = desktop.ownLayout()!!
        assertEquals("desk-w", own.optString("writerId"))
        assertEquals(canonPanels(originalPanels), canonPanels(own.getJSONArray("panels")))

        // The phone rearranges — its row updates, the desktop's copy must not.
        val rearranged = """[{"id":1,"gridCol":4,"gridRow":3,"gridColSpan":1,"gridRowSpan":1,"gridPage":0}]"""
        phone.load()
        phone.adoptLayout(
            JSONObject().put("panels", org.json.JSONArray(rearranged))
                .put("panelMetrics", org.json.JSONArray()),
        )
        desktop.load()
        assertEquals(
            "divergence: desktop grid unchanged by the phone's rearrange",
            canonPanels(originalPanels),
            canonPanels(desktop.ownLayout()!!.getJSONArray("panels")),
        )
        assertEquals(
            "the phone's new arrangement is visible for a future re-import",
            canonPanels(rearranged),
            canonPanels(desktop.otherLayouts().single().getJSONArray("panels")),
        )
        // Both layout rows travel in the snapshot for any third device.
        val snapshot = JSONObject(File(folder, "data.json").readText())
        assertEquals(2, snapshot.getJSONArray("layouts").length())
    }

    @Test
    fun `a mid-air snapshot from another writer is never clobbered by a save`() {
        val a = store("writer-a")
        Ops.addQuickNote(a, "note from A", null)

        // Another writer's snapshot lands on disk between A's edits (the
        // cloud client wrote it) — with a row A has never seen.
        val b = store("writer-b")
        val foreign = Ops.addQuickNote(b, "note from B, landed mid-air", null)

        // A saves WITHOUT loading first: the retention merge inside save()
        // must fold B's row in rather than overwriting the file with A's
        // world-view.
        Ops.addQuickNote(a, "second note from A", null)

        val snapshot = JSONObject(File(folder, "data.json").readText())
        val notes = snapshot.getJSONArray("notes")
        val texts = (0 until notes.length()).mapNotNull { notes.optJSONObject(it)?.strOrNull("text") }
        assertTrue(texts.contains("note from B, landed mid-air"))
        assertTrue(texts.contains("note from A"))
        assertTrue(texts.contains("second note from A"))
        // And A's next load surfaces B's row in memory too.
        a.load()
        assertNotNull(a.row(T.NOTES, foreign.getString("uid")))
    }

    // ── Tags across two writers ─────────────────────────────────────────────
    //
    // The three operations a tag list has to survive. Each failed before
    // tags carried a sync identity: with only an (id, name) legacy key, a
    // rename read as "one tag gone, another appeared" and a delete read as
    // "that device simply hasn't heard of it", so both came back.

    @Test
    fun `a tag made on one device reaches the other`() {
        val a = store("writer-a")
        a.addTag("health")

        val b = store("writer-b")
        assertEquals(listOf("health"), b.tags())
    }

    @Test
    fun `a rename on one device reaches the other as a rename`() {
        val a = store("writer-a")
        a.addTag("health")

        val b = store("writer-b")
        assertEquals(listOf("health"), b.tags())

        a.renameTag("health", "wellbeing")

        val c = store("writer-c")
        // One tag, renamed — NOT two tags, and not the old name resurrected.
        assertEquals(listOf("wellbeing"), c.tags())
    }

    @Test
    fun `a delete on one device stays deleted on the other`() {
        val a = store("writer-a")
        a.addTag("health")
        a.addTag("work")

        val b = store("writer-b")
        assertEquals(listOf("health", "work"), b.tags())

        a.deleteTag("health")

        val c = store("writer-c")
        // The retention merge keeps every row it has ever seen, so the
        // deletion only survives because it travels AS a row: a tombstone.
        assertEquals(listOf("work"), c.tags())
    }

    @Test
    fun `the later edit wins when two devices rename the same tag`() {
        val a = store("writer-a")
        a.addTag("health")

        val b = store("writer-b")
        b.renameTag("health", "from-b")
        val a2 = store("writer-a")
        a2.renameTag("from-b", "from-a")

        val c = store("writer-c")
        // Same uid on both sides, so this is one row settling by stamp —
        // never two tags left side by side for the user to reconcile.
        assertEquals(listOf("from-a"), c.tags())
    }


    @Test
    fun `a capture tagged here is tagged the same way the phone writes it`() {
        val a = store("writer-a")
        a.addTag("walk")
        a.addTag("outdoors")
        val note = a.newRow("notes") {
            put("text", "went out")
            put("timestamp", 1_000L)
            put("type", "FREE_NOTE")
            put("tags", com.eumeter.ui.model.formatTags(listOf("walk", "outdoors")))
        }

        val onDisk = org.json.JSONObject(java.io.File(folder, "data.json").readText())
        val row = (0 until onDisk.getJSONArray("notes").length())
            .map { onDisk.getJSONArray("notes").getJSONObject(it) }
            .first { it.optString("uid") == note.optString("uid") }

        // SPACE-separated, which is what the phone's TagPickerSection reads.
        // Written with commas (as the desktop used to) this arrives on the
        // phone as ONE tag called "walk," — the whole cross-device bug.
        assertEquals("walk outdoors", row.optString("tags"))
        assertEquals(
            listOf("walk", "outdoors"),
            com.eumeter.ui.model.parseTags(row.optString("tags")),
        )
    }

    @Test
    fun `a tag the phone wrote is read back as separate tags here`() {
        java.io.File(folder, "data.json").writeText(
            org.json.JSONObject()
                .put("version", 1)
                .put("kind", "eumeter-data")
                .put("notes", org.json.JSONArray().put(
                    org.json.JSONObject()
                        .put("uid", "n1").put("id", 1).put("text", "went out")
                        .put("timestamp", 1_000L).put("type", "FREE_NOTE")
                        // exactly as the phone writes it
                        .put("tags", "walk outdoors")
                        .put("updatedAt", 5L).put("writerId", "phone"),
                ))
                .toString(),
        )
        val s = store("writer-a")
        val note = s.rows("notes").first { it.optString("uid") == "n1" }
        assertEquals(listOf("walk", "outdoors"), com.eumeter.desktop.model.tagsOf(note))
    }

}

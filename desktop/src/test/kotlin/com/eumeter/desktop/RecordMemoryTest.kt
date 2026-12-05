package com.eumeter.desktop

import com.eumeter.app.domain.sync.Journal
import com.eumeter.desktop.store.DesktopStore
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** docs/MEMORY_2026-12.md: the record is read with pooled names, the rolled
 *  journals are streamed, and a peer's unchanged rewrite is not held twice —
 *  none of which may change what the store reads. */
class RecordMemoryTest {

    private fun record(rows: Int, stamp: Long): String = JSONObject()
        .put("version", 1)
        .put("exportedAt", stamp)
        .put("metricEntries", JSONArray().also { a ->
            repeat(rows) { i ->
                a.put(
                    JSONObject().put("id", i + 1).put("uid", "u%031d".format(i)).put("updatedAt", stamp + i)
                        .put("writerId", "peer").put("metricUid", "m1").put("tzId", "Europe/Paris")
                        .put("valueText", "text \"quoted\" \\ é $i").put("note", if (i % 2 == 0) JSONObject.NULL else "n"),
                )
            }
        })
        .toString()

    private fun store(dir: File) = DesktopStore(dir, "me")

    @Test fun `the pooled reader reads exactly what org json reads`() {
        val dir = Files.createTempDirectory("recmem").toFile()
        val text = record(50, 1_000L)
        File(dir, "data.json").writeText(text)
        val s = store(dir)
        s.load()
        val plain = JSONObject(text).getJSONArray("metricEntries")
        val rows = s.rows("metricEntries").sortedBy { it.getLong("id") }
        assertEquals(50, rows.size)
        for (i in 0 until 50) assertTrue("row $i", plain.getJSONObject(i).similar(rows[i]))
        // Repeated names and short values are one String each.
        val a = rows[0].keySet().first { it == "writerId" }
        val b = rows[1].keySet().first { it == "writerId" }
        assertSame(a, b)
        assertSame(rows[0].getString("metricUid"), rows[1].getString("metricUid"))
        dir.deleteRecursively()
    }

    @Test fun `an unchanged rewrite by a peer keeps the rows the store holds`() {
        val dir = Files.createTempDirectory("recmem").toFile()
        val f = File(dir, "data.json")
        f.writeText(record(20, 1_000L))
        val s = store(dir)
        s.load()
        val before = s.rows("metricEntries").associateBy { it.getString("uid") }
        // The same rows, written again (as eusync bringing the record back does).
        f.writeText(record(20, 1_000L).replace("\"exportedAt\":1000", "\"exportedAt\":2000"))
        f.setLastModified(System.currentTimeMillis() + 5_000)
        s.load()
        val after = s.rows("metricEntries")
        assertEquals(20, after.size)
        for (r in after) assertSame(before.getValue(r.getString("uid")), r)
        // A real change still lands.
        f.writeText(record(20, 9_000L))
        f.setLastModified(System.currentTimeMillis() + 10_000)
        s.load()
        assertEquals(9_000L, s.rows("metricEntries").minOf { it.getLong("updatedAt") })
        dir.deleteRecursively()
    }

    @Test fun `rolled journals are read back line by line, newer rows winning`() {
        val dir = Files.createTempDirectory("recmem").toFile()
        File(dir, "data.json").writeText(record(5, 1_000L))
        val s = store(dir)
        // The archive lives under the config home, keyed by the folder's path.
        val archive = File(
            File(DesktopStore.configHome(), DesktopStore.JOURNAL_ARCHIVE_DIR),
            Integer.toHexString(dir.absolutePath.hashCode()),
        ).apply { mkdirs() }
        val newer = JSONObject(JSONObject(record(5, 1_000L)).getJSONArray("metricEntries").getJSONObject(2).toString())
            .put("updatedAt", 50_000L).put("valueText", "from the archive")
        val older = JSONObject(newer.toString()).put("uid", "u%031d".format(3)).put("updatedAt", 1L).put("valueText", "stale")
        val lost = JSONObject(newer.toString()).put("uid", "only-in-archive").put("id", 99)
        File(archive, "me-1.jsonl").writeText(
            Journal.headerLine("me") + "\n" +
                Journal.line("metricEntries", newer) + "\n" +
                "{ this line is broken\n" +
                Journal.line("metricEntries", older) + "\n" +
                Journal.line("metricEntries", lost) + "\n",
        )
        s.load()
        val byUid = s.rows("metricEntries").associateBy { it.getString("uid") }
        assertEquals(6, byUid.size)
        assertEquals("from the archive", byUid.getValue("u%031d".format(2)).getString("valueText"))
        assertTrue(byUid.getValue("u%031d".format(3)).getString("valueText").startsWith("text"))
        assertTrue(byUid.containsKey("only-in-archive"))
        archive.deleteRecursively()
        dir.deleteRecursively()
    }
}

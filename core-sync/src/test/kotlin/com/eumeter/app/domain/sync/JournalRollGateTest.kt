package com.eumeter.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Test

/** The roll gate and the header's `since` — the two halves of the
 *  2026-10-27 hole (rows archived before any peer could get them). */
class JournalRollGateTest {
    private val margin = 15 * 60_000L

    @Test fun `local-only use rolls everything`() {
        assertEquals(Long.MAX_VALUE, Journal.rollKeepAfter(0L, 0L, margin))
        assertEquals(Long.MAX_VALUE, Journal.rollKeepAfter(0L, 5_000L, margin))
    }

    @Test fun `carried journal but no carried snapshot keeps every row`() {
        assertEquals(0L, Journal.rollKeepAfter(1_000_000L, 0L, margin))
    }

    @Test fun `the older of the two confirmations bounds the roll`() {
        assertEquals(2_000_000L - margin, Journal.rollKeepAfter(5_000_000L, 2_000_000L, margin))
        assertEquals(1_000_000L - margin, Journal.rollKeepAfter(1_000_000L, 2_000_000L, margin))
    }

    @Test fun `since is read from a header only`() {
        assertEquals(1793122347462L, Journal.sinceOf(Journal.headerLine("w", since = 1793122347462L)))
        assertEquals(0L, Journal.sinceOf(Journal.headerLine("w")))
        assertEquals(0L, Journal.sinceOf("""{"table":"x","row":{"since":5}}"""))
        val text = Journal.headerLine("w", since = 42L) + "\n" + Journal.line("t", org.json.JSONObject().put("uid", "u").put("updatedAt", 99L))
        assertEquals(42L, Journal.sinceOfText(text))
    }

    @Test fun `segments are named by writer and stamp, and read back`() {
        val w = "39c33a36-09e6-4d55-9a12-cbec4764d741"
        val name = Journal.segmentName(w, 1793122347462L)
        assertEquals("$w.1793122347462.jsonl", name)
        assertEquals(w, Journal.writerOf(name))
        assertEquals(w, Journal.writerOf(Journal.fileNameFor(w)))
        assertEquals(1793122347462L, Journal.segmentStamp(name, w))
        assertEquals(null, Journal.segmentStamp(Journal.fileNameFor(w), w))
        assertEquals(null, Journal.segmentStamp(name, "other"))
        assertEquals(true, Journal.isSegmentName(name))
        assertEquals(false, Journal.isSegmentName(Journal.fileNameFor(w)))
    }

    @Test fun `seal moves every row into a sealed segment and restarts the live file at the watermark`() {
        val rows = (1..3).map { Journal.line("t", org.json.JSONObject().put("uid", "u$it").put("updatedAt", it * 100L)) }
        val live = (listOf(Journal.headerLine("w", since = 50L)) + rows).joinToString("\n", postfix = "\n")
        val (segment, fresh) = Journal.seal(live, "w")!!
        assertEquals(3, Journal.parse(segment).size)
        assertEquals(true, Journal.isSealedHeader(segment.lineSequence().first()))
        assertEquals(50L, Journal.sinceOfText(segment))
        assertEquals(0, Journal.parse(fresh).size)
        assertEquals(300L, Journal.sinceOfText(fresh))
        assertEquals(300L, Journal.maxStamp(fresh))
        assertEquals(null, Journal.seal(Journal.headerLine("w") + "\n", "w"))
    }

    @Test fun `splitForRoll keeps rows after the bound, archives the rest with the header`() {
        val rows = (1..5).map { Journal.line("t", org.json.JSONObject().put("uid", "u$it").put("updatedAt", it * 100L)) }
        val text = (listOf(Journal.headerLine("w")) + rows).joinToString("\n", postfix = "\n")
        val (archived, kept) = Journal.splitForRoll(text, 300L)
        assertEquals(3, Journal.parse(archived).size)
        assertEquals(2, Journal.parse(kept).size)
        assertEquals(300L, Journal.maxStamp(archived))
    }
}

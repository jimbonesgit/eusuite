package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JournalDigestTest {

    private fun digest(lines: List<String>, names: Map<String, String> = emptyMap()): String? =
        JournalDigest.ofBytes(
            listOf("journal/w.jsonl"),
            { lines.joinToString("\n").toByteArray() },
            names,
        )

    private fun entry(metricUid: String, deleted: Boolean = false) =
        """{"table":"metricEntries","row":{"uid":"e${metricUid.hashCode()}${(0..9).random()}",""" +
            """"metricUid":"$metricUid"${if (deleted) ""","deletedAt":1""" else ""}}}"""

    @Test fun `names the metric behind an entry`() {
        val out = digest(
            listOf(entry("m1"), entry("m1"), entry("m1")),
            mapOf("m1" to "coffee"),
        )
        assertEquals("3 for “coffee”", out)
    }

    @Test fun `unnamed entries fall back to a plain count`() {
        val out = digest(listOf(entry("zzz"), entry("zzz")))
        assertEquals("2 entries", out)
    }

    /** The bug the refactor caught: named entries were subtracted from the
     *  remainder using the WRONG total, under-counting what was left. */
    @Test fun `named and unnamed entries are counted once each`() {
        val out = digest(
            listOf(entry("m1"), entry("m1"), entry("other"), entry("other"), entry("other")),
            mapOf("m1" to "tea"),
        )
        assertEquals("2 for “tea”, 3 entries", out)
    }

    @Test fun `a tombstone reads as a removal, never as an addition`() {
        val out = digest(listOf(entry("m1", deleted = true)), mapOf("m1" to "tea"))
        assertEquals("1 entry removed", out)
    }

    @Test fun `other tables get their own nouns and pluralise`() {
        val out = digest(
            listOf(
                """{"table":"notes","row":{"uid":"n1"}}""",
                """{"table":"notes","row":{"uid":"n2"}}""",
                """{"table":"pulses","row":{"uid":"p1"}}""",
            ),
        )
        assertTrue(out, out!!.contains("2 quick notes"))
        assertTrue(out, out.contains("1 pulse"))
    }

    @Test fun `sync machinery is never mentioned`() {
        assertNull(
            digest(
                listOf(
                    """{"table":"layouts","row":{"uid":"l1"}}""",
                    """{"table":"writers","row":{"uid":"w1"}}""",
                    """{"table":"panels","row":{"uid":"pp1"}}""",
                ),
            ),
        )
    }

    @Test fun `the journal header line is not a change`() {
        assertNull(digest(listOf("""{"kind":"eumeter-journal","version":1,"writerId":"w"}""")))
    }

    @Test fun `nothing carried means no digest at all`() {
        assertNull(JournalDigest.ofBytes(emptyList(), { null }))
    }

    @Test fun `an offset reports only what this run appended`() {
        val old = entry("m1") + "\n" + entry("m1") + "\n"
        val new = entry("m2") + "\n"
        val bytes = (old + new).toByteArray()
        val out = JournalDigest.ofBytes(
            listOf("journal/w.jsonl"),
            { bytes },
            mapOf("m1" to "coffee", "m2" to "tea"),
            offsets = mapOf("journal/w.jsonl" to old.toByteArray().size.toLong()),
        )
        // The two old coffee entries were previous runs' news, not this one's.
        assertEquals("1 for “tea”", out)
    }

    @Test fun `an offset at the end means nothing new — no digest`() {
        val all = entry("m1") + "\n"
        val bytes = all.toByteArray()
        assertNull(
            JournalDigest.ofBytes(
                listOf("journal/w.jsonl"),
                { bytes },
                offsets = mapOf("journal/w.jsonl" to bytes.size.toLong()),
            ),
        )
    }

    @Test fun `an offset beyond the file counts nothing rather than everything`() {
        val bytes = (entry("m1") + "\n").toByteArray()
        assertNull(
            JournalDigest.ofBytes(
                listOf("journal/w.jsonl"),
                { bytes },
                offsets = mapOf("journal/w.jsonl" to bytes.size + 500L),
            ),
        )
    }

    @Test fun `a path with no offset is a brand-new journal — all of it counts`() {
        val bytes = (entry("m1") + "\n" + entry("m1") + "\n").toByteArray()
        val out = JournalDigest.ofBytes(
            listOf("journal/w.jsonl"),
            { bytes },
            mapOf("m1" to "coffee"),
            offsets = emptyMap(),
        )
        assertEquals("2 for “coffee”", out)
    }

    @Test fun `a non-journal path is ignored`() {
        assertNull(
            JournalDigest.ofBytes(
                listOf("data.json"),
                { """{"table":"notes","row":{"uid":"n1"}}""".toByteArray() },
            ),
        )
    }

    @Test fun `unreadable and malformed lines degrade instead of failing`() {
        val out = JournalDigest.ofBytes(
            listOf("journal/a.jsonl", "journal/b.jsonl"),
            { rel ->
                if (rel.endsWith("a.jsonl")) "not json\n\n{\"table\":\"pulses\",\"row\":{}}"
                    .toByteArray()
                else null
            },
        )
        assertEquals("1 pulse", out)
    }

    @Test fun `metric labels prefer displayName over name`() {
        val names = JournalDigest.metricNamesFrom(
            """{"metrics":[{"uid":"m1","name":"raw","config":"{\"displayName\":\"Shown\"}"}]}""",
        )
        assertEquals(mapOf("m1" to "Shown"), names)
    }

    @Test fun `metric names survive a record with no metrics`() {
        assertEquals(emptyMap<String, String>(), JournalDigest.metricNamesFrom("""{"pulses":[]}"""))
        assertEquals(emptyMap<String, String>(), JournalDigest.metricNamesFrom("not json"))
    }
}

package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JournalDigestTest {

    /** A journal read from its first byte — an explicit mark of 0, which
     *  is a genuine first carry and NOT the "no mark at all" case that
     *  means the file was re-sent whole. */
    private fun digest(lines: List<String>, names: Map<String, String> = emptyMap()): String? =
        JournalDigest.ofBytes(
            listOf("journal/w.jsonl"),
            { lines.joinToString("\n").toByteArray() },
            names,
            offsets = mapOf("journal/w.jsonl" to 0L),
        )

    // each made-up entry is a row of its own (2026-12-08, second pass: a random digit could repeat, and a
    // repeated uid is now rightly one row)
    private var made = 0
    private fun entry(metricUid: String, deleted: Boolean = false) =
        """{"table":"metricEntries","row":{"uid":"e${metricUid.hashCode()}-${made++}",""" +
            """"metricUid":"$metricUid"${if (deleted) ""","deletedAt":1""" else ""}}}"""

    /** A room journal carried by the main-record run: digested like any
     *  other, named from the ROOM's own record, attributed to the room. */
    @Test fun `room journals are digested per room and named from the room record`() {
        val roomRecord = """{"kind":"eumeter-room-data","metrics":[{"uid":"sq","name":"squats"}]}"""
        val files = mapOf(
            "journal/w.jsonl" to listOf(entry("m1")).joinToString("\n"),
            "rooms/Gym/journal/w.jsonl" to listOf(entry("sq"), entry("sq"), entry("sq")).joinToString("\n"),
            "rooms/A/rooms/B/journal/w.jsonl" to listOf("""{"table":"notes","row":{"uid":"n1"}}""").joinToString("\n"),
            "rooms/Gym/data.json" to roomRecord,
        )
        val out = JournalDigest.ofBytes(
            files.keys.filter { it.endsWith(".jsonl") }.toList(),
            { files[it]?.toByteArray() },
            mapOf("m1" to "coffee"),
            offsets = files.keys.filter { it.endsWith(".jsonl") }.associateWith { 0L },
        )
        assertEquals(
            "1 for “coffee”; in room “Gym”: 3 for “squats”; in room “A/B”: 1 quick note",
            out,
        )
        assertEquals("1 for “coffee”", JournalDigest.withoutRooms(out!!))
        assertEquals("3 for “squats”", JournalDigest.forRoom(out, "Gym"))
        assertEquals("3 for “squats”", JournalDigest.forRoom(out, "gym"))
        assertEquals("1 quick note", JournalDigest.forRoom(out, "A/B"))
        assertEquals("1 quick note", JournalDigest.forRoom(out, "B"))
        assertNull(JournalDigest.forRoom(out, "Kitchen"))
        assertEquals("A/B", JournalDigest.roomOf("rooms/A/rooms/B/journal/w.jsonl"))
        assertNull(JournalDigest.roomOf("journal/w.jsonl"))
        assertNull(JournalDigest.roomOf("rooms/Gym/data.json"))
    }

    /** A run that moved ONLY a room journal still says what happened. */
    @Test fun `a room-only run has no main part`() {
        val out = JournalDigest.ofBytes(
            listOf("rooms/Gym/journal/w.jsonl"),
            { if (it.endsWith(".jsonl")) entry("x").toByteArray() else null },
            offsets = mapOf("rooms/Gym/journal/w.jsonl" to 0L),
        )
        assertEquals("in room “Gym”: 1 entry", out)
        assertNull(JournalDigest.withoutRooms(out!!))
        assertEquals("1 entry", JournalDigest.forRoom(out, "Gym"))
    }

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

    // 2026-12-08, second pass: a line is one SAVE of a row; the digest counts rows
    @Test fun `a row saved several times in one run is one thing`() {
        fun note(uid: String, at: Long, gone: Boolean = false) =
            """{"table":"notes","row":{"uid":"$uid","updatedAt":$at${if (gone) ""","deletedAt":$at""" else ""}}}"""
        fun weight(uid: String, at: Long, gone: Boolean = false) =
            """{"table":"metricEntries","row":{"uid":"$uid","metricUid":"w","updatedAt":$at${if (gone) ""","deletedAt":$at""" else ""}}}"""
        // one note typed over three saves, one entry corrected twice, another entry made
        assertEquals("2 for “weight”, 1 quick note",
            digest(listOf(note("n1", 1), note("n1", 2), note("n1", 3), weight("e1", 4), weight("e1", 5), weight("e2", 6)), mapOf("w" to "weight")))
        // made and taken away again in the same run: it is gone, and that is all there is to say
        assertEquals("1 entry removed", digest(listOf(weight("e1", 1), weight("e1", 2, gone = true)), mapOf("w" to "weight")))
        // an older state arriving after a newer one (another device's journal) does not undo it
        assertEquals("1 quick note removed", digest(listOf(note("n1", 9, gone = true), note("n1", 3))))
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

    @Test fun `a journal shorter than its mark was rolled, and everything in it is news`() {
        // A journal only ever shrinks when its writer rolls it: the old
        // lines go to that device's archive and the file starts again. The
        // mark from before the roll is beyond the new file's end, and the
        // lines now in it all postdate it. Counting nothing here left every
        // pull right after a roll with no digest at all (2026-09-22).
        val bytes = (entry("m1") + "\n").toByteArray()
        assertEquals(
            "1 entry",
            JournalDigest.ofBytes(
                listOf("journal/w.jsonl"),
                { bytes },
                offsets = mapOf("journal/w.jsonl" to bytes.size + 500L),
            ),
        )
    }

    @Test fun `a mark exactly at the end means nothing was appended`() {
        val bytes = (entry("m1") + "\n").toByteArray()
        assertNull(
            JournalDigest.ofBytes(
                listOf("journal/w.jsonl"),
                { bytes },
                offsets = mapOf("journal/w.jsonl" to bytes.size.toLong()),
            ),
        )
    }

    /**
     * THE "172" REGRESSION.
     *
     * A metric tapped three or four times was reported as 172 entries. The
     * journal's agreement had been dropped, which does TWO things at once:
     * the full walk re-uploads the journal whole, and the digest is left
     * with no offset. It then counted every line in the re-sent file and
     * presented a lifetime of records as one sync's work.
     *
     * The history is meant to say WHAT CHANGED. With no window there is no
     * honest count, so it says what actually happened instead — the file
     * went up again — and never invents a number.
     */
    @Test fun `a journal with no offset is named as a re-send, never counted`() {
        val many = (1..400).joinToString("\n") { entry("m1") }
        val out = JournalDigest.ofBytes(
            listOf("journal/w.jsonl"),
            { many.toByteArray() },
            mapOf("m1" to "coffee"),
            offsets = emptyMap(),
        )
        assertEquals("1 journal re-sent in full", out)
        assertTrue("invented a count for an unknown window", !out!!.contains("400"))
    }

    /** Real changes stay the headline; the re-send is the footnote. */
    @Test fun `new records are reported ahead of a re-send`() {
        val fresh = entry("m1") + "\n" + entry("m1") + "\n"
        val head = entry("old") + "\n"
        val known = (head + fresh).toByteArray()
        val out = JournalDigest.ofBytes(
            listOf("journal/known.jsonl", "journal/lost.jsonl"),
            { rel -> if (rel == "journal/known.jsonl") known else entry("m1").toByteArray() },
            mapOf("m1" to "coffee"),
            offsets = mapOf("journal/known.jsonl" to head.toByteArray().size.toLong()),
        )!!
        assertTrue("lost the real changes: $out", out.startsWith("2 for \u201Ccoffee\u201D"))
        assertTrue("did not mention the re-send: $out", out.contains("re-sent in full"))
    }

    /** An offset that IS known still reports exactly the run's own window,
     *  however long the journal behind it is. */
    @Test fun `a known offset is exact even on a long journal`() {
        val head = (1..400).joinToString("\n") { entry("old") } + "\n"
        val tail = entry("m1") + "\n" + entry("m1") + "\n" + entry("m1") + "\n"
        val bytes = (head + tail).toByteArray()
        val out = JournalDigest.ofBytes(
            listOf("journal/w.jsonl"),
            { bytes },
            mapOf("m1" to "coffee"),
            offsets = mapOf("journal/w.jsonl" to head.toByteArray().size.toLong()),
        )
        assertEquals("3 for \u201Ccoffee\u201D", out)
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
            offsets = mapOf("journal/a.jsonl" to 0L, "journal/b.jsonl" to 0L),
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

class StandingNoteDigestTest {
    /** A standing-note edit is a metricEntries row on a NOTE metric; the
     *  history must name the note, not bury it as "1 entry". Jim: "I
     *  edited notes that I don't see it saying changed". */
    @Test fun `a standing note version is named after its note`() {
        val names = JournalDigest.metricNamesFrom(
            """{"metrics":[{"uid":"n1","name":"journal","inputType":"NOTE"}]}""",
        )
        val out = JournalDigest.ofBytes(
            listOf("journal/w.jsonl"),
            { """{"table":"metricEntries","row":{"uid":"v1","metricUid":"n1","textValue":"hello"}}""".toByteArray() },
            names,
            offsets = mapOf("journal/w.jsonl" to 0L),
        )
        assertEquals("1 for “journal”", out)
    }
}

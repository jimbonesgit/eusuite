package com.eumeter.app.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream

class JournalReadMarksTest {

    private fun readFrom(bytes: ByteArray, prev: JournalReadMarks.Mark?): Pair<List<String>, JournalReadMarks.Mark> {
        val rest = JournalReadMarks.resume(BufferedInputStream(ByteArrayInputStream(bytes)), prev)
        val lines = rest.bufferedReader().readLines().filter { it.isNotBlank() }
        return lines to rest.mark
    }

    private fun journal(vararg rows: String) =
        (listOf("""{"kind":"eumeter-journal","writerId":"w"}""") + rows).joinToString("\n", postfix = "\n")

    // Long rows push the file past the 4 KB head so the skip path is used.
    private fun row(i: Int) = """{"table":"pulses","row":{"uid":"u$i","updatedAt":$i,"pad":"${"x".repeat(300)}"}}"""

    @Test fun firstReadTakesEverything() {
        val text = journal(row(1), row(2))
        val (lines, mark) = readFrom(text.toByteArray(), null)
        assertEquals(3, lines.size)
        assertEquals(text.toByteArray().size.toLong(), mark.offset)
    }

    @Test fun appendedLinesAloneAreReadNext() {
        val first = journal(*(1..20).map(::row).toTypedArray())
        val (_, mark) = readFrom(first.toByteArray(), null)
        val grown = first + row(21) + "\n" + row(22) + "\n"
        val (lines, mark2) = readFrom(grown.toByteArray(), mark)
        assertEquals(listOf(row(21), row(22)), lines)
        assertEquals(grown.toByteArray().size.toLong(), mark2.offset)
        // Nothing new: nothing read.
        assertEquals(emptyList<String>(), readFrom(grown.toByteArray(), mark2).first)
    }

    @Test fun rolledJournalIsReadFromTheStart() {
        val first = journal(*(1..20).map(::row).toTypedArray())
        val (_, mark) = readFrom(first.toByteArray(), null)
        // Rolled, then grew past the old mark: the head changed.
        val rolled = journal(*(100..140).map(::row).toTypedArray())
        val (lines, _) = readFrom(rolled.toByteArray(), mark)
        assertEquals(42, lines.size)
    }

    @Test fun maxStampSurvivesSaveAndLoad() {
        val f = java.io.File.createTempFile("marks", ".json").apply { deleteOnExit() }
        val marks = JournalReadMarks(f)
        marks.save(mapOf("a.jsonl" to JournalReadMarks.Mark(10L, 7, maxStamp = 1793122347462L)))
        assertEquals(1793122347462L, marks.load().getValue("a.jsonl").maxStamp)
        // Older marks carry no stamp: zero, never a gap.
        f.writeText("""{"b.jsonl":{"offset":3,"head":9}}""")
        assertEquals(0L, marks.load().getValue("b.jsonl").maxStamp)
    }

    @Test fun headerSinceIsHandedToTheReader() {
        val text = "{\"kind\":\"eumeter-journal\",\"writerId\":\"w\",\"since\":1793122347462}\n" + row(1) + "\n"
        var since = 0L
        val rows = mutableListOf<String>()
        val ok = RecordStreaming.forEachJournalRow(ByteArrayInputStream(text.toByteArray()), { since = it }) { t, _ -> rows += t }
        assertEquals(true, ok)
        assertEquals(1793122347462L, since)
        assertEquals(listOf("pulses"), rows)
    }

    @Test fun shorterFileIsReadFromTheStart() {
        val first = journal(*(1..20).map(::row).toTypedArray())
        val (_, mark) = readFrom(first.toByteArray(), null)
        val shorter = journal(row(1))
        assertEquals(2, readFrom(shorter.toByteArray(), mark).first.size)
    }
}

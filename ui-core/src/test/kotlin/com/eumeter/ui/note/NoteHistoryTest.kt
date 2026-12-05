package com.eumeter.ui.note

import com.eumeter.ui.note.VersionDiff.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A version read against the note now, and versions found by their words (synthetic notes only). */
class NoteHistoryTest {

    @Test fun diffNamesWhatComesBackAndWhatGoes() {
        val runs = VersionDiff.of("one\ntwo\nthree\nfour", "one\nTWO\nthree\nfour\nfive")
        assertEquals(
            listOf(
                Kind.SAME to listOf("one"),
                Kind.BACK to listOf("two"),
                Kind.GOES to listOf("TWO"),
                Kind.SAME to listOf("three", "four"),
                Kind.GOES to listOf("five"),
            ),
            runs.map { it.kind to it.lines },
        )
        assertEquals(1 to 2, VersionDiff.counts(runs))
    }

    @Test fun sameTextIsAllSame() {
        val runs = VersionDiff.of("a\nb", "a\nb")
        assertTrue(runs.all { it.kind == Kind.SAME })
        assertTrue(VersionDiff.of("", "").isEmpty())
    }

    @Test fun emptyVersionTakesEverythingOut() {
        assertEquals(listOf(Kind.GOES to listOf("x", "y")), VersionDiff.of("", "x\ny").map { it.kind to it.lines })
    }

    @Test fun aHugeMiddleIsStillTrueJustCoarser() {
        val a = (1..3000).joinToString("\n") { "a$it" }
        val b = (1..3000).joinToString("\n") { "b$it" }
        val runs = VersionDiff.of("top\n$a\nend", "top\n$b\nend")
        assertEquals(listOf(Kind.SAME, Kind.BACK, Kind.GOES, Kind.SAME), runs.map { it.kind })
        assertEquals(3000 to 3000, VersionDiff.counts(runs))
    }

    @Test fun findNeedsEveryWordCaseAndAccentsAside() {
        val text = "Met Zoë at the Café.\nTalked about the garden."
        assertEquals(2, HistoryFind.hits(text, HistoryFind.words("cafe  ZOE")).size)
        assertTrue(HistoryFind.hits(text, HistoryFind.words("cafe kitchen")).isEmpty())
        assertTrue(HistoryFind.hits(text, HistoryFind.words("   ")).isEmpty())
        val hits = HistoryFind.hits(text, listOf("garden"))
        assertEquals("garden", text.substring(hits[0].start, hits[0].end))
    }

    @Test fun snippetLightsTheHitOnOneLine() {
        val text = "x ".repeat(100) + "first line\nthe word Garden is here\nlater " + "y ".repeat(100)
        val hits = HistoryFind.hits(text, listOf("garden"))
        val (line, lit) = HistoryFind.snippet(text, hits)
        assertTrue(line.startsWith("…") && line.endsWith("…"))
        assertTrue('\n' !in line)
        assertEquals("Garden", line.substring(lit[0].start, lit[0].end))
    }
}

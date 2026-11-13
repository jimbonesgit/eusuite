package com.eumeter.ui.files

import org.junit.Assert.assertEquals
import org.junit.Test

class TextFindTest {

    @Test fun startsAreCaseInsensitiveAndNonOverlapping() {
        assertEquals(listOf(0, 7), TextFind.starts("Apple, apple", "APPLE"))
        assertEquals(listOf(0, 2), TextFind.starts("aaaa", "aa"))
        assertEquals(emptyList<Int>(), TextFind.starts("abc", ""))
        assertEquals(emptyList<Int>(), TextFind.starts("abc", "x"))
    }

    @Test fun startsRespectTheLimit() {
        assertEquals(3, TextFind.starts("a".repeat(100), "a", limit = 3).size)
    }

    @Test fun matchesCarryTheirChunkAndStopAtTheCapAcrossChunks() {
        val m = TextFind.inChunks(listOf("one two", "no", "two two"), "two")
        assertEquals(listOf(FindMatch(0, 4, 7), FindMatch(2, 0, 3), FindMatch(2, 4, 7)), m)
        assertEquals(2, TextFind.inChunks(listOf("xx", "xx"), "x", limit = 2).size)
    }

    @Test fun stepWrapsBothWays() {
        assertEquals(1, TextFind.step(0, 3, forward = true))
        assertEquals(0, TextFind.step(2, 3, forward = true))
        assertEquals(2, TextFind.step(0, 3, forward = false))
        assertEquals(-1, TextFind.step(0, 0, forward = true))
        assertEquals(0, TextFind.step(7, 3, forward = true))
    }

    @Test fun labels() {
        assertEquals("", TextFind.label(0, 0, ""))
        assertEquals("No matches", TextFind.label(0, 0, "q"))
        assertEquals("3 of 12", TextFind.label(2, 12, "q"))
        assertEquals("1 of 5+", TextFind.label(0, 5, "q", limit = 5))
    }

    @Test fun playTime() {
        assertEquals("0:00", formatPlayTime(-5))
        assertEquals("0:07", formatPlayTime(7_999))
        assertEquals("12:34", formatPlayTime((12 * 60 + 34) * 1000L))
        assertEquals("1:02:03", formatPlayTime((3600 + 2 * 60 + 3) * 1000L))
    }
}

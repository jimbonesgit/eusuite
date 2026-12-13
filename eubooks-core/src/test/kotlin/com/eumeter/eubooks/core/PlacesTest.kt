package com.eumeter.eubooks.core

import org.junit.Assert.assertEquals
import org.junit.Test

class PlacesTest {
    private fun line(book: String, offset: Int, at: Long) = """{"book":"$book","chapter":1,"offset":$offset,"percent":5,"at":$at,"device":"d","name":"n"}"""

    @Test fun `the newest place is the newest written, wherever its line stands`() {
        // as two versions of the file combined by their lines may leave it
        val lines = listOf(line("A", 900, 30), line("B", 5, 40), line("A", 100, 10), line("A", 500, 20))
        assertEquals(900, Places.newest(lines, "A")!!.optInt("offset"))
        assertEquals(5, Places.newest(lines, "B")!!.optInt("offset"))
        assertEquals(null, Places.newest(lines, "C"))
    }

    @Test fun `compacting keeps each book's place and loses nothing else`() {
        val lines = (1..5000).map { line("A", it, it.toLong()) } + line("B", 7, 2500) + "not json" + (5001..6000).map { line("A", it, it.toLong()) }
        val small = Places.compact(lines)
        assertEquals(3, small.size)
        assertEquals("not json", small.first())
        assertEquals(6000, Places.newest(small, "A")!!.optInt("offset"))
        assertEquals(7, Places.newest(small, "B")!!.optInt("offset"))
        // the last line is the newest of all, as the older reader expects
        assertEquals(line("A", 6000, 6000), small.last())
        assertEquals(small, Places.compact(small))
    }
}

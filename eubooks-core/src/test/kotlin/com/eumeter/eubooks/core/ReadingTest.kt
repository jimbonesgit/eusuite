package com.eumeter.eubooks.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** How a book stands: unread, being read, read. By the person's word and the place kept, nothing else. */
class ReadingTest {
    private fun row(key: String, value: String, at: Long) = key to BookState.Row("b", key, value, at, "d")
    private fun stand(percent: Int?, openedAt: Long?, vararg rows: Pair<String, BookState.Row>) = Reading.stand(rows.toMap(), percent, openedAt)

    @Test fun openedIsBeingReadAndTheLastPageIsRead() {
        assertEquals("never opened", Reading.Stand.UNREAD, stand(null, null))
        assertEquals("opened once", Reading.Stand.READING, stand(0, 5))
        assertEquals(Reading.Stand.READING, stand(12, 5)); assertEquals(Reading.Stand.READ, stand(100, 5))
    }

    @Test fun thePersonsWordStands() {
        assertEquals(Reading.Stand.READ, stand(null, null, row(BookState.READ, "read", 5)))
        assertEquals(Reading.Stand.READ, stand(40, 9, row(BookState.READ, "read", 5)))
        assertEquals("marked unread at its last page", Reading.Stand.UNREAD, stand(100, 5, row(BookState.READ, "unread", 9)))
        assertEquals("and opened again after", Reading.Stand.READING, stand(40, 12, row(BookState.READ, "unread", 9)))
    }

    @Test fun theOldRowsOfCountingAreNotRead() {
        assertEquals(Reading.Stand.READING, stand(40, 9, row(BookState.READING, "off", 5)))
        assertEquals(Reading.Stand.UNREAD, stand(null, null, row(BookState.READING, "on", 5)))
    }
}

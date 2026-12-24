package com.eumeter.eubooks.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whether a book is being read, read, or neither: by rule, from what was said of it and how far it is. */
class ReadingTest {
    private fun row(key: String, value: String, at: Long) = key to BookState.Row("b", key, value, at, "d")
    private fun stand(percent: Int?, vararg rows: Pair<String, BookState.Row>) = Reading.stand(rows.toMap(), percent)

    @Test fun openingIsNotReading() {
        assertFalse(Reading.counts(0, 10 * 60_000L)); assertFalse(Reading.counts(1, 30_000L)); assertFalse(Reading.counts(2, 60_000L))
        assertTrue(Reading.counts(3, 5_000L)); assertTrue(Reading.counts(1, 2 * 60_000L))
        assertEquals("never opened", Reading.Stand.UNREAD, stand(null))
        assertEquals("opened once: 0%", Reading.Stand.UNREAD, stand(0))
    }

    @Test fun whatWasSaidLastStands() {
        assertEquals(Reading.Stand.READING, stand(0, row(BookState.READING, "on", 5)))
        assertEquals(Reading.Stand.UNREAD, stand(40, row(BookState.READING, "off", 5)))
        assertEquals(Reading.Stand.READ, stand(0, row(BookState.READ, "read", 5)))
        assertEquals("marked read while being read", Reading.Stand.READ, stand(40, row(BookState.READING, "on", 5), row(BookState.READ, "read", 9)))
        assertEquals("read again after", Reading.Stand.READING, stand(40, row(BookState.READING, "on", 12), row(BookState.READ, "read", 9)))
        assertEquals("not reading a book once read: still read", Reading.Stand.READ, stand(40, row(BookState.READING, "off", 12), row(BookState.READ, "read", 9)))
        assertEquals(Reading.Stand.UNREAD, stand(100, row(BookState.READ, "unread", 9)))
        assertEquals("the last page reached while reading", Reading.Stand.READ, stand(100, row(BookState.READING, "on", 5)))
    }

    @Test fun placesKeptBeforeTheRule() {
        assertEquals(Reading.Stand.READING, stand(12)); assertEquals(Reading.Stand.READ, stand(100)); assertEquals(Reading.Stand.UNREAD, stand(0))
    }
}

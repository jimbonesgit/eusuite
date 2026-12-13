package com.eumeter.ui.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The text helpers that shared CsvTest until CSV moved to eu-common (2026-11-18). */
class TextHelpersTest {

    @Test fun binaryIsNotText() {
        assertNull(decodeText(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x00)))
        assertEquals("héllo", decodeText("héllo".toByteArray()))
    }

    @Test fun prettyJsonOnlyForWholeDocuments() {
        assert(prettyJson("{\"a\":1,\"b\":[2]}")!!.contains("\n  \"b\": [2]"))
        assertNull(prettyJson("{\"a\":1}\n{\"a\":2}"))
        assertNull(prettyJson("plain"))
    }

    @Test fun humanSizes() {
        assertEquals("512 B", humanSize(512))
        assertEquals("2 KB", humanSize(2048))
        assertEquals("1.5 MB", humanSize(1024L * 1024 * 3 / 2))
        // the unit is chosen for the figure as written: never "1024 KB" or "1024.0 MB"
        assertEquals("1.0 MB", humanSize(1024L * 1024 - 1))
        assertEquals("1.00 GB", humanSize(1024L * 1024 * 1024 - 1))
        assertEquals("1023 KB", humanSize(1023L * 1024))
        assertEquals("5.00 GB", humanSize(5L * 1024 * 1024 * 1024))
        assertEquals("2.00 TB", humanSize(2L * 1024 * 1024 * 1024 * 1024))
        // a list and an info line say the same of one file
        assertEquals(humanSize(1900), com.eumeter.ui.cabinet.humanListSize(1900))
        assertEquals("0 B", humanSize(0))
    }
}

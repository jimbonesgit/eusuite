package com.eumeter.ui.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CsvTest {

    @Test fun plainRowsAndTrailingNewline() {
        assertEquals(listOf(listOf("a", "b"), listOf("1", "2")), Csv.parse("a,b\n1,2\n", ','))
        assertEquals(listOf(listOf("a", "b"), listOf("1", "2")), Csv.parse("a,b\r\n1,2", ','))
    }

    @Test fun quotedFieldsHoldDelimitersNewlinesAndQuotes() {
        val rows = Csv.parse("name,note\n\"Smith, J\",\"said \"\"hi\"\"\nthen left\"\n", ',')
        assertEquals(listOf("Smith, J", "said \"hi\"\nthen left"), rows[1])
    }

    @Test fun emptyFieldsAndRaggedRowsArePadded() {
        assertEquals(listOf(listOf("a", "", "c"), listOf("1", "", "")), Csv.parse("a,,c\n1", ','))
        assertEquals(listOf(listOf("", "")), Csv.parse(",", ','))
    }

    @Test fun bomIsDropped() {
        assertEquals("a", Csv.parse("﻿a,b", ',')[0][0])
    }

    @Test fun sniffsTheDelimiter() {
        assertEquals('\t', Csv.sniffDelimiter("a\tb\tc\n1\t2\t3"))
        assertEquals(';', Csv.sniffDelimiter("a;b;c\n1,5;2;3"))
        assertEquals(',', Csv.sniffDelimiter("x,\"y;z\"\n1,2"))
        assertEquals('\t', Csv.sniffDelimiter("a,b", nameHint = "data.tsv"))
        assertEquals(',', Csv.sniffDelimiter("single column"))
    }

    @Test fun sortsNumbersNumericallyAndBlanksLast() {
        val rows = listOf(listOf("10"), listOf(""), listOf("9"), listOf("1,200"))
        assertEquals(listOf("9", "10", "1,200", ""), Csv.sortRows(rows, 0, false).map { it[0] })
        assertEquals(listOf("1,200", "10", "9", ""), Csv.sortRows(rows, 0, true).map { it[0] })
    }

    @Test fun sortsTextIgnoringCase() {
        val rows = listOf(listOf("banana"), listOf("Apple"), listOf("cherry"))
        assertEquals(listOf("Apple", "banana", "cherry"), Csv.sortRows(rows, 0, false).map { it[0] })
    }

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
    }
}

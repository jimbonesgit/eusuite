package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Reader
import java.io.StringReader

class RecordScanTest {

    private fun elements(json: String, key: String): List<String> {
        val out = mutableListOf<String>()
        RecordScan.eachInTopArray(StringReader(json), key) { out += it; true }
        return out
    }

    @Test fun `skipped values with tricky strings never confuse the walk`() {
        val json = """
            { "a": "x\"}]{[", "n": -1.5e3, "t": true, "z": null,
              "nested": {"metrics": [{"uid":"WRONG"}], "s": "]"},
              "entries": [[1,2,{"q":"\\"}], {"k":"]"}],
              "metrics" : [ {"uid":"m1","name":"a,b]"} , {"uid":"m2"} ],
              "after": [1 }
        """.trimIndent()
        assertEquals(listOf("""{"uid":"m1","name":"a,b]"}""", """{"uid":"m2"}"""), elements(json, "metrics"))
    }

    @Test fun `a missing or non-array key finds nothing`() {
        assertFalse(RecordScan.eachInTopArray(StringReader("""{"rooms":{}}"""), "rooms") { true })
        assertFalse(RecordScan.eachInTopArray(StringReader("{}"), "rooms") { true })
        assertTrue(RecordScan.eachInTopArray(StringReader("""{"rooms":[]}"""), "rooms") { true })
    }

    @Test fun `stopping early reads no further`() {
        // Malformed after the first element: never reached.
        val out = mutableListOf<String>()
        RecordScan.eachInTopArray(StringReader("""{"rooms":[{"uid":"r1"}, BROKEN"""), "rooms") { out += it; false }
        assertEquals(listOf("""{"uid":"r1"}"""), out)
    }

    @Test fun `metric names are read from a record too big to hold`() {
        // ~400M characters of entries before the metrics array. Held as a
        // String (let alone an org.json tree) this is far beyond the test
        // heap; streamed it is one buffer.
        val names = JournalDigest.metricNames(HugeRecord(entries = 4_000_000))
        assertEquals(mapOf("m1" to "Shown", "m2" to "plain"), names)
    }

    /** {"entries":[<n generated rows>],"metrics":[…]} produced on the fly. */
    private class HugeRecord(private val entries: Int) : Reader() {
        private val row = """{"uid":"e","metricUid":"m1","textValue":"${"x".repeat(80)} \" ] } {"}"""
        private val head = """{"entries":["""
        private val tail = """],"metrics":[{"uid":"m1","name":"raw","config":"{\"displayName\":\"Shown\"}"},""" +
            """{"uid":"m2","name":"plain"}],"rest":[]}"""
        private var i = -1          // -1 = head, 0 until entries = rows, entries = tail, else done
        private var cur = head
        private var pos = 0

        override fun read(cbuf: CharArray, off: Int, len: Int): Int {
            while (pos == cur.length) {
                i++
                cur = when {
                    i < entries -> if (i == 0) row else ",$row"
                    i == entries -> tail
                    else -> return -1
                }
                pos = 0
            }
            val n = minOf(len, cur.length - pos)
            cur.toCharArray(cbuf, off, pos, pos + n)
            pos += n
            return n
        }

        override fun close() {}
    }
}

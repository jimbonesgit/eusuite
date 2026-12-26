package com.eumeter.euview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** PdfSignatures.kt: the kept signatures' file is whole or as it was, only ever the page's own shape, and can be deleted. */
class PdfSignaturesTest {
    private fun dir(): File = File.createTempFile("signatures", "").let { it.delete(); it.mkdirs(); it.deleteOnExit(); it }
    private fun one(uuid: String, words: String = "") =
        "\"$uuid\":{\"uuid\":\"$uuid\",\"description\":\"$words\",\"signatureData\":\"AAAA\",\"timestamp\":1798000000000}"
    private fun text(vararg kept: String, gone: String = "") = "{\"v\":1,\"signatures\":{${kept.joinToString(",")}},\"gone\":{$gone}}"
    private val a = "aaaaaaaa-0000-4000-8000-000000000001"
    private val b = "bbbbbbbb-0000-4000-8000-000000000002"

    @Test fun nothingKeptYetReadsAsNothing() {
        val s = PdfSignatures(File(dir(), "eu/pdf-signatures.json"))
        assertNull(s.read())
        assertEquals(0, s.count())
        assertTrue(s.deleteAll())
    }

    @Test fun writtenIsReadBackWholeByANewStoreToo() {
        val f = File(dir(), "eu/pdf-signatures.json")
        val t = text(one(a), one(b, "Anna Example"))
        assertTrue(PdfSignatures(f).write(t))
        assertEquals(t, PdfSignatures(f).read())
        assertEquals(2, PdfSignatures(f).count())
        // only the file is left beside it: nothing half-written
        assertEquals(listOf("pdf-signatures.json"), f.parentFile!!.list()!!.toList())
    }

    @Test fun whatIsNotTheFilesShapeIsNotWrittenAndTheOldStays() {
        val f = File(dir(), "eu/pdf-signatures.json")
        val s = PdfSignatures(f)
        val t = text(one(a))
        assertTrue(s.write(t))
        for (bad in listOf("", "null", "[]", "{}", "<html>", "{\"v\":2,\"signatures\":{}}", t.dropLast(1), " $t")) {
            assertFalse(bad, s.write(bad))
            assertEquals(t, s.read())
        }
    }

    @Test fun tooLargeIsRefusedBothWays() {
        val f = File(dir(), "eu/pdf-signatures.json")
        val s = PdfSignatures(f)
        val big = text(one(a, "x".repeat(PdfSignatures.MAX_BYTES.toInt())))
        assertFalse(s.write(big))
        assertNull(s.read())
        // a file put there by something else, larger than ours ever is: not read, not counted
        f.parentFile!!.mkdirs(); f.writeText(big)
        assertNull(s.read())
        assertEquals(0, s.count())
    }

    @Test fun countsTheKeptOnesOnly() {
        val s = PdfSignatures(File(dir(), "eu/pdf-signatures.json"))
        // words that look like a key are written with their quotes escaped by the page, and one removed is under "gone"
        assertTrue(s.write(text(one(a, "say \\\"uuid\\\":\\\"x\\\""), gone = "\"$b\":1798000000001")))
        assertEquals(1, s.count())
        assertTrue(s.write(text()))
        assertEquals(0, s.count())
    }

    @Test fun deletingTakesTheFileAway() {
        val f = File(dir(), "eu/pdf-signatures.json")
        val s = PdfSignatures(f)
        assertTrue(s.write(text(one(a))))
        assertTrue(s.deleteAll())
        assertFalse(f.exists())
        assertNull(s.read())
        assertEquals(0, s.count())
        // and keeping goes on working afterwards
        assertTrue(s.write(text(one(b))))
        assertEquals(1, s.count())
    }
}

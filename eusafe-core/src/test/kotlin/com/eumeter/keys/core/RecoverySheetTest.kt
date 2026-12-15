package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * THE RECOVERY SHEET (docs/EUSAFE.md §14.6): the 24 words in their numbered order, the date, where the vault is,
 * what the words do and do not open, and the way back without eusafe; as a PDF that an independent reader
 * (poppler's pdftotext, where the machine has it) reads the same words from, in the same order.
 * The words here are a phrase made for this test from fixed bytes: nobody's.
 */
class RecoverySheetTest {
    @get:Rule val tmp = TemporaryFolder()

    private val phrase = Phrase(ByteArray(32) { (it * 11 + 5).toByte() })
    private fun sheet(folder: String = "~/Sync/eumeter") = RecoverySheet(phrase.words(), "2026-12-15", VaultKeys.of(phrase).keyId, folder, "computer")

    @Test fun itSaysWhatItMust() {
        val s = sheet()
        val text = s.text()
        for (must in listOf("eusafe recovery sheet", "2026-12-15", s.keyId, "~/Sync/eumeter", "eulock", "What the words open", "What they do not open",
            "java Recover.java /path/to/eulock", "Java 11", "eusafe-core/recovery/Recover.java", "Type the 24 words", "take no picture"))
            assertTrue("the sheet says \"$must\"", text.contains(must))
        assertEquals("three steps without eusafe", 3, s.blocks().filterIsInstance<RecoverySheet.Block.Para>().count { Regex("[123]\\. .*").matches(it.text) })
        assertEquals(" 1. " + phrase.words()[0], s.numbered(0)); assertEquals("24. " + phrase.words()[23], s.numbered(23))
        // no folder yet, and a folder whose letters the page's plain fonts lack
        assertTrue(sheet("").text().contains("no backup folder was chosen"))
        val odd = sheet("~/同期/eumeter")
        assertTrue(odd.text().contains("Write it here")); assertFalse(odd.text().contains("同期"))
    }

    /** The PDF is well formed by its own rules: every object where the table at its end says, one page, the words in order. */
    @Test fun thePdfIsWholeAndHoldsTheWordsInOrder() {
        val pdf = sheet().pdf()
        val text = String(pdf, Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.4\n") && text.trimEnd().endsWith("%%EOF"))
        val xref = text.substringAfterLast("startxref\n").substringBefore("\n").toInt()
        assertTrue("the table is where the end says", text.startsWith("xref\n", xref))
        val rows = text.substring(xref).lines().drop(2).takeWhile { it.endsWith(" n ") || it.endsWith(" f ") }
        assertEquals(9, rows.size)
        rows.drop(1).forEachIndexed { i, row -> assertTrue("object ${i + 1} is at ${row.take(10)}", text.startsWith("${i + 1} 0 obj\n", row.take(10).toInt())) }
        val length = Regex("/Length (\\d+)").find(text)!!.groupValues[1].toInt()
        val stream = text.substringAfter("stream\n").substringBefore("\nendstream")
        assertEquals("the stream is as long as it says", length, stream.length)
        var at = 0
        phrase.words().forEachIndexed { i, w ->
            val found = stream.indexOf("(${"%2d".format(i + 1)}. $w)", at)
            assertTrue("word ${i + 1} follows word $i in the page", found >= at); at = found
        }
        assertFalse("no date, program or author inside the file", text.contains("/Info") || text.contains("/Producer") || text.contains("/CreationDate"))
        assertTrue("a page a printer's memory holds easily (${pdf.size} bytes)", pdf.size < 20_000)
    }

    /** Read back by a program that shares nothing with eusafe (poppler). Skipped, and said, where it is not installed. */
    @Test fun anotherProgramReadsTheSameWordsFromThePdf() {
        val tool = listOf("/usr/bin/pdftotext", "/usr/local/bin/pdftotext").map(::File).firstOrNull { it.canExecute() }
        assumeTrue("pdftotext is not on this machine", tool != null)
        val f = File(tmp.root, "sheet.pdf").also { it.writeBytes(sheet("~/Sync/eumeter (the wide one) \\ backslash").pdf()) }
        val p = ProcessBuilder(tool!!.path, "-layout", f.path, "-").redirectErrorStream(true).start()
        val out = p.inputStream.readBytes().toString(Charsets.UTF_8)
        assertEquals("pdftotext reads it without complaint:\n$out", 0, p.waitFor())
        val numbered = Regex("(\\d{1,2})\\. ([a-z]+)").findAll(out.substringBefore("Where the vault")).map { it.groupValues[1].toInt() to it.groupValues[2] }.toMap()
        assertEquals("all 24, each under its number", phrase.words().mapIndexed { i, w -> i + 1 to w }.toMap(), numbered)
        assertTrue(out.contains("~/Sync/eumeter (the wide one) \\ backslash")); assertTrue(out.contains("java Recover.java /path/to/eulock"))
        // every line stayed on the page: nothing runs past the right edge (pdftotext would still print it; the page's width is checked by its info)
        val info = ProcessBuilder("/usr/bin/pdfinfo", f.path).redirectErrorStream(true).start().let { q -> q.inputStream.readBytes().toString(Charsets.UTF_8).also { q.waitFor() } }
        if (File("/usr/bin/pdfinfo").canExecute()) assertTrue("one A4 page:\n$info", info.contains("Pages:") && Regex("Pages:\\s+1").containsMatchIn(info) && info.contains("A4"))
    }

    @Test fun longLinesAreBrokenToThePage() {
        val lines = RecoverySheet.wrap("word ".repeat(60).trim() + " " + "x".repeat(300), 483.0, 10.0)
        assertTrue(lines.size > 3)
        assertEquals("nothing is lost by breaking", ("word ".repeat(60).trim() + " " + "x".repeat(300)).replace(" ", ""), lines.joinToString("").replace(" ", ""))
    }
}

package com.eumeter.ui.files

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextEditTest {

    /** Opening for edit and saving unchanged writes the very same bytes back. */
    private fun roundTrip(file: String) {
        val form = TextEdit.formOf(file)
        assertEquals(file, TextEdit.fileText(TextEdit.editable(file), form))
    }

    @Test fun unchangedTextRoundTripsExactly() {
        roundTrip("a\nb\n")
        roundTrip("a\nb")
        roundTrip("a\r\nb\r\n")
        roundTrip("a\r\nb")
        roundTrip("a\n\n")
        roundTrip("﻿title\r\nbody\r\n")
        roundTrip("")
        roundTrip("one line")
    }

    @Test fun editorHoldsPlainNewlinesWithoutTheFinalOne() {
        assertEquals("a\nb", TextEdit.editable("a\r\nb\r\n"))
        assertEquals("a\n", TextEdit.editable("a\n\n"))
        assertEquals("x", TextEdit.editable("﻿x"))
    }

    @Test fun crlfFilesStayCrlf() {
        val form = TextEdit.formOf("a\r\nb\r\n")
        assertTrue(form.crlf)
        assertEquals("a\r\nb\r\nc\r\n", TextEdit.fileText("a\nb\nc", form))
    }

    @Test fun lfFilesStayLf() {
        val form = TextEdit.formOf("a\nb\n")
        assertFalse(form.crlf)
        assertEquals("a\nb\nc\n", TextEdit.fileText("a\nb\nc", form))
    }

    @Test fun mixedEndingsFollowTheMajority() {
        assertTrue(TextEdit.formOf("a\r\nb\r\nc\n").crlf)
        assertFalse(TextEdit.formOf("a\nb\nc\r\n").crlf)
    }

    @Test fun finalNewlineKeptOnlyWhenTheFileHadOne() {
        assertEquals("x\n", TextEdit.fileText("x", TextEdit.formOf("old\n")))
        assertEquals("x", TextEdit.fileText("x", TextEdit.formOf("old")))
        // A trailing line the user typed survives.
        assertEquals("x\n", TextEdit.fileText("x\n", TextEdit.formOf("old")))
        assertEquals("x\n\n", TextEdit.fileText("x\n", TextEdit.formOf("old\n")))
    }

    @Test fun emptiedFileStaysEmpty() {
        assertEquals("", TextEdit.fileText("", TextEdit.formOf("﻿old\r\n")))
    }

    @Test fun bomKept() {
        assertEquals("﻿new", TextEdit.fileText("new", TextEdit.formOf("﻿old")))
    }

    @Test fun encodesUtf8() {
        assertArrayEquals("é\n".toByteArray(Charsets.UTF_8), TextEdit.encode("é", TextEdit.formOf("a\n")))
    }

    @Test fun changedDetection() {
        val base = TextEdit.editable("a\r\nb\r\n")
        assertFalse(TextEdit.changed(base, "a\nb"))
        assertFalse(TextEdit.changed(base, "a\r\nb"))
        assertTrue(TextEdit.changed(base, "a\nb\n"))
        assertTrue(TextEdit.changed(base, "a\nB"))
    }

    @Test fun refusesWhatCantBeSavedWhole() {
        assertNull(TextEdit.refusal("ok".toByteArray(), truncated = false, readFailed = false))
        assertNotNull(TextEdit.refusal("ok".toByteArray(), truncated = true, readFailed = false))
        assertNotNull(TextEdit.refusal(ByteArray(0), truncated = false, readFailed = true))
        assertNotNull(TextEdit.refusal(ByteArray(TextEdit.EDIT_BYTES + 1) { 'a'.code.toByte() }, truncated = false, readFailed = false))
        // Latin-1 "é" is no refusal any more: the file is read, edited and saved back in its own encoding.
        assertNull(TextEdit.refusal(byteArrayOf(0x63, 0xE9.toByte(), 0x0A), truncated = false, readFailed = false))
    }

    @Test fun findsTheEncoding() {
        assertEquals(Charsets.UTF_8, TextEdit.detect("héllo €".toByteArray(Charsets.UTF_8)))
        assertEquals(TextEdit.WINDOWS_1252, TextEdit.detect(byteArrayOf(0x63, 0xE9.toByte(), 0x0A)))
        assertEquals(Charsets.UTF_16LE, TextEdit.detect(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x61, 0x00)))
        assertEquals(Charsets.UTF_16BE, TextEdit.detect(byteArrayOf(0xFE.toByte(), 0xFF.toByte(), 0x00, 0x61)))
        // no byte-order mark: a NUL as every second byte, on one side
        assertEquals(Charsets.UTF_16LE, TextEdit.detect("plain words here".toByteArray(Charsets.UTF_16LE)))
        assertEquals(Charsets.UTF_16BE, TextEdit.detect("plain words here".toByteArray(Charsets.UTF_16BE)))
        // a file cut off in the middle of "é" is still UTF-8, when it is known to be cut
        val cut = "abcdé".toByteArray(Charsets.UTF_8).let { it.copyOf(it.size - 1) }
        assertEquals(TextEdit.WINDOWS_1252, TextEdit.detect(cut))
        assertEquals(Charsets.UTF_8, TextEdit.detect(cut, cut = true))
    }

    @Test fun aLatin1FileRoundTripsInItsOwnEncoding() {
        val file = byteArrayOf(0x63, 0x61, 0x66, 0xE9.toByte(), 0x0D, 0x0A)   // "café\r\n"
        val cs = TextEdit.detect(file)
        val text = decodeText(file, cs)!!
        assertEquals("café\r\n", text)
        assertArrayEquals(file, TextEdit.encode(TextEdit.editable(text), TextEdit.formOf(text), cs))
        assertTrue(TextEdit.canEncode("café", cs))
        assertFalse(TextEdit.canEncode("日本", cs))
        assertTrue(TextEdit.canEncode("日本", Charsets.UTF_8))
    }

    @Test fun utf16WithItsMarkRoundTrips() {
        val file = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "hi\n".toByteArray(Charsets.UTF_16LE)
        val cs = TextEdit.detect(file)
        val text = decodeText(file, cs)!!
        assertTrue(TextEdit.formOf(text).bom)
        assertArrayEquals(file, TextEdit.encode(TextEdit.editable(text), TextEdit.formOf(text), cs))
    }

    @Test fun aDraftRoundTripsWithItsMark() {
        val base = "on disk".toByteArray()
        val d = TextEdit.readDraft(TextEdit.draftBytes("typed\nlines\n", TextEdit.mark(base)))!!
        assertEquals("typed\nlines\n", d.text)
        assertEquals(TextEdit.mark(base), d.baseMark)
        assertFalse(d.baseMark == TextEdit.mark("changed on disk".toByteArray()))
        assertEquals("", TextEdit.readDraft(TextEdit.draftBytes("", 7))!!.text)
        assertNull(TextEdit.readDraft("something else".toByteArray()))
        assertNull(TextEdit.readDraft(ByteArray(0)))
    }

    @Test fun replaceAllIsLiteralAnyCaseAndCounts() {
        assertEquals("x.b x.b" to 2, TextEdit.replaceAll("a.b A.b", "a", "x"))
        assertEquals("aXXa" to 0, TextEdit.replaceAll("aXXa", "q", "z"))
        // never overlapping, and what was put in is not searched again
        assertEquals("aaaa" to 2, TextEdit.replaceAll("aa", "a", "aa"))
        assertEquals("b" to 1, TextEdit.replaceAll("aab", "aa", ""))
    }

    @Test fun undoTakesBackARunOfTypingAndRedoPutsItBack() {
        val h = EditHistory("")
        assertFalse(h.canUndo)
        h.record("h", 1, at = 1000); h.record("he", 2, at = 1100); h.record("hey", 3, at = 1200)   // one run
        h.record("hey you", 7, at = 5000)                                                          // after a pause: another
        assertEquals("hey", h.undo()!!.text)
        assertEquals("", h.undo()!!.text)
        assertNull(h.undo())
        assertEquals("hey", h.redo()!!.text)
        assertEquals("hey you", h.redo()!!.text)
        assertNull(h.redo())
        // typing after an undo drops what could have been redone
        h.undo(); h.record("hey!", 4, at = 9000)
        assertFalse(h.canRedo)
        assertEquals("hey", h.undo()!!.text)
    }

    @Test fun aReplaceIsItsOwnStepAndALongRunIsBroken() {
        val h = EditHistory("a")
        h.record("ab", 2, at = 1000)
        h.record("xb", 1, at = 1050, whole = true)          // a replace right after typing: not merged into the run
        h.record("xbc", 3, at = 1100)                       // nor is the typing after it
        assertEquals("xb", h.undo()!!.text)
        assertEquals("ab", h.undo()!!.text)
        assertEquals("a", h.undo()!!.text)
        // typing without a pause for longer than a run lasts is more than one step
        val long = EditHistory("")
        var t = 0L
        for (i in 1..30) { t += 300; long.record("x".repeat(i), i, at = t) }
        var steps = 0
        while (long.undo() != null) steps++
        assertTrue(steps in 2..10)
    }

    @Test fun historyForgetsTheOldestWhenItWeighsTooMuch() {
        val h = EditHistory("", budget = 10)
        for (i in 1..20) h.record("x".repeat(i), i, at = i * 10_000L)
        var steps = 0
        while (h.undo() != null) steps++
        assertTrue(steps in 1..3)
    }

    @Test fun docxDraftRoundTrips() {
        val edits = mapOf(3 to "plain", 7 to "tab\there\nnew line \\ slash", 9 to "")
        val (mark, back) = DocxDraft.read(DocxDraft.bytes(42L, edits))!!
        assertEquals(42L, mark)
        assertEquals(edits, back)
        assertNull(DocxDraft.read("nope".toByteArray()))
    }
}

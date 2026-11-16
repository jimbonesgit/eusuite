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
        // Latin-1 "é": a save would turn it into U+FFFD.
        assertNotNull(TextEdit.refusal(byteArrayOf(0x63, 0xE9.toByte(), 0x0A), truncated = false, readFailed = false))
    }
}

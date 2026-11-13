package com.eumeter.ui.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileKindsTest {

    @Test fun extensionIsLowercasedAndDotless() {
        assertEquals("jpg", FileKinds.extensionOf("Holiday.JPG"))
        assertEquals("gz", FileKinds.extensionOf("backup.tar.gz"))
        assertEquals("md", FileKinds.extensionOf("cabinet/notes/a.b/today.md"))
        assertEquals("", FileKinds.extensionOf("README"))
        assertEquals("", FileKinds.extensionOf(".bashrc"))
        assertEquals("", FileKinds.extensionOf("trailing."))
        assertEquals("", FileKinds.extensionOf("dir.d/noext"))
    }

    @Test fun extensionDecidesWithoutMime() {
        assertEquals(FileKind.IMAGE, FileKinds.of("a.png"))
        assertEquals(FileKind.MARKDOWN, FileKinds.of("a.md"))
        assertEquals(FileKind.TABLE, FileKinds.of("export.csv"))
        assertEquals(FileKind.PDF, FileKinds.of("paper.PDF"))
        assertEquals(FileKind.AUDIO, FileKinds.of("2026-11-13_101500.m4a"))
        assertEquals(FileKind.ARCHIVE, FileKinds.of("x.tar.gz"))
        assertEquals(FileKind.OTHER, FileKinds.of("mystery.qqq"))
        assertEquals(FileKind.OTHER, FileKinds.of("README"))
    }

    @Test fun genericMimeFallsBackToExtension() {
        assertEquals(FileKind.PDF, FileKinds.of("doc.pdf", "application/octet-stream"))
        assertEquals(FileKind.OTHER, FileKinds.of("blob", "application/octet-stream"))
        assertEquals(FileKind.VIDEO, FileKinds.of("clip.mp4", ""))
    }

    @Test fun specificMimeWins() {
        assertEquals(FileKind.IMAGE, FileKinds.of("photo", "image/jpeg"))
        assertEquals(FileKind.AUDIO, FileKinds.of("rec.bin", "audio/mp4"))
        assertEquals(FileKind.JSON, FileKinds.of("x", "application/ld+json"))
        assertEquals(FileKind.IMAGE, FileKinds.of("icon", "image/svg+xml"))
        assertEquals(FileKind.TABLE, FileKinds.of("data.txt", "text/csv; charset=utf-8"))
        assertEquals(FileKind.SPREADSHEET, FileKinds.of("s",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
    }

    @Test fun textPlainKeepsSharperTextExtension() {
        assertEquals(FileKind.MARKDOWN, FileKinds.of("note.md", "text/plain"))
        assertEquals(FileKind.CODE, FileKinds.of("Main.kt", "text/plain"))
        assertEquals(FileKind.TEXT, FileKinds.of("notes.txt", "text/plain"))
        // …but never turns a text file into a binary kind.
        assertEquals(FileKind.TEXT, FileKinds.of("weird.png", "text/plain"))
    }

    @Test fun viewersAndTextLikeness() {
        assertTrue(FileKind.TABLE.isTextLike)
        assertTrue(FileKind.MARKDOWN.isTextLike)
        assertFalse(FileKind.PDF.isTextLike)
        assertEquals("V6", FileKind.PDF.viewer)
        assertNull(FileKind.ARCHIVE.viewer)
    }
}

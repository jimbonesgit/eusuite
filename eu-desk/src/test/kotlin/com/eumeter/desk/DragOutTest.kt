package com.eumeter.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.event.InputEvent
import java.io.File
import java.nio.file.Files

/** The family's one drag out of a window: GNOME's suggestion for the keys held, what other programs are handed, the note. */
class DragOutTest {
    @Test fun `no key copies, Shift moves, Ctrl copies, Ctrl+Shift links - as GTK suggests`() {
        assertEquals(DnDConstants.ACTION_COPY, DragOut.gnomeAction(0))
        assertEquals(DnDConstants.ACTION_MOVE, DragOut.gnomeAction(InputEvent.SHIFT_DOWN_MASK))
        assertEquals(DnDConstants.ACTION_COPY, DragOut.gnomeAction(InputEvent.CTRL_DOWN_MASK))
        assertEquals(DnDConstants.ACTION_LINK, DragOut.gnomeAction(InputEvent.CTRL_DOWN_MASK or InputEvent.SHIFT_DOWN_MASK))
        assertEquals(DnDConstants.ACTION_COPY, DragOut.gnomeAction(InputEvent.BUTTON1_DOWN_MASK))
    }

    @Test fun `files go as Java's file list and GNOME's copied-files, never as words`() {
        val dir = Files.createTempDirectory("eu-drag").toFile()
        val a = File(dir, "my file é.txt").apply { writeText("x") }
        val b = File(dir, "Folder").apply { mkdirs() }
        val c = DragOut.files(listOf(a, b))
        val t = c.transfer
        assertEquals(listOf(a, b), t.getTransferData(DataFlavor.javaFileListFlavor))
        val gnome = (t.getTransferData(DragOut.Files.GNOME_COPIED) as java.io.InputStream).readBytes().toString(Charsets.UTF_8).lines()
        assertEquals("copy", gnome[0])
        assertTrue(gnome[1], gnome[1].startsWith("file:///") && gnome[1].endsWith("/my%20file%20%C3%A9.txt"))
        assertEquals(3, gnome.size)
        assertTrue(t.transferDataFlavors.none { it.isFlavorTextType })
        // the note names kinds and counts, never the things
        assertEquals("2 things: 1 txt, 1 folder", c.kinds)
        assertFalse(c.copyOnly)
        dir.deleteRecursively()
    }

    @Test fun `words go as a string, with the HTML first where there is one, and only ever as a copy`() {
        val plain = DragOut.text("Made up, A. (2026). A title.")
        assertEquals(listOf(DataFlavor.stringFlavor), plain.transfer.transferDataFlavors.toList())
        assertEquals("Made up, A. (2026). A title.", plain.transfer.getTransferData(DataFlavor.stringFlavor))
        assertTrue(plain.copyOnly)
        assertEquals("text", plain.kinds)
        val rich = DragOut.text("A title.", "<i>A title.</i>")
        assertEquals(listOf(DragOut.Text.HTML, DataFlavor.stringFlavor), rich.transfer.transferDataFlavors.toList())
        assertEquals("<i>A title.</i>", rich.transfer.getTransferData(DragOut.Text.HTML))
    }

    @Test fun `files that have words go as both, the files first, and only ever as a copy`() {
        val f = File(Files.createTempDirectory("eu-drag").toFile(), "made up.pdf").apply { writeText("x") }
        val c = DragOut.filesAndText(listOf(f), "Made up, A. (2026). A title.", "<i>A title.</i>")
        assertEquals(DataFlavor.javaFileListFlavor, c.transfer.transferDataFlavors.first())
        assertEquals(listOf(f), c.transfer.getTransferData(DataFlavor.javaFileListFlavor))
        assertEquals("Made up, A. (2026). A title.", c.transfer.getTransferData(DataFlavor.stringFlavor))
        assertEquals("<i>A title.</i>", c.transfer.getTransferData(DragOut.Text.HTML))
        assertTrue(c.copyOnly); assertEquals("1 thing: 1 pdf, with words", c.kinds)
        f.parentFile.deleteRecursively()
    }

    @Test fun `each app's note keeps its last forty lines`() {
        val dir = Files.createTempDirectory("eu-drag-notes").toFile()
        val before = DragOut.Notes.fileOf
        try {
            DragOut.Notes.fileOf = { File(dir, "$it/last-drags.txt") }
            repeat(45) { DragOut.Notes.say("euprobe", "out: line $it") }
            val f = File(dir, "euprobe/last-drags.txt")
            val end = System.currentTimeMillis() + 5_000
            while (System.currentTimeMillis() < end && (!f.exists() || !f.readText().contains("line 44"))) Thread.sleep(20)
            val lines = f.readLines()
            assertEquals(40, lines.size)
            assertTrue(lines.last().endsWith("out: line 44") && lines.first().endsWith("out: line 5"))
        } finally { DragOut.Notes.fileOf = before; dir.deleteRecursively() }
    }
}

package com.eumeter.eufiles.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.event.InputEvent
import java.io.File
import java.nio.file.Files

/** Dragging files out: GNOME's suggestion for the keys held, and what other apps are handed. */
class FileDragTest {
    @Test fun `no key copies, Shift moves, Ctrl copies, Ctrl+Shift links - as GTK suggests`() {
        assertEquals(DnDConstants.ACTION_COPY, FileDrag.gnomeAction(0))
        assertEquals(DnDConstants.ACTION_MOVE, FileDrag.gnomeAction(InputEvent.SHIFT_DOWN_MASK))
        assertEquals(DnDConstants.ACTION_COPY, FileDrag.gnomeAction(InputEvent.CTRL_DOWN_MASK))
        assertEquals(DnDConstants.ACTION_LINK, FileDrag.gnomeAction(InputEvent.CTRL_DOWN_MASK or InputEvent.SHIFT_DOWN_MASK))
        // a mouse button held changes nothing
        assertEquals(DnDConstants.ACTION_COPY, FileDrag.gnomeAction(InputEvent.BUTTON1_DOWN_MASK))
    }

    @Test fun `the drag carries Java's file list and GNOME's copied-files with file-triple-slash URIs, odd names escaped`() {
        val dir = Files.createTempDirectory("eufiles-drag").toFile()
        val a = File(dir, "my file é.txt").apply { writeText("x") }
        val b = File(dir, "Folder").apply { mkdirs() }
        val t = FileListTransfer(listOf(a, b))
        assertTrue(t.isDataFlavorSupported(DataFlavor.javaFileListFlavor))
        assertEquals(listOf(a, b), t.getTransferData(DataFlavor.javaFileListFlavor))
        val gnome = (t.getTransferData(FileListTransfer.GNOME_COPIED) as java.io.InputStream).readBytes().toString(Charsets.UTF_8).lines()
        assertEquals("copy", gnome[0])
        assertTrue(gnome[1], gnome[1].startsWith("file:///") && gnome[1].endsWith("/my%20file%20%C3%A9.txt"))
        assertTrue(gnome[2], gnome[2].startsWith("file:///") && gnome[2].trimEnd('/').endsWith("/Folder"))
        assertEquals(3, gnome.size)
        // no plain text: a page or an editor would take the paths as words
        assertTrue(t.transferDataFlavors.none { it.isFlavorTextType })
        dir.deleteRecursively()
    }
}

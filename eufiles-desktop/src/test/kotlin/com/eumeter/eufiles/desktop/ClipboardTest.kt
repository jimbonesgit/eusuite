package com.eumeter.eufiles.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.io.File
import java.io.InputStream

/**
 * COPY AND CUT GO TO THE DESKTOP'S CLIPBOARD, PASTE COMES FROM IT (Jim, 2026-12-28: "copy paste a file into text editor
 * it pastes location. eufiles does not at all, and clipboard was not even empty, was the thing i copied BEFORE"). The
 * real screens and keys, over a clipboard of the test's own (never the real one).
 */
class ClipboardTest {
    private val board = Clipboard("test")
    private fun stage(act: suspend Stage.() -> Unit) = Stage.play("Docs", board = board, set = { home ->
        File(home, "Docs/Folder").mkdirs(); File(home, "Other").mkdirs()
        listOf("a.txt", "b b.txt").forEach { File(home, "Docs/$it").writeText("x") }
        File(home, "Other/from elsewhere.txt").writeText("y"); File(home, "Other/cut elsewhere.txt").writeText("z")
    }, act = act)
    private fun Stage.rest(name: String) = Offset(place("Size").center.x, place(name).center.y)
    private fun gnome() = (board.getData(DeskClipboard.GNOME_COPIED) as InputStream).readBytes().toString(Charsets.UTF_8)
    /** What another file manager puts there: the files, and GNOME's word for copied or cut. */
    private fun other(files: List<File>, word: String?) = object : Transferable {
        override fun getTransferDataFlavors() = if (word == null) arrayOf(DataFlavor.javaFileListFlavor) else arrayOf(DeskClipboard.GNOME_COPIED, DataFlavor.javaFileListFlavor)
        override fun isDataFlavorSupported(f: DataFlavor) = transferDataFlavors.any { it == f }
        override fun getTransferData(f: DataFlavor): Any = if (f == DataFlavor.javaFileListFlavor) files
            else (word + "\n" + files.joinToString("\n") { it.toPath().toUri().toASCIIString() }).byteInputStream()
    }

    @Test fun `Copy puts the file on the clipboard as a file and as its location in words, in place of what was there`() = stage {
        board.setContents(StringSelection("the thing copied before"), null)
        click(rest("b b.txt")); until("picked") { shows("1 selected") }
        key(Key.C, ctrl = true); settle(300)
        val f = File(home, "Docs/b b.txt")
        assertEquals("a text editor is given the location", f.absolutePath, board.getData(DataFlavor.stringFlavor))
        assertEquals("a file manager is given the file", listOf(f), board.getData(DataFlavor.javaFileListFlavor))
        assertEquals("copy\n" + f.toPath().toUri().toASCIIString(), gnome())
        assertTrue(gnome(), gnome().endsWith("/Docs/b%20b.txt"))
        // Cut says so, and several go one a line
        click(rest("a.txt"), ctrl = true); until("both picked") { shows("2 selected") }
        key(Key.X, ctrl = true); settle(300)
        assertEquals(listOf("cut", "a.txt", "b%20b.txt"), gnome().lines().map { it.substringAfterLast('/') })
        assertEquals(setOf(File(home, "Docs/a.txt").absolutePath, f.absolutePath), (board.getData(DataFlavor.stringFlavor) as String).lines().toSet())
    }

    @Test fun `copied files stay on the clipboard after a paste and the bar says so for a while, cut ones are gone from it`() = stage {
        click(rest("a.txt")); key(Key.C, ctrl = true); until("it waits") { shows("Copying “a.txt”") }
        click(place("Folder").center); until("in the folder") { !shows("b b.txt") }
        key(Key.V, ctrl = true); until("pasted") { File(home, "Docs/Folder/a.txt").exists() }
        assertTrue(File(home, "Docs/a.txt").exists())
        until("the bar says it can be pasted again: " + words()) { shows("Pasted. Still on the clipboard") && shows("Paste here") }
        assertEquals("still there for another program", listOf(File(home, "Docs/a.txt")), board.getData(DataFlavor.javaFileListFlavor))
        // the bar goes after a short while; the clipboard is as it was, and Paste still pastes
        until("the bar is gone", ms = 14_000) { !shows("Paste here") }
        assertEquals(listOf(File(home, "Docs/a.txt")), board.getData(DataFlavor.javaFileListFlavor))
        key(Key.V, ctrl = true); until("the same name is there, so it is asked: " + words()) { shows("Keep both") }
        click("Keep both"); until("pasted a second time") { File(home, "Docs/Folder").list()!!.size == 2 }
        // CUT: moved, and then there is nothing left to paste
        val other = File(home, "Docs/Folder").list()!!.first { it != "a.txt" }
        until("it is listed") { shows(other) }
        click(rest(other)); until("picked") { shows("1 selected") }
        key(Key.X, ctrl = true); until("it waits: " + words()) { shows("Moving “$other”") }
        key(Key.Backspace); until("up in Docs") { shows("b b.txt") }
        key(Key.V, ctrl = true); until("moved up") { File(home, "Docs/$other").exists() && !File(home, "Docs/Folder/$other").exists() }
        until("no bar") { !shows("Paste here") }
        assertEquals("nothing is left on it", 0, board.availableDataFlavors.size)
    }

    @Test fun `files copied in another program are pasted here, and files cut there are moved`() = stage {
        val from = File(home, "Other/from elsewhere.txt"); val cut = File(home, "Other/cut elsewhere.txt")
        board.setContents(other(listOf(from), null), null); lib.systemClip!!.read()
        until("it waits to be pasted: " + words()) { shows("Paste here") }
        key(Key.V, ctrl = true); until("copied here") { File(home, "Docs/from elsewhere.txt").exists() }
        assertTrue("a copy leaves the first where it was", from.exists())
        board.setContents(other(listOf(cut), "cut"), null); lib.systemClip!!.read()
        until("the cut one waits: " + words()) { shows("Paste here") }
        key(Key.V, ctrl = true); until("moved here") { File(home, "Docs/cut elsewhere.txt").exists() && !cut.exists() }
    }

    @Test fun `words on the clipboard are not files, and what another program copies after eufiles replaces it`() = stage {
        click(rest("a.txt")); key(Key.C, ctrl = true); until("it waits") { shows("Paste here") }
        board.setContents(StringSelection("only words"), null)
        until("nothing waits any more: " + words()) { !shows("Paste here") }
        key(Key.V, ctrl = true); settle(400)
        assertFalse(File(home, "Docs/a (copy).txt").exists()); assertEquals(3, File(home, "Docs").list()!!.size)
    }
}

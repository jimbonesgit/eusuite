package com.eumeter.eufiles.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.desk.DragOut
import com.eumeter.ui.filesmanager.Clip
import com.eumeter.ui.filesmanager.Item
import com.eumeter.ui.filesmanager.Loc
import com.eumeter.ui.filesmanager.SystemClip
import java.awt.EventQueue
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.ClipboardOwner
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

/**
 * THE CLIPBOARD IS THE SYSTEM'S (Jim, 2026-12-28: "in normal file browsers copy paste a file into text editor it pastes
 * location. eufiles does not at all, and clipboard was not even empty, was the thing i copied BEFORE"). Copy and Cut
 * put the files on the desktop's clipboard as GNOME's Files does: `x-special/gnome-copied-files` ("copy" or "cut" and
 * the files' URIs) and `text/uri-list` for file managers, and the paths as plain text, one a line, for anything that
 * takes words. Paste takes what is there, whoever put it there. eufiles keeps no clipboard of its own beside it.
 */
class DeskClipboard(private val board: Clipboard, private val fileOf: (Item) -> File?) : SystemClip {
    override var now by mutableStateOf<Clip?>(null); private set
    /** While what is on the clipboard is what eufiles put there, [now] is that as it was given and nothing is read. */
    @Volatile private var ours = false
    @Volatile private var turn = 0
    private val owner = ClipboardOwner { _, _ -> ours = false; read() }

    init { read() }

    override fun put(c: Clip?) {
        turn++; ours = true; now = c
        runCatching { board.setContents(Files(c?.items.orEmpty().mapNotNull(fileOf), c?.move == true), owner) }
    }

    /** What another program put there (asked for when it took the clipboard, and whenever the window comes forward). */
    fun read() {
        if (ours) return
        val mine = turn
        Thread({
            val c = runCatching { clipOf(board.getContents(null)) }.getOrNull()
            EventQueue.invokeLater { if (!ours && mine == turn) now = c }
        }, "eufiles-clipboard").apply { isDaemon = true }.start()
    }

    /** What a clipboard's files are offered as. Nothing at all when there are none: the clipboard is then empty. */
    class Files(private val files: List<File>, private val move: Boolean) : Transferable {
        override fun getTransferDataFlavors(): Array<DataFlavor> =
            if (files.isEmpty()) emptyArray() else arrayOf(GNOME_COPIED, DataFlavor.javaFileListFlavor, DataFlavor.stringFlavor)
        override fun isDataFlavorSupported(f: DataFlavor) = transferDataFlavors.any { it == f }
        override fun getTransferData(f: DataFlavor): Any = when {
            files.isEmpty() -> throw UnsupportedFlavorException(f)
            f == GNOME_COPIED -> ByteArrayInputStream(((if (move) "cut" else "copy") + "\n" + files.joinToString("\n") { it.toPath().toUri().toASCIIString() }).toByteArray(Charsets.UTF_8))
            f == DataFlavor.javaFileListFlavor -> files
            f == DataFlavor.stringFlavor -> files.joinToString("\n") { it.absolutePath }
            else -> throw UnsupportedFlavorException(f)
        }
    }

    companion object {
        val GNOME_COPIED: DataFlavor get() = DragOut.Files.GNOME_COPIED

        /** The files on a clipboard and whether they were cut; null when it holds no files. */
        fun clipOf(t: Transferable?): Clip? {
            t ?: return null
            var move = false
            var files: List<File> = emptyList()
            if (t.isDataFlavorSupported(GNOME_COPIED)) runCatching {
                val lines = (t.getTransferData(GNOME_COPIED) as InputStream).use { it.readBytes() }.toString(Charsets.UTF_8).trimEnd('\u0000').lines().filter { it.isNotBlank() }
                move = lines.firstOrNull()?.trim() == "cut"
                files = lines.drop(1).mapNotNull { runCatching { File(java.net.URI(it.trim())) }.getOrNull() }
            }
            if (files.isEmpty() && t.isDataFlavorSupported(DataFlavor.javaFileListFlavor))
                files = runCatching { (t.getTransferData(DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<File>() }.getOrDefault(emptyList())
            val items = files.filter { it.isAbsolute && (it.exists() || java.nio.file.Files.isSymbolicLink(it.toPath())) }
                .map { f -> Item(Loc("fs", f.absolutePath), f.name, f.isDirectory, if (f.isDirectory) 0 else f.length(), f.lastModified()) }
            return if (items.isEmpty()) null else Clip(items, move)
        }
    }
}

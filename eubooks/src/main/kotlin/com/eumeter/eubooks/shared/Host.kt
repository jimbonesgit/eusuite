package com.eumeter.eubooks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import java.io.File

/**
 * WHAT THE PLATFORM GIVES THE SHARED SCREENS (eubooks/shared/, compiled by the
 * phone module and by eubooks-desktop: one set of files, two toolchains, as
 * euweather's and eutime's). Only what one platform does its own way is here;
 * the screens ask, they never fork.
 */
interface BooksHost {
    /** "phone" or "computer", for the screens' sentences ("Phone: p. 214"). */
    val device: String

    /** Used with a mouse and keys (the desktop). */
    val pointer: Boolean

    /** eubooks' own library folder: the person's books, as files (docs/EUBOOKS.md §5½). */
    val libraryDir: File

    /** Where eubooks keeps its own files: highlights, places, settings. */
    val dataDir: File

    /** A picture's bytes → something to draw; null when it can't be read. */
    fun decodeImage(bytes: ByteArray): ImageBitmap?

    /** Lets the person choose book files to add; [onChosen] gets each one's name and a way to read it. */
    fun chooseBooks(onChosen: (List<Pair<String, () -> java.io.InputStream>>) -> Unit)

    /** This platform's PDF library; null where a screen never opens one. */
    val pdf: com.eumeter.eubooks.core.PdfOpener? get() = null

    /** What eubooks lets eusync carry between the person's devices stands here (core BookCarry). */
    val carryDir: File

    /** eusync is on this device, so carrying can be offered. */
    fun eusyncHere(): Boolean

    /** The person's word on it ("Keep your books on all your devices"). */
    var carrying: Boolean

    /** Words to the clipboard. */
    fun copy(text: String)

    /** Words from the clipboard (the Kindle notebook page's words, copied by the person); null when there are none. */
    fun paste(): String?

    /** Lets the person choose files of any kind (Kindle's exports come as HTML, CSV, TXT…). */
    fun chooseFiles(onChosen: (List<Pair<String, () -> java.io.InputStream>>) -> Unit)

    /** Lets the person choose a folder (to find their own copies of books in it); null when they didn't. */
    fun chooseFolder(onChosen: (DoorFolder?) -> Unit)

    /**
     * The desktop's door: a folder the person puts Kindle files in, read by itself while eubooks is open.
     * Null on the phone, whose door is the share list.
     */
    val doorDir: File?

    /** Opens a folder in the person's own file manager. */
    fun showFolder(dir: File)

    /**
     * Places eubooks looks in by itself for what Kindle wrote there (desktop): the door, a connected
     * e-reader's documents folder, Kindle for PC's own export folder; Downloads only when the person
     * switched it on. Each: what to call it, the folder, whether only Kindle notes are taken from it
     * (never books or anything else).
     */
    fun lookPlaces(ways: Set<String>, downloads: Boolean): List<LookPlace> = emptyList()

    /** Takes a file of the library away: into the wastebasket where the device has one. False when it could not. */
    fun discard(file: File): Boolean = runCatching { file.delete() }.getOrDefault(false)

    /** The lower edges of the page belong to the page: pulling a corner there turns it and is not the system's Back (the phone). */
    fun pageEdges(m: androidx.compose.ui.Modifier): androidx.compose.ui.Modifier = m

    /** A link out of the book (https://…), offered to the person's own browser; never opened unasked. */
    fun openOutside(url: String)

    /** The platform's "go back" (Back on the phone, Escape on the desktop), while [enabled]. */
    @Composable fun Back(enabled: Boolean, onBack: () -> Unit)
}

/** A file in a folder the person chose: its name, size, time, a key that changes when it does, a way to read it, and where it stands in that folder ("Kindle/B00X/B00X.azw"). */
class DoorFile(val name: String, val size: Long, val modified: Long, val key: String, val path: String = name, val open: () -> java.io.InputStream)

/** A folder the person chose, listed (with its folders inside, to [depth]). */
interface DoorFolder {
    val label: String
    fun files(depth: Int = 4, limit: Int = 5000): List<DoorFile>
}

/** A java.io folder as a [DoorFolder] (the desktop's, and the phone's own storage). */
class FileFolder(val dir: File, override val label: String = dir.path) : DoorFolder {
    override fun files(depth: Int, limit: Int): List<DoorFile> =
        dir.walkTopDown().maxDepth(depth).onEnter { !it.name.startsWith(".") || it == dir }.filter { it.isFile && !it.name.startsWith(".") }.take(limit)
            .map { f -> DoorFile(f.name, f.length(), f.lastModified(), "${f.path}|${f.length()}|${f.lastModified()}", f.relativeTo(dir).invariantSeparatorsPath) { f.inputStream() } }.toList()
}

/** A place eubooks looks in by itself. [notesOnly]: only Kindle notes are taken from it, nothing else. [depth]: how deep. */
class LookPlace(val label: String, val dir: File, val notesOnly: Boolean, val depth: Int = 1)

val LocalHost = staticCompositionLocalOf<BooksHost> { error("no BooksHost provided") }

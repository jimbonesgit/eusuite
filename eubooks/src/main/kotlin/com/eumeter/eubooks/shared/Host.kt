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

    /** What names this very machine and is not in the person's home (so a copied home does not bring it along); null where nothing does, or nothing needs it. Never shown, never sent: only a mark made of it is kept, in eubooks' own settings. */
    val machine: String? get() = null

    /** eubooks' own library folder: the person's books, as files (docs/EUBOOKS.md §5½). */
    val libraryDir: File

    /** Where eubooks keeps its own files: highlights, places, settings. */
    val dataDir: File

    /** A picture's bytes → something to draw; null when it can't be read. */
    fun decodeImage(bytes: ByteArray): ImageBitmap?

    /** The same, made no larger than [most] pixels on its longer side (a cover on the shelf): never the full picture held. */
    fun decodeSmall(bytes: ByteArray, most: Int): ImageBitmap? = decodeImage(bytes)

    /** The meaning of [word] from a dictionary that is on this device already; eubooks itself has none and no internet. Null: shown by another program. Else the words to show (a meaning, or why there is none). */
    fun lookUp(word: String): String? = "No dictionary can be asked on this device."

    /**
     * The one way a book's words reach another app (HandOver.kt): a host that would open one for Look up never starts
     * it itself, it goes [HandOver.through], where the person is asked once, by the app's name, before the first time.
     */
    val handOver: HandOver

    /** Keys typed before a field has them are kept for it (Keys.kt); null where the keyboard only comes once it has (the phone). */
    val early: EarlyKeys? get() = null

    /** A list's bar at its edge, where a mouse is used (the family's, eu-look EuScrollbar); nothing on a phone. */
    @Composable fun Scrollbar(state: androidx.compose.foundation.lazy.LazyListState, modifier: androidx.compose.ui.Modifier) {}
    @Composable fun Scrollbar(state: androidx.compose.foundation.lazy.grid.LazyGridState, modifier: androidx.compose.ui.Modifier) {}

    /** The typefaces a book's text can be set in here: the three every device has ([FACES]) and those this one has besides. */
    fun typefaces(): List<Face> = FACES
    /** Whether this device can break a long word at a line's end. */
    val hyphenates: Boolean get() = false
    /** How full the battery is, 0..100; null where there is none or it cannot be read. No leave is needed for it. */
    fun battery(): Int? = null
    /** Whether [brightness] does anything here (a phone's window; a computer's screen is the system's). */
    val ownsBrightness: Boolean get() = false
    /** The screen's brightness while eubooks' window shows, 0.01..1; below zero: the device's own again. Only this window, no leave asked. */
    fun brightness(level: Float) {}
    /** Whether [keepAwake] does anything here. */
    val keepsAwake: Boolean get() = false
    /** The screen stays on while this is on (a book open); off again when the book is left. */
    fun keepAwake(on: Boolean) {}
    /** Whether the device has volume keys that [volumeKeys] can take (a phone). */
    val hasVolumeKeys: Boolean get() = false
    /** While set, the volume keys are given to it and not to the volume (true: the lower key). The open book sets it and takes it away. */
    var volumeKeys: ((Boolean) -> Unit)?
        get() = null
        set(_) {}
    /**
     * A volume key of the device: whether eubooks takes it. ONE PRESS IS ONE PAGE: a key held down repeats, and turned page
     * after page by itself. [pressed]: down, not let go; [repeat]: how often it has repeated.
     */
    fun volumeKey(lower: Boolean, pressed: Boolean, repeat: Int): Boolean { val turn = volumeKeys ?: return false; if (pressed && repeat == 0) turn(lower); return true }
    /** Fills the whole screen with the window, and back; null where a window always does. */
    val fullScreen: (() -> Unit)? get() = null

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

    /**
     * Words into a file the person chooses, in a place they choose, through the system's own "save" window: no leave is
     * asked for and nothing else of theirs is seen. [name] is offered as the file's name. [onDone]: where it went, as
     * words to show; else why it could not be written; neither when they chose nothing.
     */
    fun saveText(name: String, text: String, onDone: (String?, String?) -> Unit) = onDone(null, null)

    /** Words from the clipboard (the Kindle notebook page's words, copied by the person); null when there are none. */
    fun paste(): String?

    /**
     * Lets the person choose files of any kind (Kindle's exports come as HTML, CSV, TXT…). [what] they are for: "kindle",
     * or "cover:" and a book's id. A phone may end eubooks while its own window for choosing is open; what comes back is
     * then done by this word, with [onChosen] gone.
     */
    fun chooseFiles(what: String = "kindle", onChosen: (List<Pair<String, () -> java.io.InputStream>>) -> Unit)

    /** Lets the person choose a folder ([what] for: "copies" of their Kindle books to be found in it, or "books" to be added whole); null when they didn't. */
    fun chooseFolder(what: String = "copies", onChosen: (DoorFolder?) -> Unit)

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

    /** A file itself (a PDF a book was made of), handed to the person's own program for it; false when none took it. Never unasked, but for a scan, which eubooks cannot show. */
    fun openFile(file: File): Boolean = false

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

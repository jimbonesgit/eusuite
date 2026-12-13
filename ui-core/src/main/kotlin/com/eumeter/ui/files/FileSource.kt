package com.eumeter.ui.files

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.gestures.scrollBy
import kotlinx.coroutines.launch

/**
 * A FILE TO LOOK AT (docs/FILES_ROADMAP.md §3). Where the bytes come from is
 * the host's business — a content:// URI in euview, a path on the desktop, a
 * file eusync fetched into its cache — so a viewer only ever sees this.
 * Self-contained on purpose: this package compiles alone into euview.
 */
interface FileSource {
    /** Display name, with its extension when it has one. */
    val name: String
    /** The mime type the host was given, when it was given one. */
    val mime: String?
    /** Size in bytes, when known. */
    val size: Long?
    /** Up to [limit] bytes from the start (blocking; viewers call it off the main thread). */
    fun read(limit: Int): ByteArray
}

/** A [FileSource] over bytes already in memory (tests, previews, small files). */
class BytesSource(override val name: String, private val bytes: ByteArray, override val mime: String? = null) : FileSource {
    override val size: Long get() = bytes.size.toLong()
    override fun read(limit: Int): ByteArray = if (bytes.size <= limit) bytes else bytes.copyOf(limit)
}

/**
 * WHAT EACH PLATFORM SUPPLIES — injected, never forked (the :ui-core rule).
 *  - [decodeImage]: bytes → image (BitmapFactory on Android, Skia on desktop).
 *  - [renderMarkdown]: eumeter's own markdown look (renderLiveMarkdown), so a
 *    `.md` file reads like a note; null = shown as plain text.
 *  - [openWith]: hand the file to another app (the system chooser / xdg-open);
 *    null hides the button.
 *  - [save]: write an edit back (euview); null keeps every viewer read-only.
 */
class FilePlatform(
    val decodeImage: (ByteArray) -> ImageBitmap? = { null },
    /** Opens a PDF for paging (V6): PdfRenderer on Android; null = no PDF viewer here. */
    val openPdf: ((FileSource) -> PdfDoc?)? = null,
    val renderMarkdown: ((source: String, accent: Color, onSurface: Color, codeBg: Color) -> AnnotatedString)? = null,
    val openWith: ((FileSource) -> Unit)? = null,
    /**
     * ONE EDITOR IN THE FAMILY (Jim, 2026-12-13): euoffice is the family's office editor. Where it is installed
     * and this file can be handed to it, this answers the action that opens the file there to edit, and the
     * viewers offer "Edit in euoffice" INSTEAD of their own light editing; null (it is not installed, or this is
     * not a file that can be handed on) leaves the viewer's own light edit: basics alone, richer together.
     */
    val editInOffice: ((FileSource) -> (() -> Unit)?)? = null,
    /**
     * Plays audio (V7) or video (V8): MediaPlayer in euview. The host owns the
     * player and its controls and releases it when this leaves composition.
     * null = the info card with Open with.
     */
    val media: (@Composable (source: FileSource, video: Boolean, modifier: Modifier) -> Unit)? = null,
    /** Sends the file on (the system share sheet); null hides it from the header's menu. */
    val share: ((FileSource) -> Unit)? = null,
    /**
     * Printing, where the host can print this file (euview: a PDF as it is, a picture fitted to the page):
     * returns the action, or null when this file can't be printed. null = no Print anywhere.
     */
    val print: ((FileSource) -> (() -> Unit)?)? = null,
    /** The host's viewer settings; null hides it from the header's menu. */
    val onSettings: (() -> Unit)? = null,
    /**
     * The host's Back (system back on Android). A viewer with something to
     * put away — a zoomed PDF page, an open find bar — registers here while
     * [enabled]. null = no such gesture on this platform (desktop).
     */
    val backHandler: (@Composable (enabled: Boolean, onBack: () -> Unit) -> Unit)? = null,
    /**
     * Writes [bytes] over the whole file (blocking; the viewer calls it off
     * the main thread). Throws on failure, with a message fit to show as is.
     * null = the viewers stay read-only (eumeter): no Edit anywhere.
     */
    val save: ((FileSource, bytes: ByteArray) -> Unit)? = null,
    /** Whether [save] has somewhere to write this source (shared text that never was a file: no). */
    val canSave: (FileSource) -> Boolean = { true },
    /**
     * Told whenever the open file gains or loses unsaved edits, so the host
     * can ask before replacing the file (e.g. a new "Open with" arriving).
     */
    val onUnsavedChange: ((Boolean) -> Unit)? = null,
    /**
     * Shows a page OFFLINE: [content] (HTML, or an SVG picture, by [mime])
     * drawn by the platform's own engine with scripts off and every load
     * from the network refused (euview: a locked-down WebView in an app that
     * has no INTERNET permission anyway). null = the page is read as a
     * document by the viewers' own HTML reader instead.
     */
    val web: (@Composable (content: String, mime: String, modifier: Modifier) -> Unit)? = null,
    /**
     * Saves [bytes] as a NEW file the person names and places (the system's
     * "save as"), suggested [name]: a document's text or markdown, a sheet
     * as CSV, a file out of an archive or a mail. Never touches the open
     * file. null hides every "Save a copy".
     */
    val saveCopy: ((name: String, mime: String, bytes: ByteArray) -> Unit)? = null,
    /**
     * Where a viewer remembers how far into a file the person got (a PDF's
     * page, a video's time), kept by the host on its own device. null = every
     * file opens at its start.
     */
    val resume: ResumeStore? = null,
    /**
     * True while a viewer fills the whole screen (a video in full screen or
     * picture-in-picture): the viewer's name line steps aside. Read during
     * composition, so a host backing it with Compose state is followed.
     */
    val immersive: () -> Boolean = { false },
    /**
     * A HOST'S OWN VIEWER for some kinds (euview: deep-zoom pictures, PDFium
     * pages, books), shown in the shared frame — the same name line, Open
     * with and menu — and for files opened from inside another (an archive's
     * picture) too. Returns null to leave a file to the shared viewers.
     * Asked once per file. null = the shared viewers show everything.
     */
    val bodyFor: ((FileSource, FileKind) -> (@Composable (Modifier) -> Unit)?)? = null,
    /**
     * Code in colour: [code] (one stretch of a file named with [ext]) with
     * its syntax coloured, for the [dark] or light ground; null leaves it
     * plain. Called off nothing heavier than a remember, a chunk at a time.
     * null = code is shown plain (eumeter).
     */
    val highlight: ((code: String, ext: String, dark: Boolean) -> AnnotatedString?)? = null,
    /**
     * Whether [save] can write over THIS file. false = the file was lent to
     * read (a mail's attachment, most "Open with"): the editor says so on
     * entering and keeps changes with "Save a copy…" instead of a Save that
     * can only fail.
     */
    val writable: (FileSource) -> Boolean = { true },
    /**
     * [saveCopy] that tells back whether the copy was written (false: the
     * person cancelled, or it failed): a saved copy counts as saved, so
     * leaving no longer asks "Discard changes?". null = [saveCopy] is used
     * and nothing is known.
     */
    val saveCopyThen: ((name: String, mime: String, bytes: ByteArray, done: (Boolean) -> Unit) -> Unit)? = null,
    /**
     * Where what was typed and not saved is PARKED when the editor is left
     * without a word (another app, the system ending the process), to be
     * offered back when the file opens again. null = nothing is parked.
     */
    val drafts: DraftKeeper? = null,
    /** A sentence for the person after an act (the host's chip): what happened, or why it didn't. null = said nowhere. */
    val say: ((String) -> Unit)? = null,
    /** [say] with one way back on it ("Discard", "Undo"). null = the viewer says it in its own line instead. */
    val offer: ((text: String, action: String, run: () -> Unit) -> Unit)? = null,
    /**
     * The host's own entries for a file's ⋮, in words (euview: a picture's
     * Info, Rotate, Delete). Read during composition, each time the menu opens.
     */
    val moreFor: ((FileSource, FileKind) -> List<Pair<String, () -> Unit>>)? = null,
    /**
     * The host's KEYS (a desktop's Ctrl+S, Ctrl+F, Page Down…): whatever is
     * on screen says here what it can do just now ([FileCommands]), and the
     * host runs it by name when the key is pressed. null = a platform with
     * no such keys (the phone): nothing registers.
     */
    val commands: FileCommands? = null,
)

/**
 * WHAT THE OPEN VIEWER CAN DO RIGHT NOW, BY NAME — so a host with a keyboard
 * (desktop euview) can give every visible button its key without knowing
 * which viewer is up: the editor answers [SAVE], [UNDO], [FIND]…, a reading
 * view answers [FIND], [EDIT] and the scrolling ones. The newest answer wins
 * (an editor over a page), as with the host's Back. Main thread only.
 */
class FileCommands {
    private val handlers = HashMap<String, ArrayList<() -> Unit>>()

    /** Answers [name] until the returned call is made. */
    fun on(name: String, run: () -> Unit): () -> Unit {
        handlers.getOrPut(name) { ArrayList() }.add(run)
        return { handlers[name]?.remove(run) }
    }

    /** Whether anything on screen answers [name] just now. */
    fun has(name: String): Boolean = !handlers[name].isNullOrEmpty()

    /** Runs [name]; false when nothing on screen answers it (the host may then say so, or do its own). */
    fun run(name: String): Boolean {
        val h = handlers[name]?.lastOrNull() ?: return false
        h()
        return true
    }

    companion object {
        const val SAVE = "save"
        const val SAVE_COPY = "save-copy"
        const val FIND = "find"
        const val REPLACE = "replace"
        const val UNDO = "undo"
        const val REDO = "redo"
        const val EDIT = "edit"
        const val LINE_UP = "line-up"
        const val LINE_DOWN = "line-down"
        const val PAGE_UP = "page-up"
        const val PAGE_DOWN = "page-down"
        const val TO_START = "to-start"
        const val TO_END = "to-end"
    }
}

/** While it is composed (and [enabled]), this viewer answers the host's command [name] ([FilePlatform.commands]). */
@Composable
internal fun OnFileCommand(name: String, enabled: Boolean = true, run: () -> Unit) {
    val commands = LocalFilePlatform.current.commands
    val now = androidx.compose.runtime.rememberUpdatedState(run)
    if (commands != null && enabled) androidx.compose.runtime.DisposableEffect(commands, name) {
        val off = commands.on(name) { now.value() }
        onDispose { off() }
    }
}

/**
 * A reading view answers the host's scrolling keys (arrows, Page Up / Down,
 * Home, End): [by] scrolls by so many pixels, [page] is the height in view.
 */
@Composable
internal fun FileScrollKeys(page: () -> Int, by: suspend (Float) -> Unit, toStart: suspend () -> Unit, toEnd: suspend () -> Unit) {
    if (LocalFilePlatform.current.commands == null) return
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val line = with(androidx.compose.ui.platform.LocalDensity.current) { 48.dp.toPx() }
    fun go(run: suspend () -> Unit) { scope.launch { runCatching { run() } } }
    OnFileCommand(FileCommands.LINE_UP) { go { by(-line) } }
    OnFileCommand(FileCommands.LINE_DOWN) { go { by(line) } }
    OnFileCommand(FileCommands.PAGE_UP) { go { by(-page() * 0.9f) } }
    OnFileCommand(FileCommands.PAGE_DOWN) { go { by(page() * 0.9f) } }
    OnFileCommand(FileCommands.TO_START) { go { toStart() } }
    OnFileCommand(FileCommands.TO_END) { go { toEnd() } }
}

/** [FileScrollKeys] for a lazy list. */
@Composable
internal fun FileScrollKeys(list: androidx.compose.foundation.lazy.LazyListState) = FileScrollKeys(
    page = { list.layoutInfo.viewportSize.height },
    by = { list.scrollBy(it) },
    toStart = { list.scrollToItem(0) },
    toEnd = { list.scrollToItem((list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0), Int.MAX_VALUE / 2) },
)

/**
 * PARKED DRAFTS (the family's rule: work is never lost on leaving). The host
 * keeps opaque bytes per file and kind of work ([what]: "text", "pdf",
 * "office") in its own private storage; a viewer parks while there are
 * unsaved changes and clears on save or discard.
 */
abstract class DraftKeeper {
    /** What was parked for [source], or null. Blocking: called off the main thread. */
    abstract fun load(source: FileSource, what: String): ByteArray?
    /** Parks [bytes] (blocking), or with null clears what was parked (quick: may be called on the main thread). */
    abstract fun park(source: FileSource, what: String, bytes: ByteArray?)

    private val flushers = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    /** A viewer with unsaved work registers how to park it NOW; the returned call takes the registration back. */
    fun onFlush(flush: () -> Unit): () -> Unit { flushers += flush; return { flushers -= flush } }

    /** The host calls this as its window stops showing (the last moment that is sure to run). */
    fun flush() { for (f in flushers) runCatching { f() } }
}

/** A remembered place in a file, per [what] ("pdf-page", "media-ms"): see [FilePlatform.resume]. */
interface ResumeStore {
    fun load(source: FileSource, what: String): Long?
    /** null forgets it (a file read to its end opens at its start again). */
    fun save(source: FileSource, what: String, value: Long?)
}

val LocalFilePlatform = staticCompositionLocalOf { FilePlatform() }

/**
 * HOW THE VIEWERS READ — the host's customisation (euview's settings). The
 * defaults are the viewers' own behaviour, so a host that provides nothing
 * (eumeter) is unaffected.
 *  - [textScale]: multiplies the viewers' text sizes (text, code, markdown, tables).
 *  - [wrapCode]: whether code and data files open with long lines wrapped
 *    (plain text always opens wrapped).
 *  - [readingWidth]: the widest a markdown page's measure grows.
 */
data class FileViewerPrefs(
    val textScale: Float = 1f,
    val wrapCode: Boolean = false,
    val readingWidth: Dp = 720.dp,
)

val LocalFileViewerPrefs = staticCompositionLocalOf { FileViewerPrefs() }

/**
 * An open PDF. Implementations need not be thread-safe: the viewer renders
 * one page at a time under the document's own lock.
 */
interface PdfDoc : AutoCloseable {
    val pageCount: Int
    /** Height ÷ width of page [index], for laying out before it renders. */
    fun aspect(index: Int): Float
    /** Page [index] rendered [widthPx] wide, on white. */
    fun render(index: Int, widthPx: Int): ImageBitmap?
    /** The words on page [index], when the platform can read them (Android 15+); null = it can't. */
    fun text(index: Int): String? = null
}

/** How much of a file a viewer reads at most. Past this it says so, and offers Open with. */
object FileLimits {
    const val TEXT_BYTES = 2 * 1024 * 1024
    const val TABLE_BYTES = 4 * 1024 * 1024
    const val IMAGE_BYTES = 40 * 1024 * 1024
    /** Documents, workbooks, decks, books, archives and mails are read whole: up to this, or not at all. */
    const val DOC_BYTES = 64 * 1024 * 1024
    /** One file opened from inside an archive or a mail. */
    const val INNER_BYTES = 32 * 1024 * 1024
    /** How much of an unknown file the hex view shows. */
    const val HEX_BYTES = 256 * 1024
}

/** "0:07", "12:34", "1:02:03" — a player's elapsed / total time. Negative = "0:00". */
fun formatPlayTime(ms: Long): String {
    val total = (ms.coerceAtLeast(0) / 1000)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, s)
    else String.format(java.util.Locale.ROOT, "%d:%02d", m, s)
}

/**
 * "1 item", "2 items", "1,204 files" — every count shown with its noun goes
 * through here, so one never reads "1 items".
 */
fun counted(n: Number, one: String, many: String = one + "s"): String =
    "%,d %s".format(n.toLong(), if (n.toLong() == 1L) one else many)

/**
 * "512 B", "12 KB", "1.4 MB", "2.31 GB", "1.82 TB": THE ONE way a size is
 * written, in lists, info lines and totals alike (a drawer's list cut where
 * this rounds, so one file read "1 KB" in the list and "2 KB" on its own
 * page, and had no GB: a film read "5120.0 MB". 2026-12-09).
 *
 * The unit is chosen for the figure as written, so no size reads "1024 KB"
 * or "1024.0 MB" just under the next unit.
 */
fun humanSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB" to 0, "MB" to 1, "GB" to 2, "TB" to 2)
    var v = bytes / 1024.0
    for ((i, u) in units.withIndex()) {
        val text = String.format(java.util.Locale.ROOT, "%.${u.second}f", v)
        if (text.toDouble() < 1024.0 || i == units.lastIndex) return "$text ${u.first}"
        v /= 1024.0
    }
    error("unreachable")
}

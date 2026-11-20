package com.eumeter.ui.files

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.AnnotatedString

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
)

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

/** "1.4 MB" — for the info line under a file's name. */
fun humanSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024L * 1024 -> String.format(java.util.Locale.ROOT, "%.0f KB", bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024))
    else -> String.format(java.util.Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024 * 1024))
}

package com.eumeter.euview.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.eumeter.ui.files.DraftKeeper
import com.eumeter.ui.files.FileKinds
import com.eumeter.ui.files.FileSource
import com.eumeter.ui.files.counted
import com.eumeter.ui.files.humanSize
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * A FILE BY ITS PATH — what the shared viewers see of a desktop file (the
 * phone's twin is UriSource over a content:// link). Its size is asked
 * afresh each time: another program may have written it since.
 */
class PathSource(val file: File) : FileSource {
    override val name: String get() = file.name
    /** What the system calls this kind (shared-mime-info, by name and first bytes); the viewers go by the name when it says nothing. */
    override val mime: String? by lazy {
        // the family's one table first (the kind eufiles and the desktop itself give this name); Java's own knows fewer
        runCatching { com.eumeter.desk.MimeTable.system.of(file.name) }.getOrNull() ?: runCatching { Files.probeContentType(file.toPath()) }.getOrNull()
    }
    override val size: Long? get() = file.length().takeIf { file.isFile }

    /** The path the person sees and copies. */
    val path: String get() = file.absolutePath

    override fun read(limit: Int): ByteArray = file.inputStream().use { input ->
        val out = java.io.ByteArrayOutputStream(minOf(limit.toLong(), file.length().coerceAtLeast(0) + 1).toInt().coerceAtLeast(16))
        val buf = ByteArray(64 * 1024)
        var total = 0
        while (total < limit) {
            val n = input.read(buf, 0, minOf(buf.size, limit - total))
            if (n < 0) break
            out.write(buf, 0, n); total += n
        }
        out.toByteArray()
    }

    /**
     * Whether Save can write over this very file: the file itself may be
     * written, or its folder may (then it is replaced). A file in /usr, on a
     * read-only disk or of another user is "lent to read": the editor says
     * so on entering and keeps changes with "Save a copy…".
     */
    val writable: Boolean get() = runCatching { Files.isWritable(file.toPath()) }.getOrDefault(false)

    /**
     * Writes [bytes] over the whole file, WHOLE OR NOT AT ALL: into a file
     * beside it, forced to disk, then moved over the old one in one step —
     * a power cut or a full disk mid-save leaves the old file, never half
     * of the new. A link is followed (the file it points to is written, the
     * link stays). Where the folder can't take the side file, the file is
     * written in place. Throws with a sentence fit to show; the editor keeps
     * the typed text either way.
     */
    fun write(bytes: ByteArray) {
        val real = runCatching { file.toPath().toRealPath() }.getOrElse { file.toPath().toAbsolutePath() }
        val dir = real.parent
        try {
            if (dir != null && Files.isWritable(dir)) {
                val tmp = Files.createTempFile(dir, ".${real.fileName}.", ".part")
                try {
                    java.nio.channels.FileChannel.open(tmp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).use { ch ->
                        val buf = java.nio.ByteBuffer.wrap(bytes)
                        while (buf.hasRemaining()) ch.write(buf)
                        ch.force(true)
                    }
                    // the new file is the old one to everyone else: same permissions (a script stays runnable)
                    runCatching { if (Files.exists(real)) Files.setPosixFilePermissions(tmp, Files.getPosixFilePermissions(real)) }
                    try { Files.move(tmp, real, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
                    catch (e: java.nio.file.AtomicMoveNotSupportedException) { Files.move(tmp, real, StandardCopyOption.REPLACE_EXISTING) }
                } finally { runCatching { Files.deleteIfExists(tmp) } }
            } else Files.write(real, bytes, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.CREATE)
        } catch (e: java.nio.file.AccessDeniedException) {
            throw IOException(READ_ONLY)
        } catch (e: java.nio.file.FileSystemException) {
            // "No space left on device", "Read-only file system": the system's own reason is the useful one
            throw IOException("Couldn't save $name: ${e.reason ?: e.message ?: "the write failed"}. Your changes are still here.")
        } catch (e: IOException) {
            throw IOException("Couldn't save $name: ${e.message ?: "the write failed"}. Your changes are still here.")
        }
    }

    private companion object {
        const val READ_ONLY = "This computer doesn't let you change this file (it is read-only, or someone else's). Your changes are still here: keep them with Save a copy."
    }
}

/** euview's [DraftKeeper] on the desktop: [DeskDraftStore], keyed by the file's path. A file inside another (an archive's entry) has no path: nothing is parked for it. */
class DeskDrafts(val store: DeskDraftStore) : DraftKeeper() {
    /** Told once when a draft could not be parked (the data folder can't be written): typing would otherwise be at risk unseen. */
    @Volatile var onFailure: ((String) -> Unit)? = null
    private var told = false

    override fun load(source: FileSource, what: String): ByteArray? = (source as? PathSource)?.let { store.load(it.path, what) }

    override fun park(source: FileSource, what: String, bytes: ByteArray?) {
        val key = (source as? PathSource)?.path ?: return
        if (!store.park(key, what, bytes) && !told) {
            told = true
            onFailure?.invoke("euview can't keep what you type safe while it is unsaved: its folder ${store.dir.path} can't be written. Save often.")
        }
    }

    fun discard(source: FileSource) { (source as? PathSource)?.let { store.discard(it.path) } }
}

/**
 * THE SYSTEM'S OWN DOORS — its file dialogs, its Trash, its file manager.
 * Native chrome stays native (the family's rule): zenity on GNOME, kdialog
 * on KDE, Swing's chooser only where neither exists. All blocking: called
 * off the UI thread.
 */
object Native {
    private fun dialog(candidates: List<List<String>>): List<String>? {
        for (cmd in candidates) {
            try {
                val p = ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                val out = p.inputStream.bufferedReader().readText().trim()
                val code = p.waitFor()
                if (code == 0 && out.isNotBlank()) return out.lines().map { it.trim() }.filter { it.isNotBlank() }
                if (code == 1) return emptyList()          // cancelled
            } catch (_: Exception) {
                // not installed: the next one
            }
        }
        return null
    }

    /** "Open a file…": the files chosen (several may be), or none when cancelled. Starts in [startDir]. */
    fun pickFiles(startDir: File?): List<File> {
        val start = (startDir?.takeIf { it.isDirectory } ?: File(System.getProperty("user.home") ?: "/")).absolutePath
        dialog(listOf(
            listOf("zenity", "--file-selection", "--multiple", "--separator=\n", "--title=Open a file", "--filename=$start/"),
            listOf("kdialog", "--getopenfilename", start, "--multiple", "--separate-output", "--title", "Open a file"),
        ))?.let { return it.map(::File) }
        val ch = javax.swing.JFileChooser(start).apply { dialogTitle = "Open a file"; isMultiSelectionEnabled = true; preferredSize = java.awt.Dimension(820, 540) }
        return if (ch.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) ch.selectedFiles.toList() else emptyList()
    }

    /** "Save a copy…": where to put a file suggested as [name] in [startDir]; null when cancelled. The dialog itself asks before writing over a file. */
    fun pickSave(name: String, startDir: File?): File? {
        val dir = startDir?.takeIf { it.isDirectory } ?: File(System.getProperty("user.home") ?: "/")
        val start = File(dir, name).absolutePath
        dialog(listOf(
            listOf("zenity", "--file-selection", "--save", "--confirm-overwrite", "--title=Save a copy", "--filename=$start"),
            listOf("kdialog", "--getsavefilename", start, "--title", "Save a copy"),
        ))?.let { return it.firstOrNull()?.let(::File) }
        val ch = javax.swing.JFileChooser().apply { dialogTitle = "Save a copy"; selectedFile = File(start); preferredSize = java.awt.Dimension(820, 540) }
        return if (ch.showSaveDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) ch.selectedFile else null
    }

    /** Whether this computer has a Trash euview can reach (`gio trash`): the delete ask says "forever" when it hasn't. */
    val hasTrash: Boolean by lazy { runCatching { ProcessBuilder("gio", "help", "trash").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor() == 0 }.getOrDefault(false) }

    /** To the system's Trash where there is one, else gone for good. Throws with words to show. */
    fun delete(f: File) {
        if (hasTrash) {
            val p = try { ProcessBuilder("gio", "trash", f.absolutePath).redirectErrorStream(true).start() }
                catch (e: Exception) { throw IOException("Couldn't move ${f.name} to the Trash: ${e.message ?: "'gio' wouldn't start"}.") }
            val said = p.inputStream.bufferedReader().readText().trim()
            if (p.waitFor() != 0) throw IOException("Couldn't move ${f.name} to the Trash" + (if (said.isNotEmpty()) ": $said" else "."))
        } else {
            try { Files.delete(f.toPath()) }
            catch (e: java.nio.file.AccessDeniedException) { throw IOException("Couldn't delete ${f.name}: this computer doesn't let you (it is read-only, or someone else's).") }
            catch (e: Exception) { throw IOException("Couldn't delete ${f.name}: ${e.message ?: "it wouldn't go"}.") }
        }
    }

    /**
     * "Show in folder": the person's own file manager, opened on the folder
     * with the file picked out (the desktops' common call, FileManager1);
     * where none answers, the folder alone through xdg-open. Whichever file
     * manager the person uses — never one of ours pushed in. Throws with words.
     */
    fun showInFolder(f: File) {
        val uri = f.toURI().toASCIIString().replace("file:/", "file:///").replace("file:////", "file:///")
        val shown = runCatching {
            ProcessBuilder("gdbus", "call", "--session", "--dest", "org.freedesktop.FileManager1", "--object-path", "/org/freedesktop/FileManager1",
                "--method", "org.freedesktop.FileManager1.ShowItems", "['${uri.replace("'", "\\'")}']", "")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
                .let { p -> if (p.waitFor(4, java.util.concurrent.TimeUnit.SECONDS)) p.exitValue() == 0 else { p.destroy(); false } }
        }.getOrDefault(false)
        if (shown) return
        val dir = f.parentFile ?: throw IOException("${f.name} has no folder to show.")
        try { ProcessBuilder("xdg-open", dir.absolutePath).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start() }
        catch (e: Exception) { throw IOException("Couldn't open the folder ${dir.path}: this computer has no 'xdg-open'.") }
    }
}

/**
 * PICTURES ON THE DESKTOP: Skia decodes what it knows (JPEG, PNG, GIF,
 * WebP, BMP, ICO; here the first frame, a moving GIF or WebP plays from
 * Animation.kt) and draws SVG; Java's own readers take TIFF.
 * A photo comes out the way its camera says it was held: Skia's decoder
 * applies the EXIF orientation itself (ScreensHarnessTest holds it to
 * that), so Rotate only has to rewrite the tag. A picture too big to hold
 * (a 100 MP scan) is brought down to [MAX_PIXELS] so it can't take the
 * program with it.
 */
object DeskImages {
    const val MAX_PIXELS = 48_000_000L

    /** A decoded picture and the size it really has in its file (it may be shown smaller). */
    class Decoded(val bitmap: ImageBitmap, val fullWidth: Int, val fullHeight: Int)

    fun decode(bytes: ByteArray): ImageBitmap? = decodeFull(bytes)?.bitmap

    fun decodeFull(bytes: ByteArray): Decoded? {
        if (bytes.isEmpty()) return null
        skia(bytes)?.let { return it }
        svg(bytes)?.let { return it }
        // TIFF and the rest of what Java reads
        return runCatching {
            javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(bytes))?.let { Decoded(it.toComposeImageBitmap(), it.width, it.height) }
        }.getOrNull()
    }

    private fun skia(bytes: ByteArray): Decoded? = runCatching {
        val img = org.jetbrains.skia.Image.makeFromEncoded(bytes)
        val w = img.width; val h = img.height
        if (w <= 0 || h <= 0) return null
        val shrink = if (w.toLong() * h > MAX_PIXELS) Math.sqrt(MAX_PIXELS.toDouble() / (w.toLong() * h)).toFloat() else 1f
        if (shrink == 1f) return Decoded(img.toComposeImageBitmap(), w, h)
        val sw = (w * shrink).toInt().coerceAtLeast(1); val sh = (h * shrink).toInt().coerceAtLeast(1)
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(sw, sh)
        surface.canvas.drawImageRect(img, org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()), org.jetbrains.skia.Rect.makeWH(sw.toFloat(), sh.toFloat()),
            org.jetbrains.skia.SamplingMode.MITCHELL, null, true)
        Decoded(surface.makeImageSnapshot().toComposeImageBitmap(), w, h)
    }.getOrNull()

    /** An SVG drawn at its own size, at least 1024 px on its long side so a small icon is still worth looking at. */
    private fun svg(bytes: ByteArray): Decoded? = runCatching {
        val head = String(bytes, 0, minOf(bytes.size, 2048), Charsets.UTF_8)
        if (!head.contains("<svg", ignoreCase = true)) return null
        val dom = org.jetbrains.skia.svg.SVGDOM(org.jetbrains.skia.Data.makeFromBytes(bytes))
        val root = dom.root ?: return null
        val box = root.viewBox
        var w = box?.width ?: 0f; var h = box?.height ?: 0f
        if (w <= 0f || h <= 0f) { w = 512f; h = 512f }
        val k = (1024f / maxOf(w, h)).coerceAtLeast(1f)
        val pw = (w * k).toInt().coerceIn(1, 8192); val ph = (h * k).toInt().coerceIn(1, 8192)
        dom.setContainerSize(pw.toFloat(), ph.toFloat())
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(pw, ph)
        dom.render(surface.canvas)
        Decoded(surface.makeImageSnapshot().toComposeImageBitmap(), w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1))
    }.getOrNull()

    // ── what a picture is, and turning it ───────────────────────────────────

    /** Name, where, size, dimensions, when, camera, shot, place — each only when known. Blocking. */
    fun info(src: PathSource): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        out += "Name" to src.name
        src.file.absoluteFile.parent?.let { out += "Folder" to it }
        src.size?.let { out += "Size" to humanSize(it) + " (" + counted(it, "byte") + ")" }
        val bytes = runCatching { src.read(MAX_TURN_BYTES) }.getOrNull()
        val d = bytes?.let { Exif.read(it) }
        bytes?.let { b -> runCatching { org.jetbrains.skia.Image.makeFromEncoded(b) }.getOrNull() }?.let { img ->
            val w = img.width; val h = img.height          // (already the way the camera held it)
            val mp = w.toLong() * h / 1_000_000.0
            out += "Dimensions" to "$w × $h pixels" + if (mp >= 0.95) String.format(java.util.Locale.ROOT, " (%.1f MP)", mp) else ""
        }
        (src.mime ?: bytes?.let { Exif.format(it) }?.let { "image/$it" })?.let { out += "Kind" to it }
        val medium = { at: java.util.Date -> com.eumeter.look.EuClock.fullDate(at.time, java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(at)) }
        d?.taken?.let { raw -> runCatching { java.text.SimpleDateFormat("yyyy:MM:dd HH:mm:ss", java.util.Locale.ROOT).parse(raw.trim()) }.getOrNull() }?.let { out += "Taken" to medium(it) }
        src.file.lastModified().takeIf { it > 0 }?.let { out += "Modified" to medium(java.util.Date(it)) }
        if (d != null) {
            listOfNotNull(d.make, d.model).distinct().joinToString(" ").takeIf { it.isNotEmpty() }?.let { out += "Camera" to it }
            fun trimmed(x: Double) = if (x == Math.floor(x)) x.toInt().toString() else String.format(java.util.Locale.ROOT, "%.1f", x)
            listOfNotNull(
                d.fNumber?.takeIf { it > 0 }?.let { "f/" + trimmed(it) },
                d.exposure?.takeIf { it > 0 }?.let { if (it >= 1) trimmed(it) + " s" else "1/" + Math.round(1 / it) + " s" },
                d.iso?.let { "ISO $it" },
            ).joinToString(" · ").takeIf { it.isNotEmpty() }?.let { out += "Shot" to it }
            if (d.lat != null && d.lon != null) out += "Place" to String.format(java.util.Locale.ROOT, "%.5f, %.5f", d.lat, d.lon)
        }
        return out
    }

    /**
     * The picture's bytes turned a quarter: a JPEG by its orientation tag
     * (lossless, nothing else of the file touched), a PNG by its pixels,
     * written without loss. The caller writes the result over the file, or
     * as a copy. Throws with words to show.
     */
    fun turn(src: PathSource, clockwise: Boolean): ByteArray {
        val size = src.size
        if (size != null && size > MAX_TURN_BYTES) throw IOException("This picture is too big to turn here (${humanSize(size)}).")
        val bytes = try { src.read(MAX_TURN_BYTES + 1) } catch (e: Exception) { throw IOException("Couldn't read ${src.name} to turn it: ${e.message ?: "it is no longer readable"}.") }
        if (bytes.isEmpty() || bytes.size > MAX_TURN_BYTES) throw IOException("This picture can't be turned here.")
        return when (Exif.format(bytes)) {
            "jpeg" -> try { Exif.turn(bytes, clockwise) } catch (e: Exception) { throw IOException("This JPEG couldn't be turned: ${e.message ?: "its details can't be rewritten"}. Open with… another app turns it.") }
            "png" -> try {
                val img = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(bytes)) ?: throw IOException("This picture can't be read.")
                if (img.width.toLong() * img.height > MAX_PIXELS) throw IOException("This picture is too large to turn here.")
                val turned = java.awt.image.BufferedImage(img.height, img.width, if (img.colorModel.hasAlpha()) java.awt.image.BufferedImage.TYPE_INT_ARGB else java.awt.image.BufferedImage.TYPE_INT_RGB)
                val g = turned.createGraphics()
                if (clockwise) { g.translate(img.height, 0); g.rotate(Math.PI / 2) } else { g.translate(0, img.width); g.rotate(-Math.PI / 2) }
                g.drawImage(img, 0, 0, null); g.dispose()
                val os = java.io.ByteArrayOutputStream()
                if (!javax.imageio.ImageIO.write(turned, "png", os)) throw IOException("The turned picture couldn't be written.")
                os.toByteArray()
            } catch (e: OutOfMemoryError) { throw IOException("This picture is too large for euview's memory to turn.") }
            else -> throw IOException("euview turns JPEG and PNG pictures here. For this one, Open with… another app.")
        }
    }

    private const val MAX_TURN_BYTES = 64 * 1024 * 1024

    /** Whether [name] is a drawing kept as text (SVG): shown by the shared viewer, which can also edit its source. */
    fun isSvg(source: FileSource): Boolean = FileKinds.extensionOf(source.name) == "svg" || source.mime?.startsWith("image/svg") == true
}

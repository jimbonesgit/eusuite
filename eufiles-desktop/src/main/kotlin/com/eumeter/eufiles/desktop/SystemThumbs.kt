package com.eumeter.eufiles.desktop

import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.TimeUnit
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageTypeSpecifier
import javax.imageio.metadata.IIOMetadataNode

/**
 * THUMBNAILS AS THE DESKTOP MAKES THEM (the freedesktop thumbnail spec, which GNOME's Files follows): a video, a PDF,
 * a font, a WebP or HEIC picture gets its picture from the system's own thumbnailers (/usr/share/thumbnailers: the
 * same programs GNOME's Files runs), and every thumbnail eufiles makes — those, and the pictures it reads itself — is
 * saved in ~/.cache/thumbnails, where GNOME's Files finds it too and eufiles finds it again at its next start instead of
 * decoding a twelve-megapixel photo once more. Until 2026-11-30 eufiles only read that cache: a video or PDF GNOME's
 * Files had never shown had no picture here, and nothing eufiles drew was kept.
 */
internal object SystemThumbs {
    /** The spec's sizes: "normal" is 128 pixels on the longer side, "large" 256. */
    fun sizeFor(px: Int) = if (px > 128) 256 else 128
    fun dirFor(size: Int) = if (size > 128) "large" else "normal"

    /** mime type → the thumbnailer's command line, its %u %i %o %s still to fill. Read once, the user's own first. */
    private val makers: Map<String, String> by lazy {
        val out = HashMap<String, String>()
        val dirs = listOf(File(System.getProperty("user.home"), ".local/share/thumbnailers"), File("/usr/local/share/thumbnailers"), File("/usr/share/thumbnailers"))
        for (d in dirs) for (f in d.listFiles { x -> x.name.endsWith(".thumbnailer") }.orEmpty().sortedBy { it.name }) {
            val lines = runCatching { f.readLines() }.getOrDefault(emptyList())
            fun key(k: String) = lines.firstOrNull { it.startsWith("$k=") }?.substringAfter('=')?.trim()
            val exec = key("Exec") ?: continue
            val tryExec = key("TryExec") ?: exec.substringBefore(' ')
            if (!onPath(tryExec)) continue
            key("MimeType").orEmpty().split(';').map { it.trim() }.filter { it.isNotEmpty() }.forEach { m -> out.putIfAbsent(m, exec) }
        }
        out
    }

    private fun onPath(cmd: String): Boolean = if (cmd.startsWith("/")) File(cmd).canExecute()
        else System.getenv("PATH").orEmpty().split(':').any { it.isNotBlank() && File(it, cmd).canExecute() }

    fun canMake(mime: String?): Boolean = mime != null && makers.containsKey(mime)

    /** The system's thumbnailer for [mime] run on [f]; its picture, or null (none for this kind, it failed, or took too long). */
    fun make(f: File, mime: String?, size: Int): BufferedImage? {
        val exec = makers[mime ?: return null] ?: return null
        val tmp = File.createTempFile("eufiles-thumb", ".png")
        try {
            val uri = f.toPath().toUri().toString()
            val argv = exec.split(Regex("\\s+")).filter { it.isNotEmpty() }.map { a ->
                a.replace("%%", "\u0000").replace("%u", uri).replace("%i", f.absolutePath).replace("%o", tmp.absolutePath)
                    .replace("%s", size.toString()).replace("\u0000", "%")
            }
            val p = ProcessBuilder(argv).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            if (!p.waitFor(20, TimeUnit.SECONDS)) { p.destroyForcibly(); return null }
            if (p.exitValue() != 0 || tmp.length() == 0L) return null
            return ImageIO.read(tmp)
        } catch (_: Exception) {
            return null
        } finally { tmp.delete() }
    }

    /** [img] made [size] pixels on its longer side (never larger than it was). */
    fun bounded(img: BufferedImage, size: Int): BufferedImage {
        val long = maxOf(img.width, img.height)
        if (long <= size) return img
        val w = maxOf(1, img.width * size / long); val h = maxOf(1, img.height * size / long)
        val out = BufferedImage(w, h, if (img.colorModel.hasAlpha()) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.drawImage(img, 0, 0, w, h, null)
        } finally { g.dispose() }
        return out
    }

    /**
     * [img] saved as [f]'s thumbnail in the shared cache [out], with the spec's Thumb::URI and Thumb::MTime (what tells
     * GNOME's Files it is still good), written whole or not at all, readable by the person only (the spec's 0600).
     */
    fun save(img: BufferedImage, f: File, out: File) {
        runCatching {
            out.parentFile.mkdirs()
            val writer = ImageIO.getImageWritersByFormatName("png").next()
            val param = writer.defaultWriteParam
            val meta = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(img), param)
            val text = IIOMetadataNode("tEXt")
            fun entry(k: String, v: String) = text.appendChild(IIOMetadataNode("tEXtEntry").apply { setAttribute("keyword", k); setAttribute("value", v) })
            entry("Thumb::URI", f.toPath().toUri().toString())
            entry("Thumb::MTime", (f.lastModified() / 1000).toString())
            entry("Thumb::Size", f.length().toString())
            entry("Software", "eufiles")
            val root = IIOMetadataNode("javax_imageio_png_1.0").apply { appendChild(text) }
            meta.mergeTree("javax_imageio_png_1.0", root)
            val tmp = File(out.parentFile, ".${out.name}.${ProcessHandle.current().pid()}.tmp")
            javax.imageio.stream.FileImageOutputStream(tmp).use { s -> writer.output = s; writer.write(null, IIOImage(img, null, meta), param) }
            writer.dispose()
            runCatching { java.nio.file.Files.setPosixFilePermissions(tmp.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")) }
            if (!tmp.renameTo(out)) tmp.delete()
        }
    }
}

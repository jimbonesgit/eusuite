package com.eumeter.euview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.eumeter.ui.files.FileKind
import com.eumeter.ui.files.FileKinds
import java.io.File
import java.security.MessageDigest

/**
 * SMALL PICTURES OF FILES for the start screen's recents: made once, when a
 * file is opened, and kept in euview's own files (so a recent still shows
 * its picture when the app that sent it no longer lets euview read it).
 * A picture: itself, small. A PDF: its first page (Android's PdfRenderer).
 * A video: a frame. Anything else: none (the tile shows its kind).
 */
object Thumbs {
    private const val EDGE = 320

    fun dir(ctx: Context): File = File(ctx.filesDir, "thumbs").apply { mkdirs() }

    fun fileFor(ctx: Context, uri: String): File = File(dir(ctx), sha1(uri) + ".jpg")

    /** Makes [uri]'s thumbnail (blocking); its path, or null when it has none. */
    fun make(ctx: Context, uri: Uri, name: String, mime: String?): String? {
        val bmp = runCatching {
            when (FileKinds.of(name, mime)) {
                FileKind.IMAGE -> picture(ctx, uri)
                FileKind.PDF -> pdfPage(ctx, uri)
                FileKind.VIDEO -> videoFrame(ctx, uri)
                else -> null
            }
        }.getOrNull() ?: return null
        val out = fileFor(ctx, uri.toString())
        return runCatching {
            out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            bmp.recycle()
            out.path
        }.getOrNull()
    }

    private fun picture(ctx: Context, uri: Uri): Bitmap? {
        val cr = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= EDGE) sample *= 2
        return cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    }

    private fun pdfPage(ctx: Context, uri: Uri): Bitmap? {
        // PdfRenderer needs a seekable file: most providers hand one out; a pipe is skipped (no copy just for a thumbnail)
        val fd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: return null
        return fd.use { pfd ->
            android.graphics.pdf.PdfRenderer(pfd).use { r ->
                if (r.pageCount == 0) return null
                r.openPage(0).use { p ->
                    val w = EDGE
                    val h = (w.toFloat() * p.height / p.width.coerceAtLeast(1)).toInt().coerceIn(1, EDGE * 2)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    p.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        }
    }

    private fun videoFrame(ctx: Context, uri: Uri): Bitmap? {
        val r = android.media.MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, uri)
            val f = r.frameAtTime ?: return null
            val scale = EDGE.toFloat() / maxOf(f.width, f.height)
            if (scale >= 1f) f else Bitmap.createScaledBitmap(f, (f.width * scale).toInt().coerceAtLeast(1), (f.height * scale).toInt().coerceAtLeast(1), true)
        } finally { runCatching { r.release() } }
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

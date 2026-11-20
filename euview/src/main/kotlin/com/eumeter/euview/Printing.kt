package com.eumeter.euview

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.RectF
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import com.eumeter.ui.files.FileKind
import com.eumeter.ui.files.FileKinds
import com.eumeter.ui.files.FileSource

/**
 * PRINT (the header's menu, beside Share): Android's own print dialog, which
 * also offers "Save as PDF" and whatever printers the phone knows. No
 * permission: the system's print service draws what euview writes into the
 * file descriptor it hands over.
 *
 *  - a PDF prints as it is (its own bytes, every page, the printer dialog picks the range);
 *  - a picture prints fitted to one page, upright (the camera's turn applied), centred.
 *
 * Other kinds have no Print: their look on paper would be euview's guess
 * (docs/EUVIEW.md "Proposals").
 */
object Printing {
    fun actionFor(activity: Activity, source: FileSource): (() -> Unit)? {
        val kind = FileKinds.of(source.name, source.mime)
        val svg = FileKinds.extensionOf(source.name) == "svg" || source.mime?.startsWith("image/svg") == true
        val adapter: () -> PrintDocumentAdapter = when {
            kind == FileKind.PDF -> { -> PdfAdapter(activity, source) }
            kind == FileKind.IMAGE && !svg -> { -> PictureAdapter(activity, source) }
            else -> return null
        }
        return {
            val pm = activity.getSystemService(Activity.PRINT_SERVICE) as? PrintManager
            runCatching { pm?.print(source.name, adapter(), null) }
        }
    }

    private fun jobName(source: FileSource) = source.name.ifBlank { "euview" }

    /** The PDF's own bytes, streamed to the print service. */
    private class PdfAdapter(private val ctx: Activity, private val source: FileSource) : PrintDocumentAdapter() {
        override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal, cb: LayoutResultCallback, extras: Bundle?) {
            if (cancel.isCanceled) { cb.onLayoutCancelled(); return }
            cb.onLayoutFinished(PrintDocumentInfo.Builder(jobName(source)).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), old != new)
        }

        override fun onWrite(pages: Array<out PageRange>, dest: ParcelFileDescriptor, cancel: CancellationSignal, cb: WriteResultCallback) {
            Thread {
                val ok = runCatching {
                    val input = when (source) {
                        is UriSource -> ctx.contentResolver.openInputStream(source.uri)
                        else -> source.read(Int.MAX_VALUE).inputStream()
                    } ?: error("unreadable")
                    input.use { i -> java.io.FileOutputStream(dest.fileDescriptor).use { o -> i.copyTo(o) } }
                }.isSuccess
                ctx.runOnUiThread {
                    when {
                        cancel.isCanceled -> cb.onWriteCancelled()
                        ok -> cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                        else -> cb.onWriteFailed("This PDF can't be read.")
                    }
                }
            }.start()
        }
    }

    /** One picture on one page, as big as fits inside the margins. */
    private class PictureAdapter(private val ctx: Activity, private val source: FileSource) : PrintDocumentAdapter() {
        private var attrs: PrintAttributes? = null

        override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal, cb: LayoutResultCallback, extras: Bundle?) {
            if (cancel.isCanceled) { cb.onLayoutCancelled(); return }
            attrs = new
            cb.onLayoutFinished(PrintDocumentInfo.Builder(jobName(source)).setContentType(PrintDocumentInfo.CONTENT_TYPE_PHOTO).setPageCount(1).build(), old != new)
        }

        override fun onWrite(pages: Array<out PageRange>, dest: ParcelFileDescriptor, cancel: CancellationSignal, cb: WriteResultCallback) {
            val a = attrs ?: run { cb.onWriteFailed("No page size."); return }
            Thread {
                val ok = runCatching {
                    val bmp = decode() ?: error("unreadable")
                    val doc = PrintedPdfDocument(ctx, a)
                    try {
                        val page = doc.startPage(0)
                        val box = page.info.contentRect.let { RectF(it) }
                        val scale = minOf(box.width() / bmp.width, box.height() / bmp.height)
                        val w = bmp.width * scale; val h = bmp.height * scale
                        val left = box.left + (box.width() - w) / 2; val top = box.top + (box.height() - h) / 2
                        page.canvas.drawBitmap(bmp, null, RectF(left, top, left + w, top + h), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                        doc.finishPage(page)
                        java.io.FileOutputStream(dest.fileDescriptor).use { doc.writeTo(it) }
                    } finally { doc.close(); bmp.recycle() }
                }.isSuccess
                ctx.runOnUiThread {
                    when {
                        cancel.isCanceled -> cb.onWriteCancelled()
                        ok -> cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                        else -> cb.onWriteFailed("This picture can't be read.")
                    }
                }
            }.start()
        }

        /** At most ~3000 px on its long side (plenty for a page), turned upright. */
        private fun decode(): Bitmap? {
            // a link is decoded from the file itself; a picture from inside an archive from its bytes
            val bytes: ByteArray? = if (source is UriSource) null else runCatching { source.read(256 * 1024 * 1024) }.getOrNull()
            val limit = 3000
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                val src = if (source is UriSource) ImageDecoder.createSource(ctx.contentResolver, source.uri)
                    else ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes ?: return null))
                return runCatching {
                    ImageDecoder.decodeBitmap(src) { d, info, _ ->
                        val long = maxOf(info.size.width, info.size.height)
                        if (long > limit) d.setTargetSampleSize((long + limit - 1) / limit)
                        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                }.getOrNull()
            }
            val data = bytes ?: runCatching { source.read(256 * 1024 * 1024) }.getOrNull() ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > limit) sample *= 2
            return BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
}

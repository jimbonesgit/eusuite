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
 *  - a picture prints fitted to one page, upright (the camera's turn applied), centred;
 *  - an office file prints the page on screen (a document whole; of a workbook or deck, the
 *    sheet or slide shown) as the office engine lays it out, in its light colours, through
 *    WebView's own print adapter ([OfficePrint]) — the file as last saved, not unsaved typing;
 *  - a text, code, data or note file prints its words as they are, lines wrapped (as saved).
 *
 * The office and text pages are laid out by a WebView and its printing: their look on paper is
 * that layout's, not the program that made the file.
 */
object Printing {
    /** Text longer than this is not offered for printing (a log of many megabytes is not for paper). */
    private const val TEXT_LIMIT = 4 * 1024 * 1024

    fun actionFor(activity: Activity, source: FileSource): (() -> Unit)? {
        val kind = FileKinds.of(source.name, source.mime)
        val svg = FileKinds.extensionOf(source.name) == "svg" || source.mime?.startsWith("image/svg") == true
        if (Office.isOffice(source) && Office.available) return { OfficePrint.print(activity, source) }
        if (kind in TEXT_KINDS && (source.size ?: 0) <= TEXT_LIMIT) return { printText(activity, source, monospace = kind != FileKind.TEXT && kind != FileKind.MARKDOWN) }
        val adapter: () -> PrintDocumentAdapter = when {
            kind == FileKind.PDF -> { -> PdfAdapter(activity, source) }
            kind == FileKind.IMAGE && !svg -> { -> PictureAdapter(activity, source) }
            else -> return null
        }
        return {
            val pm = activity.getSystemService(Activity.PRINT_SERVICE) as? PrintManager
            // never silent: a phone with no print service says so, as the other kinds' Print does
            if (pm == null || runCatching { pm.print(source.name, adapter(), null) }.isFailure) toast(activity, "Printing isn't available on this phone.")
        }
    }

    private fun jobName(source: FileSource) = source.name.ifBlank { "euview" }

    private val TEXT_KINDS = setOf(FileKind.TEXT, FileKind.CODE, FileKind.JSON, FileKind.MARKDOWN, FileKind.TABLE)

    /** The words of a text file, wrapped to the paper, read off the main thread. */
    private fun printText(activity: Activity, source: FileSource, monospace: Boolean) {
        Thread {
            val bytes = runCatching { source.read(TEXT_LIMIT + 1) }.getOrNull()
            activity.runOnUiThread {
                when {
                    bytes == null -> toast(activity, "This file can't be read.")
                    bytes.size > TEXT_LIMIT -> toast(activity, "This file is too long to print.")
                    else -> {
                        val html = textPage(String(bytes, Charsets.UTF_8), monospace)
                        printPage(activity, jobName(source)) { loaded ->
                            android.webkit.WebView(activity).apply {
                                settings.javaScriptEnabled = false
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.blockNetworkLoads = true
                                webViewClient = object : android.webkit.WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: android.webkit.WebView, request: android.webkit.WebResourceRequest) = true
                                    override fun onPageFinished(view: android.webkit.WebView, url: String?) { loaded(view) }
                                }
                                loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
                            }
                        }
                    }
                }
            }
        }.start()
    }

    /** A text as a page to print: escaped, its lines kept and wrapped, black on white. */
    internal fun textPage(text: String, monospace: Boolean): String {
        val esc = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val font = if (monospace) "monospace" else "sans-serif"
        return "<!doctype html><html><head><meta charset=\"utf-8\"><style>" +
            "html,body{margin:0;background:#fff;color:#000}" +
            "pre{margin:0;white-space:pre-wrap;overflow-wrap:anywhere;font-family:$font;font-size:10pt;line-height:1.35}" +
            "</style></head><body><pre>$esc</pre></body></html>"
    }

    /** These are only ever held while a print is being made: a WebView laid out off screen must not be collected mid-way. */
    private val held = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<android.webkit.WebView, Boolean>())

    /**
     * Prints a page laid out by a WebView off screen: [make] builds it and calls `loaded` when its page
     * has loaded; the system's print dialog then takes WebView's own print adapter. The WebView is
     * destroyed and [onDone] told when the print is finished or abandoned.
     */
    fun printPage(activity: Activity, name: String, onDone: () -> Unit = {}, make: (loaded: (android.webkit.WebView) -> Unit) -> android.webkit.WebView) {
        var started = false
        var made: android.webkit.WebView? = null
        val finish = { wv: android.webkit.WebView ->
            held.remove(wv)
            runCatching { wv.destroy() }
            onDone()
        }
        made = make { wv ->
            if (started) return@make
            started = true
            val pm = activity.getSystemService(Activity.PRINT_SERVICE) as? PrintManager
            val inner = wv.createPrintDocumentAdapter(name)
            val outer = object : PrintDocumentAdapter() {
                override fun onStart() = inner.onStart()
                override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal, cb: LayoutResultCallback, extras: Bundle?) =
                    inner.onLayout(old, new, cancel, cb, extras)
                override fun onWrite(pages: Array<out PageRange>, dest: ParcelFileDescriptor, cancel: CancellationSignal, cb: WriteResultCallback) =
                    inner.onWrite(pages, dest, cancel, cb)
                override fun onFinish() { inner.onFinish(); finish(wv) }
            }
            if (pm == null || runCatching { pm.print(name, outer, null) }.isFailure) { finish(wv); toast(activity, "Printing isn't available on this phone.") }
        }
        made?.let { held.add(it) }
    }

    fun toast(activity: Activity, text: String) = euviewSay(activity, text) // the family chip (docs/FAMILY_UI.md §14)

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

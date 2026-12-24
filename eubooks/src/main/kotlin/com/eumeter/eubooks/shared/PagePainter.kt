package com.eumeter.eubooks

import androidx.compose.ui.graphics.ImageBitmap
import java.io.File

// In a file of its own: PdfDesk.kt and PdfPhone.kt implement it, and eureferences compiles those two as they stand
// (its build files take this file with them), without the rest of eubooks' reader.

/** What draws a PDF's pages on this platform: PDFBox's renderer on the computer, Android's own PdfRenderer on the phone. A [PdfSource] is one too. */
interface PagePainter {
    /** The part (x, y, w, h in points, from the top left of page [i] as it is shown) drawn [pxW] by [pxH] pixels. Null when it can't be drawn. */
    fun paint(i: Int, x: Float, y: Float, w: Float, h: Float, pxW: Int, pxH: Int): ImageBitmap?
    /** Where drawn pages may be kept between openings: the app's cache, never the library that is carried between devices. Null: nothing is kept. */
    val cacheDir: File? get() = null
    /** A drawn page as a PNG, to keep in [cacheDir]; null when it can't be written. */
    fun encode(image: ImageBitmap): ByteArray? = null
    /** A picture kept by [encode], read again; null when it can't be. */
    fun decode(bytes: ByteArray): ImageBitmap? = null
    /**
     * A picture that will not be shown again is given back. On the computer a picture's dots live outside Java's own
     * memory and would otherwise wait for Java to tidy, which it has no reason to do while its own memory is nearly
     * empty: paging through a long book took gigabytes. The phone counts its pictures itself and needs nothing here.
     */
    fun release(image: ImageBitmap) {}
}

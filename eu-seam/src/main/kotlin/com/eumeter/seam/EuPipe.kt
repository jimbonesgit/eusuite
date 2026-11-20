package com.eumeter.seam

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.eumeter.common.EuApps
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * A FILE STREAMED BETWEEN TWO FAMILY APPS through a door's `openFile`, the way
 * [EuBackup] streams a backup to eulock — through a reliable pipe, never a
 * Bundle (a Bundle tops out near a megabyte; a ring sound can be several).
 *
 * The answering app's [EuOffers.openFile] hands back [sink] (the caller
 * writes, this app reads on a thread of its own) or a plain read-only
 * descriptor of its file. The asking app uses [write] / [read]. A sink that
 * fails closes the pipe WITH the error, so the writer learns it did not take.
 */
object EuPipe {

    fun uri(app: EuApps.App, path: String, query: Map<String, String> = emptyMap()): Uri =
        Uri.parse("content://${EuSeam.authority(app)}/$path").buildUpon().apply {
            query.forEach { (k, v) -> appendQueryParameter(k, v) }
        }.build()

    // ---- the answering side ---------------------------------------------------------

    /** The write end for a caller: [consume] reads what it writes, to its end, on a thread named [thread]. */
    fun sink(thread: String, consume: (InputStream) -> Unit): ParcelFileDescriptor {
        val (r, w) = ParcelFileDescriptor.createReliablePipe()
        Thread({
            val input = CheckedInput(r)
            try {
                consume(input)
                input.close()
            } catch (e: Throwable) {
                runCatching { r.closeWithError(e.message ?: e.javaClass.simpleName) }
            }
        }, thread).start()
        return w
    }

    // ---- the asking side ------------------------------------------------------------

    /** Writes into [app]'s door at [path]; throws when the app is absent or refuses. Blocking. */
    fun write(ctx: Context, app: EuApps.App, path: String, query: Map<String, String> = emptyMap(), write: (OutputStream) -> Unit) {
        val pfd = ctx.contentResolver.openFileDescriptor(uri(app, path, query), "w") ?: throw IOException("${app.name} doesn't take it")
        val out = FileOutputStream(pfd.fileDescriptor)
        try { write(out); out.flush() } catch (e: Exception) { runCatching { pfd.closeWithError(e.message ?: "failed") }; throw e }
        pfd.close()
    }

    /** Reads [app]'s file at [path] (read it to its end, then close); null when absent. Blocking. */
    fun read(ctx: Context, app: EuApps.App, path: String): InputStream? = runCatching {
        ctx.contentResolver.openFileDescriptor(uri(app, path), "r")?.let { ParcelFileDescriptor.AutoCloseInputStream(it) }
    }.getOrNull()

    /** A pipe's read end that, at its end, checks the other side closed it cleanly. */
    private class CheckedInput(private val pfd: ParcelFileDescriptor) : InputStream() {
        private val input = FileInputStream(pfd.fileDescriptor)
        private fun check(n: Int): Int { if (n < 0) pfd.checkError(); return n }
        override fun read(): Int = check(input.read())
        override fun read(b: ByteArray, off: Int, len: Int): Int = check(input.read(b, off, len))
        override fun close() { runCatching { input.close() }; runCatching { pfd.close() } }
    }
}

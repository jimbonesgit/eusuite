package com.eumeter.app.family

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.eumeter.app.ui.widgets.WidgetsEntryPoint
import com.eumeter.common.SafeFile
import com.eumeter.common.TarOut
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream

/**
 * EUMETER'S BACKUP FOR EULOCK on the phone (docs/EULOCK_PROTECT.md): the
 * record folder exactly as it stands — data.json, journals, rooms, cabinets,
 * phone-use and the other sealed use files, standing notes, audio — as a tar
 * stream, file by file through a small buffer. Nothing is read whole: the
 * record is the folder the person chose, and that folder is what a restore
 * gives back (into a NEW folder, which eumeter then opens like any record).
 *
 * Walked with DocumentsContract queries (one per folder, never a query per
 * file name — the lesson of BackupUseCase's O(n²) listings), in name order,
 * so an unchanged record gives the same bytes and eulock stores nothing new.
 * Each file's size is taken from the file as opened (statSize): data.json
 * replaced meanwhile is read whole as it was; a journal appended meanwhile
 * is cut at a line it already had.
 *
 * Left out: `eusuite/` (never in the local record, and not eumeter's), the
 * family's in-flight temp files, and sync tools' own folders (dot-names).
 */
object RecordBackup {

    fun tree(ctx: Context): Uri? {
        val settings = EntryPointAccessors.fromApplication(ctx.applicationContext, WidgetsEntryPoint::class.java).settings()
        val t = runBlocking { settings.storageFolderUri.first() } ?: return null
        return runCatching { Uri.parse(t) }.getOrNull()
    }

    fun write(ctx: Context, out: OutputStream) {
        val tree = tree(ctx) ?: throw IOException("eumeter has no folder chosen yet")
        val tar = TarOut(out)
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        walk(ctx, tree, rootId, "", tar)
        tar.finish()
    }

    private class Doc(val id: String, val name: String, val dir: Boolean, val mtime: Long)

    private fun walk(ctx: Context, tree: Uri, docId: String, rel: String, tar: TarOut) {
        val kids = ArrayList<Doc>()
        val q = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        ctx.contentResolver.query(q, arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        ), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                kids += Doc(c.getString(0), name, c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR, if (c.isNull(3)) 0 else c.getLong(3))
            }
        } ?: throw IOException("eumeter's folder can't be read")
        for (k in kids.sortedBy { it.name }) {
            if (k.name.startsWith(".") || SafeFile.isTemp(k.name)) continue
            val path = if (rel.isEmpty()) k.name else "$rel/${k.name}"
            if (path == "eusuite") continue
            if (!com.eumeter.common.EuTar.safePath(path)) continue
            if (k.dir) { walk(ctx, tree, k.id, path, tar); continue }
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, k.id)
            val pfd = runCatching { ctx.contentResolver.openFileDescriptor(uri, "r") }.getOrNull() ?: continue
            pfd.use { fd ->
                val size = fd.statSize
                FileInputStream(fd.fileDescriptor).use { input ->
                    if (size >= 0) tar.entry(path, size, k.mtime, input)
                    else {
                        // a provider without sizes: through a temp file, so the size is known
                        val tmp = java.io.File.createTempFile("eu-bk", null, ctx.cacheDir)
                        try { tmp.outputStream().use { input.copyTo(it) }; tar.file(path, tmp) } finally { tmp.delete() }
                    }
                }
            }
        }
    }
}

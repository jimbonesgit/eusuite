package com.eumeter.app.data.files

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.eumeter.ui.files.core.RecordAccess

/**
 * The eumeter folder, READ through the storage-folder grant eumeter already
 * has — for eufiles' folder lists (`eufiles/inventory/…`), which a cabinet's
 * folder link shows. Reads only; eumeter never touches the files themselves.
 */
class SafRecordAccess(private val ctx: Context, private val tree: Uri) : RecordAccess {
    private val cr = ctx.contentResolver
    private val root: String by lazy { DocumentsContract.getTreeDocumentId(tree) }

    private fun children(docId: String): List<Pair<String, RecordAccess.Child>> {
        val out = ArrayList<Pair<String, RecordAccess.Child>>()
        cr.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId),
            arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED),
            null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue; val name = c.getString(1) ?: continue
                out += id to RecordAccess.Child(name, c.getString(2) == Document.MIME_TYPE_DIR,
                    if (c.isNull(3)) 0 else c.getLong(3), if (c.isNull(4)) 0 else c.getLong(4))
            }
        }
        return out
    }

    private fun find(rel: String): String? {
        if (rel.isEmpty()) return root
        var id = root
        for (seg in rel.split('/')) id = runCatching { children(id) }.getOrDefault(emptyList()).firstOrNull { it.second.name == seg }?.first ?: return null
        return id
    }

    override fun open(rel: String) = find(rel)?.let { runCatching { cr.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, it)) }.getOrNull() }
    override fun list(rel: String) = find(rel)?.let { id -> runCatching { children(id).map { it.second } }.getOrNull() }
}

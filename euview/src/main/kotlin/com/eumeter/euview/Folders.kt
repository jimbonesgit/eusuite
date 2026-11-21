package com.eumeter.euview

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document

/**
 * A FOLDER THE PERSON ADDED (the system's folder picker: a tree link euview
 * holds a lasting grant for — no storage permission). Read through
 * DocumentsContract only: listing a folder, finding a child by name,
 * following a path. Every call is blocking; callers run it off the main
 * thread.
 */
data class DocEntry(
    val uri: Uri,
    val docId: String,
    val name: String,
    val mime: String,
    val size: Long?,
    val modified: Long?,
) {
    val isDir: Boolean get() = mime == Document.MIME_TYPE_DIR
}

object Tree {
    fun rootId(tree: Uri): String = DocumentsContract.getTreeDocumentId(tree)

    fun docUri(tree: Uri, docId: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, docId)

    /** The folder [docId]'s entries (unsorted), or empty when it can't be read (grant gone, folder moved). */
    fun children(ctx: Context, tree: Uri, docId: String): List<DocEntry> = list(ctx, tree, docId).orEmpty()

    /** The folder [docId]'s entries (unsorted); null when it can't be read at all (grant gone, folder moved or deleted). */
    fun list(ctx: Context, tree: Uri, docId: String): List<DocEntry>? = runCatching {
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val cols = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
        ctx.contentResolver.query(kids, cols, null, null, null)?.use { c ->
            val out = ArrayList<DocEntry>(c.count)
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                out += DocEntry(
                    uri = docUri(tree, id), docId = id,
                    name = c.getString(1) ?: id.substringAfterLast('/'),
                    mime = c.getString(2) ?: "application/octet-stream",
                    size = if (c.isNull(3)) null else c.getLong(3),
                    modified = if (c.isNull(4)) null else c.getLong(4),
                )
            }
            out
        }
    }.getOrNull()

    /** The entry called [name] in folder [docId] (exact first, then ignoring case). */
    fun child(ctx: Context, tree: Uri, docId: String, name: String): DocEntry? {
        val all = children(ctx, tree, docId)
        return all.firstOrNull { it.name == name } ?: all.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }

    /** Follows [path] (folder names, then a file name) down from the tree's top. */
    fun resolve(ctx: Context, tree: Uri, path: List<String>): DocEntry? {
        var id = rootId(tree)
        var found: DocEntry? = null
        for (part in path.filter { it.isNotEmpty() && it != "." }) {
            found = child(ctx, tree, id, part) ?: return null
            id = found.docId
        }
        return found
    }

    /** The folder's own name, for its row on the start screen. */
    fun name(ctx: Context, tree: Uri): String = runCatching {
        ctx.contentResolver.query(docUri(tree, rootId(tree)), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: tree.lastPathSegment?.substringAfterLast(':')?.ifEmpty { null } ?: "Folder"
}

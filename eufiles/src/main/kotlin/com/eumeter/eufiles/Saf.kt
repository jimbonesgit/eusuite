package com.eumeter.eufiles

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.eumeter.ui.files.core.IgnoredNames
import com.eumeter.ui.files.core.InvEntry
import java.io.File

/**
 * The system folder picker's documents, used directly through
 * DocumentsContract queries (DocumentFile re-queries per call and is far too
 * slow for walking a large folder). Every operation stays inside a tree the
 * user granted.
 *
 * A PLAIN FOLDER TOO (2026-11-17): a tree written `file:///a/b` is a folder
 * reached by path (All-files access), its document ids the absolute paths.
 * The eumeter folder connected that way goes through the same calls as one
 * granted by the picker, so nothing above this class knows the difference.
 */
class Saf(private val cr: ContentResolver) {

    class Child(val docId: String, val name: String, val mime: String, val size: Long, val modified: Long) {
        val isDir: Boolean get() = mime == Document.MIME_TYPE_DIR
    }

    fun rootDocId(tree: Uri): String = if (isPath(tree)) File(tree.path!!).absolutePath else DocumentsContract.getTreeDocumentId(tree)
    fun docUri(tree: Uri, docId: String): Uri = if (isPath(tree)) Uri.fromFile(File(docId)) else DocumentsContract.buildDocumentUriUsingTree(tree, docId)

    private fun makeDir(tree: Uri, parentId: String, name: String): String =
        if (isPath(tree)) File(parentId, name).also { if (!it.isDirectory && !it.mkdirs()) error("can't make folder $name") }.absolutePath
        else DocumentsContract.getDocumentId(
            DocumentsContract.createDocument(cr, docUri(tree, parentId), Document.MIME_TYPE_DIR, name) ?: error("can't make folder $name"))

    /** A new, empty file [name] in [parentId] (never over an existing one: callers pick a free name first). */
    private fun makeFile(tree: Uri, parentId: String, mime: String, name: String): Uri =
        if (isPath(tree)) File(parentId, name).let { f -> if (!f.exists() && !f.createNewFile()) error("can't create $name"); Uri.fromFile(f) }
        else DocumentsContract.createDocument(cr, docUri(tree, parentId), mime.ifBlank { "application/octet-stream" }, name) ?: error("can't create $name")

    /**
     * What is in a folder, FOR A COPY: a folder that cannot be read throws. [children] answers "nothing" then, and a
     * move that copied "nothing" out of a folder it could not read went on to remove the original.
     */
    fun childrenToCopy(tree: Uri, docId: String): List<Child> = children(tree, docId, strict = true)

    fun children(tree: Uri, docId: String, strict: Boolean = false): List<Child> {
        if (isPath(tree)) return (File(docId).listFiles() ?: if (strict) error("can't read the folder ${File(docId).name}") else emptyArray()).map { f ->
            Child(f.absolutePath, f.name, if (f.isDirectory) Document.MIME_TYPE_DIR else mimeOf(f.name), if (f.isDirectory) 0L else f.length(), f.lastModified())
        }
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val cols = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
        val out = ArrayList<Child>()
        val cursor = cr.query(uri, cols, null, null, null)
        if (cursor == null && strict) error("can't read the folder")
        cursor?.use { c ->
            while (c.moveToNext()) {
                out += Child(
                    c.getString(0) ?: continue, c.getString(1) ?: continue, c.getString(2) ?: "application/octet-stream",
                    if (c.isNull(3)) 0L else c.getLong(3), if (c.isNull(4)) 0L else c.getLong(4),
                )
            }
        }
        return out
    }

    /** The display name of the tree's top folder ("Work"), for a new link's default name. */
    fun topName(tree: Uri): String = if (isPath(tree)) File(tree.path!!).name.ifEmpty { "Folder" } else runCatching {
        cr.query(docUri(tree, rootDocId(tree)), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: "Folder"

    /** A folder's whole tree as inventory entries, plus each path's document id (for operations). */
    class Walk(val entries: List<InvEntry>, val docIds: Map<String, String>)

    fun walk(tree: Uri, showHidden: Boolean = false, onProgress: (Int) -> Unit = {}): Walk =
        walkFrom(tree, rootDocId(tree), showHidden, onProgress)

    /** As [walk], from any folder inside the tree; paths are relative to it. */
    fun walkFrom(tree: Uri, root: String, showHidden: Boolean = false, onProgress: (Int) -> Unit = {}): Walk {
        val entries = ArrayList<InvEntry>()
        val ids = HashMap<String, String>()
        ids[""] = root
        val queue = ArrayDeque<Pair<String, String>>().apply { add("" to root) }
        while (queue.isNotEmpty()) {
            val (path, id) = queue.removeFirst()
            for (ch in runCatching { children(tree, id) }.getOrDefault(emptyList())) {
                if (IgnoredNames.ignored(ch.name)) continue
                if (!showHidden && IgnoredNames.hidden(ch.name, atTop = path.isEmpty())) continue
                val p = if (path.isEmpty()) ch.name else "$path/${ch.name}"
                ids[p] = ch.docId
                entries += InvEntry(p, ch.isDir, if (ch.isDir) 0 else ch.size, ch.modified, if (ch.isDir) null else ch.mime)
                if (ch.isDir) queue.add(p to ch.docId)
                if (entries.size % 250 == 0) onProgress(entries.size)
            }
        }
        return Walk(entries, ids)
    }

    /** The document id at [path] under [root] (segments looked up one by one), or null. */
    fun find(tree: Uri, root: String, path: String): String? {
        if (path.isEmpty()) return root
        var id = root
        for (seg in path.split('/')) id = children(tree, id).firstOrNull { it.name == seg }?.docId ?: return null
        return id
    }

    /** The child folder [name] of [parentId], created when missing. */
    fun ensureDir(tree: Uri, parentId: String, name: String): String =
        children(tree, parentId).firstOrNull { it.isDir && it.name == name }?.docId ?: makeDir(tree, parentId, name)

    fun readText(uri: Uri): String? = runCatching { cr.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()

    /** Writes [text] as [name] in [dirId], replacing a file of that name. */
    fun writeText(tree: Uri, dirId: String, name: String, text: String) {
        val existing = children(tree, dirId).firstOrNull { !it.isDir && it.name == name }
        val target = existing?.let { docUri(tree, it.docId) } ?: makeFile(tree, dirId, "application/octet-stream", name)
        cr.openOutputStream(target, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } ?: error("can't write $name")
    }

    fun delete(uri: Uri): Boolean = runCatching {
        if (uri.scheme == "file") { com.eumeter.ui.files.core.FileWalk.deleteTree(File(uri.path!!)); true } else DocumentsContract.deleteDocument(cr, uri)
    }.getOrDefault(false)

    fun rename(uri: Uri, newName: String): Uri? = runCatching {
        if (uri.scheme == "file") {
            val from = File(uri.path!!); val to = File(from.parentFile, newName)
            if (to.exists() || !from.renameTo(to)) null else Uri.fromFile(to)
        } else DocumentsContract.renameDocument(cr, uri, newName)
    }.getOrNull()

    /** A name not yet taken in [dirId]: "a.txt", then "a (2).txt", "a (3).txt"… */
    fun freeName(tree: Uri, dirId: String, name: String): String {
        val taken = children(tree, dirId).mapTo(HashSet()) { it.name.lowercase() }
        if (name.lowercase() !in taken) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        val base = name.substring(0, dot); val ext = name.substring(dot)
        var n = 2
        while ("$base ($n)$ext".lowercase() in taken) n++
        return "$base ($n)$ext"
    }

    /**
     * Copies a file or a whole folder from one granted tree into a folder of
     * another (or the same). Returns the number of files copied. A file is
     * checked by size after copying; a short copy is removed and reported.
     */
    fun copyInto(srcTree: Uri, srcId: String, srcIsDir: Boolean, srcName: String, srcMime: String,
                 dstTree: Uri, dstDirId: String, onFile: (String) -> Unit = {}): Int {
        val name = freeName(dstTree, dstDirId, srcName)
        if (srcIsDir) {
            val newDir = makeDir(dstTree, dstDirId, name)
            var n = 0
            // everything is copied, the names a listing leaves out too: a move is this copy and then the original
            // removed, and what the copy left out went with it
            for (ch in childrenToCopy(srcTree, srcId)) {
                n += copyInto(srcTree, ch.docId, ch.isDir, ch.name, ch.mime, dstTree, newDir, onFile)
            }
            return n
        }
        onFile(srcName)
        val out = makeFile(dstTree, dstDirId, srcMime, name)
        var written = 0L
        cr.openInputStream(docUri(srcTree, srcId))?.use { input ->
            cr.openOutputStream(out, "w")?.use { o -> written = input.copyTo(o) } ?: error("can't write $name")
        } ?: error("can't read $srcName")
        val expected = if (isPath(srcTree)) File(srcId).length() else runCatching {
            cr.query(docUri(srcTree, srcId), arrayOf(Document.COLUMN_SIZE), null, null, null)?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L }
        }.getOrNull() ?: -1L
        if (expected >= 0 && written != expected) { delete(out); error("$srcName copied short ($written of $expected bytes)") }
        return 1
    }

    /** Writes [input] as a new file [name] in [dstDirId]; checks the length when [expected] ≥ 0. */
    fun copyStream(dstTree: Uri, dstDirId: String, name: String, mime: String, input: java.io.InputStream, expected: Long) {
        val out = makeFile(dstTree, dstDirId, mime, name)
        val written = cr.openOutputStream(out, "w")?.use { o -> input.copyTo(o) } ?: error("can't write $name")
        if (expected >= 0 && written != expected) { delete(out); error("$name copied short ($written of $expected bytes)") }
    }

    /**
     * Moves within one provider when it can (instant, no copy); otherwise
     * copy, verify, then delete the original. Returns how it was done.
     */
    fun move(srcTree: Uri, srcId: String, srcParentId: String, srcIsDir: Boolean, srcName: String, srcMime: String,
             dstTree: Uri, dstDirId: String): String {
        if (isPath(srcTree) && isPath(dstTree)) {
            val to = File(dstDirId, freeName(dstTree, dstDirId, srcName))
            if (File(srcId).renameTo(to)) return "moved"
        } else if (!isPath(srcTree) && srcTree.authority == dstTree.authority) {
            val moved = runCatching {
                DocumentsContract.moveDocument(cr, docUri(srcTree, srcId), docUri(srcTree, srcParentId), docUri(dstTree, dstDirId))
            }.getOrNull()
            if (moved != null) return "moved"
        }
        copyInto(srcTree, srcId, srcIsDir, srcName, srcMime, dstTree, dstDirId)
        if (!delete(docUri(srcTree, srcId))) error("copied, but couldn't remove the original")
        return "copied and removed"
    }

    companion object {
        /** A folder reached by plain path (All-files access) rather than a picker grant. */
        fun isPath(tree: Uri): Boolean = tree.scheme == "file"
        /** [path] as a tree this class understands. */
        fun pathTree(path: String): Uri = Uri.fromFile(File(path))
        private fun mimeOf(name: String): String =
            android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
    }
}

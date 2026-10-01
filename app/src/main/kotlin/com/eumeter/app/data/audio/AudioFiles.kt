package com.eumeter.app.data.audio

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File

/**
 * Where a NEW audio file of the record is born. One answer, shared by
 * the recorder and the voice-note importer: the backup exports a row as
 * `audio/<its file's name>`, so a file that lands anywhere else is a row
 * that syncs as a file which is not there.
 *
 * With a storage folder set, that is `<storage folder>/audio/` through
 * SAF; without one, the app's own external files directory, from where
 * the backup copies it into the folder once there is one.
 */
object AudioFiles {

    /** Readable, name-sortable, local time — dates in NAMES are
     *  trustworthy where file mtimes (updates/copies/dedups) are not. */
    fun baseName(timestamp: Long): String =
        java.text.SimpleDateFormat("yyyy-MM-dd_HHmmss", java.util.Locale.ROOT)
            .format(java.util.Date(timestamp))

    /**
     * A place for a new file. [path] is what the audio row stores. [uri]
     * is set for a SAF document, which already exists and is empty; when
     * it is null [path] is a plain file that the writer creates.
     */
    class Created(val path: String, val uri: Uri?)

    /** Null when a storage folder is set but its audio folder cannot be
     *  reached — never a quiet fallback to somewhere the backup won't look. */
    fun create(context: Context, storageFolderUri: String?, fileName: String, mime: String): Created? {
        val folderUri = storageFolderUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (folderUri != null) {
            val docUri = audioDir(context, folderUri)?.createFile(mime, fileName)?.uri ?: return null
            return Created(docUri.toString(), docUri)
        }
        return Created(File(context.getExternalFilesDir(null), fileName).absolutePath, null)
    }

    /** File names already taken where [create] would put a new one, lowercased. */
    fun takenNames(context: Context, storageFolderUri: String?): Set<String> {
        val folderUri = storageFolderUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val names = if (folderUri != null) {
            DocumentFile.fromTreeUri(context, folderUri)?.findFile("audio")?.listFiles()?.mapNotNull { it.name }
        } else {
            context.getExternalFilesDir(null)?.list()?.toList()
        }
        return names.orEmpty().mapTo(HashSet()) { it.lowercase() }
    }

    /** SAF documents need DocumentsContract; plain File paths delete directly. */
    fun delete(context: Context, path: String) {
        if (path.startsWith("content://")) {
            runCatching {
                android.provider.DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(path))
            }
        } else {
            File(path).takeIf { it.exists() }?.delete()
        }
    }

    private fun audioDir(context: Context, folderUri: Uri): DocumentFile? {
        val root = DocumentFile.fromTreeUri(context, folderUri)
        return root?.findFile("audio") ?: root?.createDirectory("audio")
    }
}

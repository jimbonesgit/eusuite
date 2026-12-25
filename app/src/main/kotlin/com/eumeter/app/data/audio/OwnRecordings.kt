package com.eumeter.app.data.audio

import java.io.File

/**
 * WHICH PATHS IN AN AUDIO ROW ARE RECORDINGS OF THIS PHONE (2026-12-25, docs/EUSYNC_SPEC.md §17). A row's `filePath` is a
 * place on the phone that made it. A row can also have come from outside, with the record's storage, and whoever can
 * write that storage chooses the words in it (`legacyFilePath`, or an `audioFile` that is no `audio/<name>`). The backup
 * copied whatever file stood at that path into the record folder, from where it was carried away: any file of eumeter's
 * private storage; and a document's address in such a row was copied and then DELETED as "moved into the room".
 *
 * So a path is believed, wherever a file is read, renamed or moved by it, only when it is a place eumeter itself has
 * ever put a recording (every version, by the git history):
 *  - a file standing directly in the app's external files folder (`getExternalFilesDir(null)`; since v0.2), and
 *  - a document in a folder called `audio` of a chosen storage folder (since v0.6.1), a room's included.
 * A path that is refused copies nothing and moves nothing, and the row keeps it as it came.
 */
object OwnRecordings {
    /** The file [path] names, when it stands directly in one of [homes] by its real path; else null. */
    fun file(homes: List<File>, path: String): File? {
        if (path.isBlank() || path.startsWith("content://")) return null
        return runCatching {
            val real = File(path).canonicalFile
            File(path).takeIf { homes.any { h -> real.parentFile == h.canonicalFile } }
        }.getOrNull()
    }

    /**
     * May the document [uri] be moved or renamed as a recording? [granted]: the providers (authorities) a storage folder was
     * chosen from on this phone. Where a document's id is a path (the phone's own storage), it stands in `audio/`; a cloud
     * provider's ids say nothing, and there only its own folders are open to eumeter at all.
     */
    fun document(uri: String, granted: Set<String>): Boolean {
        if (!uri.startsWith("content://")) return false
        val authority = authority(uri); val id = id(uri) ?: return false
        if (authority !in granted) return false
        if ('/' !in id) return authority != LOCAL
        val parts = id.split('/')
        return parts.none { it == ".." || it == "." || it.isEmpty() } && AUDIO.matches(parts[parts.size - 2].substringAfterLast(':'))
    }

    private fun authority(uri: String) = uri.removePrefix("content://").substringBefore('/')
    /** The document's id: what stands after `/document/` and is the end of its address, whichever tree it is reached through. */
    private fun id(uri: String): String? = uri.substringBefore('?').substringBefore('#').substringAfter("/document/", "").takeIf { it.isNotEmpty() && '/' !in it }
        ?.let { runCatching { java.net.URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrNull() }

    /** The rows ([rows]: id and path) that have their place first: of several naming one place, the one that was here before the others. */
    fun owners(rows: List<Pair<Long, String>>): Set<Long> = rows.groupBy { (_, p) ->
        if (p.startsWith("content://")) authority(p) + "\n" + (id(p) ?: p) else runCatching { File(p).canonicalPath }.getOrDefault(p)
    }.values.mapTo(HashSet()) { l -> l.minOf { it.first } }

    private const val LOCAL = "com.android.externalstorage.documents"
    /** `audio`, and what a provider calls a second one it was asked to make. */
    private val AUDIO = Regex("audio( \\(\\d+\\))?", RegexOption.IGNORE_CASE)

    /** Every volume's own folder for this app (the first is `getExternalFilesDir(null)`). */
    fun homes(context: android.content.Context): List<File> =
        (context.getExternalFilesDirs(null).orEmpty().toList() + context.getExternalFilesDir(null)).filterNotNull().distinct()

    /** The providers a folder is open to eumeter from. */
    fun granted(context: android.content.Context): Set<String> =
        runCatching { context.contentResolver.persistedUriPermissions.mapNotNullTo(HashSet()) { it.uri.authority } }.getOrDefault(emptySet())
}

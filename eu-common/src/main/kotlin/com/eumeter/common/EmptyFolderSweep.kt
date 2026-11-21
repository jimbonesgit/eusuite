package com.eumeter.common

/**
 * REMOVES EMPTY FOLDERS, AND ONLY EMPTY ONES (the retiring of the old
 * `cabinets/` root, 2026-11-20; moved to eu-common with [SafeRetire],
 * 2026-11-21, so every remover in the family uses the one rule).
 *
 * On the phone the folders are SAF documents, and two facts make a naive
 * sweep dangerous: `DocumentFile.listFiles()` swallows a failed query and
 * returns an EMPTY array, and deleting a directory document deletes it WITH
 * everything in it. A listing that failed for a moment therefore looked like
 * an empty folder, and the "empty" folder went with the person's own files
 * inside. So a folder is deleted only when its provider [confirmsEmpty] —
 * asked directly, with a failure counted as "not empty" — never on the
 * strength of a listing alone. A listing that says it failed (null) never
 * counts as empty either.
 */
object EmptyFolderSweep {
    /**
     * Deletes [dir] and every folder under it that holds no file at all;
     * true when [dir] itself went. Files are never touched.
     */
    fun <T> sweep(
        dir: T,
        list: (T) -> List<T>?,
        isDir: (T) -> Boolean,
        confirmsEmpty: (T) -> Boolean,
        delete: (T) -> Boolean,
        depth: Int = 0,
    ): Boolean {
        if (depth > 24) return false
        val kids = runCatching { list(dir) }.getOrNull() ?: return false
        var empty = true
        for (f in kids) {
            if (isDir(f)) { if (!sweep(f, list, isDir, confirmsEmpty, delete, depth + 1)) empty = false } else empty = false
        }
        return empty && runCatching { confirmsEmpty(dir) }.getOrDefault(false) && runCatching { delete(dir) }.getOrDefault(false)
    }
}

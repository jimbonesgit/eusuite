package com.eumeter.app.domain.sync

/**
 * Where a drawer lives ON DISK (FILING_CABINET_SPEC.md §4): the folder
 * segment for a drawer name, shared by the projection writer (phone), the
 * file listing (both platforms) and the importer, so every reader and
 * writer resolves the same folder for the same drawer.
 */
object CabinetPaths {
    const val ROOT = "cabinets"

    /** A folder segment for a drawer name — the projection filename sanitiser. */
    fun segment(name: String): String = name
        .replace(Regex("[\\\\/:*?\"<>|]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .trimEnd('.')

    /**
     * A drawer's segment among its siblings: the sanitised name, suffixed
     * with the id only when an OLDER sibling (smaller id) sanitises to the
     * same thing — names are unique among siblings, but "a/b" and "a b"
     * both become "a b". [siblingClash] answers "does an older sibling
     * sanitise to [base]?".
     */
    fun segmentFor(name: String, id: Long, siblingClash: (base: String) -> Boolean): String {
        val base = segment(name).ifBlank { "drawer-$id" }
        return if (siblingClash(base)) "$base-$id" else base
    }
}

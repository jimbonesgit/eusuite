package com.eumeter.app.domain.sync

/**
 * Where a drawer lives ON DISK (FILING_CABINET_SPEC.md §4): the folder
 * segment for a drawer name, shared by the projection writer (phone), the
 * file listing (both platforms) and the importer, so every reader and
 * writer resolves the same folder for the same drawer.
 */
object CabinetPaths {
    /**
     * THE DISK MIRRORS HOME (2026-11-20): cabinets are folders under
     * `home/`, beside the notes filed at home — no `cabinets/` level
     * between (eu-common RecordPaths has the whole layout and why rooms
     * stay in `rooms/<room>/`).
     */
    const val ROOT = com.eumeter.common.RecordPaths.HOME
    /** Where they were until 2026-11-20: still read, never written; emptied by the phone's clean-up. */
    const val LEGACY_ROOT = com.eumeter.common.RecordPaths.LEGACY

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

    /**
     * The same, keyed by UID instead of the local row id.
     *
     * A row id is per-device (DrawerEntity: "@PrimaryKey(autoGenerate)…
     * references are UIDs, never local ids"), so two devices holding the
     * SAME drawer derive different folder names the moment a sanitised name
     * collides — "a/b" and "a b" both become "a b", which an imported vault
     * produces constantly. Each device then writes its own spelling of the
     * folder, sees the other's as a file it has never agreed about, and
     * pushes it: the phone walking a whole imported cabinet announcing
     * "pushing" for content it only ever received (Jim).
     *
     * The uid is the identity every other part of the record already uses,
     * so a suffix taken from it lands on the same string everywhere. Short
     * and stable — the first 8 characters of a uid are ample to separate
     * siblings that sanitise alike, and unlike a row id they cannot drift.
     */
    fun segmentForUid(name: String, uid: String, siblingClash: (base: String) -> Boolean): String {
        val base = segment(name).ifBlank { "drawer-" + uidSuffix(uid) }
        return if (siblingClash(base)) "$base-" + uidSuffix(uid) else base
    }

    /**
     * A note's (or export's) file name in its folder: the name made safe
     * for file names + ".[ext]", or with "-<uid suffix>" when a name
     * already [taken] in that folder (case-blind) is the same. The
     * projection's one rule (BackupUseCase.projectionFilename), here so it
     * is tested beside the folder rule.
     */
    fun noteFileName(name: String, uid: String, ext: String, taken: Set<String>): String {
        val suffix = uidSuffix(uid)
        val base = name
            .replace(Regex("[\\\\/:*?\"<>|]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { "metric-$suffix" }
        val candidate = "$base.$ext"
        if (taken.none { it.equals(candidate, ignoreCase = true) }) return candidate
        return "$base-$suffix.$ext"
    }

    /** The stable short form of a uid used to disambiguate a path segment. */
    fun uidSuffix(uid: String): String =
        uid.filter { it.isLetterOrDigit() }.take(8).ifBlank { "x" }
}

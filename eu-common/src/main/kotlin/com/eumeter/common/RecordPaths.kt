package com.eumeter.common

/**
 * WHERE EUMETER'S READABLE COPIES SIT IN ITS FOLDER — one definition for
 * every writer and reader (the phone's projection and its clean-up,
 * eusync's pull-only rule and conflict inbox, eufiles' navigator, the
 * desktop), so no two of them can disagree about a path.
 *
 * THE DISK MIRRORS HOME (Jim, 2026-11-20: "should not the disk storage
 * and eufiles correspond? … differences like this should be justifiable
 * wherever possible"). A record is the eumeter folder itself, or a room's
 * folder `rooms/<room>/` (nested rooms: `rooms/A/rooms/B/`). Inside each,
 * ONE projection root, `home/`, laid out the way home is:
 *
 *  - `home/<note>.md` — a note filed at home (home is the top of the tree,
 *    FILING_CABINET_SPEC §16);
 *  - `home/<Cabinet>/<Drawer…>/<note>.md` — a note filed in a cabinet or
 *    drawer, nested as the cabinets nest; Unsorted is a cabinet like any
 *    other (`home/Unsorted/…`);
 *  - beside the notes, the person's own files filed in a cabinet (what an
 *    import copied in).
 *
 * ROOMS ARE NOT UNDER `home/`, on purpose: a room is a physically separate
 * record — its folder is the sole record of the room, and a shared room's
 * folder may live somewhere else entirely (a linked Drive folder) — so it
 * cannot be a sub-folder of the main record's home. eufiles still shows
 * the rooms at the top level beside the cabinets; on disk they stay in
 * `rooms/<room>/`, each with a `home/` of its own.
 *
 * THE OLD ROOT, `cabinets/` (until 2026-11-20: cabinets as folders, home
 * notes loose at its top), is still read everywhere: it is on disk until
 * the phone's clean-up has moved what eumeter wrote there, and an
 * untouched original the person imported there stays where it is, kept —
 * eumeter never moves a person's own file. Once nothing is left in it, the
 * empty folders go.
 *
 * Names: a folder segment is the cabinet's name made safe for file names
 * (CabinetPaths.segment), suffixed with the first 8 letters/digits of its
 * uid when an older sibling (smaller uid) makes the same segment; a note's
 * file is its name made safe + ".md", suffixed the same way when two notes
 * in one folder collide. A note "Plan" and a cabinet "Plan" side by side
 * are "Plan.md" and "Plan/" — different names, no collision.
 *
 * All of these are renderings of rows in the record; the record and the
 * merge engine are the truth, never these files.
 */
object RecordPaths {
    const val HOME = "home"
    /** The old projection root (before 2026-11-20). */
    const val LEGACY = "cabinets"
    const val ROOMS = "rooms"

    /**
     * Splits [path] into its record's prefix ("" for the main record,
     * "rooms/A/" or "rooms/A/rooms/B/" for a room) and the segments inside
     * that record. A trailing lone "rooms/<x>" is the room's own folder:
     * its prefix, no inner segments.
     */
    fun split(path: String): Pair<String, List<String>> {
        val segs = path.trim('/').split('/').filter { it.isNotEmpty() }
        var i = 0
        while (i + 1 < segs.size && segs[i] == ROOMS) i += 2
        val prefix = if (i == 0) "" else segs.subList(0, i).joinToString("/") + "/"
        return prefix to segs.subList(i, segs.size)
    }

    /** The room label inside a prefix ("rooms/A/rooms/B/" → "A/rooms/B"), or null for the main record. */
    fun roomLabel(prefix: String): String? =
        prefix.trimEnd('/').takeIf { it.isNotEmpty() }?.removePrefix("$ROOMS/")

    private fun isMd(name: String) = name.endsWith(".md", ignoreCase = true)

    /** True for a projection root's name, the current one or the old one. */
    fun isRoot(segment: String) = segment == HOME || segment == LEGACY

    /** A note's readable copy under the CURRENT root: any `.md` under `home/` (in any record). */
    fun isHomeCopy(path: String): Boolean {
        val inner = split(path).second
        return inner.size >= 2 && inner[0] == HOME && isMd(inner.last())
    }

    /** A note's readable copy at the OLD root: any `.md` under `cabinets/`. */
    fun isLegacyCopy(path: String): Boolean {
        val inner = split(path).second
        return inner.size >= 2 && inner[0] == LEGACY && isMd(inner.last())
    }

    /** Any readable note copy eumeter renders, under either root. */
    fun isNoteCopy(path: String): Boolean = isHomeCopy(path) || isLegacyCopy(path)

    /** Anything at all under a record's projection root, either one (the phone's manifest-driven clean-up). */
    fun isProjectionArea(path: String): Boolean {
        val inner = split(path).second
        return inner.size >= 2 && isRoot(inner[0])
    }

    /** True when [path] is under the OLD root (`cabinets/…`, in any record). */
    fun isLegacy(path: String): Boolean {
        val inner = split(path).second
        return inner.size >= 2 && inner[0] == LEGACY
    }

    /** The same place under the current root: `rooms/R/cabinets/A/x.md` → `rooms/R/home/A/x.md`; null when [path] is not under the old root. */
    fun toCurrent(path: String): String? {
        val (prefix, inner) = split(path)
        if (inner.isEmpty() || inner[0] != LEGACY) return null
        return prefix + (listOf(HOME) + inner.drop(1)).joinToString("/")
    }

    /** The same place under the old root; null when [path] is not under the current one. */
    fun toLegacy(path: String): String? {
        val (prefix, inner) = split(path)
        if (inner.isEmpty() || inner[0] != HOME) return null
        return prefix + (listOf(LEGACY) + inner.drop(1)).joinToString("/")
    }

    /**
     * WHICH STALE COPIES MAY GO NOW (the safe migration, 2026-11-20).
     *
     * [stale] are paths the projection wrote earlier and no longer writes.
     * Every one may be removed, as before — except a copy at the OLD root
     * whose replacement under `home/` is expected ([expected]) but not yet
     * on disk ([onDisk]). Until the new copy is there, the old one stays: a
     * note's readable copy is never gone from both places at once. An old
     * copy with no replacement expected (its note was deleted, archived or
     * renamed meanwhile) goes as any stale copy always has.
     *
     * The first cut only (on disk = listed). The phone's clean-up now goes
     * further through [SafeRetire.retireCopy]: the new copy must READ BACK
     * as written and the old one must still be what eumeter wrote.
     */
    fun prunable(stale: Collection<String>, expected: Set<String>, onDisk: (String) -> Boolean): List<String> =
        stale.filter { p ->
            val now = toCurrent(p)
            now == null || now !in expected || onDisk(now)
        }

    /**
     * One folder as a reader shows it, from its two listings: [current]
     * (under `home/`) and [legacy] (the same folder under `cabinets/`). By
     * name, the current one first — a file in both places (mid-migration,
     * or an untouched original kept at the old place) shows once, never
     * twice; one only at the old place still shows.
     */
    fun <T> merged(current: List<T>, legacy: List<T>, nameOf: (T) -> String): List<T> {
        val names = current.map { nameOf(it).lowercase() }.toSet()
        return current + legacy.filter { nameOf(it).lowercase() !in names }
    }
}

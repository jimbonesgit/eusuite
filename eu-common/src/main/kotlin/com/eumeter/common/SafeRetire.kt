package com.eumeter.common

/**
 * COPY, CONFIRM, THEN REMOVE — the one rule for every path that moves,
 * renames, retires or deletes a note file or folder (Jim, 2026-11-20,
 * approving the move to `home/`: "be very very careful about not letting
 * loss happen by first copying then removing only after confirming").
 *
 *  1. The new copy is made first.
 *  2. It is CONFIRMED: read back through the same provider and compared —
 *     the same bytes, or the hash of what was written.
 *  3. Only then is the original removed, one file at a time.
 *  4. A folder is removed only when its provider confirms it is empty
 *     ([EmptyFolderSweep]) — never a recursive delete of a folder that still
 *     holds anything.
 *
 * Every step may fail (a provider that cannot read, a listing that comes back
 * empty or partial, a write that lands short, a delete that is refused). A
 * failure at any step stops that file's move with the original in place, and
 * the next run tries again from the start. Nothing is concluded from a failed
 * or empty listing.
 *
 * Pure: the provider is reached through lambdas or [Disk], so the same code
 * runs over SAF on the phone, plain files on the desktop, and the fakes in
 * the tests that fail at each step.
 */
object SafeRetire {

    /** What happened to one old copy. Only [REMOVED] removed anything. */
    enum class Outcome {
        /** Confirmed and removed. */
        REMOVED,
        /** The old copy could not be read: kept, tried again next run. */
        KEPT_UNREADABLE,
        /** The old copy is no longer what eumeter wrote there (the person edited it, or a sync brought someone's
         *  version): it is theirs now and stays, for good. */
        KEPT_CHANGED,
        /** Nothing on record says eumeter wrote it: never ours to remove. */
        KEPT_NOT_OURS,
        /** Its replacement is not on disk yet, or did not read back as written: kept, tried again next run. */
        KEPT_UNCONFIRMED,
        /** The provider refused the delete: kept, tried again next run. */
        KEPT_DELETE_FAILED,
    }

    /** The new copy an old one is waiting for: its bytes as read back now (null = absent/unreadable) and what was written there. */
    class Replacement(val read: () -> ByteArray?, val writtenSig: String?)

    /**
     * Retires one OLD copy of a rendering eumeter wrote (a note's readable
     * `.md` at the old root, a renamed note's old file, a standing-notes/
     * file). [writtenSig] is the hash of what eumeter last wrote at that
     * place ([sigOf] of the bytes); [replacement], when the copy moved
     * rather than went, is the new copy that must be confirmed first.
     *
     * The old copy goes only when it still holds exactly what eumeter wrote
     * — so every word in it is in the record — and its replacement (if any)
     * reads back exactly as written.
     */
    fun retireCopy(
        read: () -> ByteArray?,
        writtenSig: String?,
        sigOf: (ByteArray) -> String,
        replacement: Replacement?,
        delete: () -> Boolean,
    ): Outcome {
        if (writtenSig.isNullOrEmpty()) return Outcome.KEPT_NOT_OURS
        val old = runCatching(read).getOrNull() ?: return Outcome.KEPT_UNREADABLE
        if (runCatching { sigOf(old) }.getOrNull() != writtenSig) return Outcome.KEPT_CHANGED
        if (replacement != null) {
            val want = replacement.writtenSig
            if (want.isNullOrEmpty()) return Outcome.KEPT_UNCONFIRMED
            val now = runCatching(replacement.read).getOrNull() ?: return Outcome.KEPT_UNCONFIRMED
            if (runCatching { sigOf(now) }.getOrNull() != want) return Outcome.KEPT_UNCONFIRMED
        }
        return if (runCatching(delete).getOrDefault(false)) Outcome.REMOVED else Outcome.KEPT_DELETE_FAILED
    }

    /** One provider, as the folder merge needs it. Every call may fail; see each. */
    interface Disk<F> {
        /** [dir]'s children; NULL when the listing failed or an empty answer cannot be confirmed. */
        fun list(dir: F): List<F>?
        fun isDir(f: F): Boolean
        fun name(f: F): String?
        /** True only when both read back byte-identical through the provider; any failure is false. */
        fun same(a: F, b: F): Boolean
        /** Writes a NEW file [name] in [dir] holding [src]'s bytes (never over an existing file); null on failure. Not trusted until [same]. */
        fun copy(src: F, dir: F, name: String): F?
        /** Creates the folder [name] in [dir]; null on failure. */
        fun mkdir(dir: F, name: String): F?
        /** Removes one file (or a folder [confirmsEmpty] just vouched for). */
        fun delete(f: F): Boolean
        /** The provider, asked directly, says [dir] has no children; failure = false. */
        fun confirmsEmpty(dir: F): Boolean
    }

    /** What [mergeFolder] did, for the diagnostics. */
    class MergeReport {
        var moved = 0
        var kept = 0
        var removedDup = false
    }

    /**
     * THE DUPLICATE-FOLDER HEALER: merges [dup] (a same-named sibling folder
     * a provider let exist) into [canonical], at every depth.
     *
     * Each file of [dup] is copied into [canonical] (under its own name, or a
     * conflict name from [conflictName] when a different file already has
     * it), the copy is confirmed byte-identical, and only then is that one
     * file removed from [dup]. A file whose copy is not confirmed stays where
     * it is. Sub-folders merge the same way into [canonical]'s folder of the
     * same name. [dup] itself — and each emptied folder under it — goes only
     * when its provider confirms it is empty. A failed listing of either
     * folder stops the merge with everything in place.
     */
    fun <F> mergeFolder(
        disk: Disk<F>,
        dup: F,
        canonical: F,
        conflictName: (String, Set<String>) -> String,
        isConflictOf: (String, String) -> Boolean = { _, _ -> false },
        report: MergeReport = MergeReport(),
        depth: Int = 0,
    ): MergeReport {
        if (depth > 24) return report
        val dupKids = runCatching { disk.list(dup) }.getOrNull() ?: return report
        val canonKids = runCatching { disk.list(canonical) }.getOrNull() ?: return report
        val byName = LinkedHashMap<String, F>()
        for (c in canonKids) runCatching { disk.name(c) }.getOrNull()?.let { byName[it] = c }
        for (child in dupKids) {
            val name = runCatching { disk.name(child) }.getOrNull()
            if (name == null) { report.kept++; continue }
            if (runCatching { disk.isDir(child) }.getOrDefault(false)) {
                val existing = byName[name]
                val target = when {
                    existing == null -> runCatching { disk.mkdir(canonical, name) }.getOrNull()?.also { byName[name] = it }
                    runCatching { disk.isDir(existing) }.getOrDefault(false) -> existing
                    else -> null // a file holds the name: the folder stays where it is
                }
                if (target == null) { report.kept++; continue }
                mergeFolder(disk, child, target, conflictName, isConflictOf, report, depth + 1)
                continue
            }
            val existing = byName[name]
            val home: F? = when {
                existing == null -> copyConfirmed(disk, child, canonical, name)?.also { byName[name] = it }
                !runCatching { disk.isDir(existing) }.getOrDefault(true) && same(disk, existing, child) -> existing
                else -> {
                    // A different file under the same name: both are kept — this one under a conflict name,
                    // unless an earlier run already preserved exactly these bytes.
                    byName.entries.firstOrNull { (n, f) -> isConflictOf(n, name) && same(disk, f, child) }?.value
                        ?: run {
                            val alt = conflictName(name, byName.keys)
                            copyConfirmed(disk, child, canonical, alt)?.also { byName[alt] = it }
                        }
                }
            }
            // Confirmed a second time right before the original goes: the copy must still read back the same.
            if (home != null && same(disk, home, child) && runCatching { disk.delete(child) }.getOrDefault(false)) report.moved++
            else report.kept++
        }
        if (depth == 0) {
            report.removedDup = EmptyFolderSweep.sweep(
                dup, { runCatching { disk.list(it) }.getOrNull() }, { disk.isDir(it) },
                { disk.confirmsEmpty(it) }, { disk.delete(it) },
            )
        }
        return report
    }

    /** Copies [src] into [dir] as [name] and returns the copy only when it reads back byte-identical. */
    private fun <F> copyConfirmed(disk: Disk<F>, src: F, dir: F, name: String): F? {
        val copy = runCatching { disk.copy(src, dir, name) }.getOrNull() ?: return null
        val confirmed = same(disk, src, copy)
        if (runCatching { disk.name(copy) }.getOrNull() != name) {
            // The provider gave it another name ("x (1).md": a same-named file our listing missed). Not the
            // copy asked for; our own confirmed duplicate of a file that stays is taken back, nothing else.
            if (confirmed) runCatching { disk.delete(copy) }
            return null
        }
        if (!confirmed) {
            // A copy that did not read back the same is our own short or torn write — the file this call just
            // created, never anyone's: taken back so it cannot stand in for the original later.
            runCatching { disk.delete(copy) }
            return null
        }
        return copy
    }

    private fun <F> same(disk: Disk<F>, a: F, b: F): Boolean = runCatching { disk.same(a, b) }.getOrDefault(false)
}

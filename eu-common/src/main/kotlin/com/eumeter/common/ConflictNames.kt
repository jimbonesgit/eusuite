package com.eumeter.common

/**
 * CONFLICT-COPY NAMES, for the whole family. When two devices change one
 * file, both versions are kept: the second under a telltale name beside the
 * first. Two families of name exist:
 *
 *  - **ours** — what eumeter and eusync write: `note.conflict-1.md` (the
 *    marker before the extension, so the file keeps its type). Syncthing's
 *    `note.sync-conflict-….md` is read as ours too: it lands in the same
 *    folders and is resolved the same way.
 *  - **other tools'** — Dropbox / Nextcloud, Syncthing, Google Drive. eufiles
 *    shows these beside their original as a conflict to look at.
 *
 * Until 2026-11-18 this lived three times (eusync's ConflictSet, core-sync's
 * MergeCore, ui-core's ConflictCopies) with patterns that each covered part
 * of the ground. The patterns below are theirs, unchanged.
 */
object ConflictNames {

    /** "note.conflict-1.md" → "note" + ".md"; Syncthing's form too. */
    private val OURS = Regex("^(.*?)\\.(?:conflict-\\d+|sync-conflict-[^.]*)(\\.[^.]*)?$")

    /** True when [name] is a conflict copy eumeter / eusync (or Syncthing) left. */
    fun isOurs(name: String): Boolean = OURS.matches(name)

    /** The name a conflict copy forked from ("a.conflict-2.md" → "a.md"), or null. */
    fun originalName(name: String): String? =
        OURS.matchEntire(name)?.let { it.groupValues[1] + it.groupValues[2] }

    /** The path a conflict copy forked from ("notes/a.conflict-2.md" → "notes/a.md"), or null. */
    fun originalPath(path: String): String? {
        val dir = path.substringBeforeLast('/', "")
        val base = originalName(path.substringAfterLast('/')) ?: return null
        return if (dir.isEmpty()) base else "$dir/$base"
    }

    /**
     * The name to keep a second version of [name] under: "data.json" →
     * "data.conflict-1.json", the first N not in [taken] (case-insensitive).
     */
    fun nameFor(name: String, taken: Collection<String>): String {
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        var i = 1
        while (true) {
            val candidate = if (ext.isEmpty()) "$name.conflict-$i" else "$base.conflict-$i.$ext"
            if (taken.none { it.equals(candidate, ignoreCase = true) }) return candidate
            i++
        }
    }

    /** Matches the "<base>.conflict-N.<ext>" siblings of [name]. */
    fun siblingRegex(name: String): Regex {
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        return if (ext.isEmpty()) Regex("^" + Regex.escape(name) + "\\.conflict-\\d+$")
        else Regex("^" + Regex.escape(base) + "\\.conflict-\\d+\\." + Regex.escape(ext) + "$")
    }

    /** A conflict copy another tool made: the original's name, and which tool. */
    data class Theirs(val original: String, val by: String)

    private val THEIRS: List<Pair<Regex, String>> = listOf(
        // Dropbox / Nextcloud / ownCloud: "report (Jim's conflicted copy 2026-11-13).docx"
        Regex("""^(.*) \((?:[^()]*'s )?conflicted copy[^()]*\)(\.[^.]+)?$""", RegexOption.IGNORE_CASE) to "Dropbox or Nextcloud",
        // Syncthing: "report.sync-conflict-20261113-101500-ABCDEFG.docx"
        Regex("""^(.*)\.sync-conflict-\d{8}-\d{6}(?:-[A-Z0-9]+)?(\.[^.]+)?$""") to "Syncthing",
        // Google Drive desktop: "report (Conflict 2026-11-13).docx"
        Regex("""^(.*) \(conflict[^()]*\)(\.[^.]+)?$""", RegexOption.IGNORE_CASE) to "Google Drive",
    )

    /** The original and the tool, when [name] is another sync tool's conflict copy. */
    fun theirs(name: String): Theirs? {
        for ((re, by) in THEIRS) {
            val m = re.matchEntire(name) ?: continue
            return Theirs(m.groupValues[1] + m.groupValues.getOrElse(2) { "" }, by)
        }
        return null
    }
}

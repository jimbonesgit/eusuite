package com.eumeter.ui.files.core

/**
 * THE SYNC APPS' OWN CONFLICT COPIES (FILES_ROADMAP §2.11 #2). When two
 * devices change one file, Dropbox, Nextcloud, Syncthing and Drive keep both
 * by writing a second file with a telltale name. eufiles shows those with
 * their original as a conflict to look at, not as stray files.
 */
object ConflictCopies {
    data class Match(val original: String, val by: String)

    private val patterns: List<Pair<Regex, String>> = listOf(
        // Dropbox / Nextcloud / ownCloud: "report (Jim's conflicted copy 2026-11-13).docx", "report (conflicted copy 2026-11-13 101500).docx"
        Regex("""^(.*) \((?:[^()]*'s )?conflicted copy[^()]*\)(\.[^.]+)?$""", RegexOption.IGNORE_CASE) to "Dropbox or Nextcloud",
        // Syncthing: "report.sync-conflict-20261113-101500-ABCDEFG.docx"
        Regex("""^(.*)\.sync-conflict-\d{8}-\d{6}(?:-[A-Z0-9]+)?(\.[^.]+)?$""") to "Syncthing",
        // Google Drive desktop: "report (Conflict 2026-11-13).docx" / "report_conf(1).docx"
        Regex("""^(.*) \(conflict[^()]*\)(\.[^.]+)?$""", RegexOption.IGNORE_CASE) to "Google Drive",
    )

    /** The original's name and who made the copy, or null when [name] isn't a conflict copy. */
    fun match(name: String): Match? {
        for ((re, by) in patterns) {
            val m = re.matchEntire(name) ?: continue
            return Match(m.groupValues[1] + m.groupValues.getOrElse(2) { "" }, by)
        }
        return null
    }

    /** Conflict copies in [inv] whose original sits beside them: copy path → original path. */
    fun inInventory(inv: Inventory): Map<String, String> {
        val paths = inv.entries.mapTo(HashSet()) { it.path }
        val out = HashMap<String, String>()
        for (e in inv.entries) if (!e.isDir) {
            val m = match(e.name) ?: continue
            val orig = if (e.parent.isEmpty()) m.original else "${e.parent}/${m.original}"
            if (orig in paths) out[e.path] = orig
        }
        return out
    }
}

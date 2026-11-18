package com.eumeter.ui.files.core

/**
 * THE SYNC APPS' OWN CONFLICT COPIES (FILES_ROADMAP §2.11 #2). When two
 * devices change one file, Dropbox, Nextcloud, Syncthing and Drive keep both
 * by writing a second file with a telltale name. eufiles shows those with
 * their original as a conflict to look at, not as stray files.
 */
object ConflictCopies {
    data class Match(val original: String, val by: String)

    /** The original's name and who made the copy, or null when [name] isn't a
     *  conflict copy (patterns: eu-common's ConflictNames, the family's one list). */
    fun match(name: String): Match? =
        com.eumeter.common.ConflictNames.theirs(name)?.let { Match(it.original, it.by) }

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

package com.eumeter.ui.filesmanager

/**
 * RENAMING SEVERAL AT ONCE (2026-11-23, the pass over GNOME's Files: its F2
 * on a selection). Two ways, as there: find a piece of text in every name and
 * replace it, or give them one name and a number each. Pure: names in, names
 * out, and why a set of new names can't be used.
 */
object BatchRename {
    /** Every [find] in each name replaced by [with]; nothing to find changes nothing. */
    fun replaced(names: List<String>, find: String, with: String): List<String> =
        if (find.isEmpty()) names else names.map { it.replace(find, with) }

    /**
     * "[base] 1", "[base] 2"… in the order given, each keeping its own ending (".jpg"; a folder has none), the
     * numbers padded to one width ("01"…"12") so they sort as they count.
     */
    fun numbered(names: List<String>, isDir: List<Boolean>, base: String): List<String> {
        val width = names.size.toString().length
        return names.mapIndexed { i, n ->
            val dot = if (isDir.getOrNull(i) == true) -1 else n.lastIndexOf('.')
            base.trim() + " " + (i + 1).toString().padStart(width, '0') + (if (dot > 0) n.substring(dot) else "")
        }
    }

    /**
     * Why [new] can't be the names of [old] (same order), in plain words — or null when they can. [others]: the
     * names already in the folder that are not being renamed. A new name may be the thing's own old name (it
     * stays), never another's: then the order the renames happen in could not matter.
     */
    fun problem(old: List<String>, new: List<String>, others: Collection<String>, ignoreCase: Boolean = false): String? {
        fun k(s: String) = if (ignoreCase) s.lowercase() else s
        if (new.any { it.isBlank() }) return "A name would be empty."
        new.firstOrNull { '/' in it }?.let { return "“$it” has a / in it." }
        new.firstOrNull { it == "." || it == ".." }?.let { return "“$it” can't be a name." }
        val seen = HashSet<String>()
        new.firstOrNull { !seen.add(k(it)) }?.let { return "Two would be called “$it”." }
        val taken = others.mapTo(HashSet()) { k(it) }
        new.firstOrNull { k(it) in taken }?.let { return "“$it” is already here." }
        val olds = old.map(::k)
        new.forEachIndexed { i, n -> val at = olds.indexOf(k(n)); if (at >= 0 && at != i) return "“$n” is one of the names being changed." }
        return null
    }

    /** The pairs that actually change. */
    fun changes(old: List<String>, new: List<String>): List<Pair<String, String>> = old.zip(new).filter { it.first != it.second }
}

/** "*.png", "IMG_2024*", "report-?.pdf" — the pattern of ⋮ › Select matching… (GNOME's Ctrl+S). */
object NamePattern {
    /** Does [name] match [pattern]? `*` is any run, `?` any one character; a pattern with neither is "contains". Case is ignored. */
    fun matches(pattern: String, name: String): Boolean {
        val p = pattern.trim()
        if (p.isEmpty()) return false
        if ('*' !in p && '?' !in p) return name.contains(p, ignoreCase = true)
        val rx = buildString { for (c in p) when (c) { '*' -> append(".*"); '?' -> append('.'); else -> append(Regex.escape(c.toString())) } }
        return Regex(rx, RegexOption.IGNORE_CASE).matches(name)
    }
}

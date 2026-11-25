package com.eumeter.ui.filesmanager

import com.eumeter.common.Match

/**
 * WHO MAY DO WHAT TO A FILE (GNOME's Properties › Permissions), on a computer:
 * the owner, the group and everyone else, each may read, change, and run (a
 * folder: open). The mode is the usual nine bits (0o755 = rwxr-xr-x); the
 * Details ask shows them and turns each on or off. Pure.
 */
data class Perms(val owner: String, val group: String, val mode: Int) {
    enum class Who(val label: String, val shift: Int) { OWNER("Owner", 6), GROUP("Group", 3), OTHERS("Everyone else", 0) }
    enum class Can(val bit: Int) { READ(4), WRITE(2), RUN(1) }

    fun has(who: Who, can: Can): Boolean = mode and (can.bit shl who.shift) != 0
    fun with(who: Who, can: Can, on: Boolean): Perms {
        val b = can.bit shl who.shift
        return copy(mode = if (on) mode or b else mode and b.inv() and 0x1ff)
    }

    /** "rwxr-xr-x". */
    val text: String get() = Who.entries.joinToString("") { w ->
        (if (has(w, Can.READ)) "r" else "-") + (if (has(w, Can.WRITE)) "w" else "-") + (if (has(w, Can.RUN)) "x" else "-") }

    /** "755". */
    val octal: String get() = Integer.toOctalString(mode and 0x1ff).padStart(3, '0')

    companion object {
        /** "rwxr-xr-x" → its mode; null when it isn't nine of r, w, x and -. */
        fun modeOf(text: String): Int? {
            if (text.length != 9) return null
            var m = 0
            for ((i, c) in text.withIndex()) {
                val want = "rwx"[i % 3]
                when (c) { want -> m = m or (1 shl (8 - i)); '-' -> {}; else -> return null }
            }
            return m
        }

        /** What one of the three may do, in words: "read, change, run". */
        fun words(p: Perms, who: Who, folder: Boolean): String =
            listOfNotNull("read".takeIf { p.has(who, Can.READ) }, "change".takeIf { p.has(who, Can.WRITE) },
                (if (folder) "open" else "run").takeIf { p.has(who, Can.RUN) }).joinToString(", ").ifEmpty { "nothing" }
    }
}

/**
 * SEARCHING INSIDE FILES (GNOME's full-text search, with a switch): a text
 * file under [MAX_BYTES] is read and every word of the search must be in it.
 * Which files are text is told by the kind and the name; a file holding a
 * zero byte is taken for a binary one and passed over. Pure.
 */
object ContentSearch {
    const val MAX_BYTES = 4 shl 20

    private val TEXT_EXT = setOf(
        "txt", "md", "markdown", "csv", "tsv", "json", "xml", "html", "htm", "css", "js", "mjs", "ts", "tsx", "jsx",
        "kt", "kts", "java", "py", "rb", "rs", "go", "c", "h", "cc", "cpp", "hpp", "cs", "swift", "sh", "bash", "zsh",
        "yaml", "yml", "toml", "ini", "cfg", "conf", "log", "tex", "bib", "srt", "vtt", "sql", "gradle", "properties",
        "org", "rst", "adoc", "svg", "lua", "php", "pl", "r", "m", "scala", "dart", "vue", "env", "desktop", "service",
    )

    /** Worth reading for a search: text by its kind or name, and not too big. */
    fun readable(name: String, mime: String?, size: Long): Boolean {
        if (size > MAX_BYTES) return false
        val m = mime?.lowercase().orEmpty()
        if (m.startsWith("text/") || m == "application/json" || m == "application/xml" || m.endsWith("+xml") || m == "application/x-shellscript") return true
        return name.substringAfterLast('.', "").lowercase() in TEXT_EXT
    }

    /** Every word of [terms] (the family's matcher's) in [text] — never for a binary file. */
    fun matches(text: String, terms: List<String>): Boolean =
        terms.isNotEmpty() && '\u0000' !in text && Match.containsAll(text.lowercase(), terms)
}

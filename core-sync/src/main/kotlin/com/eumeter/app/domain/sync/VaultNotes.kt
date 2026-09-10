package com.eumeter.app.domain.sync

/**
 * Reading a markdown file the way the importer does (FILING_CABINET_SPEC.md
 * §5): the text is kept verbatim; the frontmatter's `tags:` seeds the
 * note's tags once; a file that is nothing but task lines is a TODO.
 * Pure, so both platforms import identically.
 */
object VaultNotes {
    private val TASK_LINE = Regex("""^\s*[-*] \[( ?|x|X)]\s?.*$""")

    /** The YAML frontmatter block's lines, without the fences; empty if none. */
    fun frontmatter(text: String): List<String> {
        val lines = text.lines()
        if (lines.firstOrNull()?.trim() != "---") return emptyList()
        val end = lines.drop(1).indexOfFirst { it.trim() == "---" || it.trim() == "..." }
        return if (end < 0) emptyList() else lines.subList(1, end + 1)
    }

    /** The body after the frontmatter (or the whole text). */
    fun body(text: String): String {
        val fm = frontmatter(text)
        if (fm.isEmpty()) return text
        return text.lines().drop(fm.size + 2).joinToString("\n")
    }

    /** `tags:` from the frontmatter as a comma-separated list, or null. Handles
     *  `tags: [a, b]`, `tags: a, b`, `tags: a` and the block-list form. */
    fun tagsCsv(text: String): String? {
        val fm = frontmatter(text)
        if (fm.isEmpty()) return null
        val out = mutableListOf<String>()
        var i = 0
        while (i < fm.size) {
            val line = fm[i]
            val m = Regex("""^\s*tags?\s*:\s*(.*)$""").find(line)
            if (m != null) {
                val rest = m.groupValues[1].trim()
                if (rest.isNotEmpty()) {
                    out += rest.removePrefix("[").removeSuffix("]").split(',')
                        .map { it.trim().trim('"', '\'', '#') }.filter { it.isNotBlank() }
                } else {
                    var j = i + 1
                    while (j < fm.size && Regex("""^\s*-\s+.+$""").matches(fm[j])) {
                        out += fm[j].trim().removePrefix("-").trim().trim('"', '\'', '#')
                        j++
                    }
                }
                break
            }
            i++
        }
        return out.distinct().joinToString(",").takeIf { it.isNotBlank() }
    }

    /** True when every non-blank body line is a task line — a to-do list, not a note. */
    fun isTodo(text: String): Boolean {
        val lines = body(text).lines().filter { it.isNotBlank() }
        return lines.isNotEmpty() && lines.all { TASK_LINE.matches(it) }
    }

    /** A vault entry to skip: Obsidian's config, trash, and other dot-files. */
    fun isHidden(name: String): Boolean = name.startsWith(".")

    /** The note's name from its filename. */
    fun noteName(fileName: String): String = fileName.removeSuffix(".md").trim()

    // ── Pristine imports ────────────────────────────────────────────────
    //
    // AN IMPORTED NOTE NOBODY HAS EDITED IS ITS OWN PROJECTION.
    //
    // The round trip used to be: read the .md, store its text as a standing
    // version, then RENDER a fresh .md from the database — with frontmatter
    // the original never had — and back that up. For a vault of thousands of
    // notes that is thousands of files written, hashed and carried, to end
    // up with a near-copy of what the user already handed us. "There is
    // absolutely no need to turn an md into standing note then project md
    // then back that up, when nothing ever changed" (Jim).
    //
    // So an import records the exact text it read. While the note's current
    // text still matches that, the note is PRISTINE: the file on disk is
    // already right, and the backup leaves it completely alone — no
    // rewrite, no frontmatter, no sync traffic. The first real edit makes
    // the texts differ, the note stops being pristine forever after, and
    // projection resumes exactly as before.
    //
    // A HASH, not the text: storing the whole document twice would double
    // the record for no gain, and the only question ever asked of it is
    // "same or not".

    /** Config key holding the hash of the text this note was imported with. */
    const val IMPORTED_SIG_KEY = "importedSig"

    /**
     * The comparison hash for a note's text.
     *
     * Line endings are normalised because a file that crossed platforms is
     * the same document whether or not it grew carriage returns, and a
     * trailing newline is not an edit anybody made.
     */
    fun importSignature(text: String): String {
        val normalised = text.replace("\r\n", "\n").trimEnd('\n')
        var h = 0x811C9DC5.toInt()
        for (c in normalised) {
            h = h xor c.code
            h *= 0x01000193
        }
        return Integer.toHexString(h) + ":" + normalised.length
    }

    /** Is [currentText] still exactly what was imported? */
    fun isPristine(importedSig: String?, currentText: String): Boolean =
        !importedSig.isNullOrBlank() && importedSig == importSignature(currentText)
}

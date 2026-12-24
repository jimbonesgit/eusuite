package com.eumeter.eureferences

/**
 * A WORK MADE FROM A FILE THAT WAS DROPPED ON THE LIST, by rule and from the file alone (nothing is asked of anybody):
 * the DOI printed on its first pages, the title and the author the file names for itself, else the file's own name.
 * What comes of it is a beginning that the person checks: a PDF's own title is often the name of the program that made it.
 */
object FromFile {
    private val doi = Regex(DOI)
    private val junk = Regex("""^(microsoft word|untitled|document\d*|slide \d+|powerpoint|title|pii:|doi:)|\.(docx?|pdf|tex|indd|dvi|qxd|rtf|pptx?)$|[\\]""", RegexOption.IGNORE_CASE)
    private val year = Regex("""(?<!\d)(19[5-9]\d|20[0-4]\d)(?!\d)""")

    /** [name] is the file's name, [title] and [author] what the file says of itself (empty when nothing), [words] its first pages' words. */
    fun csl(name: String, title: String = "", author: String = "", words: String = ""): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        val found = doi.find(words)?.value?.trimEnd('.', ',', ';', ')', ']')
        out["type"] = if (found != null) "article-journal" else "document"
        val bare = name.substringBeforeLast('.').replace('_', ' ').replace(Regex("\\s+"), " ").trim()
        val t = title.replace(Regex("\\s+"), " ").trim()
        out["title"] = if (t.length >= 6 && !junk.containsMatchIn(t)) t else bare.ifEmpty { name }
        val who = people(author); if (who.isNotEmpty()) out["author"] = who
        if (found != null) out["DOI"] = found
        year.find(bare)?.let { out["issued"] = mapOf("date-parts" to listOf(listOf(it.value.toInt()))) }
        return out
    }

    /** "Jane A. Okafor; Bo Lindqvist", "Okafor, Jane and Lindqvist, Bo", "Jane Okafor, Bo Lindqvist": each as family and given. One word alone is left out: it is a login more often than a name. */
    internal fun people(said: String): List<Map<String, Any?>> {
        val s = said.replace(Regex("\\s+"), " ").trim(); if (s.isEmpty() || s.length > 400) return emptyList()
        val parts = when {
            ';' in s -> s.split(';')
            Regex("\\band\\b|&").containsMatchIn(s) -> s.split(Regex("\\s+and\\s+|\\s*&\\s*"))
            // commas between whole names ("Jane Okafor, Bo Lindqvist"), not inside one ("Okafor, Jane")
            s.count { it == ',' } >= 1 && s.split(',').all { it.trim().contains(' ') } -> s.split(',')
            else -> listOf(s)
        }
        return parts.map { it.trim().trim(',') }.filter { it.isNotEmpty() }.mapNotNull { p ->
            if (',' in p) mapOf("family" to p.substringBefore(',').trim(), "given" to p.substringAfter(',').trim())
            else if (' ' in p) mapOf("family" to p.substringAfterLast(' '), "given" to p.substringBeforeLast(' ').trim())
            else null
        }
    }
}

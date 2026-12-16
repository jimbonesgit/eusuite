package com.eumeter.eureferences

/** The capitals a style puts on a title by rule. Only lower-case words are ever touched: "eLife", "mRNA" and "DNA" stay. */
object Capitals {
    // What English leaves small inside a title: articles, conjunctions, and prepositions of any length.
    private val small = ("a an the and but or nor for so yet as at by from in into of off on onto out over per than to up via with within without about above " +
        "across after against along amid among around before behind below beneath beside between beyond despite down during except inside near since " +
        "through throughout toward towards under underneath until upon versus vs vs.").split(' ').toSet()
    // Words that say a title is not English, whatever its record forgot to say. (None of them is an English word.)
    private val foreign = setOf("der", "das", "und", "ein", "eine", "im", "zur", "zum", "für", "über", "von", "des", "les", "une", "du", "et", "dans", "sur", "pour", "aux",
        "el", "los", "las", "y", "del", "para", "una", "il", "della", "dei", "che", "het", "een", "voor", "och", "af")

    /** "Homo sapiens" in brackets, "(Pan paniscus)", "(P. troglodytes)": a species keeps its small second word. */
    private val species = Regex("""\(\p{Lu}(?:\.|\p{Ll}+) \p{Ll}+(?: \p{Ll}+)?\)""")

    private val joint = Regex("[-–‐]")

    private fun up(s: String): String { val i = s.indexOfFirst { it.isLetter() }; return if (i < 0) s else s.substring(0, i) + s[i].uppercase() + s.substring(i + 1) }
    private fun lower(s: String) = s.any { it.isLetter() } && s.none { it.isUpperCase() }

    /** Every main word with a capital, as Chicago and MLA set an English title. A title in another language comes back untouched. */
    fun headline(title: String, language: String = ""): String {
        if (title.isBlank()) return title
        if (language.isNotBlank() && !language.trim().lowercase().startsWith("en")) return title
        val words = title.split(' ')
        if (language.isBlank() && words.map { it.lowercase().trim(',', ':', '.') }.filter { it in foreign }.toSet().size >= 2) return title
        val kept = species.findAll(title).map { it.range }.toList()
        val out = StringBuilder(); var opens = true; var here = 0
        for ((i, w) in words.withIndex()) {
            if (i > 0) out.append(' ')
            val at = here; here += w.length + 1
            val bare = w.trim { !it.isLetterOrDigit() }
            out.append(when {
                kept.any { at in it } -> w
                bare.any { it.isDigit() } || "://" in w -> w
                else -> w.split(joint).mapIndexed { n, part ->
                    val p = part.trim { !it.isLetter() }
                    if (!lower(part)) part else if (p in small && !(n == 0 && (opens || i == words.lastIndex || joint.containsMatchIn(w)))) part else up(part)
                }.let { parts -> val marks = joint.findAll(w).map { it.value }.toList(); parts.reduceIndexed { n, a, b -> a + marks[n - 1] + b } }
            })
            opens = w.isNotEmpty() && (w.last() in ":?!—–" || w.trimEnd('"', '”', '’').lastOrNull()?.let { it in ":?!" } == true)
        }
        return out.toString()
    }

    /** "…intruders: a playback study" → "…intruders: A playback study", as APA opens a subtitle. */
    fun afterColon(title: String): String =
        Regex("""(?<=[:?!—] )([“"‘(]?)(\p{Ll}[\p{L}\p{M}'’]*)(?![\p{L}])""").replace(title) { m -> if (lower(m.groupValues[2])) m.groupValues[1] + up(m.groupValues[2]) else m.value }
}

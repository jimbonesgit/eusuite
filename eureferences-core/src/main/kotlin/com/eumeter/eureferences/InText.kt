package com.eumeter.eureferences

enum class CiteKind { AUTHOR_DATE, NUMBERED, KEY }

/**
 * One work pointed at from the text. A bracket that names three works gives three of these. [start]..[end] is
 * where this one sits in the document, so a report can show it and a correction can replace it.
 */
data class CiteRef(
    val start: Int,
    val end: Int,
    val text: String,
    val kind: CiteKind,
    /** Family names as cited, in order ("Smith", "Jones"). */
    val authors: List<String> = emptyList(),
    val etAl: Boolean = false,
    val year: Int? = null,
    val suffix: String = "",
    val number: Int? = null,
    val key: String = "",
    /** "see", "e.g." and the like before the reference; kept when the citation is rewritten. */
    val prefix: String = "",
    /** "p. 4", "ch. 2": what follows the year; kept when the citation is rewritten. */
    val locator: String = "",
) {
    /** How a report names it: the words the person wrote. */
    fun shown(): String = when (kind) {
        CiteKind.NUMBERED -> "[$number]"
        CiteKind.KEY -> "@$key"
        CiteKind.AUTHOR_DATE -> authors.joinToString(", ") + (if (etAl) " et al." else "") + " " + (year?.toString() ?: "n.d.") + suffix
    }
}

/**
 * One citation as it stands in the text: a whole bracket, or a name followed by its bracket ("Smith (2019)",
 * [narrative]). [partial] means some of the bracket could not be read as a reference, so it is reported but
 * never rewritten.
 */
data class Citation(
    val start: Int,
    val end: Int,
    val text: String,
    val kind: CiteKind,
    val refs: List<CiteRef>,
    val narrative: Boolean = false,
    val superscript: Boolean = false,
    val partial: Boolean = false,
)

/** Finds the citations in running text, by rule. See the tests for every shape it is meant to read. */
object InText {
    private const val YEAR = """(?:1[5-9]\d\d|20\d\d)"""
    private val particle = "(?i:" + Names.PARTICLES.joinToString("|") { Regex.escape(it) } + ")"

    // One family name as a citation writes it: optional particles, then a capitalised word (hyphens and
    // apostrophes inside), or a run of CJK characters.
    private val word = """[\p{Lu}][\p{L}\p{M}'’\-]*"""
    private val surname = """(?:$particle\s+)*(?:$word|[\p{IsHan}\p{IsHiragana}\p{IsKatakana}]{1,8})"""
    // In a sentence "do" is far more often the English verb than the Portuguese particle ("so do Ferreira and Novak (2020)").
    private val proseParticle = "(?i:" + (Names.PARTICLES - "do").joinToString("|") { Regex.escape(it) } + ")"
    private val proseSurname = """(?:$proseParticle\s+)*(?:$word|[\p{IsHan}\p{IsHiragana}\p{IsKatakana}]{1,8})"""

    // Inside a bracket a name may run to several words ("García Márquez", "World Health Organization").
    private val longName = Regex("""^(?:\p{Lu}\.\s*)*(?:$particle\s+)*(?:$word(?:\s+(?:(?:of|for|the|on|de|du|des|für|der|$particle)\s+)*$word){0,5}|[\p{IsHan}\p{IsHiragana}\p{IsKatakana}]{1,12})$""")

    private val yearToken = Regex("""(?<![\w.])(?:($YEAR)([a-z])?|n\.\s?d\.|in press|forthcoming|o\.\s?J\.|s\.\s?d\.)(?![\w])""")
    private val leadIn = Regex("""^(?:(?:see also|see|cf\.?|e\.g\.,?|i\.e\.,?|also|vgl\.?|siehe auch|siehe|voir aussi|voir|z\.\s?B\.|but see|compare|as cited in|quoted in|cited in)\s+)+""", RegexOption.IGNORE_CASE)
    private val etAl = Regex("""(?:,?\s*\bet\.?\s+al\b\.?|,?\s+and others|,?\s+and colleagues|,?\s+u\.\s?a\.|\s*(?:ほか|他|ら))\s*,?\s*$""")
    private val joiner = Regex("""\s*(?:,\s*(?:&|and\b|und\b|et\b|y\b)?|&|\band\b|\bund\b|\bet\b|\by\b|・|、)\s*""")

    // Words that open a bracket or a sentence and are never somebody's name.
    private val notNames = setOf(
        "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december",
        "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec", "spring", "summer", "autumn", "fall", "winter",
        "figure", "fig", "table", "section", "chapter", "appendix", "equation", "since", "until", "in", "from", "during", "after", "before",
        "circa", "about", "around", "by", "version", "copyright", "act", "however", "moreover", "furthermore", "similarly", "later",
        "recently", "additionally", "indeed", "thus", "therefore", "also", "then", "finally", "first", "second", "third", "here",
        "although", "while", "whereas", "both", "like", "unlike", "following", "according", "see", "as", "but", "and", "yet", "still",
        "instead", "conversely", "likewise", "notably", "specifically", "again", "earlier", "elsewhere", "nevertheless", "nonetheless",
        "meanwhile", "subsequently", "consequently", "hence", "building", "using", "per", "when", "where", "if", "the", "a", "an", "this",
        "that", "these", "those", "for", "with", "on", "at", "to", "of", "or", "not", "only", "today", "early", "late", "mid", "between",
    )

    private val latexCite = Regex("""\\(?:[a-zA-Z]*cite[a-zA-Z]*)\*?((?:\[[^\]]*\])*)\{([^}]+)\}""")
    private val pandocKey = """@\{?([A-Za-z0-9_][\w:.#$%&\-+?<>~/]*[\w])\}?"""
    private val pandocGroup = Regex("""\[([^\[\]]*@[^\[\]]*)\]""")
    private val pandocBare = Regex("""(?<![\w.@/])$pandocKey""")
    private val numbered = Regex("""\[(\s*\d{1,3}(?:\s*[-–—]\s*\d{1,3})?(?:\s*[,;]\s*\d{1,3}(?:\s*[-–—]\s*\d{1,3})?)*\s*)\]""")
    private val numberedWithPlace = Regex("""\[\s*(\d{1,3})\s*,\s*((?:pp?\.|ch\.|chap\.|sec\.|§|fig\.|eq\.|S\.)\s*[^\[\]]{1,30})\]""")
    private const val SUP = "⁰¹²³⁴⁵⁶⁷⁸⁹"
    private val superscript = Regex("""(?<=\p{L}{3}|[.,;:)"”’])([$SUP]+(?:[,⁻–\-˒][$SUP]+)*)""")
    private val caret = Regex("""(?<=\p{L}{3}|[.,;:)"”’])\^(?:\{(\d{1,3}(?:\s*[,–\-]\s*\d{1,3})*)\}|(\d{1,3}(?:[,–\-]\d{1,3})*))""")
    private val bracket = Regex("""[(\[（]([^()\[\]（）]{2,400})[)\]）]""")
    private val narrativeLead = Regex("""((?:(?:$proseSurname,\s+)*$proseSurname,?\s+(?:and|&|und|et)\s+)?$proseSurname)(\s+et\.?\s+al\.?,?|\s+and colleagues|\s+and others|ら)?(?:'s|’s)?\s*$""")

    fun read(text: String): List<Citation> {
        val found = ArrayList<Citation>()
        // In this order: what is claimed first is not read a second time as something else.
        latexCite.findAll(text).forEach { m ->
            val keys = m.groupValues[2]
            val base = m.groups[2]!!.range.first
            val refs = splitWithOffsets(keys, ',').map { (off, k) ->
                CiteRef(base + off, base + off + k.length, k, CiteKind.KEY, key = k, locator = m.groupValues[1].removePrefix("[").removeSuffix("]").substringAfterLast("]["))
            }
            if (refs.isNotEmpty()) found += Citation(m.range.first, m.range.last + 1, m.value, CiteKind.KEY, refs, narrative = m.value.startsWith("\\citet") || m.value.startsWith("\\textcite"))
        }
        pandocGroup.findAll(text).forEach { m ->
            val inner = m.groupValues[1]
            val base = m.range.first + 1
            val refs = ArrayList<CiteRef>()
            var whole = true
            for ((off, part) in splitWithOffsets(inner, ';')) {
                val k = Regex(pandocKey).find(part)
                if (k == null) { whole = false; continue }
                val before = part.substring(0, k.range.first).trim().removeSuffix("-").trim()
                val after = part.substring(k.range.last + 1).trim().removePrefix(",").trim()
                refs += CiteRef(base + off + k.range.first, base + off + k.range.last + 1, k.value, CiteKind.KEY, key = k.groupValues[1], prefix = before, locator = after)
            }
            if (refs.isNotEmpty()) found += Citation(m.range.first, m.range.last + 1, m.value, CiteKind.KEY, refs, partial = !whole)
        }
        pandocBare.findAll(text).forEach { m ->
            found += Citation(m.range.first, m.range.last + 1, m.value, CiteKind.KEY, listOf(CiteRef(m.range.first, m.range.last + 1, m.value, CiteKind.KEY, key = m.groupValues[1])), narrative = true)
        }
        numbered.findAll(text).forEach { m ->
            val refs = numbers(m.groupValues[1], m.range.first + 1)
            if (refs.isNotEmpty()) found += Citation(m.range.first, m.range.last + 1, m.value, CiteKind.NUMBERED, refs)
        }
        // "[3, p. 14]": one number and where in the work
        numberedWithPlace.findAll(text).forEach { m ->
            val at = m.groups[1]!!.range
            found += Citation(m.range.first, m.range.last + 1, m.value, CiteKind.NUMBERED, listOf(CiteRef(at.first, m.range.last, text.substring(at.first, m.range.last), CiteKind.NUMBERED, number = m.groupValues[1].toInt(), locator = m.groupValues[2].trim())))
        }
        superscript.findAll(text).forEach { m ->
            val plain = m.value.map { c -> val i = SUP.indexOf(c); if (i >= 0) ('0' + i) else if (c == ',' || c == '˒') ',' else '-' }.joinToString("")
            val refs = numbers(plain, m.range.first).map { it.copy(start = m.range.first, end = m.range.last + 1, text = m.value) }
            if (refs.isNotEmpty()) found += Citation(m.range.first, m.range.last + 1, m.value, CiteKind.NUMBERED, refs, superscript = true)
        }
        caret.findAll(text).forEach { m ->
            val body = m.groupValues[1].ifEmpty { m.groupValues[2] }
            val refs = numbers(body, m.range.first).map { it.copy(start = m.range.first, end = m.range.last + 1, text = m.value) }
            if (refs.isNotEmpty()) found += Citation(m.range.first, m.range.last + 1, m.value, CiteKind.NUMBERED, refs, superscript = true)
        }
        bracket.findAll(text).forEach { m -> authorDate(text, m)?.let { found += it } }

        // Keep the first claim on any stretch of text.
        val kept = ArrayList<Citation>()
        for (c in found) if (kept.none { it.start < c.end && c.start < it.end }) kept += c
        return kept.sortedBy { it.start }
    }

    /**
     * One loose reference by itself ("Smith 2019", "Smith & Jones, 2019a", "smith et al 2019"), for the resolver.
     * Null when it is not a name and a year.
     */
    fun readLoose(text: String): CiteRef? = part(text.trim().removeSurrounding("(", ")"), 0, loose = true)?.firstOrNull()

    // ---- author–date ---------------------------------------------------------------------------------------------

    private fun authorDate(text: String, m: MatchResult): Citation? {
        val inner = m.groupValues[1]
        if (!yearToken.containsMatchIn(inner)) return null
        val base = m.range.first + 1
        val refs = ArrayList<CiteRef>()
        var unread = false
        val parts = splitWithOffsets(inner, ';', '；')
        for ((off, p) in parts) {
            val got = part(p, base + off, loose = false)
            if (got == null) unread = true else refs += got
        }
        if (refs.isEmpty()) return null
        var start = m.range.first
        var narrative = false
        // "(2019)" alone: the name stands before the bracket, in the sentence.
        if (refs[0].authors.isEmpty()) {
            val lead = narrativeAuthors(text, m.range.first) ?: return null
            narrative = true
            start = lead.first
            for (i in refs.indices) if (refs[i].authors.isEmpty()) refs[i] = refs[i].copy(authors = lead.second, etAl = lead.third)
        }
        if (refs.any { it.authors.isEmpty() }) return null
        return Citation(start, m.range.last + 1, text.substring(start, m.range.last + 1), CiteKind.AUTHOR_DATE, refs, narrative = narrative, partial = unread)
    }

    /** One stretch between semicolons: names, a year (or several for the same names), then perhaps a page. */
    private fun part(raw: String, offset: Int, loose: Boolean): List<CiteRef>? {
        val lead = raw.length - raw.trimStart().length
        var s = raw.trim()
        var at = offset + lead
        var prefix = ""
        leadIn.find(s)?.let { prefix = it.value.trim(); at += it.value.length; s = s.substring(it.value.length) }
        val y = yearToken.find(s) ?: return null
        val names = s.substring(0, y.range.first).trim().trimEnd(',', '(').trim()
        var people: List<String> = emptyList()
        var cut = false
        if (names.isNotEmpty()) {
            val read = citeAuthors(names, loose) ?: return null
            people = read.first; cut = read.second
        }
        val out = ArrayList<CiteRef>()
        val year = y.groupValues[1].toIntOrNull()
        out += CiteRef(at, at + y.range.last + 1, s.substring(0, y.range.last + 1), CiteKind.AUTHOR_DATE, people, cut, year, y.groupValues[2], prefix = prefix)
        // "2019a, 2019b", "2019a, b", "2019, 2021": more years for the same names
        var rest = s.substring(y.range.last + 1)
        var restAt = at + y.range.last + 1
        while (true) {
            val more = Regex("""^\s*,\s*($YEAR)([a-z])?(?![\w])""").find(rest)
            val letter = if (more == null && out.last().suffix.isNotEmpty()) Regex("""^\s*(?:,|&|and)\s*([a-z])(?=\s*(?:[,;&]|and\b|$))""").find(rest) else null
            if (more != null) {
                val g = more.groups[1]!!.range.first
                out += CiteRef(restAt + g, restAt + more.range.last + 1, more.value.substring(g), CiteKind.AUTHOR_DATE, people, cut, more.groupValues[1].toInt(), more.groupValues[2])
                rest = rest.substring(more.range.last + 1); restAt += more.range.last + 1
            } else if (letter != null) {
                val g = letter.groups[1]!!.range.first
                out += CiteRef(restAt + g, restAt + g + 1, letter.groupValues[1], CiteKind.AUTHOR_DATE, people, cut, out.last().year, letter.groupValues[1])
                rest = rest.substring(letter.range.last + 1); restAt += letter.range.last + 1
            } else break
        }
        rest = rest.trim().trimEnd(')')
        if (rest.isNotEmpty()) {
            // only a comma or a colon may lead on to a page; anything else means this was a sentence, not a citation
            if (rest[0] != ',' && rest[0] != ':') return null
            val loc = rest.substring(1).trim()
            out[out.size - 1] = out.last().copy(locator = loc, end = offset + raw.trimEnd().length, text = raw.trim())
        }
        return out
    }

    /** The names before a year, as family names. Null when the words are not names at all. */
    private fun citeAuthors(text: String, loose: Boolean): Pair<List<String>, Boolean>? {
        var t = text.trim()
        var cut = false
        etAl.find(t)?.let { cut = true; t = t.substring(0, it.range.first).trim() }
        // typed loosely, "smith et al 2019" has no capitals to go by
        val pieces = joiner.split(t).map { it.trim().removeSuffix("'s").removeSuffix("’s") }.filter { it.isNotEmpty() }
        if (pieces.isEmpty()) return null
        val names = ArrayList<String>()
        for (p in pieces) {
            val name = if (loose && p.none { it.isUpperCase() }) p.split(' ').joinToString(" ") { w -> if (w in Names.PARTICLES) w else w.replaceFirstChar { it.uppercase() } } else p
            if (!longName.matches(name)) return null
            if (name.lowercase() in notNames || name.split(' ').first().lowercase().let { it in notNames && it != "the" && it !in Names.PARTICLES }) return null
            names += name.replace(Regex("""^(?:\p{Lu}\.\s*)+"""), "")
        }
        return names to cut
    }

    /** The names that lead up to a bracket holding only a year: where they start, who, and whether "et al.". */
    private fun narrativeAuthors(text: String, bracketAt: Int): Triple<Int, List<String>, Boolean>? {
        val from = maxOf(0, bracketAt - 160)
        val before = text.substring(from, bracketAt)
        val m = narrativeLead.find(before) ?: return null
        val g = m.groups[1]!!
        var start = from + g.range.first
        var names = ArrayList<String>()
        val listText = g.value
        // walk the list name by name so that a sentence opener caught in front ("However, Smith and Jones") can be cut off
        val each = Regex(proseSurname).findAll(listText).toList()
        for (n in each) names += n.value.removeSuffix("'s").removeSuffix("’s")
        var drop = 0
        while (drop < names.size - 1 && names[drop].lowercase() in notNames) drop++
        if (names[drop].lowercase() in notNames) return null
        // an opener can also hide in front of a real name as its first word: "Later Smith" is not read (one word per name here)
        start = from + g.range.first + each[drop].range.first
        names = ArrayList(names.subList(drop, names.size))
        // a CJK name runs into the sentence before it with no space: only the unbroken Han run next to the bracket is the name
        if (names.size == 1 && names[0][0].code > 0x2E7F) {
            val run = names[0].takeLastWhile { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }.takeLast(4)
            if (run.isEmpty()) return null
            start = from + g.range.last + 1 - run.length
            names = arrayListOf(run)
        }
        return Triple(start, names, m.groupValues[2].isNotEmpty())
    }

    // ---- numbers -------------------------------------------------------------------------------------------------

    private fun numbers(body: String, offset: Int): List<CiteRef> {
        val out = ArrayList<CiteRef>()
        for ((off, piece) in splitWithOffsets(body, ',', ';')) {
            val r = Regex("""^(\d{1,3})(?:\s*[-–—]\s*(\d{1,3}))?$""").find(piece) ?: continue
            val a = r.groupValues[1].toInt()
            val b = r.groupValues[2].toIntOrNull() ?: a
            // a "range" that runs backwards or over a hundred works is not a citation
            if (a < 1 || b < a || b - a > 100) continue
            for (n in a..b) out += CiteRef(offset + off, offset + off + piece.length, piece, CiteKind.NUMBERED, number = n)
        }
        return out
    }

    /** The trimmed pieces between separators, each with where it starts in [s]. */
    private fun splitWithOffsets(s: String, vararg seps: Char): List<Pair<Int, String>> {
        val out = ArrayList<Pair<Int, String>>()
        var from = 0
        for (i in 0..s.length) {
            if (i == s.length || s[i] in seps) {
                val piece = s.substring(from, i)
                val lead = piece.length - piece.trimStart().length
                if (piece.isNotBlank()) out += (from + lead) to piece.trim()
                from = i + 1
            }
        }
        return out
    }
}

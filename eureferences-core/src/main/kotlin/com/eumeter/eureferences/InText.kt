package com.eumeter.eureferences

/** [AUTHOR_PAGE] is MLA's "(Smith 45)": names and a page, no year. */
enum class CiteKind { AUTHOR_DATE, NUMBERED, KEY, AUTHOR_PAGE }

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
    /** MLA's short title, which tells two works by the same names apart: "(Brandt, Ledger 201)". */
    val title: String = "",
) {
    /** How a report names it: the words the person wrote. */
    fun shown(): String = when (kind) {
        CiteKind.NUMBERED -> "[$number]"
        CiteKind.KEY -> "@$key"
        CiteKind.AUTHOR_DATE -> authors.joinToString(", ") + (if (etAl) " et al." else "") + " " + (year?.toString() ?: "n.d.") + suffix
        CiteKind.AUTHOR_PAGE -> authors.joinToString(", ") + (if (etAl) " et al." else "") + (if (title.isEmpty()) "" else ", $title") + (if (locator.isEmpty()) "" else " $locator")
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
    /** A number in round brackets, "(1)", as some Vancouver journals write it. */
    val round: Boolean = false,
    /** MLA with the name somewhere in the sentence and only the page in the bracket: "(45)". The name is not part of [text]. */
    val pageOnly: Boolean = false,
)

/**
 * What the rest of the document (its reference list, the library) knows, for the readings that are only safe
 * with that knowledge. The default knows nothing and reads as [InText.read] always has; [Matcher.check] fills
 * it in from the list it found.
 */
class ReadHints(
    /**
     * Family names of several words, folded ([Names.fold]): "garcia marquez", "northern rivers health
     * organization". With one of these in front of a bracket the whole name is read, not its last word.
     */
    val families: Set<String> = emptySet(),
    /** When set, an `@name` in prose is a cite key only if this says the key is known. Keys in a pandoc bracket or a \cite are always read. */
    val keyKnown: ((String) -> Boolean)? = null,
    /** When set, the labels of a numbered list: "(1)" and "(2–4)" are then read as citations where they stand like one. */
    val roundNumbers: Set<Int>? = null,
    /** When set, the works of an MLA list: "(Smith 45)" is then read as a citation when Smith wrote one of them. */
    val authorPage: List<Work>? = null,
)

/** Finds the citations in running text, by rule. See the tests for every shape it is meant to read. */
object InText {
    private const val YEAR = """(?:1[5-9]\d\d|20\d\d)"""
    /** [word] matched in either case, letter by letter: JavaScript's patterns (the add-ons) have no "(?i:…)" of a part. */
    private fun anyCase(word: String): String = word.map { c ->
        val up = c.uppercaseChar(); val low = c.lowercaseChar()
        if (up != low) "[$low$up]" else if (c in "\\^$.|?*+()[]{}/") "\\$c" else c.toString()
    }.joinToString("")
    private val particle = "(?:" + Names.PARTICLES.joinToString("|") { anyCase(it) } + ")"

    // One family name as a citation writes it: optional particles, then a capitalised word (hyphens and
    // apostrophes inside), or a run of CJK characters.
    // Hyphens as printers set them count too ("Langland‐Hassan", "Ashton–Jim"), and a particle grown onto its name
    // ("vonHoldt", "deMenocal", "d'Errico").
    private const val HYPHEN = "\\-\u2010\u2011\u2013"
    private val word = """(?:(?:van|von|der|de|del|della|di|da|du|la|le|ter|[dlDLO]['’])(?=\p{Lu}))?\p{Lu}[\p{L}\p{M}'’$HYPHEN]*"""
    private val surname = """(?:$particle\s+)*(?:$word|[\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}]{1,8})"""
    // In a sentence "do" is far more often the English verb than the Portuguese particle ("so do Ferreira and Novak (2020)").
    private val proseParticle = "(?:" + (Names.PARTICLES - "do").joinToString("|") { anyCase(it) } + ")"
    private val proseSurname = """(?:$proseParticle\s+)*(?:$word|[\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}]{1,8})"""

    // Inside a bracket a name may run to several words ("García Márquez", "World Health Organization").
    private val longName = Regex("""^(?:\p{Lu}\.\s*)*(?:$particle\s+)*(?:$word(?:\s+(?:(?:of|for|the|on|de|du|des|für|der|$particle)\s+)*$word){0,5}|[\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}]{1,12})$""")

    private val yearToken = Regex("""(?<![\w.])(?:($YEAR)([a-z])?|n\.\s?d\.|no date|in press|forthcoming|o\.\s?J\.|s\.\s?d\.)(?![\w])""")
    private val leadIn = Regex("""^(?:(?:see also|see|cf\.?|e\.g\.,?|i\.e\.,?|also|vgl\.?|siehe auch|siehe|voir aussi|voir|z\.\s?B\.|but see|compare|as cited in|quoted in|cited in)\s+)+""", RegexOption.IGNORE_CASE)
    private val etAl = Regex("""(?:,?\s*\bet\.?\s+al\b\.?|,?\s+and others|,?\s+and colleagues|,?\s+u\.\s?a\.|\s*(?:ほか|他|ら))\s*,?\s*$""")
    private val joiner = Regex("""\s*(?:,\s*(?:&|and\b|und\b|et\b|y\b)?|&|\band\b|\bund\b|\bet\b|\by\b|・|、)\s*""")

    private val joinedLast = Regex("""(?:&|\b(?:and|und|et|y))\s*[^\s,]+$""")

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
    // (a name starts at the start of a word: "Later Smith" is not "ter Smith", "McDonald" not "Donald")
    private fun leadPattern(name: String) = Regex("""(?<![\p{L}\p{M}'’\-])((?:(?:$name,\s+)*$name,?\s+(?:and|&|und|et)\s+)?$name)(\s+et\.?\s+al\.?,?|\s+and colleagues|\s+and others|ら)?(?:'s|’s)?\s*$""")
    private val narrativeLead = leadPattern(proseSurname)

    private val roundNumbered = Regex("""\((\s*\d{1,3}(?:\s*[-–—]\s*\d{1,3})?(?:\s*[,;]\s*\d{1,3}(?:\s*[-–—]\s*\d{1,3})?)*\s*)\)""")
    private val roundWithPlace = Regex("""\(\s*(\d{1,3})\s*,\s*((?:pp?\.|ch\.|chap\.|sec\.|§|S\.)\s*[^()\[\]]{1,30})\)""")
    // Words a bracketed number belongs to when it is not a citation: "equation (2)", "step (3)", "Table (1)".
    private val numberedThings = setOf(
        "eq", "eqs", "eqn", "equation", "equations", "fig", "figs", "figure", "figures", "table", "tables", "step", "steps", "item", "items",
        "case", "cases", "model", "models", "condition", "conditions", "hypothesis", "hypotheses", "section", "sections", "part", "parts",
        "phase", "stage", "group", "groups", "panel", "panels", "formula", "expression", "definition", "theorem", "lemma", "option", "options",
        "criterion", "criteria", "point", "points", "rule", "rules", "version", "type", "level", "grade", "class", "scheme", "reaction",
        "inequality", "constraint", "assumption", "question", "questions", "aim", "aims", "objective", "example", "note", "line", "lines",
        "page", "pages", "chapter", "appendix", "box", "method", "scenario", "sample", "study", "experiment", "trial", "arm", "category",
        "gleichung", "abbildung", "tabelle", "schritt", "équation", "tableau", "étape", "式", "図", "表",
    )
    private val opensAClause = setOf("and", "or", "und", "oder", "et", "ou", "then", "nor")
    private const val PAGE_RUN = """\d{1,4}(?:\s*[-–—]\s*\d{1,4})?(?:\s*,\s*\d{1,4}(?:\s*[-–—]\s*\d{1,4})?)*"""
    private val pagesAtEnd = Regex("""^(.*?)[\s,]*(?:pp?\.\s*)?($PAGE_RUN)$""")
    private val pagesOnly = Regex("""^(?:pp?\.\s*)?($PAGE_RUN)$""")

    /** Citations as the text alone shows them: every reading that needs no knowledge of the list or the library. */
    fun read(text: String): List<Citation> = read(text, ReadHints())

    /** The same with what the document's list and the library know ([ReadHints]), which lets a few more shapes be read safely and a few be left alone. */
    fun read(text: String, hints: ReadHints): List<Citation> {
        val found = ArrayList<Citation>()
        // In this order: what is claimed first is not read a second time as something else.
        latexCite.findAll(text).forEach { m ->
            val keys = m.groupValues[2]
            val base = m.group(2, latexCite, text).first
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
            // an @name in a sentence is as often somebody's handle as a cite key: with a list or a library to ask, only a known key counts
            if (hints.keyKnown != null && !hints.keyKnown.invoke(m.groupValues[1])) return@forEach
            found += Citation(m.range.first, m.range.last + 1, m.value, CiteKind.KEY, listOf(CiteRef(m.range.first, m.range.last + 1, m.value, CiteKind.KEY, key = m.groupValues[1])), narrative = true)
        }
        numbered.findAll(text).forEach { m ->
            val refs = numbers(m.groupValues[1], m.range.first + 1)
            if (refs.isNotEmpty()) found += Citation(m.range.first, m.range.last + 1, m.value, CiteKind.NUMBERED, refs)
        }
        // "[3, p. 14]": one number and where in the work
        numberedWithPlace.findAll(text).forEach { m ->
            val at = m.group(1, numberedWithPlace, text)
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
        hints.roundNumbers?.let { labels -> roundNumbers(text, labels, found) }
        bracket.findAll(text).forEach { m -> authorDate(text, m, hints)?.let { found += it } }
        // after author–date, so that a bracket with a year in it is never taken for a name and a page
        hints.authorPage?.let { works -> bracket.findAll(text).forEach { m -> if (m.value[0] == '(') authorPage(text, m, works)?.let { found += it } } }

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

    private fun authorDate(text: String, m: MatchResult, hints: ReadHints): Citation? {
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
            val lead = narrativeAuthors(text, m.range.first, hints.families) ?: return null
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
            val moreRx = Regex("""^\s*,\s*($YEAR)([a-z])?(?![\w])""")
            val letterRx = Regex("""^\s*(?:,|&|and)\s*([a-z])(?=\s*(?:[,;&]|and\b|$))""")
            val more = moreRx.find(rest)
            val letter = if (more == null && out.last().suffix.isNotEmpty()) letterRx.find(rest) else null
            if (more != null) {
                val g = more.group(1, moreRx, rest).first
                out += CiteRef(restAt + g, restAt + more.range.last + 1, more.value.substring(g), CiteKind.AUTHOR_DATE, people, cut, more.groupValues[1].toInt(), more.groupValues[2])
                rest = rest.substring(more.range.last + 1); restAt += more.range.last + 1
            } else if (letter != null) {
                val g = letter.group(1, letterRx, rest).first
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
        var t = text.replace('\u00a0', ' ').replace('\u202f', ' ').trim()
        var cut = false
        etAl.find(t)?.let { cut = true; t = t.substring(0, it.range.first).trim() }
        // typed loosely, "smith et al 2019" has no capitals to go by
        val pieces = joiner.split(t).map { it.trim().removeSuffix("'s").removeSuffix("’s") }.filter { it.isNotEmpty() }
        if (pieces.isEmpty()) return null
        val names = ArrayList<String>()
        for ((i, p) in pieces.withIndex()) {
            // "May" and "March" are months alone, and people beside a colleague: "Nowak & May 1992", "May et al. 1973"
            val person = i == pieces.lastIndex && !p.contains(' ') && (cut || (i > 0 && joinedLast.containsMatchIn(t)))
            val name = if (loose && p.none { it.isUpperCase() }) p.split(' ').joinToString(" ") { w -> if (w in Names.PARTICLES) w else w.replaceFirstChar { it.uppercase() } } else p
            if (!longName.matches(name)) return null
            if (!person && (name.lowercase() in notNames || name.split(' ').first().lowercase().let { it in notNames && it != "the" && it !in Names.PARTICLES })) return null
            names += name.replace(Regex("""^(?:\p{Lu}\.\s*)+"""), "")
        }
        return names to cut
    }

    /** The names that lead up to a bracket holding only a year: where they start, who, and whether "et al.". */
    private fun narrativeAuthors(text: String, bracketAt: Int, families: Set<String> = emptySet()): Triple<Int, List<String>, Boolean>? {
        val from = maxOf(0, bracketAt - 160)
        val before = text.substring(from, bracketAt).replace('\u00a0', ' ').replace('\u202f', ' ')
        // A family name of several words ("García Márquez", "Northern Rivers Health Organization") is only read whole
        // when the list or the library has that very name; any other run of capitalised words is a sentence.
        val whole = if (families.isEmpty()) emptyList() else knownRuns(before, families)
        val one = if (whole.isEmpty()) proseSurname else "(?:" + whole.joinToString("|") { Regex.escape(it) } + "|" + proseSurname + ")"
        val lead = if (whole.isEmpty()) narrativeLead else leadPattern(one)
        val m = lead.find(before) ?: return null
        val g = m.groups[1]!!
        val gAt = m.group(1, lead, before)
        var start = from + gAt.first
        var names = ArrayList<String>()
        val listText = g.value
        // walk the list name by name so that a sentence opener caught in front ("However, Smith and Jones") can be cut off
        val each = Regex(one).findAll(listText).toList()
        for (n in each) names += n.value.removeSuffix("'s").removeSuffix("’s")
        var drop = 0
        while (drop < names.size - 1 && names[drop].lowercase() in notNames) drop++
        if (names[drop].lowercase() in notNames) return null
        // an opener can also hide in front of a real name as its first word: "Later Smith" is not read (one word per name here)
        start = from + gAt.first + each[drop].range.first
        names = ArrayList(names.subList(drop, names.size))
        // a CJK name runs into the sentence before it with no space: only the unbroken Han run next to the bracket is the name
        if (names.size == 1 && names[0][0].code > 0x2E7F) {
            val run = names[0].takeLastWhile { Platform.isHan(it) }.takeLast(4)
            if (run.isEmpty()) return null
            start = from + gAt.last + 1 - run.length
            names = arrayListOf(run)
        }
        return Triple(start, names, m.groupValues[2].isNotEmpty())
    }

    /** The stretches of [s] that are, word for word, one of the known family names of several words; longest first. */
    private fun knownRuns(s: String, families: Set<String>): List<String> {
        val words = Regex("""[\p{L}\p{M}'’\-]+""").findAll(s).toList()
        val out = LinkedHashSet<String>()
        for (i in words.indices) {
            if (!words[i].value[0].isUpperCase()) continue
            for (j in minOf(words.size - 1, i + 5) downTo i + 1) {
                val run = s.substring(words[i].range.first, words[j].range.last + 1)
                // one name, not two with something between them
                if (run.any { it in ",;.()[]\n" }) continue
                if (Names.fold(run) in families) { out += run; break }
            }
        }
        return out.sortedByDescending { it.length }
    }

    // ---- MLA: a name and a page ------------------------------------------------------------------------------------

    /**
     * "(Tanaka 14)", "(Brandt and Tanaka 3–5)", "(Okafor et al. 45)", "(Brandt, Ledger 201)", "(Tanaka)" for a
     * whole work, several with semicolons, and "(14)" when the sentence before it names exactly one author of the list. Read only against
     * an MLA list, and only when the name is the family name of a first author in it: a capitalised word and a
     * number in brackets ("(Table 4)", "(May 12)", "(Leeds 2)") is otherwise not a citation.
     */
    private fun authorPage(text: String, m: MatchResult, works: List<Work>): Citation? {
        val inner = m.groupValues[1]
        val base = m.range.first + 1
        fun wrote(first: String) = works.filter { w -> w.authors.firstOrNull()?.let { Names.sameFamily(first, it.family) } == true }

        // the page alone: the name is in the sentence
        pagesOnly.find(inner.trim())?.let { p ->
            val pages = p.groupValues[1]
            // a year in brackets is a year
            if (Regex("""^$YEAR$""").matches(pages)) return null
            val sentence = text.substring(maxOf(0, m.range.first - 300), m.range.first).split(Regex("""(?<=[.!?])\s+|\n""")).last()
            val named = LinkedHashMap<String, String>()
            for (w in works) {
                val family = w.authors.firstOrNull()?.family ?: continue
                val at = Regex("""(?<![\p{L}\p{M}])""" + Regex.escape(family) + """(?![\p{L}\p{M}])""").find(sentence) ?: continue
                named.getOrPut(Names.familyFull(family)) { at.value }
            }
            if (named.size != 1) return null
            val ref = CiteRef(m.range.first, m.range.last + 1, m.value, CiteKind.AUTHOR_PAGE, authors = listOf(named.values.first()), locator = tidyPages(pages))
            return Citation(m.range.first, m.range.last + 1, m.value, CiteKind.AUTHOR_PAGE, listOf(ref), narrative = true, pageOnly = true)
        }

        val refs = ArrayList<CiteRef>()
        for ((off, raw) in splitWithOffsets(inner, ';')) {
            var p = raw
            var prefix = ""
            leadIn.find(p)?.let { prefix = it.value.trim(); p = p.substring(it.value.length) }
            // MLA gives no page for a work cited as a whole: "(Tanaka)". Read only when the names fit a work exactly.
            val cut = pagesAtEnd.find(p)
            val head = cut?.groupValues?.get(1)?.trim() ?: p.trim()
            val pages = cut?.groupValues?.get(2) ?: ""
            if (head.isEmpty()) return null
            var title = ""
            val asNames = citeAuthors(head, loose = false)
            // every name cited is, in order, an author of one work of the list
            var who = asNames?.takeIf { (names, _) -> works.any { w -> names.withIndex().all { (i, n) -> w.authors.getOrNull(i)?.let { Names.sameFamily(n, it.family) } == true } } }
            val comma = head.indexOf(',')
            if (who == null && comma > 0) {
                // "Brandt, Ledger" or "Brandt, “The ledger”": names, then the start of a title of theirs
                val named = citeAuthors(head.substring(0, comma), loose = false)
                val said = head.substring(comma + 1).trim().trim('“', '”', '"', '‘', '’', '\'').trim().trimEnd('.', ',')
                val short = Names.fold(said)
                if (named != null && short.isNotEmpty() && wrote(named.first[0]).any { (Names.fold(it.title) + " ").startsWith("$short ") }) { who = named; title = said }
            }
            // names that fit no work whole, but whose first is a first author of the list: read, and reported as differing
            if (who == null) who = asNames?.takeIf { pages.isNotEmpty() && wrote(it.first[0]).isNotEmpty() } ?: return null
            refs += CiteRef(base + off, base + off + raw.length, raw, CiteKind.AUTHOR_PAGE, authors = who.first, etAl = who.second, prefix = prefix, locator = tidyPages(pages), title = title)
        }
        if (refs.isEmpty()) return null
        return Citation(m.range.first, m.range.last + 1, m.value, CiteKind.AUTHOR_PAGE, refs)
    }

    private fun tidyPages(p: String) = p.replace(Regex("""\s*[-–—]+\s*"""), "–").replace(Regex("""\s*,\s*"""), ", ")

    // ---- numbers -------------------------------------------------------------------------------------------------

    /**
     * "(1)", "(2–4)", "(1, 3)", "(3, p. 14)": numbers in round brackets, for a document whose list is numbered.
     * Round brackets hold many things that are not citations, so each one must stand like a citation: every
     * number is a label of the list, and the bracket is not an item of an enumeration ("(1) cost, (2) time"), not
     * the number of an equation, a figure or a step, not at the start of a line, and not stuck to a word ("f(1)").
     */
    private fun roundNumbers(text: String, labels: Set<Int>, found: MutableList<Citation>) {
        class Seen(val m: MatchResult, val refs: List<CiteRef>, val single: Int?, val opens: Boolean, val beforeWord: Boolean, var ok: Boolean)
        val seen = ArrayList<Seen>()
        fun look(m: MatchResult, refs: List<CiteRef>, single: Int?) {
            if (refs.isEmpty() || refs.any { it.number !in labels }) return
            val lineStart = text.lastIndexOf('\n', m.range.first - 1) + 1
            val line = text.substring(lineStart, m.range.first)
            val before = line.trimEnd()
            val next = text.substring(m.range.last + 1).trimStart(' ', '\t').firstOrNull()
            val beforeWord = next != null && next.isLetter()
            val lastWord = Regex("""([\p{L}]+)\.?$""").find(before)?.groupValues?.get(1)?.lowercase() ?: ""
            // what comes before the bracket when it opens a clause: nothing, a stop, a colon, a comma, "and"
            val opens = before.isEmpty() || before.last() in ":;,.!?" || lastWord in opensAClause
            var ok = true
            if (before.isEmpty()) ok = false                                            // a list item, or an equation's number on its own line
            else if (line.length == before.length && before.last().isLetterOrDigit()) ok = false   // f(1), H(2)
            else if (lastWord in numberedThings) ok = false                             // equation (2), step (3)
            else if (line.contains('=')) ok = false                                     // x = y (1)
            else if (opens && beforeWord) ok = false                                    // "…: (1) cost, (2) time"
            seen += Seen(m, refs, single, opens, beforeWord, ok)
        }
        roundNumbered.findAll(text).forEach { m ->
            val refs = numbers(m.groupValues[1], m.range.first + 1)
            look(m, refs, m.groupValues[1].trim().toIntOrNull())
        }
        roundWithPlace.findAll(text).forEach { m ->
            val at = m.group(1, roundWithPlace, text)
            look(m, listOf(CiteRef(at.first, m.range.last, text.substring(at.first, m.range.last), CiteKind.NUMBERED, number = m.groupValues[1].toInt(), locator = m.groupValues[2].trim())), null)
        }
        // "the reasons are (1) cost, (2) time and (3) trust": the first of a run does not open a clause, the rest do
        val items = seen.filter { it.single != null && it.beforeWord }.sortedBy { it.m.range.first }
        for ((i, s) in items.withIndex()) {
            if (s.single != 1) continue
            val run = arrayListOf(s)
            for (t in items.drop(i + 1)) {
                if (text.substring(run.last().m.range.last, t.m.range.first).contains("\n\n")) break
                if (t.single == run.last().single!! + 1 && t.opens) run += t else if (t.single == run.last().single!! + 1 || t.single == 1) break
            }
            if (run.size >= 2) run.forEach { it.ok = false }
        }
        for (s in seen) if (s.ok) found += Citation(s.m.range.first, s.m.range.last + 1, s.m.value, CiteKind.NUMBERED, s.refs, round = true)
    }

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

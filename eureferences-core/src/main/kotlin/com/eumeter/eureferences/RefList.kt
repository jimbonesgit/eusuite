package com.eumeter.eureferences

/** Where the reference list sits in a document: its heading line, then [bodyStart]..[end] holding the entries. */
data class ReferenceSection(val headingStart: Int, val bodyStart: Int, val end: Int, val heading: String)

/**
 * One entry of a reference list. [raw] is the entry as written (lines joined), always kept: when the rules
 * could not make sense of a shape, the fields of [work] are a best effort and [raw] is the truth. [label] is the
 * number in front of a numbered list's entry. [shape] names the rule that read it ("author-date", "vancouver",
 * "ieee", "mla", "plain"), for the report and for tests.
 */
data class RefEntry(val index: Int, val start: Int, val end: Int, val raw: String, val label: Int?, val work: Work, val shape: String)

/** Finds the reference list in a document and reads its entries, by rule. */
object RefList {
    // Headings that open a reference list, in the family's four languages, compared folded and without numbering.
    private val headings = setOf(
        "references", "reference list", "list of references", "bibliography", "works cited", "literature", "literature cited",
        "cited literature", "references cited", "cited references", "sources", "cited works", "references and notes",
        "références", "references bibliographiques", "références bibliographiques", "bibliographie", "ouvrages cités", "sources citées",
        "literatur", "literaturverzeichnis", "quellen", "quellenverzeichnis", "referenzen", "literaturangaben", "quellenangaben",
        "参考文献", "引用文献", "文献", "参照文献", "参考資料", "引用・参考文献",
    ).map { Names.fold(it) }.toSet()

    // Headings that end it: what commonly follows a reference list.
    private val afterHeadings = setOf(
        "appendix", "appendices", "acknowledgements", "acknowledgments", "supplementary material", "supplementary materials",
        "annexe", "annexes", "remerciements", "anhang", "danksagung", "付録", "謝辞", "notes", "endnotes", "about the author", "about the authors",
    ).map { Names.fold(it) }.toSet()

    private val headingDress = Regex("""^\s*(?:#+\s*)?(?:[*_]{1,3})?\s*(?:(?:\d+(?:\.\d+)*|[IVXLC]+)[.)]?\s+)?(.*?)\s*:?\s*(?:[*_]{1,3})?\s*#*\s*$""")

    private fun headingName(line: String): String {
        if (line.isBlank() || line.trim().length > 60) return ""
        var name = headingDress.find(line)?.groupValues?.get(1) ?: line
        // "Appendix A", "Appendix: tables" still end the list
        name = Names.fold(name)
        return name
    }

    /**
     * The reference list of a whole document, or null when no heading announces one. The last such heading wins: a
     * table of contents names the list too, and the list itself comes after everything that mentions it.
     */
    fun find(text: String): ReferenceSection? {
        var best: ReferenceSection? = null
        var pos = 0
        val lines = text.split('\n')
        val starts = IntArray(lines.size)
        for (i in lines.indices) { starts[i] = pos; pos += lines[i].length + 1 }
        for (i in lines.indices) {
            val name = headingName(lines[i])
            if (name.isEmpty() || name !in headings) continue
            val bodyStart = minOf(text.length, starts[i] + lines[i].length + 1)
            var end = text.length
            for (j in i + 1 until lines.size) {
                val n = headingName(lines[j])
                if (n.isNotEmpty() && (n in afterHeadings || n.substringBefore(' ') in afterHeadings) && lines[j].trim().length <= 40 && !Regex("""\d{4}""").containsMatchIn(lines[j])) { end = starts[j]; break }
            }
            if (text.substring(bodyStart, end).isNotBlank()) best = ReferenceSection(starts[i], bodyStart, end, lines[i].trim())
        }
        return best
    }

    private val labelStart = Regex("""^\s*(?:\[(\d{1,3})\]|\(?(\d{1,3})[.)])\s+(?=\S)""")
    private val bullet = Regex("""^\s*[-•*·]\s+""")
    private val looksLikeStart = Regex("""^(?:\p{Lu}[\p{L}\p{M}'’\-]+(?:\s\p{L}[\p{L}\p{M}'’\-]+){0,2},\s*\p{Lu}|\p{Lu}[\p{L}\p{M}'’\-]+\s\p{Lu}{1,3}[,.]|(?:\p{Lu}\.\s?)+\p{Lu}[\p{L}\p{M}'’\-]+[,.])""")

    /** The entries of [section], each with where it sits in [text]. */
    fun entries(text: String, section: ReferenceSection): List<RefEntry> {
        // every line of the list with its offset
        class Line(val at: Int, val s: String)
        val lines = ArrayList<Line>()
        var pos = section.bodyStart
        for (l in text.substring(section.bodyStart, section.end).split('\n')) { lines += Line(pos, l.trimEnd('\r')); pos += l.length + 1 }
        val full = lines.filter { it.s.isNotBlank() }
        if (full.isEmpty()) return emptyList()

        fun indented(s: String) = s.startsWith("  ") || s.startsWith("\t")
        val labelled = labelStart.containsMatchIn(full.first().s)
        val hanging = !labelled && full.zipWithNext().any { (a, b) -> !indented(a.s) && indented(b.s) }
        val blanks = lines.dropWhile { it.s.isBlank() }.dropLastWhile { it.s.isBlank() }.any { it.s.isBlank() }
        val wrapped = full.maxOf { it.s.length } <= 100

        // How an entry starts depends on how the list was laid out; the four layouts people actually produce:
        val groups = ArrayList<ArrayList<Line>>()
        var afterBlank = true
        for (l in lines) {
            if (l.s.isBlank()) { afterBlank = true; continue }
            val prev = groups.lastOrNull()?.lastOrNull()
            val starts = when {
                groups.isEmpty() -> true
                // 1. numbered or bracketed labels: a label starts an entry, everything else continues one
                labelled -> labelStart.containsMatchIn(l.s)
                // 2. hanging indent: a line at the margin starts an entry
                hanging -> !indented(l.s)
                // 3. hard-wrapped blocks with blank lines between: a blank line starts an entry, and so does a line
                //    that begins like one after a line that ended like one (a stray missing blank)
                blanks && wrapped -> afterBlank || (prev != null && Regex("""[.)\]]\s*$|https?://\S+$""").containsMatchIn(prev.s) && looksLikeStart.containsMatchIn(l.s) && Regex("""\d{4}""").containsMatchIn(l.s))
                // 4. one paragraph per entry, as a word processor gives it
                else -> true
            }
            if (starts) groups += arrayListOf(l) else groups.last() += l
            afterBlank = false
        }

        return groups.mapIndexed { i, g ->
            val first = g.first()
            val lead = first.s.length - first.s.trimStart().length
            val start = first.at + lead
            val end = g.last().at + g.last().s.trimEnd().length
            val raw = g.joinToString(" ") { it.s.trim() }.replace(Regex("""(\p{L})-\s+(?=\p{Ll})"""), "$1-")
            val p = parse(raw)
            RefEntry(i, start, end, raw, p.label, p.work, p.shape)
        }
    }

    class Parsed(val work: Work, val shape: String, val label: Int?)

    private const val YEAR = """(?:1[5-9]\d\d|20\d\d)"""
    private const val PAGES = """[A-Za-z]?\d+[A-Za-z]?(?:\s*[-–—]+\s*[A-Za-z]?\d+[A-Za-z]?)?"""
    private val doiRe = Regex("""(?:https?://(?:dx\.)?doi\.org/|\b[Dd][Oo][Ii]:?\s*)?($DOI)""")
    private val urlRe = Regex("""https?://[^\s<>"]+""")
    private val urlDress = Regex("""\s*(?:\[online\]\.?|\[internet\]|\[cited [^\]]*\]|available (?:at|from):?|retrieved (?:[\w ,]+ )?from:?|abgerufen von|disponible sur|accessed:? [\w ,.]+$|\((?:last )?accessed:? [^)]*\)|\[accessed:? [^\]]*\])""", RegexOption.IGNORE_CASE)
    private val vancouver = Regex("""(?<![\w])($YEAR)([a-z])?(?:\s+\p{L}{3,9}\.?(?:\s+\d{1,2})?)?\s*;\s*(\d+[A-Za-z]?)\s*(?:\(([^)]{1,14})\))?\s*:\s*($PAGES)""")
    private val yearAny = Regex("""(?<![\w/.\-])($YEAR)([a-z])?(?![\w/\-])""")
    /** "No date" as lists say it: n. d., s. d. (sans date), o. J. (ohne Jahr), s. f., 発行年不明. */
    private const val NODATE = """n\.\s?d\.|no date|s\.\s?d\.|sans date|o\.\s?J\.|ohne Jahr|s\.\s?f\.|s\.\s?a\.|発行年不明|出版年不明"""
    private val earlyYear = Regex("""[(（]\s*(?:($YEAR)([a-z])?|$NODATE|in press|forthcoming|à paraître|sous presse|im Druck|im Erscheinen|印刷中)(?:[,/年][^)）]*)?[)）]|(?<![\w/\-])(?:($YEAR)([a-z])?|n\.\s?d\.)(?=[.,:]?\s|[.,:]?$)""")
    private val authorWords = (Names.PARTICLES + setOf("u", "e", "dir", "dirs", "coord", "coords", "comp", "trad", "trans", "éd", "éds", "hrsgg", "hg", "übers", "and", "und", "et", "al", "y", "eds", "ed", "hrsg", "others", "of", "for", "the", "on", "in", "für")).toSet()
    /** "2nd ed.", "2e éd.", "2., überarb. Aufl.", "第2版" with whatever stands around it. */
    private const val EDITION = """(\d+)(?:st|nd|rd|th|re|er|e|ème|\.)?,?\s*(?:(?:\p{Ll}[\p{L}\-]*\.?|und|et|and)[ ,]+){0,4}?(?:ed|edn|edition|Aufl|Auflage|éd|édition)\b\.?"""
    private val edition = Regex("""[(,\[]?\s*(?:\b$EDITION|第?(\d+)版)\s*[)\]]?""")
    /** One in brackets is taken out before the title is looked for: the full stops of "(3., vollst. überarb. Aufl.)" end no title. */
    private val inBrackets = Regex("""\s*[(\[]\s*(?:$EDITION|第?(\d+)版)\s*[)\]]""")
    private fun MatchResult.number() = groupValues[1].ifEmpty { groupValues[2] }

    /**
     * WHAT STANDS IN BRACKETS AFTER A TITLE AND IS NO PART OF IT (the eighth walk, 7): the edition and the volume of a book,
     * "(2e éd., vol. 3)", "(3. Aufl., Bd. 2)", "（第2版）", and what kind of work it is, "[Thèse de doctorat, Université de
     * Nantes]", "[Dissertation, Universität Kiel]". Taken out before the title is looked for: the full stops and commas in
     * them end no title, and the brackets are nobody's publisher.
     */
    private class Aside(val rest: String, val edition: String = "", val volume: String = "", val thesis: String? = null)
    /** What an edition's statement goes on to say of it: "3e édition revue et augmentée", "2nd ed., revised and enlarged". Never the volume that may follow. */
    private const val EDITION_MORE = """(?:[ ,]+(?!(?:[Vv]ol(?:ume)?|[Tt]ome|Bd|[Tt])\b)\p{Ll}[\p{L}\-]*\.?){0,6}"""
    /** An edition that has no number: "Rev. ed.", "Nouvelle édition", "Neue Aufl.", "改訂版", "増補新版". */
    private const val EDITION_NAMED = """(?:\p{Lu}[\p{L}\-]*\.?[ ,]+){1,3}(?:ed|edn|edition|Aufl|Auflage|éd|édition)\b\.?""" + EDITION_MORE + """|[\p{Script=Han}]{1,6}版"""
    private val bookAside = Regex("""\s*[(\[（［]\s*(?:(?:$EDITION$EDITION_MORE|第?(\d+)版|($EDITION_NAMED))\s*[,;，、]?\s*)?(?:(?:[Vv]ol(?:ume)?\.?|Bd\.|[Tt]\.|[Tt]ome)\s*(\d+[A-Za-z]?)|第?(\d+)巻)?\s*[)\]）］]""")
    private val thesisAside = Regex("""\s*[\[［]\s*((?:Unpublished |Unveröffentlichte )?(?:Thèse|[Dd]octoral dissertation|[Dd]octoral thesis|[Mm]aster's thesis|[Mm]aster’s thesis|Mémoire|Dissertation|Doctoral dissertation|Doctoral thesis|PhD thesis|Ph\.D\. thesis|Master's thesis|Master’s thesis|Masterarbeit|Habilitationsschrift|Diplomarbeit|Tesis|博士論文|修士論文)[^\]］]{0,160})[\]］]""")
    private fun asides(from: String): Aside {
        var rest = from; var ed = ""; var vol = ""; var thesis: String? = null
        // (THE WHOLE BRACKET IS THE EDITION'S, whatever more it says of it, and also where it has no number: "(3e édition revue et augmentée)"
        // left "revue et augmentée)" in the title, and "（改訂版）" went to the publisher: the ninth walk, 6)
        bookAside.findAll(rest).firstOrNull { m -> (1..5).any { m.groupValues[it].isNotEmpty() } }?.let { m -> ed = m.groupValues[1].ifEmpty { m.groupValues[2] }.ifEmpty { m.groupValues[3].trim() }; vol = m.groupValues[4].ifEmpty { m.groupValues[5] }; rest = rest.removeRange(m.range) }
        thesisAside.find(rest)?.let { m -> thesis = m.groupValues[1].trim(); rest = rest.removeRange(m.range) }
        return Aside(rest, ed, vol, thesis)
    }
    /** [w] with what its [Aside] said: a volume it has none of yet; a thesis is one, and the school it was written at is who gave it out. */
    private fun Work.with(a: Aside): Work {
        var x = if (a.volume.isNotEmpty() && volume.isEmpty()) copy(volume = a.volume) else this
        a.thesis?.let { t -> val school = t.split(',', '，', limit = 2).getOrElse(1) { "" }.trim(); x = x.copy(type = "thesis", publisher = school.ifEmpty { x.publisher }) }
        return x
    }

    /** "DURAND Claire, La mer inventée, Paris, Éditions du Rivage, 2019, 250 p.": the French way, the family name in capitals and every part closed by a comma. */
    private const val FRENCH_NAME = """\p{Lu}[\p{Lu}'’\-]+(?:\s+\p{Lu}[\p{Lu}'’\-]+)*\s+\p{Lu}[\p{Ll}\p{M}][\p{L}\p{M}.\-]*(?:\s+\p{Lu}[\p{Ll}\p{M}.][\p{L}\p{M}.\-]*)?"""
    private val FRENCH = Regex("""^($FRENCH_NAME(?:(?:\s*,\s*|\s+et\s+|\s+&\s+)$FRENCH_NAME)*)\s*(\((?:dir|éd|éds|eds?|coord)\.?\))?\s*,\s+(.+)$""")
    private fun readFrench(body: String): Work? {
        val m = FRENCH.find(body) ?: return null
        if (m.groupValues[3].any { it in "«»“”\"" } || Regex("""[.?!]\s+\p{Lu}""").containsMatchIn(m.groupValues[3].replace(Regex("""\b(?:éd|coll|vol|t|p|n°)\.\s"""), " "))) return null
        val people = m.groupValues[1].split(Regex("""\s*,\s*|\s+et\s+|\s+&\s+""")).map { n -> val given = Regex("""\s+(\p{Lu}[\p{Ll}\p{M}.].*)$""").find(n)!!; Person(n.substring(0, given.range.first).trim().lowercase().split(' ').joinToString(" ") { p -> p.split('-').joinToString("-") { it.replaceFirstChar(Char::uppercase) } }, given.groupValues[1].trim()) }
        var parts = m.groupValues[3].split(Regex(""",\s+""")).map { it.trim().trimEnd('.') }.filter { it.isNotEmpty() }
        var ed = ""; var vol = ""
        parts = parts.filter { p -> when {
            Regex("""^\d+\s*p$""").matches(p) || p.startsWith("coll.") || p.startsWith("ISBN") -> false     // how many pages it has, its series: not kept
            Regex("""^$EDITION$""").matches(p) -> { ed = Regex("""^\d+""").find(p)!!.value; false }
            Regex("""^(?:vol|t)\.\s*\d+$""").matches(p) -> { vol = Regex("""\d+""").find(p)!!.value; false }
            else -> true } }
        if (parts.size < 2) return null
        fun place(p: String) = p.length <= 40 && p[0].isUpperCase() && p.none { it.isDigit() } && p.split(' ').size <= 4
        val w = Work(authors = if (m.groupValues[2].isEmpty()) people else emptyList(), editors = if (m.groupValues[2].isEmpty()) emptyList() else people, edition = ed, volume = vol, type = "book")
        return if (parts.size >= 3 && place(parts[parts.size - 2])) w.copy(title = tidyTitle(parts.dropLast(2).joinToString(", ")), place = parts[parts.size - 2], publisher = parts.last())
        else w.copy(title = tidyTitle(parts.dropLast(1).joinToString(", ")), publisher = parts.last())
    }
    private val quoteOpen = "“\"«‘'「『"
    private val quoteClose = mapOf('“' to "”\"", '"' to "\"”", '«' to "»", '‘' to "’'", '\'' to "'’", '「' to "」", '『' to "』")

    /** One entry read into fields. Never fails: an unknown shape gives what could be found. */
    fun parse(entry: String): Parsed {
        var s = entry.trim()
        var label: Int? = null
        labelStart.find(s)?.let { label = (it.groupValues[1].ifEmpty { it.groupValues[2] }).toIntOrNull(); s = s.substring(it.range.last + 1) }
        s = bullet.replace(s, "")

        // The DOI and the link are found first and taken out: their dots and digits confuse every rule after them.
        var doi = ""
        doiRe.find(s)?.let { m ->
            doi = bareDoi(m.groupValues[1].trimEnd('.', ',', ';', ')', ']'))
            s = s.removeRange(m.range)
        }
        var url = ""
        urlRe.find(s)?.let { m -> url = m.value.trimEnd('.', ',', ';', ')', ']'); s = s.removeRange(m.range) }
        s = urlDress.replace(s, "")
        s = s.replace(Regex("""\s+"""), " ").trim().trimEnd(',', ';', ':').trim()

        val got = readVancouver(s) ?: readAuthorDate(s) ?: readQuoted(s) ?: readPlain(s)
        return Parsed(got.first.copy(doi = doi, url = url), got.second, label)
    }

    // "Smith JA, Jones B. Title. J Abbrev. 2019;12(3):45-67."
    private fun readVancouver(s: String): Pair<Work, String>? {
        val m = vancouver.find(s) ?: return null
        val head = s.substring(0, m.range.first).trim().trimEnd('.')
        val namesEnd = authorsEnd(head)
        val parts = if (namesEnd > 0) listOf(head.substring(0, namesEnd)) + sentences(head.substring(namesEnd + 1)) else sentences(head)
        if (parts.isEmpty()) return null
        val (authors, cut) = Names.parseList(parts[0])
        val title = if (parts.size >= 3) parts.subList(1, parts.size - 1).joinToString(". ") else parts.getOrElse(1) { "" }
        val journal = if (parts.size >= 3) parts.last() else ""
        return Work(
            type = "article", authors = authors, etAl = cut, year = m.groupValues[1].toInt(), yearSuffix = m.groupValues[2],
            title = title.trim(), container = journal.replace(Regex("""\s*\[Internet\]"""), "").trim(), volume = m.groupValues[3], issue = m.groupValues[4], pages = pages(m.groupValues[5]),
        ) to "vancouver"
    }

    // APA, Harvard, Chicago author-date: the year comes straight after the names.
    private fun readAuthorDate(s: String): Pair<Work, String>? {
        val y = earlyYear.find(s) ?: return null
        val before = s.substring(0, y.range.first).trim()
        if (before.isEmpty() || before.length > 500) return null
        // What stands before the year must be names and nothing else: no digits, no quotes, no sentence that ends in
        // an ordinary word, and no small words beyond the ones names are joined with.
        if (!namesOnly(before)) return null
        val (authors, cut) = Names.parseList(before)
        if (authors.isEmpty()) return null
        val year = (y.groupValues[1].ifEmpty { y.groupValues[3] }).toIntOrNull()
        val suffix = y.groupValues[2].ifEmpty { y.groupValues[4] }
        var rest = s.substring(y.range.last + 1).trim().trimStart('.', ',', ':', '。', '，', '、').trim()

        val aside = asides(rest); rest = aside.rest
        var ed = aside.edition
        val (title0, after0) = takeTitle(rest)
        var title = title0
        rest = after0
        edition.find(title)?.let { if (ed.isEmpty()) ed = it.number(); title = title.removeRange(it.range).trim() }
        var w = Work(authors = authors, etAl = cut, year = year, yearSuffix = suffix, title = tidyTitle(title), edition = ed)
        w = readAfterTitle(w, rest).with(aside)
        return w to "author-date"
    }

    private fun namesOnly(before: String): Boolean {
        val names = before.trimEnd('.', ',').replace(Regex("""[(\[（]\s*(?:${Names.ROLES})\.?\s*[)\]）]|\b(?:[Ee]ds?|[Hh]rsgg?|[Hh]g|[Dd]irs?|[Cc]oords?)\.|\bu\.(?=\s)"""), "")
        if (!Regex("""^[\p{L}\p{M}\s.,;&'’\-·・、，；＆()（）\[\]ー々/]+$""").matches(before)) return false
        if (Regex("""\p{Ll}{2}\.\s""").containsMatchIn(names.replace(Regex("""\bet\.? al\.|\b[JS]r\."""), ""))) return false
        return names.split(Regex("""[\s,;.&()]+""")).none { w -> w.isNotEmpty() && w[0].isLowerCase() && w.lowercase() !in authorWords }
    }

    // IEEE and MLA put the title in double quotes after the names; the year comes late.
    private fun readQuoted(s: String): Pair<Work, String>? {
        val open = s.indexOfFirst { it in "“\"«「" }
        if (open < 0 || open > 400) return null
        val close = closing(s, open)
        if (close < 0) return null
        val before = s.substring(0, open).trim().trimEnd(',', '.', ':').trim()
        if (before.isNotEmpty() && !namesOnly(before)) return null
        val (authors, cut) = Names.parseList(before)
        val title = tidyTitle(s.substring(open + 1, close))
        var rest = s.substring(close + 1).trim().trimStart('.', ',').trim()
        val year = yearAny.findAll(rest).lastOrNull()
        val ieee = Regex("""^\p{Lu}\.""").containsMatchIn(before) || s.substring(open + 1, close).trimEnd().endsWith(",")
        var w = Work(authors = authors, etAl = cut, title = title, year = year?.groupValues?.get(1)?.toInt(), yearSuffix = year?.groupValues?.get(2) ?: "")
        // the year, and the month in front of it, are not part of the journal's name
        if (year != null) {
            val month = Regex("""\b(?:Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|June?|July?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\.?\s+(?:\d{1,2},?\s+)?$""").find(rest.substring(0, year.range.first))
            rest = rest.removeRange((month?.range?.first ?: year.range.first)..year.range.last)
        }
        w = readAfterTitle(w, rest.replace(Regex("""\s+,"""), ",").replace(Regex(""",\s*,"""), ",").replace(Regex("""^[Ii]n:?\s+(?=\p{Lu})"""), ""), alreadyChapter = Regex("""^[Ii]n:?\s""").containsMatchIn(rest))
        return w to (if (ieee) "ieee" else "mla")
    }

    // Everything else: names, a full stop, a title, a full stop, the rest; the year wherever it is.
    private fun readPlain(s: String): Pair<Work, String> {
        val year = yearAny.findAll(s).lastOrNull()
        var body = if (year != null) s.removeRange(year.range.first, year.range.last + (if (s.getOrNull(year.range.last + 1) == '年') 2 else 1)).trimEnd('，', '、', '。') else s
        body = body.replace(Regex("""\s+"""), " ").replace(Regex("""[;,]\s*(?=[.]|$)"""), "").trim()
        readFrench(body.replace(Regex(""",\s*,"""), ","))?.let { w -> return w.copy(year = year?.groupValues?.get(1)?.toInt(), yearSuffix = year?.groupValues?.get(2) ?: "") to "plain" }
        var authorsText = ""
        var rest = body
        // IEEE writes a book as "J. A. Smith, Title of Book. City: Publisher, 2019": the names end at a comma
        val ieeeBook = Regex("""^((?:\p{Lu}\.[\s\-]?)+[\p{L}\p{M}'’\- ]+?(?:,\s*(?:and\s+)?(?:\p{Lu}\.[\s\-]?)+[\p{L}\p{M}'’\- ]+?)*(?:,?\s+and\s+(?:\p{Lu}\.[\s\-]?)+[\p{L}\p{M}'’\- ]+?)?),\s+(?!and\b)(?!\p{Lu}\.)(.+)$""").find(body)
        if (ieeeBook != null) {
            authorsText = ieeeBook.groupValues[1]; rest = ieeeBook.groupValues[2]
        } else if (NAMED.find(body)?.let { m -> namesOnly(m.groupValues[1]) && (',' in m.groupValues[1] || roles.containsMatchIn(m.groupValues[1])) } == true) {
            // "Weber, A. (Hrsg.): Die Küste. Hamburg: Verlag, 2013": a German list ends the names with a colon
            NAMED.find(body)!!.let { authorsText = it.groupValues[1]; rest = it.groupValues[2] }
        } else if (EDITED.find(body)?.let { namesOnly(it.groupValues[1]) } == true) {
            EDITED.find(body)!!.let { authorsText = it.groupValues[1]; rest = it.groupValues[2] }
        } else if (EASTERN.find(body)?.let { namesOnly(it.groupValues[1]) } == true) {
            EASTERN.find(body)!!.let { authorsText = it.groupValues[1]; rest = it.groupValues[2] }
        } else {
            val cut = authorsEnd(body)
            if (cut > 0) { authorsText = body.substring(0, cut); rest = body.substring(cut + 1).trim() }
        }
        val (authors, etAl) = if (authorsText.isEmpty()) emptyList<Person>() to false else Names.parseList(authorsText)
        val aside = asides(rest); rest = aside.rest
        var ed = aside.edition
        val (title0, after) = takeTitle(rest)
        var title = title0
        var tail = after
        edition.find(title)?.let { if (ed.isEmpty()) ed = it.number(); title = title.removeRange(it.range).trim() }
        edition.find(tail)?.let { if (ed.isEmpty()) ed = it.number(); tail = tail.removeRange(it.range).trim().trimStart('.', ',', '，', '、').trim() }
        var w = Work(authors = authors, etAl = etAl, year = year?.groupValues?.get(1)?.toInt(), yearSuffix = year?.groupValues?.get(2) ?: "", title = tidyTitle(title), edition = ed)
        w = readAfterTitle(w, tail).with(aside)
        return w to (if (ieeeBook != null) "ieee" else "plain")
    }

    /** "田中弘編『岸辺の地図』港出版": the names stand right before the title's mark. */
    private val EASTERN = Regex("""^([\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}\s・、，ー々]{2,80}?)[，、。]?\s*(?=[『「])(.+)$""")
    private val NAMED = Regex("""^([^:]{3,200}):\s+(.+)$"""); private val EDITED = Regex("""^(.{2,200}?[(\[（]\s*(?:${Names.ROLES})\.?\s*[)\]）])\.?\s*(?=[\p{Lu}\p{Lo}“"«„『「])(.+)$"""); private val roles = Regex("""[(\[（]\s*(?:${Names.ROLES})\.?\s*[)\]）]""")

    /** Where the names of a plain entry end: the first full stop that does not belong to an initial. */
    private fun authorsEnd(s: String): Int {
        var i = s.indexOf(". ")
        while (i >= 0) {
            val tok = s.substring(0, i).substringAfterLast(' ').substringAfterLast('.').substringAfterLast('-')
            val initial = tok.length == 1 && tok[0].isUpperCase()
            if (!initial) return i
            // after an initial the names go on if what follows is another name part: an initial, or a word closed by a comma or "and"
            val next = s.substring(i + 2).split(' ').filter { it.isNotEmpty() }
            val a = next.getOrElse(0) { "" }
            // ("J. Smith. Title": written given name first, the word after an initial is always still the name)
            val givenFirst = Regex("""^\p{Lu}\.""").containsMatchIn(s)
            val goesOn = Regex("""^(?:\p{Lu}\.)+,?$""").matches(a) || a == "and" || a == "&" || givenFirst
            if (!goesOn) return i
            i = s.indexOf(". ", i + 1)
        }
        return -1
    }

    /** The title at the start of [rest] and what follows it. A quoted title ends at its quote, a plain one at its full stop. */
    private fun takeTitle(rest: String): Pair<String, String> {
        if (rest.isEmpty()) return "" to ""
        if (rest[0] in quoteOpen) {
            val close = closing(rest, 0)
            if (close > 0) return rest.substring(1, close) to rest.substring(close + 1).trim().trimStart('.', ',', '。', '，', '、', '．').trim()
        }
        // a full stop, question or exclamation mark after a real word, followed by the start of something new
        val m = Regex("""(?<=[^\s.]{2}[.?!]|\)[.])\s+(?=[\p{Lu}\p{N}“"‘(\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}『「«„])|(?<=[。．])\s*(?=\S)""").find(rest)
        if (m == null) return rest.trimEnd('.') to ""
        return rest.substring(0, m.range.first) to rest.substring(m.range.last + 1).trim()
    }

    private fun closing(s: String, open: Int): Int {
        val ends = quoteClose[s[open]] ?: return -1
        var i = open + 1
        while (i < s.length) {
            if (s[i] in ends) {
                // an apostrophe inside a word ("Darwin's") is not the end of a single-quoted title
                val apostrophe = (s[i] == '\'' || s[i] == '’') && i + 1 < s.length && s[i + 1].isLetter() && s[i - 1].isLetter()
                if (!apostrophe) return i
            }
            i++
        }
        return -1
    }

    private fun tidyTitle(t: String): String = t.trim().trimEnd(',', ' ', '。', '．').let { if (it.endsWith(".") && !it.endsWith("...")) it.dropLast(1) else it }.trim()

    private fun pages(p: String): String {
        val range = p.replace(Regex("""\s*[-–—]+\s*"""), "–")
        // "101–28" is 101–128 written short, as Vancouver does
        val m = Regex("""^(\d+)–(\d+)$""").find(range) ?: return range
        val a = m.groupValues[1]; val b = m.groupValues[2]
        return if (b.length < a.length) a + "–" + a.substring(0, a.length - b.length) + b else range
    }

    // The ways a journal's numbers are written, most telling first.
    private val numberShapes = listOf(
        // vol. 12, no. 3, pp. 45–67   (IEEE, MLA, some Harvard)
        Regex("""[,.]?\s*\b(?:[Vv]ol(?:ume)?\.?|Bd\.|Jg\.|t\.)\s*(\d+[A-Za-z]?)(?:\s*[,(]?\s*(?:[Nn]o\.?|[Ii]ssue|Nr\.|n°|H\.)\s*([\w\-–/]+)\)?)?(?:\s*,\s*(?:pp?|S)\.\s*($PAGES))?"""),
        // n° 4, p. 12-30   H. 3, S. 45–67   (a journal that counts its numbers alone)
        Regex("""[,.]?\s*()\b(?:[Nn]o\.|n°|Nr\.|H\.)\s*([\d\-–/]+)\s*,\s*(?:pp?|S)\.\s*($PAGES)"""),
        // 12(3), 45–67   12 (3): 45–67   12(3), pp. 45–67   (APA, Chicago, Harvard)
        Regex("""[,.]?\s+(\d+[A-Za-z]?)\s*\(([^)]{1,14})\)\s*[,:]\s*(?:pp?\.\s*)?($PAGES)"""),
        // 12, no. 3 (2019): 45–67 — the year is already gone, its brackets may remain
        Regex("""[,.]?\s+(\d+[A-Za-z]?)\s*,\s*[Nn]o\.\s*([\w\-–/]+)\s*(?:\(\s*\))?\s*[,:]\s*(?:pp?\.\s*)?($PAGES)"""),
        // 12(3)   with no pages
        Regex("""[,.]?\s+(\d+[A-Za-z]?)\s*\(([^)]{1,14})\)()(?=[.,;]?\s*$)"""),
        // 12, 45–67   12: 45–67
        Regex("""[,.]?\s+(\d+[A-Za-z]?)()\s*[,:]\s*(?:pp?\.\s*)?($PAGES)(?=[.,;]?\s*$)"""),
        // 第5巻第2号，pp. 10-22   5巻2号, 10-22頁
        Regex("""[,.，、．。]?\s*第?\s*(\d+)\s*巻(?:\s*[,，、]?\s*第?\s*([\d\-–/]+)\s*号)?(?:\s*[,，、.．]?\s*(?:pp?\.\s*)?($PAGES)\s*頁?)?"""),
        // pp. 45–67 alone
        Regex("""()()[,.]?\s*\(?\b(?:pp?|S)\.\s*($PAGES)\)?"""),
    )

    /** What follows the title: a journal with its numbers, a book a chapter sits in, or a publisher. */
    private fun readAfterTitle(w0: Work, after: String, alreadyChapter: Boolean = false): Work {
        var w = w0
        var rest = after.trim().trimEnd('.').trim()
        // "2nd edn." between the title and the publisher
        Regex("""^[(\[]?(?:$EDITION|第?(\d+)版)\s*[)\]]?[.,:;，、。]?\s*""").find(rest)?.let { if (w.edition.isEmpty()) w = w.copy(edition = it.number()); rest = rest.substring(it.range.last + 1).trim() }
        if (rest.isEmpty()) return w.copy(type = "book".takeIf { w.title.isNotEmpty() } ?: "")
        // a chapter: "In A. Editor (Ed.), Book title (pp. 12–34). Publisher."
        val chapter = Regex("""^(?:[Ii]n|[Dd]ans|[Ee]n)\s*:?\s+(?=[\p{Lu}“"«„])(.*)$""").find(rest)
        if (chapter != null || alreadyChapter) {
            var body = chapter?.groupValues?.get(1) ?: rest
            // a German list says "In:" of a journal too: a volume or a year's run tells it from a book
            if (Regex("""\b(?:Jg|Bd|H|Heft)\.\s*\d""").containsMatchIn(body) && !roles.containsMatchIn(body)) return readAfterTitle(w, body)
            val ed = Regex("""^(.{3,200}?)[,]?\s*(?:[(\[（]\s*(?:${Names.ROLES})\.?\s*[)\]）]|\b(?:editors?|[Ee]ds?\.?|[Hh]rsgg?\.|[Hh]g\.|[Dd]irs?\.))[,.:]?\s+""").find(body)
            if (ed != null) { w = w.copy(editors = Names.parseList(ed.groupValues[1]).first); body = body.substring(ed.range.last + 1) }
            val pp = Regex("""[,.]?\s*\(?\b(?:pp?|S)\.\s*($PAGES)\)?""").find(body)
            var book = body
            var tail = ""
            if (pp != null) {
                book = body.substring(0, pp.range.first); tail = body.substring(pp.range.last + 1); w = w.copy(pages = pages(pp.groupValues[1]))
                // Vancouver ("In: …") puts the publisher between the book and the pages
                if (tail.isBlank() && Regex("""^[Ii]n:""").containsMatchIn(rest)) { val cut = takeTitle(book); book = cut.first; tail = cut.second }
            }
            else { val cut = takeTitle(body); book = cut.first; tail = cut.second }
            edition.find(book)?.let { w = w.copy(edition = it.number()); book = book.removeRange(it.range) }
            w = w.copy(type = "chapter", container = tidyTitle(book.trim().trim('“', '”', '"')))
            return publisher(w, tail)
        }
        for (shape in numberShapes) {
            val m = shape.find(rest) ?: continue
            // the full stop that ends "J. Coast. Stud." is part of the name; the one after "Memory Quarterly." is not
            val journal = rest.substring(0, m.range.first).trim().trimEnd(',', ';', ':', '，', '、').trim().removeSurrounding("『", "』").removeSurrounding("「", "」").let { j -> if (j.endsWith(".") && !Regex("""\p{L}\.\s""").containsMatchIn(j)) j.trimEnd('.', ',', ' ') else j }
            // numbers with no journal before them belong to something else (a report number, a street)
            if (journal.isEmpty() && shape !== numberShapes.last()) continue
            w = w.copy(volume = m.groupValues[1], issue = m.groupValues[2], pages = pages(m.groupValues[3]))
            return if (journal.isEmpty()) w else w.copy(type = "article", container = journal)
        }
        return publisher(w, rest)
    }

    private val JOURNAL = Regex("(?:雑誌|学会誌|会誌|誌|紀要|論集|論叢|学報|会報|年報|月報|研究|ジャーナル)$")
    /** "City: Publisher" or just "Publisher"; a lone italic-less journal name cannot be told from a publisher and lands here too. */
    private fun publisher(w: Work, text: String): Work {
        val t = text.trim().trim('.', ',', ';', ' ', '(', ')')
        if (t.isEmpty()) return if (w.type.isEmpty()) w.copy(type = "book") else w
        // a journal alone, in Japanese: its name says that it is one
        val named = t.removeSurrounding("『", "』"); if (JOURNAL.containsMatchIn(named) && ':' !in named && '：' !in named) return w.copy(type = "article", container = named)
        val colon = t.indexOf(": ")
        val out = if (colon > 0) w.copy(place = t.substring(0, colon).trim(), publisher = t.substring(colon + 2).trim().trimEnd(',', ';'))
        else w.copy(publisher = t.trimEnd(',', ';'))
        return if (out.type.isEmpty()) out.copy(type = "book") else out
    }

    /** Sentences of a Vancouver head: split at full stops that follow a word, not an initial. */
    private fun sentences(s: String): List<String> =
        s.split(Regex("""(?<=[^\s.]{2}[.?!])\s+""")).map { it.trim().trimEnd('.') }.filter { it.isNotEmpty() }
}

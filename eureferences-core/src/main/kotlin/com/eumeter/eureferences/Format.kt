package com.eumeter.eureferences

/** The styles the program writes. [numeric] styles cite by number in order of first mention. */
enum class Style(override val label: String, override val numeric: Boolean) : Hand {
    APA7("APA 7", false),
    HARVARD("Harvard", false),
    CHICAGO("Chicago author-date", false),
    VANCOUVER("Vancouver", true),
    IEEE("IEEE", true),
    /** MLA 9: "(Tanaka 14)" in the text, a list under "Works Cited". */
    MLA("MLA 9", false);

    override val id: String get() = name
    override val note: Boolean get() = false
    override val address: String get() = "http://www.zotero.org/styles/" + LivePreferences.address(this)

    companion object {
        /** "apa", "APA 7", "chicago", "ieee"… as a person would type it. */
        fun of(name: String): Style? {
            val n = Names.fold(name).replace(" ", "")
            return when {
                n.startsWith("apa") -> APA7
                n.startsWith("harvard") -> HARVARD
                n.startsWith("chicago") -> CHICAGO
                n.startsWith("vancouver") -> VANCOUVER
                n.startsWith("ieee") -> IEEE
                n.startsWith("mla") -> MLA
                else -> null
            }
        }
    }
}

/** How a numeric style sets its numbers in the text: [1], (1) or ¹. IEEE writes the first; Vancouver journals use any of the three. */
enum class NumberForm {
    SQUARE, ROUND, SUPERSCRIPT;

    companion object {
        /** "square", "round", "superscript" (or "brackets", "parentheses", "super") as a person would type it. */
        fun of(name: String): NumberForm? {
            val n = Names.fold(name).replace(" ", "")
            return when {
                n.startsWith("sq") || n.startsWith("bracket") -> SQUARE
                n.startsWith("round") || n.startsWith("paren") -> ROUND
                n.startsWith("sup") -> SUPERSCRIPT
                else -> null
            }
        }
    }
}

/**
 * Text with the stretches a style sets in italics (journal and book titles): [italics] are ranges of [text].
 * It commits to no format: a host writes the ranges as its own italics (a document's character format, HTML,
 * Markdown). [text] is always exactly the plain-text output.
 */
data class Styled(val text: String, val italics: List<IntRange> = emptyList()) {
    /** The text cut into runs, each wholly italic or wholly not, in order. */
    fun runs(): List<Pair<String, Boolean>> {
        val out = ArrayList<Pair<String, Boolean>>()
        var at = 0
        for (r in italics.sortedBy { it.first }) {
            if (r.first > at) out += text.substring(at, r.first) to false
            out += text.substring(r.first, r.last + 1) to true
            at = r.last + 1
        }
        if (at < text.length) out += text.substring(at) to false
        return out
    }

    operator fun plus(other: Styled): Styled = Styled(text + other.text, italics + other.italics.map { (it.first + text.length)..(it.last + text.length) })
    operator fun plus(plain: String): Styled = Styled(text + plain, italics)

    companion object {
        fun join(parts: List<Styled>, separator: String): Styled {
            var out = Styled("")
            parts.forEachIndexed { i, p -> out = (if (i == 0) out else out + separator) + p }
            return out
        }
    }
}

/**
 * Writes a work as a citation and as a reference-list entry. [entry] gives plain text; [entryStyled] gives the
 * same text with the italics a style asks for (journal and book titles) marked as ranges, for a host that can
 * write them.
 */
object Formatter {
    // The writers below mark italics with two private-use characters; [entry] takes them out, [entryStyled] turns them into ranges.
    private const val IO = ''
    private const val IC = ''
    private fun ital(s: String): String = if (s.isEmpty()) "" else IO + s.replace(IO.toString(), "").replace(IC.toString(), "") + IC
    private fun unmarked(s: String): String = s.replace(IO.toString(), "").replace(IC.toString(), "")
    private fun styled(s: String): Styled {
        val sb = StringBuilder(s.length)
        val ranges = ArrayList<IntRange>()
        var open = -1
        for (c in s) when (c) {
            IO -> open = sb.length
            IC -> { if (open in 0 until sb.length) ranges += open until sb.length; open = -1 }
            else -> sb.append(c)
        }
        return Styled(sb.toString(), ranges)
    }

    // ---- in the text ---------------------------------------------------------------------------------------------

    /** The names as a citation gives them: "Smith", "Smith & Jones", "Smith et al.". [narrative] is the form inside a sentence. */
    fun authorsInText(w: Work, style: Style, narrative: Boolean = false): String {
        val a = w.authors
        if (a.isEmpty()) return if (w.title.isEmpty()) "Anon." else "“" + w.title.split(' ').take(4).joinToString(" ").trimEnd(',', ':', '.') + "”"
        val f = a.map { it.family }
        val and = if (style == Style.APA7 && !narrative) "&" else "and"
        // (Chicago since its 18th edition, and MLA, like APA, name two and write "et al." from three)
        val listAll = when (style) { Style.APA7 -> 2; Style.HARVARD -> 3; else -> 2 }
        return when {
            w.etAl || f.size > listAll -> f[0] + " et al."
            f.size == 1 -> f[0]
            f.size == 2 -> "${f[0]} $and ${f[1]}"
            else -> f.dropLast(1).joinToString(", ") + " $and " + f.last()
        }
    }

    private fun year(w: Work, letter: String?, none: String = "n.d.") = (w.year?.toString() ?: none) + (letter ?: w.yearSuffix)

    private fun noDate(style: Style) = if (style == Style.HARVARD) "no date" else "n.d."

    /**
     * One reference as it goes inside a bracket, without the bracket: "Smith, 2019, p. 4" or, for a numeric style,
     * "3". [letter] overrides the work's own year letter (a document decides its a's and b's).
     */
    fun inText(w: Work, style: Style, number: Int? = null, locator: String = "", letter: String? = null, withTitle: Boolean = false): String {
        // MLA: the names and the bare page, "Tanaka 14"; a short title only when two cited works share the names
        if (style == Style.MLA) return authorsInText(w, style) + (if (withTitle && w.authors.isNotEmpty()) ", " + shortTitle(w) else "") + barePages(locator).let { if (it.isEmpty()) "" else " $it" }
        val loc = if (locator.isBlank()) "" else ", ${locator.trim()}"
        if (style.numeric) return (number?.toString() ?: "?") + loc
        val gap = if (style == Style.CHICAGO && w.year != null) " " else ", "
        return authorsInText(w, style) + gap + year(w, letter, noDate(style)) + loc
    }

    /** The whole bracket around references already written by [inText]. A numeric style takes its [form]: [1], (1) or ¹. */
    fun bracket(parts: List<String>, style: Style, form: NumberForm = NumberForm.SQUARE): String =
        if (style.numeric) numberBracket(parts.joinToString(", "), form) else "(" + parts.joinToString("; ") + ")"

    private const val SUP = "⁰¹²³⁴⁵⁶⁷⁸⁹"

    /**
     * Numbers (already grouped by [numbers]) set as [form] asks: "[1–3, 5]", "(1–3, 5)" or "¹⁻³,⁵". Superscript
     * has no way to carry a page, so anything but numbers ("3, p. 14") falls back to round brackets.
     */
    fun numberBracket(inner: String, form: NumberForm = NumberForm.SQUARE): String = when (form) {
        NumberForm.SQUARE -> "[$inner]"
        NumberForm.ROUND -> "($inner)"
        NumberForm.SUPERSCRIPT -> if (inner.isNotEmpty() && inner.all { it.isDigit() || it in ", –-" }) inner.replace(" ", "").map { c -> if (c.isDigit()) SUP[c - '0'] else if (c == ',') ',' else '⁻' }.joinToString("") else "($inner)"
    }

    /** MLA gives the page bare: "p. 14" → "14", "pp. 12–15" → "12–15". Anything else ("ch. 2") is kept as written. */
    fun barePages(locator: String): String = locator.trim().replace(Regex("""^(?:pp?\.|S\.)\s*"""), "")

    /** The other way, for a page that came from an MLA citation: "14" → "p. 14", "12–15" → "pp. 12–15". */
    fun pageWord(locator: String): String {
        val l = locator.trim()
        if (l.isEmpty() || !l[0].isDigit()) return l
        return (if (l.any { it in "-–—," }) "pp. " else "p. ") + l
    }

    /** MLA's short title: the title up to its first break, four words at most; in quotation marks for an article or a chapter. */
    fun shortTitle(w: Work): String {
        val short = Capitals.headline(w.title, w.language).split(Regex("""[:.?!;—–(]""")).first().trim().split(' ').filter { it.isNotEmpty() }.take(4).joinToString(" ").trimEnd(',')
        return if (w.kind() == "article" || w.kind() == "chapter") "“$short”" else short
    }

    /** Numbers as a numeric style groups them: 1, 2, 3, 5 → "1–3, 5". */
    fun numbers(ns: List<Int>): String {
        val s = ns.distinct().sorted()
        val out = ArrayList<String>()
        var i = 0
        while (i < s.size) {
            var j = i
            while (j + 1 < s.size && s[j + 1] == s[j] + 1) j++
            if (j - i >= 2) out += "${s[i]}–${s[j]}" else for (k in i..j) out += s[k].toString()
            i = j + 1
        }
        return out.joinToString(", ")
    }

    /** The name in the sentence, the rest in a bracket: "Smith and Jones (2019, p. 4)", or "Smith and Jones [3]". */
    fun narrative(w: Work, style: Style, number: Int? = null, locator: String = "", letter: String? = null, form: NumberForm = NumberForm.SQUARE): String {
        val loc = if (locator.isBlank()) "" else ", ${locator.trim()}"
        // numbered styles name one or two authors in the sentence and write "et al." from three
        val names = authorsInText(w, if (style.numeric) Style.APA7 else style, narrative = true)
        // MLA has no year to put in the bracket: the name alone, or the name and its page, "Tanaka (14)"
        if (style == Style.MLA) return names + barePages(locator).let { if (it.isEmpty()) "" else " ($it)" }
        if (!style.numeric) return "$names (${year(w, letter, noDate(style))}$loc)"
        val set = numberBracket("${number ?: "?"}$loc", form)
        // a superscript sits on the name with no gap
        return if (set.isNotEmpty() && set[0] in SUP) names + set else "$names $set"
    }

    // ---- in the list ---------------------------------------------------------------------------------------------

    /** The entry for the reference list, as plain text. Numeric styles take their [number] in front. */
    fun entry(w: Work, style: Style, number: Int? = null, letter: String? = null): String = unmarked(marked(w, style, number, letter))

    /**
     * The same entry with its italics: the journal (in APA with its volume), the title of a book, a report or a
     * thesis, the book a chapter sits in. Vancouver sets nothing in italics. [Styled.text] is exactly [entry].
     */
    fun entryStyled(w: Work, style: Style, number: Int? = null, letter: String? = null): Styled = styled(marked(w, style, number, letter))

    private fun marked(given: Work, style: Style, number: Int?, letter: String?): String {
        // Databases leave their markup in titles ("<i>Pan troglodytes</i>"), and some write "589–94" where a style wants it whole.
        var w = given.copy(title = untagged(given.title), container = untagged(given.container), pages = wholePages(given.pages))
        // A paper with no journal is a preprint: the place that holds it (arXiv, PsyArXiv) stands where the journal would,
        // or, where the style sets a preprint as a work of its own, it is one.
        if (w.kind() == "article" && w.container.isEmpty()) w = if (w.publisher.isEmpty() || style == Style.APA7 || style == Style.VANCOUVER) w.copy(type = "web") else w.copy(container = w.publisher, publisher = "")
        // Capitals as the style has them. Chicago and MLA give every main word one; APA the journal's, and the word that opens a subtitle.
        when (style) {
            Style.CHICAGO, Style.MLA -> w = w.copy(title = Capitals.headline(w.title, w.language), container = Capitals.headline(w.container, w.language))
            Style.APA7 -> w = w.copy(title = Capitals.afterColon(w.title), container = if (w.kind() == "article") Capitals.headline(w.container, w.language) else Capitals.afterColon(w.container))
            else -> {}
        }
        // what a title quotes takes the other kind of mark from the one the style puts around it
        if (part(w)) when (style) {
            Style.CHICAGO, Style.IEEE, Style.MLA -> w = w.copy(title = inner(w.title, '‘', '’'))
            Style.HARVARD -> w = w.copy(title = singles.replace(w.title) { "“${it.groupValues[1]}”" })
            else -> {}
        }
        return written(w, style, number, letter)
    }

    private val tag = Regex("""</?(?:i|b|em|strong|sub|sup|span|sc|scp|u|p)(?:\s[^<>]*)?/?>""", RegexOption.IGNORE_CASE)
    private fun untagged(s: String) = if ('<' in s) s.replace(tag, "") else s
    private val doubles = Regex("""[“"]([^“”"]+)[”"]""")
    private val singles = Regex("""(?<![\p{L}\p{N}])‘([^‘’]+)’(?![\p{L}])""")
    private fun inner(s: String, open: Char, close: Char) = doubles.replace(s) { "$open${it.groupValues[1]}$close" }
    private fun wholePages(pages: String): String = pageRun.find(pages)?.let { m -> val (a, b) = m.destructured
        if (b.length < a.length) "$a–${a.dropLast(b.length)}$b" else pages } ?: pages
    /** A given name as it is printed whole: "Lorena R R" → "Lorena R. R.". */
    private val bareInitial = Regex("""(?<![\p{L}\p{M}.'’-])(\p{Lu})(?=\s|$)""")
    private fun given(p: Person) = bareInitial.replace(p.given, "$1.")

    private fun written(w: Work, style: Style, number: Int?, letter: String?): String = when (style) {
        Style.APA7 -> apa(w, letter)
        Style.HARVARD -> harvard(w, letter)
        Style.CHICAGO -> chicago(w, letter)
        Style.VANCOUVER -> (if (number != null) "$number. " else "") + vancouver(w)
        Style.IEEE -> (if (number != null) "[$number] " else "") + ieee(w)
        Style.MLA -> mla(w)
    }

    /** True for an article or a chapter, whose own title is set upright (the journal or the book is what is italic). */
    private fun part(w: Work) = w.kind() == "article" || w.kind() == "chapter"
    private fun ownTitle(w: Work) = if (part(w)) w.title else ital(w.title)

    /** The order of an author–date list: first author, then the others, then the year, then the title. */
    fun sortKey(w: Work): String = (w.authors.joinToString(" ") { Names.familyCore(it.family) + " " + Names.fold(it.given) }.ifEmpty { Names.fold(w.title) }) +
        " " + (w.year ?: 9999) + w.yearSuffix + " " + Names.fold(w.title)

    // (the full stop goes after the end of an italic stretch, never inside it)
    private fun stop(s: String): String = s.trimEnd(IC).let { bare -> if (bare.isEmpty() || bare.last() in ".?!") s else "$s." }
    private fun ordinal(e: String): String {
        val n = e.trim().toIntOrNull() ?: return e.trim()
        val end = if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
        return "$n$end"
    }
    private fun link(w: Work): String = if (w.doi.isNotEmpty()) "https://doi.org/${w.doi}" else w.url
    private fun join(names: List<String>, and: String, oxford: Boolean): String = when (names.size) {
        0 -> ""
        1 -> names[0]
        2 -> names[0] + (if (oxford) "," else "") + " $and " + names[1]
        else -> names.dropLast(1).joinToString(", ") + (if (oxford) "," else "") + " $and " + names.last()
    }
    private fun invInitials(p: Person, dot: String = ".", gap: String = " ", comma: String = ", "): String =
        if (p.literal || p.given.isBlank()) p.family else p.family + comma + p.initials(dot, gap)
    private fun initialsFirst(p: Person): String = if (p.literal || p.given.isBlank()) p.family else p.initials() + " " + p.family

    private val pageRun = Regex("""^(\d+)–(\d+)$""")
    /** "233–255" as Chicago shortens it: "233–55", "1499–506", "100–104", "101–8". Letters and lists of pages stay as they are. */
    private fun chicagoPages(pages: String): String = pageRun.find(pages)?.let { m ->
        val (a, b) = m.destructured
        if (a.length != b.length || a.length < 3 || a.toLong() >= b.toLong() || a.endsWith("00")) return pages
        val same = a.zip(b).takeWhile { (x, y) -> x == y }.size
        // in the first nine after a hundred only the digit that changes; elsewhere two at least
        val keep = if (a[a.length - 2] == '0') a.length - same else maxOf(2, a.length - same)
        "$a–${b.takeLast(keep)}"
    } ?: pages
    /** The last two digits at least, and no more of the second number than changes: "153–61", "299–314" (MLA, Vancouver). */
    private fun shortPages(pages: String): String = pageRun.find(pages)?.let { m ->
        val (a, b) = m.destructured
        if (a.length != b.length || a.length < 3 || a.toLong() >= b.toLong()) return pages
        "$a–${b.takeLast(maxOf(2, a.length - a.zip(b).takeWhile { (x, y) -> x == y }.size))}"
    } ?: pages
    private fun pp(pages: String) = (if (pages.any { it in "–-," }) "pp. " else "p. ") + pages
    private val monthNames = listOf("Jan. ", "Feb. ", "Mar. ", "Apr. ", "May ", "Jun. ", "Jul. ", "Aug. ", "Sep. ", "Oct. ", "Nov. ", "Dec. ")
    private fun month(w: Work, mla: Boolean = false): String = w.month?.takeIf { it in 1..12 }?.let { if (mla && it in 6..7) (if (it == 6) "June " else "July ") else if (mla && it == 9) "Sept. " else monthNames[it - 1] } ?: ""

    private fun etAlTail(w: Work, sep: String = ", "): String = if (w.etAl) "${sep}et al." else ""

    private fun apa(w: Work, letter: String?): String {
        val all = w.authors.map { invInitials(it) }
        // APA 7 lists up to twenty names; past that the first nineteen, an ellipsis, and the last
        val names = if (all.size > 20) all.take(19).joinToString(", ") + ", … " + all.last() else if (w.etAl) all.joinToString(", ") + ", et al." else join(all, "&", oxford = all.size >= 2)
        val date = "(${year(w, letter)})."
        val ed = if (w.edition.isNotEmpty()) " (${ordinal(w.edition)} ed.)" else ""
        val sb = StringBuilder()
        if (names.isEmpty()) sb.append(stop(ownTitle(w))).append(' ').append(date) else sb.append(stop(names)).append(' ').append(date).append(' ').append(stop(ownTitle(w) + if (part(w)) "" else ed))
        when (w.kind()) {
            "article" -> {
                // APA sets the journal and its volume in italics, the issue and the pages upright
                var j = ital(w.container + if (w.volume.isNotEmpty()) ", ${w.volume}" else "")
                if (w.volume.isNotEmpty() && w.issue.isNotEmpty()) j += "(${w.issue})"
                if (w.pages.isNotEmpty()) j += ", ${w.pages}"
                sb.append(' ').append(stop(j))
            }
            "chapter" -> {
                val eds = w.editors.map { initialsFirst(it) }
                var c = "In " + (if (eds.isEmpty()) "" else join(eds, "&", oxford = eds.size > 2) + (if (eds.size == 1) " (Ed.), " else " (Eds.), ")) + ital(w.container)
                val bits = listOfNotNull(if (w.edition.isNotEmpty()) "${ordinal(w.edition)} ed." else null, if (w.pages.isNotEmpty()) "pp. ${w.pages}" else null)
                if (bits.isNotEmpty()) c += " (" + bits.joinToString(", ") + ")"
                sb.append(' ').append(stop(c))
                if (w.publisher.isNotEmpty()) sb.append(' ').append(stop(w.publisher))
            }
            // APA leaves the publisher out when it is the author (a body publishing its own report)
            else -> if (w.publisher.isNotEmpty() && w.authors.none { it.literal && Names.fold(it.family) == Names.fold(w.publisher) }) sb.append(' ').append(stop(w.publisher))
        }
        if (link(w).isNotEmpty()) sb.append(' ').append(link(w))
        return sb.toString().trim()
    }

    private fun harvard(w: Work, letter: String?): String {
        // from four names the first and "et al." (Cite Them Right)
        val names = if (w.authors.size > 3) invInitials(w.authors[0], gap = "") + " et al." else join(w.authors.map { invInitials(it, gap = "") }, "and", oxford = false) + etAlTail(w, " ")
        val sb = StringBuilder()
        sb.append(if (names.isEmpty()) ownTitle(w) else names).append(" (${year(w, letter, "no date")})")
        val place = listOf(w.place, w.publisher).filter { it.isNotEmpty() }.joinToString(": ")
        when (w.kind()) {
            "article" -> {
                if (names.isNotEmpty()) sb.append(" ‘${w.title}’,")
                var j = " " + ital(w.container)
                if (w.volume.isNotEmpty()) j += ", ${w.volume}" + (if (w.issue.isNotEmpty()) "(${w.issue})" else "")
                if (w.pages.isNotEmpty()) j += ", ${pp(w.pages)}"
                sb.append(stop(j))
            }
            "chapter" -> {
                if (names.isNotEmpty()) sb.append(" ‘${w.title}’,")
                val eds = w.editors.map { invInitials(it, gap = "") }
                sb.append(" in ").append(if (eds.isEmpty()) "" else (if (eds.size > 3) eds[0] + " et al." else join(eds, "and", oxford = false)) + (if (eds.size == 1) " (ed.) " else " (eds.) ")).append(stop(ital(w.container)))
                if (place.isNotEmpty()) sb.append(' ').append(place)
                if (w.pages.isNotEmpty()) sb.append(if (place.isNotEmpty()) ", " else " ").append(pp(w.pages))
                if (place.isNotEmpty() || w.pages.isNotEmpty()) sb.append('.')
            }
            else -> {
                if (names.isNotEmpty()) sb.append(' ').append(stop(ital(w.title)))
                if (w.edition.isNotEmpty()) sb.append(" ${ordinal(w.edition)} edn.")
                if (place.isNotEmpty()) sb.append(' ').append(stop(place))
            }
        }
        if (link(w).isNotEmpty()) sb.append(" Available at: ${link(w)}").append(if (w.doi.isNotEmpty()) "." else "")
        return sb.toString().trim()
    }

    private fun chicago(w: Work, letter: String?): String {
        fun full(p: Person) = if (p.literal || p.given.isBlank()) p.family else "${given(p)} ${p.family}"
        val a = w.authors
        // past six authors Chicago lists three and "et al." (its 18th edition)
        val shown = if (a.size > 6) a.take(3) else a
        val list = shown.mapIndexed { i, p -> if (i == 0 && !p.literal && p.given.isNotBlank()) "${p.family}, ${given(p)}" else full(p) }
        val names = if (a.size > 6 || w.etAl) list.joinToString(", ") + ", et al." else join(list, "and", oxford = list.size >= 2)
        val sb = StringBuilder()
        if (names.isEmpty()) sb.append(stop(ownTitle(w))).append(' ').append(stop(year(w, letter))) else sb.append(stop(names)).append(' ').append(stop(year(w, letter)))
        // (the 18th edition no longer asks for the place beside a publisher)
        val place = w.publisher.ifEmpty { w.place }
        when (w.kind()) {
            "article" -> {
                if (names.isNotEmpty()) sb.append(" “${stop(w.title)}”")
                var j = " " + ital(w.container)
                if (w.volume.isNotEmpty()) j += " ${w.volume}"
                if (w.issue.isNotEmpty()) j += " (${w.issue})"
                if (w.pages.isNotEmpty()) j += (if (w.volume.isNotEmpty() || w.issue.isNotEmpty()) ": " else ", ") + chicagoPages(w.pages)
                sb.append(stop(j))
            }
            "chapter" -> {
                if (names.isNotEmpty()) sb.append(" “${stop(w.title)}”")
                var c = " In ${ital(w.container)}"
                if (w.editors.isNotEmpty()) c += ", edited by " + join(w.editors.map(::full), "and", oxford = w.editors.size > 2)
                if (w.pages.isNotEmpty()) c += ", ${chicagoPages(w.pages)}"
                sb.append(stop(c))
                if (place.isNotEmpty()) sb.append(' ').append(stop(place))
            }
            else -> {
                if (names.isNotEmpty()) sb.append(' ').append(stop(ital(w.title)))
                if (w.edition.isNotEmpty()) sb.append(" ${ordinal(w.edition)} ed.")
                if (place.isNotEmpty()) sb.append(' ').append(stop(place))
            }
        }
        if (link(w).isNotEmpty()) sb.append(' ').append(stop(link(w)))
        return sb.toString().trim()
    }

    private fun vancouver(w: Work): String {
        fun one(p: Person) = if (p.literal || p.given.isBlank()) p.family else p.family + " " + p.initials(dot = "", gap = "").replace("-", "")
        // more than six authors: the first six, then "et al."
        val names = if (w.authors.size > 6 || w.etAl) w.authors.take(6).joinToString(", ", transform = ::one) + ", et al" else w.authors.joinToString(", ", transform = ::one)
        val pages = shortPages(w.pages).replace("–", "-")   // NLM sets a plain hyphen
        val place = listOf(w.place, w.publisher).filter { it.isNotEmpty() }.joinToString(": ")
        // a year nobody knows is left out of an article, whose volume places it; a book says so
        val y = w.year?.toString() ?: if (w.kind() == "article") "" else "date unknown"
        val sb = StringBuilder()
        if (names.isNotEmpty()) sb.append(stop(names)).append(' ')
        sb.append(stop(w.title))
        when (w.kind()) {
            "article" -> {
                sb.append(' ').append(stop(w.container)).append(if (y.isEmpty()) "" else " $y")
                if (w.volume.isNotEmpty() || w.issue.isNotEmpty() || pages.isNotEmpty()) sb.append(";${w.volume}" + (if (w.issue.isNotEmpty()) "(${w.issue})" else "") + (if (pages.isNotEmpty()) ":$pages" else ""))
                if (sb.last() != '.') sb.append('.')
            }
            "chapter" -> {
                sb.append(" In: ")
                if (w.editors.isNotEmpty()) sb.append(w.editors.joinToString(", ", transform = ::one)).append(if (w.editors.size == 1) ", editor. " else ", editors. ")
                sb.append(stop(w.container))
                sb.append(' ').append(if (place.isNotEmpty()) "$place; $y." else "$y.")
                if (pages.isNotEmpty()) sb.append(" p. $pages.")
            }
            else -> {
                if (w.edition.isNotEmpty()) sb.append(" ${ordinal(w.edition)} ed.")
                sb.append(' ').append(if (place.isNotEmpty()) "$place; $y." else "$y.")
            }
        }
        if (w.doi.isNotEmpty()) sb.append(" doi:${w.doi}") else if (w.url.isNotEmpty()) sb.append(" Available from: ${w.url}")
        return sb.toString().trim()
    }

    private fun ieee(w: Work): String {
        val all = w.authors.map(::initialsFirst)
        // past six authors IEEE gives the first and "et al."
        val names = if (all.size > 6 || (w.etAl && all.isNotEmpty())) all[0] + " et al." else join(all, "and", oxford = all.size > 2)
        val y = if (w.year == null) "" else ", " + (if (w.kind() == "article") month(w) else "") + w.year
        val place = listOf(w.place, w.publisher).filter { it.isNotEmpty() }.joinToString(": ")
        val quoted = "“" + w.title + (if (w.title.isNotEmpty() && w.title.last() in "?!") "”" else ",”")
        val sb = StringBuilder()
        if (names.isNotEmpty()) sb.append(names).append(", ")
        when (w.kind()) {
            "article" -> {
                sb.append(quoted).append(' ').append(ital(w.container))
                if (w.volume.isNotEmpty()) sb.append(", vol. ${w.volume}")
                if (w.issue.isNotEmpty()) sb.append(", no. ${w.issue}")
                if (w.pages.isNotEmpty()) sb.append(if (w.pages.contains('–')) ", pp. ${w.pages}" else ", p. ${w.pages}")
                sb.append(y)
            }
            "chapter" -> {
                sb.append(quoted).append(" in ").append(ital(w.container))
                if (w.editors.isNotEmpty()) sb.append(", ").append(join(w.editors.map(::initialsFirst), "and", oxford = w.editors.size > 2)).append(if (w.editors.size == 1) ", Ed." else ", Eds.")
                if (place.isNotEmpty()) sb.append(if (w.editors.isNotEmpty()) " " else ". ").append(place)
                sb.append(y)
                if (w.pages.isNotEmpty()) sb.append(if (w.pages.contains('–')) ", pp. ${w.pages}" else ", p. ${w.pages}")
            }
            else -> {
                sb.append(ital(w.title))
                if (w.edition.isNotEmpty()) sb.append(", ${ordinal(w.edition)} ed")
                sb.append(if (place.isNotEmpty()) ". $place$y" else y)
            }
        }
        if (w.doi.isNotEmpty()) sb.append(", doi: ${w.doi}")
        sb.append('.')
        if (w.doi.isEmpty() && w.url.isNotEmpty()) sb.append(" [Online]. Available: ${w.url}")
        return sb.toString().trim()
    }

    // MLA 9.
    private fun mla(w: Work): String {
        fun full(p: Person) = if (p.literal || p.given.isBlank()) p.family else "${given(p)} ${p.family}"
        fun inverted(p: Person) = if (p.literal || p.given.isBlank()) p.family else "${p.family}, ${given(p)}"
        val a = w.authors
        // one name, two names, and from three the first and "et al."
        val names = when {
            a.isEmpty() -> ""
            a.size == 1 && !w.etAl -> inverted(a[0])
            a.size == 2 && !w.etAl -> inverted(a[0]) + ", and " + full(a[1])
            else -> inverted(a[0]) + ", et al."
        }
        val pages = if (w.pages.isEmpty()) "" else pp(shortPages(w.pages))
        val year = w.year?.toString() ?: ""
        val sb = StringBuilder()
        if (names.isNotEmpty()) sb.append(stop(names)).append(' ')
        val rest: List<String>
        when (w.kind()) {
            "article" -> {
                sb.append("“${stop(w.title)}”")
                rest = listOf(ital(w.container), if (w.volume.isNotEmpty()) "vol. ${w.volume}" else "", if (w.issue.isNotEmpty()) "no. ${w.issue}" else "", if (w.year == null) "" else month(w, mla = true) + year, pages)
            }
            "chapter" -> {
                sb.append("“${stop(w.title)}”")
                rest = listOf(
                    ital(w.container), if (w.editors.isEmpty()) "" else "edited by " + (if (w.editors.size > 2) full(w.editors[0]) + " et al." else join(w.editors.map(::full), "and", oxford = false)),
                    if (w.edition.isNotEmpty()) "${ordinal(w.edition)} ed." else "", w.publisher, year, pages,
                )
            }
            else -> {
                sb.append(stop(ital(w.title)))
                // a body that publishes its own report is named once, as the author
                val publisher = if (w.authors.any { it.literal && Names.fold(it.family) == Names.fold(w.publisher) }) "" else w.publisher
                rest = listOf(if (w.edition.isNotEmpty()) "${ordinal(w.edition)} ed." else "", publisher, year)
            }
        }
        val tail = rest.filter { it.isNotEmpty() }.joinToString(", ")
        // the link is the last thing of the same sentence: "pp. 1–20, https://doi.org/…."
        val all = listOf(tail, link(w)).filter { it.isNotEmpty() }.joinToString(", ")
        if (all.isNotEmpty()) sb.append(' ').append(stop(all))
        return sb.toString().trim()
    }
}

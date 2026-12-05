package com.eumeter.eureferences

/** The styles the program writes. [numeric] styles cite by number in order of first mention. */
enum class Style(val label: String, val numeric: Boolean) {
    APA7("APA 7", false),
    HARVARD("Harvard", false),
    CHICAGO("Chicago author-date", false),
    VANCOUVER("Vancouver", true),
    IEEE("IEEE", true);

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
                else -> null
            }
        }
    }
}

/**
 * Writes a work as a citation and as a reference-list entry. Plain text only: the italics a style asks for
 * (journal and book titles) are a matter for whoever puts the text into a document, see docs/EUREFERENCES.md.
 */
object Formatter {
    // ---- in the text ---------------------------------------------------------------------------------------------

    /** The names as a citation gives them: "Smith", "Smith & Jones", "Smith et al.". [narrative] is the form inside a sentence. */
    fun authorsInText(w: Work, style: Style, narrative: Boolean = false): String {
        val a = w.authors
        if (a.isEmpty()) return if (w.title.isEmpty()) "Anon." else "“" + w.title.split(' ').take(4).joinToString(" ").trimEnd(',', ':', '.') + "”"
        val f = a.map { it.family }
        val and = if (style == Style.APA7 && !narrative) "&" else "and"
        val listAll = when (style) { Style.APA7 -> 2; Style.HARVARD, Style.CHICAGO -> 3; else -> 2 }
        return when {
            w.etAl || f.size > listAll -> f[0] + " et al."
            f.size == 1 -> f[0]
            f.size == 2 -> "${f[0]} $and ${f[1]}"
            else -> f.dropLast(1).joinToString(", ") + (if (style == Style.CHICAGO) "," else "") + " $and " + f.last()
        }
    }

    private fun year(w: Work, letter: String?) = (w.year?.toString() ?: "n.d.") + (letter ?: w.yearSuffix)

    /**
     * One reference as it goes inside a bracket, without the bracket: "Smith, 2019, p. 4" or, for a numeric style,
     * "3". [letter] overrides the work's own year letter (a document decides its a's and b's).
     */
    fun inText(w: Work, style: Style, number: Int? = null, locator: String = "", letter: String? = null): String {
        val loc = if (locator.isBlank()) "" else ", ${locator.trim()}"
        if (style.numeric) return (number?.toString() ?: "?") + loc
        val gap = if (style == Style.CHICAGO) " " else ", "
        return authorsInText(w, style) + gap + year(w, letter) + loc
    }

    /** The whole bracket around references already written by [inText]. */
    fun bracket(parts: List<String>, style: Style): String = if (style.numeric) "[" + parts.joinToString(", ") + "]" else "(" + parts.joinToString("; ") + ")"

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
    fun narrative(w: Work, style: Style, number: Int? = null, locator: String = "", letter: String? = null): String {
        val loc = if (locator.isBlank()) "" else ", ${locator.trim()}"
        // numbered styles name one or two authors in the sentence and write "et al." from three
        val names = authorsInText(w, if (style.numeric) Style.APA7 else style, narrative = true)
        return if (style.numeric) "$names [${number ?: "?"}$loc]" else "$names (${year(w, letter)}$loc)"
    }

    // ---- in the list ---------------------------------------------------------------------------------------------

    /** The entry for the reference list. Numeric styles take their [number] in front. */
    fun entry(w: Work, style: Style, number: Int? = null, letter: String? = null): String = when (style) {
        Style.APA7 -> apa(w, letter)
        Style.HARVARD -> harvard(w, letter)
        Style.CHICAGO -> chicago(w, letter)
        Style.VANCOUVER -> (if (number != null) "$number. " else "") + vancouver(w)
        Style.IEEE -> (if (number != null) "[$number] " else "") + ieee(w)
    }

    /** The order of an author–date list: first author, then the others, then the year, then the title. */
    fun sortKey(w: Work): String = (w.authors.joinToString(" ") { Names.familyCore(it.family) + " " + Names.fold(it.given) }.ifEmpty { Names.fold(w.title) }) +
        " " + (w.year ?: 9999) + w.yearSuffix + " " + Names.fold(w.title)

    private fun stop(s: String): String = if (s.isEmpty() || s.last() in ".?!") s else "$s."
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
    private fun etAlTail(w: Work, sep: String = ", "): String = if (w.etAl) "${sep}et al." else ""

    private fun apa(w: Work, letter: String?): String {
        val all = w.authors.map { invInitials(it) }
        // APA 7 lists up to twenty names; past that the first nineteen, an ellipsis, and the last
        val names = if (all.size > 20) all.take(19).joinToString(", ") + ", … " + all.last() else if (w.etAl) all.joinToString(", ") + ", et al." else join(all, "&", oxford = all.size >= 2)
        val date = "(${year(w, letter)})."
        val ed = if (w.edition.isNotEmpty()) " (${ordinal(w.edition)} ed.)" else ""
        val sb = StringBuilder()
        if (names.isEmpty()) sb.append(stop(w.title)).append(' ').append(date) else sb.append(stop(names)).append(' ').append(date).append(' ').append(stop(w.title + if (w.kind() == "article" || w.kind() == "chapter") "" else ed))
        when (w.kind()) {
            "article" -> {
                var j = w.container
                if (w.volume.isNotEmpty()) j += ", ${w.volume}" + (if (w.issue.isNotEmpty()) "(${w.issue})" else "")
                if (w.pages.isNotEmpty()) j += ", ${w.pages}"
                sb.append(' ').append(stop(j))
            }
            "chapter" -> {
                val eds = w.editors.map { initialsFirst(it) }
                var c = "In " + (if (eds.isEmpty()) "" else join(eds, "&", oxford = eds.size > 2) + (if (eds.size == 1) " (Ed.), " else " (Eds.), ")) + w.container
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
        val names = join(w.authors.map { invInitials(it, gap = "") }, "and", oxford = false) + etAlTail(w, " ")
        val sb = StringBuilder()
        sb.append(if (names.isEmpty()) w.title else names).append(" (${year(w, letter)})")
        val place = listOf(w.place, w.publisher).filter { it.isNotEmpty() }.joinToString(": ")
        when (w.kind()) {
            "article" -> {
                if (names.isNotEmpty()) sb.append(" ‘${w.title}’,")
                var j = " " + w.container
                if (w.volume.isNotEmpty()) j += ", ${w.volume}" + (if (w.issue.isNotEmpty()) "(${w.issue})" else "")
                if (w.pages.isNotEmpty()) j += ", pp. ${w.pages}"
                sb.append(stop(j))
            }
            "chapter" -> {
                if (names.isNotEmpty()) sb.append(" ‘${w.title}’,")
                val eds = w.editors.map { invInitials(it, gap = "") }
                sb.append(" in ").append(if (eds.isEmpty()) "" else join(eds, "and", oxford = false) + (if (eds.size == 1) " (ed.) " else " (eds.) ")).append(stop(w.container))
                if (place.isNotEmpty()) sb.append(' ').append(place)
                if (w.pages.isNotEmpty()) sb.append(if (place.isNotEmpty()) ", " else " ").append("pp. ${w.pages}")
                if (place.isNotEmpty() || w.pages.isNotEmpty()) sb.append('.')
            }
            else -> {
                if (names.isNotEmpty()) sb.append(' ').append(stop(w.title))
                if (w.edition.isNotEmpty()) sb.append(" ${ordinal(w.edition)} edn.")
                if (place.isNotEmpty()) sb.append(' ').append(stop(place))
            }
        }
        if (w.doi.isNotEmpty()) sb.append(" doi:${w.doi}.") else if (w.url.isNotEmpty()) sb.append(" Available at: ${w.url}")
        return sb.toString().trim()
    }

    private fun chicago(w: Work, letter: String?): String {
        fun full(p: Person) = if (p.literal || p.given.isBlank()) p.family else "${p.given} ${p.family}"
        val a = w.authors
        // past ten authors Chicago lists seven and "et al."
        val shown = if (a.size > 10) a.take(7) else a
        val list = shown.mapIndexed { i, p -> if (i == 0 && !p.literal && p.given.isNotBlank()) "${p.family}, ${p.given}" else full(p) }
        val names = if (a.size > 10 || w.etAl) list.joinToString(", ") + ", et al." else join(list, "and", oxford = list.size >= 2)
        val sb = StringBuilder()
        if (names.isEmpty()) sb.append(stop(w.title)).append(" ${year(w, letter)}.") else sb.append(stop(names)).append(" ${year(w, letter)}.")
        val place = listOf(w.place, w.publisher).filter { it.isNotEmpty() }.joinToString(": ")
        when (w.kind()) {
            "article" -> {
                if (names.isNotEmpty()) sb.append(" “${stop(w.title)}”")
                var j = " " + w.container
                if (w.volume.isNotEmpty()) j += " ${w.volume}"
                if (w.issue.isNotEmpty()) j += " (${w.issue})"
                if (w.pages.isNotEmpty()) j += (if (w.volume.isNotEmpty() || w.issue.isNotEmpty()) ": " else ", ") + w.pages
                sb.append(stop(j))
            }
            "chapter" -> {
                if (names.isNotEmpty()) sb.append(" “${stop(w.title)}”")
                var c = " In ${w.container}"
                if (w.editors.isNotEmpty()) c += ", edited by " + join(w.editors.map(::full), "and", oxford = w.editors.size > 2)
                if (w.pages.isNotEmpty()) c += ", ${w.pages}"
                sb.append(stop(c))
                if (place.isNotEmpty()) sb.append(' ').append(stop(place))
            }
            else -> {
                if (names.isNotEmpty()) sb.append(' ').append(stop(w.title))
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
        val pages = w.pages.replace("–", "-")
        val place = listOf(w.place, w.publisher).filter { it.isNotEmpty() }.joinToString(": ")
        val y = w.year?.toString() ?: "date unknown"
        val sb = StringBuilder()
        if (names.isNotEmpty()) sb.append(stop(names)).append(' ')
        sb.append(stop(w.title))
        when (w.kind()) {
            "article" -> {
                sb.append(' ').append(stop(w.container)).append(" $y")
                if (w.volume.isNotEmpty() || w.issue.isNotEmpty() || pages.isNotEmpty()) sb.append(";${w.volume}" + (if (w.issue.isNotEmpty()) "(${w.issue})" else "") + (if (pages.isNotEmpty()) ":$pages" else ""))
                sb.append('.')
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
        val y = w.year?.toString() ?: "n.d."
        val place = listOf(w.place, w.publisher).filter { it.isNotEmpty() }.joinToString(": ")
        val quoted = "“" + w.title + (if (w.title.isNotEmpty() && w.title.last() in "?!") "”" else ",”")
        val sb = StringBuilder()
        if (names.isNotEmpty()) sb.append(names).append(", ")
        when (w.kind()) {
            "article" -> {
                sb.append(quoted).append(' ').append(w.container)
                if (w.volume.isNotEmpty()) sb.append(", vol. ${w.volume}")
                if (w.issue.isNotEmpty()) sb.append(", no. ${w.issue}")
                if (w.pages.isNotEmpty()) sb.append(if (w.pages.contains('–')) ", pp. ${w.pages}" else ", p. ${w.pages}")
                sb.append(", $y")
            }
            "chapter" -> {
                sb.append(quoted).append(" in ").append(w.container)
                if (w.editors.isNotEmpty()) sb.append(", ").append(join(w.editors.map(::initialsFirst), "and", oxford = w.editors.size > 2)).append(if (w.editors.size == 1) ", Ed." else ", Eds.")
                if (place.isNotEmpty()) sb.append(if (w.editors.isNotEmpty()) " " else ". ").append(place)
                sb.append(", $y")
                if (w.pages.isNotEmpty()) sb.append(if (w.pages.contains('–')) ", pp. ${w.pages}" else ", p. ${w.pages}")
            }
            else -> {
                sb.append(w.title)
                if (w.edition.isNotEmpty()) sb.append(", ${ordinal(w.edition)} ed")
                sb.append(if (place.isNotEmpty()) ". $place, $y" else ", $y")
            }
        }
        if (w.doi.isNotEmpty()) sb.append(", doi: ${w.doi}")
        sb.append('.')
        if (w.doi.isEmpty() && w.url.isNotEmpty()) sb.append(" [Online]. Available: ${w.url}")
        return sb.toString().trim()
    }
}

package com.eumeter.eureferences

/**
 * WHO WRITES: one of the six styles the program first knew, by its own rules ([Style]), or any style of the CSL project
 * ([CslHand]). What corrects a document, restyles its live citations or copies an entry asks for a hand and does not
 * mind which it is given.
 */
interface Hand {
    val id: String
    val label: String
    /** It cites by number. */
    val numeric: Boolean
    /** It cites in footnotes or endnotes. */
    val note: Boolean
    /** What Zotero keeps in a document as the style's name. */
    val address: String
}

/** A CSL style at work in one language. */
class CslHand(override val id: String, val style: CslStyle, val words: CslWords, /** A dependent style is written by its parent's rules under its own name. */ val info: CslInfo = style.info) : Hand {
    override val label: String get() = info.title
    override val numeric: Boolean get() = style.numeric
    override val note: Boolean get() = style.note
    override val address: String get() = info.id.ifEmpty { "http://www.zotero.org/styles/$id" }
    /** Some journals' styles have no list of works at all. */
    val listed: Boolean get() = style.bibliography != null

    /** One work at one place of the document. [place] as a person writes it: "p. 14", "ch. 2", "14". */
    class Said(val work: Work, val place: String = "", val label: String = "", val prefix: String = "", val suffix: String = "", val withoutNames: Boolean = false, val onlyNames: Boolean = false)
    class Composed(val citations: List<Rich>, val entries: List<Pair<Work, Rich>>, val numbers: Map<Work, Int>) { val lines: Map<Work, Rich> by lazy { entries.toMap() } }

    /**
     * The whole document at once, as numbers, year letters and "ibid." need: [clusters] in its order, [also] works that
     * are listed and cited nowhere. [numbers]: the numbers a document already has, which then stay.
     */
    fun compose(clusters: List<List<Said>>, also: List<Work> = emptyList(), notes: List<Int> = emptyList(), numbers: Map<Work, Int> = emptyMap(), source: (Work) -> Map<String, Any?>?): Composed {
        val ids = HashMap<Work, String>(); val back = HashMap<String, Work>(); val data = HashMap<String, Map<String, Any?>>()
        fun id(w: Work) = ids.getOrPut(w) { "w${ids.size}".also { back[it] = w; data[it] = (source(w) ?: CslJson.item(w)) + ("id" to it) } }
        val c = clusters.mapIndexed { k, l -> CslCluster(l.map { s ->
            val (name, at) = if (s.label.isNotEmpty() || s.place.isBlank()) s.label.ifEmpty { "page" } to s.place.trim() else LiveItem.readPlace(s.place)
            CslCite(id(s.work), at, name, s.prefix, s.suffix, s.withoutNames, s.onlyNames) }, notes.getOrNull(k) ?: 0) }
        val more = also.map { id(it) }
        val w = CslEngine(style, words) { data[it] }.write(c, more, numbers.entries.associate { (w, n) -> id(w) to n })
        return Composed(w.citations, w.entries.map { back.getValue(it.id) to it.text }, w.numbers.entries.associate { (i, n) -> back.getValue(i) to n })
    }

    /** "Smith and Jones (2019)": the names as words of the sentence, the rest in the style's brackets. [rest] is what [compose] made of the same work without its names. */
    fun narrative(w: Work, names: String, rest: Rich): String {
        val and = words.term("and") ?: "and"
        val who = if (numeric || note || names.isBlank()) Formatter.authorsInText(w, Style.APA7, narrative = true) else names.lastIndexOf(" & ").let { i -> if (i < 0 || w.authors.size < 2) names else names.substring(0, i).trimEnd(',') + " $and " + names.substring(i + 3) }
        val r = plain(rest); return if (r.isBlank()) who else if (raised(rest)) who + r else "$who $r"
    }

    /** One work alone: in the text, in the sentence (empty where the style has no such form), in the list. */
    class Shown(val inText: Rich, val inSentence: String, val entry: Rich?)
    fun show(w: Work, source: Map<String, Any?>?): Shown {
        val c = compose(listOf(listOf(Said(w))), source = { source }); val n = compose(listOf(listOf(Said(w, onlyNames = true)), listOf(Said(w, withoutNames = true))), source = { source }).citations
        return Shown(c.citations[0], if (note) "" else narrative(w, n[0].text, n[1]), c.entries.firstOrNull()?.second)
    }

    /** How its numbers stand in the text; null for a style that cites by name. */
    val form: NumberForm? by lazy {
        if (!numeric) null else { val w = Work(key = "x", type = "book", authors = listOf(Person("A", "B")), year = 2000, title = "T"); val r = compose(listOf(listOf(Said(w))), source = { null }).citations[0]
            if (raised(r)) NumberForm.SUPERSCRIPT else if ('(' in r.text) NumberForm.ROUND else NumberForm.SQUARE }
    }
    /** The same style with its numbers set as [to]. */
    fun numbered(to: NumberForm?): CslHand = if (to == null || !numeric || form == to) this else CslHand(id, CslStyle.of(StyleEdit(style.root).also { it.numbers = to.name }.root), words, info)

    companion object {
        fun raised(r: Rich) = !r.isEmpty && r.runs.all { it.look.up > 0 || it.text.isBlank() }
        /** For text that keeps no looks: raised numbers as the raised signs themselves. */
        fun plain(r: Rich): String = if (raised(r)) Formatter.numberBracket(r.text, NumberForm.SUPERSCRIPT) else r.text
    }
}

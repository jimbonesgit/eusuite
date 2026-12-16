package com.eumeter.eureferences

/** What a loose reference came to. */
sealed class Resolution {
    /**
     * Exactly one work. [exact] is false when it was reached past a difference (a name a letter off, another
     * year), and [note] then says which: the caller shows that to the person rather than trusting it.
     */
    data class One(val work: Work, val exact: Boolean = true, val note: String = "") : Resolution()
    /** More than one work fits; the person chooses. */
    data class Several(val candidates: List<Work>) : Resolution()
    object None : Resolution()
}

/**
 * Resolves a reference written however it came to mind ("Smith 2019", "smith2019", "@smith2019", a DOI, a few
 * words of the title) against the library: to the one work, or to the candidates when it is not sure.
 */
class Resolver(private val library: ReferenceLibrary) {
    private val doi = Regex(DOI)

    fun resolve(loose: String): Resolution {
        var t = loose.trim()
        Regex("""^\\[a-zA-Z]*cite[a-zA-Z]*\*?(?:\[[^\]]*\])*\{([^}]+)\}$""").find(t)?.let { t = it.groupValues[1].trim() }
        t = t.removeSurrounding("[", "]").removeSurrounding("(", ")").trim().removePrefix("@").trim()
        if (t.isEmpty()) return Resolution.None
        library.byKey(t)?.let { return Resolution.One(it) }
        doi.find(t)?.let { m -> library.byDoi(m.value.trimEnd('.', ',', ';', ')'))?.let { return Resolution.One(it) } }
        InText.readLoose(t)?.let { ref -> resolve(ref, strict = false).let { if (it !is Resolution.None) return it } }
        if (!t.contains(' ')) Matcher.keyAsCitation(CiteRef(0, t.length, t, CiteKind.KEY, key = t))?.let { ref -> resolve(ref, strict = false).let { if (it !is Resolution.None) return it } }
        // words: names, a year, pieces of the title, in any order
        val found = library.search(t)
        if (found.size == 1) return Resolution.One(found[0])
        if (found.isEmpty()) return Resolution.None
        // several share the words; one that has them as a run in its title is the one meant
        val phrase = " " + Names.fold(t) + " "
        val run = found.filter { (" " + Names.fold(it.title) + " ").contains(phrase) }
        return if (run.size == 1) Resolution.One(run[0]) else Resolution.Several(found.take(20))
    }

    /**
     * A citation read from text, resolved against the library. A number means nothing without its document.
     * [strict] is for a citation set in a document, where "(Brandt, 2021)" claims a work by Brandt alone: when one
     * work has exactly the names cited it wins over works that only share the first. Typed loosely, or read out of
     * a key, the names say less, and the same case gives the candidates.
     */
    fun resolve(ref: CiteRef, strict: Boolean = true): Resolution {
        when (ref.kind) {
            CiteKind.NUMBERED -> return Resolution.None
            CiteKind.KEY -> {
                library.byKey(ref.key)?.let { return Resolution.One(it) }
                return Matcher.keyAsCitation(ref)?.let { resolve(it, strict = false) } ?: Resolution.None
            }
            CiteKind.AUTHOR_PAGE -> {
                // no year to go by: the names must fit one work whole, with the short title when one was given
                val short = Names.fold(ref.title)
                val whole = library.works().filter { Matcher.fit(ref, it) == Matcher.Fit.FULL && (short.isEmpty() || (Names.fold(it.title) + " ").startsWith("$short ")) }
                return when (whole.size) { 0 -> Resolution.None; 1 -> Resolution.One(whole[0]); else -> Resolution.Several(whole) }
            }
            CiteKind.AUTHOR_DATE -> {}
        }
        val fits = library.works().map { it to Matcher.fit(ref, it) }.filter { it.second != Matcher.Fit.NONE }
        // A letter after the year tells works apart inside one document; a library rarely carries it, so it only
        // counts when the library's work has one too.
        fun letterOk(w: Work) = ref.suffix.isEmpty() || w.yearSuffix.isEmpty() || w.yearSuffix == ref.suffix
        // Written loosely, "Smith 2019" for a work by Smith and two others is ordinary: the first author is enough.
        val named = fits.filter { it.second != Matcher.Fit.NEAR }
        val sameYear = named.filter { it.first.year == ref.year && letterOk(it.first) }
        if (sameYear.size == 1) return Resolution.One(sameYear[0].first)
        if (sameYear.size > 1) {
            var whole = sameYear.filter { it.second == Matcher.Fit.FULL }
            // No style writes "et al." for one name: "Sun et al. 2020" is the work of three or more, not the one by Sun and Yu.
            if (whole.size > 1 && ref.etAl) whole.filter { it.first.etAl || it.first.authors.size > ref.authors.size + 1 }.let { if (it.isNotEmpty()) whole = it }
            // "Waal" beside "de Waal": the one spelled just as it was cited
            if (whole.size > 1) whole.filter { (w, _) -> ref.authors.withIndex().all { (i, n) -> w.authors.getOrNull(i)?.let { Names.exactFamily(n, it.family) } == true } }.let { if (it.isNotEmpty()) whole = it }
            // names beyond the first, or "et al.", were written on purpose: they choose even in a loose reference
            return if ((strict || ref.authors.size > 1 || ref.etAl) && whole.size == 1) Resolution.One(whole[0].first) else Resolution.Several(sameYear.map { it.first })
        }
        val near = fits.filter { it.second == Matcher.Fit.NEAR && it.first.year == ref.year && letterOk(it.first) }
        if (near.size == 1) return Resolution.One(near[0].first, exact = false, note = "name spelled ${near[0].first.authors.joinToString(", ") { it.family }} in the library")
        if (near.size > 1) return Resolution.Several(near.map { it.first })
        if (named.size == 1) return Resolution.One(named[0].first, exact = false, note = "year is ${named[0].first.year ?: "not given"} in the library")
        if (named.size > 1) return Resolution.Several(named.map { it.first })
        return Resolution.None
    }
}

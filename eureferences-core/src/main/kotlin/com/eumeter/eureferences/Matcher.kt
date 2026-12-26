package com.eumeter.eureferences

enum class IssueKind {
    /** Cited in the text, no entry in the list. */
    CITED_NOT_LISTED,
    /** In the list, never cited. */
    LISTED_NOT_CITED,
    /** Two or more entries fit the citation equally well; the program will not choose. */
    AMBIGUOUS,
    /** Names fit one entry, the year does not. */
    YEAR_MISMATCH,
    /** Year fits one entry, a name is a letter or two off. */
    AUTHOR_SPELLING,
    /** First author and year fit one entry, but the citation names a different number of authors. */
    AUTHORS_DIFFER,
    /** 2019 against 2019a: the letter is on one side only. */
    SUFFIX_UNCLEAR,
    /** Two unlisted citations that look like one work written two ways. */
    CITED_INCONSISTENTLY,
    /** The same work is in the list twice. */
    DUPLICATE_ENTRY,
    /** Citations, but no heading that opens a reference list. */
    NO_REFERENCE_LIST,
    /** A preprint and its published version are both in the list: one work, listed twice. */
    PREPRINT_AND_PUBLISHED,
}

data class Issue(val kind: IssueKind, val message: String, val ref: CiteRef? = null, val entries: List<RefEntry> = emptyList())

/** What a document's citations and its reference list say about each other. */
class DocumentReport(
    val text: String,
    val section: ReferenceSection?,
    val citations: List<Citation>,
    val entries: List<RefEntry>,
    /** Each reference in the text that found its one entry. */
    val links: Map<CiteRef, RefEntry>,
    val issues: List<Issue>,
) {
    fun entryOf(ref: CiteRef): RefEntry? = links[ref]
    fun citationsOf(entry: RefEntry): List<CiteRef> = links.filterValues { it === entry }.keys.sortedBy { it.start }
    fun issues(kind: IssueKind): List<Issue> = issues.filter { it.kind == kind }

    /** 1-based line of an offset, for a person to find the place. */
    fun lineOf(offset: Int): Int = 1 + text.substring(0, offset.coerceIn(0, text.length)).count { it == '\n' }

    /** The report in plain words, one finding a line. */
    fun toText(): String {
        val sb = StringBuilder()
        val refs = citations.sumOf { it.refs.size }
        sb.append("${citations.size} citations ($refs references to works), ${entries.size} entries in the list")
        if (section != null) sb.append(" under \"${section.heading}\" (line ${lineOf(section.headingStart)})")
        sb.append(".\n${links.size} references matched to an entry.\n")
        if (issues.isEmpty()) { sb.append("Nothing to report: every citation has its entry and every entry is cited.\n"); return sb.toString() }
        val titles = linkedMapOf(
            IssueKind.NO_REFERENCE_LIST to "No reference list",
            IssueKind.CITED_NOT_LISTED to "Cited but not in the list",
            IssueKind.LISTED_NOT_CITED to "In the list but never cited",
            IssueKind.AMBIGUOUS to "Ambiguous: more than one entry fits",
            IssueKind.YEAR_MISMATCH to "Year differs between citation and entry",
            IssueKind.AUTHOR_SPELLING to "Author spelled differently in citation and entry",
            IssueKind.AUTHORS_DIFFER to "Authors differ between citation and entry",
            IssueKind.SUFFIX_UNCLEAR to "Year letter (a, b) on one side only",
            IssueKind.CITED_INCONSISTENTLY to "Possibly one work cited two ways",
            IssueKind.DUPLICATE_ENTRY to "Duplicate entries",
            IssueKind.PREPRINT_AND_PUBLISHED to "A preprint and its published version, both in the list",
        )
        for ((kind, title) in titles) {
            val of = issues(kind)
            if (of.isEmpty()) continue
            sb.append("\n$title (${of.size})\n")
            for (i in of) sb.append("  ").append(if (i.ref != null) "line ${lineOf(i.ref.start)}: " else if (i.entries.isNotEmpty()) "line ${lineOf(i.entries[0].start)}: " else "").append(i.message).append('\n')
        }
        return sb.toString()
    }
}

/** Two descriptions of works compared: is this the same work? Used for entries against the library and for duplicates. */
object Works {
    /**
     * WHAT A TYPED ENTRY OR CITATION IS TAKEN TO MEAN, never whether two items are one work: typed text has no address, so
     * likeness is all there is, and what comes of it is shown to the person (a proposal, a report). Never asked of live
     * citations ([LiveStyle]), of two items of a library ([Same.judge]), or of anything that is then done unseen.
     */
    fun same(a: Work, b: Work, titleAtLeast: Double = 0.6): Boolean {
        // (one DOI and two titles: the chapters of a book under the book's)
        if (a.doi.isNotEmpty() && b.doi.isNotEmpty()) return normalDoi(a.doi) == normalDoi(b.doi) && (a.title.isEmpty() || b.title.isEmpty() || Names.titleSimilarity(a.title, b.title) >= 0.5 || begins(a.title, b.title))
        val fa = a.authors.firstOrNull()?.family ?: return false
        val fb = b.authors.firstOrNull()?.family ?: return false
        if (!Names.sameFamily(fa, fb)) return false
        val sameYear = a.year == null || b.year == null || a.year == b.year
        if (a.title.isEmpty() || b.title.isEmpty()) return a.year != null && a.year == b.year && a.authors.size == b.authors.size
        if (Same.signs(a.title) != Same.signs(b.title)) return false
        val sim = Names.titleSimilarity(a.title, b.title)
        // a wrong year is exactly what a list gets wrong: the same first author and the same title are still the same work
        if (!sameYear) return sim >= 0.9
        if (sim >= titleAtLeast) return true
        // a title given without its subtitle ("The slow archive" for "The slow archive: Notes on keeping")
        val wa = Names.titleWords(a.title); val wb = Names.titleWords(b.title)
        val (small, big) = if (wa.size <= wb.size) wa to wb else wb to wa
        return small.size >= 2 && big.containsAll(small) && begins(a.title, b.title)
    }
    private fun begins(a: String, b: String): Boolean { val x = Names.fold(a); val y = Names.fold(b); return x.startsWith(y) || y.startsWith(x) }

    /** The one work of [library] an entry as typed is, or null: by its DOI where the title agrees, else by what it says. */
    fun known(e: Work, library: ReferenceLibrary): Work? = (if (e.doi.isNotEmpty()) library.byDoi(e.doi)?.takeIf { same(e, it) } else null) ?: library.works().filter { same(e, it) }.singleOrNull()

    /** Whether a typed entry is certainly the work a live citation carries: what is then written over it may not be another ([WordFile.made]). A kind the entry does not say is no difference. */
    fun surely(e: Work, cited: Work): Boolean = Same.judge(side(if (e.type.isEmpty()) e.copy(type = cited.type) else e), side(cited)) == Same.Is.SAME
    private fun side(w: Work) = Same.Side(CslJson.item(w), w)
}

/** Matches citations to entries and entries to citations, and says what does not fit. Rules only. */
object Matcher {
    internal enum class Fit { FULL, NEAR, FIRST, NONE }

    /** How well the names of a citation fit the authors of a work. */
    internal fun fit(ref: CiteRef, work: Work): Fit {
        if (work.authors.isEmpty() || ref.authors.isEmpty()) return Fit.NONE
        val n = work.authors.size
        var near = false
        var allFit = true
        for ((i, cited) in ref.authors.withIndex()) {
            val listed = work.authors.getOrNull(i)?.family
            when {
                listed == null -> allFit = false
                Names.sameFamily(cited, listed) -> {}
                Names.nearFamily(cited, listed) -> near = true
                else -> { if (i == 0) return Fit.NONE; allFit = false }
            }
        }
        // "et al." stands for at least one more name; without it the citation claims to name them all
        val countOk = when {
            ref.etAl -> n > ref.authors.size || work.etAl
            else -> n == ref.authors.size && !work.etAl
        }
        val firstSame = Names.sameFamily(ref.authors[0], work.authors[0].family)
        return when {
            allFit && countOk && !near -> Fit.FULL
            allFit && countOk -> Fit.NEAR
            firstSame -> Fit.FIRST
            else -> Fit.NONE
        }
    }

    // A cite key as people and tools commonly build it: name, year, perhaps a letter or a word ("smith2019", "smith_2019a", "smithEtAl2019birds").
    private val keyShape = Regex("""^([\p{L}]+?)(?:[_:\-.]?(?:etal|EtAl|et_al))?[_:\-.]?((?:1[5-9]|20)\d\d)([a-z](?!\p{L}))?(?:[_:\-.]?\p{L}.*)?$""")

    /** A key read as a name and a year when no library knows it. */
    fun keyAsCitation(ref: CiteRef): CiteRef? {
        val m = keyShape.find(ref.key) ?: return null
        return ref.copy(kind = CiteKind.AUTHOR_DATE, authors = listOf(m.groupValues[1]), year = m.groupValues[2].toInt(), suffix = m.groupValues[3])
    }

    private val notMla = setOf("author-date", "vancouver", "ieee")
    private val mlaHeadings = setOf("works cited", "cited works", "work cited", "ouvrages cites")

    /**
     * What the list and the library know, for the readings of [InText] that are only safe with it: family names
     * of several words, which `@name` is a key, and whether this is an MLA document (a list that is not numbered,
     * has no entry in an author–date, Vancouver or IEEE shape, and either an MLA-shaped entry or MLA's heading).
     */
    internal fun hints(section: ReferenceSection?, entries: List<RefEntry>, library: ReferenceLibrary?, roundNumbers: Boolean): ReadHints {
        val families = HashSet<String>()
        fun add(w: Work) { for (p in w.authors) { val f = Names.fold(p.family); if (f.contains(' ')) families += f } }
        entries.forEach { add(it.work) }
        library?.works()?.forEach(::add)
        val known: (String) -> Boolean = { key ->
            library?.byKey(key) != null || keyAsCitation(CiteRef(0, 0, key, CiteKind.KEY, key = key))?.let { r ->
                entries.any { e -> e.work.authors.firstOrNull()?.let { Names.sameFamily(r.authors[0], it.family) || Names.nearFamily(r.authors[0], it.family) } == true }
            } == true
        }
        val heading = section?.let { Names.fold(it.heading.trim('#', '*', '_', ' ', ':')) } ?: ""
        val mla = entries.isNotEmpty() && entries.none { it.label != null || it.shape in notMla } && (entries.any { it.shape == "mla" } || mlaHeadings.any { heading.endsWith(it) })
        return ReadHints(
            families = families, keyKnown = known,
            roundNumbers = if (roundNumbers) entries.mapNotNull { it.label }.toSet() else null,
            authorPage = if (mla) entries.map { it.work } else null,
        )
    }

    fun check(text: String, library: ReferenceLibrary? = null): DocumentReport {
        val section = RefList.find(text)
        val entries = if (section == null) emptyList() else RefList.entries(text, section)
        // the list's own labels and years are not citations
        fun inBody(c: Citation) = section == null || c.end <= section.headingStart || c.start >= section.end
        val hints = hints(section, entries, library, roundNumbers = false)
        var citations = InText.read(text, hints).filter(::inBody)
        // Numbers in round brackets are only looked for in a document whose list is numbered and which cites in no
        // square bracket: a text that writes [1] means something else by "(1)".
        if (entries.any { it.label != null } && citations.none { it.kind == CiteKind.NUMBERED && it.text.startsWith("[") }) {
            citations = InText.read(text, hints(section, entries, library, roundNumbers = true)).filter(::inBody)
        }
        val links = LinkedHashMap<CiteRef, RefEntry>()
        val issues = ArrayList<Issue>()
        val unlisted = ArrayList<CiteRef>()
        val anyLabel = entries.any { it.label != null }

        fun name(e: RefEntry) = e.work.label()
        fun missing(ref: CiteRef, why: String) { unlisted += ref; if (section != null) issues += Issue(IssueKind.CITED_NOT_LISTED, why, ref) }

        fun authorDate(ref: CiteRef, shown: String, lenient: Boolean) {
            val fits = entries.map { it to fit(ref, it.work) }.filter { it.second != Fit.NONE }
            fun sameYear(e: RefEntry) = e.work.year == ref.year
            fun ambiguous(of: List<RefEntry>) { issues += Issue(IssueKind.AMBIGUOUS, "$shown fits ${of.size} entries: " + of.joinToString("; ") { name(it) }, ref, of) }

            val full = fits.filter { it.second == Fit.FULL || (lenient && it.second == Fit.FIRST) }.map { it.first }
            val exact = full.filter { sameYear(it) && it.work.yearSuffix == ref.suffix }
            if (exact.size == 1) { links[ref] = exact[0]; return }
            if (exact.size > 1) return ambiguous(exact)

            // the letter is missing on one side: fine when only one entry could be meant
            val looseLetter = full.filter { sameYear(it) && (it.work.yearSuffix.isEmpty() || ref.suffix.isEmpty()) }
            if (looseLetter.size == 1) {
                val e = looseLetter[0]
                links[ref] = e
                issues += Issue(IssueKind.SUFFIX_UNCLEAR, "$shown is listed as ${name(e)}: the year letter is on one side only", ref, listOf(e))
                return
            }
            if (looseLetter.size > 1) return ambiguous(looseLetter)

            val close = fits.filter { (it.second == Fit.NEAR || it.second == Fit.FIRST) && sameYear(it.first) && (it.first.work.yearSuffix == ref.suffix || ref.suffix.isEmpty() || it.first.work.yearSuffix.isEmpty()) }
            if (close.size == 1) {
                val (e, how) = close[0]
                links[ref] = e
                issues += if (how == Fit.NEAR) Issue(IssueKind.AUTHOR_SPELLING, "$shown is listed as ${name(e)}: a name is spelled differently", ref, listOf(e))
                else Issue(IssueKind.AUTHORS_DIFFER, "$shown is listed as ${name(e)} (${e.work.authors.size} author${if (e.work.authors.size == 1) "" else "s"}${if (e.work.etAl) " and more" else ""}): the citation names them differently", ref, listOf(e))
                return
            }
            if (close.size > 1) return ambiguous(close.map { it.first })

            val otherYear = full.filter { !sameYear(it) }
            if (otherYear.size == 1) {
                val e = otherYear[0]
                links[ref] = e
                issues += Issue(IssueKind.YEAR_MISMATCH, "$shown is listed with another year: ${name(e)}", ref, listOf(e))
                return
            }
            missing(ref, if (otherYear.isEmpty()) "$shown has no entry" else "$shown has no entry; the list has the same names under " + otherYear.joinToString(", ") { (it.work.year?.toString() ?: "n.d.") + it.work.yearSuffix })
        }

        // MLA: names and a page, no year to go by. A short title, when given, chooses among works by the same names.
        fun authorPage(ref: CiteRef) {
            val short = Names.fold(ref.title)
            val fits = entries.map { it to fit(ref, it.work) }.filter { it.second != Fit.NONE && (short.isEmpty() || (Names.fold(it.first.work.title) + " ").startsWith("$short ")) }
            val full = fits.filter { it.second == Fit.FULL }.map { it.first }
            val loose = fits.filter { it.second != Fit.FULL }
            when {
                full.size == 1 -> links[ref] = full[0]
                full.size > 1 -> issues += Issue(IssueKind.AMBIGUOUS, "${ref.shown()} fits ${full.size} entries: " + full.joinToString("; ") { name(it) } + " (MLA tells them apart with a short title)", ref, full)
                loose.size == 1 -> {
                    val (e, how) = loose[0]
                    links[ref] = e
                    issues += if (how == Fit.NEAR) Issue(IssueKind.AUTHOR_SPELLING, "${ref.shown()} is listed as ${name(e)}: a name is spelled differently", ref, listOf(e))
                    else Issue(IssueKind.AUTHORS_DIFFER, "${ref.shown()} is listed as ${name(e)} (${e.work.authors.size} author${if (e.work.authors.size == 1) "" else "s"}${if (e.work.etAl) " and more" else ""}): the citation names them differently", ref, listOf(e))
                }
                loose.size > 1 -> issues += Issue(IssueKind.AMBIGUOUS, "${ref.shown()} fits ${loose.size} entries: " + loose.joinToString("; ") { name(it.first) }, ref, loose.map { it.first })
                else -> missing(ref, "${ref.shown()} has no entry")
            }
        }

        for (c in citations) for (ref in c.refs) when (ref.kind) {
            CiteKind.AUTHOR_PAGE -> authorPage(ref)
            CiteKind.NUMBERED -> {
                val e = if (anyLabel) entries.firstOrNull { it.label == ref.number } else entries.getOrNull(ref.number!! - 1)
                if (e != null) links[ref] = e else missing(ref, "[${ref.number}] has no entry" + if (entries.isNotEmpty()) " (the list has ${entries.size})" else "")
            }
            CiteKind.KEY -> {
                val known = library?.byKey(ref.key)
                if (known != null) {
                    val of = entries.filter { Works.same(it.work, known) }
                    when (of.size) {
                        1 -> links[ref] = of[0]
                        0 -> missing(ref, "@${ref.key} (${known.label()}) has no entry")
                        else -> issues += Issue(IssueKind.AMBIGUOUS, "@${ref.key} fits ${of.size} entries: " + of.joinToString("; ") { name(it) }, ref, of)
                    }
                } else {
                    val asCite = keyAsCitation(ref)
                    if (asCite == null) missing(ref, "@${ref.key} has no entry and is not a key the library knows")
                    else {
                        // the entry is linked under the reference as it stands in the text, not under the reading of its key
                        authorDate(asCite, "@${ref.key}", lenient = true)
                        links.remove(asCite)?.let { links[ref] = it }
                        for (i in issues.indices) if (issues[i].ref === asCite) issues[i] = issues[i].copy(ref = ref)
                        val at = unlisted.indexOfFirst { it === asCite }
                        if (at >= 0) unlisted[at] = ref
                    }
                }
            }
            CiteKind.AUTHOR_DATE -> authorDate(ref, ref.shown(), lenient = false)
        }

        if (section == null && citations.isNotEmpty()) issues += Issue(IssueKind.NO_REFERENCE_LIST, "${citations.size} citations, but no heading such as References or Bibliography opens a list")

        // Two unlisted citations a slip apart, in the same year: probably one work.
        val loose = unlisted.filter { it.kind == CiteKind.AUTHOR_DATE }.distinctBy { Names.familyFull(it.authors[0]) + it.year }
        for (i in loose.indices) for (j in i + 1 until loose.size) {
            if (loose[i].year == loose[j].year && Names.nearFamily(loose[i].authors[0], loose[j].authors[0])) {
                issues += Issue(IssueKind.CITED_INCONSISTENTLY, "${loose[i].shown()} and ${loose[j].shown()} look like one work written two ways", loose[i])
            }
        }

        val cited = links.values.toSet()
        for (e in entries) if (cited.none { it === e }) issues += Issue(IssueKind.LISTED_NOT_CITED, "${name(e)} is never cited", entries = listOf(e))

        for (i in entries.indices) for (j in i + 1 until entries.size) {
            val a = entries[i].work; val b = entries[j].work
            val sameDoi = a.doi.isNotEmpty() && normalDoi(a.doi) == normalDoi(b.doi) && Works.same(a, b)
            if (sameDoi || (a.doi.isEmpty() || b.doi.isEmpty()) && a.title.isNotEmpty() && a.year == b.year && Works.same(a, b, titleAtLeast = 0.85)) {
                issues += Issue(IssueKind.DUPLICATE_ENTRY, "${name(entries[i])} is listed twice (entries ${i + 1} and ${j + 1})" + if (sameDoi) ": same DOI" else "", entries = listOf(entries[i], entries[j]))
            }
        }
        // a preprint beside the article it became: by what the entries themselves say, or by what the library knows of them
        val twice = LinkedHashMap<Pair<Int, Int>, String>()
        for (p in Preprints.pairs(entries.map { e -> Placed(Preprints.csl(e.work) + ("id" to e.index.toString()), e.work, About()) })) twice[p.preprint.id.toInt() to p.published.id.toInt()] = if (p.sure) p.words() else "it looks so: " + p.words()
        if (library != null) {
            val at = entries.map { Works.known(it.work, library) }
            for ((i, w) in at.withIndex()) { val p = w?.let { library.published(it) } ?: continue; val j = at.indexOfFirst { it == p.work }; if (j >= 0 && j != i) twice[i to j] = "they are one work in your library" }
        }
        for ((ij, why) in twice) issues += Issue(IssueKind.PREPRINT_AND_PUBLISHED, "${name(entries[ij.first])} is the preprint of ${name(entries[ij.second])}, and both are listed ($why): the same work twice", entries = listOf(entries[ij.first], entries[ij.second]))
        return DocumentReport(text, section, citations, entries, links, issues)
    }
}

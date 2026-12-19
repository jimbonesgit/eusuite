package com.eumeter.eureferences

/**
 * The public record of works, asked only when the person asks. Nothing else in the core touches a network; an
 * implementation of this is the one place that may.
 */
interface WorkLookup {
    /** The record for a DOI, or null when the source has none. */
    fun byDoi(doi: String): Work?
    /** Candidate records for a work known by its title and perhaps its first author and year, best first. */
    fun search(title: String, author: String = "", year: Int? = null): List<Work>
}

/** One field where the person's entry and the public record differ, as a proposal: [old] is theirs, [new] the record's. */
data class FieldCorrection(val field: String, val old: String, val new: String, val reason: String)

/** Turns the difference between an entry and a record of the same work into proposed corrections. */
object Compare {
    private fun dash(p: String) = p.replace(Regex("""\s*[-–—]+\s*"""), "–")
    private fun people(l: List<Person>) = l.joinToString("; ") { if (it.given.isBlank()) it.family else "${it.family}, ${it.given}" }

    /**
     * What [record] would change in [mine]. Only differences that matter are named: a field the record lacks is
     * never a correction, and a title that differs only in capitals or punctuation is left alone.
     */
    fun differences(mine: Work, record: Work): List<FieldCorrection> {
        val out = ArrayList<FieldCorrection>()
        if (record.year != null && mine.year != record.year) {
            out += FieldCorrection("year", mine.year?.toString() ?: "", record.year.toString(), if (mine.year == null) "year missing" else "year differs")
        }
        if (record.authors.isNotEmpty()) {
            val a = mine.authors; val b = record.authors
            val why = when {
                a.isEmpty() -> "authors missing"
                a.size != b.size && !(mine.etAl && a.size < b.size) -> "${a.size} author${if (a.size == 1) "" else "s"} listed, the record has ${b.size}"
                else -> a.indices.firstNotNullOfOrNull { i ->
                    when {
                        Names.sameFamily(a[i].family, b[i].family) -> null
                        Names.nearFamily(a[i].family, b[i].family) -> "author spelled ${a[i].family}, the record has ${b[i].family}"
                        else -> "author ${i + 1} is ${a[i].family}, the record has ${b[i].family}"
                    }
                }
            }
            if (why != null) out += FieldCorrection("authors", people(a), people(b), why)
        }
        if (record.title.isNotEmpty() && Names.fold(mine.title) != Names.fold(record.title)) {
            out += FieldCorrection("title", mine.title, record.title, if (mine.title.isEmpty()) "title missing" else "title differs")
        }
        // a journal is often written abbreviated, which is not an error: only a missing or quite different one is named
        if (record.container.isNotEmpty() && (mine.container.isEmpty() || (Names.titleSimilarity(mine.container, record.container) < 0.3 && !abbreviates(mine.container, record.container)))) {
            out += FieldCorrection("container", mine.container, record.container, if (mine.container.isEmpty()) "journal or book missing" else "journal or book differs")
        }
        fun plain(field: String, a: String, b: String, what: String) {
            if (b.isNotEmpty() && a.trim() != b.trim()) out += FieldCorrection(field, a, b, if (a.isEmpty()) "$what missing" else "$what differs")
        }
        plain("volume", mine.volume, record.volume, "volume")
        plain("issue", mine.issue, record.issue, "issue")
        plain("pages", dash(mine.pages), dash(record.pages), "pages")
        if (record.doi.isNotEmpty() && normalDoi(mine.doi) != normalDoi(record.doi)) {
            out += FieldCorrection("doi", mine.doi, bareDoi(record.doi), if (mine.doi.isEmpty()) "DOI missing" else "DOI differs")
        }
        if (record.publisher.isNotEmpty() && mine.publisher.isEmpty() && mine.kind() != "article") out += FieldCorrection("publisher", "", record.publisher, "publisher missing")
        return out
    }

    /** "J Exp Stud" for "Journal of Experimental Studies": each written word begins a word of the full name, in order. */
    private fun abbreviates(short: String, full: String): Boolean {
        val s = Names.fold(short).split(' ').filter { it.isNotEmpty() }
        val f = Names.titleWords(full).let { keep -> Names.fold(full).split(' ').filter { it in keep } }
        if (s.isEmpty() || f.isEmpty()) return false
        var at = 0
        for (w in s) {
            while (at < f.size && !f[at].startsWith(w)) at++
            if (at == f.size) return false
            at++
        }
        return true
    }

    /** [mine] with the fields of the corrections passed in taken from [record], and no others. */
    fun take(mine: Work, record: Work, corrections: List<FieldCorrection>): Work {
        var w = mine
        for (c in corrections) w = when (c.field) {
            "year" -> w.copy(year = record.year)
            "authors" -> w.copy(authors = record.authors, etAl = record.etAl)
            "title" -> w.copy(title = record.title)
            "container" -> w.copy(container = record.container)
            "volume" -> w.copy(volume = record.volume)
            "issue" -> w.copy(issue = record.issue)
            "pages" -> w.copy(pages = dash(record.pages))
            "doi" -> w.copy(doi = bareDoi(record.doi))
            "publisher" -> w.copy(publisher = record.publisher)
            else -> w
        }
        return w
    }

    /**
     * Looks one work up: by its DOI when it has one, else by title, first author and year, taking a candidate only
     * when exactly one is the same work. Returns the record found, or null when the source cannot say.
     */
    fun find(mine: Work, source: WorkLookup): Work? {
        if (mine.doi.isNotEmpty()) source.byDoi(mine.doi)?.let { return it }
        if (mine.title.isEmpty()) return null
        val same = source.search(mine.title, mine.authors.firstOrNull()?.family ?: "", mine.year).filter { c ->
            Names.titleSimilarity(mine.title, c.title) >= 0.8 &&
                (mine.authors.isEmpty() || c.authors.isEmpty() || Names.sameFamily(mine.authors[0].family, c.authors[0].family) || Names.nearFamily(mine.authors[0].family, c.authors[0].family))
        }
        return same.singleOrNull()
    }
}

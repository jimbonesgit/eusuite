package com.eumeter.eureferences

import java.net.URLEncoder

// The JVM side of checking against PubMed (Lookup.kt holds the comparing).

/**
 * PubMed, through the public "E-utilities" of the library that keeps it (eutils.ncbi.nlm.nih.gov). It answers in two
 * steps: a search gives numbers (PMIDs), a summary gives the works behind numbers. [fetch] turns an address into the
 * body of the answer, or null for "not found"; tests pass fixtures or a stand-in on this computer, and never the real one.
 * The request names the program ("tool=eureferences") and nothing about the person: no address of theirs, no key.
 */
class PubMedLookup(private val base: String = BASE, private val fetch: (String) -> String?) : WorkLookup {
    /** PubMed's numbers for a search, at most five. */
    private fun numbers(address: String): List<String> {
        val body = fetch(address) ?: return emptyList()
        return Json.list(Json.obj(Json.obj(Json.parse(body))?.get("esearchresult"))?.get("idlist")).map { Json.text(it) }.filter { n -> n.isNotEmpty() && n.all { it.isDigit() } }
    }

    /** The works behind [ids], each with its number. */
    fun summaries(ids: List<String>): List<Pair<String, Work>> {
        if (ids.isEmpty()) return emptyList()
        val body = fetch(summaryAddress(ids, base)) ?: return emptyList()
        val result = Json.obj(Json.obj(Json.parse(body))?.get("result")) ?: return emptyList()
        return ids.mapNotNull { id -> Json.obj(result[id])?.takeIf { it["error"] == null }?.let { id to work(it) } }
    }

    fun byPmid(pmid: String): Work? = number(pmid)?.let { summaries(listOf(it)).firstOrNull()?.second }

    override fun byDoi(doi: String): Work? {
        val found = summaries(numbers(doiAddress(doi, base)))
        // a search that knows no such DOI may answer with something else: only the one that says this DOI is it
        return found.map { it.second }.firstOrNull { normalDoi(it.doi) == normalDoi(doi) }
    }

    override fun search(title: String, author: String, year: Int?): List<Work> = summaries(numbers(searchAddress(title, author, year, base))).map { it.second }

    companion object {
        const val BASE = "https://eutils.ncbi.nlm.nih.gov/entrez/eutils"
        private const val WHO = "&tool=eureferences"
        private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")

        /** "PMID: 31452104", "pmid31452104" or the number alone; null when it is no PubMed number. */
        fun number(typed: String): String? = Regex("""(?i)^\s*(?:pmid\s*:?\s*)?(\d{1,9})\s*$""").matchEntire(typed)?.groupValues?.get(1)?.trimStart('0')?.takeIf { it.isNotEmpty() }

        fun doiAddress(doi: String, base: String = BASE): String = "$base/esearch.fcgi?db=pubmed&retmode=json&retmax=5&term=" + enc(normalDoi(doi) + "[doi]") + WHO

        fun searchAddress(title: String, author: String, year: Int?, base: String = BASE): String {
            // PubMed reads brackets and quotes as its own signs: the title goes as plain words
            val words = title.replace(Regex("""[\[\]"():]"""), " ").replace(Regex("\\s+"), " ").trim()
            val term = listOfNotNull("$words[Title]", author.takeIf { it.isNotBlank() }?.let { "$it[Author]" }, year?.let { "$it[pdat]" }).joinToString(" AND ")
            return "$base/esearch.fcgi?db=pubmed&retmode=json&retmax=5&term=" + enc(term) + WHO
        }

        fun summaryAddress(ids: List<String>, base: String = BASE): String = "$base/esummary.fcgi?db=pubmed&retmode=json&id=" + ids.joinToString(",") + WHO

        /** One summary as a [Work]. PubMed gives initials, not given names. */
        fun work(m: Map<*, *>): Work {
            fun t(name: String) = Json.text(m[name]).replace(Regex("\\s+"), " ").trim()
            val people = Json.list(m["authors"]).mapNotNull { Json.obj(it) }.filter { Json.text(it["authtype"]).let { k -> k.isEmpty() || k == "Author" || k == "CollectiveName" } }.map { a ->
                val name = Json.text(a["name"]).trim(); val last = name.substringAfterLast(' ', "")
                // "Okafor JA": the last word in capitals is the initials; a group ("The Tidal Consortium") is one name
                if (last.isNotEmpty() && last.length <= 4 && last.all { it.isUpperCase() } && name.contains(' ')) Person(name.substringBeforeLast(' '), last.toList().joinToString(" ") { "$it." })
                else Person(name, literal = true)
            }
            val ids = Json.list(m["articleids"]).mapNotNull { Json.obj(it) }.associate { Json.text(it["idtype"]) to Json.text(it["value"]) }
            val date = t("pubdate").ifEmpty { t("epubdate") }
            val kinds = Json.list(m["pubtype"]).map { Json.text(it) }
            return Work(
                type = if (kinds.any { it.startsWith("Book") }) "book" else "article-journal",
                authors = people, year = Regex("""\b(1[5-9]\d\d|20\d\d)\b""").find(date)?.value?.toInt(),
                title = t("title").removeSuffix(".").removeSurrounding("[", "]"),
                container = t("fulljournalname").ifEmpty { t("source") }, volume = t("volume"), issue = t("issue"), pages = t("pages").replace(Regex("""\s*[-–—]+\s*"""), "–"),
                doi = bareDoi(ids["doi"].orEmpty()),
            )
        }
    }
}

/** PubMed as a record to ask ([RecordSource]). [base] is another address only in tests (a stand-in on this computer). */
class PubMedSource(val base: String = PubMedLookup.BASE) : RecordSource {
    override val name = "PubMed"
    override val host: String = java.net.URI.create(base).let { it.host + if (it.port > 0 && it.port != 443) ":${it.port}" else "" }
    override val about = "The index of medicine and the life sciences kept by the United States National Library of Medicine: journal articles."
    override val sends = "The address shown, which says the program asking is called “eureferences”. No name, no account, no cookie, nothing else of your library."
    override val steps = "PubMed answers in two steps: the first address gives its numbers for the work, the second (“esummary”) is asked with the numbers it answered."
    private val then = "$base/esummary.fcgi?db=pubmed&retmode=json&id=(the numbers it answered)&tool=eureferences"
    override fun asks(w: Work): List<String> = listOfNotNull(
        w.doi.takeIf { it.isNotEmpty() }?.let { PubMedLookup.doiAddress(it, base) },
        w.title.takeIf { it.isNotEmpty() }?.let { PubMedLookup.searchAddress(it, w.authors.firstOrNull()?.family.orEmpty(), w.year, base) }).let { if (it.isEmpty()) it else it + then }
    override fun lookup(fetch: (String) -> String?): WorkLookup = PubMedLookup(base, fetch)
    override fun get(address: String): String? { require(address.startsWith(base)) { "not ${name}'s address: $address" }; return CrossrefLookup.get(address, name) }
    override val idName = "PubMed number"
    override fun idAddress(typed: String): String? = PubMedLookup.number(typed)?.let { PubMedLookup.summaryAddress(listOf(it), base) }
    override fun byId(typed: String, fetch: (String) -> String?): RecordSource.Found? {
        val n = PubMedLookup.number(typed) ?: return null
        return PubMedLookup(base, fetch).byPmid(n)?.let { RecordSource.Found(it, mapOf("PMID" to n)) }
    }
}

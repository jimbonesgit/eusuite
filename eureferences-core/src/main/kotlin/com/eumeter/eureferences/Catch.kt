package com.eumeter.eureferences

/**
 * WHICH WORK A WEB PAGE IS ABOUT, AND WHAT THE PAGE ITSELF SAYS OF IT (docs/EUREFERENCES_CONNECTOR.md §4.5; Jim,
 * 2026-12-21: "all in the doc and decision recs look good go ahead").
 *
 * eubrowser's page reader only collects: the address, the page's `meta` tags, its JSON-LD and microdata, its `link`
 * elements, its COinS spans, the DOIs standing in its text. Everything is decided here, by rule, with no request to
 * anyone:
 *
 * 1. THE IDENTIFIER, in order of trust: what the page declares of itself (`citation_doi`, `citation_pmid`,
 *    `citation_arxiv_id`, `citation_isbn`, `dc.identifier`, `prism.doi`, JSON-LD `identifier` / `sameAs`), then the
 *    address (doi.org/…, …/doi/10.…, PubMed, arXiv), then the page's `rel="canonical"` and `rel="cite-as"` links. A
 *    DOI that only stands in the text is ON the page and never the page's own: an article's reference list is full of
 *    other works' DOIs ([Seen.onPage]).
 * 2. THE PAGE'S OWN WORDS, by the published conventions and no site's private layout: Highwire `citation_*` (what
 *    Google Scholar asks of publishers), bepress, eprints, PRISM, Dublin Core, schema.org as JSON-LD or microdata, one
 *    COinS span, Open Graph, and last the plain title.
 *
 * Written from the conventions as they are published. Nothing here is taken from Zotero's translators.
 */
object Catch {
    /** What names a work whatever a site looks like this week. */
    data class Ids(val doi: String = "", val pmid: String = "", val pmcid: String = "", val arxiv: String = "", val isbn: String = "") {
        val any: Boolean get() = doi.isNotEmpty() || pmid.isNotEmpty() || pmcid.isNotEmpty() || arxiv.isNotEmpty() || isbn.isNotEmpty()
        /** These, and from [o] what these lack. */
        fun or(o: Ids) = Ids(doi.ifEmpty { o.doi }, pmid.ifEmpty { o.pmid }, pmcid.ifEmpty { o.pmcid }, arxiv.ifEmpty { o.arxiv }, isbn.ifEmpty { o.isbn })
        fun json(): Map<String, Any?> = LinkedHashMap<String, Any?>().also { m ->
            if (doi.isNotEmpty()) m["doi"] = doi; if (pmid.isNotEmpty()) m["pmid"] = pmid; if (pmcid.isNotEmpty()) m["pmcid"] = pmcid
            if (arxiv.isNotEmpty()) m["arxiv"] = arxiv; if (isbn.isNotEmpty()) m["isbn"] = isbn
        }
        /** In words: "DOI 10.1000/example". */
        fun words(): String = listOfNotNull(doi.takeIf { it.isNotEmpty() }?.let { "DOI $it" }, pmid.takeIf { it.isNotEmpty() }?.let { "PubMed number $it" },
            arxiv.takeIf { it.isNotEmpty() }?.let { "arXiv number $it" }, isbn.takeIf { it.isNotEmpty() }?.let { "ISBN $it" }, pmcid.takeIf { it.isNotEmpty() }).joinToString(", ")
        companion object {
            fun of(v: Any?): Ids { val o = Json.obj(v) ?: return Ids(); return Ids(bareDoi(Json.text(o["doi"])), Json.text(o["pmid"]), Json.text(o["pmcid"]), Json.text(o["arxiv"]), Json.text(o["isbn"])) }
        }
    }

    /** A PDF the page itself offers, and why it is taken to be this work's. */
    class Pdf(val address: String, val says: String)

    /** What one page (or one selection, or one link) comes to. */
    class Seen(
        val ids: Ids,
        /** Where the identifier was read, in words; empty when there is none. */
        val idFrom: String,
        /** The work as the page alone gives it, a CSL item without an id. */
        val item: Map<String, Any?>,
        val pdf: Pdf?,
        /** The page's keywords: offered as tags, never put on by themselves. */
        val keywords: List<String>,
        /** DOIs that stand in the page's text and are not its own. */
        val onPage: List<String>,
        /** The page says of itself, by a convention publishers keep, that it is a work. */
        val scholarly: Boolean,
    ) {
        /** The page names a work: by an identifier, or by a convention that says so. A plain web page does not. */
        val names: Boolean get() = ids.any || scholarly
        val work: Work get() = CslJson.works(listOf(item)).first()
    }

    private const val PAGE = "the page's own details"
    private val doiIn = Regex(DOI)
    private val tags = Regex("<[^>]+>")
    private fun clean(s: String) = tags.replace(s, "").replace(Regex("\\s+"), " ").trim()

    // ── the address ──────────────────────────────────────────────────────

    /** What an address alone names. */
    fun fromAddress(address: String): Ids {
        val u = runCatching { java.net.URI(address.trim()) }.getOrNull() ?: return Ids()
        val host = u.host?.lowercase()?.removePrefix("www.") ?: return Ids()
        val path = runCatching { java.net.URLDecoder.decode(u.rawPath.orEmpty().replace("+", "%2B"), Charsets.UTF_8) }.getOrDefault(u.path.orEmpty())
        Regex("""^/(?:abs|pdf|html|format)/((?:\d{4}\.\d{4,5}|[a-z-]+(?:\.[A-Z]{2})?/\d{7}))(?:v\d+)?(?:\.pdf)?$""").find(path)?.takeIf { host == "arxiv.org" || host.endsWith(".arxiv.org") }?.let { return Ids(arxiv = it.groupValues[1]) }
        if (host == "pubmed.ncbi.nlm.nih.gov") Regex("""^/(\d{1,9})/?$""").find(path)?.let { return Ids(pmid = it.groupValues[1]) }
        if (host.endsWith("ncbi.nlm.nih.gov")) {
            Regex("""^/pubmed/(\d{1,9})/?$""").find(path)?.let { return Ids(pmid = it.groupValues[1]) }
            Regex("""/articles/(PMC\d+)""", RegexOption.IGNORE_CASE).find(path)?.let { return Ids(pmcid = it.groupValues[1].uppercase()) }
        }
        Regex("""/isbn/((?:97[89])?\d{9}[\dXx])(?:/|$)""").find(path.replace("-", ""))?.let { return Ids(isbn = it.groupValues[1].uppercase()) }
        val m = doiIn.find(path) ?: return Ids()
        // the resolver's own address is the DOI and nothing else; a publisher's goes on after it
        var d = m.value
        if (host != "doi.org" && host != "dx.doi.org") {
            d = d.replace(Regex("""/(?:full|abstract|pdf|epdf|html|meta|figures|references|metrics|citations|tables)/?$"""), "").replace(Regex("""(?:\.full)?(?:\.pdf)?(?:\+html)?$"""), "")
            if (d.startsWith("10.1101/")) d = d.replace(Regex("""v\d+$"""), "")
        }
        return Ids(doi = bareDoi(d.trimEnd('/')))
    }

    private fun isbn(s: String): String = s.filter { it.isDigit() || it == 'X' || it == 'x' }.uppercase().takeIf { it.length == 10 || it.length == 13 }.orEmpty()

    /** An identifier written anywhere: "doi:10.1/x", "https://doi.org/10.1/x", "PMID: 123", "arXiv:2101.00001", "ISBN 978-…". */
    fun fromText(text: String): Ids {
        val t = text.trim()
        val doi = doiIn.find(t)?.value?.let(::bareDoi).orEmpty()
        val pmid = Regex("""(?i)\bpmid\s*:?\s*(\d{1,9})\b""").find(t)?.groupValues?.get(1).orEmpty()
        val pmcid = Regex("""\bPMC\d{3,9}\b""").find(t)?.value.orEmpty()
        val arxiv = Regex("""(?i)\barxiv\s*:\s*(\d{4}\.\d{4,5}|[a-z-]+(?:\.[A-Z]{2})?/\d{7})""").find(t)?.groupValues?.get(1).orEmpty()
        val isbn = Regex("""(?i)\bisbn(?:-1[03])?\s*:?\s*([\d][\d\s-]{8,16}[\dXx])""").find(t)?.groupValues?.get(1)?.let(::isbn).orEmpty()
        return Ids(doi, pmid, pmcid, arxiv, isbn)
    }

    // ── the page ─────────────────────────────────────────────────────────

    private class Meta(pairs: List<*>) {
        private val by = LinkedHashMap<String, ArrayList<String>>()
        init {
            for (p in pairs) { val l = Json.list(p); val k = Json.text(l.getOrNull(0)).trim().lowercase(); val v = Json.text(l.getOrNull(1)).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) by.getOrPut(k) { ArrayList() } += v }
        }
        fun all(vararg keys: String): List<String> = keys.firstNotNullOfOrNull { by[it] } ?: emptyList()
        fun one(vararg keys: String): String = all(*keys).firstOrNull().orEmpty()
        fun any(prefix: String): Boolean = by.keys.any { it.startsWith(prefix) }
    }

    private fun person(s: String): Map<String, Any?>? {
        val t = clean(s).trim().trimEnd(',', ';'); if (t.isEmpty() || t.startsWith("http")) return null
        val p = Names.parseList(t.replace(";", ",")).first.firstOrNull() ?: return null
        return if (p.literal) mapOf("literal" to p.family) else if (p.given.isBlank()) mapOf("family" to p.family) else linkedMapOf("family" to p.family, "given" to p.given)
    }
    private fun people(l: List<String>): List<Map<String, Any?>> = l.mapNotNull(::person)

    /** A date as a site writes it ("2019/03/04", "2019-03-04T10:00:00Z", "Mar 2019") as a CSL date; null when no year can be read. */
    internal fun date(s: String): Map<String, Any?>? {
        val t = s.trim(); if (t.isEmpty()) return null
        val d = CslDate.of(t.substringBefore('T').takeIf { Regex("""^\d{4}-\d\d-\d\d""").containsMatchIn(t) } ?: t)
        if (d != null && "date-parts" in d) return d
        val y = Regex("""\b(1[5-9]\d\d|20\d\d)\b""").find(t)?.value?.toInt() ?: return null
        return mapOf("date-parts" to listOf(listOf(y.toDouble())))
    }

    private val SCHOLARLY = listOf("ScholarlyArticle", "MedicalScholarlyArticle", "Thesis", "Chapter", "Book", "Dataset", "Report", "TechArticle")
    private val OTHER = listOf("NewsArticle", "ReportageNewsArticle", "OpinionNewsArticle", "BlogPosting", "Article", "SoftwareSourceCode", "VideoObject", "WebPage")
    private fun kinds(o: Map<*, *>): List<String> = (o["@type"].let { if (it is List<*>) it.map { x -> Json.text(x) } else listOf(Json.text(it)) }).map { it.substringAfterLast('/').substringAfterLast(':') }.filter { it.isNotEmpty() }

    /** The node of the page's JSON-LD (or microdata) that describes a work: a scholarly kind before a news one, the first of its kind. */
    private fun node(facts: Map<*, *>): Map<*, *>? {
        val found = ArrayList<Map<*, *>>()
        fun walk(v: Any?, depth: Int) {
            if (depth > 4) return
            when (v) {
                is List<*> -> v.forEach { walk(it, depth + 1) }
                is Map<*, *> -> { if (kinds(v).isNotEmpty()) found += v; walk(v["@graph"], depth + 1); walk(v["mainEntity"], depth + 1) }
                else -> {}
            }
        }
        for (s in Json.list(facts["ld"])) walk(if (s is String) runCatching { Json.parse(s) }.getOrNull() else s, 0)
        walk(facts["micro"], 0)
        val order = SCHOLARLY + OTHER
        return found.filter { n -> kinds(n).any { it in order } }.minByOrNull { n -> kinds(n).minOf { order.indexOf(it).let { i -> if (i < 0) 99 else i } } }
    }
    private fun ldText(v: Any?): String = when (v) { is Map<*, *> -> Json.text(v["name"]).ifEmpty { Json.text(v["@value"]) }.ifEmpty { Json.text(v["value"]) }; is List<*> -> ldText(v.firstOrNull()); else -> Json.text(v) }
    private fun ldList(v: Any?): List<Any?> = if (v is List<*>) v else listOfNotNull(v)
    private fun ldPeople(v: Any?): List<Map<String, Any?>> = ldList(v).mapNotNull { a ->
        val o = Json.obj(a) ?: return@mapNotNull person(Json.text(a))
        val family = Json.text(o["familyName"]); val given = Json.text(o["givenName"])
        when {
            family.isNotEmpty() -> if (given.isEmpty()) mapOf("family" to family) else linkedMapOf<String, Any?>("family" to family, "given" to given)
            kinds(o).any { it == "Organization" || it == "NewsMediaOrganization" } -> Json.text(o["name"]).takeIf { it.isNotEmpty() }?.let { mapOf("literal" to it) }
            else -> person(ldText(o))
        }
    }
    private fun ldIds(n: Map<*, *>): Ids {
        var ids = Ids(isbn = isbn(ldText(n["isbn"])))
        for (x in ldList(n["identifier"]) + ldList(n["sameAs"]) + ldList(n["@id"])) {
            val o = Json.obj(x)
            val what = Json.text(o?.get("propertyID")).lowercase(); val v = if (o == null) Json.text(x) else Json.text(o["value"]).ifEmpty { Json.text(o["@id"]) }
            ids = ids.or(when {
                what.endsWith("doi") && v.isNotEmpty() -> Ids(doi = bareDoi(v))
                what.endsWith("pmid") -> Ids(pmid = v.filter { it.isDigit() })
                what.endsWith("isbn") -> Ids(isbn = isbn(v))
                v.startsWith("http") -> fromAddress(v).let { if (Regex("""^https?://(?:dx\.)?doi\.org/""").containsMatchIn(v)) it else Ids() }
                else -> fromText(v).let { Ids(doi = it.doi, arxiv = it.arxiv) }.takeIf { o == null || what.isEmpty() } ?: Ids()
            })
        }
        return ids
    }

    /** One COinS span ("ctx_ver=Z39.88-2004&rft.atitle=…") as its keys and values. */
    private fun coins(title: String): Map<String, List<String>> {
        val out = LinkedHashMap<String, ArrayList<String>>()
        for (p in title.replace("&amp;", "&").split('&')) {
            val k = p.substringBefore('='); val v = runCatching { java.net.URLDecoder.decode(p.substringAfter('=', ""), Charsets.UTF_8) }.getOrDefault("").trim()
            if (k.isNotEmpty() && v.isNotEmpty()) out.getOrPut(k) { ArrayList() } += v
        }
        return out
    }

    private val SUPPLEMENT = Regex("""(?i)supp(?:l|orting)|\bSI\b|appendix|additional[-_ ]file|\bmmc\d""")

    /** The page as [facts] give it. Asks nobody. */
    fun see(facts: Map<*, *>): Seen {
        val url = Json.text(facts["url"]).trim()
        val meta = Meta(Json.list(facts["meta"]))
        val links = Json.list(facts["links"]).mapNotNull { Json.obj(it) }
        val ld = node(facts)
        val ldKinds = ld?.let(::kinds).orEmpty()
        val spans = Json.list(facts["coins"]).map { coins(Json.text(it)) }.filter { it.isNotEmpty() }
        val coin = spans.singleOrNull() ?: emptyMap()
        fun c(k: String) = coin[k]?.firstOrNull().orEmpty()
        // Highwire's names, and bepress's which are the same with a prefix
        fun hw(vararg names: String): List<String> = meta.all(*names.flatMap { listOf("citation_$it", "bepress_citation_$it") }.toTypedArray())
        fun hw1(vararg names: String) = hw(*names).firstOrNull().orEmpty()

        // 1. the identifier
        var from = PAGE
        var ids = Ids(
            doi = bareDoi(hw1("doi").ifEmpty { meta.one("prism.doi") }.ifEmpty { meta.one("eprints.id_number").takeIf { doiIn.containsMatchIn(it) }.orEmpty() }.let { doiIn.find(it)?.value ?: "" }),
            pmid = hw1("pmid").filter { it.isDigit() }, arxiv = hw1("arxiv_id").removePrefix("arXiv:"), isbn = isbn(hw1("isbn").ifEmpty { meta.one("book:isbn", "eprints.isbn") }),
        )
        for (v in meta.all("dc.identifier", "dcterms.identifier", "dc.identifier.doi")) ids = ids.or(if (v.startsWith("http")) fromAddress(v).let { Ids(doi = it.doi, arxiv = it.arxiv) } else fromText(if (v.startsWith("10.")) "doi:$v" else v))
        if (ld != null) ids = ids.or(ldIds(ld))
        coin["rft_id"]?.forEach { v -> ids = ids.or(if (v.startsWith("info:doi/")) Ids(doi = bareDoi(v.removePrefix("info:doi/"))) else if (v.startsWith("info:pmid/")) Ids(pmid = v.removePrefix("info:pmid/")) else Ids()) }
        if (!ids.any) { ids = fromAddress(url); from = "the address" }
        if (!ids.any) {
            ids = links.filter { Json.text(it["rel"]).lowercase().split(' ').any { r -> r == "canonical" || r == "cite-as" } }.map { fromAddress(Json.text(it["href"])) }.firstOrNull { it.any } ?: Ids()
            from = "a link the page gives to itself"
        } else if (from == PAGE) ids = ids.or(fromAddress(url).let { a -> if (ids.doi.isEmpty() || a.doi.isEmpty()) a else Ids() })
        if (!ids.any) from = ""

        // 2. the page's own words, each field from the first convention that has it
        val o = LinkedHashMap<String, Any?>()
        fun put(k: String, v: String) { val t = clean(v); if (t.isNotEmpty() && k !in o) o[k] = t }
        val eType = meta.one("eprints.type")
        val scholarly = meta.any("citation_title") || meta.any("bepress_citation_title") || meta.any("eprints.title") || meta.any("prism.") || ldKinds.any { it in SCHOLARLY } || coin.isNotEmpty() && c("rft.atitle").isNotEmpty()
        val type = when {
            hw1("journal_title", "journal_abbrev").isNotEmpty() || meta.one("prism.publicationname").isNotEmpty() -> "article-journal"
            hw1("conference_title", "conference").isNotEmpty() -> "paper-conference"
            hw1("inbook_title", "book_title").isNotEmpty() -> "chapter"
            hw1("dissertation_institution").isNotEmpty() -> "thesis"
            hw1("technical_report_institution", "technical_report_number").isNotEmpty() -> "report"
            ids.arxiv.isNotEmpty() || eType == "preprint" -> "article"
            eType.isNotEmpty() -> when (eType) { "article" -> "article-journal"; "thesis" -> "thesis"; "book_section" -> "chapter"; "conference_item" -> "paper-conference"; "book" -> "book"; "monograph" -> "report"; "dataset" -> "dataset"; else -> "document" }
            ldKinds.isNotEmpty() -> when (ldKinds.first { it in SCHOLARLY + OTHER }) {
                "ScholarlyArticle", "MedicalScholarlyArticle" -> "article-journal"; "Thesis" -> "thesis"; "Chapter" -> "chapter"; "Book" -> "book"; "Dataset" -> "dataset"; "Report" -> "report"
                "NewsArticle", "ReportageNewsArticle", "OpinionNewsArticle" -> "article-newspaper"; "BlogPosting" -> "post-weblog"; "SoftwareSourceCode" -> "software"; "VideoObject" -> "motion_picture"
                "Article", "TechArticle" -> if (ld?.get("isPartOf") != null && Json.text(ld["pageStart"]).isNotEmpty()) "article-journal" else "webpage"
                else -> "webpage"
            }
            c("rft.genre").isNotEmpty() -> when (c("rft.genre")) { "article" -> "article-journal"; "book" -> "book"; "bookitem" -> "chapter"; "proceeding", "conference" -> "paper-conference"; "report" -> "report"; "dissertation" -> "thesis"; else -> "document" }
            hw1("title").isNotEmpty() && ids.isbn.isNotEmpty() || meta.one("og:type").startsWith("book") -> "book"
            hw1("title").isNotEmpty() -> "document"
            meta.one("og:type").startsWith("video") -> "motion_picture"
            else -> "webpage"
        }
        o["type"] = type
        put("title", hw1("title")); put("title", meta.one("eprints.title")); put("title", meta.one("dc.title", "dcterms.title")); put("title", ld?.let { ldText(it["headline"]).ifEmpty { ldText(it["name"]) } }.orEmpty())
        put("title", c("rft.atitle").ifEmpty { c("rft.btitle") }.ifEmpty { c("rft.title") }); put("title", meta.one("og:title")); put("title", Json.text(facts["title"]))

        val authors = people(hw("author").ifEmpty { hw1("authors").split(';').filter { it.isNotBlank() } })
            .ifEmpty { people(meta.all("eprints.creators_name")) }.ifEmpty { people(meta.all("dc.creator", "dcterms.creator", "dc.contributor.author")) }
            .ifEmpty { ld?.let { ldPeople(it["author"]).ifEmpty { ldPeople(it["creator"]) } }.orEmpty() }
            .ifEmpty { (coin["rft.au"].orEmpty() + listOfNotNull(c("rft.aulast").takeIf { it.isNotEmpty() }?.let { it + ", " + c("rft.aufirst") })).distinct().let(::people) }
            .ifEmpty { people(meta.all("book:author", "article:author", "author").flatMap { a -> if (type == "webpage" || type.startsWith("article-n") || type == "post-weblog") listOf(a) else a.split(Regex("\\s*;\\s*")) }) }
        if (authors.isNotEmpty()) o["author"] = authors
        people(hw("editor")).takeIf { it.isNotEmpty() }?.let { o["editor"] = it }

        val part = ld?.get("isPartOf")
        // schema.org nests a journal's issue in its volume in the journal: the name is the outermost that has one
        fun partName(v: Any?, depth: Int = 0): String { val x = Json.obj(ldList(v).firstOrNull()) ?: return ""; return if (depth < 3 && kinds(x).any { it == "PublicationIssue" || it == "PublicationVolume" }) partName(x["isPartOf"], depth + 1) else ldText(x["name"]) }
        fun partNumber(v: Any?, key: String, depth: Int = 0): String { val x = Json.obj(ldList(v).firstOrNull()) ?: return ""; return Json.text(x[key]).ifEmpty { if (depth < 3) partNumber(x["isPartOf"], key, depth + 1) else "" } }
        val container = when (type) {
            "paper-conference" -> hw1("conference_title", "conference")
            "chapter" -> hw1("inbook_title", "book_title")
            else -> hw1("journal_title")
        }
        put("container-title", container); put("container-title", meta.one("prism.publicationname", "eprints.publication")); put("container-title", partName(part))
        put("container-title", c("rft.jtitle")); if (type != "article-journal" && type != "book" && type != "thesis" && type != "report" && type != "article") put("container-title", meta.one("og:site_name"))
        put("container-title-short", hw1("journal_abbrev"))
        val issued = sequenceOf(hw1("publication_date"), hw1("date"), hw1("online_date"), hw1("cover_date"), hw1("year"), meta.one("prism.publicationdate", "prism.coverdate"), meta.one("eprints.date"),
            meta.one("dc.date", "dcterms.issued", "dc.date.issued", "dcterms.date"), ld?.let { ldText(it["datePublished"]) }.orEmpty(), c("rft.date"), meta.one("article:published_time")).firstNotNullOfOrNull(::date)
        if (issued != null) o["issued"] = issued
        put("volume", hw1("volume")); put("volume", meta.one("prism.volume", "eprints.volume")); put("volume", partNumber(part, "volumeNumber")); put("volume", c("rft.volume"))
        put("issue", hw1("issue")); put("issue", meta.one("prism.number", "eprints.number")); put("issue", partNumber(part, "issueNumber")); put("issue", c("rft.issue"))
        fun pages(a: String, b: String) = if (a.isEmpty()) "" else if (b.isEmpty() || b == a) a else "$a-$b"
        put("page", pages(hw1("firstpage"), hw1("lastpage"))); put("page", pages(meta.one("prism.startingpage"), meta.one("prism.endingpage"))); put("page", meta.one("eprints.pagerange"))
        put("page", ld?.let { pages(Json.text(it["pageStart"]), Json.text(it["pageEnd"])).ifEmpty { Json.text(it["pagination"]) } }.orEmpty()); put("page", pages(c("rft.spage"), c("rft.epage")).ifEmpty { c("rft.pages") })
        put("publisher", hw1("publisher").ifEmpty { hw1("dissertation_institution") }.ifEmpty { hw1("technical_report_institution") }); put("publisher", meta.one("eprints.publisher", "dc.publisher", "dcterms.publisher"))
        if (type != "webpage" && !type.startsWith("article-n") && type != "post-weblog") put("publisher", ld?.let { ldText(it["publisher"]) }.orEmpty())
        put("publisher", c("rft.pub")); if (type == "article" && ids.arxiv.isNotEmpty()) { put("publisher", "arXiv"); put("number", "arXiv:" + ids.arxiv) }
        put("number", hw1("technical_report_number"))
        put("DOI", ids.doi); put("PMID", ids.pmid); put("PMCID", ids.pmcid); put("ISBN", ids.isbn)
        put("ISSN", hw1("issn").ifEmpty { meta.one("prism.issn", "eprints.issn") }.ifEmpty { ld?.let { ldText(it["issn"]) }.orEmpty() }.ifEmpty { c("rft.issn") })
        put("language", hw1("language").ifEmpty { meta.one("dc.language", "dcterms.language") }.ifEmpty { ld?.let { ldText(it["inLanguage"]) }.orEmpty() }.ifEmpty { Json.text(facts["lang"]) })
        val abstract = hw1("abstract").ifEmpty { meta.one("eprints.abstract", "dcterms.abstract", "dc.description.abstract") }.ifEmpty { ld?.let { ldText(it["abstract"]) }.orEmpty() }
            .ifEmpty { if (names(ids, scholarly)) meta.one("dc.description", "dcterms.description") else meta.one("dc.description", "og:description", "description") }
        if (abstract.isNotBlank()) o["abstract"] = tags.replace(abstract, "").trim()
        // a work with no registry behind it is known by where it was read, and when
        if (ids.doi.isEmpty() && url.startsWith("http")) {
            o["URL"] = links.firstOrNull { Json.text(it["rel"]).lowercase().split(' ').contains("canonical") }?.let { Json.text(it["href"]) }?.takeIf { it.startsWith("http") } ?: url.substringBefore('#')
            Json.text(facts["read"]).takeIf { it.isNotEmpty() }?.let(::date)?.let { if (!scholarly) o["accessed"] = it }
        }

        val keywords = (hw("keywords") + meta.all("dc.subject", "dcterms.subject") + ld?.let { ldList(it["keywords"]).map { k -> ldText(k) } }.orEmpty() + (if (scholarly) meta.all("keywords") else emptyList()))
            .flatMap { it.split(Regex("\\s*[;,]\\s*")) }.map { clean(it) }.filter { it.length in 2..60 }.distinctBy { it.lowercase() }.take(24)

        // 3. a PDF the page itself offers
        val isPdf = Json.text(facts["contentType"]).lowercase().startsWith("application/pdf")
        fun web(a: String) = a.startsWith("https://") || a.startsWith("http://") && url.startsWith("http://")
        val pdf = when {
            isPdf && url.startsWith("http") -> Pdf(url, "The PDF open in this tab")
            else -> (hw("pdf_url") + meta.all("eprints.document_url").filter { it.lowercase().substringBefore('?').endsWith(".pdf") }).firstOrNull { web(it) }?.let { Pdf(it, "The PDF this page names as its own") }
                ?: links.filter { Json.text(it["type"]).lowercase() == "application/pdf" && Json.text(it["rel"]).lowercase().split(' ').contains("alternate") && web(Json.text(it["href"])) }
                    .filterNot { SUPPLEMENT.containsMatchIn(Json.text(it["title"]) + " " + Json.text(it["href"]).substringAfterLast('/')) }.singleOrNull()?.let { Pdf(Json.text(it["href"]), "The PDF this page links to as another form of itself") }
        }

        val own = normalDoi(ids.doi)
        val onPage = Json.list(facts["dois"]).map { bareDoi(Json.text(it)) }.filter { doiIn.matches(it) && normalDoi(it) != own }.distinctBy(::normalDoi).take(50)
        return Seen(ids, from, o, pdf, keywords, onPage, scholarly)
    }
    private fun names(ids: Ids, scholarly: Boolean) = ids.any || scholarly

    /**
     * What a person selected or typed: an identifier anywhere in it goes the identifier's way; whole written references
     * ("Okafor, J. A. (2019). Tidal memory…"), one a line, are read into their fields by [RefList]. Empty when it is neither.
     */
    fun typed(text: String): List<Seen> {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val whole = text.trim()
        fun bare(ids: Ids) = Seen(ids, "what you selected", LinkedHashMap<String, Any?>().also { o ->
            o["type"] = if (ids.arxiv.isNotEmpty() && ids.doi.isEmpty()) "article" else if (ids.isbn.isNotEmpty() && ids.doi.isEmpty()) "book" else "article-journal"
            if (ids.doi.isNotEmpty()) o["DOI"] = ids.doi; if (ids.pmid.isNotEmpty()) o["PMID"] = ids.pmid; if (ids.pmcid.isNotEmpty()) o["PMCID"] = ids.pmcid; if (ids.isbn.isNotEmpty()) o["ISBN"] = ids.isbn
            if (ids.arxiv.isNotEmpty()) o["number"] = "arXiv:" + ids.arxiv
        }, null, emptyList(), emptyList(), false)
        // little but an identifier: an address, "doi: …", a number
        if (whole.length <= 200 && lines.size == 1) {
            val ids = (if (whole.startsWith("http")) fromAddress(whole) else Ids()).or(fromText(if (whole.startsWith("10.")) "doi:$whole" else whole))
            if (ids.any) return listOf(bare(ids))
            Regex("""^\d{4}\.\d{4,5}(?:v\d+)?$""").find(whole)?.let { return listOf(bare(Ids(arxiv = whole.substringBefore('v')))) }
        }
        return lines.filter { it.length > 20 }.mapNotNull { line ->
            val w = RefList.parse(line).work
            val ids = fromText(line).let { if (w.doi.isNotEmpty()) it.copy(doi = bareDoi(w.doi)) else it }
            if (w.title.isEmpty() || w.authors.isEmpty() && w.year == null) (if (ids.any) bare(ids) else null)
            else Seen(ids, if (ids.any) "what you selected" else "", (CslJson.item(w.copy(doi = ids.doi)) - "id" - "citation-key").let { if (ids.pmid.isNotEmpty()) it + ("PMID" to ids.pmid) else it }, null, emptyList(), emptyList(), true)
        }
    }
}

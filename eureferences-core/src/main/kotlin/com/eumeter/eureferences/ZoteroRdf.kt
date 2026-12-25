package com.eumeter.eureferences

/**
 * Zotero RDF, the one file Zotero itself writes that carries everything: folders inside folders, tags, notes, related
 * works and where the files are. Read and written here, after the shape Zotero's own export has (its "Zotero RDF"), so a
 * library goes either way with its folders. A file's path in an export starts from the folder the .rdf stands in.
 */
object ZoteroRdf {
    /** Zotero's kinds of item as CSL's. */
    internal val TYPES = linkedMapOf("journalArticle" to "article-journal", "book" to "book", "bookSection" to "chapter", "conferencePaper" to "paper-conference", "thesis" to "thesis", "report" to "report", "webpage" to "webpage", "preprint" to "article",
        "magazineArticle" to "article-magazine", "newspaperArticle" to "article-newspaper", "dataset" to "dataset", "computerProgram" to "software", "manuscript" to "manuscript", "encyclopediaArticle" to "entry-encyclopedia", "dictionaryEntry" to "entry-dictionary",
        "blogPost" to "post-weblog", "forumPost" to "post", "presentation" to "speech", "interview" to "interview", "letter" to "personal_communication", "email" to "personal_communication", "instantMessage" to "personal_communication", "film" to "motion_picture", "videoRecording" to "motion_picture",
        "podcast" to "broadcast", "tvBroadcast" to "broadcast", "radioBroadcast" to "broadcast", "audioRecording" to "song", "artwork" to "graphic", "map" to "map", "case" to "legal_case", "statute" to "legislation", "bill" to "bill", "hearing" to "hearing", "patent" to "patent", "standard" to "standard", "document" to "document")
    private val PEOPLE = mapOf("author" to "author", "editor" to "editor", "translator" to "translator", "contributor" to "contributor", "seriesEditor" to "collection-editor", "bookAuthor" to "container-author", "reviewedAuthor" to "reviewed-author", "director" to "director", "scriptwriter" to "script-writer", "producer" to "producer",
        "castMember" to "performer", "performer" to "performer", "composer" to "composer", "podcaster" to "host", "host" to "host", "guest" to "guest", "interviewer" to "interviewer", "recipient" to "recipient", "artist" to "author", "cartographer" to "author", "presenter" to "author", "programmer" to "author", "inventor" to "author", "interviewee" to "author",
        "sponsor" to "author", "counsel" to "contributor", "commenter" to "contributor", "wordsBy" to "contributor", "cosponsor" to "contributor", "attorneyAgent" to "contributor", "organizer" to "organizer", "chair" to "chair", "narrator" to "narrator", "executiveProducer" to "executive-producer", "seriesCreator" to "series-creator", "creator" to "author")
    private val PLAIN = mapOf("libraryCatalog" to "source", "language" to "language", "shortTitle" to "title-short", "archive" to "archive", "numPages" to "number-of-pages", "numberOfVolumes" to "number-of-volumes", "runningTime" to "dimensions", "artworkSize" to "dimensions", "seriesNumber" to "collection-number", "versionNumber" to "version",
        "programmingLanguage" to "genre", "system" to "medium", "scale" to "scale", "court" to "authority", "authority" to "authority", "issuingAuthority" to "authority", "legislativeBody" to "authority", "codeNumber" to "volume", "code" to "container-title", "codeVolume" to "volume", "codePages" to "page", "firstPage" to "page", "reporterVolume" to "volume", "docketNumber" to "number",
        "country" to "jurisdiction", "applicationNumber" to "call-number", "priorityNumbers" to "issue", "legalStatus" to "status", "status" to "status", "references" to "references", "history" to "references", "filingDate" to "submitted", "citationKey" to "citation-key", "proceedingsTitle" to "container-title", "bookTitle" to "container-title", "encyclopediaTitle" to "container-title",
        "dictionaryTitle" to "container-title", "websiteTitle" to "container-title", "blogTitle" to "container-title", "forumTitle" to "container-title", "programTitle" to "container-title", "meetingName" to "event-title", "conferenceName" to "event-title", "genre" to "genre", "reportNumber" to "number", "billNumber" to "number", "episodeNumber" to "number", "publicLawNumber" to "number",
        "repository" to "publisher", "archiveID" to "number", "identifier" to "number", "committee" to "section", "session" to "chapter-number", "PMID" to "PMID", "PMCID" to "PMCID", "partNumber" to "part-number", "partTitle" to "part-title", "organization" to "publisher", "audioRecordingFormat" to "medium", "videoRecordingFormat" to "medium", "audioFileType" to "medium", "studio" to "publisher", "network" to "publisher",
        "originalDate" to "original-date", "originalPublisher" to "original-publisher", "originalPlace" to "original-publisher-place", "eventPlace" to "event-place")

    private fun lit(n: XmlTree.Node?): String = n?.let { x -> (if (x.children.isEmpty()) x.text else x.children.firstNotNullOfOrNull { c -> c.child("rdf:value")?.text } ?: "").trim() } ?: ""

    private val HOLDS_ALONE = setOf("Journal", "Periodical", "Newspaper", "CourtReporter", "Series", "Website", "Blog", "Forum")
    fun read(text: String, beside: String = ""): Gathered {
        val root = XmlTree.parse(text)     // (what is not XML is said by [Shelf.gathered] as an RDF export that cannot be read, with its line)
        if (root.local != "RDF") throw Json.Bad("it is not a Zotero RDF file")
        return read(beside) { root.children.asSequence() }
    }
    /** The same of a file read node by node ([LibraryStream]); [nodes] begins it anew each time it is asked. What is held is what other nodes point at (notes, files, journals, folders), never the works' own nodes. */
    fun read(beside: String, nodes: () -> Sequence<XmlTree.Node>): Gathered {
        fun name(n: XmlTree.Node) = n["rdf:about"] ?: n["rdf:ID"]?.let { "#$it" }
        fun small(n: XmlTree.Node) = n.local == "Collection" || n.local in HOLDS_ALONE || n.name == "bib:Memo" || n.name == "z:Attachment" || lit(n.child("z:itemType")).let { it == "note" || it == "attachment" }
        val about = HashMap<String, XmlTree.Node>(); val kept = ArrayList<XmlTree.Node>(); val wanted = HashSet<String>()
        for (n in nodes()) { if (small(n)) { kept += n; name(n)?.let { about[it] = n } }; for (p in n.all("dcterms:isPartOf")) p["rdf:resource"]?.let { wanted += it } }
        wanted -= about.keys; if (wanted.isNotEmpty()) for (n in nodes()) name(n)?.let { if (it in wanted) about[it] = n }
        val works = ArrayList<Gathered.One>(); val folders = ArrayList<XmlTree.Node>(); val isPart = HashSet<String>(); var lone = 0
        fun key(n: XmlTree.Node) = n["rdf:about"] ?: ""
        for (n in kept) when {
            n.local == "Collection" -> folders += n
            n.name == "bib:Memo" || lit(n.child("z:itemType")) == "note" || n.name == "z:Attachment" || lit(n.child("z:itemType")) == "attachment" -> isPart += key(n)
        }
        val inside = HashMap<String, ArrayList<String>>(); val parent = HashMap<String, String>(); val isFolder = folders.map(::key).toSet()
        for (c in folders) for (p in c.all("dcterms:hasPart")) { val r = p["rdf:resource"] ?: continue; if (r in isFolder) parent[r] = key(c) else inside.getOrPut(r) { ArrayList() } += key(c) }
        val used = HashSet<String>()
        for (n in nodes()) {
            if (n.local == "Collection" || key(n) in isPart || n.local in HOLDS_ALONE) continue
            val type = lit(n.child("z:itemType"))
            if (type.isEmpty() && n.child("dc:title") == null) continue
            val csl = LinkedHashMap<String, Any?>(); csl["type"] = TYPES[type] ?: when (n.local) { "Book" -> "book"; "BookSection" -> "chapter"; "Article" -> "article-journal"; "Thesis" -> "thesis"; "Report" -> "report"; else -> "document" }
            fun put(k: String, v: String) { if (v.isNotEmpty() && k !in csl) csl[k] = if (Fields.field(k).kind == Fields.Is.DATE) CslDate.of(v) else v }
            put("title", lit(n.child("dc:title")))
            val tags = ArrayList<Tag>(); val notes = ArrayList<Note>(); val files = ArrayList<Linked>(); val related = ArrayList<String>()
            // the journal, the book: either inside the item or standing apart and pointed at
            val holders = ArrayList<XmlTree.Node>()
            fun hold(x: XmlTree.Node) { for (p in x.all("dcterms:isPartOf")) { val h = p.children.firstOrNull() ?: p["rdf:resource"]?.let { about[it] } ?: continue; if (h !in holders) { holders += h; hold(h) } } }
            hold(n)
            for (x in listOf(n) + holders) {
                val series = x.local == "Series"; val part = x.local == "Part"; val self = x === n
                if (part) { put("section", lit(x.child("dc:title"))); continue }
                if (series) { put("collection-title", lit(x.child("dc:title")).ifEmpty { lit(x.child("dcterms:alternative")) }); put("collection-number", lit(x.child("dc:identifier"))); continue }
                if (!self) { put("container-title", lit(x.child("dc:title"))); put("container-title-short", lit(x.child("dcterms:alternative"))) }
                put("volume", lit(x.child("prism:volume"))); lit(x.child("prism:number")).let { put(if (csl["type"] in setOf("article-journal", "article-magazine", "article-newspaper")) "issue" else "number", it) }
                for (i in x.all("dc:identifier")) { val t = i.child("dcterms:URI")?.let { lit(it.child("rdf:value")) }; if (t != null) put("URL", t) else i.text.trim().let { v -> for (k in listOf("DOI", "ISBN", "ISSN")) if (v.startsWith("$k ")) put(k, v.substring(k.length + 1).trim()) } }
            }
            for (c in n.children) when (c.name) {
                "dc:date" -> put("issued", lit(c)); "dcterms:dateSubmitted" -> put("accessed", lit(c)); "dcterms:issued" -> put("issued", lit(c))
                "bib:pages" -> put("page", lit(c)); "dc:description" -> put("note", lit(c)); "dcterms:abstract" -> put("abstract", lit(c)); "prism:edition" -> put(if (csl["type"] == "software") "version" else "edition", lit(c)); "dc:rights" -> put("license", lit(c)); "dc:coverage" -> put("archive_location", lit(c)); "dcterms:medium" -> put("medium", lit(c)); "dc:type" -> put("genre", lit(c))
                "dc:publisher" -> c.children.firstOrNull()?.let { o -> put("publisher", lit(o.child("foaf:name"))); put("publisher-place", lit(o.child("vcard:adr")?.children?.firstOrNull()?.child("vcard:locality"))) }
                "bib:presentedAt" -> put("event-title", lit(c.children.firstOrNull()?.child("dc:title")))
                "dc:subject" -> { val x = c.children.firstOrNull(); if (x == null) c.text.trim().let { if (it.isNotEmpty()) tags += Tag(it, true) } else if (x.local == "AutomaticTag") lit(x.child("rdf:value")).let { if (it.isNotEmpty()) tags += Tag(it, true) } else put("call-number", lit(x.child("rdf:value"))) }
                "dcterms:isReferencedBy" -> (c["rdf:resource"]?.let { about[it] } ?: c.children.firstOrNull())?.let { m -> used += key(m); val html = lit(m.child("rdf:value")); if (html.isNotBlank()) NoteText.plain(html).let { t -> notes += Note("", t, html = html, from = "rdf/" + Platform.sha256(t).take(6).joinToString("") { b -> ((b.toInt() and 0xff) + 0x100).toString(16).substring(1) }) } }
                "link:link" -> (c["rdf:resource"]?.let { about[it] } ?: c.children.firstOrNull())?.let { f -> used += key(f); val p = (f.child("z:path") ?: f.child("rdf:resource"))?.let { it["rdf:resource"] ?: it.text.trim() } ?: ""
                    if (p.isNotEmpty()) files += Linked(path(p, beside), lit(f.child("dc:title")), path(p, beside)) else f.all("dc:identifier").firstOrNull()?.let { lit(it) }?.let { u -> put("URL", u) } }
                "dc:relation" -> c["rdf:resource"]?.let { related += it }
                else -> if (c.name.startsWith("bib:") && c.local.endsWith("s") && c.children.firstOrNull()?.local == "Seq" || c.name.startsWith("z:") && c.children.firstOrNull()?.local == "Seq") {
                    val role = PEOPLE[c.local.removeSuffix("s")] ?: "contributor"; val l = c.children[0].all("rdf:li").mapNotNull { it.children.firstOrNull() }.map { p -> val f = lit(p.child("foaf:surname")); val g = lit(p.child("foaf:givenName")); val c = g.lastIndexOf(','); if (g.isEmpty()) mapOf("literal" to f) else if (c > 0 && Names.isLineage(g.substring(c + 1))) Names.csl(f, g.substring(0, c).trim(), g.substring(c + 1).trim()) else mapOf("family" to f, "given" to g) }
                    if (l.isNotEmpty()) csl[role] = Json.list(csl[role]) + l
                } else if (c.name.startsWith("z:")) PLAIN[c.local]?.let { put(it, lit(c)) }
            }
            works += Gathered.One(csl, key(n), inside[key(n)].orEmpty(), tags, notes, files, related)
        }
        // a note of no work stands alone here too, in the folders it stood in
        val alone = kept.filter { n -> key(n) in isPart && key(n) !in used && (n.name == "bib:Memo" || lit(n.child("z:itemType")) == "note") && lit(n.child("rdf:value")).isNotBlank() }
        lone = isPart.count { it !in used } - alone.size
        fun path(c: XmlTree.Node): String { val out = ArrayList<String>(); var x: XmlTree.Node? = c; while (x != null && out.size < 60) { out += lit(x.child("dc:title")); x = parent[key(x)]?.let { about[it] } }; return "path/" + out.reversed().joinToString("/") }
        val names = folders.associate { key(it) to path(it) }
        return Gathered(works.map { o -> Gathered.One(o.csl, o.key, o.folders.mapNotNull { names[it] }, o.tags, o.notes, o.files, o.related) },
            folders.sortedBy { names.getValue(key(it)).count { c -> c == '/' } }.map { Gathered.Holder(names.getValue(key(it)), lit(it.child("dc:title")), parent[key(it)]?.let { p -> names[p] } ?: "") },
            left = if (lone > 0) listOf("$lone ${if (lone == 1) "note or file that belongs" else "notes or files that belong"} to no work") else emptyList(),
            loose = alone.map { n -> val html = lit(n.child("rdf:value")); val t = NoteText.plain(html)
                Loose(Note("", t, html = html, from = "rdf/" + Platform.sha256(t).take(6).joinToString("") { b -> ((b.toInt() and 0xff) + 0x100).toString(16).substring(1) }), inside[key(n)].orEmpty().mapNotNull { names[it] }) }.filter { it.note.text.isNotEmpty() })
    }
    private fun path(p: String, beside: String): String { val x = p.removePrefix("file://").removePrefix("attachments:"); return if (x.startsWith("/") || Regex("^[A-Za-z]:[\\\\/]").containsMatchIn(x) || beside.isEmpty()) x else "$beside/$x" }

    // ── written ──────────────────────────────────────────────────────────

    private val NS = linkedMapOf("rdf" to "http://www.w3.org/1999/02/22-rdf-syntax-ns#", "z" to "http://www.zotero.org/namespaces/export#", "dcterms" to "http://purl.org/dc/terms/", "dc" to "http://purl.org/dc/elements/1.1/", "bib" to "http://purl.org/net/biblio#", "foaf" to "http://xmlns.com/foaf/0.1/",
        "link" to "http://purl.org/rss/1.0/modules/link/", "prism" to "http://prismstandard.org/namespaces/1.2/basic/", "vcard" to "http://nwalsh.com/rdf/vCard#")
    private val HOLDS = mapOf("article-journal" to "bib:Journal", "article-magazine" to "bib:Periodical", "article-newspaper" to "bib:Newspaper", "chapter" to "bib:Book", "entry-encyclopedia" to "bib:Book", "entry-dictionary" to "bib:Book", "paper-conference" to "bib:Journal", "webpage" to "z:Website", "post-weblog" to "z:Blog", "post" to "z:Forum", "legal_case" to "bib:CourtReporter")
    private val ROLES = linkedMapOf("author" to "bib:authors", "editor" to "bib:editors", "contributor" to "bib:contributors", "translator" to "z:translators", "collection-editor" to "z:seriesEditors", "container-author" to "z:bookAuthors", "reviewed-author" to "z:reviewedAuthors", "director" to "z:directors", "script-writer" to "z:scriptwriters", "producer" to "z:producers",
        "performer" to "z:performers", "composer" to "z:composers", "host" to "z:podcasters", "guest" to "z:guests", "interviewer" to "z:interviewers", "recipient" to "z:recipients")

    /** [items], with their place in [a], as a file Zotero brings in with its folders, tags, notes and links to files. */
    fun write(items: List<Map<String, Any?>>, a: Arrangement): String = StringBuilder().also { write(items, a, it) }.toString()
    fun write(items: List<Map<String, Any?>>, a: Arrangement, to: Appendable) {
        val known = items.withIndex().associate { (i, c) -> Json.text(c["id"]) to "#item_${i + 1}" }
        fun n(name: String, text: String = "", vararg children: XmlTree.Node) = XmlTree.node(name, emptyMap(), text, children.toList())
        fun to(name: String, r: String) = XmlTree.node(name, mapOf("rdf:resource" to r))
        XmlTree.open(to, "rdf:RDF", NS.entries.associateTo(LinkedHashMap()) { "xmlns:" + it.key to it.value })
        class Written { operator fun plusAssign(n: XmlTree.Node) = XmlTree.within(to, n); operator fun plusAssign(l: List<XmlTree.Node>) { for (n in l) XmlTree.within(to, n) } }
        val out = Written(); var extra = items.size
        for (csl in items) {
            val id = Json.text(csl["id"]); val type = Json.text(csl["type"]); val x = a.of(id); val used = HashSet<String>(); val l = ArrayList<XmlTree.Node>()
            fun t(k: String): String { used += k; return Fields.show(k, csl[k]) }
            val z = TYPES.entries.firstOrNull { it.value == type }?.key ?: when (type) { "review", "review-book" -> "journalArticle"; "entry" -> "encyclopediaArticle"; "musical_score" -> "audioRecording"; "figure" -> "artwork"; "regulation", "treaty" -> "statute"; else -> "document" }
            l += n("z:itemType", z)
            // the holder takes its numbers with it, as in Zotero's own
            val held = HOLDS[type]; val holder = ArrayList<XmlTree.Node>(); val here = if (held != null) holder else l
            if (held != null) { t("container-title").let { if (it.isNotEmpty()) holder += n("dc:title", it) }; t("container-title-short").let { if (it.isNotEmpty()) holder += n("dcterms:alternative", it) } }
            for ((k, p) in listOf("volume" to "prism:volume", (if (type.startsWith("article-")) "issue" else "number") to "prism:number")) t(k).let { if (it.isNotEmpty()) here += n(p, it) }
            for (k in listOf("DOI", "ISBN", "ISSN")) t(k).let { if (it.isNotEmpty()) here += n("dc:identifier", "$k $it") }
            val series = listOfNotNull(t("collection-title").takeIf { it.isNotEmpty() }?.let { n("dc:title", it) }, t("collection-number").takeIf { it.isNotEmpty() }?.let { n("dc:identifier", it) })
            if (series.isNotEmpty()) here += n("dcterms:isPartOf", "", n("bib:Series", "", *series.toTypedArray()))
            if (holder.isNotEmpty()) l += n("dcterms:isPartOf", "", n(held!!, "", *holder.toTypedArray()))
            t("section").let { if (it.isNotEmpty()) l += n("dcterms:isPartOf", "", n("bib:Part", "", n("dc:title", it))) }
            val pub = t("publisher"); val place = t("publisher-place")
            if (pub.isNotEmpty() || place.isNotEmpty()) l += n("dc:publisher", "", n("foaf:Organization", "", *listOfNotNull(if (place.isEmpty()) null else n("vcard:adr", "", n("vcard:Address", "", n("vcard:locality", place))), if (pub.isEmpty()) null else n("foaf:name", pub)).toTypedArray()))
            for ((k, p) in ROLES) { val who = Json.list(csl[k]).mapNotNull { Json.obj(it) }; used += k; if (who.isNotEmpty()) l += n(p, "", n("rdf:Seq", "", *who.flatMap { o -> CslJson.people(listOf(o)).map { it to Json.text(o["suffix"]) } }.map { (w, after) -> n("rdf:li", "", n("foaf:Person", "", *listOfNotNull(n("foaf:surname", w.family), if (w.given.isEmpty()) null else n("foaf:givenName", w.given + if (after.isEmpty()) "" else ", $after")).toTypedArray())) }.toTypedArray())) }
            fun iso(k: String) = t(k).replace('/', '-')
            for ((v, p) in listOf(t("title") to "dc:title", iso("issued") to "dc:date", iso("accessed") to "dcterms:dateSubmitted", t("page") to "bib:pages", t("note") to "dc:description", t("abstract") to "dcterms:abstract", t("edition").ifEmpty { t("version") } to "prism:edition", t("license") to "dc:rights", t("archive_location") to "dc:coverage", t("medium") to "dcterms:medium", t("genre") to "dc:type",
                t("language") to "z:language", t("title-short") to "z:shortTitle", t("archive") to "z:archive", t("number-of-pages") to "z:numPages", t("number-of-volumes") to "z:numberOfVolumes", t("source") to "z:libraryCatalog", t("citation-key") to "z:citationKey", t("status") to "z:status", t("authority") to "z:authority", t("dimensions") to "z:runningTime", t("PMID") to "z:PMID", t("PMCID") to "z:PMCID", t("scale") to "z:scale")) if (v.isNotEmpty()) l += n(p, v)
            t("event-title").let { if (it.isNotEmpty()) l += n("bib:presentedAt", "", n("bib:Conference", "", n("dc:title", it))) }
            t("call-number").let { if (it.isNotEmpty()) l += n("dc:subject", "", n("dcterms:LCC", "", n("rdf:value", it))) }
            t("URL").let { if (it.isNotEmpty()) l += n("dc:identifier", "", n("dcterms:URI", "", n("rdf:value", it))) }
            if (held == null) t("container-title").let { if (it.isNotEmpty()) l += n("z:programTitle", it) }
            for (g in x.tags) l += if (g.zotero) n("dc:subject", "", n("z:AutomaticTag", "", n("rdf:value", g.name))) else n("dc:subject", g.name)
            for (r in x.related) known[r]?.let { l += to("dc:relation", it) }
            val apart = ArrayList<XmlTree.Node>()
            for (m in x.notes) { val r = "#item_${++extra}"; l += to("dcterms:isReferencedBy", r); apart += XmlTree.node("bib:Memo", mapOf("rdf:about" to r), children = listOf(n("rdf:value", m.html.ifEmpty { NoteText.html(m.text) }))) }
            for (f in x.files) { val r = "#item_${++extra}"; l += to("link:link", r); apart += XmlTree.node("z:Attachment", mapOf("rdf:about" to r), children = listOf(n("z:itemType", "attachment"), to("rdf:resource", f.path), n("dc:title", f.name))) }
            val el = when (type) { "book" -> "bib:Book"; "chapter" -> "bib:BookSection"; "article-journal", "article-magazine", "article-newspaper" -> "bib:Article"; "thesis" -> "bib:Thesis"; "report", "hearing" -> "bib:Report"; "manuscript" -> "bib:Manuscript"; "interview" -> "bib:Interview"; "motion_picture" -> "bib:MotionPicture"; "graphic" -> "bib:Illustration"; "patent" -> "bib:Patent"; "legislation", "bill" -> "bib:Legislation"; "personal_communication" -> "bib:Letter"; "map" -> "bib:Image"; "webpage", "post-weblog", "post", "legal_case" -> "bib:Document"; else -> "rdf:Description" }
            out += XmlTree.node(el, mapOf("rdf:about" to known.getValue(id)), children = l); out += apart
        }
        val folders = a.folders.filter { it.find == null }; val num = folders.withIndex().associate { (i, f) -> f.id to "#collection_${i + 1}" }
        for (f in folders) out += XmlTree.node("z:Collection", mapOf("rdf:about" to num.getValue(f.id)), children = listOf(n("dc:title", f.name)) + folders.filter { it.parent == f.id }.map { to("dcterms:hasPart", num.getValue(it.id)) } + items.map { Json.text(it["id"]) }.filter { f.id in a.of(it).folders }.map { to("dcterms:hasPart", known.getValue(it)) })
        to.append("</rdf:RDF>\n")
    }
}

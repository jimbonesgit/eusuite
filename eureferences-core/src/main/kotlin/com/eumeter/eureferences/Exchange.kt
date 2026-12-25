package com.eumeter.eureferences

/**
 * BibTeX, BibLaTeX and RIS with every field they have, to and from CSL items: what a bringing in reads and an export writes.
 * (`BibTex.parse` and `Ris.parse` in Library.kt read the same files down to what matching needs.)
 */
internal object BibFields {
    val TYPES = mapOf("article" to "article-journal", "book" to "book", "mvbook" to "book", "booklet" to "pamphlet", "collection" to "book", "mvcollection" to "book", "proceedings" to "book", "reference" to "book", "manual" to "report", "inbook" to "chapter", "incollection" to "chapter", "bookinbook" to "chapter", "suppbook" to "chapter",
        "inproceedings" to "paper-conference", "conference" to "paper-conference", "phdthesis" to "thesis", "mastersthesis" to "thesis", "thesis" to "thesis", "techreport" to "report", "report" to "report", "online" to "webpage", "electronic" to "webpage", "www" to "webpage", "unpublished" to "manuscript", "inreference" to "entry-encyclopedia",
        "periodical" to "periodical", "patent" to "patent", "software" to "software", "dataset" to "dataset", "review" to "review", "video" to "motion_picture", "movie" to "motion_picture", "audio" to "song", "music" to "song", "artwork" to "graphic", "image" to "graphic", "letter" to "personal_communication", "jurisdiction" to "legal_case", "legislation" to "legislation", "standard" to "standard", "performance" to "performance")

    /** Our fields by theirs, the first name that has something winning. */
    val PLAIN = listOf("title-short" to listOf("shorttitle"), "container-title-short" to listOf("shortjournal", "journalabbreviation"), "volume" to listOf("volume"), "collection-title" to listOf("series"), "edition" to listOf("edition"), "number-of-pages" to listOf("pagetotal", "numpages"), "number-of-volumes" to listOf("volumes"),
        "chapter-number" to listOf("chapter"), "publisher" to listOf("publisher", "school", "institution", "organization"), "publisher-place" to listOf("address", "location"), "ISBN" to listOf("isbn"), "ISSN" to listOf("issn"), "PMID" to listOf("pmid"), "PMCID" to listOf("pmcid"), "language" to listOf("language", "langid"), "abstract" to listOf("abstract"), "note" to listOf("note"),
        "event-title" to listOf("eventtitle"), "event-place" to listOf("venue"), "original-title" to listOf("origtitle"), "original-publisher" to listOf("origpublisher"), "original-publisher-place" to listOf("origlocation"), "version" to listOf("version"), "call-number" to listOf("library"), "archive" to listOf("archive"), "license" to listOf("copyright"), "status" to listOf("pubstate"), "part-number" to listOf("part"))
    val PEOPLE = listOf("author" to "author", "editor" to "editor", "translator" to "translator", "container-author" to "bookauthor", "reviewed-author" to "reviewedauthor", "illustrator" to "illustrator", "director" to "director", "composer" to "composer")
    val DATES = listOf("accessed" to "urldate", "event-date" to "eventdate", "original-date" to "origdate")

    /** The files an entry names: "a title:/path/to/it.pdf:application/pdf; …" (Zotero, JabRef), or plain paths. */
    fun files(v: String, beside: String): List<Linked> {
        val parts = ArrayList<String>(); val sb = StringBuilder(); var i = 0
        while (i < v.length) { if (v[i] == '\\' && i + 1 < v.length && v[i + 1] in ";:\\") { sb.append('\uE000'.plus(";:\\".indexOf(v[i + 1]))); i += 2 } else if (v[i] == ';') { parts += sb.toString(); sb.clear(); i++ } else sb.append(v[i++]) }
        parts += sb.toString()
        fun back(s: String) = s.replace('\uE000', ';').replace('\uE001', ':').replace('\uE002', '\\').trim()
        return parts.filter { it.isNotBlank() }.map { p ->
            val m = Regex("""^([^:]*):(.+?):([^:/\\]*(?:/[^:/\\]*)?)$""").find(p.trim())
            val (title, path) = if (m != null && !Regex("^[A-Za-z]$").matches(m.groupValues[1])) back(m.groupValues[1]) to back(m.groupValues[2]) else "" to back(p)
            val whole = if (path.startsWith("/") || Regex("""^[A-Za-z]:[\\/]""").containsMatchIn(path) || beside.isEmpty()) path else "$beside/$path"
            Linked(whole, title, whole)
        }
    }
}

/** What a file of ours calls each work: the key it is cited by, else its first author and year; numbered where two would be called alike. */
internal class EntryKeys {
    private val used = HashSet<String>()
    fun of(csl: Map<String, Any?>, w: Work): String { val id = Json.text(csl["id"])
        var key = Json.text(csl["citation-key"]).ifEmpty { if ("/" in id || id.startsWith("work-")) "" else id }.filter { !it.isWhitespace() && it !in ",{}()\\\"#%~" }
        if (key.isEmpty()) key = (w.authors.firstOrNull()?.family?.let(Names::familyFull)?.filter { it.code < 128 } ?: "").ifEmpty { "work" } + (w.year ?: "")
        if (!used.add(key.lowercase())) { var n = 2; while (!used.add("$key-$n".lowercase())) n++; key = "$key-$n" }
        return key }
}

object BibLatex {
    /** The works as a .bib file: BibLaTeX's fields, or with [old] BibTeX's. Tags go as keywords, files as `file`, notes as `annotation`; a folder as `groups` (JabRef's word for it). */
    fun write(items: List<Map<String, Any?>>, a: Arrangement, old: Boolean = false): String = StringBuilder().also { write(items, a, old, it) }.toString()
    fun write(items: List<Map<String, Any?>>, a: Arrangement, old: Boolean, sb: Appendable) {
        val keys = EntryKeys()
        for (csl in items) {
            val id = Json.text(csl["id"]); val type = Json.text(csl["type"]); val x = a.of(id); val w = CslJson.sourced(listOf(csl)).first().first
            fun t(k: String) = Fields.show(k, csl[k])
            val kind = when (type) {
                "article-journal", "article-magazine", "article-newspaper", "review", "review-book" -> "article"; "book", "classic" -> "book"; "chapter" -> "incollection"; "paper-conference" -> "inproceedings"; "entry-encyclopedia", "entry-dictionary", "entry" -> if (old) "incollection" else "inreference"
                "thesis" -> if (old) (if (t("genre").contains("master", true)) "mastersthesis" else "phdthesis") else "thesis"; "report" -> if (old) "techreport" else "report"; "webpage", "post-weblog", "post" -> if (old) "misc" else "online"; "manuscript" -> "unpublished"; "pamphlet" -> "booklet"; "periodical" -> if (old) "misc" else "periodical"
                "patent", "software", "dataset" -> if (old) "misc" else type; else -> "misc" }
            val key = keys.of(csl, w)
            sb.append('@').append(kind).append('{').append(key)
            fun put(name: String, v: String) { if (v.isNotEmpty()) sb.append(",\n  ").append(name).append(" = {").append(v).append('}') }
            fun name(p: Person, after: String) = if (p.literal || p.given.isBlank()) "{" + BibTex.tex(p.family) + "}" else BibTex.tex(p.family) + ", " + (if (after.isEmpty()) "" else BibTex.tex(after) + ", ") + BibTex.tex(p.given)
            fun names(v: Any?): List<String> = Json.list(v).mapNotNull { Json.obj(it) }.flatMap { o -> CslJson.people(listOf(o)).map { name(it, Json.text(o["suffix"])) } }
            fun e(s: String) = s.replace("\\", "\\\\").replace(":", "\\:").replace(";", "\\;").replace("{", "").replace("}", "")
            for ((ours, theirs) in BibFields.PEOPLE) names(csl[ours]).let { l -> if (l.isNotEmpty()) put(theirs, l.joinToString(" and ") + if (ours == "author" && w.etAl) " and others" else "") }
            put("title", BibTex.tex(t("title")))
            put(if (kind == "article") (if (old) "journal" else "journaltitle") else if (kind == "online" || kind == "misc") (if (old) "howpublished" else "maintitle") else "booktitle", BibTex.tex(t("container-title")))
            val d = CslDate.parts(csl["issued"])
            if (old) { put("year", (w.year?.toString() ?: d.firstOrNull()?.get(0)?.toString() ?: "") + w.yearSuffix); d.firstOrNull()?.getOrNull(1)?.takeIf { it in 1..12 }?.let { put("month", it.toString()); d.first().getOrNull(2)?.let { x -> put("day", x.toString()) } } }
            else put("date", d.take(2).joinToString("/") { p -> p.mapIndexed { i, n -> if (i == 1 && n in 13..16) (n + 8).toString() else n.toString().padStart(if (i == 0) 4 else 2, '0') }.joinToString("-") }.ifEmpty { BibTex.tex(t("issued")) })
            put("number", BibTex.tex(t("issue").ifEmpty { t("number") }.ifEmpty { t("collection-number") })); put("pages", BibTex.tex(t("page")).replace(Regex("""\s*[-–—]+\s*"""), "--"))
            for ((ours, theirs) in BibFields.PLAIN) {
                val name = when { ours == "publisher" -> when (kind) { "phdthesis", "mastersthesis" -> "school"; "techreport", "thesis", "report" -> "institution"; else -> "publisher" }; ours == "publisher-place" -> if (old) "address" else "location"; else -> theirs.first() }
                if (old && ours in setOf("title-short", "container-title-short", "event-title", "event-place", "original-title", "original-publisher", "original-publisher-place", "status", "part-number")) continue
                put(name, BibTex.tex(t(ours)))
            }
            if (!old || kind == "misc") put("type", BibTex.tex(t("genre")))
            put("doi", t("DOI")); put("url", t("URL").replace("{", "%7B").replace("}", "%7D"))
            if (!old) for ((ours, theirs) in BibFields.DATES) put(theirs, t(ours).replace(" to ", "//").replace('/', '-').replace("--", "/"))
            put("keywords", x.tags.joinToString(", ") { BibTex.tex(it.name.replace(',', ' ')) })
            put("file", x.files.joinToString(";") { f -> e(f.name) + ":" + e(f.path) + ":" + if (f.path.endsWith(".pdf", true)) "application/pdf" else "" })
            put("annotation", x.notes.joinToString("\n\n${BibTex.STARS}\n\n") { n -> n.text.replace(Regex("\n{2,}"), "\u0001").split('\u0001').joinToString("\n\n") { BibTex.tex(it) } })
            put("groups", x.folders.mapNotNull { a.folder(it)?.name }.joinToString(", ") { BibTex.tex(it.replace(',', ' ')) })
            sb.append("\n}\n\n")
        }
    }
}

object RisFull {
    private val TYPES = linkedMapOf("JOUR" to "article-journal", "EJOUR" to "article-journal", "MGZN" to "article-magazine", "NEWS" to "article-newspaper", "BOOK" to "book", "EBOOK" to "book", "EDBOOK" to "book", "CHAP" to "chapter", "ECHAP" to "chapter", "CPAPER" to "paper-conference", "CONF" to "paper-conference", "THES" to "thesis", "RPRT" to "report", "ELEC" to "webpage", "WEB" to "webpage",
        "BLOG" to "post-weblog", "DATA" to "dataset", "COMP" to "software", "ENCYC" to "entry-encyclopedia", "DICT" to "entry-dictionary", "MANSCPT" to "manuscript", "UNPB" to "manuscript", "PREPRINT" to "article", "MPCT" to "motion_picture", "VIDEO" to "motion_picture", "SOUND" to "song", "MUSIC" to "musical_score", "MAP" to "map", "ART" to "graphic", "FIGURE" to "figure", "CASE" to "legal_case", "STAT" to "legislation", "BILL" to "bill", "HEAR" to "hearing",
        "PAT" to "patent", "STAND" to "standard", "PCOMM" to "personal_communication", "SLIDE" to "speech", "PAMP" to "pamphlet", "CLSWK" to "classic", "JFULL" to "periodical", "SER" to "book", "GOVDOC" to "report", "ADVS" to "broadcast", "GEN" to "document")
    private val line = Regex("""^([A-Z][A-Z0-9])\s\s?-(?:\s(.*))?$""")

    fun read(text: String): Gathered = read(text.lineSequence())
    fun read(lines: Sequence<String>): Gathered {
        val out = ArrayList<Gathered.One>(); var f = ArrayList<Pair<String, String>>(); val left = ArrayList<String>(); var began = 0; var noType = 0; var unread = 0; val untitled = ArrayList<Int>()
        fun end() { if (f.isNotEmpty()) { if (f.none { it.first == "TY" }) noType++
            val w = one(f)
            if (w == null) { unread++; left += "The entry that begins at line $began has neither a title (TI) nor a name (AU): it was left out." }
            else { out += w; if (Json.text(w.csl["title"]).isBlank()) untitled += began } }; f = ArrayList() }
        for ((n, raw) in lines.withIndex()) {
            val s = raw.trimEnd().removePrefix("\uFEFF"); val m = line.find(s)
            // (a line that goes on; one of a blank alone is an empty line inside it, as we write a paragraph)
            if (m == null) { if (f.isNotEmpty() && raw.trimEnd('\r').isNotEmpty()) f.last().let { f[f.size - 1] = it.first to (it.second + "\n" + s.trim()) }; continue }
            // an entry that begins before the one before it was ended: that one was cut
            if (m.groupValues[1] == "TY" && f.any { it.first == "TY" }) { left += "The entry that begins at line $began has no end (ER) before the next begins: it may be cut short."; end() }
            if (f.isEmpty()) began = n + 1
            if (m.groupValues[1] == "ER") end() else f += m.groupValues[1] to m.groupValues[2].trim()
        }
        // (the last entry of a file that was cut off has no ER: it is taken with what it has, and said)
        if (f.isNotEmpty()) left += "The last entry (it begins at line $began) has no end (ER): the file may be cut short there, and that work may be missing a part."
        end()
        if (noType > 0) left += if (noType == 1) "1 entry says no type (TY): it was taken as a document." else "$noType entries say no type (TY): they were taken as documents."
        // a work with names and no title is still a work, and is said, so it is not found later as an empty line in the list
        if (untitled.isNotEmpty()) left += (if (untitled.size == 1) "1 entry has no title (TI): the one that begins at line ${untitled[0]}. It was taken with what it has." else "${untitled.size} entries have no title (TI): those that begin at lines ${untitled.take(12).joinToString(", ")}${if (untitled.size > 12) " and ${untitled.size - 12} more" else ""}. They were taken with what they have.")
        return Gathered(out, left = left, unread = unread)   // (a cut entry is taken with what it has, and said)
    }

    private fun one(f: List<Pair<String, String>>): Gathered.One? {
        val taken = HashSet<String>()
        fun all(vararg t: String) = t.flatMap { k -> taken += k; f.filter { it.first == k && it.second.isNotBlank() }.map { it.second } }
        fun v(vararg t: String) = all(*t).firstOrNull() ?: ""
        val type = TYPES[v("TY")] ?: "document"; val o = LinkedHashMap<String, Any?>(); val id = v("ID"); if (id.isNotEmpty()) o["id"] = id; o["type"] = type
        fun put(k: String, v: String) { val s = if (k == "abstract" || '\n' !in v) v else v.replace(Regex("\\s*\\n\\s*"), " "); if (s.isNotBlank() && k !in o) o[k] = if (Fields.field(k).kind == Fields.Is.DATE) CslDate.of(s) else s }
        fun who(k: String, l: List<String>) { if (l.isNotEmpty()) o[k] = l.map { n -> n.split(',').map { it.trim() }.filter { it.isNotEmpty() }.let { p -> if (p.size < 2) mapOf("literal" to n.trim().trimEnd(',')) else linkedMapOf("family" to p[0], "given" to p[1]).also { if (p.size > 2) it["suffix"] = p[2] } } } }
        who("author", all("AU", "A1")); who(if (type == "book") "editor" else "editor", all("A2", "ED")); who("collection-editor", all("A3")); who("translator", all("A4"))
        put("title", v("TI", "T1", "CT")); if (type == "book") put("title", v("BT"))
        val held = type in setOf("article-journal", "article-magazine", "article-newspaper", "chapter", "paper-conference", "entry-encyclopedia", "entry-dictionary", "webpage", "post-weblog", "periodical")
        put(if (held) "container-title" else "collection-title", v("JF", "T2", "BT", "JO")); put("container-title-short", v("JA", "J2")); put("collection-title", v("T3")); put("title-short", v("ST"))
        put("issued", Regex("""^(\d{4})(?:/(\d{0,2}))?(?:/(\d{0,2}))?(?:/(.*))?$""").let { r -> listOf(v("DA"), v("PY"), v("Y1")).firstOrNull { it.isNotEmpty() }?.let { d -> r.find(d)?.let { m -> listOf(m.groupValues[1], m.groupValues[2], m.groupValues[3]).filter { it.isNotEmpty() }.joinToString("/") } ?: d } ?: "" })
        put("accessed", v("Y2").trimEnd('/')); put("volume", v("VL")); put(if (held) "issue" else "number", v("IS")); put("number", v("M1"))
        val sp = v("SP"); val ep = v("EP"); put(if (type == "book" || type == "thesis") "number-of-pages" else "page", if (sp.isNotEmpty() && ep.isNotEmpty()) "$sp-$ep" else sp)
        put("DOI", bareDoi(v("DO"))); all("UR").let { u -> put("URL", u.firstOrNull() ?: "") }; put("publisher", v("PB")); put("publisher-place", v("CY", "PP")); put("edition", v("ET")); put("abstract", v("AB", "N2")); put("language", v("LA")); put("call-number", v("CN")); v("AN").let { if (it.startsWith("PMID:")) { put("PMID", it.substring(5).trim()); put("archive", v("DB")) } else put("archive", v("DB").ifEmpty { it }) }; v("C2").let { if (Regex("""^PMC\d+$""").matches(it)) put("PMCID", it) }; put("genre", v("M3")); put("chapter-number", v("SE"))
        v("SN").let { n -> put(if (n.filter { it.isDigit() || it == 'X' }.length >= 10) "ISBN" else "ISSN", n) }
        if ("title" !in o && "author" !in o) return null
        return Gathered.One(o, id, tags = all("KW").flatMap { it.split("\n") }.map { Tag(it.trim()) }.filter { it.name.isNotEmpty() }.distinct(), notes = all("N1").map { NoteText.plain(it) }.filter { it.isNotEmpty() }.map { Note("", it, from = "ris/" + it.hashCode()) },
            files = all("L1", "L4").map { it.removePrefix("file://") }.map { Linked(it, "", it) })
    }

    fun write(items: List<Map<String, Any?>>, a: Arrangement): String = StringBuilder().also { write(items, a, it) }.toString()
    fun write(items: List<Map<String, Any?>>, a: Arrangement, sb: Appendable) {
        val keys = EntryKeys()
        for (csl in items) {
            val type = Json.text(csl["type"]); val x = a.of(Json.text(csl["id"])); val held = type.startsWith("article-") || type in setOf("chapter", "paper-conference", "entry-encyclopedia", "entry-dictionary", "webpage", "post-weblog", "periodical")
            fun t(k: String) = Fields.show(k, csl[k])
            fun put(k: String, v: String) { if (v.isNotEmpty()) sb.append(k).append("  - ").append(if (k == "AB" || k == "N1") v.trim().split("\n").joinToString("\r\n ") { it.trim() } else v.replace(Regex("\\s*\\n\\s*"), " ")).append("\r\n") }
            put("TY", TYPES.entries.firstOrNull { it.value == type }?.key ?: "GEN"); put("ID", keys.of(csl, CslJson.sourced(listOf(csl)).first().first))
            for ((k, tag) in listOf("author" to "AU", "editor" to "A2", "collection-editor" to "A3", "translator" to "A4")) t(k).lines().forEach { put(tag, it) }
            put("TI", t("title")); if (held) { put("T2", t("container-title")); put("T3", t("collection-title")) } else put("T2", t("collection-title").ifEmpty { t("container-title") })
            put("J2", t("container-title-short")); put("ST", t("title-short"))
            CslDate.parts(csl["issued"]).firstOrNull()?.let { p -> put("PY", p[0].toString()); put("DA", p.filterIndexed { i, n -> i != 1 || n <= 12 }.mapIndexed { i, n -> n.toString().padStart(if (i == 0) 4 else 2, '0') }.joinToString("/")) } ?: put("PY", t("issued"))
            put("VL", t("volume")); put("IS", t("issue").ifEmpty { t("number") }); t("page").split(Regex("[-–]"), 2).let { p -> put("SP", p[0].trim()); p.getOrNull(1)?.let { put("EP", it.trim()) } }; if (t("page").isEmpty()) put("SP", t("number-of-pages"))
            put("PB", t("publisher")); put("CY", t("publisher-place")); put("ET", t("edition")); put("SN", t("ISBN").ifEmpty { t("ISSN") }); put("DO", t("DOI")); put("UR", t("URL")); put("Y2", t("accessed")); put("LA", t("language")); put("CN", t("call-number")); put("M3", t("genre")); t("PMID").let { if (it.isNotEmpty()) put("AN", "PMID: $it") }; t("PMCID").let { if (Regex("""^PMC\d+$""").matches(it)) put("C2", it) }; put("AB", t("abstract"))
            for (g in x.tags) put("KW", g.name); for (n in x.notes) put("N1", n.text); for (f in x.files) put("L1", f.path)
            sb.append("ER  - \r\n\r\n")
        }
    }
}

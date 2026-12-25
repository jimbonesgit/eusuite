package com.eumeter.eureferences

/**
 * THE FILES ENDNOTE AND PUBMED WRITE, read by rule into CSL items (the fourth walk, 2026-12-25: a `.nbib`, an `.enw` and
 * an EndNote `.xml` each came in as one rubbish work made of a line of the file). All three are plain tagged formats:
 *
 * - EndNote's "tagged" export (`.enw`, also called Refer): a line is `%X value`, a work begins at `%0 Journal Article`.
 * - EndNote's XML export (`.xml`): `<xml><records><record>…`, every text inside a `<style>` of its own.
 * - PubMed's "PubMed" export (`.nbib`, MEDLINE): a line is `TAG - value`, what continues it is set in six spaces, a work
 *   begins at `PMID-`.
 *
 * A work here has no key of its own, so each is named by what it is ([Shelf.bringIn]); keywords are tags, notes notes.
 * What cannot be read is said with its line and left out; nothing is guessed.
 */
object EndNote {
    private val TYPES = mapOf("journal article" to "article-journal", "electronic article" to "article-journal", "book" to "book", "edited book" to "book", "electronic book" to "book", "book section" to "chapter", "electronic book section" to "chapter",
        "conference paper" to "paper-conference", "conference proceedings" to "paper-conference", "thesis" to "thesis", "report" to "report", "government document" to "report", "web page" to "webpage", "blog" to "post-weblog",
        "newspaper article" to "article-newspaper", "magazine article" to "article-magazine", "manuscript" to "manuscript", "unpublished work" to "manuscript", "patent" to "patent", "dataset" to "dataset", "computer program" to "software",
        "film or broadcast" to "motion_picture", "audiovisual material" to "motion_picture", "map" to "map", "encyclopedia" to "entry-encyclopedia", "dictionary" to "entry-dictionary", "personal communication" to "personal_communication",
        "statute" to "legislation", "case" to "legal_case", "bill" to "bill", "hearing" to "hearing", "standard" to "standard", "preprint" to "article", "artwork" to "graphic", "figure" to "figure", "pamphlet" to "pamphlet", "classical work" to "classic", "serial" to "periodical", "music" to "song")
    private val HELD = setOf("article-journal", "article-magazine", "article-newspaper", "chapter", "paper-conference", "entry-encyclopedia", "entry-dictionary", "webpage", "post-weblog")
    // (a line of an abstract may begin with a per cent sign: a tag is one sign and then a blank, or nothing)
    private val line = Regex("""^%(\S)(?:\s(.*))?$""")
    /** Fields that are the person's own, or a number to find a work by, and that nothing here has a place for: each a line of the note, under its name. */
    private val EXTRA = mapOf('F' to "Label", 'M' to "Accession number", '1' to "Custom 1", '2' to "Custom 2", '3' to "Custom 3", '4' to "Custom 4", '#' to "Custom 5", '$' to "Custom 6", '<' to "Research notes", 'O' to "Alternate magazine")
    private val LEFT = mapOf('+' to "the author's address", '~' to "the database's name", 'W' to "the database's provider", '=' to "the date it was changed", '^' to "the caption", '(' to "the original publication", ')' to "the reprint edition")
    private val XML_LEFT = mapOf("auth-address" to "the author's address", "remote-database-name" to "the database's name", "remote-database-provider" to "the database's provider", "caption" to "the caption", "orig-pub" to "the original publication", "reprint-edition" to "the reprint edition", "reviewed-item" to "the reviewed item", "modified-date" to "the date it was changed", "section" to "the section")
    /** What stood in the file and was left there, by name, with how many works had it. */
    private fun leftOut(n: Map<String, Int>): List<String> = if (n.isEmpty()) emptyList() else listOf("Not brought in: " + n.entries.joinToString(", ") { (k, v) -> "$k ($v ${if (v == 1) "work" else "works"})" } + ".")

    /** Whether [text] sets out to be EndNote's tagged export: a line that begins a work. */
    fun looksTagged(text: String): Boolean = Regex("""(?m)^%0 \S""").containsMatchIn(text)
    /** Whether [start] (the beginning of a file) sets out to be EndNote's XML export. */
    fun looksXml(start: String): Boolean = start.startsWith("<") && start.take(4000).let { "<records>" in it || "<record>" in it } && "<rdf:RDF" !in start.take(4000)

    internal fun type(said: String): String = TYPES[said.trim().lowercase()] ?: "document"
    /** One name as CSL keeps it: "Okafor, Jane A." apart, "Jane A. Okafor" by rule, and a body ("World Health Organization,") never split. */
    internal fun person(n: String): Map<String, Any?> {
        val s = n.trim()
        if (s.endsWith(",")) return mapOf("literal" to s.trimEnd(',').trim())
        if (',' in s) { val p = s.split(',').map { it.trim() }.filter { it.isNotEmpty() }; if (p.size < 2) return mapOf("literal" to s.trim(',', ' '))
            // "King, Martin L., Jr." and "King, Jr., Martin L."; "Okafor, Jim 3rd"
            if (p.size > 2) return if (Names.isLineage(p[1])) Names.csl(p[0], p[2], p[1]) else Names.csl(p[0], p[1], p[2])
            val (given, after) = Names.lineage(p[1]); return Names.csl(p[0], given, after) }
        val (bare, after) = Names.lineage(s); if (after.isNotEmpty() && ' ' in bare) { val y = Names.natural(bare); return Names.csl(y.family, y.given, after) }
        val x = Names.natural(s); return if (x.literal || x.given.isBlank()) mapOf("literal" to s) else mapOf("family" to x.family, "given" to x.given)
    }
    /** A date as CSL keeps it; where only its year can be read ("2019 Mar-Apr"), the year. */
    internal fun date(said: String): Map<String, Any?>? {
        val d = CslDate.of(said) ?: return null
        if ("date-parts" in d) return d
        return Regex("""(1[5-9]\d\d|20\d\d)""").find(said)?.let { mapOf("date-parts" to listOf(listOf(it.value.toDouble()))) } ?: d
    }
    internal fun number(n: String): Pair<String, String> = if (n.filter { it.isDigit() || it == 'X' || it == 'x' }.length >= 10) "ISBN" to n else "ISSN" to n

    /** One work from what its fields said, each a tag of ours and its values in the file's order. */
    internal class Said { val f = LinkedHashMap<String, ArrayList<String>>(); fun add(k: String, v: String) { if (v.isNotBlank()) f.getOrPut(k) { ArrayList() } += v.trim() }
        fun one(k: String) = f[k]?.firstOrNull().orEmpty(); fun all(k: String): List<String> = f[k].orEmpty(); val empty: Boolean get() = f.isEmpty() }

    /** The fields every such file has, under names of ours, as one CSL item with its tags and notes; null when it has neither a title nor a name. */
    internal fun work(s: Said, type: String, from: String): Gathered.One? {
        val o = LinkedHashMap<String, Any?>(); o["type"] = type
        fun put(k: String, v: String) { if (v.isNotBlank() && k !in o) o[k] = v.trim() }
        fun who(k: String, l: List<String>) { if (l.isNotEmpty()) o[k] = l.map(::person) }
        who("author", s.all("author")); who("editor", s.all("editor")); who("collection-editor", s.all("series-editor")); who("translator", s.all("translator"))
        put("title", s.one("title"))
        put(if (type in HELD) "container-title" else "collection-title", s.one("container")); put("container-title-short", s.one("container-short")); put("collection-title", s.one("series")); put("title-short", s.one("short"))
        // a date often comes without its year ("Mar 4"), which stands in a field of its own
        val y = s.one("year"); val d = s.one("date")
        val full = if (d.isNotEmpty() && Regex("""\d{4}""").containsMatchIn(d)) date(d) else if (d.isNotEmpty() && y.isNotEmpty()) date("$d $y")?.takeIf { "date-parts" in it } else null
        (full ?: date(y))?.let { o["issued"] = it }
        put("volume", s.one("volume")); put(if (type in HELD) "issue" else "number", s.one("issue")); put(if (type == "book" || type == "thesis") "number-of-pages" else "page", s.one("pages"))
        put("publisher", s.one("publisher")); put("publisher-place", s.one("place")); put("edition", s.one("edition")); put("DOI", bareDoi(s.one("doi"))); put("URL", s.one("url")); put("abstract", s.all("abstract").joinToString("\n"))
        put("language", s.one("language")); put("genre", s.one("genre")); put("call-number", s.one("call")); put("number-of-volumes", s.one("volumes")); put("PMID", s.one("pmid")); put("PMCID", s.one("pmcid")); put("accessed", s.one("accessed"))
        // what CSL has no field for and a person may have written: lines of the note ("Extra", as Zotero calls it), never dropped unsaid
        (s.all("extra") + s.all("url").drop(1).map { "URL: $it" }).let { l -> if (l.isNotEmpty()) o["note"] = l.joinToString("\n") }
        for (n in s.all("number")) number(n).let { (k, v) -> put(k, v) }
        if ("accessed" in o) (o["accessed"] as? String)?.let { a -> o["accessed"] = date(a) ?: a }
        if ("title" !in o && "author" !in o && "editor" !in o) return null
        val tags = s.all("tag").flatMap { it.split('\n', ';') }.map { it.trim() }.filter { it.isNotEmpty() }.distinct().map { Tag(it) }
        val notes = s.all("note").map { NoteText.plain(it) }.filter { it.isNotEmpty() }.map { Note("", it, from = "$from/" + it.hashCode()) }
        val files = s.all("file").map { it.removePrefix("file://").removePrefix("internal-pdf://") }.filter { it.isNotBlank() }.map { Linked(it, "", it) }
        return Gathered.One(o, "", tags = tags, notes = notes, files = files)
    }

    private val ENW = mapOf('A' to "author", 'E' to "editor", 'Y' to "series-editor", '?' to "translator", 'T' to "title", 'J' to "container", 'B' to "container", 'S' to "series", '!' to "short", 'D' to "year", '8' to "date", 'V' to "volume", 'N' to "issue",
        'P' to "pages", 'I' to "publisher", 'C' to "place", '7' to "edition", '@' to "number", 'R' to "doi", 'U' to "url", 'X' to "abstract", 'K' to "tag", 'Z' to "note", 'G' to "language", '9' to "genre", 'L' to "call", '6' to "volumes", '>' to "file", '[' to "accessed")

    /** EndNote's tagged export. */
    fun tagged(text: String): Gathered = tagged(text.lineSequence())
    fun tagged(lines: Sequence<String>): Gathered {
        val out = ArrayList<Gathered.One>(); val left = ArrayList<String>(); var unread = 0
        var s = Said(); var type = ""; var began = 0; var last: Pair<String, Int>? = null; var gap = false; val not = LinkedHashMap<String, Int>()
        fun end() { if (!s.empty || type.isNotEmpty()) { val w = work(s, type(type), "enw"); if (w != null) out += w else { unread++; left += "The entry that begins at line $began has neither a title (%T) nor a name (%A): it was left out." } }; s = Said(); type = ""; last = null }
        for ((n, raw) in lines.withIndex()) {
            val l = raw.trimEnd().removePrefix("\uFEFF"); if (l.isBlank()) { gap = true; continue }
            val m = line.find(l)
            if (m == null) { /* a line that goes on (an abstract in several lines), of whatever field came last: of none, where that is not read */ last?.let { (k, i) -> s.f[k]?.let { v -> v[i] = v[i] + (if (k == "tag") "\n" else " ") + l.trim() } }; continue }
            val tag = m.groupValues[1][0]; val v = m.groupValues[2].trim()
            if (tag == '0') { end(); type = v.ifEmpty { "Generic" }; began = n + 1; gap = false; continue }
            // a work whose %0 line is missing: after an empty line another begins with its names or its title, where this one has both or its title
            if (gap && (tag == 'A' || tag == 'T') && s.one("title").isNotEmpty()) end()
            gap = false; if (s.empty && type.isEmpty()) began = n + 1
            val k = ENW[tag] ?: if (tag in EXTRA) "extra" else null
            if (k == null) { last = null; if (v.isNotEmpty()) (LEFT[tag] ?: "%$tag").let { not[it] = (not[it] ?: 0) + 1 }; continue }
            if (v.isEmpty()) { last = null; continue }
            s.add(k, if (k == "extra") EXTRA.getValue(tag) + ": " + v else v); last = s.f[k]?.let { k to it.lastIndex }
        }
        end()
        return Gathered(out, left = left + leftOut(not), unread = unread)
    }

    /** EndNote's XML export. Throws [XmlTree.Bad] when it is not XML, and [Json.Bad] when it is XML of another kind. */
    fun xml(text: String): Gathered {
        val root = XmlTree.parse(text)
        val records = (if (root.local == "records") root else root.children.firstOrNull { it.local == "records" })?.children?.filter { it.local == "record" }
            ?: throw Json.Bad("it is XML, but not an EndNote export (that has <records> with a <record> for each work)")
        return records(records.asSequence())
    }
    /** The records of such an export, one after another ([LibraryStream]). */
    fun records(records: Sequence<XmlTree.Node>): Gathered {
        // (a title in several styles stands in several pieces, each with the blanks between it and the next)
        fun pieces(n: XmlTree.Node, sb: StringBuilder) { val t = n.text; if (n.children.isEmpty() || t.isNotBlank()) sb.append(t); for (c in n.children) pieces(c, sb) }
        fun deep(n: XmlTree.Node?): String { if (n == null) return ""; val sb = StringBuilder(); pieces(n, sb); return sb.toString().replace(Regex("\\s+"), " ").trim() }
        val out = ArrayList<Gathered.One>(); val left = ArrayList<String>(); var unread = 0; val not = LinkedHashMap<String, Int>()
        for (r in records) {
            val s = Said()
            fun c(n: XmlTree.Node?, vararg path: String): List<XmlTree.Node> { var l = listOfNotNull(n); for (p in path) l = l.flatMap { x -> x.children.filter { it.local == p } }; return l }
            fun put(k: String, vararg path: String) { for (n in c(r, *path)) s.add(k, deep(n)) }
            put("author", "contributors", "authors", "author"); put("editor", "contributors", "secondary-authors", "author"); put("series-editor", "contributors", "tertiary-authors", "author"); put("translator", "contributors", "subsidiary-authors", "author")
            put("title", "titles", "title"); put("container", "titles", "secondary-title"); put("container", "periodical", "full-title"); put("container-short", "periodical", "abbr-1"); put("series", "titles", "tertiary-title"); put("short", "titles", "short-title")
            put("year", "dates", "year"); put("date", "dates", "pub-dates", "date"); put("volume", "volume"); put("issue", "number"); put("pages", "pages"); put("publisher", "publisher"); put("place", "pub-location"); put("edition", "edition")
            put("number", "isbn"); put("doi", "electronic-resource-num"); put("url", "urls", "related-urls", "url"); put("file", "urls", "pdf-urls", "url"); put("abstract", "abstract"); put("tag", "keywords", "keyword"); put("note", "notes")
            put("language", "language"); put("genre", "work-type"); put("call", "call-num"); put("volumes", "num-vols"); put("accessed", "access-date")
            for ((k, what) in listOf("research-notes" to "Research notes", "label" to "Label", "accession-num" to "Accession number") + (1..7).map { "custom$it" to "Custom $it" }) for (x in c(r, k)) deep(x).let { if (it.isNotEmpty()) s.add("extra", "$what: $it") }
            for (x in r.children) if (deep(x).isNotEmpty()) XML_LEFT[x.local]?.let { not[it] = (not[it] ?: 0) + 1 }
            val type = c(r, "ref-type").firstOrNull()?.get("name").orEmpty()
            val w = work(s, type(type), "endnote")
            if (w != null) out += w else { unread++; left += "The record that begins at line ${r.line} has neither a title nor a name: it was left out." }
        }
        return Gathered(out, left = left + leftOut(not), unread = unread)
    }
}

/** PubMed's own export (`.nbib`, the MEDLINE format). */
object Medline {
    private val line = Regex("""^([A-Z]{2,4})\s{0,2}-\s?(.*)$""")
    fun looks(text: String): Boolean = Regex("""(?m)^PMID\s?-\s?\d""").containsMatchIn(text)

    fun read(text: String): Gathered = read(text.lineSequence())
    fun read(lines: Sequence<String>): Gathered {
        val out = ArrayList<Gathered.One>(); val left = ArrayList<String>(); var unread = 0
        var f = ArrayList<Pair<String, String>>(); var began = 0
        fun end() {
            if (f.isEmpty()) return
            fun all(k: String) = f.filter { it.first == k && it.second.isNotBlank() }.map { it.second }
            fun v(k: String) = all(k).firstOrNull().orEmpty()
            val s = EndNote.Said(); val kinds = all("PT").map { it.lowercase() }
            val book = v("BTI").isNotEmpty(); val type = when { book && v("TI").isNotEmpty() && v("TI") != v("BTI") -> "chapter"; book -> "book"; kinds.any { it == "preprint" } -> "article"; else -> "article-journal" }
            // the whole name where it is given ("Okafor, Jane A"), else the short one ("Okafor JA")
            val whole = all("FAU"); for (a in whole.ifEmpty { all("AU").map { whole -> val (n, after) = Names.lineage(whole); n.substringBeforeLast(' ', n).let { fam -> if (fam == n) n else "$fam, ${n.substringAfterLast(' ')}" + if (after.isEmpty()) "" else ", $after" } } }) s.add("author", a)
            for (a in all("FED").ifEmpty { all("ED") }) s.add("editor", a); for (a in all("CN")) s.add("author", "$a,")
            s.add("title", v("TI").ifEmpty { v("BTI") }.removeSuffix(".").let { if (it.startsWith("[") && it.endsWith("]")) it.substring(1, it.length - 1) else it })
            s.add("container", if (type == "chapter") v("BTI") else v("JT")); s.add("container-short", v("TA")); s.add("date", v("DP")); s.add("year", v("DP").take(4)); s.add("volume", v("VI")); s.add("issue", v("IP")); s.add("pages", v("PG"))
            s.add("publisher", v("PB")); s.add("place", if (book) v("PL") else ""); s.add("abstract", v("AB")); s.add("language", v("LA")); s.add("pmid", v("PMID")); s.add("pmcid", v("PMC")); for (n in all("ISBN")) s.add("number", n)
            all("IS").firstOrNull()?.let { s.add("number", it.substringBefore(' ')) }
            (all("LID") + all("AID")).firstOrNull { it.endsWith("[doi]") }?.let { s.add("doi", it.removeSuffix("[doi]").trim()) }
            for (t in all("MH") + all("OT")) s.add("tag", t.removePrefix("*").replace("/*", "/"))
            for (n in all("GN")) s.add("note", n)
            val w = EndNote.work(s, type, "nbib")
            if (w != null) out += w else { unread++; left += "The record that begins at line $began has neither a title (TI) nor a name (AU): it was left out." }
            f = ArrayList()
        }
        for ((n, raw) in lines.withIndex()) {
            val l = raw.trimEnd().removePrefix("\uFEFF")
            if (l.isBlank()) { end(); continue }
            val m = line.find(l)
            if (m == null) { if (f.isNotEmpty()) f[f.size - 1] = f.last().let { it.first to (it.second + " " + l.trim()) }; continue }
            if (m.groupValues[1] == "PMID" && f.isNotEmpty()) end()
            if (f.isEmpty()) began = n + 1
            f += m.groupValues[1] to m.groupValues[2].trim()
        }
        end()
        return Gathered(out, left = left, unread = unread)
    }
}

/** CSL-JSON as other programs really write it: what CSL keeps as a list or an object, and a file gives as plain words, is read. */
object CslLoose {
    private val PEOPLE = setOf("author", "editor", "translator", "container-author", "collection-editor", "director", "composer", "illustrator", "interviewer", "recipient", "reviewed-author", "editorial-director", "original-author")
    private val DATES = setOf("issued", "accessed", "event-date", "original-date", "submitted")

    /** [o] with a name given as words ("Okafor, Jane", or a list of such) as CSL names, and a date given as words or a number as a CSL date. */
    fun normal(o: Map<String, Any?>): Map<String, Any?> {
        var out: LinkedHashMap<String, Any?>? = null
        fun set(k: String, v: Any?) { (out ?: LinkedHashMap(o).also { out = it })[k] = v }
        for ((k, v) in o) when {
            k in PEOPLE && v is String -> set(k, (if (';' in v) v.split(';') else if (Regex("\\s+and\\s+").containsMatchIn(v)) v.split(Regex("\\s+and\\s+")) else listOf(v)).filter { it.isNotBlank() }.map(EndNote::person))
            k in PEOPLE && v is List<*> && v.any { it is String } -> set(k, v.mapNotNull { p -> if (p is String) p.takeIf { it.isNotBlank() }?.let(EndNote::person) else p })
            k in DATES && (v is String || v is Number) -> Json.text(v).let { t -> if (t.isNotBlank()) set(k, EndNote.date(t) ?: mapOf("literal" to t)) }
        }
        return out ?: o
    }
    /** Whether [o] is a work at all: it has a title, or somebody made it. */
    fun isWork(o: Map<String, Any?>): Boolean = Json.text(o["title"]).isNotBlank() || PEOPLE.any { o[it].let { v -> v is String && v.isNotBlank() || v is List<*> && v.isNotEmpty() } }
}

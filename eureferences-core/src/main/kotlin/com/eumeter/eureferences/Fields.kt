package com.eumeter.eureferences

/**
 * EVERY KIND OF WORK AND EVERY FIELD IT HAS, in plain words, over CSL's own types and variables: what a work's page shows
 * and lets the person change. The kinds and what belongs to each follow CSL 1.0.2, which is what Zotero's own kinds
 * are turned into, so nothing Zotero knows of a work is without a place here.
 */
object Fields {
    enum class Is { TEXT, LONG, NAMES, DATE }
    class Field(val key: String, val label: String, val kind: Is = Is.TEXT)
    class Kind(val type: String, val label: String, val fields: List<String>)

    private val all = LinkedHashMap<String, Field>()
    private fun f(key: String, label: String, kind: Is = Is.TEXT) { all[key] = Field(key, label, kind) }
    init {
        f("title", "Title"); f("title-short", "Short title")
        for ((k, l) in listOf("author" to "Authors", "editor" to "Editors", "translator" to "Translators", "container-author" to "Authors of the book", "collection-editor" to "Series editors", "editorial-director" to "Editorial directors",
            "director" to "Directors", "script-writer" to "Writers", "performer" to "Performers", "producer" to "Producers", "executive-producer" to "Executive producers", "composer" to "Composers", "host" to "Hosts", "guest" to "Guests", "narrator" to "Narrators",
            "interviewer" to "Interviewers", "recipient" to "Recipients", "illustrator" to "Illustrators", "compiler" to "Compilers", "curator" to "Curators", "organizer" to "Organisers", "chair" to "Chairs", "series-creator" to "Series creators",
            "contributor" to "Contributors", "original-author" to "Original authors", "reviewed-author" to "Authors of the work reviewed")) f(k, l, Is.NAMES)
        f("issued", "Date", Is.DATE); f("container-title", "Published in"); f("container-title-short", "Journal, short name"); f("volume", "Volume"); f("issue", "Issue"); f("page", "Pages"); f("edition", "Edition")
        f("part-number", "Part"); f("part-title", "Part title"); f("section", "Section"); f("chapter-number", "Chapter or session"); f("number", "Number"); f("version", "Version"); f("number-of-volumes", "Volumes in all"); f("number-of-pages", "Pages in all")
        f("collection-title", "Series"); f("collection-number", "Number in the series"); f("publisher", "Publisher"); f("publisher-place", "Place"); f("authority", "Court or authority"); f("genre", "Kind"); f("medium", "Medium"); f("dimensions", "Size or length"); f("scale", "Scale")
        f("event-title", "Conference or event"); f("event-place", "Place of the event"); f("event-date", "Date of the event", Is.DATE); f("status", "Status"); f("jurisdiction", "Jurisdiction"); f("references", "References or history")
        f("reviewed-title", "Work reviewed"); f("reviewed-genre", "Kind of the work reviewed"); f("original-title", "Original title"); f("original-date", "Original date", Is.DATE); f("original-publisher", "Original publisher"); f("original-publisher-place", "Original place"); f("submitted", "Submitted", Is.DATE); f("available-date", "Available from", Is.DATE)
        f("DOI", "DOI"); f("URL", "Web address"); f("accessed", "Looked at", Is.DATE); f("ISBN", "ISBN"); f("ISSN", "ISSN"); f("PMID", "PubMed number"); f("PMCID", "PubMed Central number")
        f("archive", "Archive"); f("archive_collection", "Archive collection"); f("archive_location", "Place in the archive"); f("archive-place", "Archive's town"); f("call-number", "Shelf mark"); f("source", "Catalogue"); f("language", "Language"); f("license", "Rights"); f("citation-key", "Citation key")
        f("abstract", "Abstract", Is.LONG); f("note", "Extra", Is.LONG); f("annote", "Annotation", Is.LONG); f("keyword", "Keywords")
    }
    private const val WEB = "DOI URL accessed"
    private const val SERIES = "collection-title collection-number collection-editor"
    private const val KEPT = "archive archive_location call-number"
    private const val END = "title-short language license citation-key abstract note"
    private const val PUB = "publisher publisher-place"
    private fun k(type: String, label: String, fields: String) = Kind(type, label, (fields.split(' ') + END.split(' ')).distinct())

    /** The kinds, those most people add first. */
    val kinds: List<Kind> = listOf(
        k("article-journal", "Journal article", "title author issued container-title container-title-short volume issue page $WEB ISSN PMID PMCID collection-title part-number part-title section translator editor reviewed-title reviewed-author"),
        k("book", "Book", "title author editor translator issued edition $PUB volume number-of-volumes number-of-pages $SERIES ISBN $WEB original-date original-title original-publisher original-publisher-place part-number part-title illustrator contributor $KEPT"),
        k("chapter", "Book chapter", "title author container-title editor translator container-author issued page edition $PUB volume number-of-volumes chapter-number $SERIES ISBN $WEB original-date"),
        k("paper-conference", "Conference paper", "title author issued event-title event-place event-date container-title editor page $PUB volume $SERIES ISBN $WEB"),
        k("thesis", "Thesis", "title author genre publisher publisher-place issued number-of-pages $WEB number $KEPT"),
        k("report", "Report", "title author number genre issued $PUB page $SERIES translator ISBN $WEB $KEPT"),
        k("webpage", "Web page", "title author container-title issued genre $WEB translator"),
        k("article", "Preprint", "title author genre number publisher issued version status $WEB translator editor $KEPT"),
        k("article-magazine", "Magazine article", "title author issued container-title volume issue page $WEB ISSN translator reviewed-title"),
        k("article-newspaper", "Newspaper article", "title author issued container-title edition section page publisher-place $WEB ISSN translator reviewed-title"),
        k("dataset", "Dataset", "title author version genre medium issued publisher $WEB number $KEPT"),
        k("software", "Software", "title author version genre medium issued $PUB $SERIES ISBN $WEB"),
        k("manuscript", "Manuscript", "title author genre issued number-of-pages publisher-place $KEPT $WEB"),
        k("entry-encyclopedia", "Encyclopedia entry", "title author container-title editor translator issued edition volume page $PUB $SERIES ISBN $WEB"),
        k("entry-dictionary", "Dictionary entry", "title author container-title editor translator issued edition volume page $PUB $SERIES ISBN $WEB"),
        k("entry", "Entry in a reference work", "title author container-title editor issued version $PUB $WEB"),
        k("post-weblog", "Blog post", "title author container-title issued genre $WEB"),
        k("post", "Forum or social media post", "title author container-title issued genre $WEB"),
        k("speech", "Talk", "title author genre event-title event-place issued publisher-place $WEB"),
        k("interview", "Interview", "title author interviewer issued medium container-title translator $WEB $KEPT"),
        k("personal_communication", "Letter or message", "title author recipient issued genre medium $WEB $KEPT"),
        k("motion_picture", "Film or video", "title director script-writer producer performer author genre medium issued $PUB dimensions container-title volume $WEB $KEPT"),
        k("broadcast", "Broadcast or podcast", "title director script-writer host guest producer executive-producer author container-title number genre medium issued $PUB dimensions $WEB"),
        k("song", "Recording", "title performer composer author producer container-title medium genre issued $PUB volume number-of-volumes dimensions $SERIES ISBN $WEB"),
        k("musical_score", "Score", "title composer author editor genre medium issued edition $PUB $SERIES number $WEB"),
        k("performance", "Performance", "title director author performer composer genre issued event-title event-place publisher $WEB"),
        k("graphic", "Artwork or picture", "title author medium dimensions issued publisher publisher-place $WEB $KEPT"),
        k("figure", "Figure", "title author container-title issued number genre $PUB $WEB"),
        k("map", "Map", "title author genre scale edition issued $PUB $SERIES ISBN $WEB $KEPT"),
        k("legal_case", "Court case", "title authority container-title volume page number issued references author $WEB"),
        k("legislation", "Law", "title container-title volume section page number chapter-number issued authority references author $WEB"),
        k("bill", "Bill", "title number container-title volume section page chapter-number issued authority references author contributor $WEB"),
        k("hearing", "Hearing", "title section event-title number issued $PUB number-of-volumes page references contributor $WEB"),
        k("treaty", "Treaty", "title container-title volume page number issued submitted $WEB"),
        k("regulation", "Regulation", "title container-title volume section page number issued authority $WEB"),
        k("patent", "Patent", "title author number authority jurisdiction publisher-place submitted issued status references page $WEB call-number"),
        k("standard", "Standard", "title author number version status publisher publisher-place issued number-of-pages collection-title $WEB"),
        k("review", "Review", "title author reviewed-title reviewed-author reviewed-genre container-title volume issue page issued $WEB"),
        k("review-book", "Book review", "title author reviewed-title reviewed-author container-title volume issue page issued $WEB"),
        k("periodical", "Whole issue of a journal", "title editor volume issue issued $PUB $SERIES ISSN $WEB"),
        k("pamphlet", "Pamphlet", "title author issued genre $PUB $SERIES $WEB $KEPT"),
        k("classic", "Classical work", "title author editor translator issued edition volume $PUB $SERIES $WEB"),
        k("collection", "Archive collection", "title author issued genre dimensions $KEPT archive-place $WEB"),
        k("event", "Event", "title organizer curator event-place event-date issued genre publisher $WEB"),
        k("document", "Other document", "title author genre issued $PUB number version $WEB $KEPT"),
    )
    private val byType = kinds.associateBy { it.type }
    fun kind(type: String): Kind = byType[type] ?: byType.getValue("document")
    fun known(type: String): Boolean = type in byType
    fun field(key: String): Field = all[key] ?: Field(key, key.replace('-', ' ').replace('_', ' ').replaceFirstChar { it.uppercase() })
    /** A field's own word within one kind of work. */
    fun label(type: String, key: String): String = when (key) {
        "container-title" -> when (type) { "article-journal", "review", "review-book" -> "Journal"; "article-magazine" -> "Magazine"; "article-newspaper" -> "Newspaper"; "chapter" -> "Book"; "webpage" -> "Website"; "post-weblog" -> "Blog"; "paper-conference" -> "Proceedings"
            "legal_case" -> "Reporter"; "legislation", "bill", "regulation", "treaty" -> "Code"; "entry-encyclopedia" -> "Encyclopedia"; "entry-dictionary" -> "Dictionary"; "broadcast" -> "Programme"; "song" -> "Album"; "post" -> "Forum or site"; else -> "Published in" }
        "publisher" -> when (type) { "thesis" -> "University"; "report" -> "Institution"; "graphic" -> "Collection or museum"; "motion_picture" -> "Studio or distributor"; "broadcast" -> "Network"; "song" -> "Label"; "software" -> "Company"; "article" -> "Repository"; "standard" -> "Organisation"; else -> "Publisher" }
        "author" -> when (type) { "graphic" -> "Artists"; "map" -> "Cartographers"; "interview" -> "Interviewed"; "speech" -> "Speakers"; "patent" -> "Inventors"; "software" -> "Programmers"; "legal_case" -> "Counsel or judges"; else -> "Authors" }
        "title" -> if (type == "legal_case") "Case" else "Title"
        "genre" -> when (type) { "thesis" -> "Kind (PhD thesis…)"; "software" -> "Language or kind"; else -> "Kind" }
        else -> field(key).label
    }

    /** What the person never sees as a field: the item's own name, ours, and what only a program writes. */
    private val hidden = setOf("id", "type", "custom", "year-suffix", "journalAbbreviation", "shortTitle", "event", "categories")
    /** The fields to show for [csl]: those of its kind, and any other it happens to have. */
    fun of(csl: Map<String, Any?>): List<String> { val own = kind(Json.text(csl["type"])).fields; return own + csl.keys.filter { it !in own && it !in hidden && csl[it] != null } }

    // ── a field as the person reads and types it ─────────────────────────

    private fun name(p: Map<*, *>): String {
        val literal = Json.text(p["literal"]).ifEmpty { Json.text(p["name"]) }
        if (literal.isNotEmpty() && Json.text(p["family"]).isEmpty()) return literal
        val family = listOf(Json.text(p["non-dropping-particle"]), Json.text(p["family"])).filter { it.isNotEmpty() }.joinToString(" ")
        val given = listOf(Json.text(p["given"]), Json.text(p["dropping-particle"])).filter { it.isNotEmpty() }.joinToString(" ")
        return listOf(family, given, Json.text(p["suffix"])).let { (f, g, s) -> if (s.isNotEmpty()) "$f, $g, $s" else if (g.isNotEmpty()) "$f, $g" else f }
    }
    fun show(key: String, v: Any?): String = when {
        v == null -> ""
        field(key).kind == Is.NAMES || v is List<*> && v.firstOrNull() is Map<*, *> -> Json.list(v).mapNotNull { Json.obj(it) }.joinToString("\n") { name(it) }
        field(key).kind == Is.DATE || v is Map<*, *> && ("date-parts" in v || "raw" in v || "literal" in v) -> CslDate.show(v)
        v is List<*> -> v.joinToString(", ") { Json.text(it) }
        else -> Json.text(v)
    }
    /** [text] as the field is kept; [old] is what stood there, kept to the letter when the words are the same. Null: the field goes. */
    fun read(key: String, text: String, old: Any?): Any? {
        if (text.trim() == show(key, old).trim()) return old
        if (text.isBlank()) return null
        return when (field(key).kind) {
            Is.NAMES -> { val was = Json.list(old).mapNotNull { Json.obj(it) }
                text.lines().map { it.trim().trimEnd(',') }.filter { it.isNotEmpty() }.map { l ->
                    was.firstOrNull { name(it) == l } ?: l.split(',').map { it.trim() }.let { p -> if (p.size == 1) mapOf("literal" to l) else linkedMapOf("family" to p[0], "given" to p[1]).also { if (p.size > 2 && p[2].isNotEmpty()) it["suffix"] = p.drop(2).joinToString(", ") } }
                } }
            Is.DATE -> CslDate.of(text)
            Is.TEXT, Is.LONG -> if (key == "DOI") bareDoi(text) else text.trim()
        }
    }
    /** [old] with the [texts] of its fields as typed, and its [type]. Fields nobody showed stay as they are. */
    fun keep(old: Map<String, Any?>, type: String, texts: Map<String, String>): Map<String, Any?> {
        val out = LinkedHashMap(old); out["type"] = type
        for ((k, t) in texts) { val v = read(k, t, old[k]); if (v == null) out.remove(k) else out[k] = v }
        return out
    }
    /** What is wrong with what was typed, or null. */
    fun wrong(texts: Map<String, String>): String? = if (texts["title"].isNullOrBlank() && texts.none { (k, v) -> v.isNotBlank() && field(k).kind == Is.NAMES }) "A title or a name is needed." else null
}

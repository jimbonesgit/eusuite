package com.eumeter.eureferences

/**
 * What one place had to give: works, and how they were arranged there. Zotero's own library, a Zotero RDF file, an export
 * of ours and every plainer file come down to this, and [Shelf.bringIn] takes it in. Keys are that place's own.
 */
class Gathered(
    val works: List<One>, val folders: List<Holder> = emptyList(),
    /** All there is at that place, not a part of it: what is gone there since last time may go here too. */
    val whole: Boolean = false,
    /** Notes, files and tags whose works were not among them, and whatever else was left out, in words for the person. */
    val left: List<String> = emptyList(),
    val colours: Map<String, String> = emptyMap(),
    /** Notes that stand alone there, of no work; their folders are that place's keys. */
    val loose: List<Loose> = emptyList(),
    /** [loose] is every such note that place has: one gone there since last time may go here too. */
    val looseWhole: Boolean = false,
    /** Preprints that are one work with their published version there, and pairs said to be two works; by that place's keys. */
    val versions: Map<String, Version> = emptyMap(), val apart: Set<String> = emptySet(),
    /**
     * Zotero's own folder, read whole ([ZoteroData]): how the ids of the works of each library that was read begin
     * ("http://zotero.org/users/123/items/"). With it, [Shelf.bringIn] takes a work field by field (what Zotero changed
     * comes, what the person changed here stays), knows a work it already has for Zotero's, and can say which works
     * Zotero no longer has.
     */
    val covers: Set<String> = emptySet(),
    /** Entries of a file that could not be read at all (each is also a sentence of [left], with its line). */
    val unread: Int = 0,
    /**
     * The works were GUESSED, line by line, from text that does not say what it is (a pasted list, a .txt): a host shows
     * what was read of each line before any of it is kept ([Shelf.gathered]; a shopping list with a year in it was once
     * added as a work, unseen).
     */
    val guessed: Boolean = false,
    /** The kind of file it was, for [Shelf.bringIn]: what a format cannot hold is no news when our own file of it comes back. */
    val how: Out? = null,
    /** Where [guessed]: the words each work was read from, in the works' order, to be held against what was made of them. */
    val lines: List<String> = emptyList(),
) {
    class Holder(val key: String, val name: String, val parent: String = "", val find: Find? = null)
    class One(val csl: Map<String, Any?>, val key: String = Json.text(csl["id"]), val folders: List<String> = emptyList(), val tags: List<Tag> = emptyList(), val notes: List<Note> = emptyList(), val files: List<Linked> = emptyList(), /** Keys of other works. */ val related: List<String> = emptyList(), /** What that place marked in each file ([MarkFile.key]): shown here, never changed. */ val marks: Map<String, List<Mark>> = emptyMap())

    /** The same with more said of what was left out, and [more] entries that could not be read. */
    fun with(said: List<String>, more: Int = 0): Gathered = Gathered(works, folders, whole, left + said, colours, loose, looseWhole, versions, apart, covers, unread + more, guessed, how, lines)
    fun of(how: Out): Gathered = Gathered(works, folders, whole, left, colours, loose, looseWhole, versions, apart, covers, unread, guessed, how, lines)

    companion object {
        fun of(items: List<Map<String, Any?>>): Gathered = Gathered(items.map { One(it) })
    }
}

/** Zotero's notes are web pages in small; the same as plain text, with its lines and lists. */
object NoteText {
    private val PAGE = Regex("""<[A-Za-z/!]|&(#\d+|#[xX][0-9a-fA-F]+|[A-Za-z]+);""")
    fun plain(html: String): String {
        // (words with a "<" or an "&" in them are no page: their lines stay)
        if (!PAGE.containsMatchIn(html)) return html.trim()
        var s = html.replace(Regex("""<(style|script)\b[\s\S]*?</\1>""", RegexOption.IGNORE_CASE), "").replace(Regex("""\s+"""), " ")
        s = s.replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n").replace(Regex("""<li\b[^>]*>""", RegexOption.IGNORE_CASE), "\n• ").replace(Regex("""</(p|div|h[1-6]|blockquote|ul|ol|tr|pre)>""", RegexOption.IGNORE_CASE), "\n").replace(Regex("""<hr\s*/?>""", RegexOption.IGNORE_CASE), "\n")
        s = s.replace(Regex("<[^>]*>"), "")
        s = Regex("""&(#x?[0-9a-fA-F]+|\w+);""").replace(s) { m -> val n = m.groupValues[1]
            when { n == "nbsp" -> " "; n == "amp" -> "&"; n == "lt" -> "<"; n == "gt" -> ">"; n == "quot" -> "\""; n == "apos" -> "'"
                n.startsWith("#") -> (if (n[1] in "xX") n.substring(2).toIntOrNull(16) else n.substring(1).toIntOrNull())?.takeIf { it in 1..0xFFFF }?.toChar()?.toString() ?: m.value
                n == "ndash" -> "–"; n == "mdash" -> "—"; n == "hellip" -> "…"; else -> m.value } }
        return s.lines().joinToString("\n") { it.trim() }.replace(Regex("\n{3,}"), "\n\n").trim()
    }
    fun html(text: String): String = text.split("\n").joinToString("") { "<p>" + XmlTree.escape(it) + "</p>" }
}

/**
 * Our own export, which stays a CSL-JSON file any program reads: what is arranged about a work stands in its `custom`
 * object (the place CSL-JSON keeps for such extras) under `eureferences`, the folders themselves in the first work's.
 * The add-ons read their folders and tags from it too ([EditorRules]).
 */
object Carried {
    internal const val OURS = "eureferences"
    /** What stays in the work itself: the day it was added, that the person changed it, Zotero's address for it, and what Zotero said where they changed it. */
    private val OWN_MARKS = listOf("added", "edited", "zotero", "zotero-said")
    /** Whether a file is one of ours with everything in it. */
    fun ofOurs(items: List<Map<String, Any?>>): Boolean = items.any { ours(it) != null }

    fun write(items: List<Map<String, Any?>>, a: Arrangement, /** The day each work was added, which Recently added and the first order stand on. */ added: (String) -> String = { "" }, /** What else our own file says of a work ([OWN_MARKS]). */ more: (String) -> Map<String, Any?> = { emptyMap() }, marks: (String) -> Map<String, List<Mark>> = { emptyMap() }): List<Map<String, Any?>> = items.mapIndexed { i, csl ->
        val id = Json.text(csl["id"]); val mine = LinkedHashMap<String, Any?>()
        added(id).let { if (it.isNotEmpty()) mine["added"] = it }
        mine.putAll(more(id))
        if (i == 0 && (a.folders.isNotEmpty() || a.colours.isNotEmpty() || a.loose.isNotEmpty() || a.versions.isNotEmpty() || a.apart.isNotEmpty())) mine["library"] = a.copy(about = emptyMap(), same = emptyMap()).json() - "works"
        Arrangement.about(a.of(id)).let { mine.putAll(it) }
        // what was marked in its files, under each file's name ([MarkFile.key]), so it travels with the library
        marks(id).filterValues { it.isNotEmpty() }.takeIf { it.isNotEmpty() }?.let { m -> mine["marks"] = m.mapValues { (_, l) -> l.map(MarkFile::write) } }
        if (mine.isEmpty()) csl else csl + ("custom" to ((Json.obj(csl["custom"])?.let { LiveField.strings(it) } ?: emptyMap()) + (OURS to mine)))
    }

    /** "sediment; tides" or "sediment, tides" as tags. */
    fun keywords(v: String): List<Tag> = v.split(if (';' in v) ';' else ',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().map { Tag(it) }
    /** [csl] with its tags in `keyword`, beside what stood there. */
    fun withKeywords(csl: Map<String, Any?>, tags: List<Tag>): Map<String, Any?> {
        if (tags.isEmpty()) return csl
        val all = (keywords(Json.text(csl["keyword"])).map { it.name } + tags.map { it.name.replace(';', ',') }).distinct()
        return csl + ("keyword" to all.joinToString("; "))
    }

    private fun ours(csl: Map<String, Any?>): Map<*, *>? = Json.obj(Json.obj(csl["custom"])?.get(OURS))

    /** The arrangement a file of ours carries; empty for a file of anyone else's. */
    fun arrangement(items: List<Map<String, Any?>>): Arrangement {
        val a = Arrangement.of(items.firstNotNullOfOrNull { ours(it)?.get("library") })
        return a.copy(about = items.mapNotNull { c -> ours(c)?.let { Json.text(c["id"]) to Arrangement.about(it) } }.filter { !it.second.isEmpty }.toMap())
    }

    fun read(items: List<Map<String, Any?>>): Gathered {
        val a = arrangement(items)
        // a file of another program's: CSL's own `keyword` is the one place it has for tags (Better BibTeX writes them there)
        // (the day a work was added is the one thing of ours that stays in the work itself, where [Shelf.bringIn] reads it: the earlier day stands)
        fun day(c: Map<String, Any?>): Map<String, Any?> = OWN_MARKS.mapNotNull { k -> ours(c)?.get(k)?.let { k to it } }.toMap().let { if (it.isEmpty()) emptyMap() else mapOf(OURS to it) }
        if (a.folders.isEmpty() && a.about.isEmpty() && a.loose.isEmpty() && a.versions.isEmpty() && a.apart.isEmpty() && items.none { ours(it)?.get("marks") != null }) return Gathered(items.map { c -> Gathered.One(c, tags = keywords(Json.text(c["keyword"]))) })
        return Gathered(items.map { c ->
            val id = Json.text(c["id"]); val x = a.of(id); val custom = (Json.obj(c["custom"])?.let { LiveField.strings(it) - OURS } ?: emptyMap()) + day(c)
            val marks = Json.obj(ours(c)?.get("marks"))?.entries?.associate { (k, l) -> k.toString() to Json.list(l).mapNotNull(MarkFile::read) } ?: emptyMap()
            Gathered.One(if (custom.isEmpty()) c - "custom" else c + ("custom" to custom), id, x.folders, x.tags, x.notes.map { it.copy(from = it.from.ifEmpty { it.id }) }, x.files, x.related, marks = marks)
        }, a.folders.map { Gathered.Holder(it.id, it.name, it.parent, it.find) }, colours = a.colours,
            loose = a.loose.map { it.copy(note = it.note.copy(from = it.note.from.ifEmpty { it.note.id })) }, versions = a.versions, apart = a.apart)
    }
}

/** The kinds of file a library is written as. */
enum class Out(val label: String, val ending: String, val about: String) {
    EVERYTHING("eureferences, everything", "json", "With folders, tags, notes and links to files, for eureferences on another device. Other programs read the works in it."),
    RDF("Zotero, with folders", "rdf", "Zotero RDF: Zotero brings it in with its folders, tags and notes."),
    CSL("CSL JSON", "json", "The works alone, with tags as keywords, for Zotero, Pandoc and others."),
    BIBLATEX("BibLaTeX", "bib", "For LaTeX with biber, with tags as keywords."),
    BIBTEX("BibTeX", "bib", "For older LaTeX and older programs."),
    RIS("RIS", "ris", "For EndNote, Mendeley and databases."),
}

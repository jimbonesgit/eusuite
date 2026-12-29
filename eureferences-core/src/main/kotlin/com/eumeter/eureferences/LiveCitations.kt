package com.eumeter.eureferences

/**
 * LIVE CITATIONS: the form in which Zotero keeps a citation inside a document (Jim, 2026-12-15: to go on working
 * with people who use Zotero, in Word on Windows and Mac too, not only in LibreOffice). Not a format of our own: the
 * same field, read and written, so a document can go to and fro and stays live in both. Written from Zotero's own
 * source as it stood that day (integration.js, uri.js, the Word plugins for Windows and Mac); the rules that matter are
 * beside the code that keeps them. This file is the field's contents; WordFile.kt is the .docx around it.
 */
object LiveField {
    /** How Zotero's Word plugins write a field's code and look for it: with the space in front, and one behind. */
    const val ZOTERO = " ADDIN ZOTERO_"
    const val SCHEMA = "https://github.com/citation-style-language/schema/raw/master/csl-citation.json"

    /** What a field's code says it is. */
    enum class Kind {
        /** A citation of Zotero's, or ours, which is the same. */
        ZOTERO,
        /** A citation of Mendeley's: the same JSON under another name, which Zotero reads too. */
        MENDELEY,
        /** The list of works. */
        BIBLIOGRAPHY,
        /** A reference manager whose fields are not read here (EndNote, Citavi). Never touched. */
        OTHER,
    }

    private val BLANKS = Regex("\\s+")
    fun kind(code: String): Kind? {
        // (by what it says, not by how it is spelt: an editor hands a code on with two blanks where the file has one; the ninth walk, 2a)
        val c = code.trimStart().let { if ("  " in it.take(40) || '\t' in it.take(40)) it.take(40).replace(BLANKS, " ") + it.drop(40) else it }
        return when {
            // "CITATION" is what old versions wrote for "ITEM"
            c.startsWith("ADDIN ZOTERO_ITEM") || c.startsWith("ADDIN ZOTERO_CITATION") -> Kind.ZOTERO
            c.startsWith("ADDIN ZOTERO_BIBL") -> Kind.BIBLIOGRAPHY
            c.startsWith("ADDIN CSL_CITATION") -> Kind.MENDELEY
            c.startsWith("ADDIN Mendeley Bibliography") -> Kind.BIBLIOGRAPHY
            c.startsWith("ADDIN EN.") || c.startsWith("ADDIN CITAVI") || c.startsWith("ADDIN CitaviPlaceholder") -> Kind.OTHER
            else -> null
        }
    }

    /** The citation in [code], or null when it holds none that can be read (it is then left exactly as it is). */
    fun citation(code: String): LiveCitation? {
        if (kind(code).let { it != Kind.ZOTERO && it != Kind.MENDELEY }) return null
        // Zotero takes what stands between the first { and the last }, whatever is around it
        val from = code.indexOf('{'); val to = code.lastIndexOf('}')
        if (from < 0 || to < from) return null
        val root = try { Json.obj(Json.parse(code.substring(from, to + 1))) } catch (e: Json.Bad) { null } ?: return null
        val items = Json.list(root["citationItems"]).mapNotNull { Json.obj(it) }.map { LiveItem(strings(it)) }
        return if (items.isEmpty()) null else LiveCitation(strings(root), items)
    }

    /** The whole code of a Zotero citation field. */
    fun code(c: LiveCitation): String = ZOTERO + "ITEM CSL_CITATION " + Json.line(c.json) + " "

    /** The code of a bibliography field with nothing added, left out or rewritten by hand. [wrote]: what it was written as ([listMarks]). */
    fun bibliographyCode(wrote: List<String>? = null): String = ZOTERO + """BIBL {"uncited":[],"omitted":[],"custom":[]${if (wrote == null) "" else ",${wroteJson(wrote)}"}} CSL_BIBLIOGRAPHY """

    /*
     * WHAT THE LIST WAS WRITTEN AS (docs/EUREFERENCES.md "Whose words a citation's are"; the eighth walk, 3b). A citation's field says
     * what a program last wrote in it (plainCitation); Zotero's field for the list says nothing of the kind, so a line changed by hand
     * was written over without a word. A list written here carries a mark for each of its lines, eight letters, beside Zotero's own
     * three settings in the field's code. A line that stands there and has none of the marks was typed or changed by a person. A
     * list Zotero wrote last has no marks (it writes its own code): then nothing is known, and nothing is claimed.
     */
    private val WROTE = Regex(""","eureferences"\s*:\s*\{\s*"wrote"\s*:\s*\[([0-9a-f",\s]*)\]\s*\}""")
    private fun wroteJson(marks: List<String>) = """"eureferences":{"wrote":[${marks.joinToString(",") { "\"$it\"" }}]}"""
    fun listMarks(lines: List<String>): List<String> = lines.map(HandWords::squash).filter { it.isNotEmpty() }.map { l -> Platform.sha256(l).take(4).joinToString("") { ((it.toInt() and 0xff) + 0x100).toString(16).substring(1) } }
    /** The marks a list's field carries, or null where it carries none. */
    fun listWrote(code: String): List<String>? = WROTE.find(code)?.let { m -> Regex("[0-9a-f]{8}").findAll(m.groupValues[1]).map { it.value }.toList() }
    /** The lines of [now], as the list reads at this moment, that a person typed or changed since it was written here; empty where that is not known. */
    fun listByHand(code: String, now: String): List<String> { val wrote = listWrote(code)?.toSet() ?: return emptyList()
        return now.split('\n', '\r', '\u000b').map { it.trim() }.filter { it.isNotEmpty() }.filter { listMarks(listOf(it)).firstOrNull()?.let { m -> m !in wrote } == true } }
    /** [old], a list's code, saying that it was written as [lines] now. */
    fun listCode(old: String, lines: List<String>): String { val marks = listMarks(lines); val bare = WROTE.replace(old, ""); val end = bare.lastIndexOf('}')
        return if (end < 0 || kind(old) != Kind.BIBLIOGRAPHY) bibliographyCode(marks) else bare.substring(0, end) + "," + wroteJson(marks) + bare.substring(end) }

    /** [old] with its JSON replaced and whatever stood around it kept: a Mendeley field stays a Mendeley field. */
    fun recode(old: String, c: LiveCitation): String {
        val from = old.indexOf('{'); val to = old.lastIndexOf('}')
        return old.substring(0, from) + Json.line(c.json) + old.substring(to + 1)
    }

    /**
     * Text as Zotero keeps `formattedCitation`: RTF, where anything past plain ASCII is written as its number.
     * Written any other way Zotero would only write the citation anew at its next refresh, but there is no reason to.
     */
    fun rtf(s: Styled): String {
        val sb = StringBuilder()
        for ((text, italic) in s.runs()) {
            if (italic) sb.append("\\i{}")
            for (c in text) when {
                c == '\\' || c == '{' || c == '}' -> sb.append('\\').append(c)
                c.code > 126 -> sb.append("\\uc0\\u").append(c.code).append("{}")
                else -> sb.append(c)
            }
            if (italic) sb.append("\\i0{}")
        }
        return sb.toString()
    }

    internal fun strings(m: Map<*, *>): Map<String, Any?> = m.entries.associate { it.key.toString() to it.value }
}

/** One work inside a live citation. [json] is all of it as the document has it; nothing in it is ever dropped. */
class LiveItem(val json: Map<String, Any?>) {
    /** Where the work lives: Zotero's addresses, the first one first. A collaborator's item has THEIR address. */
    val uris: List<String> = Json.list(json["uris"]).map { Json.text(it) }.ifEmpty { listOf(Json.text(json["uri"])) }.filter { it.isNotEmpty() }
    /** The work as the document carries it, so that a citation can be read and rewritten by someone whose library lacks it. */
    val csl: Map<String, Any?>? = Json.obj(json["itemData"])?.let { LiveField.strings(it) }
    val work: Work? = csl?.let { CslJson.sourced(listOf(it)).first().first }
    val suppressAuthor: Boolean get() = json["suppress-author"] == true || json["suppress-author"] == 1.0
    val authorOnly: Boolean get() = json["author-only"] == true
    val prefix: String get() = Json.text(json["prefix"])
    val suffix: String get() = Json.text(json["suffix"])

    /** The page or other place, as a style's text has it: "p. 4", "pp. 4–6", "ch. 2". */
    fun place(): String {
        val where = Json.text(json["locator"]).trim()
        if (where.isEmpty()) return ""
        val label = Json.text(json["label"]).ifEmpty { "page" }
        val many = where.any { it in "-–—,&" }
        val at = where.replace(Regex("""(?<=\d)\s*-+\s*(?=\d)"""), "–")
        return when (label) {
            "page" -> (if (many) "pp. " else "p. ") + at
            else -> (LABELS.firstOrNull { it.first == label }?.let { if (many) it.third else it.second } ?: label) + " " + at
        }
    }

    companion object {
        // CSL's names for places, and how they are shortened in the text
        private val LABELS = listOf(
            Triple("chapter", "ch.", "chs."), Triple("section", "sec.", "secs."), Triple("paragraph", "para.", "paras."), Triple("figure", "fig.", "figs."),
            Triple("volume", "vol.", "vols."), Triple("part", "pt.", "pts."), Triple("note", "n.", "nn."), Triple("line", "l.", "ll."), Triple("verse", "v.", "vv."),
            Triple("book", "bk.", "bks."), Triple("column", "col.", "cols."), Triple("folio", "fol.", "fols."), Triple("issue", "no.", "nos."), Triple("opus", "op.", "opp."),
        )
        private val page = Regex("""^(?:pp?\.?|S\.|pages?)\s*(?=\d)""", RegexOption.IGNORE_CASE)

        /** A place as a person wrote it ("pp. 4–6") as CSL keeps it: ("page", "4–6"). Words that name nothing known stay whole, under page. */
        internal fun readPlace(text: String): Pair<String, String> {
            val t = text.trim()
            page.find(t)?.let { return "page" to t.substring(it.value.length).trim() }
            for ((name, one, many) in LABELS) for (word in listOf(many, one, name)) if (t.lowercase().startsWith("$word ")) return name to t.substring(word.length).trim()
            return "page" to t
        }

        /** [ref] of the document as [work] of [library]. [suppressAuthor]: the name stands in the sentence, outside the field. */
        fun of(work: Work, library: ReferenceLibrary, prefix: String = "", place: String = "", suppressAuthor: Boolean = false): LiveItem {
            val source = library.source(work)
            val id = "eureferences/" + (ZoteroAddress.key(Json.text(source?.get("id"))) ?: ZoteroAddress.lasting(Json.text(source?.get("id"))) ?: ZoteroAddress.made(work))
            val out = LinkedHashMap<String, Any?>()
            // A bare number here would be looked up as a record of whatever Zotero opens the document, and could be
            // another work altogether: the id is always a word of ours, and the addresses below say which work it is.
            out["id"] = id
            out["uris"] = library.addresses(work).ifEmpty { ZoteroAddress.all(work, source) }
            out["itemData"] = LinkedHashMap(source ?: CslJson.item(work)).also { it["id"] = id }
            if (place.isNotBlank()) readPlace(place).let { (label, at) -> out["locator"] = at; out["label"] = label }
            if (prefix.isNotBlank()) out["prefix"] = prefix.trimEnd() + " "
            if (suppressAuthor) out["suppress-author"] = true
            return LiveItem(out)
        }
    }
}

/** A citation inside a document that a reference manager can still work with. */
class LiveCitation(val json: Map<String, Any?>, val items: List<LiveItem>) {
    private val properties = Json.obj(json["properties"])
    val id: String get() = Json.text(json["citationID"])
    /** The text the citation had when it was last written by a program. When the document now reads otherwise, a person changed it by hand. */
    val plain: String get() = Json.text(properties?.get("plainCitation"))
    /** The person told Zotero to leave this one alone. */
    val keep: Boolean get() = properties?.get("dontUpdate") == true || !Json.text(properties?.get("custom")).isEmpty()

    /** The footnote it stands in, 0 in the text. */
    val note: Int get() = Json.text(properties?.get("noteIndex")).toDoubleOrNull()?.toInt() ?: 0

    /** The same citation reading [text] now. Everything else of it stays. */
    fun reading(text: Styled, raised: Boolean = false): LiveCitation {
        val p = LinkedHashMap(LiveField.strings(properties ?: emptyMap<String, Any?>()))
        p["formattedCitation"] = LiveField.rtf(text).let { if (raised) "\\super $it\\nosupersub{}" else it }; p["plainCitation"] = text.text
        if ("noteIndex" !in p) p["noteIndex"] = 0
        return LiveCitation(LinkedHashMap(json).also { it["properties"] = p }, items)
    }

    companion object {
        private const val LETTERS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
        fun newId(): String = (1..10).map { LETTERS[Platform.randomBelow(LETTERS.length)] }.joinToString("")

        /** A new citation of [items] that reads [text], in the body of a document ([note] 0) or in its [note]th note. */
        fun of(items: List<LiveItem>, text: Styled, note: Int = 0, id: String = newId()): LiveCitation = LiveCitation(
            linkedMapOf(
                "citationID" to id,
                "properties" to linkedMapOf("formattedCitation" to LiveField.rtf(text), "plainCitation" to text.text, "noteIndex" to note),
                "citationItems" to items.map { it.json }, "schema" to LiveField.SCHEMA,
            ),
            items,
        )
    }
}

/** The addresses by which Zotero knows a work, whosever library it is in. */
object ZoteroAddress {
    private val whole = Regex("""^https?://(?:www\.|api\.)?zotero\.org/((?:users|groups)/(?:local/)?\w+)/items/(\w+)$""")
    /** What Zotero's API calls an item in CSL: the number of the person's account, and the item's key. */
    private val short = Regex("""^(\d+)/([A-Z0-9]{8})$""")

    /** The item's own eight letters, from either shape of its id. */
    fun key(id: String): String? = whole.find(id)?.groupValues?.get(2) ?: short.find(id)?.groupValues?.get(2)

    /**
     * The address to write for [work]. Zotero links a citation to an item of the library only by an address of exactly
     * `http://zotero.org/users/<number>/items/<key>` (or groups/…): https, www. or api. in it and it finds nothing.
     * A work that was never in Zotero gets its DOI, or a made-up address that can lead nowhere; Zotero then uses the
     * work the document itself carries.
     */
    fun of(work: Work, source: Map<String, Any?>?): String {
        val id = Json.text(source?.get("id")).ifEmpty { work.key }
        whole.find(id)?.let { return "http://zotero.org/${it.groupValues[1]}/items/${it.groupValues[2]}" }
        // account 0 is "whoever is asking", which says nothing to anyone else
        short.find(id)?.let { if (it.groupValues[1].any { c -> c != '0' }) return "http://zotero.org/users/${it.groupValues[1]}/items/${it.groupValues[2]}" }
        // one of Zotero's that stands here under a name of its own (it came from a file first)
        whole.find(Json.text(Json.obj(Json.obj(source?.get("custom"))?.get(Carried.OURS))?.get("zotero")))?.let { return "http://zotero.org/${it.groupValues[1]}/items/${it.groupValues[2]}" }
        return if (work.doi.isNotEmpty()) "https://doi.org/${work.doi}" else "http://eureferences.invalid/items/${made(work)}"
    }

    private const val OURS = "http://eureferences.invalid/works/"; private const val KEYS = "http://eureferences.invalid/keys/"
    private val lasting = Regex("""^eureferences/([a-zA-Z0-9]{16})$""")
    /** The sixteen letters a work of our own library has for good, made by chance when it came ([Shelf]). */
    internal fun lasting(id: String): String? = lasting.find(id)?.groupValues?.get(1)

    /**
     * Every address written for [work], the one that names it first: Zotero's, or its own name in our library, which stays
     * whatever is corrected in it. Behind that, what citations written before it had one carry ([of]), so they are found.
     */
    fun all(work: Work, source: Map<String, Any?>?): List<String> { val a = of(work, source); val mine = lasting(Json.text(source?.get("id")))
        if (names(a)) return listOf(a); if (mine != null) return listOf(OURS + mine, a)
        // (from a plain file: the key it is cited by there says which it is, as far as the rest agrees; a title put right in the file is that work still)
        return if (work.key.isBlank() || work.doi.isNotEmpty()) listOf(a) else listOf(a, KEYS + work.key.map { if (it.isLetterOrDigit() && it.code < 128 || it in "-_.:") it.toString() else "%" + it.code.toString(16) }.joinToString("")) }

    /** Whether [uri] names one item, for good. A DOI's page is shared by all that carry the DOI, and `…invalid/items/` was made of what the work said. */
    fun names(uri: String): Boolean = uri.isNotBlank() && !page.containsMatchIn(uri) && !uri.startsWith("http://eureferences.invalid/items/") && !uri.startsWith(KEYS)
    private val page = Regex("""^(?:https?://(?:dx\.)?doi\.org/|doi:|urn:doi:)""", RegexOption.IGNORE_CASE)
    /** An address that only says the key a work had in the file it was cited from. */
    internal fun keyed(uri: String): Boolean = uri.startsWith(KEYS)
    /** The work of [library] that a DOI's page or a key's address may mean ([agree] says whether it does). */
    internal fun said(uri: String, library: ReferenceLibrary): Work? = page.find(uri)?.let { library.byDoi(uri.substring(it.value.length)) }
        ?: if (uri.startsWith(KEYS)) library.byKey(Regex("%([0-9a-f]+)").replace(uri.substring(KEYS.length)) { it.groupValues[1].toInt(16).toChar().toString() }) else null
    /** One writing of an address of Zotero's, however a program spelled it. */
    fun plain(uri: String): String = whole.find(uri)?.let { "http://zotero.org/${it.groupValues[1]}/items/${it.groupValues[2]}" } ?: uri

    /**
     * Whether two items under one DOI, or under one made-up address of before, say the same work: certainly by what they say, or alike in all but a letter or a word of the title, which was corrected (more words behind it are another work's: "…: a reply").
     *
     * A KEY IS NOT AN ADDRESS (the eighth walk, 3c). "berg2019" is what one person's file calls a work, and another person's file calls
     * another work so: a co-author's "Mud in Gent" was rewritten as my "Mud in Kent". Where a key is all that [a] and [b] share ([byKey]),
     * they are one only when what they say is certainly one work; a letter's difference in the title is then a difference.
     */
    internal fun agree(a: LiveItem, b: LiveItem, byKey: Boolean = false): Boolean {
        if (a.csl == b.csl) return true
        val x = Same.Side(a.csl ?: return false); val y = Same.Side(b.csl ?: return false)
        val keyed = byKey || (a.uris.any { it.startsWith(KEYS) && it in b.uris } && a.uris.none { !it.startsWith(KEYS) && it in b.uris })
        return when (Same.judge(x, y, a.uris.any { it.startsWith(KEYS) && it in b.uris })) { Same.Is.SAME -> true; Same.Is.TWO -> false; Same.Is.MAYBE -> !keyed && Same.entry(x.csl - "title") == Same.entry(y.csl - "title") && !x.title.startsWith(y.title) && !y.title.startsWith(x.title) && x.title.length < 400 && y.title.length < 400 && Names.distance(x.title, y.title) <= maxOf(2, minOf(x.title.length, y.title.length) / 6) }
    }

    /** Eight letters for a work that has none, always the same for the same work. */
    internal fun made(w: Work): String {
        val said = listOf(w.key, normalDoi(w.doi), Names.fold(w.title), w.year.toString(), w.authors.joinToString { Names.fold(it.family) }).joinToString("|")
        val d = Platform.sha256(said)
        return (0 until 8).map { "23456789ABCDEFGHIJKLMNPQRSTUVWXZ"[(d[it].toInt() and 0xff) % 32] }.joinToString("")
    }
}

/** The document's own settings for its citations: the style, and how the fields are kept. Zotero's XML, read and written. */
class LivePreferences(val xml: String) {
    /** "http://www.zotero.org/styles/apa" */
    val styleAddress: String get() = Regex("""<style\b[^>]*\bid="([^"]*)"""").find(xml)?.groupValues?.get(1) ?: ""
    val styleName: String get() = styleAddress.substringAfterLast('/')
    /** Citations kept as bookmarks (for sharing between Word and LibreOffice), their contents apart in the document's properties. */
    val bookmarks: Boolean get() = Regex("""name="fieldType"\s+value="Bookmark"""").containsMatchIn(xml)
    /** The style among those written here, when it is one of them. */
    fun style(): Style? = Style.entries.firstOrNull { address(it) == styleName }

    fun withStyle(style: Hand): LivePreferences {
        val tag = Regex("""<style\b[^>]*\bid="[^"]*"""").find(xml) ?: return of(style)
        return LivePreferences(xml.replaceRange(tag.range, tag.value.replace(Regex("""\bid="[^"]*""""), """id="${XmlTree.escape(style.address)}"""")))
    }

    companion object {
        /** The name of the style in Zotero's own list. */
        fun address(style: Style): String = when (style) {
            Style.APA7 -> "apa"
            Style.HARVARD -> "harvard-cite-them-right"
            Style.CHICAGO -> "chicago-author-date"
            Style.VANCOUVER -> "vancouver"
            Style.IEEE -> "ieee"
            Style.MLA -> "modern-language-association"
        }

        fun of(style: Hand, locale: String = "en-US", session: String = LiveCitation.newId().take(8)): LivePreferences = LivePreferences(
            """<data data-version="3"><session id="$session"/><style id="${XmlTree.escape(style.address)}" locale="$locale" hasBibliography="${if ((style as? CslHand)?.listed == false) 0 else 1}" bibliographyStyleHasBeenSet="0"/>""" +
                """<prefs><pref name="fieldType" value="Field"/></prefs></data>""")
    }
}

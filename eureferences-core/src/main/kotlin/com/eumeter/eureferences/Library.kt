package com.eumeter.eureferences

import java.io.File

/**
 * The person's works, wherever they are kept. Today that is a file they exported (BibTeX, CSL-JSON as Zotero
 * writes it, RIS) held in memory; a live Zotero would be another implementation of the same four questions
 * (docs/EUREFERENCES.md).
 */
interface ReferenceLibrary {
    fun works(): List<Work>
    fun byKey(key: String): Work?
    fun byDoi(doi: String): Work?
    /** Works where every word of [query] is found in a name, the year, the title or the key. */
    fun search(query: String): List<Work>
}

/** A library held as a list: the "homebrew" library, and what every importer gives back. */
class ListLibrary(works: List<Work>) : ReferenceLibrary {
    private val all = works.toList()
    private val keys = all.filter { it.key.isNotEmpty() }.associateBy { it.key.lowercase() }
    private val dois = all.filter { it.doi.isNotEmpty() }.associateBy { normalDoi(it.doi) }
    private val haystack = all.map { w -> " " + Names.fold((w.authors + w.editors).joinToString(" ") { it.family } + " " + (w.year ?: "") + w.yearSuffix + " " + w.title + " " + w.key) + " " }

    override fun works(): List<Work> = all
    override fun byKey(key: String): Work? = keys[key.trim().lowercase()]
    override fun byDoi(doi: String): Work? = dois[normalDoi(doi)]
    override fun search(query: String): List<Work> {
        val words = Names.fold(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return all.indices.filter { i -> words.all { haystack[i].contains(" $it") } }.map { all[it] }
    }

    companion object {
        /** Reads a library file by what it holds: .bib, .json (CSL-JSON), .ris; an unknown ending is tried by its content. */
        fun load(file: File): ListLibrary = ListLibrary(read(file.name, file.readText()))

        fun read(name: String, text: String): List<Work> {
            val lower = name.lowercase()
            val start = text.trimStart().removePrefix("\uFEFF").trimStart()
            return when {
                lower.endsWith(".bib") || lower.endsWith(".bibtex") -> BibTex.parse(text)
                lower.endsWith(".json") -> CslJson.parse(text)
                lower.endsWith(".ris") -> Ris.parse(text)
                start.startsWith("[") || start.startsWith("{") -> CslJson.parse(text)
                start.startsWith("TY  -") -> Ris.parse(text)
                else -> BibTex.parse(text)
            }
        }
    }
}

/** BibTeX and BibLaTeX files, as reference managers export them. */
object BibTex {
    fun parse(text: String): List<Work> {
        val out = ArrayList<Work>()
        val macros = HashMap<String, String>()
        var i = 0
        while (true) {
            i = text.indexOf('@', i)
            if (i < 0) break
            var j = i + 1
            while (j < text.length && (text[j].isLetter())) j++
            val type = text.substring(i + 1, j).lowercase()
            while (j < text.length && text[j].isWhitespace()) j++
            if (j >= text.length || (text[j] != '{' && text[j] != '(') || type.isEmpty()) { i++; continue }
            val close = matching(text, j)
            if (close < 0) break
            val body = text.substring(j + 1, close)
            i = close + 1
            when (type) {
                "comment", "preamble" -> {}
                "string" -> fields(body, macros).forEach { (k, v) -> macros[k] = v }
                else -> {
                    val comma = body.indexOf(',')
                    val key = (if (comma < 0) body else body.substring(0, comma)).trim()
                    val f = if (comma < 0) emptyMap() else fields(body.substring(comma + 1), macros)
                    out += work(type, key, f)
                }
            }
        }
        return out
    }

    private fun matching(s: String, open: Int): Int {
        val o = s[open]; val c = if (o == '{') '}' else ')'
        var depth = 0
        var i = open
        while (i < s.length) {
            // braces inside count even in a ( ) entry, so that a ")" in a title does not end it
            when (s[i]) {
                '\\' -> i++
                '{' -> depth++
                '}' -> { depth--; if (depth == 0 && o == '{') return i }
                c -> if (o == '(' && depth == 0 && i > open) return i
                else -> {}
            }
            i++
        }
        return -1
    }

    /** name = {value} | "value" | 2019 | macro, joined with #. */
    private fun fields(body: String, macros: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var i = 0
        while (i < body.length) {
            while (i < body.length && (body[i].isWhitespace() || body[i] == ',')) i++
            val from = i
            while (i < body.length && body[i] != '=' && body[i] != ',') i++
            if (i >= body.length || body[i] != '=') continue
            val name = body.substring(from, i).trim().lowercase()
            i++
            val value = StringBuilder()
            while (true) {
                while (i < body.length && body[i].isWhitespace()) i++
                if (i >= body.length) break
                when (body[i]) {
                    '{' -> {
                        var depth = 0; val start = i
                        while (i < body.length) { if (body[i] == '\\') i++ else if (body[i] == '{') depth++ else if (body[i] == '}') { depth--; if (depth == 0) break }; i++ }
                        value.append(body.substring(start + 1, minOf(i, body.length))); i++
                    }
                    '"' -> {
                        var depth = 0; val start = ++i
                        while (i < body.length && !(body[i] == '"' && depth == 0)) { if (body[i] == '\\') i++ else if (body[i] == '{') depth++ else if (body[i] == '}') depth--; i++ }
                        value.append(body.substring(start, minOf(i, body.length))); i++
                    }
                    else -> {
                        val start = i
                        while (i < body.length && body[i] != ',' && body[i] != '#' && !body[i].isWhitespace()) i++
                        val word = body.substring(start, i)
                        value.append(macros[word.lowercase()] ?: word)
                    }
                }
                while (i < body.length && body[i].isWhitespace()) i++
                if (i < body.length && body[i] == '#') i++ else break
            }
            if (name.isNotEmpty()) out[name] = value.toString()
        }
        return out
    }

    private val accents = mapOf('"' to '\u0308', '\'' to '\u0301', '`' to '\u0300', '^' to '\u0302', '~' to '\u0303', 'c' to '\u0327', 'v' to '\u030C', '=' to '\u0304', '.' to '\u0307', 'u' to '\u0306', 'H' to '\u030B', 'k' to '\u0328', 'r' to '\u030A')
    private val letters = mapOf("ss" to "ß", "o" to "ø", "O" to "Ø", "ae" to "æ", "AE" to "Æ", "oe" to "œ", "OE" to "Œ", "aa" to "å", "AA" to "Å", "l" to "ł", "L" to "Ł", "i" to "ı", "j" to "ȷ")

    /** LaTeX as it appears in .bib values turned into plain text: accents, special letters, braces, dashes. */
    fun plain(value: String): String {
        var s = value.replace(Regex("\\s+"), " ")
        // {\"u}  \"{u}  \"u  \c{c}  \v s
        s = Regex("""\{?\\(["'`^~=.]|[cvuHkr](?=[\s{]))\s*\{?\\?([A-Za-zıȷ])\}?\}?""").replace(s) { m ->
            java.text.Normalizer.normalize(m.groupValues[2] + accents[m.groupValues[1][0]], java.text.Normalizer.Form.NFC)
        }
        s = Regex("""\{?\\(ss|ae|AE|oe|OE|aa|AA|o|O|l|L|i|j)\b\s?\}?""").replace(s) { letters[it.groupValues[1]] ?: it.value }
        s = s.replace("---", "—").replace("--", "–").replace("~", " ").replace("\\&", "&").replace("\\%", "%").replace("\\_", "_").replace("\\$", "$").replace("\\#", "#")
        s = Regex("""\\(?:emph|textit|textbf|textsc|mbox|text|url)\s*\{([^{}]*)\}""").replace(s) { it.groupValues[1] }
        return s.replace("{", "").replace("}", "").replace(Regex("\\s+"), " ").trim()
    }

    /** "Last, First and First von Last and {A Body}" — BibTeX's own name rules. */
    fun names(value: String): Pair<List<Person>, Boolean> {
        val out = ArrayList<Person>()
        var cut = false
        // split on " and " outside braces
        val parts = ArrayList<String>()
        var depth = 0; var from = 0; var i = 0
        val v = value.replace(Regex("\\s+"), " ")
        while (i < v.length) {
            if (v[i] == '{') depth++ else if (v[i] == '}') depth--
            else if (depth == 0 && v.startsWith(" and ", i)) { parts += v.substring(from, i); from = i + 5; i += 4 }
            i++
        }
        parts += v.substring(from)
        for (raw in parts.map { it.trim() }.filter { it.isNotEmpty() }) {
            if (raw == "others") { cut = true; continue }
            if (raw.startsWith("{") && raw.endsWith("}") && raw.count { it == '{' } == 1) { out += Person(plain(raw), literal = true); continue }
            val p = plain(raw)
            val commas = p.split(',').map { it.trim() }
            out += when {
                commas.size >= 3 -> Person(commas[0], commas[2])          // Last, Jr, First
                commas.size == 2 -> Person(commas[0], commas[1])
                else -> Names.natural(p)
            }
        }
        return out to cut
    }

    private fun work(type: String, key: String, f: Map<String, String>): Work {
        fun v(vararg names: String): String = names.firstNotNullOfOrNull { f[it]?.takeIf { x -> x.isNotBlank() } }?.let(::plain) ?: ""
        val (authors, cut) = f["author"]?.let(::names) ?: (emptyList<Person>() to false)
        val editors = f["editor"]?.let(::names)?.first ?: emptyList()
        val y = Regex("""(1[5-9]\d\d|20\d\d)([a-z])?""").find(v("year", "date"))
        return Work(
            key = key,
            type = when (type) {
                "article" -> "article"
                "book", "booklet", "collection", "mvbook" -> "book"
                "incollection", "inbook", "inproceedings", "conference" -> "chapter"
                "phdthesis", "mastersthesis", "thesis" -> "thesis"
                "techreport", "report" -> "report"
                "online", "misc" -> if (f.containsKey("url") && !f.containsKey("publisher")) "web" else ""
                else -> ""
            },
            authors = authors, etAl = cut, editors = editors,
            year = y?.groupValues?.get(1)?.toInt(), yearSuffix = y?.groupValues?.get(2) ?: "",
            title = v("title") + (v("subtitle").let { if (it.isEmpty()) "" else ": $it" }),
            container = v("journal", "journaltitle", "booktitle"),
            volume = v("volume"), issue = v("number", "issue"), pages = v("pages").replace(Regex("""\s*[-–—]+\s*"""), "–"),
            doi = normalDoi(v("doi")), url = f["url"]?.trim() ?: "", publisher = v("publisher", "school", "institution", "organization"),
            place = v("address", "location"), edition = v("edition"),
        )
    }
}

/** CSL-JSON: what Zotero's "CSL JSON" export and most reference managers write. An array of items, or {"items": […]}. */
object CslJson {
    fun parse(text: String): List<Work> {
        val root = Json.parse(text)
        val items = if (root is List<*>) root else Json.list(Json.obj(root)?.get("items"))
        return items.mapNotNull { Json.obj(it) }.map(::work)
    }

    fun people(v: Any?): List<Person> = Json.list(v).mapNotNull { Json.obj(it) }.mapNotNull { p ->
        val literal = Json.text(p["literal"]).ifEmpty { Json.text(p["name"]) }
        val family = listOf(Json.text(p["non-dropping-particle"]), Json.text(p["family"])).filter { it.isNotEmpty() }.joinToString(" ")
        val given = listOf(Json.text(p["given"]), Json.text(p["dropping-particle"])).filter { it.isNotEmpty() }.joinToString(" ")
        when {
            family.isNotEmpty() -> Person(family, given)
            literal.isNotEmpty() -> Person(literal, literal = true)
            else -> null
        }
    }

    /** The year of a CSL date: {"date-parts": [[2019, 3, 4]]}, or {"raw": "2019-03"}, or {"literal": "2019a"}. */
    fun year(v: Any?): Pair<Int?, String> {
        val d = Json.obj(v) ?: return null to ""
        val first = Json.list(Json.list(d["date-parts"]).firstOrNull()).firstOrNull()
        val text = Json.text(first).ifEmpty { Json.text(d["raw"]) }.ifEmpty { Json.text(d["literal"]) }
        val m = Regex("""(1[5-9]\d\d|20\d\d)([a-z])?""").find(text) ?: return null to ""
        return m.groupValues[1].toInt() to m.groupValues[2]
    }

    fun type(csl: String): String = when (csl) {
        "article-journal", "article-magazine", "article-newspaper", "article", "journal-article" -> "article"
        "book", "monograph", "edited-book", "reference-book" -> "book"
        "chapter", "paper-conference", "entry-encyclopedia", "entry-dictionary", "book-chapter", "proceedings-article" -> "chapter"
        "thesis", "dissertation" -> "thesis"
        "report" -> "report"
        "webpage", "post-weblog", "post" -> "web"
        else -> ""
    }

    private fun work(o: Map<*, *>): Work {
        val (year, suffix) = year(o["issued"])
        // Better BibTeX for Zotero writes the key people cite by as "citation-key"; plain Zotero gives only an id
        val key = Json.text(o["citation-key"]).ifEmpty { Json.text(o["citation-label"]) }.ifEmpty { Json.text(o["id"]) }
        return Work(
            key = key, type = type(Json.text(o["type"])),
            authors = people(o["author"]), editors = people(o["editor"]), year = year, yearSuffix = suffix,
            title = Json.text(o["title"]), container = Json.text(o["container-title"]),
            volume = Json.text(o["volume"]), issue = Json.text(o["issue"]), pages = Json.text(o["page"]).replace(Regex("""\s*[-–—]+\s*"""), "–"),
            doi = normalDoi(Json.text(o["DOI"])), url = Json.text(o["URL"]), publisher = Json.text(o["publisher"]),
            place = Json.text(o["publisher-place"]), edition = Json.text(o["edition"]),
        )
    }
}

/** RIS: the tagged lines ("TY  - JOUR") that databases and reference managers export. */
object Ris {
    fun parse(text: String): List<Work> {
        val out = ArrayList<Work>()
        var f = LinkedHashMap<String, MutableList<String>>()
        val line = Regex("""^([A-Z][A-Z0-9])\s\s?-\s?(.*)$""")
        for (raw in text.lines()) {
            val m = line.find(raw.trimEnd().removePrefix("\uFEFF")) ?: continue
            val tag = m.groupValues[1]; val value = m.groupValues[2].trim()
            if (tag == "ER") { if (f.isNotEmpty()) out += work(f); f = LinkedHashMap(); continue }
            f.getOrPut(tag) { ArrayList() } += value
        }
        if (f.isNotEmpty()) out += work(f)
        return out
    }

    private fun work(f: Map<String, List<String>>): Work {
        fun v(vararg tags: String): String = tags.firstNotNullOfOrNull { f[it]?.firstOrNull { x -> x.isNotBlank() } } ?: ""
        fun people(vararg tags: String): List<Person> = tags.flatMap { f[it] ?: emptyList() }.filter { it.isNotBlank() }.map { n ->
            val at = n.indexOf(',')
            if (at > 0) Person(n.substring(0, at).trim(), n.substring(at + 1).trim().trimEnd(',')) else Names.natural(n)
        }
        val y = Regex("""(1[5-9]\d\d|20\d\d)([a-z])?""").find(v("PY", "Y1", "DA"))
        val ty = v("TY")
        val start = v("SP"); val end = v("EP")
        return Work(
            key = v("ID"),
            type = when (ty) { "JOUR", "MGZN", "NEWS", "EJOUR" -> "article"; "BOOK", "EBOOK", "EDBOOK" -> "book"; "CHAP", "CONF", "CPAPER", "ECHAP" -> "chapter"; "THES" -> "thesis"; "RPRT" -> "report"; "ELEC", "WEB", "BLOG" -> "web"; else -> "" },
            authors = people("AU", "A1"), editors = people("A2", "ED"),
            year = y?.groupValues?.get(1)?.toInt(), yearSuffix = y?.groupValues?.get(2) ?: "",
            title = v("TI", "T1"), container = v("JO", "JF", "T2", "BT", "JA"),
            volume = v("VL"), issue = v("IS"),
            pages = if (start.isNotEmpty() && end.isNotEmpty()) "$start–$end" else start.replace(Regex("""\s*[-–—]+\s*"""), "–"),
            doi = normalDoi(v("DO")), url = v("UR"), publisher = v("PB"), place = v("CY"), edition = v("ET"),
        )
    }
}

package com.eumeter.eureferences

/**
 * The person's works, wherever they are kept: a file they exported (BibTeX, CSL-JSON as Zotero writes it, RIS)
 * held in memory ([ListLibrary]), or their own Zotero read live ([ZoteroLibrary]). Both answer the same four
 * questions (docs/EUREFERENCES.md).
 */
interface ReferenceLibrary {
    fun works(): List<Work>
    fun byKey(key: String): Work?
    fun byDoi(doi: String): Work?
    /** Works where every word of [query] is found in a name, the year, the title or the key. */
    fun search(query: String): List<Work>
    /**
     * The CSL item [work] was read from, whole: a [Work] holds what matching and writing need, and a live citation
     * (LiveCitations.kt) must carry the rest too (abstract, dates to the day, container-title-short…). Null when the
     * library was not CSL.
     */
    fun source(work: Work): Map<String, Any?>? = null
    /**
     * The published version of [work], when [work] is a preprint and the library knows what it became: a document that
     * cites the preprint is told of it (Preprints.kt). Null for every other work, and where the person cites the
     * preprint on purpose.
     */
    fun published(work: Work): Published? = null
    /** The work an address in a document names, by the item's address alone ([ZoteroAddress.names]); one that was made one with another here is that other. */
    fun at(address: String): Work? = null
    /** Whether [address] is of a work that was made one with another here, which stands for it now ([at]). */
    fun stoodFor(address: String): Boolean = false
    /** The addresses a citation of [work] carries: its own first, then those of the works made one with it. */
    fun addresses(work: Work): List<String> = ZoteroAddress.all(work, source(work))
    /** Whether [csl] is [work] as a file of the person's once said it, before it was put right: another coat of the same work. A library that does not remember says no. */
    fun wore(work: Work, csl: Map<String, Any?>): Boolean = false
}

/** A library held as a list: the "homebrew" library, and what every importer gives back. */
class ListLibrary(
    works: List<Work>, private val sources: Map<Work, Map<String, Any?>> = emptyMap(),
    /** Preprints with their published versions, as the person has them ([Shelf.versions]). */
    published: Map<Work, Published> = emptyMap(),
    /** [published] is all there is to know (a library of our own). Otherwise, a plain file: what its works themselves state is found by rule, once. */
    private val known: Boolean = false,
    /** Ids of works that were made one with another here, and the id of that other ([Arrangement.same]). */
    private val merged: Map<String, String> = emptyMap(),
    /** Whether the work of this id was once said as this entry by a file ([Shelf]). */
    private val coats: ((String, Map<String, Any?>) -> Boolean)? = null,
) : ReferenceLibrary {
    private val given = published
    private val stated: Map<Work, Published> by lazy(LazyThreadSafetyMode.NONE) {
        if (known) emptyMap() else Preprints.pairsOf(all) { sources[it] }.associate { (pre, pub) -> pre to Published(pub, Preprints.reason(pre, pub, sources[pre])) }
    }
    override fun published(work: Work): Published? = given[work] ?: stated[work]
    /** The same library with [more] works beside its own. */
    fun with(more: List<Pair<Work, Map<String, Any?>>>) = ListLibrary(all + more.map { it.first }, sources + more, given, known, merged, coats)
    override fun wore(work: Work, csl: Map<String, Any?>): Boolean = coats != null && Json.text(sources[work]?.get("id")).let { it.isNotEmpty() && coats.invoke(it, csl) }
    private val all = works.toList()
    private val keys = all.filter { it.key.isNotEmpty() }.associateBy { it.key.lowercase() }
    private val dois = all.filter { it.doi.isNotEmpty() }.associateBy { normalDoi(it.doi) }
    private val haystack = all.map { w -> " " + Names.fold((w.authors + w.editors).joinToString(" ") { it.family } + " " + (w.year ?: "") + w.yearSuffix + " " + w.title + " " + w.key) + " " }

    override fun works(): List<Work> = all
    override fun source(work: Work): Map<String, Any?>? = sources[work]
    private val stands: Map<String, List<String>> by lazy(LazyThreadSafetyMode.NONE) { val m = HashMap<String, ArrayList<String>>(); for (k in merged.keys) { var into = merged[k]; var n = 0; while (into != null && into in merged && n++ < 60) into = merged[into]; if (into != null) ZoteroAddress.all(Work(), mapOf("id" to k)).firstOrNull(ZoteroAddress::names)?.let { m.getOrPut(into) { ArrayList(1) } += it } }; m }
    private val addressed: Map<String, Work> by lazy(LazyThreadSafetyMode.NONE) { val m = HashMap<String, Work>(); for (w in all) for (a in addresses(w)) if (ZoteroAddress.names(a)) m[a] = w; m }
    override fun at(address: String): Work? = addressed[address]
    private val goneOnes: Set<String> by lazy(LazyThreadSafetyMode.NONE) { stands.values.flatMapTo(HashSet()) { it } }
    override fun stoodFor(address: String): Boolean = address in goneOnes
    override fun addresses(work: Work): List<String> { val s = sources[work]; val own = ZoteroAddress.all(work, s); val more = stands[Json.text(s?.get("id"))]; val zotero = Json.text(s?.get("id")).let { i -> ZoteroAddress.lasting(i)?.let { ZoteroAddress.all(Work(), mapOf("id" to i))[0] } }
        return (own.take(1) + listOfNotNull(zotero) + more.orEmpty() + own.drop(1)).distinct() }
    override fun byKey(key: String): Work? = keys[key.trim().lowercase()]
    override fun byDoi(doi: String): Work? = dois[normalDoi(doi)]
    override fun search(query: String): List<Work> {
        val words = Names.fold(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return all.indices.filter { i -> words.all { haystack[i].contains(" $it") } }.map { all[it] }
    }

    companion object {
        /** A library file's text, named [name], by what it holds: .bib, .json (CSL-JSON), .ris; an unknown ending is tried by its content. */
        fun of(name: String, text: String): ListLibrary {
            val start = text.trimStart().removePrefix("\uFEFF").trimStart()
            val lower = name.lowercase()
            val csl = lower.endsWith(".json") || (!lower.endsWith(".bib") && !lower.endsWith(".bibtex") && !lower.endsWith(".ris") && (start.startsWith("[") || start.startsWith("{")))
            return if (csl) ofCsl(CslJson.items(text)) else ListLibrary(read(name, text))
        }

        /** A library of CSL items, each kept whole beside the work read from it. */
        fun ofCsl(items: List<*>, keep: (Work) -> Boolean = { true }): ListLibrary {
            val pairs = CslJson.sourced(items).filter { keep(it.first) }
            // a file of ours says which preprints are one work with their article, and which the person cites on purpose
            val byId = pairs.associate { Json.text(it.second["id"]) to it.first }
            val a = Carried.arrangement(items.mapNotNull { Json.obj(it) }.map { LiveField.strings(it) })
            val linked = a.versions.mapNotNull { (k, v) -> val pre = byId[k] ?: return@mapNotNull null; val pub = byId[v.of] ?: return@mapNotNull null; Triple(pre, pub, v) }
            val published = linked.filter { !it.third.citePreprint }.associate { (pre, pub, _) -> pre to Published(pub, Preprints.reason(pre, pub, pairs.firstOrNull { it.first === pre }?.second)) }
            // what the file settled is not guessed at again: a pair it keeps as two, or cites as the preprint, stays so
            return ListLibrary(pairs.map { it.first }, pairs.toMap(), published, known = a.versions.isNotEmpty() || a.apart.isNotEmpty(), merged = a.same)
        }

        /** The text of a library file named [name]: BibTeX for .bib and .bibtex, CSL-JSON for everything else. */
        fun write(name: String, works: List<Work>): String {
            val lower = name.lowercase()
            return if (lower.endsWith(".bib") || lower.endsWith(".bibtex")) BibTex.write(works) else CslJson.write(works)
        }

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
    fun parse(text: String): List<Work> = inherited(entries(text)).map { (type, key, f) -> work(type, key, f) }

    /** An entry that points at another (`crossref`, BibLaTeX's `xdata`) has what that one says and it does not: the proceedings' year, publisher and editors; their title is the book the paper is in. */
    private fun inherited(all: List<Triple<String, String, Map<String, String>>>): List<Triple<String, String, Map<String, String>>> {
        if (all.none { "crossref" in it.third || "xdata" in it.third }) return all
        val by = all.associateBy { it.second.lowercase() }
        return all.filter { it.first != "xdata" }.map { inherited(it, by) }
    }
    private fun inherited(e: Triple<String, String, Map<String, String>>, by: Map<String, Triple<String, String, Map<String, String>>>): Triple<String, String, Map<String, String>> {
        val out = LinkedHashMap(e.third)
        for (from in listOf("xdata", "crossref")) for (k in e.third[from].orEmpty().split(',')) { val p = by[k.trim().lowercase()]?.takeIf { it.second != e.second } ?: continue
            for ((n, v) in p.third) { if (from == "xdata") { if (n != "crossref" && n != "xdata" && n !in out) out[n] = v; continue }
                when (n) { "title" -> if (e.first in HELD) { if ("booktitle" !in out && "maintitle" !in out) out["booktitle"] = v }; "subtitle", "shorttitle", "author", "doi", "url", "abstract", "keywords", "file", "crossref", "xdata", "annotation", "annote", "note", "groups", "pages", "ids" -> {}; else -> if (n !in out && !(n == "year" && "date" in out) && !(n == "date" && "year" in out)) out[n] = v } } }
        return Triple(e.first, e.second, out)
    }
    private val HELD = setOf("inproceedings", "conference", "incollection", "inbook", "inreference", "suppbook", "bookinbook")

    /** The same with every field a .bib entry has, its keywords as tags, its files, its annotation as a note, and JabRef's groups as folders. */
    fun gathered(text: String, beside: String = ""): Gathered = gathered(sequenceOf(1 to text), beside)

    /** The same of a file read in pieces, each with the line it begins at and beginning with an entry ([LibraryStream]): what is held of a piece that was read is its works. */
    fun gathered(pieces: Sequence<Pair<Int, String>>, beside: String = "", room: (Int) -> Unit = {}): Gathered {
        val groups = LinkedHashSet<String>(); val bad = ArrayList<Int>(); val macros = HashMap<String, String>()
        // an entry that points at another waits until all are read; what may be pointed at is kept as it stood
        val works = ArrayList<Gathered.One?>(); val waiting = ArrayList<Pair<Int, Triple<String, String, Map<String, String>>>>(); val parents = ArrayList<Triple<String, String, Map<String, String>>>()
        for ((from, text) in pieces) { val wrong = ArrayList<Int>()
            for (e in entries(text, wrong, macros)) {
                if (e.first in HOLDERS) parents += e
                if (e.first == "xdata") continue
                if ("crossref" in e.third || "xdata" in e.third) { waiting += works.size to e; works += null } else works += one(e, groups, beside)
                if (works.size % 1000 == 0) room(works.size)
            }
            wrong.mapTo(bad) { it + from - 1 } }
        if (waiting.isNotEmpty()) { val by = (waiting.map { it.second } + parents).associateBy { it.second.lowercase() }; for ((at, e) in waiting) works[at] = one(inherited(e, by), groups, beside) }
        return Gathered(works.filterNotNull(), groups.map { Gathered.Holder("path/$it", it) }, left = unread(bad), unread = bad.size)
    }
    /** What an entry can be the part of. */
    private val HOLDERS = setOf("proceedings", "mvproceedings", "book", "mvbook", "collection", "mvcollection", "reference", "mvreference", "periodical", "xdata", "booklet", "manual", "misc")
    /** Whether [line] begins an entry. */
    fun begins(line: String): Boolean = line.trimStart().startsWith("@") && START.containsMatchIn(line)

    /** One entry as a work, with everything it has. */
    private fun one(e: Triple<String, String, Map<String, String>>, groups: MutableSet<String>, beside: String): Gathered.One { val (type, key, f) = e
            val w = work(type, key, f); val o = LinkedHashMap(CslJson.item(w)); if (key.isEmpty()) o.remove("id")
            fun v(l: List<String>) = l.firstNotNullOfOrNull { f[it]?.takeIf { x -> x.isNotBlank() } }?.let(::plain) ?: ""
            o["type"] = BibFields.TYPES[type] ?: if (w.type == "web") "webpage" else "document"
            if (type == "misc" && f.containsKey("eprint") && o["type"] == "document") o["type"] = "article"
            for ((ours, theirs) in BibFields.PLAIN) if (ours !in o) v(theirs).let { if (it.isNotEmpty()) o[ours] = it }
            for ((ours, theirs) in BibFields.PEOPLE) if (ours !in o) f[theirs]?.let { names(it).first }?.takeIf { it.isNotEmpty() }?.let { l -> o[ours] = l.map { p -> if (p.literal) mapOf("literal" to p.family) else if (p.given.isBlank()) mapOf("family" to p.family) else mapOf("family" to p.family, "given" to p.given) } }
            for ((ours, theirs) in BibFields.PEOPLE) f[theirs]?.let { v -> val after = lineages(v); if (after.any { it.isNotEmpty() }) Json.list(o[ours]).mapNotNull { Json.obj(it) }.let { l -> if (l.size == after.size) o[ours] = l.mapIndexed { i, p -> if (after[i].isEmpty()) p else LiveField.strings(p) + ("suffix" to after[i]) } } }
            // a year that is words ("in press") is kept as they stand
            if ("issued" !in o) v(listOf("year", "date")).let { y -> if (y.isNotEmpty()) CslDate.of(y)?.let { o["issued"] = it } }
            // BibTeX's month and day, each a field
            v(listOf("day")).toIntOrNull()?.takeIf { it in 1..31 }?.let { d -> CslDate.parts(o["issued"]).singleOrNull()?.takeIf { it.size == 2 }?.let { p -> o["issued"] = mapOf("date-parts" to listOf(p + d)) } }
            // arXiv's own BibTeX says where a preprint was published in a field of its own: kept as a line of the note, where pairing reads it
            v(listOf("journal-ref", "journalref", "journal_ref")).let { j -> if (j.isNotEmpty()) o["note"] = listOf(Json.text(o["note"]), "Journal reference: $j").filter { it.isNotEmpty() }.joinToString("\n") }
            CslDate.of(v(listOf("date")))?.takeIf { "date-parts" in it }?.let { o["issued"] = it }
            for ((ours, theirs) in BibFields.DATES) CslDate.of(v(listOf(theirs)))?.let { o[ours] = it }
            // an article's number is its issue; a report's, a patent's its own; a book's is its place in the series
            if (o["type"] !in setOf("article-journal", "article-magazine", "article-newspaper", "review", "periodical")) v(listOf("number")).let { n -> if (n.isNotEmpty()) { o.remove("issue"); o[if (o["type"] in setOf("book", "chapter", "paper-conference")) "collection-number" else "number"] = n } }
            v(listOf("type")).ifEmpty { when (type) { "phdthesis" -> "PhD thesis"; "mastersthesis" -> "Master's thesis"; else -> "" } }.let { if (it.isNotEmpty()) o["genre"] = it }
            v(listOf("maintitle")).let { if (it.isNotEmpty() && "container-title" !in o) o["container-title"] = it }
            v(listOf("howpublished")).let { h -> if (h.isNotEmpty()) { if (Regex("^https?://\\S+$").matches(h)) { if ("URL" !in o) o["URL"] = h } else if ("container-title" !in o) o["container-title"] = h } }
            v(listOf("eprint")).let { if (it.isNotEmpty() && "number" !in o) { o["number"] = it; v(listOf("eprinttype", "archiveprefix")).let { a -> if (a.isNotEmpty() && "publisher" !in o) o["publisher"] = a } } }
            val tags = v(listOf("keywords", "keyword")).split(if (';' in (f["keywords"] ?: "")) ';' else ',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().map { Tag(it) }
            // an abstract and a note keep their paragraphs (an empty line, as TeX has it); several notes stand apart by a line of three stars
            (f["abstract"] ?: "").let { a -> if (Regex("\\n[ \\t]*\\r?\\n").containsMatchIn(a)) o["abstract"] = paragraphs(a).joinToString("\n\n") }
            val notes = ArrayList<Note>().also { l -> var one = ArrayList<String>()
                fun end() { val t = one.joinToString("\n\n"); one = ArrayList(); if (t.isNotEmpty()) l += Note("", t, from = "bib/" + Platform.sha256(t).take(6).joinToString("") { b -> ((b.toInt() and 0xff) + 0x100).toString(16).substring(1) }) }
                for (p in paragraphs(listOf("annotation", "annote", "review").firstNotNullOfOrNull { f[it]?.takeIf { x -> x.isNotBlank() } } ?: "")) if (p == STARS) end() else one += p
                end() }
            val own = v(listOf("groups")).split(',').map { it.trim() }.filter { it.isNotEmpty() }; groups += own
            return Gathered.One(o, key, own.map { "path/$it" }, tags, notes, f["file"]?.let { BibFields.files(it.replace("{", "").replace("}", ""), beside) } ?: emptyList())
    }

    /** What stands between two notes of one work in its annotation. */
    internal const val STARS = "* * *"
    private fun paragraphs(value: String): List<String> = value.split(Regex("\\n[ \\t]*\\r?\\n\\s*")).map(::plain).filter { it.isNotEmpty() }

    /** The entries of a .bib that could not be read, as a sentence for the person: how many, and at which lines they begin. */
    internal fun unread(bad: List<Int>): List<String> = when {
        bad.isEmpty() -> emptyList()
        bad.size == 1 -> listOf("1 entry could not be read: the one that begins at line ${bad[0]} is never closed (a } is missing). The entries after it were read.")
        else -> listOf("${bad.size} entries could not be read: those that begin at lines ${bad.take(12).joinToString(", ")}${if (bad.size > 12) " and ${bad.size - 12} more" else ""} are never closed (a } is missing in each).")
    }
    /** How many entries of [text] could not be read, by the line each begins at. */
    fun unreadLines(text: String): List<Int> = ArrayList<Int>().also { entries(text, it) }

    // (the option and not "(?m)" in the pattern: JavaScript, which the add-ons run these rules in, refuses that)
    private val START = Regex("""^[ \t]*@[A-Za-z]+\s*[{(]""", RegexOption.MULTILINE)
    /**
     * [bad] gets the line each entry begins at that could not be read: one whose brace never closes, or closes only by
     * swallowing the entries after it (a } missing inside it). Reading goes on at the next line that begins an entry, so one
     * broken entry costs that entry and not the rest of the file.
     */
    private fun entries(text: String, bad: MutableList<Int>? = null, macros: HashMap<String, String> = HashMap()): List<Triple<String, String, Map<String, String>>> {
        val out = ArrayList<Triple<String, String, Map<String, String>>>()
        fun lineOf(at: Int): Int { var n = 1; for (k in 0 until at) if (text[k] == '\n') n++; return n }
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
            // never closed, or closed by the brace of a later entry: the next line that begins an entry is where reading goes on
            val inner = START.find(text, j + 1)?.range?.first?.takeIf { close < 0 || it < close }
            if (close < 0 || (inner != null && type != "comment")) {
                bad?.add(lineOf(i)); if (inner == null) break
                i = text.indexOf('@', inner); continue
            }
            val body = text.substring(j + 1, close)
            i = close + 1
            when (type) {
                "comment", "preamble" -> {}
                "string" -> fields(body, macros).forEach { (k, v) -> macros[k] = v }
                else -> {
                    val comma = body.indexOf(',')
                    val key = (if (comma < 0) body else body.substring(0, comma)).trim()
                    val f = if (comma < 0) emptyMap() else fields(body.substring(comma + 1), macros)
                    out += Triple(type, key, f)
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

    private val GREEK = ("alpha α beta β gamma γ delta δ epsilon ε varepsilon ε zeta ζ eta η theta θ iota ι kappa κ lambda λ mu μ nu ν xi ξ pi π rho ρ sigma σ tau τ upsilon υ phi φ varphi φ chi χ psi ψ omega ω Gamma Γ Delta Δ Theta Θ Lambda Λ Xi Ξ Pi Π Sigma Σ Phi Φ Psi Ψ Omega Ω " +
        "times × pm ± mp ∓ cdot · circ ° degree ° leq ≤ le ≤ geq ≥ ge ≥ neq ≠ approx ≈ sim ~ infty ∞ rightarrow → to → leftarrow ← partial ∂ sum ∑ int ∫ ldots … dots … textellipsis … textendash – textemdash — textquoteleft ‘ textquoteright ’ textquotedblleft “ textquotedblright ” textdegree ° textmu µ texttimes × textperiodcentered · slash / copyright © textregistered ® texttrademark ™ S § P ¶ pounds £ euro €").split(' ').chunked(2).associate { it[0] to it[1] }
    private val WORD = Regex("""\\([A-Za-z]+)(?:\{\}|\\ |\s|(?=[^A-Za-z]|$))""")
    /** What is set between $ signs, Greek letters, signs with names of their own, quotes, and the old commands for a letter's style ("{\\it Homo}"). A raised or lowered figure is written as CSL has it. */
    private fun maths(value: String): String {
        var s = value.replace("\\$", "\uE010").replace(Regex("""\\text(sub|super)script\s*\{([^{}]*)\}""")) { m -> val t = if (m.groupValues[1] == "sub") "sub" else "sup"; "<$t>${m.groupValues[2]}</$t>" }
        s = Regex("""\$\$?([^$]*)\$\$?""").replace(s) { m -> var x = m.groupValues[1].replace(Regex("""\\(?:mathrm|mathit|mathbf|text|rm|it)\s*\{([^{}]*)\}""")) { it.groupValues[1] }.replace(Regex("""\^\s*(?:\{\s*\\(?:circ|degree)\s*\}|\\(?:circ|degree)\b)"""), "°")
            x = x.replace(Regex("""_\s*(?:\{([^{}]*)\}|(\\[A-Za-z]+|[^\s{}\\]))""")) { "<sub>" + it.groupValues[1] + it.groupValues[2] + "</sub>" }.replace(Regex("""\^\s*(?:\{([^{}]*)\}|(\\[A-Za-z]+|[^\s{}\\]))""")) { "<sup>" + it.groupValues[1] + it.groupValues[2] + "</sup>" }
            signs(x) }
        s = signs(s).replace(Regex("""\\(?:it|bf|em|sc|rm|tt|sl|sf|itshape|bfseries|scshape|upshape)\b\s*"""), "").replace(Regex("""\\text(?:tt|sf|rm|sl|up|md)\s*\{([^{}]*)\}""")) { it.groupValues[1] }
        return s.replace("``", "“").replace("''", "”").replace("\uE010", "\\$")
    }
    private fun signs(s: String): String = if ('\\' !in s) s else WORD.replace(s) { m -> GREEK[m.groupValues[1]]?.let { it + if (m.value.endsWith("\\ ")) " " else "" } ?: m.value }

    /** LaTeX as it appears in .bib values turned into plain text: accents, special letters, braces, dashes. */
    fun plain(value: String): String {
        var s = value.replace(Regex("\\s+"), " ")
        if ('\\' in s || '$' in s || '`' in s || "''" in s) s = maths(s)
        // {\"u}  \"{u}  \"u  \c{c}  \v s
        s = Regex("""\{?\\(["'`^~=.]|[cvuHkr](?=[\s{]))\s*\{?\\?([A-Za-zıȷ])\}?\}?""").replace(s) { m ->
            Platform.nfc(m.groupValues[2] + accents[m.groupValues[1][0]])
        }
        s = Regex("""\{?\\(ss|ae|AE|oe|OE|aa|AA|o|O|l|L|i|j)\b\s?\}?""").replace(s) { letters[it.groupValues[1]] ?: it.value }
        s = s.replace("---", "—").replace("--", "–").replace("~", " ").replace("\\&", "&").replace("\\%", "%").replace("\\_", "_").replace("\\$", "$").replace("\\#", "#")
        s = Regex("""\\(?:emph|textit|textbf|textsc|mbox|text|url)\s*\{([^{}]*)\}""").replace(s) { it.groupValues[1] }
        return s.replace("{", "").replace("}", "").replace(Regex("\\s+"), " ").trim()
    }

    /** The names of [value], split on " and " outside braces. */
    private fun split(value: String): List<String> { val parts = ArrayList<String>(); var depth = 0; var from = 0; var i = 0; val v = value.replace(Regex("\\s+"), " ")
        while (i < v.length) {
            if (v[i] == '{') depth++ else if (v[i] == '}') depth--
            else if (depth == 0 && v.startsWith(" and ", i)) { parts += v.substring(from, i); from = i + 5; i += 4 }
            i++
        }
        parts += v.substring(from); return parts.map { it.trim() }.filter { it.isNotEmpty() } }
    /** BibLaTeX's names in parts: "given=Jane, family=Okafor, prefix=van". */
    private fun parts(raw: String): Map<String, String>? = if (!Regex("""\bfamily\s*=""").containsMatchIn(raw)) null else raw.split(Regex(""",\s*(?=[a-z-]+\s*=)""")).mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to plain(it[1]) } }.toMap()
    private fun extended(raw: String): Person? = parts(raw)?.let { m -> Person(listOf(m["prefix"].orEmpty(), m["family"].orEmpty()).filter { it.isNotEmpty() }.joinToString(" "), m["given"] ?: m["given-i"] ?: "") }
    /** The "Jr." of each name of [value], where it has one: a [Person] has no place for it. */
    private fun lineages(value: String): List<String> = split(value).filter { it != "others" }.map { raw -> parts(raw)?.let { return@map it["suffix"].orEmpty() }; if (raw.startsWith("{") && raw.endsWith("}") && raw.count { it == '{' } == 1) return@map ""
        val c = plain(raw).split(',').map { it.trim() }; if (c.size >= 3) (if (Names.isLineage(c[2]) && !Names.isLineage(c[1])) c[2] else c[1]) else if (c.size == 1) Names.lineage(c[0]).let { if (' ' in it.first) it.second else "" } else "" }

    /** "Last, First and First von Last and {A Body}" — BibTeX's own name rules. */
    fun names(value: String): Pair<List<Person>, Boolean> {
        val out = ArrayList<Person>()
        var cut = false
        val parts = split(value)
        for (raw in parts) {
            if (raw == "others") { cut = true; continue }
            if (raw.startsWith("{") && raw.endsWith("}") && raw.count { it == '{' } == 1) { out += Person(plain(raw), literal = true); continue }
            val inParts = extended(raw); if (inParts != null) { out += inParts; continue }
            val p = plain(raw)
            // a comma inside braces belongs to the name: "{Northern Rivers, Ltd}, A."
            val held = Regex("""^\{([^{}]*)\}\s*,\s*(.*)$""").find(raw)
            if (held != null) { out += Person(plain(held.groupValues[1]), plain(held.groupValues[2])); continue }
            val commas = p.split(',').map { it.trim() }
            out += when {
                // "King, Jr., Martin L.", as BibTeX has it, and "King, Martin L., Jr.", as people write it
                commas.size >= 3 -> if (Names.isLineage(commas[2]) && !Names.isLineage(commas[1])) Person(commas[0], commas[1]) else Person(commas[0], commas[2])
                commas.size == 2 -> Person(commas[0], commas[1])
                else -> Names.natural(Names.lineage(p).let { if (' ' in it.first) it.first else p })
            }
        }
        return out to cut
    }

    /**
     * The works as a .bib file that [parse] reads back to the same works. Letters are written as they are (UTF-8),
     * not as LaTeX accents. A work without a key gets one from its first author and year ("okafor2019"), and a
     * work whose type nobody gave is written as @misc. The one thing that does not survive the trip is a "~" in a
     * title, which BibTeX reads as a space.
     */
    fun write(works: List<Work>): String {
        val sb = StringBuilder()
        val used = HashSet<String>()
        for (w in works) {
            val type = when (w.type) { "article" -> "article"; "book" -> "book"; "chapter" -> "incollection"; "thesis" -> "phdthesis"; "report" -> "techreport"; else -> "misc" }
            var key = w.key.filter { !it.isWhitespace() && it !in ",{}()\\\"#%~" }
            if (key.isEmpty()) key = (w.authors.firstOrNull()?.family?.let(Names::familyFull)?.filter { it.code < 128 } ?: "").ifEmpty { "work" } + (w.year ?: "")
            if (!used.add(key.lowercase())) { var n = 2; while (!used.add("$key-$n".lowercase())) n++; key = "$key-$n" }
            sb.append('@').append(type).append('{').append(key)
            fun field(name: String, value: String) { if (value.isNotEmpty()) sb.append(",\n  ").append(name.padEnd(9)).append(" = {").append(value).append('}') }
            fun people(l: List<Person>, cut: Boolean) = (l.map { p -> if (p.literal) "{" + tex(p.family) + "}" else if (p.given.isBlank()) tex(p.family) else (if (',' in p.family || " and " in p.family) "{" + tex(p.family) + "}" else tex(p.family)) + ", " + tex(p.given) } + (if (cut) listOf("others") else emptyList())).joinToString(" and ")
            field("author", people(w.authors, w.etAl))
            field("editor", people(w.editors, false))
            field("title", tex(w.title))
            field(when (type) { "article" -> "journal"; else -> "booktitle" }, tex(w.container))
            field("year", (w.year?.toString() ?: "") + (if (w.year != null) w.yearSuffix else ""))
            field("volume", tex(w.volume)); field("number", tex(w.issue)); field("pages", tex(w.pages).replace("–", "--"))
            field(when (type) { "phdthesis" -> "school"; "techreport" -> "institution"; else -> "publisher" }, tex(w.publisher))
            field("address", tex(w.place)); field("edition", tex(w.edition)); field("month", w.month?.toString() ?: ""); field("language", tex(w.language)); field("doi", w.doi)
            // a link is written as it is: its % and _ are its own
            field("url", w.url.replace("{", "%7B").replace("}", "%7D"))
            sb.append("\n}\n\n")
        }
        return sb.toString()
    }

    /** Plain text as a .bib value: the characters TeX would act on are escaped, braces that would unbalance the entry go. */
    // (a title already holding LaTeX, "\textit{Pan troglodytes}", gives up its commands, not only its backslash)
    internal fun tex(s: String): String = (if ('\\' in s) plain(s) else s).replace("{", "").replace("}", "").replace("\\", "")
        .replace("&", "\\&").replace("%", "\\%").replace("$", "\\$").replace("#", "\\#").replace("_", "\\_")

    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private fun month(s: String): Int? = s.trim().lowercase().let { m -> m.toIntOrNull()?.takeIf { it in 1..12 } ?: (months.indexOf(m.take(3)) + 1).takeIf { it > 0 } }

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
            doi = bareDoi(v("doi")), url = f["url"]?.trim() ?: "", publisher = v("publisher", "school", "institution", "organization"),
            place = v("address", "location"), edition = v("edition"),
            month = month(v("month")) ?: Regex("""^\d{4}-(\d\d)""").find(v("date"))?.groupValues?.get(1)?.let(::month), language = v("language", "langid"),
        )
    }
}

/** CSL-JSON: what Zotero's "CSL JSON" export and most reference managers write. An array of items, or {"items": […]}. */
object CslJson {
    fun parse(text: String): List<Work> = works(items(text))

    /** The items of a CSL-JSON text, as they are: a bare list, or one under "items". */
    fun items(text: String): List<*> {
        val root = Json.parse(text)
        return if (root is List<*>) root else Json.list(Json.obj(root)?.get("items"))
    }

    /** Each item as a work, with the item itself beside it. */
    fun sourced(items: List<*>): List<Pair<Work, Map<String, Any?>>> =
        items.mapNotNull { Json.obj(it) }.map { o -> work(o) to o.entries.associate { it.key.toString() to it.value } }

    /** [w] as one CSL item (what [write] writes of it). */
    fun item(w: Work): Map<String, Any?> = item(w, 0)

    /**
     * [old] with what differs in [now] from the work it was read as. Only a field that was changed is written, so a date
     * to the day, a particle kept apart or a field no [Work] has is never lost by a correction to the title.
     */
    fun changed(old: Map<String, Any?>, now: Work): Map<String, Any?> {
        val before = item(work(old)); val after = item(now)
        val out = LinkedHashMap(old)
        for (k in before.keys + after.keys) {
            if (k == "id" || k == "citation-key" || k == "custom" || before[k] == after[k]) continue
            if (after[k] == null) out.remove(k) else out[k] = after[k]
        }
        return out
    }

    /** Items already parsed (a page of an API's answer) as works. */
    fun works(items: List<*>): List<Work> = items.mapNotNull { Json.obj(it) }.map(::work)

    /**
     * The works as a CSL-JSON file (an array of items) that [parse] reads back to the same works, and that Zotero
     * and other reference managers import. CSL asks every item for an id: a work without a key is given
     * "work-<its place in the list>". Two things CSL has no field of its own for are kept so that nothing is lost on
     * the way back: the year letter as CSL's "year-suffix", and "the author list was cut short" under "custom",
     * the object CSL-JSON sets aside for exactly such extras.
     */
    fun write(works: List<Work>): String = Json.write(works.mapIndexed { i, w -> item(w, i) })

    private fun item(w: Work, index: Int): Map<String, Any?> {
        val o = LinkedHashMap<String, Any?>()
        fun put(name: String, value: String) { if (value.isNotEmpty()) o[name] = value }
        fun people(l: List<Person>) = l.map { p -> if (p.literal) mapOf("literal" to p.family) else if (p.given.isBlank()) mapOf("family" to p.family) else mapOf("family" to p.family, "given" to p.given) }
        o["id"] = w.key.ifEmpty { "work-${index + 1}" }
        if (w.key.isNotEmpty()) o["citation-key"] = w.key
        o["type"] = when (w.type) { "article" -> "article-journal"; "book" -> "book"; "chapter" -> "chapter"; "thesis" -> "thesis"; "report" -> "report"; "web" -> "webpage"; else -> "document" }
        if (w.authors.isNotEmpty()) o["author"] = people(w.authors)
        if (w.editors.isNotEmpty()) o["editor"] = people(w.editors)
        if (w.year != null) o["issued"] = mapOf("date-parts" to listOf(listOfNotNull(w.year, w.month)))
        if (w.year != null) put("year-suffix", w.yearSuffix)
        put("title", w.title); put("container-title", w.container); put("volume", w.volume); put("issue", w.issue)
        put("page", w.pages.replace("–", "-")); put("DOI", w.doi); put("URL", w.url); put("publisher", w.publisher)
        put("publisher-place", w.place); put("edition", w.edition); put("language", w.language)
        if (w.etAl) o["custom"] = mapOf("authors-cut-short" to true)
        return o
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
        val (year, letter) = year(o["issued"])
        val suffix = letter.ifEmpty { if (year != null) Json.text(o["year-suffix"]).trim().takeIf { it.length == 1 && it[0] in 'a'..'z' } ?: "" else "" }
        // Better BibTeX for Zotero writes the key people cite by as "citation-key"; plain Zotero gives only an id
        val key = Json.text(o["citation-key"]).ifEmpty { Json.text(o["citation-label"]) }.ifEmpty { Json.text(o["id"]) }
        return Work(
            key = key, type = type(Json.text(o["type"])),
            authors = people(o["author"]), etAl = Json.obj(o["custom"])?.get("authors-cut-short") == true,
            editors = people(o["editor"]), year = year, yearSuffix = suffix,
            title = Json.text(o["title"]), container = Json.text(o["container-title"]),
            volume = Json.text(o["volume"]), issue = Json.text(o["issue"]), pages = Json.text(o["page"]).replace(Regex("""\s*[-–—]+\s*"""), "–"),
            doi = bareDoi(Json.text(o["DOI"])), url = Json.text(o["URL"]), publisher = Json.text(o["publisher"]),
            place = Json.text(o["publisher-place"]), edition = Json.text(o["edition"]),
            month = if (year == null) null else Json.text(Json.list(Json.list(Json.obj(o["issued"])?.get("date-parts")).firstOrNull()).getOrNull(1)).toIntOrNull()?.takeIf { it in 1..12 },
            language = Json.text(o["language"]),
        )
    }
}

/** RIS: the tagged lines ("TY  - JOUR") that databases and reference managers export. */
object Ris {
    /** The same with every field, keywords as tags, notes and links to files. */
    fun gathered(text: String): Gathered = RisFull.read(text)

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
            doi = bareDoi(v("DO")), url = v("UR"), publisher = v("PB"), place = v("CY"), edition = v("ET"),
            month = Regex("""^\d{4}/(\d\d?)""").find(v("DA", "PY", "Y1"))?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..12 }, language = v("LA"),
        )
    }
}

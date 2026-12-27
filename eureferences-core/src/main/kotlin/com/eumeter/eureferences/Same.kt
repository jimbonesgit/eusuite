package com.eumeter.eureferences

/**
 * WHETHER TWO WORKS ARE ONE: the one place that is decided (docs/EUREFERENCES.md "What a work is"; the fifth walk). A
 * file brought in, two devices' libraries becoming one, a work of Zotero's that may be one from a file, Duplicates and
 * "Merge all" all ask [judge], so none of them joins what another keeps apart.
 *
 * A FALSE SPLIT IS A NUISANCE, A FALSE JOIN IS A LOSS. [Is.SAME] is said only of the certain cases, each named in [judge];
 * whatever is only likely is [Is.MAYBE] and goes to the person, in Duplicates. A citation key alone says nothing: two
 * people's files both have a smith2020. What it can do ([judge]'s sameKey) is to make up for what one side leaves out.
 */
object Same {
    enum class Is { /** Certainly one work. */ SAME, /** It may be: the person is asked. */ MAYBE, /** Two works. */ TWO }

    /** One work as it is held against another: each part worked out once, and only when it is asked for. */
    class Side(val csl: Map<String, Any?>, val work: Work = CslJson.sourced(listOf(csl)).first().first) {
        /** The title in plain folded words, without what only prints it (italics, a raised 2). */
        val title: String by lazy(LazyThreadSafetyMode.NONE) { Names.fold(if ('<' in work.title) TAGS.replace(work.title, "") else work.title) }
        val doi: String = if (work.doi.isEmpty()) "" else normalDoi(work.doi)
        val pmid: String by lazy(LazyThreadSafetyMode.NONE) { Json.text(csl["PMID"]).filter { it.isDigit() } }
        val isbns: List<String> by lazy(LazyThreadSafetyMode.NONE) { csl["ISBN"]?.let { isbns(Json.text(it)) } ?: emptyList() }
        val kind: String by lazy(LazyThreadSafetyMode.NONE) { kindOf(Json.text(csl["type"])) }
        val year: Int? get() = work.year
        val first: Person? get() = work.authors.firstOrNull()
        val volume: String by lazy(LazyThreadSafetyMode.NONE) { number(work.volume) }
        val issue: String by lazy(LazyThreadSafetyMode.NONE) { number(work.issue) }
        val edition: String by lazy(LazyThreadSafetyMode.NONE) { ordinal(work.edition) }
        val number: String by lazy(LazyThreadSafetyMode.NONE) { number(Json.text(csl["number"])) }
        val part: String by lazy(LazyThreadSafetyMode.NONE) { number(Json.text(csl["part-number"])) }
        val chapter: String by lazy(LazyThreadSafetyMode.NONE) { number(Json.text(csl["chapter-number"])) }
        val pages: Pair<String, String> by lazy(LazyThreadSafetyMode.NONE) { pages(work.pages) }
        val url: String by lazy(LazyThreadSafetyMode.NONE) { work.url.trim().lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/') }
        /** Month and day of the day it came out, as far as they are said. */
        val day: List<Int> by lazy(LazyThreadSafetyMode.NONE) { CslDate.parts(csl["issued"]).firstOrNull()?.drop(1).orEmpty() }
        val preprint: Boolean by lazy(LazyThreadSafetyMode.NONE) { Preprints.sign(csl) != null }
        /** The signs in the title that mean something and that [title] has not ([signs]), and what is raised or lowered in it. */
        internal val signs: String by lazy(LazyThreadSafetyMode.NONE) { signs(work.title) }
        internal val raised: String by lazy(LazyThreadSafetyMode.NONE) { raised(work.title) }
        internal val marks: List<String> by lazy(LazyThreadSafetyMode.NONE) { marks(title) }
        internal val family: String by lazy(LazyThreadSafetyMode.NONE) { first?.let { Names.familyCore(it.family) }.orEmpty() }
        /**
         * Under what it is looked for. Two works that [judge] could call one or maybe one share at least one of these: an
         * identifier, the title, or one end of the title with the first author (a letter put right leaves the other end as it
         * was, a subtitle added leaves the beginning).
         */
        fun names(): List<String> {
            val out = ArrayList<String>(6)
            if (doi.isNotEmpty()) out += "doi $doi"
            if (pmid.isNotEmpty()) out += "pmid $pmid"
            if (kind == "book") for (i in isbns) out += "isbn $i"
            if (title.isNotEmpty()) out += "title $title"
            if (title.length >= 5 && family.isNotEmpty()) { val t = title.replace(" ", ""); val n = if (t.any { it.code > 0x2E7F }) 3 else 9; out += "from $family|" + t.take(n); out += "to $family|" + t.takeLast(n) }
            return out
        }
    }

    /** Whether so many works share the name [n] that it tells nothing: a beginning or an end of a title that hundreds have. */
    fun crowded(n: String, many: Int): Boolean = many > 200 && (n.startsWith("from ") || n.startsWith("to "))

    private const val UP = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁼⁽⁾ⁿⁱ"; private const val DOWN = "₀₁₂₃₄₅₆₇₈₉₊₋₌₍₎"
    private const val UP1 = "0123456789+-=()ni"; private const val DOWN1 = "0123456789+-=()"
    private val LIFTED = Regex("<(sup|sub)>(.*?)</\\1>", RegexOption.IGNORE_CASE)
    private const val SIGNS = "+#%‰‱±×÷=<>≤≥≠≈~°*^@$€£¥§∞√∂∑∫∆∇→←↔⇌′″♯|"
    /**
     * WHAT A TITLE SAYS IN SIGNS ("Programming in C", "C++" and "C#"; CD4+ and CD4-; 5% and 5‰): folding a title for a
     * search takes them out, and for "certainly one work" they may not be (the sixth walk, 5). A minus is a dash that
     * stands at one side of a word or a number; one between two words joins them and says nothing.
     */
    fun signs(title: String): String { val t = LIFTED.replace(title) { it.groupValues[2] }.let { if ('<' in it) TAGS.replace(it, "") else it }; val out = StringBuilder()
        for ((i, c0) in t.withIndex()) { val c = when (c0) { '＋' -> '+'; '＃', '♯' -> '#'; '％' -> '%'; in UP -> UP1[UP.indexOf(c0)]; in DOWN -> DOWN1[DOWN.indexOf(c0)]; else -> c0 }
            if (c in SIGNS) out.append(c) else if (c == '-' || c == '−' || c == '–' || c == '‐' || c == '‑') { val l = t.getOrNull(i - 1)?.isLetterOrDigit() == true; val r = t.getOrNull(i + 1)?.isLetterOrDigit() == true; if (l != r) out.append('-') } }
        return out.toString() }
    /** What stands raised or lowered in it: "10²" and "102" read alike once folded. */
    private fun raised(title: String): String { val out = StringBuilder(); for (m in LIFTED.findAll(title)) out.append(if (m.groupValues[1].lowercase() == "sup") '^' else '_').append(m.groupValues[2])
        var last = ' '; for (c in LIFTED.replace(title, " ")) { val u = UP.indexOf(c); val d = DOWN.indexOf(c); if (u >= 0) { if (last != '^') out.append('^'); out.append(UP1[u]); last = '^' } else if (d >= 0) { if (last != '_') out.append('_'); out.append(DOWN1[d]); last = '_' } else last = ' ' }
        return out.toString() }

    private val TAGS = Regex("</?[A-Za-z][^>]*>")
    private fun isbns(s: String): List<String> = s.split(Regex("""[\s,;]+(?=[\d(])|\s*\(.*?\)\s*""")).map { p -> p.filter { it.isDigit() || it == 'X' || it == 'x' }.uppercase() }.filter { it.length == 10 || it.length == 13 }
        .map { if (it.length == 10) "978" + it.take(9) else it.take(12) }   // (without the digit that only checks: the two writings of one number are one)

    /** Kinds that programs write one for the other are one here; "" where the kind is not known ("document", BibTeX's misc). */
    private fun kindOf(t: String): String = when (t) {
        "", "document" -> ""; "article-journal", "article-magazine", "article-newspaper", "review", "review-book", "journal-article" -> "article"; "book", "classic", "monograph" -> "book"
        "chapter", "entry", "entry-encyclopedia", "entry-dictionary" -> "chapter"; "webpage", "post", "post-weblog" -> "web"; "figure", "graphic" -> "graphic"; "musical_score", "song" -> "song"; "article" -> "preprint"
        "legislation", "regulation", "treaty", "bill" -> "law"; else -> t
    }

    private val ROMAN = Regex("^(?=[ivxl])(x[cl]|l?x{0,3})(i[xv]|v?i{0,3})$")
    private fun roman(s: String): Int? { if (s.isEmpty() || !ROMAN.matches(s)) return null; var n = 0; var last = 0
        for (c in s.reversed()) { val v = when (c) { 'i' -> 1; 'v' -> 5; 'x' -> 10; 'l' -> 50; else -> 100 }; if (v < last) n -= v else { n += v; last = v } }; return n }
    private const val HAN = "一二三四五六七八九十"
    /** "XII", "012" and "Vol. 12" as 12; what is no number as its folded words. */
    private fun number(s: String): String { if (s.isBlank()) return ""; val f = Names.fold(s); val w = f.split(' ').filter { it !in setOf("vol", "volume", "no", "nr", "number", "issue", "band", "bd", "tome", "t", "part", "pt") }.ifEmpty { listOf(f) }
        return w.joinToString(" ") { x -> x.trimStart('0').ifEmpty { "0" }.let { n -> roman(n)?.toString() ?: n } } }
    private val WORDS = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth")
    /** "2nd ed.", "Second edition", "2. Aufl." as 2. */
    private fun ordinal(s: String): String { if (s.isBlank()) return ""; val f = Names.fold(s); Regex("""\d+""").find(f)?.let { return it.value.trimStart('0') }; val w = f.split(' '); WORDS.indexOfFirst { it in w }.let { if (it >= 0) return "${it + 1}" }; return f.replace(Regex("""\b(ed|edn|edition|aufl|auflage)\b"""), "").trim().ifEmpty { f } }
    /** "345–67" as 345 and 367. */
    private fun pages(s: String): Pair<String, String> { if (s.isBlank()) return "" to ""; val p = s.lowercase().replace(" ", "").split('-', '–', '—').filter { it.isNotEmpty() }; if (p.isEmpty()) return "" to ""
        val a = p[0]; val b = p.getOrNull(1) ?: return a to ""; return a to if (a.all { it.isDigit() } && b.all { it.isDigit() } && b.length < a.length) a.dropLast(b.length) + b else b }
    /** What counts a title among others of its name: "part ii", "volume 3", 2019, 第二巻. */
    private fun marks(title: String): List<String> { val w = title.split(' '); val out = ArrayList<String>()
        for ((i, x) in w.withIndex()) { if (x.any { it.isDigit() }) out += x.trimStart('0') else if (i > 0 && (x.length > 1 || x in setOf("i", "v", "x"))) roman(x)?.let { out += it.toString() }; val o = WORDS.indexOf(x); if (o >= 0) out += "#${o + 1}" }
        for (i in title.indices) if (title[i] in HAN && (title.getOrNull(i - 1) == '第' || title.getOrNull(i + 1) in setOf('巻', '部', '章', '集', '版', '回', '号'))) out += title[i].toString()
        return out }

    private enum class Title { EQUAL, NEAR, OTHER }
    private fun title(a: Side, b: Side): Title {
        if (a.title == b.title) return Title.EQUAL
        if (a.title.isEmpty() || b.title.isEmpty()) return Title.OTHER
        val (small, big) = if (a.title.length <= b.title.length) a.title to b.title else b.title to a.title
        val least = if (small.any { it.code > 0x2E7F }) 5 else 11
        if (small.length < least) return Title.OTHER
        if (big.startsWith("$small ")) return Title.NEAR
        val most = maxOf(1, big.length / 10)
        return if (big.length <= 400 && edits(small, big, most) <= most) Title.NEAR else Title.OTHER
    }
    /** How many letters must change to make [a] into [b], counted up to [most] (more than that: most + 1). */
    private fun edits(a: String, b: String, most: Int): Int {
        if (b.length - a.length > most || a.length - b.length > most) return most + 1
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) { val next = IntArray(b.length + 1); next[0] = i; var least = i
            for (j in 1..b.length) { next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1); if (next[j] < least) least = next[j] }
            if (least > most) return most + 1; row = next }
        return row[b.length]
    }

    /** Whether two first names can be one person's: "J." and "Jane A." can, "Ann" and "Carl", "J." and "K." cannot. */
    fun given(a: Person, b: Person): Boolean {
        if (a.literal || b.literal || a.given.isBlank() || b.given.isBlank()) return true
        val x = Names.fold(a.given).split(' ')[0]; val y = Names.fold(b.given).split(' ')[0]
        if (x.isEmpty() || y.isEmpty()) return true
        // initials written together ("JA") say their first letter
        val ix = a.initialList().firstOrNull().orEmpty().let(Names::fold).take(1); val iy = b.initialList().firstOrNull().orEmpty().let(Names::fold).take(1)
        if (ix != iy) return false
        val short = { p: Person, f: String -> f.length == 1 || (p.given.length <= 3 && p.given.all { it.isUpperCase() || it == '.' }) }
        return short(a, x) || short(b, y) || x == y
    }
    /** Two whole first names of which one begins the other ("Wei" and "Weiming", "Jon" and "Jonathan"): one person's, perhaps. */
    private fun akin(a: Person, b: Person): Boolean { if (given(a, b) || a.literal || b.literal) return false; val x = Names.fold(a.given).split(' ')[0]; val y = Names.fold(b.given).split(' ')[0]; return x.length > 1 && y.length > 1 && (x.startsWith(y) || y.startsWith(x)) }
    private fun person(a: Person, b: Person) = Names.sameFamily(a.family, b.family) && given(a, b)

    /** Two names of one journal or book: the same words, one the other's beginning, or its abbreviation ("J. Coast. Stud."). */
    fun container(a: String, b: String): Boolean {
        val x = Names.fold(a); val y = Names.fold(b); if (x == y || x.startsWith("$y ") || y.startsWith("$x ")) return true
        val (s, l) = if (x.length <= y.length) x to y else y to x
        val sw = s.split(' '); val lw = l.split(' ').filter { it !in LITTLE }; var i = 0
        for (w in sw.filter { it !in LITTLE }) { while (i < lw.size && !lw[i].startsWith(w)) i++; if (i == lw.size) return Names.titleSimilarity(a, b) >= 0.8; i++ }
        return true
    }
    private val LITTLE = setOf("the", "of", "and", "for", "in", "on", "a", "an", "de", "la", "le", "des", "der", "die", "das", "und", "et")

    /** -1: they say two things; 0: one of them says nothing; 1: they say the same. */
    private fun both(a: String, b: String): Int = if (a.isEmpty() || b.isEmpty()) 0 else if (a == b) 1 else -1
    private fun both(a: String, b: String, same: (String, String) -> Boolean): Int = if (a.isBlank() || b.isBlank()) 0 else if (same(a, b)) 1 else -1
    private fun years(a: Side, b: Side): Int = if (a.year == null || b.year == null) 0 else if (a.year == b.year) 1 else -1
    private fun paged(a: Side, b: Side): Int { val (x, xe) = a.pages; val (y, ye) = b.pages; if (x.isEmpty() || y.isEmpty()) return 0; if (x != y) return -1; return if (xe.isEmpty() || ye.isEmpty() || xe == ye) 1 else -1 }
    private fun days(a: Side, b: Side): Int { for (i in 0 until minOf(a.day.size, b.day.size)) if (a.day[i] != b.day[i]) return -1; return 1 }

    /** A title that many works have ("Editorial", "Introduction", "Book reviews"): by itself it says next to nothing. */
    private fun bare(a: Side): Boolean = a.kind.let { it == "article" || it == "chapter" || it == "paper-conference" || it == "web" || it.isEmpty() } && a.title.split(' ').filter { it !in LITTLE }.let { w -> w.all { it in BARE || it.all(Char::isDigit) } || (w.size == 1 && a.title.none { it.code > 0x2E7F }) }
    private val BARE = ("editorial editorials editor editors introduction preface foreword prologue epilogue afterword letter letters news comment comments commentary reply response correspondence book books review reviews abstract abstracts index contents conclusion conclusions discussion obituary erratum errata corrigendum " +
        "correction corrections notes note announcement announcements front matter back cover acknowledgements acknowledgments appendix bibliography references summary overview report annual in memoriam avant propos sommaire compte rendu comptes rendus introduccion prologo resena einleitung vorwort nachwort rezension rezensionen besprechungen introduzione prefazione recensione 序文 序論 はしかき はじめに まえがき 緒言 書評 巻頭言 введение предисловие рецензия").split(' ').toSet()

    /** Every field but what only names an entry: two that say exactly the same in all of them are one entry written twice. */
    fun entry(csl: Map<String, Any?>): String = line(csl - "id" - "custom" - "citation-key")
    /** A work as one line whatever order its fields stand in: two that say the same are the same line. */
    fun line(v: Any?): String = Json.line(sorted(v))
    private fun sorted(v: Any?): Any? = when (v) { is Map<*, *> -> v.entries.filter { it.value != null }.sortedBy { it.key.toString() }.associateTo(LinkedHashMap()) { it.key.toString() to sorted(it.value) }; is List<*> -> v.map(::sorted); else -> v }

    /** Whether [b] may be [a] with its title written anew: more than half of the longer one's words, four at least, begin both, the marks in them agree, and nothing but the title speaks against it. For an entry of one file put right ([Shelf]'s heirs), never for two files. */
    fun reworded(a: Side, b: Side): Boolean {
        val x = a.title.split(' '); val y = b.title.split(' '); val n = x.zip(y).takeWhile { (p, q) -> p == q }.size
        return n >= 4 && 2 * n > maxOf(x.size, y.size) && a.marks == b.marks && a.signs == b.signs && judge(Side(a.csl + ("title" to b.csl["title"])), b, true) == Is.SAME
    }

    /** Whether they came out in two places or two forms: another version, and where no identifier says they are one, another publisher or school, another degree, another translator, a page at another address. */
    private fun elsewhere(a: Side, b: Side, named: Boolean): Boolean {
        fun f(s: Side, k: String) = Json.text(s.csl[k])
        if (both(f(a, "version"), f(b, "version")) { x, y -> number(x) == number(y) } < 0) return true
        if (named) return false
        if (a.kind == "web" && b.kind == "web" && both(a.url, b.url) < 0) return true
        if (a.kind == "article") return false
        if (a.kind == "thesis" && both(f(a, "genre"), f(b, "genre")) { x, y -> container(x, y) } < 0) return true
        if (!(a.isbns.isNotEmpty() && a.isbns.any { it in b.isbns }) && both(a.work.publisher, b.work.publisher, ::container) < 0) return true
        val x = CslJson.people(a.csl["translator"]).firstOrNull(); val y = CslJson.people(b.csl["translator"]).firstOrNull()
        return x != null && y != null && !person(x, y)
    }

    /**
     * [a] and [b]: one work, maybe, or two. [sameKey]: a file gives one of them under a key that the other came under too.
     *
     * THE CERTAIN CASES. Nothing may speak against it: not the year, the volume, the issue, the edition, the kind, the
     * pages, a report's number, a part's number, a number or a sign in the title ([signs]), the first author's given name, the second author; nor,
     * where no identifier is the same, the publisher or school, a thesis's degree, the translator, a page's address; nor ever the version.
     * Then it is one work when
     * 1. the DOI (or PubMed's number) and the title are the same;
     * 2. an ISBN and the title are the same, for a book;
     * 3. title, first author and year are the same, and the title is one that says something ("Editorial" does not; for
     *    such a one the journal's volume and issue, or the pages, must be the same too); a book whose volume only one side
     *    names is not certain;
     * 4. they came under one key and have one title and the same first author (or none), and one side only leaves out what
     *    the other says;
     * 5. nobody is named, and title and address are the same, or title, year and the place it appeared in;
     * 6. the title differs in a letter or by a subtitle, and the DOI of an article is the same; or the key, first author,
     *    journal, volume, first page and year all are.
     */
    fun judge(a: Side, b: Side, sameKey: Boolean = false): Is {
        val j = judged(a, b, sameKey); if (j == Is.TWO) return j
        // signs that mean something: two unlike ones are two works, one that only one side has is asked about. What is raised or lowered
        // is often lost by a file: then the DOI tells, and without one the person
        if (a.signs != b.signs) return if (a.signs.isNotEmpty() && b.signs.isNotEmpty() && both(a.doi, b.doi) <= 0) Is.TWO else Is.MAYBE
        return if (j == Is.SAME && a.raised != b.raised && both(a.doi, b.doi) <= 0) Is.MAYBE else j
    }
    private fun judged(a: Side, b: Side, sameKey: Boolean): Is {
        // two versions of one work ([Preprints]), never one entry; but where the other says nothing of where it appeared, it may be that same
        // preprint, from a file or a server that is not known here
        // (the eighth walk, 6: a preprint's DOI names that preprint and no other version. One side showing no sign of being one, the server's
        // name lost by a file, is the same preprint where DOI, title and first author are the same: it was kept twice and asked about)
        if (a.preprint != b.preprint && both(a.doi, b.doi) > 0 && title(a, b) == Title.EQUAL && a.title.isNotEmpty() && a.first?.let { p -> b.first?.let { person(p, it) } } != false && years(a, b) >= 0 && a.kind != "book" && a.kind != "chapter" && b.kind != "book" && b.kind != "chapter") return Is.SAME
        if (a.preprint != b.preprint) { val o = if (a.preprint) b else a
            return if (title(a, b) == Title.EQUAL && a.title.isNotEmpty() && !bare(a) && years(a, b) >= 0 && o.kind != "book" && o.kind != "chapter" && o.work.container.isBlank() && o.work.volume.isBlank() && a.first?.let { p -> b.first?.let { person(p, it) } } != false && both(a.doi, b.doi) >= 0) Is.MAYBE else Is.TWO }
        val doi = both(a.doi, b.doi); val pmid = both(a.pmid, b.pmid)
        val named = doi > 0 || pmid > 0
        val t = title(a, b)
        // two identifiers are two works; one of them may still be a slip put right, where all else agrees
        if (doi < 0 || pmid < 0) return if (t == Title.EQUAL && a.title.isNotEmpty() && !bare(a) && !bare(b) && a.kind == b.kind && a.first?.let { p -> b.first?.let { person(p, it) } } == true && years(a, b) > 0 && a.volume == b.volume && a.edition == b.edition && both(a.part, b.part) >= 0 && both(a.chapter, b.chapter) >= 0 && paged(a, b) >= 0) Is.MAYBE else Is.TWO
        val kind = both(a.kind, b.kind)
        val x = a.first; val y = b.first; val akin = x != null && y != null && Names.sameFamily(x.family, y.family) && akin(x, y); val who = if (x == null || y == null) 0 else if (akin || person(x, y)) 1 else -1
        // one identifier, unlike titles: the chapters of a book under the book's DOI, or a title in two languages
        if (t == Title.OTHER) return if (named && kind >= 0 && a.kind != "chapter" && who >= 0 && years(a, b) >= 0) Is.MAYBE else Is.TWO
        if (kind < 0) return if (named && setOf(a.kind, b.kind).none { it == "book" || it == "chapter" } || t == Title.EQUAL && who > 0 && years(a, b) > 0 && !bare(a) && !bare(b) && "book" !in setOf(a.kind, b.kind)) Is.MAYBE else Is.TWO
        val year = years(a, b); val volume = both(a.volume, b.volume); val issue = both(a.issue, b.issue); val edition = both(a.edition, b.edition); val page = paged(a, b)
        val held = both(a.work.container, b.work.container, ::container); val bare = bare(a) || bare(b)
        if (t == Title.NEAR && a.marks != b.marks && (a.marks.isNotEmpty() && b.marks.isNotEmpty())) return Is.TWO
        // what tells two works apart whatever else agrees
        val booky = a.kind == "book" || b.kind == "book"
        val apart = who < 0 || edition < 0 || both(a.part, b.part) < 0 || both(a.chapter, b.chapter) < 0 || both(a.number, b.number) < 0 || (volume < 0 && (booky || bare)) || (issue < 0 && bare) ||
            (bare && (held < 0 || page < 0 || year < 0)) || (a.kind == "chapter" && held < 0) || (year < 0 && !sameKey && !named && kotlin.math.abs(a.year!! - b.year!!) > 1)
        if (apart) {
            // the same names in another order may be one work put right; the same identifier is always worth a look
            val turned = who < 0 && a.work.authors.any { p -> b.work.authors.any { person(p, it) } } && year >= 0 && edition >= 0 && volume >= 0
            return if (named || turned) Is.MAYBE else Is.TWO
        }
        val second = a.work.authors.getOrNull(1)?.let { p -> b.work.authors.getOrNull(1)?.let { q -> person(p, q) } } ?: true
        if (year < 0 || volume < 0 || issue < 0 || page < 0 || held < 0 || !second || akin || (!named && days(a, b) < 0) || elsewhere(a, b, named)) return Is.MAYBE
        // from here on nothing speaks against it; what is left is whether enough speaks for it
        if (t == Title.NEAR) return if (a.marks == b.marks && ((named && a.kind == "article" && b.kind == "article") || (sameKey && who > 0 && year > 0 && volume > 0 && page > 0 && held > 0))) Is.SAME else Is.MAYBE
        if (a.title.isEmpty()) return if (named) Is.SAME else if (sameKey && who > 0 && year > 0) Is.MAYBE else Is.TWO
        val nobody = x == null && y == null
        if (named) return Is.SAME
        val oneSided = booky && (volume == 0 && a.volume != b.volume)
        // every field that tells works apart is said by both or by neither
        val whole = who != 0 || nobody; val level = whole && a.volume == b.volume && a.issue == b.issue && a.edition == b.edition && (a.year == null) == (b.year == null) && a.pages.first == b.pages.first && a.work.container.isBlank() == b.work.container.isBlank()
        if (sameKey && level) return Is.SAME
        if (oneSided) return Is.MAYBE
        if (booky && a.isbns.any { it in b.isbns }) return Is.SAME
        if (bare && !(who > 0 && year > 0 && ((volume > 0 && issue > 0) || page > 0))) return Is.MAYBE
        if (sameKey && whole) return Is.SAME
        if (a.kind != b.kind) return Is.MAYBE                 // (one of them does not say what it is)
        if (who > 0 && year > 0 && (edition != 0 || a.edition == b.edition || !booky)) return Is.SAME
        if (nobody && ((a.url.isNotEmpty() && a.url == b.url) || (year > 0 && (held > 0 || page > 0 || both(Names.fold(a.work.publisher), Names.fold(b.work.publisher)) > 0)))) return Is.SAME
        return Is.MAYBE
    }
}

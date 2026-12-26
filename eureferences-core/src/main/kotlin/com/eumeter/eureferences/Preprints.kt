package com.eumeter.eureferences

/**
 * PREPRINTS AND THEIR PUBLISHED VERSIONS (Jim, 2026-12-23; docs/EUREFERENCES.md "Preprints and their published
 * versions"). A paper is often in a library twice: as the preprint it was read as, and as the article it became. By
 * rule, and with no network: a preprint is known when it is seen ([Preprints.sign]), a preprint and its published
 * version are found when both are there ([Preprints.pairs]), and a document that cites the preprint is told of the
 * article ([Meant], [Published]). What is only likely is proposed and never acted on; only a link the data itself
 * states is taken without asking. Plain Kotlin, nothing of the JVM: the add-ons run this file too.
 */

/**
 * One place that holds preprints. [doi]: how its own DOIs begin, in small letters. [names]: what it is called in a
 * publisher, archive or journal field, folded ([Names.fold]). [hosts]: where its pages are. [sure] is false where the
 * DOI prefix is from memory and was never checked against the registry. [needsType]: it holds other things too
 * (data, published papers), so its name alone does not make a work a preprint: the work must say it is one.
 */
class PreprintServer(val name: String, val doi: List<String> = emptyList(), val names: List<String> = listOf(Names.fold(name)), val hosts: List<String> = emptyList(), val sure: Boolean = true, val needsType: Boolean = false)

object PreprintServers {
    /** The list is data: one more server is one more line. Order matters only where two share a prefix (bioRxiv before medRxiv). */
    val ALL: List<PreprintServer> = listOf(
        PreprintServer("arXiv", listOf("10.48550/arxiv."), listOf("arxiv", "arxiv org", "arxiv e prints"), listOf("arxiv.org")),
        // 10.1101 is Cold Spring Harbor's, whose journals have it too: a preprint's DOI goes on in digits (10.1101/2023.04.01.535000, 10.1101/123456)
        PreprintServer("bioRxiv", listOf("10.1101/"), listOf("biorxiv"), listOf("biorxiv.org")),
        PreprintServer("medRxiv", listOf("10.1101/"), listOf("medrxiv"), listOf("medrxiv.org")),
        PreprintServer("PsyArXiv", listOf("10.31234/"), listOf("psyarxiv"), listOf("psyarxiv.com")),
        PreprintServer("SocArXiv", listOf("10.31235/"), listOf("socarxiv"), emptyList()),
        PreprintServer("OSF Preprints", listOf("10.31219/"), listOf("osf preprints", "osf"), listOf("osf.io")),
        PreprintServer("SSRN", listOf("10.2139/ssrn."), listOf("ssrn", "ssrn electronic journal", "social science research network"), listOf("ssrn.com", "papers.ssrn.com")),
        PreprintServer("ChemRxiv", listOf("10.26434/chemrxiv"), listOf("chemrxiv"), listOf("chemrxiv.org")),
        PreprintServer("Research Square", listOf("10.21203/rs."), listOf("research square"), listOf("researchsquare.com")),
        PreprintServer("Preprints.org", listOf("10.20944/preprints"), listOf("preprints org", "preprints"), listOf("preprints.org")),
        PreprintServer("TechRxiv", listOf("10.36227/techrxiv"), listOf("techrxiv"), listOf("techrxiv.org")),
        PreprintServer("PeerJ Preprints", listOf("10.7287/peerj.preprints"), listOf("peerj preprints"), emptyList()),
        PreprintServer("ESSOAr", listOf("10.1002/essoar.", "10.22541/essoar."), listOf("essoar", "earth and space science open archive", "ess open archive"), listOf("essopenarchive.org")),
        PreprintServer("JMIR Preprints", listOf("10.2196/preprints."), listOf("jmir preprints"), emptyList()),
        PreprintServer("SciELO Preprints", listOf("10.1590/scielopreprints."), listOf("scielo preprints"), listOf("preprints.scielo.org")),
                PreprintServer("Advance", listOf("10.31124/advance."), listOf("sage advance", "advance sage"), emptyList()),
        // from memory, never checked against the registry: a name in the work is still read
        PreprintServer("Cambridge Open Engage", listOf("10.33774/"), listOf("cambridge open engage", "apsa preprints"), emptyList(), sure = false),
        PreprintServer("EarthArXiv", listOf("10.31223/"), listOf("eartharxiv"), listOf("eartharxiv.org"), sure = false),
        PreprintServer("EdArXiv", listOf("10.35542/"), listOf("edarxiv"), listOf("edarxiv.org"), sure = false),
        PreprintServer("MetaArXiv", listOf("10.31222/"), listOf("metaarxiv"), emptyList(), sure = false),
        PreprintServer("engrXiv", listOf("10.31224/"), listOf("engrxiv"), listOf("engrxiv.org"), sure = false),
        PreprintServer("SportRxiv", listOf("10.31236/"), listOf("sportrxiv"), emptyList(), sure = false),
        PreprintServer("AfricArXiv", listOf("10.31730/"), listOf("africarxiv"), emptyList(), sure = false),
        PreprintServer("LawArXiv", listOf("10.31228/"), listOf("lawarxiv"), emptyList(), sure = false),
        PreprintServer("MindRxiv", listOf("10.31231/"), listOf("mindrxiv"), emptyList(), sure = false),
        PreprintServer("EcoEvoRxiv", listOf("10.32942/"), listOf("ecoevorxiv"), listOf("ecoevorxiv.org"), sure = false),
        PreprintServer("Authorea", listOf("10.22541/au."), listOf("authorea", "authorea preprints"), listOf("authorea.com"), sure = false),
        PreprintServer("Qeios", listOf("10.32388/"), listOf("qeios"), listOf("qeios.com"), sure = false),
        PreprintServer("ChinaXiv", listOf("10.12074/"), listOf("chinaxiv"), listOf("chinaxiv.org"), sure = false),
        // these hold data, software and published papers as well: only a work that says it is a preprint counts
        PreprintServer("Zenodo", listOf("10.5281/zenodo."), listOf("zenodo"), listOf("zenodo.org"), needsType = true),
        PreprintServer("HAL", emptyList(), listOf("hal", "hal science", "hal archives ouvertes"), listOf("hal.science", "hal.archives-ouvertes.fr"), needsType = true),
    )

    private val cshl = Regex("""^10\.1101/(?:\d{4}\.\d{2}\.\d{2}\.\d+|\d{6})(?:v\d+)?$""")

    /** The server a DOI is one of, by how it begins. */
    fun byDoi(doi: String): PreprintServer? {
        val d = normalDoi(doi); if (d.isEmpty()) return null
        return ALL.firstOrNull { s -> s.doi.any { d.startsWith(it) } && (s.doi[0] != "10.1101/" || cshl.matches(d)) }
    }

    /** The server a publisher, archive or journal field names: "bioRxiv", "arXiv preprint arXiv:2101.00001", "arXiv.org". */
    fun byName(field: String): PreprintServer? {
        val f = Names.fold(field); if (f.isEmpty()) return null
        ALL.firstOrNull { f in it.names }?.let { return it }
        // "arXiv preprint arXiv:2101.00001", "bioRxiv preprint", "SSRN Scholarly Paper"
        return ALL.firstOrNull { s -> s.names.any { n -> f.startsWith("$n ") && (" preprint" in f || " e print" in f || " eprint" in f || " scholarly paper" in f || " working paper" in f) } }
    }

    fun byHost(url: String): PreprintServer? {
        val host = Regex("""^[a-z]+://([^/:?#]+)""", RegexOption.IGNORE_CASE).find(url.trim())?.groupValues?.get(1)?.lowercase()?.removePrefix("www.") ?: return null
        return ALL.firstOrNull { s -> s.hosts.any { host == it || host.endsWith(".$it") } }
    }
}

/** What says a work is a preprint. [server] is null when only its kind says so. [id] is what the server knows it by, without its version; [version] is "v2" or "". */
class PreprintSign(val server: PreprintServer?, val id: String, val version: String, val why: String) {
    /** "bioRxiv", or "a preprint server" where none is named. */
    val where: String get() = server?.name ?: "a preprint server"
}

/** A preprint and what looks like, or is, its published version. [sure]: the data itself says so; otherwise it is a guess by rule and only ever proposed. */
class VersionPair(val preprint: Placed, val published: Placed, val sure: Boolean, val score: Int, val evidence: List<String>) {
    /** "same title, 5 of 6 authors, 14 months apart" */
    fun words(): String = evidence.joinToString(", ")
}

object Preprints {
    // arXiv's own numbers: 2101.00001 (since 2007/04, five digits since 2015/01), and hep-th/9901001, math.AG/0601001 before
    private const val ARXIV_ID = """(\d{4}\.\d{4,5}|[a-z][a-z-]+(?:\.[A-Z]{2})?/\d{7})(v\d+)?"""
    private val arxivWritten = Regex("""\barxiv\s*:?\s*(?:abs/)?$ARXIV_ID""", RegexOption.IGNORE_CASE)
    private val arxivBare = Regex("^$ARXIV_ID$")
    private val arxivAddress = Regex("""arxiv\.org/(?:abs|pdf|html)/$ARXIV_ID""", RegexOption.IGNORE_CASE)
    private val arxivDoi = Regex("""^10\.48550/arxiv\.(.+?)(v\d+)?$""")
    private val versionEnd = Regex("""[./-]?(v\d{1,2})$""")
    private val hal = Regex("""\b((?:hal|halshs|tel|inria|cea|pasteur|insu|ineris)-\d{6,9})(v\d+)?\b""", RegexOption.IGNORE_CASE)
    private val doiIn = Regex(DOI)

    /** Kinds a preprint arrives as: CSL's "article" is Zotero's Preprint; a file may also call one a manuscript, a report, a page or nothing. */
    private val loose = setOf("article", "manuscript", "document", "webpage", "report", "post", "post-weblog", "")
    /** Kinds a published version has. */
    private val printed = setOf("article-journal", "paper-conference", "chapter", "book", "article-magazine", "review")

    /** The arXiv number of a work, wherever it is written in it: its DOI, its number, its address, its Extra. With the version it was written with, or "". */
    fun arxiv(csl: Map<String, Any?>): Pair<String, String>? {
        arxivDoi.find(normalDoi(Json.text(csl["DOI"])))?.let { return it.groupValues[1] to it.groupValues[2] }
        val number = Json.text(csl["number"]).trim()
        arxivWritten.find(number)?.let { return it.groupValues[1] to it.groupValues[2] }
        if (Names.fold(Json.text(csl["publisher"]).ifEmpty { Json.text(csl["archive"]) }) == "arxiv") arxivBare.find(number)?.let { return it.groupValues[1] to it.groupValues[2] }
        arxivAddress.find(Json.text(csl["URL"]))?.let { return it.groupValues[1] to it.groupValues[2] }
        for (k in listOf("note", "container-title", "archive_location", "source")) arxivWritten.find(Json.text(csl[k]))?.let { return it.groupValues[1] to it.groupValues[2] }
        return null
    }

    /** Whether [csl] is a preprint, and what says so; null for a work that is none. */
    fun sign(csl: Map<String, Any?>): PreprintSign? {
        val type = Json.text(csl["type"]); val doi = normalDoi(Json.text(csl["DOI"])); val container = Json.text(csl["container-title"])
        val genre = Names.fold(Json.text(csl["genre"])); val saysSo = type == "article" || " preprint" in " $genre" || genre == "working paper" || genre == "e print" || genre == "eprint"
        val byDoi = PreprintServers.byDoi(doi)
        val byContainer = PreprintServers.byName(container)
        val byHolder = sequenceOf("publisher", "archive", "source").firstNotNullOfOrNull { PreprintServers.byName(Json.text(csl[it])) }
        val byHost = PreprintServers.byHost(Json.text(csl["URL"]))
        val ax = arxiv(csl)
        // a journal of its own means it was published there, whatever else the work names: an article with an arXiv number in its Extra is the article
        val journal = container.isNotEmpty() && byContainer == null && type in printed
        if (journal) return null
        // an "article" of a file that names no journal is open to being a preprint, as the plainer kinds are
        val open = type in loose || (container.isEmpty() && type == "article-journal")
        // bioRxiv and medRxiv share their DOIs: which of the two is said by the work's other fields, when it says
        val named = (byContainer ?: byHolder ?: byHost)?.takeIf { byDoi != null && it.doi == byDoi.doi }
        val (server: PreprintServer?, why: String) = when {
            byDoi != null && (!byDoi.needsType || saysSo) -> (named ?: byDoi).let { it to "its DOI is one of ${it.name}'s" + if (named == null && it.doi[0] == "10.1101/") " or medRxiv's" else "" }
            byContainer != null && (!byContainer.needsType || saysSo) -> byContainer to "it is published in ${byContainer.name}"
            byHolder != null && open && (!byHolder.needsType || saysSo) -> byHolder to "it is kept by ${byHolder.name}"
            ax != null && open -> PreprintServers.ALL[0] to "it has an arXiv number"
            saysSo -> (byHolder ?: byHost) to (if (type == "article") "its kind is Preprint" else "it is called a preprint")
            byHost != null && type in loose && container.isEmpty() && !byHost.needsType -> byHost to "its address is at ${byHost.name}"
            else -> return null
        }
        val written = Json.text(csl["version"]).trim().let { v -> if (Regex("""^v?\d{1,2}$""").matches(v)) "v" + v.removePrefix("v") else "" }
        return when {
            server?.name == "arXiv" && ax != null -> PreprintSign(server, ax.first, ax.second.ifEmpty { written }, why)
            server?.name == "HAL" -> hal.find(Json.text(csl["URL"]) + " " + Json.text(csl["number"]))?.let { PreprintSign(server, it.groupValues[1].lowercase(), it.groupValues[2].ifEmpty { written }, why) } ?: PreprintSign(server, doi, written, why)
            else -> { val v = versionEnd.find(doi); PreprintSign(server, if (v == null) doi else doi.substring(0, v.range.first), v?.groupValues?.get(1) ?: written, why) }
        }
    }

    /** The same for a work that came without its CSL item (an entry read from a reference list). */
    fun sign(w: Work): PreprintSign? = sign(csl(w))

    /** A work as the item it would be: a paper with no journal and no publisher of its own is left without a kind. */
    internal fun csl(w: Work): Map<String, Any?> = CslJson.item(w).let { if (w.type.isEmpty() || (w.type == "article" && w.container.isEmpty())) it + ("type" to "") else it }

    // ── the same work, by rule ───────────────────────────────────────────

    /** The longest a paper is taken to wait between its preprint and its publication, in years. Beyond it, two works are not paired by rule. */
    const val SPAN_YEARS = 4

    private val tags = Regex("<[^>]+>")
    /** A title as it is compared: no LaTeX, no markup, folded, without a leading "A", "An" or "The". */
    internal fun title(t: String): String {
        val plain = if ('\\' in t || '{' in t || '$' in t) BibTex.plain(t).replace("$", "") else t
        return Names.fold(tags.replace(plain, " ")).replace(Regex("^(?:a|an|the) "), "").trim()
    }
    /** The title before its subtitle: up to the first colon, question mark, long dash or full stop followed by more words. */
    private fun head(t: String): String = Regex("""\s*(?::|\?|\s[–—-]\s|\.\s)\s*""").find(t.trim())?.let { m -> t.trim().substring(0, m.range.first).takeIf { m.range.last + 1 < t.trim().length } } ?: t

    // words that make two works of one title two works: a reply is not the paper, part 2 is not part 1
    private val marks = listOf("reply", "response", "comment", "comments", "commentary", "erratum", "errata", "correction", "corrigendum", "retraction", "retracted", "addendum", "rejoinder", "rebuttal", "editorial", "abstract", "abstracts", "poster", "supplement", "supplementary", "protocol", "revisited", "update", "updated")
    private val roman = setOf("i", "ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x")
    /** What must be the same in two titles for them to name one work: the words above, every number, and "part II". */
    private fun kind(folded: String): List<String> {
        val w = folded.split(' ').filter { it.isNotEmpty() }
        return (w.filter { it in marks } + w.filter { it.any(Char::isDigit) } + w.filterIndexed { i, x -> x in roman && x != "i" && (i == w.lastIndex || w.getOrNull(i - 1) == "part") } + w.filterIndexed { i, x -> x == "i" && w.getOrNull(i - 1) == "part" }).sorted()
    }

    /** A date as far as the work gives it: the year, and the month where there is one. */
    fun date(csl: Map<String, Any?>): Pair<Int, Int?>? {
        val parts = Json.list(Json.list(Json.obj(csl["issued"])?.get("date-parts")).firstOrNull())
        val y = Json.text(parts.getOrNull(0)).toDoubleOrNull()?.toInt() ?: CslJson.year(csl["issued"]).first ?: return null
        return y to Json.text(parts.getOrNull(1)).toDoubleOrNull()?.toInt()?.takeIf { it in 1..12 }
    }

    private fun dois(text: String): List<String> = doiIn.findAll(text).map { normalDoi(it.value) }.toList()
    private val saysPublished = Regex("""^\s*(?:published as|published in|published version|now published(?: as| in)?|version of record|journal reference|journal ref|journal-ref|is-preprint-of|is preprint of)\s*[:=]\s*(.+)$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val saysPreprint = Regex("""^\s*(?:preprint|preprint of this|preprinted as|has-preprint|has preprint|preprint version)\s*[:=]\s*(.+)$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private fun related(csl: Map<String, Any?>, name: String): List<String> = Json.list(Json.obj(csl["relation"])?.get(name)).mapNotNull { Json.obj(it) }.filter { Json.text(it["id-type"]).let { t -> t.isEmpty() || t.equals("doi", true) } }.map { normalDoi(Json.text(it["id"])) }.filter { it.isNotEmpty() }

    /** What a preprint's own data says of where it was published: DOIs, and words where it gives no DOI ("Nature 590, 12 (2021)"). */
    internal class Said(val dois: Set<String>, val words: String)
    internal fun saidPublished(csl: Map<String, Any?>): Said {
        val lines = saysPublished.findAll(Json.text(csl["note"])).map { it.groupValues[1] }.toList()
        val own = normalDoi(Json.text(csl["DOI"]))
        return Said((related(csl, "is-preprint-of") + lines.flatMap(::dois)).filter { it != own }.toSet(), lines.filter { dois(it).isEmpty() }.joinToString(" "))
    }
    /** What a published work's own data says of its preprint: DOIs and arXiv numbers. */
    internal fun saidPreprint(csl: Map<String, Any?>): Set<String> {
        val lines = saysPreprint.findAll(Json.text(csl["note"])).map { it.groupValues[1] }.toList()
        val own = normalDoi(Json.text(csl["DOI"]))
        return (related(csl, "has-preprint") + lines.flatMap(::dois) + lines.flatMap { l -> arxivWritten.findAll(l).map { "arxiv:" + it.groupValues[1] }.toList() + arxivBare.findAll(l.trim()).map { "arxiv:" + it.groupValues[1] }.toList() }).filter { it != own }.toSet()
    }

    /**
     * Whether [pre], a preprint, and [pub] are one work, and what says so. Strongest first: what the data itself states
     * ([VersionPair.sure]); then by rule, where every one of these holds: the same first author; the same title, or one a
     * few words off, or one with a subtitle the other lacks, and no word in either that makes it another work ("Reply
     * to", "Part 2", an erratum, an abstract); the published one dated in the preprint's year or up to [SPAN_YEARS] years
     * after it, and never before it. Null when nothing says they are.
     */
    fun judge(pre: Placed, sign: PreprintSign, pub: Placed): VersionPair? {
        if (pre.id == pub.id) return null
        val a = pre.work; val b = pub.work; val bDoi = normalDoi(b.doi); val aDoi = normalDoi(a.doi)
        // 1. the data says so
        val said = saidPublished(pre.csl); val back = saidPreprint(pub.csl)
        val stated = when {
            bDoi.isNotEmpty() && bDoi in said.dois -> "the preprint names the article's DOI as where it was published"
            aDoi.isNotEmpty() && aDoi in back -> "the article names the preprint's DOI"
            sign.server?.name == "arXiv" && sign.id.isNotEmpty() && ("arxiv:" + sign.id in back || arxiv(pub.csl)?.first == sign.id) -> "the article carries the preprint's arXiv number"
            // arXiv's own record gives the published DOI in the DOI field of the preprint
            aDoi.isNotEmpty() && aDoi == bDoi && PreprintServers.byDoi(aDoi) == null -> "both carry the same DOI"
            else -> null
        }
        if (stated != null) return VersionPair(pre, pub, true, 100, listOf(stated))
        // 2. by rule
        if (Json.text(pub.csl["type"]).let { it.isNotEmpty() && it !in printed }) return null
        val fa = a.authors.firstOrNull()?.family ?: return null; val fb = b.authors.firstOrNull()?.family ?: return null
        if (!Names.sameFamily(fa, fb)) return null
        val ta = title(a.title); val tb = title(b.title); if (ta.length < 8 || tb.length < 8) return null
        if (kind(ta) != kind(tb)) return null
        if (listOf(Json.text(pub.csl["genre"]), b.container).any { f -> Names.fold(f).split(' ').any { it == "abstract" || it == "abstracts" || it == "poster" || it == "posters" } }) return null
        val ha = title(head(a.title)); val hb = title(head(b.title)); val sim = Names.titleSimilarity(ta, tb)
        val (points, titled) = when {
            ta == tb -> 50 to "same title"
            (ha == tb || hb == ta || ha == hb) && Names.titleWords(if (ha.length <= hb.length) ha else hb).size >= 3 -> 42 to "same title, with a subtitle on one"
            sim >= 0.85 -> 35 to "nearly the same title"
            else -> return null
        }
        val da = date(pre.csl) ?: return null; val db = date(pub.csl) ?: return null
        val months = if (da.second != null && db.second != null) (db.first - da.first) * 12 + (db.second!! - da.second!!) else null
        if (db.first < da.first || db.first - da.first > SPAN_YEARS || (months != null && months < 0)) return null
        val shared = a.authors.count { x -> b.authors.any { y -> Names.sameFamily(x.family, y.family) } }; val most = maxOf(a.authors.size, b.authors.size); val least = minOf(a.authors.size, b.authors.size)
        // lists may differ by a few; a list cut short with "et al." is held against what it has
        if (shared * 2 < least || (points < 50 && shared * 3 < least * 2)) return null
        val who = when { shared == most -> if (most == 1) "the same author" else "the same $most authors"; a.etAl || b.etAl -> "$shared of $least authors listed"; else -> "$shared of $most authors" }
        val apart = when { months != null && months == 0 -> "the same month"; months != null && months < 24 -> "$months month${if (months == 1) "" else "s"} apart"; db.first == da.first -> "the same year"; else -> "${db.first - da.first} year${if (db.first - da.first == 1) "" else "s"} apart" }
        val evidence = arrayListOf(titled, who, apart); var score = points + 30 * shared / most + (20 - 4 * (db.first - da.first))
        if (pub.id in pre.about.related || pre.id in pub.about.related) { evidence += "you have them as related"; score += 15 }
        if (said.words.isNotEmpty() && b.container.isNotEmpty() && Names.titleWords(b.container).let { w -> w.isNotEmpty() && w.all { it in Names.fold(said.words).split(' ') } }) { evidence += "the preprint names ${b.container}"; score += 10 }
        return VersionPair(pre, pub, false, score, evidence)
    }

    /**
     * Every preprint among [works] with its published version among them, the surest first. A preprint has one published
     * version: of several that fit by rule the best is given, and none when two fit equally (the person links by hand).
     * [skip]: pairs not to be given (already linked, or said to be two works).
     */
    fun pairs(works: List<Placed>, skip: (String, String) -> Boolean = { _, _ -> false }): List<VersionPair> {
        val signs = works.map { sign(it.csl) }
        val byFirst = HashMap<String, ArrayList<Int>>(); val byDoi = HashMap<String, ArrayList<Int>>(); val byArxiv = HashMap<String, ArrayList<Int>>(); val saying = ArrayList<Int>()
        for ((i, p) in works.withIndex()) {
            if (signs[i] != null) continue
            p.work.authors.firstOrNull()?.let { byFirst.getOrPut(Names.familyCore(it.family)) { ArrayList() } += i }
            if (p.work.doi.isNotEmpty()) byDoi.getOrPut(normalDoi(p.work.doi)) { ArrayList() } += i
            arxiv(p.csl)?.let { byArxiv.getOrPut(it.first) { ArrayList() } += i }
            if ("relation" in p.csl || saysPreprint.containsMatchIn(Json.text(p.csl["note"]))) saying += i
        }
        val out = ArrayList<VersionPair>()
        for ((i, p) in works.withIndex()) {
            val s = signs[i] ?: continue
            val said = saidPublished(p.csl)
            val near = LinkedHashSet<Int>()
            for (d in said.dois + normalDoi(p.work.doi)) byDoi[d]?.let { near += it }
            if (s.server?.name == "arXiv") byArxiv[s.id]?.let { near += it }
            near += saying
            p.work.authors.firstOrNull()?.let { a -> byFirst[Names.familyCore(a.family)]?.let { near += it } }
            val found = near.filter { !skip(p.id, works[it].id) }.mapNotNull { judge(p, s, works[it]) }.sortedByDescending { it.score }
            val sure = found.filter { it.sure }
            when {
                sure.isNotEmpty() -> out += sure[0]
                found.size == 1 || (found.size > 1 && found[0].score > found[1].score) -> out += found[0]
            }
        }
        return out.sortedWith(compareByDescending<VersionPair> { it.sure }.thenByDescending { it.score })
    }

    /** The same for works that came without an arrangement: a document's own list, a file's works. */
    fun pairsOf(works: List<Work>, source: (Work) -> Map<String, Any?>? = { null }): List<Pair<Work, Work>> {
        val placed = works.mapIndexed { i, w -> Placed((source(w) ?: csl(w)) + ("id" to "w$i"), w, About()) }
        return pairs(placed).filter { it.sure }.map { works[it.preprint.id.substring(1).toInt()] to works[it.published.id.substring(1).toInt()] }
    }

    /** "cited as a bioRxiv preprint (2023); published in Nature Methods (2024)" */
    fun reason(pre: Work, pub: Work, source: Map<String, Any?>? = null): String {
        val s = sign(source ?: csl(pre))
        return "cited as ${s?.server?.name?.let { n -> (if (n[0] in "AEIOUaeio" || n == "SSRN" || n == "HAL") "an " else "a ") + n + " preprint" } ?: "a preprint"}${pre.year?.let { " ($it)" }.orEmpty()}; published${pub.container.takeIf { it.isNotEmpty() }?.let { " in $it" }.orEmpty()}${pub.year?.let { " ($it)" }.orEmpty()}"
    }
}

/** A preprint the library knows the published version of: what a document that cites the preprint is told to cite. */
class Published(val work: Work, /** Why, for the person: "cited as a bioRxiv preprint (2023); published in Nature Methods (2024)". */ val why: String)

/**
 * LIVE CITATIONS OF A PREPRINT, POINTED AT ITS PUBLISHED VERSION. The field stays Zotero's own; only the work in it
 * changes, and everything the person gave the citation stays (its page, the words before and after, names left out).
 * Zotero links a citation to an item of its library by the item's address: where the published work came from Zotero
 * the field carries that address and Zotero knows it; where it did not, the field carries the work itself and Zotero
 * writes the citation from that copy ([Swap.inZotero] false: the person is told to add the work in Zotero).
 * eureferences never writes to Zotero.
 */
class PublishedCites(private val library: ReferenceLibrary) {
    class Swap(val from: Work, val to: Work, val why: String, /** The published work has an address in a Zotero library: Zotero will know it. */ val inZotero: Boolean)

    private class Known(val work: Work, val addresses: List<String>, val to: Published, val item: LiveItem)
    private val preprints: List<Known> = library.works().mapNotNull { w -> library.published(w)?.let { Known(w, library.addresses(w), it, LiveItem.of(w, library)) } }
    val any: Boolean get() = preprints.isNotEmpty()

    private fun known(i: LiveItem): Known? {
        if (i.work == null) return null
        // by its address, as everywhere in a document ([LiveStyle]): a citation is never pointed at another work for being like one
        val at = i.uris.map(ZoteroAddress::plain)
        return preprints.firstOrNull { k -> k.addresses.any { ZoteroAddress.names(it) && it in at } } ?: preprints.firstOrNull { k -> k.addresses.any { !ZoteroAddress.names(it) && it in at } && ZoteroAddress.agree(k.item, i) }
    }

    /** The preprints [c] cites whose published version is known, without changing anything. */
    fun cited(c: LiveCitation): List<Swap> = c.items.mapNotNull { known(it) }.map { swap(it) }
    private fun swap(k: Known) = Swap(k.work, k.to.work, k.to.why, library.addresses(k.to.work).first().startsWith("http://zotero.org/"))

    /** [c] citing the published versions, and what was changed; null when it cites no such preprint. */
    fun of(c: LiveCitation): Pair<LiveCitation, List<Swap>>? {
        val swaps = ArrayList<Swap>(); val items = ArrayList<LiveItem>()
        for (i in c.items) {
            val k = known(i); if (k == null) { items += i; continue }
            val now = LiveItem.of(k.to.work, library).json
            // the published version cited beside its own preprint in one bracket: once is enough, unless this one carries a place or words of its own
            val twice = c.items.any { o -> o !== i && (now["uris"] as? List<*>)?.any { ZoteroAddress.names(it.toString()) && it in o.uris } == true }
            swaps += swap(k)
            if (twice && i.json.keys.none { it in setOf("locator", "prefix", "suffix") }) continue
            items += LiveItem((i.json - setOf("id", "uris", "uri", "itemData")) + now)
        }
        if (swaps.isEmpty()) return null
        return LiveCitation(LinkedHashMap(c.json).also { it["citationItems"] = items.map { i -> i.json } }, items) to swaps
    }
}

/** A preprint's place beside its published version, as it is kept in `arrangement.json` under the preprint's id. */
data class Version(
    /** The published work's id. */
    val of: String,
    /** How the two came to be one: "data" (the works themselves say so), "rule" (proposed by rule, and the person said yes), "hand", "record" (a public record said so, and the person said yes). */
    val how: String = "",
    val at: String = "",
    /** The person cites the preprint of this work on purpose: nothing is proposed for it. */
    val citePreprint: Boolean = false,
    /** Folders and tags the published work got from the preprint when they became one; taken off again when they are split. */
    val gaveFolders: List<String> = emptyList(), val gaveTags: List<String> = emptyList(),
) {
    fun json(): Map<String, Any?> = linkedMapOf<String, Any?>("of" to of).also { if (how.isNotEmpty()) it["how"] = how; if (at.isNotEmpty()) it["at"] = at; if (citePreprint) it["cite"] = "preprint"; if (gaveFolders.isNotEmpty()) it["gave-folders"] = gaveFolders; if (gaveTags.isNotEmpty()) it["gave-tags"] = gaveTags }
    companion object {
        fun of(v: Any?): Version? = Json.obj(v)?.let { o -> Json.text(o["of"]).takeIf { it.isNotEmpty() }?.let { Version(it, Json.text(o["how"]), Json.text(o["at"]), Json.text(o["cite"]) == "preprint", Arrangement.texts(o["gave-folders"]), Arrangement.texts(o["gave-tags"])) } }
        /** Two works the person said are not one, as one word whichever is named first. */
        fun apart(a: String, b: String): String = if (a <= b) "$a\t$b" else "$b\t$a"
    }
}

package com.eumeter.eureferences

import java.io.File

/**
 * THE BROWSER'S CATCH, ANSWERED (docs/EUREFERENCES_CONNECTOR.md §4.6). eubrowser reads a page and fetches; everything
 * else is decided here, and eureferences itself still opens no connection: an address goes out as words, the answer
 * comes back as text.
 *
 * | word | in | out |
 * |---|---|---|
 * | `catch.see` | the page's facts, or `typed` (a selection), or `link` (an address) | the work(s) found: identifiers, what the page alone gives, whether the library has it |
 * | `catch.asks` | a work as seen, `search`, the sources switched `off` | the addresses that would be asked, each with its source's name and what it carries |
 * | `catch.read` | the same and the `answers` by address | `more` addresses a source needs next; or the merged work, every field with its source and what others say, the news, what was asked |
 * | `catch.have` | a work | whether the library holds it, and where |
 * | `catch.places` | nothing | folders in the person's order, tags, the kinds of work |
 * | `catch.save` | the work as the person left it, folder, tags, a PDF's path | saved, with a token to undo by; or "already yours" |
 * | `catch.undo` | the token | undone |
 *
 * The library ([dir], the window's own) is READ here. It is written only by `catch.save` and `catch.undo`, and those go
 * to the open window first ([window]) so that one file never has two writers; only with the window closed does this
 * write, by [save] (the library's own safe write).
 */
class CatchDesk(
    private val dir: File,
    private val save: (File, String) -> Unit,
    private val sources: List<RecordSource> = CatchSources.all(),
    /** The open window's answer to a save or an undo; null when no window is open. */
    private val window: ((Map<String, Any?>) -> Map<String, Any?>?)? = null,
    /** The words of a PDF's first pages, where they can be read (the family's PDF reading); null when not. */
    private val firstPages: ((File) -> String?)? = null,
    private val now: () -> String = { java.time.Instant.now().toString().substringBefore('.').removeSuffix("Z") + "Z" },
) {
    private var stamp = -1L
    private var shelf: Shelf? = null
    private var problem: String? = null
    private var index: CatchSave.Index? = null

    private fun stampNow() = listOf("library.json", "arrangement.json", "bin.json").map { File(dir, it) }.fold(0L) { n, f -> n * 31 + if (f.exists()) f.lastModified() xor f.length() else 0L }
    /** The library as it stands on disk now; read again only when its files changed. */
    private fun library(write: Boolean = false): Shelf? {
        val s = stampNow()
        if (s != stamp || shelf == null) {
            stamp = s; index = null
            try { shelf = Shelf(dir, save); problem = null } catch (e: Shelf.Damaged) { shelf = null; problem = e.message }
        }
        return shelf
    }

    fun answer(req: Map<String, Any?>): Map<String, Any?> = try {
        when (val op = Json.text(req["op"])) {
            "hello" -> ok("app" to "eureferences", "catch" to 1, "sources" to sources.map { linkedMapOf("name" to it.name, "host" to it.host, "about" to it.about, "sends" to it.sends) })
            "catch.see" -> see(req)
            "catch.asks" -> ok("asks" to CatchRecords.asks(seen(req), req["search"] == true, off(req), sources).map { it.json() })
            "catch.read" -> read(req)
            "catch.have" -> ok("have" to have(seen(req).item))
            "catch.places" -> places()
            "catch.save", "catch.undo" -> {
                val there = if (op == "catch.undo" && !Json.text(req["token"]).startsWith("w")) null else window?.invoke(req)
                there?.let { it + ("window" to true) } ?: run {
                    if (Json.text(req["token"]).startsWith("w")) return@run mapOf("ok" to false, "error" to "eureferences was closed since. Open it and delete the work there.")
                    val s = library(write = true) ?: return@run mapOf("ok" to false, "error" to (problem ?: "The library could not be opened."))
                    // what is written here is this Shelf's own: it stays the one in hand (an undo needs the very state it
                    // left), and the files are read again only when someone else changed them
                    CatchSave.answer(s, req, dir, now(), "h", firstPages).also { stamp = stampNow(); index = null }
                }
            }
            else -> mapOf("ok" to false, "error" to "unknown")
        }
    } catch (e: Exception) {
        mapOf("ok" to false, "error" to "Something went wrong in eureferences itself (${e.javaClass.simpleName}${e.message?.let { ": $it" }.orEmpty()}).")
    }

    private fun ok(vararg more: Pair<String, Any?>): Map<String, Any?> = linkedMapOf<String, Any?>("ok" to true).also { it.putAll(more) }
    private fun off(req: Map<String, Any?>): Set<String> = Json.list(req["off"]).map { Json.text(it) }.toSet()

    /** The work a request speaks of: as `catch.see` gave it back ("work"), or seen afresh. */
    private fun seen(req: Map<String, Any?>): Catch.Seen {
        Json.obj(req["work"])?.let { w -> return Catch.Seen(Catch.Ids.of(w["ids"]), Json.text(w["idFrom"]), LiveField.strings(Json.obj(w["item"]) ?: emptyMap<String, Any?>()), null, Json.list(w["keywords"]).map { Json.text(it) }, emptyList(), w["scholarly"] == true) }
        return all(req).firstOrNull() ?: Catch.Seen(Catch.Ids(), "", mapOf("type" to "webpage"), null, emptyList(), emptyList(), false)
    }
    private fun all(req: Map<String, Any?>): List<Catch.Seen> = when {
        req["typed"] != null -> Catch.typed(Json.text(req["typed"]).take(20_000))
        req["link"] != null -> Catch.typed(Json.text(req["link"]).take(2_000))
        else -> listOf(Catch.see(Json.obj(req["facts"]) ?: emptyMap<String, Any?>()))
    }

    private fun see(req: Map<String, Any?>): Map<String, Any?> {
        val l = all(req)
        return ok("works" to l.take(1).map { s ->
            val m = CatchMerge.merge(listOf(CatchMerge.From(if (req["facts"] != null) CatchMerge.PAGE else "what you selected", s.item)))
            linkedMapOf("ids" to s.ids.json(), "idFrom" to s.idFrom, "names" to s.names, "scholarly" to s.scholarly, "item" to s.item, "keywords" to s.keywords,
                "view" to CatchSave.view(m), "have" to have(s.item), "pdf" to s.pdf?.let { mapOf("address" to it.address, "says" to it.says) }, "onPage" to s.onPage.take(12), "onPageCount" to s.onPage.size,
                "canAsk" to CatchRecords.asks(s, false, off(req), sources).map { it.json() }, "canSearch" to (!s.ids.any && Json.text(s.item["title"]).length >= 8 && sources.any { it.name !in off(req) }))
        }, "left" to (l.size - 1).coerceAtLeast(0), "problem" to problem)
    }

    private fun read(req: Map<String, Any?>): Map<String, Any?> {
        val s = seen(req)
        val answers = Json.obj(req["answers"])?.entries?.associate { (k, v) -> k.toString() to Json.obj(v).let { o -> CatchRecords.Answer(Json.text(o?.get("status")).toIntOrNull() ?: 0, Json.text(o?.get("text")), Json.text(o?.get("wait"))) } } ?: emptyMap()
        val r = CatchRecords.read(s, req["search"] == true, off(req), sources, answers)
        if (r.more.isNotEmpty()) return ok("more" to r.more.map { it.json() })
        // a work found by its words is a candidate, shown with what it would change, until the person says it is the one
        val take = Json.text(req["take"])
        val candidate = r.found.firstOrNull()?.takeIf { !s.ids.any && take != it.source.name }
        val records = if (candidate != null) emptyList() else r.found.map { CatchMerge.From(it.source.name, it.item) }
        val m = CatchMerge.merge(records + CatchMerge.From(if (s.idFrom == "what you selected" || s.idFrom.isEmpty() && s.item["URL"] == null && !s.scholarly) "what you selected" else CatchMerge.PAGE, s.item))
        val news = ArrayList(r.news)
        if (m.clash) news.add(0, CatchRecords.News("clash", "The sources name different DOIs (${m.others["DOI"].orEmpty().joinToString(", ") { it.text + ", " + it.from }}): this may not be one work. Look before saving.", ""))
        return ok("item" to m.item, "view" to CatchSave.view(m), "have" to have(m.item), "news" to news.map { linkedMapOf("kind" to it.kind, "text" to it.text, "doi" to it.doi) },
            "asked" to r.asked.map { it.json() }, "said" to r.said, "keywords" to s.keywords,
            "candidate" to candidate?.let { c -> linkedMapOf("source" to c.source.name, "label" to c.work.label(), "doi" to c.work.doi,
                "differences" to Compare.differences(s.work, c.work).map { d -> linkedMapOf("label" to OnlineCheck.label(d.field), "old" to d.old, "new" to d.new, "why" to d.reason) }) })
    }

    private fun have(item: Map<String, Any?>): Map<String, Any?>? {
        val s = library() ?: return null
        val i = (index ?: CatchSave.Index(s).also { index = it }).find(item) ?: return null
        return CatchSave.where(s, i)
    }

    private fun places(): Map<String, Any?> {
        val s = library() ?: return mapOf("ok" to false, "error" to (problem ?: "The library could not be opened."))
        val a = s.arrangement
        val uses = HashMap<String, Int>(); for (x in a.about.values) for (t in x.tags) uses[t.name] = (uses[t.name] ?: 0) + 1
        // the person's own order first (the tags they gave a colour), then the most used
        val tags = (a.colours.keys.filter { it in uses } + uses.entries.sortedByDescending { it.value }.map { it.key }).distinct().take(80)
        return ok("folders" to a.tree().filter { it.first.find == null }.map { (f, d) -> linkedMapOf("id" to f.id, "name" to f.name, "depth" to d, "path" to a.path(f.id).joinToString(" › ")) },
            "tags" to tags.map { linkedMapOf("name" to it, "colour" to a.colours[it]) }, "kinds" to Fields.kinds.map { linkedMapOf("type" to it.type, "label" to it.label) }, "works" to s.size)
    }
}

/** The public records the catch may name. One more record is one more line here, and one more host in eubrowser's own list. */
object CatchSources {
    /** [crossref]: another address only in tests (a stand-in on this computer). */
    /**
     * [openLibrary]: null leaves the record of books out, which is how it stands until eubrowser has openlibrary.org in its
     * own list of hosts and says so (`-Deureferences.catch.openlibrary=`, empty for the real address); a page that names a
     * book by its ISBN is then asked about there.
     */
    fun all(crossref: String? = null, pubmed: String? = null, openLibrary: String? = null): List<RecordSource> =
        listOf(if (crossref.isNullOrEmpty()) CrossrefSource() else CrossrefSource(crossref), if (pubmed.isNullOrEmpty()) PubMedSource() else PubMedSource(pubmed)) +
            listOfNotNull(openLibrary?.let { if (it.isEmpty()) OpenLibrarySource() else OpenLibrarySource(it) })
}

/**
 * WHAT IS ASKED OF A PUBLIC RECORD, AND HOW ITS ANSWER READS, without a connection: [asks] says the addresses, eubrowser
 * fetches them when the person presses, [read] reads the answers with each record's own reader ([RecordSource.lookup]).
 * A record that answers in two steps (PubMed: numbers, then the works behind them) says so by asking for an address that
 * is not among the answers yet: that comes back as [Read.more] and is fetched next.
 */
object CatchRecords {
    class Ask(val source: RecordSource, val address: String, val carries: String) {
        fun json(): Map<String, Any?> = linkedMapOf("source" to source.name, "host" to source.host, "address" to address, "carries" to carries, "sends" to source.sends)
    }
    class Answer(val status: Int, val text: String, /** How long the service asked us to wait, as it said it. */ val wait: String = "")
    class Found(val source: RecordSource, val work: Work, val item: Map<String, Any?>)
    class News(val kind: String, val text: String, val doi: String)
    class Read(val found: List<Found>, val more: List<Ask>, val asked: List<Ask>, val said: List<String>, val news: List<News>)

    private class Need(val address: String) : RuntimeException()
    private class Refused(val status: Int, val wait: String) : RuntimeException()

    /** [address] is [source]'s own: nothing else is ever asked in its name. */
    private fun own(source: RecordSource, address: String): Boolean = runCatching { java.net.URI(address).let { (it.scheme == "https" || it.scheme == "http" && it.host == "127.0.0.1") && it.host + (if (it.port > 0 && it.port != 443) ":${it.port}" else "") == source.host } }.getOrDefault(false)

    private fun carries(first: Boolean, byDoi: Boolean, source: RecordSource) = when {
        source.idName == "ISBN" -> "the ISBN"
        !first -> "what ${source.name} answered first: its own numbers for the work"
        byDoi -> "the DOI"
        else -> "words of the title, the first author's family name and the year"
    }

    /** The first address each record would be asked: by the DOI when there is one, by the work's words only when [search] was asked for. */
    fun asks(s: Catch.Seen, search: Boolean, off: Set<String>, sources: List<RecordSource>): List<Ask> {
        val w = s.work
        // a page that names a book by its ISBN and no DOI: the records that answer by ISBN are asked for that edition
        val isbn = if (w.doi.isEmpty()) Isbn.read(s.ids.isbn) else null
        val books = if (isbn == null) emptyList() else sources.filter { it.name !in off }.mapNotNull { src -> src.idAddress(isbn)?.takeIf { own(src, it) }?.let { Ask(src, it, "the ISBN") } }
        if (w.doi.isEmpty() && !(search && w.title.isNotEmpty())) return books
        return books + sources.filter { src -> src.name !in off && books.none { it.source === src } }.mapNotNull { src -> src.asks(w).firstOrNull()?.takeIf { own(src, it) }?.let { Ask(src, it, carries(true, w.doi.isNotEmpty(), src)) } }
    }

    fun read(s: Catch.Seen, search: Boolean, off: Set<String>, sources: List<RecordSource>, answers: Map<String, Answer>): Read {
        val mine = s.work; val byDoi = mine.doi.isNotEmpty()
        val found = ArrayList<Found>(); val more = ArrayList<Ask>(); val asked = ArrayList<Ask>(); val said = ArrayList<String>(); val news = ArrayList<News>()
        // "has no record of it": said only when no record has it. PubMed keeps one field's journals, and its silence about a
        // work Crossref knows is not news (the line that says who was asked still names it).
        val none = ArrayList<String>()
        val isbn = if (byDoi) null else Isbn.read(s.ids.isbn)
        if (!byDoi && isbn == null && !(search && mine.title.isNotEmpty())) return Read(found, more, asked, said, news)
        for (src in sources) {
            if (src.name in off) continue
            val byIsbn = isbn?.let { src.idAddress(it) }
            if (byIsbn == null && !byDoi && !(search && mine.title.isNotEmpty())) continue
            val first = byIsbn ?: src.asks(mine).firstOrNull() ?: continue
            val sent = ArrayList<String>()
            try {
                if (byIsbn != null) {
                    if (!own(src, byIsbn)) throw java.io.IOException("an address that is not ${src.name}'s was left unasked")
                    val x = answers[byIsbn] ?: throw Need(byIsbn)
                    sent += byIsbn; asked += Ask(src, byIsbn, "the ISBN")
                    val got = src.byId(isbn!!) { when (x.status) { 200 -> x.text; 404 -> null; 0 -> throw java.net.ConnectException(); else -> throw Refused(x.status, x.wait) } }
                    if (got == null) none += "${src.name} has no record of ISBN $isbn." else found += Found(src, got.work, item(src, got.work, emptyList(), news) + got.more)
                    continue
                }
                val lookup = src.lookup { a ->
                    if (!own(src, a)) throw java.io.IOException("an address that is not ${src.name}'s was left unasked")
                    val x = answers[a] ?: throw Need(a)
                    if (a !in sent) { sent += a; asked += Ask(src, a, carries(a == first, byDoi, src)) }
                    when (x.status) { 200 -> x.text; 404 -> null; 0 -> throw java.net.ConnectException(); else -> throw Refused(x.status, x.wait) }
                }
                val record = if (byDoi) lookup.byDoi(mine.doi) else Compare.find(mine, lookup)
                when {
                    record == null -> none += if (byDoi) "${src.name} has no record of ${mine.doi}." else "${src.name} has no one work it is sure is this one."
                    byDoi && record.doi.isNotEmpty() && normalDoi(record.doi) != normalDoi(mine.doi) -> said += "${src.name} answered with another work (${record.doi}); it was left out."
                    else -> { val raw = sent.mapNotNull { answers[it]?.takeIf { x -> x.status == 200 }?.text }; found += Found(src, record, item(src, record, raw, news)) }
                }
            } catch (e: Need) {
                if (own(src, e.address)) more += Ask(src, e.address, carries(e.address == first, byDoi, src))
            } catch (e: Refused) {
                val others = found.firstOrNull()?.let { " The record shown is ${it.source.name}'s." }.orEmpty()
                said += if (e.status == 429 || e.status == 503) "${src.name} asked us to wait${e.wait.toIntOrNull()?.let { " $it seconds" }.orEmpty()}.$others" else "${src.name} answered ${e.status} and gave no record."
            } catch (e: java.net.ConnectException) { said += "${src.name} could not be reached. Is this computer online?" }
            catch (e: Json.Bad) { said += "${src.name}'s answer could not be read (${e.message})." }
            catch (e: Exception) { said += "${src.name} could not be asked: ${e.message ?: e.javaClass.simpleName}." }
        }
        // with nothing found yet a wait is told plainly; the sentence about whose record is shown is put right once all are read
        if (found.isEmpty() && more.isEmpty()) said.addAll(0, none)
        return Read(found, more, asked, said.map { t -> if (" asked us to wait" in t && "The record shown" !in t && found.isNotEmpty()) "$t The record shown is ${found.first().source.name}'s." else t }, news)
    }

    private val markup = Regex("<[^>]+>")
    private fun day(v: Any?): String = CslDate.show(Json.obj(v)?.let { o -> mapOf("date-parts" to o["date-parts"]) })

    /** [record] as a CSL item, with what the record's own answer says beyond a [Work]: Crossref's summary, exact date, short journal name, ISSN, kind, and its news. */
    private fun item(src: RecordSource, record: Work, raw: List<String>, news: MutableList<News>): Map<String, Any?> {
        val o = LinkedHashMap(CslJson.item(record)); o.remove("id"); o.remove("citation-key")
        if (o["type"] == "document" && Fields.known(record.type)) o["type"] = record.type
        val doi = normalDoi(record.doi)
        for (text in raw) {
            val root = runCatching { Json.obj(Json.parse(text)) }.getOrNull() ?: continue
            when (src.name) {
                "Crossref" -> {
                    val message = Json.obj(root["message"]) ?: continue
                    val m = if (message["DOI"] != null) message else Json.list(message["items"]).mapNotNull { Json.obj(it) }.firstOrNull { normalDoi(Json.text(it["DOI"])) == doi } ?: continue
                    if (normalDoi(Json.text(m["DOI"])) != doi) continue
                    crossref(m, o, news)
                }
                "PubMed" -> {
                    val result = Json.obj(root["result"]) ?: continue
                    for ((uid, v) in result) { val m = Json.obj(v) ?: continue
                        val ids = Json.list(m["articleids"]).mapNotNull { Json.obj(it) }.associate { Json.text(it["idtype"]) to Json.text(it["value"]) }
                        if (normalDoi(ids["doi"].orEmpty()) != doi || doi.isEmpty()) continue
                        o["PMID"] = uid.toString(); ids["pmc"]?.takeIf { it.startsWith("PMC") }?.let { o["PMCID"] = it }
                        Json.text(m["source"]).takeIf { it.isNotEmpty() && it != Json.text(m["fulljournalname"]) }?.let { o["container-title-short"] = it }
                        if (Json.list(m["pubtype"]).any { Json.text(it) == "Retracted Publication" }) news += News("retracted", "Retracted (PubMed).", "")
                    }
                }
            }
        }
        return o
    }

    private fun crossref(m: Map<*, *>, o: MutableMap<String, Any?>, news: MutableList<News>) {
        when (Json.text(m["type"])) {
            "journal-article" -> "article-journal"; "proceedings-article" -> "paper-conference"; "book-chapter", "book-section", "book-part" -> "chapter"; "posted-content" -> "article"
            "dissertation" -> "thesis"; "monograph", "book", "edited-book", "reference-book" -> "book"; "report" -> "report"; "dataset" -> "dataset"; else -> null
        }?.let { o["type"] = it }
        Json.text(m["abstract"]).takeIf { it.isNotBlank() }?.let { a ->
            // JATS: a section's heading stays as its first words, a paragraph ends a line; the tags themselves go
            val t = a.replace(Regex("""</jats:title>\s*"""), ": ").replace(Regex("""</jats:p>\s*|</jats:sec>\s*"""), "\n").let { markup.replace(it, "") }.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
            o["abstract"] = t.removePrefix("Abstract: ").removePrefix("Abstract\n").take(20_000)
        }
        Json.text(m["short-container-title"]).takeIf { it.isNotEmpty() && it != Json.text(m["container-title"]) }?.let { o["container-title-short"] = it }
        Json.list(m["ISSN"]).map { Json.text(it) }.filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }?.let { o["ISSN"] = it.joinToString(", ") }
        Json.list(m["ISBN"]).map { Json.text(it) }.firstOrNull { it.isNotEmpty() }?.let { o["ISBN"] = it }
        Json.text(m["language"]).takeIf { it.isNotEmpty() }?.let { o["language"] = it }
        // with a volume or an issue the issue's date is the date; without, the day it went online, and it is said to be in no issue yet
        fun parts(k: String) = Json.obj(m[k])?.let { CslDate.parts(mapOf("date-parts" to it["date-parts"])).firstOrNull() }?.takeIf { it.isNotEmpty() }
        val print = parts("published-print"); val online = parts("published-online")
        val inIssue = Json.text(m["volume"]).isNotEmpty() || Json.text(m["issue"]).isNotEmpty()
        (print ?: parts("published") ?: parts("issued") ?: online)?.let { d -> o["issued"] = mapOf("date-parts" to listOf(d.map { it.toDouble() })) }
        if (print != null && online != null && print[0] != online[0]) news += News("dates", "Online in ${online[0]}, in print in ${print[0]} (Crossref). The date kept is the issue's.", "")
        else if (!inIssue && Json.text(m["type"]) == "journal-article" && print == null) news += News("early", "Not yet in an issue: the date is the day it went online (Crossref). Check again later for its volume and pages.", "")
        for (u in Json.list(m["updated-by"]).mapNotNull { Json.obj(it) }) {
            val on = day(u["updated"]).let { if (it.isEmpty()) "" else " $it" }; val d = bareDoi(Json.text(u["DOI"]))
            when (Json.text(u["type"]).lowercase().replace('-', '_')) {
                "retraction", "withdrawal", "removal" -> news += News("retracted", "Retracted$on (Crossref).", d)
                "expression_of_concern" -> news += News("concern", "An expression of concern was published$on (Crossref).", d)
                "correction", "erratum", "corrigendum" -> news += News("corrected", "Corrected$on (Crossref).", d)
            }
        }
        val since = Json.list(Json.obj(m["relation"])?.get("is-preprint-of")).mapNotNull { Json.obj(it) }.firstOrNull { Json.text(it["id-type"]) == "doi" }?.let { bareDoi(Json.text(it["id"])) }
        if (!since.isNullOrEmpty()) news += News("published", "Published since as $since (Crossref).", since)
    }
}

/**
 * KEEPING WHAT WAS CAUGHT. One piece of code for both writers: the open window ([Shelf] of its Store, on its own thread)
 * and, with the window closed, the helper. Each save is one change that `catch.undo` takes back whole, the PDF with it.
 */
object CatchSave {
    /** Where each field came from, kept with the work in its CSL item's `custom` (beside eureferences' own marks, which [Shelf] writes whole). */
    const val SOURCES = "eureferences-sources"
    private class Done(val change: Shelf.Change, val file: File?, /** The id of a work this save added; null when it only arranged one there was. */ val fresh: String? = null)
    private val done = java.util.Collections.synchronizedMap(LinkedHashMap<String, Done>())

    /** The library's works by what tells one from another, made once for a library as it stands. */
    class Index(s: Shelf) {
        private val doi = HashMap<String, Shelf.Item>(); private val pmid = HashMap<String, Shelf.Item>(); private val number = HashMap<String, Shelf.Item>(); private val title = HashMap<String, ArrayList<Shelf.Item>>()
        init {
            for (i in s.all().reversed()) {
                if (i.work.doi.isNotEmpty()) doi.getOrPut(normalDoi(i.work.doi)) { i }
                Json.text(i.csl["PMID"]).takeIf { it.isNotEmpty() }?.let { pmid.getOrPut(it) { i } }
                Json.text(i.csl["number"]).takeIf { it.startsWith("arXiv:") }?.let { number.getOrPut(it) { i } }
                Names.fold(i.work.title).takeIf { it.length >= 8 }?.let { title.getOrPut(it) { ArrayList() } += i }
            }
        }
        /** The work of the library that is [item]: by an identifier, else by title, year and first author together. */
        fun find(item: Map<String, Any?>): Shelf.Item? {
            val w = CslJson.works(listOf(item)).first()
            if (w.doi.isNotEmpty()) doi[normalDoi(w.doi)]?.let { return it }
            Json.text(item["PMID"]).takeIf { it.isNotEmpty() }?.let { p -> pmid[p]?.let { return it } }
            Json.text(item["number"]).takeIf { it.startsWith("arXiv:") }?.let { n -> number[n]?.let { return it } }
            return title[Names.fold(w.title)]?.firstOrNull { i -> val o = i.work
                !(o.doi.isNotEmpty() && w.doi.isNotEmpty()) && (o.year == null || w.year == null || kotlin.math.abs(o.year - w.year) <= 1) &&
                    (o.authors.isEmpty() || w.authors.isEmpty() || Names.sameFamily(o.authors[0].family, w.authors[0].family)) }
        }
    }

    fun where(s: Shelf, i: Shelf.Item): Map<String, Any?> {
        val a = s.arrangement; val x = a.of(i.id)
        return linkedMapOf("id" to i.id, "label" to i.work.label(), "folders" to x.folders.filter { a.folder(it) != null }.map { a.path(it).joinToString(" › ") }, "folderIds" to x.folders,
            "tags" to x.tags.map { it.name }, "files" to x.files.size, "pdf" to x.files.any { it.name.endsWith(".pdf", ignoreCase = true) })
    }

    /** The work as rows for a person: each field's word, its text, where it came from and what others say. */
    fun view(m: CatchMerge.Merged): List<Map<String, Any?>> {
        val type = Json.text(m.item["type"]).ifEmpty { "document" }
        val always = setOf("title", "author", "issued") + (if (type.startsWith("article-") || type == "chapter" || type == "paper-conference") setOf("container-title") else emptySet())
        return Fields.of(m.item).filter { it != "type" && (it in always || m.item[it] != null) }.distinct().map { k ->
            val f = Fields.field(k)
            linkedMapOf("key" to k, "label" to Fields.label(type, k), "text" to Fields.show(k, m.item[k]), "from" to m.from[k].orEmpty(), "long" to (f.kind == Fields.Is.LONG), "names" to (f.kind == Fields.Is.NAMES),
                "others" to m.others[k].orEmpty().map { mapOf("text" to it.text, "from" to it.from) })
        }
    }

    fun answer(s: Shelf, req: Map<String, Any?>, dir: File, now: String, prefix: String, firstPages: ((File) -> String?)? = null): Map<String, Any?> =
        if (Json.text(req["op"]) == "catch.undo") undo(s, Json.text(req["token"])) else save(s, req, dir, now, prefix, firstPages)

    private fun undo(s: Shelf, token: String): Map<String, Any?> {
        val d = done.remove(token) ?: return mapOf("ok" to false, "error" to "That can no longer be taken back here. The work is in the library: delete it there.")
        s.undo(d.change)
        // the library was changed by someone else since (its window opened and wrote): what is there now is not taken away
        if (d.fresh != null && s.item(d.fresh) != null) return mapOf("ok" to false, "error" to "The library changed since, so it was not taken back. The work is in the library: delete it there.")
        d.file?.delete()
        return mapOf("ok" to true)
    }

    /** Why [f] is not kept as [title]'s PDF, or null when it is. */
    fun refused(f: File, title: String, firstPages: ((File) -> String?)?): String? {
        if (!f.isFile || f.length() < 5) return "nothing arrived"
        val head = f.inputStream().use { it.readNBytes(1024) }
        if (String(head, Charsets.ISO_8859_1).indexOf("%PDF-") !in 0..1000) return "what the site sent is not a PDF (a sign-in page, perhaps). Open the PDF in a tab and press the button there"
        val words = Names.titleWords(title); if (words.size < 3 || firstPages == null) return null
        val text = runCatching { firstPages(f) }.getOrNull()?.let { " " + Names.fold(it) + " " } ?: return null
        // a scan has no words to read: nothing can be said against it
        if (text.count { it.isLetter() } < 200) return null
        // (a PDF's letters come without reliable spaces: the words are looked for in the text run together)
        val flat = text.replace(" ", "")
        return if (words.count { it in flat } * 10 >= words.size * 6) null else "its first pages do not carry this work's title: it looks like another work's PDF"
    }

    private fun fileName(w: Work): String {
        val who = w.authors.firstOrNull()?.family.orEmpty(); val t = w.title.split(Regex("\\s+")).take(6).joinToString(" ")
        return listOf(who, w.year?.toString().orEmpty(), t).filter { it.isNotEmpty() }.joinToString(" ").replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "").replace(Regex("\\s+"), " ").trim().take(90).ifEmpty { "work" }
    }

    private fun save(s: Shelf, req: Map<String, Any?>, dir: File, now: String, prefix: String, firstPages: ((File) -> String?)?): Map<String, Any?> {
        val texts = Json.obj(req["texts"])?.entries?.associate { it.key.toString() to Json.text(it.value) } ?: emptyMap()
        val type = Json.text(req["type"]).ifEmpty { "document" }
        val into = Json.text(req["into"]).ifEmpty { null }
        val folder = Json.text(req["folder"]).takeIf { f -> s.arrangement.folder(f)?.let { it.find == null } == true }.orEmpty()
        val tags = Json.list(req["tags"]).map { Json.text(it).trim() }.filter { it.isNotEmpty() }.distinct()
        var csl: Map<String, Any?> = emptyMap()
        if (into == null) {
            Fields.wrong(texts)?.let { return mapOf("ok" to false, "error" to it) }
            val base = LiveField.strings(Json.obj(req["item"]) ?: emptyMap<String, Any?>()) - "id" - "custom"
            csl = Fields.keep(base, type, texts)
            val from = Json.obj(req["from"])?.entries?.associate { it.key.toString() to Json.text(it.value) }?.filter { it.value.isNotEmpty() && csl[it.key] != null }.orEmpty()
            if (from.isNotEmpty()) csl = csl + ("custom" to mapOf(SOURCES to from))
            Index(s).find(csl)?.let { return linkedMapOf("ok" to false, "already" to where(s, it)) }
        } else if (s.item(into) == null) return mapOf("ok" to false, "error" to "That work is no longer in the library.")
        val work = if (into == null) CslJson.works(listOf(csl)).first() else s.item(into)!!.work

        // the PDF: checked, then kept beside the library under a name a person can read
        var kept: File? = null; var fileSaid: String? = null
        Json.obj(req["file"])?.let { f ->
            val got = File(Json.text(f["path"]))
            val why = refused(got, work.title, firstPages)
            if (why != null) { fileSaid = "The PDF was not kept: $why."; got.delete() }
            else {
                val home = File(dir, "pdfs").also { it.mkdirs() }
                val name = fileName(work)
                val to = generateSequence(0) { it + 1 }.map { File(home, name + (if (it == 0) "" else " ($it)") + ".pdf") }.first { !it.exists() }
                java.nio.file.Files.move(got.toPath(), to.toPath()); kept = to
            }
        }
        val linked = listOfNotNull(kept?.let { Linked(it.absolutePath, it.name) })
        val change: Shelf.Change; val id: String
        if (into != null) {
            id = into
            change = s.arrange { a -> val x = a.of(id); a.with(id, x.copy(folders = (x.folders + listOfNotNull(folder.ifEmpty { null })).distinct(), tags = x.tags + tags.filter { !x.tagged(it) }.map { Tag(it) }, files = x.files + linked)) }
        } else {
            val brought = s.bringIn(Gathered(listOf(Gathered.One(csl, "", tags = tags.map { Tag(it) }, files = linked))), now, again = true, into = folder)
            val c = brought.change
            if (brought.added != 1 || c == null) { kept?.delete(); return mapOf("ok" to false, "error" to "It was not added: ${brought.words()}") }
            change = c; id = s.all().first().id
        }
        val token = prefix + "-" + s.newId("") { it in done }
        done[token] = Done(change, kept, id.takeIf { into == null }); while (done.size > 40) done.remove(done.keys.first())
        return linkedMapOf("ok" to true, "id" to id, "token" to token, "label" to work.label(), "where" to (if (folder.isEmpty()) "" else s.arrangement.path(folder).joinToString(" › ")),
            "file" to kept?.name, "fileSaid" to fileSaid, "nothing" to change.nothing)
    }
}

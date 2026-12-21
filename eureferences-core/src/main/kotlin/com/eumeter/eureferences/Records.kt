package com.eumeter.eureferences

// The JVM side of checking against a public record (Lookup.kt holds the comparing, which the add-ons compile too).

/**
 * A PUBLIC RECORD OF WORKS THAT CAN BE ASKED, when the person asks and never otherwise (docs/EUREFERENCES.md "Check
 * online"). One more record (PubMed, OpenAlex, DataCite, a national library) is one more of these: it says who it is,
 * what would be sent for a work, and how its answer reads. Nothing here opens a connection but [get].
 */
interface RecordSource {
    val name: String
    /** The one host every request goes to, as the person can check for themselves. */
    val host: String
    val about: String
    /** What goes with every request beside its address, in words. */
    val sends: String
    /** The addresses that would be asked about [w], in the order they are tried; the later ones only when the first finds nothing. Empty: there is nothing to ask it about this work. */
    fun asks(w: Work): List<String>
    fun lookup(fetch: (String) -> String?): WorkLookup
    /** The one place a request leaves the program: the body of the answer, null for "not found". */
    fun get(address: String): String?
    /** How it answers, where that is more than one address for a work; said on the page before anything is sent. */
    val steps: String get() = ""
    /** What this record calls the identifier it can be asked by ("DOI", "PubMed number"). */
    val idName: String
    /** The one address asked for a typed identifier of this record's; null when what is typed is none. Opens nothing. */
    fun idAddress(typed: String): String?
    /** The one work with that identifier, and what else the record says that a [Work] has no place for (CSL names: "PMID"). */
    fun byId(typed: String, fetch: (String) -> String? = ::get): Found?
    class Found(val work: Work, val more: Map<String, String> = emptyMap())
}

/** Crossref, the registry publishers file their DOIs with. [base] is another address only in tests (a stand-in on this computer). */
class CrossrefSource(val base: String = CrossrefLookup.BASE) : RecordSource {
    override val name = "Crossref"
    override val host: String = java.net.URI.create(base).let { it.host + if (it.port > 0 && it.port != 443) ":${it.port}" else "" }
    override val about = "The registry publishers file their DOIs with: journal articles, books, chapters, conference papers, reports."
    override val sends = "The address above, and that the program asking is called “eureferences”. No name, no account, no cookie, nothing else of your library."
    override fun asks(w: Work): List<String> = listOfNotNull(
        w.doi.takeIf { it.isNotEmpty() }?.let { CrossrefLookup.doiAddress(it, base) },
        w.title.takeIf { it.isNotEmpty() }?.let { CrossrefLookup.searchAddress(it, w.authors.firstOrNull()?.family.orEmpty(), w.year, base = base) })
    override fun lookup(fetch: (String) -> String?): WorkLookup = CrossrefLookup(base, fetch)
    override fun get(address: String): String? { require(address.startsWith(base)) { "not ${name}'s address: $address" }; return CrossrefLookup.get(address) }
    override val idName = "DOI"
    override fun idAddress(typed: String): String? = if (OnlineCheck.isDoi(typed)) CrossrefLookup.doiAddress(typed, base) else null
    override fun byId(typed: String, fetch: (String) -> String?): RecordSource.Found? = if (OnlineCheck.isDoi(typed)) CrossrefLookup(base, fetch).byDoi(typed)?.let { RecordSource.Found(it) } else null
}

object OnlineCheck {
    /** What asking came to for one work: what was really sent, the record found (null: the source has none it is sure of), and what it would change. */
    class Result(val sent: List<String>, val record: Work?, val corrections: List<FieldCorrection>, /** Why it could not be asked, in words. */ val failed: String? = null, /** What the record says beside the work (CSL names). */ val more: Map<String, String> = emptyMap(), val source: String = "")

    /** Asks [source] about [mine]. [fetch] is the source's own unless a test hands in another. Never throws: what went wrong is in the result. */
    fun one(mine: Work, source: RecordSource, fetch: (String) -> String? = source::get): Result = asked(source, fetch) { l ->
        val record = Compare.find(mine, l); record to (if (record == null) emptyList() else Compare.differences(mine, record))
    }

    /** The one work [source] has under [doi], to be added; nothing is searched for. */
    fun byId(typed: String, source: RecordSource, fetch: (String) -> String? = source::get): Result {
        var more = emptyMap<String, String>()
        val r = asked(source, fetch, direct = { f -> source.byId(typed, f)?.also { more = it.more }?.work to emptyList() })
        return Result(r.sent, r.record, r.corrections, r.failed, more, source.name)
    }

    /** Whether what was typed can be a DOI at all ("10.", a registrant, a slash, something). */
    fun isDoi(typed: String): Boolean = Regex("""10\.\d{4,9}/\S+""").matches(bareDoi(typed))

    private fun asked(source: RecordSource, fetch: (String) -> String?, direct: (((String) -> String?) -> Pair<Work?, List<FieldCorrection>>)? = null, ask: (WorkLookup) -> Pair<Work?, List<FieldCorrection>> = { null to emptyList() }): Result {
        val sent = ArrayList<String>()
        return try {
            val counted = { a: String -> sent += a; fetch(a) }
            val (record, corrections) = if (direct != null) direct(counted) else ask(source.lookup(counted))
            Result(sent, record, corrections)
        } catch (e: Exception) {
            Result(sent, null, emptyList(), when (e) {
                is java.net.ConnectException, is java.net.UnknownHostException, is java.net.http.HttpTimeoutException -> "${source.name} could not be reached. Is this computer online?"
                is Json.Bad -> "${source.name}'s answer could not be read (${e.message})."
                else -> "${source.name} could not be asked: ${e.message ?: e.javaClass.simpleName}."
            })
        }
    }

    /** A correction's field in words. */
    fun label(field: String): String = when (field) { "year" -> "Year"; "authors" -> "Authors"; "title" -> "Title"; "container" -> "Published in"; "volume" -> "Volume"; "issue" -> "Issue"; "pages" -> "Pages"; "doi" -> "DOI"; "publisher" -> "Publisher"; else -> field }
}

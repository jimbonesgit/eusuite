package com.eumeter.eureferences

import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

// The JVM's side of Preprints.kt: asking a public record what a preprint became. Nothing here runs by itself.

/**
 * A RECORD THAT KNOWS WHAT A PREPRINT BECAME (docs/EUREFERENCES.md "Look for published versions"): asked only when the
 * person presses Ask on the page that first shows to whom and exactly what is sent. One request for one preprint, to the
 * record that keeps its DOI or its number, and nothing goes with it but that DOI or number. A record's answer in a shape
 * this does not know is "could not be read", never a guess.
 */
interface PublishedSource {
    val name: String
    val host: String
    val about: String
    val sends: String
    /** The one address asked about this preprint ([doi]: its DOI as the library has it, "" for none); null: there is nothing to ask this record about it. Opens nothing. */
    fun address(sign: PreprintSign, doi: String): String?
    /** What the answer says. */
    fun read(body: String): Said
    /** The one place a request leaves the program: the body, or null for "not known there". */
    fun get(address: String): String?

    /** [doi]: where it was published, "" when the record names none. [unread]: the answer was not in a shape this knows. [absent]: the record answered, and holds no such preprint. */
    class Said(val doi: String = "", val journal: String = "", val unread: Boolean = false, val absent: Boolean = false)
}

/**
 * Crossref, where most preprint servers register their DOIs (bioRxiv, medRxiv, PsyArXiv, SocArXiv, OSF, SSRN, ChemRxiv,
 * Research Square, Preprints.org and others): the preprint's own record there names the article under
 * `relation."is-preprint-of"`, put there by the server once it knows. The same address "Check online" asks for a DOI.
 * Not asked about arXiv's and Zenodo's DOIs, which another registry (DataCite) keeps.
 */
class CrossrefPublished(val base: String = CrossrefLookup.BASE) : PublishedSource {
    override val name = "Crossref"
    override val host: String = URI.create(base).let { it.host + if (it.port > 0 && it.port != 443) ":${it.port}" else "" }
    override val about = "The registry most preprint servers file their DOIs with. A preprint's record there names the article it became, once the server has said so."
    override val sends = "The preprint's DOI, in the address, and that the program asking is called “eureferences”. No name, no account, no cookie, nothing else of your library."
    override fun address(sign: PreprintSign, doi: String): String? {
        val d = normalDoi(doi).takeIf { OnlineCheck.isDoi(it) } ?: return null
        if (d.startsWith("10.48550/") || d.startsWith("10.5281/")) return null
        // bioRxiv and medRxiv register one DOI for every version, and a library may hold it with "v2" at its end; elsewhere the version is part of the DOI
        return CrossrefLookup.doiAddress(if (d.startsWith("10.1101/")) sign.id else d, base)
    }
    override fun read(body: String): PublishedSource.Said {
        val message = try { Json.obj(Json.obj(Json.parse(body))?.get("message")) } catch (e: Json.Bad) { null } ?: return PublishedSource.Said(unread = true)
        val of = Json.list(Json.obj(message["relation"])?.get("is-preprint-of")).mapNotNull { Json.obj(it) }.firstOrNull { Json.text(it["id-type"]).equals("doi", true) && OnlineCheck.isDoi(Json.text(it["id"])) }
        return PublishedSource.Said(of?.let { bareDoi(Json.text(it["id"])) }.orEmpty())
    }
    override fun get(address: String): String? { require(address.startsWith(base)) { "not $name's address: $address" }; return CrossrefLookup.get(address) }
}

/**
 * arXiv's own record of a paper (its public API, an Atom feed): `<arxiv:doi>` is the DOI of the published version and
 * `<arxiv:journal_ref>` where it appeared, both filled in by the authors, so often missing for a paper that was
 * published. Switched on by Jim's word of 2026-12-24, as the second host the look asks. THE SHAPE READ HERE IS FROM
 * MEMORY and has never met arXiv's real answer, so it is read strictly: an answer that is empty, cut short, not a feed,
 * or whose entry is not a paper's own (arXiv answers an error as an entry too) is "could not be read"; a whole feed
 * with no entry is "does not know this preprint". Neither is kept, and nothing is concluded from either.
 */
class ArxivPublished(val base: String = "https://export.arxiv.org/api/query") : PublishedSource {
    override val name = "arXiv"
    override val host: String = URI.create(base).let { it.host + if (it.port > 0 && it.port != 443) ":${it.port}" else "" }
    override val about = "arXiv's own record of the paper. Its authors may have added the DOI and the journal it was published in; many never do."
    override val sends = "The paper's arXiv number, in the address, and that the program asking is called “eureferences”. No name, no account, no cookie, nothing else of your library."
    override fun address(sign: PreprintSign, doi: String): String? = if (sign.server?.name == "arXiv" && sign.id.isNotEmpty() && !sign.id.startsWith("10.")) base + "?id_list=" + java.net.URLEncoder.encode(sign.id, Charsets.UTF_8) + "&max_results=1" else null
    override fun read(body: String): PublishedSource.Said {
        if (!body.contains("<feed") || !body.trimEnd().endsWith("</feed>")) return PublishedSource.Said(unread = true)
        if (!body.contains("<entry")) return PublishedSource.Said(absent = true)
        val entry = Regex("""<entry\b[^>]*>(.*?)</entry>""", RegexOption.DOT_MATCHES_ALL).find(body)?.groupValues?.get(1) ?: return PublishedSource.Said(unread = true)
        // a paper's own entry says where the paper is; an error's entry points at arxiv.org/api/errors
        if (!Regex("""<id>\s*https?://arxiv\.org/abs/[^<\s]+\s*</id>""").containsMatchIn(entry)) return PublishedSource.Said(unread = true)
        fun tag(n: String) = Regex("""<arxiv:$n\b[^>]*>([^<]*)</arxiv:$n>""").find(entry)?.groupValues?.get(1)?.let { it.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&").replace(Regex("\\s+"), " ").trim() }.orEmpty()
        val doi = bareDoi(tag("doi")).takeIf { OnlineCheck.isDoi(it) && !normalDoi(it).startsWith("10.48550/") }.orEmpty()
        return PublishedSource.Said(doi, tag("journal_ref"))
    }
    override fun get(address: String): String? {
        require(address.startsWith(base)) { "not $name's address: $address" }
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build()
        val answer = client.send(HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(30)).header("User-Agent", "eureferences").header("Accept", "application/atom+xml").GET().build(), HttpResponse.BodyHandlers.ofString())
        return when (answer.statusCode()) { 200 -> answer.body(); 404 -> null; else -> throw java.io.IOException("$name answered ${answer.statusCode()}") }
    }
}

object PublishedAsk {
    /**
     * What asking came to for one preprint. [doi] "" with no [failed]: the record names no published version (yet).
     * [failed]: why it could not be asked or read, in words; nothing is concluded from it.
     */
    class Answer(val source: String, val sent: String, val doi: String = "", val journal: String = "", val failed: String? = null, /** When it was asked, as 2026-12-23T10:00:00Z. */ val at: String = "") {
        fun json(): Map<String, Any?> = linkedMapOf<String, Any?>("source" to source, "sent" to sent, "at" to at).also { if (doi.isNotEmpty()) it["doi"] = doi; if (journal.isNotEmpty()) it["journal"] = journal }
    }

    /** The record that is asked about [csl], and the one address; null when it is no preprint or no record here keeps its DOI or number. Opens nothing. */
    fun plan(csl: Map<String, Any?>, sources: List<PublishedSource>): Pair<PublishedSource, String>? {
        val sign = Preprints.sign(csl) ?: return null
        return sources.firstNotNullOfOrNull { s -> s.address(sign, Json.text(csl["DOI"]))?.let { s to it } }
    }

    /** Asks. Never throws: what went wrong is in the answer. [fetch] is the source's own unless a test hands in another. */
    fun one(csl: Map<String, Any?>, sources: List<PublishedSource>, now: String = "", fetch: ((PublishedSource, String) -> String?)? = null): Answer? {
        val (source, address) = plan(csl, sources) ?: return null
        return try {
            val body = (fetch ?: { s, a -> s.get(a) })(source, address) ?: return Answer(source.name, address, failed = "${source.name} does not know this preprint.", at = now)
            val said = source.read(body)
            if (said.unread) Answer(source.name, address, failed = "${source.name}'s answer could not be read. Nothing was concluded from it.", at = now)
            else if (said.absent) Answer(source.name, address, failed = "${source.name} does not know this preprint.", at = now) else Answer(source.name, address, said.doi, said.journal, at = now)
        } catch (e: Exception) {
            Answer(source.name, address, failed = when (e) {
                is java.net.ConnectException, is java.net.UnknownHostException, is java.net.http.HttpTimeoutException, is java.nio.channels.UnresolvedAddressException -> "${source.name} could not be reached. Is this computer online?"
                else -> "${source.name} could not be asked: ${e.message ?: e.javaClass.simpleName}."
            }, at = now)
        }
    }

    /** How long an answer of "no published version yet" stands before the same preprint is asked about again, in days. */
    const val AGAIN_DAYS = 30L
}

/**
 * What was asked already, and what was answered: `published-asked.json` beside the library, by the preprint's id. So a
 * look that was stopped goes on where it stopped, and a preprint is not asked about again and again. Only answers are
 * kept (a record that could not be reached is asked again next time). Deleting the file forgets it all.
 */
class PublishedAsked(dir: File, private val save: (File, String) -> Unit) {
    private val file = File(dir, "published-asked.json")
    private var all: Map<String, PublishedAsk.Answer> = runCatching {
        Json.obj(Json.parse(file.readText()))!!.entries.mapNotNull { (k, v) -> Json.obj(v)?.let { o -> k.toString() to PublishedAsk.Answer(Json.text(o["source"]), Json.text(o["sent"]), Json.text(o["doi"]), Json.text(o["journal"]), at = Json.text(o["at"])) } }.toMap()
    }.getOrDefault(emptyMap())
    fun all(): Map<String, PublishedAsk.Answer> = all
    fun of(id: String): PublishedAsk.Answer? = all[id]
    fun keep(id: String, a: PublishedAsk.Answer) { if (a.failed != null) return; all = all + (id to a); file.parentFile?.mkdirs(); save(file, Json.write(all.mapValues { it.value.json() })) }
    /** Whether [id] is to be asked about at [now]: never asked, or told "none yet" longer ago than [PublishedAsk.AGAIN_DAYS]. */
    fun due(id: String, now: String): Boolean {
        val a = all[id] ?: return true; if (a.doi.isNotEmpty()) return false
        return runCatching { java.time.Duration.between(java.time.Instant.parse(a.at), java.time.Instant.parse(now)).toDays() >= PublishedAsk.AGAIN_DAYS }.getOrDefault(true)
    }
}

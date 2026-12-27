package com.eumeter.eureferences

import java.net.ConnectException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpConnectTimeoutException
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** What Zotero said to one request: the HTTP status, the body, and the `Total-Results` header when it sent one. */
class ZoteroAnswer(val status: Int, val body: String, val totalResults: Int? = null)

/**
 * One request to the person's own Zotero. Null means nothing answered at that address (Zotero is not running).
 * The library below is written against this and nothing else, so tests hand it fixtures and never open a
 * connection; [ZoteroLocal] is the one implementation that does.
 */
fun interface ZoteroFetch {
    fun get(address: String): ZoteroAnswer?
}

/** Why the person's Zotero could not be read, with a message that can be shown as it is. */
class ZoteroUnavailable(val why: Why, message: String) : Exception(message) {
    enum class Why {
        /** Nothing answers on Zotero's port: Zotero is not open. */
        NOT_RUNNING,
        /** Zotero is open, but "Allow other applications on this computer to communicate with Zotero" is off. */
        NOT_ALLOWED,
        /** Something answers on the port but has no library API: a Zotero older than 7. */
        NO_LOCAL_API,
        /** Any other answer the program does not understand. */
        UNEXPECTED,
    }
}

/**
 * The person's own Zotero, read live: one more [ReferenceLibrary]. This is the connection euoffice uses
 * (docs/EUOFFICE.md §4.1), not a second design: Zotero 7's local API on the same computer,
 * `http://localhost:23119/api/`, user id 0, no key, open once the person has ticked "Allow other applications on
 * this computer to communicate with Zotero". Nothing leaves the computer, and nothing is ever written to Zotero.
 *
 * The library is read once, a page at a time, when it is opened, and held; [refresh] reads it again. Items come
 * as CSL-JSON inside an envelope that names their library and key (`format=json&include=csljson`). The bare
 * `format=csljson` is not enough: there an item with a citation key has that key for an id, and its address in
 * Zotero, which a live citation needs, is nowhere to be found. A work's [Work.key] is the item's address, or its
 * citation key when it has one; [byKey] also finds an item by the last part of the address ("ABCD2345").
 *
 * Met a real Zotero 10 with a library of 4,829 works on 2026-12-16; the tests keep the shapes it answered in.
 */
class ZoteroLibrary private constructor(private val fetch: ZoteroFetch, private var held: ListLibrary) : ReferenceLibrary {
    /** Every item as Zotero gave it, with its whole address: what our own library takes in ([Shelf.bringIn]). */
    fun items(): List<Map<String, Any?>> = held.works().mapNotNull { held.source(it) }

    private var short: Map<String, Work> = shortKeys(held)

    override fun works(): List<Work> = held.works()
    override fun byKey(key: String): Work? = held.byKey(key) ?: short[key.trim().lowercase()]
    override fun byDoi(doi: String): Work? = held.byDoi(doi)
    override fun search(query: String): List<Work> = held.search(query)
    override fun source(work: Work): Map<String, Any?>? = held.source(work)
    override fun at(address: String): Work? = held.at(address)
    override fun stoodFor(address: String): Boolean = held.stoodFor(address)
    override fun wore(work: Work, csl: Map<String, Any?>): Boolean = held.wore(work, csl)
    override fun addresses(work: Work): List<String> = held.addresses(work)

    /** Reads the library again. Throws [ZoteroUnavailable] and keeps what it had when Zotero cannot be read. */
    fun refresh() {
        held = readAll(fetch)
        short = shortKeys(held)
    }

    companion object {
        /** The one address of the connection, the same constant as euoffice's `LOCAL` (euoffice/branding/branding.js). */
        const val BASE = "http://localhost:23119/api/"
        const val PAGE = 100
        // A library of more pages than this is not a library; the stop is against an answer that never ends.
        private const val MAX_PAGES = 5000

        /** The request euoffice makes to see whether Zotero is there: a plain GET with no headers of its own. */
        fun probeAddress(): String = BASE + "users/0/items/top?limit=1&v=3"

        /** One page of the person's top-level items as CSL-JSON, oldest first so that a page never shifts while it is read. */
        fun pageAddress(start: Int, limit: Int = PAGE): String = BASE + "users/0/items/top?format=json&include=csljson&sort=dateAdded&direction=asc&limit=$limit&start=$start&v=3"

        /** Opens the person's Zotero and reads the library. Throws [ZoteroUnavailable] with a plain message when it cannot. */
        fun open(fetch: ZoteroFetch = ZoteroLocal): ZoteroLibrary = ZoteroLibrary(fetch, readAll(fetch))

        /** Whether Zotero would answer, without reading the library: null when it would, else why not. */
        fun unavailable(fetch: ZoteroFetch = ZoteroLocal): ZoteroUnavailable? =
            try { ask(fetch, probeAddress()); null } catch (e: ZoteroUnavailable) { e }

        /** One page of [what] under the person's library. */
        private fun page(what: String, start: Int) = BASE + "users/0/" + what + (if ('?' in what) "&" else "?") + "limit=$PAGE&start=$start&v=3"

        /** Every answer of [what], page after page, until the count Zotero gave is reached or a page comes back short. */
        private fun all(fetch: ZoteroFetch, what: String, each: (Map<*, *>) -> Unit) {
            var start = 0
            for (p in 0 until MAX_PAGES) {
                val answer = ask(fetch, page(what, start))
                val l = try { Json.list(Json.parse(answer.body)) } catch (e: Json.Bad) { throw ZoteroUnavailable(ZoteroUnavailable.Why.UNEXPECTED, "Zotero's answer could not be read (${e.message}).") }
                for (o in l) Json.obj(o)?.let(each)
                start += l.size
                val total = answer.totalResults
                if (l.isEmpty() || (if (total != null) start >= total else l.size < PAGE)) break
            }
        }

        /**
         * The whole library with its folders, tags, notes, related works and where the files are, read and never written
         * ([Shelf.bringIn] takes over only what is news since the last time). Throws [ZoteroUnavailable].
         */
        fun gather(fetch: ZoteroFetch = ZoteroLocal, said: (String) -> Unit = {}): Gathered {
            val folders = ArrayList<Gathered.Holder>()
            all(fetch, "collections") { c ->
                val d = Json.obj(c["data"]) ?: return@all; val key = Json.text(d["key"]).ifEmpty { Json.text(c["key"]) }
                if (d["deleted"] != true) folders += Gathered.Holder("zotero/$key", Json.text(d["name"]), d["parentCollection"].let { if (it is String && it.isNotEmpty()) "zotero/$it" else "" })
            }
            class Raw(val csl: Map<String, Any?>, val data: Map<*, *>?)
            val raw = ArrayList<Raw>(); val lone = IntArray(1); val loose = ArrayList<Loose>()
            all(fetch, "items/top?format=json&include=csljson,data&sort=dateAdded&direction=asc") { o ->
                val type = Json.text(Json.obj(o["data"])?.get("itemType"))
                if (type == "note") {
                    // a note of no work stands alone here too, in its folders and with its tags
                    val d = Json.obj(o["data"]) ?: emptyMap<Any?, Any?>(); val html = Json.text(d["note"]); val text = NoteText.plain(html)
                    if (text.isNotEmpty() && d["deleted"] != true) loose += Loose(Note("", text, Json.text(d["dateModified"]), html, "zotero/" + Json.text(d["key"])), Json.list(d["collections"]).map { "zotero/" + Json.text(it) }, Json.list(d["tags"]).mapNotNull { Json.obj(it) }.map { Json.text(it["tag"]) }.filter { it.isNotEmpty() })
                    else lone[0]++
                } else if (type == "attachment") lone[0]++ else cslOf(o)?.let { raw += Raw(it, Json.obj(o["data"])) }
                if (raw.size % 500 == 0 && raw.size > 0) said("${raw.size} works")
            }
            val notes = HashMap<String, ArrayList<Note>>(); val files = HashMap<String, ArrayList<Linked>>()
            all(fetch, "items?itemType=note&sort=dateAdded&direction=asc") { o -> val d = Json.obj(o["data"]) ?: return@all; val p = Json.text(d["parentItem"])
                val html = Json.text(d["note"]); val text = NoteText.plain(html)
                if (p.isNotEmpty() && text.isNotEmpty()) notes.getOrPut(p) { ArrayList() } += Note("", text, Json.text(d["dateModified"]), html, "zotero/" + Json.text(d["key"])) }
            all(fetch, "items?itemType=attachment&sort=dateAdded&direction=asc") { o -> val d = Json.obj(o["data"]) ?: return@all; val p = Json.text(d["parentItem"])
                val path = Json.text(Json.obj(Json.obj(o["links"])?.get("enclosure"))?.get("href")).let(::path).ifEmpty { Json.text(d["path"]).takeIf { it.startsWith("/") } ?: "" }
                if (p.isNotEmpty() && path.isNotEmpty()) files.getOrPut(p) { ArrayList() } += Linked(path, Json.text(d["title"]), "zotero/" + Json.text(d["key"])) }
            // what was marked in each file, in Zotero's own reader: shown here beside the person's own, never changed
            val marked = HashMap<String, ArrayList<Mark>>()
            all(fetch, "items?itemType=annotation&sort=dateAdded&direction=asc") { o -> val d = Json.obj(o["data"]) ?: return@all; val p = Json.text(d["parentItem"])
                if (p.isNotEmpty() && d["deleted"] != true) MarkFile.zotero(d)?.let { marked.getOrPut("zotero/$p") { ArrayList() } += it } }
            val works = raw.map { r ->
                val d = r.data; val key = Json.text(d?.get("key")).ifEmpty { ZoteroAddress.key(Json.text(r.csl["id"])) ?: "" }
                val rel = Json.obj(d?.get("relations"))?.get("dc:relation").let { if (it is String) listOf(it) else Json.list(it).map { x -> Json.text(x) } }
                Gathered.One(r.csl, key, Json.list(d?.get("collections")).map { "zotero/" + Json.text(it) }, Json.list(d?.get("tags")).mapNotNull { Json.obj(it) }.map { Tag(Json.text(it["tag"]), true) }.filter { it.name.isNotEmpty() }, notes[key].orEmpty(), files[key].orEmpty(), rel.mapNotNull { ZoteroAddress.key(it) }, files[key].orEmpty().mapNotNull { f -> marked[f.from]?.let { f.from to it } }.toMap())
            }
            return Gathered(works, folders, whole = true, left = if (lone[0] > 0) listOf("${lone[0]} ${if (lone[0] == 1) "file or empty note that belongs" else "files or empty notes that belong"} to no work") else emptyList(), loose = loose, looseWhole = true)
        }
        /** file:///a%20b.pdf as the path it names; anything else is no file. */
        private fun path(href: String): String {
            if (!href.startsWith("file:")) return ""
            return try { URI.create(href).path ?: "" } catch (e: IllegalArgumentException) { "" }
        }

        private fun ask(fetch: ZoteroFetch, address: String): ZoteroAnswer {
            val answer = try { fetch.get(address) } catch (e: java.io.IOException) {
                throw ZoteroUnavailable(ZoteroUnavailable.Why.UNEXPECTED, "Zotero could not be read: ${e.message ?: "the connection failed"}.")
            } ?: throw ZoteroUnavailable(ZoteroUnavailable.Why.NOT_RUNNING, "Zotero is not running on this computer (nothing answered at localhost:23119). Open Zotero and try again.")
            return when (answer.status) {
                200 -> answer
                403 -> throw ZoteroUnavailable(ZoteroUnavailable.Why.NOT_ALLOWED, "Zotero is open but does not let other programs read the library. In Zotero: Settings › Advanced › tick \"Allow other applications on this computer to communicate with Zotero\", then try again.")
                404 -> throw ZoteroUnavailable(ZoteroUnavailable.Why.NO_LOCAL_API, "Something answered at localhost:23119, but not with a library. Reading the library this way needs Zotero 7 or later.")
                else -> throw ZoteroUnavailable(ZoteroUnavailable.Why.UNEXPECTED, "Zotero answered ${answer.status}, which this program does not understand.")
            }
        }

        /** Every page, until the count Zotero gave in `Total-Results` is reached or, when it gave none, a page comes back short. */
        private fun readAll(fetch: ZoteroFetch): ListLibrary {
            val out = ArrayList<Any?>()
            var start = 0
            for (page in 0 until MAX_PAGES) {
                val answer = ask(fetch, pageAddress(start))
                val items = try {
                    val root = Json.parse(answer.body)
                    if (root is List<*>) root else Json.list(Json.obj(root)?.get("items"))
                } catch (e: Json.Bad) {
                    throw ZoteroUnavailable(ZoteroUnavailable.Why.UNEXPECTED, "Zotero's answer could not be read (${e.message}).")
                }
                items.mapNotNullTo(out, ::cslOf)
                if (items.isEmpty()) break
                start += items.size
                val total = answer.totalResults
                if (total != null && start >= total) break
                if (total == null && items.size < PAGE) break
            }
            // a note or an attachment standing alone has neither a title nor an author: not a work to cite
            return ListLibrary.ofCsl(out) { it.title.isNotEmpty() || it.authors.isNotEmpty() }
        }

        /**
         * The CSL item inside one answer. Zotero's local API gives it as TEXT holding a list of one; the web API as an
         * object. An item given bare is taken as it is. The address is made whole from the envelope where the id lacks it.
         */
        internal fun cslOf(answer: Any?): Map<String, Any?>? {
            val o = Json.obj(answer) ?: return null
            fun named(m: Map<*, *>) = m.entries.associateTo(LinkedHashMap<String, Any?>()) { it.key.toString() to it.value }
            if (!o.containsKey("csljson")) return named(o)
            val held = o["csljson"].let { if (it is String) Json.parse(it) else it }
            val item = named(Json.obj(if (held is List<*>) held.firstOrNull() else held) ?: return null)
            val id = Json.text(item["id"]); val key = Json.text(o["key"])
            val library = Json.obj(o["library"]); val number = Json.text(library?.get("id"))
            // library 0 is "whoever is asking": no address anyone else could follow
            if (ZoteroAddress.key(id) == null && key.isNotEmpty() && number.any { it in '1'..'9' }) {
                if (id.isNotEmpty() && Json.text(item["citation-key"]).isEmpty()) item["citation-key"] = id
                item["id"] = "http://zotero.org/${if (Json.text(library?.get("type")) == "group") "groups" else "users"}/$number/items/$key"
            }
            return item
        }

        /** Works by Zotero's eight-letter key, whichever way the item's id gives it ([ZoteroAddress.key]). */
        private fun shortKeys(l: ListLibrary): Map<String, Work> {
            val out = HashMap<String, Work>()
            for (w in l.works()) (ZoteroAddress.key(Json.text(l.source(w)?.get("id"))) ?: ZoteroAddress.key(w.key))?.let { out[it.lowercase()] = w }
            return out
        }
    }
}

/**
 * The one place a request to Zotero leaves the program, and it only goes to this computer: an address that does
 * not start with [ZoteroLibrary.BASE] is refused. A plain GET, as euoffice's: no key, nothing about the person.
 * Uses `java.net.http`, which Android lacks; Zotero's local API is a desktop matter in any case.
 */
object ZoteroLocal : ZoteroFetch {
    override fun get(address: String): ZoteroAnswer? {
        require(address.startsWith(ZoteroLibrary.BASE)) { "not Zotero's local address: $address" }
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build()
        val request = HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(60)).header("User-Agent", "eureferences").GET().build()
        val answer = try { client.send(request, HttpResponse.BodyHandlers.ofString()) }
        catch (e: ConnectException) { return null }
        catch (e: HttpConnectTimeoutException) { return null }
        return ZoteroAnswer(answer.statusCode(), answer.body(), answer.headers().firstValue("Total-Results").orElse(null)?.trim()?.toIntOrNull())
    }
}

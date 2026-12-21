package com.eumeter.eureferences

import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

// The JVM side of Lookup.kt (which is also compiled to JavaScript for the add-ons, where nothing asks Crossref).

/**
 * Crossref's public REST API (api.crossref.org), the registry behind most DOIs. [fetch] turns an address into
 * the body of the answer, or null for "not found"; the default asks over the network, tests pass fixtures and
 * never do. The request carries a generic program name and nothing about the person or the machine.
 */
class CrossrefLookup(/** Another address only in tests: a stand-in on this computer. */ private val base: String = BASE, private val fetch: (String) -> String? = ::get) : WorkLookup {
    override fun byDoi(doi: String): Work? {
        val body = fetch(doiAddress(doi, base)) ?: return null
        val message = Json.obj(Json.obj(Json.parse(body))?.get("message")) ?: return null
        return work(message)
    }

    override fun search(title: String, author: String, year: Int?): List<Work> {
        val body = fetch(searchAddress(title, author, year, base = base)) ?: return emptyList()
        val message = Json.obj(Json.obj(Json.parse(body))?.get("message"))
        return Json.list(message?.get("items")).mapNotNull { Json.obj(it) }.map(::work)
    }

    companion object {
        const val BASE = "https://api.crossref.org/works"
        private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")

        fun doiAddress(doi: String, base: String = BASE): String = base + "/" + enc(normalDoi(doi)).replace("%2F", "/")

        fun searchAddress(title: String, author: String, year: Int?, rows: Int = 5, base: String = BASE): String {
            val sb = StringBuilder(base).append("?query.bibliographic=").append(enc(title))
            if (author.isNotBlank()) sb.append("&query.author=").append(enc(author))
            if (year != null) sb.append("&filter=from-pub-date:").append(year).append(",until-pub-date:").append(year)
            return sb.append("&rows=").append(rows).toString()
        }

        private val markup = Regex("<[^>]+>")

        /** One Crossref "work" object as a [Work]. */
        fun work(m: Map<*, *>): Work {
            fun t(name: String) = markup.replace(Json.text(m[name]), "").replace(Regex("\\s+"), " ").trim()
            // the year of publication: print before online before whatever "issued" says, as Crossref itself orders them
            val date = listOf("published-print", "published", "issued", "published-online").firstNotNullOfOrNull { k -> CslJson.year(m[k]).first }
            val subtitle = t("subtitle")
            return Work(
                type = CslJson.type(Json.text(m["type"])).ifEmpty { when (Json.text(m["type"])) { "monograph", "edited-book", "reference-book" -> "book"; "dissertation" -> "thesis"; else -> "" } },
                authors = CslJson.people(m["author"]), editors = CslJson.people(m["editor"]), year = date,
                title = t("title") + (if (subtitle.isEmpty() || t("title").contains(subtitle)) "" else ": $subtitle"),
                container = t("container-title"), volume = t("volume"), issue = t("issue"), pages = t("page").replace(Regex("""\s*[-–—]+\s*"""), "–"),
                doi = bareDoi(Json.text(m["DOI"])), url = Json.text(m["URL"]), publisher = t("publisher"), place = t("publisher-location"),
            )
        }

        /** The one place a request leaves the program. No name, no address, no key: a generic program name only. */
        fun get(address: String, who: String = "Crossref"): String? {
            val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build()
            val request = HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(30))
                .header("User-Agent", "eureferences").header("Accept", "application/json").GET().build()
            val answer = client.send(request, HttpResponse.BodyHandlers.ofString())
            return when (answer.statusCode()) {
                200 -> answer.body()
                404 -> null
                else -> throw java.io.IOException("$who answered ${answer.statusCode()}")
            }
        }
    }
}

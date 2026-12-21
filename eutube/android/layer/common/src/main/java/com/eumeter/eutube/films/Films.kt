package com.eumeter.eutube.films

import com.eumeter.eutube.json.Json
import java.net.URLEncoder

/** A service films are watched on, as the catalogue names it ("netflix", "Netflix"). */
data class Service(val id: String, val name: String)

/** One film or series on one service: [link] is its own page there. */
data class Place(val service: Service, val link: String)

/** A film or a series, and where the person can watch it. */
data class Film(val id: String, val title: String, val series: Boolean, val year: Int?, val picture: String?, val overview: String, val places: List<Place>)

/** Why the catalogue gave nothing. */
enum class FilmTrouble { KEY_REFUSED, USED_UP, NOT_ANSWERING }

/** An answer to one search. */
sealed class FilmAnswer {
    /** [next]: what the next page is asked with; null at the end. [ask]: what was browsed for, when it was not a title. */
    data class Found(val films: List<Film>, val next: String? = null, val ask: FilmAsk? = null) : FilmAnswer()
    data class Failed(val why: FilmTrouble) : FilmAnswer()
}

/**
 * FILMS AND SERIES FROM THE SERVICES THE PERSON PAYS FOR, searched beside YouTube and opened in
 * the service's own app (Jim, 2026-12-17: "searching catalogs and having shared search that
 * brings up the app itself"). Nothing plays in eutube.
 *
 * The catalogue is Movie of the Night's Streaming Availability API (github.com/movieofthenight/
 * streaming-availability-api), asked with the person's own free key. It is asked anew at every
 * search, so what left a service yesterday is not offered today. This file is the rules alone:
 * what is asked and what is made of the answer. Pure Kotlin, tested in eutubephone/src/test/…/films.
 * The network and the keeping are FilmShelf.kt, the opening FilmOpen.kt.
 */
object Films {
    const val BASE = "https://api.movieofthenight.com/v4"
    /** Where the person gets a key. */
    const val KEY_PAGE = "https://developers.movieofthenight.com/"
    /** The languages the catalogue writes titles in. */
    private val LANGUAGES = setOf("en", "es", "fr", "tr")
    /** What a subscription (or nothing) lets the person watch. Renting, buying and a second subscription inside the service are left out. */
    private val INCLUDED = setOf("subscription", "free")

    fun searchAddress(title: String, country: String, language: String): String =
        "$BASE/shows/search/title?title=${encode(title.trim())}&country=${country.lowercase()}&output_language=${spoken(language)}"

    /** What is on the [have] services that [ask] describes; a page of it, [cursor] from the page before. The catalogue takes 32 services at most. */
    fun browseAddress(ask: FilmAsk, country: String, language: String, have: List<String>, cursor: String? = null): String {
        val on = (if (ask.services.any { it in have }) ask.services.filter { it in have } else have).take(16)
        val parts = listOf("country" to country.lowercase(), "output_language" to spoken(language), "series_granularity" to "show",
            "catalogs" to on.flatMap { listOf("$it.subscription", "$it.free") }.joinToString(","),
            "genres" to ask.genres.joinToString(","), "genres_relation" to if (ask.genres.size > 1) (if (ask.any) "or" else "and") else "",
            "show_type" to when (ask.series) { true -> "series"; false -> "movie"; null -> "" },
            "year_min" to ask.from?.toString().orEmpty(), "year_max" to ask.to?.toString().orEmpty(), "rating_min" to ask.rating?.toString().orEmpty(),
            "show_original_language" to ask.language.orEmpty(), "keyword" to ask.keyword.trim(),
            "order_by" to ask.order.by, "order_direction" to "desc", "cursor" to cursor.orEmpty())
        return "$BASE/shows/search/filters?" + parts.filter { it.second.isNotEmpty() }.joinToString("&") { (name, value) -> name + "=" + encode(value) }
    }

    /** A page of browsing; null when the text is not one. */
    fun readPage(text: String, country: String, ticked: Set<String>, ask: FilmAsk): FilmAnswer.Found? {
        val page = Json.obj(Json.parseOrNull(text)) ?: return null
        val shows = Json.list(page["shows"]) ?: return null
        val films = shows.mapNotNull { film(Json.obj(it) ?: return@mapNotNull null, country.lowercase(), ticked) }.distinctBy { it.id }
        return FilmAnswer.Found(films, if (page["hasMore"] == true) Json.text(page["nextCursor"])?.takeIf { it.isNotEmpty() } else null, ask)
    }

    fun servicesAddress(country: String, language: String): String = "$BASE/countries/${country.lowercase()}?output_language=${spoken(language)}"

    private fun spoken(language: String) = language.lowercase().takeIf { it in LANGUAGES } ?: "en"
    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    /** A key as it is pasted: without the spaces and line ends around or inside it. Empty when it cannot be one (a header must stay one line of plain characters). */
    fun key(pasted: String): String = pasted.filterNot { it.isWhitespace() }.takeIf { k -> k.all { it in '!'..'~' } }.orEmpty()

    fun isCountry(code: String): Boolean = code.length == 2 && code.all { it in 'a'..'z' || it in 'A'..'Z' }

    /** What a status that is not 200 means to the person. */
    fun trouble(status: Int): FilmTrouble = when (status) {
        401, 403 -> FilmTrouble.KEY_REFUSED
        429 -> FilmTrouble.USED_UP
        else -> FilmTrouble.NOT_ANSWERING
    }

    /**
     * The films of an answer that are on a service the person ticked, in the catalogue's order but
     * a title that is exactly what was typed first. Null when the text is not an answer at all.
     */
    fun read(text: String, country: String, ticked: Set<String>, asked: String = ""): List<Film>? {
        val shows = Json.list(Json.parseOrNull(text)) ?: return null
        val films = shows.mapNotNull { film(Json.obj(it) ?: return@mapNotNull null, country.lowercase(), ticked) }.distinctBy { it.id }
        val (exact, others) = films.partition { it.title.trim().equals(asked.trim(), ignoreCase = true) }
        return exact + others
    }

    private fun film(show: Map<String, Any?>, country: String, ticked: Set<String>): Film? {
        val id = Json.text(show["id"]) ?: return null
        val title = Json.text(show["title"])?.takeIf { it.isNotBlank() } ?: return null
        val places = Json.list(Json.obj(show["streamingOptions"])?.get(country)).orEmpty().mapNotNull { place(Json.obj(it), ticked) }.distinctBy { it.service.id }
        if (places.isEmpty()) return null
        val series = Json.text(show["showType"]) == "series"
        val year = Json.number(show[if (series) "firstAirYear" else "releaseYear"])?.toInt()
        val picture = Json.text(Json.obj(Json.obj(show["imageSet"])?.get("horizontalPoster"))?.get("w480"))?.takeIf(::isSafe)
        return Film(id, title, series, year, picture, Json.text(show["overview"]).orEmpty(), places)
    }

    private fun place(option: Map<String, Any?>?, ticked: Set<String>): Place? {
        val service = Json.obj(option?.get("service")) ?: return null
        val id = Json.text(service["id"]) ?: return null
        if (id !in ticked || Json.text(option?.get("type")) !in INCLUDED) return null
        val link = Json.text(option?.get("link"))?.takeIf(::isSafe) ?: return null
        return Place(Service(id, Json.text(service["name"]) ?: id), link)
    }

    /** Only an https address is ever opened or fetched, whatever the catalogue sends. */
    private fun isSafe(address: String) = address.startsWith("https://") && address.none { it.isWhitespace() || it < ' ' }

    /** The services of a country that can be watched with a subscription or for nothing, in the catalogue's own order (the best known first). */
    fun services(text: String): List<Service>? {
        val list = Json.list(Json.obj(Json.parseOrNull(text))?.get("services")) ?: return null
        return list.mapNotNull { one ->
            val service = Json.obj(one) ?: return@mapNotNull null
            val id = Json.text(service["id"]) ?: return@mapNotNull null
            val types = Json.obj(service["streamingOptionTypes"]).orEmpty()
            if (INCLUDED.none { types[it] == true }) null else Service(id, Json.text(service["name"]) ?: id)
        }
    }

    /** "Netflix, Disney+ · 2022": the line under a film's title. [kind] is the word for a film or a series. */
    fun line(film: Film, kind: String): String = listOfNotNull(film.places.joinToString(", ") { it.service.name }, kind, film.year?.toString()).joinToString(" · ")
}

/**
 * How a title is asked of a service's app. An address alone opens most of them; what a service's
 * app wants beyond that is written here and nowhere else.
 */
object FilmDoors {
    /** The service's apps by package, the TV's before the phone's: whichever is installed is asked. */
    private val APPS = mapOf(
        "netflix" to listOf("com.netflix.ninja", "com.netflix.mediaclient"),
        "disney" to listOf("com.disney.disneyplus"),
        "prime" to listOf("com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient", "com.amazon.avod"),
        "hbo" to listOf("com.wbd.stream"),
        "hulu" to listOf("com.hulu.livingroomplus", "com.hulu.plus"),
        "apple" to listOf("com.apple.atve.androidtv.appletv"),
        "paramount" to listOf("com.cbs.ott", "com.cbs.app"),
        "peacock" to listOf("com.peacocktv.peacockandroid"),
    )

    /** The apps known for a service; none for the many whose address is enough. */
    fun apps(service: String): List<String> = APPS[service].orEmpty()

    /** What a title is asked with. [extras] are put on the intent as text. */
    data class Ask(val address: String, val extras: Map<String, String> = emptyMap(), val fresh: Boolean = false)

    private val NETFLIX = Regex("^https://(?:www\\.)?netflix\\.com/(?:[a-z]{2}(?:-[a-z]{2})?/)?(?:title|watch)/(\\d+)")

    /**
     * Netflix on a TV opens a title only when it is told where the call came from ("source=30");
     * without it, it opens on what was watched last (home-assistant.io, Android TV Remote). It is
     * also started afresh, because a Netflix already open does not listen.
     */
    fun ask(place: Place, app: String): Ask {
        val netflix = if (app == "com.netflix.ninja") NETFLIX.find(place.link)?.groupValues?.get(1) else null
        return if (netflix == null) Ask(place.link) else Ask("https://www.netflix.com/title/$netflix?source=30", mapOf("source" to "30"), fresh = true)
    }
}

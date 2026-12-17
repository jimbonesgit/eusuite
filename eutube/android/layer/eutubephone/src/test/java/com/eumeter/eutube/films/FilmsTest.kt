package com.eumeter.eutube.films

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Made-up titles in the shape the catalogue's own published examples have. */
class FilmsTest {
    private fun option(service: String, name: String, type: String, link: String) = """{"service":{"id":"$service","name":"$name"},"type":"$type","link":"$link","expiresSoon":false}"""
    private fun show(id: String, title: String, type: String, options: String, country: String = "fr") =
        """{"itemType":"show","showType":"$type","id":"$id","title":"$title","overview":"About it.",${if (type == "series") "\"firstAirYear\":2019,\"lastAirYear\":2021" else "\"releaseYear\":2022"},
           "imageSet":{"horizontalPoster":{"w360":"https://cdn.example/360.jpg","w480":"https://cdn.example/480.jpg"}},"streamingOptions":{"$country":[$options]}}"""
    private val netflix = option("netflix", "Netflix", "subscription", "https://www.netflix.com/title/111")
    private val disney = option("disney", "Disney+", "subscription", "https://www.disneyplus.com/browse/entity-1")
    private val both = setOf("netflix", "disney")

    @Test fun onlyWhatIsOnATickedServiceIsShown() {
        val text = "[" + listOf(show("1", "A Lamp", "movie", netflix), show("2", "A Lamp Too", "series", disney), show("3", "Elsewhere", "movie", option("hulu", "Hulu", "subscription", "https://hulu.example/1"))).joinToString(",") + "]"
        assertEquals(listOf("1", "2"), Films.read(text, "FR", both)!!.map { it.id })
        assertEquals(listOf("2"), Films.read(text, "fr", setOf("disney"))!!.map { it.id })
        assertEquals(emptyList<Film>(), Films.read(text, "de", both))
    }

    @Test fun rentingBuyingAndAddOnsAreLeftOut() {
        for (type in listOf("rent", "buy", "addon")) assertEquals(emptyList<Film>(), Films.read("[" + show("1", "X", "movie", option("netflix", "Netflix", type, "https://n.example/1")) + "]", "fr", both))
        assertEquals(1, Films.read("[" + show("1", "X", "movie", option("netflix", "Netflix", "free", "https://n.example/1")) + "]", "fr", both)!!.size)
    }

    @Test fun oneFilmOnTwoServicesIsOneCardWithBoth() {
        val film = Films.read("[" + show("1", "A Lamp", "series", "$netflix,$netflix,$disney") + "]", "fr", both)!!.single()
        assertEquals(listOf("netflix", "disney"), film.places.map { it.service.id })
        assertTrue(film.series); assertEquals(2019, film.year); assertEquals("https://cdn.example/480.jpg", film.picture)
        assertEquals("Netflix, Disney+ · Series · 2019", Films.line(film, "Series"))
    }

    @Test fun theTitleTypedComesFirst() {
        val text = "[" + listOf(show("1", "The Lamp Returns", "movie", netflix), show("2", "The Lamp", "movie", netflix)).joinToString(",") + "]"
        assertEquals(listOf("2", "1"), Films.read(text, "fr", both, " the lamp ")!!.map { it.id })
    }

    @Test fun onlySafeAddressesAreEverOpened() {
        for (link in listOf("http://www.netflix.com/title/1", "intent://x#Intent;end", "file:///sdcard/x", "javascript:alert(1)"))
            assertEquals(link, emptyList<Film>(), Films.read("[" + show("1", "X", "movie", option("netflix", "Netflix", "subscription", link)) + "]", "fr", both))
    }

    @Test fun whatIsNotAnAnswerIsSaidToBeNone() {
        assertNull(Films.read("<html>", "fr", both)); assertNull(Films.read("{\"message\":\"no\"}", "fr", both))
        assertEquals(emptyList<Film>(), Films.read("[]", "fr", both)); assertEquals(emptyList<Film>(), Films.read("[3,null,{}]", "fr", both))
        assertNull(Films.services("[]"))
    }

    @Test fun theServicesOfACountryAreItsOwnAndWatchable() {
        val text = """{"countryCode":"fr","name":"France","services":[{"id":"netflix","name":"Netflix","streamingOptionTypes":{"addon":false,"buy":false,"rent":false,"free":false,"subscription":true}},
            {"id":"shop","name":"Shop","streamingOptionTypes":{"addon":false,"buy":true,"rent":true,"free":false,"subscription":false}},{"id":"tubi","name":"Tubi","streamingOptionTypes":{"free":true}}]}"""
        assertEquals(listOf(Service("netflix", "Netflix"), Service("tubi", "Tubi")), Films.services(text))
    }

    @Test fun whatIsAskedHoldsTheWordsTheCountryAndALanguageItKnows() {
        assertEquals("https://api.movieofthenight.com/v4/shows/search/title?title=l%27%C3%A9t%C3%A9%20%26%20co&country=fr&output_language=fr", Films.searchAddress(" l'été & co ", "FR", "fr"))
        assertTrue(Films.searchAddress("x", "jp", "ja").endsWith("&country=jp&output_language=en"))
    }

    @Test fun aKeyIsTakenAsPasted() {
        assertEquals("abc123", Films.key("  abc\n123 ")); assertEquals("", Films.key("clé")); assertEquals("", Films.key("  "))
    }

    @Test fun troubleIsToldApart() {
        assertEquals(FilmTrouble.KEY_REFUSED, Films.trouble(401)); assertEquals(FilmTrouble.KEY_REFUSED, Films.trouble(403))
        assertEquals(FilmTrouble.USED_UP, Films.trouble(429)); assertEquals(FilmTrouble.NOT_ANSWERING, Films.trouble(502))
    }

    @Test fun netflixOnATvIsToldWhereTheCallCameFrom() {
        val place = Place(Service("netflix", "Netflix"), "https://www.netflix.com/title/80234304")
        val tv = FilmDoors.ask(place, "com.netflix.ninja")
        assertEquals("https://www.netflix.com/title/80234304?source=30", tv.address); assertEquals(mapOf("source" to "30"), tv.extras); assertTrue(tv.fresh)
        val phone = FilmDoors.ask(place, "com.netflix.mediaclient")
        assertEquals(place.link, phone.address); assertTrue(phone.extras.isEmpty()); assertFalse(phone.fresh)
        assertEquals(tv, FilmDoors.ask(place.copy(link = "https://www.netflix.com/fr-en/title/80234304/"), "com.netflix.ninja"))
        val other = Place(Service("mubi", "Mubi"), "https://mubi.example/films/1")
        assertEquals(other.link, FilmDoors.ask(other, "com.mubi").address)
    }
}

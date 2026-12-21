package com.eumeter.eutube.films

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilmAskTest {
    private val have = listOf(Service("netflix", "Netflix"), Service("disney", "Disney+"))

    private fun say(ask: FilmAsk) = listOf("genres" to ask.genres.joinToString(","), "any" to if (ask.any) "true" else "", "language" to ask.language.orEmpty(), "series" to ask.series?.toString().orEmpty(), "from" to ask.from?.toString().orEmpty(), "to" to ask.to?.toString().orEmpty(),
        "order" to if (ask.order == FilmAsk.Order.POPULAR) "" else ask.order.name.lowercase(), "rating" to ask.rating?.toString().orEmpty(), "services" to ask.services.joinToString(","), "keyword" to ask.keyword).filter { it.second.isNotEmpty() }.map { it.first + "=" + it.second }.toSet()

    @Test fun theWordsAreUnderstoodAsWritten() {
        val lines = javaClass.getResource("/films/film_words.txt")!!.readText().lines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertTrue(lines.size > 20)
        for (line in lines) {
            val (words, means, left, sure) = line.split("|").map { it.trim() }
            val heard = FilmAsks.hear(words, have)
            assertEquals(line, means.split(" ").filter { it.isNotEmpty() }.toSet(), say(heard.ask))
            assertEquals(line, left, heard.left.joinToString(" ")); assertEquals(line, sure == "sure", heard.sure)
        }
    }

    @Test fun everyGenreOfTheListIsOneOfTheCatalogues() {
        val known = FilmAsks.GENRES.map { it.first }.toSet()
        assertEquals(emptySet<String>(), Regex("g:(\\w+)").findAll(FilmAsks.TABLE).map { it.groupValues[1] }.toSet() - known)
    }

    @Test fun whatIsBrowsedIsAskedOfThePersonsServices() {
        val heard = FilmAsks.hear("animated films from the 90s", have).ask
        assertEquals("https://api.movieofthenight.com/v4/shows/search/filters?country=fr&output_language=en&series_granularity=show&catalogs=netflix.subscription%2Cnetflix.free%2Cdisney.subscription%2Cdisney.free&genres=animation&show_type=movie&year_min=1990&year_max=1999&order_by=popularity_1month&order_direction=desc",
            Films.browseAddress(heard, "FR", "en", have.map { it.id }))
        val one = Films.browseAddress(FilmAsk(genres = listOf("comedy", "crime"), any = true, services = listOf("disney", "gone")), "fr", "fr", have.map { it.id }, "a?b&c")
        assertTrue(one, "catalogs=disney.subscription%2Cdisney.free&genres=comedy%2Ccrime&genres_relation=or&" in one && one.endsWith("&cursor=a%3Fb%26c"))
        assertEquals("32 catalogues at most", 32, Films.browseAddress(FilmAsk(), "fr", "en", (1..40).map { "s$it" }).substringAfter("catalogs=").substringBefore("&").split("%2C").size)
    }

    @Test fun aPageSaysWhetherThereIsMore() {
        val show = """{"showType":"movie","id":"1","title":"A Lamp","releaseYear":2022,"streamingOptions":{"fr":[{"service":{"id":"netflix","name":"Netflix"},"type":"subscription","link":"https://www.netflix.com/title/1"}]}}"""
        val first = Films.readPage("""{"shows":[$show],"hasMore":true,"nextCursor":"x:1"}""", "fr", setOf("netflix"), FilmAsk())!!
        assertEquals(listOf("A Lamp"), first.films.map { it.title }); assertEquals("x:1", first.next)
        assertNull(Films.readPage("""{"shows":[],"hasMore":false,"nextCursor":"x"}""", "fr", setOf("netflix"), FilmAsk())!!.next)
        assertNull(Films.readPage("[]", "fr", setOf("netflix"), FilmAsk())); assertFalse(FilmAsks.hear("").all)
    }
}

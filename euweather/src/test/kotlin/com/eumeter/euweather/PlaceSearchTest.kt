package com.eumeter.euweather

import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PLACES OFFERED WHILE TYPING (shared/PlaceSearch.kt `FindState`): the pause, the ask let go, the answers kept for
 * the session, what is said with no connection, the arrow keys, and the field emptied. The geocoder here is a
 * stand-in that answers made-up towns and counts what it was asked; the pause is a gate the test opens. Nothing is
 * fetched.
 */
class PlaceSearchTest {
    private fun town(name: String) = Place(name, "Made-up shire, Nowhere", 10.0, 20.0)

    /** A geocoder that notes every name asked, and answers when the test lets it ([answer]). */
    private class Service {
        val asked = ArrayList<String>()
        val waiting = HashMap<String, CompletableDeferred<List<Place>>>()
        var fail: Throwable? = null
        suspend fun ask(q: String): List<Place> {
            asked += q
            fail?.let { throw it }
            return waiting.getOrPut(q) { CompletableDeferred() }.await()
        }
        fun answer(q: String, places: List<Place>) { waiting.getOrPut(q) { CompletableDeferred() }.complete(places) }
    }

    /** The typing pause as a gate: every wait hangs until [open]. */
    private class Pause {
        var gates = ArrayList<CompletableDeferred<Unit>>()
        var asked = ArrayList<Long>()
        suspend fun wait(ms: Long) { asked += ms; val g = CompletableDeferred<Unit>(); gates += g; g.await() }
        fun open() { gates.forEach { it.complete(Unit) } }
    }

    private suspend fun settle() = repeat(30) { yield() }

    private fun run(test: suspend CoroutineScope.(FindState, Service, Pause) -> Unit) = runBlocking {
        val s = Service(); val p = Pause()
        val find = FindState(ask = s::ask, pause = p::wait, answers = HashMap())
        test(find, s, p)
        find.clear()
    }

    @Test fun oneLetterIsNeverAsked_norTwoWhileTyping() = run { find, s, p ->
        find.typed("L", this); settle(); p.open(); settle()
        find.typed("Ly", this); settle(); p.open(); settle()
        assertTrue("nothing left the device", s.asked.isEmpty()); assertNull(find.results); assertFalse(find.searching)
        assertTrue(p.asked.isEmpty())
        // Search (or Enter) still asks from two letters, at once
        s.answer("Ly", listOf(town("Ly")))
        find.search(this); settle()
        assertEquals(listOf("Ly"), s.asked); assertEquals("Ly", find.results!!.single().name)
        assertTrue("no pause before a search that was asked for", p.asked.isEmpty())
        // one letter on Search: still nothing
        find.typed("L", this); find.search(this); settle()
        assertEquals(1, s.asked.size)
        assertFalse(FindState.worthAsking("L")); assertFalse(FindState.worthAsking("Ly")); assertTrue(FindState.worthAsking("Lyo")); assertFalse(FindState.worthAsking(""))
    }

    @Test fun aNameTypedAtSpeedIsAskedOnce_afterThePause() = run { find, s, p ->
        s.answer("Lyon", listOf(town("Lyon"), town("Lyons")))
        for (t in listOf("L", "Ly", "Lyo", "Lyon")) { find.typed(t, this); settle() }
        assertTrue("still inside the pause: nothing asked", s.asked.isEmpty())
        assertEquals("the pause was begun again for each letter worth asking", listOf(FindState.TYPING_PAUSE_MS, FindState.TYPING_PAUSE_MS), p.asked)
        p.open(); settle()
        assertEquals("the letters before were let go inside their pause", listOf("Lyon"), s.asked)
        assertEquals(listOf("Lyon", "Lyons"), find.results!!.map { it.name }); assertFalse(find.searching); assertNull(find.note)
    }

    @Test fun anAskStillOutIsLetGo_itsAnswerNeverShown() = run { find, s, p ->
        find.typed("Lyo", this); settle(); p.open(); settle()
        assertEquals(listOf("Lyo"), s.asked); assertTrue(find.searching)
        // the next letter comes while "Lyo" is still out
        find.typed("Lyon", this); settle()
        assertFalse("the ask before is let go", find.searching)
        s.answer("Lyo", listOf(town("Lyon-la-Forêt"))); settle()
        assertNull("a late answer to letters no longer typed is not shown", find.results)
        s.answer("Lyon", listOf(town("Lyon")))
        p.open(); settle()
        assertEquals("Lyon", find.results!!.single().name); assertEquals(listOf("Lyo", "Lyon"), s.asked)
        // Search pressed during the pause asks at once, and the pause's own ask never follows
        find.typed("Lyons", this); settle()
        s.answer("Lyons", listOf(town("Lyons")))
        find.search(this); settle(); p.open(); settle()
        assertEquals(listOf("Lyo", "Lyon", "Lyons"), s.asked)
    }

    @Test fun whatWasAnsweredIsKeptForTheSession() = run { find, s, p ->
        s.answer("Lyon", listOf(town("Lyon"))); s.answer("Lyo", listOf(town("Lyon"), town("Lyoth")))
        find.typed("Lyo", this); settle(); p.open(); settle()
        find.typed("Lyon", this); settle(); p.open(); settle()
        assertEquals(2, s.asked.size)
        // back over the same letters, and forward again: answered at once from what is kept, nothing asked, no pause
        val pauses = p.asked.size
        find.typed("Lyo", this); assertEquals(2, find.results!!.size)
        find.typed("Lyon", this); assertEquals(1, find.results!!.size)
        find.typed("LYON", this); assertEquals("the same name in capitals is the same ask", 1, find.results!!.size)
        find.search(this); settle()
        assertEquals(2, s.asked.size); assertEquals(pauses, p.asked.size)
        // fewer letters than are worth asking: the list goes, the field keeps what is typed
        find.typed("Ly", this); assertNull(find.results); assertEquals("Ly", find.query)
    }

    @Test fun withNoConnectionItSaysSo_andAsksAgainLater() = run { find, s, p ->
        s.fail = java.net.UnknownHostException("geocoding-api.open-meteo.com")
        find.typed("Lyon", this); settle(); p.open(); settle()
        assertNull(find.results); assertFalse(find.searching)
        assertTrue(find.note!!.startsWith("No connection: a place can't be looked up by name just now."))
        assertFalse("the host's name is nobody's news", "open-meteo" in find.note!!)
        // a failure is not an answer: it is not kept, and the next ask goes out
        s.fail = null; s.answer("Lyon", listOf(town("Lyon")))
        find.search(this); settle()
        assertEquals(2, s.asked.size); assertEquals("Lyon", find.results!!.single().name); assertNull(find.note)
        // a service that answers with a refusal is said as that
        assertEquals("The search couldn't be reached: no answer in time.", FindState.failedWords(java.net.SocketTimeoutException()))
    }

    @Test fun arrowKeysAndEnter() = run { find, s, p ->
        s.answer("Lyon", listOf(town("Lyon"), town("Lyons"), town("Lyonesse")))
        find.typed("Lyon", this); settle()
        assertNull("Enter with nothing stood on searches at once", find.enter(this)); settle()
        assertEquals(listOf("Lyon"), s.asked); assertEquals(-1, find.marked)
        find.move(1); assertEquals(0, find.marked)
        find.move(1); find.move(1); find.move(1); assertEquals("never past the last", 2, find.marked)
        assertEquals("Lyonesse", find.enter(this)!!.name)
        find.move(-1); find.move(-1); find.move(-1); find.move(-1); assertEquals("above the first is the field again", -1, find.marked)
        // typing on puts the mark away
        find.move(1); find.typed("Lyone", this); assertEquals(-1, find.marked)
    }

    @Test fun clearedIsEmpty_andLetsGoWhatWasOut() = run { find, s, p ->
        find.typed("Lyon", this); settle(); p.open(); settle()
        assertTrue(find.searching)
        find.clear()
        assertEquals("", find.query); assertNull(find.results); assertNull(find.note); assertFalse(find.searching); assertEquals(-1, find.marked)
        s.answer("Lyon", listOf(town("Lyon"))); settle()
        assertNull("what was out when the field was emptied is not shown after", find.results); assertEquals("", find.query)
    }

    @Test fun twoSignsAreAWholeNameWhereTheWritingIsNotAnAlphabet() = run { find, s, p ->
        assertTrue(FindState.worthAsking("東京")); assertFalse(FindState.worthAsking("東"))
        s.answer("東京", listOf(town("東京")))
        find.typed("東京", this); settle(); p.open(); settle()
        assertEquals(listOf("東京"), s.asked)
    }

    @Test fun namesakesAreToldApart_inTheServicesOwnOrder() {
        // made-up answer in the geocoder's shape: three towns of one name, two of them in the same region and country
        val json = """{"results":[
            {"name":"Springfield","latitude":10.11,"longitude":20.22,"admin1":"Upper Shire","admin2":"North Riding","country":"Nowhere"},
            {"name":"Springfield","latitude":30.33,"longitude":40.44,"admin1":"Coast","country":"Elsewhere"},
            {"name":"Springfield","latitude":11.11,"longitude":21.22,"admin1":"Upper Shire","admin2":"South Riding","country":"Nowhere"},
            {"name":"Aardvark Bay","latitude":1.0,"longitude":2.0,"country":"Nowhere"}]}"""
        val found = OpenMeteo.parsePlaces(json)
        assertEquals("the service's order, never A to Z", listOf("Springfield", "Springfield", "Springfield", "Aardvark Bay"), found.map { it.name })
        assertEquals(listOf("North Riding, Upper Shire, Nowhere", "Coast, Elsewhere", "South Riding, Upper Shire, Nowhere", "Nowhere"), found.map { it.detail })
        // the request names no country and no place of the device's: only the letters and the language of the names
        val url = OpenMeteo.searchUrl("Springfield", "fr")
        assertEquals("https://geocoding-api.open-meteo.com/v1/search?name=Springfield&count=10&format=json&language=fr", url)
    }
}

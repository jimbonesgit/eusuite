package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Books by ISBN, without the internet: every answer is a fixture written by hand in the shape of Open Library's
 * `api/books … jscmd=data`, with made-up books under made-up ISBNs whose check digits are right. No test asks a real service.
 */
class IsbnTest {
    private val first = """{"ISBN:9780555000014": {"title": "Archives of salt", "subtitle": "a coast in its papers", "authors": [{"name": "Mireille Dubois", "url": "x"}],
        "publishers": [{"name": "Harbour Lane Press"}], "publish_places": [{"name": "Leeds"}], "publish_date": "March 2018", "number_of_pages": 312,
        "identifiers": {"isbn_13": ["9780555000014"], "isbn_10": ["055500001X"]}}}"""
    private val source = OpenLibrarySource()
    private val address = "https://openlibrary.org/api/books?bibkeys=ISBN:9780555000014&format=json&jscmd=data"

    @Test fun `an ISBN is read in every way it is written, only with a right check digit, and held as thirteen digits`() {
        for (t in listOf("9780140328721", "978-0-14-032872-1", "978 0 14 032872 1", "ISBN 978-0-14-032872-1", "isbn-13: 9780140328721", "0140328726", "0-14-032872-6", "ISBN-10 0 14 032872 6")) assertEquals(t, "9780140328721", Isbn.read(t))
        assertEquals("the X of a ten-digit one", "9780555000014", Isbn.read("0-555-00001-x")); assertEquals("055500001X", Isbn.ten("9780555000014")); assertNull(Isbn.ten("9791099990013"))
        for (t in listOf("9780140328722", "0140328727", "978014032872", "12345", "", "10.5555/jcs.2019.0345", "31452104", "9770140328721", "978-0-14-032872-1 and more")) assertNull(t, Isbn.read(t))
        assertEquals(listOf("9780140328721", "9780555000014"), Isbn.all("978-0-14-032872-1, 0140328726; 055500001X")); assertEquals(listOf("9780140328721", "9780555000014"), Isbn.all("9780140328721 9780555000014"))
        assertTrue(Isbn.same("0-14-032872-6", "9780140328721")); assertFalse(Isbn.same("9780555000014", "9780555000021")); assertFalse(Isbn.same("x", "x"))
        // the door for a national library later: the group an ISBN stands in. None is preferred, none is built
        assertEquals(listOf("978-0", "978-2", "978-3", "978-4", "978-80", "978-950", "979-10", "979-8"), listOf("9780140328721", "9782123456780", "9783999990019", "9784123450010", "9788000000000", "9789500000000", "9791099990013", "9798000000000").map(Isbn::group))
    }

    @Test fun `Open Library is asked by ISBN alone, one address, and answers with that edition`() {
        assertEquals("openlibrary.org", source.host); assertEquals(address, source.idAddress("ISBN 0-555-00001-X")); assertNull(source.idAddress("10.5555/x")); assertNull(source.idAddress("055500001-1"))
        assertEquals("never by a title: another edition would answer", emptyList<String>(), source.asks(Work(title = "Archives of salt", year = 2018)))
        assertEquals("9780140328721", source.idOf(mapOf("ISBN" to "0-14-032872-6"))); assertNull(source.idOf(mapOf("title" to "x"))); assertNull(source.idOf(mapOf("ISBN" to "123")))
        val asked = ArrayList<String>()
        val f = source.byId("055500001X") { a -> asked += a; first }!!
        assertEquals(listOf(address), asked); assertEquals("Archives of salt: a coast in its papers", f.work.title); assertEquals(listOf(Person("Dubois", "Mireille")), f.work.authors); assertEquals(2018, f.work.year)
        assertEquals("Harbour Lane Press", f.work.publisher); assertEquals("Leeds", f.work.place); assertEquals("book", f.work.type); assertEquals(mapOf("ISBN" to "9780555000014", "number-of-pages" to "312"), f.more)
        assertNull("a book it does not have", source.byId("9780555000021") { "{}" }); assertNull(source.byId("9780555000021") { null })
        // held against a book of one's own: asked by its ISBN, and what differs is named
        val mine = Work(type = "book", title = "Archives of salt", authors = listOf(Person("Dubois", "M.")), year = 2017)
        val r = OnlineCheck.one(mine, source, { first }, csl = mapOf("ISBN" to "0-555-00001-X"))
        assertEquals(listOf(address), r.sent); assertEquals(listOf("year", "title", "publisher"), r.corrections.map { it.field }); assertEquals("2018", r.corrections[0].new)
        val none = OnlineCheck.one(mine, source, { throw AssertionError("asked $it") }); assertNull(none.record); assertEquals(emptyList<String>(), none.sent)
    }

    @Test fun `a page that names a book by its ISBN is asked about at the record of books, once that record is let in`() {
        val seen = Catch.Seen(Catch.Ids(isbn = "9780555000014"), "the page", mapOf("type" to "book", "title" to "Archives of salt"), null, emptyList(), emptyList(), true)
        assertEquals("left out until eubrowser lists its host", emptyList<String>(), CatchRecords.asks(seen, false, emptySet(), CatchSources.all()).map { it.address })
        val sources = CatchSources.all(openLibrary = "")
        val asks = CatchRecords.asks(seen, false, emptySet(), sources); assertEquals(listOf(address), asks.map { it.address }); assertEquals("the ISBN", asks[0].carries); assertEquals("Open Library", asks[0].source.name)
        assertEquals(emptyList<String>(), CatchRecords.asks(seen, false, setOf("Open Library"), sources).map { it.address })
        // not answered yet: it is what is to be fetched; answered: the edition, with its ISBN; not known there: said
        assertEquals(listOf(address), CatchRecords.read(seen, false, emptySet(), sources, emptyMap()).more.map { it.address })
        val read = CatchRecords.read(seen, false, emptySet(), sources, mapOf(address to CatchRecords.Answer(200, first)))
        assertEquals(listOf("Open Library"), read.found.map { it.source.name }); assertEquals("9780555000014", read.found[0].item["ISBN"]); assertEquals("Archives of salt: a coast in its papers", read.found[0].item["title"]); assertEquals(listOf(address), read.asked.map { it.address })
        assertEquals(listOf("Open Library has no record of ISBN 9780555000014."), CatchRecords.read(seen, false, emptySet(), sources, mapOf(address to CatchRecords.Answer(200, "{}"))).said)
        assertTrue(CatchRecords.read(seen, false, emptySet(), sources, mapOf(address to CatchRecords.Answer(503, "", "30"))).said.single().startsWith("Open Library asked us to wait 30 seconds"))
        // a page with a DOI goes to the DOI's records as before, the ISBN beside it or not
        val both = Catch.Seen(Catch.Ids(doi = "10.5555/hlp.2018.77", isbn = "9780555000014"), "the page", mapOf("type" to "book", "title" to "Archives of salt", "DOI" to "10.5555/hlp.2018.77"), null, emptyList(), emptyList(), true)
        assertEquals(listOf("Crossref", "PubMed"), CatchRecords.asks(both, false, emptySet(), sources).map { it.source.name })
    }
}

package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchModelTest {
    private val data = FakeData()
    private val seen = ArrayList<SearchState>()
    private val model = SearchModel(data) { seen += it }

    @Test fun `starts with an empty field and no suggestions`() {
        assertEquals(SearchState.Typing(), model.state)
        assertTrue(data.suggests.isEmpty())
    }

    @Test fun `typing asks for suggestions for the trimmed text`() {
        model.type("  cat ")
        assertEquals("cat", data.suggests.single().text)
        data.suggests[0].onResult(listOf("cats", " cat videos ", "", "cats"))
        assertEquals(SearchState.Typing(listOf("cats", "cat videos")), model.state)
    }

    @Test fun `only the latest text is answered`() {
        model.type("c"); model.type("ca")
        assertTrue(data.suggests[0].cancelled)
        data.suggests[1].onResult(listOf("cat"))
        data.suggests[0].onResult(listOf("old answer"))   // arrives late anyway
        assertEquals(SearchState.Typing(listOf("cat")), model.state)
    }

    @Test fun `emptying the field clears suggestions and asks nothing`() {
        model.type("ca")
        data.suggests[0].onResult(listOf("cat"))
        model.type("   ")
        assertEquals(SearchState.Typing(), model.state)
        assertEquals(1, data.suggests.size)
    }

    @Test fun `submitting nothing does nothing`() {
        assertFalse(model.submit("   "))
        assertTrue(data.asks.isEmpty())
        assertNull(model.query)
    }

    @Test fun `submit loads, then results arrive as one list without repeats`() {
        assertTrue(model.submit(" cats "))
        assertEquals(SearchState.Loading("cats"), model.state)
        assertEquals("search:cats", data.asks.single().what)
        data.asks[0].onBatch(listOf(shelf(null, "a", "b")))
        data.asks[0].onBatch(listOf(shelf("More", "b", "c")))
        data.asks[0].onDone()
        val results = model.state as SearchState.Results
        assertEquals(listOf("a", "b", "c"), results.cards.map { it.videoId })
        assertFalse(results.arriving)
        assertEquals("cats", model.query)
    }

    @Test fun `a suggestion answered after submit does not replace the results`() {
        model.type("cat")
        model.submit("cat")
        assertTrue(data.suggests[0].cancelled)
        data.suggests[0].onResult(listOf("cats"))
        assertEquals(SearchState.Loading("cat"), model.state)
    }

    @Test fun `no results is said, with the words searched`() {
        model.submit("zzzz")
        data.asks[0].onDone()
        assertEquals(SearchState.Empty("zzzz"), model.state)
    }

    @Test fun `a failed search says why and can be retried`() {
        model.submit("cats")
        data.asks[0].onError("no network")
        assertEquals(SearchState.Failed("cats", "no network"), model.state)
        model.retry()
        assertEquals(listOf("search:cats", "search:cats"), data.asks.map { it.what })
        assertEquals(SearchState.Loading("cats"), model.state)
    }

    @Test fun `a new search drops the old one's late results`() {
        model.submit("cats"); model.submit("dogs")
        assertTrue(data.asks[0].cancelled)
        data.asks[0].onBatch(listOf(shelf(null, "cat1")))
        data.asks[1].onBatch(listOf(shelf(null, "dog1")))
        assertEquals(listOf("dog1"), (model.state as SearchState.Results).cards.map { it.videoId })
    }

    @Test fun `typing again after results goes back to typing`() {
        model.submit("cats")
        data.asks[0].onBatch(listOf(shelf(null, "a")))
        model.type("catsx")
        assertTrue(model.state is SearchState.Typing)
        assertNull(model.query)
        data.asks[0].onBatch(listOf(shelf(null, "late")))   // the old search must not come back
        assertTrue(model.state is SearchState.Typing)
    }
}

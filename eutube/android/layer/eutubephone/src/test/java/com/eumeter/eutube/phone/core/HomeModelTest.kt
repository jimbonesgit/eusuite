package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeModelTest {
    private val data = FakeData()
    private val seen = ArrayList<HomeState>()
    private val model = HomeModel(data) { seen += it }
    private val shown get() = model.state as HomeState.Shown

    @Test fun `opens loading and asks for the section`() {
        model.open(Section.HOME)
        assertEquals(HomeState.Loading, model.state)
        assertEquals(listOf("section:HOME"), data.asks.map { it.what })
    }

    @Test fun `shelves arrive in batches and stay in order`() {
        model.open(Section.HOME)
        data.asks[0].onBatch(listOf(shelf("Recommended", "a", "b")))
        assertTrue(shown.arriving)
        data.asks[0].onBatch(listOf(shelf("Music", "c"), shelf("News", "d")))
        data.asks[0].onDone()
        assertEquals(listOf("Recommended", "Music", "News"), shown.shelves.map { it.title })
        assertFalse(shown.arriving)
        assertFalse(shown.asGrid)
    }

    @Test fun `a shelf with nothing playable is not shown`() {
        model.open(Section.HOME)
        data.asks[0].onBatch(listOf(shelf("Channels only"), shelf("Videos", "a")))
        assertEquals(listOf("Videos"), shown.shelves.map { it.title })
    }

    @Test fun `a titled shelf sent again continues the one shown, without repeats`() {
        model.open(Section.HOME)
        data.asks[0].onBatch(listOf(shelf("Recommended", "a", "b")))
        data.asks[0].onBatch(listOf(shelf("Recommended", "b", "c")))
        assertEquals(1, shown.shelves.size)
        assertEquals(listOf("a", "b", "c"), shown.shelves[0].cards.map { it.videoId })
    }

    @Test fun `untitled shelves are never merged with each other`() {
        model.open(Section.TRENDING)
        data.asks[0].onBatch(listOf(shelf(null, "a"), shelf(null, "b")))
        assertEquals(2, shown.shelves.size)
    }

    @Test fun `the same video twice in one shelf is one card`() {
        model.open(Section.HOME)
        data.asks[0].onBatch(listOf(shelf("R", "a", "a", "b")))
        assertEquals(listOf("a", "b"), shown.shelves[0].cards.map { it.videoId })
    }

    @Test fun `nothing at all is empty, not a blank screen`() {
        model.open(Section.NEWS)
        data.asks[0].onDone()
        assertEquals(HomeState.Empty, model.state)
    }

    @Test fun `a failure with nothing shown says why`() {
        model.open(Section.HOME)
        data.asks[0].onError("no network")
        assertEquals(HomeState.Failed("no network"), model.state)
    }

    @Test fun `a failure after shelves arrived keeps them`() {
        model.open(Section.HOME)
        data.asks[0].onBatch(listOf(shelf("R", "a")))
        data.asks[0].onError("timeout")
        assertEquals(listOf("R"), shown.shelves.map { it.title })
        assertFalse(shown.arriving)
    }

    @Test fun `one lone shelf, all arrived, is a grid`() {
        model.open(Section.TRENDING)
        data.asks[0].onBatch(listOf(shelf(null, "a", "b")))
        assertFalse("still arriving: rows", shown.asGrid)
        data.asks[0].onDone()
        assertTrue(shown.asGrid)
    }

    @Test fun `changing section cancels the old load and ignores its late answers`() {
        model.open(Section.HOME)
        model.open(Section.MUSIC)
        assertTrue(data.asks[0].cancelled)
        data.asks[0].onBatch(listOf(shelf("Home's", "x")))   // late, from the section left
        data.asks[0].onDone()
        assertEquals(HomeState.Loading, model.state)
        data.asks[1].onBatch(listOf(shelf("Music's", "m")))
        assertEquals(listOf("Music's"), shown.shelves.map { it.title })
        assertEquals(Section.MUSIC, model.section)
    }

    @Test fun `refresh asks the same section again from nothing`() {
        model.open(Section.GAMING)
        data.asks[0].onBatch(listOf(shelf("G", "a")))
        model.refresh()
        assertEquals(HomeState.Loading, model.state)
        assertEquals(listOf("section:GAMING", "section:GAMING"), data.asks.map { it.what })
    }

    @Test fun `the end of a shelf that has more asks once and appends what is new`() {
        model.open(Section.HOME)
        data.asks[0].onBatch(listOf(shelf("R", "a", "b", more = true)))
        data.asks[0].onDone()
        model.reachedEnd(0)
        model.reachedEnd(0)   // still scrolling at the end: not asked twice
        assertEquals(1, data.mores.size)
        assertEquals(setOf(0), shown.extending)
        data.mores[0].onResult(shelf("R", "b", "c", more = true))
        assertEquals(listOf("a", "b", "c"), shown.shelves[0].cards.map { it.videoId })
        assertTrue(shown.extending.isEmpty())
        assertTrue(shown.shelves[0].hasMore)
        model.reachedEnd(0)
        assertEquals(2, data.mores.size)
        assertEquals("the next ask carries the newest handle", "R", data.mores[1].shelf.handle)
    }

    @Test fun `a shelf without more is never asked`() {
        model.open(Section.HOME)
        data.asks[0].onBatch(listOf(shelf("R", "a")))
        model.reachedEnd(0)
        model.reachedEnd(7)   // no such shelf
        assertTrue(data.mores.isEmpty())
    }

    @Test fun `more that brings nothing new is the end, so it cannot loop`() {
        model.open(Section.HOME)
        data.asks[0].onBatch(listOf(shelf("R", "a", more = true)))
        model.reachedEnd(0)
        data.mores[0].onResult(shelf("R", "a", more = true))
        assertFalse(shown.shelves[0].hasMore)
        model.reachedEnd(0)
        assertEquals(1, data.mores.size)
    }

    @Test fun `more that fails or has nothing ends the shelf and keeps its cards`() {
        model.open(Section.HOME)
        data.asks[0].onBatch(listOf(shelf("A", "a", more = true), shelf("B", "b", more = true)))
        model.reachedEnd(0); model.reachedEnd(1)
        data.mores[0].onError("boom")
        data.mores[1].onResult(null)
        assertEquals(listOf(listOf("a"), listOf("b")), shown.shelves.map { s -> s.cards.map { it.videoId } })
        assertTrue(shown.shelves.none { it.hasMore })
    }

    @Test fun `more answered after the section changed is dropped`() {
        model.open(Section.HOME)
        data.asks[0].onBatch(listOf(shelf("R", "a", more = true)))
        model.reachedEnd(0)
        model.open(Section.MUSIC)
        assertTrue(data.mores[0].cancelled)
        data.asks[1].onBatch(listOf(shelf("M", "m")))
        data.mores[0].onResult(shelf("R", "z"))
        assertEquals(listOf("m"), shown.shelves[0].cards.map { it.videoId })
    }

    @Test fun `closing cancels and nothing is drawn afterwards`() {
        model.open(Section.HOME)
        model.close()
        val drawn = seen.size
        data.asks[0].onBatch(listOf(shelf("R", "a")))
        data.asks[0].onDone()
        assertTrue(data.asks[0].cancelled)
        assertEquals(drawn, seen.size)
    }
}

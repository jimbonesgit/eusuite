package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TogetherTest {
    private val data = FakeData()
    private val fetch = FakeFetch()
    private val changed = ArrayList<String>()
    private val model = TogetherModel(data, fetch) { changed += it }
    private val talks = Source("s1", "Talks", "https://a.example/feed", SourceKind.FEED)
    private val page = Source("s2", "Site", "https://b.example/", SourceKind.PAGE)
    private val ada = Source("s3", "Ada", Links.channelFeed("UC0123456789012345678901"), SourceKind.FEED)
    private fun places(vararg sources: Source) = Arrangement(FakeStore()).places(sources.toList())
    private fun place(section: Section) = places().first { it.section == section }

    @Test fun signedOutOnlyWhatCanBeFilledIsATileAndOneLineSaysWhy() {
        val shown = places(talks)
        val out = Together.tiles(shown, signedIn = false, follows = false).mapNotNull { it.section }
        assertEquals(listOf(Section.TRENDING, Section.MUSIC, Section.NEWS, Section.GAMING, Section.LIVE, Section.SPORTS), out)
        assertTrue(Together.asksToSignIn(shown, signedIn = false, follows = false))
        // followed in eutube without an account: those are tiles at once
        assertEquals(listOf(Section.FOLLOWING, Section.CREATORS), Together.tiles(shown, signedIn = false, follows = true).mapNotNull { it.section }.take(2))
        assertEquals(shown.size - 1, Together.tiles(shown, signedIn = true, follows = false).size)          // all but home itself
        assertFalse(Together.asksToSignIn(shown, signedIn = true, follows = false))
        // the person hid what an account fills: nothing is asked of them
        assertFalse(Together.asksToSignIn(shown.filter { it.section == null || it.section!! >= Section.TRENDING }, signedIn = false, follows = false))
    }

    @Test fun theGridIsTwoColumnsOnAPhoneAndMoreWithRoom() {
        assertEquals(2, Together.columns(360)); assertEquals(2, Together.columns(320)); assertEquals(4, Together.columns(640)); assertEquals(8, Together.columns(1280))
        assertEquals(listOf(1, 4, 2), TileSize.values().map { Together.span(it, 4) })
    }

    @Test fun aTileIsAskedForOnceAndStopsWhenItHasEnough() {
        model.seen(place(Section.HOME)); model.seen(place(Section.HOME))
        assertEquals(1, data.asks.size)
        assertEquals(TileState.Loading, model.state("y:HOME"))
        data.asks[0].onBatch(listOf(shelf("a", "1", "2"), shelf("b", "2", "3")))
        assertEquals(listOf("1", "2", "3"), (model.state("y:HOME") as TileState.Shown).cards.map { it.videoId })
        assertFalse(data.asks[0].cancelled)
        data.asks[0].onBatch(listOf(shelf("c", *(10..30).map { "$it" }.toTypedArray())))
        assertTrue(data.asks[0].cancelled)
        assertEquals(Together.ENOUGH, (model.state("y:HOME") as TileState.Shown).cards.size)
        data.asks[0].onDone()                                                          // too late to matter
        assertEquals(Together.ENOUGH, (model.state("y:HOME") as TileState.Shown).cards.size)
        assertEquals(listOf("y:HOME", "y:HOME"), changed)
    }

    @Test fun eachTileFailsOrIsEmptyByItself() {
        model.seen(place(Section.MUSIC)); model.seen(place(Section.NEWS))
        data.asks[0].onError("no"); data.asks[1].onDone()
        assertEquals(TileState.Failed("no", offline = false), model.state("y:MUSIC"))
        assertEquals(Why.NOTHING_CAME, (model.state("y:NEWS") as TileState.Empty).blank!!.why)
        model.again(place(Section.MUSIC))
        assertEquals(3, data.asks.size)
        assertEquals(TileState.Loading, model.state("y:MUSIC"))
        data.asks[0].onBatch(listOf(shelf("old", "x")))                                 // the answer to the first asking
        assertEquals(TileState.Loading, model.state("y:MUSIC"))
    }

    @Test fun refreshForgetsEverythingAndAsksForNothingByItself() {
        model.seen(place(Section.MUSIC))
        data.asks[0].onBatch(listOf(shelf("a", "1")))
        model.refresh()
        assertEquals(TileState.Loading, model.state("y:MUSIC"))
        assertEquals(1, data.asks.size)
        model.seen(place(Section.MUSIC))
        assertEquals(2, data.asks.size)
    }

    @Test fun theirOwnSourcesAreTilesToo() {
        for (p in places(talks, page).filter { it.source != null }) model.seen(p)
        assertEquals(listOf("https://a.example/feed"), fetch.asks.map { it.address })
        assertEquals(TileState.Page, model.state("s:s2"))
        fetch.asks[0].onError("refused")
        assertEquals(TileState.Failed("refused", offline = false), model.state("s:s1"))
        assertTrue(places(page).none { it.together && model.state(it.key) != TileState.Loading })
    }

    @Test fun whoIsFollowedInEutubeIsReadFromTheSources() {
        val people = Follow.channels(listOf(talks, ada, page, ada.copy(id = "s4", name = "Ada again")))
        assertEquals(listOf("Ada"), people.map { it.title })
        assertTrue(people[0].isChannel)
        assertEquals("https://www.youtube.com/channel/UC0123456789012345678901", Links.of(people[0]))
        assertEquals(listOf(CardAction.OPEN_CHANNEL, CardAction.SHARE, CardAction.COPY_LINK), CardActions.of(people[0], CardActions.Around(queueExists = true, tvOffers = true)))
    }
}

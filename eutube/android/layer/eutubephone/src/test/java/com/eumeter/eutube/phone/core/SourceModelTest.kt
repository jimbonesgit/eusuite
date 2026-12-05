package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceModelTest {
    private val fetch = FakeFetch()
    private val seen = ArrayList<SourceState>()
    private val model = SourceModel(fetch) { seen += it }
    private val feedSource = Source("s1", "Talks", "https://site.example/", SourceKind.FEED)
    private val page = Source("s2", "A site", "https://page.example/", SourceKind.PAGE)
    private val feed = """<rss><channel><title>Talks</title><item><guid>1</guid><title>One</title><enclosure url="https://site.example/1.mp4" type="video/mp4"/></item></channel></rss>"""

    @Test fun aFeedIsFetchedAndShownAsCards() {
        model.open(feedSource)
        assertEquals(SourceState.Loading, model.state)
        assertEquals("https://site.example/", fetch.asks.single().address)
        fetch.asks.single().onResult(feed, "https://site.example/")
        val shown = model.state as SourceState.Shown
        assertEquals("Talks", shown.title)
        assertEquals(listOf("One"), shown.cards.map { it.title })
        assertEquals("https://site.example/1.mp4", shown.cards.single().mediaUrl)
    }

    @Test fun aPageSourceIsNeverFetched() {
        model.open(page)
        assertEquals(SourceState.Page, model.state)
        assertTrue(fetch.asks.isEmpty())
    }

    @Test fun aPageThatNamesItsFeedIsFollowedOnce() {
        model.open(feedSource)
        fetch.asks[0].onResult("""<html><head><link rel="alternate" type="application/rss+xml" href="/feed.xml"></head></html>""", "https://site.example/")
        assertEquals(SourceState.Loading, model.state)
        assertEquals("https://site.example/feed.xml", fetch.asks[1].address)
        // …and if that names another, it is not chased further.
        fetch.asks[1].onResult("""<html><head><link rel="alternate" type="application/rss+xml" href="/other.xml"></head></html>""", "https://site.example/feed.xml")
        assertEquals(SourceState.NotAFeed, model.state)
        assertEquals(2, fetch.asks.size)
    }

    @Test fun theNamedFeedIsShown() {
        model.open(feedSource)
        fetch.asks[0].onResult("""<html><head><link rel="alternate" type="application/atom+xml" href="feed.xml"></head></html>""", "https://www.site.example/home/")
        assertEquals("https://www.site.example/home/feed.xml", fetch.asks[1].address)   // against where the page really came from
        fetch.asks[1].onResult(feed, "https://www.site.example/home/feed.xml")
        assertEquals(1, (model.state as SourceState.Shown).cards.size)
    }

    @Test fun aPageThatNamesOnlyItselfIsNotAFeed() {
        model.open(feedSource)
        fetch.asks[0].onResult("""<html><head><link rel="alternate" type="application/rss+xml" href="https://site.example/"></head></html>""", "https://site.example/")
        assertEquals(SourceState.NotAFeed, model.state)
        assertEquals(1, fetch.asks.size)
    }

    @Test fun anEmptyFeedSaysSo() {
        model.open(feedSource)
        fetch.asks.single().onResult("<rss><channel><title>Quiet</title></channel></rss>", "https://site.example/")
        assertEquals(SourceState.Empty, model.state)
    }

    @Test fun aFailureIsSaidInItsOwnWordsAndCanBeTriedAgain() {
        model.open(feedSource)
        fetch.asks.single().onError("HTTP 503")
        assertEquals(SourceState.Failed("HTTP 503"), model.state)
        model.refresh()
        assertEquals(SourceState.Loading, model.state)
        fetch.asks.last().onResult(feed, "https://site.example/")
        assertTrue(model.state is SourceState.Shown)
    }

    @Test fun anAnswerForASourceNoLongerOpenIsDropped() {
        model.open(feedSource)
        val first = fetch.asks.single()
        model.open(page)
        assertTrue(first.cancelled)
        first.onResult(feed, "https://site.example/")
        assertEquals(SourceState.Page, model.state)
    }

    @Test fun afterClosingNothingMoreIsShown() {
        model.open(feedSource)
        val before = seen.size
        model.close()
        fetch.asks.single().onResult(feed, "https://site.example/")
        fetch.asks.single().onError("late")
        assertEquals(before, seen.size)
        model.refresh()                                   // nothing is open: nothing is asked
        assertEquals(1, fetch.asks.size)
    }
}

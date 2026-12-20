package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArrangementTest {
    private val store = FakeStore()
    private val a = Arrangement(store)
    private val talks = Source("s1", "Talks", "https://a.example/feed", SourceKind.FEED)
    private val site = Source("s2", "Site", "https://b.example/", SourceKind.PAGE)
    private val both = listOf(talks, site)
    private fun keys(sources: List<Source> = both) = a.shown(sources).map { it.key }
    private val today = listOf("all") + Section.values().map { "y:" + it.name } + listOf("s:s1", "s:s2")

    @Test fun untouchedItIsHomeAsItWas() {
        assertEquals(today, keys())
        assertTrue(a.suggested)
        assertTrue(a.places(both).all { !it.hidden && it.shape == Shape.AUTO })
        assertTrue(a.shown(both).first().together)
        assertEquals(Section.HOME, a.shown(both)[1].section)
    }

    @Test fun aSourceCanBePutBeforeYouTubesSections() {
        a.first(both, "s:s2")
        assertEquals("s:s2", keys().first())
        assertEquals(today.size, keys().size)
        assertFalse(a.suggested)
        assertEquals(site, a.shown(both).first().source)
    }

    @Test fun everyChangeCanBeTakenBackAndNothingIsOfferedForNone() {
        val first = a.step { a.hide(both, "y:TRENDING", true) }
        val second = a.step { a.first(both, "s:s2") }
        assertEquals("", first)
        assertTrue(a.step { a.move(both, "s:s2", -1) } == null)      // already first: nothing to take back
        val third = a.step { a.reset() }
        assertTrue(a.suggested)
        a.restore(third!!); assertEquals("s:s2", keys().first())
        a.restore(second!!); assertFalse("y:TRENDING" in keys()); assertEquals("all", keys().first())
        a.restore(first!!); assertTrue(a.suggested)
    }

    @Test fun movingStopsAtTheEnds() {
        a.move(both, "all", -1)
        assertEquals(today, keys())
        a.move(both, "y:HOME", 1)
        assertEquals(listOf("all", "y:FOLLOWING", "y:HOME"), keys().take(3))
        a.move(both, "s:s2", 5)
        assertEquals("s:s2", keys().last())
    }

    @Test fun hiddenPlacesLeaveHomeAndCanBeShownAgainWhereTheyWere() {
        a.hide(both, "y:TRENDING", true)
        assertFalse("y:TRENDING" in keys())
        assertEquals(today.indexOf("y:TRENDING"), a.places(both).indexOfFirst { it.key == "y:TRENDING" })
        a.hide(both, "y:TRENDING", false)
        assertEquals(today, keys())
    }

    @Test fun everySectionOfYouTubesCanBeHiddenByThePersonsHand() {
        for (s in Section.values()) a.hide(both, Arrangement.key(s), true)
        assertEquals(listOf("all", "s:s1", "s:s2"), keys())
    }

    @Test fun aSourceAddedLaterJoinsAtTheEndAndOneRemovedIsDropped() {
        a.first(listOf(talks), "s:s1")
        assertEquals("s:s2", keys(both).last())
        assertEquals("s:s1", keys(both).first())
        assertFalse("s:s1" in keys(listOf(site)))
        assertEquals("s:s1", keys(both).first())              // and it is back in its place if it returns (undo of a removal)
    }

    @Test fun shapeIsPerPlace() {
        a.shape(both, "y:HOME", Shape.GRID)
        assertEquals(Shape.GRID, a.places(both).first { it.key == "y:HOME" }.shape)
        assertEquals(Shape.AUTO, a.places(both).first { it.key == "y:MUSIC" }.shape)
        assertTrue(Arrangement.asGrid(Shape.GRID, 5, true))
        assertFalse(Arrangement.asGrid(Shape.ROWS, 1, false))
        assertTrue(Arrangement.asGrid(Shape.AUTO, 1, false))
        assertFalse(Arrangement.asGrid(Shape.AUTO, 1, true))
        assertFalse(Arrangement.asGrid(Shape.AUTO, 3, false))
    }

    @Test fun anArrangementMadeBeforeThereWereTilesGetsThemBesideTheirNeighbours() {
        store.write(Arrangement.KEY, "y:MUSIC\tshown\tGRID\ny:HOME\tshown\tAUTO\ny:TRENDING\thidden\tAUTO\ny:NEWS\tshown\tAUTO\ny:GAMING\tshown\tAUTO\ny:LIVE\tshown\tAUTO\ny:SPORTS\tshown\tAUTO")
        assertEquals(listOf("all", "y:MUSIC", "y:HOME", "y:FOLLOWING", "y:CREATORS", "y:HISTORY", "y:NEWS"), keys().take(7))
        assertEquals(TileSize.LARGE, a.places(both).first { it.key == "y:HOME" }.size)
        assertEquals(Shape.GRID, a.places(both).first { it.key == "y:MUSIC" }.shape)
    }

    @Test fun sizeIsPerPlaceAndIsKept() {
        a.size(both, "y:MUSIC", TileSize.LARGE); a.size(both, "s:s1", TileSize.WIDE)
        val places = Arrangement(store).places(both)
        assertEquals(TileSize.LARGE, places.first { it.key == "y:MUSIC" }.size)
        assertEquals(TileSize.WIDE, places.first { it.key == "s:s1" }.size)
        assertEquals(TileSize.WIDE, places.first { it.key == "y:FOLLOWING" }.size)
        assertEquals(TileSize.SMALL, places.first { it.key == "s:s2" }.size)
    }

    @Test fun backToTheSuggestionAndBackAgain() {
        a.first(both, "s:s2"); a.hide(both, "y:NEWS", true)
        val mine = keys()
        val was = a.reset()
        assertEquals(today, keys()); assertTrue(a.suggested)
        a.restore(was)
        assertEquals(mine, keys())
    }

    @Test fun unknownAndDamagedRowsAreIgnored() {
        store.write(Arrangement.KEY, "y:GONE\tshown\tAUTO\ns:s2\thidden\tWHAT\n\ny:MUSIC")
        val places = a.places(both)
        assertEquals(listOf("all", "s:s2", "y:MUSIC", "y:NEWS"), places.take(4).map { it.key })
        assertTrue(places[1].hidden); assertEquals(Shape.AUTO, places[1].shape)
        assertEquals(today.size, places.size)
    }

    @Test fun whatTheKeyNamesNothingForChangesNothing() {
        a.move(both, "s:none", 1); a.hide(both, "s:none", true); a.shape(both, "y:NOPE", Shape.GRID)
        assertTrue(a.suggested)
    }

    // ── export ──

    @Test fun settingsGoOutAndComeBack() {
        val sources = Sources(store)
        val one = sources.add("Tab\tname", "a.example/feed", SourceKind.FEED).source!!
        a.first(sources.list, Arrangement.key(one))
        val text = PhoneExport.write(store)
        val other = FakeStore()
        assertTrue(PhoneExport.read(text, other))
        assertEquals(sources.list, Sources(other).list)
        assertEquals(a.places(sources.list), Arrangement(other).places(Sources(other).list))
    }

    @Test fun linkedTvsAreNotInTheFile() {
        store.write(RemoteModel.KEY, "screen-secret\tLiving room")
        assertFalse("screen-secret" in PhoneExport.write(store))
        val other = FakeStore()
        PhoneExport.read(PhoneExport.write(store) + RemoteModel.KEY + "\tx\\ty\n", other)
        assertEquals(null, other.read(RemoteModel.KEY))
    }

    @Test fun whatIsNotSuchAFileChangesNothing() {
        Sources(store).add("a", "a.example", SourceKind.FEED)
        val before = HashMap(store.held)
        assertFalse(PhoneExport.read("hello", store))
        assertFalse(PhoneExport.read("", store))
        assertFalse(PhoneExport.read("eutube phone settings 1\n", store))
        assertEquals(before, store.held)
    }

    @Test fun aFileEditedByHandCannotPutInWhatIsNotASource() {
        val text = "eutube phone settings 1\n" + Rows.encode(listOf(listOf(Sources.KEY, "s1\tOk\thttps://a.example\tFEED\ns2\tBad\tfile:///sdcard/x\tFEED\ns3\tAlso\tjavascript:alert(1)\tPAGE")))
        val other = FakeStore()
        assertTrue(PhoneExport.read(text, other))
        assertEquals(listOf("https://a.example"), Sources(other).list.map { it.address })
    }
}

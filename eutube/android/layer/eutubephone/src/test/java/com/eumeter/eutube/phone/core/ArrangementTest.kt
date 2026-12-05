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
    private val today = Section.values().map { "y:" + it.name } + listOf("s:s1", "s:s2")

    @Test fun untouchedItIsHomeAsItWas() {
        assertEquals(today, keys())
        assertTrue(a.suggested)
        assertTrue(a.places(both).all { !it.hidden && it.shape == Shape.AUTO })
        assertEquals(Section.HOME, a.shown(both).first().section)
    }

    @Test fun aSourceCanBePutBeforeYouTubesSections() {
        a.first(both, "s:s2")
        assertEquals("s:s2", keys().first())
        assertEquals(today.size, keys().size)
        assertFalse(a.suggested)
        assertEquals(site, a.shown(both).first().source)
    }

    @Test fun movingStopsAtTheEnds() {
        a.move(both, "y:HOME", -1)
        assertEquals(today, keys())
        a.move(both, "y:HOME", 1)
        assertEquals(listOf("y:TRENDING", "y:HOME"), keys().take(2))
        a.move(both, "s:s2", 5)
        assertEquals("s:s2", keys().last())
    }

    @Test fun hiddenPlacesLeaveHomeAndCanBeShownAgainWhereTheyWere() {
        a.hide(both, "y:TRENDING", true)
        assertFalse("y:TRENDING" in keys())
        assertEquals(1, a.places(both).indexOfFirst { it.key == "y:TRENDING" })
        a.hide(both, "y:TRENDING", false)
        assertEquals(today, keys())
    }

    @Test fun everySectionOfYouTubesCanBeHiddenByThePersonsHand() {
        for (s in Section.values()) a.hide(both, Arrangement.key(s), true)
        assertEquals(listOf("s:s1", "s:s2"), keys())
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
        assertEquals(listOf("s:s2", "y:MUSIC"), places.take(2).map { it.key })
        assertTrue(places[0].hidden); assertEquals(Shape.AUTO, places[0].shape)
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

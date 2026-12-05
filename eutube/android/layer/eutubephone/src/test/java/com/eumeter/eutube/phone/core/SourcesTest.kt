package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourcesTest {
    private val store = FakeStore()
    private fun sources() = Sources(store)

    @Test fun nothingIsListedUntilThePersonAdds() {
        assertTrue(sources().list.isEmpty())
    }

    @Test fun anAddressIsMadeWhole() {
        assertEquals("https://example.org/feed", Sources.address(" example.org/feed "))
        assertEquals("http://example.org/feed.xml", Sources.address("http://example.org/feed.xml"))
        assertEquals("https://example.org:8080/feed", Sources.address("example.org:8080/feed"))
        assertEquals("HTTPS://Example.org/a?b=c#d", Sources.address("HTTPS://Example.org/a?b=c#d"))
    }

    @Test fun whatIsNotAWebAddressIsRefused() {
        assertNull(Sources.address(""))
        assertNull(Sources.address("   "))
        assertNull(Sources.address("two words"))
        assertNull(Sources.address("ftp://example.org/file"))
        assertNull(Sources.address("file:///sdcard/feed.xml"))
        assertNull(Sources.address("https://"))
    }

    @Test fun addingKeepsNameAddressAndKind() {
        val s = sources()
        val added = s.add("Talks", "example.org/talks.rss", SourceKind.FEED).source!!
        assertEquals(Source(added.id, "Talks", "https://example.org/talks.rss", SourceKind.FEED), added)
        assertEquals(listOf(added), s.list)
        assertEquals(listOf(added), sources().list)       // and it is there after a restart
    }

    @Test fun aSourceWithoutANameIsNamedByItsHost() {
        assertEquals("example.org", sources().add("  ", "https://www.example.org/feed", SourceKind.FEED).source!!.name)
    }

    @Test fun aBadAddressAddsNothing() {
        val s = sources()
        assertEquals(Sources.Problem.ADDRESS, s.add("x", "not an address", SourceKind.FEED).problem)
        assertTrue(s.list.isEmpty())
    }

    @Test fun theSameAddressIsNotAddedTwice() {
        val s = sources()
        s.add("a", "example.org/feed", SourceKind.FEED)
        assertEquals(Sources.Problem.ALREADY, s.add("b", "https://example.org/feed", SourceKind.PAGE).problem)
        assertEquals(1, s.list.size)
    }

    @Test fun idsAreNeverReused() {
        val s = sources()
        val a = s.add("a", "a.example", SourceKind.FEED).source!!
        val b = s.add("b", "b.example", SourceKind.FEED).source!!
        s.remove(a.id)
        val c = s.add("c", "c.example", SourceKind.FEED).source!!
        assertEquals(3, setOf(a.id, b.id, c.id).size)
    }

    @Test fun editingChangesInPlace() {
        val s = sources()
        val a = s.add("a", "a.example", SourceKind.FEED).source!!
        val b = s.add("b", "b.example", SourceKind.FEED).source!!
        val changed = s.edit(a.id, "A site", "a.example/home", SourceKind.PAGE).source!!
        assertEquals(Source(a.id, "A site", "https://a.example/home", SourceKind.PAGE), changed)
        assertEquals(listOf(changed, b), s.list)
        assertEquals(listOf(changed, b), sources().list)
    }

    @Test fun editingCannotTakeAnothersAddressButMayKeepItsOwn() {
        val s = sources()
        val a = s.add("a", "a.example", SourceKind.FEED).source!!
        s.add("b", "b.example", SourceKind.FEED)
        assertEquals(Sources.Problem.ALREADY, s.edit(a.id, "a", "b.example", SourceKind.FEED).problem)
        assertNull(s.edit(a.id, "renamed", "a.example", SourceKind.FEED).problem)
        assertEquals("renamed", s.find(a.id)!!.name)
    }

    @Test fun removingAndPuttingBackRestoresThePlace() {
        val s = sources()
        val a = s.add("a", "a.example", SourceKind.FEED).source!!
        val b = s.add("b", "b.example", SourceKind.FEED).source!!
        val c = s.add("c", "c.example", SourceKind.FEED).source!!
        val (gone, at) = s.remove(b.id)!!
        assertEquals(listOf(a, c), s.list)
        s.putBack(gone, at)
        assertEquals(listOf(a, b, c), s.list)
        s.putBack(gone, at)                                // twice is once
        assertEquals(3, s.list.size)
        assertNull(s.remove("nothing"))
    }

    @Test fun movingReordersAndStopsAtTheEnds() {
        val s = sources()
        val a = s.add("a", "a.example", SourceKind.FEED).source!!
        val b = s.add("b", "b.example", SourceKind.FEED).source!!
        val c = s.add("c", "c.example", SourceKind.FEED).source!!
        s.move(c.id, -1)
        assertEquals(listOf(a, c, b), s.list)
        s.move(a.id, -1)
        assertEquals(listOf(a, c, b), s.list)
        s.move(a.id, 1); s.move(a.id, 1); s.move(a.id, 1)
        assertEquals(listOf(c, b, a), s.list)
        assertEquals(listOf(c, b, a), sources().list)
    }

    @Test fun oddNamesSurviveTheStore() {
        val s = sources()
        val a = s.add("Tab\there \\ and\nline", "a.example", SourceKind.PAGE).source!!
        assertEquals(a, sources().list.single())
    }

    @Test fun aDamagedStoreLosesOnlyTheDamagedRows() {
        store.write(Sources.KEY, "s1\tGood\thttps://a.example\tFEED\n\tno id\thttps://b.example\tFEED\ns3\tNo address\ns4\tOdd kind\thttps://d.example\tWHAT")
        assertEquals(listOf(Source("s1", "Good", "https://a.example", SourceKind.FEED), Source("s4", "Odd kind", "https://d.example", SourceKind.FEED)), sources().list)
    }

    @Test fun whereAPageOpensIsKeptPerSourceAndStartsInEutube() {
        val store = FakeStore()
        val made = Sources(store)
        val page = made.add("A site", "example.org", SourceKind.PAGE).source!!
        assertEquals(OpenIn.HERE, page.open)
        made.edit(page.id, page.name, page.address, SourceKind.PAGE, OpenIn.ASK)
        val other = made.add("Other", "example.net", SourceKind.PAGE, OpenIn.BROWSER).source!!
        val read = Sources(store)
        assertEquals(OpenIn.ASK, read.find(page.id)!!.open)
        assertEquals(OpenIn.BROWSER, read.find(other.id)!!.open)
        read.edit(page.id, "Renamed", page.address, SourceKind.PAGE)         // an edit that says nothing about it keeps the choice
        assertEquals(OpenIn.ASK, Sources(store).find(page.id)!!.open)
    }

    @Test fun aSourceSavedBeforeTheChoiceExistedOpensInEutube() {
        val store = FakeStore()
        store.write(Sources.KEY, Rows.encode(listOf(listOf("s1", "Old", "https://example.org/", "PAGE"))))
        assertEquals(OpenIn.HERE, Sources(store).list.single().open)
    }

    @Test fun aRemovedSourceIsPutBackWhereItWasUnderItsOwnId() {
        val made = Sources(FakeStore())
        val a = made.add("A", "a.example", SourceKind.FEED).source!!
        val b = made.add("B", "b.example", SourceKind.FEED).source!!
        val c = made.add("C", "c.example", SourceKind.FEED).source!!
        val (gone, at) = made.remove(b.id)!!
        val d = made.add("D", "d.example", SourceKind.FEED).source!!
        assertTrue(d.id != b.id)
        made.putBack(gone, at)
        assertEquals(listOf(a.id, b.id, c.id, d.id), made.list.map { it.id })
    }
}

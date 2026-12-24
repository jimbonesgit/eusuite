package com.eumeter.eusync.nearby

import com.eumeter.common.LinkFrames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbyShareTest {
    @Test fun aLoneAddressIsALink() {
        assertEquals(NearbyShare.Kind.Link("https://example.org/a?b=1"), NearbyShare.classify("  https://example.org/a?b=1 \n"))
        assertEquals(NearbyShare.Kind.Link("eu://euweather/place/home"), NearbyShare.classify("eu://euweather/place/home"))
    }

    @Test fun aPageSharedAsTitleAndAddressIsStillThePage() {
        assertEquals(NearbyShare.Kind.Link("https://example.org/x"), NearbyShare.classify("A good read https://example.org/x", subject = "A good read"))
    }

    @Test fun everythingElseIsText() {
        assertEquals(NearbyShare.Kind.Text("see https://example.org and more"), NearbyShare.classify("see https://example.org and more"))
        assertEquals(NearbyShare.Kind.Text("ftp://old.example"), NearbyShare.classify("ftp://old.example"))
        assertEquals(NearbyShare.Kind.Text("two\nlines"), NearbyShare.classify("two\nlines"))
        assertEquals(NearbyShare.Kind.Empty, NearbyShare.classify("   "))
        assertEquals(NearbyShare.Kind.Empty, NearbyShare.classify(null))
    }

    @Test fun choicesAreOnlyTheChannelsSwitchedOnHere() {
        val link = NearbyShare.Kind.Link("https://example.org")
        assertEquals(listOf(LinkFrames.OPEN, LinkFrames.CLIP), NearbyShare.choices(link, openOn = true, clipOn = true))
        assertEquals(listOf(LinkFrames.CLIP), NearbyShare.choices(link, openOn = false, clipOn = true))
        assertEquals(emptyList<String>(), NearbyShare.choices(NearbyShare.Kind.Text("x"), openOn = true, clipOn = false))
        assertEquals(emptyList<String>(), NearbyShare.choices(NearbyShare.Kind.Empty, openOn = true, clipOn = true))
    }

    @Test fun aPageThatWouldOpenIsAlwaysAskedAboutAndTextNever() {
        val link = NearbyShare.Kind.Link("https://example.org")
        assertTrue("Open alone: still asked", NearbyShare.asksFirst(NearbyShare.choices(link, openOn = true, clipOn = false)))
        assertTrue(NearbyShare.asksFirst(NearbyShare.choices(link, openOn = true, clipOn = true)))
        assertFalse("a link that can only be copied lands on the clipboard, as text does", NearbyShare.asksFirst(NearbyShare.choices(link, openOn = false, clipOn = true)))
        assertFalse(NearbyShare.asksFirst(NearbyShare.choices(NearbyShare.Kind.Text("x"), openOn = true, clipOn = true)))
    }

    @Test fun whatIsNotAWebAddressIsNeverALink() {
        for (t in listOf("file:///etc/passwd", "javascript:alert(1)", "intent://x#Intent;end", "data:text/html,x", "x-custom://y", "https://bank.example@elsewhere.example/"))
            assertTrue(t, NearbyShare.classify(t) is NearbyShare.Kind.Text)
    }

    @Test fun onlyWhatAnotherAppHandedOverIsRead() {
        val me = "com.eumeter.eusync"
        assertTrue(NearbyShare.readable("content", "media", me))
        assertTrue(NearbyShare.readable("content", "com.eumeter.eufiles.files", me))
        assertTrue(NearbyShare.readable("content", "com.android.providers.media.documents", me))
        assertFalse("a path: eusync would read it with its own rights", NearbyShare.readable("file", null, me))
        assertFalse(NearbyShare.readable("file", "", me))
        assertFalse(NearbyShare.readable("content", me, me))
        assertFalse(NearbyShare.readable("content", "$me.fileprovider", me))
        assertFalse("a family door answers eusync, not the app that named it", NearbyShare.readable("content", "com.eumeter.eusafe.family", me))
        assertFalse(NearbyShare.readable("android.resource", me, me))
        assertFalse(NearbyShare.readable(null, null, me))
    }

    @Test fun everyPairedDeviceIsOfferedComputersFirstInAndroidsOrder() {
        fun d(n: String, c: Boolean) = NearbyShare.Paired("AA:$n", n, c)
        val all = listOf(d("Zed earbuds", false), d("work laptop", true), d("Car", false), d("Attic desktop", true))
        assertEquals(listOf("work laptop", "Attic desktop", "Zed earbuds", "Car"), NearbyShare.computersFirst(all).map { it.name })
        assertEquals("none says it is a computer: all of them, as given", listOf("Zed earbuds", "Car"), NearbyShare.computersFirst(all.filter { !it.computer }).map { it.name })
        assertEquals(emptyList<String>(), NearbyShare.computersFirst(emptyList()).map { it.name })
    }
}

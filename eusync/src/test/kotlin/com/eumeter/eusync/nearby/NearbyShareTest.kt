package com.eumeter.eusync.nearby

import com.eumeter.common.LinkFrames
import org.junit.Assert.assertEquals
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
}

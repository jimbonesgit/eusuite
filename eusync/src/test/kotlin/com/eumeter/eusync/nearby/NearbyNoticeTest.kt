package com.eumeter.eusync.nearby

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The Nearby page's button for the standing notice asks Android for that one category, and its words are true. */
class NearbyNoticeTest {
    @Test fun `the button asks for the standing notice's own category, then for all of eusync's`() {
        val (own, all) = NearbyNotice.pages("com.eumeter.eusync")
        // (Android's own words, written out: these are what the phone's settings listen for)
        assertEquals("android.settings.CHANNEL_NOTIFICATION_SETTINGS", own.action)
        assertEquals(mapOf("android.provider.extra.APP_PACKAGE" to "com.eumeter.eusync", "android.provider.extra.CHANNEL_ID" to "nearby"), own.extras)
        assertEquals("android.settings.APP_NOTIFICATION_SETTINGS", all.action)
        assertEquals(mapOf("android.provider.extra.APP_PACKAGE" to "com.eumeter.eusync"), all.extras)
    }

    @Test fun `only the standing notice is in that category, so switching it off silences nothing else`() {
        val link = File("src/main/kotlin/com/eumeter/eusync/nearby/NearbyLink.kt").readText()
        assertEquals(1, Regex("""NotificationCompat\.Builder\(c, CH_SERVICE\)""").findAll(link).count())
        assertTrue(Regex("""notify\(c, CH_SERVICE""").find(link) == null)
    }

    @Test fun `the words say that the link goes on`() {
        assertTrue("the link keeps working without it" in NearbyNotice.words(off = false))
        assertTrue("The link works as before" in NearbyNotice.words(off = true))
        assertTrue('\u2014' !in NearbyNotice.words(true) + NearbyNotice.words(false) + NearbyNotice.STAYS)
    }
}

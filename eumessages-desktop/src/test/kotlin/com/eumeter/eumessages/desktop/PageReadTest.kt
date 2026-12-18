package com.eumeter.eumessages.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * WhatsApp's page read on the computer (PageRead, Store.mergePage; the reading as eubrowser's layer hands it over, the
 * same shape the phone's waweb.js gives): what the person wrote in WhatsApp itself, ticks, reactions, every picture of
 * several sent together, and no message ever twice.
 */
class PageReadTest {
    @get:Rule val tmp = TemporaryFolder()
    private val utc = ZoneId.of("UTC")
    private fun at(h: Int, m: Int, s: Int = 0) = ZonedDateTime.of(2026, 12, 17, h, m, s, 0, utc).toInstant().toEpochMilli()
    private val jpeg = "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))

    private val reading = """{"opened":true,"unread":0,"msgs":[
        {"id":"false_A1","out":false,"pre":"[10:30, 17/12/2026] Ann: ","text":"lunch?","pictures":0,"data":[],"ticks":"","reacts":[{"e":"👍","n":1}]},
        {"id":"true_A2","out":true,"pre":"[10:31, 17/12/2026] Me: ","text":"sent from my phone","pictures":0,"data":[],"ticks":"read","reacts":[]},
        {"id":"true_A3","out":true,"pre":"[10:32, 17/12/2026] Me: ","text":"on my way","pictures":0,"data":[],"ticks":"delivered","reacts":[]},
        {"id":"false_A4","out":false,"pre":"[10:33, 17/12/2026] Ann: ","text":"","pictures":3,"data":["$jpeg","$jpeg","$jpeg"],"ticks":"","reacts":[]}]}"""

    @Test fun thePagesChatIsLandedOnceWithTicksReactionsAndEveryPicture() {
        val home = tmp.newFolder(); val store = Store(home)
        val id = store.ingest(Sources.WHATSAPP, Parsed("t:Ann", "Ann", false, true, listOf(Incoming("Ann", "lunch?", at(10, 30, 20), false)))).conv
        val mine = store.addOutgoing(id, "on my way", at(10, 32, 5), SendState.SENDING)
        // writing a message reads the conversation; Ann's later word is unread again here, and read in WhatsApp
        store.ingest(Sources.WHATSAPP, Parsed("t:Ann", "Ann", false, true, listOf(Incoming("Ann", "lunch?", at(10, 30, 20), false), Incoming("Ann", "and coffee", at(10, 34, 10), false))))
        assertEquals(1, store.conv(id)!!.unread)
        val page = PageRead(store, Web(store, File(home, "web.sock").toPath()))

        page.land(id, reading, dayFirst = true, zone = utc)
        val msgs = store.messages(id)
        // lunch? once (the notification's row, matched), the person's own from WhatsApp, on my way once, three pictures
        assertEquals(listOf("lunch?", "sent from my phone", "on my way", "[picture]", "[picture]", "[picture]", "and coffee"), msgs.map { it.text })
        assertEquals("👍 1", msgs[0].wreact)
        val fromPhone = msgs[1]
        assertTrue(fromPhone.out); assertTrue(fromPhone.seen > 0)                                // "Read"
        val onMyWay = msgs.single { it.id == mine }
        assertEquals(SendState.SENT, onMyWay.state); assertTrue(onMyWay.got > 0); assertEquals(0L, onMyWay.seen)   // went; "Arrived"
        val pics = msgs.subList(3, 6)
        assertTrue(pics.all { it.media != null && File(store.mediaDir, it.media!!).isFile })
        assertEquals(3, pics.mapNotNull { it.media }.toSet().size)
        // read in WhatsApp: read here too
        assertEquals(0, store.conv(id)!!.unread)

        // read again: nothing twice
        page.land(id, reading, dayFirst = true, zone = utc)
        assertEquals(7, store.messages(id).size)

        // the person's own words come back in a notification: still one message
        store.ingest(Sources.WHATSAPP, Parsed("t:Ann", "Ann", false, true, listOf(Incoming("", "sent from my phone", at(10, 31, 40), true))))
        assertEquals(7, store.messages(id).size)
        // the page shows Ann's message before its notification comes: the page's row is that message, now to the second
        page.land(id, """{"opened":true,"unread":0,"msgs":[{"id":"false_A5","out":false,"pre":"[10:35, 17/12/2026] Ann: ","text":"see you","pictures":0,"data":[],"ticks":"","reacts":[]}]}""", dayFirst = true, zone = utc)
        store.ingest(Sources.WHATSAPP, Parsed("t:Ann", "Ann", false, true, listOf(Incoming("Ann", "see you", at(10, 35, 30), false))))
        val after = store.messages(id)
        assertEquals(8, after.size)
        assertEquals(at(10, 35, 30), after.single { it.text == "see you" }.time)
        // kept across a restart
        assertTrue(Store(home).messages(id).single { it.text == "sent from my phone" }.seen > 0)
    }

    @Test fun aChatStillUnreadInWhatsAppIsOnlyCounted() {
        val home = tmp.newFolder(); val store = Store(home)
        val id = store.ingest(Sources.WHATSAPP, Parsed("t:Ann", "Ann", false, true, listOf(Incoming("Ann", "lunch?", at(10, 30, 20), false)))).conv
        val page = PageRead(store, Web(store, File(home, "web.sock").toPath()))
        page.land(id, """{"opened":false,"unread":2,"msgs":[]}""", dayFirst = true, zone = utc)
        assertEquals(2, page.unreadThere[id]); assertEquals(1, store.conv(id)!!.unread); assertEquals(1, store.messages(id).size)
    }
}

package com.eumeter.eumessages

import com.eumeter.eumessages.web.WaReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** A reading of WhatsApp's page as waweb.js hands it over (the shape eumessages/tests/waweb/page.html proves). */
class WaReadingTest {
    private val jpeg = "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))

    @Test fun aChatsMessagesTicksReactionsAndPicturesAreTaken() {
        val json = """{"opened":true,"unread":0,"msgs":[
            {"id":"false_A1","out":false,"pre":"[10:30, 17/12/2026] Ann: ","text":"lunch?","pictures":0,"data":[],"ticks":"","reacts":[{"e":"👍","n":1}]},
            {"id":"true_A2","out":true,"pre":"[10:31, 17/12/2026] Me: ","text":"sent from my phone","pictures":0,"data":[],"ticks":"read","reacts":[]},
            {"id":"true_A4","out":true,"pre":"[10:33, 17/12/2026] Me: ","text":"","pictures":3,"data":["$jpeg","$jpeg","$jpeg"],"ticks":"sent","reacts":[]}]}"""
        val r = WaReading.parse(json, dayFirst = true, zone = ZoneId.of("UTC"))
        assertNotNull(r); r!!
        assertTrue(r.opened); assertEquals(0, r.unread)
        // the album of three is three messages, one picture each, as the notifications bring them
        assertEquals(listOf("false_A1", "true_A2", "true_A4", "true_A4#1", "true_A4#2"), r.seen.map { it.wid })
        assertEquals("Ann", r.seen[0].sender); assertEquals("", r.seen[1].sender)
        assertEquals(WaPage.READ, r.seen[1].ticks); assertEquals("👍 1", r.seen[0].reacts)
        assertEquals(setOf(2, 3, 4), r.pictures.keys); assertEquals(3, r.pictures[4]!!.size)
    }

    @Test fun aChatStillUnreadInWhatsAppGivesOnlyItsCount() {
        val r = WaReading.parse("""{"opened":false,"unread":2,"msgs":[]}""", true, ZoneId.of("UTC"))!!
        assertFalse(r.opened); assertEquals(2, r.unread); assertTrue(r.seen.isEmpty())
    }
}

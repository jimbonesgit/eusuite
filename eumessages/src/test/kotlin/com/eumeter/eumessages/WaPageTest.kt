package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** What WhatsApp's own page shows of a chat, merged with what eumessages holds, never twice (WaPage). */
class WaPageTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(h: Int, m: Int, s: Int = 0) = ZonedDateTime.of(2026, 12, 17, h, m, s, 0, zone).toInstant().toEpochMilli()

    @Test fun thePagesTimeAndSenderAreRead() {
        assertEquals(at(10, 32) to "Ann", WaPage.pre("[10:32, 17/12/2026] Ann: ", dayFirst = true, zone = zone))
        assertEquals(at(22, 5) to "Bob Stone", WaPage.pre("[10:05 PM, 12/17/2026] Bob Stone: ", dayFirst = false, zone = zone))
        // a date either way round goes by the phone's own order
        assertEquals(ZonedDateTime.of(2026, 3, 4, 9, 0, 0, 0, zone).toInstant().toEpochMilli(), WaPage.pre("[09:00, 04/03/2026] A: ", dayFirst = true, zone = zone)?.first)
        assertEquals(ZonedDateTime.of(2026, 4, 3, 9, 0, 0, 0, zone).toInstant().toEpochMilli(), WaPage.pre("[09:00, 04/03/2026] A: ", dayFirst = false, zone = zone)?.first)
        assertEquals("+49 151 2345678", WaPage.pre("[09:00, 17.12.26] +49 151 2345678: ", dayFirst = true, zone = zone)?.second)
        assertNull(WaPage.pre("nothing here", true, zone))
    }

    @Test fun aMessageFromANotificationIsNotWrittenAgain() {
        val held = listOf(WaPage.Held(1, null, false, "Ann", at(10, 30, 17), "lunch?", false))
        val plan = WaPage.plan(held, listOf(WaPage.Seen("false_A1", false, "Ann", at(10, 30), "lunch?")))
        assertEquals(mapOf(0 to 1L), plan.matched); assertEquals(emptyList<Int>(), plan.fresh)
    }

    @Test fun wordsTheyWroteInWhatsAppItselfAreNew() {
        val held = listOf(WaPage.Held(1, null, false, "Ann", at(10, 30, 17), "lunch?", false))
        val plan = WaPage.plan(held, listOf(
            WaPage.Seen("false_A1", false, "Ann", at(10, 30), "lunch?"),
            WaPage.Seen("true_A2", true, "", at(10, 31), "sent from my phone", ticks = WaPage.READ),
        ))
        assertEquals(listOf(1), plan.fresh)
    }

    @Test fun aSecondReadingMatchesByThePagesOwnId() {
        val held = listOf(WaPage.Held(7, "true_A2", true, "", at(10, 31), "sent from my phone", false))
        assertEquals(mapOf(0 to 7L), WaPage.plan(held, listOf(WaPage.Seen("true_A2", true, "", at(10, 31), "sent from my phone"))).matched)
    }

    @Test fun threePhotosAreMatchedOneToOneInOrder() {
        val t = at(10, 33, 5)
        val held = listOf(
            WaPage.Held(1, null, false, "Ann", t, "📷 Photo", true),
            WaPage.Held(2, null, false, "Ann", t, "📷 Photo", true),
        )
        val seen = (1..3).map { WaPage.Seen("false_P$it", false, "Ann", at(10, 33), "", pictures = 1) }
        val plan = WaPage.plan(held, seen)
        assertEquals(mapOf(0 to 1L, 1 to 2L), plan.matched)
        assertEquals(listOf(2), plan.fresh)
    }

    @Test fun theSameWordsAnHourApartAreTwoMessages() {
        val held = listOf(WaPage.Held(1, null, false, "Ann", at(9, 30), "ok", false))
        assertEquals(listOf(0), WaPage.plan(held, listOf(WaPage.Seen("false_X", false, "Ann", at(10, 30), "ok"))).fresh)
    }

    @Test fun theirWordsAreNeverTheirsAndMineAtOnce() {
        val held = listOf(WaPage.Held(1, null, true, "", at(10, 30, 5), "ok", false))
        assertEquals(listOf(0), WaPage.plan(held, listOf(WaPage.Seen("false_X", false, "Ann", at(10, 30), "ok"))).fresh)
    }

    @Test fun aNotificationAfterThePageLandsOnThePagesRow() {
        val fromPage = listOf(WaPage.Held(9, "false_A5", false, "Ann", at(10, 34), "nice", false))
        assertNotNull(WaPage.twin(fromPage, false, "nice", at(10, 34, 41), picture = false))
        assertNull(WaPage.twin(fromPage, false, "nice", at(10, 40), picture = false))
        assertNull(WaPage.twin(fromPage, true, "nice", at(10, 34, 41), picture = false))
        val pic = listOf(WaPage.Held(3, "false_P1", false, "Ann", at(10, 33), WaPage.PICTURE, true))
        assertNotNull(WaPage.twin(pic, false, "📷 Photo", at(10, 33, 5), picture = true))
    }

    @Test fun messagesWithNoTimeTakeTheirNeighboursMinute() {
        val seen = listOf(
            WaPage.Seen("a", false, "", -1, "", pictures = 1),
            WaPage.Seen("b", false, "", at(10, 0), "x"),
            WaPage.Seen("c", false, "", -1, "", pictures = 1),
        )
        assertEquals(listOf(at(10, 0), at(10, 0), at(10, 0)), WaPage.fillMinutes(seen).map { it.minute })
    }

    @Test fun ticksAndReactionsAreKeptPlainly() {
        assertEquals(WaPage.READ, WaPage.ticks("read")); assertEquals(WaPage.DELIVERED, WaPage.ticks("delivered")); assertEquals(WaPage.UNKNOWN, WaPage.ticks(""))
        val kept = WaPage.reacts(listOf("👍" to 2, "❤️" to 1, "" to 3))
        assertEquals("👍 2 ❤️ 1", kept)
        assertEquals(listOf("👍" to 2, "❤️" to 1), WaPage.chips(kept))
        assertEquals(emptyList<Pair<String, Int>>(), WaPage.chips(null))
    }

    @Test fun groupFacesAreOnePerSenderNewestFirst() {
        val w = GroupFaces.wanted(listOf("Ann", null, "Bob", "ann ", "Cara"), listOf(true, true, true, true, false))
        assertEquals(listOf("ann " to 3, "Bob" to 2), w)
        assertEquals(GroupFaces.key("Ann"), GroupFaces.key(" ann‎"))
        assertEquals(listOf("old"), GroupFaces.overflow(mapOf("old" to 1L, "new" to 5L, "mid" to 3L), max = 2))
    }
}

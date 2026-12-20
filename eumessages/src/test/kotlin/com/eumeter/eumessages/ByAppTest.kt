package com.eumeter.eumessages

import com.eumeter.eumessages.ByApp.Hand
import com.eumeter.eumessages.ByApp.Order
import com.eumeter.eumessages.ByApp.Use
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** By app, Sent, Reactions, communities: the rules both apps share. */
class ByAppTest {
    private val wa = "com.whatsapp"; private val sig = "org.thoughtcrime.securesms"; private val sms = "sms"; private val slack = "com.Slack"; private val old = "com.viber.voip"

    // ── the order ───────────────────────────────────────────────────────────

    @Test fun usedAppsFirstNotLoudOnes() {
        val uses = listOf(
            Use(slack, received = 30, lastTime = 900),                  // loud, never answered, newest
            Use(sms, elsewhere = 3, received = 2, lastTime = 100),
            Use(wa, opened = 1, lastTime = 50),
            Use(old, lastTime = 10),
        )
        assertEquals(Order(listOf(wa, sms, slack), listOf(old)), ByApp.order(uses))
    }

    @Test fun alikeInUseStandByTheirNewestNeverByName() {
        assertEquals(listOf(sig, wa, slack), ByApp.order(listOf(Use(slack, received = 1, lastTime = 1), Use(wa, received = 1, lastTime = 2), Use(sig, received = 1, lastTime = 3))).shown)
    }

    @Test fun aPlaceSetByHandWinsAndPinnedStayOnTop() {
        val uses = listOf(Use(wa, opened = 9), Use(sig, opened = 5), Use(sms, opened = 2), Use(slack, received = 1))
        val shown = ByApp.order(uses).shown
        val dragged = ByApp.moved(shown, Hand(), 3, 0)
        assertEquals(listOf(slack, wa, sig, sms), ByApp.order(uses, dragged).shown)
        // the rest still goes by use
        assertEquals(listOf(slack, sms, wa, sig), ByApp.order(uses.map { if (it.pkg == sms) it.copy(opened = 20) else it }, dragged).shown)
        val pinned = ByApp.pinned(listOf(slack, wa, sig, sms), dragged, sms, true)
        assertEquals(listOf(sms, slack, wa, sig), ByApp.order(uses, pinned).shown)
        // nothing is dragged over the pinned ones
        assertEquals(sms, ByApp.order(uses, ByApp.moved(listOf(sms, slack, wa, sig), pinned, 3, 0)).shown.first())
        assertEquals(pinned, Hand.read(pinned.write()))
    }

    @Test fun anUnusedAppFoldsAwayUnlessPinnedOrPlaced() {
        val uses = listOf(Use(wa, opened = 1), Use(old))
        assertEquals(listOf(old), ByApp.order(uses).others)
        assertEquals(Order(listOf(old, wa), emptyList()), ByApp.order(uses, Hand(pinned = setOf(old))))
        assertEquals(Order(listOf(old, wa), emptyList()), ByApp.order(uses, Hand(placed = mapOf(old to 0))))
    }

    @Test fun nothingMovesWhileItIsLookedAt() {
        val was = Order(listOf(wa, sig), listOf(old))
        assertEquals(Order(listOf(wa, sig, slack), listOf(old)), ByApp.still(was, listOf(slack, sig, old, wa)))
        assertEquals(Order(listOf(sig), emptyList()), ByApp.still(was, listOf(sig)))
    }

    // ── what can be done ────────────────────────────────────────────────────

    @Test fun eachAppSaysWhatCanBeDone() {
        assertEquals("Here", ByApp.reach(own = true, answers = false).label)
        assertEquals("Reply here", ByApp.reach(own = false, answers = true).label)
        assertEquals("Read here", ByApp.reach(own = false, answers = false).label)
        assertEquals("Tom in Choir", ByApp.who("Choir", true, "Tom", false))
        assertEquals("Ana", ByApp.who("Ana", false, "Ana", false))
        assertEquals("You to Ana", ByApp.who("Ana", false, "", true))
    }

    // ── reactions ───────────────────────────────────────────────────────────

    @Test fun aReactionSaysWhatItIsAboutOrTheLineAsItCame() {
        val held = Kinds.fromLine(9, 1, wa, "Ana", "Reacted 👍 to \"See you at six\"", 5, false, "Ana", "👍", 4, "See you at six", true, "", false)
        assertEquals("Ana reacted 👍", held.says); assertEquals("to your message: See you at six", held.of); assertEquals(4L, held.at)
        val lost = Kinds.fromLine(9, 1, wa, "Ana", "Reacted 👍 to \"See you at six\"", 5, false, "Ana", "👍", null, null, false, null, false)
        assertNull(lost.about); assertEquals("Reacted 👍 to \"See you at six\"", lost.of); assertEquals(9L, lost.at)
    }

    @Test fun whatThePageDrewIsNotToldTwice() {
        val page = Kinds.fromPage(4, 1, wa, "Choir", "Friday?", 5, false, "Tom", "👍 2 ❤️ 1", false, told = setOf(4L to "👍"))
        assertEquals(listOf("❤️"), page.map { it.emoji })
        assertEquals("Reacted ❤️", page[0].says); assertEquals("to Tom's message: Friday?", page[0].of)
    }

    @Test fun anEmptyListSaysWhyAndOffersNeverDemands() {
        assertTrue(Kinds.why(Kinds.SENT, true, "WhatsApp")!!.contains("With WhatsApp linked"))
        assertFalse(Kinds.why(Kinds.SENT, true, null)!!.contains("linked"))
        assertNull(Kinds.why(Kinds.REACTIONS, false, null))
    }

    // ── communities ─────────────────────────────────────────────────────────

    @Test fun theLineUnderTheTitleNamesTheCommunity() {
        assertEquals("Elm Street", Communities.fileUnder("Gardening", "Elm Street", emptyList()))
        for (no in listOf("3 new messages", "+44 7700 900123", "ana@example.org", "WhatsApp", "Gardening", "Tom", "")) assertNull(no, Communities.fileUnder("Gardening", no, emptyList(), app = "WhatsApp", speakers = listOf("Tom")))
    }

    @Test fun theSameLineUnderAChatOfTwoIsTheAccount() {
        assertNull(Communities.fileUnder("Choir", "Work phone", emptyList(), aloneLines = listOf("Work phone")))
    }

    @Test fun whicheverFieldHoldsIt() {
        assertEquals("Elm Street", Communities.line("Gardening", "Elm Street", "", ""))
        assertEquals("Elm Street", Communities.line("Gardening", "", "Elm Street", ""))
        assertEquals("", Communities.line("Gardening", "", "5 new messages", ""))
        assertEquals("Elm Street", Communities.line("Gardening", "", "", "Elm Street: Gardening"))
        assertEquals("", Communities.line("Choir", "", "", "Choir: Tom"))
        assertEquals("Elm Street", Communities.lineOf("Gardening", "title: Gardening\nsummary text: Elm Street\ncategory: msg"))
    }

    @Test fun whatWasHeldBeforeIsFiledToo() {
        fun k(id: Long, title: String, line: String = "", group: Boolean = true) = Communities.Kept(id, title, line, group)
        assertEquals(
            mapOf(1L to "Elm Street", 2L to "School", 3L to "School"),
            Communities.fileAll(listOf(k(1, "Gardening", "Elm Street"), k(2, "School: Parents"), k(3, "School: Trips"), k(4, "Choir", "Work phone"), k(5, "Ana", "Work phone", group = false), k(6, "Trip: Paris"))),
        )
    }

    @Test fun aSectionStandsWhereItsNewestGroupStood() {
        val b = Communities.arrange(listOf("a", "g1", "b", "g2")) { if (it.startsWith("g")) "wa" to "Elm Street" else null }
        assertEquals(listOf(Communities.Block.One("a"), Communities.Block.Section("wa", "Elm Street", listOf("g1", "g2")), Communities.Block.One("b")), b)
    }
}

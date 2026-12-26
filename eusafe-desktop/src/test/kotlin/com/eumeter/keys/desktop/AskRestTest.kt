package com.eumeter.keys.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one rest for every door's questions (docs/EUSAFE.md §14.35, finding 9 of the fourth read). */
class AskRestTest {
    private var now = 1_000_000L
    private val rest = AskRest { now }

    @Test fun threeNoesOfOneAskerRestItAndOnlyIt() {
        assertFalse(rest.no("a")); assertFalse(rest.no("a"))
        assertFalse(rest.resting("a")); assertNull(rest.words())
        assertTrue("the third no begins the rest", rest.no("a"))
        assertTrue(rest.resting("a")); assertFalse(rest.resting("b"))
        assertEquals("Questions from other programs rest until T: several were refused or left unanswered.", rest.words { "T" })
        assertEquals(now + AskRest.REST_MS, rest.restingUntil)
        now += AskRest.REST_MS - 1; assertTrue(rest.resting("a"))
        now += 2; assertFalse(rest.resting("a")); assertNull(rest.words()); assertNull(rest.restingUntil)
    }

    @Test fun aYesStartsTheCountAgainAndOldNoesAreForgotten() {
        rest.no("a"); rest.no("a"); rest.yes("a")
        assertFalse(rest.no("a")); assertFalse(rest.no("a")); assertFalse(rest.resting("a"))
        // noes further apart than the window never add up
        val r = AskRest { now }
        r.no("b"); now += AskRest.WINDOW_MS + 1; r.no("b"); now += AskRest.WINDOW_MS + 1
        assertFalse(r.no("b")); assertFalse(r.resting("b"))
    }

    @Test fun sixNoesOfAllAskersTogetherRestEveryDoor() {
        // (a program that gives itself a new name for each question)
        repeat(AskRest.ALL_NOS - 1) { assertFalse(rest.no("asker-$it")) }
        assertFalse(rest.resting("ssh"))
        assertTrue(rest.no("asker-last"))
        assertTrue(rest.resting("ssh")); assertTrue(rest.resting("terminal")); assertTrue(rest.resting("anything")); assertNotNull(rest.words())
        now += AskRest.REST_MS + 1
        assertFalse(rest.resting("ssh"))
    }

    @Test fun unlockBoxesNobodyUsedCountAndAnUnlockForgetsThem() {
        assertTrue(rest.unlockAsked("ssh")); assertTrue(rest.unlockAsked("ssh")); assertTrue(rest.unlockAsked("ssh"))
        assertFalse("no fourth box", rest.unlockAsked("ssh"))
        assertTrue("another asker's box still comes", rest.unlockAsked("browser:1"))
        // the person unlocks: boxes not used are forgotten, and the rest that began for them ends (their own next press must bring one up)
        rest.unlocked(); assertTrue(rest.unlockAsked("ssh")); assertFalse(rest.resting("ssh"))
        val r = AskRest { now }
        assertTrue(r.unlockAsked("ssh")); assertTrue(r.unlockAsked("ssh")); r.unlocked()
        assertTrue(r.unlockAsked("ssh")); assertTrue(r.unlockAsked("ssh")); assertTrue(r.unlockAsked("ssh")); assertFalse(r.unlockAsked("ssh"))
        // an asker whose QUESTIONS rest brings no unlock box either
        val q = AskRest { now }
        repeat(AskRest.NOS) { q.no("terminal") }
        assertFalse(q.unlockAsked("terminal"))
    }

    @Test fun noMoreAskersAreRememberedThanThereAreProgramsToAsk() {
        // (never more than the bound of names kept, whatever is sent; the rest of all still begins)
        repeat(500) { rest.no("n$it"); now += AskRest.WINDOW_MS / 2 }
        assertFalse(rest.resting("n499") && rest.restingUntil == null)
    }
}

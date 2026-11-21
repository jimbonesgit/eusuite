package com.eumeter.common

import com.eumeter.common.LetThrough.Fate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LetThroughTest {
    private val mum = LetThrough.Known("p:mum", "Mum", setOf("+49 170 1234567"), setOf("g:Family"), starred = true)
    private val ana = LetThrough.Known("p:ana", "Ana Lopez", setOf("0151-2223334"), setOf("g:Friends"))
    private val boss = LetThrough.Known("p:boss", "Boss", setOf("+49 30 999888"))
    private val alex1 = LetThrough.Known("p:alex1", "Alex", setOf("01111111111"))
    private val alex2 = LetThrough.Known("p:alex2", "Alex", setOf("02222222222"))
    private val dir = LetThrough.Directory(listOf(mum, ana, boss, alex1, alex2))

    @Test fun peopleAndSetsAdmit() {
        assertTrue(LetThrough.admits(setOf("g:Family"), mum))
        assertFalse(LetThrough.admits(setOf("g:Family"), ana))
        assertTrue(LetThrough.admits(setOf("p:ana"), ana))
        assertTrue(LetThrough.admits(setOf(LetThrough.STARRED), mum))
        assertFalse(LetThrough.admits(setOf(LetThrough.STARRED), boss))
        // a stranger (no contact) is never let through by a list…
        assertFalse(LetThrough.admits(setOf("g:Family", LetThrough.STARRED), null))
        // …but an eumessages "always through" conversation is, when that set is chosen
        assertTrue(LetThrough.admits(setOf(LetThrough.EUMESSAGES), null, alwaysThrough = true))
        assertFalse(LetThrough.admits(setOf("g:Family"), null, alwaysThrough = true))
        // nobody chosen: nobody through
        assertFalse(LetThrough.admits(emptySet(), mum))
    }

    @Test fun onlyFamilyWhenTwoBlocksDisagree() {
        // "Evening" lets Family and Friends through, "Focus" only Family: Ana is held while both run
        val both = listOf(setOf("g:Family", "g:Friends"), setOf("g:Family"))
        assertTrue(LetThrough.admitsAll(both, mum))
        assertFalse(LetThrough.admitsAll(both, ana))
        assertEquals(Fate.HELD, LetThrough.messageFate(both, ana, false))
        assertEquals(Fate.THROUGH, LetThrough.messageFate(both, mum, false))
        assertEquals(Fate.USUAL, LetThrough.messageFate(emptyList(), ana, false))
    }

    @Test fun numbersMatchWhateverTheirWriting() {
        assertSame(mum, dir.byNumber("01701234567"))
        assertSame(mum, dir.byNumber("+491701234567"))
        assertSame(ana, dir.byNumber("+49 151 2223334"))
        assertNull(dir.byNumber("112"))
        assertNull(dir.byNumber(null))
        assertNull(LetThrough.numberKey("*#21"))
    }

    @Test fun aMessageSenderFromLinksThenNames() {
        assertSame(mum, dir.sender(listOf("tel:+491701234567"), emptyList()))
        assertSame(ana, dir.sender(listOf("content://com.android.contacts/contacts/lookup/ana/12"), emptyList()))
        assertSame(ana, dir.sender(listOf("mailto:x@y.z"), listOf(null, "  ana lopez (3 messages)")))
        // a name two people share is nobody's
        assertNull(dir.sender(emptyList(), listOf("Alex")))
        assertNull(dir.sender(emptyList(), listOf("Unknown person")))
    }

    @Test fun callsRingForTheChosenAndForARepeatCaller() {
        val only = listOf(setOf("g:Family"))
        val r = LetThrough.Repeats()
        val t = 1_000_000L
        assertEquals(Fate.THROUGH, LetThrough.callFate(only, dir.byNumber("01701234567"), r.call("01701234567", t)))
        // a stranger's first call is held; the same number again within 15 minutes rings
        assertEquals(Fate.HELD, LetThrough.callFate(only, dir.byNumber("0160 5555555"), r.call("0160 5555555", t)))
        assertEquals(Fate.THROUGH, LetThrough.callFate(only, null, r.call("+49 160 5555555", t + 5 * 60_000L)))
        // after 15 quiet minutes it is a first call again
        assertEquals(Fate.HELD, LetThrough.callFate(only, null, r.call("01605555555", t + 25 * 60_000L)))
        // a hidden number is never a repeat
        assertFalse(r.call(null, t)); assertFalse(r.call(null, t + 1))
        assertEquals(Fate.USUAL, LetThrough.callFate(emptyList(), null, false))
    }

    @Test fun theOfferCrossesTheSeamAsNamesAndKeys() {
        val o = LetThrough.Offer(true, false, true, true,
            sets = listOf(LetThrough.Choosable("g:Family", "Family", 4), LetThrough.Choosable(LetThrough.STARRED, "Starred contacts", 2)),
            people = listOf(LetThrough.Choosable("p:mum", "Mum")))
        val back = LetThrough.Offer.parse(o.toJson())!!
        assertEquals(o, back)
        assertFalse(back.ready)
        assertEquals(listOf("call screening"), back.missing())
        assertFalse(o.toJson().contains("170"))   // no numbers
    }

    @Test fun aChoiceInWords() {
        val names = mapOf("g:Family" to "Family", "p:mum" to "Mum", "p:ana" to "Ana")
        assertEquals("nobody", LetThrough.describe(emptyList(), names))
        assertEquals("Family", LetThrough.describe(listOf("g:Family"), names))
        assertEquals("Family and Mum", LetThrough.describe(listOf("g:Family", "p:mum"), names))
        assertEquals("Family and 2 people", LetThrough.describe(listOf("g:Family", "p:mum", "p:ana"), names))
        assertEquals("Starred contacts", LetThrough.describe(listOf(LetThrough.STARRED), emptyMap()))
        assertEquals(2, dir.count(setOf("g:Family", "p:ana")))
    }

    @Test fun heldMessagesAreReleasedOnceWhenTheirBlockEnds() {
        val h = LetThrough.Held()
        h.add("evening", "com.whatsapp", "Ana", 3)
        h.add("evening", "com.whatsapp", "Ana", 3)          // the same notification updated: held once
        h.add("evening", "org.thoughtcrime.securesms", "Boss", 1)
        h.add("focus", "com.google.android.apps.messaging", "Bank", 2)
        // nothing is released while its block runs
        assertTrue(h.release(setOf("evening", "focus")).isEmpty())
        // "evening" ends: its two, oldest first; "focus" still holds its own
        val out = h.release(setOf("focus"))
        assertEquals(listOf("Boss", "Ana"), out.map { it.title })
        // never twice
        assertTrue(h.release(setOf("focus")).isEmpty())
        // through a restart
        val again = LetThrough.Held().also { it.load(h.toJson()) }
        assertEquals(listOf("Bank"), again.release(emptySet()).map { it.title })
        assertEquals("1 message came during “Evening”", LetThrough.Held.title(1, "Evening"))
        assertEquals("5 messages came while apps were blocked", LetThrough.Held.title(5, ""))
    }
}

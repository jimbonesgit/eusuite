package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Three noes rest the question: the one rule the computer and the phone both ask (PasskeyRest). */
class PasskeyRestTest {
    private var now = 1_000_000L
    private val rest = PasskeyRest { now }

    @Test fun twoNoesDoNotRestAndTheThirdDoesUntilTheOldestIsFiveMinutesOld() {
        rest.saidNo("shop.example.com"); now += 1_000; rest.saidNo("shop.example.com")
        assertFalse(rest.resting("shop.example.com"))
        now += 1_000; rest.saidNo("shop.example.com")
        assertTrue(rest.resting("shop.example.com"))
        now = 1_000_000L + PasskeyRest.REST_MS - 1
        assertTrue("still within five minutes of the first no", rest.resting("shop.example.com"))
        now = 1_000_000L + PasskeyRest.REST_MS + 1
        assertFalse("the oldest no is past: two remain", rest.resting("shop.example.com"))
    }

    @Test fun aSubdomainOfTheSameSiteHasNoFreshCount() {
        rest.saidNo("a.example.com"); rest.saidNo("b.example.com"); rest.saidNo("example.com")
        assertTrue(rest.resting("c.example.com"))
        assertFalse("another site is not rested by it", rest.resting("example.org"))
        assertEquals("example.com", rest.key("login.example.com"))
        assertTrue(rest.words("login.example.com").contains("example.com") && !rest.words("login.example.com").contains("login."))
    }

    @Test fun aClockThatWentBackEndsTheRestInsteadOfKeepingItForGood() {
        repeat(3) { rest.saidNo("example.com") }
        assertTrue(rest.resting("example.com"))
        now = 5L                                    // (the phone restarted: its clock counts from the start again)
        assertFalse(rest.resting("example.com"))
        assertTrue("and nothing of it is kept", rest.sites.isEmpty())
    }

    @Test fun ofMoreSitesThanAreKeptTheOneWhoseLastNoIsOldestGoes() {
        for (i in 0..PasskeyRest.SITES) { now += 10; rest.saidNo("site$i.example") }
        assertEquals(PasskeyRest.SITES, rest.sites.size)
        assertFalse("site0.example" in rest.sites); assertTrue("site1.example" in rest.sites)
    }
}

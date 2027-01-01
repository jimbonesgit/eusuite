// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.typing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EuAddressTest {
    private fun name(s: String, vararg made: Pair<String, String>) = EuAddress.name(s) { w -> made.toMap()[w] }

    @Test fun theNameIsPutBackToWhatWasTyped() {
        assertEquals("jamea.bones", name("Jim.bones", "Jim" to "jamea"))
        assertEquals("zorb_leth-7", name("zorb_lethe-7", "lethe" to "leth"))
        assertEquals("ann", name("Ann"))
        assertEquals("a capital further in is the person's", "McAnn", name("McAnn"))
        assertEquals("o'neil+lists", name("o'neil+lists"))
    }

    @Test fun whatIsNoNameIsLeft() {
        for (s in listOf("", "(", "hello!", "https://x", "a b", "jim@x")) assertNull(s, name(s))
    }

    @Test fun anAddressGoesOnOverItsSigns() {
        assertTrue(EuAddress.goesOn("ann@example", '.'.code)); assertTrue(EuAddress.goesOn("ann@my", '_'.code))
        assertFalse(EuAddress.goesOn("ann@example.com", ','.code)); assertFalse(EuAddress.goesOn("ann@example.com", ' '.code))
        assertFalse("no address yet", EuAddress.goesOn("ann", '.'.code)); assertFalse("a handle", EuAddress.goesOn("@ann", '.'.code))
    }

    @Test fun aWholeAddressIsKnownAndItsSentenceIsNotPartOfIt() {
        assertEquals("ann.b@mail.example.org", EuAddress.whole("ann.b@mail.example.org."))
        assertEquals("rené@exemple.fr", EuAddress.whole("rené@exemple.fr"))
        for (s in listOf("ann@", "ann@example", "ann@example.c", "@ann.com", "ann", "a@b@c.com", "ann@.com", null)) assertNull(s, EuAddress.whole(s))
    }
}

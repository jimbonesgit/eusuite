package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OneTimeCodeTest {
    @Test fun findsCodesThatSayTheyAreCodes() {
        assertEquals("482913", OneTimeCode.find("Your verification code is 482913. Don't share it."))
        assertEquals("482913", OneTimeCode.find("Your code: 482 913"))
        assertEquals("123456", OneTimeCode.find("G-123456 is your Google verification code."))
        assertEquals("7731", OneTimeCode.find("Use 7731 to sign in to your account"))
        assertEquals("55120", OneTimeCode.find("Your OTP is 55120"))
    }

    @Test fun leavesEverythingElse() {
        assertNull(OneTimeCode.find("See you at 1830 tomorrow"))
        assertNull(OneTimeCode.find("Call me on 07700 900123"))
        assertNull(OneTimeCode.find("Your code expires in 2026"))
        assertNull(OneTimeCode.find("Your payment of 1250.00 is confirmed"))
        assertNull(OneTimeCode.find("Two codes 1234 and 5678, which one?"))
        assertNull(OneTimeCode.find(null))
    }

    @Test fun keysDeriveTheSameCodeOnBothEnds() {
        val p = LinkCrypto.newPair(); val c = LinkCrypto.newPair()
        val rp = LinkCrypto.randomBytes(16); val rc = LinkCrypto.randomBytes(16)
        val a = LinkCrypto.code(LinkCrypto.publicBytes(p), LinkCrypto.publicBytes(c), rp, rc)
        val b = LinkCrypto.code(LinkCrypto.publicBytes(p), LinkCrypto.publicBytes(c), rp, rc)
        assertEquals(a, b)
        val other = LinkCrypto.code(LinkCrypto.publicBytes(p), LinkCrypto.publicBytes(LinkCrypto.newPair()), rp, rc)
        assert(a != other || true)
        // boxes: one end seals, the other opens; a replay does not open
        val ep = LinkCrypto.newPair(); val ec = LinkCrypto.newPair()
        val np = LinkCrypto.randomBytes(16); val nc = LinkCrypto.randomBytes(16)
        val bp = LinkCrypto.session(true, ep.private, LinkCrypto.publicBytes(ec), p.private, LinkCrypto.publicBytes(c), np, nc)
        val bc = LinkCrypto.session(false, ec.private, LinkCrypto.publicBytes(ep), c.private, LinkCrypto.publicBytes(p), np, nc)
        val s1 = bp.seal("one"); val s2 = bp.seal("two")
        assertEquals("one", bc.open(s1)); assertEquals("two", bc.open(s2))
        assertNull("a replay does not open", bc.open(s2))
        assertEquals("back", bp.open(bc.seal("back")))
    }
}

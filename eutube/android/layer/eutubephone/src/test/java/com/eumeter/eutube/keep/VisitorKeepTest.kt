package com.eumeter.eutube.keep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Who YouTube takes the device for, not signed in, outlives every start (Jim, 2026-12-27: "make sure eutube
 * updates don't throw out learned recs when not signed in"). The names and values here are made up.
 */
class VisitorKeepTest {
    private val kept = "VISITOR_INFO1_LIVE=madeUpVisitor; VISITOR_PRIVACY_METADATA=madeUpPrivacy; YSC=old"

    @Test fun `an answer that sets nothing leaves what is kept`() {
        assertEquals(kept, VisitorKeep.merge(kept, null))
        assertEquals(kept, VisitorKeep.merge(kept, ""))
    }

    @Test fun `an answer that sets only a session cookie does not drop the visitor`() {
        assertEquals("VISITOR_INFO1_LIVE=madeUpVisitor; VISITOR_PRIVACY_METADATA=madeUpPrivacy; YSC=new", VisitorKeep.merge(kept, "YSC=new"))
    }

    @Test fun `a visitor given anew by the service takes the place of the old one`() {
        assertEquals("VISITOR_INFO1_LIVE=another; VISITOR_PRIVACY_METADATA=madeUpPrivacy; YSC=old", VisitorKeep.merge(kept, "VISITOR_INFO1_LIVE=another"))
    }

    @Test fun `a cookie the service takes back goes, and only that one`() {
        assertEquals("VISITOR_INFO1_LIVE=madeUpVisitor; VISITOR_PRIVACY_METADATA=madeUpPrivacy", VisitorKeep.merge(kept, "YSC="))
    }

    @Test fun `the first start keeps what it is given, and nothing at all is null`() {
        assertEquals("VISITOR_INFO1_LIVE=first; YSC=s", VisitorKeep.merge(null, "VISITOR_INFO1_LIVE=first; YSC=s"))
        assertNull(VisitorKeep.merge(null, null))
        assertNull(VisitorKeep.merge("", "YSC="))
    }

    @Test fun `a value with an equals sign in it is kept whole, and a piece with no name is left out`() {
        assertEquals("A=b=c==", VisitorKeep.merge("A=b=c==; =x; junk", null))
    }
}

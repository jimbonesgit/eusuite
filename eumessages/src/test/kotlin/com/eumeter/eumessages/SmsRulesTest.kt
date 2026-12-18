package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsRulesTest {
    @Test fun oneNumberWrittenThreeWaysIsOneConversation() {
        val k = SmsRules.key("+44 7700 900123")
        assertEquals(k, SmsRules.key("07700 900123"))
        assertEquals(k, SmsRules.key("447700900123"))
        assertNotEquals(k, SmsRules.key("+44 7700 900124"))
    }

    @Test fun aNamedSenderKeysByItsName() {
        assertEquals("sms:dhl", SmsRules.key("DHL"))
        assertEquals(SmsRules.key("Bank"), SmsRules.key(" BANK "))
        assertTrue(SmsRules.key("12345").startsWith("sms:"))
    }

    @Test fun partsJoinPerSenderInOrder() {
        val t = SmsRules.join(listOf(SmsRules.Part("a", "Hello ", 10), SmsRules.Part("b", "x", 12), SmsRules.Part("a", "world", 11)))
        assertEquals(2, t.size)
        assertEquals("Hello world", t.first { it.from == "a" }.body)
        assertEquals(10, t.first { it.from == "a" }.time)
    }

    @Test fun onlyInboxAndSentAreConversation() {
        assertTrue(SmsRules.kept(SmsRules.TYPE_INBOX)); assertTrue(SmsRules.kept(SmsRules.TYPE_SENT))
        assertTrue(!SmsRules.kept(3) && !SmsRules.kept(5))
        assertTrue(SmsRules.isOut(SmsRules.TYPE_SENT) && !SmsRules.isOut(SmsRules.TYPE_INBOX))
    }

    // ── a picture message's announcement (U17) ──────────────────────────────

    /** An announcement as a network writes it: type, transaction id, version, From (0x89), class, size, expiry, location. */
    private fun announcement(from: String?) = byteArrayOf(0x8C.toByte(), 0x82.toByte(), 0x98.toByte()) + "T1a2b".toByteArray() + 0 +
        byteArrayOf(0x8D.toByte(), 0x92.toByte()) +
        (if (from != null) byteArrayOf(0x89.toByte(), (from.length + 2).toByte(), 0x80.toByte()) + from.toByteArray() + 0 else byteArrayOf(0x89.toByte(), 1, 0x81.toByte())) +
        byteArrayOf(0x8A.toByte(), 0x80.toByte(), 0x8E.toByte(), 2, 0x2F, 0x10) + byteArrayOf(0x83.toByte()) + "http://mmsc.example/m/123456789".toByteArray() + 0

    @Test fun aPictureMessageNamesItsSender() {
        assertEquals("+447700900123", SmsRules.mmsFrom(announcement("+447700900123/TYPE=PLMN")))
        assertEquals("07700900123", SmsRules.mmsFrom(announcement("07700900123/TYPE=PLMN")))
    }

    @Test fun anAnnouncementWithoutASenderNamesNobody() {
        assertEquals(null, SmsRules.mmsFrom(announcement(null)))       // the digits in its address are not a sender
        assertEquals(null, SmsRules.mmsFrom(null))
        assertEquals(null, SmsRules.mmsFrom(ByteArray(0)))
        assertEquals(null, SmsRules.mmsFrom("/TYPE=PLMN".toByteArray()))
    }

    @Test fun thePictureLineNamesTheEarlierAppWhenKnown() {
        assertTrue("Messages" in SmsRules.mmsLine("Messages"))
        assertTrue("your earlier SMS app" in SmsRules.mmsLine(null))
        assertTrue(SmsRules.mmsLine(null).startsWith("A picture message arrived that eumessages can't show yet"))
    }

    @Test fun aDeliveryReportSaysDeliveredStillTryingOrGaveUp() {
        // GSM TP-Status
        assertEquals(SmsRules.DELIVERED, SmsRules.report(0x00, "3gpp"))
        assertEquals(SmsRules.DELIVERED, SmsRules.report(0x02, "3gpp"))      // replaced by the network: still delivered
        assertEquals(SmsRules.PENDING, SmsRules.report(0x20, "3gpp"))        // congestion: still trying
        assertEquals(SmsRules.FAILED, SmsRules.report(0x41, "3gpp"))         // incompatible destination
        assertEquals(SmsRules.FAILED, SmsRules.report(0x60, "3gpp"))
        // CDMA: the error class in bits 24-25
        assertEquals(SmsRules.DELIVERED, SmsRules.report(0, "3gpp2"))
        assertEquals(SmsRules.PENDING, SmsRules.report(2 shl 24, "3gpp2"))
        assertEquals(SmsRules.FAILED, SmsRules.report(3 shl 24, "3gpp2"))
    }
}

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
}

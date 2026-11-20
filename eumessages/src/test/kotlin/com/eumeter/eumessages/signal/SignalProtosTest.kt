package com.eumeter.eumessages.signal

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalProtosTest {
    @Test fun aTextWithQuoteAndReactionRoundTrips() {
        val b = SignalProtos.dataMessageBytes("hello ☀", 1234567890123, quote = SignalProtos.Quote(99, "aci-1", "earlier"))
        val d = SignalProtos.dataMessage(b)
        assertEquals("hello ☀", d.body); assertEquals(1234567890123, d.timestamp)
        assertEquals(99, d.quote!!.id); assertEquals("aci-1", d.quote!!.authorAci); assertEquals("earlier", d.quote!!.text)
        val r = SignalProtos.dataMessage(SignalProtos.dataMessageBytes(null, 5, reaction = SignalProtos.Reaction("👍", false, "aci-2", 77)))
        assertEquals("👍", r.reaction!!.emoji); assertEquals(77, r.reaction!!.targetSentTimestamp); assertNull(r.body)
    }

    @Test fun contentCarriesDataReceiptsAndSyncs() {
        val data = SignalProtos.dataMessageBytes("x", 9)
        assertEquals("x", SignalProtos.content(SignalProtos.contentWithData(data)).data!!.body)
        val rc = SignalProtos.content(SignalProtos.contentWithReceipt(SignalProtos.ReceiptType.READ, listOf(1, 2, 3))).receipt!!
        assertEquals(SignalProtos.ReceiptType.READ, rc.type); assertEquals(listOf(1L, 2L, 3L), rc.timestamps)
        val sent = SignalProtos.content(SignalProtos.contentWithSentTranscript("aci-9", 9, data)).sync!!.sent!!
        assertEquals("aci-9", sent.destinationServiceId); assertEquals("x", sent.message!!.body)
        val read = SignalProtos.content(SignalProtos.contentWithReadSync(listOf(SignalProtos.ReadMark("aci-9", 4)))).sync!!.read
        assertEquals("aci-9", read.single().senderAci); assertEquals(4, read.single().timestamp)
    }

    @Test fun paddingIsSignalsAndComesOff() {
        for (n in listOf(0, 1, 158, 159, 160, 500)) {
            val m = ByteArray(n) { (it % 7 + 1).toByte() }
            val p = SignalProtos.pad(m)
            assertEquals(0, (p.size + 1) % 160)
            assertArrayEquals(m, SignalProtos.unpad(p))
        }
    }

    @Test fun unknownFieldsAreSkippedNotErrors() {
        val b = ProtoWriter().str(1, "body").long(999, 5).bytes(500, byteArrayOf(1, 2)).long(7, 42).toBytes()
        val d = SignalProtos.dataMessage(b)
        assertEquals("body", d.body); assertEquals(42, d.timestamp); assertTrue(d.attachments.isEmpty())
    }

    @Test fun anEnvelopeIsRead() {
        val e = SignalProtos.envelope(ProtoWriter().long(1, 6).long(5, 100).bytes(8, byteArrayOf(9)).str(11, "src").long(7, 2).long(10, 101).toBytes())
        assertEquals(SignalProtos.EnvelopeType.UNIDENTIFIED_SENDER, e.type); assertEquals("src", e.sourceServiceId); assertEquals(2, e.sourceDevice)
        assertEquals(101, e.serverTimestamp); assertArrayEquals(byteArrayOf(9), e.content)
    }
}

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

    private val ann = "0a1b2c3d-4e5f-6071-8293-a4b5c6d7e8f9"
    private val annBytes = byteArrayOf(0x0a, 0x1b, 0x2c, 0x3d, 0x4e, 0x5f, 0x60, 0x71, 0x82.toByte(), 0x93.toByte(), 0xa4.toByte(), 0xb5.toByte(), 0xc6.toByte(), 0xd7.toByte(), 0xe8.toByte(), 0xf9.toByte())

    /** Signal's own apps name people in bytes only (2026-12): built here field by field as their definitions number them. */
    @Test fun peopleNamedInBytesAreRead() {
        assertArrayEquals(annBytes, SignalProtos.idBytes(ann))
        assertEquals(ann, SignalProtos.envelope(ProtoWriter().long(1, 3).bytes(19, annBytes).toBytes()).sourceServiceId)
        assertEquals("PNI:$ann", SignalProtos.envelope(ProtoWriter().bytes(19, byteArrayOf(1) + annBytes).toBytes()).sourceServiceId)
        val data = ProtoWriter().str(1, "x").long(7, 9)
        val sent = SignalProtos.content(ProtoWriter().msg(2, ProtoWriter().msg(1, ProtoWriter().long(2, 9).msg(3, data).bytes(12, annBytes))).toBytes()).sync!!.sent!!
        assertEquals(ann, sent.destinationServiceId); assertEquals("x", sent.message!!.body)
        val read = SignalProtos.content(ProtoWriter().msg(2, ProtoWriter().msg(5, ProtoWriter().long(2, 4).bytes(4, annBytes))).toBytes()).sync!!.read
        assertEquals(ann, read.single().senderAci)
        val d = SignalProtos.dataMessage(ProtoWriter().long(7, 9)
            .msg(8, ProtoWriter().long(1, 3).str(3, "earlier").bytes(8, annBytes))
            .msg(16, ProtoWriter().str(1, "👍").long(5, 3).bytes(6, annBytes)).toBytes())
        assertEquals(ann, d.quote!!.authorAci); assertEquals(ann, d.reaction!!.targetAuthorAci)
    }

    @Test fun whatIsSentNamesPeopleInBytesToo() {
        val d = ProtoReader.read(SignalProtos.dataMessageBytes(null, 5, reaction = SignalProtos.Reaction("👍", false, ann, 77)))
        assertArrayEquals(annBytes, ProtoReader.read(d.bytes(16)!!).bytes(6)); assertEquals(4L, d.long(12))
        val t = ProtoReader.read(ProtoReader.read(ProtoReader.read(SignalProtos.contentWithSentTranscript(ann, 9, ByteArray(0))).bytes(2)!!).bytes(1)!!)
        assertArrayEquals(annBytes, t.bytes(12))
    }

    @Test fun editsAndMessagesTakenBack() {
        val data = SignalProtos.dataMessageBytes("new words", 20)
        val e = SignalProtos.content(SignalProtos.contentWithEdit(9, data)).edit!!
        assertEquals(9L, e.first); assertEquals("new words", e.second.body); assertEquals(20, e.second.timestamp)
        val mine = SignalProtos.content(SignalProtos.contentWithSentEdit(ann, 20, 9, data)).sync!!.sent!!
        assertEquals(9L, mine.edit!!.first); assertEquals("new words", mine.edit!!.second.body); assertEquals(ann, mine.destinationServiceId); assertNull(mine.message)
        assertEquals(9L, SignalProtos.dataMessage(SignalProtos.dataMessageBytes(null, 21, unsend = 9)).deleteTargetTimestamp)
    }

    @Test fun anAttachmentsSizeIsItsSizeNotItsWidth() {
        val d = SignalProtos.dataMessage(ProtoWriter().msg(2, ProtoWriter().str(2, "image/jpeg").long(4, 5000).long(9, 800)).toBytes())
        assertEquals(5000, d.attachments.single().size)
    }

    @Test fun whatOnlySignalShowsIsKnownFromWhatIsNothingToRead() {
        fun d(n: Int) = SignalProtos.dataMessage(ProtoWriter().long(7, 5).msg(n, ProtoWriter().long(1, 1)).toBytes()).unshown
        // a contact, one seen once, a payment, a gift, a poll, and whatever comes next
        for (n in listOf(9, 14, 20, 22, 24, 40)) assertTrue("$n", d(n))
        // a group's change, a reaction, a call's state, a vote, a pin
        for (n in listOf(15, 16, 19, 25, 26, 27, 28)) assertTrue("$n", !d(n))
        assertTrue(!SignalProtos.dataMessage(SignalProtos.dataMessageBytes("hello", 5)).unshown)
        // a sticker is said in a word: as something not shown it kept a whole outage's messages standing twice
        SignalProtos.dataMessage(ProtoWriter().long(7, 5).msg(11, ProtoWriter().long(3, 4).str(5, "🙂")).toBytes()).let { assertEquals("[sticker]", it.body); assertTrue(!it.unshown) }
        // a new timer or key comes as an empty message with a flag
        assertTrue(!SignalProtos.dataMessage(ProtoWriter().long(4, 2).long(5, 60).long(7, 5).toBytes()).unshown)
    }

    @Test fun oneEmojiIsAReactionAndWordsAreNot() {
        for (ok in listOf("👍", "❤️", " 🙏 ", "👩‍🚀", "🇨🇭")) assertEquals(ok.trim(), SignalWords.emoji(ok))
        for (no in listOf("", "ok", "a👍", "5")) assertNull(SignalWords.emoji(no))
    }

    @Test fun aPictureOpensOnlyWithItsKeyAndUnharmed() {
        val key = ByteArray(64) { (it * 3).toByte() }; val iv = ByteArray(16) { 7 }
        val file = ByteArray(1000) { (it % 251).toByte() }
        val c = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding").apply { init(1, javax.crypto.spec.SecretKeySpec(key, 0, 32, "AES"), javax.crypto.spec.IvParameterSpec(iv)) }
        val body = iv + c.doFinal(file + ByteArray(200))      // padded, as Signal hides a file's size
        val sealed = body + javax.crypto.Mac.getInstance("HmacSHA256").apply { init(javax.crypto.spec.SecretKeySpec(key, 32, 32, "HmacSHA256")) }.doFinal(body)
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(sealed)
        assertArrayEquals(file, SignalPictures.open(sealed, key, digest, 1000))
        val harmed = sealed.copyOf().also { it[40] = (it[40] + 1).toByte() }
        assertTrue(runCatching { SignalPictures.open(harmed, key, digest, 1000) }.isFailure)
        assertTrue(runCatching { SignalPictures.open(harmed, key, java.security.MessageDigest.getInstance("SHA-256").digest(harmed), 1000) }.isFailure)
    }
}

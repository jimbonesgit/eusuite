package com.eumeter.keys.core

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * THE HAND-OVER (docs/EUSAFE.md §14.24): both ends, then a hostile middle that reads and rewrites every message:
 * its own keys on both sides, replayed and changed messages, a second device racing, late and stale asks.
 */
class HandoverTest {
    private val secret = ByteArray(32) { (it * 7 + 1).toByte() }
    private val now = 1_800_000_000_000L
    private fun p(text: String?) = Handover.parse(text)

    @Test fun theWayInCrossesOnlyAfterTheRightFigures() {
        val new = Handover.begin(now)
        val have = Handover.answer(p(new.ask), now + 5_000)!!
        assertFalse("nothing to type before the new device has shown its key", have.revealArrived(p(new.ask)))
        assertNull(have.seal("000000", secret))
        val figures = new.keyArrived(p(have.key))!!
        assertTrue(figures.length == 6 && figures.all { it.isDigit() })
        assertEquals(figures, new.keyArrived(p(have.key)))
        assertNull("no secret before the figures were typed", new.sealedArrived(p(have.key)))
        assertTrue(have.revealArrived(p(new.reveal)))
        val sealed = have.seal(figures, secret)!!
        assertArrayEquals(secret, new.sealedArrived(p(sealed)))
        // nothing readable in what travelled
        val all = new.ask + have.key + new.reveal + sealed
        assertFalse(java.util.Base64.getEncoder().encodeToString(secret) in all)
        // typed with a space, as shown
        assertEquals(figures, Handover.typed(Handover.shown(figures)))
        assertNull(Handover.typed("12345")); assertNull(Handover.typed("1234567")); assertNull(Handover.typed("12a456")); assertNull(Handover.typed(""))
    }

    @Test fun oneTryAndAWrongFigureEndsIt() {
        val new = Handover.begin(now); val have = Handover.answer(p(new.ask), now)!!
        val figures = new.keyArrived(p(have.key))!!; assertTrue(have.revealArrived(p(new.reveal)))
        val wrong = "%06d".format((figures.toInt() + 1) % 1_000_000)
        assertNull(have.seal(wrong, secret)); assertTrue(have.tryUsed)
        assertNull("the right figures after a wrong try give nothing either", have.seal(figures, secret))
    }

    /** Somebody who holds the storage puts keys of their own between the two. */
    @Test fun aMiddleWithItsOwnKeysMakesDifferentFiguresAndGetsNothing() {
        var equal = 0
        repeat(200) {
            val new = Handover.begin(now)
            // towards the real device that has the vault, the middle is a new device with a key of its own
            val middleNew = Handover.begin(now)
            val have = Handover.answer(p(middleNew.ask), now)!!
            middleNew.keyArrived(p(have.key)); assertTrue(have.revealArrived(p(middleNew.reveal)))
            // towards the real new device, the middle is a device that has the vault
            val middleHave = Handover.answer(p(new.ask), now)!!
            val shown = new.keyArrived(p(middleHave.key))!!
            // the person types what the new device shows into the device that has the vault
            val sealed = have.seal(shown, secret)
            if (sealed != null) equal++
            // and whatever the middle makes of it, the new device opens only what the key behind ITS figures sealed
            assertNull(new.sealedArrived(p(sealed ?: middleHave.seal(shown, ByteArray(32)) ?: have.key))?.takeIf { it.contentEquals(secret) })
        }
        assertTrue("one in a million each time: $equal of 200", equal == 0)
    }

    @Test fun changedReplayedAndSwappedMessagesAreNotTaken() {
        val new = Handover.begin(now); val have = Handover.answer(p(new.ask), now)!!
        val figures = new.keyArrived(p(have.key))!!
        // a reveal that is not what was committed to (another key slipped in after the commitment)
        val other = Handover.begin(now)
        val forged = JSONObject(other.reveal).put("id", new.id).toString()
        assertFalse(have.revealArrived(p(forged))); assertTrue(have.revealIsFalse(p(forged)))
        assertFalse("the true one is no false one", have.revealIsFalse(p(new.reveal)))
        assertTrue(have.revealArrived(p(new.reveal)))
        val sealed = have.seal(figures, secret)!!
        // a second, different key for the same hand-over is nobody's the new device knows
        val second = Handover.answer(p(new.ask), now)!!
        assertNull(new.keyArrived(p(second.key)))
        // the sealed message changed in any part, or from another key, or for another hand-over
        for (field in listOf("iv", "box")) {
            val o = JSONObject(sealed); val b = java.util.Base64.getDecoder().decode(o.getString(field)); b[0] = (b[0] + 1).toByte()
            assertNull(field, new.sealedArrived(p(o.put(field, java.util.Base64.getEncoder().encodeToString(b)).toString())))
        }
        assertNull(new.sealedArrived(p(JSONObject(sealed).put("pub", JSONObject(second.key).getString("pub")).toString())))
        assertNull(new.sealedArrived(p(JSONObject(sealed).put("id", other.id).toString())))
        // replayed to another new device, later: its key is not the one it was sealed to
        val later = Handover.begin(now + 60_000)
        later.keyArrived(p(JSONObject(have.key).put("id", later.id).toString()))
        assertNull(later.sealedArrived(p(JSONObject(sealed).put("id", later.id).toString())))
        assertArrayEquals("and the true one still opens", secret, new.sealedArrived(p(sealed)))
        // a public key chosen to make the shared secret known to everybody (all zero) is refused, not sealed to
        val low = Handover.begin(now)
        val h2 = Handover.answer(p(low.ask), now)!!
        assertNull(low.keyArrived(p(JSONObject(h2.key).put("pub", java.util.Base64.getEncoder().encodeToString(ByteArray(32))).toString()))?.let { low.sealedArrived(p(h2.seal(it, secret) ?: h2.key)) })
    }

    @Test fun staleHugeAndForeignFilesAreNotMessages() {
        val new = Handover.begin(now)
        assertNull("an ask left behind is not answered", Handover.answer(p(new.ask), now + Handover.STALE_MS + 1))
        assertNull("nor one from a clock far ahead", Handover.answer(p(new.ask), now - Handover.STALE_MS - 1))
        assertNotNull(Handover.answer(p(new.ask), now + Handover.STALE_MS - 1))
        assertNull(p(null)); assertNull(p("")); assertNull(p("{}")); assertNull(p("[1]")); assertNull(p("not json"))
        assertNull(p("{\"v\":1,\"t\":\"ask\",\"id\":\"" + "g".repeat(32) + "\"}"))
        assertNull(p("{\"v\":2,\"t\":\"ask\",\"id\":\"" + "a".repeat(32) + "\"}"))
        assertNull("a file that says it is one of ours and is enormous", p(new.ask + " ".repeat(Handover.MAX_FILE)))
        assertNull(Handover.answer(p(JSONObject(new.ask).put("commit", "AAAA").toString()), now))
        assertNull(Handover.answer(p(new.reveal), now))
        // an ending is for its own hand-over only
        assertEquals("wrong", new.ended(p(Handover.end(new.id, "wrong"))))
        assertNull(new.ended(p(Handover.end("b".repeat(32), "wrong"))))
        // two hand-overs never share figures by construction
        val a = Handover.begin(now); val b = Handover.begin(now)
        assertNotEquals(a.id, b.id)
    }
}

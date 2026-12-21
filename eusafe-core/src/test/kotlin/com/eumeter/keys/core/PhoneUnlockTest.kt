package com.eumeter.keys.core

import org.json.JSONObject
import java.security.KeyPair
import java.security.KeyPairGenerator
import javax.crypto.Cipher
import org.junit.Test

// kotlin.test's shapes, on JUnit 4 (what this module tests with)
private fun <T : Any> assertNotNull(v: T?, why: String = "null"): T = v ?: throw AssertionError(why)
private fun assertNull(v: Any?, why: String = "not null") { if (v != null) throw AssertionError(why) }
private fun assertTrue(v: Boolean, why: String = "false") { if (!v) throw AssertionError(why) }
private fun assertEquals(want: Any?, got: Any?, why: String = "") { if (want != got && !(want is Number && got is Number && want.toLong() == got.toLong())) throw AssertionError("$why: wanted $want, got $got") }

/**
 * The phone's fingerprint opening the computer's eusafe (docs/DEVICE_LINK.md §9), end to end on the JVM: a plain RSA
 * key stands in for the phone's keystore key (the same OAEP as the keystore does), messages pass as JSON as eusync
 * would carry them. What a carrier could do (tamper, replay, swap, delay) is tried on every message.
 */
class PhoneUnlockTest {
    private val now = 1_800_000_000_000L
    private val entropy = ByteArray(32) { (it * 7 + 3).toByte() }
    private val keys = VaultKeys.of(entropy)
    private val other = VaultKeys.of(ByteArray(32) { (it * 11 + 5).toByte() })
    private val rsa: KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(3072) }.generateKeyPair()

    /** What the phone's keystore does after the fingerprint. */
    private fun keystoreOpen(ct: ByteArray): ByteArray =
        Cipher.getInstance(PhoneUnlock.OAEP_TRANSFORM).run { init(Cipher.DECRYPT_MODE, rsa.private, PhoneUnlock.OAEP); doFinal(ct) }

    private class Pair2(val computer: PhoneUnlock.ComputerSide, val phone: PhoneUnlock.PhoneSide)

    /** Enrolled, with generation 1 delivered. */
    private fun enrolled(): Pair2 {
        val e = PhoneUnlock.enrolAsk(keys.share, "comp-1", keys.keyId, "Desk", "peer-a", now)
        val seen = assertNotNull(PhoneUnlock.checkEnrolAsk(JSONObject(e.message.toString()), keys.share.ePub, keys.keyId, now + 1000))
        val reply = PhoneUnlock.enrolKey(seen, keys.share, rsa.public.encoded, "phone-1")
        var c = assertNotNull(PhoneUnlock.enrolKeyArrived(e, JSONObject(reply.toString()), keys.share.ePub, now + 2000))
        var p = PhoneUnlock.phoneSide(seen, "alias-1", now)
        val (c1, w) = PhoneUnlock.newGeneration(c, entropy)
        c = c1
        p = assertNotNull(PhoneUnlock.wArrived(p, JSONObject(w.toString())))
        return Pair2(c, p)
    }

    /** One whole unlock; returns the computer's result and the phone's answer. */
    private fun unlock(c: PhoneUnlock.ComputerSide, p: PhoneUnlock.PhoneSide, at: Long = now + 10_000): Pair<PhoneUnlock.Opened, JSONObject?> {
        val a = PhoneUnlock.ask(c, at)
        val seen = PhoneUnlock.checkAsk(p, JSONObject(a.message.toString()), at + 500) ?: return PhoneUnlock.Opened.Nothing to null
        assertTrue(seen.number in PhoneUnlock.choices(seen))
        val ct = PhoneUnlock.sealedW(p, seen) ?: return PhoneUnlock.Opened.Nothing to null
        val ans = PhoneUnlock.answer(p, seen, keystoreOpen(ct)) ?: return PhoneUnlock.Opened.Nothing to null
        return PhoneUnlock.answerArrived(c, a, JSONObject(ans.toString()), at + 1000) to ans
    }

    @Test fun enrolThenUnlockGivesTheRoot() {
        val x = enrolled()
        val (o, _) = unlock(x.computer, x.phone)
        val r = o as PhoneUnlock.Opened.Root
        assertTrue(r.root.contentEquals(entropy))
        assertEquals(1L, r.usedG)
        assertEquals(1L, r.pairing.highest)
    }

    @Test fun pairingsSurviveTheirJson() {
        val x = enrolled()
        val c = assertNotNull(PhoneUnlock.ComputerSide.parse(JSONObject(x.computer.toJson().toString())))
        val p = assertNotNull(PhoneUnlock.PhoneSide.parse(JSONObject(x.phone.toJson().toString())))
        assertTrue(unlock(c, p).first is PhoneUnlock.Opened.Root)
    }

    @Test fun rotationIsRetiredByUseAndAMissedWDoesNotLockOut() {
        var x = enrolled()
        val r1 = unlock(x.computer, x.phone).first as PhoneUnlock.Opened.Root
        // a new W after the unlock, which never reaches the phone
        val (c2, lostW) = PhoneUnlock.newGeneration(r1.pairing, entropy)
        assertEquals(setOf(1L, 2L), c2.wraps.keys)
        // the phone still answers with generation 1, which the computer kept
        val r2 = unlock(c2, x.phone).first as PhoneUnlock.Opened.Root
        assertEquals(1, r2.usedG)
        // now it arrives; the next unlock uses 2 and retires 1
        val (c3, w3) = PhoneUnlock.newGeneration(r2.pairing, entropy)
        val p3 = assertNotNull(PhoneUnlock.wArrived(x.phone, JSONObject(w3.toString())))
        val r3 = unlock(c3, p3).first as PhoneUnlock.Opened.Root
        assertEquals(c3.newest, r3.usedG)
        assertTrue(r3.pairing.wraps.keys.all { it >= r3.usedG })
        // an old W (lost one included) can never open again
        val pOld = assertNotNull(PhoneUnlock.wArrived(x.phone.copy(ws = emptyMap()), JSONObject(lostW.toString())))
        val a = PhoneUnlock.ask(r3.pairing.copy(wraps = r3.pairing.wraps + (2L to c2.wraps.getValue(2L))), now + 20_000)
        val seen = PhoneUnlock.checkAsk(pOld, JSONObject(a.message.toString()), now + 20_100)
        // the ask names the newest generation, which the old phone copy doesn't hold
        assertTrue(seen == null || PhoneUnlock.sealedW(pOld, seen) == null)
    }

    @Test fun anAnswerIsTakenOnceAndNeverForAnotherAsk() {
        val x = enrolled()
        val a1 = PhoneUnlock.ask(x.computer, now + 10_000)
        val s1 = assertNotNull(PhoneUnlock.checkAsk(x.phone, JSONObject(a1.message.toString()), now + 10_100))
        val ans1 = assertNotNull(PhoneUnlock.answer(x.phone, s1, keystoreOpen(PhoneUnlock.sealedW(x.phone, s1)!!)))
        assertTrue(PhoneUnlock.answerArrived(x.computer, a1, JSONObject(ans1.toString()), now + 10_200) is PhoneUnlock.Opened.Root)
        // replayed against the same ask (its one-time key is gone) and against a new ask
        assertEquals(PhoneUnlock.Opened.Nothing, PhoneUnlock.answerArrived(x.computer, a1, JSONObject(ans1.toString()), now + 10_300))
        val a2 = PhoneUnlock.ask(x.computer, now + 11_000)
        assertEquals(PhoneUnlock.Opened.Nothing, PhoneUnlock.answerArrived(x.computer, a2, JSONObject(ans1.toString()).put("ask", a2.id), now + 11_100))
    }

    @Test fun anythingChangedOnTheWayIsRefused() {
        val x = enrolled()
        val a = PhoneUnlock.ask(x.computer, now + 10_000)
        // the ask: every field
        for (k in listOf("nonce", "eph", "gs", "number", "until", "ask", "sig")) {
            val m = JSONObject(a.message.toString())
            when (k) {
                "gs" -> m.put("gs", org.json.JSONArray(listOf(1L, 2L)))
                "number" -> m.put("number", if (m.getInt("number") == 42) 43 else 42)
                "until" -> m.put("until", m.getLong("until") + 1)
                "ask" -> m.put("ask", "0".repeat(32))
                else -> { val b = PhoneUnlock.unb64(m.getString(k))!!; b[0] = (b[0].toInt() xor 1).toByte(); m.put(k, PhoneUnlock.b64(b)) }
            }
            assertNull(PhoneUnlock.checkAsk(x.phone, m, now + 10_100), "ask with $k changed")
        }
        // the answer: ciphertext, its one-time key, its generation
        val seen = assertNotNull(PhoneUnlock.checkAsk(x.phone, JSONObject(a.message.toString()), now + 10_100))
        val good = assertNotNull(PhoneUnlock.answer(x.phone, seen, keystoreOpen(PhoneUnlock.sealedW(x.phone, seen)!!)))
        for (k in listOf("ct", "eph", "g")) {
            val a2 = PhoneUnlock.ask(x.computer, now + 10_000)
            val s2 = assertNotNull(PhoneUnlock.checkAsk(x.phone, JSONObject(a2.message.toString()), now + 10_100))
            val m = assertNotNull(PhoneUnlock.answer(x.phone, s2, keystoreOpen(PhoneUnlock.sealedW(x.phone, s2)!!)))
            when (k) {
                "g" -> m.put("g", 0)
                else -> { val b = PhoneUnlock.unb64(m.getString(k))!!; b[b.size - 1] = (b[b.size - 1].toInt() xor 1).toByte(); m.put(k, PhoneUnlock.b64(b)) }
            }
            assertEquals(PhoneUnlock.Opened.Nothing, PhoneUnlock.answerArrived(x.computer, a2, m, now + 10_200), "answer with $k changed")
        }
        assertTrue(good.has("ct"))
    }

    @Test fun aStaleAskIsNeitherShownNorAnswered() {
        val x = enrolled()
        val a = PhoneUnlock.ask(x.computer, now)
        assertNull(PhoneUnlock.checkAsk(x.phone, JSONObject(a.message.toString()), now + PhoneUnlock.ASK_MS + 1))
        val seen = assertNotNull(PhoneUnlock.checkAsk(x.phone, JSONObject(a.message.toString()), now + 1000))
        val ans = assertNotNull(PhoneUnlock.answer(x.phone, seen, keystoreOpen(PhoneUnlock.sealedW(x.phone, seen)!!)))
        assertEquals(PhoneUnlock.Opened.Nothing, PhoneUnlock.answerArrived(x.computer, a, ans, now + PhoneUnlock.ASK_MS + 1))
    }

    @Test fun anAskNotSignedByThisComputerIsNeverShown() {
        val x = enrolled()
        // someone with the vault's share key but not the pairing's Kc (another enrolment, or a stolen share key)
        val forged = x.computer.copy(kcSeed = PhoneUnlock.random(32))
        val a = PhoneUnlock.ask(forged, now + 10_000)
        assertNull(PhoneUnlock.checkAsk(x.phone, JSONObject(a.message.toString()), now + 10_100))
        // nor is a W signed by another key kept
        val (_, w) = PhoneUnlock.newGeneration(forged, entropy)
        assertNull(PhoneUnlock.wArrived(x.phone, w))
        // a pairing turned off answers nothing
        assertNull(PhoneUnlock.checkAsk(x.phone.copy(off = true), JSONObject(PhoneUnlock.ask(x.computer, now + 10_000).message.toString()), now + 10_100))
    }

    @Test fun enrolmentHoldsOnlyForThisVaultInTimeAndBound() {
        val e = PhoneUnlock.enrolAsk(keys.share, "comp-1", keys.keyId, "Desk", "peer-a", now)
        // another vault's phone, another key id, too late, name changed
        assertNull(PhoneUnlock.checkEnrolAsk(JSONObject(e.message.toString()), other.share.ePub, keys.keyId, now + 1000))
        assertNull(PhoneUnlock.checkEnrolAsk(JSONObject(e.message.toString()), keys.share.ePub, other.keyId, now + 1000))
        assertNull(PhoneUnlock.checkEnrolAsk(JSONObject(e.message.toString()), keys.share.ePub, keys.keyId, now + PhoneUnlock.ENROL_MS + 1))
        assertNull(PhoneUnlock.checkEnrolAsk(JSONObject(e.message.toString()).put("name", "Evil"), keys.share.ePub, keys.keyId, now + 1000))
        val seen = assertNotNull(PhoneUnlock.checkEnrolAsk(JSONObject(e.message.toString()), keys.share.ePub, keys.keyId, now + 1000))
        // the phone's answer: signed by another vault, its key swapped, or a computer's label used for it
        val byOther = PhoneUnlock.enrolKey(seen, other.share, rsa.public.encoded, "phone-1")
        assertNull(PhoneUnlock.enrolKeyArrived(e, byOther, keys.share.ePub, now + 2000))
        val swapped = PhoneUnlock.enrolKey(seen, keys.share, rsa.public.encoded, "phone-1")
            .put("spki", PhoneUnlock.b64(KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().public.encoded))
        assertNull(PhoneUnlock.enrolKeyArrived(e, swapped, keys.share.ePub, now + 2000))
        // the computer's own enrolment message reflected back as the phone's
        val reflected = JSONObject().put("t", "enrol-key").put("id", e.id).put("spki", PhoneUnlock.b64(rsa.public.encoded)).put("phone", "phone-1")
            .put("sig", e.message.getString("sig"))
        assertNull(PhoneUnlock.enrolKeyArrived(e, reflected, keys.share.ePub, now + 2000))
        // too late, and a key forgotten before
        val good = PhoneUnlock.enrolKey(seen, keys.share, rsa.public.encoded, "phone-1")
        assertNull(PhoneUnlock.enrolKeyArrived(e, good, keys.share.ePub, now + PhoneUnlock.ENROL_MS + 1))
        val fp = PhoneUnlock.hex(java.security.MessageDigest.getInstance("SHA-256").digest(rsa.public.encoded))
        assertNull(PhoneUnlock.enrolKeyArrived(e, good, keys.share.ePub, now + 2000, refused = listOf(fp)))
        assertNotNull(PhoneUnlock.enrolKeyArrived(e, good, keys.share.ePub, now + 2000))
    }

    @Test fun aWrongVaultsRootIsNeverAccepted() {
        val x = enrolled()
        // a computer wrap made from other words (as if its record were swapped) opens to a root whose key id differs
        val (bad, w) = PhoneUnlock.newGeneration(x.computer, ByteArray(32) { 9 })
        val p = assertNotNull(PhoneUnlock.wArrived(x.phone, JSONObject(w.toString())))
        val a = PhoneUnlock.ask(bad, now + 10_000)
        val seen = assertNotNull(PhoneUnlock.checkAsk(p, JSONObject(a.message.toString()), now + 10_100))
        val ans = assertNotNull(PhoneUnlock.answer(p, seen, keystoreOpen(PhoneUnlock.sealedW(p, seen)!!)))
        assertEquals(PhoneUnlock.Opened.Nothing, PhoneUnlock.answerArrived(bad, a, ans, now + 10_200))
    }

    @Test fun theKeystoresPlainMustBeForThisAsk() {
        val x = enrolled()
        val a = PhoneUnlock.ask(x.computer, now + 10_000)
        val seen = assertNotNull(PhoneUnlock.checkAsk(x.phone, JSONObject(a.message.toString()), now + 10_100))
        val plain = keystoreOpen(PhoneUnlock.sealedW(x.phone, seen)!!)
        // a W of another pairing (id differs) is refused
        assertNull(PhoneUnlock.answer(x.phone.copy(id = "f".repeat(32)), seen, plain.copyOf()))
        // the plain is wiped once used
        val kept = plain.copyOf()
        assertNotNull(PhoneUnlock.answer(x.phone, seen, plain))
        assertTrue(plain.all { it == 0.toByte() } && !kept.all { it == 0.toByte() })
    }

    @Test fun aRefusalOpensNothing() {
        val x = enrolled()
        val a = PhoneUnlock.ask(x.computer, now + 10_000)
        val o = PhoneUnlock.answerArrived(x.computer, a, PhoneUnlock.no(x.phone, a.id, "not me"), now + 10_100)
        assertEquals(PhoneUnlock.Opened.Refused("not me"), o)
    }
}

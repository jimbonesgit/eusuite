package com.eumeter.keys.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.SecureRandom

/**
 * THE TYPED SECRET'S STRETCHING (docs/EUSAFE.md §14.5, docs/EUSAFE_FORMAT.md §8 and §9). Argon2id is not the
 * platform's own (it is Bouncy Castle's), so it is held here to RFC 9106's own test vector and to the answers
 * of another implementation (OpenSSL's, in fixtures/typed/typed.json, written by make_typed_fixtures.py from
 * the format page alone). And what was written before Argon2id still opens, for ever.
 *
 * Refusing what a file says of its stretching is DamagedInputTest's and FuzzTest's; the wrap made again at
 * the next unlock, killed at every step, is the desktop's DoorTest.
 */
class Argon2Test {
    private fun hex(s: String) = s.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private val fixture = JSONObject(File("src/test/resources/fixtures/typed/typed.json").readText())
    private fun list(name: String) = fixture.getJSONArray(name).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }

    /** RFC 9106 §5.3: Argon2id, version 0x13, 32 KiB, 3 passes, 4 lanes, with a secret key and associated data. */
    @Test fun theLibraryGivesTheRfcsOwnAnswer() {
        val params = org.bouncycastle.crypto.params.Argon2Parameters.Builder(org.bouncycastle.crypto.params.Argon2Parameters.ARGON2_id)
            .withVersion(org.bouncycastle.crypto.params.Argon2Parameters.ARGON2_VERSION_13)
            .withMemoryAsKB(32).withIterations(3).withParallelism(4)
            .withSalt(ByteArray(16) { 2 }).withSecret(ByteArray(8) { 3 }).withAdditional(ByteArray(12) { 4 }).build()
        val out = ByteArray(32)
        org.bouncycastle.crypto.generators.Argon2BytesGenerator().apply { init(params) }.generateBytes(ByteArray(32) { 1 }, out)
        assertEquals("0d640df58d78766c08c037a34a8b53c9d01ef0452d75b65eb52520e96b01e659", out.toHex())
    }

    /** The same function as eusafe calls it (no secret key, no associated data), against OpenSSL's answers. */
    @Test fun eusafesArgon2idGivesWhatAnotherImplementationGives() {
        val keys = list("keys")
        assertTrue("the fixture's keys are there", keys.size >= 5)
        for (k in keys) {
            val cost = PassphraseWrap.Cost(k.getInt("m"), k.getInt("t"), k.getInt("p"))
            assertTrue("a cost eusafe reads: $cost", cost.readable())
            assertEquals("${k.getString("secret")} at $cost", k.getString("key"), PassphraseWrap.argon2id(k.getString("secret").toCharArray(), hex(k.getString("salt")), cost).toHex())
        }
        assertTrue("one of them is at the cost eusafe writes", keys.any { PassphraseWrap.Cost(it.getInt("m"), it.getInt("t"), it.getInt("p")) == PassphraseWrap.Cost.WRITTEN })
        assertTrue("one of them is not ASCII", keys.any { s -> s.getString("secret").any { it.code > 127 } })
    }

    @Test fun wrapsWrittenBeforeAndSinceByAnotherImplementationOpen() {
        val wraps = list("wraps")
        assertEquals(4, wraps.size)
        var old = 0
        for (w in wraps) {
            val name = w.getString("name"); val wrap = w.getJSONObject("wrap"); val secret = w.getString("secret"); val dev = w.getString("deviceId")
            assertEquals(name, w.getString("entropy"), PassphraseWrap.unwrap(wrap, secret.toCharArray(), dev)?.toHex())
            assertNull("$name: a wrong secret", PassphraseWrap.unwrap(wrap, (secret + "x").toCharArray(), dev))
            assertNull("$name: another device's id", PassphraseWrap.unwrap(wrap, secret.toCharArray(), "7766554433221100"))
            // it goes through this device's record whole
            val rec = DeviceRecord.parse(DeviceRecord(dev, "912125bcc4f3aaba", quick = wrap, pin = wrap).toJson())!!
            assertEquals(name, w.getString("entropy"), PassphraseWrap.unwrap(rec.quick!!, secret.toCharArray(), dev)?.toHex())
            assertEquals(name, w.getString("entropy"), PassphraseWrap.unwrap(rec.pin!!, secret.toCharArray(), dev)?.toHex())
            if (wrap.getString("type") == PassphraseWrap.TYPE_PBKDF2) { old++; assertTrue("$name: to be made again", PassphraseWrap.stale(wrap)) }
        }
        assertEquals("two of before 2026-12-15", 2, old)
        assertFalse("as eusafe writes it: not made again", PassphraseWrap.stale(wraps[2].getJSONObject("wrap")))
        assertTrue("at a lower cost than is written: made again", PassphraseWrap.stale(wraps[3].getJSONObject("wrap")))
    }

    @Test fun exportsWrittenBeforeAndSinceByAnotherImplementationOpen() {
        val exports = list("exports")
        assertEquals(2, exports.size)
        for (x in exports) {
            val name = x.getString("name"); val text = x.getString("text")
            assertTrue(name, Export.isSealed(text))
            val batch = Export.openSealed(text, x.getString("secret").toCharArray())
            assertNotNull(name, batch)
            assertEquals(name, x.getJSONArray("titles").toList(), batch!!.items.map { it.draft.title })
            assertEquals("$name: older passwords", listOf("first", "second"), batch.items[0].history.map { it.second })
            assertTrue("$name: the deleted one arrives as deleted", batch.items[1].archived)
            assertNull("$name: a wrong passphrase", Export.openSealed(text, "for that file".toCharArray()))
        }
        assertEquals(listOf(1, 2), exports.map { JSONObject(it.getString("text")).getInt("v") })
    }

    @Test fun whatIsWrittenNowIsArgon2idAndSaysItsCost() {
        val e = ByteArray(32) { (it + 1).toByte() }
        val w = PassphraseWrap.wrap(e, "a passphrase".toCharArray(), "dev1")
        assertEquals(setOf("type", "kdf", "m", "t", "p", "salt", "iv", "blob"), w.keySet())
        assertEquals(PassphraseWrap.TYPE, w.getString("type")); assertEquals("argon2id", w.getString("kdf"))
        assertEquals(PassphraseWrap.Cost(65_536, 3, 1), PassphraseWrap.Cost(w.getInt("m"), w.getInt("t"), w.getInt("p")))
        assertEquals(e.toHex(), PassphraseWrap.unwrap(w, "a passphrase".toCharArray(), "dev1")!!.toHex())

        val x = JSONObject(Export.sealed(emptyList(), "p".toCharArray(), 5))
        assertEquals(2, x.getInt("v")); assertEquals("argon2id", x.getString("kdf")); assertFalse(x.has("rounds"))
        assertEquals(PassphraseWrap.Cost.WRITTEN, PassphraseWrap.Cost(x.getInt("m"), x.getInt("t"), x.getInt("p")))
        assertEquals(0, Export.openSealed(x.toString(), "p".toCharArray())!!.items.size)

        // two wraps of the same secret share nothing: salt and nonce are new each time
        val w2 = PassphraseWrap.wrap(e, "a passphrase".toCharArray(), "dev1", cost = Hard.LIGHT)
        assertFalse(w.getString("salt") == w2.getString("salt")); assertFalse(w.getString("iv") == w2.getString("iv"))
    }

    /** What a wrap's "type" says and what its fields say must be one thing. */
    @Test fun aWrapsTypeAndItsStretchingMustAgree() {
        val e = ByteArray(32) { 9 }
        val now = PassphraseWrap.wrap(e, "pass".toCharArray(), "d", SecureRandom(), Hard.LIGHT)
        val before = PassphraseWrap.sealPbkdf2(e, "pass".toCharArray(), "eulock-device d".toByteArray(), SecureRandom(), 1000).put("type", PassphraseWrap.TYPE_PBKDF2)
        assertNotNull(PassphraseWrap.unwrap(now, "pass".toCharArray(), "d")); assertNotNull(PassphraseWrap.unwrap(before, "pass".toCharArray(), "d"))
        assertNull(PassphraseWrap.unwrap(JSONObject(now.toString()).put("type", PassphraseWrap.TYPE_PBKDF2), "pass".toCharArray(), "d"))
        assertNull(PassphraseWrap.unwrap(JSONObject(before.toString()).put("type", PassphraseWrap.TYPE), "pass".toCharArray(), "d"))
        for (t in listOf("", "passphrase", "android-pin", "passphrase-argon2i", "PASSPHRASE-ARGON2ID")) {
            assertNull(t, PassphraseWrap.unwrap(JSONObject(now.toString()).put("type", t), "pass".toCharArray(), "d"))
            assertFalse(t, PassphraseWrap.stale(JSONObject(now.toString()).put("type", t)))
        }
        assertNull(PassphraseWrap.unwrap(JSONObject(now.toString()).also { it.remove("type") }, "pass".toCharArray(), "d"))
        // a wrap that is not the phrase's 32 bytes is no wrap
        val short = PassphraseWrap.seal(ByteArray(31), "pass".toCharArray(), "eulock-device d".toByteArray(), SecureRandom(), Hard.LIGHT).put("type", PassphraseWrap.TYPE)
        assertNull(PassphraseWrap.unwrap(short, "pass".toCharArray(), "d"))
    }

    /** An export's version and its stretching go together: "v":1 is PBKDF2, "v":2 Argon2id, and nothing else is read. */
    @Test fun anExportsVersionAndItsStretchingMustAgree() {
        val now = JSONObject(Export.sealed(emptyList(), "p".toCharArray(), 5, SecureRandom(), Hard.LIGHT))
        val plain = PassphraseWrap.open(now, "p".toCharArray(), "eulock-export v1".toByteArray())!!
        val before = PassphraseWrap.sealPbkdf2(plain, "p".toCharArray(), "eulock-export v1".toByteArray(), SecureRandom(), 1000).put("kind", Export.KIND).put("v", 1).put("created", 5)
        assertNotNull(Export.openSealed(now.toString(), "p".toCharArray())); assertNotNull(Export.openSealed(before.toString(), "p".toCharArray()))
        fun refusal(o: JSONObject) = runCatching { Export.openSealed(o.toString(), "p".toCharArray()) }.exceptionOrNull()?.message.orEmpty()
        assertTrue(refusal(JSONObject(now.toString()).put("v", 1)).contains("does not say how it was sealed"))
        assertTrue(refusal(JSONObject(before.toString()).put("v", 2)).contains("does not say how it was sealed"))
        assertTrue(refusal(JSONObject(now.toString()).put("kdf", "argon2d")).contains("does not say how it was sealed"))
        assertTrue(refusal(JSONObject(now.toString()).put("m", PassphraseWrap.MAX_MEMORY_KIB + 1)).contains("does not say how it was sealed"))
        for (v in listOf<Any>(0, -1, "2", 1.5, JSONObject.NULL)) assertTrue("v = $v", refusal(JSONObject(now.toString()).put("v", v)).contains("does not say how it was sealed"))
        assertTrue(refusal(JSONObject(now.toString()).also { it.remove("v") }).contains("does not say how it was sealed"))
        for (v in listOf<Any>(3, 99, 3_000_000_000L, 2.5)) assertTrue("v = $v", refusal(JSONObject(now.toString()).put("v", v)).contains("newer eusafe"))
    }

    /** The figure the docs give, measured where the tests run: said, and held only to "it is real stretching and it ends". */
    @Test fun oneTryAtTheWrittenCostIsSlowAndEnds() {
        val salt = ByteArray(16) { 5 }
        PassphraseWrap.argon2id("warm up".toCharArray(), salt, PassphraseWrap.Cost.WRITTEN)
        val times = (1..5).map { val t0 = System.nanoTime(); PassphraseWrap.argon2id("guess $it".toCharArray(), salt, PassphraseWrap.Cost.WRITTEN); (System.nanoTime() - t0) / 1_000_000 }
        Hard.say("argon2id", "one try at ${PassphraseWrap.Cost.WRITTEN} took ${times.min()} to ${times.max()} ms here (five tries, one thread)")
        assertTrue("it is not free: ${times.min()} ms", times.min() >= 20)
        assertTrue("it ends: ${times.max()} ms", times.max() < 20_000)
    }
}

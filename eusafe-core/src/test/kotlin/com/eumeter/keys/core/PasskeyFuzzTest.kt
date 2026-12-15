package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random

/**
 * HOSTILE INPUT TO THE PASSKEY CODE (docs/EUSAFE.md §14.10): everything in it that reads what someone else
 * wrote: CBOR, base64url, a page's address and a site's id, a passkey's object in a vault line or another
 * manager's file. Seeded. Each reader answers or refuses in words; none throws an Error, hangs, or lets
 * through a thing its rule forbids.
 */
class PasskeyFuzzTest {
    private fun <T> bounded(what: () -> String, body: () -> T): Result<T> {
        val t0 = System.nanoTime()
        val r = try { Result.success(body()) } catch (e: Exception) { Result.failure(e) } catch (e: Throwable) { throw AssertionError("an Error (${e.javaClass.simpleName}) on: ${what().take(300)}", e) }
        assertTrue("slow on: ${what().take(300)}", (System.nanoTime() - t0) / 1_000_000 < 3_000)
        return r
    }
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    private fun value(r: Random, depth: Int = 0): Any = when (r.nextInt(if (depth > 4) 5 else 8)) {
        0 -> listOf(0L, 23L, 24L, 255L, 256L, 65535L, 65536L, 0xFFFFFFFFL, 0x100000000L, Long.MAX_VALUE)[r.nextInt(10)]
        1 -> -1L - r.nextInt(70000)
        2 -> ByteArray(r.nextInt(40)).also { r.nextBytes(it) }
        3 -> buildString { repeat(r.nextInt(12)) { append("aé✓\u0000 \"\\z😀".let { s -> s[r.nextInt(s.length - 2)] }) } }
        4 -> r.nextBoolean()
        5 -> List(r.nextInt(5)) { value(r, depth + 1) }
        else -> LinkedHashMap<Any, Any>().also { m -> repeat(r.nextInt(5)) { m[if (r.nextBoolean()) r.nextInt(2000).toLong() - 1000 else "k${r.nextInt(30)}"] = value(r, depth + 1) } }
    }

    /** What is written reads back to the same bytes; every changed or cut encoding is refused in words or is another canonical encoding. */
    @Test fun cborReadsOnlyTheOneEncodingOfEachValue() {
        var good = 0L; var refused = 0L; var other = 0L
        Hard.seeds("passkey/cbor", 5_000, 3_000) { seed ->
            val r = Hard.rng(seed)
            val bytes = Cbor.write(value(r))
            val back = Cbor.read(bytes)
            assertArrayEquals("written, read, written again", bytes, Cbor.write(back)); good++
            repeat(12) {
                val m = when (r.nextInt(5)) {
                    0 -> bytes.copyOf(r.nextInt(bytes.size + 1))
                    1 -> bytes + ByteArray(1 + r.nextInt(3)).also { r.nextBytes(it) }
                    2 -> ByteArray(r.nextInt(40)).also { r.nextBytes(it) }
                    else -> bytes.clone().also { b -> repeat(1 + r.nextInt(3)) { b[r.nextInt(b.size)] = r.nextInt(256).toByte() } }
                }
                val res = bounded({ m.hex() }) { Cbor.read(m) }
                if (res.isSuccess) { assertArrayEquals("what is read has exactly one encoding: ${m.hex()}", m, Cbor.write(res.getOrThrow())); other++ }
                else { assertTrue("refused in words, not by accident: ${res.exceptionOrNull()} on ${m.hex()}", res.exceptionOrNull() is Cbor.CborException); refused++ }
            }
        }
        Hard.say("passkey/cbor", "$good values round the loop; of their changed encodings $refused refused, $other another value's one encoding")
    }

    @Test fun cborRefusesEachThingCanonicalFormForbids() {
        for ((hex, what) in listOf(
            "1800" to "a number in more bytes than it needs", "1817" to "the same", "190001" to "the same, two bytes", "1a0000ffff" to "four", "1b00000000ffffffff" to "eight",
            "3800" to "a negative one", "5f4100ff" to "bytes of unknown length", "7f6161ff" to "text of unknown length", "9f01ff" to "a list of unknown length", "bf0102ff" to "a map of unknown length",
            "a2616201616102" to "map keys out of order", "a201020103" to "a key twice", "a2616101010200".dropLast(2) to "a text key before a number", "c000" to "a tag", "f6" to "null", "f7" to "undefined",
            "f93c00" to "a float", "fa3f800000" to "a float", "fb3ff0000000000000" to "a double", "e0" to "a simple value", "f800" to "a simple value", "ff" to "a break alone",
            "61ff" to "text that is not UTF-8", "62c328" to "text that is not UTF-8", "63eda080" to "a lone surrogate", "0000" to "bytes after the value", "" to "nothing", "18" to "cut short", "4203" to "cut short",
            "a1" to "cut short", "a18001" to "a list as a key", "a1f501" to "a boolean as a key", "a1410001" to "bytes as a key", "1bffffffffffffffff" to "a number past 64 bits signed", "3bffffffffffffffff" to "the same, negative",
            "5b7fffffffffffffff" to "a length no file has", "9b7fffffffffffffff" to "the same, a list", "bb0000000100000000" to "the same, a map", "9a00989680" + "00".repeat(8) to "a list longer than what follows",
            "81".repeat(40) + "00" to "nested too deep",
        )) {
            val b = ByteArray(hex.length / 2) { hex.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
            val res = bounded({ hex }) { Cbor.read(b) }
            assertTrue("$what ($hex) is refused: ${res.getOrNull()}", res.exceptionOrNull() is Cbor.CborException)
        }
        assertEquals("a list of many items is bounded by count, not by memory", true, bounded({ "many" }) { Cbor.read(byteArrayOf(0x99.toByte(), 0x4E, 0x20) + ByteArray(20_000)) }.exceptionOrNull() is Cbor.CborException)
        assertEquals(Long.MAX_VALUE, Cbor.read(Cbor.write(Long.MAX_VALUE))); assertEquals(Long.MIN_VALUE, Cbor.read(Cbor.write(Long.MIN_VALUE)))
        assertTrue(runCatching { Cbor.write(1.5) }.exceptionOrNull() is Cbor.CborException)
        assertTrue(runCatching { Cbor.write(mapOf(1L to 1, 1 to 2)) }.exceptionOrNull() is Cbor.CborException)
        val (first, next) = Cbor.readFirst(byteArrayOf(0x01, 0x02)); assertEquals(1L, first); assertEquals(1, next)
    }

    @Test fun base64urlHasOneSpellingPerValue() {
        var n = 0L
        Hard.seeds("passkey/base64url", 2_000, 2_000) { seed ->
            val r = Hard.rng(seed)
            val b = ByteArray(r.nextInt(80)).also { r.nextBytes(it) }
            val t = Passkeys.b64(b)
            assertArrayEquals(b, Passkeys.unb64(t))
            repeat(8) {
                val alphabet = "ABCxyz019-_+/= \n.%"
                val m = if (t.isEmpty() || r.nextInt(4) == 0) buildString { repeat(r.nextInt(30)) { append(alphabet[r.nextInt(alphabet.length)]) } }
                else StringBuilder(t).also { s -> val i = r.nextInt(s.length); when (r.nextInt(3)) { 0 -> s.setCharAt(i, alphabet[r.nextInt(alphabet.length)]); 1 -> s.deleteCharAt(i); else -> s.insert(i, alphabet[r.nextInt(alphabet.length)]) } }.toString()
                val got = bounded({ m }) { Passkeys.unb64(m) }.getOrThrow()
                if (got != null) assertEquals("\"$m\" reads, so it is the one spelling of what it reads as", m, Passkeys.b64(got))
                n++
            }
        }
        for (bad in listOf("AA==", "AA=", "A", "AB", "AAA\n", " AAAA", "AA+A", "AA/A", "AAAAA", "A A")) if (bad != "AB") assertNull("\"$bad\"", Passkeys.unb64(bad))
        assertNull("spare bits set: another spelling of the same byte", Passkeys.unb64("AB"))
        assertNotNull(Passkeys.unb64("AA"))
        assertNull("too long to be anything here", Passkeys.unb64("A".repeat(400_000)))
        Hard.say("passkey/base64url", "$n changed spellings")
    }

    /** Any text at all as the page and as the id: an answer, never an exception; and an allowed pair is always host == id or host under a registrable id. */
    @Test fun noAddressAndNoIdGetsPastTheSiteRule() {
        val pieces = listOf("https://", "http://", "HTTPS://", "example.com", "login.", "evil.net", "co.uk", "com", ".", "..", "@", ":", ":443", ":8443", "/", "\\", "?", "#", "%2e", "%00", " ", "\t", "\n", "\u0000",
            "xn--", "xn--exmple-cua.com", "éxample.com", "EXAMPLE.COM", "[::1]", "127.0.0.1", "0x7f.1", "localhost", "github.io", "user:pw@", "‮", "。", "．", "a".repeat(64), "-", "_", "*", "!www.ck", "*.ck", "ck")
        var n = 0L; var allowed = 0L
        Hard.seeds("passkey/addresses", 4_000, 3_000) { seed ->
            val r = Hard.rng(seed)
            fun text() = (0..r.nextInt(6)).joinToString("") { pieces[r.nextInt(pieces.size)] }
            repeat(60) {
                val page = if (r.nextInt(3) == 0) "https://" + text() else text()
                val rp = if (r.nextInt(3) == 0) text() else pieces[r.nextInt(pieces.size)].let { p -> if (r.nextBoolean()) p else p + pieces[r.nextInt(pieces.size)] }
                val o = bounded({ page }) { Passkeys.origin(page) }.getOrThrow()
                n++
                if (o == null) return@repeat
                assertTrue("an origin is https, or this machine: $page", o.scheme == "https" || (o.scheme == "http" && o.host == "localhost"))
                assertTrue("its host is a plain lower-case name: \"${o.host}\" from \"$page\"", Regex("[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*").matches(o.host))
                assertTrue("the host is in the address as written, lower-cased: $page", page.lowercase().contains(o.host))
                val why = bounded({ "$page | $rp" }) { Passkeys.refusal(o, rp) }.getOrThrow()
                if (why == null) {
                    allowed++
                    assertTrue("\"$rp\" allowed on $page", o.host == rp || o.host.endsWith(".$rp"))
                    assertTrue(Passkeys.isRpId(rp)); assertFalse(rp.split('.').last().all { c -> c.isDigit() })
                    if (o.host != rp) assertFalse("a shared ending is nobody's id: $rp", Psl.isPublicSuffix(rp))
                }
                bounded({ rp }) { Psl.publicSuffix(rp); Psl.registrable(rp); Passkeys.isRpId(rp) }.getOrThrow()
            }
        }
        Hard.say("passkey/addresses", "$n pages, $allowed pairs allowed")
    }

    private fun good(r: Random): JSONObject = Passkeys.make("example.com", "Example", byteArrayOf(1), "anna", "Anna", true, true, 1_800_000_000_000L, Hard.Seeded(r.nextLong())).passkey.json

    private fun odd(r: Random): Any = when (r.nextInt(12)) {
        0 -> JSONObject.NULL; 1 -> ""; 2 -> r.nextInt(); 3 -> r.nextLong(); 4 -> true; 5 -> JSONArray(); 6 -> JSONObject(); 7 -> "x".repeat(r.nextInt(5000)); 8 -> -7; 9 -> "example.com"
        10 -> Passkeys.b64(ByteArray(r.nextInt(1500)).also { r.nextBytes(it) }); else -> 1.5
    }

    /** A passkey's object with anything in any place: read without an exception; one that says it is usable is, and signs only with a P-256 key. */
    @Test fun aPasskeyObjectOfAnyShapeIsReadOrLeftAlone() {
        val names = listOf("id", "rp", "rpName", "uh", "user", "name", "alg", "key", "created", "used", "disc", "apps", "at", "by")
        var n = 0L; var usable = 0L; var signed = 0L
        Hard.seeds("passkey/objects", 5_000, 1_500) { seed ->
            val r = Hard.rng(seed)
            val j = good(r)
            repeat(1 + r.nextInt(3)) { val k = names[r.nextInt(names.size)]; if (r.nextInt(5) == 0) j.remove(k) else j.put(k, odd(r)) }
            if (r.nextInt(6) == 0) j.put("apps", JSONArray().put(odd(r)).put(JSONObject().put("pkg", odd(r)).put("cert", odd(r))))
            val p = Passkey(JSONObject(j.toString()))
            val res = bounded({ j.toString() }) {
                p.usable; p.account; p.apps; p.allows("a", "b"); p.toString(); p.created; p.used; p.discoverable; p.credentialId
                val key = p.privateKey()
                val s = Passkeys.sign(p, ByteArray(32), true, true)
                if (s != null) { assertTrue("only a usable passkey signs: $j", p.usable && key != null); assertEquals(37, s.authData.size); signed++ }
                if (p.usable) { usable++; assertTrue(Passkeys.isRpId(p.rpId) && p.alg == Passkeys.ES256) }
                // through a version and the set: nothing thrown, and what is present is what was stated
                val v = EntryVersion(JSONObject().put("uid", "u").put("dev", "d").put("seq", 1).put("at", 5).put("passkeys", JSONArray().put(JSONObject(j.toString())).put(odd(r))).put("nopasskeys", JSONArray().put(odd(r)).put(JSONObject().put("id", odd(r)))), "t")
                val set = PasskeySet.of(listOf(v))
                assertTrue(set.present.size <= 1 && set.present.all { Passkeys.isId(it.id) })
                Passkeys.used(p, 9); Passkeys.withApp(p, "a.b", "ab".repeat(32))
            }
            assertTrue("no exception from reading a passkey's object: ${res.exceptionOrNull()} on $j", res.isSuccess)
            n++
        }
        Hard.say("passkey/objects", "$n objects, $usable usable, $signed signed with")
        assertTrue(usable > 100 && usable < n)
    }

    @Test fun aKeyIsReadOnlyWhenItIsAP256Key() {
        val r = Hard.rng(7)
        val good = good(r).getString("key")
        assertNotNull(Passkeys.readKey(good))
        val raw = Passkeys.unb64(good)!!
        var refused = 0
        repeat(3_000) {
            val m = raw.clone().also { b -> repeat(1 + r.nextInt(3)) { b[r.nextInt(b.size)] = r.nextInt(256).toByte() } }.let { if (r.nextInt(5) == 0) it.copyOf(r.nextInt(it.size)) else it }
            val k = bounded({ m.hex() }) { Passkeys.readKey(Passkeys.b64(m)) }.getOrThrow()
            if (k == null) refused++ else {
                // what reads is a P-256 key that signs, and what it signs verifies under its own public key (no other curve, no zero key)
                val p = Passkey(good(r).put("key", Passkeys.b64(m)))
                assertNotNull(Passkeys.sign(p, ByteArray(32), false, false))
            }
        }
        assertTrue("most damage is refused ($refused of 3000)", refused > 300)
        for (name in listOf("secp384r1", "secp521r1")) {
            val other = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(java.security.spec.ECGenParameterSpec(name)) }.generateKeyPair().private.encoded
            assertNull("a $name key is not a passkey's key here", Passkeys.readKey(Passkeys.b64(other)))
        }
        val rsa = java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().private.encoded
        assertNull(Passkeys.readKey(Passkeys.b64(rsa)))
        assertNull(Passkeys.readKey("")); assertNull(Passkeys.readKey("A".repeat(100_000)))
    }

    /** Bitwarden's passkey object with anything in any place, and whole files changed at random: a passkey comes only when it is one eusafe keeps. */
    @Test fun anotherManagersPasskeysAreBroughtOnlyWhenWhole() {
        val file = File("src/test/resources/fixtures/passkeys/bitwarden-passkeys.json").readText()
        val first = JSONObject(file).getJSONArray("items").getJSONObject(0).getJSONObject("login").getJSONArray("fido2Credentials").getJSONObject(0)
        assertNotNull(ImportFormats.bitwardenPasskey(first))
        val names = first.keys().asSequence().toList()
        var n = 0L; var came = 0L
        Hard.seeds("passkey/bitwarden", 5_000, 1_500) { seed ->
            val r = Hard.rng(seed)
            val f = JSONObject(first.toString())
            repeat(1 + r.nextInt(3)) { val k = names[r.nextInt(names.size)]; if (r.nextInt(5) == 0) f.remove(k) else f.put(k, odd(r)) }
            val p = bounded({ f.toString() }) { ImportFormats.bitwardenPasskey(f) }
            assertTrue("no exception: ${p.exceptionOrNull()} on $f", p.isSuccess)
            p.getOrNull()?.let { assertTrue("what comes is usable and its key reads: $f", it.usable && it.privateKey() != null); came++ }
            // the whole file with a few characters changed: read or refused in words
            val t = StringBuilder(file).also { s -> repeat(1 + r.nextInt(4)) { val i = r.nextInt(s.length); if (r.nextBoolean()) s.setCharAt(i, "\"{}[],:x0\\"[r.nextInt(10)]) else s.deleteCharAt(i) } }.toString()
            val b = bounded({ "file of seed $seed" }) { Import.read("b.json") { t.toByteArray().inputStream() } }
            b.exceptionOrNull()?.let { assertTrue("refused in words: $it", it is IllegalArgumentException || it is java.io.IOException) }
            b.getOrNull()?.let { batch -> for (i in batch.items) for (k in i.passkeys) assertTrue(k.usable && k.privateKey() != null) }
            n++
        }
        Hard.say("passkey/bitwarden", "$n objects and files, $came passkeys still whole")
    }
}

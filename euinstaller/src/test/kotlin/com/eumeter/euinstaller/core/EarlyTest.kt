package com.eumeter.euinstaller.core

import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Try early builds" (docs/EUINSTALLER.md, "Early builds"): each list believed only in its own place, and which build of the two is offered. */
class EarlyTest {
    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val pem = "-----BEGIN PUBLIC KEY-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(pair.public.encoded) + "\n-----END PUBLIC KEY-----"
    private fun sign(b: ByteArray) = Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(b); sign() }

    private fun list(format: Any, channel: String?, published: String = "2026-12-26T10:00:00Z") = ("""{"format":$format,${channel?.let { "\"channel\":\"$it\"," }.orEmpty()}
        "published":"$published","release":"r","base":"https://example.invalid/$channel/","commit":"abc1234","phone":[],"computer":[]}""").toByteArray()
    private fun read(j: ByteArray, ch: Channel, last: String? = null) = IndexReader.read(j, sign(j), last, pem, channel = ch)

    @Test fun eachListIsBelievedOnlyInItsOwnPlace() {
        assertTrue(read(list(1, null), Channel.PUBLIC).isSuccess)
        assertTrue(read(list(2, "early"), Channel.EARLY).isSuccess)
        assertTrue("the early one, not the public one" in read(list(2, "early"), Channel.PUBLIC).exceptionOrNull()!!.message!!)
        assertTrue("the public one, not the early one" in read(list(1, null), Channel.EARLY).exceptionOrNull()!!.message!!)
        // half of the one and half of the other, or something else, is neither
        for ((f, c) in listOf<Pair<Any, String?>>(1 to "early", 2 to null, 2 to "public", 3 to "early", "\"x\"" to "early", 2 to "EARLY", 1 to "")) for (ch in Channel.entries)
            assertTrue("$f $c as $ch", read(list(f, c), ch).isFailure)
        // and the signature is asked for first
        val j = list(2, "early"); assertTrue(IndexReader.read(j, sign(list(1, null)), null, pem, channel = Channel.EARLY).isFailure)
        assertTrue(IndexReader.read(j, sign(j), null, channel = Channel.EARLY).isFailure)   // (another key than the family's)
    }

    @Test fun anOlderEarlyListIsRefused() =
        assertTrue(read(list(2, "early", "2026-12-26T09:59:59Z"), Channel.EARLY, "2026-12-26T10:00:00Z").isFailure)

    @Test fun theAddressesAreTwo() {
        assertEquals("eu-index.json", Channel.PUBLIC.file); assertEquals("eu-early.json", Channel.EARLY.file)
        assertFalse("latest" in Channel.EARLY.url); assertEquals(2, Channel.entries.map { it.format }.distinct().size)
    }

    private fun sum(c: Char) = c.toString().repeat(64)
    private fun phone(app: String, code: Long, s: Char, min: Int = 26) = PhoneBuild(app, "com.eumeter.$app", "$app.apk", 1, sum(s), 1_000, code, "v", min, "")
    private fun desk(app: String, s: Char) = DeskBuild(app, app, "$app.deb", 1, sum(s), 1_000, "1", "all")
    private fun ix(name: String, p: List<PhoneBuild>, d: List<DeskBuild> = emptyList()) = FamilyIndex("2026-12-26T10:00:00Z", name, "https://example.invalid/$name/", "${name}c", p, d)

    @Test fun theNewerOfTheTwoIsOffered() {
        val public = ix("public", listOf(phone("a", 10, 'a'), phone("b", 12, 'b'), phone("c", 10, 'c'), phone("d", 10, 'd'), phone("e", 10, 'e')))
        val early = ix("early", listOf(phone("a", 11, '1'), phone("b", 11, '2'), phone("c", 10, '3'), phone("d", 11, '4', min = 35), phone("n", 11, '5')))
        val o = offered(public, early, sdk = 30); fun of(a: String) = o.phone.first { it.app == a }
        assertEquals(sum('1'), of("a").sha256); assertEquals("https://example.invalid/early/a.apk", o.urlOf(of("a"))); assertEquals("earlyc", o.commitOf(of("a")))
        assertNull("a public one that is newer wins", of("b").early); assertEquals("https://example.invalid/public/b.apk", o.urlOf(of("b"))); assertEquals("publicc", o.commitOf(of("b")))
        assertNull("of the same number the public one", of("c").early)
        assertNull("an early one this Android is too old for hides nothing", of("d").early)
        assertEquals("not in the early list", sum('e'), of("e").sha256)
        assertEquals("a new app is there", 11L, of("n").early!!.number)
        assertEquals("switched off: the public list as it is", public, offered(public, null))
        assertEquals("the public release's own number", 12L, o.number)
    }

    @Test fun aComputerTakesTheNewerRelease() {
        val p = listOf(desk("eua", 'a'), desk("eub", 'b')); val e = listOf(desk("eua", '1'), desk("eub", 'b'), desk("eun", '2'))
        fun early(pn: Long, en: Long) = offered(ix("public", listOf(phone("a", pn, 'a')), p), ix("early", listOf(phone("a", en, 'c')), e)).computer.filter { it.early != null }.map { it.app }
        assertEquals("the same file is the public one's", listOf("eua", "eun"), early(10, 11))
        assertEquals(listOf("eun"), early(11, 10)); assertEquals(listOf("eun"), early(10, 10))
    }

    @Test fun switchedOffAnEarlyBuildStaysUntilThePublicOnePassesIt() {
        val here = Installed("v", 5_000, sum('1'), fromList = true, versionCode = 11)
        assertEquals(Kind.NEWER_HERE, decide(phone("a", 10, 'a'), here, "", 35))
        assertEquals(Kind.UPDATE, decide(phone("a", 12, 'z'), here, "", 35))
    }

    @Test fun anEarlyBuildIsOfferedOverABuildOfOnesOwnPutOnAfterItWasMade() {
        val own = Installed("v", 9_000, sum('o'), versionCode = 10)   // (built 1_000: "older" by the times)
        val early = phone("a", 11, '1').copy(early = Early("https://example.invalid/early/", "abc1234", 11))
        assertEquals(Kind.UPDATE, decide(early, own, "abc1234", 35))
        assertEquals("the public rule is as it was", Kind.NEWER_HERE, decide(early.copy(early = null), own, "abc1234", 35))
        assertEquals("built here from the very same source", Kind.UP_TO_DATE, decide(early, own.copy(builtFrom = "abc1234", builtFromAt = 9_000), "abc1234", 35))
        assertEquals("a higher number here stays", Kind.NEWER_HERE, decide(early, own.copy(versionCode = 12), "abc1234", 35))
    }

    @Test fun anAppOfferedEarlyHasThePageThatCameWithIt() {
        fun page(app: String, line: String, pic: Char) = """{"app":"$app","line":"$line","platforms":["phone"],"shots":[{"file":"$app-x.webp","where":"phone","caption":"c","width":1,"height":1,"size":1,"sha256":"${sum(pic)}"}]}"""
        fun book(vararg s: String, apps: String) = StoreReader.parse("""{"format":1,"sections":[{"title":"S","apps":[$apps]}],"apps":[${s.joinToString()}]}""".toByteArray())!!
        val public = book(page("a", "old", 'a'), page("b", "b", 'b'), apps = "\"a\",\"b\"")
        val early = book(page("a", "new", '1'), page("b", "b early", '2'), page("n", "n", '3'), apps = "\"n\",\"a\",\"b\"")
        val o = offered(ix("public", listOf(phone("a", 10, 'a'), phone("b", 10, 'b'))), ix("early", listOf(phone("a", 11, '1'), phone("b", 10, '2'), phone("n", 11, '3'))))
        val w = withEarly(public, early, o)!!
        assertEquals("new", w.pages["a"]!!.line); assertEquals("https://example.invalid/early/", w.pages["a"]!!.shots[0].base)
        assertEquals("not offered early: the public page", "b", w.pages["b"]!!.line); assertNull(w.pages["b"]!!.shots[0].base)
        assertEquals(listOf("a", "b", "n"), w.order)
    }

    @Test fun theTwoListsAreKeptApart() {
        val t = Files.createTempDirectory("kept").toFile()
        try {
            val p = list(1, null); val e = list(2, "early")
            KeptList(t).keep(p, sign(p)); KeptList(t, Channel.EARLY).keep(e, sign(e))
            assertEquals("https://example.invalid/null/", KeptList(t).read(pem)!!.base); assertEquals("https://example.invalid/early/", KeptList(t, Channel.EARLY).read(pem)!!.base)
            // one put in the other's place on this device is not believed either
            KeptList(t).keep(e, sign(e)); assertNull(KeptList(t).read(pem))
            KeptList(t, Channel.EARLY).drop(); assertNull(KeptList(t, Channel.EARLY).read(pem))
        } finally { t.deleteRecursively() }
    }
}

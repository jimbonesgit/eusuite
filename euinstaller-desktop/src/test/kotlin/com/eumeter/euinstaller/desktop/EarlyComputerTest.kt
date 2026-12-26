package com.eumeter.euinstaller.desktop

import com.eumeter.euinstaller.core.Family
import com.eumeter.euinstaller.core.Kind
import com.eumeter.euinstaller.shared.state
import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Try early builds" in the computer's window: two lists signed with the test's own key, a stand-in for the helper, no internet, no password. */
class EarlyComputerTest {
    private val t = Files.createTempDirectory("euinstaller-early").toFile()
    @After fun clear() { t.deleteRecursively() }
    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val pem = "-----BEGIN PUBLIC KEY-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(pair.public.encoded) + "\n-----END PUBLIC KEY-----"
    private val old = "the public eufiles".toByteArray(); private val new = "the early eufiles, longer".toByteArray()

    private fun list(early: Boolean, number: Long, published: String, deb: ByteArray, more: String = "") = """{"format":${if (early) 2 else 1},${if (early) "\"channel\":\"early\"," else ""}
        "published":"$published","release":"${if (early) "early-2026-12-26" else "2026-12-25"}","base":"https://example.invalid/","commit":"abc1234",
        "phone":[{"app":"x","package":"com.eumeter.x","file":"x.apk","size":1,"sha256":"${"a".repeat(64)}","built":"2026-12-19T12:00:00Z","versionCode":$number}],
        "computer":[{"app":"eufiles","package":"eufiles","file":"eufiles_1_all.deb","size":${deb.size},"sha256":"${Family.sha256(deb)}","built":"2026-12-19T12:00:00Z","version":"1","arch":"all"}$more]}""".toByteArray()
    private var public = list(false, 2026122501, "2026-12-25T10:00:00Z", old)
    private var early: ByteArray? = list(true, 2026122601, "2026-12-26T10:00:00Z", new)
    private val asked = ArrayList<String>()

    private fun computer(helper: String) = Computer(Places(state = File(t, "state"), config = File(t, "config"), cache = File(t, "cache"), key = pem, home = File(t, "home"), arch = "amd64",
        asRoot = listOf(File(t, "helper").apply { writeText("#!/bin/sh\necho \"$@\" >> '$t/asked'\n$helper\n"); setExecutable(true) }.path),
        packages = { "eufiles installed 1\n" }, since = { 1_800_000_000_000 }, running = { null }, clear = { 0 },
        get = { url, _ -> asked += url
            val l = if ("eu-early.json" in url) early ?: throw NotThere() else public
            if (url.endsWith(".sig")) Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(l); sign() } else l }))
    /** The helper's own switch, as eu-apply-updates writes it. */
    private val works get() = "case \"$*\" in 'early on') : > '$t/state/early.on';; 'early off') rm -f '$t/state/early.on';; esac"
    private fun put(path: String, b: ByteArray) = File(t, "state/$path").apply { parentFile.mkdirs(); writeBytes(b) }
    private fun have(deb: ByteArray) { put("current/eufiles.deb", deb); put("public/eufiles", "x".toByteArray()) }

    @Test fun offNobodyMeetsAnEarlyBuild() {
        have(old); val c = computer(works); c.check()
        assertFalse(c.ui.value.early); assertTrue("its address is not even asked", asked.none { "early" in it })
        c.ui.value.item("eufiles")!!.let { assertEquals(Kind.UP_TO_DATE, it.kind); assertFalse(it.early) }
    }

    @Test fun onTheEarlyBuildIsOfferedAndSaidToBeOne() {
        have(old); val c = computer(works); c.check(); c.tryEarly(true)
        assertEquals("early on", File(t, "asked").readText().trim()); assertTrue(c.ui.value.early); assertEquals("early-2026-12-26", c.ui.value.earlyRelease)
        c.ui.value.item("eufiles")!!.let { assertEquals(Kind.UPDATE, it.kind); assertEquals("Update of 2026/12/19, early build", state(it)) }
        // and a window opened anew knows it at once
        assertTrue(computer(works).run { known(); ui.value.early && ui.value.item("eufiles")!!.early })
    }

    @Test fun withoutThePasswordNothingChanges() {
        have(old); val c = computer("exit 126"); c.check(); c.tryEarly(true)
        assertFalse(c.ui.value.early); assertTrue(asked.none { "early" in it }); assertTrue("password was not given" in c.ui.value.trouble!!)
    }

    @Test fun offAgainTheEarlyBuildStaysAndIsNotOfferedBack() {
        put("early.on", ByteArray(0)); have(new); put("early/eufiles", "${Family.sha256(new)} 2026122601\n".toByteArray())
        val c = computer(works); c.check()
        assertEquals("Up to date, early build", state(c.ui.value.item("eufiles")!!))
        c.tryEarly(false); assertFalse(c.ui.value.early)
        c.ui.value.item("eufiles")!!.let { assertEquals(Kind.NEWER_HERE, it.kind); assertTrue(it.onEarly); assertFalse("the older one is not offered", it.canExchange); assertFalse(it.early); assertEquals("Up to date, early build", state(it)) }
        assertEquals(0, c.ui.value.updates.size)
        // the next public release passes it
        public = list(false, 2026122701, "2026-12-27T10:00:00Z", "the next".toByteArray()); c.check()
        c.ui.value.item("eufiles")!!.let { assertEquals(Kind.UPDATE, it.kind); assertEquals("Update of 2026/12/19", state(it)) }
    }

    @Test fun theSameBuildPublishedForAllIsNoEarlyOne() {
        have(new); put("early/eufiles", "${Family.sha256(new)} 2026122601\n".toByteArray()); public = list(false, 2026122601, "2026-12-27T10:00:00Z", new)
        val c = computer(works); c.check(); c.ui.value.item("eufiles")!!.let { assertEquals(Kind.UP_TO_DATE, it.kind); assertFalse(it.onEarly) }
    }

    @Test fun anEarlyListThatIsNotBelievedLeavesThePublicOne() {
        put("early.on", ByteArray(0)); have(old)
        early = public   // (the public list, well signed, served as the early one)
        val c = computer(works); c.check(); assertNull(c.ui.value.trouble); assertTrue("the public one, not the early one" in c.ui.value.earlySaid!!); assertEquals(Kind.UP_TO_DATE, c.ui.value.item("eufiles")!!.kind)
        early = null; c.check(); assertTrue(c.ui.value.earlySaid!!.startsWith("No early builds are out")); assertNull(c.ui.value.trouble)
        early = list(true, 2026122601, "2026-12-26T10:00:00Z", new); c.check(); assertNull(c.ui.value.earlySaid)
        early = list(true, 2026122601, "2026-12-26T09:00:00Z", new); c.check(); assertTrue("older than one already seen" in c.ui.value.earlySaid!!)
        // an early list in the public one's place: nothing is believed
        public = list(true, 2026122901, "2026-12-29T10:00:00Z", new); c.check(); assertTrue("the early one, not the public one" in c.ui.value.trouble!!)
    }

    @Test fun oneListDoesNotLockTheOtherOut() {
        put("early.on", ByteArray(0)); have(old); val c = computer(works); c.check()
        put("fetch/published.early", "2026-12-26T10:00:00Z".toByteArray()); put("fetch/published", "2026-12-25T10:00:00Z".toByteArray())
        c.tryEarly(false); assertNull("the public list is a day older than the early one, and is read", c.ui.value.trouble)
        public = list(false, 2026122701, "2026-12-27T10:00:00Z", old); c.check(); c.tryEarly(true)
        assertNull(c.ui.value.trouble); assertNull(c.ui.value.earlySaid)
    }
}

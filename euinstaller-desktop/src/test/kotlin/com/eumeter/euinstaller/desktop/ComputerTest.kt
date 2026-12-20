package com.eumeter.euinstaller.desktop

import com.eumeter.euinstaller.core.Family
import com.eumeter.euinstaller.core.Kind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/** The computer's side on a throwaway folder: a list signed with the test's own key, a stand-in for the helper, no internet, no password. */
class ComputerTest {
    private val t = Files.createTempDirectory("euinstaller").toFile()
    @After fun clear() { t.deleteRecursively() }
    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val pem = "-----BEGIN PUBLIC KEY-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(pair.public.encoded) + "\n-----END PUBLIC KEY-----"
    private val deb = "the list's eufiles".toByteArray()
    private fun entry(p: String, sum: String = "a".repeat(64), size: Int = 10, arch: String = "amd64") =
        """{"app":"$p","package":"$p","file":"${p}_1_$arch.deb","size":$size,"sha256":"$sum","built":"2026-12-19T12:00:00Z","version":"1","arch":"$arch"}"""
    private var list = """{"format":1,"published":"2026-12-20T00:00:00Z","release":"r","base":"https://example.invalid/","commit":"abc1234","phone":[],"computer":[
        ${entry("eufiles", Family.sha256(deb), deb.size)},${entry("euview")},${entry("eustudio")},${entry("eubrowser", arch = "all")},${entry("eusafe")},${entry("euruntimeabc")},${entry("eucalendar", arch = "arm64")}]}""".toByteArray()
    private val built = 1_797_681_600_000   // 2026-12-19 12:00 UTC
    private var packages = "eufiles installed 1\neuview installed 0.9\neusafe installed 1\n"

    private fun computer(helper: String = "exit 0") = run {
        val f = File(t, "helper").apply { writeText("#!/bin/sh\necho \"\$@\" >> '$t/asked'\n$helper\n"); setExecutable(true) }
        Computer(Places(state = File(t, "state"), config = File(t, "config"), cache = File(t, "cache"), key = pem, asRoot = listOf(f.path), home = File(t, "home"),
            packages = { packages }, since = { if (it == "eusafe") built + 1000 else built - 1000 }, arch = "amd64",
            get = { url, _ -> if (url.endsWith(".sig")) Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(list); sign() } else list }))
    }
    private fun put(path: String, b: ByteArray) = File(t, "state/$path").apply { parentFile.mkdirs(); writeBytes(b) }

    @Test fun whatThisComputerHasIsSaid() {
        put("current/eufiles.deb", deb); put("public/eufiles", "x".toByteArray())
        File(t, "home/.local/bin").mkdirs(); File(t, "home/.local/bin/eubrowser").writeText("")
        val c = computer(); c.check(); val u = c.ui.value
        assertNull(u.trouble)
        assertEquals(Kind.UP_TO_DATE, u.item("eufiles")!!.kind)
        assertEquals("built after it was put on", Kind.UPDATE, u.item("euview")!!.kind)
        assertEquals(Kind.GET, u.item("eustudio")!!.kind)
        assertEquals("a build of its own, newer than the list's", Kind.NEWER_HERE, u.item("eusafe")!!.kind)
        assertTrue("a copy from the source can take the public build", u.item("eubrowser")!!.run { installed && canExchange && !canRemove })
        assertNull("another kind of computer's", u.item("eucalendar")); assertNull("the shared Java is no app", u.item("euruntimeabc"))
        put("pending/euview.deb", deb); c.look(); assertTrue(c.ui.value.item("euview")!!.whenClosed); assertEquals(0, c.ui.value.updates.size)
    }

    @Test fun aListThatIsNotSignedChangesNothing() {
        val c = computer(); c.check(); val before = c.ui.value.items
        val good = list
        list = String(good).replace("\"r\"", "\"q\"").toByteArray()   // (signed below by another key)
        val other = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val c2 = Computer(Places(state = File(t, "state"), config = File(t, "config2"), cache = File(t, "cache2"), key = pem, home = t, packages = { "" }, since = { 0 }, arch = "amd64",
            get = { url, _ -> if (url.endsWith(".sig")) Signature.getInstance("SHA256withECDSA").run { initSign(other.private); update(list); sign() } else list }))
        c2.check(); assertTrue(c2.ui.value.trouble!!.contains("signature")); assertEquals(0, c2.ui.value.items.size); assertTrue(before.isNotEmpty())
    }

    @Test fun itOpensOnWhatItKnewBefore() {
        val first = computer(); first.known(); assertEquals("nothing known yet", 0, first.ui.value.items.size)
        first.check(); val said = first.ui.value.items
        val again = computer(); again.known()
        assertTrue(said.isNotEmpty()); assertEquals(said, again.ui.value.items); assertFalse(again.ui.value.checking)
        File(t, "config/list.json").appendText(" ")   // (not what was signed)
        val spoilt = computer(); spoilt.known(); assertEquals(0, spoilt.ui.value.items.size)
    }

    @Test fun theHelperIsAskedOnceForAllOfThem() {
        val c = computer("echo 'eu-updates: euview: downloading (1 MB)'; echo 'eu-updates: eustudio: downloading (1 MB)'; echo 'eu-updates: installing…'")
        c.check(); c.install(listOf("euview", "eustudio"))
        assertEquals("get euview eustudio", File(t, "asked").readText().trim()); assertNull(c.ui.value.trouble); assertNull(c.ui.value.now)
    }

    @Test fun whatWentWrongIsSaidInItsWords() {
        var c = computer("exit 126"); c.check(); c.install(listOf("euview")); assertTrue(c.ui.value.trouble!!.contains("password was not given")); assertTrue(c.ui.value.quiet)
        c = computer("echo 'eu-updates: hello'; echo '  euview: NOT INSTALLED. Why: /x'; exit 1"); c.check(); c.install(listOf("euview"))
        assertEquals("euview: NOT INSTALLED. Why: /x", c.ui.value.trouble)
    }

    @Test fun aCopyFromTheSourceIsHandedToThePackage() {
        File(t, "home/.local/bin").mkdirs(); File(t, "home/.local/bin/eubrowser").writeText("")
        val c = computer(); c.check(); c.install(listOf("eubrowser"))
        assertEquals("source", File(t, "home/.local/share/eubrowser/.eusuite-package").readText().trim())
    }

    @Test fun onlyAnInstalledPackageIsTakenOff() {
        val c = computer(); c.check(); c.remove("eustudio"); c.remove("eubrowser"); assertFalse(File(t, "asked").exists())
        c.remove("euview"); assertEquals("remove euview", File(t, "asked").readText().trim())
    }
}

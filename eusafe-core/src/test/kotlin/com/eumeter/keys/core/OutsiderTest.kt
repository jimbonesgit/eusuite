package com.eumeter.keys.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * THE SEALED PAGE (docs/EUSAFE.md §14.11; EUSAFE_FORMAT §20). What eusafe seals is opened here twice: by
 * eusafe's own reading of the format, and by THE PAGE'S OWN SCRIPT run by a real engine's WebCrypto (node, when
 * it is on the machine; the test is skipped, and says so, when it is not). No browser window is opened.
 */
class OutsiderTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun version(title: String, password: String, notes: String = "", urls: List<String> = emptyList()) =
        EntryVersion(Edits.next(null, "aa".repeat(16), "d".repeat(16), 1, 1_800_000_000_000, EntryDraft(title = title, user = "me@example.com", password = password, notes = notes, urls = urls,
            fields = listOf(EntryVersion.Field("PIN", "4711", true), EntryVersion.Field("Branch", "Köln <1>", false))), false), "t")

    private val entries = listOf(version("Bank ✓", "pä\$\$ \"quoted\" \\ <b>", "line one\nline two\n</script><script>alert(1)</script>"), version("Second", "", urls = listOf("https://example.com/a?b=c&d=e")))

    private fun node(page: File, code: String): Pair<Int, String> {
        val script = File(javaClass.getResource("/fixtures/sharing/outsider_open.mjs")!!.toURI())
        val pb = ProcessBuilder(listOf("node", script.path, page.path) + code.split(' '))
        pb.environment().clear(); pb.environment()["PATH"] = "/usr/bin:/bin:/usr/local/bin"
        pb.redirectErrorStream(false)
        val p = pb.start()
        val out = p.inputStream.readBytes().toString(Charsets.UTF_8)
        p.errorStream.readBytes()
        check(p.waitFor(60, java.util.concurrent.TimeUnit.SECONDS))
        return p.exitValue() to out
    }

    private val hasNode: Boolean by lazy { runCatching { ProcessBuilder("node", "--version").start().waitFor() == 0 }.getOrDefault(false) }

    @Test fun aPageOpensWithItsCodeAndWithNothingElse() {
        val made = Outsider.make(entries, "for the plumber", "Ada </script>", 1_900_000_000_000, 1_800_000_000_000, Hard.Seeded(1))
        assertEquals(12, made.code.split(' ').size)
        val got = Outsider.open(made.html, made.code)!!
        assertEquals("for the plumber", got.getString("note"))
        val e = got.getJSONArray("entries")
        assertEquals(2, e.length())
        assertEquals(entries[0].password, e.getJSONObject(0).getString("password")); assertEquals(entries[0].notes, e.getJSONObject(0).getString("notes"))
        assertEquals("4711", e.getJSONObject(0).getJSONArray("fields").getJSONObject(0).getString("value"))
        // typed as people type: capitals, commas, numbers, line breaks
        val typed = made.code.split(' ').mapIndexed { i, w -> "${i + 1}. ${w.replaceFirstChar { it.uppercase() }},\n" }.joinToString(" ")
        assertNotNull(Outsider.open(made.html, typed))
        // one word wrong, one missing, two swapped, none
        val w = made.code.split(' ')
        for (bad in listOf(w.drop(1), w.dropLast(1), listOf(w[1], w[0]) + w.drop(2), w.take(11) + (if (w[11] == "zoo") "zone" else "zoo"), emptyList()))
            assertNull(Outsider.open(made.html, bad.joinToString(" ")))
        // another page's code
        assertNull(Outsider.open(made.html, Outsider.make(entries, "", "", null, 1, Hard.Seeded(2)).code))
        // a code is 128 random bits with BIP39's check, new every time
        val codes = (1..200).map { Outsider.newCode(java.security.SecureRandom()) }.toSet()
        assertEquals(200, codes.size)
        assertTrue(codes.all { c -> c.split(' ').size == 12 && c.split(' ').all { Bip39.indexOf(it) != null } })
    }

    @Test fun thePageAsksNothingOfAnyoneAndHoldsNothingOfTheVault() {
        val template = Outsider::class.java.getResourceAsStream("outsider.html")!!.readBytes().toString(Charsets.UTF_8)
        // the browser is told to fetch nothing, whatever the page says
        assertTrue(template.contains("<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'\">"))
        // and the page says nothing that would: no address, no element or call that loads or sends
        for (bad in listOf("http:", "https:", "//", "src=", "href=", "url(", "@import", "<link", "<img", "<iframe", "<form", "<object", "<embed", "<video", "<audio", "<a ", "fetch(", "XMLHttpRequest",
            "WebSocket", "sendBeacon", "EventSource", "import(", "importScripts", "serviceWorker", "localStorage", "sessionStorage", "indexedDB", "document.cookie", "innerHTML", "outerHTML",
            "insertAdjacentHTML", "document.write", "eval(", "Function(", "location", "window.open", "postMessage"))
            assertFalse("the page has no \"$bad\"", template.replace("// ", "").contains(bad) && bad != "//" || (bad == "//" && Regex("[a-z]//").containsMatchIn(template)))
        val keys = VaultKeys.of(ByteArray(32) { 5 })
        val made = Outsider.make(entries, "note text", "Ada </script><img src=x onerror=alert(1)>", null, 1_800_000_000_000, Hard.Seeded(3))
        // exactly the page's own three script elements end; nothing the sender or an entry says can end one or start another
        assertEquals(2, made.html.split("</script>").size - 1)
        assertEquals(2, made.html.split("<script").size - 1)
        val sealedText = made.html.substringAfter("id=\"sealed\">").substringBefore("</script>")
        assertFalse(sealedText.contains('<') || sealedText.contains('>') || sealedText.contains('&'))
        assertEquals("Ada </script><img src=x onerror=alert(1)>", JSONObject(JSONObject(sealedText).getString("head")).getString("from"))
        // nothing of an entry, the note, the vault or the sharing keys is readable in the file
        for (secret in entries.flatMap { listOf(it.title, it.password, it.user) }.filter { it.isNotEmpty() } + listOf("note text", "4711", keys.keyId, Sharing.b64u(keys.share.ePub), Sharing.b64u(keys.share.xPub)) + made.code.split(' ').filter { it.length > 5 })
            assertFalse("\"$secret\" is not in the page", made.html.substringAfter("id=\"sealed\">").substringBefore("</script>").contains(secret))
        assertFalse(made.html.contains(made.code))
    }

    @Test fun aPageChangedAnywhereInItsSealedPartDoesNotOpen() {
        val made = Outsider.make(entries, "n", "Ada", 1_900_000_000_000, 1_800_000_000_000, Hard.Seeded(4))
        val s = Outsider.sealedOf(made.html)!!
        var n = 0
        val r = Hard.rng(4)
        for (k in listOf("salt", "iv", "box", "head")) {
            val text = s.getString(k)
            for (i in text.indices) {
                if (k == "box" && r.nextInt(6) != 0) continue
                val c = text[i]
                val t = text.substring(0, i) + (if (c == 'A') 'B' else if (c == '1') '2' else if (c == '=') continue else 'A') + text.substring(i + 1)
                val page = Outsider.page(JSONObject(s.toString()).put(k, t))
                // (base64 text whose last character changed only in bits that are not read decodes to the same bytes: that is the same page)
                val same = k != "head" && runCatching { java.util.Base64.getDecoder().decode(t).contentEquals(java.util.Base64.getDecoder().decode(text)) }.getOrDefault(false)
                if (same) continue
                assertNull("$k changed at $i", Outsider.open(page, made.code)); n++
            }
        }
        // "opens until" is in what is authenticated: moved, the page does not open
        val head = JSONObject(s.getString("head")).put("until", 2_000_000_000_000).toString()
        assertNull(Outsider.open(Outsider.page(JSONObject(s.toString()).put("head", head)), made.code))
        assertNull(Outsider.open(Outsider.page(JSONObject(s.toString()).put("v", 2)), made.code))
        assertNull(Outsider.open("<html></html>", made.code)); assertNull(Outsider.open("", made.code))
        Hard.say("OutsiderTest.tamper", "$n changed pages, none opened")
        assertTrue(n > 200)
    }

    @Test fun thePagesOwnScriptOpensItInARealEnginesWebCrypto() {
        Assume.assumeTrue("node is not on this machine: the page's script was not run", hasNode)
        val made = Outsider.make(entries, "for the plumber ✓", "Ada", 1_700_000_000_000 /* long past: the FORMAT opens all the same */, 1_600_000_000_000, Hard.Seeded(5))
        val page = tmp.newFile("sealed.html").also { it.writeText(made.html) }
        val (code, out) = node(page, made.code)
        assertEquals(0, code)
        assertEquals(VaultReader.canon(Outsider.open(made.html, made.code)), VaultReader.canon(JSONObject(out)))
        assertEquals(entries[0].password, JSONObject(out).getJSONArray("entries").getJSONObject(0).getString("password"))
        // typed loosely
        assertEquals(0, node(page, made.code.uppercase().replace(" ", ",  ")).first)
        // a wrong word; a changed box; a changed head; a changed salt: the engine refuses each
        val w = made.code.split(' ')
        assertEquals(3, node(page, (w.dropLast(1) + (if (w[11] == "zoo") "zone" else "zoo")).joinToString(" ")).first)
        val s = Outsider.sealedOf(made.html)!!
        fun changed(k: String, f: (String) -> String) = tmp.newFile().also { it.writeText(Outsider.page(JSONObject(s.toString()).put(k, f(s.getString(k))))) }
        assertEquals(3, node(changed("box") { b -> b.replaceRange(40, 41, if (b[40] == 'A') "B" else "A") }, made.code).first)
        assertEquals(3, node(changed("head") { it.replace("1700000000000", "2700000000000") }, made.code).first)
        assertEquals(3, node(changed("salt") { b -> b.replaceRange(3, 4, if (b[3] == 'A') "B" else "A") }, made.code).first)
        // the vector the other implementation sealed (Python), opened by the page's script
        val o = JSONObject(File(File(javaClass.getResource("/fixtures/sharing/vectors.json")!!.toURI()).parentFile, "vectors.json").readText()).getJSONObject("outsider")
        val fixture = tmp.newFile().also { it.writeText(Outsider.page(JSONObject().put("kind", "eusafe-outsider").put("v", 1).put("salt", o.getString("salt")).put("iv", o.getString("iv")).put("box", o.getString("box")).put("head", o.getString("head")))) }
        val (c2, out2) = node(fixture, o.getString("code"))
        assertEquals(0, c2); assertEquals(VaultReader.canon(JSONObject(o.getString("plain"))), VaultReader.canon(JSONObject(out2)))
        Hard.say("OutsiderTest.node", "the page's script ran in node " + ProcessBuilder("node", "--version").start().inputStream.readBytes().toString(Charsets.UTF_8).trim() + ": 3 opened, 4 refused")
    }
}

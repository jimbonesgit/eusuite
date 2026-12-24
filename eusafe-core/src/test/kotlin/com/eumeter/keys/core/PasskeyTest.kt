package com.eumeter.keys.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * PASSKEYS (docs/EUSAFE.md §14.10): where one may be used, what is kept, and how it behaves in a vault:
 * through a sealed line, taken off and put back, on two devices, through an export and back, from another
 * manager's file. The bytes a site is handed are PasskeyVectorsTest's; hostile input is PasskeyFuzzTest's.
 */
class PasskeyTest {
    @get:Rule val tmp = TemporaryFolder()

    private val entropy = ByteArray(32) { (it * 5 + 1).toByte() }
    private fun keys() = VaultKeys.of(entropy)
    private var now = 1_800_000_000_000L

    private fun open(local: File, folder: File?, device: String = "aaaa000000000001", seed: Long = 1): VaultSession =
        VaultSession(keys(), device, FileFolder(local), folder?.let { FileFolder(it) }, { now++ }, Hard.Seeded(seed)).also { it.refresh() }

    private fun session(name: String = "v") = tmp.newFolder(name).let { open(File(it, "local"), File(it, "sync/eulock")) }

    private fun make(rp: String = "example.com", user: String = "anna", uv: Boolean = true) =
        Passkeys.make(rp, "Example", byteArrayOf(1, 2, 3), user, "Anna", uv, backedUp = true, now = now, random = Hard.Seeded(now))

    private fun origin(url: String) = Passkeys.origin(url)
    private fun may(page: String, rpId: String) = origin(page)?.let { Passkeys.refusal(it, rpId) == null } ?: false

    // ---- where a passkey may be used ---------------------------------------------------------

    @Test fun aPasskeyIsForItsSiteAndTheHostsUnderItAndNoOther() {
        assertTrue(may("https://example.com/login", "example.com"))
        assertTrue(may("https://login.example.com", "example.com"))
        assertTrue(may("https://a.b.login.example.com:8443/x?y#z", "example.com"))
        assertTrue(may("https://login.example.co.uk", "example.co.uk"))
        assertTrue("its own host, whatever it is", may("https://login.example.com", "login.example.com"))
        // the other way round is never allowed: a passkey for a subdomain says nothing on its parent or its sibling
        assertFalse(may("https://example.com", "login.example.com"))
        assertFalse(may("https://other.example.com", "login.example.com"))
        // (the looser rule for passwords allows exactly this; it is not the rule here)
        val saved = EntryVersion(JSONObject().put("uid", "u").put("dev", "d").put("seq", 1).put("at", 1).put("urls", org.json.JSONArray(listOf("https://login.example.com"))), "t")
        assertTrue("Matching's rule offers a subdomain's login on its parent", Matching.matches(saved, "https://example.com", null))
    }

    @Test fun lookAlikesAndSharedEndingsAreOtherSites() {
        for ((page, rp) in listOf(
            "https://example.com.evil.net" to "example.com", "https://evilexample.com" to "example.com", "https://example.com" to "ample.com",
            "https://example.co.uk" to "co.uk", "https://a.example.co.uk" to "co.uk", "https://example.com" to "com", "https://someone.github.io" to "github.io",
            "https://a.someone.github.io" to "github.io", "https://x.blogspot.com" to "blogspot.com", "https://site.pages.dev" to "pages.dev",
            "https://bucket.s3.amazonaws.com" to "s3.amazonaws.com", "https://a.b.kawasaki.jp" to "kawasaki.jp", "https://x.ck" to "ck", "https://a.x.ck" to "x.ck", "https://a.x.kawasaki.jp" to "x.kawasaki.jp",
            "https://example.com" to "example.org", "https://example.com" to "", "https://example.com" to "example.com.", "https://example.com" to ".example.com",
            "https://example.com" to "EXAMPLE.COM", "https://example.com" to "example.com/", "https://example.com" to "https://example.com",
            "https://example.com" to "exa mple.com", "https://xn--exmple-cua.com" to "example.com",
        )) assertFalse("$page may not use a passkey for \"$rp\"", may(page, rp))
        // what the list does NOT call a shared ending is one site, as it is to every browser: said, not hidden
        assertTrue("limit: wordpress.com is not on the list, so its subdomains may use its passkeys", may("https://anyone.wordpress.com", "wordpress.com"))
        assertTrue("an exception in the list: www.ck is a site", may("https://a.www.ck", "www.ck"))
        assertTrue("and city.kawasaki.jp is one", may("https://a.city.kawasaki.jp", "city.kawasaki.jp"))
    }

    @Test fun onlyAnHttpsPageAndNeverANumberAddress() {
        for (page in listOf("http://example.com", "ftp://example.com", "example.com", "//example.com", "https://", "https://user@example.com", "https://user:pw@example.com",
            "https://example.com@evil.net", "https://[::1]", "https://exa mple.com", "https://example.com:", "https://example.com:0", "https://example.com:65536",
            "https://example.com:8a", "https://example.com.", "https://.example.com", "https://ex..ample.com", "javascript:alert(1)", "data:text/html,x", "file:///etc/passwd",
            "about:blank", "blob:https://example.com/1", "https:\\\\example.com", "https://example.com\\@evil.net", " https://example.com", "https://EXAMPLE.com\n.evil.net"))
            assertNull("\"$page\" is no page a passkey is used on", origin(page)?.takeIf { Passkeys.refusal(it, it.host) == null && it.host != "example.com" })
        assertNull(origin("http://example.com"))
        assertNull(origin("https://user@example.com"))
        assertNull(origin("https://example.com."))
        assertNull(origin("https://example.com\\@evil.net"))
        assertEquals("https://example.com", origin("https://EXAMPLE.com/a?b#c")!!.text)
        assertEquals("the scheme's own port is not said", "https://example.com", origin("https://example.com:443")!!.text)
        assertEquals("https://example.com:8443", origin("https://example.com:8443/")!!.text)
        assertEquals("this very machine, as browsers allow", "http://localhost:8080", origin("http://localhost:8080/x")!!.text)
        assertNull("but no other host over http", origin("http://pay.localhost"))
        assertFalse("a number address is no site's id", may("https://192.168.0.1", "192.168.0.1"))
        assertFalse(may("https://10.0.0.1", "0.1"))
        assertFalse(Passkeys.isRpId("127.0.0.1"))
    }

    /** The rule against a second statement of it, written another way, on generated pages and ids. */
    @Test fun theRuleAgainstItsSecondStatementOnGeneratedPairs() {
        val labels = listOf("example", "login", "www", "a", "b", "evil", "com", "co", "uk", "github", "io", "someone", "net", "org", "ck", "x", "kawasaki", "jp", "city",
            "blogspot", "pages", "dev", "s3", "amazonaws", "wordpress", "xn--55qx5d", "cn", "localhost", "1", "23")
        var pairs = 0L; var allowed = 0L
        Hard.seeds("passkey/site rule", 4_000, 2_000) { seed ->
            val r = Hard.rng(seed)
            fun host() = (0..r.nextInt(5)).joinToString(".") { labels[r.nextInt(labels.size)] }
            repeat(200) {
                val h = host()
                // an id made to be near the host: the host, an ending of it, a neighbour, or another host
                val rp = when (r.nextInt(5)) { 0 -> h; 1, 2 -> h.split(".").let { l -> l.drop(r.nextInt(l.size)).joinToString(".") }; 3 -> labels[r.nextInt(labels.size)] + "." + h.substringAfter(".", h); else -> host() }
                val o = Passkeys.origin("https://$h") ?: return@repeat
                val got = Passkeys.refusal(o, rp) == null
                // the second statement: the id is the host, or is the host's registrable domain or a name under it
                val numbers = h.split(".").last().all { it.isDigit() } || rp.split(".").last().all { it.isDigit() }
                val mine = Psl.registrable(h)
                val want = !numbers && (h == rp || (h.endsWith(".$rp") && mine != null && (rp == mine || rp.endsWith(".$mine"))))
                assertEquals("https://$h with the id \"$rp\"", want, got)
                pairs++; if (got) allowed++
            }
        }
        Hard.say("passkey/site rule", "$pairs pairs, $allowed of them allowed")
        assertTrue("the generator makes both kinds", allowed > 100 && pairs - allowed > 100)
    }

    // ---- kept in a vault -----------------------------------------------------------------------

    @Test fun aPasskeyIsKeptWithItsLoginThroughASealedLineAndSigns() {
        val s = session()
        val login = s.save(null, EntryDraft(title = "Example", user = "Anna", password = "pw", urls = listOf("https://www.example.com/login")))
        val made = make()
        assertEquals("the one login for this site and this name is its home", login, Passkeys.home(s.state, "example.com", "anna")?.uid)
        s.addPasskey(login, made.passkey)
        // read again from the files alone
        val t = open(File(tmp.root, "v/local"), null, seed = 9)
        val h = t.state.entry(login)!!
        assertEquals(1, h.passkeys.size)
        val p = h.passkeys.single()
        assertEquals("example.com", p.rpId); assertEquals("anna", p.userName); assertEquals("Anna", p.displayName); assertEquals(Passkeys.ES256, p.alg)
        assertTrue(p.usable && p.discoverable && p.created > 0 && p.used == 0L)
        assertEquals("the login is still the login", "pw", h.current.password)
        assertEquals(listOf(login), Passkeys.forSite(t.state, "example.com").map { it.entry.uid })
        assertTrue("for exactly its id", Passkeys.forSite(t.state, "www.example.com").isEmpty() && Passkeys.forSite(t.state, "com").isEmpty())
        assertEquals("named by the site: found by its id", 1, Passkeys.forSite(t.state, "example.com", listOf(p.id)).size)
        assertTrue("another id named: not offered", Passkeys.forSite(t.state, "example.com", listOf(Passkeys.b64(ByteArray(32)))).isEmpty())
        // it signs, and the signature is that key's
        val hash = Passkeys.sha256(Passkeys.clientData(Passkeys.TYPE_GET, ByteArray(32) { 7 }, "https://example.com"))
        val signed = Passkeys.sign(p, hash, uv = false, backedUp = true)!!
        val pub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(made.spki))
        assertTrue(Signature.getInstance("SHA256withECDSA").apply { initVerify(pub); update(signed.authData); update(hash) }.verify(signed.signature))
        assertEquals("the counter is 0, always", listOf<Byte>(0, 0, 0, 0), signed.authData.toList().subList(33, 37))
        assertEquals("present, not verified, made to sync, backed up", 0x01 or 0x08 or 0x10, signed.authData[32].toInt())
        assertEquals("verified only when told so", 0x01 or 0x04 or 0x08, Passkeys.sign(p, hash, uv = true, backedUp = false)!!.authData[32].toInt())
        assertNull("a hash that is no hash is not signed", Passkeys.sign(p, ByteArray(31), true, true))
    }

    @Test fun aSiteWithNoLoginGetsOneOfItsOwnAndNeverSomeoneElses() {
        val s = session()
        val other = s.save(null, EntryDraft(title = "Example", user = "bob", password = "pw", urls = listOf("https://example.com")))
        s.save(null, EntryDraft(title = "Elsewhere", user = "anna", password = "pw", urls = listOf("https://example.org")))
        assertNull("another name on this site, this name on another site: neither is its home", Passkeys.home(s.state, "example.com", "anna"))
        val made = make()
        val uid = s.addPasskey(null, made.passkey, Passkeys.newLogin("example.com", "Example Ltd", "anna"))
        val h = s.state.entry(uid)!!
        assertTrue(uid != other)
        assertEquals("login", h.current.kind); assertEquals("Example Ltd", h.current.title); assertEquals("anna", h.current.user)
        assertEquals(listOf("https://example.com"), h.current.urls); assertEquals("", h.current.password)
        assertEquals("one version: the login and its passkey are kept together or not at all", 1, h.versions.size)
        assertTrue("a login with no password is not a weak password", Health.report(s.state, now).weak.none { it.entry.uid == uid })
        // two logins for the same site and name: nothing is guessed
        s.save(null, EntryDraft(title = "Twin", user = "ANNA", password = "x", urls = listOf("https://login.example.com")))
        assertNull(Passkeys.home(s.state, "example.com", "anna"))
        assertNull("no name, no home", Passkeys.home(s.state, "example.com", " "))
    }

    @Test fun takenOffItStaysInTheHistoryAndIsPutBackAndTheEntryCanBeEditedMeanwhile() {
        val s = session()
        val uid = s.addPasskey(null, make().passkey, Passkeys.newLogin("example.com", "", "anna"))
        val id = s.state.entry(uid)!!.passkeys.single().id
        s.save(uid, EntryDraft.of(s.state.entry(uid)!!.current).copy(password = "now it has one"))
        assertEquals("an edit of the login leaves its passkey", listOf(id), s.state.entry(uid)!!.passkeys.map { it.id })
        s.mark(uid) { it.copy(favourite = true) }
        s.restore(s.state.entry(uid)!!.versions.first())
        assertEquals("so do a mark and an older version put back", listOf(id), s.state.entry(uid)!!.passkeys.map { it.id })
        s.removePasskey(uid, id)
        val h = s.state.entry(uid)!!
        assertTrue(h.passkeys.isEmpty()); assertEquals(listOf(id), h.passkeySet.removed.map { it.id })
        assertTrue("taken off, it signs nowhere", Passkeys.forSite(s.state, "example.com").isEmpty())
        s.save(uid, EntryDraft.of(h.current).copy(notes = "edited while it was off"))
        assertTrue("an edit does not bring it back", s.state.entry(uid)!!.passkeys.isEmpty())
        s.putBackPasskey(uid, id)
        val back = s.state.entry(uid)!!.passkeys.single()
        assertEquals(id, back.id); assertNotNull("with its key", back.privateKey())
        assertEquals("edited while it was off", s.state.entry(uid)!!.current.notes)
        // deleted and archived entries offer nothing; put back, they do again
        s.delete(uid); assertTrue(Passkeys.forSite(s.state, "example.com").isEmpty())
        s.undelete(uid); assertEquals(1, Passkeys.forSite(s.state, "example.com").size)
        s.mark(uid) { it.copy(archived = true) }; assertTrue(Passkeys.forSite(s.state, "example.com").isEmpty())
        s.mark(uid) { it.copy(archived = false) }; assertEquals(1, Passkeys.forSite(s.state, "example.com").size)
    }

    @Test fun lastUsedIsWrittenAtMostOnceADay() {
        val s = session()
        val uid = s.addPasskey(null, make().passkey, Passkeys.newLogin("example.com", "", "anna"))
        val id = s.state.entry(uid)!!.passkeys.single().id
        s.usedPasskey(uid, id)
        val first = s.state.entry(uid)!!.passkeys.single().used
        assertTrue(first > 0)
        val versions = s.state.versionCount
        repeat(5) { now += 3_600_000; s.usedPasskey(uid, id) }
        assertEquals("five sign-ins in five hours write nothing", versions, s.state.versionCount)
        now += Passkeys.USED_STEP_MS
        s.usedPasskey(uid, id)
        assertEquals(versions + 1, s.state.versionCount)
        assertTrue(s.state.entry(uid)!!.passkeys.single().used > first)
        assertNotNull("and it is still the same key", s.state.entry(uid)!!.passkeys.single().privateKey())
    }

    @Test fun anAppIsLetUseAPasskeyOnlyByNameAndSigningCertificate() {
        val p = make().passkey
        val cert = "ab".repeat(32)
        assertFalse(p.allows("com.example.app", cert))
        val q = Passkeys.withApp(p, "com.example.app", cert.uppercase())
        assertTrue(q.allows("com.example.app", cert))
        assertFalse("the same name signed by another", q.allows("com.example.app", "cd".repeat(32)))
        assertFalse("another name with that certificate", q.allows("com.example.other", cert))
        assertTrue("said once", Passkeys.withApp(q, "com.example.app", cert) === q)
    }

    /** What the whole-entry rule alone would lose: a passkey made on one device while the login is changed on another. */
    @Test fun madeOnOneDeviceWhileTheLoginChangesOnAnotherItIsOnBoth() {
        val root = tmp.newFolder("two")
        val folder = File(root, "sync/eulock")
        val a = open(File(root, "a"), folder, "aaaa000000000001", 1)
        val uid = a.save(null, EntryDraft(title = "Example", user = "anna", password = "one", urls = listOf("https://example.com")))
        val b = open(File(root, "b"), folder, "bbbb000000000002", 2)
        // neither sees the other's next change: A makes the passkey, then B (later by the clock) changes the password
        val madeA = make()
        a.addPasskey(uid, madeA.passkey)
        now += 5_000
        val bLocalOnly = VaultSession(keys(), "bbbb000000000002", FileFolder(File(root, "b")), null, { now++ }, Hard.Seeded(3)).also { it.refresh() }
        bLocalOnly.save(uid, EntryDraft.of(bLocalOnly.state.entry(uid)!!.current).copy(password = "two"))
        val b2 = open(File(root, "b"), folder, "bbbb000000000002", 4)
        a.refresh()
        for ((name, s) in listOf("A" to a, "B" to b2)) {
            val h = s.state.entry(uid)!!
            assertEquals("$name: the later version is the entry", "two", h.current.password)
            assertEquals("$name: and the passkey made meanwhile is on it", listOf(madeA.passkey.id), h.passkeys.map { it.id })
        }
        assertFalse("(the entry's own newest line does not carry it: the set is every version's word together)", b2.state.entry(uid)!!.current.json.has("passkeys"))
        // and taking it off on one device wins over the other's older statement of it, whichever version is newest
        b2.removePasskey(uid, madeA.passkey.id)
        now += 5_000
        a.save(uid, EntryDraft.of(a.state.entry(uid)!!.current).copy(notes = "A edits, having seen nothing"))
        a.refresh(); b2.refresh(); a.refresh()
        for (s in listOf(a, b2)) { assertTrue(s.state.entry(uid)!!.passkeys.isEmpty()); assertEquals(1, s.state.entry(uid)!!.passkeySet.removed.size) }
        assertEquals(Hard.fingerprint(a.state), Hard.fingerprint(b2.state))
        Unit.also { b.lock() }
    }

    /** Seeded runs of two and three devices doing everything to passkeys, the folder delivered now and then; at rest they agree. */
    @Test fun devicesAgreeAboutPasskeysAtRest() {
        var runs = 0
        Hard.seeds("passkey/devices", 5_000, 40) { seed ->
            val r = Hard.rng(seed)
            val root = File(tmp.root, "run$seed").also { it.mkdirs() }
            val n = 2 + r.nextInt(2)
            val replicas = (0 until n).map { File(root, "replica$it/eulock") }
            val ids = (0 until n).map { "%016x".format(0x2000L + it) }
            var t = 1_800_000_000_000L
            val skew = (0 until n).map { listOf(0L, 0L, 90_000L, -3_600_000L)[r.nextInt(4)] }
            fun open(i: Int) = VaultSession(keys(), ids[i], FileFolder(File(root, "local$i")), FileFolder(replicas[i]), { t + skew[i] }, Hard.Seeded(seed * 7 + i + r.nextInt(1000))).also { it.refresh() }
            val s = (0 until n).map { open(it) }.toMutableList()
            fun deliver(from: Int, to: Int) {
                val f = File(replicas[from], "vault/${ids[from]}.eulock")
                if (f.isFile) { File(replicas[to], "vault").mkdirs(); f.copyTo(File(replicas[to], "vault/${f.name}"), overwrite = true) }
            }
            val first = s[0].save(null, EntryDraft(title = "Site", user = "anna", password = "p", urls = listOf("https://example.com")))
            for (i in 1 until n) { deliver(0, i); s[i].refresh() }
            val everAdded = LinkedHashSet<String>(); val everRemoved = HashSet<String>()
            repeat(60) {
                t += listOf(0L, 1L, 1L, 500L, 86_400_000L)[r.nextInt(5)]
                val i = r.nextInt(n); val v = s[i]
                val h = v.state.entry(first) ?: return@repeat
                when (r.nextInt(9)) {
                    0, 1 -> Passkeys.make("example.com", "Site", byteArrayOf(r.nextInt(100).toByte()), "anna", "", r.nextBoolean(), true, t, Hard.Seeded(seed * 1000 + it)).let { m -> v.addPasskey(first, m.passkey); everAdded += m.passkey.id }
                    2 -> h.passkeys.randomOrNull(kotlin.random.Random(r.nextLong()))?.let { p -> v.removePasskey(first, p.id); everRemoved += p.id }
                    3 -> h.passkeySet.removed.firstOrNull()?.let { p -> v.putBackPasskey(first, p.id) }
                    4 -> h.passkeys.firstOrNull()?.let { p -> v.usedPasskey(first, p.id) }
                    5 -> v.save(first, EntryDraft.of(h.current).copy(password = "p${r.nextInt(999)}"))
                    6 -> if (r.nextBoolean()) v.restore(h.versions[r.nextInt(h.versions.size)]) else v.mark(first) { m -> m.copy(favourite = !m.favourite) }
                    7 -> s[i] = open(i)
                    else -> { val to = (i + 1 + r.nextInt(n - 1)) % n; deliver(i, to); s[to].refresh() }
                }
            }
            repeat(2) { for (i in 0 until n) for (j in 0 until n) if (i != j) deliver(i, j); s.forEach { it.refresh() } }
            val shown = s.map { v -> v.state.entry(first)!!.let { h -> h.passkeys.map { it.id } to h.passkeySet.removed.map { it.id } } }
            assertTrue("every device shows the same passkeys, on and off: $shown", shown.all { it == shown[0] })
            assertEquals("and the same vault", 1, s.map { Hard.fingerprint(it.state) }.toSet().size)
            val (on, off) = shown[0]
            assertEquals("every passkey ever made is on the entry or among those taken off, once", everAdded.toSet(), (on + off).toSet())
            assertEquals(on.size + off.size, (on + off).toSet().size)
            assertTrue("one never taken off by anyone is on it", (everAdded - everRemoved).all { it in on })
            for (id in on) assertNotNull(s[0].state.entry(first)!!.passkeys.first { it.id == id }.privateKey())
            runs++
        }
        assertTrue(runs >= 40)
    }

    @Test fun anEusafeFromBeforePasskeysCarriesThemThroughItsEdits() {
        val s = session()
        val uid = s.addPasskey(null, make().passkey, Passkeys.newLogin("example.com", "", "anna"))
        val before = s.state.entry(uid)!!
        // an older eusafe's edit: the next version made from the last one's JSON, knowing nothing of "passkeys"
        val old = Edits.next(before.current, uid, "cccc000000000003", 1, now + 10, EntryDraft.of(before.current).copy(password = "changed by an older eusafe"), false)
        assertEquals("the array is carried as it stood", VaultReader.canon(before.current.json.getJSONArray("passkeys")), VaultReader.canon(old.getJSONArray("passkeys")))
        val line = Seal.seal(keys(), old.toString().toByteArray(), Hard.Seeded(5))
        File(tmp.root, "v/sync/eulock/vault/cccc000000000003.eulock").writeText(line + "\n")
        s.refresh()
        val h = s.state.entry(uid)!!
        assertEquals("changed by an older eusafe", h.current.password)
        assertEquals(before.passkeys.single().id, h.passkeys.single().id)
        assertNotNull(h.passkeys.single().privateKey())
    }

    // ---- out and in ----------------------------------------------------------------------------

    @Test fun theSealedExportCarriesPasskeysAndNothingElseDoes() {
        val s = session()
        val made = make()
        val uid = s.save(null, EntryDraft(title = "Example", user = "anna", password = "pw", urls = listOf("https://example.com")))
        s.addPasskey(uid, made.passkey)
        val gone = s.addPasskey(uid, make("example.com", "second").passkey).let { s.state.entry(uid)!!.passkeys.last().id }
        s.removePasskey(uid, gone)
        val key = s.state.entry(uid)!!.passkeys.single().json.getString("key")
        val csv = Export.csv(s.state.kept.map { it.current })
        assertFalse("the CSV has no passkey and no key", csv.contains(key) || csv.contains(made.passkey.id) || csv.contains("passkey", ignoreCase = true))
        val pass = "an export passphrase".toCharArray()
        val sealed = Export.sealed(s.state.entries, pass, now, Hard.Seeded(4), Hard.LIGHT)
        assertFalse("sealed: the key is not readable in the file", sealed.contains(key))
        val batch = Export.openSealed(sealed, pass)!!
        assertEquals("one passkey: the one taken off is not exported", listOf(made.passkey.id), batch.items.single().passkeys.map { it.id })
        // into another vault
        val other = tmp.newFolder("other").let { VaultSession(VaultKeys.of(ByteArray(32) { 9 }), "dddd000000000004", FileFolder(File(it, "local")), null, { now++ }, Hard.Seeded(6)).also { v -> v.refresh() } }
        other.importItems(batch.items, from = "eusafe export", strangers = true)
        val h = other.state.live.single()
        assertEquals(made.passkey.id, h.passkeys.single().id)
        assertEquals(key, h.passkeys.single().json.getString("key"))
        assertEquals("the same file again changes nothing", 0, other.importItems(batch.items, from = "eusafe export", strangers = true).let { it.added + it.updated })
        // into the vault it came from: nothing
        val r = s.importItems(batch.items, from = "eusafe export", strangers = true)
        assertEquals(0, r.added + r.updated)
        // an import that brought a passkey to an entry already there is undone with it
        val third = make("example.com", "third")
        val plus = Import.Item(batch.items.single().sourceKey, batch.items.single().draft.copy(notes = "changed in the file"), category = "Login", passkeys = batch.items.single().passkeys + third.passkey)
        val rep = other.importItems(listOf(plus), from = "eusafe export", strangers = true)
        assertEquals(1, rep.updated); assertEquals(2, other.state.live.single().passkeys.size)
        other.undoImport(rep.id!!)
        assertEquals("undone: what it said before, and the passkey it brought taken off again", listOf(made.passkey.id), other.state.live.single().passkeys.map { it.id })
        assertEquals(listOf(third.passkey.id), other.state.live.single().passkeySet.removed.map { it.id })
    }

    @Test fun bitwardensPasskeysComeOverWhenTheyAreWhatEusafeKeeps() {
        val dir = File("src/test/resources/fixtures/passkeys")
        val want = JSONObject(File(dir, "vectors.json").readText()).getJSONObject("bitwarden")
        val batch = Import.read("bitwarden-passkeys.json") { File(dir, "bitwarden-passkeys.json").inputStream() }
        val brought = want.getJSONArray("brought")
        assertEquals(brought.length(), batch.items.sumOf { it.passkeys.size })
        for (i in 0 until brought.length()) {
            val w = brought.getJSONObject(i)
            val item = batch.items.single { it.draft.title == w.getString("entry") }
            val p = item.passkeys.single()
            assertEquals(w.getString("credentialId"), p.id); assertEquals(w.getString("rpId"), p.rpId); assertEquals(w.getString("userHandle"), p.userHandle)
            assertEquals(w.getBoolean("discoverable"), p.discoverable); assertTrue(p.created > 0 && p.usable)
            // the key that came is the key the other implementation made: its signature verifies under that public key
            val hash = Passkeys.sha256("x".toByteArray())
            val signed = Passkeys.sign(p, hash, false, false)!!
            val pub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(hex(w.getString("spki"))))
            assertTrue(Signature.getInstance("SHA256withECDSA").apply { initVerify(pub); update(signed.authData); update(hash) }.verify(signed.signature))
        }
        val warning = batch.warnings.single { it.startsWith("Passkeys") }
        for (name in want.getJSONArray("named").let { a -> List(a.length()) { a.getString(it) } }) assertTrue("\"$name\" is named among those that cannot come: $warning", warning.contains(name))
        assertFalse("one that came whole is not named", warning.contains("Shop") || warning.contains("Only a passkey"))
        assertTrue(batch.left.any { it.contains("3 passkeys come over") })
        // into a vault, again, and on a second look
        val s = session("bw")
        val plan = s.planImport(batch.items)
        assertTrue(plan.all { it.doing == VaultSession.Doing.NEW })
        s.importItems(batch.items, from = "Bitwarden", strangers = true)
        assertEquals(3, Passkeys.all(s.state).size)
        assertEquals("a login that only had a passkey is a login with no password", "", s.state.live.single { it.current.title == "Only a passkey" }.current.password)
        assertEquals(0, s.importItems(batch.items, from = "Bitwarden", strangers = true).let { it.added + it.updated })
        // a passkey the person took off here is not brought back by the same file
        val shop = s.state.live.single { it.current.title == "Shop" }
        s.removePasskey(shop.uid, shop.passkeys.single().id)
        assertEquals(0, s.importItems(batch.items, from = "Bitwarden", strangers = true).let { it.added + it.updated })
        assertTrue(s.state.entry(shop.uid)!!.passkeys.isEmpty())
    }

    /**
     * WHAT A SITE READS OF A PASSKEY'S MAKING, byte for byte (WebAuthn Level 3 §6.1 authenticator data, §6.5.1 attested
     * credential data, §8.7 attestation "none"): the site id's hash, the flags, a counter of 0, eusafe's own model
     * (2026-12-23; sixteen zeros before, which a large site read as another maker's), the id's length, the id, the key.
     */
    @Test fun theMakingSaysEusafesOwnModelAndVerifiedOnlyWhenToldSo() {
        assertEquals("0b200d29-d2bb-435e-9238-e37db822e0dd", Passkeys.AAGUID_TEXT)
        assertEquals("0b200d29d2bb435e9238e37db822e0dd", Passkeys.AAGUID.joinToString("") { "%02x".format(it) })
        Passkeys.AAGUID.fill(9); assertEquals("a reader cannot change it for the next", 0x0b, Passkeys.AAGUID[0].toInt())
        assertFalse("not the zeros of before", Passkeys.AAGUID.all { it == 0.toByte() })
        for (uv in listOf(true, false)) for (backed in listOf(true, false)) {
            val m = Passkeys.make("example.com", "Example", byteArrayOf(1, 2, 3), "anna", "Anna", uv, backed, 5L)
            val a = m.authData
            assertTrue(Passkeys.sha256("example.com".toByteArray()).contentEquals(a.copyOfRange(0, 32)))
            assertEquals(0x01 or (if (uv) 0x04 else 0) or 0x08 or (if (backed) 0x10 else 0) or 0x40, a[32].toInt() and 0xff)
            assertTrue("the counter is 0", a.copyOfRange(33, 37).all { it == 0.toByte() })
            assertTrue(Passkeys.AAGUID.contentEquals(a.copyOfRange(37, 53)))
            assertEquals(0, a[53].toInt()); assertEquals(Passkeys.ID_BYTES, a[54].toInt())
            assertTrue(Passkeys.unb64(m.passkey.id)!!.contentEquals(a.copyOfRange(55, 55 + Passkeys.ID_BYTES)))
            assertTrue(m.cose.contentEquals(a.copyOfRange(55 + Passkeys.ID_BYTES, a.size))); assertEquals(77, m.cose.size)
            // attestation "none": {"fmt": "none", "attStmt": {}, "authData": …} in canonical CBOR, and nothing else
            val att = m.attestationObject
            val head = hex("a363666d74646e6f6e656761747453746d74a068617574684461746158") + byteArrayOf(a.size.toByte())
            assertTrue(head.contentEquals(att.copyOfRange(0, head.size))); assertTrue(a.contentEquals(att.copyOfRange(head.size, att.size)))
            // eusafe remembers whether the site was told "verified" at the making, and says nothing when it was not
            assertEquals(uv, m.passkey.madeVerified); assertEquals(uv, m.passkey.json.has("uv"))
        }
    }

    /** A passkey made before eusafe had a model of its own (zeros in what the site keeps, no "uv" in what eusafe keeps) signs as before: a sign-in carries neither. */
    @Test fun aPasskeyFromBeforeSignsAsBefore() {
        val m = make(uv = false)
        val old = Passkey(JSONObject(m.passkey.json.toString()).also { it.remove("uv") })
        assertTrue(old.usable); assertFalse(old.madeVerified)
        val hash = Passkeys.sha256("client data".toByteArray())
        for (uv in listOf(false, true)) {
            val s = Passkeys.sign(old, hash, uv, backedUp = true)!!
            assertEquals("a sign-in is the site's hash, the flags and the counter: no model in it", 37, s.authData.size)
            assertEquals(0x01 or (if (uv) 0x04 else 0) or 0x08 or 0x10, s.authData[32].toInt() and 0xff)
            val pub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(m.spki))
            assertTrue(Signature.getInstance("SHA256withECDSA").apply { initVerify(pub); update(s.authData); update(hash) }.verify(s.signature))
        }
    }

    @Test fun whatIsPrintedOfAPasskeyIsNeverItsKey() {
        val m = make()
        val key = m.passkey.json.getString("key")
        assertFalse(m.passkey.toString().contains(key))
        assertFalse("${listOf(m.passkey)} ${Passkeys.Held(EntryHistory("u", emptyList()), m.passkey)}".contains(key))
    }

    @Test fun theSuffixListIsTheOneCarriedAndReadsAsTheListsOwnRulesSay() {
        assertEquals("com", Psl.publicSuffix("example.com")); assertEquals("example.com", Psl.registrable("www.example.com"))
        assertEquals("co.uk", Psl.publicSuffix("a.b.example.co.uk")); assertEquals("example.co.uk", Psl.registrable("a.b.example.co.uk"))
        assertNull(Psl.registrable("co.uk")); assertNull(Psl.registrable("com"))
        assertEquals("a wildcard", "x.ck", Psl.publicSuffix("a.x.ck")); assertEquals("its exception", "ck", Psl.publicSuffix("www.ck")); assertEquals("www.ck", Psl.registrable("a.www.ck"))
        assertEquals("no rule: the last label", "unknowntld", Psl.publicSuffix("example.unknowntld"))
        assertEquals("a name in another alphabet, in the form browsers hand on", "xn--55qx5d.cn", Psl.publicSuffix("shishi.xn--55qx5d.cn"))
        for (bad in listOf("", ".", "a..b", ".a", "a.", "A.com", "a b.com", "-a.com", "a-.com", "a".repeat(64) + ".com", "ü.com", "a_b.com")) assertNull("\"$bad\" is no host name", Psl.publicSuffix(bad))
        assertTrue(Psl.size > 9_000)
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
}

/** The phone's side of passkeys that needs no phone (docs/EUSAFE.md §14.10): the request and answer texts, and who is asking. */
class PasskeyWireTest {
    private val ch = Passkeys.b64(ByteArray(32) { it.toByte() })
    private fun create(rp: String = "example.com", user: String = "AQID", extra: String = "") =
        """{"rp":{"id":"$rp","name":"Example‮ Ltd"},"user":{"id":"$user","name":"anna","displayName":"Anna"},"challenge":"$ch","pubKeyCredParams":[{"type":"public-key","alg":-7},{"type":"public-key","alg":-257},{"type":"other","alg":-8}],"excludeCredentials":[{"type":"public-key","id":"AAAA"},{"type":"x","id":"BBBB"},{"id":"!!"}],"authenticatorSelection":{"userVerification":"required"}$extra}"""

    @Test fun aRequestIsReadAndWhatIsNotOneIsNot() {
        val c = PasskeyWire.readCreate(create())!!
        assertEquals("example.com", c.rpId); assertEquals("Example Ltd", c.rpName); assertEquals(listOf<Byte>(1, 2, 3), c.userHandle.toList()); assertEquals("anna", c.userName)
        assertEquals(listOf(-7, -257), c.algs); assertEquals(listOf("AAAA"), c.exclude); assertTrue(c.uvRequired); assertEquals(32, c.challenge.size)
        for (bad in listOf(create(rp = "com."), create(rp = "127.0.0.1"), create(rp = ""), create(rp = "EXAMPLE.com"), create(user = ""), create(user = "A".repeat(100)), "", "[]", "{", "null", "{\"rp\":5}",
            create().replace(ch, "AAAA"), create().replace(ch, "+/+/"), " ".repeat(PasskeyWire.MAX_JSON + 1)))
            assertNull(bad.take(80), PasskeyWire.readCreate(bad))
        val g = PasskeyWire.readGet("""{"challenge":"$ch","rpId":"example.com","allowCredentials":[{"type":"public-key","id":"AAAA"}],"userVerification":"preferred"}""")!!
        assertEquals("example.com", g.rpId); assertEquals(listOf("AAAA"), g.allow); assertFalse(g.uvRequired)
        assertNull("no site id: not answered", PasskeyWire.readGet("""{"challenge":"$ch"}"""))
        assertNull(PasskeyWire.readGet("""{"challenge":"$ch","rpId":"co.uk."}"""))
        // seeded damage: read or not, never an exception
        val r = Hard.rng(5)
        repeat(3_000) {
            val t = StringBuilder(create()).also { s -> repeat(1 + r.nextInt(4)) { val i = r.nextInt(s.length); if (r.nextBoolean()) s.setCharAt(i, "\"{}[],:x0\\-".random(kotlin.random.Random(r.nextLong()))) else s.deleteCharAt(i) } }.toString()
            PasskeyWire.readCreate(t)?.let { assertTrue(Passkeys.isRpId(it.rpId) && it.userHandle.size in 1..64 && it.challenge.size >= 16) }
            PasskeyWire.readGet(t)
        }
    }

    @Test fun theAnswersAreTheStandardsJsonAndCarryNoKey() {
        val m = Passkeys.make("example.com", "Example", byteArrayOf(1, 2, 3), "anna", "Anna", true, true, 5, Hard.Seeded(3))
        val cd = Passkeys.clientData(Passkeys.TYPE_CREATE, ByteArray(32), "https://example.com")
        val reg = JSONObject(PasskeyWire.registration(m, cd))
        assertEquals(m.passkey.id, reg.getString("id")); assertEquals(m.passkey.id, reg.getString("rawId")); assertEquals("public-key", reg.getString("type"))
        val rr = reg.getJSONObject("response")
        assertEquals(Passkeys.b64(m.attestationObject), rr.getString("attestationObject")); assertEquals(Passkeys.b64(cd), rr.getString("clientDataJSON")); assertEquals(-7, rr.getInt("publicKeyAlgorithm"))
        assertEquals("internal", rr.getJSONArray("transports").getString(0))
        val s = Passkeys.sign(m.passkey, Passkeys.sha256(cd), true, true)!!
        val auth = JSONObject(PasskeyWire.authentication(m.passkey, s, cd))
        assertEquals(Passkeys.b64(s.signature), auth.getJSONObject("response").getString("signature")); assertEquals("AQID", auth.getJSONObject("response").getString("userHandle"))
        val key = m.passkey.json.getString("key")
        assertFalse(reg.toString().contains(key) || auth.toString().contains(key))
    }

    @Test fun aBrowserIsKnownByNameAndCertificateTogetherAndAnAppIsItsCertificate() {
        val chrome = "F0:FD:6C:5B:41:0F:25:CB:25:C3:B5:33:46:C8:97:2F:AE:30:F8:EE:74:11:DF:91:04:80:AD:6B:2D:60:DB:83"
        val list = PasskeyCallers.browsers("""{"apps":[{"type":"android","info":{"package_name":"com.android.chrome","signatures":[{"build":"release","cert_fingerprint_sha256":"$chrome"}]}},
            {"type":"android","info":{"package_name":"com.eumeter.eubrowser","signatures":[{"cert_fingerprint_sha256":"${"11".repeat(32)}"}]}},
            {"type":"ios","info":{"package_name":"com.other.thing","signatures":[{"cert_fingerprint_sha256":"$chrome"}]}},
            {"type":"android","info":{"package_name":"not a package","signatures":[{"cert_fingerprint_sha256":"$chrome"}]}},
            {"type":"android","info":{"package_name":"com.no.signature","signatures":[{"cert_fingerprint_sha256":"zz"}]}}, 5, null]}""")
        assertEquals(listOf("com.android.chrome", "com.eumeter.eubrowser"), list.map { it.pkg })
        val c = PasskeyCallers.hex(chrome)!!
        assertTrue(PasskeyCallers.isBrowser(list, "com.android.chrome", c)); assertTrue(PasskeyCallers.isBrowser(list, "com.android.chrome", chrome))
        assertFalse("the name with another certificate", PasskeyCallers.isBrowser(list, "com.android.chrome", "ab".repeat(32)))
        assertFalse("the certificate under another name", PasskeyCallers.isBrowser(list, "com.evil.chrome", c))
        assertFalse(PasskeyCallers.isBrowser(list, "com.android.chrome", "")); assertFalse(PasskeyCallers.isBrowser(emptyList(), "com.android.chrome", c))
        // the family's browser is known by eusafe's own certificate, whatever a list says of that name
        val own = "cd".repeat(32)
        val mine = PasskeyCallers.browsers(PasskeyCallers.withFamily(list, own))
        assertTrue(PasskeyCallers.isBrowser(mine, PasskeyCallers.FAMILY_BROWSER, own)); assertFalse(PasskeyCallers.isBrowser(mine, PasskeyCallers.FAMILY_BROWSER, "11".repeat(32)))
        assertTrue(PasskeyCallers.isBrowser(mine, "com.android.chrome", c))
        assertFalse("no certificate of eusafe's own known: no family browser at all", PasskeyCallers.isBrowser(PasskeyCallers.browsers(PasskeyCallers.withFamily(list, null)), PasskeyCallers.FAMILY_BROWSER, "11".repeat(32)))
        assertTrue(PasskeyCallers.browsers("not json").isEmpty() && PasskeyCallers.browsers("{}").isEmpty())
        assertEquals("android:apk-key-hash:" + Passkeys.b64(ByteArray(32) { 0xAB.toByte() }), PasskeyCallers.appOrigin("ab".repeat(32)))
        assertNull(PasskeyCallers.appOrigin("ab")); assertNull(Passkeys.origin(PasskeyCallers.appOrigin("ab".repeat(32))!!))
    }
}

/**
 * The check of the person ("user verification"), as ONE rule for the computer and the phone (docs/EUSAFE.md §14.37,
 * §14.42). Until 2026-12-24 the phone read only "required", and went on unchecked with everything else.
 */
class PasskeyCheckRuleTest {
    private val ch = Passkeys.b64(ByteArray(32) { it.toByte() })
    private fun create(sel: String, ext: String = "") =
        """{"rp":{"id":"example.com","name":"Example"},"user":{"id":"AQID","name":"anna","displayName":"Anna"},"challenge":"$ch","pubKeyCredParams":[{"type":"public-key","alg":-7}]$sel$ext}"""

    @Test fun theSitesWordIsOneOfThreeAndNothingSaidIsPreferred() {
        assertEquals("required", Passkeys.uvWord("required")); assertEquals("discouraged", Passkeys.uvWord("discouraged"))
        for (other in listOf<Any?>("preferred", null, "", "REQUIRED", "nonsense", 5, true, org.json.JSONObject.NULL)) assertEquals("$other", "preferred", Passkeys.uvWord(other))
        // the phone's requests carry the word, not a yes or no (they carried only "required": preferred read as "no check")
        assertEquals("preferred", PasskeyWire.readCreate(create(""))!!.uv)
        assertEquals("preferred", PasskeyWire.readCreate(create(""","authenticatorSelection":{"userVerification":"preferred"}"""))!!.uv)
        assertEquals("preferred", PasskeyWire.readCreate(create(""","authenticatorSelection":{"userVerification":7}"""))!!.uv)
        assertEquals("required", PasskeyWire.readCreate(create(""","authenticatorSelection":{"userVerification":"required"}"""))!!.uv)
        assertEquals("discouraged", PasskeyWire.readCreate(create(""","authenticatorSelection":{"userVerification":"discouraged"}"""))!!.uv)
        assertEquals("preferred", PasskeyWire.readGet("""{"challenge":"$ch","rpId":"example.com"}""")!!.uv)
        assertEquals("preferred", PasskeyWire.readGet("""{"challenge":"$ch","rpId":"example.com","userVerification":"whatever"}""")!!.uv)
        assertEquals("required", PasskeyWire.readGet("""{"challenge":"$ch","rpId":"example.com","userVerification":"required"}""")!!.uv)
        assertEquals("discouraged", PasskeyWire.readGet("""{"challenge":"$ch","rpId":"example.com","userVerification":"discouraged"}""")!!.uv)
    }

    @Test fun aMakingNeverGoesOnWithoutTheProofAndASignInOnlyByChoiceForAPasskeyMadeUnchecked() {
        // a making (madeVerified = null)
        for (word in listOf("required", "preferred", "anything")) {
            assertEquals(word, Passkeys.UvNeed.PROOF, Passkeys.uvNeed(word, proved = false, madeVerified = null))
            assertFalse(word, Passkeys.uvMay(word, proved = false, madeVerified = null, without = false))
            assertFalse("a yes with no proof behind it makes nothing: $word", Passkeys.uvMay(word, proved = false, madeVerified = null, without = true))
            assertTrue(word, Passkeys.uvMay(word, proved = true, madeVerified = null, without = false))
        }
        assertEquals(Passkeys.UvNeed.NONE, Passkeys.uvNeed("discouraged", proved = false, madeVerified = null))
        // a sign-in
        assertEquals(Passkeys.UvNeed.PROOF, Passkeys.uvNeed("required", false, madeVerified = false))
        assertEquals(Passkeys.UvNeed.PROOF, Passkeys.uvNeed("required", false, madeVerified = true))
        assertEquals("a passkey made checked is never offered the way round", Passkeys.UvNeed.PROOF, Passkeys.uvNeed("preferred", false, madeVerified = true))
        assertEquals(Passkeys.UvNeed.PROOF_OR_WITHOUT, Passkeys.uvNeed("preferred", false, madeVerified = false))
        assertEquals(Passkeys.UvNeed.NONE, Passkeys.uvNeed("preferred", true, madeVerified = false))
        assertFalse(Passkeys.uvMay("preferred", false, madeVerified = false, without = false))
        assertTrue(Passkeys.uvMay("preferred", false, madeVerified = false, without = true))
        assertFalse("required is never signed unchecked, whatever was chosen", Passkeys.uvMay("required", false, madeVerified = false, without = true))
        assertFalse(Passkeys.uvMay("preferred", false, madeVerified = true, without = true))
        // the phone's proof counts for less long than the computer's, and for as long as its one-minute hold
        assertTrue(Passkeys.UV_FRESH_PHONE_MS in 1..Passkeys.UV_FRESH_MS); assertEquals(60_000L, Passkeys.UV_FRESH_PHONE_MS)
    }

    @Test fun aMakingIsToldBackOnlyWhatItAskedAndWhatEusafeCannotKeepIsNotMade() {
        val m = Passkeys.make("example.com", "Example", byteArrayOf(1, 2, 3), "anna", "Anna", true, true, 5, Hard.Seeded(3))
        val cd = Passkeys.clientData(Passkeys.TYPE_CREATE, ByteArray(32), "https://example.com")
        fun results(c: PasskeyWire.Create) = JSONObject(PasskeyWire.registration(m, cd, c.asked)).getJSONObject("clientExtensionResults")
        val plain = PasskeyWire.readCreate(create(""))!!
        assertEquals("nothing asked, nothing said (it said credProps unasked)", 0, results(plain).length()); assertFalse(plain.asked.cannot)
        val all = PasskeyWire.readCreate(create("", ""","extensions":{"credProps":true,"prf":{},"largeBlob":{"support":"preferred"}}"""))!!
        val x = results(all)
        assertTrue(x.getJSONObject("credProps").getBoolean("rk")); assertFalse(x.getJSONObject("prf").getBoolean("enabled")); assertFalse(x.getJSONObject("largeBlob").getBoolean("supported"))
        assertFalse(all.asked.cannot)
        assertEquals(0, results(PasskeyWire.readCreate(create("", ""","extensions":{"credProps":false,"largeBlob":"x","prf":null}"""))!!).length())
        assertTrue(PasskeyWire.readCreate(create("", ""","extensions":{"largeBlob":{"support":"required"}}"""))!!.asked.cannot)
        assertTrue(PasskeyWire.readCreate(create("", ""","extensions":{"credentialProtectionPolicy":"userVerificationRequired","enforceCredentialProtectionPolicy":true}"""))!!.asked.cannot)
        assertFalse(PasskeyWire.readCreate(create("", ""","extensions":{"credentialProtectionPolicy":"userVerificationRequired"}"""))!!.asked.cannot)
        assertFalse(PasskeyWire.readCreate(create("", ""","extensions":{"credentialProtectionPolicy":"userVerificationOptional","enforceCredentialProtectionPolicy":true}"""))!!.asked.cannot)
    }
}

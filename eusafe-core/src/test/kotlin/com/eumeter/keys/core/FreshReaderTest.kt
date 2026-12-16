package com.eumeter.keys.core

import org.json.JSONArray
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

/**
 * THE FIRST FRESH-READER PASS (docs/EUSAFE.md §14.12, 2026-12-15): each test is an attack a reader of the code
 * found, written the way the attacker would do it (the format's own writer, a member's own key, a file of
 * eusafe's own making), and what must be true afterwards.
 */
class FreshReaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private var now = 1_800_000_000_000L
    private var seeds = 1L
    private var devs = 0
    private val room by lazy { tmp.newFolder("room") }
    private val bound = HashSet<String>()

    private fun entropy(who: Int) = ByteArray(32) { (it * 31 + who * 7 + 1).toByte() }
    private fun identity(who: Int) = VaultKeys.of(entropy(who)).share
    private fun person(who: Int, name: String) = identity(who).person(name)

    private inner class Dev(val who: Int) {
        val id = "%016x".format(0xd0000000L + devs++)
        val s: VaultSession = VaultSession(VaultKeys.of(entropy(who)), id, FileFolder(tmp.newFolder()), FileFolder(tmp.newFolder()), { now += 7; now }, Hard.Seeded(seeds++)).also {
            it.shareFolders = listOf(ShareDirs(room, only = { bound })); it.refresh()
        }
        fun sync() = s.refresh()
        fun view(cid: String) = s.shares.views[cid]
    }

    private val ADA = 1; private val BEN = 2; private val CY = 3; private val EVE = 4
    private fun login(title: String, user: String = "me", pw: String = "pw-$title", url: String = "https://$title.example.com") = EntryDraft(title = title, user = user, password = pw, urls = listOf(url))

    /** Ada's collection "Household" with one entry; Ben is a member and has joined. Ada is the one attacked, Ben the member who attacks. */
    private inner class Two {
        val a = Dev(ADA); val b = Dev(BEN)
        val cid: String
        private var forged = 0
        init {
            a.s.setMyName("Ada"); b.s.setMyName("Ben")
            a.s.addPerson(PersonCode.parse(b.s.myCode())!!, "words")
            cid = a.s.createShare("Household")
            a.s.moveToShare(a.s.save(null, login("router")), cid)
            a.s.changeShare(cid, add = listOf(PersonCode.parse(b.s.myCode())!!))
            bound += cid
            a.sync(); b.sync(); b.s.acceptShare(cid); b.sync(); a.sync()
        }
        /** Ben writes a line of his own making into the collection: signed by him, under the key he was handed. Whatever [json] says. */
        fun benWrites(json: JSONObject) {
            val tip = b.view(cid)!!.tip!!
            val line = ShareWriter.entryLine(identity(BEN), cid, tip.key, json.put("by", identity(BEN).eKey).put("prev", ""), Hard.Seeded(900L + forged))
            File(room, "$cid/forged${forged++}.eushare").writeText(line + "\n")
        }
        fun version(uid: String, draft: EntryDraft, at: Long = now + 10_000): JSONObject = Edits.next(null, uid, b.id, 500L + forged, at, draft, false)
    }

    private fun hex(n: Int) = "%032x".format(n)

    // ---- 1. a member of a collection cannot write the reader's own records -------------------------

    @Test fun aMemberCannotMakeThemselvesOrAnyoneACheckedPersonOfTheReaders() {
        val t = Two()
        val eve = person(EVE, "Eve")
        // a "person" Ada never added, with the attacker's choice of key, marked as checked by comparing words
        t.benWrites(t.version(eve.uid, Shares.personDraft(eve, "Ben's bank adviser", "words 1800000000000")))
        t.a.sync()
        assertTrue("a person a member wrote is not one of Ada's people", t.a.s.people().none { it.second.eKey == eve.eKey })
        assertNull(t.a.s.personBy(eve.eKey))
        assertTrue(t.a.s.state.people.none { it.share != null })
    }

    @Test fun aMemberCannotMarkAPersonCheckedNorSayWhichRoomCarriesToThem() {
        val t = Two()
        val cy = person(CY, "Cy")
        t.a.s.addPerson(cy)                                   // kept, NOT checked
        assertEquals("", t.a.s.checkedHow(t.a.s.personBy(cy.eKey)!!.first).first)
        // the same keys under another id, named to come first, checked, dated ahead, and with a room of the attacker's choosing
        val room = "ab".repeat(12)
        t.benWrites(t.version("person-" + hex(7), Shares.personDraft(cy, "A", "words 1800000000000", room), at = now + 1_000_000_000))
        t.benWrites(t.version(hex(8), Shares.personDraft(cy, "A", "scan 1800000000000", room), at = now + 1_000_000_000))
        t.a.sync()
        val kept = t.a.s.personBy(cy.eKey)!!
        assertNull("Ada's own entry for Cy is the one read", kept.first.share)
        assertEquals("still not checked", "", t.a.s.checkedHow(kept.first).first)
        assertEquals("no room was chosen by Ada", "", t.a.s.roomOf(cy.eKey))
        assertFalse(t.a.s.roomAsked(cy.eKey))
        assertEquals(1, t.a.s.people().count { it.second.eKey == cy.eKey })
    }

    @Test fun aMemberCannotAnswerForTheReaderAboutAnotherCollection() {
        val t = Two()
        // Cy offers Ada a collection of his own; she has not answered
        val c = Dev(CY); c.s.setMyName("Cy")
        val other = c.s.createShare("Cy's")
        c.s.moveToShare(c.s.save(null, login("cys-secret")), other)
        c.s.changeShare(other, add = listOf(person(ADA, "Ada")))
        t.a.s.importShare(c.s.exportShare(other))
        assertEquals(listOf(other), t.a.s.state.offered.map { it.cid })
        // Ben, a member of Household only, writes "joined" for it (and "left" for Household itself)
        fun state(cid: String, word: String) = EntryDraft(kind = Sharing.KIND_SHARE, title = "x", fields = listOf(EntryVersion.Field(Sharing.F_STATE, word, false)))
        t.benWrites(t.version("share-$other", state(other, Sharing.JOINED)))
        t.a.sync()
        assertEquals("", t.a.s.state.shareState(other))
        assertEquals("still an offer Ada has not answered", listOf(other), t.a.s.state.offered.map { it.cid })
        assertTrue("and nothing of it is among her entries", t.a.s.state.entries.none { it.share == other })
        assertEquals(Sharing.JOINED, t.a.s.state.shareState(t.cid))
    }

    @Test fun aMemberCannotSetASitesPasswordSettingsNorHoldAPasswordForASiteNorWriteBreachAnswers() {
        val t = Two()
        val site = "https://shop.example.com"
        t.benWrites(t.version(SiteMemory.uid(site), EntryDraft(kind = EntryVersion.KIND_SITE, title = "Passwords for shop.example.com", urls = listOf(site),
            fields = listOf(EntryVersion.Field("length", "8", false), EntryVersion.Field("capitals", "no", false), EntryVersion.Field("digits", "no", false), EntryVersion.Field("symbols", "no", false)))))
        t.benWrites(t.version(hex(21), EntryDraft(kind = EntryVersion.KIND_SITE, title = "Passwords", urls = listOf(site), fields = listOf(EntryVersion.Field("length", "8", false)))))
        // a password "eusafe made" that the attacker knows, to be offered at that site's sign-up
        t.benWrites(t.version(hex(22), EntryDraft(kind = EntryVersion.KIND_MADE, title = "shop.example.com", password = "known-to-ben", urls = listOf(site))))
        // answers of the known-breach check: "nothing of yours was found"
        t.benWrites(t.version(Breach.UID, EntryDraft(kind = Breach.KIND, title = "Breach check", fields = listOf(
            EntryVersion.Field(Breach.Stored.SALT, "00".repeat(16), false), EntryVersion.Field(Breach.Stored.RESULTS, "", false)))))
        t.a.sync()
        val st = t.a.s.state
        assertNull("a site's settings are the vault's own", SiteMemory.choice(st, site, null))
        assertTrue(st.sites.isEmpty())
        assertTrue("a held password is the vault's own", Made.held(st, site, null).isEmpty())
        assertTrue(st.made.isEmpty())
        assertNull(Breach.Stored.read(st))
        assertTrue("none of it is an entry of Ada's at all", st.entries.none { it.share != null && (Sharing.inner(it.current.kind) || it.current.kind == EntryVersion.KIND_MADE) })
        val said = t.a.view(t.cid)!!.problems.joinToString("; ")
        assertTrue(said, "not an entry a collection may hold" in said)
    }

    @Test fun aSharedLoginBringsNoPasskeyAndNoFileWhateverItsLineSays() {
        val t = Two()
        val made = Passkeys.make("bank.example.com", "Bank", byteArrayOf(1, 2, 3), "ada", "Ada", uv = false, backedUp = false, now = now, random = Hard.Seeded(5))
        val file = FileRef.make(hex(31), "statement.pdf", 10, "application/pdf", "00".repeat(32), ByteArray(32) { 9 }, now)
        val uid = hex(30)
        t.benWrites(t.version(uid, login("bank", "ada")).put("passkeys", JSONArray(listOf(JSONObject(made.passkey.json.toString()).put("at", now).put("by", t.b.id))))
            .put("files", JSONArray(listOf(JSONObject(file.json.toString()).put("at", now).put("by", t.b.id)))))
        t.a.sync()
        val st = t.a.s.state
        val h = st.entry(uid)
        assertNotNull("the login itself is shared, as any login may be", h)
        assertEquals(t.cid, h!!.share)
        assertTrue("no passkey is read off a shared entry", h.passkeys.isEmpty())
        assertTrue(Passkeys.all(st).isEmpty())
        assertTrue(Passkeys.forSite(st, "bank.example.com").isEmpty())
        assertTrue("no file is read off a shared entry", h.files.isEmpty())
        // and a new passkey for that site and name does not go looking for a shared login to live in
        assertNull(Passkeys.home(st, "bank.example.com", "ada"))
    }

    @Test fun aSharedEntryNeverStandsInFrontOfTheVaultsOwnOfThatId() {
        val t = Two()
        val mine = t.a.s.save(null, login("mine", pw = "ada-only"))
        t.benWrites(t.version(mine, login("mine", pw = "bens"), at = now + 1_000_000_000))
        t.a.sync()
        val h = t.a.s.state.entry(mine)!!
        assertNull(h.share); assertEquals("ada-only", h.current.password)
        assertEquals(1, t.a.s.state.entries.count { it.uid == mine })
        // what a member may write is still read: an ordinary login under an id eusafe makes
        t.benWrites(t.version(hex(40), login("printer")))
        t.a.sync()
        assertEquals(t.cid, t.a.s.state.logins.single { it.current.title == "printer" }.share)
    }

    // ---- 2. a member cannot have the reader's real password written into the collection --------------

    @Test fun aSignInIsNeverSavedIntoASharedEntryWithoutBeingAsked() {
        val t = Two()
        // Ben plants a login for Ada's bank under the name she uses there (by the ordinary calls: it is his to share)
        val planted = t.b.s.moveToShare(t.b.s.save(null, login("Bank", user = "ada@example.com", pw = "anything", url = "https://bank.example.com")), t.cid)
        t.b.sync(); t.a.sync()
        assertEquals(t.cid, t.a.s.state.entry(planted)!!.share)
        // Ada signs in at her bank with her real password and says yes to what the bar offers
        Made.save(t.a.s, "https://bank.example.com/login", null, "ada@example.com", "ADAS-REAL-PASSWORD")
        t.a.sync(); t.b.sync()
        assertEquals("the shared entry is as Ben left it", "anything", t.a.s.state.entry(planted)!!.current.password)
        val seen = t.b.view(t.cid)!!.entries.flatMap { it.versions }.joinToString("\n") { it.json.toString() }
        assertFalse("Ben reads nothing of what Ada typed", "ADAS-REAL-PASSWORD" in seen)
        val own = t.a.s.state.logins.single { it.share == null && it.current.user == "ada@example.com" }
        assertEquals("it is a login of her own", "ADAS-REAL-PASSWORD", own.current.password)
    }

    @Test fun herOwnLoginWinsOverASharedOneOfTheSameSiteAndName() {
        val t = Two()
        val own = t.a.s.save(null, login("My bank", user = "ada@example.com", pw = "old", url = "https://bank.example.com"))
        // (named to sort before hers)
        val planted = t.b.s.moveToShare(t.b.s.save(null, login("A bank", user = "ada@example.com", pw = "anything", url = "https://bank.example.com")), t.cid)
        t.b.sync(); t.a.sync()
        val x = Made.onSubmit(t.a.s.state, "https://bank.example.com/login", null, "ada@example.com", "NEW")
        assertTrue(x is Made.Submit.Update && x.login.uid == own)
        Made.save(t.a.s, "https://bank.example.com/login", null, "ada@example.com", "NEW")
        assertEquals("NEW", t.a.s.state.entry(own)!!.current.password)
        assertEquals("anything", t.a.s.state.entry(planted)!!.current.password)
    }

    // ---- 6. where a password may go: the scheme, and the public suffix list ---------------------------

    @Test fun aLoginSavedForHttpsIsNotOfferedOnHttp() {
        assertFalse(Matching.matchesUrl("https://bank.example.com/login", "http://bank.example.com/login", null))
        assertFalse(Matching.matchesUrl("https://bank.example.com", "http://login.bank.example.com:8080/", null))
        // the other way is an upgrade, and a login saved with no scheme said nothing of it
        assertTrue(Matching.matchesUrl("http://bank.example.com", "https://bank.example.com/login", null))
        assertTrue(Matching.matchesUrl("bank.example.com", "http://bank.example.com/login", null))
        assertTrue(Matching.matchesUrl("https://bank.example.com", "https://bank.example.com:8443/login", null))
        assertTrue(Matching.matchesUrl("https://bank.example.com", "bank.example.com", null))
    }

    @Test fun sitesAreToldApartByThePublicSuffixListEusafeCarries() {
        // endings the hand list of 43 never had, all on the list eusafe carries
        for (ending in listOf("workers.dev", "fly.dev", "azurewebsites.net")) {
            assertFalse("the ending's own page is no parent of a site under it ($ending)", Matching.matchesUrl("https://$ending", "https://attacker.$ending", null))
            assertFalse(Matching.matchesUrl("https://victim.$ending", "https://$ending", null))
            assertFalse(Matching.matchesUrl("https://victim.$ending", "https://attacker.$ending", null))
            assertTrue(Matching.matchesUrl("https://victim.$ending", "https://login.victim.$ending", null))
            assertTrue(Matching.matchesUrl("https://victim.$ending", "https://victim.$ending/x", null))
        }
        // what real managers do stays: a subdomain and its parent within one registrable domain
        assertTrue(Matching.matchesUrl("https://example.com", "https://login.example.com", null))
        assertTrue(Matching.matchesUrl("https://login.example.co.uk", "https://example.co.uk", null))
        assertFalse(Matching.matchesUrl("https://example.co.uk", "https://other.co.uk", null))
    }

    // ---- 7. an export brought in cannot bring trust with it --------------------------------------------

    @Test fun anExportBroughtInBringsNoCheckedPeopleNoJoinedCollectionsAndNoBreachAnswers() {
        val a = Dev(ADA); a.s.setMyName("Ada")
        // Cy's vault: he has checked Eve, owns (so has joined) a collection he offered Ada, and keeps breach answers and a site's settings
        val c = Dev(CY); c.s.setMyName("Cy")
        val eve = person(EVE, "Eve")
        c.s.addPerson(eve, "words")
        c.s.setRoom(eve.uid, "cd".repeat(12))
        val other = c.s.createShare("Cy's")
        c.s.moveToShare(c.s.save(null, login("cys-secret")), other)
        c.s.changeShare(other, add = listOf(person(ADA, "Ada")))
        c.s.save(Breach.UID, EntryDraft(kind = Breach.KIND, title = "Breach check", fields = listOf(
            EntryVersion.Field(Breach.Stored.SALT, "00".repeat(16), false), EntryVersion.Field(Breach.Stored.RESULTS, "", false))))
        c.s.save(null, login("a-login-of-cys"))
        // Ada was offered the collection and has not answered
        a.s.importShare(c.s.exportShare(other))
        assertEquals(listOf(other), a.s.state.offered.map { it.cid })
        // she keeps Eve, unchecked
        a.s.addPerson(eve)
        // Cy gives her "an export of some logins"
        val pass = "correct horse".toCharArray()
        val file = Export.sealed(c.s.state.entries, pass.copyOf(), now, Hard.Seeded(77), Hard.LIGHT)
        val batch = Export.openSealed(file, pass.copyOf())!!
        a.s.importItems(batch.items, from = batch.source, strangers = true)
        val st = a.s.state
        assertTrue("the ordinary entries came", st.logins.any { it.current.title == "a-login-of-cys" })
        for ((h, p) in a.s.people()) assertEquals("nobody is checked by a file (${p.name})", "", a.s.checkedHow(h).first)
        assertEquals("no room is chosen by a file", "", a.s.roomOf(eve.eKey))
        assertEquals("a collection is not joined by a file", "", st.shareState(other))
        assertEquals(listOf(other), st.offered.map { it.cid })
        assertTrue(st.entries.none { it.share == other })
        assertNull("breach answers are not taken from a file", Breach.Stored.read(st))
        assertEquals("Ada's own name for herself is hers", "Ada", a.s.myName)
    }

    // ---- cards and identities (§14.13) ---------------------------------------------------------------

    private fun card(n: String, exp: String, code: String = "") = EntryDraft(kind = Kinds.CARD, title = "Card", fields = listOf(
        EntryVersion.Field(Forms.HOLDER, "Ada Dyke", false), EntryVersion.Field(Kinds.CARD_NUMBER, n, true), EntryVersion.Field(Kinds.EXPIRES, exp, false), EntryVersion.Field(Forms.CSC, code, true)))

    @Test fun whatIsTypedOnAPageNeverGoesIntoASharedCardOrIdentityUnlessThatIsSaid() {
        val t = Two(); val s = t.a.s
        val typed = mapOf("cc-number" to "4111111111111111", "cc-exp" to "04/34", "cc-name" to "Ada Dyke", "cc-csc" to "123")
        // only a card she shares with Ben has this number: that is said, it is not "update" like any other
        val shared = s.moveToShare(s.save(null, card("4111 1111 1111 1111", "04/31")), t.cid); t.a.sync()
        val c = Forms.check(s.state, Forms.CARD, typed) as Forms.Check.Shared
        assertEquals(shared, c.entry.uid); assertEquals(listOf(Kinds.EXPIRES), c.changes)
        assertTrue(s.state.sharedWithWords(c.entry), "Ben" in s.state.sharedWithWords(c.entry))
        // naming it the ordinary way is refused, and so is naming an own one the shared way
        assertEquals(Forms.Saved.NOTHING, Forms.save(s, Forms.CARD, typed, into = shared, code = true))
        assertEquals("", s.state.entry(shared)!!.current.field(Forms.CSC))
        // "save" makes one of her own
        assertEquals(Forms.Saved.ADDED, Forms.save(s, Forms.CARD, typed, code = true))
        val own = s.state.kept.single { it.current.kind == Kinds.CARD && it.share == null }
        assertEquals("04/34", own.current.field(Kinds.EXPIRES)); assertEquals("04/31", s.state.entry(shared)!!.current.field(Kinds.EXPIRES))
        assertEquals(Forms.Saved.NOTHING, Forms.save(s, Forms.CARD, typed + ("cc-exp" to "05/35"), intoShared = own.uid))
        // her own wins from now on, whatever the shared one says
        assertEquals(own.uid, (Forms.check(s.state, Forms.CARD, typed + ("cc-exp" to "05/35")) as Forms.Check.Update).entry.uid)
        assertEquals(own.uid, (Forms.check(s.state, Forms.CARD, typed + ("cc-exp" to "04/31")) as Forms.Check.Update).entry.uid)
        // said knowingly, it goes there
        assertEquals(Forms.Saved.UPDATED, Forms.save(s, Forms.CARD, typed, intoShared = shared))
        assertEquals("04/34", s.state.entry(shared)!!.current.field(Kinds.EXPIRES)); assertEquals("", s.state.entry(shared)!!.current.field(Forms.CSC))
    }

    @Test fun aSharedIdentityOfHerNameIsNotUpdatedWithHerPhone() {
        val t = Two(); val s = t.a.s
        val uid = s.moveToShare(s.save(null, EntryDraft(kind = Kinds.IDENTITY, title = "Us", fields = listOf(EntryVersion.Field("First names", "Ada", false), EntryVersion.Field("Last name", "Dyke", false), EntryVersion.Field("Address line 1", "12 Long Lane", false)))), t.cid); t.a.sync()
        val typed = mapOf("name" to "Ada Dyke", "address-line1" to "12 Long Lane", "tel" to "+353 86 000 0000")
        assertTrue(Forms.check(s.state, Forms.IDENTITY, typed) is Forms.Check.Shared)
        assertEquals(Forms.Saved.ADDED, Forms.save(s, Forms.IDENTITY, typed))
        assertEquals("", s.state.entry(uid)!!.current.field("Phone"))
        assertTrue(Forms.check(s.state, Forms.IDENTITY, typed + ("tel" to "+353 86 111 1111")).let { it is Forms.Check.Update && it.entry.share == null })
    }

    @Test fun herOwnExportBroughtBackIntoHerOwnVaultChangesNothingOfWhoIsChecked() {
        val a = Dev(ADA); a.s.setMyName("Ada")
        val ben = person(BEN, "Ben")
        a.s.addPerson(ben, "words")
        val cid = a.s.createShare("Household")
        a.s.save(null, login("one"))
        val pass = "correct horse".toCharArray()
        val file = Export.sealed(a.s.state.entries, pass.copyOf(), now, Hard.Seeded(78), Hard.LIGHT)
        val before = a.s.state.versionCount
        val batch = Export.openSealed(file, pass.copyOf())!!
        val r = a.s.importItems(batch.items, from = batch.source, strangers = true)
        assertEquals("nothing is written", 0, r.added + r.updated)
        assertEquals(before, a.s.state.versionCount)
        assertEquals("words", a.s.checkedHow(a.s.personBy(ben.eKey)!!.first).first)
        assertEquals(Sharing.JOINED, a.s.state.shareState(cid))
    }
}

package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.SecureRandom

/** Suggested passwords: the site's limits, the person's choice per site, and the held password's life. */
class MadeTest {
    @get:Rule val tmp = TemporaryFolder()

    private var now = 1_765_700_000_000L
    private val rnd = SecureRandom()

    private fun session(phrase: Phrase = Phrase.generate(), device: String = "aaaa000000000001", local: File = tmp.newFolder(), folder: File? = null) =
        VaultSession(VaultKeys.of(phrase), device, FileFolder(local), folder?.let { FileFolder(it) }, { now }).also { it.refresh() }

    private val site = "https://shop.example.com/signup"

    // ---- the site's own limits come first ---------------------------------------

    @Test fun withNoRulesTheSuggestionIsTheDefault() {
        val r = Suggest.first(null, SiteRules())
        assertEquals(20, r.length)
        assertTrue(r.lower && r.upper && r.digits && r.symbols)
        assertFalse(r.limits.fromSite)
        assertNull(r.limits.note())
        repeat(100) {
            val p = Suggest.make(r, rnd)
            assertEquals(20, p.length)
            assertTrue(p.any { it in Generator.LOWER } && p.any { it in Generator.UPPER } && p.any { it in Generator.DIGITS } && p.any { it in Generator.SYMBOLS })
        }
    }

    @Test fun maxlengthAndMinlengthShapeTheFirstSuggestion() {
        val short = Suggest.first(null, SiteRules(maxLength = 16))
        assertEquals(16, short.length)
        assertEquals(16, short.limits.max)
        assertEquals("This site takes at most 16 characters.", short.limits.note())
        assertEquals(16, Suggest.make(short, rnd).length)

        val long = Suggest.first(null, SiteRules(minLength = 24))
        assertEquals(24, long.length)
        assertEquals(24, long.limits.min)

        // a page's nonsense never breaks a suggestion: no maxlength is -1 in the browser
        assertEquals(20, Suggest.first(null, SiteRules(maxLength = -1, minLength = -1)).length)
        assertEquals(20, Suggest.first(null, SiteRules(maxLength = 0, minLength = 9999)).length)
        // a tiny box is obeyed, and still makes something
        val tiny = Suggest.first(null, SiteRules(maxLength = 3))
        assertEquals(3, Suggest.make(tiny, rnd).length)
        // a minimum above our usual top is reached when the site gives no maximum
        assertEquals(80, Suggest.first(null, SiteRules(minLength = 80)).length)
    }

    @Test fun passwordrulesAreRead() {
        val r = Suggest.first(null, SiteRules(passwordRules = "required: upper; required: lower; required: digit; allowed: [-().&@?'#,/\"+]; max-consecutive: 2; minlength: 8; maxlength: 12"))
        assertEquals(12, r.length)
        assertEquals(true, r.limits.upper); assertEquals(true, r.limits.digits); assertEquals(true, r.limits.lower)
        assertNull(r.limits.symbols)                                   // the person's choice, from the site's own list
        assertEquals("-().&@?'#,/\"+".toSet(), r.symbolSet.toSet())
        assertEquals(2, r.maxConsecutive)
        repeat(200) {
            val p = Suggest.make(r, rnd)
            assertEquals(12, p.length)
            assertTrue(p, p.all { it in Generator.LOWER || it in Generator.UPPER || it in Generator.DIGITS || it in r.symbolSet })
            assertTrue(p, p.any { it in Generator.UPPER } && p.any { it in Generator.DIGITS } && p.any { it in Generator.LOWER })
            assertFalse(p, Regex("(.)\\1\\1").containsMatchIn(p))
        }

        // with no "allowed", only what is required is allowed: no symbols here, whatever the person chose
        val plain = Suggest.recipe(Choice(symbols = true), Limits.of(SiteRules(passwordRules = "required: lower; required: digit")))
        assertFalse(plain.symbols); assertFalse(plain.upper)
        repeat(50) { assertTrue(Suggest.make(plain, rnd).all { it in Generator.LOWER || it in Generator.DIGITS }) }
        assertEquals("This site takes no capitals or symbols.", plain.limits.note())

        // digits only, no run of two: still made
        val pin = Suggest.recipe(Choice(), Limits.of(SiteRules(passwordRules = "required: digit; max-consecutive: 1; maxlength: 30")))
        repeat(50) {
            val p = Suggest.make(pin, rnd)
            assertTrue(p.all { it in Generator.DIGITS })
            assertFalse(p, Regex("(.)\\1").containsMatchIn(p))
        }

        // the stricter of the attribute and the rule wins
        assertEquals(10, Suggest.first(null, SiteRules(maxLength = 10, passwordRules = "maxlength: 14")).length)
        // unreadable rules are no rules
        assertFalse(Limits.of(SiteRules(passwordRules = "nonsense; required: ; allowed: [")).fromSite)
        assertTrue(Suggest.first(null, SiteRules(passwordRules = "allowed: ascii-printable")).symbols)
    }

    @Test fun thePersonsChoiceStaysInsideTheSitesLimits() {
        val limits = Limits.of(SiteRules(maxLength = 16, minLength = 10))
        assertEquals(16, Suggest.recipe(Choice(length = 40), limits).length)
        assertEquals(10, Suggest.recipe(Choice(length = 4), limits).length)
        val r = Suggest.recipe(Choice(length = 12, upper = false, digits = false, symbols = false), limits)
        assertEquals(Choice(12, upper = false, digits = false, symbols = false), r.choice)
        assertTrue(Suggest.make(r, rnd).all { it in Generator.LOWER })
    }

    // ---- remembered per site ----------------------------------------------------

    @Test fun aChoiceIsRememberedForItsSiteOnly() {
        val s = session()
        assertNull(SiteMemory.choice(s.state, site, null))
        SiteMemory.remember(s, site, null, Choice(14, symbols = false))
        assertEquals(Choice(14, symbols = false), SiteMemory.choice(s.state, site, null))
        // a subdomain is the site, as it is for logins; another site is not
        assertEquals(Choice(14, symbols = false), SiteMemory.choice(s.state, "https://login.shop.example.com/x", null))
        assertNull(SiteMemory.choice(s.state, "https://other.example.org", null))
        assertNull(SiteMemory.choice(s.state, "https://shop.example.com.evil.net", null))
        // the next suggestion there starts from it; elsewhere from the default
        assertEquals(14, Suggest.first(SiteMemory.choice(s.state, site, null), SiteRules()).length)
        assertFalse(Suggest.first(SiteMemory.choice(s.state, site, null), SiteRules()).symbols)
        assertEquals(20, Suggest.first(SiteMemory.choice(s.state, "https://other.example.org", null), SiteRules()).length)
        // still inside what the box takes
        assertEquals(12, Suggest.first(SiteMemory.choice(s.state, site, null), SiteRules(maxLength = 12)).length)

        // the same choice again writes nothing; a new one is a new version of the same entry
        val versions = s.state.versionCount
        SiteMemory.remember(s, site, null, Choice(14, symbols = false))
        assertEquals(versions, s.state.versionCount)
        now += 1000
        SiteMemory.remember(s, site, null, Choice(30))
        assertEquals(Choice(30), SiteMemory.choice(s.state, site, null))
        assertEquals(1, s.state.live.count { it.current.kind == EntryVersion.KIND_SITE })
        // it is in the vault, sealed like any entry, and is neither a login nor something the person keeps
        assertTrue(s.state.kept.isEmpty())
        assertTrue(Matching.split(s.state, site, null).first.isEmpty())
        // an app has its own
        SiteMemory.remember(s, null, "com.example.app", Choice(10))
        assertEquals(Choice(10), SiteMemory.choice(s.state, null, "com.example.app"))
        assertEquals(Choice(30), SiteMemory.choice(s.state, site, null))
    }

    @Test fun twoDevicesRememberingOneSiteShareOneEntry() {
        val p = Phrase.generate()
        val sync = tmp.newFolder("sync", "eulock")
        val one = session(p, "one0000000000001", tmp.newFolder("l1"), sync)
        val two = session(p, "two0000000000002", tmp.newFolder("l2"), sync)
        SiteMemory.remember(one, site, null, Choice(12))
        now += 1000
        SiteMemory.remember(two, site, null, Choice(18))
        one.refresh(); two.refresh()
        assertEquals(1, one.state.live.count { it.current.kind == EntryVersion.KIND_SITE })
        assertEquals(Choice(18), SiteMemory.choice(one.state, site, null))
        assertEquals(Choice(18), SiteMemory.choice(two.state, site, null))
    }

    // ---- held at once -----------------------------------------------------------

    @Test fun aFilledSuggestionIsHeldAndIsNotALogin() {
        val s = session()
        val uid = Made.hold(s, site, null, "first-Made-1")!!
        val h = Made.held(s.state, site, null).single()
        assertEquals(uid, h.uid)
        assertEquals(EntryVersion.KIND_MADE, h.current.kind)
        assertEquals("first-Made-1", h.current.password)
        assertEquals("shop.example.com", h.current.title)
        assertEquals(now, h.current.at)                                    // the time it was made
        assertEquals(listOf("https://shop.example.com"), h.current.urls)
        // never offered as a login, never among what the person keeps; listed on its own
        assertTrue(Matching.split(s.state, site, null).first.isEmpty())
        assertTrue(s.state.kept.isEmpty())
        assertEquals(listOf(uid), s.state.made.map { it.uid })
        // held for that site only
        assertTrue(Made.held(s.state, "https://shop.example.com.evil.net", null).isEmpty())
        // the same password again (fill again, copy after fill) writes nothing
        val versions = s.state.versionCount
        assertEquals(uid, Made.hold(s, site, null, "first-Made-1"))
        assertEquals(versions, s.state.versionCount)
        // nowhere to hold it for: said, not guessed
        assertNull(Made.hold(s, null, null, "x"))
    }

    @Test fun itSurvivesTheDeviceAndIsReadFromTheFolderAlone() {
        val p = Phrase.generate()
        val sync = tmp.newFolder("sync", "eulock")
        val one = session(p, "one0000000000001", tmp.newFolder("l1"), sync)
        Made.hold(one, site, null, "kept-through-anything")
        val fresh = session(PhraseReader.read(p.words().joinToString(" ")).phrase!!, "new0000000000009", tmp.newFolder("l9"), sync)
        assertEquals("kept-through-anything", Made.held(fresh.state, site, null).single().current.password)
        // and nothing of it is readable in the files
        val text = File(sync, "vault").listFiles()!!.joinToString("") { it.readText() }
        assertFalse(text.contains("kept-through-anything")); assertFalse(text.contains("shop.example"))
    }

    @Test fun makingAnotherReplacesItAndKeepsTheEarlierOneInItsHistory() {
        val s = session()
        val uid = Made.hold(s, site, null, "one-1111")
        now += 60_000
        assertEquals(uid, Made.hold(s, site, null, "two-2222"))
        now += 60_000
        assertEquals(uid, Made.hold(s, site, null, "three-3333"))
        val h = Made.held(s.state, site, null).single()                    // one held entry for the site, not a pile
        assertEquals("three-3333", h.current.password)
        assertEquals(listOf("two-2222", "one-1111"), Made.earlier(h).map { it.password })
        // another site has its own
        Made.hold(s, "https://other.example.org", null, "other-4444")
        assertEquals(2, s.state.made.size)
        assertEquals("three-3333", Made.held(s.state, site, null).single().current.password)
    }

    @Test fun yesMakesTheHeldEntryTheLogin() {
        val s = session()
        val uid = Made.hold(s, site, null, "one-1111")!!
        now += 1000
        Made.hold(s, site, null, "two-2222")
        now += 1000
        assertEquals(Made.Saved.ADDED, Made.keep(s, uid, site, null, "me@example.com"))
        val login = s.state.entry(uid)!!
        assertEquals(EntryVersion.KIND_LOGIN, login.current.kind)
        assertEquals("me@example.com", login.current.user)
        assertEquals("two-2222", login.current.password)
        assertEquals(listOf("one-1111", "two-2222", "two-2222"), login.versions.map { it.password })   // what was made on the way stays
        assertTrue(s.state.made.isEmpty())
        assertEquals(listOf(uid), Matching.split(s.state, site, null).first.map { it.uid })
        // signing in with it is then nothing new
        assertEquals(Made.Submit.Known, Made.onSubmit(s.state, site, null, "me@example.com", "two-2222"))
        // a held entry of another site is never kept from here
        val other = Made.hold(s, "https://other.example.org", null, "x-9999")!!
        assertNull(Made.keep(s, other, site, null, "me"))
        assertNull(Made.keep(s, "no-such", site, null, "me"))
    }

    @Test fun yesBeforeTheUsernameIsTypedTakesItAtSignIn() {
        val s = session()
        val uid = Made.hold(s, site, null, "one-1111")!!
        now += 1000
        Made.keep(s, uid, site, null, "")
        assertEquals("", s.state.entry(uid)!!.current.user)
        now += 1000
        val x = Made.onSubmit(s.state, site, null, "me", "one-1111")
        assertTrue(x is Made.Submit.Complete)
        assertEquals(Made.Saved.UPDATED, Made.save(s, site, null, "me", "one-1111"))
        assertEquals("me", s.state.entry(uid)!!.current.user)
        assertEquals(1, s.state.kept.size)                                 // still the one login
        // a login the person typed in without a username is NOT silently given one
        val hand = s.save(null, EntryDraft(title = "By hand", password = "typed-pw", urls = listOf("https://hand.example.com")))
        assertEquals(Made.Submit.New, Made.onSubmit(s.state, "https://hand.example.com", null, "someone", "typed-pw"))
        assertEquals("", s.state.entry(hand)!!.current.user)
    }

    /** docs/EUSAFE.md §14.41: a sign-in at a subdomain never rewrites the parent's login (nor the other way round) where the caller asks for the exact host. */
    @Test fun aSignInUpdatesOnlyTheLoginOfExactlyThatHost() {
        val s = session()
        val uid = s.save(null, EntryDraft(title = "Example", user = "me", password = "real-pw", urls = listOf("https://example.com")))
        // as it was, and still is for a caller that does not ask: one "site", so it reads as a change of password
        assertTrue(Made.onSubmit(s.state, "https://evil.example.com", null, "me", "typed-there") is Made.Submit.Update)
        // exact: a new login, and the parent's is left alone
        assertEquals(Made.Submit.New, Made.onSubmit(s.state, "https://evil.example.com", null, "me", "typed-there", exact = true))
        assertEquals("real-pw", s.state.entry(uid)!!.current.password)
        // the very host (www. aside) is updated as ever
        for (at in listOf("https://example.com/login", "https://www.example.com"))
            assertEquals(uid, (Made.onSubmit(s.state, at, null, "me", "changed", exact = true) as Made.Submit.Update).login.uid)
        // the same login typed at a subdomain is known: nothing to ask, nothing written
        assertEquals(Made.Submit.Known, Made.onSubmit(s.state, "https://login.example.com", null, "me", "real-pw", exact = true))
        // (the second page of a sign-in in two steps shows no user name: the same password is the same login; 2026-12-26)
        assertEquals(Made.Submit.Known, Made.onSubmit(s.state, "https://login.example.com", null, "", "real-pw", exact = true))
        assertEquals("the page wrote the name in capitals", Made.Submit.Known, Made.onSubmit(s.state, "https://login.example.com", null, " ME", "real-pw", exact = true))
        assertNotEquals("another password there is another matter", Made.Submit.Known, Made.onSubmit(s.state, "https://login.example.com", null, "", "typed-new", exact = true))
        // a change-password form with no username box: only the exact host's one login is "the one being changed"
        Made.hold(s, "https://evil.example.com", null, "made-9999")
        assertTrue(Made.onSubmit(s.state, "https://evil.example.com", null, "", "made-9999", exact = true) is Made.Submit.FromHeld)
        assertTrue(Matching.exact(s.state.entry(uid)!!.current, "https://www.example.com/x"))
        assertFalse(Matching.exact(s.state.entry(uid)!!.current, "https://a.example.com"))
        assertFalse("https is not offered on http, exact or not", Matching.exact(s.state.entry(uid)!!.current, "http://example.com"))
    }

    /** docs/EUSAFE.md §14.43: the save carries out the question that was asked. "New" by the exact rule is saved as new, never into the parent's login. */
    @Test fun aSaveByTheExactRuleNeverWritesIntoTheLoginOfAnotherHost() {
        val s = session()
        val uid = s.save(null, EntryDraft(title = "Example", user = "me", password = "real-pw", urls = listOf("https://example.com")))
        assertEquals(Made.Saved.ADDED, Made.save(s, "https://evil.example.com", null, "me", "typed-there", exact = true))
        assertEquals("real-pw", s.state.entry(uid)!!.current.password)
        assertEquals(2, s.state.logins.size)
        // the exact host: updated
        assertEquals(Made.Saved.UPDATED, Made.save(s, "https://www.example.com/login", null, "me", "changed", exact = true))
        assertEquals("changed", s.state.entry(uid)!!.current.password)
    }

    @Test fun signingInWithTheHeldPasswordMakesItTheLoginAndNoDuplicate() {
        val s = session()
        val uid = Made.hold(s, site, null, "one-1111")!!
        now += 1000
        val x = Made.onSubmit(s.state, site, null, "me", "one-1111")
        assertTrue(x is Made.Submit.FromHeld)
        assertEquals(Made.Saved.ADDED, Made.save(s, site, null, "me", "one-1111", "Shop"))
        assertEquals(1, s.state.live.size)
        val login = s.state.entry(uid)!!
        assertEquals(EntryVersion.KIND_LOGIN, login.current.kind)
        assertEquals("Shop", login.current.title); assertEquals("me", login.current.user); assertEquals("one-1111", login.current.password)
        assertTrue(s.state.made.isEmpty())
        assertEquals(Made.Saved.KNOWN, Made.save(s, site, null, "me", "one-1111"))
    }

    @Test fun theSiteTookTheEarlierOne() {
        val s = session()
        val uid = Made.hold(s, site, null, "one-1111")!!
        now += 1000
        Made.hold(s, site, null, "two-2222")
        now += 1000
        // the sign-up went through with the first: it is recognised from the held entry's history
        assertTrue(Made.onSubmit(s.state, site, null, "me", "one-1111") is Made.Submit.FromHeld)
        Made.save(s, site, null, "me", "one-1111")
        assertEquals("one-1111", s.state.entry(uid)!!.current.password)
        assertEquals(1, s.state.live.size)
        assertTrue(s.state.entry(uid)!!.versions.any { it.password == "two-2222" })
    }

    @Test fun changingAPasswordKeepsTheOldOneInTheLoginsHistory() {
        val s = session()
        val login = s.save(null, EntryDraft(title = "Shop", user = "me", password = "old-pw", urls = listOf("https://shop.example.com")))
        now += 1000
        val held = Made.hold(s, site, null, "new-Made-9")!!
        now += 1000
        // a change-password form has no username box: the site's one login is the one
        val x = Made.onSubmit(s.state, site, null, "", "new-Made-9")
        assertTrue(x is Made.Submit.Update && x.login.uid == login && x.spent?.uid == held)
        assertEquals(Made.Saved.UPDATED, Made.save(s, site, null, "", "new-Made-9"))
        val h = s.state.entry(login)!!
        assertEquals("new-Made-9", h.current.password)
        assertEquals(listOf("old-pw", "new-Made-9"), h.versions.map { it.password })
        assertEquals(1, s.state.kept.size)
        assertTrue(s.state.made.isEmpty())
        // the held entry is put away, not destroyed
        assertTrue(s.state.entry(held)!!.deleted)
        assertEquals("new-Made-9", s.state.entry(held)!!.versions.first().password)
    }

    /**
     * docs/EUSAFE.md §14.45 (the third reader's first finding): "Update" after a suggested password took its login from
     * the whole site. A page at evil.example.com is handed the password eusafe made there; were example.com's login
     * updated with it, the real login would hold a password the hostile page knows.
     */
    @Test fun aMadePasswordIsNeverWrittenIntoTheLoginOfAnotherHostOrOfNoPlace() {
        val s = session()
        val real = s.save(null, EntryDraft(title = "Example", user = "me", password = "real-pw", urls = listOf("https://example.com")))
        val shared = s.state.entry(real)!!
        now += 1000
        val held = Made.hold(s, "https://evil.example.com", null, "made-by-eusafe-1")!!
        // the rule itself: the parent's login is not this host's
        assertFalse(Made.mayUpdate(shared, "https://evil.example.com", null))
        assertTrue(Made.mayUpdate(shared, "https://www.example.com/login", null))
        assertFalse("https is never updated from http", Made.mayUpdate(shared, "http://example.com", null))
        assertFalse("no place, nothing to update", Made.mayUpdate(shared, null, null))
        assertFalse(Made.mayUpdate(shared, "", ""))
        // the yes carries the rule: asked for exactly, the parent's login is refused and left as it was
        assertNull(Made.keep(s, held, "https://evil.example.com", null, "me", into = real, exact = true))
        assertEquals("real-pw", s.state.entry(real)!!.current.password)
        assertEquals(1, s.state.made.size)
        // the very host: updated as ever
        now += 1000
        val here = Made.hold(s, "https://example.com/change", null, "made-by-eusafe-2")!!
        assertEquals(Made.Saved.UPDATED, Made.keep(s, here, "https://example.com/change", null, "me", into = real, exact = true))
        assertEquals("made-by-eusafe-2", s.state.entry(real)!!.current.password)
        // an archived login, another kind and a deleted one are never updated
        val note = s.save(null, EntryDraft(kind = EntryVersion.KIND_NOTE, title = "n", urls = listOf("https://example.com")))
        assertFalse(Made.mayUpdate(s.state.entry(note)!!, "https://example.com", null))
        assertEquals("evil.example.com", Made.madeFor(s.state.entry(held)!!))
    }

    @Test fun yesAtFillCanUpdateTheLoginThatIsThere() {
        val s = session()
        val login = s.save(null, EntryDraft(title = "Shop", user = "me", password = "old-pw", urls = listOf("https://shop.example.com")))
        val elsewhere = s.save(null, EntryDraft(title = "Bank", user = "me", password = "bank-pw", urls = listOf("https://bank.example.com")))
        now += 1000
        val held = Made.hold(s, site, null, "new-Made-9")!!
        now += 1000
        assertNull(Made.keep(s, held, site, null, "me", into = elsewhere))      // never into another site's login
        assertEquals("bank-pw", s.state.entry(elsewhere)!!.current.password)
        assertEquals(Made.Saved.UPDATED, Made.keep(s, held, site, null, "me", into = login))
        assertEquals(listOf("old-pw", "new-Made-9"), s.state.entry(login)!!.versions.map { it.password })
        assertTrue(s.state.made.isEmpty())
        assertEquals(Made.Submit.Known, Made.onSubmit(s.state, site, null, "me", "new-Made-9"))
    }

    @Test fun withTheUsernameTypedTheRightLoginIsUpdated() {
        val s = session()
        val a = s.save(null, EntryDraft(title = "Shop A", user = "a", password = "pw-a", urls = listOf("https://shop.example.com")))
        val b = s.save(null, EntryDraft(title = "Shop B", user = "b", password = "pw-b", urls = listOf("https://shop.example.com")))
        now += 1000
        Made.hold(s, site, null, "new-Made-9")
        now += 1000
        val x = Made.onSubmit(s.state, site, null, "b", "new-Made-9")
        assertTrue(x is Made.Submit.Update && x.login.uid == b)
        // two logins and no username: not guessed; the held one becomes its own login
        assertTrue(Made.onSubmit(s.state, site, null, "", "new-Made-9") is Made.Submit.FromHeld)
        Made.save(s, site, null, "b", "new-Made-9")
        assertEquals("pw-a", s.state.entry(a)!!.current.password)
        assertEquals("new-Made-9", s.state.entry(b)!!.current.password)
    }

    @Test fun anOrdinarySignInIsAsBefore() {
        val s = session()
        assertEquals(Made.Submit.New, Made.onSubmit(s.state, site, null, "me", "typed"))
        assertEquals(Made.Saved.ADDED, Made.save(s, site, null, "me", "typed", "Shop"))
        assertEquals(Made.Saved.KNOWN, Made.save(s, site, null, "me", "typed"))
        now += 1000
        assertEquals(Made.Saved.UPDATED, Made.save(s, site, null, "me", "typed-2"))
        assertEquals(listOf("typed", "typed-2"), s.state.kept.single().versions.map { it.password })
        assertNotEquals(Made.Submit.Known, Made.onSubmit(s.state, site, null, "other", "typed-2"))
    }

    /** 2026-12-24: a password made at another host of the site is held as an entry of its own, never as a version of the first host's. */
    @Test fun aMadePasswordIsHeldUnderExactlyTheHostItWasMadeAt() {
        val s = session()
        val home = "https://example.com/join"; val other = "https://evil.example.com/x"
        val first = Made.hold(s, home, null, "made-at-home-1")!!
        now += 1000
        val second = Made.hold(s, other, null, "made-at-other-2")!!
        assertNotEquals(first, second)
        // the first host's entry is as it was: its password, its one version, its address
        assertEquals("made-at-home-1", s.state.entry(first)!!.current.password)
        assertEquals(1, s.state.entry(first)!!.versions.size)
        assertEquals(listOf("https://example.com"), s.state.entry(first)!!.current.urls)
        assertEquals(listOf("https://evil.example.com"), s.state.entry(second)!!.current.urls)
        // made again at each host: a version of that host's own entry
        now += 1000
        assertEquals(second, Made.hold(s, other, null, "made-at-other-3"))
        assertEquals(first, Made.hold(s, home, null, "made-at-home-4"))
        assertEquals(listOf("made-at-home-1", "made-at-home-4"), s.state.entry(first)!!.versions.map { it.password })
        assertEquals(listOf("made-at-other-2", "made-at-other-3"), s.state.entry(second)!!.versions.map { it.password })
        // "www." aside is the same host; an app keeps one entry as before
        assertEquals(first, Made.hold(s, "https://www.example.com/", null, "made-at-home-4"))
        val app = Made.hold(s, null, "com.example.app", "app-1")!!
        now += 1000
        assertEquals(app, Made.hold(s, null, "com.example.app", "app-2"))
    }

    @Test fun aLocalMacNeedsTheOpenVaultAndIsItsOwnKey() {
        val e = ByteArray(32) { (it * 3 + 1).toByte() }
        val keys = VaultKeys.of(e); val again = VaultKeys.of(e); val others = VaultKeys.of(ByteArray(32) { (it * 7 + 5).toByte() })
        val data = "what is kept".toByteArray()
        val mac = keys.localMac("bridge", data)
        assertEquals(32, mac.size)
        assertTrue(mac.contentEquals(again.localMac("bridge", data)))                    // the words alone make it again
        assertTrue(!mac.contentEquals(keys.localMac("other", data)))                     // a label is a key of its own
        assertTrue(!mac.contentEquals(keys.localMac("bridge", "what is kept!".toByteArray())))
        assertTrue(!mac.contentEquals(others.localMac("bridge", data)))
        keys.wipe()
        assertTrue(runCatching { keys.localMac("bridge", data) }.isFailure)              // locked: none is made
    }

    @Test fun heldAndSiteEntriesGoThroughExportAndBack() {
        val s = session()
        Made.hold(s, site, null, "held-pw-1")
        SiteMemory.remember(s, site, null, Choice(14, symbols = false))
        val sealed = Export.sealed(s.state.entries, "export pass".toCharArray(), now, cost = Hard.LIGHT)
        val other = session()
        other.importItems(Export.openSealed(sealed, "export pass".toCharArray())!!.items)
        assertEquals("held-pw-1", Made.held(other.state, site, null).single().current.password)
        assertEquals(Choice(14, symbols = false), SiteMemory.choice(other.state, site, null))
    }
}

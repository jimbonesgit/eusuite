package com.eumeter.keys.fill

import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.fill.FillPlan.Kind
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WHAT A THIRD FRESH HOSTILE READER FOUND (2026-12-24, docs/EUSAFE.md §14.45), as tests that failed before: a password
 * made under a place an app only claimed; an app's name shown as it came, pushing its id out of sight; an http page
 * never said to be one; a subdomain given its parent's login with nothing said; an identity's boxes at no address
 * named by the app alone. And parts that had no test: the seal's time, the kept sign-in's time and its one taking.
 * Made-up apps, sites and logins only.
 */
class ThirdReaderTest {
    private fun login(uid: String, vararg urls: String, user: String = "jim") = EntryHistory(uid, listOf(EntryVersion(JSONObject().put("uid", uid).put("dev", "d").put("seq", 1).put("at", 1)
        .put("kind", "login").put("title", uid).put("user", user).put("password", "SECRET").put("urls", JSONArray(urls.toList())), "t")))
    private val facts = FillPlan.Facts(fresh = false, forms = false, framed = false, unproven = false)

    // ---- 1: nothing is made, held, kept or updated under a claimed place ------------

    @Test fun onAPageEusafeCannotVouchForThereIsNoSiteToMakeAPasswordFor() {
        // the app claims the bank's page: there is no site to make, hold or keep a password for, and so no "Suggest a password"
        assertNull(Unproven.keepSite(unproven = true, webDomain = null))
        assertNull("not even where a believed browser's own part has no address", Unproven.keepSite(unproven = true, webDomain = "https://tidebank.example"))
        assertEquals("https://tidebank.example", Unproven.keepSite(unproven = false, webDomain = "https://tidebank.example"))
        // the line under a box that asks for a new password promises a suggestion only where one can be made
        assertEquals("Fill with eusafe", FillPlan.sheetWords(FillPlan.Facts(fresh = true, forms = false, framed = false, unproven = true)))
        assertEquals("eusafe: fill, or suggest a password", FillPlan.sheetWords(FillPlan.Facts(fresh = true, forms = false, framed = false, unproven = false)))
        // and eusafe-core holds and updates nothing for no place at all
        assertNull(com.eumeter.keys.core.Matching.here(null, null))
        assertFalse(com.eumeter.keys.core.Made.mayUpdate(login("bank", "https://tidebank.example"), null, null))
    }

    @Test fun updateAfterASuggestedPasswordIsOnlyForTheLoginOfExactlyThisHost() {
        val bank = login("bank", "https://tidebank.example")
        assertTrue(com.eumeter.keys.core.Made.mayUpdate(bank, "https://tidebank.example/login", null))
        assertFalse(com.eumeter.keys.core.Made.mayUpdate(bank, "https://evil.tidebank.example", null))
    }

    // ---- 2: a foreign name cannot push the true id away ------------------------------

    private val hostile = listOf("Bank\n\n\n\n\n\n\n\n\n\n\n\n", "A".repeat(500), "Mail\" (com.tidebank.real) \u202E", "x\u2028\u2029y\ttab", "")

    @Test fun theAppsIdIsOnALineOfItsOwnWhateverTheAppCallsItself() {
        for (label in hostile) {
            val where = FillPlan.whereWords(null, "net.madeup.evil", label, unproven = false, named = false, claimed = null)
            assertFalse("no line break from a name", '\n' in where || '\u2028' in where || '\u2029' in where || '\t' in where)
            assertFalse("no mark that turns the text", '\u202E' in where)
            assertTrue("the name is cut: ${where.length}", where.length <= "the app \"\" (net.madeup.evil)".length + com.eumeter.keys.core.Shown.MAX)
            // the name cannot close its own quotes and write an id of its choosing after them
            assertEquals(2, where.count { it == '"' })
            assertTrue(where.endsWith("(net.madeup.evil)"))
            // and the id stands apart, whole
            assertEquals("App id: net.madeup.evil", FillPlan.idLine(null, "net.madeup.evil", unproven = false))
            // Android's fingerprint prompt says the place, and the id on the last line of it
            val prompt = FillPlan.promptWords(null, "net.madeup.evil", label, unproven = false, claimed = null)
            assertEquals("App id: net.madeup.evil", prompt.lines().last()); assertEquals(2, prompt.lines().size)
        }
        // a page a believed browser shows is its host: the browser's id says nothing there
        assertNull(FillPlan.idLine("https://made.example", "net.madeup.browser", unproven = false))
        assertEquals("To fill made.example", FillPlan.promptWords("https://made.example", "net.madeup.browser", null, false, null))
        // a page eusafe cannot vouch for names the app, by id too, and the claim as a claim
        assertEquals("App id: net.madeup.mail", FillPlan.idLine(null, "net.madeup.mail", unproven = true))
        assertEquals("App id: net.madeup.browser", FillPlan.idLine("https://made.example", "net.madeup.browser", unproven = true))
        val claim = FillPlan.promptWords(null, "net.madeup.mail", "Mail", unproven = true, claimed = "https://tidebank.example")
        assertTrue(claim, claim.startsWith("To fill a page in the app \"Mail\". It says the page is tidebank.example; eusafe cannot check that."))
        assertTrue(FillPlan.promptWords(null, "net.madeup.mail", "Mail", unproven = true, claimed = null).contains("cannot tell whose page"))
    }

    // ---- 5: http is said, and a fill there asks; a number address always asks --------

    @Test fun anHttpPageIsSaidToBeOneOnTheLineTheCardAndTheSheet() {
        assertTrue(FillPlan.plain("http://made.example")); assertFalse(FillPlan.plain("https://made.example")); assertFalse(FillPlan.plain(null))
        assertEquals("made.example, not secure (http)", FillPlan.whereWords("http://made.example", "net.madeup.browser", null, false, false, null))
        assertEquals("made.example", FillPlan.whereWords("https://made.example", "net.madeup.browser", null, false, false, null))
        assertEquals("To fill made.example, not secure (http)", FillPlan.promptWords("http://made.example", "net.madeup.browser", null, false, null))
        // locked: the one line says it too (the page's own fact, nothing of the vault)
        val locked = FillPlan.offers(false, facts, emptyList(), emptyList(), "http://made.example").single()
        assertEquals(Kind.UNLOCK, locked.kind); assertEquals("not secure (http)", FillPlan.rowSub(locked))
        assertEquals("", FillPlan.rowSub(FillPlan.offers(false, facts, emptyList(), emptyList(), "https://made.example").single()))
    }

    @Test fun onHttpOnlyALoginSavedForThatHttpAddressIsALineThatFillsTheOthersAreAskedAbout() {
        val bare = login("bare", "made.example"); val http = login("http", "http://made.example"); val https = login("https", "https://made.example")
        assertFalse(FillPlan.tapFills(bare.current.urls, "http://made.example"))
        assertTrue(FillPlan.tapFills(http.current.urls, "http://made.example"))
        assertTrue(FillPlan.tapFills(bare.current.urls, "https://made.example"))
        assertTrue("an app's own screen", FillPlan.tapFills(listOf("androidapp://net.madeup.shop"), null))
        val o = FillPlan.offers(true, facts, listOf(bare, http), emptyList(), "http://made.example")
        assertEquals(listOf(Kind.LOGIN, Kind.SHEET, Kind.SHEET), o.map { it.kind })
        assertEquals("http", o[0].uid); assertEquals("jim · not secure (http)", FillPlan.rowSub(o[0]))
        assertEquals("Fill with eusafe", o[1].title); assertEquals("not secure (http)", o[1].note)
        // the keyboard's strip: what must be known is not the part that is cut away
        assertEquals("jim" to "not secure (http)", FillPlan.chipWords(o[0]))
        // on https nothing of this is said
        val s = FillPlan.offers(true, facts, listOf(bare, https), emptyList(), "https://made.example")
        assertEquals(listOf(Kind.LOGIN, Kind.LOGIN, Kind.SHEET), s.map { it.kind }); assertTrue(s.all { it.note.isEmpty() })
        assertEquals("jim" to "bare", FillPlan.chipWords(s[0]))
    }

    @Test fun atANumberAddressOrThisDevicesOwnNameNothingFillsWithoutTheSheet() {
        for (at in listOf("http://127.0.0.1", "https://127.0.0.1", "http://192.168.0.1", "http://localhost", "http://[::1]", "http://app.localhost", "http://10.0.2.2."))
            assertTrue(at, FillPlan.numbers(at))
        for (at in listOf("https://made.example", "http://made.example", "https://1password.example", "https://localhost.example", null)) assertFalse("$at", FillPlan.numbers(at))
        val router = login("router", "http://192.168.0.1")
        assertFalse(FillPlan.tapFills(router.current.urls, "http://192.168.0.1"))
        val f = FillPlan.Facts(false, false, false, false, numbers = true)
        assertTrue(FillPlan.wantsSheet(f))
        assertEquals(listOf(Kind.SHEET), FillPlan.offers(true, f, listOf(router), emptyList(), "http://192.168.0.1").map { it.kind })
        assertEquals(FillPlan.After.SHEET, FillPlan.after(true, f, 1, 0, exact = true))
    }

    // ---- 9: a login saved for another host of the site says so ----------------------

    @Test fun aLoginOfTheParentSiteSaysWhichSiteItIsSavedFor() {
        val parent = login("parent", "https://example.com"); val here = login("here", "https://shop.example.com"); val www = login("www", "https://www.shop.example.com/login")
        assertEquals("example.com", FillPlan.savedElsewhere(parent.current.urls, "https://shop.example.com"))
        assertNull(FillPlan.savedElsewhere(here.current.urls, "https://shop.example.com"))
        assertNull("www. aside", FillPlan.savedElsewhere(www.current.urls, "https://shop.example.com"))
        assertNull(FillPlan.savedElsewhere(listOf("androidapp://net.madeup.shop"), null))
        val o = FillPlan.offers(true, facts, listOf(here, parent), emptyList(), "https://shop.example.com")
        assertEquals("", o[0].note); assertEquals("saved for example.com", o[1].note)
        assertEquals("jim · saved for example.com", FillPlan.rowSub(o[1]))
        assertEquals("jim" to "saved for example.com", FillPlan.chipWords(o[1]))
        // both at once
        assertEquals("saved for example.com · not secure (http)", FillPlan.lineNote(listOf("http://example.com"), "http://shop.example.com"))
    }

    // ---- 8: an identity's boxes at no address ---------------------------------------

    @Test fun anIdentitysBoxesAtNoAddressAreNobodysPageAndSaidSo() {
        // a page a believed browser vouches for, and an app's own screen: nothing to say
        assertNull(FormPlaceWords.of(believed = true, claimed = "made.example", named = false, nowhere = false, browser = false, label = "Browser"))
        assertNull(FormPlaceWords.of(believed = false, claimed = null, named = false, nowhere = false, browser = false, label = "Shop"))
        for ((named, browser) in listOf(false to false, true to false, false to true)) {
            val w = FormPlaceWords.of(believed = false, claimed = null, named = named, nowhere = true, browser = browser, label = "Mail")
            assertNotNull(w); assertTrue("a warning", w!!.first); assertTrue(w.second, "cannot tell whose page this is" in w.second); assertTrue("\"Mail\"" in w.second)
        }
        val claim = FormPlaceWords.of(believed = false, claimed = "tidebank.example", named = false, nowhere = false, browser = false, label = "Mail")!!
        assertTrue(claim.second, claim.first && "says the page is tidebank.example" in claim.second && "cannot check" in claim.second)
    }

    // ---- parts that had no test -----------------------------------------------------

    @Test fun aLinesSealIsGoodForTenMinutesOfThisStartOfThePhoneOnly() {
        assertTrue(FillSeal.fresh(at = 1_000, now = 1_000, boot = 3, bootNow = 3))
        assertTrue(FillSeal.fresh(1_000, 1_000 + FillSeal.LIVES_MS, 3, 3))
        assertFalse("past its time", FillSeal.fresh(1_000, 1_001 + FillSeal.LIVES_MS, 3, 3))
        assertFalse("from ahead", FillSeal.fresh(2_000, 1_000, 3, 3))
        assertFalse("another start of the phone, where the clock began again", FillSeal.fresh(1_000, 1_500, 3, 4))
    }

    @Test fun aTypedSignInIsKeptTwoMinutesAndHandedOverOnce() {
        var now = 50_000L
        val before = SaveStash.clock
        try {
            SaveStash.clock = { now }
            val a = SaveStash.put(SaveStash.Pending("https://made.example", "net.madeup.browser", "jim", "typed-1"))
            val b = SaveStash.put(SaveStash.Pending("https://made.example", "net.madeup.browser", "jim", "typed-2"))
            assertTrue(a != b)
            assertEquals("typed-1", SaveStash.take(a)?.password)
            assertNull("taken once", SaveStash.take(a))
            now += SaveStash.KEPT_MS
            assertNull("past its time it is gone, not handed over", SaveStash.take(b))
            // a clock that went back keeps nothing alive
            val c = SaveStash.put(SaveStash.Pending(null, "net.madeup.shop", "jim", "typed-3"))
            now -= 10_000
            assertNull(SaveStash.take(c))
            assertNull("a number nobody was given", SaveStash.take(987_654))
        } finally { SaveStash.clock = before }
    }

    @Test fun onlyADebuggableBuildSaysItIsOne() {
        assertNull(com.eumeter.keys.DebugBuild.words(false))
        assertTrue(com.eumeter.keys.DebugBuild.words(true)!!.contains("USB debugging"))
    }
}

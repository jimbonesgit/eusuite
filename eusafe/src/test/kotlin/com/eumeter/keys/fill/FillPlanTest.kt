package com.eumeter.keys.fill

import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.fill.FillPlan.After
import com.eumeter.keys.fill.FillPlan.Kind
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WHAT EUSAFE OFFERS UNDER A BOX IN ANOTHER APP ([FillPlan]; docs/EUSAFE.md §14.39), on plain values: locked, it says
 * nothing of the vault; open, one line per login of the place; never a password in a line; and what an unlock may
 * do by itself. Made-up logins only.
 */
class FillPlanTest {
    private fun login(uid: String, title: String, user: String) = EntryHistory(uid, listOf(EntryVersion(JSONObject().put("uid", uid).put("dev", "d").put("seq", 1).put("at", 1)
        .put("kind", "login").put("title", title).put("user", user).put("password", "SECRET-$uid").put("urls", JSONArray(listOf("https://made.example"))), "t")))
    private val plain = FillPlan.Facts(fresh = false, forms = false, framed = false, unproven = false)
    private val one = login("a", "Made up", "jim@made.example")
    private val two = login("b", "Made up, work", "work@made.example")

    @Test fun lockedSaysNothingOfTheVault() {
        for (matching in listOf(emptyList(), listOf(one), listOf(one, two))) {
            val o = FillPlan.offers(false, plain, matching, emptyList())
            assertEquals(listOf(Kind.UNLOCK), o.map { it.kind })
            assertEquals("Unlock eusafe", o.single().title)
            assertEquals("", o.single().sub)
            assertEquals(null, o.single().uid)
        }
    }

    @Test fun openOneLinePerLoginThenTheSearch() {
        val o = FillPlan.offers(true, plain, listOf(one, two), emptyList())
        assertEquals(listOf(Kind.LOGIN, Kind.LOGIN, Kind.SHEET), o.map { it.kind })
        assertEquals(listOf("Made up", "Made up, work", "Search eusafe"), o.map { it.title })
        assertEquals(listOf("jim@made.example", "work@made.example", ""), o.map { it.sub })
        assertEquals(listOf("a", "b", null), o.map { it.uid })
        // no login of the place: the search alone
        assertEquals(listOf(Kind.SHEET), FillPlan.offers(true, plain, emptyList(), emptyList()).map { it.kind })
    }

    @Test fun everyLineHasWordsAndNeverAPassword() {
        val untitled = login("c", "", "")
        val suggested = AppSites.Suggestion(two, AppSites.Why.NAME, "made.example")
        val all = FillPlan.offers(false, plain, listOf(one), emptyList()) + FillPlan.offers(true, plain, listOf(one, two, untitled), emptyList()) +
            FillPlan.offers(true, plain, emptyList(), listOf(suggested)) + FillPlan.offers(true, FillPlan.Facts(true, false, false, false), listOf(one), emptyList())
        for (o in all) {
            assertTrue("a line with no words", o.title.isNotBlank())
            assertFalse("a password in a line", "SECRET" in o.title || "SECRET" in o.sub)
        }
    }

    @Test fun manyLoginsAreCutAndTheSearchStaysLast() {
        val many = (1..9).map { login("u$it", "Login $it", "user$it") }
        val o = FillPlan.offers(true, plain, many, emptyList())
        assertEquals(FillPlan.MAX_LOGINS + 1, o.size)
        assertEquals(Kind.SHEET, o.last().kind)
    }

    @Test fun aSuggestionIsMarkedAndOnlyWhereThePlaceHasNoLoginOfItsOwn() {
        val s = AppSites.Suggestion(two, AppSites.Why.PACKAGE, "made.example")
        val o = FillPlan.offers(true, plain, emptyList(), listOf(s))
        assertEquals(listOf(Kind.SUGGESTED, Kind.SHEET), o.map { it.kind })
        assertTrue(o.first().sub.endsWith("suggested for this app"))
        // on a keyboard's strip the end of a chip is cut away: there the word comes first
        assertTrue(FillPlan.chipWords(o.first()).first.startsWith("Suggested: "))
        assertFalse("suggested for this app" in FillPlan.chipWords(o.first()).second)
        assertEquals(o.last().title to o.last().sub, FillPlan.chipWords(o.last()))
        assertEquals(AppSites.Why.PACKAGE, o.first().why)
        // the place has its own login: no suggestion beside it
        assertEquals(listOf(Kind.LOGIN, Kind.SHEET), FillPlan.offers(true, plain, listOf(one), listOf(s)).map { it.kind })
    }

    @Test fun aFillThatWantsAWordFirstIsOneLineToTheSheet() {
        for (f in listOf(FillPlan.Facts(true, false, false, false), FillPlan.Facts(false, true, false, false), FillPlan.Facts(false, false, true, false), FillPlan.Facts(false, false, false, true))) {
            val o = FillPlan.offers(true, f, listOf(one, two), emptyList())
            assertEquals("no login's own line where the sheet must ask first", listOf(Kind.SHEET), o.map { it.kind })
            assertEquals(After.SHEET, FillPlan.after(true, f, 1, 0, exact = true))
        }
        assertEquals("eusafe: fill, or suggest a password", FillPlan.offers(true, FillPlan.Facts(true, false, false, false), listOf(one), emptyList()).single().title)
    }

    @Test fun onlyAnUnlockMadeForThisFillFillsByItself() {
        assertEquals(After.FILL_ONE, FillPlan.after(unlockedHere = true, plain, matching = 1, suggested = 0, exact = true))
        // eusafe was open already: the lines are shown, the tap on one fills
        assertEquals(After.LIST, FillPlan.after(unlockedHere = false, plain, matching = 1, suggested = 0, exact = true))
        assertEquals(After.LIST, FillPlan.after(true, plain, 2, 0, exact = true))
        // a suggestion is never filled by an unlock: its line, then its card
        assertEquals(After.LIST, FillPlan.after(true, plain, 0, 1, exact = false))
        // nothing for the place: eusafe's sheet, with the search
        assertEquals(After.SHEET, FillPlan.after(true, plain, 0, 0, exact = false))
    }

    /** docs/EUSAFE.md §14.41, 7a: a page at evil.example.com is of example.com's "site"; its one login is listed there, never filled by the unlock. */
    @Test fun theUnlockFillsOnlyALoginOfExactlyThisHost() {
        val parent = login("p", "Example", "me")   // saved for https://made.example
        assertTrue(com.eumeter.keys.core.Matching.matches(parent.current, "https://evil.made.example", null))
        assertFalse(com.eumeter.keys.core.Matching.exact(parent.current, "https://evil.made.example"))
        assertTrue(com.eumeter.keys.core.Matching.exact(parent.current, "https://www.made.example"))
        assertEquals(After.LIST, FillPlan.after(unlockedHere = true, plain, matching = 1, suggested = 0, exact = false))
    }

    /** §14.41, 5e: an app is named as an app, with its id; a name that reads as a site is still shown as a name. */
    /** §14.44, 11: a login saved with no scheme is listed on an http page and filled at the tap, never by the unlock. */
    @Test fun theUnlockFillsOnHttpOnlyALoginWhoseOwnLineSaysHttp() {
        assertTrue(FillPlan.unlockFills(listOf("tidebank.example"), "https://tidebank.example"))
        assertTrue(FillPlan.unlockFills(listOf("https://www.tidebank.example/login"), "https://tidebank.example"))
        assertFalse("no scheme saved, an http page", FillPlan.unlockFills(listOf("tidebank.example"), "http://tidebank.example"))
        assertFalse("https saved, an http page", FillPlan.unlockFills(listOf("https://tidebank.example"), "http://tidebank.example"))
        assertTrue("the line itself says http", FillPlan.unlockFills(listOf("http://intranet.madeup.example"), "http://intranet.madeup.example"))
        assertFalse("another host of the site", FillPlan.unlockFills(listOf("https://tidebank.example"), "https://evil.tidebank.example"))
        assertTrue("an app's own screen: the app's own login", FillPlan.unlockFills(listOf("androidapp://net.madeup.one#aa"), null))
        assertFalse("a page whose scheme is not told", FillPlan.unlockFills(listOf("tidebank.example"), "tidebank.example"))
    }

    @Test fun theWordsForThePlaceNeverLetAnAppsNameReadAsASite() {
        assertEquals("tidebank.example", FillPlan.whereWords("https://tidebank.example", "com.android.chrome", null, false, false, null))
        val app = FillPlan.whereWords(null, "net.madeup.lookalike", "google.com", false, false, null)
        assertEquals("the app \"google.com\" (net.madeup.lookalike)", app)
        val inApp = FillPlan.whereWords(null, "net.madeup.mail", "Mail", true, false, "https://evil.example")
        assertTrue(inApp, inApp.startsWith("a page inside the app \"Mail\" (net.madeup.mail)") && inApp.endsWith("says the page is evil.example"))
        val named = FillPlan.whereWords(null, "com.brave.browser", "Brave", true, true, null)
        assertTrue(named, named.startsWith("a page in the browser \"Brave\" (com.brave.browser)") && "says" !in named)
    }

    @Test fun aSealIsOverEveryPartAndNoTwoSetsOfPartsMakeOneText() {
        val key = ByteArray(32) { it.toByte() }
        val a = FillSeal.mac(key, FillSeal.text(7, 1, "unlock", "net.madeup.cornershop", "", 1000L, 3))
        // the same parts: the same seal; any one part changed: another
        assertTrue(a.contentEquals(FillSeal.mac(key, FillSeal.text(7, 1, "unlock", "net.madeup.cornershop", "", 1000L, 3))))
        for (other in listOf(
            FillSeal.text(8, 1, "unlock", "net.madeup.cornershop", "", 1000L, 3), FillSeal.text(7, 2, "unlock", "net.madeup.cornershop", "", 1000L, 3),
            FillSeal.text(7, 1, "fill", "net.madeup.cornershop", "", 1000L, 3), FillSeal.text(7, 1, "unlock", "net.madeup.other", "", 1000L, 3),
            FillSeal.text(7, 1, "unlock", "net.madeup.cornershop", "tidebank.example", 1000L, 3),
        )) assertFalse(a.contentEquals(FillSeal.mac(key, other)))
        // parts that run together are not one text: an app id that ends as a site begins
        assertFalse(FillSeal.text(1, 1, "unlock", "a.b", "c", 1000L, 3) == FillSeal.text(1, 1, "unlock", "a.", "bc", 1000L, 3))
        assertFalse(FillSeal.text(1, 11, "unlock", "a", "", 1000L, 3) == FillSeal.text(11, 1, "unlock", "a", "", 1000L, 3))
        // made at another time: another seal; and a line is good for ten minutes, never from a clock ahead
        assertFalse(a.contentEquals(FillSeal.mac(key, FillSeal.text(7, 1, "unlock", "net.madeup.cornershop", "", 1001L, 3))))
        assertTrue(FillSeal.fresh(1000L, 1000L + FillSeal.LIVES_MS, 3, 3))
        assertFalse(FillSeal.fresh(1000L, 1001L + FillSeal.LIVES_MS, 3, 3))
        assertFalse(FillSeal.fresh(2000L, 1000L, 3, 3))
        // (§14.41, 7c) the phone started again since: its clock began again, and a line from before counts for nothing
        assertFalse(FillSeal.fresh(1000L, 1500L, 3, 4))
        assertFalse(a.contentEquals(FillSeal.mac(key, FillSeal.text(7, 1, "unlock", "net.madeup.cornershop", "", 1000L, 4))))
        // a page an app only claims is never the same place as that page in a browser eusafe believes
        val believed = Form(emptyList(), emptyList(), "https://tidebank.example", "net.madeup.x")
        val claimed = Form(emptyList(), emptyList(), null, "net.madeup.x", unproven = true, claimed = "https://tidebank.example")
        assertFalse(FillSeal.place(believed) == FillSeal.place(claimed))
        assertTrue(FillSeal.Who("net.madeup.x", FillSeal.place(claimed)).isFor(claimed))
        assertFalse(FillSeal.Who("net.madeup.x", FillSeal.place(claimed)).isFor(believed))
        // another key (another phone, or none of eusafe's): another seal
        assertFalse(a.contentEquals(FillSeal.mac(ByteArray(32) { 1 }, FillSeal.text(7, 1, "unlock", "net.madeup.cornershop", "", 1000L, 3))))
    }
}

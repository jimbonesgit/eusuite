package com.eumeter.keys.fill

import com.eumeter.keys.fill.Classifier.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WHICH LOGIN BOXES OF A SCREEN ARE FILLED, AND FOR WHICH SITE (docs/EUSAFE.md §14.12, finding 3): the walk's
 * rule on plain values, as [FormRules] has it for identities and cards. Each test is a screen as a browser
 * reports one: boxes in the order of the view tree, each with the page or frame it sits in.
 */
class LoginRulesTest {
    private val bank = "https://bank.example"
    private val evil = "https://evil.example"
    private fun user(origin: String?, top: String? = origin, focused: Boolean = false) = LoginRules.Box(Role.USERNAME, origin, top, focused)
    private fun pass(origin: String?, top: String? = origin, focused: Boolean = false) = LoginRules.Box(Role.PASSWORD, origin, top, focused)

    /**
     * docs/EUSAFE.md §14.44, 1. "In a page" was decided only by a web domain being set. A form in a frame the engine
     * reports no host for (srcdoc, about:blank written by script, data:) read as the app's own screen, and the
     * app's own login went in at the unlock.
     */
    @Test fun aPageWithNoAddressIsAPageAndNeverTheAppsOwnScreen() {
        val none = LoginRules.NO_HOST
        // the walk: a web view's class or HTML told for a node makes a page where no address is around it
        assertEquals(none, LoginRules.placeOf(null, null, null, page = true))
        assertEquals(none, LoginRules.placeOf(null, "https", " ".trim(), page = true))
        assertNull("an app's own view stays the app's own", LoginRules.placeOf(null, null, null, page = false))
        assertEquals("https://bank.example", LoginRules.placeOf(null, "HTTPS", "Bank.Example", page = true))
        assertEquals("a frame with no address inside a page that has one is that page's", bank, LoginRules.placeOf(bank, null, null, page = true))
        assertEquals(none, LoginRules.placeOf(none, null, null, page = true))
        // what the engine was seen to report for a frame whose origin is nobody's (sandboxed, data:): the word "null"
        assertEquals("never a site called null", none, LoginRules.placeOf(null, null, "null", page = true))
        assertEquals("nor the page's around it", none, LoginRules.placeOf(bank, null, "null", page = true))
        assertEquals(none, LoginRules.placeOf(bank, "https", " NULL ", page = false))
        assertEquals("and what is in it stays there", none, LoginRules.placeOf(none, null, null, page = true))
        assertTrue(LoginRules.webClass("android.webkit.WebView")); assertTrue(LoginRules.webClass("org.mozilla.geckoview.GeckoView"))
        assertFalse(LoginRules.webClass("android.widget.EditText")); assertFalse(LoginRules.webClass(null))
        // the rule: nobody's place
        val p = LoginRules.pick(listOf(user(none, focused = true), pass(none)), browser = false)
        assertTrue(p.nowhere); assertNull(p.site); assertNull(p.claimed)
        assertEquals(listOf(0), p.usernames); assertEquals(listOf(1), p.passwords)
        assertTrue("so the screen is one eusafe cannot vouch for", ScreenRules.unproven(browser = false, named = false, login = p))
        // the app's own boxes beside such a page: where the person is decides, and the two are never one place
        val own = LoginRules.pick(listOf(user(null, focused = true), pass(null), pass(none)), browser = false)
        assertFalse(own.nowhere); assertEquals(listOf(1), own.passwords)
        assertFalse(ScreenRules.unproven(false, false, own))
        val page = LoginRules.pick(listOf(user(null), pass(null), pass(none, focused = true)), browser = false)
        assertTrue(page.nowhere); assertEquals(listOf(2), page.passwords); assertTrue(page.usernames.isEmpty())
        // a frame that names a site inside a page with no address is said as a frame
        assertEquals(LoginRules.NO_ADDRESS_WORDS, LoginRules.pick(listOf(pass(bank, top = none, focused = true)), browser = true).inside)
    }

    /** docs/EUSAFE.md §14.44, 2: in a browser eusafe believes, boxes at no address (a hostless frame, the browser's own screen) are no site, and no place of the browser's. */
    @Test fun inABelievedBrowserBoxesAtNoAddressAreUnproven() {
        for (at in listOf(LoginRules.NO_HOST, null)) {
            val p = LoginRules.pick(listOf(user(at, focused = true), pass(at)), browser = true)
            assertNull(p.site); assertNull(p.claimed)
            assertTrue("at ${at ?: "the browser's own screen"}", ScreenRules.unproven(browser = true, named = false, login = p))
        }
        val b = LoginRules.pick(listOf(user(bank, focused = true), pass(bank)), browser = true)
        assertFalse(ScreenRules.unproven(true, false, b))
        // a screen of a believed browser with no login box at all (an address form on a page) is not made unproven by this
        assertFalse(ScreenRules.unproven(true, false, LoginRules.pick(emptyList(), browser = true)))
    }

    @Test fun aFrameOfAnotherSiteNeitherNamesTheSiteNorGetsTheBoxesFilled() {
        // the bank's own page, the person in its username box; further down the tree an advertiser's frame with a password box of its own
        val p = LoginRules.pick(listOf(user(bank, focused = true), pass(bank), pass(evil, top = bank)), browser = true)
        assertEquals("the site is the page's, not the last frame's", bank, p.site)
        assertEquals(listOf(0), p.usernames)
        assertEquals("the frame's box is not among those filled", listOf(1), p.passwords)
        assertNull(p.inside)
    }

    @Test fun aPageCannotBorrowTheSiteOfAFrameItEmbeds() {
        // a look-alike page with its own boxes (the person is in one), and the bank's real sign-in page in a frame below
        val p = LoginRules.pick(listOf(user(evil, focused = true), pass(evil), user(bank, top = evil), pass(bank, top = evil)), browser = true)
        assertEquals("the site is the page the person is typing in", evil, p.site)
        assertEquals(listOf(0), p.usernames); assertEquals(listOf(1), p.passwords)
        assertNull(p.inside)
    }

    @Test fun inAFrameOfAnotherSiteOnlyThatFramesBoxesAndItIsSaidToBeInside() {
        // the person is in the frame: its boxes alone, for the frame's own site, and the sheet is told it sits inside another site's page
        val p = LoginRules.pick(listOf(user(evil), pass(evil), user(bank, top = evil, focused = true), pass(bank, top = evil)), browser = true)
        assertEquals(bank, p.site)
        assertEquals(listOf(2), p.usernames); assertEquals(listOf(3), p.passwords)
        assertEquals("evil.example", p.inside)
    }

    @Test fun aFrameOfTheSameSiteIsThePagesOwn() {
        val login = "https://login.bank.example"
        val p = LoginRules.pick(listOf(user(login, top = bank, focused = true), pass(login, top = bank)), browser = true)
        assertEquals(login, p.site); assertNull(p.inside)
        assertEquals(listOf(0), p.usernames); assertEquals(listOf(1), p.passwords)
    }

    @Test fun withNoBoxInFocusAndSeveralFramesOnlyThePagesOwnBoxesCount() {
        val p = LoginRules.pick(listOf(pass(evil, top = bank), user(bank), pass(bank)), browser = true)
        assertEquals(bank, p.site)
        assertEquals(listOf(1), p.usernames); assertEquals(listOf(2), p.passwords)
    }

    @Test fun anHttpFrameIsItsOwnPlace() {
        val http = "http://bank.example"
        val p = LoginRules.pick(listOf(user(bank, focused = true), pass(bank), pass(http, top = bank)), browser = true)
        assertEquals(bank, p.site); assertEquals(listOf(1), p.passwords)
    }

    @Test fun anAppsOwnScreenIsOnePlaceAndTheBoxBeforeThePasswordIsTheUsername() {
        val p = LoginRules.pick(listOf(LoginRules.Box(null, null, null, false), pass(null)), browser = false)
        assertNull(p.site); assertNull(p.inside)
        assertEquals(listOf(0), p.usernames); assertEquals(listOf(1), p.passwords)
        // …but never a box of another frame
        val q = LoginRules.pick(listOf(LoginRules.Box(null, evil, bank, false), pass(bank, focused = true)), browser = true)
        assertTrue(q.usernames.isEmpty()); assertEquals(listOf(1), q.passwords)
    }

    /**
     * docs/EUSAFE.md §14.41, 1: a page shown INSIDE an app that is no browser. Until 2026-12-24 such a screen was "one
     * place, the app's": no site, not unproven, every box of it, so the app's own login went into whatever page it showed.
     */
    @Test fun aPageInsideAnAppIsAClaimAndNeverTheAppsOwnScreen() {
        val p = LoginRules.pick(listOf(user(evil, focused = true), pass(evil)), browser = false)
        assertNull("no site is believed", p.site)
        assertEquals("what the app says is handed on as its claim", evil, p.claimed)
        assertEquals(listOf(0), p.usernames); assertEquals(listOf(1), p.passwords)
        // the app's own boxes beside a page it shows: the person is in the app's own, and the page's boxes get nothing
        val own = LoginRules.pick(listOf(user(null, focused = true), pass(null), pass(evil)), browser = false)
        assertNull(own.claimed); assertNull(own.site); assertEquals(listOf(1), own.passwords)
        // ...and in the page's box: the page's alone, as a claim
        val page = LoginRules.pick(listOf(user(null), pass(null), pass(evil, focused = true)), browser = false)
        assertEquals(evil, page.claimed); assertEquals(listOf(2), page.passwords); assertTrue(page.usernames.isEmpty())
        // a frame of another site inside the page an app shows is said as that too
        assertEquals("evil.example", LoginRules.pick(listOf(pass(bank, top = evil, focused = true)), browser = false).inside)
        // a browser eusafe believes: unchanged
        val b = LoginRules.pick(listOf(user(bank, focused = true), pass(bank)), browser = true)
        assertEquals(bank, b.site); assertNull(b.claimed)
    }

    /** §14.41, 2: a browser that came with the phone is that browser; one of a browser's name that did not, signed by nobody eusafe knows, is not believed. */
    @Test fun aBrowserThatCameWithThePhoneIsBelievedAndTheSameNameInstalledLaterIsNot() {
        val list = emptyList<com.eumeter.keys.core.PasskeyCallers.Browser>(); val own = "11".repeat(32); val some = "22".repeat(32)
        assertTrue(Browsers.believed(list, own, "com.sec.android.app.sbrowser", some, system = true))
        assertTrue("whatever Android says of its signer", Browsers.believed(list, own, "com.sec.android.app.sbrowser", null, system = true))
        assertFalse(Browsers.believed(list, own, "com.sec.android.app.sbrowser", some, system = false))
        assertFalse("an app of the phone that is no browser by name", Browsers.believed(list, own, "com.madeup.oem.mail", some, system = true))
        assertFalse("the family's browser is known by eusafe's own certificate only", Browsers.believed(list, own, "com.eumeter.eubrowser", some, system = true))
    }

    /** Finding 8c: a browser is believed by its name AND who signed it, never by the name alone. */
    @Test fun anAppWithABrowsersNameButAnotherSignatureIsAnAppNotABrowser() {
        val real = "f0fd6c5b410f25cb25c3b53346c8972fae30f8ee7411df910480ad6b2d60db83"
        val other = "00".repeat(32); val own = "11".repeat(32)
        val list = listOf(com.eumeter.keys.core.PasskeyCallers.Browser("com.android.chrome", setOf(real)), com.eumeter.keys.core.PasskeyCallers.Browser("com.eumeter.eubrowser", setOf(other)))
        assertTrue("the real one", Browsers.believed(list, own, "com.android.chrome", real))
        assertTrue("an app installed under its name, signed by somebody else", !Browsers.believed(list, own, "com.android.chrome", other))
        assertTrue("one Android says nothing about", !Browsers.believed(list, own, "com.android.chrome", null))
        assertTrue("the family's browser, signed as eusafe is", Browsers.believed(list, own, "com.eumeter.eubrowser", own))
        assertTrue("an app under the family browser's name, signed otherwise", !Browsers.believed(list, own, "com.eumeter.eubrowser", other))
        assertTrue("a browser by name that is on no list is an app", !Browsers.believed(list, own, "com.brave.browser", other) && Browsers.named("com.brave.browser"))
    }

    @Test fun whichBoxesAskForANewPasswordIsJudgedWithinTheFrame() {
        val boxes = listOf(
            LoginRules.Box(Role.PASSWORD, bank, bank, true, Classifier.Pw(null, "current")), LoginRules.Box(Role.PASSWORD, bank, bank, false, Classifier.Pw(null, "new")),
            LoginRules.Box(Role.PASSWORD, evil, bank, false, Classifier.Pw(true, "new")))
        val p = LoginRules.pick(boxes, browser = true)
        assertEquals(listOf(0, 1), p.passwords)
        assertEquals("the frame's word is not the page's", listOf(1), p.fresh)
    }
}

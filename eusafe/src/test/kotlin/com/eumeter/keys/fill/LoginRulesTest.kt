package com.eumeter.keys.fill

import com.eumeter.keys.fill.Classifier.Role
import org.junit.Assert.assertEquals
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

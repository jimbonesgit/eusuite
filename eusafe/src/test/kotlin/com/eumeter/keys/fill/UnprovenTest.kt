package com.eumeter.keys.fill

import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.EntryVersion
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A PAGE EUSAFE CANNOT VOUCH FOR ([Unproven]; docs/EUSAFE.md §14.41): a page inside an app that is no browser, and a
 * browser eusafe does not know. What a fresh hostile reader found on 2026-12-24, as tests that failed before:
 * the app's own login went into any page the app showed, and a browser known only by its name was one place for
 * every site. Made-up apps, sites and logins only.
 */
class UnprovenTest {
    private val cert = "aa".repeat(32)
    private fun login(uid: String, vararg urls: String) = EntryHistory(uid, listOf(EntryVersion(JSONObject().put("uid", uid).put("dev", "d").put("seq", 1).put("at", 1)
        .put("kind", "login").put("title", uid).put("user", "jim").put("password", "SECRET").put("urls", JSONArray(urls.toList())), "t")))
    private val mail = AppSites.App("net.madeup.mail", "Mail", cert, emptySet())
    private val evil = "https://evil.example"
    private fun form(pkg: String, claimed: String?, named: Boolean = false) = Form(emptyList(), emptyList(), null, pkg, unproven = true, claimed = claimed, named = named)

    @Test fun theAppsOwnLoginIsNotThePagesTheAppShows() {
        // saved for the mail app (its id and signer), and one saved the old way, by the id alone
        val own = login("mail", AppSites.link("net.madeup.mail", cert)); val old = login("old", "androidapp://net.madeup.mail")
        val l = Unproven.lists(listOf(own, old), evil, named = false, app = mail)
        assertTrue("nothing is the place's own", l.own.isEmpty())
        assertTrue("nor is anything saved for the page it names", l.claims.isEmpty())
        assertEquals(listOf("mail", "old"), l.others.map { it.uid })
        // and no line under the box ever fills: such a screen is one line to the sheet, and the unlock fills nothing
        val f = FillOffers.facts(form("net.madeup.mail", evil))
        assertTrue(FillPlan.wantsSheet(f))
        assertEquals(listOf(FillPlan.Kind.SHEET), FillPlan.offers(true, f, listOf(own), emptyList()).map { it.kind })
        assertEquals(FillPlan.After.SHEET, FillPlan.after(true, f, 1, 0, exact = true))
    }

    @Test fun onlyALoginThatRemembersThisAppAndCarriesTheClaimedSiteIsItsOwn() {
        val both = login("both", "https://accounts.madeup.example", AppSites.link("net.madeup.mail", cert))
        val site = login("site", "https://accounts.madeup.example")
        val l = Unproven.lists(listOf(site, both), "https://accounts.madeup.example", named = false, app = mail)
        assertEquals(listOf("both"), l.own.map { it.uid })
        assertEquals("the site's other login is shown as the page's claim, and asked about", listOf("site"), l.claims.map { it.uid })
        // the same login, the app showing ANOTHER page: not its own there
        assertTrue(Unproven.lists(listOf(both), evil, named = false, app = mail).own.isEmpty())
        // the same id signed by somebody else: not its own
        assertTrue(Unproven.lists(listOf(both), "https://accounts.madeup.example", false, AppSites.App("net.madeup.mail", "Mail", "bb".repeat(32), emptySet())).own.isEmpty())
        // an app that names no page: nothing is its own, nothing is claimed
        val none = Unproven.lists(listOf(both), null, named = false, app = mail)
        assertTrue(none.own.isEmpty() && none.claims.isEmpty())
    }

    @Test fun aBrowserKnownOnlyByItsNameHasNoLoginOfItsOwnOnAnyPage() {
        val brave = AppSites.App("com.brave.browser", "Brave", cert, emptySet())
        // what the build before wrote: logins "of" the browser, by its id; and one remembered with the browser's signer
        val byId = login("a", "androidapp://com.brave.browser"); val bySigner = login("b", "https://tidebank.example", AppSites.link("com.brave.browser", cert))
        val l = Unproven.lists(listOf(byId, bySigner), "https://tidebank.example", named = true, app = brave)
        assertTrue("never the browser's own, whatever the login carries", l.own.isEmpty())
        assertEquals(listOf("b"), l.claims.map { it.uid })
        assertEquals(listOf("a"), l.others.map { it.uid })
        // on a look-alike page the bank's login is not even among the page's
        assertTrue(Unproven.lists(listOf(bySigner), evil, named = true, app = brave).claims.isEmpty())
        assertTrue(FillPlan.wantsSheet(FillOffers.facts(form("com.brave.browser", null, named = true))))
    }

    @Test fun theSitesExactLoginComesBeforeItsParents() {
        val parent = login("parent", "https://madeup.example"); val exact = login("exact", "https://login.madeup.example")
        assertEquals(listOf("exact", "parent"), Unproven.lists(listOf(parent, exact), "https://login.madeup.example", true, null).claims.map { it.uid })
    }

    @Test fun aLoginFromSuchAPageIsSavedForTheConfirmedSiteAndNeverTheApp() {
        assertEquals("https://tidebank.example", Unproven.address("tidebank.example"))
        assertEquals("https://tidebank.example", Unproven.address(" https://TideBank.example/login?x=1 "))
        assertEquals("http://intranet.madeup.example", Unproven.address("http://intranet.madeup.example"))
        assertNull("nothing typed: nothing is saved", Unproven.address(""))
        assertNull(Unproven.address("androidapp://com.brave.browser"))
        assertNull(Unproven.address("not an address"))
        assertNull(Unproven.address("localhost"))
    }

    /** §14.41, 4: which taps are dropped. A window of another app over the tapped point: everywhere. One anywhere over the window: on the prompts. */
    @Test fun aTapUnderAnotherAppsWindowIsNotTaken() {
        val o = com.eumeter.keys.Obscured
        assertFalse(o.drops(0, prompt = true)); assertFalse(o.drops(0, prompt = false))
        assertTrue(o.drops(o.COVERED, prompt = true)); assertTrue(o.drops(o.COVERED, prompt = false))
        assertTrue(o.drops(o.BESIDE, prompt = true)); assertFalse(o.drops(o.BESIDE, prompt = false))
        assertEquals("Android's own values", 0x1 to 0x2, o.COVERED to o.BESIDE)
    }
}

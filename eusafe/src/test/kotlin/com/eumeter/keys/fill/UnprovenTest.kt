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

    @Test fun onlyALoginLetIntoThisVeryPageInThisVeryAppIsItsOwn() {
        val page = "https://accounts.madeup.example"
        val both = login("both", page, AppSites.pageLink("net.madeup.mail", cert, page)!!)
        val site = login("site", page)
        val l = Unproven.lists(listOf(site, both), page, named = false, app = mail)
        assertEquals(listOf("both"), l.own.map { it.uid })
        // §14.44, 8. THE APP'S OWN LOGIN IS NOT A PAGE'S: one saved for the app's own screen (its id and signer) that also
        // carries the site's address was "own" on any page of that site the app showed, a subdomain among them.
        val apps = login("apps", "https://madeup.example", AppSites.link("net.madeup.mail", cert))
        for (at in listOf("https://madeup.example", "https://evil.madeup.example"))
            assertTrue("the app's own line makes nothing own in a page ($at)", Unproven.lists(listOf(apps), at, named = false, app = mail).own.isEmpty())
        // and the line for one page is for exactly that host and scheme: not its parent, a subdomain, or the same host on http
        for (at in listOf("https://madeup.example", "https://evil.accounts.madeup.example", "http://accounts.madeup.example"))
            assertTrue("not own at $at", Unproven.lists(listOf(both), at, named = false, app = mail).own.isEmpty())
        // the page's line is not the app's own line: on the app's own screen that login is not the app's
        assertTrue(AppSites.remembered(mail, listOf(both)).isEmpty())
        assertFalse(AppSites.bare(both, "net.madeup.mail"))
        assertNull("no line for a page that names no host", AppSites.pageLink("net.madeup.mail", cert, "about:blank"))
        assertEquals(listOf(page, "androidapp://net.madeup.mail#$cert/page/$page"), AppSites.rememberPage(listOf(page), "net.madeup.mail", cert, "$page/login?x=1"))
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

    /** §14.44, 2: in a browser eusafe BELIEVES, boxes at no address were "the browser app's own screen": remembered there once, a login was offered in every such frame on every site. */
    @Test fun inABelievedBrowserBoxesAtNoAddressAreNoPlace() {
        val chrome = AppSites.App("com.android.chrome", "Chrome", cert, emptySet())
        val bank = login("bank", "https://tidebank.example", AppSites.link("com.android.chrome", cert))   // (what one "remember" wrote before)
        val form = Form(emptyList(), emptyList(), null, "com.android.chrome", unproven = true, browser = true)
        assertTrue("nothing matches by the browser's id", FillOffers.matching(Asked(form, emptyList(), chrome), com.eumeter.keys.core.VaultState.EMPTY).isEmpty())
        val l = Unproven.lists(listOf(bank), null, named = false, app = chrome)
        assertTrue(l.own.isEmpty() && l.claims.isEmpty())
        assertTrue(FillPlan.wantsSheet(FillOffers.facts(form)))
        assertEquals(FillPlan.After.SHEET, FillPlan.after(true, FillOffers.facts(form), 1, 0, exact = true))
        // such a place is never the same as the browser's page, an app's own screen, or a claimed page (the seal)
        assertEquals("u", FillSeal.place(form))
        assertEquals("", FillSeal.place(Form(emptyList(), emptyList(), null, "net.madeup.mail")))
        // the words name it as what it is
        val w = FillPlan.whereWords(null, "com.android.chrome", "Chrome", true, false, null, browser = true)
        assertTrue(w, w.contains("no address") && w.contains("com.android.chrome"))
    }

    /** §14.44, 7: from a page eusafe cannot vouch for, Save never writes into a login that is there, and the address box is not filled from what the app says. */
    @Test fun fromSuchAPageSaveIsAlwaysANewLogin() {
        val real = login("real", "https://tidebank.example")
        val c = Unproven.saveInto(unproven = true, into = real, there = real)
        assertNull("Save makes a new login", c.into)
        assertEquals("the one that is there is the second, plain choice", "real", c.instead?.uid)
        // a believed place: as it was
        val b = Unproven.saveInto(unproven = false, into = real, there = real)
        assertEquals("real", b.into?.uid); assertNull(b.instead)
        // what the app says is offered beside the box, as text, with http where it said http
        assertEquals("tidebank.example", Unproven.offered("https://tidebank.example"))
        assertEquals("http://intranet.madeup.example", Unproven.offered("http://intranet.madeup.example"))
        assertNull(Unproven.offered(null))
    }

    /** §14.44, 6: the app being filled can bring the prompt up as often as it likes; that does not begin the half minute again. */
    @Test fun thePromptComingUpOverAnOpenVaultDoesNotEndTheAbsence() {
        assertFalse(FillSight.endsAbsence(openAlready = true))
        assertTrue(FillSight.endsAbsence(openAlready = false))
    }

    /** §14.41, 4: which taps are dropped. A window of another app over the tapped point: everywhere. One anywhere over the window: on the prompts. */
    @Test fun aTapUnderAnotherAppsWindowIsNotTaken() {
        val o = com.eumeter.keys.Obscured
        assertFalse(o.drops(0, prompt = true)); assertFalse(o.drops(0, prompt = false))
        assertTrue(o.drops(o.COVERED, prompt = true)); assertTrue(o.drops(o.COVERED, prompt = false))
        assertTrue(o.drops(o.BESIDE, prompt = true)); assertFalse(o.drops(o.BESIDE, prompt = false))
        assertEquals("Android's own values", 0x1 to 0x2, o.COVERED to o.BESIDE)
        // §14.44, 12: eusafe's own screen is a prompt while its unlock is in front
        assertTrue(o.drops(o.BESIDE, prompt = o.asPrompt(locked = true))); assertFalse(o.drops(o.BESIDE, prompt = o.asPrompt(locked = false)))
    }
}

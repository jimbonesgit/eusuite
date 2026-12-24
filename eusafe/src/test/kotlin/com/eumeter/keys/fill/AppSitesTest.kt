package com.eumeter.keys.fill

import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.fill.AppSites.Why
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AN APP THAT PLAINLY BELONGS TO A SITE ([AppSites]; Jim, 2026-12-23): which logins are suggested to an app that has
 * none of its own, by what evidence, and when a remembered app counts. Made-up apps and logins only.
 */
class AppSitesTest {
    private val certA = "aa".repeat(32)
    private val certB = "bb".repeat(32)
    private fun login(uid: String, title: String, vararg urls: String) = EntryHistory(uid, listOf(EntryVersion(JSONObject().put("uid", uid).put("dev", "d").put("seq", 1).put("at", 1)
        .put("kind", "login").put("title", title).put("user", "jim").put("password", "SECRET").put("urls", JSONArray(urls.toList())), "t")))
    private fun app(pkg: String, label: String, cert: String? = certA, verified: Set<String> = emptySet(), twins: Int = 0, siteTwins: Int = 0, past: Set<String> = emptySet()) =
        AppSites.App(pkg, label, cert, verified, "com.android.vending", twins, siteTwins, past)
    private val bank = login("bank", "My bank", "https://www.tidebank.example")
    private val shop = login("shop", "Cornershop", "https://cornershop.example/login")
    private val other = login("other", "Something else", "https://elsewhere.example")
    private val logins = listOf(other, shop, bank)
    private fun whys(a: AppSites.App, declined: Set<String> = emptySet()) = AppSites.suggest(a, logins, declined).associate { it.login.uid to it.why }

    @Test fun aVerifiedLinkIsTheStrongestAndComesFirst() {
        // Android has verified the app for the bank's site; its id and its name say nothing
        val a = app("net.madeup.wallet", "Wallet", verified = setOf("tidebank.example"))
        assertEquals(mapOf("bank" to Why.VERIFIED), whys(a))
        // (§14.41, 5a) Android verified a SUBDOMAIN: that says nothing of a login saved for its parent, nor of a sister of it
        assertEquals(emptyMap<String, Why>(), whys(app("net.madeup.wallet", "Wallet", verified = setOf("app.tidebank.example"))))
        assertFalse(AppSites.vouches("app.tidebank.example", "tidebank.example"))
        assertFalse(AppSites.vouches("app.tidebank.example", "pay.tidebank.example"))
        // the very host, or the parent of the login's host, does
        assertTrue(AppSites.vouches("tidebank.example", "www.tidebank.example"))
        assertTrue(AppSites.vouches("tidebank.example", "login.tidebank.example"))
        assertTrue(AppSites.vouches("*.tidebank.example", "login.tidebank.example"))
        assertFalse("an ending anyone can register under is nobody's parent", AppSites.vouches("github.io", "someone.github.io"))
        assertEquals(emptyMap<String, Why>(), whys(app("net.madeup.wallet", "Wallet", verified = setOf("tidebank.example.evil.example"))))
        // the card names the host ANDROID VERIFIED, not whichever address the login lists first
        val two = login("two", "Two sites", "https://first.example", "https://login.tidebank.example")
        val s = AppSites.suggest(app("net.madeup.wallet", "Wallet", verified = setOf("tidebank.example")), listOf(two)).single()
        assertEquals(Why.VERIFIED, s.why); assertEquals("tidebank.example", s.site)
        assertTrue("tidebank.example" in AppSites.words(s.why, s.site) && "first.example" !in AppSites.words(s.why, s.site))
        assertTrue(AppSites.strong(Why.VERIFIED)); assertFalse(AppSites.strong(Why.PACKAGE) || AppSites.strong(Why.NAME) || AppSites.strong(Why.BARE))
        // strongest first when several logins are suggested
        val both = AppSites.suggest(app("example.cornershop.app", "Wallet", verified = setOf("tidebank.example")), logins)
        assertEquals(listOf(Why.VERIFIED, Why.PACKAGE), both.map { it.why })
    }

    @Test fun theIdReadBackwardsIsAHint() {
        assertEquals("cornershop.example", AppSites.siteOf("example.cornershop.app"))
        assertEquals("cornershop.example", AppSites.siteOf("example.cornershop"))
        assertNull("an id of one word reads as no site", AppSites.siteOf("cornershop"))
        assertEquals(mapOf("shop" to Why.PACKAGE), whys(app("example.cornershop.android", "Shopping")))
        // the id of another site's suggests nothing here
        assertEquals(emptyMap<String, Why>(), whys(app("example.cornershopp.android", "Shopping")))
        // (§14.41, 5c) another installed app's id reads as the same site (the real one beside a sideloaded example.cornershop.anything): the id says nothing
        assertEquals(emptyMap<String, Why>(), whys(app("example.cornershop.android", "Shopping", siteTwins = 1)))
    }

    @Test fun theNameIsTheWeakestAndNeverBetweenTwoAppsOfOneName() {
        // the app's name is the site's name, or the login's title, letter for letter (case and spaces aside)
        assertEquals(mapOf("shop" to Why.NAME), whys(app("net.madeup.one", "Cornershop")))
        assertEquals(mapOf("shop" to Why.NAME), whys(app("net.madeup.one", "corner shop")))
        assertEquals(mapOf("bank" to Why.NAME), whys(app("net.madeup.one", "My Bank")))
        // the same name, a different id: still only a suggestion by name, said as that
        assertEquals(mapOf("shop" to Why.NAME), whys(app("net.lookalike.two", "Cornershop")))
        // two installed apps carry the name: neither is suggested anything by it
        assertEquals(emptyMap<String, Why>(), whys(app("net.madeup.one", "Cornershop", twins = 1)))
        // ...but stronger evidence still counts for the one that has it
        assertEquals(mapOf("shop" to Why.PACKAGE), whys(app("example.cornershop.app", "Cornershop", twins = 1)))
        // (§14.41, 5e/5b) the card names the app as a name, with its id and its installer's ID (an installer's own name is its to choose)
        val words = AppSites.appWords(AppSites.App("net.madeup.lookalike", "google.com", certA, emptySet(), "net.madeup.installer"))
        assertEquals("The app: named \"google.com\", id net.madeup.lookalike.", words)
        assertEquals("Put on this phone by: net.madeup.installer.", AppSites.installerWords(AppSites.App("net.madeup.lookalike", "google.com", certA, emptySet(), "net.madeup.installer")))
        assertTrue("no store is named" in AppSites.installerWords(AppSites.App("net.madeup.one", "One", certA, emptySet(), null)))
    }

    @Test fun aLookAlikeNameIsNotTheName() {
        assertEquals(emptyMap<String, Why>(), whys(app("net.madeup.one", "Cornersh0p")))
        assertEquals(emptyMap<String, Why>(), whys(app("net.madeup.one", "Cornershop Login")))
        // a Cyrillic "о" in place of the Latin one
        assertEquals(emptyMap<String, Why>(), whys(app("net.madeup.one", "C\u043Ernershop")))
        // too short a name says nothing ("My" would match half the vault's titles)
        assertEquals(emptyMap<String, Why>(), AppSites.suggest(app("net.madeup.one", "My"), listOf(login("x", "my", "https://x.example"))).associate { it.login.uid to it.why })
    }

    @Test fun notForThisAppStopsTheSuggestionThere() {
        assertEquals(emptyMap<String, Why>(), whys(app("net.madeup.one", "Cornershop"), declined = setOf("shop")))
    }

    @Test fun aRememberedAppIsItsIdAndItsSigner() {
        val a = app("net.madeup.one", "One")
        val kept = login("kept", "Kept", "https://kept.example", AppSites.link("net.madeup.one", certA))
        assertEquals("androidapp://net.madeup.one#$certA", AppSites.link("net.madeup.one", certA.uppercase()))
        assertEquals(listOf("kept"), AppSites.remembered(a, listOf(kept, bank)).map { it.uid })
        // signed by somebody else since: no longer the app's own, and nothing suggests it either (nothing else points to it)
        val resigned = app("net.madeup.one", "One", cert = certB)
        assertTrue(AppSites.remembered(resigned, listOf(kept)).isEmpty())
        assertTrue(AppSites.suggest(resigned, listOf(kept)).isEmpty())
        // ...but an app that moved to a new key by Android's own rotation is still that app
        assertEquals(listOf("kept"), AppSites.remembered(app("net.madeup.one", "One", cert = certB, past = setOf(certA)), listOf(kept)).map { it.uid })
        // Android does not tell who signed it: never the app's own
        assertTrue(AppSites.remembered(app("net.madeup.one", "One", cert = null), listOf(kept)).isEmpty())
        assertNull(AppSites.place("net.madeup.one", null))
        // another app with the same signer is not that app
        assertTrue(AppSites.remembered(app("net.madeup.two", "One"), listOf(kept)).isEmpty())
        // (§14.41, 5b) however it was installed: the certificate is the app, an installer's name is nothing
        assertEquals(listOf("kept"), AppSites.remembered(AppSites.App("net.madeup.one", "One", certA, emptySet(), null), listOf(kept)).map { it.uid })
    }

    /** §14.41, 6: "androidapp://<id>" with no signer matched any app of that id, and was still being written. Now it is a reason to ask, once. */
    /** §14.44, 10: the one question a bare id earns can be driven by another app under that id; remembering would write ITS signer onto the login. */
    @Test fun aLoginKnownOnlyByTheBareIdIsNeverRememberedFromTheCard() {
        assertFalse(AppSites.mayRemember(Why.BARE))
        for (w in listOf(Why.VERIFIED, Why.PACKAGE, Why.NAME)) assertTrue(AppSites.mayRemember(w))
        // an app Android has verified for the login's site is suggested as VERIFIED, bare line or not: there it may be remembered
        val old = login("old", "Old", "https://old.example", "androidapp://net.madeup.one")
        assertEquals(Why.VERIFIED, AppSites.suggest(app("net.madeup.one", "One", verified = setOf("old.example")), listOf(old)).single().why)
        assertEquals(Why.BARE, AppSites.suggest(app("net.madeup.one", "One", cert = certB), listOf(old)).single().why)
        // where the app came from is a line of its own, and "no store" is said as that
        assertTrue(AppSites.fromAStore(app("net.madeup.one", "One")))
        val byHand = AppSites.App("net.madeup.one", "One", certA, emptySet(), installer = null)
        assertFalse(AppSites.fromAStore(byHand)); assertTrue(AppSites.installerWords(byHand).contains("no store"))
        assertTrue(AppSites.installerWords(app("net.madeup.one", "One")).contains("com.android.vending"))
        assertFalse(AppSites.appWords(app("net.madeup.one", "One")).contains("put on"))
    }

    @Test fun theIdAloneIsNeverTheAppsOwnOnlyAReasonToAsk() {
        val old = login("old", "Old", "https://old.example", "androidapp://net.madeup.one")
        val a = app("net.madeup.one", "One")
        assertTrue("not the app's own", AppSites.remembered(a, listOf(old)).isEmpty())
        val s = AppSites.suggest(a, listOf(old)).single()
        assertEquals(Why.BARE, s.why); assertFalse(AppSites.strong(s.why))
        // an app of that id signed by anybody is asked about just the same: the id proves nothing
        assertEquals(listOf(Why.BARE), AppSites.suggest(app("net.madeup.one", "One", cert = certB), listOf(old)).map { it.why })
        // remembered now: the line with the signer, and the bare one gone
        val urls = AppSites.remember(old.current.urls, "net.madeup.one", certA)
        assertEquals(listOf("https://old.example", "androidapp://net.madeup.one#$certA"), urls)
        val now = login("old", "Old", *urls.toTypedArray())
        assertEquals(listOf("old"), AppSites.remembered(a, listOf(now)).map { it.uid })
        assertTrue(AppSites.remembered(app("net.madeup.one", "One", cert = certB), listOf(now)).isEmpty())
        assertTrue("and no longer a reason to ask anybody", AppSites.suggest(app("net.madeup.one", "One", cert = certB), listOf(now)).isEmpty())
        // eusafe-core, asked with the id and its signer, matches that line and no other
        assertTrue(com.eumeter.keys.core.Matching.matchesUrl(urls.last(), null, AppSites.place("net.madeup.one", certA)))
        assertFalse(com.eumeter.keys.core.Matching.matchesUrl(urls.last(), null, AppSites.place("net.madeup.one", certB)))
        assertFalse(com.eumeter.keys.core.Matching.matchesUrl("androidapp://net.madeup.one", null, AppSites.place("net.madeup.one", certA)))
        assertEquals("net.madeup.one", com.eumeter.keys.core.Matching.label(null, AppSites.place("net.madeup.one", certA)))
    }

    @Test fun aLoginWithNoSiteIsSuggestedOnlyByItsTitle() {
        val bare = login("bare", "Cornershop")
        assertEquals(listOf(Why.NAME), AppSites.suggest(app("net.madeup.one", "Cornershop"), listOf(bare)).map { it.why })
        assertTrue(AppSites.suggest(app("example.cornershop.app", "Shopping"), listOf(bare)).isEmpty())
    }
}

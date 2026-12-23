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
    private fun app(pkg: String, label: String, cert: String? = certA, verified: Set<String> = emptySet(), store: Boolean = true, twins: Int = 0) = AppSites.App(pkg, label, cert, verified, store, twins)
    private val bank = login("bank", "My bank", "https://www.tidebank.example")
    private val shop = login("shop", "Cornershop", "https://cornershop.example/login")
    private val other = login("other", "Something else", "https://elsewhere.example")
    private val logins = listOf(other, shop, bank)
    private fun whys(a: AppSites.App, declined: Set<String> = emptySet()) = AppSites.suggest(a, logins, declined).associate { it.login.uid to it.why }

    @Test fun aVerifiedLinkIsTheStrongestAndComesFirst() {
        // Android has verified the app for the bank's site; its id and its name say nothing
        val a = app("net.madeup.wallet", "Wallet", verified = setOf("tidebank.example"))
        assertEquals(mapOf("bank" to Why.VERIFIED), whys(a))
        // a verified subdomain of the login's site counts, another site's does not
        assertEquals(mapOf("bank" to Why.VERIFIED), whys(app("net.madeup.wallet", "Wallet", verified = setOf("app.tidebank.example"))))
        assertEquals(emptyMap<String, Why>(), whys(app("net.madeup.wallet", "Wallet", verified = setOf("tidebank.example.evil.example"))))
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
        // signed by somebody else since: no longer a plain match, and nothing suggests it either (nothing else points to it)
        val resigned = app("net.madeup.one", "One", cert = certB)
        assertTrue(AppSites.remembered(resigned, listOf(kept)).isEmpty())
        assertTrue(AppSites.suggest(resigned, listOf(kept)).isEmpty())
        // Android does not tell who signed it: never a plain match
        assertTrue(AppSites.remembered(app("net.madeup.one", "One", cert = null), listOf(kept)).isEmpty())
        // another app with the same signer is not that app
        assertTrue(AppSites.remembered(app("net.madeup.two", "One"), listOf(kept)).isEmpty())
    }

    @Test fun anAppFromOutsideAStoreIsAskedEachTime() {
        val kept = login("kept", "Kept", "https://kept.example", AppSites.link("net.madeup.one", certA))
        val byHand = app("net.madeup.one", "One", store = false)
        assertTrue("not a plain match", AppSites.remembered(byHand, listOf(kept)).isEmpty())
        assertEquals("offered as a suggestion, so the card asks again", listOf(Why.REMEMBERED), AppSites.suggest(byHand, listOf(kept)).map { it.why })
        assertTrue(AppSites.fromStore("com.android.vending"))
        assertTrue(AppSites.fromStore("com.eumeter.euinstaller"))
        assertFalse(AppSites.fromStore(null))
        assertFalse(AppSites.fromStore("com.android.shell"))
        assertFalse(AppSites.fromStore("com.google.android.packageinstaller"))
    }

    @Test fun aLoginWithNoSiteIsSuggestedOnlyByItsTitle() {
        val bare = login("bare", "Cornershop")
        assertEquals(listOf(Why.NAME), AppSites.suggest(app("net.madeup.one", "Cornershop"), listOf(bare)).map { it.why })
        assertTrue(AppSites.suggest(app("example.cornershop.app", "Shopping"), listOf(bare)).isEmpty())
    }
}

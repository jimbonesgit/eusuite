package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchingTest {
    private fun entry(vararg urls: String) = EntryVersion(
        JSONObject().put("uid", "u").put("dev", "d").put("seq", 1).put("at", 1).put("urls", JSONArray(urls.toList())), "f")

    @Test fun sitesMatchThemselvesAndTheirSubdomains() {
        val e = entry("https://bank.example.com/login")
        assertTrue(Matching.matches(e, "bank.example.com", "com.android.chrome"))
        assertTrue(Matching.matches(e, "www.bank.example.com", null))
        assertTrue(Matching.matches(entry("example.com"), "login.example.com", null))
        assertTrue(Matching.matches(entry("https://login.example.com"), "example.com", null))
    }

    @Test fun lookalikesAndSharedSuffixesNeverMatch() {
        assertFalse(Matching.matches(entry("https://bank.example.com"), "bank.example.com.evil.net", null))
        assertFalse(Matching.matches(entry("https://bank.example.com"), "example-bank.com", null))
        assertFalse(Matching.matches(entry("https://mybank.co.uk"), "evil.co.uk", null))
        assertFalse(Matching.matches(entry("co.uk"), "evil.co.uk", null))
        assertFalse(Matching.matches(entry("https://a.github.io"), "b.github.io", null))
        assertFalse(Matching.matches(entry("https://example.com"), "notexample.com", null))
    }

    @Test fun appsMatchOnlyTheirOwnPackage() {
        val e = entry("androidapp://com.bank.app")
        assertTrue(Matching.matches(e, null, "com.bank.app"))
        assertFalse(Matching.matches(e, null, "com.bank.app.fake"))
        // In a browser the page decides, never the browser's package.
        assertFalse(Matching.matches(entry("androidapp://com.android.chrome"), "evil.com", "com.android.chrome"))
    }
}

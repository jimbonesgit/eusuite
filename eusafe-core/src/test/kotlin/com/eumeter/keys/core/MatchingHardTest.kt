package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WHERE A PASSWORD MAY GO. The rule (Matching.kt), tried against the addresses made to fool it.
 *
 * A wrong "yes" here hands a password to the wrong site, so every trick is a case that must say no, and the
 * generated half checks the rule against a second, separate statement of it. The LIMITS the rule has are
 * pinned too (the tests named "limit…"), so that nobody reads more into it than it does and a change to any
 * of them is a decision, not an accident. They are written out in docs/EUSAFE_FORMAT.md.
 */
class MatchingHardTest {
    private fun entry(vararg urls: String) = EntryVersion(JSONObject().put("uid", "u").put("dev", "d").put("seq", 1).put("at", 1)
        .put("kind", "login").put("title", "t").put("password", "SECRET").put("urls", JSONArray(urls.toList())), "t")

    private fun page(saved: String, asking: String) = Matching.matches(entry(saved), asking, "org.mozilla.firefox")

    @Test fun theHostIsTheOneABrowserGoesTo() {
        // what is typed or shown -> the host a browser really opens (null: none eusafe will match by)
        val cases = listOf(
            "https://bank.com@evil.com/" to "evil.com",
            "https://bank.com:pw@evil.com/" to "evil.com",
            "https://bank.com%2f@evil.com/" to "evil.com",
            "https://a@b@evil.com/" to "evil.com",
            "https://evil.com\\@bank.com/" to "evil.com",
            "https://evil.com\\.bank.com/" to "evil.com",
            "https://evil.com/@bank.com" to "evil.com",
            "https://evil.com?@bank.com" to "evil.com",
            "https://evil.com#@bank.com" to "evil.com",
            "https://evil.com/https://bank.com/" to "evil.com",
            "https://evil.com?u=https://bank.com" to "evil.com",
            "https://evil.com:443@bank.com/" to "bank.com",           // "evil.com:443" is a name and password here
            "https://BANK.com./login" to "bank.com",
            "https://bank.com:8443/" to "bank.com",
            "bank.com/login" to "bank.com",
            "  https://www.bank.com  " to "bank.com",
            "evil.com/p?q=https://bank.com" to "evil.com",
            "evil.com?https://bank.com" to "evil.com",
            "user@evil.com:8443/p?q=https://bank.com" to "evil.com",
            "u:p@evil.com/" to null,                                  // with no "https://" in front, "u:" could as well be a scheme: not read
            "evil.com:8443" to "evil.com",
            "ftp://files.bank.com/x" to "files.bank.com",
            "blob:https://bank.com/1f0c" to null,
            "javascript://bank.com/%0aalert(1)" to null,
            "view-source:https://bank.com/" to null,
            "mailto:someone@bank.com" to null,
            "chrome-extension://bank.com/x" to null,
            "intent://bank.com/#Intent;scheme=https;end" to null,
            "ssh://bank.com" to null,
            "://bank.com" to null,
            "1https://bank.com" to null,
            "https://bank.com../" to null,
            "https://.bank.com/" to null,
            "https://bank..com/" to null,
            "https://ba nk.com/" to null,
            "https://ba\tnk.com/" to null,
            "https://bank.com\u0000.evil.com/" to null,
            "https://bank.com%00.evil.com/" to null,
            "https://bank.com%2eevil.com/" to null,
            "https://[::1]/" to null,
            "https://[bank.com]/" to null,
            "http://localhost/" to null,
            "http://localhost:8080/" to null,
            "data:text/html,https://bank.com/" to null,
            "javascript:alert('bank.com')" to null,
            "file:///home/bank.com/x" to null,
            "about:blank" to null,
            "androidapp://com.bank" to null,
            "" to null, " " to null, "://" to null, "@" to null, "https://@" to null, "https://:@/" to null,
        )
        for ((url, host) in cases) assertEquals("the host of \"$url\"", host, Import.hostOf(url))
    }

    @Test fun lookAlikesAreOtherSites() {
        val bank = "https://bank.com/login"
        val no = listOf(
            "https://evil.com", "https://bank.com.evil.com", "https://bank.com-evil.com", "https://evilbank.com", "https://bank.com.", // (the last one IS bank.com: taken out below)
            "https://bank.co", "https://bank.comm", "https://xbank.com", "https://bank-com.com", "https://bank.com.co",
            "https://bank.com@evil.com", "https://evil.com\\@bank.com", "https://evil.com/bank.com", "https://evil.com?bank.com", "https://evil.com#bank.com",
            "https://bаnk.com",                       // a Cyrillic "а"
            "https://xn--bnk-5cd.com",                // the same name as the wire carries it
            "https://bank.com。evil.com",         // an ideographic full stop, which a browser reads as a dot
            "https://bank．com",                  // a full-width dot
            "https://bank.com​.evil.com", "https://bank.com­",
            "https://com", "https://.com", "http://localhost", "https://[::1]", "",
        ).filter { it != "https://bank.com." }
        for (asking in no) assertFalse("\"$asking\" is not bank.com", page(bank, asking))
        // and the other way: what is SAVED is the trick (a file brought in from somewhere, a pasted address)
        for (saved in no) assertFalse("a login saved for \"$saved\" is not offered on bank.com", page(saved, "https://bank.com/"))
        assertFalse(page("https://bank.com@evil.com", "https://bank.com"))
        assertTrue("…it belongs to evil.com", page("https://bank.com@evil.com", "https://evil.com"))
    }

    @Test fun aSharedEndingIsNotASharedSite() {
        for ((a, b) in listOf(
            "https://one.co.uk" to "https://two.co.uk", "https://one.co.uk" to "https://co.uk", "https://co.uk" to "https://one.co.uk",
            "https://alice.github.io" to "https://bob.github.io", "https://github.io" to "https://bob.github.io", "https://alice.github.io" to "https://github.io",
            "https://a.com.au" to "https://b.com.au", "https://www.co.uk" to "https://x.co.uk",
            "https://a.com" to "https://b.com", "https://com" to "https://a.com", "https://a.com" to "https://com",
        )) { assertFalse("$a and $b", page(a, b)); assertFalse("$b and $a", page(b, a)) }
    }

    @Test fun aNumberAddressIsOnlyItself() {
        assertTrue(page("http://192.168.0.1/admin", "http://192.168.0.1:8080/"))
        for ((a, b) in listOf("http://0.1" to "http://192.168.0.1", "http://168.0.1" to "http://192.168.0.1", "http://192.168.0.1" to "http://0.1",
            "http://192.168.0.1" to "http://192.168.0.11", "http://1.192.168.0.1" to "http://192.168.0.1"))
            { assertFalse("$a and $b", page(a, b)); assertFalse(page(b, a)) }
    }

    @Test fun inABrowserOnlyThePageCounts() {
        val forBrowser = entry("androidapp://org.mozilla.firefox", "https://bank.com")
        assertTrue("the browser as an app, with no page", Matching.matches(forBrowser, null, "org.mozilla.firefox"))
        for (asking in listOf("https://evil.com", "http://localhost", "https://[::1]/", "x", "https://ba nk.com", "data:text/html,hello", "about:blank"))
            assertFalse("a page (\"$asking\") never matches by the browser's own app id", Matching.matches(forBrowser, asking, "org.mozilla.firefox"))
        // an app matches its own id and nothing like it
        val app = entry("androidapp://com.bank.app")
        assertTrue(Matching.matches(app, null, "com.bank.app"))
        for (p in listOf("com.bank.app2", "com.bank", "com.bank.app.evil", "evil.com.bank.app", "", " ", "com.bank.app "))
            assertFalse("\"$p\"", Matching.matches(app, null, p))
        assertFalse("a web address never matches an app", Matching.matches(entry("https://com.bank.app"), null, "com.bank.app"))
        assertFalse("nothing asking, nothing matched", Matching.matches(forBrowser, null, null))
        assertNull(Matching.here(null, null))
    }

    /**
     * The rule stated a second time, from scratch, on hosts that are already plain: equal once "www." is off,
     * or one ends in "." + the other, where the other has two labels or more, is not on the list of shared
     * endings and neither is a number address.
     */
    private fun oracle(a: String, b: String, shared: Set<String>): Boolean {
        fun bare(h: String) = if (h.startsWith("www.")) h.substring(4) else h
        val x = bare(a); val y = bare(b)
        if (x == y) return true
        fun numbers(h: String) = h.split(".").all { l -> l.isNotEmpty() && l.all { it in '0'..'9' } }
        if (numbers(x) || numbers(y)) return false
        fun parent(p: String, c: String) = p.split(".").size >= 2 && p !in shared && c.split(".").let { cl -> val pl = p.split("."); cl.size > pl.size && cl.takeLast(pl.size) == pl }
        return parent(x, y) || parent(y, x)
    }

    @Test fun theRuleAgainstItsSecondStatementOnGeneratedAddresses() {
        val shared = setOf("co.uk", "github.io", "com.au", "blogspot.com")
        val labels = listOf("bank", "evil", "login", "com", "co", "uk", "github", "io", "au", "blogspot", "a", "bank-com", "xn--bnk-5cd", "1", "0", "192", "168", "m")
        var yes = 0
        val n = Hard.seeds("matching/generated", 3_000, 20_000) { seed ->
            val r = Hard.rng(seed)
            fun host() = (0..r.nextInt(4)).joinToString(".") { labels[r.nextInt(labels.size)] }
            val a = host(); val b = if (r.nextInt(3) == 0) (listOf("", "www.", "login.", "x.y.")[r.nextInt(4)] + a) else host()
            fun dress(h: String) = listOf("https://", "http://", "", "HTTPS://")[r.nextInt(4)].let { sch -> sch + listOf("", "user@", if (sch.isEmpty()) "u@" else "u:p@", "bank.com@")[r.nextInt(4)] } +
                (if (r.nextBoolean()) h.uppercase() else h) + listOf("", ".", ":8443", ".:443")[r.nextInt(4)] + listOf("", "/", "/p?q=https://bank.com", "?x@y", "#f", "\\x")[r.nextInt(6)]
            val plainA = a.takeIf { it.contains('.') }; val plainB = b.takeIf { it.contains('.') }
            val want = plainA != null && plainB != null && (oracle(a, b, shared).also { if (it) yes++ })
            // (a host of one label, or "www." alone, is no host eusafe matches by)
            val wantFixed = want && a.removePrefix("www.").contains('.') && b.removePrefix("www.").contains('.')
            val sa = dress(a); val sb = dress(b)
            assertEquals("saved \"$sa\", asking \"$sb\"", wantFixed, page(sa, sb))
            assertEquals("…and the same the other way round", wantFixed, page(sb, sa))
        }
        assertTrue("both answers were tried ($yes yes of $n)", yes > n / 50 && yes < n * 9 / 10)
        Hard.say("matching/generated", "$yes of $n pairs were the same site")
    }

    // ── THE RULE'S LIMITS, pinned so they are known and not stumbled on ──────────────────────────────────

    @Test fun limitHttpAndHttpsAndEveryPortAreOneSite() {
        assertTrue("a login saved on https is offered on the http page of the same host", page("https://bank.com", "http://bank.com"))
        assertTrue("…and on any port of it", page("https://bank.com", "https://bank.com:8443"))
    }

    @Test fun limitASiteThatLendsOutSubdomainsAndIsNotOnTheBuiltInListIsOneSite() {
        // no Public Suffix List inside: only the short built-in list of shared endings is known
        assertTrue("a login for wordpress.com is offered on anyone's blog there", page("https://wordpress.com", "https://someone.wordpress.com"))
        assertTrue("…and a login for a blog there on wordpress.com itself", page("https://someone.wordpress.com", "https://wordpress.com"))
        assertFalse("…but never on another blog", page("https://someone.wordpress.com", "https://other.wordpress.com"))
        assertTrue("an ending the list lacks (com.pl) is taken for a site of its own", page("https://com.pl", "https://shop.com.pl"))
        assertFalse("…which still never joins two names under it", page("https://one.com.pl", "https://two.com.pl"))
    }

    @Test fun limitANameInAnotherAlphabetMatchesOnlyInTheFormItWasSavedIn() {
        assertTrue(page("https://bücher.example", "https://bücher.example/"))
        assertFalse("its wire form is not known to be the same name (no match, the safe way)", page("https://bücher.example", "https://xn--bcher-kva.example"))
    }
}

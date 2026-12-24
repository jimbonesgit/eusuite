package com.eumeter.keys.core

/**
 * Which entries belong to the site or app asking to be filled. Strict on
 * purpose — a wrong match hands a password to the wrong place:
 *
 *  - a web page matches an entry whose address has the same host, or where one
 *    host is a subdomain of the other (login.bank.com ↔ bank.com) AND both are
 *    of one registrable domain by the Public Suffix List eusafe carries
 *    ([Psl]; 2026-12-15, docs/EUSAFE.md §14.12): "co.uk", "github.io" or
 *    "workers.dev" is nobody's parent, and a page at such an ending itself is
 *    no site's parent or child;
 *  - a login saved for an https address is not offered on an http page (the
 *    other way round is, and so is a login whose address names no scheme);
 *  - a number address (192.168.0.1) matches only itself;
 *  - an app matches an entry carrying "androidapp://<its package>";
 *  - in a browser only the page counts, never the browser's own package.
 */
object Matching {
    const val APP_SCHEME = "androidapp://"

    fun appRef(packageName: String) = APP_SCHEME + packageName

    fun matches(entry: EntryVersion, webDomain: String?, packageName: String?): Boolean =
        entry.urls.any { matchesUrl(it, webDomain, packageName) }

    /** One saved address against the asking page (if any) or app. */
    fun matchesUrl(url: String, webDomain: String?, packageName: String?): Boolean {
        val domain = webDomain?.let { Import.hostOf(it) }
        if (domain != null) return Import.hostOf(url)?.let { sameSite(it, domain) } == true && !(schemeOf(url) == "https" && schemeOf(webDomain) == "http")
        // A page whose address gives no host eusafe can match by ("localhost", an address in brackets): nothing
        // matches. It never falls through to the browser's own app id: in a browser only the page counts.
        if (!webDomain.isNullOrBlank()) return false
        val pkg = packageName?.takeIf { it.isNotBlank() } ?: return false
        return url.trim().equals(appRef(pkg), ignoreCase = true)
    }

    /**
     * Saved for EXACTLY this host ("www." aside), not for its parent or a subdomain of it: what may be filled with no
     * further tap, and the only login a sign-in may update (2026-12-24, docs/EUSAFE.md §14.41: a page at
     * evil.example.com is of example.com's "site", and must neither get example.com's login at the unlock nor
     * rewrite its password). An app ([webDomain] null) is matched by one exact line anyway.
     */
    fun exact(entry: EntryVersion, webDomain: String?): Boolean {
        val host = webDomain?.let { Import.hostOf(it) }?.lowercase()?.removePrefix("www.") ?: return webDomain.isNullOrBlank()
        return entry.urls.any { u -> Import.hostOf(u)?.lowercase()?.removePrefix("www.") == host && matchesUrl(u, webDomain, null) }
    }

    /** "https" or "http" when the address says so (a page's address does; a bare host does not); null otherwise. */
    fun schemeOf(address: String): String? = address.trim().lowercase().let { a ->
        when { a.startsWith("https://") || a.startsWith("wss://") -> "https"; a.startsWith("http://") || a.startsWith("ws://") -> "http"; else -> null }
    }

    fun sameSite(a: String, b: String): Boolean {
        val x = a.lowercase().removePrefix("www."); val y = b.lowercase().removePrefix("www.")
        if (x == y) return true
        // A number address is one machine, never a family of names: "0.1" is no parent of "192.168.0.1".
        if (isNumbers(x) || isNumbers(y)) return false
        val (shorter, longer) = if (x.length <= y.length) x to y else y to x
        if (!longer.endsWith(".$shorter")) return false
        // A parent and its subdomain, and only within ONE registrable domain: an ending anyone can register under
        // has no registrable domain itself (null), and so is never a site's parent.
        val r = registrable(shorter) ?: return false
        return r == registrable(longer)
    }

    private fun isNumbers(h: String) = h.all { it.isDigit() || it == '.' }

    /** The registrable domain of [host] by the list eusafe carries; a name in another alphabet in its `xn--` form first. */
    private fun registrable(host: String): String? {
        val h = if (Psl.isName(host)) host else runCatching { java.net.IDN.toASCII(host, java.net.IDN.ALLOW_UNASSIGNED).lowercase() }.getOrNull()?.takeIf { Psl.isName(it) } ?: return null
        return Psl.registrable(h)
    }

    /**
     * The logins for this site/app first, then every other login (for "pick another"). Never another kind, never
     * an archived one. Among those for the site: the ones saved for exactly this host before a parent's or a
     * subdomain's, and at each step the person's own before a shared one (EUSAFE.md §14.12).
     */
    fun split(state: VaultState, webDomain: String?, packageName: String?): Pair<List<EntryHistory>, List<EntryHistory>> {
        val (yes, no) = state.logins.partition { matches(it.current, webDomain, packageName) }
        val host = webDomain?.let { Import.hostOf(it) }?.removePrefix("www.")
        fun exact(h: EntryHistory) = host == null || h.current.urls.any { u -> Import.hostOf(u)?.removePrefix("www.") == host }
        return yes.sortedWith(compareBy({ if (exact(it)) 0 else 1 }, { if (it.share == null) 0 else 1 })) to no
    }

    /**
     * The address an entry saved here carries: "https://<host>" for a page ("http://<host>" where the page's own
     * address says http: saved as https it would never be offered on that page again), else the app's reference.
     */
    fun here(webDomain: String?, packageName: String?): String? =
        webDomain?.let { Import.hostOf(it) }?.let { (if (schemeOf(webDomain) == "http") "http" else "https") + "://$it" } ?: packageName?.takeIf { it.isNotBlank() }?.let { appRef(it) }

    /** What to show the person as "where this is": the page's host, or the app. */
    fun label(webDomain: String?, packageName: String?): String =
        webDomain?.let { Import.hostOf(it) } ?: packageName.orEmpty().substringBefore('#')   // (the phone names an app by its id and its signer, "id#certificate": the id is what is shown)
}

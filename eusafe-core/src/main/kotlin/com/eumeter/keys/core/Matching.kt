package com.eumeter.keys.core

/**
 * Which entries belong to the site or app asking to be filled. Strict on
 * purpose — a wrong match hands a password to the wrong place:
 *
 *  - a web page matches an entry whose address has the same host, or where one
 *    host is a subdomain of the other (login.bank.com ↔ bank.com); the shorter
 *    host must have at least two labels, so "com" or "co.uk" never match;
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
        if (domain != null) return Import.hostOf(url)?.let { sameSite(it, domain) } == true
        val pkg = packageName?.takeIf { it.isNotBlank() } ?: return false
        return url.trim().equals(appRef(pkg), ignoreCase = true)
    }

    fun sameSite(a: String, b: String): Boolean {
        val x = a.lowercase().removePrefix("www."); val y = b.lowercase().removePrefix("www.")
        if (x == y) return true
        val (shorter, longer) = if (x.length <= y.length) x to y else y to x
        return shorter.count { it == '.' } >= 1 && !TWO_LEVEL_SUFFIX.contains(shorter) && longer.endsWith(".$shorter")
    }

    /** Live entries for this site/app first, then everything else (for "pick another"). */
    fun split(state: VaultState, webDomain: String?, packageName: String?): Pair<List<EntryHistory>, List<EntryHistory>> =
        state.live.filter { it.current.kind == EntryVersion.KIND_LOGIN }.partition { matches(it.current, webDomain, packageName) }

    /** The address an entry saved here carries: "https://<host>" for a page, else the app's reference. */
    fun here(webDomain: String?, packageName: String?): String? =
        webDomain?.let { Import.hostOf(it) }?.let { "https://$it" } ?: packageName?.takeIf { it.isNotBlank() }?.let { appRef(it) }

    /** What to show the person as "where this is": the page's host, or the app. */
    fun label(webDomain: String?, packageName: String?): String =
        webDomain?.let { Import.hostOf(it) } ?: packageName.orEmpty()

    /** The common two-label public suffixes, so "example.co.uk" never matches "other.co.uk" via "co.uk". */
    private val TWO_LEVEL_SUFFIX = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk", "me.uk", "ltd.uk", "plc.uk", "net.uk",
        "com.au", "net.au", "org.au", "edu.au", "gov.au", "co.nz", "org.nz", "net.nz",
        "co.jp", "ne.jp", "or.jp", "co.za", "com.br", "com.mx", "com.ar", "com.tr", "com.cn", "com.hk",
        "com.sg", "com.my", "co.in", "co.kr", "co.il", "com.ua", "co.id", "com.ph", "github.io", "gitlab.io",
        "blogspot.com", "herokuapp.com", "netlify.app", "vercel.app", "pages.dev", "web.app", "firebaseapp.com",
    )
}

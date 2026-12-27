package com.eumeter.keys.fill

import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.Import
import com.eumeter.keys.core.Matching
import com.eumeter.keys.core.Psl

/**
 * AN APP THAT PLAINLY BELONGS TO A SITE (Jim, 2026-12-23: "when an app had the exact name of a website, prompt that
 * - dont force it of course could be risk of misleading, but most of the time users dont want to search the website
 * name that is exactly the app they downloaded").
 *
 * An app with no login of its own in the vault used to get nothing but the search. Now the logins of a site the app
 * plainly belongs to are OFFERED, after the unlock like every other, as suggestions: marked as such, never filled by
 * themselves, and the tap on one leads to a card that names the app as Android knows it (its name, its id, what
 * installed it) before anything goes in. The rules, on plain values, strongest evidence first:
 *
 *  1. [Why.VERIFIED]: Android itself has verified that the app may open that site's links (Digital Asset Links, read
 *     from what the phone already holds; eusafe asks nobody). A site vouching for the app. Only for the very host
 *     Android verified, or a login saved for a subdomain of it: the card names the host that was verified, never
 *     another address of the login.
 *  2. [Why.BARE]: the login carries the app's id with no signer, "androidapp://<id>" (written until 2026-12-24, or
 *     brought in from another password manager). An id proves nothing: asked once, then kept with the signer.
 *  3. [Why.PACKAGE]: the app's id, read backwards, is the site's registrable domain (com.example.app, example.com).
 *     Anyone can choose an id: a hint, and never where another installed app's id reads as the same site.
 *  4. [Why.NAME]: the app's name is the site's name or the login's title, letter for letter (case and spaces
 *     aside). The weakest: never where another installed app carries the same name.
 *
 * A REMEMBERED APP is a line on the login, "androidapp://<id>#<SHA-256 of the app's signing certificate>": the id
 * AND who signed it. It is the app's own login for the app of that id signed by that certificate, however it was
 * installed: Android takes an update to an app only from its signer, so the certificate is the app. (Until
 * 2026-12-24 it also had to come "from a store", and every installer but three counted as one: a rule that could be
 * met by any app that installs others, and that added nothing the certificate does not say. docs/EUSAFE.md §14.41.)
 */
object AppSites {
    enum class Why { VERIFIED, BARE, PACKAGE, NAME }

    /**
     * The asking app, as Android says it. [cert]: hex SHA-256 of its one signing certificate (null: not told, or
     * several signers). [verified]: the hosts Android has verified it for. [installer]: the id of the app that put
     * it on (null: none named). [twins]: other installed apps that carry the same name; [siteTwins]: other installed
     * apps whose id reads as the same site.
     */
    class App(val pkg: String, val label: String, val cert: String?, val verified: Set<String>, val installer: String? = null, val twins: Int = 0, val siteTwins: Int = 0,
        /** Certificates the app was signed with before and has moved on from by Android's own key rotation: an app remembered under one of them is still that app. */
        val past: Set<String> = emptySet())

    /** [site]: the host the reason is about (the one Android verified, the one the id or the name reads as), or the login's first where the reason names none. */
    class Suggestion(val login: EntryHistory, val why: Why, val site: String)

    /** The line a remembered app is kept as. */
    fun link(pkg: String, cert: String) = Matching.appRef(pkg) + "#" + cert.lowercase()

    /**
     * The app as eusafe-core's rules take an app ("packageName"): its id WITH its signer, so that what core matches,
     * holds and saves for an app is for that signer's app and no other of the id. Null where Android does not say
     * who signed it: such an app is matched by nothing.
     */
    fun place(pkg: String, cert: String?): String? = cert?.let { pkg + "#" + it.lowercase() }

    private fun isApp(url: String) = url.trim().startsWith(Matching.APP_SCHEME, true)
    fun linked(login: EntryHistory, app: App): Boolean = app.cert != null && (setOf(app.cert) + app.past).any { c -> login.current.urls.any { it.trim().equals(link(app.pkg, c), ignoreCase = true) } }
    /** The id alone, no signer: never a match, a reason to ask ([Why.BARE]). */
    fun bare(login: EntryHistory, pkg: String): Boolean = login.current.urls.any { it.trim().equals(Matching.appRef(pkg), ignoreCase = true) }

    /** The logins that remember this very app (its id and its signer): the app's own. The person's own before a shared one. */
    fun remembered(app: App, logins: List<EntryHistory>): List<EntryHistory> = logins.filter { linked(it, app) }.sortedBy { if (it.share == null) 0 else 1 }

    /** What a login's lines become when the app is remembered: the line with the signer, and the bare one of that id gone. */
    fun remember(urls: List<String>, pkg: String, cert: String): List<String> =
        (urls.filterNot { it.trim().equals(Matching.appRef(pkg), ignoreCase = true) } + link(pkg, cert)).distinctBy { it.trim().lowercase() }

    /**
     * "THIS PAGE IN THIS APP" IS A LINE OF ITS OWN (2026-12-24, docs/EUSAFE.md §14.44): what the tick "Don't ask
     * again for this login in this app" writes, for a page shown inside an app. Until then it wrote the app's own
     * line ([link]), so a login the person had let into one page of an app read as the app's own login, and the
     * other way round: the app's own login went unasked into any page of the same site the app showed, a subdomain
     * among them. The line names the app, its signer and the page's exact address (scheme and host); it matches
     * only that. It is no web address and not the app's own line: nothing else in eusafe matches by it.
     */
    fun pageLink(pkg: String, cert: String, page: String): String? {
        val host = Import.hostOf(page)?.lowercase() ?: return null
        return link(pkg, cert) + "/page/" + (if (Matching.schemeOf(page) == "http") "http" else "https") + "://" + host
    }
    fun rememberPage(urls: List<String>, pkg: String, cert: String, page: String): List<String>? =
        pageLink(pkg, cert, page)?.let { (urls + it).distinctBy { u -> u.trim().lowercase() } }
    /** The login was let into exactly this page ([page]: scheme and host, as the app says it) in exactly this app, by its signer now or before. */
    fun pageLinked(login: EntryHistory, app: App, page: String?): Boolean = page != null && app.cert != null &&
        (setOf(app.cert) + app.past).any { c -> pageLink(app.pkg, c, page)?.let { l -> login.current.urls.any { it.trim().equals(l, ignoreCase = true) } } == true }

    /**
     * Whether "Fill and remember this app" may be offered with a suggestion. Not for a login that carries only the
     * app's bare id ([Why.BARE]): another app under that id, signed by anybody, gets the same one question while
     * the real app is not on the phone, and remembering would write ITS signer onto the login. Such a login is
     * filled once at a time; it is remembered when Android has verified the app for the login's site (then the
     * reason is [Why.VERIFIED], which comes first), or when the person saves the sign-in again from the real app.
     */
    fun mayRemember(why: Why) = why != Why.BARE

    /** Letters and figures only, in lower case: "My Bank" and "mybank" are one name; "examp1e" and "example" are two, and so are look-alike letters of another alphabet. */
    fun plain(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }

    /** The site an app id reads as, backwards: com.example.app → example.com, uk.co.example.app → example.co.uk. Null where that is no registrable name. */
    fun siteOf(pkg: String): String? {
        val parts = pkg.lowercase().split('.').filter { it.isNotEmpty() }
        for (n in listOf(3, 2)) {
            if (parts.size < n) continue
            val host = parts.take(n).reversed().joinToString(".")
            if (runCatching { Psl.registrable(host) }.getOrNull() == host) return host
        }
        return null
    }

    private fun registrable(host: String): String? = runCatching { Psl.registrable(host.lowercase().removePrefix("www.")) }.getOrNull()

    /** Android verified the app for [verified]: that vouches for a login saved for that very host, or for a subdomain of it (never for its parent, nor a sister). */
    fun vouches(verified: String, host: String): Boolean {
        val v = verified.lowercase().removePrefix("*.").removePrefix("www."); val h = host.lowercase().removePrefix("www.")
        return h == v || (h.endsWith(".$v") && Matching.sameSite(v, h))
    }

    /**
     * What to offer [app], which has no login of its own among [logins] (the vault's logins, most recently used
     * first). [declined]: uids the person said are not for this app. One suggestion per login, by its strongest
     * reason; the strongest reasons first, otherwise in the order given.
     */
    fun suggest(app: App, logins: List<EntryHistory>, declined: Set<String> = emptySet()): List<Suggestion> {
        val bySite = siteOf(app.pkg)
        val name = plain(app.label)
        val out = ArrayList<Suggestion>()
        for (login in logins) {
            if (login.uid in declined || linked(login, app)) continue
            val hosts = login.current.urls.mapNotNull { u -> if (isApp(u)) null else Import.hostOf(u) }
            val first = hosts.firstOrNull().orEmpty()
            val vouched = app.verified.firstOrNull { v -> hosts.any { vouches(v, it) } }?.lowercase()?.removePrefix("*.")
            val byId = if (bySite != null && app.siteTwins == 0) hosts.firstOrNull { registrable(it) == bySite } else null
            val byName = if (name.length >= 3 && app.twins == 0) hosts.firstOrNull { h -> registrable(h)?.let { r -> plain(r.substringBefore('.')) == name || plain(r) == name } == true } else null
            out += when {
                vouched != null -> Suggestion(login, Why.VERIFIED, vouched)
                bare(login, app.pkg) -> Suggestion(login, Why.BARE, first)
                byId != null -> Suggestion(login, Why.PACKAGE, bySite!!)
                byName != null -> Suggestion(login, Why.NAME, byName)
                name.length >= 3 && app.twins == 0 && plain(login.current.title) == name -> Suggestion(login, Why.NAME, first)
                else -> continue
            }
        }
        return out.sortedBy { it.why.ordinal }
    }

    /** Only what Android itself checked is said without a warning. */
    fun strong(why: Why) = why == Why.VERIFIED

    /** The words for why a login is suggested, said on the card. */
    fun words(why: Why, site: String): String = when (why) {
        Why.VERIFIED -> "Android has checked with $site that this app may open its links: the site vouches for the app."
        Why.BARE -> "This login was saved for an app with this id, before eusafe kept who signed the app. An id proves nothing, and another app can carry it: check it is the app you installed. Here it is filled once at a time. To be asked no more: sign in there once by hand and let eusafe save it; the new login is for this very app, and the old one can go."
        Why.PACKAGE -> "The app's id reads as $site. Anyone can choose an id: check it is the app you installed."
        Why.NAME -> "The app's name is the same as this login's. A name proves nothing: check it is the app you installed."
    }

    /** How the card names the app: its name, as a NAME (a name can be anything, a site's address too), its id, and what put it on, by id (an installer's own name is its to choose). */
    fun appWords(app: App): String = "The app: named \"${com.eumeter.keys.core.Shown.name(app.label).ifBlank { "(no name)" }}\", id ${app.pkg}."

    /** Where the app came from, as a line of its own: it is the one thing on the card another app cannot choose for itself. */
    fun installerWords(app: App): String =
        app.installer?.takeIf { it.isNotBlank() }?.let { "Put on this phone by: $it." } ?: "Put on this phone by hand, or it came with the phone: no store is named for it."
    fun fromAStore(app: App): Boolean = !app.installer.isNullOrBlank()
}

/** What Android says of the asking app, read for [AppSites]. Nothing here asks a network. */
object Apps {
    /** [twins]: also count the other installed apps of the same name (it reads every app's name: only where a suggestion may be made, the vault open). */
    fun read(context: android.content.Context, pkg: String, twins: Boolean = true): AppSites.App? {
        val pm = context.packageManager
        val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return null
        // (the name is the app's to choose, every character of it: made fit to show by the one rule before anything reads it, [com.eumeter.keys.core.Shown])
        val label = com.eumeter.keys.core.Shown.name(pm.getApplicationLabel(info).toString())
        fun sha(s: android.content.pm.Signature) = java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
        val signing = runCatching { pm.getPackageInfo(pkg, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.takeIf { !it.hasMultipleSigners() } }.getOrNull()
        val cert = runCatching { signing?.apkContentsSigners?.singleOrNull()?.let(::sha) }.getOrNull()
        val past = runCatching { signing?.signingCertificateHistory?.map(::sha)?.toSet().orEmpty() - setOfNotNull(cert) }.getOrDefault(emptySet())
        val verified = if (android.os.Build.VERSION.SDK_INT < 31) emptySet() else runCatching {
            context.getSystemService(android.content.pm.verify.domain.DomainVerificationManager::class.java)
                ?.getDomainVerificationUserState(pkg)?.hostToStateMap
                ?.filterValues { it == android.content.pm.verify.domain.DomainVerificationUserState.DOMAIN_STATE_VERIFIED }?.keys?.map { it.lowercase().removePrefix("*.") }?.toSet()
        }.getOrNull().orEmpty()
        val installer = runCatching { pm.getInstallSourceInfo(pkg).installingPackageName }.getOrNull()
        val plain = AppSites.plain(label)
        // the other apps a person can open that carry the same name (the apps eusafe may see: the manifest's <queries>)
        // ...and the ones whose id reads as the same site (com.example.app beside com.example.other)
        val site = AppSites.siteOf(pkg)
        val same = if (!twins) 0 to 0 else runCatching {
            val others = pm.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.applicationInfo }.filter { it.packageName != pkg }.distinctBy { it.packageName }
            others.count { AppSites.plain(pm.getApplicationLabel(it).toString()) == plain } to (if (site == null) 0 else others.count { AppSites.siteOf(it.packageName) == site })
        }.getOrDefault(0 to 0)
        return AppSites.App(pkg, label, cert, verified, installer, same.first, same.second, if (cert == null) emptySet() else past)
    }

    /** "Not for this app": kept on this phone only, as the app's id and the login's own number (nothing of the login itself). */
    private fun prefs(context: android.content.Context) = context.getSharedPreferences("fill_apps", android.content.Context.MODE_PRIVATE)
    fun declined(context: android.content.Context, pkg: String): Set<String> = prefs(context).getStringSet("not:$pkg", emptySet()).orEmpty().toSet()
    fun decline(context: android.content.Context, pkg: String, uid: String) { prefs(context).edit().putStringSet("not:$pkg", declined(context, pkg) + uid).apply() }
}

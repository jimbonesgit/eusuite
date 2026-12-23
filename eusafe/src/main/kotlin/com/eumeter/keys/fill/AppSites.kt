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
 * themselves, and the tap on one leads to a card that names the app as Android knows it (its name, its id, where it
 * was installed from) before anything goes in. The rules, on plain values, strongest evidence first:
 *
 *  1. [Why.VERIFIED]: Android itself has verified that the app may open that site's links (Digital Asset Links, read
 *     from what the phone already holds; eusafe asks nobody). A site vouching for the app.
 *  2. [Why.PACKAGE]: the app's id, read backwards, is the site's registrable domain (com.example.app, example.com).
 *     Anyone can choose an id: a hint.
 *  3. [Why.NAME]: the app's name is the site's name or the login's title, letter for letter (case and spaces
 *     aside). The weakest: never where another installed app carries the same name.
 *
 * A REMEMBERED APP is a line on the login, "androidapp://<id>#<SHA-256 of the app's signing certificate>": the id
 * AND who signed it. It counts as a plain match only for the app of that id signed by that certificate and
 * installed from a store; signed by another, or installed from outside a store, it is a suggestion again and the
 * card asks again.
 */
object AppSites {
    enum class Why { REMEMBERED, VERIFIED, PACKAGE, NAME }

    /**
     * The asking app, as Android says it. [cert]: hex SHA-256 of its one signing certificate (null: not told, or
     * several signers). [verified]: the hosts Android has verified it for. [store]: installed by a store and not by
     * hand ([fromStore]). [twins]: other installed apps that carry the same name.
     */
    class App(val pkg: String, val label: String, val cert: String?, val verified: Set<String>, val store: Boolean, val twins: Int = 0, val installer: String? = null)

    class Suggestion(val login: EntryHistory, val why: Why, val site: String)

    /** The line a remembered app is kept as. */
    fun link(pkg: String, cert: String) = Matching.appRef(pkg) + "#" + cert.lowercase()

    private fun linked(login: EntryHistory, app: App): Boolean = app.cert != null && login.current.urls.any { it.trim().equals(link(app.pkg, app.cert), ignoreCase = true) }

    /** The logins that remember this very app (its id and its signer), where the app came from a store: plain matches. */
    fun remembered(app: App, logins: List<EntryHistory>): List<EntryHistory> = if (!app.store) emptyList() else logins.filter { linked(it, app) }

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
            if (login.uid in declined) continue
            val hosts = login.current.urls.mapNotNull { u -> if (u.trim().startsWith(Matching.APP_SCHEME, true)) null else Import.hostOf(u) }
            val site = hosts.firstOrNull().orEmpty()
            val why = when {
                // remembered, but the app is not from a store: asked again, each time
                linked(login, app) -> Why.REMEMBERED
                hosts.any { h -> app.verified.any { v -> Matching.sameSite(v, h) } } -> Why.VERIFIED
                bySite != null && hosts.any { registrable(it) == bySite } -> Why.PACKAGE
                name.length >= 3 && app.twins == 0 && (hosts.any { h -> registrable(h)?.let { r -> plain(r.substringBefore('.')) == name || plain(r) == name } == true } ||
                    plain(login.current.title) == name) -> Why.NAME
                else -> null
            } ?: continue
            out += Suggestion(login, why, site)
        }
        return out.sortedBy { it.why.ordinal }
    }

    /** An installer that is a store: anything but none, Android's own "install this file" screens and the developer's cable. */
    fun fromStore(installer: String?): Boolean = !installer.isNullOrBlank() && installer !in BY_HAND && !installer.endsWith(".packageinstaller")
    private val BY_HAND = setOf("com.android.shell", "com.google.android.packageinstaller", "com.android.packageinstaller", "com.samsung.android.packageinstaller", "com.miui.packageinstaller")

    /** The words for why a login is suggested, said on the card. */
    fun words(why: Why, site: String, app: App): String = when (why) {
        Why.REMEMBERED -> if (!app.store) "You said before that this app may have this login. The app was not installed from a store, so eusafe asks each time."
            else "You said before that this app may have this login."
        Why.VERIFIED -> "Android has checked that this app belongs to $site."
        Why.PACKAGE -> "The app's id reads as $site. Anyone can choose an id: check it is the app you installed."
        Why.NAME -> "The app's name is the same as this login's. A name proves nothing: check it is the app you installed."
    }
}

/** What Android says of the asking app, read for [AppSites]. Nothing here asks a network. */
object Apps {
    /** [twins]: also count the other installed apps of the same name (it reads every app's name: only where a suggestion may be made, the vault open). */
    fun read(context: android.content.Context, pkg: String, twins: Boolean = true): AppSites.App? {
        val pm = context.packageManager
        val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return null
        val label = pm.getApplicationLabel(info).toString()
        val cert = runCatching {
            pm.getPackageInfo(pkg, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.takeIf { !it.hasMultipleSigners() }
                ?.apkContentsSigners?.singleOrNull()?.let { s -> java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }
        }.getOrNull()
        val verified = if (android.os.Build.VERSION.SDK_INT < 31) emptySet() else runCatching {
            context.getSystemService(android.content.pm.verify.domain.DomainVerificationManager::class.java)
                ?.getDomainVerificationUserState(pkg)?.hostToStateMap
                ?.filterValues { it == android.content.pm.verify.domain.DomainVerificationUserState.DOMAIN_STATE_VERIFIED }?.keys?.map { it.lowercase().removePrefix("*.") }?.toSet()
        }.getOrNull().orEmpty()
        val installer = runCatching { pm.getInstallSourceInfo(pkg).installingPackageName }.getOrNull()
        val plain = AppSites.plain(label)
        // the other apps a person can open that carry the same name (the apps eusafe may see: the manifest's <queries>)
        val same = if (!twins) 0 else runCatching {
            pm.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.applicationInfo }.filter { it.packageName != pkg }.distinctBy { it.packageName }
                .count { AppSites.plain(pm.getApplicationLabel(it).toString()) == plain }
        }.getOrDefault(0)
        val by = installer?.let { i -> runCatching { pm.getApplicationLabel(pm.getApplicationInfo(i, 0)).toString() }.getOrNull() ?: i }
        return AppSites.App(pkg, label, cert, verified, AppSites.fromStore(installer), same, by)
    }

    /** "Not for this app": kept on this phone only, as the app's id and the login's own number (nothing of the login itself). */
    private fun prefs(context: android.content.Context) = context.getSharedPreferences("fill_apps", android.content.Context.MODE_PRIVATE)
    fun declined(context: android.content.Context, pkg: String): Set<String> = prefs(context).getStringSet("not:$pkg", emptySet()).orEmpty().toSet()
    fun decline(context: android.content.Context, pkg: String, uid: String) { prefs(context).edit().putStringSet("not:$pkg", declined(context, pkg) + uid).apply() }
}

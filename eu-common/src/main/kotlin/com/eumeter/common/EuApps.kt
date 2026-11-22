package com.eumeter.common

/**
 * THE FAMILY, LISTED ONCE. Each app's lowercase name, its Android package,
 * its desktop program, and the host its `eu://` links use (the name itself).
 *
 * Before 2026-11-18 each app that needed to know its siblings spelled them
 * out where it stood: `isEuFamily` in ui-core (which had missed eumessages
 * and eubrowser), the install scripts, the `<queries>` lists, the seam
 * clients. The scripts and manifests can't import Kotlin; everything else
 * reads this.
 */
object EuApps {

    data class App(
        /** Lowercase, as the family always writes it. Also the link host. */
        val name: String,
        /** The Android application id; null when there is no phone app. */
        val androidPackage: String?,
        /** The desktop program (its .deb / launcher name); null when there is no desktop app. */
        val desktopProgram: String?,
        /** One line: what it is, in the family's words. */
        val what: String,
    )

    val EUMETER = App("eumeter", "com.eumeter.app", "eumeter", "know thyself")
    val EUSYNC = App("eusync", "com.eumeter.eusync", "eusync", "carries eumeter's record, and the family's, between devices")
    /** euhome's application id is still com.eumeter.eulock (it was eulock once). */
    val EUHOME = App("euhome", "com.eumeter.eulock", null, "home-screen accesses for eumeter")
    val EUMAPS = App("eumaps", "com.eumeter.eumaps", null, "food and places on a map")
    /** euview has its own desktop program since 2026-11-22 (euview-desktop). */
    val EUVIEW = App("euview", "com.eumeter.euview", "euview", "file viewer")
    /** eufiles' desktop program also opens files (the same shared viewers). */
    val EUFILES = App("eufiles", "com.eumeter.eufiles", "eufiles", "file manager")
    val EUWEATHER = App("euweather", "com.eumeter.euweather", "euweather", "weather, with its figures shown")
    val EUMESSAGES = App("eumessages", "com.eumeter.eumessages", "eumessages", "every app's messages in one inbox")
    val EUBROWSER = App("eubrowser", "com.eumeter.eubrowser", "eubrowser", "web browser: Firefox and a thin layer")
    /** eulock's application id is com.eumeter.keys (euhome kept com.eumeter.eulock). */
    val EULOCK = App("eulock", "com.eumeter.keys", "eulock", "keys: the recovery words and the vault")
    /** euclock (docs/EUCLOCK.md): phone, and the desktop program (stage C5, euclock-desktop). */
    val EUCLOCK = App("euclock", "com.eumeter.euclock", "euclock", "clock, alarms, timers and stopwatches")
    /**
     * eumail (docs/EUMAIL.md, 2026-11-20): the family's mail app = Thunderbird for Android and a thin layer
     * of ours, built like eubrowser (upstream source outside the repo). The desktop program (2026-11-20) is
     * Thunderbird desktop and a thin layer, installed like eubrowser: ~/.local/bin/eumail (eumail/desktop/).
     */
    val EUMAIL = App("eumail", "com.eumeter.eumail", "eumail", "mail: Thunderbird and a thin layer")
    /**
     * euoffice (docs/EUOFFICE.md, 2026-11-20): full office editing = Collabora Office and a thin layer of
     * ours (upstream source outside the repo, like eumail). Phone app and desktop program (/opt/euoffice, .deb).
     */
    val EUOFFICE = App("euoffice", "com.eumeter.euoffice", "euoffice", "office: Collabora Office and a thin layer")

    val ALL: List<App> = listOf(EUMETER, EUSYNC, EUHOME, EUMAPS, EUVIEW, EUFILES, EUWEATHER, EUMESSAGES, EUBROWSER, EULOCK, EUCLOCK, EUMAIL, EUOFFICE)

    fun byName(name: String): App? = ALL.firstOrNull { it.name.equals(name, ignoreCase = true) }
    fun byPackage(pkg: String): App? = ALL.firstOrNull { it.androidPackage == pkg }
    fun byProgram(program: String): App? = ALL.firstOrNull { it.desktopProgram == program }

    /**
     * True for an app id, package, program name, `.desktop` id or path of
     * the family ("com.eumeter.eufiles", "eulock", "/usr/bin/eusync",
     * "eumessages.desktop"). Debug builds' suffixes still count.
     */
    fun isFamily(id: String): Boolean {
        val l = id.lowercase()
        if (l.startsWith("com.eumeter.")) return true
        return ALL.any { l.contains(it.name) }
    }
}

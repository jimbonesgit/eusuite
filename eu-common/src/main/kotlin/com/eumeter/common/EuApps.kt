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
        /**
         * The app's folder under `eusuite/` in what eusync carries (and so on the
         * remote and on every other device). Written once, shared between devices
         * that may run different versions: it does NOT follow a rename.
         */
        val carryName: String = name,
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
    /**
     * eusafe (docs/EUSAFE.md), the family's security home. It was "eulock" until 2026-11-22 (and is
     * unrelated to euhome's old name). Its application id is com.eumeter.keys, as it always was; what it
     * wrote under the old word stays there: the vault folder `eulock/`, `*.eulock` files, and its carry
     * folder `eusuite/eulock`.
     */
    val EUSAFE = App("eusafe", "com.eumeter.keys", "eusafe", "the safe: logins, one-time codes, notes and the recovery words", carryName = "eulock")
    /**
     * eutime (docs/EUTIME.md): phone, and the desktop program (eutime-desktop). It was "euclock" until
     * 2026-11-22; the application id (and the Kotlin package) is still com.eumeter.euclock, so the phone
     * sees an update of the installed app.
     */
    val EUTIME = App("eutime", "com.eumeter.euclock", "eutime", "clock, alarms, timers and stopwatches", carryName = "euclock")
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

    val ALL: List<App> = listOf(EUMETER, EUSYNC, EUHOME, EUMAPS, EUVIEW, EUFILES, EUWEATHER, EUMESSAGES, EUBROWSER, EUSAFE, EUTIME, EUMAIL, EUOFFICE)

    /**
     * NAMES APPS HAD BEFORE A RENAME → the name now (Jim, 2026-11-22: eulock → eusafe, euclock → eutime).
     * The ONE alias table: whatever was written under an old name — an `eu://euclock/…` link in a note or
     * on a tile, a routine's trigger, a consent kept per app, a desktop folder — is read through here and
     * means the renamed app. Nothing already written is rewritten; new things are written with the new name.
     * (euhome was "eulock" before 2026-10-29, but nothing addressed it by that name: links and the seam
     * came later. Its application id com.eumeter.eulock is found by [byPackage], not here.)
     */
    val FORMER_NAMES: Map<String, String> = mapOf("eulock" to "eusafe", "euclock" to "eutime")

    /** [name] as the family writes it today: a former name becomes the current one; anything else is returned as it is. */
    fun current(name: String): String = FORMER_NAMES[name.lowercase()] ?: name

    /** Every name [name]'s app has gone by, the current one first ("eutime", "euclock"): for reading what was kept under a name. */
    fun everNamed(name: String): List<String> = current(name).let { now -> listOf(now) + FORMER_NAMES.filterValues { it == now }.keys }

    /** The app of this name, current or former. */
    fun byName(name: String): App? = current(name).let { n -> ALL.firstOrNull { it.name.equals(n, ignoreCase = true) } }
    fun byPackage(pkg: String): App? = ALL.firstOrNull { it.androidPackage == pkg }
    fun byProgram(program: String): App? = current(program).let { p -> ALL.firstOrNull { it.desktopProgram == p } }

    /**
     * True for an app id, package, program name, `.desktop` id or path of
     * the family ("com.eumeter.eufiles", "eusafe", "/usr/bin/eusync",
     * "eumessages.desktop"), under a former name too ("euclock.desktop").
     * Debug builds' suffixes still count.
     */
    fun isFamily(id: String): Boolean {
        val l = id.lowercase()
        if (l.startsWith("com.eumeter.")) return true
        return ALL.any { l.contains(it.name) } || FORMER_NAMES.keys.any { l.contains(it) }
    }
}

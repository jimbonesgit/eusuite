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
        /**
         * The app's line under its name where it first greets the person (Jim, 2026-11-26: eumeter
         * says "know thyself"; the others say it of their own thing, playfully). Words only: the marks
         * stay as they are.
         */
        val motto: String = "",
        /**
         * It answers the family's door (phone: its provider; computer: its socket). An app without one is still one of
         * the family (its name, its mark, its tiles); it is only never asked for anything it cannot do: see [WITH_DOOR].
         */
        val door: Boolean = true,
    ) {
        /** There is an [name] for a phone. */
        val onPhone: Boolean get() = androidPackage != null
        /** There is an [name] for a computer (euhome's window is one, though its [desktopProgram] is not listed: see there). */
        val onComputer: Boolean get() = desktopProgram != null || name == "euhome"
        /** What the program is called on a computer. */
        val program: String get() = desktopProgram ?: name
    }

    val EUMETER = App("eumeter", "com.eumeter.app", "eumeter", "know thyself", motto = "know thyself")
    val EUSYNC = App("eusync", "com.eumeter.eusync", "eusync", "carries eumeter's record, and the family's, between devices", motto = "know thyself, everywhere")
    /** euhome's application id is still com.eumeter.eulock (it was eulock once). */
    val EUHOME = App("euhome", "com.eumeter.eulock", null, "home-screen accesses for eumeter", motto = "know thy home")
    val EUMAPS = App("eumaps", "com.eumeter.eumaps", null, "food and places on a map", motto = "know thy location")
    /** euview has its own desktop program since 2026-11-22 (euview-desktop). */
    val EUVIEW = App("euview", "com.eumeter.euview", "euview", "file viewer", motto = "know thy pages")
    /** eufiles' desktop program also opens files (the same shared viewers). */
    val EUFILES = App("eufiles", "com.eumeter.eufiles", "eufiles", "file manager", motto = "know thy files")
    val EUWEATHER = App("euweather", "com.eumeter.euweather", "euweather", "weather, with its figures shown", motto = "know thy weather")
    val EUMESSAGES = App("eumessages", "com.eumeter.eumessages", "eumessages", "every app's messages in one inbox", motto = "know thy people")
    val EUBROWSER = App("eubrowser", "com.eumeter.eubrowser", "eubrowser", "web browser: Firefox and a thin layer", motto = "know thy web")
    /**
     * eusafe (docs/EUSAFE.md), the family's security home. It was "eulock" until 2026-11-22 (and is
     * unrelated to euhome's old name). Its application id is com.eumeter.keys, as it always was; what it
     * wrote under the old word stays there: the vault folder `eulock/`, `*.eulock` files, and its carry
     * folder `eusuite/eulock`.
     */
    val EUSAFE = App("eusafe", "com.eumeter.keys", "eusafe", "the safe: logins, one-time codes, notes and the recovery words", carryName = "eulock", motto = "secure thyself")
    /**
     * eutime (docs/EUTIME.md): phone, and the desktop program (eutime-desktop). It was "euclock" until
     * 2026-11-22; the application id (and the Kotlin package) is still com.eumeter.euclock, so the phone
     * sees an update of the installed app.
     */
    val EUTIME = App("eutime", "com.eumeter.euclock", "eutime", "clock, alarms, timers and stopwatches", carryName = "euclock", motto = "know thy time")
    /**
     * eumail (docs/EUMAIL.md, 2026-11-20): the family's mail app = Thunderbird for Android and a thin layer
     * of ours, built like eubrowser (upstream source outside the repo). The desktop program (2026-11-20) is
     * Thunderbird desktop and a thin layer, installed like eubrowser: ~/.local/bin/eumail (eumail/desktop/).
     */
    val EUMAIL = App("eumail", "com.eumeter.eumail", "eumail", "mail: Thunderbird and a thin layer", motto = "know thy mail")
    /**
     * euoffice (docs/EUOFFICE.md, 2026-11-20): full office editing = Collabora Office and a thin layer of
     * ours (upstream source outside the repo, like eumail). Phone app and desktop program (/opt/euoffice, .deb).
     */
    val EUOFFICE = App("euoffice", "com.eumeter.euoffice", "euoffice", "office: Collabora Office and a thin layer", motto = "know thy work")

    /** eubooks (docs/EUBOOKS.md, 2026-11-27): the reader for the person's own books, and their Kindle highlights. Phone and desktop. */
    val EUBOOKS = App("eubooks", "com.eumeter.eubooks", "eubooks", "reader for your own books, with your Kindle highlights", motto = "know thy library")

    /**
     * eucalendar (docs/EUCALENDAR.md, 2026-12-08): the family's calendar. Calendar files (.ics) from any service
     * and, on the phone, the calendars already on the device, in one shared space with its own events. No internet.
     */
    val EUCALENDAR = App("eucalendar", "com.eumeter.eucalendar", "eucalendar", "calendar: your own events and every calendar you bring in, in one place", motto = "know thy schedule")

    /** eustudio (docs/EUSTUDIO.md): making music from nothing. Desktop since 2026-12-04, phone since 2026-12-09 (one studio, compiled by both). */
    val EUSTUDIO = App("eustudio", "com.eumeter.eustudio", "eustudio", "making music from nothing: tap a beat, hum a tune, draw a sound", motto = "know thy sounds")

    /** eureferences (docs/EUREFERENCES.md, window since 2026-12-16): references put right by rule, and a library of them. Phone since 2026-12-20 (the same screens). */
    val EUREFERENCES = App("eureferences", "com.eumeter.eureferences", "eureferences", "your references in one place, cited and listed in any style", motto = "know thy sources")

    /** eumusic (docs/EUMUSIC.md, 2026-12-16): every player on the phone in one place, and the gate between them. Plays nothing itself. Phone only so far. */
    val EUMUSIC = App("eumusic", "com.eumeter.eumusic", null, "every player in one place: see it, steer it, one at a time", motto = "know thy music")

    /**
     * euinstaller (docs/EUINSTALLER.md, 2026-12-18): puts the family's apps on a phone and keeps them up to date, from
     * the public releases, each file checked against a signed list. On the computer (a window since 2026-12-20) it asks the
     * update helper (scripts/desktop-updates), which also fetches once a day by itself.
     */
    val EUINSTALLER = App("euinstaller", "com.eumeter.euinstaller", "euinstaller", "gets the family's apps and keeps them up to date", motto = "know thy updates")

    /**
     * eukeyboard (docs/EUKEYBOARD.md, 2026-12-21): the family's phone keyboard: HeliBoard under a layer of ours
     * (eukeyboard/), swipe typing by an open engine, the person's learnt words as plain files eusync may carry.
     * No internet permission, ever. Phone only.
     */
    val EUKEYBOARD = App("eukeyboard", "com.eumeter.eukeyboard", null, "a keyboard that learns your words and keeps them yours", motto = "know thy words")

    /**
     * eutube (docs/EUTUBE.md): SmartTube and a thin layer of ours, built like eubrowser. It has no door and lends
     * nothing to the others ([App.door]); it was missing here until 2026-12-25 for that reason, and so its tiles on
     * eumeter's home were an unknown program's (Jim: "eutube for example is on this device but icon is not proper").
     */
    val EUTUBE = App("eutube", "com.eumeter.eutube", "eutube", "YouTube without adverts, on the phone and on a TV; the phone is the TV's remote", door = false)

    val ALL: List<App> = listOf(EUMETER, EUSYNC, EUHOME, EUMAPS, EUVIEW, EUFILES, EUWEATHER, EUMESSAGES, EUBROWSER, EUSAFE, EUTIME, EUMAIL, EUOFFICE, EUBOOKS, EUCALENDAR, EUSTUDIO, EUREFERENCES, EUMUSIC, EUINSTALLER, EUKEYBOARD, EUTUBE)

    /**
     * The apps another app may ask, offer to or carry for, over the family's door. Whoever asks the family something
     * goes through this list; [ALL] is for names, marks, tiles, windows and what is installed.
     */
    val WITH_DOOR: List<App> = ALL.filter { it.door }

    /**
     * Packages the family's release makes that are no app: eushell, the GNOME extension, has no window, no menu entry
     * and nothing to open, so it is on no tile.
     */
    val NO_APP: Set<String> = setOf("eushell")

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
     * THE FAMILY APP AN APP TILE OPENS, whichever device made the tile (Jim, 2026-12-01: "if the same
     * eusuite app on mobile and desktop its tile should link up easily automatically"). A phone keeps
     * an Android package ("com.eumeter.eufiles"), a computer a command ("/opt/eufiles/bin/eufiles %U",
     * "~/.local/bin/eubrowser --new-window") or a menu id ("eutime.desktop"); each names the same app,
     * so each device opens its own copy of it. Strict, unlike [isFamily]: an exact package, or a
     * command whose program (its first word's last path part) is a family program or name, current
     * or former. Where a family program is laid under another word its folder names it:
     * "/usr/share/eusuite/eutube/start" (a layer app put on by euinstaller), "/opt/euoffice/bin/coda-qt".
     * Anything else — every other app, an address — is null and stays as it was.
     * euhome's id com.eumeter.eulock is euhome's (by package, before any name).
     */
    fun forTarget(target: String): App? {
        val t = target.trim()
        if (t.isEmpty()) return null
        byPackage(t)?.let { return it }
        if (t.startsWith("com.eumeter.")) return null       // an id that is no app's: never guessed from its words
        if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(t)) return null   // an address (https:, eu:, file:)
        val first = programOf(t)
        LAID.firstNotNullOfOrNull { it.matchEntire(first) }?.let { m -> return byName(m.groupValues[1]) }
        val word = first.substringAfterLast('/').removeSuffix(".desktop").lowercase()
        if (word.isEmpty()) return null
        return byProgram(word) ?: byName(word)
    }

    /** The program a command starts: its first word, without quotes, past an `env` and the settings before it. */
    fun programOf(command: String): String {
        var rest = command.trim()
        while (true) {
            val quote = rest.firstOrNull()?.takeIf { it == '"' || it == '\'' }
            val word = if (quote != null) rest.drop(1).substringBefore(quote) else rest.substringBefore(' ')
            val after = rest.drop(word.length + if (quote != null) 2 else 0).trim()
            if (after.isEmpty() || !(word.substringAfterLast('/') == "env" || Regex("[A-Za-z_][A-Za-z0-9_]*=.*").matches(word))) return word
            rest = after
        }
    }

    /** Where a family program is laid whose file has another name than the app: the folder says which app it is. */
    private val LAID = listOf(Regex("/usr/share/eusuite/([a-z]+)/start"), Regex("/opt/([a-z]+)/bin/(?:coda-qt|\\1-open)"))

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

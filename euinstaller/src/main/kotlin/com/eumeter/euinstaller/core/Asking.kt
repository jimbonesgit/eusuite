package com.eumeter.euinstaller.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * WHAT ANDROID WILL ASK (docs/EUINSTALLER.md, "Android's questions"). Jim, 2026-12-21: "on first time ofc makes sense
 * but with each app each update its a lot of repetition it would be nice to cut out if theres a way to."
 *
 * The rules are Android's own, read from PackageInstaller.SessionParams.setRequireUserAction in the SDK's sources
 * (android-36.1). An install goes on with no question only when ALL of these hold:
 *   - Android 12 or newer, and the session says USER_ACTION_NOT_REQUIRED;
 *   - the installer declares UPDATE_PACKAGES_WITHOUT_USER_ACTION (euinstaller does);
 *   - it is an UPDATE, and the installer is the app's installer of record (its update owner, where the app has one),
 *     or it is updating itself;
 *   - the app being put on is made for a recent enough Android ([targetFloor]): the floor rises with each Android.
 * A new app is always asked about. Nothing here decides what Play Protect asks: that is Google's, not Android's.
 */
enum class Asks {
    /** Goes on with no question. */
    NOTHING,
    /** Android asks this time; allowed once, euinstaller is the app's installer and the next ones go on unasked. */
    THIS_ONCE,
    /** Android asks at every update of this app on this device. */
    EVERY_TIME,
}

/** euinstaller's own package: the installer of record it looks for. */
const val SELF_PACKAGE = "com.eumeter.euinstaller"

/** The newest Android whose floor is written down in the sources read (android-36.1). */
const val NEWEST_KNOWN = 36

/**
 * The lowest target level an app may have to be updated unasked on Android [sdk]; null: this Android never updates
 * unasked (before 12). Past [NEWEST_KNOWN] the last known floor is used: Android's own note says it will rise, so a
 * newer Android may still ask, and euinstaller then says what Android said.
 */
fun targetFloor(sdk: Int): Int? = when {
    sdk < 31 -> null
    sdk <= 32 -> 29
    sdk == 33 -> 30
    sdk == 34 -> 31
    sdk == 35 -> 33
    else -> 34
}

/**
 * What Android will ask for an UPDATE of an app that is on the device. [installer]: its installer of record;
 * [updateOwner]: its update owner (Android 14 on; null: none); [targetSdk]: the level the build going on is made for.
 */
fun asks(sdk: Int, pkg: String, installer: String?, updateOwner: String?, targetSdk: Int, self: String = SELF_PACKAGE): Asks {
    val floor = targetFloor(sdk) ?: return Asks.EVERY_TIME
    if (targetSdk < floor) return Asks.EVERY_TIME
    if (pkg == self) return Asks.NOTHING
    if (updateOwner != null && updateOwner != self) return Asks.THIS_ONCE
    return if (installer == self) Asks.NOTHING else Asks.THIS_ONCE
}

/**
 * Does the daily check leave an app for another day? An update ends the app it replaces. From Android 14 Android
 * itself says whether the app is being used ([gentle]: true, it is; null, Android could not say), and that answer
 * decides: another app's music holds nothing back. On Android 12 and 13 nothing says so to an installer, and an
 * update went on in the middle of a film (found 2026-12-27, eutube on a TV). What any app may know there, with no
 * permission, is whether sound is playing on the device ([soundPlaying]) and whether this app is one that plays
 * ([plays]: it has a service for playing in the background): only then may the film or the music be this app's, and
 * it is left; the next day's check, or Update on the page, puts it on. Every other app is updated.
 */
fun leftForLater(sdk: Int, gentle: Boolean?, soundPlaying: Boolean, plays: Boolean): Boolean =
    if (sdk >= 34 && gentle != null) gentle else soundPlaying && plays

/** Said once, the first time an update waits because the app came another way. */
const val ONCE_WORDS = "Android asks once for each app that was put on another way (from a computer, or by an older euinstaller). " +
    "Allow it, and from then on that app's updates go on by themselves."

/** Why an app is asked about at every update, for its page; null when it is not. */
fun everyTimeWhy(sdk: Int, targetSdk: Int, name: String): String? {
    val floor = targetFloor(sdk) ?: return "This Android asks at every update. From Android 12 on, updates go on by themselves."
    return if (targetSdk < floor) "Android asks at every update of $name here: it is made for an older Android (level $targetSdk) than this one lets update unasked (level $floor)." else null
}

/** One app put on or brought up to date, as euinstaller remembers it. */
data class Done(
    val pkg: String, val name: String, val at: Long, val version: String,
    /** By the daily check, nobody pressing anything. */
    val byItself: Boolean,
    /** A new app, not an update. */
    val fresh: Boolean = false,
    /** What this build asks Android for that the one before did not (short names). */
    val newPermissions: List<String> = emptyList(),
)

/** The quiet line for [d] under Updates: "eumusic updated by itself, 2026/12/21 03:12". */
fun latelyLine(d: Done): String {
    val time = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.ROOT).format(Date(d.at))
    val what = when { d.fresh -> "put on"; d.byItself -> "updated by itself"; else -> "updated" }
    val more = if (d.newPermissions.isEmpty()) "" else ". It now also asks Android for: ${d.newPermissions.joinToString(", ")}"
    return "${d.name} $what, $time$more"
}

/** What [now] asks for that [before] did not, by their short names, in the order given. */
fun newPermissions(before: Collection<String>, now: Collection<String>): List<String> =
    now.filter { it !in before }.distinct().map { it.substringAfterLast('.') }

/** The newest first, no more than [most]. */
fun lately(all: List<Done>, most: Int = 30): List<Done> = all.sortedByDescending { it.at }.take(most)

package com.eumeter.common

/**
 * "TONES FOLLOW THE DAY AND SEASONS", ACROSS THE FAMILY (Jim, 2026-11-18:
 * "day/night tones: each app deserves them, with a master key in eumeter if
 * users want to do all at once").
 *
 * Every family app keeps its own switch (on by default) in its own private
 * preferences — phone: eu-seam `TonesPref`; desktop: eu-desk `TonesPref`.
 * eumeter's Settings › Appearance has "Apply to all family apps": a one-time
 * set of every other app's switch to eumeter's value, never a lock — each
 * app's own switch stays the truth afterwards.
 *
 * Over the family door the method/op is [OP] with the value [encode]d
 * ("on"/"off"). Only [MASTER] may set another app's switch.
 */
object TonesFamily {
    /** The seam method (phone) and socket op (desktop). */
    const val OP = "tones"

    /** The one app whose "Apply to all" may set the others. */
    val MASTER: EuApps.App = EuApps.EUMETER

    /**
     * Family apps this door cannot reach: eumaps and euoffice follow the tide with a switch of their own only (their
     * pages keep it). eumail's phone app follows the tide since 2026-12-18 and answers [OP] through its own family
     * door (EumailFamilyProvider), and eubrowser's the same day through its own (EubrowserFamilyProvider), so both
     * are targets.
     */
    val OWN_SWITCH: Set<String> = setOf(EuApps.EUMAPS.name, EuApps.EUOFFICE.name)
    val WITHOUT_ON_PHONE: Set<String> = OWN_SWITCH

    /** The apps the master sets on the phone (every family app with a phone app, but eumeter itself and [WITHOUT_ON_PHONE]). */
    fun phoneTargets(): List<EuApps.App> =
        EuApps.WITH_DOOR.filter { it.androidPackage != null && it != MASTER && it.name !in WITHOUT_ON_PHONE }

    /** The same on the desktop. */
    fun desktopTargets(): List<EuApps.App> =
        EuApps.WITH_DOOR.filter { it.desktopProgram != null && it != MASTER && it.name !in OWN_SWITCH }

    fun encode(on: Boolean): String = if (on) "on" else "off"

    /** "on"/"off" (and true/false, 1/0); null for anything else — never guessed. */
    fun decode(s: String?): Boolean? = when (s?.trim()?.lowercase()) {
        "on", "true", "1" -> true
        "off", "false", "0" -> false
        else -> null
    }

    /** True when [callerPackage] (as Android names it) may set this app's switch. */
    fun mayCallerSet(callerPackage: String?): Boolean =
        callerPackage != null && callerPackage == MASTER.androidPackage
}

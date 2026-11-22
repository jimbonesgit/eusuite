package com.eumeter.euhome

import com.eumeter.common.AppBlocks

/**
 * "ON" MUST MEAN "WORKING" (docs/USABILITY_2026-11-21.md U44, F1). Android's
 * settings say whether a service is SWITCHED on; only the service being
 * connected in this process says it is RUNNING. The page, the block's
 * notification and the answer to eumeter all read this one mapping, so they
 * can never say different things. Plain Kotlin: no Android, tested
 * (BlockWordsTest).
 */
object BlockWords {
    /** A freshly started process: Android connects an enabled service a moment after; no alarm before this. */
    const val SETTLE_MS = 5_000L

    enum class Service {
        /** Switched on and connected: it does its work. */
        RUNNING,
        /** Switched on, the process only just started: Android is still connecting it. */
        STARTING,
        /** Switched on in Android's settings, but not connected: nothing is being done. */
        STALLED,
        OFF,
    }

    /** What a status row shows. */
    enum class Mark(val word: String) { ON("On"), ATTENTION("Needs attention"), OFF("Off") }

    /**
     * [inSettings]: switched on in Android's settings. [connected]: Android
     * has the service bound in this process. [processAgeMs]: how long this
     * process has lived (a service is connected shortly after a start).
     */
    fun service(inSettings: Boolean, connected: Boolean, processAgeMs: Long = Long.MAX_VALUE): Service = when {
        !inSettings -> Service.OFF
        connected -> Service.RUNNING
        processAgeMs < SETTLE_MS -> Service.STARTING
        else -> Service.STALLED
    }

    fun mark(s: Service): Mark = when (s) {
        Service.RUNNING, Service.STARTING -> Mark.ON
        Service.STALLED -> Mark.ATTENTION
        Service.OFF -> Mark.OFF
    }

    /** Does it do its work now (or is about to, a moment after a start)? */
    fun working(s: Service): Boolean = s == Service.RUNNING || s == Service.STARTING

    /** The section's line. [entry] is the service's name in Android's Accessibility list. */
    fun stateLine(s: Service, entry: String): String = when (s) {
        Service.RUNNING -> "On and running."
        Service.STARTING -> "On. Android is still connecting it…"
        Service.STALLED -> "On in Android's settings, but the service isn't running, so nothing happens. " +
            "Switch “$entry” off and on again under Accessibility."
        Service.OFF -> "Off. Turn on “$entry” under Accessibility."
    }

    /**
     * A block exists but nothing keeps its apps closed: the notification's
     * title and text (and the page's line). Null while blocking works.
     */
    fun unenforced(s: Service, routineName: String, until: String): Pair<String, String>? = when (s) {
        Service.RUNNING, Service.STARTING -> null
        Service.OFF -> "Not blocking: App blocking is off" to
            "“$routineName” runs until $until, but nothing keeps its apps closed. Tap to switch App blocking on."
        Service.STALLED -> "Not blocking: App blocking isn't running" to
            "“$routineName” runs until $until, but nothing keeps its apps closed. Tap, then switch App blocking off and on."
    }

    /** "1 h 12 min left", "12 min left", "under a minute left". */
    fun left(ms: Long): String {
        val min = ms / 60_000L
        return when {
            ms < 60_000L -> "under a minute left"
            min < 60 -> "$min min left"
            min % 60 == 0L -> "${min / 60} h left"
            else -> "${min / 60} h ${min % 60} min left"
        }
    }

    /**
     * A gentle block's pause ([AppBlocks.GENTLE_WAIT_S]) counted from
     * [from] on the wall clock: whole seconds still to wait, rounded up, never
     * more than the pause itself (a clock set back restarts it, never extends it).
     */
    fun pauseLeft(from: Long, now: Long, waitS: Int = AppBlocks.GENTLE_WAIT_S): Int {
        val left = from + waitS * 1000L - now
        return if (left <= 0) 0 else ((left + 999) / 1000).toInt().coerceAtMost(waitS)
    }

    /**
     * LET THROUGH (docs/ROUTINES.md §8.6) needs four grants to do all it
     * says; the ones still missing, in the words euhome's page uses for
     * them. Empty = it works in full.
     */
    fun throughMissing(contacts: Boolean, screening: Boolean, dnd: Boolean, notifs: Boolean): List<String> = buildList {
        if (!contacts) add("Contacts")
        if (!screening) add("call screening")
        if (!dnd) add("Do not disturb access")
        if (!notifs) add("notification access")
    }

    /** What a let-through block isn't doing while grants are missing. Null = nothing missing. */
    fun throughLine(missing: List<String>): String? = if (missing.isEmpty()) null else
        "Letting chosen people through isn't fully working: calls and messages may all come as usual. Still to allow: " +
            missing.joinToString(", ") + "."

    /** "Stopped 4 opens · 2 calls or messages held" — what a block has done so far; null when nothing yet. */
    fun doneSoFar(b: AppBlocks.Block): String? = listOfNotNull(
        when (b.attempts) { 0 -> null; 1 -> "Stopped 1 open"; else -> "Stopped ${b.attempts} opens" },
        when (b.held) { 0 -> null; 1 -> "1 call or message held"; else -> "${b.held} calls or messages held" },
    ).takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

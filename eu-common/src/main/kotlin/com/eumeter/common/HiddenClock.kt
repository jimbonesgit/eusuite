package com.eumeter.common

import java.util.concurrent.CopyOnWriteArrayList

/**
 * THE ONE RULE FOR SHOWING A TIME OF DAY, in every family app (Jim,
 * 2026-11-22: "when time is hidden i mean hidden across all apps, all all";
 * docs/FAMILY_UI.md §15, docs/ROUTINES.md §11.4).
 *
 * eumeter decides when the clock is hidden (a room's rule, a routine's step:
 * ui-core ClockHide) and tells the family with the word it already sends
 * about where the person is (FamilyContext.hideClockNow, hideClockUntil).
 * Each app's process keeps that word HERE ([set]), and every place that
 * would print a time of day asks here before it does ([time], [phrase],
 * [ago]). So no app has a setting of its own for it, and the rule for what
 * stands in a time's place is written once.
 *
 * WHAT IS HIDDEN: the time of day, wherever it would give the hour away.
 * A clock reading ("14:05"), a time inside a date-time ("3 Mar, 14:05"
 * keeps "3 Mar"), "5 minutes ago" / "in 2 hours" (with any later glimpse of
 * a clock they are the hour).
 * WHAT STAYS: dates ("today", "3 Mar"), durations and counters ("1 h 12 min
 * left", a stopwatch, a video's position, a one-time code's seconds), and a
 * time the person is SETTING in an editor (an alarm's 07:30 in its own
 * field): they chose it, and hiding it would make the field unusable.
 *
 * WHAT STANDS IN ITS PLACE: where a time has a fixed slot of its own (a
 * clock face, a column, a tile's value) [DASH] "–:–", so the layout holds
 * and it is plain that a time is being withheld. Inside a sentence or a
 * line with other words, nothing: the words around it are written to read
 * whole without it ([phrase]).
 *
 * Plain Kotlin: no Android, no Compose. eu-look's `EuClock` is the Compose
 * face of the same state (a screen reading it redraws on a change).
 */
object HiddenClock {
    /** What stands in a time's own slot while the clock is hidden. */
    const val DASH = "–:–"

    @Volatile private var asked = false
    /** When hiding ends by itself, ms; 0 = when eumeter says. */
    @Volatile private var until = 0L
    /** For tests: the clock this reads. */
    @Volatile var now: () -> Long = { System.currentTimeMillis() }

    /** Told after the state changed (and when a set end passes). */
    val listeners = CopyOnWriteArrayList<() -> Unit>()

    /** The family shows no time of day right now. */
    val hidden: Boolean get() = asked && (until <= 0L || now() < until)

    /** The end hiding has by itself (0 = none). */
    val endsAt: Long get() = if (hidden) until else 0L

    private var timer: java.util.Timer? = null

    /** eumeter's word, or this app's own state machine (eumeter itself): hidden or not, and a set end if it has one. */
    @Synchronized
    fun set(hidden: Boolean, until: Long = 0L) {
        val was = this.hidden
        val same = asked == hidden && this.until == (if (hidden) until else 0L)
        asked = hidden
        this.until = if (hidden) until else 0L
        if (!same) {
            timer?.cancel(); timer = null
            val wait = this.until - now()
            // a set end: everything showing "–:–" is told when it passes, with nobody to say so
            if (hidden && this.until > 0L && wait > 0L) timer = java.util.Timer("eu-hidden-clock", true).also { t ->
                t.schedule(object : java.util.TimerTask() { override fun run() { tell() } }, wait + 50L)
            }
        }
        if (was != this.hidden || !same) tell()
    }

    private fun tell() = listeners.forEach { l -> runCatching { l() } }

    /** A time of day in a slot of its own: [text], or [instead] ("–:–") while the clock is hidden. */
    fun time(text: String, instead: String = DASH): String = if (hidden) instead else text

    /** A time of day inside a line of other words: [text], or nothing while the clock is hidden. */
    fun phrase(text: String): String = if (hidden) "" else text

    /**
     * A date with its time: "[date][sep][time]", or the date alone while the
     * clock is hidden ("3 Mar, 14:05" → "3 Mar").
     */
    fun dateTime(date: String, time: String, sep: String = ", "): String =
        if (hidden || time.isBlank()) date else if (date.isBlank()) time else date + sep + time

    /**
     * "5 minutes ago", "in 2 hours": an age or a wait under a day gives the
     * hour away, so it goes with the clock; [coarse] (a day or more: "3 days
     * ago", "yesterday") stays. [instead] is what stands there ("" in a line
     * of words, or e.g. "today").
     */
    fun ago(text: String, coarse: Boolean = false, instead: String = ""): String = if (hidden && !coarse) instead else text

    private val TIME_FIELDS = Regex("""\s*(?:[,·]|'at')?\s*[Hh]{1,2}:mm(?::ss)?(?:\.SSS)?(?:\s*a)?""")

    /**
     * A date-time format pattern with its time fields taken out ("EEE d MMM,
     * HH:mm" → "EEE d MMM"); "" when it was a time and nothing else.
     */
    fun dateOnly(pattern: String): String = pattern.replace(TIME_FIELDS, "").trim().trim(',', '·').trim()

    /** A format pattern: [withTime] ("EEE d MMM, HH:mm"), or its date-only twin [dateOnly] ("EEE d MMM") while the clock is hidden. */
    fun pattern(withTime: String, dateOnly: String): String = if (hidden) dateOnly else withTime

    // ── The word as it travels and is kept (FamilyContext; each app's own prefs or file) ──

    /** From eumeter's context: hidden now, and its end. */
    fun follow(ctx: FamilyContext) = set(ctx.hideClockNow, if (ctx.hideClockNow) ctx.hideClockUntil else 0L)

    /** Kept between runs: "1|<until>" or "0". */
    fun encode(): String = if (asked) "1|$until" else "0"

    fun decode(text: String?) {
        val p = text?.split('|') ?: return
        set(p.getOrNull(0) == "1", p.getOrNull(1)?.toLongOrNull() ?: 0L)
    }
}

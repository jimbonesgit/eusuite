package com.eumeter.ui.time

import androidx.compose.runtime.compositionLocalOf
import org.json.JSONArray
import org.json.JSONObject

// ── TIMERS (rebuilt 2026-11-14) ─────────────────────────────────────────────
//
// A TIMER is its own kind of panel, beside the alarm — a countdown or a
// stopwatch — not a setting of a duration metric. What it records is ONE ROW
// PER RUN in its own metric: when it started, how long it ran, how it ended.
// A run may ALSO be logged into a duration metric: a permanent link kept in
// the timer's config, or a link chosen for one run only (a shared stopwatch
// on the home that records for whichever metric the moment is about).
//
// Everything a run IS lives here, shared by the phone and the desktop. What
// stays with each platform is how a due countdown is noticed and announced:
// the phone rings it through the alarm's own ring path; the desktop posts a
// notification.

const val TIMER_MODE_COUNTDOWN = "countdown"
const val TIMER_MODE_STOPWATCH = "stopwatch"

/** The length a new timer starts with. */
const val TIMER_DEFAULT_SECS = 300L

private fun cfgOf(config: String?): JSONObject =
    runCatching { JSONObject(config ?: "{}") }.getOrElse { JSONObject() }

/** "countdown" (the default) or "stopwatch". */
fun timerMode(config: String?): String =
    if (cfgOf(config).optString("timerMode") == TIMER_MODE_STOPWATCH) TIMER_MODE_STOPWATCH else TIMER_MODE_COUNTDOWN

/** The countdown's length — the LAST ONE SET, which is what a tap starts. */
fun timerSecs(config: String?): Long =
    cfgOf(config).optLong("timerSecs", TIMER_DEFAULT_SECS).takeIf { it > 0 } ?: TIMER_DEFAULT_SECS

/** Lengths kept for one-tap starts, in seconds, in the order they were kept. */
fun timerPresets(config: String?): List<Long> {
    val arr = cfgOf(config).optJSONArray("timerPresets") ?: return emptyList()
    return (0 until arr.length()).map { arr.optLong(it) }.filter { it > 0 }.distinct()
}

/** The PERMANENT link: the key of the duration metric every run of this
 *  timer is also logged into; null = none. */
fun timerLink(config: String?): String? =
    cfgOf(config).optString("timerLink").ifBlank { null }

/** [config] with the timer's mode and length set — every other key kept. */
fun configWithTimer(config: String?, mode: String, secs: Long): String =
    cfgOf(config).apply {
        put("timerMode", if (mode == TIMER_MODE_STOPWATCH) TIMER_MODE_STOPWATCH else TIMER_MODE_COUNTDOWN)
        if (secs > 0) put("timerSecs", secs)
    }.toString()

fun configWithTimerPresets(config: String?, presets: List<Long>): String =
    cfgOf(config).apply {
        val kept = presets.filter { it > 0 }.distinct()
        if (kept.isEmpty()) remove("timerPresets") else put("timerPresets", JSONArray(kept))
    }.toString()

fun configWithTimerLink(config: String?, link: String?): String =
    cfgOf(config).apply {
        // the unit belongs to the link it was chosen for: it stays while the link does, and goes with it
        if (optString("timerLink") != link.orEmpty()) remove("timerLinkUnit")
        if (link.isNullOrBlank()) remove("timerLink") else put("timerLink", link)
    }.toString()

/**
 * The permanent link to a NUMBER metric, with what one of its numbers is
 * ([unit]: "min", "s" or "h", eu-common FamilyCapture.UNITS) — set from
 * eutime's picker, where the person chooses it (docs/EUTIME.md §11). A
 * duration metric takes the length itself and has no unit.
 */
fun configWithTimerLink(config: String?, link: String?, unit: String?): String =
    cfgOf(configWithTimerLink(config, link)).apply {
        remove("timerLinkUnit")
        if (!link.isNullOrBlank() && unit in com.eumeter.common.FamilyCapture.UNITS) put("timerLinkUnit", unit)
    }.toString()

/** What one number is in the linked NUMBER metric; null = none chosen. */
fun timerLinkUnit(config: String?): String? =
    cfgOf(config).optString("timerLinkUnit").takeIf { it in com.eumeter.common.FamilyCapture.UNITS }

/**
 * WHAT A RUN OF [secs] IS IN ITS LINKED METRIC, by that metric's stored type:
 * a DURATION metric takes the seconds; a NUMERIC or INTEGER one a number of
 * [unit]s (two decimals / the nearest whole — FamilyCapture, as a stopwatch's
 * run). With no unit chosen a number metric takes the seconds, as it always
 * did. (whole, number): exactly one is set; both null = not a metric a run
 * can go into.
 */
fun timerLinkValue(type: String, secs: Long, unit: String?): Pair<Long?, Double?> = when (type) {
    "DURATION" -> secs to null
    "INTEGER" -> (if (unit == null) secs else com.eumeter.common.FamilyCapture.asWhole(secs, unit)) to null
    "NUMERIC" -> null to (if (unit == null) secs.toDouble() else com.eumeter.common.FamilyCapture.asNumber(secs, unit))
    else -> null to null
}

/** The name a timer left unnamed gets. */
fun timerAutoName(mode: String): String =
    if (mode == TIMER_MODE_STOPWATCH) "Stopwatch" else "Timer"

/** Is [name] an automatic one ("Timer", "Stopwatch", with a " (2)" style
 *  dedupe suffix allowed)? The panel does not print such a name over a face
 *  that already says what it is. */
fun isAutoTimerName(name: String): Boolean =
    Regex("^(Timer|Stopwatch)( \\(\\d+\\))?$").matches(name.trim())

/** "10:00", "1:05:00" — a length or what is left of one. */
fun formatTimerClock(secs: Long): String {
    val s = secs.coerceAtLeast(0L)
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** "10 min", "1 h 30 min", "45 s" — a length in words, for chips and notes. */
fun formatTimerWords(secs: Long): String {
    val s = secs.coerceAtLeast(0L)
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return buildList {
        if (h > 0) add("$h h")
        if (m > 0) add("$m min")
        if (sec > 0 || (h == 0L && m == 0L)) add("$sec s")
    }.joinToString(" ")
}

/**
 * A typed length, read the way people write one: a bare number is MINUTES
 * ("10", "2.5"); "m:ss" and "h:mm:ss" are a clock; a unit says itself
 * ("90s", "45 sec", "2h", "1h 30m", "20 min"). Null when it is not a length.
 */
fun parseTimerLength(text: String): Long? {
    val t = text.trim().lowercase().replace(',', '.')
    if (t.isEmpty()) return null
    if (':' in t) {
        val parts = t.split(':').map { it.trim().toLongOrNull() ?: return null }
        if (parts.any { it < 0 }) return null
        val secs = when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> return null
        }
        return secs.takeIf { it > 0 }
    }
    // TO THE NEAREST SECOND (2026-12-08, second pass): cut off, "4.1" minutes was 245 s (4:05), not 246 (4:06):
    // 4.1 * 60 is 245.99999999999997 as a double.
    t.toDoubleOrNull()?.let { mins -> return Math.round(mins * 60).takeIf { it > 0 } }
    var total = 0.0
    var matched = false
    var rest = t
    val part = Regex("^\\s*(\\d+(?:\\.\\d+)?)\\s*(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)")
    while (rest.isNotBlank()) {
        val m = part.find(rest) ?: return null
        val n = m.groupValues[1].toDouble()
        total += when (m.groupValues[2].first()) {
            'h' -> n * 3600
            'm' -> n * 60
            else -> n
        }
        matched = true
        rest = rest.substring(m.range.last + 1)
    }
    return if (matched) Math.round(total).takeIf { it > 0 } else null
}

/**
 * One timer in flight.
 *
 * WALL-CLOCK ANCHORED: elapsed time is derived from [startedAt] and the
 * pauses, never counted tick by tick, so a run is right after the app was
 * closed, the process killed or the machine asleep. Whatever repaints a
 * face each second is cosmetic.
 */
data class TimerRun(
    /** The TIMER metric this run belongs to. */
    val metricId: Long,
    /** Non-null = a countdown of this length; null = a stopwatch. */
    val targetMs: Long?,
    val startedAt: Long,
    /** Total ms spent paused, over closed pauses. */
    val pausedAccum: Long = 0L,
    /** Non-null = paused since this moment. */
    val pauseStartedAt: Long? = null,
    /**
     * Where THIS RUN is also logged: null = wherever the timer's permanent
     * link says; "" = nowhere, this once; anything else = that metric's key.
     */
    val link: String? = null,
    /** Non-null = the countdown reached zero at this moment and is waiting
     *  to be turned off (the phone's ring). */
    val finishedAt: Long? = null,
) {
    val isCountdown: Boolean get() = targetMs != null
    val isFinished: Boolean get() = finishedAt != null
    val isRunning: Boolean get() = pauseStartedAt == null && finishedAt == null

    /** Time actually run, pauses excluded; a finished countdown ran its length. */
    fun elapsedMs(now: Long): Long = when {
        finishedAt != null && targetMs != null -> targetMs
        else -> ((pauseStartedAt ?: now) - startedAt - pausedAccum).coerceAtLeast(0L)
    }

    /** What is left of a countdown; null for a stopwatch. */
    fun remainingMs(now: Long): Long? = targetMs?.let { (it - elapsedMs(now)).coerceAtLeast(0L) }

    /** The wall-clock moment a RUNNING countdown reaches zero. A paused one
     *  has none: it is not going to arrive until it is resumed. */
    val dueAt: Long? get() = if (targetMs != null && isRunning) startedAt + pausedAccum + targetMs else null

    fun isDue(now: Long): Boolean = dueAt?.let { it <= now } == true

    fun paused(now: Long): TimerRun = if (!isRunning) this else copy(pauseStartedAt = now)

    fun resumed(now: Long): TimerRun {
        val at = pauseStartedAt ?: return this
        return copy(pausedAccum = pausedAccum + (now - at), pauseStartedAt = null)
    }

    /** More (or less) time on a countdown still to finish. */
    fun extended(byMs: Long): TimerRun =
        if (targetMs == null || finishedAt != null) this
        else copy(targetMs = (targetMs + byMs).coerceAtLeast(1_000L))

    companion object {
        fun start(metricId: Long, targetMs: Long?, now: Long, link: String? = null): TimerRun =
            TimerRun(metricId = metricId, targetMs = targetMs, startedAt = now, link = link)
    }
}

/** The runs as each platform stores them — the same fields on both. */
fun encodeTimerRuns(runs: Collection<TimerRun>): String {
    val arr = JSONArray()
    runs.forEach { r ->
        arr.put(JSONObject().apply {
            put("metricId", r.metricId)
            r.targetMs?.let { put("targetMs", it) }
            put("startedAt", r.startedAt)
            put("pausedAccum", r.pausedAccum)
            r.pauseStartedAt?.let { put("pauseStartedAt", it) }
            r.link?.let { put("link", it) }
            r.finishedAt?.let { put("finishedAt", it) }
        })
    }
    return arr.toString()
}

/** Junk yields no runs: a corrupt store must not stop the app opening. */
fun decodeTimerRuns(json: String?): Map<Long, TimerRun> {
    if (json.isNullOrBlank()) return emptyMap()
    return runCatching {
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            if (!o.has("metricId") || !o.has("startedAt")) return@mapNotNull null
            TimerRun(
                metricId = o.getLong("metricId"),
                targetMs = if (o.has("targetMs")) o.getLong("targetMs") else null,
                startedAt = o.getLong("startedAt"),
                pausedAccum = o.optLong("pausedAccum", 0L),
                pauseStartedAt = if (o.has("pauseStartedAt")) o.getLong("pauseStartedAt") else null,
                link = if (o.has("link")) o.optString("link") else null,
                finishedAt = if (o.has("finishedAt")) o.getLong("finishedAt") else null,
            )
        }.associateBy { it.metricId }
    }.getOrElse { emptyMap() }
}

/** How a run ended — the row's text value. */
const val TIMER_END_FINISHED = "finished"
const val TIMER_END_STOPPED = "stopped"
const val TIMER_END_STOPWATCH = "stopwatch"

/**
 * THE ROW A RUN LEAVES in its timer's own metric: anchored at the START,
 * its value the seconds actually run, its text how it ended, and a note a
 * person can read.
 */
data class TimerRunRecord(
    val startedAt: Long,
    val endedAt: Long,
    val ranSecs: Long,
    val ending: String,
    val note: String,
)

/**
 * What [run] records when it ends at [endedAt].
 *
 * @param offAt when a finished countdown's ring was turned off (the phone);
 *   null where nothing rang, or the ring went unanswered.
 */
fun timerRunRecord(run: TimerRun, endedAt: Long, offAt: Long? = null, linkName: String? = null): TimerRunRecord {
    val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
    val ran = run.elapsedMs(endedAt) / 1000L
    val target = run.targetMs?.let { it / 1000L }
    val ending = when {
        target == null -> TIMER_END_STOPWATCH
        run.finishedAt != null || ran >= target -> TIMER_END_FINISHED
        else -> TIMER_END_STOPPED
    }
    val paused = (run.pausedAccum + (run.pauseStartedAt?.let { endedAt - it } ?: 0L)) / 1000L
    val note = buildList {
        add(
            when (ending) {
                TIMER_END_STOPWATCH -> "⏱ stopwatch ${formatTimerClock(ran)}"
                TIMER_END_FINISHED -> "⏱ ${formatTimerClock(target ?: ran)} finished ${fmt.format(java.util.Date(run.finishedAt ?: endedAt))}"
                else -> "⏱ ${formatTimerClock(target ?: 0L)} stopped at ${formatTimerClock(ran)}"
            },
        )
        if (paused > 0) add("paused ${formatTimerClock(paused)}")
        if (offAt != null && run.finishedAt != null) {
            add("off after ${formatTimerClock(((offAt - run.finishedAt) / 1000L).coerceAtLeast(0L))}")
        }
        if (linkName != null) add("→ $linkName")
    }.joinToString(" · ")
    return TimerRunRecord(run.startedAt, endedAt, ran, ending, note)
}

/** A duration metric a run can be logged into. */
data class TimerLinkTarget(val key: String, val name: String)

/**
 * WHAT A TIMER PANEL NEEDS FROM ITS PLATFORM, handed down as a composition
 * local so the panel files stay one set compiled twice: the runs, and the
 * handful of things a face or its dialog can ask for.
 */
class TimerHost(
    val runs: Map<Long, TimerRun>,
    /** Duration metrics a run can be logged into, in home order. */
    val linkTargets: List<TimerLinkTarget>,
    /** Start a run: [targetMs] null = stopwatch. [link] as [TimerRun.link]. */
    val start: (metricId: Long, targetMs: Long?, link: String?) -> Unit,
    val pause: (metricId: Long) -> Unit,
    val resume: (metricId: Long) -> Unit,
    /** End the run and record it. For a finished countdown this is OFF. */
    val stop: (metricId: Long) -> Unit,
    /** End the run and record nothing. */
    val discard: (metricId: Long) -> Unit,
    val extend: (metricId: Long, byMs: Long) -> Unit,
    /** Change where the run in flight is logged. */
    val setRunLink: (metricId: Long, link: String?) -> Unit,
    /** Write the timer's config (mode, length, presets, permanent link). */
    val saveConfig: (metricId: Long, config: String) -> Unit,
)

val LocalTimerHost = compositionLocalOf<TimerHost?> { null }

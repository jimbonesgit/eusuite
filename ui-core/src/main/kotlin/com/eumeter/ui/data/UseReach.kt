package com.eumeter.ui.data

import com.eumeter.ui.model.ConfigCache
import com.eumeter.ui.model.TileChannels
import com.eumeter.ui.model.tileGoalPeriodStart
import com.eumeter.ui.model.tilePeriodStart
import com.eumeter.ui.time.periodAnchorMs
import org.json.JSONArray
import org.json.JSONObject

/**
 * HOW FAR BACK A HOME TILE READS A USE METRIC (phone use, browser use, the
 * family's use streams). Those rows are kept out of the record's entries (a
 * few hundred a day), so a tile is handed only a recent window of them. The
 * window was a fixed 8 days on both platforms (14 for the family streams on
 * the phone, and the desktop's browser tiles had a rule of their own): a tile
 * that resets monthly, counts a rolling 720 hours or never resets showed the
 * last 8 days as if they were its whole period (2026-12-08).
 *
 * The window is now the tile's own: back to where its period began, or its
 * goal's window, or any window a built goal or a tile look names, whichever
 * is earliest. Both platforms ask this one rule, so they read the same rows.
 *
 * Null = everything (a metric that never resets counts everything there is).
 * Otherwise an instant no later than [now] − [USE_READ_FLOOR_MS], and two days
 * before the earliest start, because a fixed period is judged by each row's
 * own recorded clock, which can stand a day away from this device's.
 * The answer only bounds what is LOADED; the engine still decides, row by
 * row, what is inside the period.
 */
fun useReadSince(config: String?, now: Long): Long? {
    val cfg = ConfigCache.parse(config)
    var from = minOf(tilePeriodStart(cfg, now).cutoff, tileGoalPeriodStart(cfg, now).cutoff)
    if (from <= 0L) return null
    // Windows named inside a built goal ("rolling:720h", "fixed:1 04:00") or a tile look (fresh within N hours).
    fun walk(v: Any?) {
        when (v) {
            is JSONObject -> {
                if (v.optString("is") == "fresh") v.optDouble("hours", Double.NaN).takeIf { it > 0 }
                    ?.let { from = minOf(from, now - (it * 3_600_000.0).toLong()) }
                v.keys().forEach { walk(v.opt(it)) }
            }
            is JSONArray -> for (i in 0 until v.length()) walk(v.opt(i))
            is String -> when {
                v.startsWith("rolling:") -> v.removePrefix("rolling:").removeSuffix("h").toDoubleOrNull()?.takeIf { it > 0 }
                    ?.let { from = minOf(from, now - (it * 3_600_000.0).toLong()) }
                v.startsWith("fixed:") -> from = minOf(from, periodAnchorMs(v.removePrefix("fixed:"), now))
            }
        }
    }
    walk(cfg.opt("goalExpr"))
    walk(cfg.opt(TileChannels.KEY))
    return minOf(now - USE_READ_FLOOR_MS, from - USE_READ_SLACK_MS)
}

/** No tile is handed less than this: the window every tile had before it had its own. */
const val USE_READ_FLOOR_MS = 8 * 86_400_000L

private const val USE_READ_SLACK_MS = 2 * 86_400_000L

/**
 * A STRETCH OF USE, CUT WHERE THE METRIC'S PERIOD TURNS. A stretch (the
 * screen on, an app in front) becomes one entry stamped at its end, so one
 * that ran across the reset was counted whole in the new period: 23:50 to
 * 00:20 was thirty minutes of today, and the sealed day file, which keeps a
 * stretch under the day it began, said yesterday (2026-12-08). Cut at the
 * turn, each part is in the period it was lived in, and the parts add up to
 * the stretch.
 *
 * The turn is the metric's own fixed reset ([config]); for a metric with a
 * rolling window or no reset, the record's day change, where its days are
 * cut. It is found on the clock the stretch was recorded under
 * ([tzOffsetMin]), as every period test is. Returns the parts as (start,
 * end), oldest first: the stretch itself when it crosses no turn.
 */
fun useStretchParts(start: Long, end: Long, tzOffsetMin: Int?, config: String?): List<Pair<Long, Long>> {
    if (end <= start) return listOf(start to end)
    val cfg = ConfigCache.parse(config)
    val mode = cfg.optString("resetMode", "").ifEmpty { cfg.optString("periodMode", "fixed") }
    val anchor = if (mode == "fixed") cfg.optString("periodResetAnchor", "04:00") else com.eumeter.ui.time.DayStart.anchor
    val shift = com.eumeter.ui.time.wallClockMs(start, tzOffsetMin) - start
    val out = ArrayList<Pair<Long, Long>>(1)
    var from = start
    // no stretch of use runs for months: the count is a guard, not a rule
    while (out.size < 64) {
        val turn = com.eumeter.ui.time.nextAnchorMs(anchor, from + shift)?.minus(shift) ?: break
        if (turn >= end || turn <= from) break
        out += from to turn
        from = turn
    }
    out += from to end
    return out
}

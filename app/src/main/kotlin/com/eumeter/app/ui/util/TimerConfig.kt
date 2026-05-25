package com.eumeter.app.ui.util

import androidx.compose.ui.geometry.Offset
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.sin

/**
 * A single configured timer option for a metric panel.
 *
 * @param label    Human-readable label, e.g. "Stopwatch", "5m", "1h 30m"
 * @param targetMs Countdown target duration in ms, or null for a free-running stopwatch
 */
data class TimerOption(val label: String, val targetMs: Long?)

/**
 * Parses the timer option list from a metric's config JSON string.
 *
 * Supports two formats:
 * - **New**: `{ "timers": [{"type":"stopwatch"}, {"type":"countdown","minutes":5}] }`
 * - **Legacy**: `{ "enableStopwatch": true }` / `{ "enableCountdown": true, "countdownMinutes": 5 }`
 *
 * Returns an empty list when no timer is configured.
 */
fun parseTimerOptions(config: String?): List<TimerOption> {
    val cfg = try { JSONObject(config ?: "{}") } catch (_: Exception) { JSONObject() }

    val arr = cfg.optJSONArray("timers")
    if (arr != null && arr.length() > 0) {
        return (0 until arr.length()).mapNotNull { i ->
            val t = arr.optJSONObject(i) ?: return@mapNotNull null
            val type    = t.optString("type", "stopwatch")
            val minutes = t.optInt("minutes", 5)
            val label   = timerLabel(type, minutes)
            val targetMs = if (type == "countdown") minutes * 60_000L else null
            TimerOption(label, targetMs)
        }
    }

    // Legacy single-timer fallback
    val options = mutableListOf<TimerOption>()
    if (cfg.optBoolean("enableStopwatch", false)) {
        options.add(TimerOption("Stopwatch", null))
    }
    if (cfg.optBoolean("enableCountdown", false)) {
        val mins = cfg.optInt("countdownMinutes", 5)
        options.add(TimerOption(timerLabel("countdown", mins), mins * 60_000L))
    }
    return options
}

/**
 * Serialises a list of [TimerEditItem]s to a JSON array string suitable for
 * storing under the `"timers"` key in a metric's config object.
 */
fun timerOptionsToJson(items: List<TimerEditItem>): JSONArray {
    val arr = JSONArray()
    items.forEach { item ->
        val obj = JSONObject()
        obj.put("type", item.type)
        if (item.type == "countdown") obj.put("minutes", item.minutes)
        arr.put(obj)
    }
    return arr
}

/** Human-readable label for a timer type + optional duration in minutes. */
fun timerLabel(type: String, minutes: Int): String = when {
    type != "countdown"                         -> "Stopwatch"
    minutes >= 60 && minutes % 60 == 0         -> "${minutes / 60}h"
    minutes >= 60                              -> "${minutes / 60}h ${minutes % 60}m"
    else                                       -> "${minutes}m"
}

/**
 * Mutable representation of a single timer entry as shown in the edit sheet,
 * used only for UI state (not persisted directly).
 */
data class TimerEditItem(val type: String, val minutes: Int)

/**
 * Converts legacy per-metric config keys (`enableStopwatch`, `enableCountdown`,
 * `countdownMinutes`) to the canonical [TimerEditItem] list, migrating on first
 * open if the new `"timers"` array is absent.
 */
fun parseTimerEditItems(config: String?): List<TimerEditItem> {
    val cfg = try { JSONObject(config ?: "{}") } catch (_: Exception) { JSONObject() }
    val arr = cfg.optJSONArray("timers")
    if (arr != null && arr.length() > 0) {
        return (0 until arr.length()).mapNotNull { i ->
            val t = arr.optJSONObject(i) ?: return@mapNotNull null
            TimerEditItem(t.optString("type", "stopwatch"), t.optInt("minutes", 5))
        }
    }
    val items = mutableListOf<TimerEditItem>()
    if (cfg.optBoolean("enableStopwatch", false)) items.add(TimerEditItem("stopwatch", 0))
    if (cfg.optBoolean("enableCountdown", false)) items.add(TimerEditItem("countdown", cfg.optInt("countdownMinutes", 5)))
    return items
}

/**
 * Computes the screen positions of N timer-menu option buttons radiating from
 * [center], spaced [gapPx] away, fanning from directly UP to directly RIGHT.
 */
fun computeTimerOptionPositions(center: Offset, count: Int, gapPx: Float): List<Offset> {
    if (count == 0) return emptyList()
    if (count == 1) return listOf(Offset(center.x, center.y - gapPx))
    val startAngle = -Math.PI / 2  // UP
    val endAngle   = 0.0           // RIGHT
    return (0 until count).map { i ->
        val t     = i.toDouble() / (count - 1)
        val angle = startAngle + t * (endAngle - startAngle)
        Offset(
            (center.x + gapPx * cos(angle)).toFloat(),
            (center.y + gapPx * sin(angle)).toFloat(),
        )
    }
}

/**
 * Returns the index of the timer option closest to [dragPos], or null if [dragPos]
 * is within the cancel zone ([cancelPx] radius around [center]).
 */
fun hitTestTimerMenu(
    dragPos  : Offset,
    center   : Offset,
    count    : Int,
    gapPx    : Float,
    cancelPx : Float,
): Int? {
    if (count == 0 || center == Offset.Zero) return null
    val ddx = dragPos.x - center.x
    val ddy = dragPos.y - center.y
    if (ddx * ddx + ddy * ddy < cancelPx * cancelPx) return null
    val positions = computeTimerOptionPositions(center, count, gapPx)
    return positions.indices.minByOrNull { i ->
        val dx = dragPos.x - positions[i].x
        val dy = dragPos.y - positions[i].y
        dx * dx + dy * dy
    }
}

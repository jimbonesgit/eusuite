package com.eumeter.app.ui.util

import org.json.JSONArray
import org.json.JSONObject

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

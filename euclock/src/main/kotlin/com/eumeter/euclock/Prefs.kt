package com.eumeter.euclock

import android.content.Context

enum class ThemeMode { DARK, LIGHT, SYSTEM }

/** euclock's few settings (Settings page; the quick ones also behind the gear). */
class Prefs(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("euclock", Context.MODE_PRIVATE)

    /** The family is warm and dark; euclock too unless asked otherwise. */
    var theme: ThemeMode
        get() = runCatching { ThemeMode.valueOf(p.getString("theme", null) ?: "DARK") }.getOrDefault(ThemeMode.DARK)
        set(v) = p.edit().putString("theme", v.name).apply()

    /** Show each running stopwatch in the notifications (Lap, Stop). */
    var notifications: Boolean
        get() = p.getBoolean("notifications", true)
        set(v) = p.edit().putBoolean("notifications", v).apply()

    /** The notification ask has been shown once (euclock never asks twice on its own). */
    var askedNotifications: Boolean
        get() = p.getBoolean("askedNotifications", false)
        set(v) = p.edit().putBoolean("askedNotifications", v).apply()

    /** "Let eumeter record these": offer the clock-use rows to eumeter (off until turned on, as every app's `use` is). */
    var shareWithEumeter: Boolean
        get() = p.getBoolean("shareWithEumeter", false)
        set(v) = p.edit().putBoolean("shareWithEumeter", v).apply()

    /**
     * Keep every run here too (Settings; off): without it each stopwatch keeps
     * its last run, and a stopwatch tied to eumeter records its runs there
     * (docs/EUCLOCK.md §8). Runs kept before the redesign stay either way.
     */
    var keepRuns: Boolean
        get() = p.getBoolean("keepRuns", false)
        set(v) = p.edit().putBoolean("keepRuns", v).apply()

    /** The other time zones on the Clock tab (IANA ids), in the order added. */
    var zones: List<String>
        get() = p.getString("zones", "").orEmpty().split(",").filter { it.isNotBlank() }
        set(v) = p.edit().putString("zones", v.joinToString(",")).apply()

    /** Timer lengths kept for one-tap starts, in seconds. */
    var presets: List<Long>
        get() = p.getString("presets", null)?.split(",")?.mapNotNull { it.toLongOrNull() }?.filter { it > 0 } ?: DEFAULT_PRESETS
        set(v) = p.edit().putString("presets", v.distinct().joinToString(",")).apply()

    /** The lengths last started once (s), newest first: the Timers page's one-tap row (shared/TimerRecent). */
    var recentTimers: List<Long>
        get() = p.getString("recentTimers", "").orEmpty().split(",").mapNotNull { it.toLongOrNull() }.filter { it > 0 }
        set(v) = p.edit().putString("recentTimers", v.joinToString(",")).apply()

    /**
     * The ring sound of euclock's OWN countdowns (eumeter absent), in eumeter's
     * vocabulary: "" = random each ring (the default, as in eumeter),
     * "system" = the phone's default alarm, else a sound URI. With eumeter,
     * each timer keeps its own sound in eumeter's record instead.
     */
    var timerSound: String
        get() = p.getString("timerSound", "").orEmpty()
        set(v) = p.edit().putString("timerSound", v).apply()

    /** The tab euclock opens on. */
    var tab: String
        get() = p.getString("tab", "clock") ?: "clock"
        set(v) = p.edit().putString("tab", v).apply()

    /** The list memory for the family's sort / view controls (EuListControls), device-local. */
    val listMemory: com.eumeter.look.EuListMemory = com.eumeter.look.EuListMemory.of(
        read = { p.getString(it, null) }, write = { k, v -> p.edit().putString(k, v).apply() })

    companion object {
        val DEFAULT_PRESETS = listOf(60L, 3 * 60L, 5 * 60L, 10 * 60L, 15 * 60L, 25 * 60L, 45 * 60L, 60 * 60L)
    }
}

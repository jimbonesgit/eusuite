package com.eumeter.euclock

import android.content.Context
import com.eumeter.euclock.core.TimerPresets

enum class ThemeMode { DARK, LIGHT, SYSTEM }

/** eutime's few settings (Settings page; the quick ones also behind the gear). */
class Prefs(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("euclock", Context.MODE_PRIVATE)

    /** The family is warm and dark; eutime too unless asked otherwise. */
    var theme: ThemeMode
        get() = runCatching { ThemeMode.valueOf(p.getString("theme", null) ?: "DARK") }.getOrDefault(ThemeMode.DARK)
        set(v) = p.edit().putString("theme", v.name).apply()

    /** Show each running stopwatch in the notifications (Lap, Stop). */
    var notifications: Boolean
        get() = p.getBoolean("notifications", true)
        set(v) = p.edit().putBoolean("notifications", v).apply()

    /** The notification ask has been shown once (eutime never asks twice on its own). */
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
     * (docs/EUTIME.md §8). Runs kept before the redesign stay either way.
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
        get() {
            val kept = p.getString("presets", null)?.split(",")?.mapNotNull { it.toLongOrNull() }?.filter { it > 0 } ?: return DEFAULT_PRESETS
            // a list changed by hand before 30 min and 2 h were offered gets them once; taken out after that, they stay out
            // (and 20 min the same way, 2026-12-22)
            val had = p.getBoolean(TimerPresets.TOPPED_UP, false); val had20 = p.getBoolean(TimerPresets.TOPPED_UP_20, false)
            if (had && had20) return kept
            val full = (if (had) kept else TimerPresets.topUp(kept)).let { if (had20) it else TimerPresets.topUp(it, TimerPresets.ADDED_20) }
            return full.also { p.edit().putString("presets", it.joinToString(",")).putBoolean(TimerPresets.TOPPED_UP, true).putBoolean(TimerPresets.TOPPED_UP_20, true).apply() }
        }
        set(v) = p.edit().putString("presets", v.distinct().joinToString(",")).apply()

    /** The lengths last started once (s), newest first: the Timers page's one-tap row (shared/TimerRecent). */
    var recentTimers: List<Long>
        get() = p.getString("recentTimers", "").orEmpty().split(",").mapNotNull { it.toLongOrNull() }.filter { it > 0 }
        set(v) = p.edit().putString("recentTimers", v.joinToString(",")).apply()

    /**
     * The ring sound of eutime's OWN countdowns (eumeter absent), in eumeter's
     * vocabulary: "" = random each ring (the default, as in eumeter),
     * "system" = the phone's default alarm, else a sound URI. With eumeter,
     * each timer keeps its own sound in eumeter's record instead.
     */
    var timerSound: String
        get() = p.getString("timerSound", "").orEmpty()
        set(v) = p.edit().putString("timerSound", v).apply()

    /** eutime's OWN ring vibrates as well as sounds (Settings › What rings; on unless switched off — core/RingVibration). */
    var ringVibrate: Boolean
        get() = com.eumeter.euclock.core.RingVibration.on(if (p.contains(com.eumeter.euclock.core.RingVibration.KEY)) p.getBoolean(com.eumeter.euclock.core.RingVibration.KEY, true) else null)
        set(v) = p.edit().putBoolean(com.eumeter.euclock.core.RingVibration.KEY, v).apply()

    /** The metronome's interval last used (µs between ticks) and its volume (0..1): this phone's, nothing more is kept of it. */
    var metronomeMicros: Long
        get() = p.getLong("metronomeMicros", com.eumeter.euclock.core.Beat.DEFAULT_MICROS).takeIf { com.eumeter.euclock.core.Beat.inRange(it) } ?: com.eumeter.euclock.core.Beat.DEFAULT_MICROS
        set(v) = p.edit().putLong("metronomeMicros", v).apply()
    var metronomeVolume: Float
        get() = p.getFloat("metronomeVolume", 0.7f).coerceIn(0f, 1f)
        set(v) = p.edit().putFloat("metronomeVolume", v).apply()
    /** What a tick sounds like (core TickSound's key); the woodblock until another is chosen. */
    var metronomeSound: String
        get() = p.getString("metronomeSound", "").orEmpty()
        set(v) = p.edit().putString("metronomeSound", v).apply()
    /** "Lower other sound while it ticks": off unless switched on. */
    var metronomeQuieten: Boolean
        get() = p.getBoolean("metronomeQuieten", false)
        set(v) = p.edit().putBoolean("metronomeQuieten", v).apply()

    /** The tab eutime opens on. */
    var tab: String
        get() = p.getString("tab", "clock") ?: "clock"
        set(v) = p.edit().putString("tab", v).apply()

    /** The list memory for the family's sort / view controls (EuListControls), device-local. */
    val listMemory: com.eumeter.look.EuListMemory = com.eumeter.look.EuListMemory.of(
        read = { p.getString(it, null) }, write = { k, v -> p.edit().putString(k, v).apply() })

    companion object {
        val DEFAULT_PRESETS = TimerPresets.DEFAULT
    }
}

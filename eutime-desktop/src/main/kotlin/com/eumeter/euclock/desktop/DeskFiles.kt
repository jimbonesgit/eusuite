package com.eumeter.euclock.desktop

import com.eumeter.common.SafeFile
import com.eumeter.desk.XdgPaths
import com.eumeter.euclock.core.Mark
import com.eumeter.euclock.core.TimerPresets
import java.io.File
import java.util.Properties

/**
 * WHERE EUTIME KEEPS ITS THINGS ON THIS COMPUTER: the stopwatch book and
 * the own alarms in `~/.local/share/eutime/` (the phone's `files/clock/`,
 * same file formats, core/BookFiles and OwnBook), the few settings in
 * `~/.config/eutime/euclock.properties`. Nothing here is eumeter's record.
 */
object DeskFiles {
    val dir: File get() = File(XdgPaths.data, "eutime").apply { mkdirs() }
    private val prefsFile: File get() = File(XdgPaths.config, "eutime/euclock.properties")

    fun read(name: String): String? = runCatching { File(dir, name).takeIf { it.exists() }?.readText() }.getOrNull()
    fun write(name: String, text: String) = SafeFile.writeText(File(dir, name), text, ownerOnly = true)

    /**
     * THIS MOMENT BY BOTH CLOCKS (core/Mark.kt says why both). The desktop's
     * "since start" clock is the kernel's boot time from /proc/uptime, which
     * keeps counting through a laptop's suspend (CLOCK_BOOTTIME), and the
     * boot is told apart by /proc/sys/kernel/random/boot_id.
     */
    fun now(): Mark = Mark(System.currentTimeMillis(), uptimeMs(), bootNumber)

    private fun uptimeMs(): Long = runCatching {
        (File("/proc/uptime").readText().trim().substringBefore(' ').toDouble() * 1000).toLong()
    }.getOrElse { System.nanoTime() / 1_000_000L }

    private val bootNumber: Int by lazy {
        runCatching { File("/proc/sys/kernel/random/boot_id").readText().trim().hashCode() and 0x7fffffff }.getOrDefault(-1)
    }
}

enum class ThemeMode { DARK, LIGHT, SYSTEM }

/** eutime's settings on the desktop (the phone's Prefs, in a properties file). */
class DeskPrefs {
    private val file = File(XdgPaths.config, "eutime/euclock.properties")
    private val p: Properties = SafeFile.readProperties(file)
    private fun save() = runCatching { SafeFile.writeProperties(file, p, "eutime desktop") }

    private fun get(k: String): String? = synchronized(p) { p.getProperty(k) }
    private fun set(k: String, v: String) { synchronized(p) { p.setProperty(k, v) }; save() }

    var theme: ThemeMode
        get() = runCatching { ThemeMode.valueOf(get("theme") ?: "DARK") }.getOrDefault(ThemeMode.DARK)
        set(v) = set("theme", v.name)

    var zones: List<String>
        get() = get("zones").orEmpty().split(",").filter { it.isNotBlank() }
        set(v) = set("zones", v.joinToString(","))

    var presets: List<Long>
        get() {
            val kept = get("presets")?.split(",")?.mapNotNull { it.toLongOrNull() }?.filter { it > 0 } ?: return DEFAULT_PRESETS
            // a list changed by hand before 30 min and 2 h were offered gets them once; taken out after that, they stay out
            // (and 20 min the same way, 2026-12-22)
            val had = get(TimerPresets.TOPPED_UP) == "true"; val had20 = get(TimerPresets.TOPPED_UP_20) == "true"
            if (had && had20) return kept
            val full = (if (had) kept else TimerPresets.topUp(kept)).let { if (had20) it else TimerPresets.topUp(it, TimerPresets.ADDED_20) }
            return full.also { synchronized(p) { p.setProperty("presets", it.joinToString(",")) }; set(TimerPresets.TOPPED_UP, "true"); set(TimerPresets.TOPPED_UP_20, "true") }
        }
        set(v) = set("presets", v.distinct().joinToString(","))

    /** The lengths last started once (s), newest first: the Timers page's one-tap row. */
    var recentTimers: List<Long>
        get() = get("recentTimers").orEmpty().split(",").mapNotNull { it.toLongOrNull() }.filter { it > 0 }
        set(v) = set("recentTimers", v.joinToString(","))

    var tab: String
        get() = get("tab") ?: "clock"
        set(v) = set("tab", v)

    /** The metronome's interval last used (µs between ticks) and its volume (0..1): this computer's, nothing more is kept of it. */
    var metronomeMicros: Long
        get() = get("metronomeMicros")?.toLongOrNull()?.takeIf { com.eumeter.euclock.core.Beat.inRange(it) } ?: com.eumeter.euclock.core.Beat.DEFAULT_MICROS
        set(v) = set("metronomeMicros", v.toString())
    var metronomeVolume: Float
        get() = (get("metronomeVolume")?.toFloatOrNull() ?: 0.7f).coerceIn(0f, 1f)
        set(v) = set("metronomeVolume", v.toString())
    /** What a tick sounds like (core TickSound's key); the woodblock until another is chosen. */
    var metronomeSound: String
        get() = get("metronomeSound").orEmpty()
        set(v) = set("metronomeSound", v)

    /** Desktop notifications from eutime's own alarms and timers (eumeter absent). */
    var notifications: Boolean
        get() = get("notifications") != "false"
        set(v) = set("notifications", v.toString())

    /**
     * "Let eumeter record these" (Data page): offer the clock-use rows to
     * eumeter desktop over eutime's family socket (`use`, DeskUse.kt), the
     * phone's switch. Off until turned on, as every app's `use` is.
     */
    var shareWithEumeter: Boolean
        get() = get("shareWithEumeter") == "true"
        set(v) = set("shareWithEumeter", v.toString())

    /** Settings › Keep every run here (off: each stopwatch keeps its last run; tied runs live in eumeter) — the phone's. */
    var keepRuns: Boolean
        get() = get("keepRuns") == "true"
        set(v) = set("keepRuns", v.toString())

    val listMemory: com.eumeter.look.EuListMemory = com.eumeter.look.EuListMemory.of(read = { get("list.$it") }, write = { k, v -> set("list.$k", v) })

    companion object {
        val DEFAULT_PRESETS = TimerPresets.DEFAULT
    }
}

/**
 * The system's own notification — native chrome, native do-not-disturb
 * (feedback: native chrome stays native). Straight to the session bus with
 * gdbus, named eutime (libnotify from a confined shell said "Unknown app",
 * 2026-11-03); notify-send if gdbus isn't there. Quietly nothing otherwise.
 */
object DeskNotify {
    /** Through the family's one sender (eu-desk FamilyNotify): it carries the glowing orb, as every family app's does. */
    fun post(title: String, body: String) = com.eumeter.desk.FamilyNotify.post("eutime", title, body, urgent = true)
}

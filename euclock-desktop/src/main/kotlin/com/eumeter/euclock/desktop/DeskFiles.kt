package com.eumeter.euclock.desktop

import com.eumeter.common.SafeFile
import com.eumeter.desk.XdgPaths
import com.eumeter.euclock.core.Mark
import java.io.File
import java.util.Properties

/**
 * WHERE EUCLOCK KEEPS ITS THINGS ON THIS COMPUTER: the stopwatch book and
 * the own alarms in `~/.local/share/euclock/` (the phone's `files/clock/`,
 * same file formats, core/BookFiles and OwnBook), the few settings in
 * `~/.config/euclock/euclock.properties`. Nothing here is eumeter's record.
 */
object DeskFiles {
    val dir: File get() = File(XdgPaths.data, "euclock").apply { mkdirs() }
    private val prefsFile: File get() = File(XdgPaths.config, "euclock/euclock.properties")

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

/** euclock's settings on the desktop (the phone's Prefs, in a properties file). */
class DeskPrefs {
    private val file = File(XdgPaths.config, "euclock/euclock.properties")
    private val p: Properties = SafeFile.readProperties(file)
    private fun save() = runCatching { SafeFile.writeProperties(file, p, "euclock desktop") }

    private fun get(k: String): String? = synchronized(p) { p.getProperty(k) }
    private fun set(k: String, v: String) { synchronized(p) { p.setProperty(k, v) }; save() }

    var theme: ThemeMode
        get() = runCatching { ThemeMode.valueOf(get("theme") ?: "DARK") }.getOrDefault(ThemeMode.DARK)
        set(v) = set("theme", v.name)

    var zones: List<String>
        get() = get("zones").orEmpty().split(",").filter { it.isNotBlank() }
        set(v) = set("zones", v.joinToString(","))

    var presets: List<Long>
        get() = get("presets")?.split(",")?.mapNotNull { it.toLongOrNull() }?.filter { it > 0 } ?: DEFAULT_PRESETS
        set(v) = set("presets", v.distinct().joinToString(","))

    /** The lengths last started once (s), newest first: the Timers page's one-tap row. */
    var recentTimers: List<Long>
        get() = get("recentTimers").orEmpty().split(",").mapNotNull { it.toLongOrNull() }.filter { it > 0 }
        set(v) = set("recentTimers", v.joinToString(","))

    var tab: String
        get() = get("tab") ?: "clock"
        set(v) = set("tab", v)

    /** Desktop notifications from euclock's own alarms and timers (eumeter absent). */
    var notifications: Boolean
        get() = get("notifications") != "false"
        set(v) = set("notifications", v.toString())

    /**
     * "Let eumeter record these" (Data page): offer the clock-use rows to
     * eumeter desktop over euclock's family socket (`use`, DeskUse.kt), the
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
        val DEFAULT_PRESETS = listOf(60L, 3 * 60L, 5 * 60L, 10 * 60L, 15 * 60L, 25 * 60L, 45 * 60L, 60 * 60L)
    }
}

/**
 * The system's own notification — native chrome, native do-not-disturb
 * (feedback: native chrome stays native). Straight to the session bus with
 * gdbus, named euclock (libnotify from a confined shell said "Unknown app",
 * 2026-11-03); notify-send if gdbus isn't there. Quietly nothing otherwise.
 */
object DeskNotify {
    fun post(title: String, body: String, icon: String = "alarm-clock") {
        val gdbus = listOf("gdbus", "call", "--session", "--dest", "org.freedesktop.Notifications",
            "--object-path", "/org/freedesktop/Notifications", "--method", "org.freedesktop.Notifications.Notify",
            "euclock", "0", icon, title, body, "[]", "{'urgency': <byte 2>}", "-1")
        val ok = runCatching { ProcessBuilder(gdbus).redirectErrorStream(true).start().waitFor() == 0 }.getOrDefault(false)
        if (!ok) runCatching { ProcessBuilder("notify-send", "-a", "euclock", "-i", icon, title, body).start() }
    }
}

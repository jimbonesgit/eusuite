package com.eumeter.desktop.ui

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * THE FLASHLIGHT IS AS BRIGHT AS THE SCREEN CAN BE (Jim, 2026-10-26:
 * "manual brightness adjustment still changes, flashlight should
 * temporarily be max"). While the white window is up, the backlight is
 * pushed to its maximum by whatever this computer offers, and put back
 * to exactly where it was when the window goes.
 *
 * Tried in order, first one that answers wins: GNOME's power daemon
 * (D-Bus, no root), KDE's, brightnessctl, xbacklight, the sysfs backlight
 * (writable on some distros), ddcutil for an external monitor; on a Mac
 * the `brightness` tool, on Windows the WMI call. Nothing found — nothing
 * changes, and nothing complains.
 *
 * Boost and restore run on ONE worker, in order, so a restore can never
 * overtake the boost it undoes.
 */
object ScreenBrightness {
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "eumeter-brightness").apply { isDaemon = true } }
    private var undo: (() -> Unit)? = null

    fun boostAsync() { worker.execute { boost() } }
    fun restoreAsync() { worker.execute { restore() } }

    private fun boost() {
        if (undo != null) return
        undo = runCatching { find() }.getOrNull()
    }

    private fun restore() {
        runCatching { undo?.invoke() }
        undo = null
    }

    private val os = System.getProperty("os.name", "").lowercase()

    private fun find(): (() -> Unit)? = when {
        os.contains("linux") -> gnome() ?: kde() ?: brightnessctl() ?: xbacklight() ?: sysfs() ?: ddcutil()
        os.contains("mac") -> mac()
        os.contains("win") -> windows()
        else -> null
    }

    /** Runs [cmd]; its stdout on exit 0 within [timeoutMs], else null. */
    private fun run(vararg cmd: String, timeoutMs: Long = 6_000): String? = runCatching {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().use { it.readText() }
        if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) { p.destroyForcibly(); return null }
        if (p.exitValue() == 0) out else null
    }.getOrNull()

    private fun onPath(cmd: String): Boolean {
        val path = System.getenv("PATH") ?: return false
        val names = if (os.contains("win")) listOf("$cmd.exe", cmd) else listOf(cmd)
        return path.split(File.pathSeparator).any { dir -> names.any { File(dir, it).canExecute() } }
    }

    private fun gnome(): (() -> Unit)? {
        if (!onPath("gdbus")) return null
        val dest = arrayOf("gdbus", "call", "--session", "--dest", "org.gnome.SettingsDaemon.Power",
            "--object-path", "/org/gnome/SettingsDaemon/Power")
        val got = run(*dest, "--method", "org.freedesktop.DBus.Properties.Get",
            "org.gnome.SettingsDaemon.Power.Screen", "Brightness") ?: return null
        val old = Regex("<(-?\\d+)>").find(got)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        if (old < 0) return null
        fun set(v: Int) = run(*dest, "--method", "org.freedesktop.DBus.Properties.Set",
            "org.gnome.SettingsDaemon.Power.Screen", "Brightness", "<int32 $v>") != null
        return if (set(100)) ({ set(old) }) else null
    }

    private fun kde(): (() -> Unit)? {
        val q = listOf("qdbus6", "qdbus", "qdbus-qt5").firstOrNull(::onPath) ?: return null
        val svc = arrayOf(q, "org.kde.Solid.PowerManagement", "/org/kde/Solid/PowerManagement/Actions/BrightnessControl")
        val old = run(*svc, "brightness")?.trim()?.toIntOrNull() ?: return null
        val max = run(*svc, "brightnessMax")?.trim()?.toIntOrNull() ?: return null
        return if (run(*svc, "setBrightness", max.toString()) != null) ({ run(*svc, "setBrightness", old.toString()) }) else null
    }

    private fun brightnessctl(): (() -> Unit)? {
        if (!onPath("brightnessctl")) return null
        return if (run("brightnessctl", "-s", "set", "100%") != null) ({ run("brightnessctl", "-r") }) else null
    }

    private fun xbacklight(): (() -> Unit)? {
        if (!onPath("xbacklight")) return null
        val old = run("xbacklight", "-get")?.trim()?.toFloatOrNull() ?: return null
        return if (run("xbacklight", "-set", "100") != null) ({ run("xbacklight", "-set", old.toInt().toString()) }) else null
    }

    private fun sysfs(): (() -> Unit)? {
        val dirs = File("/sys/class/backlight").listFiles { f -> f.isDirectory } ?: return null
        val undos = dirs.mapNotNull { d ->
            val b = File(d, "brightness"); val m = File(d, "max_brightness")
            val old = b.takeIf { it.canRead() }?.readText()?.trim() ?: return@mapNotNull null
            val max = m.takeIf { it.canRead() }?.readText()?.trim() ?: return@mapNotNull null
            if (!b.canWrite()) return@mapNotNull null
            runCatching { b.writeText(max) }.getOrNull() ?: return@mapNotNull null
            val u: () -> Unit = { runCatching { b.writeText(old) } }
            u
        }
        return if (undos.isEmpty()) null else ({ undos.forEach { it() } })
    }

    private fun ddcutil(): (() -> Unit)? {
        if (!onPath("ddcutil")) return null
        val got = run("ddcutil", "getvcp", "10", "--brief", timeoutMs = 15_000) ?: return null
        val old = got.trim().split(Regex("\\s+")).getOrNull(3)?.toIntOrNull() ?: return null
        return if (run("ddcutil", "setvcp", "10", "100", timeoutMs = 15_000) != null)
            ({ run("ddcutil", "setvcp", "10", old.toString(), timeoutMs = 15_000) }) else null
    }

    private fun mac(): (() -> Unit)? {
        if (!onPath("brightness")) return null
        val got = run("brightness", "-l") ?: return null
        val old = Regex("brightness ([0-9.]+)").find(got)?.groupValues?.get(1)?.toFloatOrNull() ?: return null
        return if (run("brightness", "1") != null) ({ run("brightness", old.toString()) }) else null
    }

    private fun windows(): (() -> Unit)? {
        if (!onPath("powershell")) return null
        val old = run("powershell", "-NoProfile", "-Command",
            "(Get-WmiObject -Namespace root/WMI -Class WmiMonitorBrightness).CurrentBrightness")?.trim()?.toIntOrNull() ?: return null
        fun set(v: Int) = run("powershell", "-NoProfile", "-Command",
            "(Get-WmiObject -Namespace root/WMI -Class WmiMonitorBrightnessMethods).WmiSetBrightness(1,$v)") != null
        return if (set(100)) ({ set(old) }) else null
    }
}

package com.eumeter.desk

import java.io.File

/**
 * THE DESKTOP'S OWN BLUETOOTH SETTINGS, opened for the person (eusync's
 * Nearby, when no device is paired yet). There is no one command for it
 * across desktops, so this asks which desktop the session is
 * (XDG_CURRENT_DESKTOP) and takes that desktop's own page first, then the
 * Bluetooth managers that work on any desktop; only a program that is
 * really on the PATH counts. Nothing found: [command] is null and the
 * caller offers no button, only the words.
 */
object BluetoothSettings {
    /** Each desktop's own page, by a word of XDG_CURRENT_DESKTOP (lowercase). */
    private val own: List<Pair<String, List<List<String>>>> = listOf(
        "gnome" to listOf(listOf("gnome-control-center", "bluetooth")),
        "unity" to listOf(listOf("gnome-control-center", "bluetooth"), listOf("unity-control-center", "bluetooth")),
        "budgie" to listOf(listOf("budgie-control-center", "bluetooth"), listOf("gnome-control-center", "bluetooth")),
        "kde" to listOf(listOf("systemsettings", "kcm_bluetooth"), listOf("kcmshell6", "kcm_bluetooth"), listOf("systemsettings5", "kcm_bluetooth"), listOf("kcmshell5", "kcm_bluetooth")),
        "cosmic" to listOf(listOf("cosmic-settings", "bluetooth")),
    )

    /** The managers that stand on any desktop (Xfce, MATE, Cinnamon, LXQt and the rest use these). */
    private val anywhere: List<List<String>> = listOf(listOf("blueman-manager"), listOf("blueberry"))

    /** What would be run here, or null when this computer has none of them. Pure: [desktop] and [onPath] are given. */
    fun command(desktop: String?, onPath: (String) -> Boolean): List<String>? {
        val words = desktop.orEmpty().lowercase().split(':', ';').map { it.trim() }.filter { it.isNotEmpty() }
        val mine = own.filter { (word, _) -> word in words }.flatMap { it.second }
        return (mine + anywhere).firstOrNull { onPath(it[0]) }
    }

    fun command(): List<String>? = command(System.getenv("XDG_CURRENT_DESKTOP"), ::onPath)

    /** Opens it; false when there is nothing to open or it would not start. */
    fun open(): Boolean {
        val cmd = command() ?: return false
        return runCatching {
            ProcessBuilder(cmd).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        }.isSuccess
    }

    private fun onPath(cmd: String): Boolean =
        System.getenv("PATH").orEmpty().split(File.pathSeparatorChar).any { it.isNotBlank() && File(it, cmd).canExecute() }
}

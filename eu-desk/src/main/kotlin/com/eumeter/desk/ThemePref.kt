package com.eumeter.desk

import com.eumeter.common.EuApps
import com.eumeter.common.SafeFile
import java.io.File

/**
 * EACH DESKTOP APP'S THEME CHOICE, for an app that has no theme setting of
 * its own (eu-look EuTheme: "dark", "light" or "system"): one small file
 * per app, `~/.config/eu/theme/<app>`. No file = dark (docs/FAMILY_UI.md §19).
 *
 *     EuTheme.keptIn(ThemePref.get("eufiles")) { ThemePref.set("eufiles", it) }
 */
object ThemePref {
    /** Where the files live (tests point it elsewhere). */
    @Volatile var dir: File? = null
    private fun folder(): File = dir ?: File(XdgPaths.config, "eu/theme")

    fun file(app: String): File = File(folder(), app)

    /** The stored word, or null when the person never chose; one kept under the app's former name is read until a new one is written. */
    fun get(app: String): String? =
        runCatching { EuApps.everNamed(app).map(::file).firstOrNull { it.isFile }?.readText()?.trim()?.ifBlank { null } }.getOrNull()

    fun set(app: String, key: String) {
        runCatching { SafeFile.writeText(file(app), key + "\n") }
    }
}

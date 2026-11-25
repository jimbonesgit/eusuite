package com.eumeter.desk

import com.eumeter.common.SafeFile
import java.io.File

/** Whether a desktop app wears the system's title bar instead of its tabs as one (docs/SHARED_TABS.md §7): `~/.config/eu/bar/<app>`, per app. */
object BarPref {
    @Volatile var dir: File? = null
    private fun file(app: String) = File(dir ?: File(XdgPaths.config, "eu/bar"), app)
    fun system(app: String): Boolean = runCatching { file(app).takeIf { it.isFile }?.readText()?.trim() == "system" }.getOrDefault(false)
    fun set(app: String, system: Boolean) { runCatching { SafeFile.writeText(file(app), if (system) "system\n" else "tabs\n") } }
}

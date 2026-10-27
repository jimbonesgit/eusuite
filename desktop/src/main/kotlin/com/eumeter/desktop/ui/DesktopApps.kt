package com.eumeter.desktop.ui

import java.io.File

/** One program this computer lists in its menus (a freedesktop .desktop entry). */
data class DesktopApp(val id: String, val name: String, val exec: String)

/**
 * The programs in this computer's application menu — the .desktop files in
 * the standard places (system, user, flatpak, snap). Field codes (%U, %f…)
 * are stripped so the Exec line runs as a plain command.
 */
object DesktopApps {
    private fun dirs(): List<File> {
        val home = System.getProperty("user.home")
        val dataHome = System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.local/share"
        val dataDirs = (System.getenv("XDG_DATA_DIRS")?.takeIf { it.isNotBlank() } ?: "/usr/local/share:/usr/share")
            .split(':').filter { it.isNotBlank() }
        return (listOf(dataHome) + dataDirs + listOf("/var/lib/flatpak/exports/share", "$home/.local/share/flatpak/exports/share"))
            .map { File(it, "applications") } + File("/var/lib/snapd/desktop/applications")
    }

    fun list(): List<DesktopApp> = runCatching {
        val seen = LinkedHashMap<String, DesktopApp>()
        for (dir in dirs()) {
            dir.listFiles { f -> f.isFile && f.name.endsWith(".desktop") }?.forEach { f ->
                if (f.name in seen) return@forEach
                parse(f)?.let { seen[f.name] = it }
            }
        }
        seen.values.sortedBy { it.name.lowercase() }
    }.getOrDefault(emptyList())

    private fun parse(f: File): DesktopApp? {
        var inEntry = false
        var name: String? = null
        var exec: String? = null
        var hidden = false
        var type: String? = null
        f.forEachLine { raw ->
            val line = raw.trim()
            if (line.startsWith("[")) { inEntry = line == "[Desktop Entry]"; return@forEachLine }
            if (!inEntry) return@forEachLine
            val k = line.substringBefore('=', "").trim()
            val v = line.substringAfter('=', "").trim()
            when (k) {
                "Name" -> if (name == null) name = v
                "Exec" -> if (exec == null) exec = v
                "Type" -> type = v
                "NoDisplay", "Hidden" -> if (v.equals("true", true)) hidden = true
            }
        }
        if (hidden || type != "Application") return null
        val cmd = exec?.replace(Regex("%[a-zA-Z%]"), "")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return DesktopApp(f.name.removeSuffix(".desktop"), name ?: return null, cmd)
    }
}

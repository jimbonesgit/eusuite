package com.eumeter.desk

import com.eumeter.common.SafeFile
import java.io.File

/**
 * WHAT AN APP WROTE INTO THE DESKTOP'S OWN SETTINGS, NOTED SO THAT IT IS UNDONE WHEN THE APP IS TAKEN OFF
 * (2026-12-24; docs/EUSAFE.md §14.35, point 9).
 *
 * A family app may write, at the person's word, into settings that are not its own: a keyboard shortcut in GNOME's
 * list, an entry that starts it at login. Those outlive the program. A package's removal runs as the system and
 * cannot safely reach one person's settings; and undoing them BEFORE the removal is not clean either (the key would
 * be gone before the system's password question, and a person who then does not give the password keeps the app
 * without its keys while the page says "Nothing was changed").
 *
 * So the app notes each thing here as it writes it, one a line, in a small file of the family's
 * (`~/.local/share/eusuite/leaves/<app>`), and takes the line out when the person removes the thing themselves.
 * euinstaller undoes what the file lists AFTER the package is off, and only then ([undo]); it runs as the person, in
 * their session. The file names PLACES, never commands: only the two kinds below are read, each held to its own
 * narrow shape, so that the file cannot be made to do anything but take out a custom shortcut or an autostart entry.
 *
 *   gnome-key /org/gnome/settings-daemon/plugins/media-keys/custom-keybindings/<name>/
 *   autostart <app>.desktop
 *
 * Taking an app off with `apt` directly is not covered: nothing of ours runs as the person then.
 */
object Leaves {
    const val GNOME_KEY = "gnome-key"
    const val AUTOSTART = "autostart"
    private const val KEYS = "/org/gnome/settings-daemon/plugins/media-keys/custom-keybindings/"
    private const val SCHEMA = "org.gnome.settings-daemon.plugins.media-keys"
    private const val ITEM = "org.gnome.settings-daemon.plugins.media-keys.custom-keybinding"

    fun file(app: String, data: File = XdgPaths.data): File = File(data, "eusuite/leaves/$app")

    /** The lines noted for [app]; none when there is no file. */
    fun read(app: String, data: File = XdgPaths.data): List<String> =
        runCatching { file(app, data).readLines().map { it.trim() }.filter { it.isNotEmpty() } }.getOrDefault(emptyList())

    /** [app] wrote this into the desktop's settings. */
    fun note(app: String, kind: String, place: String, data: File = XdgPaths.data) {
        if (!sound(app) || !sound(kind, place)) return
        val line = "$kind $place"
        val have = read(app, data)
        if (line !in have) runCatching { file(app, data).parentFile.mkdirs(); SafeFile.writeText(file(app, data), (have + line).joinToString("\n", postfix = "\n")) }
    }

    /** The person took it out again themselves: nothing is left to undo. */
    fun forget(app: String, kind: String, place: String, data: File = XdgPaths.data) {
        if (!sound(app)) return
        val have = read(app, data)
        val rest = have - "$kind $place"
        if (rest.size == have.size) return
        runCatching { if (rest.isEmpty()) file(app, data).delete() else SafeFile.writeText(file(app, data), rest.joinToString("\n", postfix = "\n")) }
    }

    private fun sound(app: String) = app.isNotEmpty() && app.all { it in 'a'..'z' }
    private fun sound(kind: String, place: String): Boolean = when (kind) {
        GNOME_KEY -> place.startsWith(KEYS) && place.endsWith("/") && place.removePrefix(KEYS).dropLast(1).let { n -> n.isNotEmpty() && n.all { it in 'a'..'z' || it in '0'..'9' || it == '-' } }
        AUTOSTART -> place.endsWith(".desktop") && place.removeSuffix(".desktop").let { n -> n.isNotEmpty() && n.all { it in 'a'..'z' } }
        else -> false
    }

    /**
     * [app]'s program is off this computer: what it noted is taken out of the desktop's settings, and the note with
     * it. What could NOT be undone comes back in words for the person (and stays noted); empty: all of it is gone,
     * or there was nothing. A line that is not one of the two kinds, in their shape, is left alone and said.
     */
    fun undo(app: String, data: File = XdgPaths.data, config: File = XdgPaths.config, run: (List<String>) -> String? = ::tool): List<String> {
        if (!sound(app)) return emptyList()
        val left = ArrayList<String>(); val kept = ArrayList<String>()
        for (line in read(app, data)) {
            val kind = line.substringBefore(' '); val place = line.substringAfter(' ', "")
            val done = when {
                !sound(kind, place) -> false
                kind == GNOME_KEY -> removeGnomeKey(place, run)
                else -> File(config, "autostart/$place").let { f -> !f.exists() || f.delete() }
            }
            if (!done) {
                kept += line
                left += when (kind) {
                    GNOME_KEY -> "a keyboard shortcut of $app's is still in this computer's Settings, Keyboard, Custom Shortcuts: remove it there"
                    AUTOSTART -> "$app's start at login is still in ${File(config, "autostart/$place").path}: delete that file"
                    else -> "a line eusuite does not know was left in ${file(app, data).path}"
                }
            }
        }
        runCatching { if (kept.isEmpty()) file(app, data).delete() else SafeFile.writeText(file(app, data), kept.joinToString("\n", postfix = "\n")) }
        return left
    }

    /**
     * Takes the custom shortcut at [path] out of GNOME's list and resets its three values; the other custom shortcuts
     * stay as they are. True: it is not in the list (any more). The one copy of this: an app removing its own key
     * uses it too.
     */
    fun removeGnomeKey(path: String, run: (List<String>) -> String? = ::tool): Boolean {
        val have = run(listOf("gsettings", "get", SCHEMA, "custom-keybindings"))?.let { out -> Regex("'([^']+)'").findAll(out).map { it.groupValues[1] }.toList() } ?: return false
        if (path !in have) return true
        val rest = have - path
        val ok = run(listOf("gsettings", "set", SCHEMA, "custom-keybindings", if (rest.isEmpty()) "@as []" else rest.joinToString(", ", "[", "]") { "'$it'" })) != null
        for (k in listOf("name", "command", "binding")) run(listOf("gsettings", "reset", "$ITEM:$path", k))
        return ok
    }

    private fun tool(cmd: List<String>): String? = runCatching {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) { p.destroyForcibly(); return null }
        out.takeIf { p.exitValue() == 0 }
    }.getOrNull()
}

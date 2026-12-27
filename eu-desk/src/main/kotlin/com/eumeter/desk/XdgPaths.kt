package com.eumeter.desk

import com.eumeter.common.SafeFile
import java.io.File

/** Where things go on a Linux desktop (XDG base directories), for every family app. */
object XdgPaths {
    private val home: String get() = System.getProperty("user.home")

    private fun env(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

    /** ~/.config (or $XDG_CONFIG_HOME). */
    val config: File get() = File(env("XDG_CONFIG_HOME") ?: "$home/.config")

    /** ~/.local/share (or $XDG_DATA_HOME). */
    val data: File get() = File(env("XDG_DATA_HOME") ?: "$home/.local/share")

    /** ~/.local/state (or $XDG_STATE_HOME): what a program remembers of this computer, and need not be carried to another. */
    val state: File get() = File(env("XDG_STATE_HOME") ?: "$home/.local/state")

    /**
     * The person's runtime folder ($XDG_RUNTIME_DIR, normally /run/user/<uid>:
     * theirs alone, emptied at logout). Without the variable: /run/user/<uid>
     * itself where the system made it (the family's Python doors look there
     * too), else a folder in the person's own home. NEVER one under the shared
     * temp folder (until 2026-12-24 it was /tmp/eu-<user>, which another
     * account could make first and then answer as any family app).
     */
    val runtime: File get() = env("XDG_RUNTIME_DIR")?.let(::File) ?: fallbackRuntime(home)

    internal fun fallbackRuntime(home: String, run: File = File("/run/user")): File {
        val uid = runCatching { java.nio.file.Files.getAttribute(File(home).toPath(), "unix:uid") as Int }.getOrNull()
        val system = uid?.let { File(run, it.toString()) }
        return if (system != null && system.isDirectory && FamilyPeer.closed(system) == null) system else File(home, ".cache/eu-runtime")
    }

    /** The family's folder in it ($XDG_RUNTIME_DIR/eu), 0700. */
    fun familyRuntime(): File = File(runtime, "eu").also { d ->
        d.mkdirs()
        runCatching {
            java.nio.file.Files.setPosixFilePermissions(d.toPath(),
                java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"))
        }
    }

    /** An app's family socket (a path only; FamilySocket.start makes the folder, 0700). */
    fun socket(app: String): File = File(File(runtime, "eu"), "$app.sock")
}

/**
 * WHERE EUMETER KEEPS ITS FOLDER on this computer, for the other apps
 * (eufiles shows eumeter's cabinets, eusync points rooms at it).
 *
 * eumeter desktop's own setting, `folder` in ~/.config/eumeter/desktop.properties.
 * Until 2026-11-18 eufiles desktop and eusync desktop each read it for
 * themselves, both under the wrong key ("folderPath"), so neither ever found
 * it — eusync then made ~/eumeter and put rooms there even when eumeter lived
 * elsewhere. "folderPath" is still read for configs eusync seeded so.
 */
object EumeterDesktop {
    /** Exactly where eumeter desktop's Prefs keeps it: ~/.config/eumeter, whatever
     *  $XDG_CONFIG_HOME says (eumeter owns the file, so its rule is the rule). */
    val configFile: File get() = File(System.getProperty("user.home"), ".config/eumeter/desktop.properties")

    /** eumeter's folder when it is set and exists; null otherwise. */
    fun folder(): String? {
        val p = SafeFile.readProperties(configFile)
        return (p.getProperty("folder") ?: p.getProperty("folderPath"))
            ?.takeIf { it.isNotBlank() && File(it).isDirectory }
    }

    /**
     * Sets eumeter's folder only when none is set (eusync on a new machine:
     * "eusync points at eumeter's home … written into eumeter's own config so
     * the eumeter app opens straight into it"). Never overwrites a choice.
     */
    fun seedFolder(path: String) {
        val p = SafeFile.readProperties(configFile)
        if (!p.getProperty("folder").isNullOrBlank()) return
        p.setProperty("folder", path)
        SafeFile.writeProperties(configFile, p, "eumeter desktop")
    }
}

/** Starting with the computer: an entry in ~/.config/autostart, the freedesktop way. */
object Autostart {
    fun file(app: String): File = File(XdgPaths.config, "autostart/$app.desktop")

    fun isOn(app: String): Boolean = file(app).exists()

    /** Turns it on (running [exec], with no window) or off. */
    fun set(app: String, exec: String?, on: Boolean) {
        val f = file(app)
        if (!on || exec == null) { f.delete(); return }
        SafeFile.writeText(f, "[Desktop Entry]\nType=Application\nName=$app\nExec=$exec\nX-GNOME-Autostart-enabled=true\n")
    }
}

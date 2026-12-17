package com.eumeter.eufiles.desktop

import com.eumeter.ui.filesmanager.SystemRole
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.types.UInt32
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * What every program on a Linux desktop asks to open a folder or show a file in its folder ("Show in folder" in
 * Firefox's downloads, an editor's "Reveal", the desktop icons): the session bus name `org.freedesktop.FileManager1`,
 * which GNOME's Files holds. Spelled as the freedesktop.org interface has it.
 */
@DBusInterfaceName("org.freedesktop.FileManager1")
interface FileManager1 : DBusInterface {
    fun ShowFolders(uris: List<String>, startupId: String)
    fun ShowItems(uris: List<String>, startupId: String)
    fun ShowItemProperties(uris: List<String>, startupId: String)
}

/** The bus's own ReloadConfig (not in dbus-java's DBus interface). */
@DBusInterfaceName("org.freedesktop.DBus")
interface BusReload : DBusInterface { fun ReloadConfig() }

/**
 * EUFILES IN GNOME FILES' PLACE (Jim, 2026-12-17: "eufiles as fully capable replacement, not turned on yet but
 * capable"). Off until the person turns it on in Settings; on, it does three things, each undone by turning it off:
 *
 * 1. folders open in eufiles (`xdg-mime default eufiles.desktop inode/directory`; the default before is kept and put
 *    back);
 * 2. eufiles answers `org.freedesktop.FileManager1` while it runs: other programs' "Show in folder" opens the folder
 *    in a tab with the file picked. GNOME's Files, if it holds the name, is asked to close once, at the switch, and
 *    then waits behind eufiles;
 * 3. when eufiles is not running, the bus starts it for such a call (a service file in the person's own
 *    `~/.local/share/dbus-1/services`, which comes before the system's), with no window until it is asked to show one.
 *
 * Nothing outside the person's own folders is touched; nothing of GNOME's is removed.
 */
class SystemFiles(
    private val configDir: File = File(com.eumeter.desk.XdgPaths.config, "eufiles"),
    private val dataHome: File = com.eumeter.desk.XdgPaths.data,
    private val busAddress: String? = null,
    private val launcher: () -> String? = ::installedLauncher,
    private val run: (List<String>) -> String? = ::command,
) : SystemRole {

    /** What a call asks: the folders to open, and the file to pick in the first (ShowItems), or none. */
    data class Ask(val folders: List<File>, val pick: File?)

    /** Where the calls go (Main: a tab for the folder, the file picked, the window forward). */
    @Volatile var onAsk: (Ask) -> Unit = {}

    private val stateFile get() = File(configDir, "system-role.json")
    val serviceFile get() = File(dataHome, "dbus-1/services/$NAME.service")

    @Volatile private var conn: DBusConnection? = null

    override val on: Boolean get() = runCatching { JSONObject(stateFile.readText()).optBoolean("on") }.getOrDefault(false)

    /** At the start of the program: answers for the folders if the person turned that on. */
    fun startIfOn() { if (on) Thread({ claim() }, "eufiles-filemanager1").apply { isDaemon = true; start() } }

    override fun turn(on: Boolean): String = synchronized(this) { if (on) turnOn() else turnOff() }

    private fun turnOn(): String {
        val exe = launcher() ?: return "eufiles isn't installed on this computer (only this copy runs), so it can't stand in for GNOME's Files."
        val before = run(listOf("xdg-mime", "query", "default", "inode/directory"))?.trim().orEmpty()
        val keep = runCatching { JSONObject(stateFile.readText()).optString("before") }.getOrNull().orEmpty()
        configDir.mkdirs()
        // what was the default before eufiles: put back when this is turned off (never eufiles itself)
        val was = if (before.isNotEmpty() && before != DESKTOP_ID) before else keep
        com.eumeter.common.SafeFile.write(stateFile, (JSONObject().put("on", true).put("before", was).toString(2)).toByteArray())
        val said = ArrayList<String>()
        if (run(listOf("xdg-mime", "default", DESKTOP_ID, "inode/directory")) == null) said += "The computer didn't take eufiles as the program for folders (xdg-mime failed)."
        serviceFile.parentFile.mkdirs()
        com.eumeter.common.SafeFile.write(serviceFile, ("[D-BUS Service]\nName=$NAME\nExec=$exe $START_ARG\n").toByteArray())
        reloadBus()
        when (claim()) {
            Claim.OWNER -> said += "Folders and “Show in folder” now open in eufiles."
            Claim.QUEUED -> {
                // GNOME's Files holds the name: asked to close once (its windows with it), then eufiles has it
                run(listOf("nautilus", "--quit"))
                val got = (0 until 30).any { Thread.sleep(100); owner() }
                said += if (got) "GNOME's Files was closed so eufiles could take its place; folders and “Show in folder” now open in eufiles."
                else "Folders now open in eufiles. GNOME's Files still answers “Show in folder” until it closes; eufiles takes over then."
            }
            Claim.NO_BUS -> said += "Folders now open in eufiles. No session bus answered, so “Show in folder” stays with GNOME's Files for now."
        }
        return said.joinToString(" ")
    }

    private fun turnOff(): String {
        val before = runCatching { JSONObject(stateFile.readText()).optString("before") }.getOrNull().orEmpty()
        configDir.mkdirs()
        com.eumeter.common.SafeFile.write(stateFile, (JSONObject().put("on", false).put("before", before).toString(2)).toByteArray())
        serviceFile.delete()
        reloadBus()
        release()
        val back = before.ifEmpty { if (File("/usr/share/applications/$GNOME_FILES").exists()) GNOME_FILES else "" }
        val said = ArrayList<String>()
        said += "eufiles no longer answers for other programs’ folders."
        if (back.isNotEmpty() && run(listOf("xdg-mime", "query", "default", "inode/directory"))?.trim() == DESKTOP_ID) {
            said += if (run(listOf("xdg-mime", "default", back, "inode/directory")) != null) "Folders open in ${nameOf(back)} again."
            else "Putting ${nameOf(back)} back as the program for folders failed (xdg-mime); Settings › Default apps can."
        }
        return said.joinToString(" ")
    }

    enum class Claim { OWNER, QUEUED, NO_BUS }

    /** Answers for the name: first in line if it is free, else behind whoever has it (and first once they go). */
    @Synchronized fun claim(): Claim {
        val c = conn ?: runCatching {
            (if (busAddress != null) DBusConnectionBuilder.forAddress(busAddress) else DBusConnectionBuilder.forSessionBus())
                .withShared(false).build().also { it.exportObject(PATH, Handler()); conn = it }
        }.getOrNull() ?: return Claim.NO_BUS
        return runCatching {
            val bus = c.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
            // flags 0: wait in line rather than give up when someone has it (GNOME's Files never lets it be taken)
            when (bus.RequestName(NAME, UInt32(0)).toInt()) { 1, 4 -> Claim.OWNER; else -> Claim.QUEUED }
        }.getOrDefault(Claim.NO_BUS)
    }

    /** Whether eufiles answers for the name now. */
    fun owner(): Boolean {
        val c = conn ?: return false
        return runCatching { c.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java).GetNameOwner(NAME) == c.uniqueName }.getOrDefault(false)
    }

    @Synchronized fun release() {
        val c = conn ?: return
        conn = null
        runCatching { c.releaseBusName(NAME) }
        runCatching { c.unExportObject(PATH) }
        runCatching { c.close() }
    }

    /** The bus reads its service files again, so the one just written (or removed) counts at once. */
    private fun reloadBus() {
        runCatching {
            val c: DBusConnection = (if (busAddress != null) DBusConnectionBuilder.forAddress(busAddress) else DBusConnectionBuilder.forSessionBus()).withShared(false).build()
            try { c.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", BusReload::class.java).ReloadConfig() } finally { c.close() }
        }
    }

    private inner class Handler : FileManager1 {
        override fun getObjectPath() = PATH
        override fun ShowFolders(uris: List<String>, startupId: String) { files(uris).takeIf { it.isNotEmpty() }?.let { onAsk(Ask(it, null)) } }
        override fun ShowItems(uris: List<String>, startupId: String) {
            val fs = files(uris)
            val first = fs.firstOrNull() ?: return
            // a folder's own parent; the file picked in it (a folder asked for is picked in its parent too, as GNOME's Files does)
            val parents = fs.mapNotNull { it.parentFile }.distinct()
            onAsk(Ask(parents.ifEmpty { listOf(first) }, first.takeIf { it.parentFile != null }))
        }
        // eufiles has no separate properties window: the file is shown picked, its details in the folder's columns
        override fun ShowItemProperties(uris: List<String>, startupId: String) = ShowItems(uris, startupId)
    }

    companion object {
        const val NAME = "org.freedesktop.FileManager1"
        const val PATH = "/org/freedesktop/FileManager1"
        const val DESKTOP_ID = "eufiles.desktop"
        const val GNOME_FILES = "org.gnome.Nautilus.desktop"
        /** Started by the bus for a call: no window until something asks for one. */
        const val START_ARG = "--file-manager1"

        /** file:// addresses (and plain paths, which some programs send) as files; anything else is not ours to open. */
        fun files(uris: List<String>): List<File> = uris.mapNotNull { u ->
            when {
                u.startsWith("file:") -> runCatching { File(java.net.URI(u)) }.getOrNull()
                u.startsWith("/") -> File(u)
                else -> null
            }
        }

        private fun nameOf(desktopId: String) = if (desktopId == GNOME_FILES) "GNOME's Files" else desktopId.removeSuffix(".desktop")

        /** The installed program (the package's launcher), or null when this copy runs from a build. */
        fun installedLauncher(): String? {
            val self = ProcessHandle.current().info().command().orElse("")
            if (self.endsWith("/bin/eufiles")) return self
            return "/opt/eufiles/bin/eufiles".takeIf { File(it).canExecute() }
        }

        private fun command(cmd: List<String>): String? = runCatching {
            val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            if (!p.waitFor(10, TimeUnit.SECONDS)) { p.destroyForcibly(); null } else if (p.exitValue() == 0) out else null
        }.getOrNull()
    }
}

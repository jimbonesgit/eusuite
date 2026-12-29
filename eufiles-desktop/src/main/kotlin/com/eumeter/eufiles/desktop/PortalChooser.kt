package com.eumeter.eufiles.desktop

import com.eumeter.common.SafeFile
import com.eumeter.desk.withoutOurLauncher
import com.eumeter.ui.filesmanager.SystemRole
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.Tuple
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * What the desktop's file-chooser service (xdg-desktop-portal) asks of the program that draws the chooser, spelled
 * as the freedesktop.org interface has it. Each answers `(u response, a{sv} results)`: 0 chosen (results "uris"),
 * 1 closed by the person, 2 it could not be shown.
 */
@DBusInterfaceName("org.freedesktop.impl.portal.FileChooser")
@JvmSuppressWildcards
interface ImplFileChooser : DBusInterface {
    fun OpenFile(handle: DBusPath, appId: String, parentWindow: String, title: String, options: Map<String, Variant<*>>): Answer
    fun SaveFile(handle: DBusPath, appId: String, parentWindow: String, title: String, options: Map<String, Variant<*>>): Answer
    fun SaveFiles(handle: DBusPath, appId: String, parentWindow: String, title: String, options: Map<String, Variant<*>>): Answer
}

/** The asking program gave up on a chooser that is still open (the service calls this on the ask's own path). */
@DBusInterfaceName("org.freedesktop.impl.portal.Request")
interface ImplRequest : DBusInterface { fun Close() }

@JvmSuppressWildcards
class ChooserAnswer<A, B>(@field:Position(0) @JvmField val response: A, @field:Position(1) @JvmField val results: B) : Tuple()
typealias Answer = ChooserAnswer<UInt32, Map<String, Variant<*>>>

/**
 * EUFILES AS THE DESKTOP'S FILE CHOOSER, FOR PROGRAMS THAT ARE NOT THE FAMILY'S (Jim, 2026-12-27: "attach window
 * opened by some apps still brings up nautilus"). A program that asks the desktop for a file (a browser's upload,
 * a chat program's attach, anything in a sandbox) asks xdg-desktop-portal, which hands the question to whichever
 * program the person's `portals.conf` names for `org.freedesktop.impl.portal.FileChooser`. This is that program:
 * `eufiles --portal`, started by the session bus for the call, with no window of its own.
 *
 *  - FILES TO OPEN go to eufiles' own chooser ([PickMode], a window of its own), the chosen paths back as addresses;
 *  - A FOLDER, and WHERE TO SAVE, eufiles' chooser cannot ask yet: those calls are passed on, unchanged, to the
 *    desktop's own chooser program ([fallback], GTK's), and its answer is handed back. So is a file ask when
 *    eufiles' chooser cannot start;
 *  - it ends by itself once nothing has been asked for [idleMs] (close means close: nothing of eufiles' stays
 *    running with no window).
 *
 * Off unless the person turns it on ([ChooserRole]).
 */
class PortalChooser(
    private val busAddress: String? = null,
    /** eufiles' chooser: the files chosen, empty when its window was closed, null when it could not be started. */
    private val choose: (Ask, onProcess: (Process) -> Unit) -> List<File>? = ::pickWithEufiles,
    /** The desktop's own chooser program, asked what eufiles cannot. */
    private val fallback: String = GTK,
    private val idleMs: Long = 30_000,
) {
    /** One "choose files" as the asking program put it. */
    data class Ask(val title: String, val multiple: Boolean, val folder: File?, val accept: List<String>)

    @Volatile private var conn: DBusConnection? = null
    private val busy = AtomicInteger(0)
    @Volatile private var lastEnd = System.currentTimeMillis()
    private val open = ConcurrentHashMap<String, Process>()

    /** Answers for the name on the bus; false when the bus is not there or another program already answers. */
    fun start(): Boolean = runCatching {
        val c = (if (busAddress != null) DBusConnectionBuilder.forAddress(busAddress) else DBusConnectionBuilder.forSessionBus()).withShared(false).build()
        c.exportObject(PATH, Handler())
        val bus = c.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
        // 4 = do not wait in line: one chooser program is enough
        val got = bus.RequestName(NAME, UInt32(4)).toInt()
        if (got == 1 || got == 4) { conn = c; true } else { runCatching { c.close() }; false }
    }.getOrDefault(false)

    fun stop() { val c = conn ?: return; conn = null; runCatching { c.releaseBusName(NAME) }; runCatching { c.close() } }

    /** `eufiles --portal`: serves until nothing has been asked for a while, then the program ends. */
    fun serveUntilIdle() {
        if (!start()) return
        while (busy.get() > 0 || System.currentTimeMillis() - lastEnd < idleMs) Thread.sleep(500)
        stop()
    }

    private fun <T> counted(body: () -> T): T { busy.incrementAndGet(); try { return body() } finally { lastEnd = System.currentTimeMillis(); busy.decrementAndGet() } }

    private inner class Handler : ImplFileChooser {
        override fun getObjectPath() = PATH

        override fun OpenFile(handle: DBusPath, appId: String, parentWindow: String, title: String, options: Map<String, Variant<*>>): Answer = counted {
            // a folder is not eufiles' to ask yet: the desktop's own chooser
            if (options["directory"]?.value == true) return@counted passOn("OpenFile", handle, appId, parentWindow, title, options)
            val ask = Ask(title.ifBlank { "Choose files" }, options["multiple"]?.value == true, folderOf(options["current_folder"]?.value), acceptOf(options["filters"]?.value))
            val closer = closeable(handle) { open.remove(handle.path)?.destroy() }
            val chosen = try { runCatching { choose(ask) { p -> open[handle.path] = p } }.getOrNull() } finally { open.remove(handle.path); closer() }
            when {
                chosen == null -> passOn("OpenFile", handle, appId, parentWindow, title, options)
                chosen.isEmpty() -> Answer(UInt32(1), emptyMap())
                else -> Answer(UInt32(0), mapOf("uris" to Variant(chosen.map(::uriOf), "as")))
            }
        }

        override fun SaveFile(handle: DBusPath, appId: String, parentWindow: String, title: String, options: Map<String, Variant<*>>): Answer =
            counted { passOn("SaveFile", handle, appId, parentWindow, title, options) }

        override fun SaveFiles(handle: DBusPath, appId: String, parentWindow: String, title: String, options: Map<String, Variant<*>>): Answer =
            counted { passOn("SaveFiles", handle, appId, parentWindow, title, options) }
    }

    /** While a chooser is open, the ask's own path answers Close (the asking program gave up). Returns the undo. */
    private fun closeable(handle: DBusPath, onClose: () -> Unit): () -> Unit {
        val c = conn ?: return {}
        val ok = runCatching { c.exportObject(handle.path, object : ImplRequest { override fun getObjectPath() = handle.path; override fun Close() = onClose() }) }.isSuccess
        return { if (ok) runCatching { c.unExportObject(handle.path) } }
    }

    /**
     * The same call, as it came, to the desktop's own chooser program; its answer as it is. The wait has no end of
     * its own (a person may leave a chooser open for an hour): it ends when that program answers or leaves the bus.
     */
    private fun passOn(method: String, handle: DBusPath, appId: String, parentWindow: String, title: String, options: Map<String, Variant<*>>): Answer {
        val c = conn ?: return FAILED
        return runCatching {
            val bus = c.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
            val there = runCatching { bus.NameHasOwner(fallback) }.getOrDefault(false) || runCatching { bus.StartServiceByName(fallback, UInt32(0)); true }.getOrDefault(false)
            if (!there) return FAILED
            val gtk = c.getRemoteObject(fallback, PATH, ImplFileChooser::class.java)
            val reply = c.callMethodAsync(gtk, method, handle, appId, parentWindow, title, options)
            while (!reply.hasReply()) {
                Thread.sleep(150)
                if (!runCatching { bus.NameHasOwner(fallback) }.getOrDefault(false)) return FAILED
            }
            @Suppress("UNCHECKED_CAST") (reply.reply as? Answer) ?: FAILED
        }.getOrDefault(FAILED)
    }

    companion object {
        const val NAME = "org.freedesktop.impl.portal.desktop.eufiles"
        const val PATH = "/org/freedesktop/portal/desktop"
        const val GTK = "org.freedesktop.impl.portal.desktop.gtk"
        const val ARG = "--portal"
        private val FAILED get() = Answer(UInt32(2), emptyMap())

        /** A file as the address programs expect: `file:///home/…`, spaces and the like escaped. */
        fun uriOf(f: File): String = f.absoluteFile.toPath().toUri().toASCIIString()

        /** `current_folder` (the folder's path as bytes, a NUL at the end) as a folder that is there, else null. */
        fun folderOf(v: Any?): File? {
            val bytes = when (v) {
                is ByteArray -> v
                is List<*> -> ByteArray(v.size) { (v[it] as? Number)?.toByte() ?: 0 }
                else -> return null
            }
            val path = String(bytes, Charsets.UTF_8).trimEnd('\u0000')
            return File(path).takeIf { path.startsWith("/") && it.isDirectory }
        }

        /**
         * `filters` (`a(sa(us))`: a name, then patterns, 0 = a glob like `*.png`, 1 = a kind like `image/png`) as
         * the name endings eufiles' chooser accepts. Any filter that goes by kind, or a pattern that is not a plain
         * ending, means everything is accepted: turning a file down wrongly is worse than offering one too many.
         */
        fun acceptOf(v: Any?): List<String> {
            val out = LinkedHashSet<String>()
            for (filter in (v as? List<*>).orEmpty()) {
                val parts = (filter as? Array<*>)?.toList() ?: (filter as? List<*>) ?: return emptyList()
                for (p in (parts.getOrNull(1) as? List<*>).orEmpty()) {
                    val pair = (p as? Array<*>)?.toList() ?: (p as? List<*>) ?: return emptyList()
                    val kind = (pair.getOrNull(0) as? Number)?.toInt() ?: return emptyList()
                    val pattern = pair.getOrNull(1) as? String ?: return emptyList()
                    if (kind != 0) return emptyList()
                    if (pattern == "*" || pattern == "*.*") return emptyList()
                    if (!pattern.startsWith("*.") || pattern.drop(1).any { it == '*' || it == '?' || it == '[' || it == ';' }) return emptyList()
                    out += pattern
                }
            }
            return out.toList()
        }

        /** eufiles' own chooser as a program of its own ([PickMode]); [onProcess] is told the program, so a Close can end it. */
        fun pickWithEufiles(ask: Ask, onProcess: (Process) -> Unit): List<File>? {
            val exe = SystemFiles.installedLauncher() ?: return null
            val out = runCatching { java.nio.file.Files.createTempFile("eu-pick", ".txt").toFile() }.getOrNull() ?: return null
            try {
                val cmd = listOf(exe, PickMode.ARG) + (if (ask.multiple) listOf("--multiple") else emptyList()) + listOf("--title=${ask.title}") +
                    (if (ask.accept.isNotEmpty()) listOf("--accept=${ask.accept.joinToString(";")}") else emptyList()) +
                    listOf("--out=${out.absolutePath}") + listOfNotNull(ask.folder?.absolutePath)
                val p = runCatching { ProcessBuilder(cmd).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).withoutOurLauncher().start() }.getOrNull() ?: return null
                onProcess(p)
                return when (p.waitFor()) {
                    0 -> out.readText().split('\u0000').filter { it.startsWith("/") }.map(::File).ifEmpty { null }
                    PickMode.CANCELLED, 143, 137 -> emptyList()   // closed by the person, or ended because the asking program gave up
                    else -> null
                }
            } finally { out.delete() }
        }
    }
}

/**
 * THE SWITCH for [PortalChooser] ("Choose files for other programs", eufiles' Settings): off until the person
 * turns it on, and everything it wrote is taken away again when it is turned off. On, three small files in the
 * person's own folders, nothing of the system's:
 *
 *  1. `~/.local/share/xdg-desktop-portal/portals/eufiles.portal`: tells the desktop's service that eufiles can
 *     draw the file chooser;
 *  2. `~/.local/share/dbus-1/services/org.freedesktop.impl.portal.desktop.eufiles.service`: lets the session bus
 *     start `eufiles --portal` for a call;
 *  3. one line in `~/.config/xdg-desktop-portal/portals.conf`, `org.freedesktop.impl.portal.FileChooser=eufiles`
 *     under `[preferred]`: the person's choice of chooser. Every other line of that file stays; what the line said
 *     before is kept and put back.
 *
 * The desktop's service reads these when it starts, so the change counts from the next login. Nothing of the
 * person's session is restarted for it.
 */
class ChooserRole(
    private val configDir: File = File(com.eumeter.desk.XdgPaths.config, "eufiles"),
    private val dataHome: File = com.eumeter.desk.XdgPaths.data,
    private val configHome: File = com.eumeter.desk.XdgPaths.config,
    private val launcher: () -> String? = SystemFiles::installedLauncher,
    private val reloadBus: () -> Unit = {},
) : SystemRole {
    private val stateFile get() = File(configDir, "chooser-role.json")
    val portalFile get() = File(dataHome, "xdg-desktop-portal/portals/eufiles.portal")
    val serviceFile get() = File(dataHome, "dbus-1/services/${PortalChooser.NAME}.service")
    val portalsConf get() = File(configHome, "xdg-desktop-portal/portals.conf")

    override val on: Boolean get() = runCatching { JSONObject(stateFile.readText()).optBoolean("on") }.getOrDefault(false)

    override fun turn(on: Boolean): String = synchronized(this) { if (on) turnOn() else turnOff() }

    private fun turnOn(): String {
        val exe = launcher() ?: return "eufiles isn't installed on this computer (only this copy runs), so other programs can't be given its chooser."
        return runCatching {
            val was = runCatching { JSONObject(stateFile.readText()) }.getOrNull()
            // what the person's file said before eufiles (never eufiles itself), and whether the file was theirs at all
            val before = preferred().takeIf { it != null && it != VALUE } ?: was?.optString("before")?.takeIf { it.isNotEmpty() }
            val made = if (was?.optBoolean("on") == true) was.optBoolean("made") else !portalsConf.exists()
            configDir.mkdirs()
            SafeFile.write(stateFile, JSONObject().put("on", true).put("before", before ?: "").put("made", made).toString(2).toByteArray())
            portalFile.parentFile.mkdirs()
            SafeFile.writeText(portalFile, "[portal]\nDBusName=${PortalChooser.NAME}\nInterfaces=$KEY;\n")
            serviceFile.parentFile.mkdirs()
            SafeFile.writeText(serviceFile, "[D-BUS Service]\nName=${PortalChooser.NAME}\nExec=$exe ${PortalChooser.ARG}\n")
            setPreferred(VALUE)
            reloadBus()
            "From the next time you log in, programs that ask the desktop for a file to open or attach choose it in eufiles. A folder, or where to save, is still asked by the desktop's own chooser."
        }.getOrElse { turnOff(); "eufiles could not be made the chooser: ${it.message ?: it.javaClass.simpleName}. Nothing was changed." }
    }

    private fun turnOff(): String {
        val was = runCatching { JSONObject(stateFile.readText()) }.getOrNull()
        val before = was?.optString("before").orEmpty()
        runCatching {
            if (preferred() == VALUE) setPreferred(before.ifEmpty { null })
            // a file that was made only for this line, and holds nothing else now, goes with it
            if (was?.optBoolean("made") == true && portalsConf.isFile && portalsConf.readLines().all { it.isBlank() || it.trim() == "[preferred]" }) portalsConf.delete()
        }
        portalFile.delete(); serviceFile.delete()
        configDir.mkdirs()
        runCatching { SafeFile.write(stateFile, JSONObject().put("on", false).toString(2).toByteArray()) }
        reloadBus()
        return "Other programs get the desktop's own file chooser again, from the next time you log in."
    }

    /** What the person's portals.conf names for the file chooser, or null. */
    fun preferred(): String? = com.eumeter.desk.DesktopApps.readIni(portalsConf)["preferred"]?.get(KEY)?.takeIf { it.isNotBlank() }

    /** The one line under `[preferred]` set to [value], or taken out (null); every other line as it was. */
    private fun setPreferred(value: String?) {
        val lines = if (portalsConf.isFile) portalsConf.readLines() else emptyList()
        val out = ArrayList<String>()
        var inPreferred = false
        var at = -1
        for (raw in lines) {
            val line = raw.trim()
            if (line.startsWith("[") && line.endsWith("]")) { inPreferred = line == "[preferred]"; out += raw; if (inPreferred && at < 0) at = out.size; continue }
            if (inPreferred && line.substringBefore('=').trim() == KEY && '=' in line) continue
            out += raw
        }
        if (value != null) {
            if (at < 0) { if (out.isNotEmpty() && out.last().isNotBlank()) out += ""; out += "[preferred]"; at = out.size }
            out.add(at, "$KEY=$value")
        }
        if (out == lines) return
        portalsConf.parentFile.mkdirs()
        SafeFile.writeText(portalsConf, out.joinToString("\n", postfix = "\n"))
    }

    companion object {
        const val KEY = "org.freedesktop.impl.portal.FileChooser"
        /** The portal file's name without its ending, as portals.conf names a chooser program. */
        const val VALUE = "eufiles"
    }
}

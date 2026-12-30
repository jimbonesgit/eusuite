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
 *    chooser program this desktop had before ([fallbacks], the first that answers), and its answer is handed back.
 *    So is a file ask when eufiles' chooser cannot start, or when the switch is off;
 *  - it ends by itself once nothing has been asked for [idleMs] (close means close: nothing of eufiles' stays
 *    running with no window).
 *
 * Off unless the person turns it on ([ChooserRole]).
 */
class PortalChooser(
    private val busAddress: String? = null,
    /** eufiles' chooser: the files chosen, empty when its window was closed, null when it could not be started. */
    private val choose: (Ask, onProcess: (Process) -> Unit) -> List<File>? = ::pickWithEufiles,
    /** The names on the bus of the desktop's own chooser programs, in order: asked what eufiles cannot. */
    private val fallbacks: List<String> = listOf(GTK),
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
                // "writable": a sandboxed program (a Flatpak) may write to what it was given, and so save it. GNOME's and
                // GTK's choosers always say it: true, unless the person picks "read-only" in them, a choice eufiles' chooser
                // does not have; the ask has no word for it. (Left out, xdg-desktop-portal 1.21.1 lets it write as well.)
                else -> Answer(UInt32(0), mapOf("uris" to Variant(chosen.map(::uriOf), "as"), "writable" to Variant(true)))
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
     * One that is not there, or could not show its chooser, leaves the ask to the next.
     */
    private fun passOn(method: String, handle: DBusPath, appId: String, parentWindow: String, title: String, options: Map<String, Variant<*>>): Answer {
        val c = conn ?: return FAILED
        val bus = runCatching { c.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java) }.getOrNull() ?: return FAILED
        var closed = false
        for (name in fallbacks) {
            val there = runCatching { bus.NameHasOwner(name) }.getOrDefault(false) || runCatching { bus.StartServiceByName(name, UInt32(0)); true }.getOrDefault(false)
            if (!there) continue
            val closer = closeable(handle) { closed = true; runCatching { c.getRemoteObject(name, handle.path, ImplRequest::class.java).Close() } }
            val answer = try {
                runCatching {
                    val reply = c.callMethodAsync(c.getRemoteObject(name, PATH, ImplFileChooser::class.java), method, handle, appId, parentWindow, title, options)
                    while (!reply.hasReply() && runCatching { bus.NameHasOwner(name) }.getOrDefault(false)) Thread.sleep(150)
                    @Suppress("UNCHECKED_CAST") if (reply.hasReply()) reply.reply as? Answer else null
                }.getOrNull()
            } finally { closer() }
            if (answer != null && (closed || answer.response.toInt() != 2)) return answer
            if (closed) break
        }
        return FAILED
    }

    companion object {
        const val NAME = "org.freedesktop.impl.portal.desktop.eufiles"
        const val PATH = "/org/freedesktop/portal/desktop"
        const val GTK = "org.freedesktop.impl.portal.desktop.gtk"
        const val ARG = "--portal"

        /** For `eufiles --portal`: as the person's switch says. Off (the desktop's service may name eufiles until the next login), everything is passed on. */
        fun asSwitched(role: ChooserRole = ChooserRole()): PortalChooser =
            PortalChooser(choose = { ask, onProcess -> if (role.on) pickWithEufiles(ask, onProcess) else null }, fallbacks = role.others())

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
 * turns it on.
 *
 * What says that eufiles CAN draw the chooser, and how the bus starts it, are two files of eufiles' own package
 * (`eufiles-desktop/package/usr/share`), so they go when eufiles goes. The switch writes ONE LINE of the person's own:
 * `org.freedesktop.impl.portal.FileChooser=eufiles;<what the desktop had before>`. The service takes the first of the
 * list that is there, so with eufiles removed the next one answers.
 *
 * THE FILE IT STANDS IN. Version 1.21.1 of the service reads one file in every folder, the person's first, and goes on
 * to the system's for what the person's does not say (seen in its -v output, 2026-12-29). portals.conf(5) does not
 * promise that it goes on, and a service that stops at the first file would lose the rest (GNOME's says who keeps
 * secrets). So the file we make says all that the system's says, and is right either way.
 *  - The first it reads is the person's own: the line is set there, every other line stays.
 *  - It is the system's: a copy of it, with the line, is made in the person's folder under the same name, which only
 *    that desktop reads (`gnome-portals.conf`).
 * Turned off, the line says what it said before, and a file made for it is deleted.
 *
 * The service reads this when it starts, so it counts from the next login. Nothing of the session is restarted.
 */
class ChooserRole(
    private val configDir: File = File(com.eumeter.desk.XdgPaths.config, "eufiles"),
    private val configHome: File = com.eumeter.desk.XdgPaths.config,
    private val dataHome: File = com.eumeter.desk.XdgPaths.data,
    private val launcher: () -> String? = SystemFiles::installedLauncher,
    private val env: (String) -> String? = System::getenv,
    private val etc: File = File("/etc"),
    private val share: File = File("/usr/share"),
) : SystemRole {
    private val stateFile get() = File(configDir, "chooser-role.json")
    private fun state(): JSONObject? = runCatching { JSONObject(stateFile.readText()) }.getOrNull()

    override val on: Boolean get() = state()?.optBoolean("on") == true

    override fun turn(on: Boolean): String = synchronized(this) { if (on) turnOn() else turnOff() }

    private fun dirs(name: String, otherwise: List<File>) = env(name)?.split(':')?.filter { it.startsWith("/") }?.map(::File)?.ifEmpty { null } ?: otherwise
    private val dataDirs get() = listOf(dataHome) + dirs("XDG_DATA_DIRS", listOf(File("/usr/local/share"), share)) + share
    private val desktops get() = env("XDG_CURRENT_DESKTOP").orEmpty().split(':').filter { it.isNotBlank() }.map { it.lowercase() }
    private val ownFolder get() = File(configHome, "xdg-desktop-portal")

    /** The portals.conf files the desktop's service reads, looked for where and in the order it does: one in each folder. */
    private fun read(): List<File> = (listOf(configHome) + dirs("XDG_CONFIG_DIRS", listOf(File(etc, "xdg"))) + etc + dataDirs).distinct().mapNotNull { d ->
        (desktops.map { "$it-portals.conf" } + "portals.conf").map { File(d, "xdg-desktop-portal/$it") }.firstOrNull { it.isFile }
    }

    private fun turnOn(): String {
        launcher() ?: return "eufiles isn't installed on this computer (only this copy runs), so other programs can't be given its chooser."
        if (dataDirs.none { File(it, "xdg-desktop-portal/portals/$VALUE.portal").isFile }) return "This eufiles was installed without the part that lets other programs ask it. Nothing was changed."
        val files = read(); val now = files.firstOrNull()
        if (desktops.isEmpty() && now == null) return "eufiles can't tell which desktop this is, so other programs keep its own chooser. Nothing was changed."
        val said = now?.let(::preferred).orEmpty()
        // what the desktop asks today, eufiles never counted; where nothing says it, whichever program is there
        val others = files.map(::preferred).flatMap { names(it[KEY] ?: it["default"]) }.distinct().ifEmpty { listOf("*") }
        val was = state()?.takeIf { it.optBoolean("on") && it.optString("file") == now?.path }
        val theirs = now != null && now.parentFile == ownFolder
        val file = if (theirs) now!! else File(ownFolder, now?.name?.takeIf { it != "portals.conf" } ?: ((desktops.firstOrNull()?.let { "$it-" } ?: "") + "portals.conf"))
        return runCatching {
            val lines = now?.readLines().orEmpty()
            val text = (if (theirs) "" else "# Made by eufiles: ${now?.path ?: "no file was there"}, with eufiles first for choosing files. Its switch takes this away.\n") +
                withLine(lines, (listOf(VALUE) + others).joinToString(";", postfix = ";"))
            configDir.mkdirs(); ownFolder.mkdirs()
            SafeFile.write(stateFile, JSONObject().put("on", true).put("file", file.path).put("others", others.joinToString(";"))
                .put("before", if (was != null) was.optString("before") else said[KEY].orEmpty())
                .put("made", if (was != null) was.optString("made") else if (theirs) "" else text).toString(2).toByteArray())
            SafeFile.writeText(file, text)
            "From the next time you log in, programs that ask the desktop for a file to open or attach choose it in eufiles. A folder, or where to save, is still asked by the desktop's own chooser."
        }.getOrElse { turnOff(); "eufiles could not be made the chooser: ${it.message ?: it.javaClass.simpleName}. Nothing was changed." }
    }

    private fun turnOff(): String {
        val was = state()
        was?.optString("file")?.takeIf { it.isNotEmpty() }?.let(::File)?.takeIf { it.isFile }?.let { file ->
            runCatching {
                // made for the line and untouched since: gone with it. Else only the line, and only while it names eufiles
                if (file.readText() == was.optString("made")) file.delete()
                else if (VALUE in preferred(file)[KEY].orEmpty().split(';').map { it.trim() }) SafeFile.writeText(file, withLine(file.readLines(), was.optString("before").ifEmpty { null }))
            }
        }
        configDir.mkdirs()
        runCatching { SafeFile.write(stateFile, JSONObject().put("on", false).put("others", was?.optString("others").orEmpty()).toString(2).toByteArray()) }
        return "Other programs get the desktop's own file chooser again."
    }

    private fun names(list: String?) = list.orEmpty().split(';').map { it.trim() }.filter { it.isNotEmpty() && it != VALUE }
    private fun preferred(file: File): Map<String, String> = com.eumeter.desk.DesktopApps.readIni(file)["preferred"].orEmpty()

    /** The bus names of the desktop's own chooser programs, in the order it had them ([PortalChooser] passes on to these); GTK's last, as the service itself does. */
    fun others(): List<String> {
        fun busName(portal: File): String? = com.eumeter.desk.DesktopApps.readIni(portal)["portal"]?.takeIf { KEY in it["Interfaces"].orEmpty().split(';') }?.get("DBusName")
        val folders = dataDirs.map { File(it, "xdg-desktop-portal/portals") }
        return (names(state()?.optString("others")).flatMap { name ->
            if (name == "*") folders.flatMap { it.listFiles { f -> f.name.endsWith(".portal") }.orEmpty().sortedBy { f -> f.name } }.mapNotNull(::busName)
            else listOfNotNull(folders.map { File(it, "$name.portal") }.firstOrNull { it.isFile }?.let(::busName))
        } + PortalChooser.GTK).distinct() - PortalChooser.NAME
    }

    /** [lines] with the one line under `[preferred]` set to [value], or taken out (null); every other line as it was. */
    private fun withLine(lines: List<String>, value: String?): String {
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
        return out.joinToString("\n", postfix = "\n")
    }

    companion object {
        const val KEY = "org.freedesktop.impl.portal.FileChooser"
        /** The portal file's name without its ending, as portals.conf names a chooser program. */
        const val VALUE = "eufiles"
    }
}

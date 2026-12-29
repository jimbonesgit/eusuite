package com.eumeter.desk

import java.io.File

/**
 * THE APPS THIS COMPUTER HAS FOR A KIND OF FILE, read the way the desktop
 * itself reads them (freedesktop "Desktop Entry" and "Association between
 * MIME types and applications" specs): every `.desktop` file under
 * `$XDG_DATA_HOME/applications` and each `$XDG_DATA_DIRS/…/applications`
 * (snap's /var/lib/snapd/desktop and flatpak's exports included), their
 * `MimeType=` lines, and the person's choices in the `mimeapps.list` files
 * (defaults, added and removed associations).
 *
 * For eufiles desktop's "Open with…" (2026-11-21): a real chooser, the
 * person's default first. Family apps are listed like any other app, never
 * put first or forced (Jim, 2026-11-20: "every time we let the users
 * choose, dont force").
 *
 * The roots are passed in, so tests read fixture folders only; [system]
 * gives this computer's.
 */
class DesktopApps(
    private val dataHome: File,
    private val dataDirs: List<File>,
    private val configHome: File,
    private val configDirs: List<File> = emptyList(),
    /** `$XDG_CURRENT_DESKTOP`, split on ':' ("ubuntu", "GNOME"). */
    private val desktops: List<String> = emptyList(),
    /** Where TryExec / bare commands are looked for ($PATH). */
    private val pathDirs: List<File> = emptyList(),
    /** "en_GB.UTF-8"-style locale, for `Name[en_GB]`. */
    private val locale: String? = null,
    /** Runs the desktop's own tool for a default ([setDefault]); true when it ended well. The tests' stand-in. */
    private val run: (List<String>) -> Boolean = ::runTool,
) {
    /** One application as its desktop entry describes it. */
    data class App(
        /** The desktop-file id ("org.gnome.TextEditor.desktop"; a subfolder's '/' becomes '-'). */
        val id: String,
        val name: String,
        val exec: String,
        val mimeTypes: List<String>,
        val file: File,
        val terminal: Boolean = false,
        val workDir: String? = null,
        val icon: String? = null,
        val comment: String? = null,
        val noDisplay: Boolean = false,
    ) {
        /** Its Exec line takes a file or a link (%f %F %u %U). */
        val takesFiles: Boolean get() = Regex("%[fFuU]").containsMatchIn(exec)
    }

    /** What "Open with…" offers for a type: the apps for it (default first), and every other app that takes files. */
    data class Choice(val mime: String, val default: App?, val forType: List<App>, val others: List<App>)

    /** The application folders, highest precedence first. */
    fun applicationDirs(): List<File> = (listOf(dataHome) + dataDirs).map { File(it, "applications") }.distinctBy { it.absolutePath }

    /** Every installed, valid application, by id (the first folder holding an id wins; Hidden=true removes it). */
    fun installed(): Map<String, App> {
        val out = LinkedHashMap<String, App>()
        val seen = HashSet<String>()
        for (dir in applicationDirs()) {
            if (!dir.isDirectory) continue
            dir.walkTopDown().maxDepth(4).filter { it.isFile && it.name.endsWith(".desktop") }.sortedBy { it.path }.forEach { f ->
                val id = f.relativeTo(dir).path.replace(File.separatorChar, '-')
                if (!seen.add(id)) return@forEach
                parse(id, f)?.let { out[id] = it }
            }
        }
        return out
    }

    /** The apps for [mime] and the rest, as the chooser shows them. */
    fun choiceFor(mime: String): Choice {
        val apps = installed()
        val lists = mimeLists()
        val types = typesFor(mime)
        val default = types.firstNotNullOfOrNull { t -> lists.defaults[t]?.firstNotNullOfOrNull { apps[it] } }
        val picked = LinkedHashSet<String>()
        default?.let { picked += it.id }
        for (t in types) {
            lists.added[t].orEmpty().filter { it in apps }.forEach { picked += it }
            apps.values.filter { a -> !a.noDisplay && a.mimeTypes.any { matches(it, t) } && a.id !in lists.removed[t].orEmpty() }
                .sortedBy { it.name.lowercase() }.forEach { picked += it.id }
        }
        val forType = picked.mapNotNull { apps[it] }
        val others = apps.values.filter { it.id !in picked && !it.noDisplay && it.takesFiles }.sortedBy { it.name.lowercase() }
        return Choice(mime, default, forType, others)
    }

    /** [mime] and the types it is a kind of (every text/… is also text/plain), most exact first. */
    fun typesFor(mime: String): List<String> {
        val m = mime.lowercase().trim()
        return buildList {
            add(m)
            if (m.startsWith("text/") && m != "text/plain") add("text/plain")
        }
    }

    private fun matches(declared: String, type: String): Boolean {
        val d = declared.lowercase()
        return d == type || (d.endsWith("/*") && type.startsWith(d.dropLast(1)))
    }

    // ── mimeapps.list ──

    class MimeLists(
        val defaults: Map<String, List<String>>,
        val added: Map<String, List<String>>,
        val removed: Map<String, Set<String>>,
    )

    /** The mimeapps.list files, highest precedence first (spec: config, then data; desktop-specific before plain). */
    fun mimeappsFiles(): List<File> {
        val names = desktops.map { it.lowercase() + "-mimeapps.list" } + "mimeapps.list"
        val dirs = listOf(configHome) + configDirs + File(dataHome, "applications") + dataDirs.map { File(it, "applications") }
        return dirs.flatMap { d -> names.map { File(d, it) } }.distinctBy { it.absolutePath }
    }

    /**
     * The person's choices merged. Defaults: the first file naming one wins.
     * Added: gathered in precedence order. Removed: a file's removals hide
     * what lower files (and the apps' own MimeType= lines) add, but not what
     * it or a higher file adds.
     */
    fun mimeLists(): MimeLists {
        val defaults = LinkedHashMap<String, MutableList<String>>()
        val added = LinkedHashMap<String, MutableList<String>>()
        val blocked = HashMap<String, MutableSet<String>>()
        for (f in mimeappsFiles()) {
            if (!f.isFile) continue
            val groups = readIni(f)
            groups["Default Applications"]?.forEach { (type, v) ->
                defaults.getOrPut(type.lowercase()) { mutableListOf() }.addAll(list(v))
            }
            groups["Added Associations"]?.forEach { (type, v) ->
                val t = type.lowercase()
                val into = added.getOrPut(t) { mutableListOf() }
                list(v).forEach { id -> if (id !in blocked[t].orEmpty() && id !in into) into += id }
            }
            groups["Removed Associations"]?.forEach { (type, v) ->
                blocked.getOrPut(type.lowercase()) { mutableSetOf() }.addAll(list(v))
            }
        }
        return MimeLists(defaults, added, blocked)
    }

    private fun list(v: String) = v.split(';').map { it.trim() }.filter { it.isNotEmpty() }

    // ── the person's default for a kind (Jim, 2026-12-27: "open with menu needs to have switch to make it the
    // default or just once") ──

    /** The person's own mimeapps.list, where a default is kept. */
    val personsList: File get() = File(configHome, "mimeapps.list")

    /** The app the PERSON chose for exactly [mime] (their own mimeapps.list), or null: the computer's own choice then stands. */
    fun personsDefault(mime: String): App? {
        val ids = readIni(personsList)["Default Applications"]?.entries?.firstOrNull { it.key.equals(mime.trim(), ignoreCase = true) }?.value?.let(::list).orEmpty()
        if (ids.isEmpty()) return null
        val apps = installed()
        return ids.firstNotNullOfOrNull { apps[it] }
    }

    /**
     * [app] opens [mime] from now on, for every program: written the way the desktop itself keeps it, by its own
     * tool (`gio mime`, else `xdg-mime default`), into the person's mimeapps.list. Fails with words when it did not take.
     */
    fun setDefault(mime: String, app: App): Result<Unit> = runCatching {
        val m = mime.lowercase().trim()
        fun took() = personsDefault(m)?.id == app.id
        val kept = (run(listOf("gio", "mime", m, app.id)) && took()) || (run(listOf("xdg-mime", "default", app.id, m)) && took())
        check(kept) { "The computer didn't keep ${app.name} as the default." }
    }

    // ── desktop entries ──

    /** One desktop file, or null when it isn't a shown application here (Hidden, not for this desktop, its TryExec missing). */
    fun parse(id: String, f: File): App? {
        val e = readIni(f)["Desktop Entry"] ?: return null
        if (e["Type"] != "Application") return null
        if (e["Hidden"].bool()) return null
        val exec = e["Exec"]?.takeIf { it.isNotBlank() } ?: return null
        val only = e["OnlyShowIn"]?.let(::list)
        val not = e["NotShowIn"]?.let(::list)
        val here = desktops.map { it.lowercase() }
        if (only != null && only.none { it.lowercase() in here }) return null
        if (not != null && not.any { it.lowercase() in here }) return null
        e["TryExec"]?.takeIf { it.isNotBlank() }?.let { if (!onPath(it)) return null }
        return App(
            id = id,
            name = localized(e, "Name") ?: id.removeSuffix(".desktop"),
            exec = exec,
            mimeTypes = e["MimeType"]?.let(::list).orEmpty().map { it.lowercase() },
            file = f,
            terminal = e["Terminal"].bool(),
            workDir = e["Path"]?.takeIf { it.isNotBlank() },
            icon = e["Icon"]?.takeIf { it.isNotBlank() },
            comment = localized(e, "GenericName") ?: localized(e, "Comment"),
            noDisplay = e["NoDisplay"].bool(),
        )
    }

    private fun String?.bool() = this?.trim() == "true"

    private fun localized(e: Map<String, String>, key: String): String? {
        val loc = locale?.substringBefore('.')?.substringBefore('@')
        val tries = buildList {
            if (loc != null) { add("$key[$loc]"); add("$key[${loc.substringBefore('_')}]") }
            add(key)
        }
        return tries.firstNotNullOfOrNull { e[it]?.takeIf { v -> v.isNotBlank() } }
    }

    private fun onPath(cmd: String): Boolean =
        if (cmd.contains('/')) File(cmd).canExecute() else pathDirs.any { File(it, cmd).canExecute() }

    /** The command that opens [file] with [app]: its Exec line, field codes filled, no shell. */
    fun commandFor(app: App, file: File): List<String> = expandExec(app, listOf(file))

    /**
     * Open [file] with [app]. An app that runs in a terminal (Terminal=true)
     * goes through `gio launch`, which knows the desktop's terminal; every
     * other app runs its own Exec line directly — no shell, its Path= as the
     * working folder, its output discarded (a full pipe must never stall it).
     */
    fun launch(app: App, file: File): Result<Unit> = runCatching {
        val cmd = if (app.terminal) {
            check(onPath("gio")) { "${app.name} runs in a terminal, and this computer has no 'gio' to start one." }
            listOf("gio", "launch", app.file.absolutePath, file.absolutePath)
        } else commandFor(app, file)
        val pb = ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).withoutOurLauncher()
        app.workDir?.let { File(it) }?.takeIf { it.isDirectory }?.let { pb.directory(it) }
        pb.start()
        Unit
    }

    companion object {
        /** One of the desktop's own tools, run quietly (its words go nowhere); false when it is not there or says no. */
        fun runTool(cmd: List<String>): Boolean = runCatching {
            val p = ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            if (!p.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) { p.destroyForcibly(); false } else p.exitValue() == 0
        }.getOrDefault(false)

        /** This computer's: the XDG variables, with snap's and flatpak's folders added when the session didn't list them. */
        fun system(): DesktopApps {
            fun env(n: String) = System.getenv(n)?.takeIf { it.isNotBlank() }
            val home = System.getProperty("user.home")
            val dataHome = File(env("XDG_DATA_HOME") ?: "$home/.local/share")
            val dataDirs = ((env("XDG_DATA_DIRS") ?: "/usr/local/share:/usr/share").split(':').filter { it.isNotBlank() } +
                listOf("$home/.local/share/flatpak/exports/share", "/var/lib/flatpak/exports/share", "/var/lib/snapd/desktop"))
                .map { File(it.trimEnd('/').ifEmpty { "/" }) }.distinctBy { it.absolutePath }
            return DesktopApps(
                dataHome = dataHome,
                dataDirs = dataDirs,
                configHome = File(env("XDG_CONFIG_HOME") ?: "$home/.config"),
                configDirs = (env("XDG_CONFIG_DIRS") ?: "/etc/xdg").split(':').filter { it.isNotBlank() }.map(::File),
                desktops = env("XDG_CURRENT_DESKTOP")?.split(':')?.filter { it.isNotBlank() }.orEmpty(),
                pathDirs = env("PATH")?.split(':')?.filter { it.isNotBlank() }?.map(::File).orEmpty(),
                locale = env("LC_ALL") ?: env("LC_MESSAGES") ?: env("LANG"),
            )
        }

        /**
         * An ini-style file as group → key → value, values unescaped
         * (\s \n \t \r \\). The first of a repeated key wins; comments and
         * blank lines are skipped.
         */
        fun readIni(f: File): Map<String, Map<String, String>> {
            val out = LinkedHashMap<String, LinkedHashMap<String, String>>()
            var group: LinkedHashMap<String, String>? = null
            runCatching { f.readLines() }.getOrDefault(emptyList()).forEach { raw ->
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) return@forEach
                if (line.startsWith("[") && line.endsWith("]")) {
                    group = out.getOrPut(line.substring(1, line.length - 1)) { LinkedHashMap() }
                    return@forEach
                }
                val eq = line.indexOf('=')
                if (eq <= 0) return@forEach
                val k = line.substring(0, eq).trim()
                group?.putIfAbsent(k, unescape(line.substring(eq + 1).trim()))
            }
            return out
        }

        private fun unescape(v: String): String {
            if ('\\' !in v) return v
            val sb = StringBuilder()
            var i = 0
            while (i < v.length) {
                val c = v[i]
                if (c == '\\' && i + 1 < v.length) {
                    when (val n = v[i + 1]) {
                        's' -> sb.append(' '); 'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                        '\\' -> sb.append('\\')
                        // ';' stays escaped: list values are split on bare ';' later (rare in practice)
                        else -> sb.append('\\').append(n)
                    }
                    i += 2
                } else { sb.append(c); i++ }
            }
            return sb.toString()
        }

        /**
         * The Exec line split into arguments (spec: double quotes group,
         * and inside them \" \` \$ \\ are escapes), then the field codes
         * filled: %f / %F the file path(s), %u / %U file:// links, %i the
         * icon (`--icon name`), %c the name, %k the desktop file, %% a
         * percent; the deprecated %d %D %n %N %v %m drop out. A line with no
         * file code gets the file added at the end, as GLib does.
         */
        fun expandExec(app: App, files: List<File>): List<String> {
            val out = ArrayList<String>()
            var gave = false
            val paths = files.map { it.absolutePath }
            val uris = files.map { it.absoluteFile.toPath().toUri().toASCIIString() }
            for (arg in splitExec(app.exec)) {
                when (arg) {
                    "%F" -> { out += paths; gave = true; continue }
                    "%U" -> { out += uris; gave = true; continue }
                    "%f" -> { paths.firstOrNull()?.let { out += it }; gave = true; continue }
                    "%u" -> { uris.firstOrNull()?.let { out += it }; gave = true; continue }
                    "%i" -> { app.icon?.let { out += "--icon"; out += it }; continue }
                }
                val sb = StringBuilder()
                var i = 0
                while (i < arg.length) {
                    val c = arg[i]
                    if (c == '%' && i + 1 < arg.length) {
                        when (arg[i + 1]) {
                            '%' -> sb.append('%')
                            'f', 'F' -> { paths.firstOrNull()?.let(sb::append); gave = true }
                            'u', 'U' -> { uris.firstOrNull()?.let(sb::append); gave = true }
                            'c' -> sb.append(app.name)
                            'k' -> sb.append(app.file.absolutePath)
                            else -> {} // %i inside a word, %d %D %n %N %v %m: dropped
                        }
                        i += 2
                    } else { sb.append(c); i++ }
                }
                if (sb.isNotEmpty() || arg.isEmpty()) out += sb.toString()
            }
            if (!gave) out += paths
            return out
        }

        /** The Exec line's words, quoting as the spec has it. */
        fun splitExec(exec: String): List<String> {
            val out = ArrayList<String>()
            val cur = StringBuilder()
            var inQuote = false
            var has = false
            var i = 0
            while (i < exec.length) {
                val c = exec[i]
                when {
                    inQuote && c == '\\' && i + 1 < exec.length && exec[i + 1] in "\"`$\\" -> { cur.append(exec[i + 1]); i += 2; continue }
                    c == '"' -> { inQuote = !inQuote; has = true }
                    !inQuote && c.isWhitespace() -> { if (has || cur.isNotEmpty()) { out += cur.toString(); cur.clear(); has = false } }
                    else -> cur.append(c)
                }
                i++
            }
            if (has || cur.isNotEmpty()) out += cur.toString()
            return out
        }
    }
}

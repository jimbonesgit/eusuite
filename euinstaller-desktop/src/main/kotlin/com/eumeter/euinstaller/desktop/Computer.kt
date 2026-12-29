package com.eumeter.euinstaller.desktop

import com.eumeter.common.SafeFile
import com.eumeter.desk.FamilyOpen
import com.eumeter.desk.FamilyQuit
import com.eumeter.desk.XdgPaths
import com.eumeter.desk.withoutOurLauncher
import com.eumeter.euinstaller.core.Channel
import com.eumeter.euinstaller.core.DeskBuild
import com.eumeter.euinstaller.core.Family
import com.eumeter.euinstaller.core.FamilyIndex
import com.eumeter.euinstaller.core.IndexReader
import com.eumeter.euinstaller.core.Installed
import com.eumeter.euinstaller.core.Kind
import com.eumeter.euinstaller.core.StoreShelf
import com.eumeter.euinstaller.core.decide
import com.eumeter.euinstaller.core.offered
import com.eumeter.euinstaller.shared.EARLY_NONE
import com.eumeter.euinstaller.shared.Item
import com.eumeter.euinstaller.shared.StoreUi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/** Where things are on this computer. The tests point them at a throwaway folder; nothing else does. */
class Places(
    /** The update helper's folder (eu-apply-updates), which anyone may read. */
    val state: File = File("/var/lib/eu-updates"),
    val config: File = File(XdgPaths.config, "euinstaller"),
    val cache: File = File(System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.cache"), "euinstaller"),
    val indexUrl: String = Family.INDEX_URL,
    val earlyUrl: String = Family.EARLY_URL,
    val key: String = Family.INDEX_KEY,
    /** What runs the helper as root, after the system's own password question. */
    val asRoot: List<String> = listOf("pkexec", "/usr/lib/euinstaller/do"),
    val home: File = File(System.getProperty("user.home")),
    /** "package state version" lines of what dpkg has, and when each was put on. */
    val packages: () -> String = { run("dpkg-query", "-W", "-f", "\${Package} \${db:Status-Status} \${Version}\n", "eu*") },
    val since: (String) -> Long = { File("/var/lib/dpkg/info/$it.list").lastModified() },
    val arch: String = run("dpkg", "--print-architecture").trim().ifEmpty { "amd64" },
    val get: (url: String, most: Long) -> ByteArray = ::fetch,
    /** A family program running for this person, as it says of itself on its socket (eu-desk FamilyQuit); null: none answers. */
    val running: (pkg: String) -> FamilyQuit.Running? = { FamilyQuit.running(it) },
    /** Asks it to quit by its own Quit and waits for it to be gone. Never a kill. */
    val quit: (pkg: String) -> FamilyQuit.Asked = { FamilyQuit.ask(it) },
    /** What is left of [pkg] frozen in its exit is ended (eu-desk EndSure: only this account's, its leaving work done); how many. */
    val clear: (pkg: String) -> Int = { com.eumeter.desk.EndSure.clearLeftovers(it) },
    /** euinstaller's own update: something outside it waits for the update and opens it again ([Computer.reopenAfter]), then it quits. */
    val reopen: (state: File) -> Boolean = { Computer.reopenAfter(it) },
    val quitSelf: () -> Unit = { FamilyQuit.way?.invoke() },
    /** How long [Computer.close] follows the helper putting the update on once the app has gone. */
    val followMs: Long = 20_000,
    /** What the app [pkg] wrote into the desktop's own settings is taken out again (eu-desk Leaves); what could not be, in words. */
    val leaves: (pkg: String) -> List<String> = { com.eumeter.desk.Leaves.undo(it) },
)

private fun run(vararg cmd: String): String = runCatching {
    ProcessBuilder(*cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start().run { inputStream.bufferedReader().readText().also { waitFor() } }
}.getOrDefault("")

/** [url]'s bytes, https only, at most [most]. */
fun fetch(url: String, most: Long): ByteArray {
    if (!url.startsWith("https://")) throw IOException("not an https address: $url")
    val c = URI(url).toURL().openConnection() as HttpURLConnection
    c.connectTimeout = 30_000; c.readTimeout = 60_000; c.setRequestProperty("User-Agent", "euinstaller")
    try {
        if (c.responseCode == 404) throw NotThere()
        if (c.responseCode != 200) throw IOException("the server answered ${c.responseCode}")
        return c.inputStream.use { it.readNBytes((most + 1).toInt()) }.also { if (it.size > most) throw IOException("$url is too large") }
    } finally { c.disconnect() }
}
class NotThere : IOException("the server answered 404")

/** eushell is no app with a page: GNOME's part of the family. Its name and line, where the list names it. */
private const val EUSHELL_LINE = "GNOME's part of the family: any window can be a tab of any eu window"
/** Put on in the person's own folder when they came from the source (install-desktop.sh), not as a package. */
private val LAYERS = setOf("eubrowser", "eumail", "eutube")

/**
 * THE COMPUTER'S SIDE OF THE STORE. It reads the same signed list as the phone, says what this computer has of it by the
 * same rule as the helper (eu-apply-updates `fetch`), and asks the helper to put things on. It installs nothing itself:
 * the helper reads the list again, as root, and checks every file again.
 */
class Computer(private val at: Places = Places()) {
    val ui = MutableStateFlow(StoreUi(canUnqueue = false))
    private val kept = File(at.config, "state.json")
    private val shelf = StoreShelf(File(at.cache, "store"), at.get)
    @Volatile private var index: FamilyIndex? = null
    private val sums = HashMap<String, Pair<Long, String>>()

    private fun memory() = runCatching { JSONObject(kept.readText()) }.getOrDefault(JSONObject())
    private fun remember(put: JSONObject.() -> Unit) { runCatching { at.config.mkdirs(); SafeFile.writeText(kept, memory().apply(put).toString()) } }

    fun picture(p: com.eumeter.euinstaller.core.Picture): ByteArray? = index?.let { shelf.picture(it.base, p) }

    private val keptList = com.eumeter.euinstaller.core.KeptList(at.config)
    private val keptEarly = com.eumeter.euinstaller.core.KeptList(at.config, Channel.EARLY)
    /** The early list last believed, while "Try early builds" is on. */
    private fun earlyNow(): FamilyIndex? = if (early()) keptEarly.read(at.key) else null
    /** The time of the last list of this kind believed, by the window or by the helper. */
    private fun last(word: String, helper: String) =
        listOfNotNull(memory().optString(word), runCatching { File(at.state, helper).readText().trim() }.getOrNull()).maxOrNull()

    /** What the last check found, from this computer alone: the window opens on it, and [check] follows. Blocking. */
    fun known() {
        if (index != null) return
        ui.update { it.copy(early = early()) }
        val ix = offered(keptList.read(at.key) ?: return, earlyNow())
        index = ix
        val book = StoreShelf(File(at.cache, "store")) { _, _ -> throw IOException("not asked") }.book(ix)
        ui.update { it.copy(release = ix.release, lastCheck = memory().optLong("checked"), book = book, earlyRelease = ix.early?.release.orEmpty()) }
        look()
    }

    /** Reads the newest list and its pages. Blocking. */
    fun check() {
        if (ui.value.checking) return
        ui.update { it.copy(checking = true, trouble = null, quiet = false, early = early()) }
        var said: String? = null
        runCatching {
            val json = at.get(at.indexUrl, 4L shl 20); val sig = at.get(at.indexUrl + ".sig", 4096)
            val public = IndexReader.read(json, sig, last("published", "fetch/published"), at.key).getOrThrow().also { keptList.keep(json, sig) }
            if (early()) said = lookEarly()
            offered(public, earlyNow())   // (the switch as it is now)
        }.onSuccess { ix ->
            index = ix
            val now = System.currentTimeMillis()
            remember { put("published", ix.published); put("checked", now) }
            ui.update { it.copy(release = ix.release, lastCheck = now, early = early(), earlyRelease = ix.early?.release.orEmpty(), earlySaid = said) }
            look()
            val book = shelf.book(ix)
            ui.update { it.copy(book = book ?: it.book, checking = false) }
            look()
        }.onFailure { e ->
            val nothing = e is NotThere
            ui.update { it.copy(checking = false, quiet = nothing, lastCheck = memory().optLong("checked"),
                trouble = if (nothing) "No release has been published yet. Your apps stay as they are; this page fills in once one is." else "The list of apps could not be read: ${say(e)}.") }
        }
    }

    /** The early list, kept when it is believed; it never stands in the public one's way. What there is to say of it, or null. */
    private fun lookEarly(): String? = try {
        val json = at.get(at.earlyUrl, 4L shl 20); val sig = at.get(at.earlyUrl + ".sig", 4096)
        val ix = IndexReader.read(json, sig, last("published.early", "fetch/published.early"), at.key, channel = Channel.EARLY).getOrThrow()
        keptEarly.keep(json, sig); remember { put("published.early", ix.published) }
        null
    } catch (e: NotThere) { keptEarly.drop(); EARLY_NONE }
    catch (e: Exception) { "The early builds could not be read: ${say(e)}. The public ones are not affected." }

    /** What this computer has now, against the list already read. Blocking. */
    private val clearing = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    @Synchronized fun look() {
        val ix = index ?: return
        val book = ui.value.book
        val have = at.packages().lines().mapNotNull { l -> l.split(' ').takeIf { it.size >= 3 && it[1] == "installed" }?.let { it[0] to it[2] } }.toMap()
        val here = ix.computer.filter { (it.arch == at.arch || it.arch == "all") && !it.pkg.startsWith("euruntime") }.map { b -> item(b, ix, have[b.pkg], book?.pages?.get(b.app)?.line) }
        val known = here.map { it.app }.toSet()
        val elsewhere = book?.let { k -> k.order.mapNotNull { k.pages[it] } }.orEmpty().filter { it.app !in known && "computer" !in it.platforms }
            .map { Item(it.app, null, it.app, it.line, kind = null) }
        ui.update { it.copy(items = here + elsewhere) }
        // waiting for an app that answers nobody: is it only what a closed copy left behind? (Jim, 2026-12-25)
        here.filter { it.whenClosed && it.running.isEmpty() && it.pkg != SELF }.mapNotNull { it.pkg }.filter { clearing.add(it) }.forEach { p ->
            Thread({ val n = try { runCatching { at.clear(p) }.getOrDefault(0) } finally { clearing.remove(p) }; if (n > 0) { Thread.sleep(minOf(4_000, at.followMs)); look() } }, "euinstaller-leftovers").apply { isDaemon = true }.start()
        }
    }

    private fun item(b: DeskBuild, ix: FamilyIndex, version: String?, line: String?): Item {
        val own = version == null && ownCopy(b.pkg)
        val i = if (version == null) null else installed(b, at.since(b.pkg))
        val pending = File(at.state, "pending/${b.pkg}.deb").exists()
        // an update that waits for the app to be closed: what is still running of it, as the app itself says
        val still = if (pending && version != null && b.pkg != SELF) runCatching { at.running(b.pkg) }.getOrNull() else null
        // the family's number of the early build that is here, if it is one: a build of a lower number is never put over it (nor does the helper)
        val hereEarly = i?.sha256?.let { earlyNumber(b.pkg, it) }?.takeIf { b.early != null || i?.sha256 != b.sha256 }
        val kind = if (own || (hereEarly != null && i?.sha256 != b.sha256 && ix.numberOf(b) < hereEarly)) Kind.NEWER_HERE else decide(b.sha256, b.built, i, ix.commitOf(b))
        return Item(app = b.app, pkg = b.pkg, name = b.app, line = line ?: if (b.pkg == "eushell") EUSHELL_LINE else "", kind = kind,
            built = b.built, size = b.size, version = b.version, installed = version != null || own, installedVersion = version, installedAt = i?.lastUpdate ?: 0,
            canOpen = (version != null || own) && b.pkg != "eushell" && b.pkg != "euinstaller",
            whenClosed = pending && version != null,
            running = if (!pending || version == null) "" else if (b.pkg == SELF) OWN_UPDATE else runningWords(b.app, still),
            canClose = pending && version != null && (b.pkg == SELF || still?.canQuit == true), closeWord = if (b.pkg == SELF) OWN_WORD else "Quit and update",
            early = b.early != null, onEarly = hereEarly != null,
            note = if (own) "This copy was put on from the source, in your own folder. The public releases renew it once you take the public build; your profile stays." else "",
            canExchange = kind == Kind.NEWER_HERE && !pending && hereEarly == null, canRemove = version != null && b.pkg !in LAYERS && b.pkg != "euinstaller")
    }

    private fun ownCopy(pkg: String) = (pkg in LAYERS && File(at.home, ".local/bin/$pkg").exists()) ||
        (pkg == "eushell" && File(at.home, ".local/share/gnome-shell/extensions/eushell@eumeter.com").isDirectory)

    private fun installed(b: DeskBuild, since: Long): Installed {
        fun said(folder: String) = runCatching { File(at.state, "$folder/${b.pkg}").readText().trim() }.getOrNull()?.ifEmpty { null }
        val public = said("public")
        // what the helper last put on, when it is of the size the list names (another size is another file: nothing to hash)
        val deb = File(at.state, "current/${b.pkg}.deb")
        // (an early build that is here is known by its sum, whatever is listed now)
        val sum = if (!deb.isFile || (deb.length() != b.size && !File(at.state, "early/${b.pkg}").exists())) null else synchronized(sums) {
            sums[b.pkg]?.takeIf { it.first == deb.lastModified() }?.second ?: runCatching { sha(deb) }.getOrNull()?.also { sums[b.pkg] = deb.lastModified() to it }
        }
        return Installed(null, since, sum, builtFrom = if (public == null) said("from") else null, builtFromAt = since, fromList = public != null)
    }

    /** The number of the early build with this sum, as the helper wrote it down when it took it ("<sum> <number>" lines). */
    private fun earlyNumber(pkg: String, sum: String): Long? =
        runCatching { File(at.state, "early/$pkg").readLines() }.getOrNull()?.firstOrNull { it.startsWith("$sum ") }?.substringAfter(' ')?.trim()?.toLongOrNull()

    private fun sha(f: File): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s -> val buf = ByteArray(1 shl 16); while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    // --------------------------------------------------------------------------------------------- asking the helper

    /** Puts [apps] on, one password for all of them, euinstaller itself last. Blocking; one at a time. */
    fun install(apps: List<String>) {
        val items = apps.mapNotNull { ui.value.item(it) }.filter { it.pkg != null }.sortedBy { it.pkg == "euinstaller" }
        if (items.isEmpty() || ui.value.now != null) return
        val own = items.filter { it.pkg in LAYERS && it.canExchange && it.installedVersion == null }.map { it.pkg!! }
        ui.update { it.copy(now = items.first().app, queued = items.drop(1).map { i -> i.app }, doing = "Waiting for your password", progress = null, trouble = null, quiet = false, said = null) }
        val done = ask(listOf("get") + items.map { it.pkg!! }) { line ->
            DOWNLOADING.find(line)?.let { m ->
                val i = items.firstOrNull { it.pkg == m.groupValues[1] }
                if (i != null) ui.update { it.copy(now = i.app, queued = items.map { x -> x.app } - i.app, doing = "Downloading", progress = 0f) }
            }
            if ("installing" in line) ui.update { it.copy(doing = "Installing", progress = null) }
        }
        // a copy from the source becomes the package's to renew, as follow-releases.sh says it
        if (done) own.forEach { a -> val m = File(at.home, ".local/share/$a/.eusuite-package"); if (!m.exists()) runCatching { m.parentFile.mkdirs(); m.writeText("source\n") } }
    }

    /** Takes [app]'s program off; what the person keeps in it stays. Blocking. */
    fun remove(app: String) {
        val i = ui.value.item(app)?.takeIf { it.canRemove } ?: return
        if (ui.value.now != null) return
        ui.update { it.copy(now = app, doing = "Waiting for your password", progress = null, trouble = null, quiet = false) }
        val off = ask(listOf("remove", i.pkg!!)) { ui.update { it.copy(doing = "Taking it off") } }
        // WHAT IT WROTE INTO THE DESKTOP'S OWN SETTINGS GOES WITH IT (a keyboard shortcut, a start at login; eu-desk Leaves),
        // only now that the package IS off: before the password question it would have been gone from an app that stays.
        if (off) runCatching { at.leaves(i.pkg!!) }.getOrDefault(emptyList()).takeIf { it.isNotEmpty() }?.let { left ->
            ui.update { it.copy(trouble = "${i.name} is off this computer. One thing of it stays until you remove it: " + left.joinToString("; ") + ".") }
        }
    }

    /**
     * AN UPDATE WAITS FOR [app] TO BE CLOSED: the app is asked to quit, by its own Quit on its family socket (it saves
     * what it holds and ends itself; never a kill), and the helper, which looks every two seconds, then puts the update
     * on. Nothing is started again: that is the person's, from the menu. Jim, 2026-12-23: eumessages had been running
     * with no window and no icon, and "waiting for the app to be closed" left him with nothing to close. Blocking.
     */
    fun close(app: String) {
        val i = ui.value.item(app)?.takeIf { it.whenClosed && it.pkg != null } ?: return
        if (ui.value.asking != null) return
        if (i.pkg == SELF) { closeSelf(); return }
        ui.update { it.copy(asking = app, said = null, trouble = null) }
        val words = try {
            val before = runCatching { at.running(i.pkg!!) }.getOrNull()
            closedWords(i.name, runCatching { at.quit(i.pkg!!) }.getOrDefault(FamilyQuit.Asked.CANNOT), wasInTray = before?.tray == true)
        } finally { ui.update { it.copy(asking = null) } }
        ui.update { it.copy(said = words) }
        look()
        // the helper puts it on by itself now: the row follows, for a little while
        val until = System.currentTimeMillis() + at.followMs
        while (ui.value.item(app)?.whenClosed == true && System.currentTimeMillis() < until) { Thread.sleep(minOf(1_000, at.followMs)); look() }
    }

    /**
     * EUINSTALLER'S OWN UPDATE: it cannot go on while euinstaller is what the person is looking at, and closing it by hand
     * leaves them to guess when to open it again. One press: it closes, the update goes on, it opens again.
     */
    private fun closeSelf() {
        ui.update { it.copy(asking = SELF, said = null, trouble = null) }
        if (runCatching { at.reopen(at.state) }.getOrDefault(false)) at.quitSelf()
        else ui.update { it.copy(asking = null, trouble = "euinstaller could not arrange to be opened again. Close its window yourself: the update goes on, and euinstaller is in the apps menu.") }
    }

    /** Newer builds once a day by themselves: on unless switched off (the helper's own switch). */
    fun auto(): Boolean = !File(at.state, "fetch.off").exists()
    fun auto(on: Boolean): Boolean {
        ui.update { it.copy(trouble = null, quiet = false) }
        ask(listOf("fetch", if (on) "on" else "off")) {}
        return auto()
    }

    /** "Try early builds" on this computer: the helper's own mark, which only it can write, as root, after the password. */
    fun early(): Boolean = File(at.state, "early.on").exists()
    /** Asks the helper to switch it, then looks at the lists again. Blocking. */
    fun tryEarly(on: Boolean) {
        ui.update { it.copy(trouble = null, quiet = false) }
        val done = ask(listOf("early", if (on) "on" else "off")) {}
        ui.update { it.copy(early = early(), earlySaid = null) }
        if (!done) return
        while (ui.value.checking) Thread.sleep(50)   // (a look under way began before the switch)
        keptList.read(at.key)?.let { index = offered(it, earlyNow()); look() }
        check()
    }

    /** One ask of the helper: its lines to [each] as they come; what went wrong to the page, in its own words. */
    private fun ask(what: List<String>, each: (String) -> Unit): Boolean {
        val lines = ArrayList<String>()
        var code = -1
        val watch = Thread({ try { while (true) { Thread.sleep(400); progress() } } catch (_: InterruptedException) {} }, "eu-progress").apply { isDaemon = true; start() }
        try {
            val p = ProcessBuilder(at.asRoot + what).redirectErrorStream(true).start()
            p.outputStream.close()
            p.inputStream.bufferedReader().forEachLine { l -> synchronized(lines) { lines.add(l) }; each(l) }
            code = p.waitFor()
        } catch (e: IOException) { lines.add(say(e)) } finally { watch.interrupt() }
        val trouble = when (code) {
            0 -> null
            126 -> "Nothing was changed: the password was not given."
            127 -> "Nothing was changed: the system could not ask for your password. In a terminal: sudo eu-apply-updates ${what.joinToString(" ")}"
            else -> lines.filter { l -> TOLD.any { it in l } }.ifEmpty { lines.takeLast(3) }.joinToString("\n") { it.trim().removePrefix("eu-updates: ") }.ifEmpty { "It did not work, and the helper did not say why." }
        }
        ui.update { it.copy(now = null, queued = emptyList(), doing = null, progress = null, trouble = trouble, quiet = code == 126) }
        look()
        return code == 0
    }

    /** How much of the file being downloaded is here (the helper's folder can be read by anyone). */
    private fun progress() {
        val u = ui.value
        val i = u.now?.let(u::item) ?: return
        if (u.progress == null || i.size <= 0) return
        val got = File(at.state, "fetch/${i.pkg}.part").length()
        if (got > 0) ui.update { if (it.now == i.app && it.progress != null) it.copy(progress = (got.toFloat() / i.size).coerceIn(0f, 1f)) else it }
    }

    fun open(app: String) {
        val bin = File("/usr/share/eusuite/$app/start").takeIf { it.canExecute() } ?: ui.value.item(app)?.pkg?.let(FamilyOpen::program) ?: return
        runCatching { ProcessBuilder(bin.absolutePath).withoutOurLauncher().redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).directory(at.home).start() }
            .onFailure { e -> ui.update { it.copy(trouble = "$app could not be opened: ${say(e)}") } }
    }

    private fun say(e: Throwable): String = when (e) {
        is java.net.UnknownHostException -> "no connection to the internet"
        is java.net.SocketTimeoutException -> "the connection timed out"
        is java.net.ConnectException, is java.net.NoRouteToHostException -> "the place they come from did not answer"
        else -> e.message ?: e.javaClass.simpleName
    }

    companion object {
        private const val SELF = "euinstaller"
        const val OWN_UPDATE = "euinstaller's own update is ready. It needs euinstaller closed for a moment"
        const val OWN_WORD = "Update and open again"

        /**
         * A small script outside euinstaller: waits for this program to be gone and for the helper to have put the update on
         * (or to have failed, the old one back in place), then starts euinstaller; two minutes at most, so that the person
         * is never left without it. No path of the program in its command line: the helper takes such a line for euinstaller
         * still running (eu-apply-updates in_use), and would wait for this very script.
         */
        fun reopenAfter(state: File, program: File? = FamilyOpen.program(SELF), pid: Long = ProcessHandle.current().pid(), most: Int = 600): Boolean {
            val p = program ?: return false
            val wait = "i=0; while kill -0 \"\$EU_PID\" 2>/dev/null && [ \$i -lt \$EU_MOST ]; do sleep 0.2; i=\$((i+1)); done; " +
                "i=0; while [ \$i -lt \$EU_MOST ]; do s=; [ -r \"\$EU_STATE/status/$SELF\" ] && read -r s rest < \"\$EU_STATE/status/$SELF\"; " +
                "[ ! -e \"\$EU_STATE/pending/$SELF.deb\" ] && case \$s in installed|failed) break;; esac; sleep 0.2; i=\$((i+1)); done; " +
                "p=\$EU_PROGRAM; unset EU_PROGRAM EU_STATE EU_PID EU_MOST _JPACKAGE_LAUNCHER LD_LIBRARY_PATH; exec \"\$p\""
            return runCatching {
                ProcessBuilder("setsid", "sh", "-c", wait).apply {
                    environment().putAll(mapOf("EU_PROGRAM" to p.path, "EU_STATE" to state.path, "EU_PID" to "$pid", "EU_MOST" to "$most"))
                }.directory(File("/")).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            }.isSuccess
        }

        /** The row of an update that waits: what is still running, with or without a window. Empty: not known (nothing answers for this person). */
        fun runningWords(name: String, r: FamilyQuit.Running?): String = when {
            r == null -> ""
            r.unseen -> "$name is still running, with no window"
            r.window == false -> "$name is still running, in the tray"
            r.window == true -> "$name is open"
            // one from before 2026-12-23: it says nothing of what shows, and cannot be asked to quit
            else -> "$name is still running. Open it, then quit it from its own menu"
        }

        /** What is said once the app was asked to quit. */
        fun closedWords(name: String, a: FamilyQuit.Asked, wasInTray: Boolean): String = when (a) {
            FamilyQuit.Asked.ENDED -> "$name has quit, and its update goes on now by itself. " +
                (if (wasInTray) "It was in the tray: start it again from the apps menu to have it back there." else "Start it again from the apps menu when you want it.")
            FamilyQuit.Asked.NOT_RUNNING -> "$name is not running for you. If its update still waits, a part of it is still ending, or another account on this computer has it open: it goes on when that is closed."
            FamilyQuit.Asked.CANNOT -> "This version of $name cannot be asked to quit from here (the next one can). Open it and quit it from its own menu. Logging out of the computer ends it too."
            FamilyQuit.Asked.STILL_THERE -> "$name was asked to quit and is still running: it may be asking you something in its window. Open it and answer, or quit it from its own menu."
        }

        private val DOWNLOADING = Regex("(eu[a-z0-9]+): downloading")
        private val TOLD = listOf("NOT ", "could not", "not the file", "not finished", "close it", "not in the list", "refus")
    }
}

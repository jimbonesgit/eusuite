package com.eumeter.euinstaller.desktop

import com.eumeter.common.SafeFile
import com.eumeter.desk.FamilyOpen
import com.eumeter.desk.XdgPaths
import com.eumeter.euinstaller.core.DeskBuild
import com.eumeter.euinstaller.core.Family
import com.eumeter.euinstaller.core.FamilyIndex
import com.eumeter.euinstaller.core.IndexReader
import com.eumeter.euinstaller.core.Installed
import com.eumeter.euinstaller.core.Kind
import com.eumeter.euinstaller.core.StoreShelf
import com.eumeter.euinstaller.core.decide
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
    val key: String = Family.INDEX_KEY,
    /** What runs the helper as root, after the system's own password question. */
    val asRoot: List<String> = listOf("pkexec", "/usr/lib/euinstaller/do"),
    val home: File = File(System.getProperty("user.home")),
    /** "package state version" lines of what dpkg has, and when each was put on. */
    val packages: () -> String = { run("dpkg-query", "-W", "-f", "\${Package} \${db:Status-Status} \${Version}\n", "eu*") },
    val since: (String) -> Long = { File("/var/lib/dpkg/info/$it.list").lastModified() },
    val arch: String = run("dpkg", "--print-architecture").trim().ifEmpty { "amd64" },
    val get: (url: String, most: Long) -> ByteArray = ::fetch,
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

    /** What the last check found, from this computer alone: the window opens on it, and [check] follows. Blocking. */
    fun known() {
        if (index != null) return
        val ix = keptList.read(at.key) ?: return
        index = ix
        val book = StoreShelf(File(at.cache, "store")) { _, _ -> throw IOException("not asked") }.book(ix)
        ui.update { it.copy(release = ix.release, lastCheck = memory().optLong("checked"), book = book) }
        look()
    }

    /** Reads the newest list and its pages. Blocking. */
    fun check() {
        if (ui.value.checking) return
        ui.update { it.copy(checking = true, trouble = null, quiet = false) }
        runCatching {
            val json = at.get(at.indexUrl, 4L shl 20); val sig = at.get(at.indexUrl + ".sig", 4096)
            val last = listOfNotNull(memory().optString("published"), runCatching { File(at.state, "fetch/published").readText().trim() }.getOrNull()).maxOrNull()
            IndexReader.read(json, sig, last, at.key).getOrThrow().also { keptList.keep(json, sig) }
        }.onSuccess { ix ->
            index = ix
            val now = System.currentTimeMillis()
            remember { put("published", ix.published); put("checked", now) }
            ui.update { it.copy(release = ix.release, lastCheck = now) }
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

    /** What this computer has now, against the list already read. Blocking. */
    @Synchronized fun look() {
        val ix = index ?: return
        val book = ui.value.book
        val have = at.packages().lines().mapNotNull { l -> l.split(' ').takeIf { it.size >= 3 && it[1] == "installed" }?.let { it[0] to it[2] } }.toMap()
        val here = ix.computer.filter { (it.arch == at.arch || it.arch == "all") && !it.pkg.startsWith("euruntime") }.map { b -> item(b, ix, have[b.pkg], book?.pages?.get(b.app)?.line) }
        val known = here.map { it.app }.toSet()
        val elsewhere = book?.let { k -> k.order.mapNotNull { k.pages[it] } }.orEmpty().filter { it.app !in known && "computer" !in it.platforms }
            .map { Item(it.app, null, it.app, it.line, kind = null) }
        ui.update { it.copy(items = here + elsewhere) }
    }

    private fun item(b: DeskBuild, ix: FamilyIndex, version: String?, line: String?): Item {
        val own = version == null && ownCopy(b.pkg)
        val i = if (version == null) null else installed(b, at.since(b.pkg))
        val pending = File(at.state, "pending/${b.pkg}.deb").exists()
        val kind = if (own) Kind.NEWER_HERE else decide(b.sha256, b.built, i, ix.commit)
        return Item(app = b.app, pkg = b.pkg, name = b.app, line = line ?: if (b.pkg == "eushell") EUSHELL_LINE else "", kind = kind,
            built = b.built, size = b.size, version = b.version, installed = version != null || own, installedVersion = version, installedAt = i?.lastUpdate ?: 0,
            canOpen = (version != null || own) && b.pkg != "eushell" && b.pkg != "euinstaller",
            whenClosed = pending && version != null,
            note = if (own) "This copy was put on from the source, in your own folder. The public releases renew it once you take the public build; your profile stays." else "",
            canExchange = kind == Kind.NEWER_HERE && !pending, canRemove = version != null && b.pkg !in LAYERS && b.pkg != "euinstaller")
    }

    private fun ownCopy(pkg: String) = (pkg in LAYERS && File(at.home, ".local/bin/$pkg").exists()) ||
        (pkg == "eushell" && File(at.home, ".local/share/gnome-shell/extensions/eushell@eumeter.com").isDirectory)

    private fun installed(b: DeskBuild, since: Long): Installed {
        fun said(folder: String) = runCatching { File(at.state, "$folder/${b.pkg}").readText().trim() }.getOrNull()?.ifEmpty { null }
        val public = said("public")
        // what the helper last put on, when it is of the size the list names (another size is another file: nothing to hash)
        val deb = File(at.state, "current/${b.pkg}.deb")
        val sum = if (!deb.isFile || deb.length() != b.size) null else synchronized(sums) {
            sums[b.pkg]?.takeIf { it.first == deb.lastModified() }?.second ?: runCatching { sha(deb) }.getOrNull()?.also { sums[b.pkg] = deb.lastModified() to it }
        }
        return Installed(null, since, sum, builtFrom = if (public == null) said("from") else null, builtFromAt = since, fromList = public != null)
    }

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
        ui.update { it.copy(now = items.first().app, queued = items.drop(1).map { i -> i.app }, doing = "Waiting for your password", progress = null, trouble = null, quiet = false) }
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
        ask(listOf("remove", i.pkg!!)) { ui.update { it.copy(doing = "Taking it off") } }
    }

    /** Newer builds once a day by themselves: on unless switched off (the helper's own switch). */
    fun auto(): Boolean = !File(at.state, "fetch.off").exists()
    fun auto(on: Boolean): Boolean {
        ui.update { it.copy(trouble = null, quiet = false) }
        ask(listOf("fetch", if (on) "on" else "off")) {}
        return auto()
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
        runCatching { ProcessBuilder(bin.absolutePath).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).directory(at.home).start() }
            .onFailure { e -> ui.update { it.copy(trouble = "$app could not be opened: ${say(e)}") } }
    }

    private fun say(e: Throwable): String = when (e) {
        is java.net.UnknownHostException -> "no connection to the internet"
        is java.net.SocketTimeoutException -> "the connection timed out"
        is java.net.ConnectException, is java.net.NoRouteToHostException -> "the place they come from did not answer"
        else -> e.message ?: e.javaClass.simpleName
    }

    private companion object {
        val DOWNLOADING = Regex("(eu[a-z0-9]+): downloading")
        val TOLD = listOf("NOT ", "could not", "not the file", "not finished", "close it", "not in the list", "refus")
    }
}

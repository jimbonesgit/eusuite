package com.eumeter.eufiles.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.ui.files.core.Catalog
import com.eumeter.ui.files.core.IgnoredNames
import com.eumeter.ui.files.core.InvEntry
import com.eumeter.ui.files.core.InvSource
import com.eumeter.ui.files.core.Inventory
import com.eumeter.ui.files.core.InventoryCodec
import com.eumeter.ui.files.core.Providers
import com.eumeter.ui.filesmanager.FilesHost
import com.eumeter.ui.filesmanager.FolderInfo
import com.eumeter.ui.filesmanager.KeptCopy
import com.eumeter.ui.filesmanager.MassChange
import com.eumeter.ui.filesmanager.UsualPlace
import com.eumeter.ui.filesmanager.BrowseRoot
import com.eumeter.ui.filesmanager.Item
import com.eumeter.ui.filesmanager.Loc
import com.eumeter.ui.filesmanager.RootKind
import com.eumeter.ui.files.core.FileWalk
import com.eumeter.ui.files.core.FreedesktopTrash
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.UUID

/** A folder this computer linked: a plain path. */
data class DeskFolder(
    val uid: String, val name: String, val path: String, val provider: String, val cloud: Boolean,
    val backup: Boolean = false, val backedUpAt: Long = 0L, val showHidden: Boolean = false, val excluded: List<String> = emptyList(),
) {
    fun info() = FolderInfo(uid, name, provider, cloud, backup, backedUpAt, showHidden, excluded)
}

/** ~/.config/eufiles/desktop.properties — this computer's identity, its links, the eumeter folder. */
class DeskConfig(private val file: File = File(System.getProperty("user.home"), ".config/eufiles/desktop.properties")) {
    private val p = Properties().apply { if (file.exists()) file.inputStream().use { load(it) } }
    private fun save() { file.parentFile.mkdirs(); file.outputStream().use { p.store(it, "eufiles desktop") } }

    val deviceId: String = p.getProperty("deviceId") ?: UUID.randomUUID().toString().take(12).also { p.setProperty("deviceId", it); save() }
    var deviceName: String
        get() = p.getProperty("deviceName") ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull() ?: "Computer"
        set(v) { p.setProperty("deviceName", v.trim()); save() }
    /** The eumeter folder: set here, else eumeter desktop's own setting. */
    var eumeterFolder: String?
        get() = p.getProperty("eumeterFolder") ?: eumeterDesktopFolder()
        set(v) { if (v == null) p.remove("eumeterFolder") else p.setProperty("eumeterFolder", v); save() }
    var folders: List<DeskFolder>
        get() = runCatching {
            val a = JSONArray(p.getProperty("folders", "[]"))
            (0 until a.length()).map { i -> val o = a.getJSONObject(i)
                DeskFolder(o.getString("uid"), o.getString("name"), o.getString("path"), o.optString("provider"), o.optBoolean("cloud"),
                    o.optBoolean("backup"), o.optLong("backedUpAt"), o.optBoolean("showHidden"),
                    o.optJSONArray("excluded")?.let { x -> (0 until x.length()).map { x.getString(it) } } ?: emptyList())
            }
        }.getOrDefault(emptyList())
        set(list) {
            val a = JSONArray()
            list.forEach { f -> a.put(JSONObject().put("uid", f.uid).put("name", f.name).put("path", f.path).put("provider", f.provider)
                .put("cloud", f.cloud).put("backup", f.backup).put("backedUpAt", f.backedUpAt).put("showHidden", f.showHidden)
                .put("excluded", JSONArray(f.excluded))) }
            p.setProperty("folders", a.toString()); save()
        }

    private fun eumeterDesktopFolder(): String? = runCatching {
        val f = File(System.getProperty("user.home"), ".config/eumeter/desktop.properties")
        Properties().apply { f.inputStream().use { load(it) } }.getProperty("folderPath")
    }.getOrNull()?.takeIf { File(it).isDirectory }
}

/**
 * The desktop [FilesHost]: plain files. Same inventory and backup layout as
 * the phone (eufiles/Library.kt) so each reads the other's: inventories at
 * `<eumeter>/eufiles/inventory/<device>/<folder>.jsonl`, backups at
 * `<eumeter>/eufiles/backup/<device>/<folder>/` with a hidden manifest,
 * ".v<time>-" versions, and removed marks. Nothing is ever deleted by a
 * backup; versions older than 30 days are pruned.
 */
class DesktopLibrary(private val scope: CoroutineScope, private val cfg: DeskConfig = DeskConfig()) : FilesHost {
    private val lock = Mutex()
    override val deviceId: String = cfg.deviceId
    override var deviceName by mutableStateOf(cfg.deviceName); private set
    override val deviceNoun = "computer"
    private var eumeter by mutableStateOf(cfg.eumeterFolder)
    override val recordConnected: Boolean get() = eumeter != null
    private var deskFolders by mutableStateOf(cfg.folders)
    override val folders: List<FolderInfo> get() = deskFolders.map { it.info() }
    private var locals by mutableStateOf<Map<String, Inventory>>(emptyMap())
    private var remotes by mutableStateOf<List<Inventory>>(emptyList())
    override var catalog by mutableStateOf(Catalog(emptyList())); private set
    override var busy by mutableStateOf<String?>(null); private set
    override var problem by mutableStateOf<String?>(null)
    override var lastNote by mutableStateOf<String?>(null)
    override var massChange by mutableStateOf<MassChange?>(null); private set
    private var massAllowed: String? = null

    override fun localInventory(uid: String) = locals[uid]
    override fun isReady(uid: String) = locals.containsKey(uid)

    // ── usual places: the XDG folders that exist ─────────────────────────────
    private val home = File(System.getProperty("user.home"))
    override val usualPlaces: List<UsualPlace> = listOf(
        "Documents" to "", "Pictures" to "", "Music" to "", "Videos" to "", "Desktop" to "", "Downloads" to "",
        "Dropbox" to "kept by Dropbox", "Nextcloud" to "kept by Nextcloud",
    ).map { (n, note) -> UsualPlace(n, File(home, n).absolutePath, note) }.filter { File(it.id).isDirectory }
    override fun isPlaceLinked(place: UsualPlace) = deskFolders.any { it.path == place.id }
    override val deletesToTrash: Boolean = runCatching { ProcessBuilder("gio", "help").start().waitFor() == 0 }.getOrDefault(false)
    override val canShare = false

    init { refresh() }

    private fun rebuild() { catalog = Catalog(locals.values + remotes) }

    override fun refresh() { scope.launch { lock.withLock { withContext(Dispatchers.IO) { refreshNow() } } } }

    private fun refreshNow() {
        problem = null
        val fresh = HashMap<String, Inventory>()
        for (f in deskFolders) {
            busy = "Reading ${f.name}…"
            val root = File(f.path)
            if (!root.isDirectory) { problem = "Can't find “${f.name}” at ${f.path}."; continue }
            fresh[f.uid] = Inventory(source(f), walk(root, f.showHidden))
        }
        locals = fresh; rebuild()
        eumeter?.let { e ->
            val rec = File(e)
            for (f in deskFolders.filter { it.backup }) {
                val inv = locals[f.uid] ?: continue
                runCatching { backup(rec, f, inv) }.onFailure { problem = "Backing up “${f.name}” stopped: ${it.message}" }
            }
            if (deskFolders.any { it.backup }) {
                deskFolders = cfg.folders
                locals = locals.mapValues { (uid, inv) -> deskFolders.firstOrNull { it.uid == uid }?.let { Inventory(source(it).copy(indexedAt = inv.source.indexedAt), inv.entries) } ?: inv }
                rebuild()
            }
            busy = "Sharing with your other devices…"
            runCatching { publish(rec) }.onFailure { problem = "Couldn't write to the eumeter folder (${it.message})." }
            busy = "Reading your other devices…"
            runCatching { remotes = readRemotes(rec) }.onFailure { problem = "Couldn't read the eumeter folder (${it.message})." }
            rebuild()
        }
        busy = null
    }

    private fun source(f: DeskFolder) = InvSource(f.uid, f.name, deviceId, deviceName, f.provider, f.cloud,
        rootHint = f.path, indexedAt = System.currentTimeMillis(), backup = f.backup, backedUpAt = f.backedUpAt, backupExcluded = f.excluded)

    /** Breadth-first, never following symlinks; clutter and (unless asked) hidden names skipped. */
    internal fun walk(root: File, showHidden: Boolean): List<InvEntry> {
        val out = ArrayList<InvEntry>()
        val queue = ArrayDeque<Pair<File, String>>().apply { add(root to "") }
        while (queue.isNotEmpty()) {
            val (dir, rel) = queue.removeFirst()
            for (ch in dir.listFiles().orEmpty()) {
                if (IgnoredNames.ignored(ch.name)) continue
                if (!showHidden && IgnoredNames.hidden(ch.name, atTop = false)) continue
                if (Files.isSymbolicLink(ch.toPath())) continue
                val p = if (rel.isEmpty()) ch.name else "$rel/${ch.name}"
                if (ch.isDirectory) { out += InvEntry(p, true, 0, ch.lastModified()); queue.add(ch to p) }
                else out += InvEntry(p, false, ch.length(), ch.lastModified(), mimeOf(ch))
            }
        }
        return out
    }

    private fun mimeOf(f: File): String? = runCatching { Files.probeContentType(f.toPath()) }.getOrNull()

    private fun invDir(rec: File) = File(rec, InventoryCodec.DIR)

    private fun publish(rec: File) {
        val mine = File(invDir(rec), deviceId).apply { mkdirs() }
        for ((uid, inv) in locals) {
            val f = File(mine, "$uid.jsonl")
            val old = runCatching { InventoryCodec.decode(f.readText()) }.getOrNull()
            val stale = old == null || InventoryCodec.body(old) != InventoryCodec.body(inv) || inv.source.indexedAt - old.source.indexedAt > DAY_MS
            if (stale) writeAtomically(f, InventoryCodec.encode(inv))
        }
        mine.listFiles().orEmpty().filter { it.name.endsWith(".jsonl") && it.name.removeSuffix(".jsonl") !in locals.keys }.forEach { it.delete() }
    }

    private fun readRemotes(rec: File): List<Inventory> =
        invDir(rec).listFiles().orEmpty().filter { it.isDirectory && it.name != deviceId }.flatMap { dev ->
            dev.listFiles().orEmpty().filter { it.name.endsWith(".jsonl") }.mapNotNull { runCatching { InventoryCodec.decode(it.readText()) }.getOrNull() }
        }

    /** Write via a temp file + rename, so a reader (or eusync) never sees half a file. */
    private fun writeAtomically(f: File, text: String) {
        f.parentFile.mkdirs()
        val tmp = File(f.parentFile, ".${f.name}.tmp")
        tmp.writeText(text)
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    // ── back up with eusync (same layout as the phone) ───────────────────────

    private fun backupDir(rec: File, dev: String, uid: String) = File(rec, "eufiles/backup/$dev/$uid")

    private fun readManifest(dir: File): MutableMap<String, KeptCopy> =
        runCatching { File(dir, MANIFEST).readLines() }.getOrDefault(emptyList()).filter { it.isNotBlank() }.mapNotNull { line ->
            runCatching { val o = JSONObject(line); KeptCopy(o.getString("p"), o.optLong("s"), o.optLong("m"), o.optLong("r")) }.getOrNull()
        }.associateBy { it.path }.toMutableMap()

    private fun writeManifest(dir: File, m: Map<String, KeptCopy>) = writeAtomically(File(dir, MANIFEST),
        m.values.sortedBy { it.path }.joinToString("") { k ->
            JSONObject().put("p", k.path).put("s", k.size).put("m", k.modified).apply { if (k.removedAt > 0) put("r", k.removedAt) }.toString() + "\n"
        })

    internal fun backup(rec: File, f: DeskFolder, inv: Inventory) {
        val started = System.currentTimeMillis()
        val dir = backupDir(rec, deviceId, f.uid).apply { mkdirs() }
        val manifest = readManifest(dir)
        val todo = inv.files.filter { e -> !inv.source.excluded(e.path) &&
            (manifest[e.path]?.let { it.size != e.size || it.modified != e.modified || it.removedAt > 0 } ?: true) }
        if (manifest.isNotEmpty() && todo.size > maxOf(MASS_MIN, inv.fileCount * 3 / 10) && massAllowed != f.uid) {
            massChange = MassChange(f.uid, f.name, todo.size); return
        }
        if (massAllowed == f.uid) massAllowed = null
        todo.forEachIndexed { i, e ->
            busy = "Backing up ${f.name}… %,d of %,d".format(i + 1, todo.size)
            val src = File(f.path, e.path)
            val dst = File(dir, e.path)
            dst.parentFile.mkdirs()
            if (dst.exists()) dst.renameTo(File(dst.parentFile, ".v$started-${dst.name}"))
            Files.copy(src.toPath(), dst.toPath(), StandardCopyOption.COPY_ATTRIBUTES)
            if (dst.length() != src.length()) { dst.delete(); error("${e.name} copied short") }
            manifest[e.path] = KeptCopy(e.path, e.size, e.modified)
            if (i % 50 == 49) writeManifest(dir, manifest)
        }
        val present = inv.files.mapTo(HashSet()) { it.path }
        for ((p, k) in manifest.toMap()) if (p !in present && k.removedAt == 0L) manifest[p] = k.copy(removedAt = started)
        writeManifest(dir, manifest)
        val cutoff = started - VERSION_DAYS * DAY_MS
        dir.walkTopDown().filter { it.isFile }.forEach { v ->
            Regex("^\\.v(\\d{10,})-").find(v.name)?.groupValues?.get(1)?.toLongOrNull()?.let { if (it < cutoff) v.delete() }
        }
        updateFolder(f.uid) { it.copy(backedUpAt = started) }
    }

    override suspend fun removedInBackup(deviceId: String, uid: String): List<KeptCopy> {
        val rec = eumeter ?: return emptyList()
        return readManifest(backupDir(File(rec), deviceId, uid)).values.filter { it.removedAt > 0 }.sortedByDescending { it.removedAt }
    }

    override fun clearRemoved(deviceId: String, uid: String) = operate("Clearing…") {
        val dir = backupDir(File(eumeter ?: error("No eumeter folder.")), deviceId, uid)
        val m = readManifest(dir)
        val gone = m.values.filter { it.removedAt > 0 }
        gone.forEach { File(dir, it.path).delete(); m.remove(it.path) }
        writeManifest(dir, m)
        "Cleared %,d deleted files from the backup".format(gone.size)
    }

    override fun allowMassChange(uid: String) { massAllowed = uid; massChange = null; refresh() }
    override fun skipMassChange() { massChange = null }

    // ── links and settings ───────────────────────────────────────────────────

    private fun updateFolder(uid: String, change: (DeskFolder) -> DeskFolder) {
        cfg.folders = cfg.folders.map { if (it.uid == uid) change(it) else it }
        deskFolders = cfg.folders
    }

    override fun link(place: UsualPlace?) {
        scope.launch {
            val path = place?.id ?: withContext(Dispatchers.IO) { pickDir("Link a folder") } ?: return@launch
            if (deskFolders.any { it.path == path }) { problem = "That folder is already linked."; return@launch }
            val g = Providers.fromPath(path)
            cfg.folders = cfg.folders + DeskFolder(UUID.randomUUID().toString().take(10), File(path).name, path, g.name, g.cloud)
            deskFolders = cfg.folders
            refresh()
        }
    }

    override fun connectRecord() {
        scope.launch {
            val path = withContext(Dispatchers.IO) { pickDir("Choose your eumeter folder") } ?: return@launch
            cfg.eumeterFolder = path; eumeter = path; refresh()
        }
    }

    override fun unlink(uid: String) { cfg.folders = cfg.folders.filter { it.uid != uid }; deskFolders = cfg.folders; refresh() }

    override fun editFolder(uid: String, change: (FolderInfo) -> FolderInfo) {
        updateFolder(uid) { d -> val n = change(d.info())
            d.copy(name = n.name, provider = n.provider, cloud = n.cloud, backup = n.backup, showHidden = n.showHidden, excluded = n.excluded) }
        refresh()
    }

    override fun renameDevice(name: String) { cfg.deviceName = name; deviceName = cfg.deviceName; refresh() }

    // ── files ────────────────────────────────────────────────────────────────

    private fun fileOf(uid: String, e: InvEntry): File? = deskFolders.firstOrNull { it.uid == uid }?.let { File(it.path, e.path) }

    private fun xdgOpen(f: File) {
        runCatching { ProcessBuilder("xdg-open", f.absolutePath).start() }.onFailure { problem = "Couldn't open ${f.name}." }
    }

    override fun open(uid: String, entry: InvEntry) { fileOf(uid, entry)?.let(::xdgOpen) }
    override fun openWith(uid: String, entry: InvEntry) = open(uid, entry)
    override fun share(uid: String, entry: InvEntry) {}
    override fun openBackup(deviceId: String, uid: String, entry: InvEntry) {
        val f = eumeter?.let { File(backupDir(File(it), deviceId, uid), entry.path) }
        if (f == null || !f.exists()) problem = "The backup copy isn't in your eumeter folder on this computer yet — eusync may still be carrying it."
        else xdgOpen(f)
    }

    override fun transfer(fromDevice: String?, fromUid: String, entry: InvEntry, toUid: String, toDir: String, move: Boolean) {
        val verb = if (fromDevice != null) "Restoring" else if (move) "Moving" else "Copying"
        operate("$verb ${entry.name}…") {
            val dstFolder = deskFolders.firstOrNull { it.uid == toUid } ?: error("Destination not found.")
            val dstDir = File(dstFolder.path, toDir)
            val src = if (fromDevice != null) File(backupDir(File(eumeter ?: error("No eumeter folder.")), fromDevice, fromUid), entry.path)
                else fileOf(fromUid, entry) ?: error("Source not found.")
            if (!src.exists()) error("“${entry.name}” isn't there any more.")
            val dst = File(dstDir, freeName(dstDir, src.name))
            if (move && fromDevice == null) {
                runCatching { Files.move(src.toPath(), dst.toPath(), StandardCopyOption.ATOMIC_MOVE) }.getOrElse {
                    copyTree(src, dst); verifyTree(src, dst); src.deleteRecursively()
                }
                "Moved ${entry.name}"
            } else {
                val n = copyTree(src, dst); verifyTree(src, dst)
                val v = if (fromDevice != null) "Restored" else "Copied"
                if (src.isDirectory) "$v %,d files".format(n) else "$v ${entry.name}"
            }
        }
    }

    private fun copyTree(src: File, dst: File): Int {
        if (src.isDirectory) {
            dst.mkdirs()
            return src.listFiles().orEmpty().filter { !IgnoredNames.ignored(it.name) && !it.name.startsWith(".v") && it.name != MANIFEST }
                .sumOf { copyTree(it, File(dst, it.name)) }
        }
        Files.copy(src.toPath(), dst.toPath(), StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS)
        return 1
    }

    private fun verifyTree(src: File, dst: File) {
        if (src.isFile && src.length() != dst.length()) { dst.delete(); error("${src.name} copied short") }
    }

    internal fun freeName(dir: File, name: String): String {
        if (!File(dir, name).exists()) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        var n = 2
        while (File(dir, "${name.substring(0, dot)} ($n)${name.substring(dot)}").exists()) n++
        return "${name.substring(0, dot)} ($n)${name.substring(dot)}"
    }

    override fun rename(uid: String, entry: InvEntry, newName: String) {
        val f = fileOf(uid, entry) ?: return
        operate("Renaming…") {
            val to = File(f.parentFile, newName)
            if (to.exists()) error("Something called “$newName” is already there.")
            if (!f.renameTo(to)) error("Couldn't rename ${f.name}.")
            "Renamed to $newName"
        }
    }

    override fun delete(uid: String, entry: InvEntry) {
        val f = fileOf(uid, entry) ?: return
        operate("Deleting…") {
            if (deletesToTrash) {
                val p = ProcessBuilder("gio", "trash", f.absolutePath).redirectErrorStream(true).start()
                if (p.waitFor() != 0) error("Couldn't move ${f.name} to the Trash: " + p.inputStream.bufferedReader().readText().trim())
                "Moved ${f.name} to the Trash"
            } else {
                if (!f.deleteRecursively()) error("Couldn't delete ${f.name}.")
                "Deleted ${f.name}"
            }
        }
    }

    private fun operate(what: String, block: () -> String?) {
        scope.launch {
            lock.withLock {
                withContext(Dispatchers.IO) {
                    busy = what
                    val note = runCatching { block() }.getOrElse { problem = it.message ?: "That didn't work."; null }
                    busy = null
                    browseVersion++
                    refreshNow()
                    lastNote = note
                }
            }
        }
    }

    @Composable override fun BackHandler(enabled: Boolean, onBack: () -> Unit) {}

    // ── browsing: the whole computer ─────────────────────────────────────────

    override var browseVersion by mutableStateOf(0); private set

    override val browseRoots: List<BrowseRoot> get() {
        val user = System.getProperty("user.name").orEmpty()
        val drives = listOf(File("/media/$user"), File("/run/media/$user"), File("/mnt"))
            .flatMap { it.listFiles().orEmpty().toList() }.filter { it.isDirectory && it.canRead() }
        return buildList {
            add(BrowseRoot(Loc("fs", home.absolutePath), "Home", RootKind.HOME, freeBytes = home.usableSpace, totalBytes = home.totalSpace))
            drives.forEach { add(BrowseRoot(Loc("fs", it.absolutePath), it.name, RootKind.DRIVE, freeBytes = it.usableSpace, totalBytes = it.totalSpace)) }
            add(BrowseRoot(Loc("fs", "/"), "Computer", RootKind.COMPUTER, "everything on this computer"))
        }
    }

    override suspend fun list(loc: Loc, showHidden: Boolean): List<Item> {
        val dir = File(loc.path)
        val kids = dir.listFiles() ?: error(if (!dir.exists()) "This folder isn't there any more." else "This folder can't be read (no permission).")
        return kids.filter { showHidden || !it.name.startsWith(".") }.map { f ->
            Item(Loc("fs", f.absolutePath), f.name, f.isDirectory, if (f.isDirectory) 0 else f.length(), f.lastModified(),
                if (f.isDirectory) null else mimeOf(f), if (f.isDirectory) f.list()?.size else null)
        }
    }

    override fun label(loc: Loc) = when (loc.path) { home.absolutePath -> "Home"; "/" -> "Computer"; else -> File(loc.path).name }

    override fun crumbs(loc: Loc): List<Pair<String, Loc>> {
        val p = File(loc.path).absolutePath
        val base = if (p == home.absolutePath || p.startsWith(home.absolutePath + "/")) home.absolutePath else "/"
        val out = mutableListOf(label(Loc("fs", base)) to Loc("fs", base))
        val rest = p.removePrefix(base).trim('/')
        var acc = base.trimEnd('/')
        if (rest.isNotEmpty()) for (seg in rest.split('/')) { acc = "$acc/$seg"; out += seg to Loc("fs", acc) }
        return out
    }

    override fun trackedSpot(loc: Loc): Pair<String, String>? = deskFolders.firstNotNullOfOrNull { f ->
        when {
            loc.path == f.path -> f.uid to ""
            loc.path.startsWith(f.path.trimEnd('/') + "/") -> f.uid to loc.path.removePrefix(f.path.trimEnd('/') + "/")
            else -> null
        }
    }
    override fun locOfTracked(uid: String) = deskFolders.firstOrNull { it.uid == uid }?.let { Loc("fs", it.path) }

    override fun openItem(item: Item) = xdgOpen(File(item.loc.path))

    override fun newFolder(dir: Loc, name: String) = operate("Making “$name”…") {
        val f = File(dir.path, name)
        if (f.exists()) error("Something called “$name” is already there.")
        if (!f.mkdirs()) error("Couldn't make “$name” here.")
        "Made $name"
    }

    override fun paste(items: List<Item>, into: Loc, move: Boolean) = operate(if (move) "Moving…" else "Copying…") {
        val dir = File(into.path)
        var n = 0
        for (i in items) {
            val src = File(i.loc.path)
            if (src.isDirectory && FileWalk.isInside(dir, src)) error("Can't put “${src.name}” inside itself.")
            val dst = File(dir, FileWalk.freeName(dir, src.name))
            if (move) FileWalk.move(src, dst) else n += FileWalk.copyTree(src, dst)
        }
        if (move) "Moved %,d items".format(items.size) else "Copied %,d files".format(n)
    }

    override fun renameItem(item: Item, newName: String) = operate("Renaming…") {
        val f = File(item.loc.path); val to = File(f.parentFile, newName)
        if (to.exists()) error("Something called “$newName” is already there.")
        if (!f.renameTo(to)) error("Couldn't rename ${f.name}.")
        "Renamed to $newName"
    }

    override fun trashItems(items: List<Item>) = operate("Deleting…") {
        for (i in items) {
            val f = File(i.loc.path)
            if (deletesToTrash) {
                val p = ProcessBuilder("gio", "trash", f.absolutePath).redirectErrorStream(true).start()
                if (p.waitFor() != 0) error("Couldn't move ${f.name} to the Trash: " + p.inputStream.bufferedReader().readText().trim())
            } else if (!f.deleteRecursively()) error("Couldn't delete ${f.name}.")
        }
        if (deletesToTrash) "Moved %,d items to the Trash".format(items.size) else "Deleted %,d items".format(items.size)
    }

    override fun deleteWords(items: List<Item>): String {
        val inTracked = items.any { trackedSpot(it.loc)?.let { (uid, _) -> deskFolders.firstOrNull { f -> f.uid == uid }?.backup } == true }
        return (if (deletesToTrash) "They go to the Trash — you can put them back from eufiles' Trash (or the system's)."
            else "They're deleted for good — this computer has no Trash eufiles can use.") +
            if (inTracked) " Copies also stay in your eumeter backup." else ""
    }

    override val canTrack = true
    override fun track(loc: Loc) {
        val path = File(loc.path).absolutePath
        if (deskFolders.any { it.path == path }) return
        val g = Providers.fromPath(path)
        cfg.folders = cfg.folders + DeskFolder(UUID.randomUUID().toString().take(10), File(path).name.ifEmpty { "Computer" }, path, g.name, g.cloud)
        deskFolders = cfg.folders
        lastNote = "Keeping track of ${File(path).name} — your other devices will see it."
        refresh()
    }

    override val trash = FreedesktopTrash()
    override fun restoreFromTrash(id: String) = operate("Putting back…") { "Put back at ${trash.restore(id).absolutePath}" }
    override fun deleteFromTrash(id: String) = operate("Deleting for good…") { trash.deleteForever(id); "Deleted for good" }
    override fun emptyTrash() = operate("Emptying the Trash…") { trash.empty(); "Trash emptied" }

    companion object {
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val VERSION_DAYS = 30L
        private const val MASS_MIN = 200
        private const val MANIFEST = ".eufiles-backup.jsonl"
    }
}

/** The system's own folder dialog (zenity / kdialog) — native chrome stays native; Swing only as a last resort. */
fun pickDir(title: String): String? {
    for (cmd in listOf(
        listOf("zenity", "--file-selection", "--directory", "--title=$title"),
        listOf("kdialog", "--getexistingdirectory", System.getProperty("user.home") ?: "/", "--title", title),
    )) {
        try {
            val p = ProcessBuilder(cmd).start()
            val out = p.inputStream.bufferedReader().readText().trim()
            val code = p.waitFor()
            if (code == 0 && out.isNotBlank()) return out
            if (code == 1) return null
        } catch (_: Exception) {}
    }
    val ch = javax.swing.JFileChooser().apply { fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY; dialogTitle = title }
    return if (ch.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) ch.selectedFile.absolutePath else null
}

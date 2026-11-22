package com.eumeter.eufiles.desktop

import androidx.compose.runtime.Composable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.draganddrop.dragAndDropSource
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.draganddrop.dragData
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toComposeImageBitmap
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
import com.eumeter.ui.filesmanager.Collide
import com.eumeter.ui.filesmanager.Item
import com.eumeter.ui.filesmanager.PasteDone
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
    /** The family's safe write: a crash mid-write must never tear this device's identity and links. */
    private fun save() = com.eumeter.common.SafeFile.writeProperties(file, p, "eufiles desktop")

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

    fun pref(k: String): String? = p.getProperty("pref.$k")
    fun setPref(k: String, v: String?) { if (v == null) p.remove("pref.$k") else p.setProperty("pref.$k", v); save() }

    /** eumeter desktop's own setting, read the family's one way (eu-desk). */
    private fun eumeterDesktopFolder(): String? = com.eumeter.desk.EumeterDesktop.folder()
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
    /**
     * TWO LOCKS (docs/USABILITY_2026-11-21.md U68): the walk of the tracked folders, the backup and the lists'
     * publishing hold [walkLock]; a rename, a paste, a delete hold [opLock] — they shared one, so every small act
     * waited behind the walk and then re-walked every tracked folder itself.
     */
    private val walkLock = Mutex()
    private val opLock = Mutex()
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
    private var opBusy by mutableStateOf<String?>(null)
    private var walkBusy by mutableStateOf<String?>(null)
    override val busy: String? get() = opBusy ?: walkBusy
    override var problem by mutableStateOf<String?>(null)
    /** What the last walk said went wrong: the next walk takes back only its own words, never an operation's. */
    private var walkProblem: String? = null
    private fun walkSays(text: String) { walkProblem = text; problem = text }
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
    /** eusync installed (its .deb): only then is "Back up with eusync" offered. */
    override val eusyncHere: Boolean get() = File("/opt/eusync/bin/eusync").exists()

    init { refresh() }

    private fun rebuild() { catalog = Catalog(locals.values + remotes) }

    override fun refresh() = refresh(null)

    /** [only]: just these tracked folders (the ones an operation touched); the other devices' lists are then left as they are. */
    private fun refresh(only: Set<String>?) { scope.launch { walkLock.withLock { withContext(Dispatchers.IO) {
        // one failed walk must not leave "Reading…" on the screen for good, nor go unsaid
        runCatching { refreshNow(only) }.onFailure { walkSays("Couldn't finish reading your folders: ${it.message ?: "something stopped it"}.") }
        walkBusy = null
    } } } }

    private fun refreshNow(only: Set<String>?) {
        if (problem != null && problem == walkProblem) problem = null
        walkProblem = null
        val fresh = HashMap<String, Inventory>()
        for (f in deskFolders) {
            if (only != null && f.uid !in only) { locals[f.uid]?.let { fresh[f.uid] = it }; continue }
            walkBusy = "Reading ${f.name}…"
            val root = File(f.path)
            if (!root.isDirectory) { walkSays("Can't find “${f.name}” at ${f.path}."); continue }
            fresh[f.uid] = Inventory(source(f), withHashes(f, walk(root, f.showHidden)))
        }
        locals = fresh; rebuild()
        eumeter?.let { e ->
            val rec = File(e)
            for (f in deskFolders.filter { it.backup && (only == null || it.uid in only) }) {
                val inv = locals[f.uid] ?: continue
                runCatching { backup(rec, f, inv) }.onFailure { walkSays("Backing up “${f.name}” stopped: ${it.message}") }
            }
            if (deskFolders.any { it.backup }) {
                deskFolders = cfg.folders
                locals = locals.mapValues { (uid, inv) -> deskFolders.firstOrNull { it.uid == uid }?.let { Inventory(source(it).copy(indexedAt = inv.source.indexedAt), inv.entries) } ?: inv }
                rebuild()
            }
            walkBusy = "Sharing with your other devices…"
            runCatching { publish(rec) }.onFailure { walkSays("Couldn't write to the eumeter folder (${it.message}).") }
            if (only == null) {
                walkBusy = "Reading your other devices…"
                runCatching { remotes = readRemotes(rec) }.onFailure { walkSays("Couldn't read the eumeter folder (${it.message}).") }
            }
            rebuild()
        }
        walkBusy = null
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
            runCatching { val o = JSONObject(line); KeptCopy(o.getString("p"), o.optLong("s"), o.optLong("m"), o.optLong("r"), o.optString("h").ifBlank { null }) }.getOrNull()
        }.associateBy { it.path }.toMutableMap()

    private fun writeManifest(dir: File, m: Map<String, KeptCopy>) = writeAtomically(File(dir, MANIFEST),
        m.values.sortedBy { it.path }.joinToString("") { k ->
            JSONObject().put("p", k.path).put("s", k.size).put("m", k.modified).apply { if (k.removedAt > 0) put("r", k.removedAt); k.hash?.let { put("h", it) } }.toString() + "\n"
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
            walkBusy = "Backing up ${f.name}… %,d of %,d".format(i + 1, todo.size)
            val src = File(f.path, e.path)
            val dst = File(dir, e.path)
            dst.parentFile.mkdirs()
            if (dst.exists()) dst.renameTo(File(dst.parentFile, ".v$started-${dst.name}"))
            // read once, through a digest: the backup also learns the file's content fingerprint
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            java.security.DigestInputStream(src.inputStream().buffered(), digest).use { i -> dst.outputStream().use { i.copyTo(it) } }
            dst.setLastModified(src.lastModified())
            if (dst.length() != src.length()) { dst.delete(); error("${e.name} copied short") }
            manifest[e.path] = KeptCopy(e.path, e.size, e.modified, hash = digest.digest().joinToString("") { "%02x".format(it) })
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

    /** Files whose backup copy is current carry its SHA-256 in the shared listing (see the phone's Library.withHashes). */
    private fun withHashes(f: DeskFolder, entries: List<InvEntry>): List<InvEntry> {
        if (!f.backup) return entries
        val rec = eumeter ?: return entries
        val m = readManifest(backupDir(File(rec), deviceId, f.uid))
        return entries.map { e -> m[e.path]?.takeIf { k -> k.hash != null && k.removedAt == 0L && k.size == e.size && k.modified == e.modified }
            ?.let { e.copy(hash = it.hash) } ?: e }
    }

    override suspend fun removedInBackup(deviceId: String, uid: String): List<KeptCopy> {
        val rec = eumeter ?: return emptyList()
        return readManifest(backupDir(File(rec), deviceId, uid)).values.filter { it.removedAt > 0 }.sortedByDescending { it.removedAt }
    }

    override fun clearRemoved(deviceId: String, uid: String) = operate("Clearing…", touched = setOf(uid)) {
        val dir = backupDir(File(eumeter ?: error("No eumeter folder.")), deviceId, uid)
        val m = readManifest(dir)
        val gone = m.values.filter { it.removedAt > 0 }
        gone.forEach { File(dir, it.path).delete(); m.remove(it.path) }
        writeManifest(dir, m)
        "Cleared ${com.eumeter.ui.files.counted(gone.size, "deleted file")} from the backup"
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
            lastNote = "Linked “${File(path).name}”"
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

    // a file whose folder is no longer listed used to do nothing on a click; now it says so
    private fun gone(entry: InvEntry): File? { problem = "“${entry.name}” isn't there any more — its folder may have been moved or unlinked."; return null }
    override fun open(uid: String, entry: InvEntry) { (fileOf(uid, entry) ?: gone(entry))?.let(::xdgOpen) }
    override fun openWith(uid: String, entry: InvEntry) { (fileOf(uid, entry) ?: gone(entry))?.let { askOpenWith(it, entry.mime) } }

    // ── "Open with…" (2026-11-21): a real chooser, the apps this computer has
    // for the file's kind read from its desktop files and mimeapps.list
    // (eu-desk DesktopApps), the person's default first. Family apps are
    // listed like any other, never put first or forced. Until today the
    // desktop's "Open with…" only ran xdg-open, the same as Open.

    /** The file being opened with…, and what this computer has for it (null while it is read). */
    class OpenWithAsk(val file: File, val choice: com.eumeter.desk.DesktopApps.Choice?)
    var openWithAsk by mutableStateOf<OpenWithAsk?>(null)
    private val desktopApps by lazy { com.eumeter.desk.DesktopApps.system() }
    override val canOpenWith: Boolean get() = true
    override fun openItemWith(item: Item) = askOpenWith(File(item.loc.path), item.mime)

    private fun askOpenWith(f: File, mime: String?) {
        val ask = OpenWithAsk(f, null)
        openWithAsk = ask
        scope.launch {
            val choice = withContext(Dispatchers.IO) {
                runCatching { desktopApps.choiceFor(mime ?: mimeOf(f) ?: "application/octet-stream") }.getOrNull()
            }
            if (openWithAsk === ask) openWithAsk = if (choice != null) OpenWithAsk(f, choice) else {
                problem = "Couldn't read which apps this computer has."; null
            }
        }
    }

    /** Open the asked-about file with [app] (the chooser's tap). */
    fun openWithApp(app: com.eumeter.desk.DesktopApps.App) {
        val f = openWithAsk?.file ?: return
        openWithAsk = null
        desktopApps.launch(app, f).onFailure { problem = "Couldn't open ${f.name} with ${app.name}" + (it.message?.let { m -> ": $m" } ?: ".") }
    }
    override fun share(uid: String, entry: InvEntry) {}
    override fun openBackup(deviceId: String, uid: String, entry: InvEntry) {
        val f = eumeter?.let { File(backupDir(File(it), deviceId, uid), entry.path) }
        if (f == null || !f.exists()) problem = "The backup copy isn't in your eumeter folder on this computer yet — eusync may still be carrying it."
        else xdgOpen(f)
    }

    override fun transfer(fromDevice: String?, fromUid: String, entry: InvEntry, toUid: String, toDir: String, move: Boolean) {
        val verb = if (fromDevice != null) "Restoring" else if (move) "Moving" else "Copying"
        operate("$verb ${entry.name}…", touched = setOfNotNull(toUid, fromUid.takeIf { fromDevice == null && move })) {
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
                if (src.isDirectory) "$v " + com.eumeter.ui.files.counted(n, "file") else "$v ${entry.name}"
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
        val f = fileOf(uid, entry) ?: run { problem = "“${entry.name}” isn't there any more."; return }
        operate("Renaming…", touched = setOf(uid)) {
            val to = File(f.parentFile, newName)
            if (to.exists()) error("Something called “$newName” is already there.")
            if (!f.renameTo(to)) error("Couldn't rename ${f.name}.")
            "Renamed to $newName"
        }
    }

    override fun delete(uid: String, entry: InvEntry) {
        val f = fileOf(uid, entry) ?: run { problem = "“${entry.name}” isn't there any more."; return }
        operate("Deleting…", touched = setOf(uid)) {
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

    /**
     * Runs a change to files. Open listings reload at once ([browseVersion]); then ONLY the tracked folders it
     * [touched] are walked again, once the operation's lock is let go (U68) — null = all, empty = none.
     * [stoppable]: the progress bar offers Cancel ([cancelBusy]); the block asks [stop] between files and blocks.
     */
    private fun operate(what: String, touched: Set<String>? = emptySet(), stoppable: Boolean = false, block: () -> String?) {
        scope.launch {
            opLock.withLock {
                withContext(Dispatchers.IO) {
                    stop = false
                    canCancelBusy = stoppable
                    opBusy = what
                    var failed: String? = null
                    val note = runCatching { block() }.getOrElse { failed = it.message ?: "That didn't work."; null }
                    canCancelBusy = false
                    opBusy = null
                    browseVersion++
                    // the operation's own failure stays until dismissed (U3); a success clears the bar, as before
                    if (failed != null) problem = failed else if (note != null) problem = null
                    lastNote = note
                }
            }
            if (touched == null) refresh() else if (touched.isNotEmpty()) refresh(touched)
        }
    }

    // ── stopping a long copy or move (U65) ──
    @Volatile private var stop = false
    override var canCancelBusy by mutableStateOf(false); private set
    override fun cancelBusy() { if (canCancelBusy) { stop = true; opBusy = "Stopping…" } }
    private fun progress(text: String) { if (!stop) opBusy = text }
    /** The tracked folders these paths fall in — the only ones read again after the operation. */
    private fun touched(vararg paths: String?): Set<String> = paths.filterNotNull().mapNotNull { trackedSpot(Loc("fs", it))?.first }.toSet()

    @Composable override fun BackHandler(enabled: Boolean, onBack: () -> Unit) {}

    // ── browsing: the whole computer ─────────────────────────────────────────

    override var browseVersion by mutableStateOf(0); private set

    override val browseRoots: List<BrowseRoot> get() = buildList {
        add(BrowseRoot(Loc("fs", home.absolutePath), "Home", RootKind.HOME, freeBytes = home.usableSpace, totalBytes = home.totalSpace))
        addAll(driveRoots)
        add(BrowseRoot(Loc("fs", "/"), "Computer", RootKind.COMPUTER, "everything on this computer"))
    }

    /** Drives (mounted or not) and network places, looked at every few seconds so a plugged-in stick appears by itself. */
    private var driveRoots by mutableStateOf<List<BrowseRoot>>(emptyList())
    init {
        scope.launch {
            while (true) {
                val now = withContext(Dispatchers.IO) { runCatching { readDrives() + readNetwork() }.getOrDefault(emptyList()) }
                if (now != driveRoots) driveRoots = now
                kotlinx.coroutines.delay(3000)
            }
        }
    }

    /** Removable / hot-plugged drives from lsblk, plus anything mounted under /media, /run/media or /mnt. */
    private fun readDrives(): List<BrowseRoot> {
        val user = System.getProperty("user.name").orEmpty()
        val out = mutableListOf<BrowseRoot>()
        runCatching {
            val p = ProcessBuilder("lsblk", "-J", "-b", "-o", "PATH,LABEL,SIZE,MOUNTPOINT,RM,HOTPLUG,TYPE,FSTYPE").redirectErrorStream(true).start()
            val text = p.inputStream.bufferedReader().readText(); p.waitFor()
            fun flag(o: JSONObject, k: String) = o.opt(k).let { it == true || it == "1" || it == 1 }
            fun walk(a: JSONArray, removable: Boolean) {
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    val rm = removable || flag(o, "rm") || flag(o, "hotplug")
                    val fs = o.optString("fstype").takeIf { it.isNotEmpty() && it != "null" }
                    val mount = o.optString("mountpoint").takeIf { it.isNotEmpty() && it != "null" }
                    val path = o.optString("path")
                    val ours = mount != null && listOf("/media/", "/run/media/", "/mnt/").any { mount.startsWith(it) }
                    if (fs != null && fs != "swap" && o.optString("type") != "loop" && (rm || ours) && (mount == null || mount != "/" && !mount.startsWith("/boot") && !mount.startsWith("[SWAP]"))) {
                        val size = o.optLong("size")
                        val label = o.optString("label").takeIf { it.isNotEmpty() && it != "null" } ?: mount?.let { File(it).name } ?: "${humanBytes(size)} drive"
                        out += if (mount != null) { val m = File(mount)
                            BrowseRoot(Loc("fs", mount), label, RootKind.DRIVE, freeBytes = m.usableSpace, totalBytes = m.totalSpace, device = path, mounted = true, ejectable = rm || ours) }
                        else BrowseRoot(Loc("dev", path), label, RootKind.DRIVE, "not mounted · ${humanBytes(size)}", device = path, mounted = false)
                    }
                    o.optJSONArray("children")?.let { walk(it, rm) }
                }
            }
            walk(JSONObject(text).getJSONArray("blockdevices"), false)
        }
        // anything else mounted where drives go (lsblk missing, or a bind/fuse mount)
        listOf(File("/media/$user"), File("/run/media/$user"), File("/mnt")).flatMap { it.listFiles().orEmpty().toList() }
            .filter { it.isDirectory && it.canRead() && out.none { o -> o.loc.path == it.absolutePath } && (it.list()?.isNotEmpty() == true) }
            .forEach { out += BrowseRoot(Loc("fs", it.absolutePath), it.name, RootKind.DRIVE, freeBytes = it.usableSpace, totalBytes = it.totalSpace) }
        return out
    }

    /**
     * NETWORK PLACES the system has already connected — eufiles itself never
     * touches the network: GVFS mounts (/run/user/<uid>/gvfs: what the file
     * dialogs' "Connect to server" makes) and network filesystems in /proc/mounts.
     */
    private fun readNetwork(): List<BrowseRoot> {
        val out = mutableListOf<BrowseRoot>()
        val uid = runCatching { File("/proc/self/status").readLines().first { it.startsWith("Uid:") }.split(Regex("\\s+"))[1] }.getOrNull()
        File("/run/user/$uid/gvfs").listFiles().orEmpty().filter { it.isDirectory }.forEach { d ->
            val kv = d.name.substringAfter(':').split(',').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            val scheme = d.name.substringBefore(':').removeSuffix("-share")
            val label = listOfNotNull(kv["share"], kv["host"] ?: kv["server"]).joinToString(" on ").ifEmpty { d.name }
            out += BrowseRoot(Loc("fs", d.absolutePath), label, RootKind.NETWORK, scheme, device = "gvfs", ejectable = true)
        }
        runCatching { File("/proc/mounts").readLines() }.getOrDefault(emptyList()).forEach { line ->
            val f = line.split(' ')
            if (f.size > 2 && f[2] in setOf("cifs", "smb3", "nfs", "nfs4", "fuse.sshfs", "davfs", "fuse.rclone")) {
                val mp = f[1].replace("\\040", " ")
                out += BrowseRoot(Loc("fs", mp), File(mp).name, RootKind.NETWORK, "${f[2].removePrefix("fuse.")} · ${f[0]}")
            }
        }
        return out
    }

    private fun humanBytes(n: Long) = com.eumeter.ui.files.humanSize(n)

    private fun run(vararg cmd: String): String {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().readText().trim()
        if (p.waitFor() != 0) error(text.lineSequence().lastOrNull { it.isNotBlank() }?.removePrefix("Error ") ?: "That didn't work.")
        return text
    }

    /** Mount with udisks (as the desktop's own file manager does; it may ask for a password), then open it. */
    override fun mount(root: BrowseRoot, then: (Loc) -> Unit) {
        val dev = root.device ?: return
        scope.launch {
            opBusy = "Mounting ${root.label}…"
            val r = withContext(Dispatchers.IO) { runCatching { run("udisksctl", "mount", "-b", dev) } }
            opBusy = null
            r.onFailure { problem = "Couldn't mount ${root.label}: ${it.message}" }
            r.onSuccess { text ->
                val at = Regex(" at (.+?)\\.?$").find(text.lines().last())?.groupValues?.get(1)
                driveRoots = withContext(Dispatchers.IO) { readDrives() + readNetwork() }
                at?.let { then(Loc("fs", it)) }
            }
        }
    }

    override fun unmount(root: BrowseRoot) {
        scope.launch {
            opBusy = "Ejecting ${root.label}…"
            val r = withContext(Dispatchers.IO) { runCatching {
                if (root.device == "gvfs") run("gio", "mount", "-u", root.loc.path)
                else {
                    val dev = root.device ?: error("Not a drive.")
                    run("udisksctl", "unmount", "-b", dev)
                    // a USB stick: power it off too, so it's safe to pull out — only ever a removable / hot-plugged one, never an internal disk
                    val removable = runCatching { run("lsblk", "-n", "-d", "-o", "RM,HOTPLUG", dev) }.getOrDefault("").contains('1')
                    if (removable) runCatching { run("udisksctl", "power-off", "-b", dev) }
                }
            } }
            opBusy = null
            r.onFailure { problem = "Couldn't eject ${root.label}: ${it.message} — is a file on it still open?" }
            r.onSuccess { lastNote = "${root.label} can be removed" }
            driveRoots = withContext(Dispatchers.IO) { readDrives() + readNetwork() }
            browseVersion++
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

    // ── the basics every file manager has (2026-11-15) ──

    override fun pref(key: String) = cfg.pref(key)
    override fun setPref(key: String, value: String?) = cfg.setPref(key, value)

    /** The XDG user folders (~/.config/user-dirs.dirs, so renamed / translated ones are found), in Nautilus's order. */
    override val quickPlaces: List<BrowseRoot> by lazy {
        val dirs = runCatching { File(home, ".config/user-dirs.dirs").readLines() }.getOrDefault(emptyList()).mapNotNull { line ->
            Regex("""^XDG_([A-Z]+)_DIR="(.*)"$""").find(line.trim())?.destructured?.let { (k, v) -> k to v.replace("\$HOME", home.absolutePath) }
        }.toMap()
        listOf("DESKTOP" to RootKind.DESKTOP, "DOCUMENTS" to RootKind.DOCUMENTS, "DOWNLOAD" to RootKind.DOWNLOADS,
            "MUSIC" to RootKind.MUSIC, "PICTURES" to RootKind.PICTURES, "VIDEOS" to RootKind.VIDEOS).mapNotNull { (k, kind) ->
            val fallback = mapOf("DESKTOP" to "Desktop", "DOCUMENTS" to "Documents", "DOWNLOAD" to "Downloads", "MUSIC" to "Music", "PICTURES" to "Pictures", "VIDEOS" to "Videos")[k]!!
            val f = File(dirs[k] ?: File(home, fallback).absolutePath)
            f.takeIf { it.isDirectory && it.absolutePath != home.absolutePath }?.let { BrowseRoot(Loc("fs", it.absolutePath), it.name, kind) }
        }
    }

    /** The desktop's own recent list (~/.local/share/recently-used.xbel — what every GTK app writes), files still there. */
    override suspend fun recent(limit: Int): List<Item> = withContext(Dispatchers.IO) {
        val xbel = File(home, ".local/share/recently-used.xbel").takeIf { it.isFile } ?: return@withContext emptyList()
        Regex("""<bookmark\s([^>]*)>""").findAll(xbel.readText()).mapNotNull { m ->
            val attrs = m.groupValues[1]
            fun attr(n: String) = Regex("""\b$n="([^"]*)"""").find(attrs)?.groupValues?.get(1)
            val href = attr("href")?.takeIf { it.startsWith("file://") } ?: return@mapNotNull null
            val f = runCatching { File(java.net.URI(href.replace("&amp;", "&"))) }.getOrNull()?.takeIf { it.isFile && !it.name.startsWith(".") } ?: return@mapNotNull null
            val at = (attr("modified") ?: attr("visited"))?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: f.lastModified()
            at to f
        }.sortedByDescending { it.first }.map { it.second }.distinctBy { it.absolutePath }.take(limit)
            .map { f -> Item(Loc("fs", f.absolutePath), f.name, false, f.length(), f.lastModified(), mimeOf(f)) }.toList()
    }

    /** The desktop's thumbnail cache first (videos, PDFs — whatever the system already drew), else the picture itself, read small. */
    override suspend fun thumbnail(item: Item, px: Int): androidx.compose.ui.graphics.ImageBitmap? = withContext(Dispatchers.IO) {
        val f = File(item.loc.path).takeIf { it.isFile } ?: return@withContext null
        val md5 = java.security.MessageDigest.getInstance("MD5").digest(f.toPath().toUri().toString().toByteArray())
            .joinToString("") { "%02x".format(it) }
        for (size in listOf(if (px > 128) "large" else "normal", "normal", "large", "x-large")) {
            val t = File(home, ".cache/thumbnails/$size/$md5.png")
            if (t.isFile && t.lastModified() >= f.lastModified()) return@withContext runCatching { javax.imageio.ImageIO.read(t)?.toComposeImageBitmap() }.getOrNull()
        }
        if (com.eumeter.ui.files.FileKinds.of(f.name, item.mime) != com.eumeter.ui.files.FileKind.IMAGE || f.length() > 64L shl 20) return@withContext null
        runCatching {
            javax.imageio.ImageIO.createImageInputStream(f).use { iis ->
                val r = javax.imageio.ImageIO.getImageReaders(iis).asSequence().firstOrNull() ?: return@runCatching null
                try {
                    r.input = iis
                    val step = maxOf(1, minOf(r.getWidth(0), r.getHeight(0)) / px)
                    r.read(0, r.defaultReadParam.apply { setSourceSubsampling(step, step, 0, 0) }).toComposeImageBitmap()
                } finally { r.dispose() }
            }
        }.getOrNull()
    }

    override val canNewFile = true
    override fun newFile(dir: Loc, name: String) = newFile(dir, name) {}
    override fun newFile(dir: Loc, name: String, then: (Boolean) -> Unit) = operate("Making “$name”…", touched(dir.path)) {
        val f = File(dir.path, name)
        val made = runCatching {
            if (f.exists()) error("Something called “$name” is already there.")
            if (!f.createNewFile()) error("Couldn't make “$name”.")
        }
        then(made.isSuccess); made.getOrThrow()
        "Made ${f.name}"
    }
    override fun pathOf(loc: Loc): String? = loc.path.takeIf { loc.root == "fs" }
    override fun locOfPath(text: String): Loc? {
        val t = text.trim().let { if (it == "~" || it.startsWith("~/")) home.absolutePath + it.drop(1) else it }
            .let { if (it.startsWith("file://")) runCatching { java.net.URI(it).path }.getOrDefault(it) else it }
        val f = File(t).takeIf { it.isAbsolute }?.canonicalFile ?: return null
        return when { f.isDirectory -> Loc("fs", f.absolutePath); f.isFile -> f.parentFile?.let { Loc("fs", it.absolutePath) }; else -> null }
    }
    override fun changeStamp(loc: Loc): Long? = if (loc.root == "fs") File(loc.path).lastModified() else null

    override val canTerminal = true

    /** "Put on home": eumeter's family socket takes it and asks there. Offered while eumeter runs. */
    override val canPutOnHome: Boolean get() = com.eumeter.desk.XdgPaths.socket("eumeter").exists()
    override fun putOnHome(loc: Loc, label: String) {
        val link = com.eumeter.ui.filesmanager.FolderLinks.of(loc, label)
        Thread({
            val ok = com.eumeter.desk.FamilySocket.ask(com.eumeter.common.EuApps.EUMETER,
                org.json.JSONObject().put("op", "pin").put("link", link.format()).put("label", label), timeoutMs = 3_000) != null
            if (!ok) problem = "eumeter isn't running — open it, then try again."
        }, "eufiles-pin").apply { isDaemon = true }.start()
    }
    /** The system's terminal (whichever the desktop set up), started in [dir]. */
    override fun openTerminal(dir: Loc) {
        val d = File(dir.path)
        val tried = listOf(listOf("xdg-terminal-exec"), listOf("x-terminal-emulator"), listOf("gnome-terminal"), listOf("kgx"), listOf("konsole"),
            listOf("xfce4-terminal"), listOf("mate-terminal"), listOf("tilix"), listOf("alacritty"), listOf("kitty"), listOf("xterm"))
        val ok = tried.any { cmd -> runCatching { ProcessBuilder(cmd).directory(d).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start(); true }.getOrDefault(false) }
        if (!ok) problem = "No terminal found on this computer."
    }

    override fun newFolder(dir: Loc, name: String) = newFolder(dir, name) {}
    override fun newFolder(dir: Loc, name: String, then: (Boolean) -> Unit) = operate("Making “$name”…", touched(dir.path)) {
        val f = File(dir.path, name)
        val made = runCatching {
            if (f.exists()) error("Something called “$name” is already there.")
            if (!f.mkdirs()) error("Couldn't make “$name” here.")
        }
        then(made.isSuccess); made.getOrThrow()
        "Made $name"
    }

    /** To the system Trash where there is one (`gio trash`), else gone for good. Throws with words when it can't. */
    private fun bin(f: File) {
        if (deletesToTrash) {
            val p = ProcessBuilder("gio", "trash", f.absolutePath).redirectErrorStream(true).start()
            val said = p.inputStream.bufferedReader().readText().trim()
            if (p.waitFor() != 0) error("the Trash wouldn't take it" + if (said.isNotEmpty()) " ($said)" else "")
        } else if (!f.deleteRecursively()) error("it couldn't be deleted")
    }

    override fun paste(items: List<Item>, into: Loc, move: Boolean) = paste(items, into, move, emptyMap()) {}

    /**
     * COPY / MOVE (U65, U117, F1): the bar shows "12 of 340" and Cancel; each name already taken is treated as the
     * person chose (Replace sends the one that's there to the Trash first); and it ends in a sentence that says how
     * many of how many were done and, when it stopped early, at what and why. [then] hears what really landed.
     */
    override fun paste(items: List<Item>, into: Loc, move: Boolean, collide: Map<String, Collide>, then: (PasteDone) -> Unit) =
        operate(if (move) "Moving…" else "Copying…", touched(into.path, *(if (move) items.map { File(it.loc.path).parent } else emptyList()).toTypedArray()), stoppable = true) {
        val dir = File(into.path)
        var n = 0
        // PROGRESS: count first, then "Copying 12 of 340 · name" as it goes
        val (total, bytes) = FileWalk.count(items.map { File(it.loc.path) })
        var done = 0
        val verb = if (move) "Moving" else "Copying"
        val verbed = if (move) "Moved" else "Copied"
        val tick: (String) -> Unit = { name -> done++; progress("$verb %,d of %,d (%s) · %s".format(done, total, com.eumeter.ui.files.humanSize(bytes), name)) }
        val landed = ArrayList<Pair<Item, Item>>()
        var skipped = 0; var replaced = 0
        for (i in items) {
            try {
                if (stop) throw com.eumeter.ui.files.core.OpStopped()
                val src = File(i.loc.path)
                if (src.isDirectory && FileWalk.isInside(dir, src)) error("Can't put “${src.name}” inside itself.")
                var dst = File(dir, src.name)
                if (dst.exists()) {
                    // the very thing being pasted, or a folder that holds it, is never "replaced": both are kept
                    val self = dst.canonicalFile == src.canonicalFile || FileWalk.isInside(src, dst)
                    when (collide[src.name] ?: Collide.KEEP_BOTH) {
                        Collide.SKIP -> { skipped++; continue }
                        Collide.REPLACE -> if (self) dst = File(dir, FileWalk.freeName(dir, src.name)) else { bin(dst); replaced++ }
                        Collide.KEEP_BOTH -> dst = File(dir, FileWalk.freeName(dir, src.name))
                    }
                }
                if (move) FileWalk.move(src, dst, tick) { stop } else n += FileWalk.copyFresh(src, dst, tick) { stop }
                landed += i to i.copy(loc = Loc("fs", dst.absolutePath), name = dst.name)
            } catch (e: Throwable) {
                // one that fails stops the rest: how far it got and where, in words — and the screen is told what DID land
                val why = com.eumeter.ui.files.core.OpWords.partial(verbed, landed.size, items.size - skipped, i.name, e) +
                    if (replaced > 0) (if (deletesToTrash) " What was replaced is in the Trash." else " What was replaced is gone.") else ""
                then(PasteDone(landed, skipped, replaced, failed = why))
                error(why)
            }
        }
        then(PasteDone(landed, skipped, replaced))
        (if (landed.isEmpty()) "Nothing " + verbed.lowercase() else if (move) "Moved " + com.eumeter.ui.files.counted(landed.size, "item") else "Copied " + com.eumeter.ui.files.counted(n, "file")) +
            (if (replaced > 0) " · replaced $replaced" else "") + (if (skipped > 0) " · skipped $skipped" else "")
    }

    override fun renameItem(item: Item, newName: String) = renameItem(item, newName) {}
    override fun renameItem(item: Item, newName: String, then: (Boolean) -> Unit) = operate("Renaming…", touched(item.loc.path)) {
        val f = File(item.loc.path); val to = File(f.parentFile, newName)
        val r = runCatching {
            if (to.exists()) error("Something called “$newName” is already there.")
            if (!f.renameTo(to)) error("Couldn't rename ${f.name}.")
        }
        then(r.isSuccess); r.getOrThrow()
        "Renamed to $newName"
    }

    override fun trashItems(items: List<Item>) = trashItems(items) {}
    override fun trashItems(items: List<Item>, then: (List<Item>) -> Unit) = operate("Deleting…", touched(*items.map { File(it.loc.path).parent }.toTypedArray())) {
        val gone = ArrayList<Item>()
        for (i in items) {
            try { bin(File(i.loc.path)); gone += i }
            catch (e: Throwable) {
                then(gone)
                // how many went before it stopped, and at what
                error(com.eumeter.ui.files.core.OpWords.partial(if (deletesToTrash) "Moved to the Trash" else "Deleted", gone.size, items.size, i.name, e))
            }
        }
        then(gone)
        if (deletesToTrash) "Moved ${com.eumeter.ui.files.counted(items.size, "item")} to the Trash" else "Deleted " + com.eumeter.ui.files.counted(items.size, "item") + " forever"
    }
    override fun trashKeeps(loc: Loc) = deletesToTrash
    /** "Find a file" walks the home folder (the whole computer would take minutes and find the system's files). */
    override val searchRoots: List<Loc> get() = listOf(Loc("fs", home.absolutePath))
    /** A search stays out of the Trash and the caches. */
    override fun searchSkips(item: Item): Boolean = item.loc.path == File(home, ".local/share/Trash").absolutePath || item.loc.path == File(home, ".cache").absolutePath

    override fun deleteWords(items: List<Item>): String {
        val inTracked = items.any { trackedSpot(it.loc)?.let { (uid, _) -> deskFolders.firstOrNull { f -> f.uid == uid }?.backup } == true }
        // one thing is "it", several are "them"
        val one = items.size == 1
        return (if (deletesToTrash) (if (one) "It goes to the Trash — you can put it back from eufiles' Trash (or the system's)." else "They go to the Trash — you can put them back from eufiles' Trash (or the system's).")
            else (if (one) "It's" else "They're") + " deleted forever — this computer has no Trash eufiles can use. There is no Undo.") +
            if (inTracked) (if (one) " A copy also stays in your eumeter backup." else " Copies also stay in your eumeter backup.") else ""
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

    // ── archives, duplicates, drag and drop ──
    override fun canOpenArchive(item: Item) = !item.isDir && com.eumeter.ui.files.core.Archives.isArchive(item.name)
    override suspend fun archiveEntries(item: Item) = com.eumeter.ui.files.core.Archives.list(File(item.loc.path))
    /**
     * One entry, shown by the system's viewer: unpacked as a READ-ONLY
     * temporary file (the folder is emptied before each one), the archive
     * untouched and nothing extracted beside it.
     */
    override fun openArchiveEntry(item: Item, entry: com.eumeter.ui.files.core.Archives.Entry) {
        scope.launch(Dispatchers.IO) {
            val dir = File(System.getProperty("user.home"), ".cache/eufiles/opened")
            runCatching {
                dir.listFiles()?.forEach { it.setWritable(true); it.delete() }
                dir.mkdirs()
                com.eumeter.ui.files.core.Archives.readEntry(File(item.loc.path), entry.path, File(dir, entry.name.ifEmpty { "file" }), com.eumeter.ui.files.FileLimits.INNER_BYTES.toLong())
                    .also { it.setReadOnly() }
            }.onSuccess(::xdgOpen)
                .onFailure { problem = it.message?.takeIf { m -> m.startsWith("“") } ?: "Couldn't open ${entry.name} — the archive may be damaged." }
        }
    }
    override fun extract(item: Item, into: Loc, only: Set<String>?) = operate("Extracting ${item.name}…", touched(into.path)) {
        val out = com.eumeter.ui.files.core.Archives.extract(File(item.loc.path), File(into.path), only) { n, name -> progress("Extracting %,d · %s".format(n, name)) }
        "Extracted into ${out.name}"
    }
    override fun canCompress(items: List<Item>) = items.isNotEmpty()
    override fun compress(items: List<Item>, into: Loc, zipName: String) = operate("Compressing…", touched(into.path)) {
        val dir = File(into.path)
        val zip = File(dir, FileWalk.freeName(dir, zipName))
        val n = runCatching { com.eumeter.ui.files.core.Archives.compress(items.map { File(it.loc.path) }, zip) { k, name -> progress("Compressing %,d · %s".format(k, name)) } }
            .getOrElse { zip.delete(); throw it }
        "Packed ${com.eumeter.ui.files.counted(n, "file")} into ${zip.name}"
    }
    override suspend fun duplicates(onProgress: (String) -> Unit): List<com.eumeter.ui.files.core.Duplicates.Group> {
        val cands = com.eumeter.ui.files.core.Duplicates.candidates(locals.values.toList())
        val total = cands.sumOf { it.size }
        return com.eumeter.ui.files.core.Duplicates.confirm(cands, { p ->
            deskFolders.firstOrNull { it.uid == p.source.uid }?.let { f -> runCatching { File(f.path, p.entry.path).inputStream().use { com.eumeter.ui.files.core.Hashing.sha256(it) } }.getOrNull() }
        }) { n -> onProgress("Comparing %,d of %,d files of the same size…".format(n, total)) }
    }
    override fun itemOf(place: Catalog.Place): Item? {
        if (place.source.deviceId != deviceId) return null
        val f = deskFolders.firstOrNull { it.uid == place.source.uid }?.let { File(it.path, place.entry.path) } ?: return null
        return Item(Loc("fs", f.absolutePath), f.name, false, place.entry.size, place.entry.modified, place.entry.mime)
    }
    /** Files dragged in from another app land in this folder — copied, never moved (the other app still has them). */
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
    @Composable override fun dropTarget(into: Loc): androidx.compose.ui.Modifier {
        val target = androidx.compose.runtime.remember(into) {
            object : androidx.compose.ui.draganddrop.DragAndDropTarget {
                override fun onDrop(event: androidx.compose.ui.draganddrop.DragAndDropEvent): Boolean {
                    val data = event.dragData() as? androidx.compose.ui.draganddrop.DragData.FilesList ?: return false
                    val files = data.readFiles().mapNotNull { runCatching { File(java.net.URI(it)) }.getOrNull() }.filter { it.exists() }
                    if (files.isEmpty()) return false
                    paste(files.map { f -> Item(Loc("fs", f.absolutePath), f.name, f.isDirectory) }, into, move = false)
                    return true
                }
            }
        }
        return androidx.compose.ui.Modifier.dragAndDropTarget(
            shouldStartDragAndDrop = { it.dragData() is androidx.compose.ui.draganddrop.DragData.FilesList }, target = target)
    }

    /** Drag files out to other apps (a file manager, an email, an editor): offered as a plain file list, copied by the receiver. */
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
    @Composable override fun dragSource(items: () -> List<Item>): androidx.compose.ui.Modifier =
        androidx.compose.ui.Modifier.dragAndDropSource(drawDragDecoration = {}) {
            detectDragGestures(onDragStart = {
                val files = items().map { File(it.loc.path) }.filter { it.exists() }
                if (files.isNotEmpty()) startTransfer(androidx.compose.ui.draganddrop.DragAndDropTransferData(
                    transferable = androidx.compose.ui.draganddrop.DragAndDropTransferable(FileListTransfer(files)),
                    supportedActions = listOf(androidx.compose.ui.draganddrop.DragAndDropTransferAction.Copy),
                ))
            }, onDrag = { _, _ -> })
        }

    // ── eumeter's cabinets and rooms (read-only) ──
    override val recordAccess: com.eumeter.ui.files.core.RecordAccess? get() = eumeter?.let { root ->
        object : com.eumeter.ui.files.core.RecordAccess {
            override fun open(rel: String) = File(root, rel).takeIf { it.isFile }?.inputStream()
            override fun list(rel: String) = File(root, rel).listFiles()?.map { com.eumeter.ui.files.core.RecordAccess.Child(it.name, it.isDirectory, it.length(), it.lastModified()) }
        }
    }
    /** A note's readable copy, opened as a READ-ONLY temporary file: eumeter never reads the copy back, so editing it would be lost. */
    override fun openRecordFile(rel: String, name: String, mime: String?) {
        val src = eumeter?.let { File(it, rel) }?.takeIf { it.isFile } ?: run { problem = "That note's copy isn't in the eumeter folder."; return }
        val dir = File(System.getProperty("user.home"), ".cache/eufiles/read-only").apply { mkdirs() }
        val tmp = File(dir, name)
        runCatching { tmp.setWritable(true); src.copyTo(tmp, overwrite = true); tmp.setReadOnly() }
            .onFailure { problem = "Couldn't open ${src.name}."; return }
        lastNote = "Opened a read-only copy — change the note in eumeter."
        xdgOpen(tmp)
    }

    // ── eumeter, asked (docs/EUFILES_RECORD_OPS.md) — over eumeter's family socket, while it runs ──
    override val recordPath: String? get() = eumeter?.let { File(it).absolutePath }
    override val canOpenInEumeter: Boolean get() = com.eumeter.desk.XdgPaths.socket(com.eumeter.common.EuApps.EUMETER.name).exists()
    override fun openInEumeter(link: com.eumeter.common.EuLink) {
        Thread({
            val r = com.eumeter.desk.FamilySocket.ask(com.eumeter.common.EuApps.EUMETER,
                JSONObject().put("op", com.eumeter.ui.files.core.EumeterAsks.OPEN).put("link", link.format()), timeoutMs = 3_000)
            when {
                r == null -> problem = "eumeter isn't running — open it, then try again."
                !r.optBoolean("ok") -> problem = "eumeter couldn't find “${link.title()}” — it may have been deleted, or be in a room this computer doesn't hold."
            }
        }, "eufiles-open-in-eumeter").apply { isDaemon = true }.start()
    }
    override suspend fun eumeterOffers(): Set<String> = withContext(Dispatchers.IO) {
        val r = com.eumeter.desk.FamilySocket.ask(com.eumeter.common.EuApps.EUMETER, JSONObject().put("op", "hello"), timeoutMs = 800)
            ?: return@withContext emptySet()
        r.optJSONArray("offers")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }.orEmpty()
    }
    /**
     * `{"op":"delete-room","room":<uid>,"name":…,"from":"eufiles"}` and the like:
     * eumeter answers at once (`{ok:true}` = it is asking the person now) and
     * comes forward with its own confirmation; the listing follows whatever it does.
     */
    override suspend fun askEumeter(op: String, args: Map<String, String>): String? = withContext(Dispatchers.IO) {
        val req = JSONObject().put("op", op).put(com.eumeter.ui.files.core.EumeterAsks.ARG_FROM, com.eumeter.common.EuApps.EUFILES.name)
        args.forEach { (k, v) -> req.put(k, v) }
        val r = com.eumeter.desk.FamilySocket.ask(com.eumeter.common.EuApps.EUMETER, req, timeoutMs = 3_000)
            ?: return@withContext "eumeter isn't running, or can't be asked that yet — open it and delete it there."
        if (r.optBoolean("ok")) null else when (r.optString("error")) {
            "not-found" -> "eumeter doesn't have that any more — it may already be deleted."
            "busy" -> "eumeter is in the middle of something — try again in a moment."
            else -> "eumeter said no (${r.optString("error").ifBlank { "no reason given" }})."
        }
    }

    override val trash = FreedesktopTrash()
    override fun restoreFromTrash(id: String) = operate("Putting back…", touched = null) { "Put back at ${trash.restore(id).absolutePath}" }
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

/** The AWT shape other desktop apps understand for "these files". */
private class FileListTransfer(private val files: List<File>) : java.awt.datatransfer.Transferable {
    private val uriList = java.awt.datatransfer.DataFlavor("text/uri-list;class=java.lang.String")
    override fun getTransferDataFlavors() = arrayOf(java.awt.datatransfer.DataFlavor.javaFileListFlavor, uriList)
    override fun isDataFlavorSupported(f: java.awt.datatransfer.DataFlavor) = f in transferDataFlavors
    override fun getTransferData(f: java.awt.datatransfer.DataFlavor): Any = when (f) {
        java.awt.datatransfer.DataFlavor.javaFileListFlavor -> files
        uriList -> files.joinToString("\r\n") { it.toURI().toString() }
        else -> throw java.awt.datatransfer.UnsupportedFlavorException(f)
    }
}

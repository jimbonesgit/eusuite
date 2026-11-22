package com.eumeter.eufiles

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.ui.files.core.Catalog
import com.eumeter.ui.files.core.InvSource
import com.eumeter.ui.files.core.Inventory
import com.eumeter.ui.files.core.InventoryCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Everything eufiles knows, as observable state: this device's folders
 * (indexed live), every other device's inventories (read from the eumeter
 * folder), and the [Catalog] that joins them.
 *
 * Inventories are written to `<eumeter folder>/eufiles/inventory/<device>/`
 * only when something changed (or once a day, so "last seen" stays true) —
 * no write when nothing changed, the rule that keeps sync clients calm.
 * Each folder's last inventory is also cached in the app's own storage, so
 * the screen fills instantly while a fresh walk runs.
 */
class Library(private val ctx: Context, private val scope: CoroutineScope) {
    val store = Store(ctx)
    private val saf = Saf(ctx.contentResolver)
    /**
     * TWO LOCKS, NOT ONE (docs/USABILITY_2026-11-21.md U68). The walk of every tracked folder, the backup and the
     * publishing of the lists hold [walkLock]; a rename, a paste, a delete hold [opLock]. They shared one, so a
     * rename waited behind the walk every return to the app starts — and then re-walked everything itself.
     */
    private val walkLock = Mutex()
    private val opLock = Mutex()

    /** This device's folders: uid → its inventory and each path's document id. */
    class Local(val folder: LinkedFolder, val inventory: Inventory, val docIds: Map<String, String>)

    var locals by mutableStateOf<Map<String, Local>>(emptyMap()); private set
    var remotes by mutableStateOf<List<Inventory>>(emptyList()); private set
    var catalog by mutableStateOf(Catalog(emptyList())); private set
    private var opBusy by mutableStateOf<String?>(null)
    private var walkBusy by mutableStateOf<String?>(null)
    /** What is happening now ("Copying 12 of 340", else "Reading Camera… 1,250"), or null when idle. */
    val busy: String? get() = opBusy ?: walkBusy
    /** The last thing that went wrong, said plainly; cleared on the next success. */
    var problem by mutableStateOf<String?>(null)
    /** What the last walk said went wrong: the next walk takes back only its own words, never an operation's. */
    private var walkProblem: String? = null
    private fun walkSays(text: String) { walkProblem = text; problem = text }
    var folders by mutableStateOf(store.folders); private set
    var deviceName by mutableStateOf(store.deviceName); private set
    var recordConnected by mutableStateOf(store.recordTree != null); private set

    private val cacheDir get() = File(ctx.filesDir, "inventory").apply { mkdirs() }

    init { loadCached() }

    private fun rebuild() { catalog = Catalog(locals.values.map { it.inventory } + remotes) }

    private fun loadCached() {
        val m = HashMap<String, Local>()
        for (f in store.folders) {
            val inv = runCatching { InventoryCodec.decode(File(cacheDir, "${f.uid}.jsonl").readText()) }.getOrNull() ?: continue
            m[f.uid] = Local(f, inv, emptyMap())
        }
        locals = m
        remotes = runCatching { File(cacheDir, "remotes").listFiles()?.mapNotNull { InventoryCodec.decode(it.readText()) } }.getOrNull().orEmpty()
        rebuild()
    }

    /**
     * Re-walk the linked folders, publish this device's inventories, read everyone else's. [only]: just these
     * folders (the ones an operation touched) — then the other devices' lists, which it can't have changed, are
     * left as they are.
     */
    fun refresh(only: Set<String>? = null) = scope.launch { walkLock.withLock { withContext(Dispatchers.IO) {
        // one failed walk must not leave "Reading…" on the screen for good, nor go unsaid
        runCatching { refreshNow(only) }.onFailure { walkSays("Couldn't finish reading your folders: ${it.message ?: "something stopped it"}.") }
        walkBusy = null
    } } }

    private fun refreshNow(only: Set<String>?) {
        if (problem != null && problem == walkProblem) problem = null
        walkProblem = null
        val fresh = HashMap(locals)
        for (f in store.folders) {
            if (only != null && f.uid !in only) continue
            walkBusy = "Reading ${f.name}…"
            val tree = Uri.parse(f.treeUri)
            val walk = if (f.path != null) runCatching {
                Saf.Walk(com.eumeter.ui.files.core.FileWalk.walk(File(f.path), f.showHidden, androidTop = true), emptyMap())
            }.getOrNull()
            else runCatching { saf.walk(tree, f.showHidden) { n -> walkBusy = "Reading ${f.name}… %,d".format(n) } }.getOrNull()
            if (walk == null) { walkSays("Can't read “${f.name}” — find it again in Settings."); continue }
            val inv = Inventory(source(f), withHashes(f, walk.entries))
            fresh[f.uid] = Local(f, inv, walk.docIds)
            runCatching { File(cacheDir, "${f.uid}.jsonl").writeText(InventoryCodec.encode(inv)) }
        }
        fresh.keys.retainAll(store.folders.map { it.uid }.toSet())
        // the folders an operation touched: merged into what is known now (a full walk may have landed meanwhile)
        locals = if (only == null) fresh else locals.filterKeys { k -> store.folders.any { it.uid == k } } + fresh.filterKeys { it in only }
        rebuild()
        store.recordTree?.takeIf { tree ->
            // the eumeter folder reached by path needs All-files access; said once, plainly, when that was taken away
            (!Saf.isPath(tree) || PhoneStorage.hasFullAccess(ctx)).also { ok ->
                if (!ok) walkSays("eufiles no longer has all-files access, so it can't reach the eumeter folder — connect it again in Settings.")
            }
        }?.let { tree ->
            // BACK UP WITH EUSYNC: copy what changed into the eumeter folder first,
            // so the inventories published next already say it's kept.
            for (f in store.folders.filter { it.backup && (only == null || it.uid in only) }) {
                val l = locals[f.uid] ?: continue
                if (l.docIds.isEmpty()) continue
                runCatching { backup(tree, l) }.onFailure { walkSays("Backing up “${f.name}” stopped: ${it.message}") }
            }
            if (store.folders.any { it.backup }) {
                folders = store.folders
                locals = locals.mapValues { (uid, l) -> store.folders.firstOrNull { it.uid == uid }?.let { f ->
                    Local(f, Inventory(source(f).copy(indexedAt = l.inventory.source.indexedAt), l.inventory.entries), l.docIds) } ?: l }
                rebuild()
            }
            walkBusy = "Sharing with your other devices…"
            runCatching { publish(tree) }.onFailure { walkSays("Couldn't write to the eumeter folder (${it.message}).") }
            if (only == null) {
                walkBusy = "Reading your other devices…"
                runCatching { remotes = readRemotes(tree) }.onFailure { walkSays("Couldn't read the eumeter folder (${it.message}).") }
            }
            rebuild()
        }
        walkBusy = null
    }

    private fun source(f: LinkedFolder) = InvSource(
        uid = f.uid, name = f.name, deviceId = store.deviceId, deviceName = store.deviceName,
        provider = f.provider, cloudBacked = f.cloud, rootHint = "${f.provider} › ${f.name}",
        indexedAt = System.currentTimeMillis(), backup = f.backup, backedUpAt = f.backedUpAt,
        backupExcluded = f.excluded,
    )

    /** This device's inventories into the eumeter folder; stale ones (unlinked folders) removed. */
    private fun publish(tree: Uri) {
        val root = saf.rootDocId(tree)
        val dir = InventoryCodec.DIR.split('/').fold(root) { id, part -> saf.ensureDir(tree, id, part) }
        val mine = saf.ensureDir(tree, dir, store.deviceId)
        val existing = saf.children(tree, mine).associateBy { it.name }
        for (l in locals.values) {
            val name = "${l.folder.uid}.jsonl"
            val old = existing[name]?.let { saf.readText(saf.docUri(tree, it.docId)) }?.let(InventoryCodec::decode)
            val stale = old == null || InventoryCodec.body(old) != InventoryCodec.body(l.inventory) ||
                l.inventory.source.indexedAt - old.source.indexedAt > DAY_MS
            if (stale) saf.writeText(tree, mine, name, InventoryCodec.encode(l.inventory))
        }
        val keep = locals.keys.map { "$it.jsonl" }.toSet()
        existing.values.filter { !it.isDir && it.name.endsWith(".jsonl") && it.name !in keep }
            .forEach { saf.delete(saf.docUri(tree, it.docId)) }
    }

    private fun readRemotes(tree: Uri): List<Inventory> {
        val root = saf.rootDocId(tree)
        val eufiles = saf.children(tree, root).firstOrNull { it.isDir && it.name == "eufiles" } ?: return emptyList()
        val inv = saf.children(tree, eufiles.docId).firstOrNull { it.isDir && it.name == "inventory" } ?: return emptyList()
        val out = ArrayList<Inventory>()
        for (dev in saf.children(tree, inv.docId)) {
            if (!dev.isDir || dev.name == store.deviceId) continue
            for (f in saf.children(tree, dev.docId)) {
                if (f.isDir || !f.name.endsWith(".jsonl")) continue
                saf.readText(saf.docUri(tree, f.docId))?.let(InventoryCodec::decode)?.let { out += it }
            }
        }
        // cache for an instant start next time
        val rdir = File(cacheDir, "remotes").apply { deleteRecursively(); mkdirs() }
        out.forEachIndexed { i, x -> runCatching { File(rdir, "$i.jsonl").writeText(InventoryCodec.encode(x)) } }
        return out
    }

    // ── back up with eusync ──────────────────────────────────────────────────

    /** One line of a backup's manifest: what was copied, and whether the original has since gone. */
    /** [hash] = SHA-256 of the copy, taken while copying (no extra read). */
    class Kept(val path: String, val size: Long, val modified: Long, val removedAt: Long = 0L, val hash: String? = null)

    private fun backupRoot(tree: Uri, deviceId: String, uid: String, create: Boolean): String? {
        val root = saf.rootDocId(tree)
        val parts = listOf("eufiles", "backup", deviceId, uid)
        return if (create) parts.fold(root) { id, p -> saf.ensureDir(tree, id, p) } else saf.find(tree, root, parts.joinToString("/"))
    }

    private fun readManifest(tree: Uri, dir: String): MutableMap<String, Kept> {
        val doc = saf.children(tree, dir).firstOrNull { it.name == MANIFEST } ?: return mutableMapOf()
        val text = saf.readText(saf.docUri(tree, doc.docId)) ?: return mutableMapOf()
        return text.lineSequence().filter { it.isNotBlank() }.mapNotNull { line ->
            runCatching { val o = org.json.JSONObject(line); Kept(o.getString("p"), o.optLong("s"), o.optLong("m"), o.optLong("r"), o.optString("h").ifBlank { null }) }.getOrNull()
        }.associateBy { it.path }.toMutableMap()
    }

    private fun writeManifest(tree: Uri, dir: String, m: Map<String, Kept>) {
        val text = m.values.sortedBy { it.path }.joinToString("") { k ->
            org.json.JSONObject().put("p", k.path).put("s", k.size).put("m", k.modified).apply { if (k.removedAt > 0) put("r", k.removedAt); k.hash?.let { put("h", it) } }.toString() + "\n"
        }
        saf.writeText(tree, dir, MANIFEST, text)
    }

    /**
     * Copies a folder's new and changed files into the eumeter folder. Never
     * deletes: a file changed at the source keeps its previous copy as a
     * hidden version beside it (".v<time>-name"); a file deleted at the source
     * keeps its last copy, marked removed, so it can be recovered.
     */
    private fun backup(tree: Uri, l: Local) {
        val f = l.folder
        val started = System.currentTimeMillis()
        val dir = backupRoot(tree, store.deviceId, f.uid, create = true)!!
        val manifest = readManifest(tree, dir)
        val there = saf.walkFrom(tree, dir, showHidden = true)
        val dirIds = HashMap(there.docIds)
        val srcTree = if (f.path != null) Uri.EMPTY else Uri.parse(f.treeUri)
        val todo = l.inventory.files.filter { e -> !l.inventory.source.excluded(e.path) &&
            (manifest[e.path]?.let { it.size != e.size || it.modified != e.modified || it.removedAt > 0 } ?: true) }
        // A MASS CHANGE (a restore, a re-sync, a branch switch) is asked about, not
        // silently versioned (FILES_ROADMAP §2.11 #7). The first backup is expected to be big.
        if (manifest.isNotEmpty() && todo.size > maxOf(MASS_MIN, l.inventory.fileCount * 3 / 10) && massAllowed != f.uid) {
            massChange = MassChange(f.uid, f.name, todo.size)
            return
        }
        if (massAllowed == f.uid) massAllowed = null
        todo.forEachIndexed { i, e ->
            walkBusy = "Backing up ${f.name}… %,d of %,d".format(i + 1, todo.size)
            val srcId = if (f.path != null) "" else l.docIds[e.path] ?: return@forEachIndexed
            // the folders on the way, made as needed
            var parent = dir
            if (e.parent.isNotEmpty()) {
                var acc = ""
                for (seg in e.parent.split('/')) {
                    acc = if (acc.isEmpty()) seg else "$acc/$seg"
                    parent = dirIds[acc] ?: saf.ensureDir(tree, parent, seg).also { dirIds[acc] = it }
                }
            }
            // the previous copy becomes a hidden version, never overwritten
            there.docIds[e.path]?.let { old -> saf.rename(saf.docUri(tree, old), ".v$started-${e.name}") }
            // the copy is read once, through a digest: the backup also learns each file's content fingerprint
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            val input = if (f.path != null) File(f.path, e.path).inputStream() else ctx.contentResolver.openInputStream(saf.docUri(srcTree, srcId)) ?: error("can't read ${e.name}")
            java.security.DigestInputStream(input.buffered(), digest).use { saf.copyStream(tree, parent, e.name, e.mime.orEmpty(), it, e.size) }
            manifest[e.path] = Kept(e.path, e.size, e.modified, hash = digest.digest().joinToString("") { "%02x".format(it) })
            if (i % 50 == 49) writeManifest(tree, dir, manifest)   // a long first backup survives being interrupted
        }
        val present = l.inventory.files.mapTo(HashSet()) { it.path }
        for ((p, k) in manifest.toMap()) if (p !in present && k.removedAt == 0L) manifest[p] = Kept(k.path, k.size, k.modified, started, k.hash)
        writeManifest(tree, dir, manifest)
        pruneVersions(tree, there, started)
        store.update(f.uid) { it.copy(backedUpAt = started) }
    }

    /** Earlier versions (".v<time>-name") older than [VERSION_DAYS] go; deleted files' last copies stay until cleared. */
    private fun pruneVersions(tree: Uri, there: Saf.Walk, now: Long) {
        val cutoff = now - VERSION_DAYS * DAY_MS
        for (e in there.entries) {
            if (e.isDir) continue
            val t = Regex("^\\.v(\\d{10,})-").find(e.name)?.groupValues?.get(1)?.toLongOrNull() ?: continue
            if (t < cutoff) there.docIds[e.path]?.let { saf.delete(saf.docUri(tree, it)) }
        }
    }

    /** A backup paused because too much changed at once; the person decides. */
    data class MassChange(val uid: String, val name: String, val count: Int)
    var massChange by mutableStateOf<MassChange?>(null)
    private var massAllowed: String? = null
    fun allowMassChange(uid: String) { massAllowed = uid; massChange = null; refresh() }
    fun skipMassChange() { massChange = null }

    /** Forget deleted files' copies in a folder's backup (after the person confirms). */
    fun clearRemoved(deviceId: String, uid: String) = operate("Clearing…", touched = setOf(uid)) { s ->
        val tree = store.recordTree ?: error("No eumeter folder.")
        val dir = backupRoot(tree, deviceId, uid, create = false) ?: return@operate null
        val m = readManifest(tree, dir)
        val gone = m.values.filter { it.removedAt > 0 }
        for (k in gone) s.find(tree, dir, k.path)?.let { s.delete(s.docUri(tree, it)) }
        gone.forEach { m.remove(it.path) }
        writeManifest(tree, dir, m)
        "Cleared ${com.eumeter.ui.files.counted(gone.size, "deleted file")} from the backup"
    }

    fun toggleExcluded(uid: String, path: String) = editFolder(uid) { f ->
        f.copy(excluded = if (path in f.excluded) f.excluded - path else f.excluded + path)
    }

    /**
     * CONTENT FINGERPRINTS for the shared listing: files whose backup copy is
     * current (same size and time) carry its SHA-256, so every device can tell
     * a true copy from a namesake. Costs one small manifest read per backed-up folder.
     */
    private fun withHashes(f: LinkedFolder, entries: List<com.eumeter.ui.files.core.InvEntry>): List<com.eumeter.ui.files.core.InvEntry> {
        if (!f.backup) return entries
        val tree = store.recordTree ?: return entries
        val dir = runCatching { backupRoot(tree, store.deviceId, f.uid, create = false) }.getOrNull() ?: return entries
        val m = runCatching { readManifest(tree, dir) }.getOrNull() ?: return entries
        return entries.map { e -> m[e.path]?.takeIf { k -> k.hash != null && k.removedAt == 0L && k.size == e.size && k.modified == e.modified }
            ?.let { e.copy(hash = it.hash) } ?: e }
    }

    /** Files deleted from a folder whose last copy is still in its backup (newest first). */
    fun removedInBackup(deviceId: String, uid: String): List<Kept> {
        val tree = store.recordTree ?: return emptyList()
        val dir = backupRoot(tree, deviceId, uid, create = false) ?: return emptyList()
        return readManifest(tree, dir).values.filter { it.removedAt > 0 }.sortedByDescending { it.removedAt }
    }

    /** A file or folder inside a backup, as (eumeter-folder tree, document id), or null. */
    fun backupDoc(deviceId: String, uid: String, path: String): Pair<Uri, String>? {
        val tree = store.recordTree ?: return null
        val dir = backupRoot(tree, deviceId, uid, create = false) ?: return null
        return saf.find(tree, dir, path)?.let { tree to it }
    }

    fun setBackup(uid: String, on: Boolean) = editFolder(uid) { it.copy(backup = on) }

    // ── changes to the set of folders ────────────────────────────────────────

    fun link(tree: Uri) {
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(tree,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        if (store.folders.any { it.treeUri == tree.toString() }) { problem = "That folder is already linked."; return }
        val guess = com.eumeter.ui.files.core.Providers.fromAuthority(tree.authority.orEmpty())
        val f = LinkedFolder(java.util.UUID.randomUUID().toString().take(10), saf.topName(tree), tree.toString(),
            guess.name, guess.cloud, System.currentTimeMillis())
        store.folders = store.folders + f
        folders = store.folders
        lastNote = "Linked “${f.name}”"
        refresh()
    }

    /** Track a folder by plain path (All-files access). */
    fun linkPath(path: String) {
        if (store.folders.any { it.path == path }) { problem = "That folder is already tracked."; return }
        val f = LinkedFolder(java.util.UUID.randomUUID().toString().take(10), File(path).name.ifEmpty { "Phone storage" }, "",
            "This device", false, System.currentTimeMillis(), path = path)
        store.folders = store.folders + f
        folders = store.folders
        lastNote = "Keeping track of ${f.name} — your other devices will see it."
        refresh()
    }

    fun unlink(uid: String) {
        store.folders.firstOrNull { it.uid == uid }?.let { f ->
            runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(f.treeUri),
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        }
        store.folders = store.folders.filter { it.uid != uid }
        folders = store.folders
        File(cacheDir, "$uid.jsonl").delete()
        locals = locals - uid
        rebuild()
        refresh()
    }

    fun editFolder(uid: String, change: (LinkedFolder) -> LinkedFolder) {
        store.update(uid, change); folders = store.folders; refresh()
    }

    fun setRecord(tree: Uri) {
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(tree,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        store.recordTree = tree
        recordConnected = true
        refresh()
    }

    /** The eumeter folder by plain path (All-files access; eumeter said where it is). */
    fun setRecordPath(path: String) {
        store.recordTree = Saf.pathTree(path)
        recordConnected = true
        lastNote = "Connected eumeter's folder"
        refresh()
    }

    fun renameDevice(name: String) { store.deviceName = name; deviceName = store.deviceName; refresh() }

    // ── file operations (this device only) ───────────────────────────────────

    fun docUri(l: Local, path: String): Uri? = l.docIds[path]?.let { saf.docUri(Uri.parse(l.folder.treeUri), it) }

    /**
     * Runs a change to files. Open listings reload at once ([opVersion]); then ONLY the tracked folders it [touched]
     * are walked again, after the operation's lock is let go (U68) — null = all of them (a change to the set of
     * folders), empty = none (the change was outside every tracked folder, or in the trash). [stoppable]: the
     * progress bar offers Cancel ([cancelOp]); the block asks [stopped] / [checkStop] between files.
     */
    fun operate(what: String, touched: Set<String>? = emptySet(), stoppable: Boolean = false, block: (Saf) -> String?) = scope.launch {
        opLock.withLock {
            withContext(Dispatchers.IO) {
                stop = false
                cancellable = stoppable
                opBusy = what
                var failed: String? = null
                val note = runCatching { block(saf) }.getOrElse { failed = it.message ?: "That didn't work."; null }
                cancellable = false
                opBusy = null
                opVersion++
                // The operation's own failure is said and STAYS until dismissed (U3): the walk that follows takes back
                // only what a walk said. A success clears the problem bar, as before.
                if (failed != null) problem = failed else if (note != null) problem = null
                lastNote = note
            }
        }
        if (touched == null) refresh() else if (touched.isNotEmpty()) refresh(touched)
    }

    /** Progress of the running operation ("Copying 12 of 340 · name"). */
    fun progress(text: String) { if (!stop) opBusy = text }

    // ── stopping a long copy or move (U65) ──
    @Volatile private var stop = false
    /** The running operation can be stopped: the progress bar shows Cancel. */
    var cancellable by mutableStateOf(false); private set
    fun cancelOp() { if (cancellable) { stop = true; opBusy = "Stopping…" } }
    val stopped: () -> Boolean = { stop }
    fun checkStop() { if (stop) throw com.eumeter.ui.files.core.OpStopped() }

    /** Bumped after every operation, so open listings reload. */
    var opVersion by mutableStateOf(0); private set

    /** A one-line result of the last operation ("Copied 12 files"), shown briefly. */
    var lastNote by mutableStateOf<String?>(null)

    companion object {
        /**
         * ONE LIBRARY FOR THE WHOLE APP, not one per window (U65). It belonged to the activity and ran in its
         * lifecycle's scope, so turning the phone — or anything else that rebuilt the window — cancelled a running
         * copy half-way without a word and forgot its progress, problem and result. Now it lives as long as the
         * process does: a copy carries on while the window is rebuilt or left, and comes back with its bar and Cancel.
         */
        @Volatile private var one: Library? = null
        fun of(ctx: Context): Library = one ?: synchronized(this) {
            one ?: Library(ctx.applicationContext, CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate)).also { one = it }
        }
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val VERSION_DAYS = 30L
        private const val MASS_MIN = 200
        /** Hidden, so a backup folder browsed by hand shows only the files. */
        private const val MANIFEST = ".eufiles-backup.jsonl"
    }
}

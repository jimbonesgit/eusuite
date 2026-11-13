package com.eumeter.eufiles

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.eumeter.ui.files.core.InvEntry
import com.eumeter.ui.files.core.Inventory
import com.eumeter.ui.filesmanager.EufilesDark
import com.eumeter.ui.filesmanager.EufilesLight
import com.eumeter.ui.filesmanager.FilesHost
import com.eumeter.ui.filesmanager.FilesManager
import com.eumeter.ui.filesmanager.FolderInfo
import com.eumeter.ui.filesmanager.KeptCopy
import com.eumeter.ui.filesmanager.MassChange
import com.eumeter.ui.filesmanager.UsualPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * eufiles on Android: the shared screens (ui-core filesmanager) over an
 * Android [FilesHost] — the system folder picker, document URIs, and intents
 * to open, share or hand a file to euview.
 */
class EufilesActivity : ComponentActivity() {
    private lateinit var lib: Library
    private lateinit var storage: PhoneStorage
    private var full by androidx.compose.runtime.mutableStateOf(false)
    /** Another app asked for a file (GET_CONTENT): eufiles chooses, then hands it back. */
    private var picking by androidx.compose.runtime.mutableStateOf(false)
    private val askStorage = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { full = PhoneStorage.hasFullAccess(this) }
    private val linkLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let { t -> lib.link(t) } }
    private val recordLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let { t -> lib.setRecord(t) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        lib = Library(applicationContext, lifecycleScope)
        storage = PhoneStorage(applicationContext, lib)
        full = PhoneStorage.hasFullAccess(this)
        picking = intent?.action == Intent.ACTION_GET_CONTENT
        val host = AndroidHost()
        val start = startLoc(intent)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) EufilesDark else EufilesLight) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.safeDrawingPadding()) { FilesManager(host, start = start) }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        full = PhoneStorage.hasFullAccess(this)
        lib.refresh()
        lifecycleScope.launch(Dispatchers.IO) { storage.purgeOldTrash() }
    }

    /** "Open folder" from another app: a file:// path, or a storage document id. */
    private fun startLoc(i: Intent?): com.eumeter.ui.filesmanager.Loc? {
        if (i?.action != Intent.ACTION_VIEW) return null
        val d = i.data ?: return null
        val path = when (d.scheme) {
            "file" -> d.path
            "content" -> runCatching { storage.pathOfTree(DocumentsContract.buildTreeDocumentUri(d.authority, DocumentsContract.getDocumentId(d)).toString()) }.getOrNull()
            else -> null
        } ?: return null
        return com.eumeter.ui.filesmanager.Loc("fs", path)
    }

    /** A shareable content URI for a browsed item. */
    private fun uriOfItem(item: com.eumeter.ui.filesmanager.Item): Uri? = if (item.loc.root == "fs")
        runCatching { androidx.core.content.FileProvider.getUriForFile(this, "com.eumeter.eufiles.files", java.io.File(item.loc.path)) }.getOrNull()
    else storage.safDoc(item.loc)?.let { (t, id) -> DocumentsContract.buildDocumentUriUsingTree(t, id) }

    private fun intentFor(action: String, uri: Uri, mime: String?) = Intent(action).setDataAndType(uri, mime ?: "*/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)

    /** Opens in euview when it's installed and takes this kind; otherwise whatever the system offers. */
    private fun openUri(uri: Uri, mime: String?) {
        val base = intentFor(Intent.ACTION_VIEW, uri, mime)
        val viaEuview = Intent(base).setPackage("com.eumeter.euview")
        try { startActivity(if (viaEuview.resolveActivity(packageManager) != null) viaEuview else base) }
        catch (_: ActivityNotFoundException) { lib.problem = "No app here opens this kind of file." }
    }

    private inner class AndroidHost : FilesHost {
        override val deviceId: String get() = lib.store.deviceId
        override val deviceName: String get() = lib.deviceName
        override val deviceNoun = "phone"
        override val recordConnected: Boolean get() = lib.recordConnected
        override val folders: List<FolderInfo> get() = lib.folders.map { it.info() }
        override val catalog get() = lib.catalog
        override fun localInventory(uid: String): Inventory? = lib.locals[uid]?.inventory
        override fun isReady(uid: String) = lib.locals[uid]?.docIds?.isNotEmpty() == true
        override val busy: String? get() = lib.busy
        override var problem: String?
            get() = lib.problem
            set(v) { lib.problem = v }
        override var lastNote: String?
            get() = lib.lastNote
            set(v) { lib.lastNote = v }
        override val massChange: MassChange? get() = lib.massChange?.let { MassChange(it.uid, it.name, it.count) }

        override val usualPlaces = listOf(
            UsualPlace("Camera", "primary:DCIM", "photos and videos you've taken"),
            UsualPlace("Pictures", "primary:Pictures", "screenshots, saved and edited images"),
            UsualPlace("Documents", "primary:Documents"),
            UsualPlace("Movies", "primary:Movies"),
            UsualPlace("Music", "primary:Music"),
            UsualPlace("Recordings", "primary:Recordings", "voice recorder"),
            UsualPlace("Podcasts & audiobooks", "primary:Podcasts"),
        )
        override fun isPlaceLinked(place: UsualPlace) = lib.folders.any {
            runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(it.treeUri)) }.getOrNull() == place.id
        }
        override val deletesToTrash = false
        override val canShare = true

        override fun refresh() { lib.refresh() }
        override fun link(place: UsualPlace?) {
            linkLauncher.launch(place?.let { DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", it.id) })
        }
        override fun connectRecord() { recordLauncher.launch(null) }
        override fun unlink(uid: String) { lib.unlink(uid) }
        override fun editFolder(uid: String, change: (FolderInfo) -> FolderInfo) = lib.editFolder(uid) { lf ->
            val n = change(lf.info())
            lf.copy(name = n.name, provider = n.provider, cloud = n.cloud, backup = n.backup, showHidden = n.showHidden, excluded = n.excluded)
        }
        override fun renameDevice(name: String) = lib.renameDevice(name)

        private fun uriOf(uid: String, e: InvEntry): Uri? = lib.locals[uid]?.let { lib.docUri(it, e.path) }
        override fun open(uid: String, entry: InvEntry) { uriOf(uid, entry)?.let { openUri(it, entry.mime) } }
        override fun openWith(uid: String, entry: InvEntry) {
            uriOf(uid, entry)?.let { runCatching { startActivity(Intent.createChooser(intentFor(Intent.ACTION_VIEW, it, entry.mime), null)) } }
        }
        override fun share(uid: String, entry: InvEntry) {
            uriOf(uid, entry)?.let { u ->
                val send = Intent(Intent.ACTION_SEND).setType(entry.mime ?: "*/*").putExtra(Intent.EXTRA_STREAM, u)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                runCatching { startActivity(Intent.createChooser(send, null)) }
            }
        }
        override fun openBackup(deviceId: String, uid: String, entry: InvEntry) {
            lifecycleScope.launch {
                val doc = withContext(Dispatchers.IO) { lib.backupDoc(deviceId, uid, entry.path) }
                if (doc == null) lib.problem = "The backup copy isn't in your eumeter folder on this phone yet — eusync may still be carrying it."
                else openUri(DocumentsContract.buildDocumentUriUsingTree(doc.first, doc.second), entry.mime)
            }
        }

        override fun transfer(fromDevice: String?, fromUid: String, entry: InvEntry, toUid: String, toDir: String, move: Boolean) {
            val verb = if (fromDevice != null) "Restoring" else if (move) "Moving" else "Copying"
            lib.operate("$verb ${entry.name}…") { saf ->
                val target = lib.locals[toUid] ?: error("The destination folder isn't ready yet.")
                val dstTree = Uri.parse(target.folder.treeUri)
                val dstId = target.docIds[toDir] ?: error("Still reading — try again in a moment.")
                if (fromDevice != null) {
                    val (bTree, bId) = lib.backupDoc(fromDevice, fromUid, entry.path) ?: error("The backup copy isn't in your eumeter folder on this phone yet.")
                    val n = saf.copyInto(bTree, bId, entry.isDir, entry.name, entry.mime.orEmpty(), dstTree, dstId)
                    return@operate if (entry.isDir) "Restored %,d files".format(n) else "Restored ${entry.name}"
                }
                val from = lib.locals[fromUid] ?: error("The source folder isn't ready yet.")
                val srcId = from.docIds[entry.path] ?: error("Still reading — try again in a moment.")
                val srcTree = Uri.parse(from.folder.treeUri)
                if (move) {
                    val parentId = from.docIds[entry.parent] ?: error("Still reading — try again in a moment.")
                    val how = saf.move(srcTree, srcId, parentId, entry.isDir, entry.name, entry.mime.orEmpty(), dstTree, dstId)
                    "Moved ${entry.name}" + if (how != "moved") " (copied, then removed the original)" else ""
                } else {
                    val n = saf.copyInto(srcTree, srcId, entry.isDir, entry.name, entry.mime.orEmpty(), dstTree, dstId)
                    if (entry.isDir) "Copied %,d files".format(n) else "Copied ${entry.name}"
                }
            }
        }
        override fun rename(uid: String, entry: InvEntry, newName: String) {
            val uri = uriOf(uid, entry) ?: return
            lib.operate("Renaming…") { saf -> saf.rename(uri, newName) ?: error("This folder's app didn't allow the rename."); "Renamed to $newName" }
        }
        override fun delete(uid: String, entry: InvEntry) {
            val uri = uriOf(uid, entry) ?: return
            lib.operate("Deleting…") { saf -> if (!saf.delete(uri)) error("This folder's app didn't allow the delete."); "Deleted ${entry.name}" }
        }

        override suspend fun removedInBackup(deviceId: String, uid: String): List<KeptCopy> =
            lib.removedInBackup(deviceId, uid).map { KeptCopy(it.path, it.size, it.modified, it.removedAt) }
        override fun clearRemoved(deviceId: String, uid: String) { lib.clearRemoved(deviceId, uid) }
        override fun allowMassChange(uid: String) = lib.allowMassChange(uid)
        override fun skipMassChange() = lib.skipMassChange()

        @Composable override fun BackHandler(enabled: Boolean, onBack: () -> Unit) =
            androidx.activity.compose.BackHandler(enabled = enabled, onBack = onBack)

        // ── browsing: eufiles as the phone's file manager ──
        override val fullAccess: Boolean get() = full
        override fun requestFullAccess() {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val app = Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
                runCatching { startActivity(app) }.onFailure { runCatching { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } }
            } else askStorage.launch(arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE))
        }
        override val browseRoots get() = storage.roots(full)
        override val browseVersion: Int get() = lib.opVersion
        override suspend fun list(loc: com.eumeter.ui.filesmanager.Loc, showHidden: Boolean) = storage.list(loc, showHidden)
        override fun label(loc: com.eumeter.ui.filesmanager.Loc) = storage.label(loc)
        override fun crumbs(loc: com.eumeter.ui.filesmanager.Loc) = storage.crumbs(loc)
        override fun trackedSpot(loc: com.eumeter.ui.filesmanager.Loc) = storage.trackedSpot(loc)
        override fun locOfTracked(uid: String): com.eumeter.ui.filesmanager.Loc? {
            val f = lib.store.folders.firstOrNull { it.uid == uid } ?: return null
            if (f.path != null) return com.eumeter.ui.filesmanager.Loc("fs", f.path)
            if (full) storage.pathOfTree(f.treeUri)?.let { return com.eumeter.ui.filesmanager.Loc("fs", it) }
            return com.eumeter.ui.filesmanager.Loc("saf:$uid", "")
        }

        override fun openItem(item: com.eumeter.ui.filesmanager.Item) { uriOfItem(item)?.let { openUri(it, item.mime) } ?: run { lib.problem = "Can't open ${item.name}." } }
        override fun openItemWith(item: com.eumeter.ui.filesmanager.Item) {
            uriOfItem(item)?.let { runCatching { startActivity(Intent.createChooser(intentFor(Intent.ACTION_VIEW, it, item.mime), null)) } }
        }
        override fun shareItems(items: List<com.eumeter.ui.filesmanager.Item>) {
            val uris = ArrayList(items.mapNotNull { uriOfItem(it) })
            if (uris.isEmpty()) return
            val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]).setType(items[0].mime ?: "*/*")
                else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).setType("*/*")
            runCatching { startActivity(Intent.createChooser(send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) }
        }
        override fun newFolder(dir: com.eumeter.ui.filesmanager.Loc, name: String) = lib.operate("Making “$name”…") { storage.newFolder(dir, name); "Made $name" }.let {}
        override fun paste(items: List<com.eumeter.ui.filesmanager.Item>, into: com.eumeter.ui.filesmanager.Loc, move: Boolean) =
            lib.operate(if (move) "Moving…" else "Copying…") {
                val n = items.sumOf { storage.paste(it, into, move) }
                if (move) "Moved %,d items".format(items.size) else "Copied %,d files".format(n)
            }.let {}
        override fun renameItem(item: com.eumeter.ui.filesmanager.Item, newName: String) = lib.operate("Renaming…") { storage.rename(item, newName); "Renamed to $newName" }.let {}
        override fun trashItems(items: List<com.eumeter.ui.filesmanager.Item>) = lib.operate("Deleting…") {
            items.forEach { storage.delete(it) }
            if (items.all { it.loc.root == "fs" }) "Moved %,d items to the trash".format(items.size) else "Deleted %,d items".format(items.size)
        }.let {}
        override fun deleteWords(items: List<com.eumeter.ui.filesmanager.Item>): String {
            val backed = items.any { storage.trackedSpot(it.loc)?.let { (uid, _) -> lib.store.folders.firstOrNull { f -> f.uid == uid }?.backup } == true }
            val base = if (items.all { it.loc.root == "fs" }) "They go to eufiles' trash — you can put them back for 30 days."
                else "This folder is reached through Android's folder picker, so deleting removes them for good."
            return base + if (backed) " Copies also stay in your eumeter backup." else ""
        }
        override val canTrack: Boolean get() = full
        override fun track(loc: com.eumeter.ui.filesmanager.Loc) { if (loc.root == "fs") lib.linkPath(loc.path) }
        override val trash get() = if (full) storage.trash else null
        override fun restoreFromTrash(id: String) = lib.operate("Putting back…") { "Put back at ${storage.trash.restore(id).absolutePath}" }.let {}
        override fun deleteFromTrash(id: String) = lib.operate("Deleting for good…") { storage.trash.deleteForever(id); "Deleted for good" }.let {}
        override fun emptyTrash() = lib.operate("Emptying the trash…") { storage.trash.empty(); "Trash emptied" }.let {}

        override val picking: Boolean get() = this@EufilesActivity.picking
        override fun pick(item: com.eumeter.ui.filesmanager.Item) {
            val uri = uriOfItem(item) ?: run { lib.problem = "Can't hand that file over."; return }
            setResult(RESULT_OK, Intent().setDataAndType(uri, item.mime ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .also { it.clipData = android.content.ClipData.newRawUri(item.name, uri) })
            finish()
        }
        override fun cancelPick() { setResult(RESULT_CANCELED); finish() }
    }

    private fun LinkedFolder.info() = FolderInfo(uid, name, provider, cloud, backup, backedUpAt, showHidden, excluded)
}

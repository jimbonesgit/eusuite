package com.eumeter.eufiles

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.graphics.asImageBitmap
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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
import com.eumeter.ui.files.counted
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
 * to open (the person's default app or Android's chooser) and share.
 */
class EufilesActivity : ComponentActivity() {
    private lateinit var lib: Library
    private lateinit var storage: PhoneStorage
    private var full by androidx.compose.runtime.mutableStateOf(false)
    /** Another app asked for a file (GET_CONTENT): eufiles chooses, then hands it back. */
    private var picking by androidx.compose.runtime.mutableStateOf(false)
    /** What the asking app said it takes (its type, or its list of types), and whether it takes several at once (U67). */
    private var pickTypes: List<String> = emptyList()
    private var pickMany = false
    private val askStorage = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { full = PhoneStorage.hasFullAccess(this) }
    private val linkLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let { t -> lib.link(t) } }
    private val recordLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let { t -> lib.setRecord(t) } }
    /** eumeter is installed on this phone: its folder can be connected in one step (looked at again on every return). */
    private var eumeterInstalled by androidx.compose.runtime.mutableStateOf(false)
    /** eusync on this phone: only then is "Back up with eusync" offered. */
    private var eusyncInstalled by androidx.compose.runtime.mutableStateOf(false)
    /** eusync's Nearby carries files to the computer (asked at every return). */
    private var nearbyFiles by androidx.compose.runtime.mutableStateOf(false)
    /** With All-files access: the path eumeter named, waiting on the one "Connect". */
    private var askConnectPath by androidx.compose.runtime.mutableStateOf<String?>(null)
    /** A place handed in while eufiles is open (a tile, the widget, "open folder"): a step in the pane in view. */
    private var handed by androidx.compose.runtime.mutableStateOf<com.eumeter.ui.filesmanager.Loc?>(null)
    private lateinit var host: AndroidHost

    override fun onCreate(savedInstanceState: Bundle?) {
        com.eumeter.look.euBarsAtStart(this)
        super.onCreate(savedInstanceState)
        // the app's one Library (Library.of): a running copy and its result outlive this window being rebuilt or left
        lib = Library.of(this)
        storage = PhoneStorage(applicationContext, lib)
        full = PhoneStorage.hasFullAccess(this)
        eumeterInstalled = isEumeterInstalled()
        eusyncInstalled = isEusyncInstalled()
        picking = intent?.action == Intent.ACTION_GET_CONTENT
        pickTypes = com.eumeter.ui.filesmanager.PickTypes.wanted(intent?.type, intent?.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList())
        pickMany = picking && intent?.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false) == true
        host = AndroidHost()
        val start = startLoc(intent)
        openPlacedFile(intent, start)
        // this app's own "Tones follow the day and seasons" (eu-seam TonesPref; eumeter may set it for all)
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        // this app's theme: dark unless the person chose light or the phone's (eu-look EuTheme, eu-seam ThemePref)
        com.eumeter.look.EuTheme.keptIn(com.eumeter.seam.ThemePref.get(this)) { com.eumeter.seam.ThemePref.set(this, it) }
        setContent {
            val dark = com.eumeter.look.euDark()
            // the bars' icons follow the app's own dark or light from the first frame (eu-look EuBars)
            com.eumeter.look.EuBars(this@EufilesActivity, dark)
            // and the sheets' own windows follow it too, not the phone's mode (eu-look EuBarsFollow)
            com.eumeter.look.EuBarsFollow(dark) {
            com.eumeter.look.EuFamily(dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    // the family's own status bar while the clock is hidden (eu-look/android EuClockBar)
                    com.eumeter.look.EuClockBar(window) {
                        Box(Modifier.safeDrawingPadding()) {
                            FilesManager(host, start = start, open = handed, onOpened = { handed = null }, openInTab = false)
                        }
                    }
                    // THE ONE CONSENT, when eufiles can already reach the folder by path
                    askConnectPath?.let { path ->
                        com.eumeter.look.EuConfirm(
                            title = "Connect eumeter's folder?",
                            text = "eumeter keeps its folder at\n$path\n\neufiles will write its lists of folders there (names and sizes, never contents) so your other devices see what's where, and show eumeter's cabinets and rooms. It changes nothing of eumeter's.",
                            confirm = "Connect",
                            onConfirm = { askConnectPath = null; lib.setRecordPath(path) },
                            onDismiss = { askConnectPath = null },
                        )
                    }
                }
            }
            }
        }
    }

    /**
     * ONE BACK = ONE STEP (Jim, 2026-11-18: "go into a room, press back and
     * nothing happens, back again snaps to top of eufiles home … every time").
     *
     * Android hands Back to the window as a key first. Compose reads an
     * unconsumed Back key as "move focus out" (AndroidComposeView maps
     * Key.Back to FocusDirection.Exit) — and every folder screen holds
     * keyboard focus (for its arrow keys and shortcuts), so the first Back
     * only took that focus away and never reached the back handlers. Back
     * goes straight to them here, always: the screens' own handlers settle
     * what lies over them, then the visit history (NavStack), then the app
     * is left. A soft keyboard still takes Back first (the IME sees it before
     * the window does).
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** eumeter asked for one file: open it once its folder list is in (local, or the backup copy). */
    private fun openPlacedFile(i: Intent?, start: com.eumeter.ui.filesmanager.Loc?) {
        if (!isOpenPlace(i)) return
        val path = i?.getStringExtra("path") ?: return
        val root = start?.root ?: return
        lifecycleScope.launch {
            repeat(30) {
                val ready = host.catalog.inventories.any { "inv:${it.source.deviceId}:${it.source.uid}" == root }
                if (ready) { com.eumeter.ui.filesmanager.Virtual.open(host, com.eumeter.ui.filesmanager.Item(
                    com.eumeter.ui.filesmanager.Loc(root, path), path.substringAfterLast('/'), false)); return@launch }
                kotlinx.coroutines.delay(200)
            }
        }
    }

    /**
     * OPENED AGAIN WHILE OPEN (singleTop, 2026-11-21): a folder tile or the widget used to
     * start a SECOND eufiles on top of the first, with a one-screen history — Back
     * finished it and showed whatever the older one held. Now the place is a step in
     * the window already open, so Back returns to where you were.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val at = startLoc(intent)
        if (at != null) handed = at
        openPlacedFile(intent, at)
    }

    // Leaving: the home-screen widget shows the bookmarks as they are now.
    override fun onStop() { super.onStop(); FilesWidget.refresh(applicationContext) }

    override fun onResume() {
        super.onResume()
        full = PhoneStorage.hasFullAccess(this)
        eumeterInstalled = isEumeterInstalled()
        eusyncInstalled = isEusyncInstalled()
        lib.refresh()
        lifecycleScope.launch(Dispatchers.IO) { storage.purgeOldTrash() }
        // "Send to computer" while eusync's Nearby carries files (docs/DEVICE_LINK.md L2)
        lifecycleScope.launch(Dispatchers.IO) {
            val on = eusyncInstalled && runCatching { com.eumeter.seam.EuNearby.offers(applicationContext, com.eumeter.common.LinkFrames.FILE) }.getOrDefault(false)
            withContext(Dispatchers.Main) { nearbyFiles = on }
        }
    }

    private fun isEumeterInstalled(): Boolean = runCatching { packageManager.getPackageInfo(EUMETER, 0) }.isSuccess
    private fun isEusyncInstalled(): Boolean = runCatching { packageManager.getPackageInfo("com.eumeter.eusync", 0) }.isSuccess

    /**
     * CONNECT EUMETER'S FOLDER (Jim, 2026-11-17: "recognise it and just need
     * to be given permission"). eumeter says where its folder is — the
     * location only, over the family's signature seam — and then ONE consent:
     * with All-files access our own "Connect"; without it the system folder
     * picker, opened already on that folder, where "Use this folder" is the
     * consent. Nothing inside the folder is looked at to do this.
     */
    private fun connectEumeter() {
        lifecycleScope.launch {
            val asked = withContext(Dispatchers.IO) {
                runCatching { contentResolver.call(Uri.parse("content://$EUMETER.folder"), "where", null, null) }
            }
            val answer = asked.getOrNull()
            if (answer == null) {
                // an eumeter from before the seam, or one signed differently: the ordinary picker still works
                lib.lastNote = "Couldn't ask eumeter where its folder is — choose it here."
                recordLauncher.launch(null)
                return@launch
            }
            val primary = android.os.Environment.getExternalStorageDirectory().absolutePath
            when (val plan = com.eumeter.ui.files.core.EumeterLink.plan(answer.getString("tree"), full, primary) { java.io.File(it).isDirectory }) {
                com.eumeter.ui.files.core.EumeterLink.Plan.NoFolderYet ->
                    lib.problem = "eumeter hasn't been given a folder yet. Choose one in eumeter (Settings), then connect it here."
                is com.eumeter.ui.files.core.EumeterLink.Plan.UsePath -> askConnectPath = plan.path
                is com.eumeter.ui.files.core.EumeterLink.Plan.PickAt -> {
                    lib.lastNote = "Tap “Use this folder” to connect it."
                    runCatching { recordLauncher.launch(DocumentsContract.buildDocumentUri(plan.spot.authority, plan.spot.docId)) }
                        .onFailure { recordLauncher.launch(null) }
                }
                com.eumeter.ui.files.core.EumeterLink.Plan.PickAnywhere -> recordLauncher.launch(null)
            }
        }
    }

    /** A URI another app can be handed for a document of a tree — a plain-path tree goes through eufiles' own FileProvider. */
    private fun handOver(tree: Uri, docId: String): Uri? = if (Saf.isPath(tree))
        runCatching { androidx.core.content.FileProvider.getUriForFile(this, "com.eumeter.eufiles.files", java.io.File(docId)) }.getOrNull()
    else DocumentsContract.buildDocumentUriUsingTree(tree, docId)

    /** "Open folder" from another app: a file:// path, or a storage document id; or eumeter's OPEN_PLACE. */
    private fun startLoc(i: Intent?): com.eumeter.ui.filesmanager.Loc? {
        if (i != null && isOpenPlace(i)) {
            val dev = i.getStringExtra("deviceId") ?: return null
            val uid = i.getStringExtra("folderUid") ?: return null
            val path = i.getStringExtra("path").orEmpty()
            return com.eumeter.ui.filesmanager.Loc("inv:$dev:$uid", path.substringBeforeLast('/', ""))
        }
        // THE LAUNCHER'S LONG-PRESS SHORTCUTS (res/xml/shortcuts.xml): Downloads, Recent
        if (i?.action == SHORTCUT_RECENT) return com.eumeter.ui.filesmanager.Places.RECENT
        if (i?.action == SHORTCUT_DOWNLOADS) {
            val d = java.io.File(android.os.Environment.getExternalStorageDirectory(), android.os.Environment.DIRECTORY_DOWNLOADS)
            if (full && d.isDirectory) return com.eumeter.ui.filesmanager.Loc("fs", d.absolutePath)
            // without all-files access there is no Downloads to show: said, with eufiles' top (where the way to allow it is) behind it
            lib.problem = if (!full) "Downloads shows once eufiles can see all files — allow it on this screen." else "This phone has no Download folder."
            return null
        }
        if (i?.action != Intent.ACTION_VIEW) return null
        // a family link to a folder (eu://eufiles/folder/<root>|<path>): a tile on eumeter's home
        com.eumeter.ui.filesmanager.FolderLinks.locOf(com.eumeter.seam.EuSeam.linkOf(i, com.eumeter.common.EuApps.EUFILES))?.let { return it }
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

    /**
     * Opens with THE PERSON'S CHOICE: Android's default app for the kind, or
     * its own chooser where none is set; euview is one of the offers when
     * installed, never the forced route (Jim, 2026-11-20: "every time we let
     * the users choose, dont force"). Until 2026-11-21 euview was picked
     * whenever it was installed, ahead of the person's default.
     */
    private fun openUri(uri: Uri, mime: String?) {
        try { startActivity(intentFor(Intent.ACTION_VIEW, uri, mime)) }
        catch (_: ActivityNotFoundException) { lib.problem = "No app here opens this kind of file." }
    }

    private inner class AndroidHost : FilesHost {
        override fun mimeOf(name: String): String? = PhoneStorage.mimeOf(name)
        override val canPutOnHome: Boolean get() = com.eumeter.seam.EuPin.supported(this@EufilesActivity)
        override fun putOnHome(loc: com.eumeter.ui.filesmanager.Loc, label: String) {
            com.eumeter.seam.EuPin.request(this@EufilesActivity, com.eumeter.ui.filesmanager.FolderLinks.of(loc, label), label, R.mipmap.ic_launcher)
        }
        // the family's two routes when eumeter is installed but isn't the home app (eu-seam EuPin.ways)
        override val homeWays: List<String> get() = com.eumeter.seam.EuPin.ways(this@EufilesActivity).map { it.label }
        override fun putOnHome(loc: com.eumeter.ui.filesmanager.Loc, label: String, way: String) {
            val w = com.eumeter.seam.EuPin.ways(this@EufilesActivity).firstOrNull { it.label == way } ?: return
            com.eumeter.seam.EuPin.ask(this@EufilesActivity, w, com.eumeter.ui.filesmanager.FolderLinks.of(loc, label), label, R.mipmap.ic_launcher)
        }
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
            // a phone without the system's folder picker (some stripped ROMs) used to crash here; now it says so
            runCatching { linkLauncher.launch(place?.let { DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", it.id) }) }
                .onFailure { lib.problem = "This phone has no folder picker to add a folder with. Allow access to all files instead." }
        }
        override fun connectRecord() {
            runCatching { recordLauncher.launch(null) }.onFailure { lib.problem = "This phone has no folder picker to choose the eumeter folder with." }
        }
        override val eumeterHere: Boolean get() = eumeterInstalled
        override val eusyncHere: Boolean get() = eusyncInstalled
        override fun connectEumeter() = this@EufilesActivity.connectEumeter()
        override fun unlink(uid: String) { lib.unlink(uid) }
        override fun editFolder(uid: String, change: (FolderInfo) -> FolderInfo) = lib.editFolder(uid) { lf ->
            val n = change(lf.info())
            lf.copy(name = n.name, provider = n.provider, cloud = n.cloud, backup = n.backup, showHidden = n.showHidden, excluded = n.excluded)
        }
        override fun renameDevice(name: String) = lib.renameDevice(name)

        private fun uriOf(uid: String, e: InvEntry): Uri? = lib.locals[uid]?.let { lib.docUri(it, e.path) }
        // EVERY ONE OF THESE SAYS WHY WHEN IT CAN'T (F1): a file whose place isn't known yet, or an intent the phone
        // refuses, used to do nothing at all.
        private fun notYet(entry: InvEntry): Uri? { lib.problem = "Can't reach “${entry.name}” yet — its folder is still being read, or it has gone. Try again in a moment."; return null }
        override fun open(uid: String, entry: InvEntry) { (uriOf(uid, entry) ?: notYet(entry))?.let { openUri(it, entry.mime) } }
        override fun openWith(uid: String, entry: InvEntry) {
            (uriOf(uid, entry) ?: notYet(entry))?.let { chooserFor(intentFor(Intent.ACTION_VIEW, it, entry.mime), "open", entry.name) }
        }
        override fun share(uid: String, entry: InvEntry) {
            (uriOf(uid, entry) ?: notYet(entry))?.let { u ->
                val send = Intent(Intent.ACTION_SEND).setType(entry.mime ?: "*/*").putExtra(Intent.EXTRA_STREAM, u)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                chooserFor(send, "share", entry.name)
            }
        }
        /** Android's chooser for [intent] (the person's choice of app, never forced); says so when the phone has nothing to offer. */
        private fun chooserFor(intent: Intent, verb: String, name: String) {
            runCatching { startActivity(Intent.createChooser(intent, null)) }.onFailure { lib.problem = "Couldn't $verb “$name”: ${it.message ?: "no app here takes it"}." }
        }
        override fun openBackup(deviceId: String, uid: String, entry: InvEntry) {
            lifecycleScope.launch {
                val doc = withContext(Dispatchers.IO) { lib.backupDoc(deviceId, uid, entry.path) }
                if (doc == null) lib.problem = "The backup copy isn't in your eumeter folder on this phone yet — eusync may still be carrying it."
                else handOver(doc.first, doc.second)?.let { openUri(it, entry.mime) } ?: run { lib.problem = "Can't open ${entry.name}." }
            }
        }

        override fun transfer(fromDevice: String?, fromUid: String, entry: InvEntry, toUid: String, toDir: String, move: Boolean) {
            val verb = if (fromDevice != null) "Restoring" else if (move) "Moving" else "Copying"
            // only the two folders it touches are read again afterwards (U68)
            lib.operate("$verb ${entry.name}…", touched = setOfNotNull(toUid, fromUid.takeIf { fromDevice == null && move })) { saf ->
                val target = lib.locals[toUid] ?: error("The destination folder isn't ready yet.")
                val dstTree = Uri.parse(target.folder.treeUri)
                val dstId = target.docIds[toDir] ?: error("Still reading — try again in a moment.")
                if (fromDevice != null) {
                    val (bTree, bId) = lib.backupDoc(fromDevice, fromUid, entry.path) ?: error("The backup copy isn't in your eumeter folder on this phone yet.")
                    val n = saf.copyInto(bTree, bId, entry.isDir, entry.name, entry.mime.orEmpty(), dstTree, dstId)
                    return@operate if (entry.isDir) "Restored " + counted(n, "file") else "Restored ${entry.name}"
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
                    if (entry.isDir) "Copied " + counted(n, "file") else "Copied ${entry.name}"
                }
            }
        }
        override fun rename(uid: String, entry: InvEntry, newName: String) {
            val uri = uriOf(uid, entry) ?: notYet(entry) ?: return
            lib.operate("Renaming…", touched = setOf(uid)) { saf -> saf.rename(uri, newName) ?: error("“${entry.name}” couldn't be renamed to “$newName” — that name may be taken, or this folder's app doesn't allow it."); "Renamed to $newName" }
        }
        override fun delete(uid: String, entry: InvEntry) {
            val uri = uriOf(uid, entry) ?: notYet(entry) ?: return
            lib.operate("Deleting…", touched = setOf(uid)) { saf -> if (!saf.delete(uri)) error("“${entry.name}” couldn't be deleted — this folder's app didn't allow it."); "Deleted ${entry.name}" }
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
                runCatching { startActivity(app) }.onFailure {
                    runCatching { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                        .onFailure { lib.problem = "Couldn't open Android's settings for this. Open Settings › Apps › eufiles › Permissions, and allow access to all files." }
                }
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

        // ── the basics every file manager has (2026-11-15) ──
        override fun pref(key: String) = lib.store.pref(key)
        override fun setPref(key: String, value: String?) = lib.store.setPref(key, value)
        override val quickPlaces get() = storage.quickPlaces(full)
        override suspend fun recent(limit: Int) = storage.recent(full, limit)
        override suspend fun thumbnail(item: com.eumeter.ui.filesmanager.Item, px: Int) =
            storage.thumbnail(item, px, if (item.loc.root == "fs") null else uriOfItem(item))?.asImageBitmap()
        override val categories get() = storage.categories(full)
        override val canNewFile = true
        /** The tracked folders these places fall in — the only ones read again after the operation (U68). */
        private fun touched(vararg locs: com.eumeter.ui.filesmanager.Loc?): Set<String> = locs.filterNotNull().mapNotNull { storage.trackedSpot(it)?.first }.toSet()
        private fun parent(l: com.eumeter.ui.filesmanager.Loc) = com.eumeter.ui.filesmanager.Loc(l.root, l.path.substringBeforeLast('/', ""))

        override fun newFile(dir: com.eumeter.ui.filesmanager.Loc, name: String) = newFile(dir, name) {}
        override fun newFile(dir: com.eumeter.ui.filesmanager.Loc, name: String, then: (Boolean) -> Unit) =
            lib.operate("Making “$name”…", touched(dir)) { runCatching { storage.newFile(dir, name) }.onFailure { then(false) }.getOrThrow().let { then(true); "Made $it" } }.let {}
        override fun pathOf(loc: com.eumeter.ui.filesmanager.Loc) = loc.path.takeIf { loc.root == "fs" }
        override fun locOfPath(text: String) = if (full) storage.locOfPath(text) else null
        override fun changeStamp(loc: com.eumeter.ui.filesmanager.Loc) = if (loc.root == "fs") java.io.File(loc.path).lastModified() else null

        override fun openItem(item: com.eumeter.ui.filesmanager.Item) { uriOfItem(item)?.let { openUri(it, item.mime) } ?: run { lib.problem = "Can't open ${item.name}." } }
        override val canOpenWith: Boolean get() = true
        override fun openItemWith(item: com.eumeter.ui.filesmanager.Item) {
            uriOfItem(item)?.let { chooserFor(intentFor(Intent.ACTION_VIEW, it, item.mime), "open", item.name) } ?: run { lib.problem = "Can't open ${item.name}." }
        }
        override val sendAcrossLabel: String? get() = if (nearbyFiles) "Send to computer" else null
        override fun sendAcross(items: List<com.eumeter.ui.filesmanager.Item>) {
            val uris = items.mapNotNull { uriOfItem(it) }
            if (uris.isEmpty()) { lib.problem = "Can't hand " + (if (items.size == 1) "“${items[0].name}”" else "these") + " to eusync."; return }
            // eusync's own "Send to computer" takes them (it copies each, up to 50 MB, and says how it went)
            if (!com.eumeter.seam.EuNearby.sendFiles(this@EufilesActivity, uris, if (items.size == 1) items[0].mime ?: "*/*" else "*/*"))
                lib.problem = "eusync isn't here to send it."
        }
        override fun shareItems(items: List<com.eumeter.ui.filesmanager.Item>) {
            val uris = ArrayList(items.mapNotNull { uriOfItem(it) })
            // what can't be handed over is said, with how many of them could
            if (uris.size < items.size) lib.problem = if (uris.isEmpty()) "Can't share " + (if (items.size == 1) "“${items[0].name}”" else "these") + " — eufiles can't hand " + (if (items.size == 1) "it" else "them") + " to another app."
                else "Sharing ${uris.size} of ${items.size} — the others can't be handed to another app."
            if (uris.isEmpty()) return
            val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]).setType(items[0].mime ?: "*/*")
                else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).setType("*/*")
            // the grants ride on the clip (several files need it there)
            send.clipData = android.content.ClipData.newRawUri(items[0].name, uris[0]).also { c -> uris.drop(1).forEach { c.addItem(android.content.ClipData.Item(it)) } }
            chooserFor(send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "share", if (items.size == 1) items[0].name else counted(items.size, "file"))
        }
        override fun newFolder(dir: com.eumeter.ui.filesmanager.Loc, name: String) = newFolder(dir, name) {}
        override fun newFolder(dir: com.eumeter.ui.filesmanager.Loc, name: String, then: (Boolean) -> Unit) =
            lib.operate("Making “$name”…", touched(dir)) { runCatching { storage.newFolder(dir, name) }.onFailure { then(false) }.getOrThrow(); then(true); "Made $name" }.let {}
        override fun paste(items: List<com.eumeter.ui.filesmanager.Item>, into: com.eumeter.ui.filesmanager.Loc, move: Boolean) = paste(items, into, move, emptyMap()) {}
        /**
         * COPY / MOVE AS A JOB (U65, U117, F1): it runs in the app's own scope (Library.of), so the window being
         * rebuilt or left doesn't end it; the bar shows "12 of 340" and Cancel; each name already taken is treated as
         * the person chose; and it ends in a sentence that says how many of how many were done and, when it stopped
         * early, at what and why. [then] hears what really landed, for an honest Undo.
         */
        override fun paste(items: List<com.eumeter.ui.filesmanager.Item>, into: com.eumeter.ui.filesmanager.Loc, move: Boolean,
                           collide: Map<String, com.eumeter.ui.filesmanager.Collide>, then: (com.eumeter.ui.filesmanager.PasteDone) -> Unit) =
            lib.operate(if (move) "Moving…" else "Copying…", touched(into, *(if (move) items.map { parent(it.loc) } else emptyList()).toTypedArray()), stoppable = true) {
                // PROGRESS: phone-storage copies are counted first ("12 of 340"); linked-folder ones count up as they go
                val fsItems = items.filter { it.loc.root == "fs" }.map { java.io.File(it.loc.path) }
                val (total, bytes) = com.eumeter.ui.files.core.FileWalk.count(fsItems)
                var done = 0
                val verb = if (move) "Moving" else "Copying"
                val verbed = if (move) "Moved" else "Copied"
                val tick: (String) -> Unit = { name -> lib.checkStop(); done++
                    lib.progress(if (total > 0 && done <= total) "$verb %,d of %,d (%s) · %s".format(done, total, com.eumeter.ui.files.humanSize(bytes), name)
                        else "$verb %,d · %s".format(done, name)) }
                val landed = ArrayList<Pair<com.eumeter.ui.filesmanager.Item, com.eumeter.ui.filesmanager.Item>>()
                var skipped = 0; var replaced = 0; var files = 0
                for (item in items) {
                    val r = try {
                        lib.checkStop()
                        storage.paste(item, into, move, collide[item.name] ?: com.eumeter.ui.filesmanager.Collide.KEEP_BOTH, tick, lib.stopped)
                    } catch (e: Throwable) {
                        // one that fails stops the rest: how far it got and where, in words — and the screen is told what DID land
                        val why = com.eumeter.ui.files.core.OpWords.partial(verbed, landed.size, items.size - skipped, item.name, e) +
                            if (replaced > 0) " What was replaced is in eufiles' trash." else ""
                        then(com.eumeter.ui.filesmanager.PasteDone(landed, skipped, replaced, failed = why))
                        throw IllegalStateException(why)
                    }
                    if (r.at == null) skipped++ else { landed += item to r.at; files += r.files; if (r.replaced) replaced++ }
                }
                then(com.eumeter.ui.filesmanager.PasteDone(landed, skipped, replaced))
                (if (landed.isEmpty()) "Nothing " + verbed.lowercase() else if (move) "Moved " + counted(landed.size, "item") else "Copied " + counted(files, "file")) +
                    (if (replaced > 0) " · replaced $replaced" else "") + (if (skipped > 0) " · skipped $skipped" else "")
            }.let {}
        override fun renameItem(item: com.eumeter.ui.filesmanager.Item, newName: String) = renameItem(item, newName) {}
        override fun renameItem(item: com.eumeter.ui.filesmanager.Item, newName: String, then: (Boolean) -> Unit) =
            lib.operate("Renaming…", touched(item.loc)) { runCatching { storage.rename(item, newName) }.onFailure { then(false) }.getOrThrow(); then(true); "Renamed to $newName" }.let {}
        override fun trashItems(items: List<com.eumeter.ui.filesmanager.Item>) = trashItems(items) {}
        override fun trashItems(items: List<com.eumeter.ui.filesmanager.Item>, then: (List<com.eumeter.ui.filesmanager.Item>) -> Unit) =
            lib.operate("Deleting…", touched(*items.map { parent(it.loc) }.toTypedArray())) {
                val gone = ArrayList<com.eumeter.ui.filesmanager.Item>()
                val toTrash = items.all { storage.trashKeeps(it.loc, full) }
                for (i in items) {
                    try { storage.delete(i); gone += i }
                    catch (e: Throwable) {
                        then(gone)
                        // how many went before it stopped, and at what (it used to be the provider's bare words)
                        throw IllegalStateException(com.eumeter.ui.files.core.OpWords.partial(if (toTrash) "Moved to the trash" else "Deleted", gone.size, items.size, i.name, e))
                    }
                }
                then(gone)
                if (toTrash) "Moved ${counted(items.size, "item")} to the trash" else "Deleted ${counted(items.size, "item")} forever"
            }.let {}
        override fun trashKeeps(loc: com.eumeter.ui.filesmanager.Loc) = storage.trashKeeps(loc, full)
        // GONE FOR GOOD (Shift+Delete with a keyboard; GNOME's Files): never to eufiles' trash, asked first by the screen
        override val canDeleteForever = true
        override fun deleteForever(items: List<com.eumeter.ui.filesmanager.Item>, then: (List<com.eumeter.ui.filesmanager.Item>) -> Unit) =
            lib.operate("Deleting for good…", touched(*items.map { parent(it.loc) }.toTypedArray())) {
                val gone = ArrayList<com.eumeter.ui.filesmanager.Item>()
                for (i in items) {
                    try { storage.deleteForever(i); gone += i }
                    catch (e: Throwable) { then(gone); throw IllegalStateException(com.eumeter.ui.files.core.OpWords.partial("Deleted", gone.size, items.size, i.name, e)) }
                }
                then(gone)
                "Deleted ${counted(gone.size, "item")} for good"
            }.let {}
        // SEARCHING INSIDE FILES: the start of a text file, read through its path or its folder's app
        override val canReadText = true
        override suspend fun readText(item: com.eumeter.ui.filesmanager.Item, maxBytes: Int): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val input = if (item.loc.root == "fs") java.io.File(item.loc.path).inputStream()
                    else storage.safDoc(item.loc)?.let { (t, id) -> contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(t, id)) }
                input?.use { i ->
                    val buf = ByteArray(maxBytes); var n = 0
                    while (n < maxBytes) { val r = i.read(buf, n, maxBytes - n); if (r < 0) break; n += r }
                    String(buf, 0, n, Charsets.UTF_8)
                }
            }.getOrNull()
        }
        override val canCancelBusy: Boolean get() = lib.cancellable
        override fun cancelBusy() = lib.cancelOp()
        override val searchRoots get() = storage.searchRoots(full)
        override fun searchSkips(item: com.eumeter.ui.filesmanager.Item) = storage.searchSkips(item)
        override fun deleteWords(items: List<com.eumeter.ui.filesmanager.Item>): String {
            val backed = items.any { storage.trackedSpot(it.loc)?.let { (uid, _) -> lib.store.folders.firstOrNull { f -> f.uid == uid }?.backup } == true }
            // one thing is "it", several are "them"
            val one = items.size == 1
            // LIMITED MODE IS HONEST (U69): where there is no trash the ask says "forever", in so many words
            val base = if (items.all { storage.trashKeeps(it.loc, full) }) (if (one) "It goes to eufiles' trash — you can put it back for 30 days." else "They go to eufiles' trash — you can put them back for 30 days.")
                else "${if (one) "It is" else "They are"} deleted forever: this folder is reached through Android's folder picker, where eufiles has no trash. There is no Undo."
            return base + if (backed) (if (one) " A copy also stays in your eumeter backup." else " Copies also stay in your eumeter backup.") else ""
        }
        override val canTrack: Boolean get() = full
        override fun track(loc: com.eumeter.ui.filesmanager.Loc) { if (loc.root == "fs") lib.linkPath(loc.path) }
        override val trash get() = if (full) storage.trash else null
        override fun restoreFromTrash(id: String) = lib.operate("Putting back…", touched = null) { "Put back at ${storage.trash.restore(id).absolutePath}" }.let {}
        override fun deleteFromTrash(id: String) = lib.operate("Deleting for good…") { storage.trash.deleteForever(id); "Deleted for good" }.let {}
        override fun emptyTrash() = lib.operate("Emptying the trash…") { storage.trash.empty(); "Trash emptied" }.let {}

        // ── archives, duplicates ──
        override fun canOpenArchive(item: com.eumeter.ui.filesmanager.Item) = !item.isDir && com.eumeter.ui.files.core.Archives.isArchive(item.name)
        override suspend fun archiveEntries(item: com.eumeter.ui.filesmanager.Item): List<com.eumeter.ui.files.core.Archives.Entry> {
            val f = storage.localFile(item)
            return try { com.eumeter.ui.files.core.Archives.list(f) } finally { if (item.loc.root != "fs") f.delete() }
        }
        /**
         * One entry, shown in the viewer. It is unpacked into this app's
         * cache ("opened/", emptied before each one so it never grows) and
         * handed over with READ permission only: what the viewer shows is a
         * copy, and a change to it would go nowhere.
         */
        override fun openArchiveEntry(item: com.eumeter.ui.filesmanager.Item, entry: com.eumeter.ui.files.core.Archives.Entry) {
            lifecycleScope.launch {
                val r = withContext(Dispatchers.IO) {
                    runCatching {
                        val zip = storage.localFile(item)
                        try {
                            val dir = java.io.File(cacheDir, "opened")
                            dir.deleteRecursively(); dir.mkdirs()
                            com.eumeter.ui.files.core.Archives.readEntry(zip, entry.path, java.io.File(dir, entry.name.ifEmpty { "file" }), com.eumeter.ui.files.FileLimits.INNER_BYTES.toLong())
                        } finally { if (item.loc.root != "fs") zip.delete() }
                    }
                }
                val f = r.getOrElse { lib.problem = it.message?.takeIf { m -> m.startsWith("“") } ?: "Couldn't open ${entry.name} — the archive may be damaged."; return@launch }
                val uri = runCatching { androidx.core.content.FileProvider.getUriForFile(this@EufilesActivity, "com.eumeter.eufiles.files", f) }.getOrNull()
                    ?: run { lib.problem = "Can't open ${entry.name}."; return@launch }
                val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(entry.name.substringAfterLast('.', "").lowercase())
                val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                // the person's choice (default app or Android's chooser), euview only offered
                try { startActivity(view) }
                catch (_: ActivityNotFoundException) { lib.problem = "No app here opens this kind of file." }
            }
        }
        override fun extract(item: com.eumeter.ui.filesmanager.Item, into: com.eumeter.ui.filesmanager.Loc, only: Set<String>?) =
            lib.operate("Extracting ${item.name}…", touched(into)) { "Extracted into " + storage.extract(item, into, only) { n, name -> lib.progress("Extracting %,d · %s".format(n, name)) } }.let {}
        override fun canCompress(items: List<com.eumeter.ui.filesmanager.Item>) = items.isNotEmpty() && items.all { it.loc.root == "fs" }
        override fun compress(items: List<com.eumeter.ui.filesmanager.Item>, into: com.eumeter.ui.filesmanager.Loc, zipName: String) =
            lib.operate("Compressing…", touched(into)) { storage.compress(items, into, zipName) { n, name -> lib.progress("Compressing %,d · %s".format(n, name)) } }.let {}
        override suspend fun duplicates(onProgress: (String) -> Unit): List<com.eumeter.ui.files.core.Duplicates.Group> {
            val cands = com.eumeter.ui.files.core.Duplicates.candidates(lib.locals.values.map { it.inventory })
            val total = cands.sumOf { it.size }
            return com.eumeter.ui.files.core.Duplicates.confirm(cands, { p -> storage.hash(p.source.uid, p.entry.path) }) { n ->
                onProgress("Comparing %,d of %,d files of the same size…".format(n, total)) }
        }
        override fun itemOf(place: com.eumeter.ui.files.core.Catalog.Place) =
            if (place.source.deviceId != lib.store.deviceId) null else storage.itemOf(place.source.uid, place.entry, full)

        // ── eumeter's cabinets and rooms (read-only), through the eumeter-folder grant ──
        override val recordAccess: com.eumeter.ui.files.core.RecordAccess? get() {
            val tree = lib.store.recordTree.takeIf { lib.recordConnected } ?: return null
            val saf = Saf(contentResolver)
            return object : com.eumeter.ui.files.core.RecordAccess {
                private val root by lazy { saf.rootDocId(tree) }
                override fun open(rel: String) = saf.find(tree, root, rel)?.let { contentResolver.openInputStream(saf.docUri(tree, it)) }
                override fun list(rel: String) = saf.find(tree, root, rel)?.let { id ->
                    saf.children(tree, id).map { com.eumeter.ui.files.core.RecordAccess.Child(it.name, it.isDir, it.size, it.modified) }
                }
            }
        }
        /** Handed over with READ permission only: a note's readable copy is never edited (eumeter wouldn't read it back). */
        override fun openRecordFile(rel: String, name: String, mime: String?) {
            lifecycleScope.launch {
                val uri = withContext(Dispatchers.IO) {
                    val tree = lib.store.recordTree ?: return@withContext null
                    val saf = Saf(contentResolver)
                    saf.find(tree, saf.rootDocId(tree), rel)?.let { handOver(tree, it) }
                } ?: run { lib.problem = "That note's copy isn't in the eumeter folder."; return@launch }
                val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime ?: "text/markdown").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                // the person's choice (default app or Android's chooser), euview only offered
                runCatching { startActivity(view) }
                    .onFailure { lib.problem = "No app here opens notes." }
            }
        }

        // ── eumeter, asked (docs/EUFILES_RECORD_OPS.md) ──
        /** The eumeter folder by path: a path grant, or a picker grant All-files access can see as a path. */
        override val recordPath: String? get() {
            val tree = lib.store.recordTree.takeIf { lib.recordConnected } ?: return null
            return if (Saf.isPath(tree)) tree.path else if (full) storage.pathOfTree(tree.toString()) else null
        }
        override val canOpenInEumeter: Boolean get() = eumeterInstalled
        /**
         * OPENING A NOTE RETURNS HERE (docs/EUFILES_RECORD_OPS.md §7.5): eumeter's link
         * window, started into eufiles' own task (no NEW_TASK), so Back from the note
         * comes back to eufiles. Through EuSeam.open it landed in eumeter's main
         * activity — the launcher's own task — and Back dropped the person on eumeter's
         * home. An eumeter without the link window still opens the old way.
         */
        override fun openInEumeter(link: com.eumeter.common.EuLink) {
            val view = Intent(Intent.ACTION_VIEW, Uri.parse(link.format())).setClassName(EUMETER, "$EUMETER.FamilyLinkActivity")
            val inOurTask = runCatching { startActivity(view); true }.getOrDefault(false)
            if (!inOurTask && !com.eumeter.seam.EuSeam.open(this@EufilesActivity, link)) lib.problem = "Couldn't open eumeter here."
        }
        override suspend fun eumeterOffers(): Set<String> =
            com.eumeter.seam.EuSeam.hello(this@EufilesActivity, com.eumeter.common.EuApps.EUMETER)?.offers?.toSet().orEmpty()
        /**
         * On the phone an ask is a VIEW of eumeter's thing with do=delete, sent
         * to eumeter's package (EumeterAsks.askLink): eufiles is in front, so
         * eumeter may come forward, and its own activity confirms. Asked only
         * when eumeter's hello lists the op — an older eumeter would read the
         * link as "open".
         */
        override suspend fun askEumeter(op: String, args: Map<String, String>): String? {
            if (op !in eumeterOffers()) return "This eumeter can't be asked that yet — delete it in eumeter."
            val link = com.eumeter.ui.files.core.EumeterAsks.askLink(op, args) ?: return "Nothing to ask eumeter."
            val opened = withContext(Dispatchers.Main) { com.eumeter.seam.EuSeam.open(this@EufilesActivity, link) }
            return if (opened) null else "Couldn't reach eumeter."
        }

        override val picking: Boolean get() = this@EufilesActivity.picking
        override val pickMultiple: Boolean get() = pickMany
        override val pickWants: String get() = com.eumeter.ui.filesmanager.PickTypes.words(pickTypes, pickMany)
        /** A file whose kind Android doesn't know by name is judged by what the viewers know of it (a .md, a .log). */
        override fun pickAccepts(item: com.eumeter.ui.filesmanager.Item) = item.isDir ||
            com.eumeter.ui.filesmanager.PickTypes.accepts(pickTypes, item.mime ?: PhoneStorage.mimeOf(item.name))
        override fun pick(item: com.eumeter.ui.filesmanager.Item) = pick(listOf(item))
        /** Hands back one file, or — when the asking app takes several (EXTRA_ALLOW_MULTIPLE) — all of them, each with a read grant. */
        override fun pick(items: List<com.eumeter.ui.filesmanager.Item>) {
            val wanted = (if (pickMany) items else items.take(1)).filter { !it.isDir }
            val uris = wanted.mapNotNull { i -> uriOfItem(i)?.let { i to it } }
            if (uris.isEmpty()) { lib.problem = "Can't hand that file over."; return }
            if (uris.size < wanted.size) { lib.problem = "${wanted.size - uris.size} of ${wanted.size} can't be handed over — nothing was sent. Take them out of the selection and send again."; return }
            val out = Intent().addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val (first, firstUri) = uris[0]
            if (uris.size == 1) out.setDataAndType(firstUri, first.mime ?: "*/*")
            out.clipData = android.content.ClipData.newRawUri(first.name, firstUri).also { c -> uris.drop(1).forEach { (_, u) -> c.addItem(android.content.ClipData.Item(u)) } }
            setResult(RESULT_OK, out)
            finish()
        }
        override fun cancelPick() { setResult(RESULT_CANCELED); finish() }
    }

    companion object {
        const val OPEN_PLACE = "com.eumeter.eufiles.action.OPEN_PLACE"
        const val SHORTCUT_DOWNLOADS = "com.eumeter.eufiles.action.DOWNLOADS"
        const val SHORTCUT_RECENT = "com.eumeter.eufiles.action.RECENT"

        /** OPEN_PLACE counts only through the guarded alias (manifest). */
        fun isOpenPlace(i: Intent?): Boolean =
            i?.action == OPEN_PLACE && i.component?.className?.endsWith(".OpenPlace") == true
        private const val EUMETER = "com.eumeter.app"
    }

    private fun LinkedFolder.info() = FolderInfo(uid, name, provider, cloud, backup, backedUpAt, showHidden, excluded)
}

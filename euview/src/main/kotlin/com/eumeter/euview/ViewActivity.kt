package com.eumeter.euview

import com.eumeter.ui.files.FolderRules
import com.eumeter.ui.files.ResumeBook
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.contentDescription
import com.eumeter.ui.files.LocalFileViewerPrefs
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.ui.files.FileKinds
import androidx.compose.foundation.verticalScroll
import com.eumeter.ui.files.FilePlatform
import com.eumeter.ui.files.FileSource
import com.eumeter.ui.files.FileViewer
import com.eumeter.ui.files.LocalFilePlatform

/**
 * euview's one screen: the file another app handed over ("Open with",
 * Share), shown by the shared viewers. Opened by itself, it offers a picker.
 * A file it can't show still gets its name, kind and "Open with…".
 */
class ViewActivity : ComponentActivity() {

    /** The window's words after an act (eu-look EuChips, docs/FAMILY_UI.md §14): what were system toasts. */
    val chips = com.eumeter.look.EuChips()

    private var current by mutableStateOf<FileSource?>(null)
    /** Opened with ACTION_EDIT: start in the editor (when the file can be edited). */
    private var startEdit by mutableStateOf(false)
    /**
     * euoffice is on this phone. Looked at each time euview comes to the front, and read as state where a viewer
     * decides between "Edit in euoffice" and its own editing: installed or removed while a file is open, the button
     * follows when the person is back. Seen on the emulator 2026-12-22: it had stayed "Edit in euoffice" after
     * euoffice was removed, and the press ended on the system's "No apps can perform this action".
     */
    private var officeHere by mutableStateOf(false)
    private var showSettings by mutableStateOf(false)
    /** The open file has unsaved edits or annotations (the viewer says so). */
    private var unsaved by mutableStateOf(false)
    /** A file that arrived while edits were unsaved, waiting on "Discard changes?". */
    private var pending by mutableStateOf<Pair<FileSource, Boolean>?>(null)
    /** The pictures that came with [pending] (several shared at once), swiped through once it opens. */
    private var pendingAlbum: List<UriSource>? = null
    private lateinit var settings: SettingsStore
    /** What the player asks of the window: full screen, picture-in-picture. */
    private val playerHost = PlayerHost()
    private lateinit var resumeStore: PrefsResumeStore
    /** The start screen's recents and places (Library.kt), and where the person is in it. */
    private lateinit var library: Library
    private val homeNav = HomeNav()
    private lateinit var listMemory: com.eumeter.look.EuListMemory
    /** The open file was chosen from euview's own first screen: Back returns there (a file another app handed over leaves to that app). */
    private var pickedHere by mutableStateOf(false)
    /** A folder's pictures, when one of them was opened from it: swiped through (AlbumPager). */
    private var album by mutableStateOf<List<UriSource>?>(null)
    /** The folder's sound and video, when one of them is open and euview can read the folder: the player's next and previous. */
    private var playlist: List<UriSource>? = null
    private var askLeave by mutableStateOf(false)
    /** A recent or a folder's file that would not open: why, said in a dialog that can also take it off Recent. */
    private var cantOpen by mutableStateOf<CantOpen?>(null)
    /** What was typed and not saved, parked in euview's own files (Drafts.kt) and offered back when the file opens again. */
    private lateinit var drafts: EuviewDrafts
    /** A picture shown full screen (a tap on it), and which pictures were rewritten here (Pictures.kt). */
    private val pictureHost = PictureHost()
    /** A picture's Info, asked from its ⋮: the lines to show (empty while they are read). */
    private var pictureInfo by mutableStateOf<Pair<String, List<Pair<String, String>>>?>(null)
    /** "Delete…" on a picture: waiting on the ask. */
    private var askDelete by mutableStateOf<UriSource?>(null)
    /** "Crop…" on a picture: the crop screen lies over it (PictureCrop.kt). */
    private var cropping by mutableStateOf<UriSource?>(null)
    /** "Save a copy": the bytes waiting for the place the person chooses. */
    private var copyToSave: ByteArray? = null
    /** Who waits to hear whether the copy was written (the office editor: its edits are then kept). */
    private var copyDone: ((Boolean) -> Unit)? = null
    private val saveCopyTo = registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val bytes = copyToSave; copyToSave = null
        val done = copyDone; copyDone = null
        if (uri == null || bytes == null) { done?.invoke(false); return@registerForActivityResult }
        Thread {
            val ok = runCatching { contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } != null }.getOrDefault(false)
            // say what it is called where the person put it (the picker may have changed the name)
            val name = if (ok) runCatching { UriSource(this, uri, null).name }.getOrNull() else null
            runOnUiThread {
                chips.say(if (ok) "Saved a copy: ${name ?: "done"}, in the folder you chose" else "Couldn't save the copy")
                done?.invoke(ok)
            }
        }.start()
    }

    /**
     * ONE BACK = ONE STEP (2026-11-18, the fix eufiles found first). Android
     * hands Back to the window as a key; Compose reads an unconsumed Back key
     * as "move focus out" (Key.Back -> FocusDirection.Exit), so while anything
     * on screen held keyboard focus (a text field after its keyboard closed, a
     * focusable list) the first Back only dropped that focus. Back goes
     * straight to the back handlers here. A showing soft keyboard still takes
     * Back first: the IME sees the key before the window does.
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        officeHere = EuofficeDoor.here(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        com.eumeter.look.euBarsAtStart(this)
        super.onCreate(savedInstanceState)
        settings = SettingsStore(this)
        Pictures.install()
        Viewers.init(this)
        resumeStore = PrefsResumeStore(this)
        drafts = EuviewDrafts(this)
        Thread { drafts.store.prune() }.start()
        library = Library(this)
        FamilyOffers.shown = java.lang.ref.WeakReference(library)   // eumeter's switch turns this very library
        val lists = getSharedPreferences("eu_lists", MODE_PRIVATE)
        listMemory = com.eumeter.look.EuListMemory.of({ lists.getString(it, null) }, { k, v -> lists.edit().putString(k, v).apply() })
        playerHost.pipAvailable = android.os.Build.VERSION.SDK_INT >= 26 &&
            packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)
        playerHost.enterPip = { enterPip() }
        playerHost.step = { forward -> stepMedia(forward) }
        playerHost.subtitlesFor = { src -> (src as? UriSource)?.let { FolderMates.subtitles(this, it) } ?: emptyList() }
        // COMING BACK after the system closed euview in the background (or a change it rebuilds the window for:
        // font size, language): a file opened from euview's own start screen opens again where it was; a file
        // another app handed over comes back with that app's intent, as before.
        val restored = savedInstanceState?.getString(STATE_URI)?.let { Uri.parse(it) }
        if (restored != null) {
            current = UriSource(this, restored, savedInstanceState.getString(STATE_MIME)).also { withSiblings(it) }
            pickedHere = true
        } else {
            // several pictures shared at once swipe like a folder's; anything else opens as one file
            val shared = sharedPictures(intent)
            if (shared != null) { current = shared.first(); album = shared.takeIf { it.size > 1 } }
            else current = sourceFrom(intent)
            // remembered once, when it arrives (not again on every rebuild of the window)
            (current as? UriSource)?.let {
                if (shared == null) withSiblings(it)
                if (savedInstanceState == null) { opened(it); playsAsItOpens(it) }
            }
            startEdit = intent?.action == Intent.ACTION_EDIT
        }
        // this app's own "Tones follow the day and seasons" (eu-seam TonesPref; eumeter may set it for all)
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        setContent {
            val s = settings.current
            val dark = when (s.theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // Status / navigation bar icons follow euview's theme, not only the system's.
            // the bars' icons follow the app's own dark or light from the first frame (eu-look EuBars)
            com.eumeter.look.EuBars(this@ViewActivity, dark)
            // FULL SCREEN (a video asked, or picture-in-picture): the system bars step aside, swiped back
            // in for a moment; a landscape video asked for from upright turns the window.
            val immersive = playerHost.fullscreen || playerHost.inPip || pictureHost.full
            // while the clock is hidden Android's status bar stays away (the family's own stands in: EuClockBar below)
            val clockHidden = com.eumeter.look.EuClock.hidden
            LaunchedEffect(immersive, playerHost.forceLandscape, clockHidden) {
                val c = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                if (immersive) {
                    c.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    c.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                } else c.show(if (clockHidden) androidx.core.view.WindowInsetsCompat.Type.navigationBars() else androidx.core.view.WindowInsetsCompat.Type.systemBars())
                requestedOrientation = if (playerHost.fullscreen && playerHost.forceLandscape)
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            LaunchedEffect(playerHost.pipAspect, playerHost.pipPlaying) { updatePipParams() }
            // THE FAMILY LOOK (eumeter's palette, type and shapes), in the chosen accent
            com.eumeter.look.EuFamily(dark, accent = if (dark) s.accent.dark else s.accent.light) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                  // the family's own status bar while the clock is hidden; none over a full-screen video or picture
                  com.eumeter.look.EuClockBar(window, immersive = immersive) {
                    val controls = remember {
                        EuviewControls(settings, openSettings = { showSettings = true }, saveCopy = { name, _, bytes, done -> saveCopyAs(name, bytes, done) })
                    }
                    CompositionLocalProvider(
                        LocalEuview provides controls,
                        LocalFilePlatform provides remember { platform() },
                        LocalFileViewerPrefs provides s.viewerPrefs(),
                        LocalPlayerHost provides playerHost,
                        LocalPictureHost provides pictureHost,
                    ) {
                        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                            if (uri != null) {
                                library.hold(uri, write = true)
                                openHere(UriSource(this, uri, contentResolver.getType(uri)))
                            }
                        }
                        // a folder for the start screen's Places: a lasting read grant for its tree, nothing more
                        val addFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                            if (uri != null) {
                                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                                Thread { val name = Tree.name(this, uri); runOnUiThread { library.addPlace(Place(uri.toString(), name, System.currentTimeMillis())) } }.start()
                            }
                        }
                        val src = current
                        // BACK: a file opened from euview's own first screen goes back to it — unsaved typing asks first
                        // (the editor's own Back is composed inside the viewer, after this one, so it is asked before this).
                        // (the bar's arrow can be tapped mid-edit: typing is never dropped without an ask)
                        val toStart = { if (unsaved) askLeave = true else { current = null; pickedHere = false; album = null; noPlaylist() } }
                        BackHandler(enabled = src != null && pickedHere) { toStart() }
                        // a file another app handed over leaves to that app with Back: unsaved changes ask first there too
                        BackHandler(enabled = src != null && !pickedHere && unsaved) { askLeave = true }
                        // inside the start screen (a folder) Back steps up one level
                        BackHandler(enabled = src == null && !homeNav.atTop) { homeNav.back() }
                        // a picture filling the screen: Back brings the bars back first. It only fills the screen while
                        // a picture is what is open.
                        val isPicture = src != null && remember(src) { FileKinds.of(src.name, src.mime) == com.eumeter.ui.files.FileKind.IMAGE }
                        LaunchedEffect(isPicture) { if (!isPicture) pictureHost.full = false }
                        BackHandler(enabled = pictureHost.full) { pictureHost.full = false }
                        val viewerMod = if (immersive) Modifier else Modifier.safeDrawingPadding()
                        val al = album
                        if (src != null && al != null && al.any { it === src }) {
                            val start = remember(al) { al.indexOfFirst { it === src } }
                            AlbumPager(al, start, Modifier, onSettled = { current = it as UriSource }) { pic ->
                                // pictures another app shared leave to that app, as one picture does
                                FileViewer(pic, viewerMod, onBack = if (pickedHere) toStart else null)
                            }
                        }
                        else if (src != null) FileViewer(src, viewerMod, edit = startEdit, onBack = if (pickedHere) toStart else null)
                        else CompositionLocalProvider(com.eumeter.look.LocalEuListMemory provides listMemory) {
                            StartScreen(
                                library, homeNav,
                                onOpen = { uri, mime, name -> openRecent(uri, mime, name, folderLost = when {
                                    homeNav.place != null -> FOLDER_LOST
                                    else -> null
                                }) },
                                progress = { r -> resumeStore.progress(r) },
                                onOpenAlbum = { list, i -> openAlbum(list, i) },
                                // (a phone with no file picker at all: said, not a crash or a dead button)
                                onPickFile = { if (runCatching { pick.launch(arrayOf("*/*")) }.isFailure) chips.say(NO_PICKER) },
                                onAddFolder = { if (runCatching { addFolder.launch(null) }.isFailure) chips.say(NO_PICKER) },
                                // The family's gear: the few settings worth a quick change, then the full page.
                                gear = { EuviewGear(controls, withWrap = true) },
                                modifier = Modifier.safeDrawingPadding(),
                            )
                        }
                        // Settings lie over the file rather than replacing it, so a
                        // playing track, an open PDF or a find stay as they were.
                        // Composed last, so its Back wins over the viewer's.
                        if (showSettings) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            BackHandler { showSettings = false }
                            SettingsScreen(settings, dark, onBack = { showSettings = false }, Modifier.safeDrawingPadding(), library)
                        }
                        cantOpen?.let { c ->
                            AlertDialog(
                                onDismissRequest = { cantOpen = null },
                                title = { Text("Can't open “${c.name}”") },
                                text = { Text(c.reason) },
                                confirmButton = {
                                    // the one useful act on a dead recent, offered where it is noticed
                                    val r = c.recent
                                    if (r != null) TextButton(onClick = { cantOpen = null; library.forget(r) }) { EuLabel("Remove from recents") }
                                    else TextButton(onClick = { cantOpen = null }) { EuLabel("OK") }
                                },
                                dismissButton = if (c.recent != null) ({ TextButton(onClick = { cantOpen = null }) { EuLabel("Keep") } }) else null,
                            )
                        }
                        if (askLeave) AlertDialog(
                            onDismissRequest = { askLeave = false },
                            title = { Text("Discard changes?") },
                            text = { Text("${current?.name ?: "This file"} has unsaved changes.") },
                            confirmButton = {
                                TextButton(onClick = {
                                    askLeave = false; unsaved = false
                                    // thrown away on purpose: not offered back the next time the file opens
                                    current?.let { drafts.discard(it) }
                                    // back where Back leads: the start screen for a file opened here, else the app that sent it
                                    if (pickedHere) { current = null; pickedHere = false; album = null } else finish()
                                }) { EuLabel("Discard", color = MaterialTheme.colorScheme.error) }
                            },
                            dismissButton = { TextButton(onClick = { askLeave = false }) { EuLabel("Keep editing") } },
                        )
                        pending?.let { (next, edit) ->
                            AlertDialog(
                                onDismissRequest = { pending = null },
                                title = { Text("Discard changes?") },
                                text = { Text("${current?.name ?: "This file"} has unsaved changes. ${next.name} is waiting to open.") },
                                confirmButton = {
                                    TextButton(onClick = {
                                        pending = null; unsaved = false
                                        current?.let { drafts.discard(it) }
                                        album = pendingAlbum; pendingAlbum = null
                                        noPlaylist()
                                        current = next; startEdit = edit; showSettings = false; pickedHere = false
                                        (next as? UriSource)?.let { if (album == null) withSiblings(it) }
                                    }) { EuLabel("Discard", color = MaterialTheme.colorScheme.error) }
                                },
                                dismissButton = { TextButton(onClick = { pending = null; pendingAlbum = null }) { EuLabel("Keep editing") } },
                            )
                        }
                    }
                    // CROP lies over the picture, as Settings lie over a file: Back or its arrow returns to the picture as it was
                    cropping?.let { pic ->
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            PictureCropScreen(
                                pic,
                                onSave = { frame, over, done -> saveCrop(pic, frame, over, done) },
                                onClose = { cropping = null },
                                modifier = Modifier.safeDrawingPadding(),
                            )
                        }
                    }
                    PictureDialogs()
                    // THE FAMILY'S CHIP, bottom centre over whatever is open (eumeter's place for it)
                    androidx.compose.foundation.layout.Box(
                        Modifier.fillMaxSize().safeDrawingPadding().padding(bottom = 24.dp, start = 16.dp, end = 16.dp),
                        contentAlignment = Alignment.BottomCenter,
                    ) { com.eumeter.look.EuChipHost(chips) }
                  }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val src = current as? UriSource
        if (src != null && pickedHere) { outState.putString(STATE_URI, src.uri.toString()); outState.putString(STATE_MIME, src.mime) }
    }

    /**
     * THE WINDOW STOPS SHOWING (another app, the home screen, the screen off, a rebuild for a new font size): the
     * last moment sure to run before the system may end euview. Whatever is typed, annotated or changed and not
     * saved is parked now (Drafts.kt), and offered back when the file opens again.
     */
    override fun onStop() {
        if (::drafts.isInitialized) drafts.flush()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val shared = sharedPictures(intent)
        val next = shared?.first() ?: sourceFrom(intent) ?: return
        val pics = shared?.takeIf { it.size > 1 }
        val edit = intent.action == Intent.ACTION_EDIT
        // Never drop typing for a file that just arrived: ask first.
        if (unsaved) { pending = next to edit; pendingAlbum = pics }
        else {
            album = pics; current = next; startEdit = edit; showSettings = false; pickedHere = false
            noPlaylist()
            (next as? UriSource)?.let { if (pics == null) withSiblings(it); playsAsItOpens(it) }
        }
        (next as? UriSource)?.let { opened(it) }
    }

    /** A file chosen on the start screen: opened, Back returns there. */
    private fun openHere(src: UriSource) {
        album = null
        noPlaylist()
        current = src; startEdit = false; pickedHere = true
        opened(src)
        withSiblings(src)
        playsAsItOpens(src)
    }

    /** A sound or video just opened by the person starts playing (Settings › "Play as soon as it opens"); the player takes this once. */
    private fun playsAsItOpens(src: UriSource) {
        if (settings.current.playOnOpen) playerHost.autoplayFor = src
    }

    private fun noPlaylist() {
        playlist = null
        playerHost.inFolder = false; playerHost.hasPrevious = false; playerHost.hasNext = false
    }

    private fun withPlaylist(list: List<UriSource>, at: UriSource) {
        val i = list.indexOfFirst { it === at }
        playlist = list
        playerHost.inFolder = i >= 0 && list.size > 1
        playerHost.hasPrevious = FolderRules.step(list.size, i, forward = false) != null
        playerHost.hasNext = FolderRules.step(list.size, i, forward = true) != null
    }

    /** The player's next / previous: the folder's file after (or before) the open one, which starts playing. */
    private fun stepMedia(forward: Boolean) {
        val list = playlist ?: return
        val to = FolderRules.step(list.size, list.indexOfFirst { it === current }, forward)?.let { list[it] } ?: return
        current = to; startEdit = false
        withPlaylist(list, to)
        playerHost.autoplayFor = to
        opened(to)
    }

    /**
     * A PICTURE OPENED ALONE swipes to the folder's other pictures whenever euview can read the folder (a
     * file:// path, a folder added to Places): looked up off the main thread, and only taken if that picture is
     * still the one open. Where the folder can't be read it stays one picture, as before.
     */
    private fun withSiblings(src: UriSource) {
        val kind = FileKinds.of(src.name, src.mime)
        // sound and video: the folder's others in the order of their names, for the player's next and previous
        if (kind == com.eumeter.ui.files.FileKind.AUDIO || kind == com.eumeter.ui.files.FileKind.VIDEO) {
            Thread {
                val list = FolderMates.media(this, src) ?: return@Thread
                runOnUiThread { if (current === src) withPlaylist(list, src) }
            }.start()
            return
        }
        if (kind != com.eumeter.ui.files.FileKind.IMAGE) return
        Thread {
            val list = PictureActs.siblings(this, src) ?: return@Thread
            runOnUiThread { if (current === src && album == null) album = list }
        }.start()
    }

    /** A folder's picture, with the folder's other pictures to swipe to (only the one tapped goes to Recent). */
    private fun openAlbum(list: List<DocEntry>, index: Int) {
        val pics = list.map { UriSource(this, it.uri, it.mime) }
        val first = pics.getOrNull(index) ?: return
        openHere(first)
        album = pics
    }

    /**
     * A recent or a folder's file: first a quick look that euview may still read it (a file another
     * app handed over is often lent for one look only), then open it.
     */
    /** [folderLost]: what to say when the file lies in an added folder (a place) whose grant is gone; null for a recent. */
    private fun openRecent(uri: Uri, mime: String?, name: String, folderLost: String?) {
        Thread {
            // why it failed decides what is said: a permission taken back is not a file that is gone
            val problem: String? = try {
                if (contentResolver.openInputStream(uri)?.use { it.read() } == null) GONE else null
            } catch (e: SecurityException) {
                folderLost ?: library.recents.firstOrNull { it.uri == uri.toString() }?.from?.let { "$it lent it to euview for one look only. Ask for it again in $it." } ?: LENT
            } catch (e: Exception) {
                GONE
            }
            runOnUiThread {
                if (problem == null) openHere(UriSource(this, uri, mime ?: contentResolver.getType(uri)))
                else cantOpen = CantOpen(name, problem, library.recents.firstOrNull { it.uri == uri.toString() }.takeIf { folderLost == null })
            }
        }.start()
    }

    /** Remembered on the start screen (when recents are on), with a small picture made off the main thread. */
    private fun opened(src: UriSource) {
        if (!library.keepRecents) return
        val key = src.uri.toString()
        Thread {
            val name = src.name; val size = src.size
            // lent for one look (no lasting grant, not under an added folder): its row says where to ask for it again
            val lent = !lasting(src.uri)
            val from = if (lent) senderName() else null
            runOnUiThread { library.remember(Recent(key, name, src.mime, size, System.currentTimeMillis(), lent = lent, from = from)) }
            val thumb = Thumbs.make(this, src.uri, name, src.mime)
            if (thumb != null) runOnUiThread { library.putThumb(key, thumb) }
        }.start()
    }

    /** Whether euview can open [uri] again after a restart: a file path, a grant it holds, or a file under an added folder. */
    private fun lasting(uri: Uri): Boolean = runCatching {
        uri.scheme == "file" ||
            contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission } ||
            (android.provider.DocumentsContract.isTreeUri(uri) && library.places.any { p ->
                runCatching { android.provider.DocumentsContract.getTreeDocumentId(Uri.parse(p.uri)) == android.provider.DocumentsContract.getTreeDocumentId(uri) }.getOrDefault(false)
            })
    }.getOrDefault(false)

    /** The name of the app that handed the open file over ("WhatsApp"), when the system says which it was. */
    private fun senderName(): String? = runCatching {
        val pkg = referrer?.takeIf { it.scheme == "android-app" }?.host?.takeIf { it != packageName } ?: return null
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString().takeIf { it.isNotBlank() }
    }.getOrNull()

    /**
     * SEVERAL PICTURES SHARED AT ONCE (ACTION_SEND_MULTIPLE, a gallery's selection): their links, from the
     * intent's ClipData (where the system puts the read grants) and its EXTRA_STREAM list, as sources to swipe
     * through. Only pictures are kept; null when this isn't such a share or none of them is a picture.
     */
    private fun sharedPictures(intent: Intent?): List<UriSource>? {
        if (intent?.action != Intent.ACTION_SEND_MULTIPLE) return null
        val uris = LinkedHashSet<Uri>()
        intent.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i)?.uri?.let { uris += it } }
        val extra: List<Uri>? = if (android.os.Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
        extra?.let { uris += it }
        // the sender said "image/…" for all of them: believed; a mixed share is sorted by each link's own type
        val allPictures = intent.type?.startsWith("image/") == true
        val pics = uris.mapNotNull { u ->
            val mime = runCatching { contentResolver.getType(u) }.getOrNull()
            if (allPictures || mime?.startsWith("image/") == true) UriSource(this, u, mime ?: intent.type?.takeIf { !it.endsWith("/*") }) else null
        }
        return pics.takeIf { it.isNotEmpty() }
    }

    private fun sourceFrom(intent: Intent?): FileSource? {
        intent ?: return null
        val uri: Uri? = when (intent.action) {
            // EDIT carries the same data uri (with a write grant when the sender gave one).
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> intent.data
            Intent.ACTION_SEND -> if (android.os.Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") (intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            else -> null
        }
        if (uri != null) {
            // When the sending app lets the grant last (the system's file picker does), keep it: the file then
            // opens again from Recent after a restart. Most apps lend for one look only; nothing is asked of them.
            if (intent.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0)
                library.hold(uri, write = intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
            return UriSource(this, uri, intent.type ?: contentResolver.getType(uri))
        }
        // Shared plain text (no file): show it as a text file.
        if (intent.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return null
            return com.eumeter.ui.files.BytesSource("Shared text.txt", text.toByteArray(), "text/plain")
        }
        return null
    }

    private fun platform() = FilePlatform(
        decodeImage = { bytes -> decodeBounded(bytes)?.asImageBitmap() },
        openPdf = { src -> (src as? UriSource)?.let { AndroidPdf.open(this, it) } },
        renderMarkdown = { src, accent, onSurface, codeBg ->
            com.eumeter.ui.note.renderLiveMarkdown(src, accent, onSurface, codeBg, revealRange = null).text
        },
        // euoffice on this phone edits office files; one it would not take goes to the person's own choice
        editInOffice = { src ->
            (src as? UriSource)?.takeIf { officeHere && Office.isOffice(it) }
                ?.let { u -> { if (!EuofficeDoor.edit(this, u)) openElsewhere(u) } }
        },
        openWith = { src -> (src as? UriSource)?.let { openElsewhere(it) } ?: chips.say("${src.name} isn't a file on this phone: there is nothing to hand to another app. Share sends its text.") },
        media = { src, video, modifier -> MediaView(src, video, modifier) },
        share = { src -> shareElsewhere(src) },
        print = { src -> Printing.actionFor(this, src) },
        onSettings = { showSettings = true },
        backHandler = { enabled, onBack -> BackHandler(enabled, onBack) },
        save = { src, bytes -> (src as? UriSource)?.write(bytes) ?: throw java.io.IOException("This isn't a file: there is nothing to save it to.") },
        canSave = { it is UriSource },
        onUnsavedChange = { unsaved = it },
        web = { content, mime, modifier -> OfflinePage(content, mime, modifier) },
        saveCopy = { name, _, bytes -> saveCopyAs(name, bytes, null) },
        resume = resumeStore,
        immersive = { playerHost.fullscreen || playerHost.inPip },
        // euview's own engines for the kinds they do better (Viewers.kt): deep-zoom pictures, pdf.js, foliate-js
        bodyFor = { src, kind -> Viewers.bodyFor(src, kind) },
        highlight = { code, ext, dark -> CodeColours.colour(code, ext, dark) },
        // a file lent to read says so on entering the editor, and keeps changes as a copy (U70)
        writable = { (it as? UriSource)?.writable == true },
        saveCopyThen = { name, _, bytes, done -> saveCopyAs(name, bytes, done) },
        drafts = drafts,
        say = { chips.say(it) },
        offer = { text, action, run -> chips.offer(text, action, run) },
        moreFor = { src, kind -> pictureMenu(src, kind) },
    )

    /** The system's "save as" for [bytes]; [done] hears whether a copy was written. No picker on this phone: said. */
    private fun saveCopyAs(name: String, bytes: ByteArray, done: ((Boolean) -> Unit)?) {
        copyToSave = bytes; copyDone = done
        if (runCatching { saveCopyTo.launch(name) }.isFailure) {
            copyToSave = null; copyDone = null
            chips.say("Couldn't save a copy: this phone has no file picker to choose a place with.")
            done?.invoke(false)
        }
    }

    // ── a picture's ⋮: Info, Rotate, Delete (PictureActs.kt) ───────────────────

    private fun pictureMenu(src: FileSource, kind: com.eumeter.ui.files.FileKind): List<Pair<String, () -> Unit>> {
        if (src !is UriSource) return emptyList()
        // every other kind of file: what it is (a sound's or a video's length, picture size, bit rate, names)
        if (kind != com.eumeter.ui.files.FileKind.IMAGE || FileKinds.extensionOf(src.name) == "svg" || src.mime?.startsWith("image/svg") == true) return listOf(
            "Info" to {
                pictureInfo = src.name to emptyList()
                Thread { val lines = FileInfo.lines(this@ViewActivity, src, kind); runOnUiThread { if (pictureInfo?.first == src.name) pictureInfo = src.name to lines } }.start()
                Unit
            },
        )
        return buildList {
            add("Info" to {
                pictureInfo = src.name to emptyList()
                Thread { val lines = PictureActs.info(this@ViewActivity, src); runOnUiThread { if (pictureInfo?.first == src.name) pictureInfo = src.name to lines } }.start()
                Unit
            })
            // written over the file where euview may; a picture lent to read is turned as a copy the person places
            val how = if (src.writable) "" else " (as a copy…)"
            // wallpaper, a contact's photo: whatever apps on the phone take a picture "as" something
            if (src.uri.scheme == "content") add("Use as…" to { useAs(src) })
            add("Rotate right$how" to { rotate(src, clockwise = true) })
            add("Rotate left$how" to { rotate(src, clockwise = false) })
            // beside Rotate: a frame to drag; it asks before the original is written over, and offers a copy beside that
            add("Crop…" to { pictureHost.full = false; cropping = src })
            // only where it can work: a picture lent to look at is deleted in the app that holds it
            if (src.writable) add("Delete…" to { askDelete = src })
        }
    }

    /** The system's "use this picture as…" (wallpaper, contact photo), with a read grant: the person picks which. */
    private fun useAs(src: UriSource) {
        val attach = Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(src.uri, src.mime ?: "image/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).putExtra("mimeType", src.mime ?: "image/*")
        attach.clipData = ClipData.newRawUri(src.name, src.uri)
        if (runCatching { startActivity(Intent.createChooser(attach, null)) }.isFailure) chips.say("No app on this phone takes a picture as a wallpaper or a contact's photo.")
    }

    private fun rotate(src: UriSource, clockwise: Boolean) {
        chips.say("Turning ${src.name}…")
        Thread {
            val r = runCatching {
                val bytes = PictureActs.turn(this, src, clockwise)
                if (src.writable) { src.write(bytes); null } else bytes
            }
            runOnUiThread {
                r.onSuccess { copy ->
                    if (copy == null) { pictureHost.rewritten(src.uri.toString()); chips.say("Turned: ${src.name} itself was changed.") }
                    else saveCopyAs(src.name, copy, null)
                }.onFailure { e -> chips.say(e.message?.takeIf { it.isNotBlank() } ?: "Couldn't turn ${src.name}.") }
            }
        }.start()
    }

    /**
     * The crop screen's Save: the cut is made off the main thread, then written over the picture itself
     * ([over]; the screen has asked) or handed to the system's save-as. [done] hears whether it was kept.
     */
    private fun saveCrop(src: UriSource, frame: Crop.Frame, over: Boolean, done: (Boolean) -> Unit) {
        Thread {
            val r = runCatching {
                val bytes = PictureActs.crop(this, src, frame)
                if (over) { src.write(bytes); null } else bytes
            }
            runOnUiThread {
                r.onSuccess { copy ->
                    if (copy == null) { pictureHost.rewritten(src.uri.toString()); chips.say("Cropped: ${src.name} itself was changed."); done(true) }
                    else saveCopyAs(src.name, copy, done)
                }.onFailure { e -> chips.say(e.message?.takeIf { it.isNotBlank() } ?: "Couldn't crop ${src.name}."); done(false) }
            }
        }.start()
    }

    private fun deletePicture(src: UriSource) {
        Thread {
            val r = runCatching { PictureActs.delete(this, src) }
            runOnUiThread {
                r.onSuccess {
                    chips.say("Deleted ${src.name}, forever.")
                    library.recents.firstOrNull { it.uri == src.uri.toString() }?.let { library.forget(it) }
                    drafts.discard(src)
                    // on to the folder's next picture; with none left, back where Back leads
                    val al = album
                    val at = al?.indexOfFirst { it === src } ?: -1
                    val rest = al?.filter { it !== src }.orEmpty()
                    if (at >= 0 && rest.isNotEmpty()) { current = rest[at.coerceAtMost(rest.lastIndex)]; album = rest.takeIf { it.size > 1 } }
                    else if (current === src) { album = null; if (pickedHere) { current = null; pickedHere = false } else finish() }
                }.onFailure { e -> chips.say(e.message?.takeIf { it.isNotBlank() } ?: "Couldn't delete ${src.name}.") }
            }
        }.start()
    }

    @androidx.compose.runtime.Composable
    private fun PictureDialogs() {
        pictureInfo?.let { (name, lines) ->
            AlertDialog(
                onDismissRequest = { pictureInfo = null },
                title = { Text(name, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                text = {
                    // everything shown can be selected and copied; a long list scrolls
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (lines.isEmpty()) Text("Reading…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            lines.forEach { (label, value) ->
                                Column {
                                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(value, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { pictureInfo = null }) { EuLabel("Close") } },
            )
        }
        askDelete?.let { src ->
            com.eumeter.look.EuConfirm(
                title = "Delete “${src.name}” forever?",
                // honest about where it goes: euview has no trash, and can't reach another app's
                text = "It is removed from where it is kept, at once. euview has no trash: this can't be undone.",
                confirm = "Delete forever", destructive = true,
                onConfirm = { askDelete = null; deletePicture(src) },
                onDismiss = { askDelete = null },
            )
        }
    }

    // ── picture-in-picture ──────────────────────────────────────────────────

    private fun pipParams(): android.app.PictureInPictureParams? {
        if (android.os.Build.VERSION.SDK_INT < 26) return null
        val b = android.app.PictureInPictureParams.Builder().setAspectRatio(playerHost.pipAspect ?: android.util.Rational(16, 9))
        // Android 12+: going home while a video plays carries it on in a small window by itself.
        if (android.os.Build.VERSION.SDK_INT >= 31) b.setAutoEnterEnabled(playerHost.pipPlaying && playerHost.pipAspect != null).setSeamlessResizeEnabled(true)
        return b.build()
    }

    private fun updatePipParams() {
        if (!playerHost.pipAvailable) return
        pipParams()?.let { p -> runCatching { setPictureInPictureParams(p) } }
    }

    private fun enterPip() {
        if (!playerHost.pipAvailable || playerHost.pipAspect == null) return
        pipParams()?.let { p -> runCatching { enterPictureInPictureMode(p) } }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Before Android 12 there is no auto-enter: going home while a video plays enters it here.
        if (android.os.Build.VERSION.SDK_INT in 26..30 && playerHost.pipPlaying) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        playerHost.inPip = isInPictureInPictureMode
    }

    /** The system share sheet, with a read grant for the file — never back to euview itself. */
    private fun shareElsewhere(src: FileSource) {
        val send = Intent(Intent.ACTION_SEND)
        if (src is UriSource) {
            send.setType(src.mime ?: "*/*")
                .putExtra(Intent.EXTRA_STREAM, src.uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri(src.name, src.uri)
        } else {
            // Shared text that never was a file: send it on as text.
            val text = runCatching { String(src.read(1024 * 1024), Charsets.UTF_8) }.getOrNull()
                ?: run { chips.say("Couldn't read ${src.name} to share it."); return }
            send.setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(send, null)
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, ViewActivity::class.java)))
        if (runCatching { startActivity(chooser) }.isFailure) chips.say("Couldn't share ${src.name}: no app on this phone takes it.")
    }

    /** Hand the file on to another app — never back to euview itself. */
    private fun openElsewhere(src: UriSource) {
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(src.uri, src.mime ?: "*/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(view, null)
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, ViewActivity::class.java)))
        if (runCatching { startActivity(chooser) }.isFailure) chips.say("No other app on this phone opens ${src.name}.")
    }

    /** Decodes no bigger than ~4096 px on the long side (a 50 MP photo would not fit in memory). */
    private fun decodeBounded(bytes: ByteArray): android.graphics.Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 4096) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        return upright(bmp, bytes)
    }

    /**
     * Turns a photo the way its camera says it was held. BitmapFactory ignores
     * the EXIF orientation, so every photo taken with the phone upright (or
     * upside down) showed lying on its side.
     */
    private fun upright(bmp: android.graphics.Bitmap, bytes: ByteArray): android.graphics.Bitmap {
        val orientation = runCatching {
            android.media.ExifInterface(java.io.ByteArrayInputStream(bytes))
                .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(android.media.ExifInterface.ORIENTATION_NORMAL)
        val m = android.graphics.Matrix()
        when (orientation) {
            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            android.media.ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            android.media.ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return bmp
        }
        return runCatching { android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true) }.getOrDefault(bmp)
    }
}

/**
 * V6 on Android: the platform's own PdfRenderer — no library. It needs a
 * seekable file, and many providers hand out pipes, so the PDF is copied to
 * euview's cache first (removed again on close).
 */
class AndroidPdf private constructor(
    private val file: java.io.File,
    private val fd: android.os.ParcelFileDescriptor,
    private val renderer: android.graphics.pdf.PdfRenderer,
) : com.eumeter.ui.files.PdfDoc {
    override val pageCount: Int get() = renderer.pageCount
    override fun aspect(index: Int): Float = renderer.openPage(index).use { it.height.toFloat() / it.width.coerceAtLeast(1) }
    override fun render(index: Int, widthPx: Int): androidx.compose.ui.graphics.ImageBitmap? =
        renderer.openPage(index).use { page ->
            val h = (widthPx.toFloat() * page.height / page.width.coerceAtLeast(1)).toInt().coerceIn(1, 8192)
            val bmp = android.graphics.Bitmap.createBitmap(widthPx, h, android.graphics.Bitmap.Config.ARGB_8888)
            bmp.eraseColor(android.graphics.Color.WHITE)
            page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp.asImageBitmap()
        }
    /**
     * The page's words: Android 15's renderer reads them (getTextContents, in
     * an SDK extension some phones lack), so it is reached by name and any
     * failure means "can't" rather than a crash.
     */
    override fun text(index: Int): String? = runCatching {
        if (android.os.Build.VERSION.SDK_INT < 35) return null
        renderer.openPage(index).use { page ->
            val parts = page.javaClass.getMethod("getTextContents").invoke(page) as? List<*> ?: return null
            parts.mapNotNull { p -> p?.javaClass?.getMethod("getText")?.invoke(p) as? String }.joinToString("\n")
        }
    }.getOrNull()

    override fun close() { runCatching { renderer.close() }; runCatching { fd.close() }; file.delete() }

    companion object {
        fun open(ctx: android.content.Context, src: UriSource): AndroidPdf? = runCatching {
            val f = java.io.File.createTempFile("view", ".pdf", ctx.cacheDir)
            ctx.contentResolver.openInputStream(src.uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
                ?: return null
            val fd = android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
            AndroidPdf(f, fd, android.graphics.pdf.PdfRenderer(fd))
        }.getOrNull()
    }
}

/**
 * A word after an act: in euview's window, THE FAMILY'S CHIP (eu-look
 * EuChips, docs/FAMILY_UI.md §14); from anywhere else (no window of ours
 * to hold it), the system's toast. Call on the main thread.
 */
fun euviewSay(ctx: android.content.Context, text: String) {
    var c: android.content.Context? = ctx
    while (c is android.content.ContextWrapper && c !is ViewActivity) c = c.baseContext
    (c as? ViewActivity)?.chips?.say(text) ?: android.widget.Toast.makeText(ctx, text, android.widget.Toast.LENGTH_LONG).show()
}

/** A file behind a content:// (or file://) URI. */
class UriSource(private val ctx: android.content.Context, val uri: Uri, override val mime: String?) : FileSource {
    private val meta: Pair<String, Long?> by lazy {
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (!c.moveToFirst()) null else {
                    val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { c.getString(it) }
                    val s = c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { c.getLong(it) }
                    (n ?: uri.lastPathSegment ?: "File") to s
                }
            }
        }.getOrNull() ?: ((uri.lastPathSegment ?: "File") to null)
    }
    override val name: String get() = meta.first
    override val size: Long? get() = meta.second

    /**
     * Whether euview was given leave to write this file back: a write grant from the app that sent it, or
     * the system picker's lasting one. Mail apps and most "Open with" senders lend a file to READ only;
     * then an edit is kept with "Save a copy" instead of a Save that can only fail.
     */
    val writable: Boolean by lazy {
        runCatching {
            when (uri.scheme) {
                "content" -> ctx.checkUriPermission(uri, android.os.Process.myPid(), android.os.Process.myUid(),
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
                    ctx.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
                "file" -> uri.path?.let { java.io.File(it).canWrite() } == true
                else -> false
            }
        }.getOrDefault(false)
    }
    /**
     * Writes [bytes] over the whole file: "wt" (truncate) first, "w" where a
     * provider doesn't know "wt" — then cut any old tail off ("w" doesn't
     * always truncate) and read it back to be sure. Throws with a message to
     * show; the editor keeps the typed text either way.
     */
    fun write(bytes: ByteArray) {
        val cr = ctx.contentResolver
        fun open(mode: String): java.io.OutputStream = cr.openOutputStream(uri, mode) ?: throw java.io.FileNotFoundException(mode)
        val out = try { open("wt") }
        catch (e: SecurityException) { throw java.io.IOException(READ_ONLY) }
        catch (e: Exception) {
            // "wt" unknown to this provider, or no write access at all.
            try { open("w") } catch (e2: Exception) { throw java.io.IOException(READ_ONLY) }
        }
        try {
            out.use {
                it.write(bytes)
                it.flush()
                (it as? java.io.FileOutputStream)?.let { f ->
                    runCatching { if (f.channel.size() > bytes.size) f.channel.truncate(bytes.size.toLong()) }
                    runCatching { f.fd.sync() }
                }
            }
        } catch (e: SecurityException) {
            throw java.io.IOException(READ_ONLY)
        } catch (e: java.io.IOException) {
            throw java.io.IOException("Couldn't save: ${e.message ?: "the write failed"}.")
        }
        // Read it back: a provider that ignored the truncate would leave the old tail behind.
        val back = runCatching { read(bytes.size + 1) }.getOrNull() ?: return
        if (!back.contentEquals(bytes)) throw java.io.IOException("Saved, but the file reads back differently. Check it before closing.")
    }

    override fun read(limit: Int): ByteArray =
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0
            while (total < limit) {
                val n = input.read(buf, 0, minOf(buf.size, limit - total))
                if (n < 0) break
                out.write(buf, 0, n); total += n
            }
            out.toByteArray()
        } ?: ByteArray(0)
}

private class CantOpen(val name: String, val reason: String, val recent: Recent?)

private const val LENT = "The app it came from lent it to euview for one look only. Open it again from that app."
private const val NO_PICKER = "This phone has no file picker to choose with. Open the file from another app instead (its Open with… or Share)."
private const val GONE = "It is no longer where it was: it may have been moved, renamed or deleted."
private const val FOLDER_LOST = "euview can no longer read this folder. Remove it from Places and add it again."

private const val STATE_URI = "euview.open.uri"
private const val STATE_MIME = "euview.open.mime"

private const val READ_ONLY = "The app that sent this file lets euview read it, not change it. Your changes are still here: keep them with Save a copy."

/**
 * Remembered places (a video's time, a PDF's page) in euview's own private
 * preferences — app data, no permission. See [ResumeBook].
 */
class PrefsResumeStore(ctx: android.content.Context) : com.eumeter.ui.files.ResumeStore {
    private val sp = ctx.getSharedPreferences("euview_resume", android.content.Context.MODE_PRIVATE)
    private val book = ResumeBook(object : ResumeBook.Kv {
        override fun all(): Map<String, String> = sp.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
        override fun get(key: String): String? = sp.getString(key, null)
        override fun put(key: String, value: String) { sp.edit().putString(key, value).apply() }
        override fun remove(keys: Collection<String>) { if (keys.isNotEmpty()) sp.edit().apply { keys.forEach { remove(it) } }.apply() }
    })

    private fun key(source: FileSource): String =
        ResumeBook.fileKey(source.name, source.size, (source as? UriSource)?.uri?.toString())

    override fun load(source: FileSource, what: String): Long? = runCatching { book.load(key(source), what) }.getOrNull()
    override fun save(source: FileSource, what: String, value: Long?) { runCatching { book.save(key(source), what, value) } }

    /** How far a remembered file was read ("p. 42 of 310", "37%"), by the same key it was saved under. */
    fun progress(r: Recent): String? = runCatching {
        val k = ResumeBook.fileKey(r.name, r.size, r.uri)
        LibraryRules.progressLabel(book.load(k, "pdf-page"), book.load(k, "pdf-pages"), book.load(k, "book-pct"))
    }.getOrNull()
}

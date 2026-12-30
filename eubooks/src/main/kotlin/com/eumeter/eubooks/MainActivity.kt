package com.eumeter.eubooks

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.eumeter.look.EuFamily
import com.eumeter.look.EuTheme
import com.eumeter.look.euDark
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import java.io.File

const val EXTRA_KINDLE = "com.eumeter.eubooks.KINDLE"
private const val ASKED = "eubooks.asked"
private const val FOLDER = "eubooks.folder"

/** A folder the person chose through the system's chooser, read through Android's documents (no storage permission). */
class TreeFolder(private val cr: android.content.ContentResolver, private val tree: Uri) : DoorFolder {
    override val label: String = runCatching { android.provider.DocumentsContract.getTreeDocumentId(tree).substringAfterLast(':').ifBlank { "the folder" } }.getOrDefault("the folder")

    override fun files(depth: Int, limit: Int): List<DoorFile> {
        val out = ArrayList<DoorFile>()
        fun walk(docId: String, d: Int, under: String) {
            val children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val cols = arrayOf(
                android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID, android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE, android.provider.DocumentsContract.Document.COLUMN_SIZE,
                android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            )
            val dirs = ArrayList<Pair<String, String>>()
            runCatching {
                cr.query(children, cols, null, null, null)?.use { c ->
                    while (c.moveToNext() && out.size < limit) {
                        val id = c.getString(0) ?: continue
                        val name = c.getString(1) ?: continue
                        if (c.getString(2) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR) { if (d < depth) dirs += id to under + name + "/"; continue }
                        val size = if (c.isNull(3)) 0L else c.getLong(3)
                        val time = if (c.isNull(4)) 0L else c.getLong(4)
                        val uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id)
                        out += DoorFile(name, size, time, "$uri|$size|$time", under + name) { cr.openInputStream(uri) ?: error("The file couldn't be read.") }
                    }
                }
            }
            for ((sub, path) in dirs) if (out.size < limit) walk(sub, d + 1, path)
        }
        walk(android.provider.DocumentsContract.getTreeDocumentId(tree), 0, "")
        return out
    }
}

private const val DEFINE = "android.intent.action.DEFINE"

/** What only the phone does: the system's file chooser, the clipboard, Back. */
class PhoneHost(private val activity: MainActivity) : BooksHost {
    override val device = "phone"
    override val pointer = false
    override val hasVolumeKeys = true
    @Volatile override var volumeKeys: ((Boolean) -> Unit)? = null
    /** In eubooks' own storage; shown to eufiles through a documents provider in a later stage (docs/EUBOOKS.md §5½). */
    override val libraryDir = File(activity.filesDir, "books")
    override val dataDir: File = activity.filesDir

    /** The three every device has, and two more of Android's own. */
    override fun typefaces() = com.eumeter.eubooks.FACES + listOf("sans-serif-condensed" to "Condensed", "casual" to "Casual").map { (name, label) ->
        com.eumeter.eubooks.Face(name, label, androidx.compose.ui.text.font.FontFamily(android.graphics.Typeface.create(name, android.graphics.Typeface.NORMAL))) }
    override val hyphenates = true
    /** Read from the system's own figure: no permission. */
    override fun battery(): Int? = runCatching {
        (activity.getSystemService(android.content.Context.BATTERY_SERVICE) as android.os.BatteryManager).getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
    }.getOrNull()
    override val ownsBrightness = true
    /** Only eubooks' own window, while it shows: the phone's setting is not touched, and no permission is asked. */
    override fun brightness(level: Float) = activity.runOnUiThread {
        val a = activity.window.attributes
        a.screenBrightness = if (level < 0f) android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else level.coerceIn(0.01f, 1f)
        activity.window.attributes = a
    }
    override val keepsAwake = true
    override fun keepAwake(on: Boolean) = activity.runOnUiThread {
        if (on) activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else activity.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun decodeImage(bytes: ByteArray): ImageBitmap? = runCatching {
        // a picture is decoded no larger than the screen needs (a 6000 px scan would be 140 MB as pixels)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / sample > 2400) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }.getOrNull()

    override fun decodeSmall(bytes: ByteArray, most: Int): ImageBitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / (sample * 2) >= most) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }.getOrNull()

    override val handOver = HandOver { dataDir }

    /**
     * THE APPS ON THIS PHONE THAT TAKE A WORD TO LOOK UP: those that answer Android's own "define", then those that take
     * chosen words. Only listed here (the manifest's `queries` lets them be seen; that is no permission): none is
     * started. On a stock phone the first is Google's app, which goes on the internet; so the person is told its name
     * and asked before the first time, and picks where there are several ([HandOver]).
     */
    private fun lookUpApps(): List<OutsideApp> {
        val pm = activity.packageManager
        val out = ArrayList<OutsideApp>()
        fun add(action: String, i: Intent) {
            for (r in runCatching { pm.queryIntentActivities(i, 0) }.getOrDefault(emptyList())) {
                val a = r.activityInfo ?: continue
                if (a.packageName == activity.packageName || !a.exported) continue
                val id = action + "|" + a.packageName + "/" + a.name
                if (out.any { it.id.substringAfter('|') == id.substringAfter('|') }) continue
                val app = runCatching { a.applicationInfo.loadLabel(pm).toString() }.getOrNull()?.ifBlank { null } ?: a.packageName
                val what = runCatching { r.loadLabel(pm).toString() }.getOrNull()?.ifBlank { null }
                out += OutsideApp(id, if (what != null && what != app) "$app ($what)" else app)
            }
        }
        add(DEFINE, Intent(DEFINE))
        add(Intent.ACTION_PROCESS_TEXT, Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain"))
        return out
    }

    /**
     * A WORD'S MEANING: eubooks holds no dictionary and has no internet, so the word can only be shown by another app
     * on the phone. It never goes there unsaid: the first time, the person is told which app opens and that it may use
     * the internet, and says go on or not now; with several, they pick. Then only that one app is started, by its own
     * name (never whichever answers).
     */
    override fun lookUp(word: String): String? {
        val w = word.trim().take(80)
        if (w.isEmpty()) return "There is no word to look up."
        val apps = lookUpApps()
        if (apps.isEmpty()) return "No app on this phone takes a word to look up. With a dictionary app installed, Look up can open it, after asking you. eubooks itself never goes on the internet."
        handOver.through("Look up", w, apps) { app ->
            val action = app.id.substringBefore('|'); val (pkg, cls) = app.id.substringAfter('|').let { it.substringBefore('/') to it.substringAfter('/') }
            val i = if (action == DEFINE) Intent(DEFINE).putExtra(Intent.EXTRA_TEXT, w)
                else Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").putExtra(Intent.EXTRA_PROCESS_TEXT, w).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
            runCatching { activity.startActivity(i.setClassName(pkg, cls)) }
        }
        return null
    }

    override fun chooseBooks(onChosen: (List<Pair<String, () -> java.io.InputStream>>) -> Unit) = activity.choose(onChosen)

    override val pdf get() = PdfPhone(activity)

    override val carryDir: File get() = com.eumeter.seam.EuCarry.root(activity)
    override fun eusyncHere() = com.eumeter.seam.EuSeam.installed(activity, com.eumeter.common.EuApps.EUSYNC)
    override var carrying: Boolean
        get() = com.eumeter.seam.EuCarry.enabled(activity)
        set(on) { com.eumeter.seam.EuCarry.setEnabled(activity, on) }

    override fun copy(text: String) {
        val cm = activity.getSystemService(ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(ClipData.newPlainText("eubooks", text))
    }

    override fun paste(): String? = runCatching {
        val cm = activity.getSystemService(ClipboardManager::class.java)
        cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(activity)?.toString()
    }.getOrNull()

    override fun chooseFiles(what: String, onChosen: (List<Pair<String, () -> java.io.InputStream>>) -> Unit) = activity.chooseAny(what, onChosen)

    override fun chooseFolder(what: String, onChosen: (DoorFolder?) -> Unit) = activity.chooseFolder(what, onChosen)
    override fun saveText(name: String, text: String, onDone: (String?, String?) -> Unit) = activity.saveText(name, text, onDone)

    /** The phone's door is the share list (ReceiveActivity), not a folder. */
    override val doorDir: File? = null

    override fun showFolder(dir: File) {}

    /** Android lets an app claim 200 dp of each edge: the lowest 200, where a page's corner is taken. Back works from everywhere above. */
    override fun pageEdges(m: Modifier): Modifier = m.systemGestureExclusion { c ->
        val h = 200f * activity.resources.displayMetrics.density
        androidx.compose.ui.geometry.Rect(0f, (c.size.height - h).coerceAtLeast(0f), c.size.width.toFloat(), c.size.height.toFloat())
    }

    /**
     * A PDF as it was printed is shown by the person's own PDF reader. The file lies in eubooks' own storage, so it is
     * lent for reading through eubooks' file provider, to the one app that opens it. eubooks itself takes PDFs too (to
     * make books of them): where it is the phone's choice for them, the others are offered instead.
     */
    override fun openFile(file: File): Boolean = runCatching {
        val uri = androidx.core.content.FileProvider.getUriForFile(activity, "com.eumeter.eubooks.files", file)
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val ours = activity.packageManager.resolveActivity(view, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == activity.packageName
        activity.startActivity(if (!ours) view else Intent.createChooser(view, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(activity, ReceiveActivity::class.java))))
    }.isSuccess

    override fun openOutside(url: String) {
        // the person's own browser, whichever they chose; never a family app forced
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    @Composable override fun Back(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)
}

class MainActivity : ComponentActivity() {
    // THE SYSTEM'S OWN WINDOWS for choosing and saving stand over eubooks, and Android may end eubooks behind them to
    // make room: what comes back then finds none of what asked for it. So WHAT each was opened for is kept with the
    // window's saved state ([ASKED], [FOLDER]) and, for a file being saved, its words in eubooks' own storage; and what
    // comes back is done by that ([late]) and said on the shelf.
    private var asked = "books"
    private var folderFor = "copies"
    private fun openers(uris: List<Uri>): List<Pair<String, () -> java.io.InputStream>> = uris.map { u -> nameOf(u) to { contentResolver.openInputStream(u) ?: error("The file couldn't be read.") } }
    private fun late(work: suspend (Store, KindleIn) -> String?) = lifecycleScopeLaunch {
        val s = store ?: return@lifecycleScopeLaunch; val k = kindle ?: return@lifecycleScopeLaunch
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { work(s, k) }.getOrElse { "It couldn't be taken in: ${it.message}" } }?.let { s.board.word = it }
    }

    private var chosen: ((List<Pair<String, () -> java.io.InputStream>>) -> Unit)? = null

    // the system's own chooser: no storage permission; each chosen file is read once, then copied into the library
    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val cb = chosen; chosen = null
        if (uris.isEmpty()) return@registerForActivityResult
        if (cb != null) cb(openers(uris)) else late { _, k -> k.receive(openers(uris), forKindle = false); null }
    }

    private var chosenAny: ((List<Pair<String, () -> java.io.InputStream>>) -> Unit)? = null
    private val anyPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val cb = chosenAny; chosenAny = null
        if (uris.isEmpty()) return@registerForActivityResult
        val what = asked
        if (cb != null) cb(openers(uris)) else if (what.startsWith("cover:")) late { s, _ ->
            val ok = s.shelf().firstOrNull { it.id == what.removePrefix("cover:") }?.let { b -> openers(uris).first().second().use { s.chooseOwnCover(b, it.readBytes()) } }
            if (ok == true) null else "That file is not a picture eubooks can show (JPEG, PNG, GIF, WebP)."
        } else late { _, k -> k.receive(openers(uris), forKindle = true); null }
    }

    /** Any file: Kindle's exports come as HTML, CSV or text, and My Clippings.txt straight from a connected Kindle. */
    fun chooseAny(what: String, onChosen: (List<Pair<String, () -> java.io.InputStream>>) -> Unit) {
        chosenAny = onChosen; asked = what
        anyPicker.launch(arrayOf("*/*"))
    }

    // a file of the person's own making (their highlights as Markdown): the system's "save" window, no storage permission
    private var saving: ((String?, String?) -> Unit)? = null
    private val savingFile get() = File(cacheDir, "being-saved.md")
    private val saver = registerForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        val done = saving ?: { where, why -> store?.board?.word = if (where != null) "Saved as $where" else if (why != null) "It couldn't be saved there: $why." else null }
        saving = null
        if (uri == null) { savingFile.delete(); done(null, null); return@registerForActivityResult }
        Thread {
            val r = runCatching { val words = savingFile.readBytes(); contentResolver.openOutputStream(uri, "wt")!!.use { it.write(words) } }
            // the system made the file empty before a word was written: an empty one is not left as if it were saved
            if (r.isFailure) runCatching { android.provider.DocumentsContract.deleteDocument(contentResolver, uri) }
            savingFile.delete()
            runOnUiThread { r.fold({ done(nameOf(uri), null) }, { done(null, com.eumeter.eubooks.core.Keeper.why(it)) }) }
        }.start()
    }
    fun saveText(name: String, text: String, onDone: (String?, String?) -> Unit) {
        runCatching { savingFile.writeText(text) }.onFailure { savingFile.delete(); onDone(null, com.eumeter.eubooks.core.Keeper.why(it)); return }
        saving = onDone; saver.launch(name)
    }

    private var chosenFolder: ((DoorFolder?) -> Unit)? = null
    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val cb = chosenFolder; chosenFolder = null
        val folder = uri?.let { TreeFolder(contentResolver, it) }
        if (cb != null) { cb(folder); return@registerForActivityResult }
        if (folder != null) if (folderFor == "books") late { s, _ -> gathered(s.addFolder(folder)).joinToString("\n") } else late { _, k -> k.refresh(); k.findCopies(folder).joinToString("\n") }
    }

    /** A folder, read through the system's chooser (no storage permission): only while eubooks looks through it once. */
    fun chooseFolder(what: String, onChosen: (DoorFolder?) -> Unit) {
        chosenFolder = onChosen; folderFor = what
        folderPicker.launch(null)
    }

    fun choose(onChosen: (List<Pair<String, () -> java.io.InputStream>>) -> Unit) {
        chosen = onChosen
        // every file: each provider names the same book its own way, and a Kindle file has no name of its own at most of
        // them. What is no book is said to be none (Store.add)
        picker.launch(arrayOf("*/*"))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(ASKED, asked); outState.putString(FOLDER, folderFor)
    }

    /** "Open eubooks" on a share's card while this window is open already: the Kindle page is shown, as it is when it opens anew. */
    private var kindleAsked by androidx.compose.runtime.mutableStateOf(0)
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_KINDLE, false)) kindleAsked++
    }

    private fun nameOf(u: Uri): String = runCatching {
        contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: u.lastPathSegment?.substringAfterLast('/') ?: "book.epub"

    private var shelves: Shelves? = null
    private val kindle: KindleIn? get() = shelves?.kindle
    private val store: Store? get() = shelves?.store
    private var host: PhoneHost? = null

    /** The volume keys turn pages while a book is open and the person left that on (View): only then are they taken. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val lower = event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN
        if ((lower || event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP) && host?.volumeKey(lower, event.action == android.view.KeyEvent.ACTION_DOWN, event.repeatCount) == true) return true
        return super.dispatchKeyEvent(event)
    }

    /** What was read or marked just now is ready for eusync before this window is put away. */
    override fun onStop() {
        super.onStop()
        // (from here on Android may end eubooks at any moment: what is being typed and what waits is written now)
        store?.let { runCatching { it.keepAll() } }
        store?.takeIf { it.carrying }?.let { s -> Thread { runCatching { s.settle() } }.start() }
    }

    override fun onResume() {
        super.onResume()
        // a share may have brought something while this window was behind
        kindle?.let { k -> if (k.transfer.dir.isDirectory) lifecycleScopeLaunch { k.refresh() } }
    }

    private fun lifecycleScopeLaunch(block: suspend () -> Unit) {
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch { runCatching { block() } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.let { asked = it.getString(ASKED, asked); folderFor = it.getString(FOLDER, folderFor) }
        // edge to edge with the family's bars before anything is drawn (eu-look EuBars)
        com.eumeter.look.euBarsAtStart(this)
        val prefs = getSharedPreferences("eubooks", MODE_PRIVATE)
        EuTheme.keptIn(prefs.getString("theme", null)) { v -> prefs.edit().putString("theme", v).apply() }
        // this app's own "Tones follow the day and seasons" (eu-seam TonesPref; eumeter may set it for all)
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        val host = PhoneHost(this).also { this.host = it }
        val name = (if (Build.VERSION.SDK_INT >= 25) android.provider.Settings.Global.getString(contentResolver, android.provider.Settings.Global.DEVICE_NAME) else null)
            ?.ifBlank { null } ?: Build.MODEL ?: "Phone"
        val shelves = Shelves(host, name).also { this.shelves = it }
        // (not again when Android brings the window back later: it opens where it was left)
        val startOnKindle = savedInstanceState == null && intent?.getBooleanExtra(EXTRA_KINDLE, false) == true
        setContent {
            val dark = euDark()
            // the bars' icons follow the app's own dark or light from the first frame (eu-look EuBars)
            com.eumeter.look.EuBars(this@MainActivity, dark)
            CompositionLocalProvider(LocalHost provides host) {
                EuFamily(dark) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().safeDrawingPadding()) { androidx.compose.runtime.key(shelves.store) { BooksApp(shelves.store, shelves.kindle, startOnKindle, kindleAsked, shelves::again) } }
                    }
                }
            }
        }
    }
}

package com.eumeter.eureferences

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.eumeter.eureferences.shared.Backs
import com.eumeter.eureferences.shared.ReferencesApp
import com.eumeter.eureferences.shared.Side
import com.eumeter.eureferences.shared.Store
import com.eumeter.look.EuFamily
import com.eumeter.look.EuTheme
import com.eumeter.look.euDark
import java.io.File
import java.util.concurrent.Executors

/**
 * eureferences' one activity: the window's own screens (shared/) on the phone. A file chosen or shared is copied in
 * before it is read, and one written is made here first ([out]), then put where the person says in Android's own chooser.
 */
class MainActivity : ComponentActivity(), Side {
    private val opened = androidx.compose.runtime.mutableStateOf<Store?>(null)
    private var store: Store get() = opened.value!!; set(v) { opened.value = v }
    override val phone = true
    /** As the other devices name this one where the library is carried: its model, which says nothing of its person. */
    override val deviceName: String get() = android.os.Build.MODEL?.trim().orEmpty().let { if (it.isEmpty()) "Phone" else "Phone ($it)" }

    // ── Android's choosers (registered before the activity starts, as Android requires) ──

    private var picked: ((List<File>) -> Unit)? = null
    private val one = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> took(listOfNotNull(u)) }
    private val some = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { l -> took(l) }
    private fun took(l: List<Uri>) { val then = picked; picked = null; if (then != null && l.isNotEmpty()) copyIn(l, then) }

    override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) {
        picked = done
        runCatching { if (several) some.launch(arrayOf("*/*")) else one.launch(arrayOf(DOCX, "application/octet-stream")) }
            .onFailure { picked = null; store.chips.say("This phone has no file chooser to pick with.") }
    }

    // a file named on a work's page stays where it is: Android lets this app read that one again, also after a restart
    private var linking: ((String, String) -> Unit)? = null
    private val link = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        val then = linking; linking = null
        if (u != null && then != null) { runCatching { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }; then(u.toString(), nameOf(u) ?: "file") }
    }
    override fun linkFile(title: String, done: (path: String, name: String) -> Unit) { linking = done; runCatching { link.launch(arrayOf("*/*")) }.onFailure { linking = null; store.chips.say("This phone has no file chooser to pick with.") } }
    override fun openFile(path: String): Boolean {
        if (!path.startsWith("content:")) { store.chips.say("That file is on the computer it was linked on: $path"); return true }
        val u = Uri.parse(path)
        if (runCatching { contentResolver.openFileDescriptor(u, "r")!!.close() }.isFailure) return false
        runCatching { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, contentResolver.getType(u) ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }.onFailure { store.chips.say("No app on this phone opens it.") }
        return true
    }
    // ── reading a PDF here: the family's own reading (eubooks' PdfPhone.kt, compiled here too) ──
    override val pdf: com.eumeter.eubooks.core.PdfOpener by lazy { com.eumeter.eubooks.PdfPhone(this) }
    /**
     * A PDF comes to this phone only when it is asked for, and eusync brings it (docs/EUREFERENCES.md "A PDF on the phone,
     * when asked for"): this app has no internet. eusync is let into the carry folder only once the person said so.
     */
    override val pdfs = object : com.eumeter.eureferences.shared.PdfDoor {
        override val carry: File get() = com.eumeter.seam.EuCarry.root(this@MainActivity)
        override val keep: File get() = PdfHome.keep(this@MainActivity)
        override fun ready(): String? {
            val eusync = com.eumeter.common.EuApps.EUSYNC
            if (!com.eumeter.seam.EuSeam.installed(this@MainActivity, eusync)) return "eusync is not on this phone. It is what brings a PDF from your computer; eureferences has no internet of its own."
            val offers = com.eumeter.seam.EuSeam.hello(this@MainActivity, eusync, timeoutMs = 5_000)?.offers ?: return "eusync did not answer. Open it once, then ask again."
            if ("carrier" !in offers) return "eusync is not carrying your record on this phone yet. Set that up in eusync, then ask again."
            // an eusync that does not know single files would bring every PDF at once: it is not let in
            if (PdfHome.WANT_OFFER !in offers) return "This eusync cannot bring a single PDF yet. Update eusync, then ask again."
            return null
        }
        override fun libraryReady(): String? {
            ready()?.let { return it.replace("It is what brings a PDF from your computer", "It is what carries the library between your devices").replace("cannot bring a single PDF yet", "cannot carry the library yet").replace("then ask again", "then turn this on again") }
            val offers = com.eumeter.seam.EuSeam.hello(this@MainActivity, com.eumeter.common.EuApps.EUSYNC, timeoutMs = 5_000)?.offers ?: return "eusync did not answer. Open it once, then turn this on again."
            return if (PdfHome.LIBRARY_OFFER in offers) null else "This eusync cannot carry the library yet. Update eusync, then turn this on again."
        }
        override var allowed: Boolean
            get() = com.eumeter.seam.EuCarry.enabled(this@MainActivity)
            set(on) { com.eumeter.seam.EuCarry.setEnabled(this@MainActivity, on) }
        override fun poke() { com.eumeter.seam.EuSeam.call(this@MainActivity, com.eumeter.common.EuApps.EUSYNC, PdfHome.NOW, com.eumeter.common.EuApps.EUREFERENCES.name, timeoutMs = 5_000) }
    }
    /** The file Android lets this app read, copied to where the reader can open it; it goes when the app is next started. */
    override fun fileOf(path: String): File? {
        if (!path.startsWith("content:")) return null
        val f = File(File(cacheDir, "read").apply { mkdirs() }, Integer.toHexString(path.hashCode()) + ".pdf")
        return runCatching { contentResolver.openInputStream(Uri.parse(path))!!.use { s -> f.outputStream().use { s.copyTo(it) } }; f }.getOrNull()
    }
    override fun picture(bytes: ByteArray) = runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()

    /** What is picked is copied in, so nothing stands beside it. */
    override fun beside(file: File) = ""

    /** What was chosen, as files of our own under their own names (the rules read the ending). Off the main thread. */
    private fun copyIn(l: List<Uri>, done: (List<File>) -> Unit) {
        Thread({
            val dir = File(cacheDir, "in").apply { deleteRecursively(); mkdirs() }
            // Its size is asked BEFORE anything is copied, and counted while it is: a file too large for this phone is said at once
            // with both sizes, and never fills the cache first (the fourth walk: any size was copied, and the limit came after).
            var large: String? = null
            val got = l.mapIndexedNotNull { i, u -> runCatching {
                val name = (nameOf(u) ?: "file").replace('/', '_').take(120)
                // (a document or a PDF is not read as a library is: its own, wider limit)
                val most = if (name.endsWith(".docx", true) || name.endsWith(".pdf", true)) 200L * 1024 * 1024 else 1024L * 1024 * 1024   // (what a library file is, and whether it is too large, is seen once it is here: most are read entry by entry, of any size)
                val size = sizeOf(u)
                if (size > most) { large = store.tooLarge(name, size, most); return@runCatching null }
                val f = File(File(dir, "$i").apply { mkdirs() }, name)
                val whole = contentResolver.openInputStream(u)!!.use { s -> f.outputStream().use { o -> val b = ByteArray(1 shl 16); var n = 0L
                    while (true) { val k = s.read(b); if (k < 0) break; n += k; if (n > most) break; o.write(b, 0, k) }; n <= most } }
                if (!whole) { f.delete(); large = store.tooLarge(name, most + 1, most).replace(store.megabytes(most + 1) + ",", "more than ${store.megabytes(most)},"); null } else f
            }.getOrElse { File("") } }
            val failed = got.count { it.path.isEmpty() }; val ok = got.filter { it.path.isNotEmpty() }
            runOnUiThread { large?.let { store.problem = it; store.toBringIn() }
                if (failed > 0) store.chips.say(if (l.size == 1) "That file could not be read." else "$failed files could not be read."); if (ok.isNotEmpty()) done(ok) }
        }, "eureferences-in").start()
    }
    private fun sizeOf(u: Uri): Long = runCatching { contentResolver.query(u, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L } }.getOrNull() ?: -1L
    private fun nameOf(u: Uri): String? = runCatching { contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } }.getOrNull() ?: u.lastPathSegment

    /** Written here first: the person says where it goes once it is whole ([written]). */
    override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) {
        val dir = File(cacheDir, "out").apply { deleteRecursively(); mkdirs() }
        done(File(dir, suggested.name))
    }

    private var placing: Pair<File, (String) -> Unit>? = null
    private val place = registerForActivityResult(object : ActivityResultContracts.CreateDocument("*/*") {
        override fun createIntent(context: android.content.Context, input: String) = super.createIntent(context, input).setType(typeOf(input))
    }) { u ->
        val (file, said) = placing ?: return@registerForActivityResult; placing = null
        if (u == null) { said("Not saved"); return@registerForActivityResult }
        Thread({
            val ok = runCatching { contentResolver.openOutputStream(u, "wt")!!.use { o -> file.inputStream().use { it.copyTo(o) } } }.isSuccess
            val name = nameOf(u) ?: file.name
            runOnUiThread { said(if (ok) "Saved as $name" else "It could not be written there. Try another place.") }
        }, "eureferences-out").start()
    }
    override fun written(file: File, said: (String) -> Unit) {
        placing = file to said
        runCatching { place.launch(file.name) }.onFailure { placing = null; said("This phone has no file chooser to save with.") }
    }

    override fun copy(plain: String, html: String?) {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(if (html == null) ClipData.newPlainText("eureferences", plain) else ClipData.newHtmlText("eureferences", plain, html))
    }

    /** A web address in the person's browser; a document written here in the app they choose. */
    override fun open(address: String) {
        val u = Uri.parse(address)
        val go = if (u.scheme == "file") {
            val f = File(u.path ?: return)
            Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(this, "com.eumeter.eureferences.out", f), typeOf(f.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else Intent(Intent.ACTION_VIEW, u)
        runCatching { startActivity(go) }.onFailure { store.chips.say("No app on this phone opens it.") }
    }

    // ── what another app handed over ──

    private fun take(i: Intent?) {
        @Suppress("DEPRECATION")
        val l: List<Uri> = when (i?.action) {
            Intent.ACTION_VIEW -> listOfNotNull(i.data)
            Intent.ACTION_SEND -> listOfNotNull(i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            // several files picked in a file manager and shared at once
            Intent.ACTION_SEND_MULTIPLE -> i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty().take(50)
            else -> return
        }
        if (l.isNotEmpty()) copyIn(l) { store.handed(it) }
        else i.getStringExtra(Intent.EXTRA_TEXT)?.take(2_000_000)?.let { store.sharedText(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        com.eumeter.look.euBarsAtStart(this)
        super.onCreate(savedInstanceState)
        EuTheme.keptIn(com.eumeter.seam.ThemePref.get(this)) { com.eumeter.seam.ThemePref.set(this, it) }
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        // no Zotero beside a phone: its way in is not shown, and nothing is ever asked
        fun open(): Store = Store(File(filesDir, "library"), this, work, ContextCompat.getMainExecutor(this), zotero = { throw ZoteroUnavailable(ZoteroUnavailable.Why.NOT_RUNNING, "Zotero is on your computer. Export your library there and open the file here.") }).also { it.next = { said -> store = open().also { n -> n.chips.say(said) } } }
        store = open()
        if (savedInstanceState == null) { Thread({ File(cacheDir, "read").deleteRecursively() }, "eureferences-tidy").start(); take(intent) }
        val backs = object : Backs { @Composable override fun Register(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack) }
        setContent {
            val dark = euDark()
            com.eumeter.look.EuBars(this, dark)
            EuFamily(dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    com.eumeter.look.EuClockBar(window) { androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().safeDrawingPadding()) { androidx.compose.runtime.key(store) { ReferencesApp(store, backs) } } }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }

    /** One Back = one step (the family's fix, found in eufiles 2026-11-18). */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        /** The library's file is touched on one thread, whichever window is up. */
        private val work = Executors.newSingleThreadExecutor { Thread(it, "library") }
        private const val DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        private fun typeOf(name: String) = when (name.substringAfterLast('.').lowercase()) { "docx" -> DOCX; "json" -> "application/json"; "bib" -> "application/x-bibtex"; "ris" -> "application/x-research-info-systems"; "rdf" -> "application/rdf+xml"; "csl" -> "application/vnd.citationstyles.style+xml"; else -> "application/octet-stream" }
    }
}

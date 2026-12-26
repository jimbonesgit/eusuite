package com.eumeter.eubooks

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.look.EuFamily
import com.eumeter.look.euDark
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * THE PHONE'S DOOR (docs/EUBOOKS.md, "Bring your Kindle"): what the Kindle app's
 * Export notebook (or a mail's attachment, or a file manager) shares or opens with
 * eubooks lands here. It is taken in, kept, matched to the person's own copy and
 * placed — then one sentence says what happened, and "Next book" goes straight back
 * to the Kindle app (this window opens in the sharing app's task) for the next
 * export. Nothing else is asked unless a copy is unsure.
 */
class ReceiveActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var lines by mutableStateOf<List<String>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // edge to edge with the family's bars before anything is drawn (eu-look EuBars)
        com.eumeter.look.euBarsAtStart(this)
        super.onCreate(savedInstanceState)
        // eubooks' own look, as MainActivity reads it: a share arriving in a fresh process is not drawn in the default
        val prefs = getSharedPreferences("eubooks", MODE_PRIVATE)
        com.eumeter.look.EuTheme.keptIn(prefs.getString("theme", null)) { v -> prefs.edit().putString("theme", v).apply() }
        val host = PhoneHostLite(this)
        val name = (if (Build.VERSION.SDK_INT >= 25) android.provider.Settings.Global.getString(contentResolver, android.provider.Settings.Global.DEVICE_NAME) else null)
            ?.ifBlank { null } ?: Build.MODEL ?: "Phone"
        val store = Store(host, name)
        val kindle = KindleIn(store, host)
        val files = filesOf(intent)
        val text = if (files.isEmpty()) textOf(intent) else null
        scope.launch {
            lines = runCatching {
                when {
                    files.isNotEmpty() -> kindle.receive(files)
                    !text.isNullOrBlank() -> kindle.receivePasted(text)
                    else -> listOf("Nothing came with that.")
                }
            }.getOrElse { listOf("It couldn't be taken in: ${it.message}") } +
                // (this card is all there is on the screen: what could not be written is said here)
                (store.board.trouble?.let { listOf(troubleWords("phone", it)) } ?: emptyList())
        }
        setContent {
            CompositionLocalProvider(LocalHost provides host) {
                val dark = euDark()
                // the bars' icons follow eubooks' own dark or light, as MainActivity's do (eu-look EuBars)
                com.eumeter.look.EuBars(this@ReceiveActivity, dark)
                EuFamily(dark) {
                    ArrivedCard(lines, onNext = { finish() }, onOpen = {
                        startActivity(Intent(this, MainActivity::class.java).putExtra(EXTRA_KINDLE, true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                        finish()
                    })
                }
            }
        }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    /** Every file the intent hands over: a share's stream(s), its clip, or the file opened. */
    private fun filesOf(i: Intent?): List<Pair<String, () -> java.io.InputStream>> {
        if (i == null) return emptyList()
        val uris = LinkedHashSet<Uri>()
        when (i.action) {
            Intent.ACTION_SEND -> streamExtra(i)?.let { uris += it }
            Intent.ACTION_SEND_MULTIPLE -> uris += streamsExtra(i)
            Intent.ACTION_VIEW -> i.data?.let { uris += it }
        }
        i.clipData?.let { c -> for (k in 0 until c.itemCount) c.getItemAt(k).uri?.let { uris += it } }
        return uris.map { u -> nameOf(u) to { contentResolver.openInputStream(u) ?: error("The file couldn't be read.") } }
    }

    @Suppress("DEPRECATION")
    private fun streamExtra(i: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun streamsExtra(i: Intent): List<Uri> =
        (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)).orEmpty()

    /** Shared words: the notebook as HTML text, or a passage shared from Kindle's selection. */
    private fun textOf(i: Intent?): String? =
        i?.getStringExtra(Intent.EXTRA_HTML_TEXT)?.takeIf { it.contains("noteHeading", true) || it.contains("kp-notebook", true) }
            ?: i?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()

    private fun nameOf(u: Uri): String = runCatching {
        contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: u.lastPathSegment?.substringAfterLast('/') ?: "shared"
}

/** The host for the door's one card: only what it needs (it chooses nothing, opens nothing). */
private class PhoneHostLite(private val activity: ComponentActivity) : BooksHost {
    override val device = "phone"
    override val pointer = false
    override val libraryDir = java.io.File(activity.filesDir, "books")
    override val dataDir: java.io.File = activity.filesDir
    override val handOver = HandOver { dataDir }
    override val doorDir: java.io.File? = null
    override val pdf get() = PdfPhone(activity)
    override val carryDir: java.io.File get() = com.eumeter.seam.EuCarry.root(activity)
    override fun eusyncHere() = false
    override var carrying: Boolean
        get() = com.eumeter.seam.EuCarry.enabled(activity)
        set(_) {}
    override fun decodeImage(bytes: ByteArray) = null
    override fun chooseBooks(onChosen: (List<Pair<String, () -> java.io.InputStream>>) -> Unit) {}
    override fun chooseFiles(what: String, onChosen: (List<Pair<String, () -> java.io.InputStream>>) -> Unit) {}
    override fun chooseFolder(what: String, onChosen: (DoorFolder?) -> Unit) {}
    override fun copy(text: String) {}
    override fun paste(): String? = null
    override fun openOutside(url: String) {}
    override fun showFolder(dir: java.io.File) {}
    @androidx.compose.runtime.Composable override fun Back(enabled: Boolean, onBack: () -> Unit) = androidx.activity.compose.BackHandler(enabled, onBack)
}

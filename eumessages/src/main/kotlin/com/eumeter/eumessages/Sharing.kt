package com.eumeter.eumessages

import com.eumeter.look.EuShapes
import com.eumeter.look.EuTopBar
import com.eumeter.look.EuLabel
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.Date
import java.util.zip.ZipInputStream

/** Something another app shared into eumessages. */
sealed interface Shared {
    /** Words to send: the person picks the conversation and they become its draft. */
    data class Text(val text: String) : Shared
    data object Reading : Shared
    /** A chat file an app's "Export chat" wrote. [pictures]: attached file name → the kept file's name. */
    data class Export(val export: ChatExport, val pictures: Map<String, String>) : Shared
    data object NotAnExport : Shared
    /**
     * Pictures or files to send: the person picks the conversation and they are handed to that conversation's own
     * app, attached (eumessages' own routes carry words only — Pictures.handOff). [text] = words shared with them.
     */
    data class Files(val files: List<Pictures.Held>, val text: String?) : Shared
}

private const val MAX_PICTURE = 12L * 1024 * 1024
private const val MAX_PICTURES = 3000

/**
 * Reads what was shared as a chat export: the chat's text file on its own,
 * the text file with its pictures beside it, or a zip holding both. Pictures
 * are copied in as they are met (the share's access ends with it). Null =
 * no chat file among them.
 */
fun readExport(context: Context, store: Store, uris: List<Uri>): Shared.Export? {
    var lines: List<String>? = null
    var textName: String? = null
    var outerName: String? = null
    val pictures = HashMap<String, String>()
    fun keep(input: InputStream, name: String) {
        if (pictures.size >= MAX_PICTURES) return
        val kept = "imp_" + MessageDigest.getInstance("SHA-1").digest(name.toByteArray()).joinToString("") { "%02x".format(it) }
        val f = File(store.mediaDir, kept)
        if (!f.exists()) {
            val tmp = File(store.mediaDir, "$kept.tmp")
            var total = 0L; var ok = true
            tmp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) { val r = input.read(buf); if (r < 0) break; total += r; if (total > MAX_PICTURE) { ok = false; break }; out.write(buf, 0, r) }
            }
            if (!ok || !tmp.renameTo(f)) { tmp.delete(); return }
        }
        pictures[name] = kept
    }
    for (u in uris) runCatching {
        val name = displayName(context, u)
        val type = context.contentResolver.getType(u).orEmpty()
        context.contentResolver.openInputStream(u)?.use { input ->
            when {
                name.endsWith(".zip", true) || "zip" in type -> {
                    outerName = name
                    val zip = ZipInputStream(input)
                    while (true) {
                        val e = zip.nextEntry ?: break
                        val base = e.name.substringAfterLast('/')
                        when {
                            e.isDirectory -> {}
                            // the entry's bytes, read without closing the zip (a reader's readLines closed it, and the pictures after the text were lost)
                            base.endsWith(".txt", true) && lines == null -> { lines = String(zip.readBytes(), Charsets.UTF_8).lines(); textName = base }
                            ChatExportParser.isPicture(base) -> keep(zip, base)
                        }
                    }
                }
                name.endsWith(".txt", true) || (type.startsWith("text/") && lines == null) -> { lines = input.bufferedReader(Charsets.UTF_8).readLines(); textName = name }
                ChatExportParser.isPicture(name) -> keep(input, name)
                else -> {}
            }
        }
    }
    val order = runCatching { DateFormat.getDateFormatOrder(context) }.getOrNull()
    val dayFirst = order == null || order.indexOf('d') < order.indexOf('M')
    val export = lines?.let { ChatExportParser.parse(it.asSequence(), textName, dayFirst) }
    if (export == null) { pictures.values.forEach { File(store.mediaDir, it).delete() }; return null }
    val titled = if (export.title == null) export.copy(title = outerName?.let { ChatExportParser.titleOf(it) }) else export
    return Shared.Export(titled, pictures)
}

private fun displayName(context: Context, uri: Uri): String = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull() ?: uri.lastPathSegment.orEmpty()

const val SIGNAL = "org.thoughtcrime.securesms"

/**
 * The one question an export cannot answer itself: which of the names in
 * it is the person's own (the file calls everyone by name, them included).
 */
@Composable
fun ImportScreen(store: Store, shared: Shared.Export, done: (Long?) -> Unit) {
    val scope = rememberCoroutineScope()
    val export = shared.export
    var working by remember { mutableStateOf(false) }
    fun cancel() { shared.pictures.values.forEach { File(store.mediaDir, it).delete() }; done(null) }
    BackHandler(enabled = !working) { cancel() }
    // the screen itself is the computer's too (shared/ImportView.kt); what lands where is the phone's
    ImportView(export, shared.pictures.size, working, ::cancel) { me, title ->
        working = true
        scope.launch {
            val id = withContext(Dispatchers.IO) {
                val pkg = if (export.signal) SIGNAL else store.sources().firstOrNull { "whatsapp" in it.pkg }?.pkg ?: "com.whatsapp"
                val conv = store.convForImport(pkg, title, group = export.participants.size > 2)
                val used = HashSet<String>()
                store.importMessages(conv, ImportWords.messages(export, me, shared.pictures, used) { sender, text, time, out, media -> Incoming(sender, text, time, out, media) })
                shared.pictures.values.filter { it !in used }.forEach { File(store.mediaDir, it).delete() }
                conv
            }
            done(id)
        }
    }
}

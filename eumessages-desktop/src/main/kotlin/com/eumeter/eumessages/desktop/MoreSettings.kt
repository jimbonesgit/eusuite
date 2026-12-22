package com.eumeter.eumessages.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.eumeter.eumessages.ImportWords
import com.eumeter.eumessages.KindSwitch
import com.eumeter.look.EuLabel
import com.eumeter.look.EuNavRow
import com.eumeter.look.EuSection
import com.eumeter.look.EuSwitch
import com.eumeter.look.EuSwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/*
 * THE REST OF THE PHONE'S SETTINGS, ON THE COMPUTER (2026-12-22): the Messages switch, notifications passed over,
 * "Let eumeter record these", earlier messages from a file, the picture behind and classic motion. The words are
 * the phone's (shared KindSwitch, ImportWords, LaterWords) wherever the act is the same.
 */

/** MESSAGES: one that is off is not recorded at all (Store.showMessages; the Bus and the phone link ask it). */
@Composable
internal fun MessagesSwitch(store: Store) {
    val v by store.version.collectAsState()
    val on = remember(v) { store.showMessages }
    EuSection(KindSwitch.TITLE, KindSwitch.ABOUT)
    EuSwitchRow(KindSwitch.TITLE, on, { store.showMessages = it }, about = KindSwitch.SWITCH_ABOUT)
}

/** What one passed-over notification says on the page: the program, when, why, and how it described itself (never its words). */
internal fun passedText(list: List<Store.Skipped>): String =
    if (list.isEmpty()) KindSwitch.passedNone("a program")
    else list.joinToString("\n\n") { k -> "${Sources.label(k.pkg)} · ${stamp(k.time)}\n${k.why}\n${k.what.trim()}" }

private fun stamp(t: Long): String =
    java.text.SimpleDateFormat(com.eumeter.look.EuClock.pattern("yyyy/MM/dd HH:mm", "yyyy/MM/dd")).format(java.util.Date(t))

/** NOTIFICATIONS PASSED OVER: ones from a program that carries messages which were not taken as one. */
@Composable
internal fun PassedOverRow(store: Store) {
    val scope = rememberCoroutineScope()
    var passedOver by remember { mutableStateOf<List<Store.Skipped>?>(null) }
    EuNavRow(KindSwitch.PASSED_TITLE, { scope.launch { passedOver = withContext(Dispatchers.IO) { store.skipped() } } }, about = KindSwitch.PASSED_ABOUT)
    passedOver?.let { list ->
        AlertDialog(
            onDismissRequest = { passedOver = null }, title = { Text(KindSwitch.PASSED_HEAD) },
            // newest first; field names and titles only, no message text; all of it can be selected and copied
            text = { SelectionContainer { Text(passedText(list), Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall) } },
            confirmButton = { TextButton({ passedOver = null }) { EuLabel("Close") } },
        )
    }
}

/**
 * LET EUMETER RECORD THESE (under the mirror, as on the phone): the mirror's rows to eumeter over the family socket
 * (DeskUse), only when asked and only what the mirror counts. Shown where eumeter is on this computer; without it
 * the mirror stands alone.
 */
@Composable
internal fun RecordSwitch(store: Store, eumeterHere: Boolean = remember { DeskEumeter.installed() }) {
    if (!eumeterHere) return
    val v by store.version.collectAsState()
    val on = remember(v) { store.shareWithEumeter }
    EuSwitchRow("Let eumeter record these", on, { store.shareWithEumeter = it },
        about = "When messages arrived and through which program, never who sent them, never what they said. eumeter keeps them as its own data. " +
            "A message that reaches both this computer and your phone is counted on each where both record.")
}

/** EARLIER MESSAGES: a chat export, or Signal's whole history, chosen as a file (ImportDesk). [open] shows the import screen for a chat read. */
@Composable
internal fun EarlierMessages(store: Store, open: (DeskImport.Read) -> Unit) {
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    EuSection(
        "Earlier messages",
        "Each program can hand over its own history, and eumessages reads the file it writes.\n" +
            "WhatsApp, one chat at a time: on the phone, in the chat, ⋮ › More › Export chat; bring the file to this computer and choose it here (the text file, or the zip with its pictures).\n" +
            "Signal, one chat: export the chat and choose its file the same way. " +
            "Signal, everything: on the phone, Settings › Chats › Export chat history, then choose the main.jsonl file it wrote.\n" +
            "A chat file can also be dropped on the window.",
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(enabled = !working, onClick = {
            scope.launch {
                said = null
                val read = withContext(Dispatchers.IO) { DeskImport.pick("Choose a chat export", several = true).takeIf { it.isNotEmpty() }?.let { files -> files to DeskImport.read(store, files) } }
                if (read != null) read.second?.let(open) ?: run { said = "No chat export was found in what you chose." }
            }
        }) { EuLabel("Choose a chat export…") }
        Spacer(Modifier.width(8.dp))
        FilledTonalButton(enabled = !working, onClick = {
            scope.launch {
                said = null
                val file = withContext(Dispatchers.IO) { DeskImport.pick("Choose Signal's main.jsonl").firstOrNull() } ?: return@launch
                working = true
                val r = withContext(Dispatchers.IO) { runCatching { DeskImport.signal(store, file) }.getOrNull() }
                working = false
                said = ImportWords.signalSaid(r)
            }
        }) { EuLabel(if (working) "Reading Signal's export…" else "Choose Signal's main.jsonl") }
    }
    said?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
}

/** THE PICTURE BEHIND and CLASSIC MOTION (Appearance; the phone's two, under the phone's words). */
@Composable
internal fun BehindAndMotion(store: Store, label: @Composable (String) -> Unit) {
    val look by Look.state.collectAsState()
    val scope = rememberCoroutineScope()
    val chips = LocalChips.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    label("Picture behind")
    Text(if (look.wallpaperAt == 0L) "None: the theme's plain background." else "A picture of yours, behind the inbox and every conversation.", style = MaterialTheme.typography.bodySmall, color = muted)
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = {
            scope.launch {
                val file = withContext(Dispatchers.IO) { DeskImport.pick("Choose a picture").firstOrNull() } ?: return@launch
                val ok = withContext(Dispatchers.IO) { Wallpaper.keep(store, file) }
                if (ok) Look.set(store) { it.copy(wallpaperAt = System.currentTimeMillis()) }
                // a file that is no picture, or could not be read: said, and the background stays as it was
                else chips.say("That picture couldn't be read, so the background is unchanged.")
            }
        }, contentPadding = PaddingValues(0.dp)) { EuLabel(if (look.wallpaperAt == 0L) "Choose…" else "Change…") }
        if (look.wallpaperAt != 0L) {
            Spacer(Modifier.width(16.dp))
            TextButton(onClick = { Wallpaper.file(store).delete(); Look.set(store) { it.copy(wallpaperAt = 0) } }) { EuLabel("Remove") }
        }
    }
    if (look.wallpaperAt != 0L) {
        Text("How far it is dimmed", style = MaterialTheme.typography.bodySmall, color = muted)
        Slider(value = look.wallpaperDim, onValueChange = { v -> Look.set(store) { it.copy(wallpaperDim = v) } }, valueRange = 0.3f..0.95f)
    }
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Classic motion", style = MaterialTheme.typography.bodyMedium)
            Text("Screens simply change, instead of sliding and fading into each other.", style = MaterialTheme.typography.bodySmall, color = muted)
        }
        EuSwitch(checked = !look.motion, onCheckedChange = { v -> Look.set(store) { it.copy(motion = !v) } })
    }
}

/** The person's picture behind the window: eumessages' own copy, read no larger than a screen needs. */
object Wallpaper {
    private const val LONGEST = 2600

    fun file(store: Store) = File(store.home, "wallpaper.jpg")

    /** Keeps a copy of [from] as the picture behind (scaled down where it is larger than a screen). False = it is no picture, or could not be read. */
    fun keep(store: Store, from: File): Boolean = runCatching {
        val img = javax.imageio.ImageIO.read(from) ?: return false
        val scale = (LONGEST.toDouble() / maxOf(img.width, img.height)).coerceAtMost(1.0)
        val w = (img.width * scale).toInt().coerceAtLeast(1); val h = (img.height * scale).toInt().coerceAtLeast(1)
        val out = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
        out.createGraphics().apply {
            setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            drawImage(img, 0, 0, w, h, null); dispose()
        }
        val tmp = File(store.home, "wallpaper.jpg.tmp")
        javax.imageio.ImageIO.write(out, "jpg", tmp) && tmp.renameTo(file(store))
    }.getOrDefault(false)

    fun read(store: Store): ImageBitmap? = runCatching { org.jetbrains.skia.Image.makeFromEncoded(file(store).readBytes()).toComposeImageBitmap() }.getOrNull()
}

/** The picture behind everything, dimmed towards the theme's background so text stays readable (the phone's). */
@Composable
internal fun Behind(store: Store) {
    val look by Look.state.collectAsState()
    if (look.wallpaperAt == 0L) return
    val wall by produceState<ImageBitmap?>(null, look.wallpaperAt) { value = withContext(Dispatchers.IO) { Wallpaper.read(store) } }
    wall?.let {
        Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = look.wallpaperDim)))
    }
}

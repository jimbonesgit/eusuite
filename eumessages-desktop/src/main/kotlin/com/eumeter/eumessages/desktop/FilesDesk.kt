package com.eumeter.eumessages.desktop

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragData
import androidx.compose.ui.draganddrop.dragData
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import com.eumeter.eumessages.Handing
import com.eumeter.eumessages.PictureActs
import com.eumeter.eumessages.PictureView
import com.eumeter.look.EuLabel
import java.io.File

/**
 * FILES ON THE COMPUTER: a picture looked at full size, a file attached, and files or words dropped or shared into
 * eumessages (the phone's Pictures and Sharing, as far as a computer has the same doors).
 *
 * eumessages sends words only, on the computer as on the phone. So a file is HANDED to the conversation's own
 * program: it is put on the clipboard as files (the form a file manager copies, which WhatsApp's page and Signal
 * take when pasted) and that program is brought forward; the person pastes and sends there. Nothing is typed or
 * pasted into another program by eumessages, and no program is chosen for the person: a picture opened outside
 * goes to whatever their computer opens pictures with.
 */
object DeskFiles {
    /** The family-socket word by which a second copy started with files hands them to the running one. */
    const val OP_SHARE = "share"

    /** What waits for its conversation: set by a drop, by files named at the start, or by a second copy; cleared when taken or cancelled. */
    val shared = kotlinx.coroutines.flow.MutableStateFlow<SharedIn?>(null)

    /** What was dropped on the window or handed in when eumessages was started with files: for a conversation to be picked. */
    data class SharedIn(val files: List<File> = emptyList(), val text: String = "") {
        val empty get() = files.isEmpty() && text.isBlank()
        /** Said above the list while a conversation is still to be picked. */
        fun pickNote(): String =
            if (files.isNotEmpty()) "Pick a conversation: ${Handing.what(files.map { it.name })} is copied for you to paste in its own program, which comes forward."
            else "Pick a conversation: the words go into its box."
    }

    /** The files among [paths] that are there to be read (folders are left out: a messenger takes files). */
    fun readable(paths: List<String>): List<File> = paths.map { File(it) }.filter { it.isFile && it.canRead() }

    /** The system's own file dialog (native chrome), several at once. Empty = nothing chosen. */
    fun pick(): List<File> {
        val d = java.awt.FileDialog(null as java.awt.Frame?, "Attach a picture or file", java.awt.FileDialog.LOAD)
        d.isMultipleMode = true
        d.isVisible = true
        return d.files.orEmpty().filter { it.isFile }
    }

    /** Files on the clipboard as a file manager copies them (eu-desk DragOut's own form). False = the clipboard did not take them. */
    fun toClipboard(files: List<File>): Boolean = runCatching {
        java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(com.eumeter.desk.DragOut.files(files, copyOnly = true).transfer, null); true
    }.getOrDefault(false)

    /** Said BEFORE anything happens: the dialog's title and words for handing [names] to [app]. */
    fun asks(app: String, names: List<String>, hasWords: Boolean): Pair<String, String> {
        val what = Handing.what(names)
        return "Send $what in $app?" to
            "eumessages sends words only. This copies $what and brings $app forward: paste it into this chat there (Ctrl+V) and send." +
            if (hasWords) " Your words stay in the box here." else ""
    }

    /**
     * Hands [files] to [c]'s own program. Written down as HANDED (never as sent: eumessages cannot see the person
     * paste and send there), and only when the files are on the clipboard AND the program came forward.
     */
    fun handOff(
        store: Store, c: Conv, files: List<File>, now: Long = System.currentTimeMillis(),
        copy: (List<File>) -> Boolean = ::toClipboard, open: (Conv) -> Boolean = { Hand.open(store, it) },
    ): Hand.Handed {
        val name = Sources.label(c.pkg)
        val what = Handing.what(files.map { it.name })
        if (files.isEmpty() || !copy(files)) return Hand.Handed(false, "", "Nothing was handed over: the clipboard did not take $what.")
        if (!open(c)) return Hand.Handed(false, "", "eumessages could not open $name from here. $what is copied: paste it in $name yourself.")
        val note = "Copied. Paste in $name"
        store.addOutgoing(c.id, Handing.line(files.map { it.name }, ""), now, SendState.HANDED, note)
        return Hand.Handed(true, note, "$name is in front and $what is copied. Open ${c.title} there, paste (Ctrl+V) and send.")
    }

    // ── a kept picture, outside eumessages ──────────────────────────────────

    /** The extension a kept picture's bytes say it has (kept files carry none): what a saved copy is named by. */
    fun extensionOf(head: ByteArray): String = when {
        head.size >= 3 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() -> "jpg"
        head.size >= 4 && head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte() && head[2] == 'N'.code.toByte() -> "png"
        head.size >= 3 && head[0] == 'G'.code.toByte() && head[1] == 'I'.code.toByte() && head[2] == 'F'.code.toByte() -> "gif"
        head.size >= 12 && String(head, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(head, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "webp"
        else -> "img"
    }
    private fun head(file: File): ByteArray = runCatching { file.inputStream().use { it.readNBytes(12) } }.getOrDefault(ByteArray(0))

    /** A copy of [file] written to [target]; what happened, in words (said in the viewer). */
    fun copyTo(file: File, target: File): String = runCatching { file.copyTo(target, overwrite = true); "Saved as ${target.path}" }
        .getOrElse { "The picture wasn't saved to ${target.path}: ${it.message ?: it.javaClass.simpleName}" }

    /** Save a copy: the system's own save dialog, then the copy. "" = the dialog was closed without a choice. */
    fun saveCopy(file: File): String {
        val d = java.awt.FileDialog(null as java.awt.Frame?, "Save a copy", java.awt.FileDialog.SAVE)
        val ext = extensionOf(head(file))
        d.file = "picture.$ext"
        d.isVisible = true
        val name = d.file ?: return ""
        return copyTo(file, File(d.directory ?: return "", if ('.' in name) name else "$name.$ext"))
    }

    /** Opened by the program the person's own computer opens pictures with (never one chosen for them). Null = it started. */
    fun openOutside(file: File, launch: (List<String>) -> Boolean = Hand::launch): String? =
        if (launch(listOf("xdg-open", file.path))) null else "No program on this computer opened the picture."
}

/** Shows a kept picture full size (the thread provides it; a bubble's picture asks through it). */
internal val LocalShowPicture = staticCompositionLocalOf<(File) -> Unit> { {} }

/** A kept picture, full size: the phone's viewer (shared PictureView), with the computer's two acts. */
@Composable
internal fun DeskPictureView(file: File, close: () -> Unit) = PictureView(
    file, { runCatching { org.jetbrains.skia.Image.makeFromEncoded(file.readBytes()).toComposeImageBitmap() }.getOrNull() }, { file.exists() },
    PictureActs({ DeskFiles.saveCopy(file) }, { DeskFiles.openOutside(file) }, saveWord = "Save a copy…", shareWord = "Open in another program"), close,
)

/** The yes asked before a file is handed over (the phone's dialog, in the computer's words). */
@Composable
internal fun AttachDialog(store: Store, c: Conv, files: List<File>, hasWords: Boolean, done: (Hand.Handed?) -> Unit) {
    val app = Sources.label(c.pkg)
    val (title, words) = remember(files, hasWords) { DeskFiles.asks(app, files.map { it.name }, hasWords) }
    AlertDialog(
        onDismissRequest = { done(null) }, title = { Text(title) },
        text = { SelectionContainer { Text(words) } },
        confirmButton = { TextButton({ done(DeskFiles.handOff(store, c, files)) }) { EuLabel("Open $app") } },
        dismissButton = { TextButton({ done(null) }) { EuLabel("Cancel") } },
    )
}

/** Above the list while something dropped or shared in waits for its conversation: what will happen, and the way out. */
@Composable
internal fun PickLine(shared: DeskFiles.SharedIn?, cancel: () -> Unit) {
    if (shared == null || shared.empty) return
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        // the weight on a box of its own: a SelectionContainer does not pass it to the row, and the words pushed Cancel out
        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { SelectionContainer { Text(shared.pickNote(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface) } }
        TextButton(cancel) { EuLabel("Cancel") }
    }
}

/** Files or words let go over the window: handed to [taken] (files that can be read, or the words). */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.takesDrops(taken: (DeskFiles.SharedIn) -> Unit): Modifier {
    val take = rememberUpdatedState(taken)
    val target = remember {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val got = when (val data = event.dragData()) {
                    is DragData.FilesList -> DeskFiles.SharedIn(files = DeskFiles.readable(data.readFiles().mapNotNull { runCatching { File(java.net.URI(it)).path }.getOrNull() }))
                    is DragData.Text -> DeskFiles.SharedIn(text = data.readText().trim())
                    else -> return false
                }
                if (got.empty) return false
                take.value(got)
                return true
            }
        }
    }
    return dragAndDropTarget(shouldStartDragAndDrop = { it.dragData().let { d -> d is DragData.FilesList || d is DragData.Text } }, target = target)
}

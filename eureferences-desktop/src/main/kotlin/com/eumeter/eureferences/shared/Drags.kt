@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.eumeter.eureferences.shared

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.DragAndDropTransferAction
import androidx.compose.ui.draganddrop.DragData
import androidx.compose.ui.draganddrop.dragData
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import com.eumeter.desk.DragOut
import com.eumeter.eureferences.CslHand
import com.eumeter.look.desk.dragOut
import java.awt.image.BufferedImage
import java.io.File

// DRAGGING, ON A COMPUTER (the phone's half does none: eureferences/…/phone/Drags.kt). Everything goes by the system's
// own drag, the family's one starter (eu-look dragOut, eu-desk DragOut), so the same hold of the mouse that files works
// into a folder at the side carries them out of the window: into a text editor or Word as the list's entry in the style
// that is set (or the citation in the text, by the switch in Settings), into a mail, a message or a folder as the work's
// PDF, where it has one (Jim, 2026-12-28: "just drag and drop as the attachment").

/** The works of this window that the running drag holds; empty when the drag is not of works (or not ours). */
internal object Held {
    @Volatile var works: Set<String> = emptySet()
    val ours: Boolean get() = DragOut.active && works.isNotEmpty()
}

/** The small card that goes with the pointer: what is held, in the window's own tones. */
private fun card(words: String, back: Int, edge: Int, ink: Int, scale: Float): BufferedImage = runCatching {
    val font = java.awt.Font("Noto Sans", java.awt.Font.PLAIN, (13 * scale).toInt())
    val probe = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics(); val fm = probe.getFontMetrics(font); probe.dispose()
    val text = if (words.length > 64) words.take(63) + "…" else words
    val w = fm.stringWidth(text) + (24 * scale).toInt(); val h = (30 * scale).toInt(); val r = (10 * scale).toInt()
    BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).also { img -> val g = img.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON); g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = java.awt.Color(back, true); g.fillRoundRect(0, 0, w - 1, h - 1, r, r); g.color = java.awt.Color(edge, true); g.drawRoundRect(0, 0, w - 1, h - 1, r, r)
        g.color = java.awt.Color(ink, true); g.font = font; g.drawString(text, (12 * scale).toInt(), (h + fm.ascent - fm.descent) / 2); g.dispose() }
}.getOrElse { BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB) }

/** Works held by the mouse: out of the window they are their PDFs for whatever takes files, and for whatever takes words their entries as the list writes them, or their citation where Settings says so (plain, and with the italics); over a folder of this window they are themselves ([Held]). */
@Composable
internal fun Modifier.worksOut(store: Store, rows: () -> List<Row>): Modifier {
    val c = MaterialTheme.colorScheme; val d = LocalDensity.current.density
    val look by rememberUpdatedState(Triple(c.surfaceContainerHighest.toArgb(), c.primary.toArgb(), c.onSurface.toArgb()))
    val ask by rememberUpdatedState(rows)
    return dragOut("eureferences") { _, _ ->
        val l = ask(); if (l.isEmpty()) return@dragOut null
        val (words, html) = store.dragged(l.map { it.work })
        val plain = words.ifEmpty { l.joinToString("; ") { it.work.title } }
        Held.works = l.map { it.id }.toSet()
        val (back, edge, ink) = look; val pdfs = store.pdfsOf(l)
        val said = if (l.size == 1) l[0].work.title.ifEmpty { plain } else "${l.size} works" + when (pdfs.size) { 0 -> ""; 1 -> ", 1 PDF"; else -> ", ${pdfs.size} PDFs" }
        val pic = card(said, back, edge, ink, d)
        if (pdfs.isEmpty()) DragOut.text(plain, html, picture = pic, pictureScale = d) else DragOut.filesAndText(pdfs, plain, html, picture = pic, pictureScale = d)
    }
}

/** A work's file held by the mouse: the file itself, for a mail, a folder, another program. Always a copy; the file stays where it is. */
@Composable
internal fun Modifier.fileOut(store: Store, file: () -> File?): Modifier {
    val c = MaterialTheme.colorScheme; val d = LocalDensity.current.density
    val look by rememberUpdatedState(Triple(c.surfaceContainerHighest.toArgb(), c.primary.toArgb(), c.onSurface.toArgb()))
    val ask by rememberUpdatedState(file)
    return dragOut("eureferences") { _, _ ->
        val f = ask()?.takeIf { it.isFile } ?: return@dragOut null
        Held.works = emptySet()
        val (back, edge, ink) = look
        DragOut.files(listOf(f), copyOnly = true, picture = card(f.name, back, edge, ink, d), pictureScale = d)
    }
}

/** Where a drag over the window is, in the window's own pixels. */
private fun DragAndDropEvent.place(density: Float): Offset = when (val e = nativeEvent) {
    is java.awt.dnd.DropTargetDragEvent -> Offset(e.location.x * density, e.location.y * density)
    is java.awt.dnd.DropTargetDropEvent -> Offset(e.location.x * density, e.location.y * density)
    else -> Offset.Zero
}

@Composable
internal fun Modifier.drops(spot: DropSpot): Modifier {
    val now by rememberUpdatedState(spot); val d = LocalDensity.current.density
    val target = remember {
        object : DragAndDropTarget {
            // works of this window mean something only where works are taken; files only where files are
            private fun meant(): Boolean = if (Held.ours) now.works != null else now.files != null
            override fun onEntered(event: DragAndDropEvent) { if (meant()) now.hover(event.place(d)) }
            override fun onMoved(event: DragAndDropEvent) { if (meant()) now.hover(event.place(d)) }
            override fun onExited(event: DragAndDropEvent) { now.hover(null) }
            override fun onEnded(event: DragAndDropEvent) { now.hover(null) }
            override fun onDrop(event: DragAndDropEvent): Boolean {
                now.hover(null)
                if (Held.ours) { val ids = Held.works; Held.works = emptySet(); return now.works?.invoke(ids, event.action == DragAndDropTransferAction.Move) ?: false }
                val take = now.files ?: return false
                val data = event.dragData() as? DragData.FilesList ?: return false
                val files = data.readFiles().mapNotNull { runCatching { File(java.net.URI(it)) }.getOrNull() }.filter { it.isFile }
                return files.isNotEmpty() && take(files, event.place(d))
            }
        }
    }
    return dragAndDropTarget(shouldStartDragAndDrop = { e -> if (Held.ours) now.works != null else now.files != null && e.dragData() is DragData.FilesList }, target = target)
}

/** The mouse over the edge of a column shows that it can be dragged sideways. */
internal fun Modifier.edgeCursor(): Modifier = pointerHoverIcon(PointerIcon(java.awt.Cursor(java.awt.Cursor.E_RESIZE_CURSOR)))

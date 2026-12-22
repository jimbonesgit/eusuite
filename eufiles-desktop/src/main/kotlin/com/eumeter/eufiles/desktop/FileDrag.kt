package com.eumeter.eufiles.desktop

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.eumeter.desk.DragOut
import com.eumeter.ui.filesmanager.DropRules
import com.eumeter.ui.filesmanager.Item
import com.eumeter.ui.filesmanager.itemIconOf
import java.awt.datatransfer.Transferable
import java.awt.event.InputEvent
import java.awt.image.BufferedImage
import java.io.File

/**
 * DRAGGING FILES (Jim, 2026-11-26: "dragging file to attach to email … or drop into presentation … should work.
 * drag and drop is key … the drag isnt visualized only the destination highlighted").
 *
 * The drag itself is the family's one way out of a window (eu-desk [DragOut], started by eu-look's `dragOut` in
 * [DesktopLibrary.dragSource]): the drop that lands on a dense screen, copy by default as GNOME's apps drag (Shift
 * moves, Ctrl+Shift links), what other apps read (`text/uri-list`, `x-special/gnome-copied-files`, Java's file
 * list), the picture beside the pointer, and the note of each drag. It was written here and moved there on
 * 2026-12-22 so that every family app drags out the same way.
 *
 * What stays here is eufiles' own: which files a drag of its own carries and the keys held ([paths], [keys]), so a
 * drop inside eufiles is decided by [DropRules]; and the picture ([card]): the first thing's icon and name, and
 * "3 items" when there are more.
 */
internal object FileDrag {
    /** A drag of eufiles' own is under way (from its start until the system says it ended). */
    val active get() = DragOut.active
    /** What it carries, as absolute paths. */
    @Volatile var paths: Set<String> = emptySet(); private set

    /** The keys as they stand, for a drop inside eufiles. From a place never changed here a drop copies, whatever is held. */
    fun keys(): DropRules.Keys = if (DragOut.copyOnly) DropRules.Keys(ctrl = true)
        else DropRules.Keys(ctrl = DragOut.mods and InputEvent.CTRL_DOWN_MASK != 0, shift = DragOut.mods and InputEvent.SHIFT_DOWN_MASK != 0)

    /** GNOME's suggestion for the keys held: Ctrl+Shift links, Shift moves, anything else copies. */
    fun gnomeAction(mods: Int): Int = DragOut.gnomeAction(mods)

    /** As a drag is about to start: what it carries, for a drop inside eufiles to know its own. */
    fun carrying(files: List<File>) { paths = files.mapTo(HashSet()) { it.absolutePath } }

    // ── drawing the card (Compose's own drawing, the window's colours) ──
    /** The card: the first thing's icon and name, and "N items" when there are more; [density]'s pixels. */
    fun card(items: List<Item>, colors: ColorScheme, text: TextStyle, label: TextStyle, measurer: TextMeasurer, density: Density): BufferedImage? {
        val first = items.firstOrNull() ?: return null
        val d = density.density
        fun dp(v: Float) = v * d
        val name = measurer.measure(first.name, text.copy(color = colors.onSurface), overflow = TextOverflow.Ellipsis, maxLines = 1,
            constraints = Constraints(maxWidth = dp(240f).toInt()), density = density)
        val badge = if (items.size > 1) measurer.measure("${items.size} items", label.copy(color = colors.onPrimary), maxLines = 1, density = density) else null
        val pad = dp(10f); val icon = dp(24f); val gap = dp(8f); val bPadX = dp(8f); val bPadY = dp(3f)
        val stack = if (items.size > 1) dp(4f) else 0f
        val h = dp(44f)
        val body = pad + icon + gap + name.size.width + (if (badge != null) gap + badge.size.width + 2 * bPadX else 0f) + pad
        val w = body + stack
        val bmp = ImageBitmap(Math.ceil(w.toDouble()).toInt(), Math.ceil((h + stack).toDouble()).toInt())
        CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bmp), Size(bmp.width.toFloat(), bmp.height.toFloat())) {
            val r = CornerRadius(dp(12f))
            // several: a second card showing behind, as a stack
            if (stack > 0f) {
                drawRoundRect(colors.surfaceContainerHigh, Offset(stack, stack), Size(body, h), r)
                drawRoundRect(colors.outlineVariant, Offset(stack, stack), Size(body, h), r, style = Stroke(dp(1f)))
            }
            drawRoundRect(colors.surfaceContainerHighest.copy(alpha = 0.97f), Offset.Zero, Size(body, h), r)
            drawRoundRect(colors.primary, Offset(dp(0.75f), dp(0.75f)), Size(body - dp(1.5f), h - dp(1.5f)), r, style = Stroke(dp(1.5f)))
            translate(pad, (h - icon) / 2) { drawVector(itemIconOf(first), icon, if (first.isDir) colors.primary else colors.onSurfaceVariant) }
            drawText(name, topLeft = Offset(pad + icon + gap, (h - name.size.height) / 2))
            if (badge != null) {
                val bx = pad + icon + gap + name.size.width + gap
                val bh = badge.size.height + 2 * bPadY
                drawRoundRect(colors.primary, Offset(bx, (h - bh) / 2), Size(badge.size.width + 2 * bPadX, bh), CornerRadius(bh / 2))
                drawText(badge, topLeft = Offset(bx + bPadX, (h - badge.size.height) / 2))
            }
        }
        return bmp.toAwtImage()
    }

    /** A Material icon's paths, filled with [color], [size] pixels square at the origin. */
    private fun DrawScope.drawVector(v: ImageVector, size: Float, color: Color) {
        val s = size / v.viewportWidth
        scale(s, s, pivot = Offset.Zero) { drawGroup(v.root, color) }
    }

    private fun DrawScope.drawGroup(g: VectorGroup, color: Color) {
        for (n in g) when (n) {
            is VectorPath -> drawPath(n.pathData.toPath().apply { fillType = n.pathFillType }, color)
            is VectorGroup -> translate(n.translationX, n.translationY) { drawGroup(n, color) }
        }
    }
}

/** The last drags, by kinds and counts only: `~/.local/share/eufiles/last-drags.txt` (eu-desk [DragOut.Notes]). */
internal object DragNotes {
    fun kinds(files: List<File>): String = DragOut.Notes.kinds(files)
    fun say(line: String) = DragOut.Notes.say("eufiles", line)
}

/** What a drag of files offers other apps (eu-desk [DragOut.Files]). */
internal class FileListTransfer(files: List<File>) : Transferable by DragOut.Files(files) {
    companion object {
        val GNOME_COPIED get() = DragOut.Files.GNOME_COPIED
    }
}

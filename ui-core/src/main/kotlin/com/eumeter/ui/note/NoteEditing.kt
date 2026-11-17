package com.eumeter.ui.note

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.Title
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp

/**
 * Standard text-editor undo/redo history. Bursts of typing coalesce into one
 * step (a new step starts after a [COALESCE_MS] pause), so undo rewinds in
 * word/pause-sized chunks rather than keystroke by keystroke. Snapshots keep
 * the selection, so undo puts the cursor back where that edit happened.
 *
 * Lifted out of the Android note editor unchanged: nothing about undo is
 * platform-specific, and the desktop editor having no undo at all was one
 * more thing reinvented by omission.
 */
class NoteEditHistory {
    private val undoStack = ArrayDeque<TextFieldValue>()
    private val redoStack = ArrayDeque<TextFieldValue>()
    private var lastEditAt = 0L

    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    /** Record the state [previous] that the current edit is about to replace. */
    fun recordEdit(previous: TextFieldValue, now: Long = System.currentTimeMillis()) {
        if (undoStack.isEmpty() || now - lastEditAt >= COALESCE_MS) {
            undoStack.addLast(previous)
            if (undoStack.size > MAX_STEPS) undoStack.removeFirst()
        }
        lastEditAt = now
        redoStack.clear()
        canUndo = true
        canRedo = false
    }

    fun undo(current: TextFieldValue): TextFieldValue? {
        val previous = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(current)
        canUndo = undoStack.isNotEmpty()
        canRedo = true
        lastEditAt = 0L // the next edit starts a fresh step
        return previous
    }

    fun redo(current: TextFieldValue): TextFieldValue? {
        val next = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(current)
        canUndo = true
        canRedo = redoStack.isNotEmpty()
        lastEditAt = 0L
        return next
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
        canUndo = false
        canRedo = false
        lastEditAt = 0L
    }

    private companion object {
        const val COALESCE_MS = 700L
        const val MAX_STEPS = 100
    }
}

/**
 * THE ICON'S NAME, ON DEMAND. An icon-only button carries its label as a
 * contentDescription that only a screen reader ever hears; the person
 * looking at seven glyphs in a row had no way to ask what one does (Jim,
 * 2026-09-21). This puts the same label in a small plain tooltip: a long
 * press on the phone, a hover on the desktop — Material's TooltipBox does
 * both, so one helper serves both platforms and the labels cannot drift.
 */
/**
 * WHERE A TAP PUTS THE CARET, in transformed offsets.
 *
 * Hanging lines (lists, tasks, quotes) end in a zero-width space that
 * stands in for the newline (NoteMarkdown). A tap to the right of such a
 * line's text asks the layout for the nearest offset, and because the
 * stand-in is not a line break the answer is the offset AFTER it — the
 * start of the next line in the original. So tapping the end of a bullet
 * line put the caret at the start of the line below (Jim, 2026-09-23:
 * "not able to tap end of a line and have cursor go there"). When the
 * offset lands just past a stand-in that sits on the tapped line, the
 * caret belongs before it.
 */
fun caretOffsetForTap(layout: androidx.compose.ui.text.TextLayoutResult, pos: androidx.compose.ui.geometry.Offset): Int {
    val t = layout.getOffsetForPosition(pos)
    val text = layout.layoutInput.text.text
    if (t in 1..text.length && text[t - 1] == '\u200B') {
        val line = layout.getLineForVerticalPosition(pos.y.coerceIn(0f, layout.size.height.toFloat()))
        if (layout.getLineForOffset(t - 1) == line) return t - 1
    }
    return t
}

/**
 * A TAP NO LINE CLAIMED — the margins beside the text and the emptiness
 * under it. Below the last rendered line means one thing on both
 * platforms: continue writing at the very END of the note. Beside a line,
 * the caret goes to that line.
 *
 * The y must be in the FIELD's own coordinates, measured from the field's
 * true top. The phone once took the field's top from its bounds in the
 * root, which are clipped to the scrolled viewport: in a note scrolled by
 * S the top read S too low, a tap just under the last line looked like a
 * tap beside a line a screen or more above, and the caret jumped there
 * (Jim, 2026-11-17: "used to go to the end, now a random point").
 */
object NoteDeadSpace {
    /** The tap's y inside the field, given where the field's TRUE top sits
     *  in the viewport (negative once the note is scrolled). */
    fun yInField(tapYInViewport: Float, fieldTopInViewport: Float): Float =
        tapYInViewport - fieldTopInViewport

    /** True when the tap fell under the last rendered line. */
    fun writesAtEnd(yInField: Float, textHeight: Int): Boolean = yInField >= textHeight
}

/**
 * WHERE UP/DOWN PUTS THE CARET, in transformed offsets — by the visual
 * lines the layout actually drew.
 *
 * Every hanging line is its own paragraph with a zero-width stand-in for
 * its newline, and the platform's own vertical move loses its way there:
 * from the start of a bullet under a WRAPPED bullet it landed at the top
 * of the paragraph above, not on the visual line just above (Jim,
 * 2026-09-23: "can't go up… only sometimes"). This asks the layout which
 * line the caret is on, takes the neighbouring line, and finds the offset
 * under the caret's x there — the same answer a tap would give
 * ([caretOffsetForTap]). Null when there is no line that way.
 */
fun caretMovedVertically(layout: androidx.compose.ui.text.TextLayoutResult, t: Int, direction: Int): Int? {
    val text = layout.layoutInput.text.text
    val at = t.coerceIn(0, text.length)
    var line = layout.getLineForOffset(at)
    // An offset just past a stand-in belongs to the NEXT line; the layout
    // may report the stand-in's line for it.
    if (at in 1..text.length && text[at - 1] == '\u200B' && layout.getLineForOffset(at - 1) == line &&
        line + 1 < layout.lineCount
    ) line += 1
    val target = line + direction
    if (target < 0 || target >= layout.lineCount) return null
    val x = if (at > 0 && text[at - 1] == '\u200B' && layout.getLineForOffset(at - 1) != line) layout.getLineLeft(line)
        else layout.getHorizontalPosition(at, usePrimaryDirection = true)
    val y = (layout.getLineTop(target) + layout.getLineBottom(target)) / 2f
    return caretOffsetForTap(layout, androidx.compose.ui.geometry.Offset(x, y))
}

/** How long a pointer must rest before a tooltip appears (mouse only). */
const val TOOLTIP_HOVER_MS = 700L

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun LabelTooltip(
    label: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val positionProvider = androidx.compose.material3.TooltipDefaults.rememberPlainTooltipPositionProvider()
    // PlainTooltip is an extension on TooltipScope (imported), called
    // on the lambda's receiver — a qualified name cannot reach it.
    val tooltip: @Composable androidx.compose.material3.TooltipScope.() -> Unit =
        { PlainTooltip { androidx.compose.material3.Text(label) } }
    if (com.eumeter.ui.gesture.LocalPointerDialect.current == com.eumeter.ui.gesture.PointerDialect.Mouse) {
        // A MOUSE: the tooltip is for the person who RESTS on a control,
        // not for every pass of the pointer (Jim: "too forced and
        // instant"). Material's own handling shows it the instant the
        // pointer enters, and shows it in a FOCUSABLE popup that then
        // swallows the next click outside it — the dead second click on
        // the page gutters. So the hover is watched here: rest for
        // [TOOLTIP_HOVER_MS], the label appears for a moment; leave, and
        // it goes; and the popup never takes focus, so clicks land.
        val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        val hovered by interaction.collectIsHoveredAsState()
        val state = androidx.compose.material3.rememberTooltipState(isPersistent = false)
        androidx.compose.runtime.LaunchedEffect(hovered) {
            if (hovered) {
                kotlinx.coroutines.delay(TOOLTIP_HOVER_MS)
                state.show()
            } else {
                state.dismiss()
            }
        }
        androidx.compose.material3.TooltipBox(
            positionProvider = positionProvider,
            tooltip = tooltip,
            state = state,
            modifier = modifier.hoverable(interaction),
            focusable = false,
            enableUserInput = false,
            content = content,
        )
    } else {
        // A THUMB: the phone's long press, Material's own way.
        androidx.compose.material3.TooltipBox(
            positionProvider = positionProvider,
            tooltip = tooltip,
            state = androidx.compose.material3.rememberTooltipState(),
            modifier = modifier,
            content = content,
        )
    }
}

@Composable
private fun ToolbarButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    buttonSize: Dp = 48.dp,
    iconSize: Dp = 24.dp,
    onClick: () -> Unit,
) {
    LabelTooltip(label) {
        IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(buttonSize)) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
                    .copy(alpha = if (enabled) 1f else 0.35f),
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/**
 * The note formatting toolbar: to-do, bullet, heading, bold, italic, code,
 * select-all, tags, and undo/redo.
 *
 * The same operations in the same order as the phone, over the same
 * [NoteMarkdown] transforms — so a note formatted on one device is formatted
 * the same way on the other, and the muscle memory carries.
 */
@Composable
fun NoteFormattingToolbar(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    history: NoteEditHistory,
    modifier: Modifier = Modifier,
    /** Null hides the tags button (a surface with no tag concept). */
    onToggleTags: (() -> Unit)? = null,
    /** Called before each toolbar edit so the caller can focus its field. */
    onBeforeEdit: () -> Unit = {},
    /** Button and glyph size. Material's 48/24 is a thumb target; the
     *  desktop passes a smaller pair — a mouse needs no such target and
     *  the row was reading as oversized chrome under the writing. */
    buttonSize: Dp = 48.dp,
    iconSize: Dp = 24.dp,
) {
    @Composable
    fun Btn(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) =
        ToolbarButton(icon, label, enabled, buttonSize, iconSize, onClick)
    fun edit(op: (TextFieldValue) -> TextFieldValue) {
        onBeforeEdit()
        history.recordEdit(value)
        onValueChange(op(value))
    }

    // TWO GROUPS. In one flat Row the weighted spacer measured last and the
    // undo/redo pair — the last unweighted children — were the ones squeezed
    // to nothing when the window was narrow (Jim: "only undo/redo get
    // shrunk"). The FORMATTING group takes what is left and scrolls
    // sideways if it must; undo and redo keep their full size at any width.
    //
    // ONE weighted child, not two. The group used to carry weight(1f) with
    // a weight(1f) Spacer beside it, and Row splits the leftover width
    // EQUALLY between weighted children — so the group was capped at HALF
    // the row whatever the window, the other half sat as an empty band
    // between Code and Undo, and the formatting buttons scrolled out of
    // sight long before the row was actually short of room (Jim: "a
    // massive black space… the other buttons start to disappear"). The
    // group now owns all of the leftover width; its buttons pack at the
    // start and undo/redo stay at the far end.
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
        ) {
        Btn(Icons.Outlined.CheckBox, "To-do") { edit(::toggleTaskPrefix) }
        Btn(Icons.AutoMirrored.Outlined.FormatListBulleted, "Bullet list") {
            edit(::toggleBulletPrefix)
        }
        Btn(Icons.Outlined.Title, "Heading") { edit(::cycleHeadingPrefix) }
        Btn(Icons.Outlined.FormatBold, "Bold") { edit { wrapSelection(it, "**") } }
        Btn(Icons.Outlined.FormatItalic, "Italic") { edit { wrapSelection(it, "*") } }
        Btn(Icons.Outlined.Code, "Code") { edit { wrapSelection(it, "`") } }
        // One-tap select-all — highlighting big chunks shouldn't depend on
        // fiddly handle-dragging.
        Btn(Icons.Outlined.SelectAll, "Select all") {
            onBeforeEdit()
            onValueChange(value.copy(selection = TextRange(0, value.text.length)))
        }
        onToggleTags?.let { Btn(Icons.Outlined.Sell, "Tags") { it() } }
        }
        Btn(Icons.AutoMirrored.Outlined.Undo, "Undo", enabled = history.canUndo) {
            history.undo(value)?.let(onValueChange)
        }
        Btn(Icons.AutoMirrored.Outlined.Redo, "Redo", enabled = history.canRedo) {
            history.redo(value)?.let(onValueChange)
        }
    }
}

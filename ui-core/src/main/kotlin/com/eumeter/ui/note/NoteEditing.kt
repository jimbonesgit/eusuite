package com.eumeter.ui.note

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun LabelTooltip(
    label: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    androidx.compose.material3.TooltipBox(
        positionProvider = androidx.compose.material3.TooltipDefaults.rememberPlainTooltipPositionProvider(),
        // PlainTooltip is an extension on TooltipScope (imported), called
        // on the lambda's receiver — a qualified name cannot reach it.
        tooltip = { PlainTooltip { androidx.compose.material3.Text(label) } },
        state = androidx.compose.material3.rememberTooltipState(),
        modifier = modifier,
        content = content,
    )
}

@Composable
private fun ToolbarButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    LabelTooltip(label) {
        IconButton(onClick = onClick, enabled = enabled) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
                    .copy(alpha = if (enabled) 1f else 0.35f),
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
) {
    fun edit(op: (TextFieldValue) -> TextFieldValue) {
        onBeforeEdit()
        history.recordEdit(value)
        onValueChange(op(value))
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp),
    ) {
        ToolbarButton(Icons.Outlined.CheckBox, "To-do") { edit(::toggleTaskPrefix) }
        ToolbarButton(Icons.AutoMirrored.Outlined.FormatListBulleted, "Bullet list") {
            edit(::toggleBulletPrefix)
        }
        ToolbarButton(Icons.Outlined.Title, "Heading") { edit(::cycleHeadingPrefix) }
        ToolbarButton(Icons.Outlined.FormatBold, "Bold") { edit { wrapSelection(it, "**") } }
        ToolbarButton(Icons.Outlined.FormatItalic, "Italic") { edit { wrapSelection(it, "*") } }
        ToolbarButton(Icons.Outlined.Code, "Code") { edit { wrapSelection(it, "`") } }
        // One-tap select-all — highlighting big chunks shouldn't depend on
        // fiddly handle-dragging.
        ToolbarButton(Icons.Outlined.SelectAll, "Select all") {
            onBeforeEdit()
            onValueChange(value.copy(selection = TextRange(0, value.text.length)))
        }
        onToggleTags?.let { ToolbarButton(Icons.Outlined.Sell, "Tags") { it() } }

        Spacer(Modifier.weight(1f))
        ToolbarButton(Icons.AutoMirrored.Outlined.Undo, "Undo", enabled = history.canUndo) {
            history.undo(value)?.let(onValueChange)
        }
        ToolbarButton(Icons.AutoMirrored.Outlined.Redo, "Redo", enabled = history.canRedo) {
            history.redo(value)?.let(onValueChange)
        }
    }
}

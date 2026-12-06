package com.eumeter.ui.data

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.OnDismissRequest
import com.eumeter.ui.model.PanelEntry

/**
 * THE ENTRIES BEHIND A FIGURE, as a page of their own in the data page's
 * place (eutime's BehindPage, for eumeter's entries): what the figure is,
 * how it was worked out, how many entries and what they come to, then each
 * entry newest first as the data page's own list writes one (when, value,
 * note, annotation, tags), with what the figure took from it where that is
 * more than its value: how long it held, the running total after it, whether
 * it met the goal, when the ring was turned off.
 *
 * ONE page for the phone and the desktop. Each host hands in how it writes
 * an entry's moment ([whenText], at the recorded offset) and its own entry
 * editor ([onOpenEntry]; null = none offered, and [canOpen] says which
 * entries it takes). The phone's Back and the desktop's Escape close it
 * through the shared [OnDismissRequest].
 */
@Composable
fun DataBehindPage(
    behind: DataBehind,
    duration: Boolean,
    alarm: Boolean,
    onBack: () -> Unit,
    whenText: (PanelEntry) -> String,
    modifier: Modifier = Modifier,
    /** On the bar's own row: the phone's bleed to the screen's edge. */
    barModifier: Modifier = Modifier,
    annotationOf: (PanelEntry) -> String? = { null },
    canOpen: (PanelEntry) -> Boolean = { true },
    onOpenEntry: ((PanelEntry) -> Unit)? = null,
) {
    OnDismissRequest(true, onBack)
    val c = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    Column(modifier.fillMaxSize()) {
        Row(barModifier, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = behind.title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = c.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (behind.groups.isNotEmpty()) IconButton(
                onClick = { clipboard.setText(AnnotatedString(behind.asText(duration, alarm, whenText))) },
                modifier = Modifier.pointerHoverIcon(PointerIcon.Hand),
            ) { Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy these entries", modifier = Modifier.size(20.dp)) }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            item(contentType = "how") {
                SelectionContainer {
                    Column(Modifier.fillMaxWidth()) {
                        Text(behind.how, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        Text(behind.tally, style = MaterialTheme.typography.titleSmall, color = c.onSurface)
                        Spacer(Modifier.height(8.dp))
                        if (behind.groups.isEmpty()) Text("Nothing here yet.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                }
            }
            behind.groups.forEachIndexed { g, group ->
                if (group.label.isNotBlank()) item(contentType = "group") {
                    SelectionContainer {
                        Text(
                            text = listOfNotNull(group.label, group.note.ifBlank { null }, group.mark).joinToString("  ·  "),
                            style = MaterialTheme.typography.labelMedium,
                            color = c.primary,
                            modifier = Modifier.padding(top = if (g > 0) 10.dp else 0.dp),
                        )
                    }
                }
                itemsIndexed(group.rows, contentType = { _, _ -> "entry" }) { i, row ->
                    Column(Modifier.fillMaxWidth()) {
                        if (i > 0) HorizontalDivider(color = c.outlineVariant.copy(alpha = 0.35f))
                        BehindEntryRow(row, duration, alarm, whenText, annotationOf(row.entry),
                            onOpen = onOpenEntry?.takeIf { canOpen(row.entry) }?.let { open -> { open(row.entry) } })
                    }
                }
            }
            item(contentType = "foot") { Spacer(Modifier.height(48.dp)) }
        }
    }
}

/** One entry, as the data page's own list writes it, plus what the figure took from it. */
@Composable
private fun BehindEntryRow(
    row: BehindRow,
    duration: Boolean,
    alarm: Boolean,
    whenText: (PanelEntry) -> String,
    annotation: String?,
    onOpen: (() -> Unit)?,
) {
    val c = MaterialTheme.colorScheme
    val e = row.entry
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Text(
            modifier = Modifier
                .then(if (onOpen != null) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onOpen) else Modifier)
                .padding(end = 12.dp, top = 2.dp),
            text = whenText(e),
            style = MaterialTheme.typography.labelSmall,
            color = if (onOpen != null) c.primary.copy(alpha = 0.85f) else c.onSurfaceVariant,
        )
        // Copyable, as the list under the views is: selection is a long press or a drag.
        Box(Modifier.weight(1f), propagateMinConstraints = true) {
            SelectionContainer {
                Column {
                    Text(entryValueText(e, duration, alarm).ifBlank { "—" }, style = MaterialTheme.typography.bodyMedium, color = c.onSurface)
                    rowExtra(row, duration, whenText)?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                    }
                    e.note?.takeIf { it.isNotBlank() }?.let {
                        Text("“$it”", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                    annotation?.takeIf { it.isNotBlank() }?.let {
                        Text("✎ $it", style = MaterialTheme.typography.bodySmall, color = c.tertiary)
                    }
                    e.tags?.takeIf { it.isNotBlank() }?.let { t ->
                        Text(
                            text = t.split(" ").filter { it.isNotBlank() }.joinToString(" ") { "#$it" },
                            style = MaterialTheme.typography.labelSmall,
                            color = c.primary.copy(alpha = 0.75f),
                        )
                    }
                    if (e.isBackfill) Text("added later", style = MaterialTheme.typography.labelSmall, color = c.tertiary)
                }
            }
        }
        if (onOpen != null) IconButton(onClick = onOpen, modifier = Modifier.size(34.dp).pointerHoverIcon(PointerIcon.Hand)) {
            Icon(
                imageVector = if (e.editLockedAt != null) Icons.Outlined.Lock else Icons.Outlined.Edit,
                contentDescription = "Edit entry",
                tint = if (e.editLockedAt != null) c.onSurfaceVariant else c.primary,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

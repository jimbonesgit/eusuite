package com.eumeter.keys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.FileRef
import com.eumeter.keys.core.VaultSession
import java.text.DateFormat
import java.util.Date

/**
 * FILES KEPT WITH AN ENTRY (docs/EUSAFE.md §14.8), on the entry's page, the same on the phone and the desktop:
 * each with its name, size and the day it was added. A tap on one asks what showing a password asks
 * ([LockModel.confirmSecret]) and then offers Open (in the person's own app for such a file), Save a copy,
 * Replace and Remove. Remove asks, and only takes the file off the entry: it stays under "Removed files", from
 * where it is put back or, asked once more, erased for good. A file whose contents have not reached this device
 * says so in words, in its row.
 */
@Composable
internal fun FilesSection(model: LockModel, h: EntryHistory) {
    val fs = h.fileSet
    val canChange = !h.deleted && !model.readOnly
    // nothing to show and nothing to add (a deleted entry that never had a file): no head for an absence
    if (fs.present.isEmpty() && fs.removed.isEmpty() && fs.erased.isEmpty() && !canChange) return
    var open by remember(h.uid) { mutableStateOf<String?>(null) }
    val time = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
    fun day(at: Long) = com.eumeter.look.EuClock.fullDate(at, time.format(Date(at)))
    ListHead("Files")
    for (f in fs.present) FileRow(model, h, f, open == f.id, canChange, ::day, taken = false) { open = if (open == f.id) null else f.id }
    if (canChange) {
        if (fs.present.isEmpty()) Hint("A scan, a key file, a document: kept sealed with this entry, on every device that has the vault.")
        model.platform.FileButton("Add a file") { name, pick -> model.addFile(h.uid, name, pick) }
    }
    if (model.filesOpened) Hint("A file you open is a copy in a private temporary place, removed when eusafe locks. Changes made to that copy are not kept: save the changed file yourself, then use Replace here.")
    if (fs.removed.isNotEmpty() || fs.erased.isNotEmpty()) Fold("Removed files",
        listOfNotNull(counted(fs.removed.size, "file", "files").takeIf { fs.removed.isNotEmpty() } ?.plus(" still kept"), "${fs.erased.size} erased for good".takeIf { fs.erased.isNotEmpty() }).joinToString(" · ")) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (f in fs.removed) FileRow(model, h, f, open == f.id, canChange, ::day, taken = true) { open = if (open == f.id) null else f.id }
            for ((f, at) in fs.erased) Hint("${f.name} · erased for good ${day(at)}. Only its name is left.")
        }
    }
}

@Composable
private fun FileRow(model: LockModel, h: EntryHistory, f: FileRef, open: Boolean, canChange: Boolean, day: (Long) -> String, taken: Boolean, toggle: () -> Unit) {
    val here = model.filesHere[f.id]
    val ready = here == VaultSession.FileHere.HERE
    var asking by remember(f.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(8.dp))) {
        Row(Modifier.fillMaxWidth().clickable {
            // closing asks nothing; opening is the same check as showing a password
            if (open) toggle() else model.launch { if (model.confirmSecret()) toggle() }
        }.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(f.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(FileRef.sizeWords(f.size) + " · added " + day(f.added) + when (here) {
                    VaultSession.FileHere.HERE, null -> ""
                    VaultSession.FileHere.WAITING -> " · not on this ${model.platform.deviceWord} yet"
                    VaultSession.FileHere.INCOMPLETE -> " · still arriving"
                    VaultSession.FileHere.LOST -> " · its contents are missing"
                    VaultSession.FileHere.UNREADABLE -> " · needs a newer eusafe"
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, contentDescription = if (open) "Close" else "Open", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open) Column(Modifier.fillMaxWidth().padding(start = 10.dp, top = 6.dp, end = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // the whole name and the exact size, selectable (the row above cuts a long name short)
            SelectionContainer { Text(f.name + " · " + "%,d".format(java.util.Locale.ROOT, f.size).replace(',', ' ') + " bytes" + (if (f.type.isNotBlank()) " · ${f.type}" else ""), style = MaterialTheme.typography.bodySmall) }
            if (!ready) Warning(model.whyNotHere(f).ifBlank { "This file's contents are not on this ${model.platform.deviceWord}." })
            if (ready) {
                if (model.platform.opensFiles) FilledTonalButton(onClick = { model.launch { if (model.confirmSecret()) model.openFile(f) } }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) { Label("Open") }
                model.platform.SaveStreamButton("Save a copy…", f.name, weighty = false, enabled = !model.busy, write = { out -> model.writeFile(f, out) }) { where, error ->
                    if (where != null) model.notice = "Saved, not locked: $where. Anyone who can read that place can read it."
                    else if (error != null) model.fail("\"${f.name}\" was not saved: ${error.trimEnd('.')}.")
                }
            }
            when {
                !canChange -> {}
                taken && asking -> {
                    Hint("Erase \"${f.name}\" for good? Its contents are deleted from this ${model.platform.deviceWord} and from the folder, and from every other device as it learns of this. No version of the entry brings it back. Only its name stays.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { asking = false; model.eraseFile(h.uid, f.id) }, enabled = !model.busy) { Label("Erase for good") }
                        TextButton(onClick = { asking = false }) { Label("Keep it") }
                    }
                }
                taken -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { model.putBackFile(h.uid, f.id) }, enabled = !model.busy) { Label("Put back") }
                    TextButton(onClick = { asking = true }) { Text("Erase for good…", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) }
                }
                asking -> {
                    Hint("Remove \"${f.name}\" from this entry? It is kept under Removed files below, and can be put back.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { asking = false; model.removeFile(h.uid, f.id) }, enabled = !model.busy) { Label("Remove") }
                        TextButton(onClick = { asking = false }) { Label("Keep it") }
                    }
                }
                else -> {
                    model.platform.FileButton("Replace with another file…") { name, pick -> model.addFile(h.uid, name, pick, replacing = f.id) }
                    TextButton(onClick = { asking = true }) { Text("Remove…", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) }
                }
            }
        }
    }
}

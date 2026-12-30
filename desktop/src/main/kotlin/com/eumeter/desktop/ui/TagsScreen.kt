package com.eumeter.desktop.ui

import com.eumeter.look.EuLabel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.store.DesktopStore

/**
 * The tag manager — a LITERAL port of the phone's TagsManageContent
 * (app/ui/screens/settings/ManageTagsScreen.kt).
 *
 * Same prominent labelled "New tag" button, same inline add row, same
 * rename-in-place list, same delete confirmation with the same wording,
 * same tap on a tag: the log on the entries that carry it ([onSeeTag]).
 * Only two things differ, and only because they must: the phone reads its
 * list from a ViewModel and this reads it from the store, and this adds a
 * scrollbar because a desktop list needs one.
 *
 * If the phone's manager changes, change this to match. Do not add to it
 * here — a tag manager that behaves differently per device is the bug.
 */
@Composable
fun TagsScreen(store: DesktopStore, onSeeTag: (String) -> Unit = {}) {
    // Recomposes with the store: every mutation below bumps its revision.
    val revision by store.revision.collectAsState()
    val tags = remember(revision) { store.tags() }

    var showAddRow by remember { mutableStateOf(false) }
    var newTagText by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<String?>(null) }

    fun commitAdd() {
        val trimmed = newTagText.trim()
        if (trimmed.isNotEmpty()) store.addTag(trimmed)
        newTagText = ""
        showAddRow = false
    }

    val listState = rememberLazyListState()

    Column(modifier = Modifier.fillMaxSize()) {
        if (!showAddRow) {
            Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                FilledTonalButton(onClick = { showAddRow = true; newTagText = "" }) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    EuLabel("New tag")
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                com.eumeter.look.EuOutlinedTextField(
                    value = newTagText,
                    onValueChange = { newTagText = it },
                    placeholder = { Text("Tag name") },
                    singleLine = true,
                    // Enter commits, as ImeAction.Done does on the phone.
                    modifier = Modifier.weight(1f).onEnterKey { commitAdd() },
                )
                IconButton(onClick = { commitAdd() }, enabled = newTagText.isNotBlank()) {
                    Icon(Icons.Outlined.Check, contentDescription = "Save")
                }
                IconButton(onClick = { showAddRow = false; newTagText = "" }) {
                    Icon(Icons.Outlined.Close, contentDescription = "Cancel")
                }
            }
        }
        HorizontalDivider()

        if (tags.isEmpty() && !showAddRow) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No tags yet.\nCreate your first with the New tag button.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            Box(Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = 96.dp),
                ) {
                    items(tags, key = { it }) { tag ->
                        TagListItem(
                            tag = tag,
                            onSee = { onSeeTag(tag) },
                            onRename = { newName -> store.renameTag(tag, newName) },
                            onDelete = { pendingDelete = tag },
                        )
                        HorizontalDivider()
                    }
                }
                VerticalScrollbar(
                    rememberScrollbarAdapter(listState),
                    Modifier.align(Alignment.CenterEnd),
                )
            }
        }
    }

    pendingDelete?.let { tag ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete \"$tag\"?") },
            text = {
                Text(
                    "This tag will be removed from the tag list. Existing notes " +
                        "and metrics that use it will retain the tag text.",
                )
            },
            confirmButton = {
                TextButton(onClick = { store.deleteTag(tag); pendingDelete = null }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { EuLabel("Cancel") }
            },
        )
    }
}

@Composable
private fun TagListItem(
    tag: String,
    onSee: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var editing by remember(tag) { mutableStateOf(false) }
    var editText by remember(tag) { mutableStateOf(tag) }

    fun commitRename() {
        val trimmed = editText.trim()
        if (trimmed.isNotEmpty() && trimmed != tag) onRename(trimmed)
        editing = false
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !editing, onClick = onSee)
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
    ) {
        if (editing) {
            com.eumeter.look.EuOutlinedTextField(
                value = editText,
                onValueChange = { editText = it },
                singleLine = true,
                modifier = Modifier.weight(1f).onEnterKey { commitRename() },
            )
            IconButton(onClick = { commitRename() }, enabled = editText.isNotBlank()) {
                Icon(Icons.Outlined.Check, contentDescription = "Save rename")
            }
            IconButton(onClick = { editing = false; editText = tag }) {
                Icon(Icons.Outlined.Close, contentDescription = "Cancel rename")
            }
        } else {
            Text(
                text = tag,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { editing = true; editText = tag }) {
                Icon(Icons.Outlined.Edit, contentDescription = "Rename $tag")
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = "Delete $tag",
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

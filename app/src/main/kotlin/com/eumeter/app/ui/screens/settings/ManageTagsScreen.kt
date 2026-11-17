package com.eumeter.app.ui.screens.settings

import com.eumeter.ui.files.EuLabel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Standalone destination (Settings → Tags). The Manage hub embeds [TagsManageContent] directly. */
@Composable
fun ManageTagsScreen(onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier          = Modifier.padding(end = 8.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Text(
                text     = "Manage tags",
                style    = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
        }
        HorizontalDivider()
        TagsManageContent()
    }
}

/**
 * The tag manager itself — a prominent, labelled "New tag" button (never a
 * bare header icon that can vanish against the background), the inline add
 * row, and the rename/delete list. Shared between the standalone screen and
 * the Manage hub's Tags tab.
 */
@Composable
fun TagsManageContent(viewModel: ManageTagsViewModel = hiltViewModel()) {
    val tags by viewModel.tags.collectAsStateWithLifecycle()

    var showAddRow    by remember { mutableStateOf(false) }
    var newTagText    by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<String?>(null) }

    fun commitAdd() {
        val trimmed = newTagText.trim()
        if (trimmed.isNotEmpty()) viewModel.addTag(trimmed)
        newTagText = ""
        showAddRow = false
    }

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
                modifier          = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                OutlinedTextField(
                    value           = newTagText,
                    onValueChange   = { newTagText = it },
                    placeholder     = { Text("Tag name") },
                    singleLine      = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { commitAdd() }),
                    modifier        = Modifier.weight(1f),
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
                modifier         = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text      = "No tags yet.\nCreate your first with the New tag button.",
                    style     = MaterialTheme.typography.bodyMedium,
                    color     = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                items(tags, key = { it }) { tag ->
                    TagListItem(
                        tag      = tag,
                        onRename = { newName -> viewModel.renameTag(tag, newName) },
                        onDelete = { pendingDelete = tag },
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    pendingDelete?.let { tag ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title            = { Text("Delete \"$tag\"?") },
            text             = { Text("This tag will be removed from the tag list. Existing notes and metrics that use it will retain the tag text.") },
            confirmButton    = {
                TextButton(onClick = { viewModel.deleteTag(tag); pendingDelete = null }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            },
            dismissButton    = {
                TextButton(onClick = { pendingDelete = null }) { EuLabel("Cancel") }
            },
        )
    }
}

@Composable
private fun TagListItem(
    tag     : String,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var editing  by remember(tag) { mutableStateOf(false) }
    var editText by remember(tag) { mutableStateOf(tag) }

    fun commitRename() {
        val trimmed = editText.trim()
        if (trimmed.isNotEmpty() && trimmed != tag) onRename(trimmed)
        editing = false
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier          = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
    ) {
        if (editing) {
            OutlinedTextField(
                value           = editText,
                onValueChange   = { editText = it },
                singleLine      = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commitRename() }),
                modifier        = Modifier.weight(1f),
            )
            IconButton(onClick = { commitRename() }, enabled = editText.isNotBlank()) {
                Icon(Icons.Outlined.Check, contentDescription = "Save rename")
            }
            IconButton(onClick = { editing = false; editText = tag }) {
                Icon(Icons.Outlined.Close, contentDescription = "Cancel rename")
            }
        } else {
            Text(
                text     = tag,
                style    = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { editing = true; editText = tag }) {
                Icon(Icons.Outlined.Edit, contentDescription = "Rename $tag")
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector        = Icons.Outlined.Delete,
                    contentDescription = "Delete $tag",
                    tint               = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

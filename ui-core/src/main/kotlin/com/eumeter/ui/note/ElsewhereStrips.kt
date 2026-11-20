package com.eumeter.ui.note

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel

/*
 * The quiet strips of docs/SESSIONS_ACROSS_DEVICES.md, one source for the
 * phone's NoteEditorScreen, the desktop's StandingEditor and both room
 * banners. Text buttons only (FAMILY_UI §10: nothing here is a big act),
 * the calm surface the merge offer already uses — two devices at work is
 * the normal shape of the app, not a warning.
 */

/**
 * Asked once when opening a note another device is working on in its
 * session. [syncing]: "Sync first" was pressed and is under way — the
 * editor stays usable; whatever arrives merges three-way.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NoteElsewhereStrip(
    text: String,
    syncing: Boolean,
    onSyncFirst: (() -> Unit)?,
    onOpenHere: () -> Unit,
    onNewPage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 2.dp)) {
            Text(
                if (syncing) "$text · syncing…" else text,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                if (onSyncFirst != null) TextButton(onClick = onSyncFirst, enabled = !syncing) { EuLabel("Sync first") }
                TextButton(onClick = onOpenHere) { EuLabel("Write here, merge later") }
                TextButton(onClick = onNewPage) { EuLabel("New page, joined to it") }
            }
        }
    }
}

/**
 * A note and its joined pages, shown together. On the ORIGINAL: one line
 * per page with Open and Merge in. On a PAGE: what it is joined to, and
 * Open (Merge in lives with the original, where the words land).
 */
@Composable
fun JoinedPagesStrip(
    joinedToName: String?,
    onOpenOriginal: (() -> Unit)?,
    /** (uid, name) of the pages joined to this note. */
    pages: List<Pair<String, String>>,
    onOpenPage: (String) -> Unit,
    onMergeIn: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (joinedToName == null && pages.isEmpty()) return
    Column(modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        if (joinedToName != null) androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Joined to “$joinedToName”",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (onOpenOriginal != null) TextButton(onClick = onOpenOriginal) { EuLabel("Open") }
        }
        pages.forEach { (uid, name) ->
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Joined page “$name”",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                TextButton(onClick = { onOpenPage(uid) }) { EuLabel("Open") }
                TextButton(onClick = { onMergeIn(uid) }) { EuLabel("Merge in") }
            }
        }
    }
}

/**
 * Under a room banner whose session runs elsewhere: "Last synced 3 min ago
 * · Sync now" when this device's picture is old, and "Join on this
 * device" when the session is the person's own. Nothing at all otherwise.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SessionElsewhereRow(
    gap: String?,
    onSyncNow: (() -> Unit)?,
    joinLabel: String,
    onJoin: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    if (gap == null && onJoin == null) return
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        if (gap != null) {
            Text(
                gap,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterVertically).padding(start = 8.dp),
            )
            if (onSyncNow != null) TextButton(onClick = onSyncNow) { EuLabel("Sync now") }
        }
        if (onJoin != null) TextButton(onClick = onJoin) { EuLabel(joinLabel) }
    }
}

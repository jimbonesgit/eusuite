package com.eumeter.ui.room

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuFoldHeader
import com.eumeter.look.EuLabel

/**
 * A DELETED ROOM, as Manage › Rooms lists it (phone and desktop): a deleted
 * room keeps its content tied to it (Jim, 2026-12-14: "tied to dead room
 * and restorable"), so the row says what it still holds, in plain figures,
 * and offers the one thing to do with it: Restore.
 */
data class DeletedRoom(
    val uid: String,
    val name: String,
    val tiles: Int,
    val entries: Int,
    val notes: Int,
    val sessions: Int,
    /** It was shared (hosted or joined) when it was deleted: it comes back unshared. */
    val wasShared: Boolean = false,
    /** The room it sat inside, named, when there is one. */
    val insideName: String? = null,
    /** False when the figures could not be read (the desktop: the room's folder is not on this computer). */
    val figuresKnown: Boolean = true,
)

object DeletedRooms {
    private fun n(count: Int, one: String, many: String) = "%,d %s".format(count, if (count == 1) one else many)

    /** "3 tiles · 120 entries · 2 notes · 5 sessions"; a room that holds nothing says so. */
    fun heldLine(r: DeletedRoom): String {
        if (!r.figuresKnown) return "Its folder is not here"
        val parts = listOfNotNull(
            n(r.tiles, "tile", "tiles").takeIf { r.tiles > 0 },
            n(r.entries, "entry", "entries").takeIf { r.entries > 0 },
            n(r.notes, "note", "notes").takeIf { r.notes > 0 },
            n(r.sessions, "session", "sessions").takeIf { r.sessions > 0 },
        )
        return if (parts.isEmpty()) "Nothing was recorded in it" else parts.joinToString(" · ")
    }

    const val SHARED_LINE = "It was shared: it comes back unshared, yours alone until you share or join again."
}

/**
 * The quiet fold at the foot of the rooms list. Nothing is drawn when no
 * room is deleted; closed until opened; one tonal action per row.
 */
@Composable
fun DeletedRoomsFold(rooms: List<DeletedRoom>, onRestore: (DeletedRoom) -> Unit, modifier: Modifier = Modifier) {
    if (rooms.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        EuFoldHeader(title = "Deleted rooms", count = rooms.size, isOpen = open, onToggle = { open = !open })
        if (!open) return@Column
        Text(
            "A deleted room keeps what was recorded in it, apart from everything else. Restore puts its door back, with its inside as it was.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        rooms.forEach { r ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        r.name.ifBlank { "Room" },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    r.insideName?.takeIf { it.isNotBlank() }?.let {
                        Text("Inside “$it”", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(DeletedRooms.heldLine(r), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (r.wasShared) {
                        Text(DeletedRooms.SHARED_LINE, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                FilledTonalButton(onClick = { onRestore(r) }) { EuLabel("Restore") }
            }
        }
    }
}

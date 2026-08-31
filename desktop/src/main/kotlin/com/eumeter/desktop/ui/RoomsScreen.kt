package com.eumeter.desktop.ui

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Rooms — full desktop support (SYNC_ENGINE_SPEC.md §10): every room folder
 * is the room's own record, and opening one turns the data tabs into that
 * room's workspace (record pulses, notes, standing-note edits INTO the
 * room). Two sections: this record's own rooms (folders under rooms/), and
 * shared rooms JOINED from elsewhere (any folder a transport put on disk —
 * a synced share, a eusync mirror, a Syncthing folder).
 */
@Composable
fun RoomsScreen(
    store: DesktopStore,
    openPath: String?,
    onOpenRoom: (File, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var linkError by remember { mutableStateOf<String?>(null) }
    var linkedDirs by remember { mutableStateOf(Prefs.linkedRoomDirs()) }
    var showCreate by remember { mutableStateOf(false) }
    // (folder, room uid, current name) while a rename dialog is open.
    var renaming by remember { mutableStateOf<Triple<File, String, String>?>(null) }

    // Creating a room on desktop (parity with the phone's create flow, name
    // first): one definition row in the MAIN record — the phone ingests it
    // and derives the door — plus the room's own folder seeded with the SAME
    // row, so the folder is self-contained from its first second.
    fun createRoom(rawName: String) {
        val name = rawName.trim().ifBlank { return }
        val row = store.newRow(T.ROOMS) {
            put("name", name)
            put("config", "{}")
            put("createdAt", System.currentTimeMillis())
            put("isArchived", false)
        }
        val roomsRoot = File(store.folder, "rooms").apply { mkdirs() }
        val base = name.replace(Regex("[\\/:*?\"<>|]"), " ")
            .replace(Regex("\\s+"), " ").trim().ifBlank { "room" }
        var dir = File(roomsRoot, base)
        if (dir.exists() && roomRecordUidOf(dir) != null &&
            roomRecordUidOf(dir) != row.optString("uid")
        ) {
            dir = File(roomsRoot, "$base-${row.optLong("id")}")
        }
        dir.mkdirs()
        val record = File(dir, "data.json")
        if (!record.exists()) {
            record.writeText(
                JSONObject().apply {
                    put("version", 2)
                    put("kind", "eumeter-room-data")
                    put("rooms", org.json.JSONArray().put(JSONObject(row.toString())))
                }.toString(2),
            )
        }
        onOpenRoom(dir, dir.name)
    }

    /**
     * Rename a room.
     *
     * The name lives in TWO records — the main one (where the door panel
     * reads it) and the room's own folder (the sole record of the room). Both
     * are updated, and the FOLDER IS NOT RENAMED: the folder path is what
     * every other device's link points at, and moving it would break their
     * link to a room that merely changed its label.
     */
    fun renameRoom(dir: File, uid: String, rawName: String) {
        val name = rawName.trim().ifBlank { return }
        store.rows(T.ROOMS).firstOrNull { it.strOrNull("uid") == uid }?.let {
            store.editRow(T.ROOMS, uid) { put("name", name) }
        }
        // The room's own record is authoritative for anyone who only has the
        // room folder, so it has to carry the new name too.
        val roomStore = DesktopStore(dir, store.writerId, store.deviceName, roomMode = true)
        roomStore.load()
        roomStore.roomUid = uid
        if (roomStore.row(T.ROOMS, uid) != null) {
            roomStore.editRow(T.ROOMS, uid) { put("name", name) }
        }
    }

    // Tombstoned rooms' folders stay frozen and are never offered.
    val deadUids = store.rows(T.ROOMS).filter { !it.isLive }
        .mapNotNull { it.strOrNull("uid") }.toSet()

    fun roomRecordUid(dir: File): String? = roomRecordUidOf(dir)

    // Rooms CONTAIN rooms (rooms/A/rooms/B), so the list walks the tree and
    // shows the nesting: a child sits under its parent, labelled with where
    // it lives. Being in the parent means reaching the child, so hiding the
    // nesting would hide who can see what.
    fun collectRooms(
        dir: File,
        prefix: String,
        depth: Int,
        out: MutableList<Triple<File, String, String>>,
    ) {
        if (depth > 8) return
        (dir.listFiles() ?: emptyArray()).filter { it.isDirectory }
            .sortedBy { it.name.lowercase() }
            .forEach { d ->
                val path = if (prefix.isEmpty()) d.name else "$prefix/${d.name}"
                roomRecordUid(d)?.let { uid -> out += Triple(d, path, uid) }
                File(d, "rooms").takeIf { it.isDirectory }
                    ?.let { collectRooms(it, path, depth + 1, out) }
            }
    }
    val ownRooms: List<Triple<File, String, String>> =
        mutableListOf<Triple<File, String, String>>()
            .also { collectRooms(File(store.folder, "rooms"), "", 1, it) }
            .filter { (_, _, uid) -> uid !in deadUids }

    val linked = linkedDirs.map { File(it) }

    ScrollableList(Modifier.fillMaxSize().padding(16.dp)) {
        item {
            Text("Your rooms", style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary)
            Text(
                "Each room's folder is its own complete record — open one and the " +
                    "Log / notes / metrics / pulse tabs record into it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.padding(2.dp))
            Button(onClick = { showCreate = true }) { Text("New room\u2026") }
            Spacer(Modifier.padding(4.dp))
        }
        if (ownRooms.isEmpty()) {
            item {
                Text(
                    "No room folders yet — they appear under rooms/ after a sync " +
                        "run on any device that has rooms.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(ownRooms, key = { it.first.absolutePath }) { (dir, path, uid) ->
            val leaf = path.substringAfterLast('/')
            val parent = path.substringBeforeLast('/', "")
            val roomName = store.rows(T.ROOMS)
                .firstOrNull { it.strOrNull("uid") == uid }?.optString("name")
                ?.takeIf { it.isNotBlank() } ?: leaf
            RoomRow(
                name = roomName,
                subtitle = listOfNotNull(
                    parent.takeIf { it.isNotEmpty() }?.let { "inside $it — shared with it" },
                    // The folder keeps its original name after a rename, and
                    // it is what other devices link to — so say so rather than
                    // leaving the two looking inconsistent.
                    "folder: $leaf".takeIf { roomName != leaf },
                ).joinToString(" · ").takeIf { it.isNotEmpty() },
                isOpen = dir.absolutePath == openPath,
                onOpen = { onOpenRoom(dir, roomName) },
                onRename = { renaming = Triple(dir, uid, roomName) },
            )
        }

        item {
            Spacer(Modifier.padding(8.dp))
            Text("Shared rooms joined from elsewhere",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary)
            Text(
                "Link any room folder a transport put on this machine — a share " +
                    "synced by Drive/Syncthing, or a eusync mirror.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.padding(2.dp))
            Button(onClick = {
                scope.launch {
                    val picked = withContext(Dispatchers.IO) { pickFolderNative() } ?: return@launch
                    val dir = File(picked)
                    if (roomRecordUid(dir) == null) {
                        linkError = "That folder doesn't hold a room record (data.json of " +
                            "kind eumeter-room-data)."
                    } else {
                        linkError = null
                        Prefs.addLinkedRoomDir(dir.absolutePath)
                        linkedDirs = Prefs.linkedRoomDirs()
                    }
                }
            }) { Text("Link a shared room folder…") }
            linkError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.padding(2.dp))
        }
        items(linked, key = { "linked:" + it.absolutePath }) { dir ->
            RoomRow(
                name = dir.name,
                subtitle = dir.absolutePath,
                isOpen = dir.absolutePath == openPath,
                onOpen = {
                    if (roomRecordUid(dir) != null) onOpenRoom(dir, dir.name)
                    else linkError = "That folder is gone or no longer holds a room record."
                },
                onUnlink = {
                    Prefs.removeLinkedRoomDir(dir.absolutePath)
                    linkedDirs = Prefs.linkedRoomDirs()
                },
            )
        }
    }
    renaming?.let { (dir, uid, current) ->
        var name by remember(uid) { mutableStateOf(current) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename room") },
            text = {
                Column(
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    androidx.compose.material3.OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        label = { Text("Room name") },
                    )
                    Spacer(Modifier.padding(4.dp))
                    Text(
                        "The folder keeps its current name — other devices link to " +
                            "that path, and moving it would break their link.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { renameRoom(dir, uid, name); renaming = null },
                    enabled = name.isNotBlank() && name.trim() != current,
                ) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { renaming = null }) { Text("Cancel") }
            },
        )
    }

    if (showCreate) {
        var name by remember { mutableStateOf("") }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("New room") },
            text = {
                Column(
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        "Name it here; colours, surveys and capture scopes are edited " +
                            "on the phone (room settings) for now. The room appears on " +
                            "your phone's home screen after its next sync.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.padding(4.dp))
                    androidx.compose.material3.OutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text("Room name") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showCreate = false
                    createRoom(name)
                }) { Text("Create & enter") }
            },
            dismissButton = {
                TextButton(onClick = { showCreate = false }) { Text("Cancel") }
            },
        )
    }
}

/**
 * The folder holding the room whose record uid is [roomUid], if this install
 * can reach it. Door panels on the home grid resolve their room this way:
 * the grid knows a room by uid, but entering one means opening its FOLDER,
 * which is the sole machine record of that room.
 *
 * Searches the record's own rooms/ tree plus any explicitly linked
 * directories, mirroring what the Rooms tab lists.
 */
fun roomFolderFor(store: DesktopStore, roomUid: String): File? {
    if (roomUid.isBlank()) return null
    fun walk(dir: File, depth: Int): File? {
        if (depth > 4 || !dir.isDirectory) return null
        if (roomRecordUidOf(dir) == roomUid) return dir
        val nested = File(dir, "rooms").takeIf { it.isDirectory } ?: return null
        return (nested.listFiles() ?: emptyArray()).filter { it.isDirectory }
            .firstNotNullOfOrNull { walk(it, depth + 1) }
    }
    val root = File(store.folder, "rooms")
    (root.listFiles() ?: emptyArray()).filter { it.isDirectory }
        .firstNotNullOfOrNull { walk(it, 1) }
        ?.let { return it }
    return Prefs.linkedRoomDirs()
        .map { File(it) }
        .firstNotNullOfOrNull { walk(it, 1) }
}

private fun roomRecordUidOf(dir: File): String? = runCatching {
    JSONObject(File(dir, "data.json").readText())
        .takeIf { it.optString("kind") == "eumeter-room-data" }
        ?.optJSONArray("rooms")?.optJSONObject(0)?.optString("uid")
        ?.takeIf { it.isNotBlank() }
}.getOrNull()

@Composable
private fun RoomRow(
    name: String,
    subtitle: String?,
    isOpen: Boolean,
    onOpen: () -> Unit,
    onUnlink: (() -> Unit)? = null,
    onRename: (() -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .clickable(onClick = onOpen).handCursor(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface)
                subtitle?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (isOpen) {
                Text("open", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
            }
            onRename?.let {
                TextButton(onClick = it) { Text("Rename") }
            }
            TextButton(onClick = onOpen) { Text(if (isOpen) "Re-enter" else "Enter") }
            onUnlink?.let {
                TextButton(onClick = it) {
                    Text("Unlink", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

package com.eumeter.desktop.ui

import com.eumeter.look.EuLabel
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.compose.material3.FilledTonalButton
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
import com.eumeter.look.EuShapes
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
        if (com.eumeter.common.RoomNames.taken(name, null, null, com.eumeter.desktop.store.RoomOps.named(store)) != null) return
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
    //
    // ORDER: where the rooms' doors stand on home — each room after the room
    // it is inside, then page, row, column; doorless rooms last, by name —
    // never the folders' A–Z (Jim: navigation is never alphabetical by
    // default). The order is ui-core's roomsInDoorOrder, the phone's
    // Manage › Rooms order; RoomDoors only reads where the doors stand.
    class Found(val dir: File, val path: String, val uid: String, val parentUid: String?)
    val roomUidById = com.eumeter.desktop.store.RoomDoors.roomUidById(store)
    val doors = com.eumeter.desktop.store.RoomDoors.spotsIn(
        com.eumeter.desktop.store.RoomDoors.mainLayout(store), null, roomUidById,
    ).toMutableList()
    fun collectRooms(
        dir: File,
        prefix: String,
        parentUid: String?,
        depth: Int,
        out: MutableList<Found>,
    ) {
        if (depth > 8) return
        (dir.listFiles() ?: emptyArray()).filter { it.isDirectory }
            .forEach { d ->
                val path = if (prefix.isEmpty()) d.name else "$prefix/${d.name}"
                // One parse per folder: the room's uid, and the doors on its
                // own home (where the rooms inside it stand).
                val record = runCatching { JSONObject(File(d, "data.json").readText()) }.getOrNull()
                    ?.takeIf { it.optString("kind") == "eumeter-room-data" }
                val uid = record?.optJSONArray("rooms")?.optJSONObject(0)?.optString("uid")
                    ?.takeIf { it.isNotBlank() }
                if (record != null && uid != null) {
                    out += Found(d, path, uid, parentUid)
                    doors += com.eumeter.desktop.store.RoomDoors.spotsInRoomRecord(
                        record, uid, store.writerId, roomUidById,
                    )
                }
                File(d, "rooms").takeIf { it.isDirectory }
                    ?.let { collectRooms(it, path, uid ?: parentUid, depth + 1, out) }
            }
    }
    val roomRows = store.rows(T.ROOMS)
    val ownRooms: List<Triple<File, String, String>> =
        mutableListOf<Found>()
            .also { collectRooms(File(store.folder, "rooms"), "", null, 1, it) }
            .filter { it.uid !in deadUids }
            .let { found ->
                com.eumeter.ui.room.roomsInDoorOrder(
                    rooms = found,
                    keyOf = { it.uid },
                    parentOf = { it.parentUid },
                    nameOf = { f ->
                        roomRows.firstOrNull { it.strOrNull("uid") == f.uid }
                            ?.optString("name")?.takeIf { it.isNotBlank() }
                            ?: f.path.substringAfterLast('/')
                    },
                    doors = doors,
                )
            }
            .map { (f, _) -> Triple(f.dir, f.path, f.uid) }

    val linked = linkedDirs.map { File(it) }
    var deletedTick by remember { mutableStateOf(0) }
    val deletedRooms = remember(deadUids, deletedTick) { RoomOpsAlias.deletedRooms(store) }

    ScrollableList(Modifier.fillMaxSize().padding(16.dp)) {
        item {
            Text("Your rooms", style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary)
            Text(
                "Each room's folder is its own complete record: open one and the " +
                    "Log / notes / metrics / pulse tabs record into it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.padding(2.dp))
            FilledTonalButton(onClick = { showCreate = true }) { EuLabel("New room\u2026") }
            Spacer(Modifier.padding(4.dp))
        }
        if (ownRooms.isEmpty()) {
            item {
                Text(
                    "No room folders yet: they appear under rooms/ after a sync " +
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
                    parent.takeIf { it.isNotEmpty() }?.let { "inside $it, shared with it" },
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

        if (deletedRooms.isNotEmpty()) item {
            // DELETED ROOMS: each still holds what was recorded in it; Restore
            // brings it back. The phone's own fold (ui-core DeletedRoomsFold).
            Spacer(Modifier.padding(4.dp))
            com.eumeter.ui.room.DeletedRoomsFold(deletedRooms, onRestore = { r ->
                val parentUid = store.row(T.ROOMS, r.uid)?.strOrNull("parentRoomUid")
                // A room that sits inside a live room gets its door there; else on home.
                val doorStore = parentUid
                    ?.takeIf { p -> store.row(T.ROOMS, p)?.isLive == true }
                    ?.let { p ->
                        roomFolderFor(store, p)?.let { dir ->
                            DesktopStore(dir, store.writerId, store.deviceName, roomMode = true).also { it.load(); it.roomUid = p }
                        }
                    }
                    ?: store
                RoomOpsAlias.restoreRoom(store, r.uid, doorStore)
                deletedTick++
            })
        }
        item {
            Spacer(Modifier.padding(8.dp))
            Text("Shared rooms joined from elsewhere",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary)
            Text(
                "Link any room folder a transport put on this machine: a share " +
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
            }) { EuLabel("Link a shared room folder…") }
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
        val all = remember(uid) { com.eumeter.desktop.store.RoomOps.named(store) }
        val taken = remember(name) { com.eumeter.common.RoomNames.taken(name, uid, all.firstOrNull { it.uid == uid }?.parent, all, was = current) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename room") },
            text = {
                Column(
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    com.eumeter.look.EuOutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        label = { Text("Room name") },
                        isError = taken != null,
                        supportingText = taken?.let { { Text(com.eumeter.common.RoomNames.words(it)) } },
                    )
                    Spacer(Modifier.padding(4.dp))
                    Text(
                        "The folder keeps its current name: other devices link to " +
                            "that path, and moving it would break their link.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                FilledTonalButton(
                    onClick = { renameRoom(dir, uid, name); renaming = null },
                    enabled = name.isNotBlank() && name.trim() != current && taken == null,
                ) { EuLabel("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { renaming = null }) { EuLabel("Cancel") }
            },
        )
    }

    if (showCreate) {
        // The same dialog the door's gear opens on Home — a room is made with
        // its colour, session rules and capture scopes, as on the phone.
        RoomSettingsDialog(
            store = store,
            room = null,
            onSaved = { showCreate = false },
            onCreated = { uid, dir, name ->
                showCreate = false
                com.eumeter.desktop.store.PanelOps.addDoorForRoom(store, uid, name, null)
                onOpenRoom(dir, name)
            },
            onDismiss = { showCreate = false },
        )
    }
}

private typealias RoomOpsAlias = com.eumeter.desktop.store.RoomOps

/** The folder holding the room whose record uid is [roomUid] — see RoomOps.folderFor. */
fun roomFolderFor(store: DesktopStore, roomUid: String): File? = RoomOpsAlias.folderFor(store, roomUid)

private fun roomRecordUidOf(dir: File): String? = RoomOpsAlias.roomRecordUidOf(dir)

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
        shape = EuShapes.Card,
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
                TextButton(onClick = it) { EuLabel("Rename") }
            }
            TextButton(onClick = onOpen) { EuLabel(if (isOpen) "Re-enter" else "Enter") }
            onUnlink?.let {
                TextButton(onClick = it) {
                    Text("Unlink", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

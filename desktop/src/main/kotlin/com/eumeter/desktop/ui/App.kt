package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StickyNote2
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.formatAt
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.EusyncIdentity
import com.eumeter.desktop.store.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import javax.swing.JFileChooser

/**
 * Directory picker via the DESKTOP'S OWN dialog (zenity on GNOME, kdialog on
 * KDE) — native look, native scaling. Swing's chooser is only the last-resort
 * fallback: its Metal theme ignores system font scaling and looks enormous
 * on scaled displays.
 */
fun pickFolderNative(): String? {
    val candidates = listOf(
        listOf("zenity", "--file-selection", "--directory", "--title=Choose your eumeter folder"),
        listOf("kdialog", "--getexistingdirectory", System.getProperty("user.home") ?: "/"),
    )
    for (cmd in candidates) {
        try {
            val p = ProcessBuilder(cmd).start()
            val out = p.inputStream.bufferedReader().readText().trim()
            val code = p.waitFor()
            if (code == 0 && out.isNotBlank()) return out
            if (code == 1) return null // dialog shown, user cancelled — done
        } catch (_: Exception) {
            // binary not present — try the next candidate
        }
    }
    val chooser = JFileChooser().apply {
        dialogTitle = "Choose your eumeter folder"
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        preferredSize = java.awt.Dimension(820, 540)
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
        chooser.selectedFile.absolutePath
    } else null
}

enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Outlined.GridView),
    LOG("Log", Icons.Outlined.History),
    QUICK_NOTES("Quick notes", Icons.Outlined.StickyNote2),
    STANDING("Standing notes", Icons.Outlined.Description),
    METRICS("Metrics", Icons.Outlined.Checklist),
    PULSE("Pulse", Icons.Outlined.RadioButtonChecked),
    ROOMS("Rooms", Icons.Outlined.MeetingRoom),
    SETTINGS("Settings", Icons.Outlined.Settings),
}

@Composable
fun Root() {
    var folderPath by remember { mutableStateOf(Prefs.folderPath) }
    val folder = folderPath?.let(::File)
    if (folder == null || !folder.isDirectory) {
        FolderPicker(onPicked = { picked ->
            Prefs.folderPath = picked
            folderPath = picked
        })
    } else {
        val store = remember(folderPath) {
            // Names authored in eusync win when newer — identity lives with
            // the carrier now; Prefs stays the fallback editing surface.
            val identUser = com.eumeter.desktop.store.EusyncIdentity.userName()
                ?.takeIf { it.second > Prefs.userNameStamp() }
            val identDev = com.eumeter.desktop.store.EusyncIdentity.deviceName()
                ?.takeIf { it.second > Prefs.deviceNameStamp() }
            DesktopStore(
                folder, Prefs.writerId,
                identDev?.first ?: Prefs.deviceName(),
                identDev?.second ?: Prefs.deviceNameStamp(),
                userUid = Prefs.userUid,
                userName = identUser?.first ?: Prefs.userName(),
                userNameStamp = identUser?.second ?: Prefs.userNameStamp(),
                onUserUidAdopted = { Prefs.setUserUid(it) },
            )
        }
        var loaded by remember(store) { mutableStateOf(false) }
        LaunchedEffect(store) {
            withContext(Dispatchers.IO) { store.load() }
            // eusync may have asked to STOP SHARING a room while we were
            // closed: drop the shared mark so the room is private again.
            // Everything recorded stays; the personal-record opt-in is NOT
            // restored automatically — that is the user's own choice.
            withContext(Dispatchers.IO) {
                runCatching {
                    val names = com.eumeter.desktop.store.EusyncIdentity.takeUnshareRequests()
                    for (n in names) {
                        val room = store.rows("rooms").firstOrNull {
                            it.optString("name").equals(n, true) && it.isLive
                        } ?: continue
                        store.editRow("rooms", room.optString("uid")) {
                            val cfg = runCatching {
                                org.json.JSONObject(optString("config").ifBlank { "{}" })
                            }.getOrDefault(org.json.JSONObject())
                            cfg.remove("sharedLive")
                            put("config", cfg.toString())
                        }
                    }
                }
            }
            store.startWatching()
            loaded = true
        }
        if (!loaded) {
            CenteredMessage("reading your record…")
        } else {
            MainScaffold(store, onRelink = {
                Prefs.folderPath = null
                folderPath = null
            })
        }
    }
}

@Composable
fun CenteredMessage(text: String) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text, style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun FolderPicker(onPicked: (String) -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().padding(48.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("eumeter", style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.primary)
            Text("know thyself", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.padding(16.dp))

            // If eusync already set the record up on this computer, DON'T
            // ask again — offer the answer it already knows. Being made to
            // redo in a file dialog what you just finished next door is the
            // whole complaint.
            val eusyncDir = remember { EusyncIdentity.recordDirFromEusync() }
            if (eusyncDir != null) {
                Text(
                    "eusync is already carrying your record on this computer.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    eusyncDir,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.padding(8.dp))
                Button(onClick = { onPicked(eusyncDir) }) { Text("Use it") }
                Spacer(Modifier.padding(16.dp))
                Text(
                    "Somewhere else instead? Choose a folder below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.padding(8.dp))
            } else {
                Text(
                    "Have a record on your phone (or elsewhere)? Open the eusync app — " +
                        "it brings your record to this computer and points eumeter at it " +
                        "automatically; come back here and you're in.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.padding(8.dp))
                if (java.io.File("/opt/eusync/bin/eusync").exists()) {
                    Button(onClick = {
                        runCatching { ProcessBuilder("/opt/eusync/bin/eusync").start() }
                    }) { Text("Open eusync") }
                    Spacer(Modifier.padding(8.dp))
                }
            }
            Text(
                "Starting fresh here, or your folder already exists on this computer? " +
                    "Choose (or create) it — \u201Ceumeter\u201D in your home folder is a " +
                    "good default.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.padding(8.dp))
            val pickScope = rememberCoroutineScope()
            OutlinedButton(onClick = {
                pickScope.launch {
                    val picked = withContext(Dispatchers.IO) { pickFolderNative() }
                    if (picked != null) onPicked(picked)
                }
            }) { Text("Choose folder") }
        }
    }
}

/** A room opened as a workspace: full parity — the data tabs record into
 *  the room's own store (its folder = its sole record) while Home/Rooms/
 *  Settings stay on the main record. */
class OpenRoomHandle(val name: String, val store: DesktopStore)

@Composable
fun MainScaffold(store: DesktopStore, onRelink: () -> Unit) {
    var tab by remember { mutableStateOf(Tab.HOME) }
    val scope = rememberCoroutineScope()
    val rev by store.revision.collectAsState()
    var openRoom by remember { mutableStateOf<OpenRoomHandle?>(null) }
    // Set when a home panel asks for a specific standing note, so the
    // editor opens on THAT note rather than whatever was last selected.
    var openStandingUid by remember { mutableStateOf<String?>(null) }
    val roomStores = remember { mutableMapOf<String, DesktopStore>() }
    fun openRoomDir(dir: File, name: String) {
        val rs = roomStores.getOrPut(dir.absolutePath) {
            DesktopStore(
                dir, Prefs.writerId, store.deviceName, store.deviceNameStamp,
                userUid = store.userUid, userName = store.userName,
                userNameStamp = store.userNameStamp, roomMode = true,
            ).also { s ->
                s.load()
                s.roomUid = s.rows("rooms").firstOrNull()?.optString("uid") ?: ""
                // "You in this room" (set in eusync): this room's edits are
                // stamped with the room's own name — pseudonym here,
                // identity there. Never touches the main record's name.
                com.eumeter.desktop.store.EusyncIdentity.roomName(s.roomUid, name)
                    ?.let { (n, at) ->
                        s.userName = n
                        s.userNameStamp = maxOf(at, s.userNameStamp)
                    }
                s.startWatching()
            }
        }
        openRoom = OpenRoomHandle(name, rs)
        // A room is a ROOM, not its history. Entering one lands on that
        // room's own home grid — the arrangement its participants made —
        // exactly as walking into it does on the phone. Previously this
        // forced Tab.LOG, so every door opened onto a list of past entries
        // instead of the room itself.
        tab = Tab.HOME
    }

    // ── Keyboard shortcuts ────────────────────────────────────────────────
    // Ctrl+1..8 jump to a tab · Ctrl+PageUp/PageDown cycle tabs ·
    // Ctrl+R / F5 refresh from the folder. Field-level commits (Ctrl+Enter,
    // Ctrl+S) live on their editors.
    androidx.compose.runtime.DisposableEffect(store) {
        val digitKeys = listOf(
            androidx.compose.ui.input.key.Key.One,
            androidx.compose.ui.input.key.Key.Two,
            androidx.compose.ui.input.key.Key.Three,
            androidx.compose.ui.input.key.Key.Four,
            androidx.compose.ui.input.key.Key.Five,
            androidx.compose.ui.input.key.Key.Six,
            androidx.compose.ui.input.key.Key.Seven,
            androidx.compose.ui.input.key.Key.Eight,
        )
        fun refresh() {
            scope.launch { withContext(Dispatchers.IO) { store.load() } }
        }
        Hotkeys.handler = handler@{ e ->
            if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@handler false
            if (e.key == androidx.compose.ui.input.key.Key.F5) {
                refresh(); return@handler true
            }
            if (!e.isCtrlPressed) return@handler false
            val digit = digitKeys.indexOf(e.key)
            when {
                digit in Tab.entries.indices -> { tab = Tab.entries[digit]; true }
                e.key == androidx.compose.ui.input.key.Key.R -> { refresh(); true }
                e.key == androidx.compose.ui.input.key.Key.PageDown -> {
                    tab = Tab.entries[(tab.ordinal + 1) % Tab.entries.size]; true
                }
                e.key == androidx.compose.ui.input.key.Key.PageUp -> {
                    tab = Tab.entries[(tab.ordinal + Tab.entries.size - 1) % Tab.entries.size]; true
                }
                else -> false
            }
        }
        onDispose { Hotkeys.handler = null }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Row(Modifier.fillMaxSize()) {
            NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                Spacer(Modifier.padding(6.dp))
                Tab.entries.forEach { t ->
                    NavigationRailItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        store.folder.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "read ${formatAt(store.lastLoadedAt, null, "HH:mm:ss")}" +
                            (if (store.lastSavedAt > 0) " · saved ${formatAt(store.lastSavedAt, null, "HH:mm:ss")}" else ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (store.uidlessRows > 0) {
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "${store.uidlessRows} pre-sync rows hidden — run a backup on the phone with the current app",
                            style = MaterialTheme.typography.bodySmall,
                            color = WarmError,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = {
                        scope.launch { withContext(Dispatchers.IO) { store.load() } }
                    }) { Icon(Icons.Outlined.Refresh, contentDescription = "Refresh") }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                // Data tabs speak the OPEN ROOM's store when one is active —
                // the room folder is the room's sole record (spec §10);
                // Home/Rooms/Settings always speak the main record.
                // HOME joins the data tabs while a room is open: inside a
                // room, the grid you see is THAT room's interior — the same
                // renderer, reading the room folder's own layout rows.
                val dataTabs =
                    listOf(Tab.HOME, Tab.LOG, Tab.QUICK_NOTES, Tab.STANDING, Tab.METRICS, Tab.PULSE)
                val room = openRoom
                val inRoom = room != null && tab in dataTabs
                val contentStore = if (inRoom) room!!.store else store
                val roomRev = openRoom?.store?.revision?.collectAsState()?.value ?: 0L
                if (inRoom) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Outlined.MeetingRoom, contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "in room: ${room!!.name} — everything on these tabs records here",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.weight(1f))
                        Button(onClick = { openRoom = null }) { Text("Exit room") }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                }
                // weight(1f): the tab content takes the space that is left
                // AFTER the capture strip, rather than filling the window and
                // pushing the strip off the bottom edge.
                Box(Modifier.weight(1f)) {
                // rev is read so every store change recomposes the content.
                Revisioned(rev + roomRev) {
                    when (tab) {
                        Tab.HOME -> LayoutGridScreen(
                            store,
                            roomStore = if (inRoom) room!!.store else null,
                            onEnterRoom = { roomUid, name ->
                                roomFolderFor(contentStore, roomUid)
                                    ?.let { openRoomDir(it, name) }
                            },
                            onOpenNote = { metricUid ->
                                openStandingUid = metricUid
                                tab = Tab.STANDING
                            },
                        )
                        Tab.LOG -> LogScreen(contentStore)
                        Tab.QUICK_NOTES -> QuickNotesScreen(contentStore)
                        Tab.STANDING -> StandingNotesScreen(
                            contentStore,
                            initialUid = openStandingUid,
                            onConsumedInitial = { openStandingUid = null },
                        )
                        Tab.METRICS -> MetricsScreen(contentStore)
                        Tab.PULSE -> PulseScreen(contentStore)
                        Tab.ROOMS -> RoomsScreen(store, openRoom?.store?.folder?.absolutePath) { dir, name -> openRoomDir(dir, name) }
                        Tab.SETTINGS -> SettingsScreen(store, onRelink)
                    }
                }
                }
                // The capture strip lives BELOW the tab content and outside
                // the tab switch, so pulse/hue/word/note are reachable from
                // every screen — the phone's root-level overlay, in the shape
                // a desktop window wants. It records into contentStore, so a
                // capture made inside a room lands in that room.
                CaptureBar(contentStore, roomName = if (inRoom) room?.name else null)
            }
        }
    }
}

@Composable
private fun Revisioned(rev: Long, content: @Composable () -> Unit) {
    // Content depends on the store revision: referencing it here forces
    // recomposition whenever the store changes (edits, watcher reloads).
    @Suppress("UNUSED_EXPRESSION") rev
    content()
}

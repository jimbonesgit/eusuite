package com.eumeter.app.ui.screens.manage

import com.eumeter.look.EuLabel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.RoomEntity
import com.eumeter.ui.room.RoomCodec
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.ui.grid.GRID_COLUMNS
import com.eumeter.app.ui.toPanelBox
import com.eumeter.ui.model.doorRoomId
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class RoomsManageViewModel @Inject constructor(
    private val roomDao: RoomDao,
    private val panelRepository: PanelRepository,
    private val surveyRepository: com.eumeter.app.domain.repository.SurveyRepository,
    private val settings: com.eumeter.app.data.local.SettingsDataStore,
    private val sharedRoomSync: com.eumeter.app.domain.usecase.SharedRoomSyncUseCase,
    private val backupRunner: com.eumeter.app.domain.usecase.BackupRunner,
    private val leaveRoom: com.eumeter.app.domain.usecase.LeaveRoomUseCase,
    private val deadRoomContent: com.eumeter.app.domain.usecase.DeadRoomContentUseCase,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
) : ViewModel() {

    val sharedRoomUids: StateFlow<Set<String>> = settings.sharedRoomUids
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val linkedRooms: StateFlow<List<com.eumeter.app.domain.usecase.SharedRoomSyncUseCase.LinkedRoom>> =
        settings.linkedRooms
            .map { sharedRoomSync.parseLinks(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Marks one of this user's own rooms as shared. Under full separation
     *  EVERY room folder is already a live sync surface — the mark is the
     *  user's own label ("I share this with others"), riding the room row's
     *  config ("sharedLive") so it shows on all their devices and shapes the
     *  delete-confirm's leaving language. Actual sharing is the storage act:
     *  handing someone the folder. */
    fun setRoomShared(room: RoomEntity, shared: Boolean) {
        viewModelScope.launch {
            sharedRoomSync.setShared(room.uid, shared)
            runCatching {
                val cfg = org.json.JSONObject(room.config.ifBlank { "{}" })
                if (shared) {
                    cfg.put("sharedLive", true)
                    // A shared room can never sit in the personal record —
                    // sharing explicitly revokes any earlier opt-in.
                    cfg.remove("personalRecord")
                } else {
                    cfg.remove("sharedLive")
                }
                roomDao.updateRoom(room.copy(config = cfg.toString()))
            }
            if (shared) backupRunner.start("share-room")
        }
    }

    /** Shares one of THIS user's rooms through an arbitrary folder (courier
     *  mirror, Syncthing share, USB stick — any folder a transport carries):
     *  links the room to it, so the next sync run writes the room's record
     *  there and reads others' changes back. The inverse of joining. */
    fun shareRoomToFolder(room: RoomEntity, uri: android.net.Uri) {
        viewModelScope.launch {
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            sharedRoomSync.addLink(
                com.eumeter.app.domain.usecase.SharedRoomSyncUseCase.LinkedRoom(
                    roomUid = room.uid,
                    uri = uri.toString(),
                    joined = true,
                    roomName = room.name,
                    owned = true,
                ),
            )
            // Shared through a folder = shared: the personal-record opt-in is
            // revoked and the shared mark rides the row like "Share live".
            setRoomShared(room, true)
            backupRunner.start("share-folder")
        }
    }

    /** Undoes [shareRoomToFolder]: drops the outward link and the shared
     *  mark. The folder itself is left untouched (file-first: it's storage). */
    fun stopFolderShare(room: RoomEntity) {
        viewModelScope.launch {
            sharedRoomSync.removeLink(room.uid)
            setRoomShared(room, false)
        }
    }

    /** Joins a room someone shared: the picked folder must hold a room
     *  record; the first sync run pulls the room in and derives its door. */
    fun linkSharedRoom(uri: android.net.Uri, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            val cr = appContext.contentResolver
            runCatching {
                cr.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }.onFailure {
                runCatching {
                    cr.takePersistableUriPermission(
                        uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }
            val dir = androidx.documentfile.provider.DocumentFile.fromTreeUri(appContext, uri)
            val dataFile = dir?.listFiles()?.firstOrNull { !it.isDirectory && it.name == "data.json" }
            val parsed = dataFile?.let { f ->
                runCatching {
                    cr.openInputStream(f.uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                }.getOrNull()?.let { t -> runCatching { org.json.JSONObject(t) }.getOrNull() }
            }
            if (parsed == null || parsed.optString("kind") != "eumeter-room-data") {
                onResult("That folder doesn't hold a shared eumeter room (no room record found).")
                return@launch
            }
            val roomRow = parsed.optJSONArray("rooms")?.optJSONObject(0)
            val roomUid = roomRow?.optString("uid")?.takeIf { it.isNotBlank() }
            if (roomUid == null) {
                onResult(
                    "That room's folder isn't shared yet: ask its owner to turn on " +
                        "“Share live” for it first.",
                )
                return@launch
            }
            sharedRoomSync.addLink(
                com.eumeter.app.domain.usecase.SharedRoomSyncUseCase.LinkedRoom(
                    roomUid = roomUid,
                    uri = uri.toString(),
                    roomName = roomRow.optString("name"),
                ),
            )
            backupRunner.start("join-room")
            onResult(null)
        }
    }

    /** Share text with the start survey EMBEDDED — files are self-contained. */
    fun exportRoomText(room: RoomEntity, onText: (String) -> Unit) {
        viewModelScope.launch {
            val surveyJson = runCatching {
                org.json.JSONObject(room.config).optLong("startSurveyId", -1L).takeIf { it > 0 }
            }.getOrNull()
                ?.let { surveyRepository.getSurvey(it) }
                ?.let { com.eumeter.ui.survey.SurveyCodec.encode(it) }
            onText(RoomCodec.encode(room.name, room.config, surveyJson))
        }
    }

    /** Rooms WHERE THEY LIVE, never A–Z (the DAO's order): each after the
     *  room it is inside, in the order their doors stand on the grid —
     *  page, row, column — the doorless (archived ones) after. The same
     *  order the widget choosers use (roomsInDoorOrder). */
    val rooms: StateFlow<List<RoomEntity>> = kotlinx.coroutines.flow.combine(
        roomDao.observeRooms(),
        panelRepository.observePanelsWithMetrics(),
    ) { rooms, panels ->
        val boxes = panels.map { pwm ->
            com.eumeter.app.widget.ChooserPanel(
                id = pwm.panel.id,
                page = pwm.panel.gridPage, row = pwm.panel.gridRow, col = pwm.panel.gridCol,
                roomId = pwm.panel.roomId, drawerUid = pwm.panel.drawerUid,
                doorRoomId = pwm.panel.toPanelBox().doorRoomId,
            )
        }
        val byId = rooms.associateBy { it.id }
        com.eumeter.app.widget.roomsInDoorOrder(
            boxes, rooms.map { com.eumeter.app.widget.ChooserRoom(it.id, it.uid, it.name, it.parentRoomUid) },
        ).mapNotNull { (r, _) -> byId[r.id] }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Unarchive ⇔ back on home (the archive invariant): clearing the flag and
     * re-adding a door panel are one operation, never separate steps.
     */
    fun unarchiveRoom(room: RoomEntity) {
        viewModelScope.launch {
            roomDao.updateRoom(room.copy(isArchived = false))
            addDoorPanel(room.id, room.name)
        }
    }

    /** Imports a shared room DEFINITION (file/text) — creates the room + door. */
    fun importRoom(text: String, onResult: (String?) -> Unit) {
        val portable = com.eumeter.ui.room.RoomCodec.decode(text)
        if (portable == null) {
            onResult("That file doesn't look like a room definition.")
            return
        }
        viewModelScope.launch {
            // An embedded start survey becomes a local survey first.
            val surveyId = portable.startSurveyJson
                ?.let { com.eumeter.ui.survey.SurveyCodec.decode(it) }
                ?.let { surveyRepository.saveSurvey(it) }
            val config = org.json.JSONObject(portable.config)
                .apply { surveyId?.let { put("startSurveyId", it) } }
                .toString()
            val name = com.eumeter.common.RoomNames.free(portable.name, null, null, com.eumeter.app.domain.usecase.RoomSyncSupport.named(roomDao.getAllRoomsForBackup()))
            val id = roomDao.insertRoom(
                RoomEntity(
                    name      = name,
                    config    = config,
                    createdAt = System.currentTimeMillis(),
                )
            )
            addDoorPanel(id, name)
            onResult(null)
        }
    }

    private suspend fun addDoorPanel(roomId: Long, name: String) {
        val homePanels = panelRepository.observePanelsWithMetrics().first()
            .filter { it.panel.roomId == null && it.panel.gridPage == 0 }
        val occupied = buildSet<Pair<Int, Int>> {
            homePanels.forEach { pwm ->
                for (r in 0 until pwm.panel.gridRowSpan)
                    for (c in 0 until pwm.panel.gridColSpan)
                        add((pwm.panel.gridCol + c) to (pwm.panel.gridRow + r))
            }
        }
        var col = 0; var row = 0
        outer@ for (r in 0..999) {
            for (c in 0 until GRID_COLUMNS step 2) {
                if ((c to r) !in occupied && (c + 1 to r) !in occupied &&
                    (c to r + 1) !in occupied && (c + 1 to r + 1) !in occupied
                ) { col = c; row = r; break@outer }
            }
        }
        panelRepository.insertPanel(
            panel = Panel(
                gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2,
                displayConfig = org.json.JSONObject()
                    .put("roomDoorFor", roomId)
                    .put("panelName", name)
                    .toString(),
            ),
            metricIds = emptyList(),
        )
    }

    /** The one delete (LeaveRoomUseCase): door off, room tombstoned, share severed; what is inside stays tied to it. */
    fun deleteRoom(roomId: Long) {
        viewModelScope.launch { leaveRoom(roomId) }
    }

    /**
     * DELETED ROOMS, newest deletion first, each with what it still holds:
     * a deleted room keeps its content tied to it (Jim, 2026-12-14) and
     * Restore brings it back, door and all.
     */
    val deletedRooms: StateFlow<List<com.eumeter.ui.room.DeletedRoom>> = kotlinx.coroutines.flow.combine(
        roomDao.observeAllRooms().map { all -> all.filter { it.deletedAt != null } },
        panelRepository.observePanelsWithMetrics(),
    ) { dead, _ -> dead }
        .map { dead -> if (dead.isEmpty()) emptyList() else deadRoomContent.held(dead) }
        .flowOn(kotlinx.coroutines.Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun restoreRoom(roomUid: String) {
        viewModelScope.launch {
            val room = roomDao.getAllRoomsForBackup().firstOrNull { it.uid == roomUid && it.deletedAt != null } ?: return@launch
            leaveRoom.restore(room.id)
        }
    }
}

/** Manage → Rooms: every room (archived included), with the full action set. A tap on a room shows what is in it ([onSeeRoom]: the room's data). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun RoomsManageContent(
    onSeeRoom: (Long) -> Unit = {},
    viewModel: RoomsManageViewModel = hiltViewModel(),
) {
    val rooms by viewModel.rooms.collectAsStateWithLifecycle()
    val deletedRooms by viewModel.deletedRooms.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val context   = androidx.compose.ui.platform.LocalContext.current
    // eusync is named here only for someone who HAS it (Jim: never brought
    // up unprompted). Without it, "(no eusync)" labels an absence and the
    // line about invite codes points at an app they chose not to have.
    val eusyncHere = androidx.compose.runtime.remember {
        runCatching { context.packageManager.getPackageInfo("com.eumeter.eusync", 0) }.isSuccess
    }
    var importError  by remember { mutableStateOf<String?>(null) }
    var pendingShareText by remember { mutableStateOf<String?>(null) }
    val shareLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val text = pendingShareText
        pendingShareText = null
        if (uri != null && text != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(text) }
            }
        }
    }
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (text == null) importError = "Couldn't read that file."
            else viewModel.importRoom(text) { importError = it }
        }
    }

    val sharedUids by viewModel.sharedRoomUids.collectAsStateWithLifecycle()
    val linked by viewModel.linkedRooms.collectAsStateWithLifecycle()
    var linkError by remember { mutableStateOf<String?>(null) }
    val linkLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) viewModel.linkSharedRoom(uri) { linkError = it }
    }
    var pendingShareRoom by remember { mutableStateOf<RoomEntity?>(null) }
    val shareFolderLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val room = pendingShareRoom
        pendingShareRoom = null
        if (uri != null && room != null) viewModel.shareRoomToFolder(room, uri)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        // A room definition travels as a small file — name, colour, prompts;
        // never any data. Share it, open it on any device or account.
        TextButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
            EuLabel("Import a room file…")
        }
        // A LIVE shared room: someone shared their room's folder with you
        // (cloud share / Syncthing); pick it and the room appears on your
        // home screen, syncing both ways.
        //
        // NAMED FOR ITS MECHANISM. This used to read "Join a shared room
        // (pick its folder)…", which is almost word for word eusync's own
        // "Join a shared room" — two different mechanisms wearing the same
        // name, so the getting-started guide had to carry a paragraph
        // telling people to ignore these buttons (Jim). The guide should
        // not have to disambiguate what the button could just say. There
        // are no invite codes down this path and eusync is not involved:
        // it is a folder somebody put in front of you.
        Button(onClick = { linkLauncher.launch(null) }) {
            EuLabel(if (eusyncHere) "Join a room from a folder (no eusync)…" else "Join a room from a folder…")
        }
        Text(
            if (eusyncHere) "For Syncthing, a USB stick or a folder you manage yourself. " +
                "Rooms shared through eusync are joined in eusync, with an invite code."
            else "For Syncthing, a USB stick or a folder you manage yourself.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        linkError?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        importError?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (rooms.isEmpty()) {
            Spacer(Modifier.height(24.dp))
            Text(
                text  = "No rooms yet.\nCreate one from the home screen (add a tile → Room), or paste a shared room code there.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            com.eumeter.ui.room.DeletedRoomsFold(deletedRooms, onRestore = { viewModel.restoreRoom(it.uid) })
            return@Column
        }
        rooms.forEach { room ->
            var confirmDelete by remember(room.id) { mutableStateOf(false) }
            val isShared = room.uid in sharedUids || runCatching {
                org.json.JSONObject(room.config).optBoolean("sharedLive")
            }.getOrDefault(false)
            val link = linked.firstOrNull { it.roomUid == room.uid }
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                // the name on a line of its own, the buttons under it: beside them it had no width left on a phone, and
                // there was nothing to read or tap (seen 2026-12-29)
                Column(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().clickable { onSeeRoom(room.id) }.padding(vertical = 8.dp)) {
                        Text(
                            text  = room.name,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (room.isArchived) {
                            Text(
                                text  = "Archived: no room door on home",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        // CONTAINMENT, standing: which room holds this one.
                        // Auditing your rooms later, this is the fact that
                        // decides who can reach it.
                        room.parentRoomUid?.takeIf { it.isNotBlank() }?.let { pUid ->
                            val parent = rooms.firstOrNull { it.uid == pUid }
                            Text(
                                text  = parent?.let { "Inside “${it.name}”, shared with it" }
                                    ?: "Inside another room",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (isShared && link == null) {
                            Text(
                                text  = "Shared live: share the folder rooms/${room.name} " +
                                    "from your storage; others join by picking it",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (link != null) {
                            Text(
                                text  = when {
                                    link.owned ->
                                        "Shared through a folder: others sync through it"
                                    link.readOnly ->
                                        "Joined (view-only): your changes stay on this device"
                                    else ->
                                        "Joined from a shared folder, syncing both ways"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        com.eumeter.app.ui.screens.home.HomeViewModel.roomTags(room)?.let { t ->
                            Text(
                                text  = com.eumeter.ui.model.tagsDisplay(t).orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                            )
                        }
                    }
                    androidx.compose.foundation.layout.FlowRow {
                    TextButton(onClick = {
                        viewModel.exportRoomText(room) { text ->
                            pendingShareText = text
                            shareLauncher.launch("${room.name.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim()}.eumeter-room.json")
                        }
                    }) { EuLabel("Share file") }
                    if (link != null && link.owned) {
                        TextButton(onClick = { viewModel.stopFolderShare(room) }) {
                            EuLabel("Stop folder share")
                        }
                    }
                    if (link == null) {
                        TextButton(onClick = { viewModel.setRoomShared(room, !isShared) }) {
                            EuLabel(if (isShared) "Stop sharing" else "Share live")
                        }
                        // Share THROUGH any folder a transport carries — a
                        // courier mirror, a Syncthing share, a USB stick.
                        // Named for the mechanism, not just "via folder":
                        // eusync has its own "Share a room", and the two
                        // being near-homonyms is what the guide had to warn
                        // about. This one has no invite codes.
                        TextButton(onClick = {
                            pendingShareRoom = room
                            shareFolderLauncher.launch(null)
                        }) { EuLabel(if (eusyncHere) "Share to a folder (no eusync)…" else "Share to a folder…") }
                    }
                    if (room.isArchived) {
                        TextButton(onClick = { viewModel.unarchiveRoom(room) }) { EuLabel("Unarchive") }
                    }
                    TextButton(onClick = { confirmDelete = !confirmDelete }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                    }
                }
                if (confirmDelete) {
                    Text(
                        text  = if (isShared || link != null) {
                            "This is a shared room: deleting it here means LEAVING it. " +
                                "What you recorded in it stays with the room on this phone; the room " +
                                "lives on for the others, and nothing new arrives. " +
                                "Deleted rooms, below, brings it back, unshared."
                        } else {
                            "The room goes with everything recorded in it, kept together and apart " +
                                "from the rest. Deleted rooms, below, brings it back."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = { viewModel.deleteRoom(room.id) }) {
                        Text("Delete room", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
                HorizontalDivider(Modifier.padding(top = 6.dp))
            }
        }
        // DELETED ROOMS: each still holds what was recorded in it; Restore brings it back.
        com.eumeter.ui.room.DeletedRoomsFold(deletedRooms, onRestore = { viewModel.restoreRoom(it.uid) })
    }
}

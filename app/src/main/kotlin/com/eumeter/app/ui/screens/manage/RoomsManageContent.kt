package com.eumeter.app.ui.screens.manage

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.eumeter.app.domain.RoomCodec
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.ui.components.grid.GRID_COLUMNS
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class RoomsManageViewModel @Inject constructor(
    private val roomDao: RoomDao,
    private val panelRepository: PanelRepository,
    private val surveyRepository: com.eumeter.app.domain.repository.SurveyRepository,
) : ViewModel() {

    /** Share text with the start survey EMBEDDED — files are self-contained. */
    fun exportRoomText(room: RoomEntity, onText: (String) -> Unit) {
        viewModelScope.launch {
            val surveyJson = runCatching {
                org.json.JSONObject(room.config).optLong("startSurveyId", -1L).takeIf { it > 0 }
            }.getOrNull()
                ?.let { surveyRepository.getSurvey(it) }
                ?.let { com.eumeter.app.domain.SurveyCodec.encode(it) }
            onText(RoomCodec.encode(room.name, room.config, surveyJson))
        }
    }

    val rooms: StateFlow<List<RoomEntity>> = roomDao.observeRooms()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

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
        val portable = com.eumeter.app.domain.RoomCodec.decode(text)
        if (portable == null) {
            onResult("That file doesn't look like a room definition.")
            return
        }
        viewModelScope.launch {
            // An embedded start survey becomes a local survey first.
            val surveyId = portable.startSurveyJson
                ?.let { com.eumeter.app.domain.SurveyCodec.decode(it) }
                ?.let { surveyRepository.saveSurvey(it) }
            val config = org.json.JSONObject(portable.config)
                .apply { surveyId?.let { put("startSurveyId", it) } }
                .toString()
            val id = roomDao.insertRoom(
                RoomEntity(
                    name      = portable.name,
                    config    = config,
                    createdAt = System.currentTimeMillis(),
                )
            )
            addDoorPanel(id, portable.name)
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

    fun deleteRoom(roomId: Long) {
        viewModelScope.launch {
            // Door/interior cleanup mirrors HomeViewModel.deleteRoom; from the
            // manage hub the common case is an already-archived room (no door).
            val allPanels = panelRepository.observePanelsWithMetrics().first()
            allPanels.filter { it.panel.roomId == roomId }
                .forEach { panelRepository.deletePanel(it.panel) }
            allPanels.map { it.panel }.filter { p ->
                runCatching {
                    org.json.JSONObject(p.displayConfig).optLong("roomDoorFor", -1L) == roomId
                }.getOrDefault(false)
            }.forEach { panelRepository.deletePanel(it) }
            roomDao.softDeleteRoom(roomId, System.currentTimeMillis())
        }
    }
}

/** Manage → Rooms: every room (archived included), with the full action set. */
@Composable
fun RoomsManageContent(
    viewModel: RoomsManageViewModel = hiltViewModel(),
) {
    val rooms by viewModel.rooms.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val context   = androidx.compose.ui.platform.LocalContext.current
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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        // A room definition travels as a small file — name, colour, prompts;
        // never any data. Share it, open it on any device or account.
        TextButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
            Text("Import a room file…")
        }
        importError?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (rooms.isEmpty()) {
            Spacer(Modifier.height(24.dp))
            Text(
                text  = "No rooms yet.\nCreate one from the home screen (add a panel → Room), or paste a shared room code there.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        rooms.forEach { room ->
            var confirmDelete by remember(room.id) { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text  = room.name,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (room.isArchived) {
                            Text(
                                text  = "Archived — no door on home",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        com.eumeter.app.ui.screens.home.HomeViewModel.roomTags(room)?.let { t ->
                            Text(
                                text  = t.split(" ").filter { it.isNotBlank() }.joinToString(" ") { "#$it" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                            )
                        }
                    }
                    TextButton(onClick = {
                        viewModel.exportRoomText(room) { text ->
                            pendingShareText = text
                            shareLauncher.launch("${room.name.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim()}.eumeter-room.json")
                        }
                    }) { Text("Share file") }
                    if (room.isArchived) {
                        TextButton(onClick = { viewModel.unarchiveRoom(room) }) { Text("Unarchive") }
                    }
                    TextButton(onClick = { confirmDelete = !confirmDelete }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
                if (confirmDelete) {
                    Text(
                        text  = "Sessions stay in your data; the room and its layout are removed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = { viewModel.deleteRoom(room.id) }) {
                        Text("Delete room permanently", color = MaterialTheme.colorScheme.error)
                    }
                }
                HorizontalDivider(Modifier.padding(top = 6.dp))
            }
        }
    }
}

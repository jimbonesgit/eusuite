package com.eumeter.app.ui.screens.home

import com.eumeter.app.data.local.entity.pauseClosed
import com.eumeter.app.ui.toPanelWithContent
import com.eumeter.ui.organise.*
import com.eumeter.ui.note.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.domain.model.allMetricIds
import com.eumeter.app.domain.usecase.RoomSyncSupport
import com.eumeter.app.domain.usecase.Surface
import com.eumeter.app.domain.usecase.SurfacePlacement
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.RoomEntity
import com.eumeter.app.data.local.entity.RoomSessionEntity
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.ui.survey.Survey
import com.eumeter.ui.survey.SurveyAnswer
import com.eumeter.ui.survey.SurveyResponse
import com.eumeter.app.domain.repository.SurveyRepository
import com.eumeter.app.domain.repository.TagRepository
import com.eumeter.app.domain.usecase.LogMetricEntryUseCase
import com.eumeter.app.domain.usecase.ObservePanelsWithLatestEntriesUseCase
import com.eumeter.app.domain.usecase.ResetMetricsUseCase
import com.eumeter.app.ui.ActiveRoomStore
import com.eumeter.app.ui.EntryUndoStore
import com.eumeter.app.ui.label
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import javax.inject.Inject

sealed class HomeUiState {
    data object Loading : HomeUiState()
    data class  Success(val panels: List<PanelWithMetrics>) : HomeUiState()
    data class  Error(val message: String) : HomeUiState()
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val observePanels: ObservePanelsWithLatestEntriesUseCase,
    private val phoneUseImport: com.eumeter.app.domain.usecase.PhoneUseImportUseCase,
    private val logMetricEntry: LogMetricEntryUseCase,
    private val panelRepository: PanelRepository,
    private val metricRepository: MetricRepository,
    private val entryUndoStore: EntryUndoStore,
    private val archiveNoteUseCase: com.eumeter.app.domain.usecase.ArchiveNoteUseCase,
    private val resetMetrics: ResetMetricsUseCase,
    private val roomDao: RoomDao,
    /** The person's own session in a room (never another person's — view only). */
    private val mySessions: com.eumeter.app.family.MySessions,
    private val drawerDao: com.eumeter.app.data.local.dao.DrawerDao,
    private val metricEntryDao: com.eumeter.app.data.local.dao.MetricEntryDao,
    private val repairCabinets: com.eumeter.app.domain.usecase.RepairCabinetsUseCase,
    private val fileNote: com.eumeter.app.domain.usecase.FileNoteUseCase,
    private val nameScope: com.eumeter.app.domain.usecase.MetricNameScopeUseCase,
    private val looseNotes: com.eumeter.app.domain.usecase.NewLooseNoteUseCase,
    private val drawerAdmin: com.eumeter.app.domain.usecase.DrawerAdminUseCase,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
    val importer: com.eumeter.app.domain.usecase.VaultImporter,
    private val activeRoomStore: ActiveRoomStore,
    private val surveyRepository: SurveyRepository,
    private val alarmEngine: com.eumeter.app.data.time.AlarmEngine,
    private val reminderEngine: com.eumeter.app.data.time.ReminderEngine,
    private val timeSignals: com.eumeter.app.data.time.TimeSignalScheduler,
    private val exactAlarmAskFlag: com.eumeter.app.data.time.ExactAlarmAsk,
    private val tagRepository: TagRepository,
    private val sharedRoomSync: com.eumeter.app.domain.usecase.SharedRoomSyncUseCase,
    private val leaveRoom: com.eumeter.app.domain.usecase.LeaveRoomUseCase,
    private val syncCheck: com.eumeter.app.domain.usecase.SyncCheckUseCase,
    private val settingsDataStore: com.eumeter.app.data.local.SettingsDataStore,
    private val roomLayouts: com.eumeter.app.domain.usecase.RoomLayoutUseCase,
    private val quickPush: com.eumeter.app.domain.usecase.QuickPushUseCase,
    private val backgrounds: com.eumeter.app.data.appearance.BackgroundRepository,
    private val removedPanelsStore: com.eumeter.app.data.local.RemovedPanelsStore,
    private val metricDao: com.eumeter.app.data.local.dao.MetricDao,
    ingestBusyState: com.eumeter.app.domain.usecase.IngestBusy,
    routineStore: com.eumeter.app.data.routine.RoutineStore,
) : ViewModel() {

    /** The record's routines, in the order made — "+ › More › A routine" picks one for a tile. */
    val routines: StateFlow<List<com.eumeter.ui.routine.Routine>> = routineStore.routines

    /** True while a big ingest is rewriting the record. Home says so rather
     *  than drawing panels whose values are about to be replaced — and the
     *  capture paths refuse instead of writing into a moving record
     *  (see IngestBusy, 2026-09-10). */
    val ingestBusy: StateFlow<Boolean> = ingestBusyState.busy

    /** True while the record still writes straight into a cloud folder (the
     *  legacy setup) and the one-shot nudge hasn't been dismissed. The clean
     *  split — eumeter records, eusync carries — is offered ONCE, up front,
     *  with a safe default; afterwards it waits in Settings. */
    val cloudMigrationPrompt: StateFlow<Boolean> = combine(
        settingsDataStore.storageFolderUri,
        settingsDataStore.cloudMigrationPromptDismissed,
    ) { uri, dismissed ->
        !dismissed && uri != null && runCatching {
            android.net.Uri.parse(uri).authority
        }.getOrNull() != "com.android.externalstorage.documents"
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun dismissCloudMigrationPrompt() {
        viewModelScope.launch { settingsDataStore.setCloudMigrationPromptDismissed() }
    }

    // ── Cabinet classic view (FILING_CABINET_SPEC.md §8) ─────────────────
    // The last chosen view is THE view — every drawer opens in it until you
    // switch — and the sort rides with it. Both are device preferences.
    /** HOME AS A LIST (§17.6): a device preference behind the gear, never a home button. */
    val homeListView: StateFlow<Boolean> = settingsDataStore.homeListView
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    fun setHomeListView(list: Boolean) {
        viewModelScope.launch { settingsDataStore.setHomeListView(list) }
    }

    /** The view the cabinet you stand in opens as: its OWN last-used view
     *  when it has one, else the device-wide choice (Jim, 2026-11-06:
     *  toggling one cabinet must not move the others). */
    val cabinetListView: StateFlow<Boolean> = combine(
        settingsDataStore.cabinetListView, settingsDataStore.cabinetViewByUid, activeRoomStore.activeDrawerUid,
    ) { default, byUid, uid -> uid?.let { byUid[it] } ?: default }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun setCabinetListView(list: Boolean) {
        val uid = activeRoomStore.activeDrawerUid.value
        viewModelScope.launch {
            if (uid != null) settingsDataStore.setCabinetListViewFor(uid, list)
            else settingsDataStore.setCabinetListView(list)
        }
    }

    /** (column name, ascending) — see [com.eumeter.ui.cabinet.DrawerSort]. */
    val cabinetSort: StateFlow<Pair<com.eumeter.ui.cabinet.DrawerSort, Boolean>> = settingsDataStore.cabinetSort
        .map { raw ->
            val parts = raw.split(":")
            com.eumeter.ui.cabinet.DrawerSort.fromName(parts.getOrNull(0)) to (parts.getOrNull(1) != "desc")
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.eumeter.ui.cabinet.DrawerSort.NAME to true)

    fun setCabinetSort(sort: com.eumeter.ui.cabinet.DrawerSort, ascending: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setCabinetSort(sort.name + ":" + (if (ascending) "asc" else "desc"))
        }
    }

    /** List-item key → when this device last opened it (the Opened column). */
    val cabinetOpened: StateFlow<Map<String, Long>> = settingsDataStore.cabinetOpened
        .map { com.eumeter.ui.cabinet.OpenedLedger.parse(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** The same ledger with how often each was opened — search puts what you use first (SearchRank). */
    val cabinetUses: StateFlow<Map<String, com.eumeter.ui.cabinet.OpenedLedger.Use>> = settingsDataStore.cabinetOpened
        .map { com.eumeter.ui.cabinet.OpenedLedger.uses(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Records an open for the ledger — a drawer entered, a note or file opened. */
    fun markCabinetOpened(key: String) {
        viewModelScope.launch { settingsDataStore.markCabinetOpened(key) }
    }

    /** panelId → label of the child page the user last had visible on a
     *  compound pager, so edit mode can show WHICH child you came from. */
    private val _compoundViewedChild = MutableStateFlow<Map<Long, String>>(emptyMap())
    val compoundViewedChild: StateFlow<Map<Long, String>> = _compoundViewedChild.asStateFlow()

    fun setCompoundViewedChild(panelId: Long, label: String?) {
        _compoundViewedChild.value =
            if (label == null) _compoundViewedChild.value - panelId
            else _compoundViewedChild.value + (panelId to label)
    }

    /** Inline tag creation from any picker on this screen joins the managed list. */
    fun addTag(name: String) {
        viewModelScope.launch { tagRepository.insert(name) }
    }

    /** Managed tag names — rooms (like everything else) are taggable. */
    val availableTagNames: StateFlow<List<String>> = tagRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    /** Joined shared rooms' uids — the personal-record opt-in is never
     *  offered on a joined room (separation is the trust guarantee). */
    val linkedRoomUids: StateFlow<Set<String>> = sharedRoomSync.linkedRoomUids
        .stateIn(viewModelScope, SharingStarted.Lazily, emptySet())

    private val _uiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    /** All non-archived metrics, for the panel-edit compound picker. */
    val allMetrics: StateFlow<List<Metric>> = metricRepository.observeActive()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    // ── Home pages ──────────────────────────────────────────────────────────────
    // Pages exist implicitly as the distinct Panel.gridPage values (see Panel).
    // currentPage holds the page VALUE being viewed, not a list index.

    // ── Page-edge drop-zone indicator ───────────────────────────────────────
    // null = no panel drag in flight; -1 / +1 = drag hovering the left/right
    // edge; 0 = drag in flight, no edge hovered. Hoisted here so HomeScreen can
    // render the full-screen-height edge bars regardless of which per-page grid
    // instance owns the drag gesture.
    private val _dragEdgeDir = MutableStateFlow<Int?>(null)
    val dragEdgeDir: StateFlow<Int?> = _dragEdgeDir.asStateFlow()
    fun setDragEdgeDir(dir: Int?) { _dragEdgeDir.value = dir }

    init {
        // Empty child panels self-remove: when every metric of a nested panel
        // has been archived/deleted and no nested children remain, the shell is
        // dead weight inside its parent folder — delete it. Spacer panels are
        // exempt (deliberately metric-less). Runs on every panels emission and
        // converges: each deletion triggers a re-emission without that panel.
        //
        // NEVER ON ONE LOOK (Jim's "documents" drawer, 2026-11-09): the
        // observed list is a combine of three table flows, and after a
        // wholesale rebuild (a layout adopted from another device re-inserts
        // every panel) one emission shows the new panels with the OLD joins
        // — every nested panel momentarily "empty". This sweep then deleted
        // the one nested drawer that held its twelve apps directly, the
        // desktop followed the lossy copy back, and it was gone everywhere
        // with no ask and no trace. Now a child must look empty on two
        // consecutive emissions AND be empty in the tables themselves at the
        // moment of deletion (childIsEmptyNow).
        viewModelScope.launch {
            var seenEmpty = emptySet<Long>()
            // REMOVED PANELS (Jim, 2026-11-09: "if one layout had a panel,
            // then it doesn't … show it in removed panels"): every committed
            // state is compared with the one before it — the last one this
            // device saw, even across a process start — and whatever left
            // with content goes on the record's synced shelf (LayoutDiff).
            var prevLayout: org.json.JSONObject? = removedPanelsStore.lastLayout()
            panelRepository.observePanelsWithMetrics().collect { tops ->
                runCatching {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        val live = metricDao.getAllLiveSuspend()
                        val uidOf = live.associate { it.id to it.uid }
                        val nameOf = live.associate { it.uid to it.name }
                        val cur = layoutRowOf(tops, uidOf)
                        prevLayout?.let { prev ->
                            val now = com.eumeter.app.domain.sync.SyncStamp.now()
                            val fresh = com.eumeter.app.domain.sync.LayoutDiff.removed(
                                prev, cur, now, com.eumeter.app.domain.sync.SyncStamp.writerId, "",
                            ) { uid -> nameOf[uid]?.ifBlank { null } }
                            if (fresh.isNotEmpty()) removedPanelsStore.add(fresh)
                        }
                        removedPanelsStore.setLastLayout(cur)
                        prevLayout = cur
                    }
                }
                fun emptyChildren(pwm: PanelWithMetrics): List<PanelWithMetrics> =
                    pwm.childPanels.flatMap { emptyChildren(it) } +
                        pwm.childPanels.filter { child ->
                            child.metrics.isEmpty() && child.childPanels.isEmpty() &&
                                run {
                                    // Shared read-only parse: this collector runs on
                                    // every panels emission, on the main thread.
                                    val cfg = com.eumeter.ui.model.ConfigCache.parse(child.panel.displayConfig)
                                    // Spacers and room doors are deliberately metric-less.
                                    !cfg.optBoolean("spacer", false) && cfg.optLong("roomDoorFor", -1L) <= 0 &&
                                        cfg.optString("drawerDoorFor", "").isBlank() &&
                                        // An empty DRAWER is deliberately empty (DrawerPanel).
                                        !cfg.optBoolean(com.eumeter.ui.model.DrawerPanel.KEY, false)
                                }
                        }
                val empties = tops.flatMap { emptyChildren(it) }
                val ripe = empties.filter { it.panel.id in seenEmpty }
                seenEmpty = empties.map { it.panel.id }.toSet()
                ripe.forEach { empty ->
                    if (panelRepository.childIsEmptyNow(empty.panel.id)) panelRepository.deletePanel(empty.panel)
                }
            }
        }
    }

    val currentPage: StateFlow<Int> = activeRoomStore.currentPage

    init {
        // Surface-change cleanup fires ONLY on real room enter/exit — drop(1)
        // skips the initial value, so returning to the home SCREEN (from the
        // log, manage, create flow…) never resets the viewed page/edit state.
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(
                activeRoomStore.activeRoomId, activeRoomStore.activeDrawerUid,
            ) { r, d -> r to d }
                .drop(1)
                .collect {
                    exitEditMode()
                    activeRoomStore.setPage(0)
                    _dragEdgeDir.value = null
                }
        }
    }

    // ── Rooms ───────────────────────────────────────────────────────────────
    // A room is a separate homescreen entered through a door panel; its panels
    // carry roomId. activeRoomId is the VIEW state (null = main home) — the
    // session lifecycle is independent, so users can leave a room and come
    // back with the session still running (or paused).

    val activeRoomId: StateFlow<Long?> = activeRoomStore.activeRoomId

    // Lazily, NOT WhileSubscribed: home must never cold-compose inside a room
    // with rooms/sessions momentarily empty (see freeze note above).
    val rooms: StateFlow<Map<Long, RoomEntity>> = roomDao.observeRooms()
        .map { list -> list.associateBy { it.id } }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyMap())

    /**
     * Every running session, split per room: the person's own (what this
     * phone acts on) and other people's (shared rooms; view only — Jim,
     * 2026-11-20). Several people may run sessions in one room at once.
     */
    private val roomSessions: StateFlow<com.eumeter.app.family.OwnSessions.RoomSessions> =
        combine(roomDao.observeActiveSessions(), com.eumeter.app.family.OwnSessions.followed, settingsDataStore.knownWriters, rooms) { list, followed, writersJson, roomMap ->
            com.eumeter.app.family.OwnSessions.split(
                appContext, list, roomMap, followed, writersJson,
                runCatching { settingsDataStore.getOrCreateUserUid() }.getOrNull(),
            )
        }.stateIn(viewModelScope, SharingStarted.Lazily, com.eumeter.app.family.OwnSessions.RoomSessions(emptyMap(), emptyMap(), emptyMap(), emptyMap()))

    /** roomId → the person's own active session (running or paused) — never another person's. Drives the banner's controls, door indicators + home strip. */
    val activeSessions: StateFlow<Map<Long, RoomSessionEntity>> =
        roomSessions.map { it.mine }.stateIn(viewModelScope, SharingStarted.Lazily, emptyMap())

    /** roomId → other people's running sessions there, with whose words ("Anna’s"), in display order. View only. */
    val othersSessions: StateFlow<Map<Long, List<Pair<RoomSessionEntity, String?>>>> =
        roomSessions.map { r -> r.others.mapValues { (_, l) -> l.map { it to r.words[it.uid] } } }
            .stateIn(viewModelScope, SharingStarted.Lazily, emptyMap())

    // ── ONE SESSION, EVERY DEVICE (docs/SESSIONS_ACROSS_DEVICES.md) ───────
    /** roomId → whose its active session is, as this phone sees it, and the
     *  quiet words saying so ("on Desktop", "Anna's"); null words = followed here. */
    val sessionWhere: StateFlow<Map<Long, com.eumeter.app.family.OwnSessions.SessionWhere>> =
        combine(activeSessions, com.eumeter.app.family.OwnSessions.followed, settingsDataStore.knownWriters, rooms) { sessions, followed, writersJson, roomMap ->
            com.eumeter.app.family.OwnSessions.describe(
                appContext, sessions, roomMap, followed, writersJson,
                runCatching { settingsDataStore.getOrCreateUserUid() }.getOrNull(),
            )
        }.stateIn(viewModelScope, SharingStarted.Lazily, emptyMap())

    /** "Join on this phone": this phone follows the session running in
     *  [roomId] on another of the person's devices — its Home key and its
     *  room's house rules, as if started here. Never another person's. */
    fun joinSession(roomId: Long) {
        val s = activeSessions.value[roomId] ?: return
        if (sessionWhere.value[roomId]?.whose != com.eumeter.ui.room.SessionsAcross.Whose.MY_OTHER_DEVICE) return
        com.eumeter.app.family.OwnSessions.follow(appContext, s.uid)
    }

    // ── Session gate ────────────────────────────────────────────────────────
    // Inside a room, data only records DURING a session — otherwise the tap
    // becomes a gentle nudge to start one. Outside rooms, never gates.
    private val _sessionNudgeRoomId = MutableStateFlow<Long?>(null)
    val sessionNudgeRoomId: StateFlow<Long?> = _sessionNudgeRoomId.asStateFlow()
    fun dismissSessionNudge() { _sessionNudgeRoomId.value = null }

    /** True when recording is allowed right now; raises the nudge otherwise.
     *  Super-room panels are windows OUT of the room — recording through
     *  them is general recording, so the room's gate has no say. */
    fun sessionGateOk(metricId: Long? = null): Boolean {
        val roomId = activeRoomStore.activeRoomId.value ?: return true
        // the person's OWN session opens the gate; another person's never does (theirs is view only)
        if (activeSessions.value.containsKey(roomId)) return true
        if (metricId != null && !metricInRoom(metricId, roomId)) return true
        // Rooms choose their own discipline: session-required rooms nudge and
        // block; organisation-style rooms record freely (entries simply carry
        // no session link until a session is running).
        val requires = rooms.value[roomId]?.let { roomUsesSessions(it) } ?: true
        if (!requires) return true
        _sessionNudgeRoomId.value = roomId
        return false
    }

    /** Whether [metricId] sits on any panel of [roomId] that is not a
     *  super-room window (children resolve through their compound parent). */
    private fun metricInRoom(metricId: Long, roomId: Long): Boolean {
        val panels = (uiState.value as? HomeUiState.Success)?.panels ?: return true
        fun ownedIn(p: PanelWithMetrics): Boolean {
            val superWindow = runCatching {
                JSONObject(p.panel.displayConfig).optBoolean("superRoom")
            }.getOrDefault(false)
            if (superWindow) return false
            return p.metrics.any { it.id == metricId } || p.childPanels.any { ownedIn(it) }
        }
        return panels.filter { it.panel.roomId == roomId }.any { ownedIn(it) }
    }

    /** Set when opening a room that defines start prompts and has no active session. */
    private val _roomParamsRequest = MutableStateFlow<RoomEntity?>(null)
    val roomParamsRequest: StateFlow<RoomEntity?> = _roomParamsRequest.asStateFlow()

    /** Start-survey flow: the room + its loaded survey, awaiting answers. */
    /** The start survey to show: [initial] refills it with what was
     *  prepared ahead, [preparedAt] says when (null = nothing prepared). */
    data class StartSurveyRequest(
        val room: RoomEntity,
        val survey: Survey,
        val initial: List<SurveyAnswer> = emptyList(),
        val preparedAt: Long? = null,
    )
    private val _startSurveyRequest = MutableStateFlow<StartSurveyRequest?>(null)
    val startSurveyRequest: StateFlow<StartSurveyRequest?> = _startSurveyRequest.asStateFlow()
    fun dismissStartSurvey() { _startSurveyRequest.value = null }

    // ── Start surveys PREPARED AHEAD (Jim, 2026-11-19) ────────────────────
    // On this device only, by room uid; Start turns one into the session's
    // single real response (com.eumeter.ui.room.PreparedStartSurvey).
    private val preparedStore by lazy { PreparedStartSurveyStore(appContext) }
    private val _preparedSurveys =
        MutableStateFlow<Map<String, com.eumeter.ui.room.PreparedStartSurvey>>(emptyMap())
    /** room uid → the start survey filled in ahead there. */
    val preparedSurveys: StateFlow<Map<String, com.eumeter.ui.room.PreparedStartSurvey>> =
        _preparedSurveys.asStateFlow()
    init {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { preparedStore.all() }.getOrNull()?.let { _preparedSurveys.value = it }
        }
    }

    /** Active surveys, for the room-settings start-survey picker. */
    val activeSurveys: StateFlow<List<Survey>> = surveyRepository.observeActiveSurveys()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    /**
     * Entering a room is just WALKING IN — look around, configure, leave.
     * Nothing is recorded until the user explicitly starts a session, so a
     * room never feels like a trap with a clock already running.
     */
    fun setHomeVisible(visible: Boolean) { activeRoomStore.setHomeVisible(visible) }

    fun enterRoomView(roomId: Long) {
        com.eumeter.app.FreezeWatch.note("room-enter $roomId")
        activeRoomStore.enter(roomId)
        // Freshness nudge (SYNC_ENGINE_SPEC.md §10.5): entering a room is a
        // moment other participants' changes matter — same cheap fingerprint
        // check as opening a standing note.
        viewModelScope.launch { syncCheck.request("room-open", priority = true) }
    }

    /** The room of the running session (the newest, when several run; paused ones aren't home). */
    private fun sessionHomeRoomId(): Long? {
        if (!com.eumeter.app.family.OwnSessions.homeToRoom(appContext)) return null
        val live = rooms.value
        // a room deleted, archived or left while its session ran is no place to land
        return com.eumeter.app.family.OwnSessions.forHome(activeSessions.value.values
            .filter { s -> live[s.roomId]?.let { it.deletedAt == null && !it.isArchived } == true })?.roomId
    }

    /**
     * THE HOME KEY WHILE A SESSION RUNS (Jim, 2026-11-18: "even if I was
     * exploring other places in eumeter, then opening other apps, Home would
     * still return to in the room"). True when it took the person there —
     * the room's main page — and the caller should do nothing more.
     * [cameBack]: Home brought eumeter back from elsewhere; already inside
     * the room (a drawer of it, say) then stays where it was, as Home
     * always did on coming back.
     */
    fun homeToSessionRoom(cameBack: Boolean = false): Boolean {
        val roomId = sessionHomeRoomId() ?: return false
        // Coming back while inside a room whose own session runs — this one,
        // or another of several running — stays there: that is the room in use.
        val inside = activeRoomStore.activeRoomId.value
        if (cameBack && inside != null && (inside == roomId ||
                activeSessions.value[inside]?.let { it.pauseStartedAt == null && com.eumeter.app.family.OwnSessions.follows(it) } == true)) return true
        com.eumeter.app.FreezeWatch.note("room-home-session $roomId")
        activeRoomStore.homeToRoom(roomId)
        return true
    }

    init {
        // Home from another app or screen: the session's room, composed or not
        viewModelScope.launch { HomeNudge.cameBack.collect { homeToSessionRoom(cameBack = true) } }
    }

    /** System back inside a room: return to the frame it was entered from. */
    fun backRoomView() {
        com.eumeter.app.FreezeWatch.note("room-back")
        // Leaving a room commits what was recorded in it, whichever way out.
        quickPush.request("room-back")
        activeRoomStore.back()
    }

    /** The home button: out of every room and drawer in one step. Deep in a
     *  cabinet, walking back one door at a time is the only way home
     *  otherwise — and the eumeter button up top is the pulse, not a way out
     *  (Jim). Commits like any other way of leaving a room. */
    fun homeRoomView() {
        com.eumeter.app.FreezeWatch.note("room-home")
        quickPush.request("room-home")
        activeRoomStore.exitToHome()
    }

    fun dismissRoomParams() { _roomParamsRequest.value = null }

    // ── Filing cabinet (FILING_CABINET_SPEC.md) ─────────────────────────────
    // A drawer's interior is a panel surface like a room's; doors enter it,
    // and the back stack walks out the way you came in.

    val activeDrawerUid: StateFlow<String?> = activeRoomStore.activeDrawerUid

    /** Live drawers and cabinets by uid. */
    val drawers: StateFlow<Map<String, com.eumeter.app.data.local.entity.DrawerEntity>> =
        drawerDao.observeLive()
            .map { list -> list.associateBy { it.uid } }
            .stateIn(viewModelScope, SharingStarted.Lazily, emptyMap())

    /** The record's Unsorted cabinet, if it exists — for the gear's "Unsorted
     *  notes" entry (Jim, 2026-11-06). Never made here: Unsorted comes into
     *  being when a loose note is filed, not when someone looks for it. */
    val unsortedUid: StateFlow<String?> = drawers
        .map { m -> m.values.firstOrNull { d -> d.roomUid == null && com.eumeter.app.domain.sync.SyncStamp.isUnsortedUid(d.uid, null) }?.uid }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    /**
     * THE PLACE'S BACKGROUND PICTURE (Jim, 2026-11-06: synced, room
     * specific, cabinets take their room's). The main record and each room
     * have their own, as a file in their folder (BackgroundFormat); a
     * cabinet shows the picture of the place it is housed in, which is why
     * this follows the active ROOM only. Re-read when a picture is chosen
     * here, when eusync pulls files, and after an ingest.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val backgroundPath: StateFlow<String?> = combine(
        combine(activeRoomStore.activeRoomId, backgrounds.tick, com.eumeter.app.domain.SyncEvents.filesTick, com.eumeter.app.domain.SyncEvents.ingestTick) { rid, _, _, _ -> rid },
        settingsDataStore.homeBackgroundPath,
        settingsDataStore.storageFolderUri,
    ) { rid, _, _ -> rid }
        .mapLatest { rid ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { backgrounds.resolve(rid) }.getOrNull()
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Another device may have carried a picture in while eumeter was away. */
    fun refreshBackground() = backgrounds.bump()

    /**
     * Phone use is brought in when home comes to the front (2026-12-08, second pass): it was imported at
     * process start and from settings only, so a phone-use tile could stand hours stale while eumeter lived.
     * The import does nothing unless phone use is on and access is given, and keeps its own 15-minute
     * throttle; no permission, no alarm, no service. The tiles follow the table by themselves.
     */
    fun refreshPhoneUse() { viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { phoneUseImport.run() } } }

    /**
     * Something housed on the active surface with no panel or door on it:
     * a cabinet without its door, a room without one, a metric or note
     * whose panel was taken off (Jim, 2026-11-07). The gear's "No panel
     * here" lists them; the add chooser's picker puts them first.
     */
    data class NoPanelItem(
        val key: String,
        val name: String,
        /** "cabinet", "room", "note", "to-do" or the metric type's name. */
        val kind: String,
        val metricId: Long? = null,
        val drawerUid: String? = null,
        val roomId: Long? = null,
    ) {
        val isNote: Boolean get() = kind == "note" || kind == "to-do"
        val isCabinet: Boolean get() = drawerUid != null
        val isRoom: Boolean get() = roomId != null
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val noPanelHere: StateFlow<List<NoPanelItem>> = combine(
        combine(activeRoomStore.activeRoomId, activeRoomStore.activeDrawerUid) { r, d -> r to d },
        panelRepository.observePanelsWithMetrics(),
        metricRepository.observeActive(),
        drawers,
        rooms,
    ) { (roomId, drawerUid), panels, metrics, drawerMap, roomMap -> Triple(roomId to drawerUid, panels, Triple(metrics, drawerMap, roomMap)) }
        .mapLatest { (surface, panels, rest) ->
            val (roomId, drawerUid) = surface
            val (metrics, drawerMap, roomMap) = rest
            val recordRoomUid = roomId?.let { roomMap[it]?.uid }
            val here = panels.filter { it.panel.roomId == roomId && it.panel.drawerUid == drawerUid }
            val metricIdsHere = HashSet<Long>()
            val cabinetDoorsHere = HashSet<String>()
            val roomDoorsHere = HashSet<Long>()
            fun walk(p: PanelWithMetrics) {
                p.metrics.forEach { metricIdsHere += it.id }
                runCatching { JSONObject(p.panel.displayConfig) }.getOrNull()?.let { o ->
                    o.optString("drawerDoorFor", "").takeIf { it.isNotBlank() }?.let { cabinetDoorsHere += it }
                    o.optLong("roomDoorFor", -1L).takeIf { it > 0 }?.let { roomDoorsHere += it }
                }
                p.childPanels.forEach { walk(it) }
            }
            here.forEach { walk(it) }
            val out = ArrayList<NoPanelItem>()
            // Cabinets housed here, doorless.
            drawerMap.values
                .filter { d -> d.parentUid == drawerUid && (drawerUid != null || d.roomUid == recordRoomUid) }
                .filter { d -> d.uid !in cabinetDoorsHere && !com.eumeter.app.domain.sync.SyncStamp.isUnsortedUid(d.uid, d.roomUid) }
                .sortedBy { it.name.lowercase() }
                .forEach { d -> out += NoPanelItem("cabinet:" + d.uid, d.name, "cabinet", drawerUid = d.uid) }
            // Rooms whose place is this room's home (a room's door lives on home, never in a cabinet).
            if (drawerUid == null) roomMap.values
                .filter { r -> r.deletedAt == null && !r.isArchived && (r.parentRoomUid ?: "").ifBlank { null } == recordRoomUid }
                .filter { r -> r.id !in roomDoorsHere }
                .sortedBy { it.name.lowercase() }
                .forEach { r -> out += NoPanelItem("room:" + r.id, r.name, "room", roomId = r.id) }
            // Metrics and notes housed here (filing: this cabinet, or this record's home).
            val scope = nameScope.snapshot()
            metrics
                // APPS INCLUDED (Jim, 2026-11-09): an app that lost its
                // panel used to be listed nowhere; the repair that put a
                // 2×2 slab on home for it is gone, so this is where it is found.
                .filter { m -> m.inputType != Metric.InputType.SPACER && m.inputType != Metric.InputType.ROOM }
                .filter { m -> m.id !in metricIdsHere }
                .filter { m ->
                    val filed = com.eumeter.app.domain.model.Filing.drawerUidOf(m.config)
                    if (drawerUid != null) filed == drawerUid
                    else filed == null && scope.scopeRoomId(m.id) == roomId
                }
                .sortedBy { it.label().lowercase() }
                .forEach { m ->
                    val kind = when {
                        m.inputType.isNoteLike -> if (m.inputType == Metric.InputType.TODO) "to-do" else "note"
                        m.inputType == Metric.InputType.WIDGET -> "app"
                        else -> m.inputType.displayName
                    }
                    out += NoPanelItem("metric:" + m.id, m.label(), kind, metricId = m.id)
                }
            out
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** "Put here": a panel or door for [item] on the active surface, at the first free cell. */
    fun putHere(item: NoPanelItem) {
        item.metricId?.let { createPanelForMetric(it); return }
        item.drawerUid?.let { addDoor(it); return }
        item.roomId?.let { addRoomDoor(it) }
    }

    /** Archive from the "No panel here" list — the explicit act the removal no longer performs. */
    fun archiveFromNoPanel(metricId: Long) = archiveMetric(metricId)

    /** DELETE from the "No panel here" list (Jim, 2026-11-08), after its
     *  ask: a metric or note goes for good with every entry (Manage's
     *  delete); a cabinet goes the way Manage cabinets deletes one. */
    fun deleteFromNoPanel(item: NoPanelItem) {
        item.metricId?.let { id ->
            viewModelScope.launch {
                settingsDataStore.clearUnpanelled(listOf(id))
                metricRepository.deleteMetric(id)
            }
            return
        }
        item.drawerUid?.let { deleteDrawer(it) }
    }

    /** ARCHIVE from a chooser (Jim, 2026-11-07: "quickly archive them so
     *  not in the way"), after its ask: every panel of it goes with it
     *  (ArchiveNoteUseCase strips them for any metric), the device mark lifts. */
    fun archiveMetric(metricId: Long) {
        viewModelScope.launch {
            settingsDataStore.clearUnpanelled(listOf(metricId))
            archiveNoteUseCase(metricId)
        }
    }

    /** A door to an existing room on the active surface (its door was taken off). */
    fun addRoomDoor(roomId: Long) {
        viewModelScope.launch {
            val room = roomDao.getRoomById(roomId) ?: return@launch
            val page = currentPage.value
            val surface = activeSurface()
            val (c, r) = firstFreeOn(surface, page)
            panelRepository.insertPanel(
                Panel(
                    gridCol = c, gridRow = r, gridColSpan = 2, gridRowSpan = 2,
                    gridPage = page, roomId = surface.roomId, drawerUid = surface.drawerUid,
                    displayConfig = JSONObject().put("roomDoorFor", room.id).put("panelName", room.name).toString(),
                ),
                emptyList(),
            ).also(activeRoomStore::askReveal)   // home brings it into view
        }
    }

    /** Choose (or, with null, remove) the picture of the main record (null) or a room. */
    fun setBackground(roomId: Long?, uri: android.net.Uri?) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { backgrounds.set(roomId, uri) } }
    }

    /** Does this room have a picture — for its settings' Remove button. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun roomHasBackground(roomId: Long): kotlinx.coroutines.flow.Flow<Boolean> =
        combine(backgrounds.tick, com.eumeter.app.domain.SyncEvents.filesTick) { _, _ -> Unit }
            .mapLatest {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { backgrounds.resolve(roomId) }.getOrNull() != null
                }
            }

    fun enterDrawerView(drawerUid: String) {
        markCabinetOpened("drawer:$drawerUid")
        viewModelScope.launch {
            val all = drawerDao.getLive()
            val cabinet = RoomSyncSupport.cabinetOf(drawerUid, all) ?: return@launch
            val roomId = cabinet.roomUid?.let { ru -> roomDao.getAllRoomsForBackup().firstOrNull { it.uid == ru && it.deletedAt == null }?.id }
            activeRoomStore.enterDrawer(drawerUid, roomId)
        }
    }

    /** The surface a new panel lands on right now. */
    private fun activeSurface() = com.eumeter.app.domain.usecase.Surface(
        activeRoomStore.activeRoomId.value, activeRoomStore.activeDrawerUid.value,
    )

    /**
     * The first free colSpan×rowSpan slot on one page of the active surface
     * — where anything ADDED to a surface lands (GridEdit.firstFreeCell,
     * the desktop's PanelOps.freeSlot). It used to be column 0 of a fresh
     * row under everything, so each addition started a band of its own and
     * a cabinet filled as a left-hand column with dead space beside it.
     */
    private suspend fun firstFreeOn(
        surface: com.eumeter.app.domain.usecase.Surface, page: Int,
        colSpan: Int = 2, rowSpan: Int = 2,
    ): Pair<Int, Int> {
        val occupied = com.eumeter.ui.grid.GridEdit.occupiedCells(
            panelRepository.observePanelsWithMetrics().first()
                .filter {
                    it.panel.gridPage == page && it.panel.roomId == surface.roomId &&
                        it.panel.drawerUid == surface.drawerUid && it.panel.parentPanelId == null
                }
                .map { com.eumeter.ui.grid.GridEdit.Box(it.panel.id, it.panel.gridCol, it.panel.gridRow, it.panel.gridColSpan, it.panel.gridRowSpan) },
        )
        return com.eumeter.ui.grid.GridEdit.firstFreeCell(colSpan, rowSpan, occupied)
    }

    /** NEW WIDGET: a WIDGET metric (no data) and its panel on the surface you
     *  are looking at, at the next free spot. */
    fun createWidget(name: String, spec: com.eumeter.ui.widget.WidgetSpec, span: Pair<Int, Int>? = null) {
        viewModelScope.launch {
            val page = currentPage.value
            val surface = activeSurface()
            val metricId = metricRepository.insertMetric(
                Metric(
                    name = name.ifBlank { spec.kind.title },
                    inputType = Metric.InputType.WIDGET,
                    config = spec.toConfig(),
                    createdAt = System.currentTimeMillis(),
                ),
            )
            // Another app's live widget needs room to be itself: the width of
            // the page and three rows, about a launcher's 4×2.
            // One that states its own size (hostedSpan) gets that instead.
            val (cs, rs) = span ?: if (spec.kind == com.eumeter.ui.widget.WidgetKind.HOSTED) com.eumeter.ui.grid.GRID_COLUMNS to 3 else 1 to 1
            val (col, row) = if (cs == 1) firstFreeOn(surface, page) else firstFreeOn(surface, page, cs, rs)
            panelRepository.insertPanel(
                Panel(
                    gridCol = col, gridRow = row, gridColSpan = cs, gridRowSpan = rs,
                    gridPage = page, roomId = surface.roomId, drawerUid = surface.drawerUid,
                ),
                listOf(metricId),
            ).also(activeRoomStore::askReveal)   // home brings it into view
        }
    }

    /**
     * WHAT THE PERSON SAID YES TO IN "Add to your home?" (PinInbox). A pin
     * that names one of the personal record's own alarms, timers or
     * reminders — eutime's "Put on home" — gets THAT METRIC'S OWN TILE on the
     * page being looked at (an alarm one row tall, the others two): the same
     * thing, never a second one, and taking the tile off again leaves it in
     * eutime. Inside a room it stays a link tile like every other pin: a tile
     * of the metric there would move a personal thing into the room.
     */
    fun placePinned(p: com.eumeter.app.widget.PinInbox.Pending) {
        viewModelScope.launch {
            val surface = activeSurface()
            val own = p.metricUid?.takeIf { surface.roomId == null }
                ?.let { metricDao.getByUidLive(it) }
                ?.takeIf { !it.isArchived && it.inputType in setOf(Metric.InputType.ALARM.name, Metric.InputType.TIMER.name, Metric.InputType.REMINDER.name) }
                // a room's own thing stays in its room: never a tile of it on the personal home
                ?.takeIf { nameScope.scopeRoomIdOf(it.id) == null }
            if (own == null) { createWidget(p.name, p.spec, p.span); return@launch }
            settingsDataStore.clearUnpanelled(listOf(own.id))
            val page = currentPage.value
            val rows = if (own.inputType == Metric.InputType.ALARM.name) 1 else 2
            val (col, row) = firstFreeOn(surface, page, 2, rows)
            panelRepository.insertPanel(
                Panel(
                    gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = rows,
                    gridPage = page, roomId = surface.roomId, drawerUid = surface.drawerUid,
                ),
                listOf(own.id),
            ).also(activeRoomStore::askReveal)   // home brings it into view
        }
    }

    /** SEVERAL WIDGETS AT ONCE (the app picker's batch add): one coroutine,
     *  one after another, so each lands on the next free spot rather than
     *  all of them on the same one. */
    fun createWidgets(items: List<Pair<String, com.eumeter.ui.widget.WidgetSpec>>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val page = currentPage.value
            val surface = activeSurface()
            items.forEach { (name, spec) ->
                val metricId = metricRepository.insertMetric(
                    Metric(
                        name = name.ifBlank { spec.kind.title },
                        inputType = Metric.InputType.WIDGET,
                        config = spec.toConfig(),
                        createdAt = System.currentTimeMillis(),
                    ),
                )
                val (col, row) = firstFreeOn(surface, page)
                panelRepository.insertPanel(
                    Panel(
                        gridCol = col, gridRow = row, gridColSpan = 1, gridRowSpan = 1,
                        gridPage = page, roomId = surface.roomId, drawerUid = surface.drawerUid,
                    ),
                    listOf(metricId),
                // The last one made is the one shown: the rest sit just before it.
                ).also(activeRoomStore::askReveal)   // home brings it into view
            }
        }
    }

    /**
     * A TILE FOR EACH NEWLY INSTALLED APP (Jim, 2026-12-27; Settings, off to begin with): while eumeter is the home
     * screen, an app that has come onto the phone gets a one-cell tile in the first free place of the home's last page,
     * unless one stands somewhere already, and the undo chip says so. [apps]: the phone's apps, as the drawer lists them.
     */
    fun tilesForNewApps(apps: List<com.eumeter.app.ui.widgets.LaunchableApp>, isHome: Boolean) {
        viewModelScope.launch {
            if (!settingsDataStore.newAppTiles.first()) return@launch
            val installedAt = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                apps.associate { a -> a.packageName to runCatching { appContext.packageManager.getPackageInfo(a.packageName, 0).firstInstallTime }.getOrDefault(0L) }
            }
            val new = settingsDataStore.takeNewApps(installedAt)
            if (new.isEmpty() || !isHome) return@launch
            val tops = panelRepository.observePanelsWithMetrics().first()
            val tiled = tops.flatMap { it.allMetricIds() }.toSet().mapNotNull { id ->
                metricRepository.getMetricById(id)?.takeIf { it.inputType == Metric.InputType.WIDGET }
                    ?.let { com.eumeter.ui.widget.WidgetSpec.parse(it.config)?.phonePackage }
            }.toSet()
            val page = tops.filter { it.panel.roomId == null && it.panel.drawerUid == null && it.panel.parentPanelId == null }.maxOfOrNull { it.panel.gridPage } ?: 0
            val names = apps.associate { it.packageName to it.label.ifBlank { it.packageName } }
            val apart = new - tiled
            val added = apart.map { pkg ->
                val metricId = metricRepository.insertMetric(
                    Metric(
                        name = names.getValue(pkg), inputType = Metric.InputType.WIDGET,
                        config = com.eumeter.ui.widget.WidgetSpec(com.eumeter.ui.widget.WidgetKind.APP, packageName = pkg).toConfig(),
                        createdAt = System.currentTimeMillis(),
                    ),
                )
                val (col, row) = firstFreeOn(com.eumeter.app.domain.usecase.Surface.HOME, page, 1, 1)
                panelRepository.insertPanel(
                    Panel(gridCol = col, gridRow = row, gridColSpan = 1, gridRowSpan = 1, gridPage = page, roomId = null, drawerUid = null),
                    listOf(metricId),
                )
            }
            if (added.isEmpty()) return@launch
            val what = apart.singleOrNull()?.let { "${names[it]} is" } ?: "${apart.size} new apps are"
            offerUndo(LayoutUndo("$what on the last page. Undo", emptyList(), System.currentTimeMillis(), added = added))
        }
    }

    /** "New drawer" (§17.2): an EMPTY compound panel on the surface you are
     *  looking at, to fill by dropping panels on it. The DrawerPanel flag
     *  keeps it a drawer until it holds two things of its own. */
    fun createDrawerPanel(name: String) {
        viewModelScope.launch {
            val page = currentPage.value
            val surface = activeSurface()
            val (col, row) = firstFreeOn(surface, page)
            panelRepository.insertPanel(
                Panel(
                    gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2,
                    gridPage = page, roomId = surface.roomId, drawerUid = surface.drawerUid,
                    displayConfig = com.eumeter.ui.model.DrawerPanel.config(name.ifBlank { "Drawer" }),
                ),
                emptyList(),
            ).also(activeRoomStore::askReveal)   // home brings it into view
        }
    }

    /** "New drawer" inside a drawer, "New cabinet" on a home surface: the
     *  row, then its door on the surface you are looking at. */
    /** A door on the current surface for a cabinet or drawer that already
     *  exists — the way back in once its door was removed, and the way to
     *  put the default cabinet on home at all. One per surface. */
    fun addDoor(drawerUid: String) {
        viewModelScope.launch {
            val row = drawerDao.getByUid(drawerUid) ?: return@launch
            val page = currentPage.value
            val surface = activeSurface()
            val already = panelRepository.observePanelsWithMetrics().first().any { top ->
                top.panel.roomId == surface.roomId && top.panel.drawerUid == surface.drawerUid &&
                    runCatching { JSONObject(top.panel.displayConfig).optString("drawerDoorFor", "") }
                        .getOrDefault("") == drawerUid
            }
            if (already) return@launch
            val (dc, dr) = firstFreeOn(surface, page)
            panelRepository.insertPanel(
                Panel(
                    gridCol = dc, gridRow = dr, gridColSpan = 2, gridRowSpan = 2,
                    gridPage = page, roomId = surface.roomId, drawerUid = surface.drawerUid,
                    displayConfig = com.eumeter.app.domain.usecase.RepairCabinetsUseCase.doorConfig(row.uid, row.name),
                ),
                emptyList(),
            ).also(activeRoomStore::askReveal)   // home brings it into view
        }
    }

    fun createDrawer(name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            val parentUid = activeRoomStore.activeDrawerUid.value
            val roomId = activeRoomStore.activeRoomId.value
            val roomUid = if (parentUid == null) roomId?.let { roomDao.getRoomById(it)?.uid } else null
            val siblings = drawerDao.getLive().filter {
                it.parentUid == parentUid && (parentUid != null || it.roomUid == roomUid)
            }
            var finalName = trimmed
            var n = 2
            while (siblings.any { it.name.equals(finalName, ignoreCase = true) }) finalName = "$trimmed ·${n++}"
            val id = drawerDao.insert(
                com.eumeter.app.data.local.entity.DrawerEntity(
                    name = finalName, parentUid = parentUid, roomUid = roomUid,
                    createdAt = System.currentTimeMillis(),
                ),
            )
            val row = drawerDao.getById(id) ?: return@launch
            val page = currentPage.value
            val surface = activeSurface()
            val (dc, dr) = firstFreeOn(surface, page)
            panelRepository.insertPanel(
                Panel(
                    gridCol = dc, gridRow = dr, gridColSpan = 2, gridRowSpan = 2,
                    gridPage = page, roomId = surface.roomId, drawerUid = surface.drawerUid,
                    displayConfig = com.eumeter.app.domain.usecase.RepairCabinetsUseCase.doorConfig(row.uid, row.name),
                ),
                emptyList(),
            ).also(activeRoomStore::askReveal)   // home brings it into view
        }
    }

    fun renameDrawer(drawerUid: String, name: String) {
        viewModelScope.launch { drawerAdmin.rename(drawerUid, name) }
    }

    /** Delete a drawer: its notes are archived (history kept), its child
     *  drawers go with it, its doors and interior panels are removed. The
     *  user asked for this explicitly, unlike a door arriving via sync. */
    fun deleteDrawer(drawerUid: String) {
        viewModelScope.launch {
            // One implementation, shared with Settings › Manage cabinets.
            val doomedUids = drawerAdmin.delete(drawerUid)
            if (doomedUids.isEmpty()) return@launch
            if (activeRoomStore.activeDrawerUid.value in doomedUids) {
                com.eumeter.app.FreezeWatch.note("room-exit (drawer deleted)")
                activeRoomStore.exitToHome()
            }
        }
    }

    /** Re-parent a drawer (never a cabinet) and move its door onto the new parent's surface. */
    fun moveDrawer(drawerUid: String, newParentUid: String) {
        viewModelScope.launch {
            val all = drawerDao.getLive()
            val d = all.firstOrNull { it.uid == drawerUid } ?: return@launch
            if (d.parentUid == null || drawerUid == newParentUid) return@launch
            // Never into itself or its own descendant.
            var cur: String? = newParentUid
            var hops = 0
            while (cur != null && hops++ < 32) { if (cur == drawerUid) return@launch; cur = all.firstOrNull { it.uid == cur }?.parentUid }
            val srcCabinet = RoomSyncSupport.cabinetOf(drawerUid, all) ?: return@launch
            val dstCabinet = RoomSyncSupport.cabinetOf(newParentUid, all) ?: return@launch
            if (srcCabinet.roomUid != dstCabinet.roomUid) return@launch // cross-record: not in this build
            drawerDao.update(d.copy(parentUid = newParentUid))
            val roomId = dstCabinet.roomUid?.let { ru -> roomDao.getAllRoomsForBackup().firstOrNull { it.uid == ru }?.id }
            val surface = com.eumeter.app.domain.usecase.Surface(roomId, newParentUid)
            panelRepository.observePanelsWithMetrics().first().forEach { top ->
                val door = runCatching { JSONObject(top.panel.displayConfig).optString("drawerDoorFor", "") }.getOrDefault("")
                if (door == drawerUid) {
                    val (dc, dr) = firstFreeOn(surface, 0, top.panel.gridColSpan, top.panel.gridRowSpan)
                    panelRepository.updatePanel(
                        top.panel.copy(
                            gridCol = dc, gridRow = dr, gridPage = 0,
                            roomId = surface.roomId, drawerUid = surface.drawerUid, parentPanelId = null,
                        ),
                    )
                }
            }
        }
    }

    /**
     * House a thing (any metric type, §17) in a cabinet. Its filing panel
     * moves onto the cabinet's surface; windows in the same record stay;
     * windows in another record are removed (a record is the sole holder
     * of its content). FileNoteUseCase is the one same-record move.
     */
    fun moveNoteToDrawer(metricId: Long, drawerUid: String) {
        viewModelScope.launch {
            val metric = metricRepository.getMetricById(metricId) ?: return@launch
            val all = drawerDao.getLive()
            val dstCabinet = RoomSyncSupport.cabinetOf(drawerUid, all) ?: return@launch
            val ownRoomUid = fileNote.recordRoomUidOf(metricId)
            if (dstCabinet.roomUid != ownRoomUid) {
                // Cross-record: an ownership move (§11) — the note re-homes
                // and the source record's windows cannot stay.
                val dstRoomId = dstCabinet.roomUid?.let { ru -> roomDao.getAllRoomsForBackup().firstOrNull { it.uid == ru && it.deletedAt == null }?.id }
                if (dstCabinet.roomUid != null && dstRoomId == null) return@launch
                metricRepository.updateMetric(metric.copy(config = com.eumeter.app.domain.model.Filing.file(metric.config, drawerUid)))
                val tops = panelRepository.observePanelsWithMetrics().first()
                for (top in tops) {
                    if (metricId !in top.allMetricIds()) continue
                    val soleHolder = top.metrics.map { it.id } == listOf(metricId) && top.childPanels.isEmpty()
                    if (top.panel.roomId != dstRoomId && soleHolder) panelRepository.deletePanel(top.panel)
                }
                runCatching { repairCabinets() }
            } else {
                fileNote.move(metric, drawerUid)
            }
        }
    }

    /**
     * "Refile items here" (§17.5) on ANY surface: the thing moves house to
     * where you stand — a cabinet, a room's home, or home. Same record: the
     * plain filing move. Into a room from outside: an ownership change, so
     * the informed add-to-room dialog first (§11); its Move lands the thing
     * at the room's home. Out of a room to home: the plain re-home a note
     * drag always did — the note re-homes and the room's own panels of it
     * cannot stay (a record is the sole holder of its content).
     */
    fun refileHere(metricId: Long) {
        val drawer = activeRoomStore.activeDrawerUid.value
        if (drawer != null) { moveNoteToDrawer(metricId, drawer); return }
        viewModelScope.launch {
            val metric = metricRepository.getMetricById(metricId) ?: return@launch
            val dstRoomId = activeRoomStore.activeRoomId.value
            val dstRoomUid = dstRoomId?.let { roomDao.getRoomById(it)?.takeIf { r -> r.deletedAt == null }?.uid }
            if (dstRoomId != null && dstRoomUid == null) return@launch
            val ownRoomUid = fileNote.recordRoomUidOf(metricId)
            if (ownRoomUid == dstRoomUid) { fileNote.move(metric, null); return@launch }
            val tops = panelRepository.observePanelsWithMetrics().first()
            if (dstRoomId != null) {
                val holder = tops.firstOrNull { top ->
                    top.panel.parentPanelId == null && top.childPanels.isEmpty() &&
                        top.metrics.map { it.id } == listOf(metricId)
                } ?: return@launch
                requestAddToRoom(holder.panel.id, dstRoomId, doorPanelId = -1L)
                return@launch
            }
            metricRepository.updateMetric(metric.copy(config = com.eumeter.app.domain.model.Filing.fileAtHome(metric.config)))
            var onHome = false
            for (top in tops) {
                if (metricId !in top.allMetricIds()) continue
                val sole = top.metrics.map { it.id } == listOf(metricId) && top.childPanels.isEmpty()
                if (top.panel.parentPanelId == null && top.panel.roomId == null && top.panel.drawerUid == null) onHome = true
                else if (top.panel.roomId != null && sole && top.panel.parentPanelId == null) panelRepository.deletePanel(top.panel)
            }
            if (!onHome) {
                val (c, r) = firstFreeOn(com.eumeter.app.domain.usecase.Surface.HOME, 0)
                panelRepository.insertPanel(
                    Panel(gridCol = c, gridRow = r, gridColSpan = 2, gridRowSpan = 2, gridPage = 0, roomId = null, drawerUid = null),
                    listOf(metricId),
                )
            }
            runCatching { repairCabinets() }
        }
    }

    /**
     * A panel dropped onto a cabinet door (FILING_CABINET_SPEC.md §17.5):
     * the THING moves in. A single metric of any type is housed there; a
     * cabinet door re-parents its cabinet; a drawer (compound) houses every
     * metric it holds and slides in whole; a spacer or room door — nothing
     * lives anywhere — just changes surface. Same record: silent. A
     * cabinet standing in ANOTHER record: the informed add-to-room dialog,
     * because ownership changes (a home cabinet as the destination is the
     * plain re-home the note drag always did).
     */
    /** A panel let go on a cabinet door (or on a drawer holding one): what
     *  it means is ASKED (Jim, 2026-11-06: "ask to confirm of moving note
     *  to location or instead making a drawer with the cabinet and the new
     *  note"). A window onto a cabinet is its door, so a note dropped on a
     *  window moved into a cabinet it could not see from here — "quite
     *  confusing to new users". */
    data class DrawerDropAsk(
        val panelId: Long, val drawerUid: String, val doorPanelId: Long,
        val cabinetName: String, val thingName: String,
        /** The door sits inside a drawer: the second choice joins that drawer. */
        val doorInsideDrawer: Boolean,
    )
    private val _drawerDropAsk = MutableStateFlow<DrawerDropAsk?>(null)
    val drawerDropAsk: StateFlow<DrawerDropAsk?> = _drawerDropAsk.asStateFlow()
    fun dismissDrawerDrop() { _drawerDropAsk.value = null }
    init {
        // A question about a drop belongs to the surface it was made on:
        // leaving it (Back, a door, the Home key) withdraws the question
        // rather than leaving it to pop up on whatever surface comes next.
        viewModelScope.launch {
            combine(activeRoomStore.activeRoomId, activeRoomStore.activeDrawerUid) { r, d -> r to d }
                .drop(1).collect { _drawerDropAsk.value = null }
        }
    }

    /**
     * What "Make a drawer" / "Into the drawer" did, for its undo chip
     * (Jim: every removal-shaped move gets one). [anchor] is the panel
     * the chip sits on — the drawer that was made, or the one joined.
     */
    data class DrawerDropUndo(
        val anchor: Panel,
        /** Made: the drawer panel to take apart; null for "into the drawer" (a plain merge undo). */
        val drawerPanelId: Long?,
        val doorPanelId: Long,
        /** The dropped panel as it was, re-inserted when it was flat-merged away. */
        val moved: Panel,
        val movedMetricIds: List<Long>,
    )
    private val _lastDrawerDrop = MutableStateFlow<DrawerDropUndo?>(null)
    val lastDrawerDrop: StateFlow<DrawerDropUndo?> = _lastDrawerDrop.asStateFlow()
    fun clearDrawerDropUndo() { _lastDrawerDrop.value = null }

    fun undoDrawerDrop() {
        val u = _lastDrawerDrop.value ?: return
        _lastDrawerDrop.value = null
        viewModelScope.launch {
            if (u.drawerPanelId == null) { undoLastMerge(); return@launch }
            // The door back onto the grid (it kept the drawer's coordinates,
            // which were its own), the drawer gone, the thing back where it
            // was — re-inserted if the merge consumed it, detached if it nested.
            panelRepository.detachChildPanel(u.doorPanelId)
            panelRepository.getPanelById(u.drawerPanelId)?.let { panelRepository.deletePanel(it) }
            if (panelRepository.getPanelById(u.moved.id) != null) panelRepository.detachChildPanel(u.moved.id)
            else panelRepository.insertPanel(u.moved.copy(id = 0L), u.movedMetricIds)
            lastMergeUndo = null; lastNestUndo = null
        }
    }

    fun askDrawerDrop(panelId: Long, drawerUid: String, targetPanelId: Long) {
        viewModelScope.launch {
            val all = panelRepository.observePanelsWithMetrics().first()
            val pwm = findAnywhere(panelId, all) ?: return@launch
            val target = findAnywhere(targetPanelId, all) ?: return@launch
            val targetIsDoor = runCatching { JSONObject(target.panel.displayConfig).optString("drawerDoorFor", "") }.getOrDefault("") == drawerUid
            val cabinet = drawerDao.getLive().firstOrNull { it.uid == drawerUid } ?: return@launch
            val thing = pwm.metrics.singleOrNull()?.takeIf { pwm.childPanels.isEmpty() }?.name
                ?: if (isDrawerLike(pwm)) drawerNameOf(pwm) else "this tile"
            _drawerDropAsk.value = DrawerDropAsk(panelId, drawerUid, targetPanelId, cabinet.name, thing, doorInsideDrawer = !targetIsDoor)
        }
    }

    /** First answer: the thing moves into the cabinet (the drop as it always was). */
    fun drawerDropMoveIn(ask: DrawerDropAsk) {
        _drawerDropAsk.value = null
        dropPanelOnDrawer(ask.panelId, ask.drawerUid, ask.doorPanelId)
    }

    /** Second answer: nothing changes hands — the door (or the drawer holding
     *  it) and the thing become one drawer where the door stood. */
    fun drawerDropMakeDrawer(ask: DrawerDropAsk) {
        _drawerDropAsk.value = null
        viewModelScope.launch {
            val all = panelRepository.observePanelsWithMetrics().first()
            val moved = findAnywhere(ask.panelId, all) ?: return@launch
            val movedIds = moved.metrics.map { it.id }
            if (ask.doorInsideDrawer) {
                mergeNow(ask.panelId, ask.doorPanelId)
                val anchor = panelRepository.getPanelById(ask.doorPanelId) ?: return@launch
                _lastDrawerDrop.value = DrawerDropUndo(anchor, null, ask.doorPanelId, moved.panel, movedIds)
            } else {
                val drawerId = newDrawerWithNow(listOf(ask.doorPanelId, ask.panelId)) ?: return@launch
                val anchor = panelRepository.getPanelById(drawerId) ?: return@launch
                _lastDrawerDrop.value = DrawerDropUndo(anchor, drawerId, ask.doorPanelId, moved.panel, movedIds)
            }
        }
    }

    fun dropPanelOnDrawer(panelId: Long, drawerUid: String, doorPanelId: Long = -1L) {
        viewModelScope.launch {
            val all = panelRepository.observePanelsWithMetrics().first()
            val pwm = all.firstOrNull { it.panel.id == panelId } ?: return@launch
            val door = runCatching { JSONObject(pwm.panel.displayConfig).optString("drawerDoorFor", "") }.getOrDefault("")
            if (door.isNotBlank()) { moveDrawer(door, drawerUid); return@launch }
            val drawers = drawerDao.getLive()
            val cabinet = RoomSyncSupport.cabinetOf(drawerUid, drawers) ?: return@launch
            val liveRooms = roomDao.getAllRoomsForBackup().filter { it.deletedAt == null }
            val dstRoomId = cabinet.roomUid?.let { ru -> liveRooms.firstOrNull { it.uid == ru }?.id }
            if (cabinet.roomUid != null && dstRoomId == null) return@launch
            val single = pwm.metrics.singleOrNull()?.takeIf { pwm.childPanels.isEmpty() }
            if (single != null) {
                val ownRoomUid = fileNote.recordRoomUidOf(single.id)
                if (cabinet.roomUid != ownRoomUid && dstRoomId != null && doorPanelId > 0L) {
                    // Into a room's cabinet from outside it: fully informed first.
                    requestAddToRoom(panelId, dstRoomId, doorPanelId, drawerUid)
                } else moveNoteToDrawer(single.id, drawerUid)
                return@launch
            }
            // Drawers, spacers, room doors: surface only, same record only.
            if (pwm.panel.roomId != dstRoomId) return@launch
            // A drawer carrying the very door it is dropped on (at any depth)
            // would put that door inside its own cabinet: refused.
            fun carriesDoor(p: com.eumeter.app.domain.model.PanelWithMetrics): Boolean =
                p.childPanels.any { c ->
                    runCatching { JSONObject(c.panel.displayConfig).optString("drawerDoorFor", "") }.getOrDefault("") == drawerUid ||
                        carriesDoor(c)
                }
            if (carriesDoor(pwm)) return@launch
            for (m in pwm.metrics) {
                val cur = metricRepository.getMetricById(m.id) ?: continue
                if (com.eumeter.app.domain.model.Filing.drawerUidOf(cur.config) == drawerUid) continue
                metricRepository.updateMetric(cur.copy(config = com.eumeter.app.domain.model.Filing.file(cur.config, drawerUid)))
            }
            movePanelToSurface(pwm.panel, Surface(dstRoomId, drawerUid), all)
            runCatching { repairCabinets() }
        }
    }

    /** Carry a top-level panel onto [surface], first free 2×2 slot on page 0. */
    private suspend fun movePanelToSurface(
        panel: com.eumeter.app.domain.model.Panel,
        surface: Surface,
        all: List<PanelWithMetrics>,
    ) {
        val entities = all.filter { it.panel.id != panel.id }.map { pwm ->
            com.eumeter.app.data.local.entity.PanelEntity(
                id = pwm.panel.id, gridCol = pwm.panel.gridCol, gridRow = pwm.panel.gridRow,
                gridColSpan = pwm.panel.gridColSpan, gridRowSpan = pwm.panel.gridRowSpan,
                gridPage = pwm.panel.gridPage, roomId = pwm.panel.roomId, drawerUid = pwm.panel.drawerUid,
                parentPanelId = pwm.panel.parentPanelId,
            )
        }
        val (col, row) = SurfacePlacement(entities).claim2x2(surface)
        panelRepository.updatePanel(
            panel.copy(gridCol = col, gridRow = row, gridPage = 0, roomId = surface.roomId, drawerUid = surface.drawerUid),
        )
    }

    /** A file of the drawer's own folder in the record — an attachment an import copied in. */
    data class CabinetFile(val name: String, val uri: String, val size: Long, val mime: String, val modifiedAt: Long? = null)

    /**
     * The drawer folder's own files (FILING_CABINET_SPEC.md §8): never the
     * note projections, dot-files or conflict copies. One listing per call;
     * the caller keys it on the drawer and the last sync.
     */
    /**
     * A CABINET THAT SHOWS A FOLDER (DrawerEntity.folderLink): every device's
     * folder lists, read from the eumeter folder where eufiles writes them.
     */
    suspend fun fileCatalog(): com.eumeter.ui.files.core.Catalog = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val root = settingsDataStore.storageFolderUri.first() ?: return@withContext com.eumeter.ui.files.core.Catalog(emptyList())
        val access = com.eumeter.app.data.files.SafRecordAccess(appContext, android.net.Uri.parse(root))
        com.eumeter.ui.files.core.Catalog(runCatching { com.eumeter.ui.files.core.RecordView.inventories(access) }.getOrDefault(emptyList()))
    }

    /** Show [link] in the cabinet (null = no folder). One synced field on the cabinet's row. */
    fun setCabinetFolderLink(drawerUid: String, link: com.eumeter.ui.files.core.FolderLink?) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            drawerDao.getByUid(drawerUid)?.let { drawerDao.update(it.copy(folderLink = link?.toJson())) }
        }
    }

    /** The last listing of a cabinet's files, so a return shows them with the grid instead of a beat later. */
    private val drawerFilesCache = java.util.concurrent.ConcurrentHashMap<String, List<CabinetFile>>()
    fun cachedDrawerFiles(drawerUid: String): List<CabinetFile> = drawerFilesCache[drawerUid].orEmpty()

    suspend fun listDrawerFiles(drawerUid: String): List<CabinetFile> =
        listDrawerFilesNow(drawerUid).also { drawerFilesCache[drawerUid] = it }

    private suspend fun listDrawerFilesNow(drawerUid: String): List<CabinetFile> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val rootUri = settingsDataStore.storageFolderUri.first() ?: return@withContext emptyList()
            val live = drawerDao.getLive()
            val cabinet = RoomSyncSupport.cabinetOf(drawerUid, live) ?: return@withContext emptyList()
            val segs = com.eumeter.app.domain.usecase.CabinetFolders.segments(drawerUid, live)
                ?: return@withContext emptyList()
            // THE DISK MIRRORS HOME (2026-11-20): the drawer's folder is under home/ now; files the
            // person filed before that (an import's attachments) stay at the old root, cabinets/,
            // never moved — both are listed, the same name once (RecordPaths.merged).
            val legacySegs = com.eumeter.app.domain.usecase.CabinetFolders.legacySegments(drawerUid, live).orEmpty()
            var dir = runCatching {
                androidx.documentfile.provider.DocumentFile.fromTreeUri(appContext, android.net.Uri.parse(rootUri))
            }.getOrNull() ?: return@withContext emptyList()
            fun descend(name: String): Boolean {
                dir = dir.listFiles().firstOrNull { it.isDirectory && it.name == name } ?: return false
                return true
            }
            if (cabinet.roomUid != null) {
                val liveRooms = roomDao.getAllRoomsForBackup().filter { it.deletedAt == null }
                val rid = liveRooms.firstOrNull { it.uid == cabinet.roomUid }?.id ?: return@withContext emptyList()
                val path = RoomSyncSupport.roomDirPath(rid, liveRooms)
                if (path.isEmpty()) return@withContext emptyList()
                if (!descend("rooms")) return@withContext emptyList()
                path.forEachIndexed { i, seg ->
                    if (!descend(seg)) return@withContext emptyList()
                    if (i < path.lastIndex && !descend("rooms")) return@withContext emptyList()
                }
            }
            val recordDir = dir
            fun listed(path: List<String>): List<androidx.documentfile.provider.DocumentFile> {
                dir = recordDir
                for (seg in path) if (!descend(seg)) return emptyList()
                return dir.listFiles().toList()
            }
            com.eumeter.common.RecordPaths.merged(listed(segs), if (legacySegs.isEmpty()) emptyList() else listed(legacySegs)) { it.name.orEmpty() }
                .filter { f ->
                    val n = f.name ?: return@filter false
                    f.isFile && !n.startsWith(".") && !n.endsWith(".md", ignoreCase = true) && !n.contains(".conflict-")
                }
                .sortedBy { it.name?.lowercase() }
                .map { f ->
                    CabinetFile(
                        name = f.name ?: "", uri = f.uri.toString(), size = f.length(),
                        mime = f.type ?: com.eumeter.app.domain.usecase.VaultImporter.mimeFor(f.name ?: ""),
                        modifiedAt = f.lastModified().takeIf { it > 0L },
                    )
                }
        }

    // ── Search, recents and the row menu (FILING_CABINET_SPEC.md "Next: search") ──

    /** Every drawer under [drawerUid], itself excluded, parents before children. */
    private fun subtree(
        drawerUid: String,
        all: Collection<com.eumeter.app.data.local.entity.DrawerEntity>,
    ): List<com.eumeter.app.data.local.entity.DrawerEntity> {
        val byParent = all.groupBy { it.parentUid }
        val out = mutableListOf<com.eumeter.app.data.local.entity.DrawerEntity>()
        val queue = ArrayDeque(listOf(drawerUid))
        var hops = 0
        while (queue.isNotEmpty() && hops++ < 10_000) {
            val u = queue.removeFirst()
            byParent[u].orEmpty().forEach { out += it; queue.addLast(it.uid) }
        }
        return out
    }

    /** "Cabinet › Drawer" for a filing, "Home" for none — the place line under a search hit. */
    fun placeOf(drawerUid: String?): String {
        if (drawerUid == null) return "Home"
        val map = drawers.value
        val parts = ArrayDeque<String>()
        var cur = map[drawerUid]
        var hops = 0
        while (cur != null && hops++ < 32) { parts.addFirst(cur.name); cur = cur.parentUid?.let { map[it] } }
        return parts.joinToString(" › ").ifBlank { "Home" }
    }

    /**
     * Everything under [drawerUid] as search entries: its drawers (all the
     * way down), the notes filed in any of them WITH their current text
     * (one bulk query), and the files of this drawer's own folder. The
     * shared engine does the matching.
     */
    suspend fun searchEntries(drawerUid: String, files: List<CabinetFile>): List<com.eumeter.ui.cabinet.SearchEntry> {
        val all = drawers.value.values
        val inside = subtree(drawerUid, all)
        val uids = inside.map { it.uid }.toSet() + drawerUid
        val housed = allMetrics.value.filter {
            !it.isArchived && com.eumeter.app.domain.model.Filing.drawerUidOf(it.config) in uids
        }
        val (notes, others) = housed.partition { it.inputType.isNoteLike }
        val latest = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            notes.map { it.id }.chunked(400).flatMap { metricEntryDao.getLatestForMetrics(it) }
        }.filter { !it.isReset }.associateBy { it.metricId }
        return buildList {
            inside.forEach { d ->
                add(com.eumeter.ui.cabinet.SearchEntry(
                    key = "drawer:${d.uid}", kind = if (d.isCabinet) com.eumeter.ui.cabinet.DrawerListItem.Kind.CABINET else com.eumeter.ui.cabinet.DrawerListItem.Kind.DRAWER, name = d.name,
                    place = placeOf(d.parentUid), modifiedAt = d.updatedAt.takeIf { it > 0L },
                ))
            }
            notes.forEach { m ->
                val e = latest[m.id]
                add(com.eumeter.ui.cabinet.SearchEntry(
                    key = "note:${m.id}", kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.NOTE, name = m.label(), text = e?.valueText,
                    place = placeOf(com.eumeter.app.domain.model.Filing.drawerUidOf(m.config)),
                    modifiedAt = e?.timestamp ?: m.createdAt.takeIf { it > 0L },
                ))
            }
            // Housed metrics of every other type (§17): matched by name.
            others.forEach { m ->
                add(com.eumeter.ui.cabinet.SearchEntry(
                    key = "metric:${m.id}", kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.PANEL, name = m.label(),
                    place = placeOf(com.eumeter.app.domain.model.Filing.drawerUidOf(m.config)),
                    modifiedAt = m.createdAt.takeIf { it > 0L },
                ))
            }
            files.forEach { f ->
                add(com.eumeter.ui.cabinet.SearchEntry(
                    key = "file:${f.uri}", kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.FILE, name = f.name, place = placeOf(drawerUid), modifiedAt = f.modifiedAt,
                ))
            }
        }
    }

    /**
     * HOME AS A CABINET (§17.6): the whole record as search entries —
     * every cabinet of it, every note with its text, every other metric
     * by name. Home is the top of the tree, so this is the search of it.
     */
    suspend fun searchHomeEntries(): List<com.eumeter.ui.cabinet.SearchEntry> {
        val roomId = activeRoomStore.activeRoomId.value
        val roomUid = roomId?.let { rid -> rooms.value[rid]?.uid }
        val all = drawers.value.values
        val inRecord = all.filter { RoomSyncSupport.cabinetOf(it.uid, all)?.roomUid == roomUid }
        val uids = inRecord.map { it.uid }.toSet()
        val scopes = nameScope.snapshot()
        val metrics = allMetrics.value.filter { m ->
            if (m.isArchived || m.inputType == Metric.InputType.SPACER || m.inputType == Metric.InputType.WIDGET || m.inputType == Metric.InputType.ROOM) return@filter false
            val d = com.eumeter.app.domain.model.Filing.drawerUidOf(m.config)
            if (d != null) d in uids else (scopes.scopeRoomId(m.id) == roomId)
        }
        val (notes, others) = metrics.partition { it.inputType.isNoteLike }
        val latest = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            notes.map { it.id }.chunked(400).flatMap { metricEntryDao.getLatestForMetrics(it) }
        }.filter { !it.isReset }.associateBy { it.metricId }
        return buildList {
            inRecord.forEach { d ->
                add(com.eumeter.ui.cabinet.SearchEntry(
                    key = "drawer:${d.uid}", kind = if (d.isCabinet) com.eumeter.ui.cabinet.DrawerListItem.Kind.CABINET else com.eumeter.ui.cabinet.DrawerListItem.Kind.DRAWER, name = d.name,
                    place = placeOf(d.parentUid), modifiedAt = d.updatedAt.takeIf { it > 0L },
                ))
            }
            notes.forEach { m ->
                val e = latest[m.id]
                add(com.eumeter.ui.cabinet.SearchEntry(
                    key = "note:${m.id}", kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.NOTE, name = m.label(), text = e?.valueText,
                    place = placeOf(com.eumeter.app.domain.model.Filing.drawerUidOf(m.config)),
                    modifiedAt = e?.timestamp ?: m.createdAt.takeIf { it > 0L },
                ))
            }
            others.forEach { m ->
                add(com.eumeter.ui.cabinet.SearchEntry(
                    key = "metric:${m.id}", kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.PANEL, name = m.label(),
                    place = placeOf(com.eumeter.app.domain.model.Filing.drawerUidOf(m.config)),
                    modifiedAt = m.createdAt.takeIf { it > 0L },
                ))
            }
            // "What is recorded" (docs/TRACKED.md): found by search from home, not from inside a room
            if (roomId == null) add(com.eumeter.ui.cabinet.SearchEntry(
                key = com.eumeter.ui.tracked.Tracked.SEARCH_KEY, kind = com.eumeter.ui.cabinet.DrawerListItem.Kind.PANEL,
                name = com.eumeter.ui.tracked.Tracked.TITLE, text = com.eumeter.ui.tracked.Tracked.SEARCH_WORDS, place = "Settings",
            ))
        }
    }

    /** The notes this device opened lately, newest first — from the same device-local ledger as the Opened column. */
    fun recentNotes(limit: Int = 30): List<com.eumeter.ui.cabinet.RecentNote> {
        val byId = allMetrics.value.associateBy { it.id }
        return cabinetOpened.value.entries.asSequence()
            .filter { it.key.startsWith("note:") }
            .sortedByDescending { it.value }
            .mapNotNull { (k, at) ->
                val m = byId[k.removePrefix("note:").toLongOrNull() ?: return@mapNotNull null] ?: return@mapNotNull null
                com.eumeter.ui.cabinet.RecentNote(k, m.label(), placeOf(com.eumeter.app.domain.model.Filing.drawerUidOf(m.config)), at)
            }
            .take(limit).toList()
    }

    /** An explicit rename: the name is now the user's, so auto-naming stops (§16). */
    fun renameNote(metricId: Long, name: String) {
        val t = name.trim()
        if (t.isBlank()) return
        viewModelScope.launch {
            val m = metricRepository.getMetricById(metricId) ?: return@launch
            val cfg = runCatching { JSONObject(m.config ?: "{}") }.getOrDefault(JSONObject())
            cfg.remove(com.eumeter.app.domain.model.Filing.UNTITLED_KEY)
            cfg.remove(com.eumeter.app.domain.model.Filing.AUTO_NAME_KEY)
            if (cfg.has("displayName")) cfg.put("displayName", t)
            metricRepository.updateMetric(m.copy(name = t, config = cfg.toString()))
        }
    }

    /** The row menu's Delete for a note: archive it (ArchiveNoteUseCase), after the ask. */
    fun archiveNote(metricId: Long) { viewModelScope.launch { archiveNoteUseCase(metricId) } }

    /** A word after an act, in the family's chip stack (EntryUndoStore.say; docs/FAMILY_UI.md §14). */
    fun say(text: String) { entryUndoStore.say(text) }

    /** Where a note can be filed (recents first) — the editor's File-in list, for the row menu. */
    suspend fun noteDestinations(metricId: Long) = fileNote.destinations(metricId)

    fun fileNoteAt(metricId: Long, key: String, onDone: (String?) -> Unit = {}) {
        viewModelScope.launch { onDone(fileNote.fileAt(metricId, key)) }
    }

    /**
     * Where a drawer can move: the drawers of its own record as a tree
     * (parentKey links, the picker folds them), minus itself, everything
     * under it, and Unsorted. Where it already is stays in the tree but
     * marked current — unpickable, and the tree opens on it. A cabinet
     * has nowhere to go (it IS the top), so this is empty for one.
     */
    fun drawerDestinations(drawerUid: String): List<com.eumeter.ui.cabinet.WindowDestination> {
        val all = drawers.value.values.toList()
        val d = drawers.value[drawerUid] ?: return emptyList()
        if (d.parentUid == null) return emptyList()
        val excluded = subtree(drawerUid, all).map { it.uid }.toSet() + drawerUid
        val roomUid = RoomSyncSupport.cabinetOf(drawerUid, all)?.roomUid
        return all
            .filter { it.uid !in excluded && RoomSyncSupport.cabinetOf(it.uid, all)?.roomUid == roomUid }
            .filter { it.uid == d.parentUid || !com.eumeter.app.domain.sync.SyncStamp.isUnsortedUid(it.uid, it.roomUid) }
            .sortedBy { it.name.lowercase() }
            .map {
                com.eumeter.ui.cabinet.WindowDestination(
                    com.eumeter.ui.cabinet.FilingKeys.drawer(it.uid), it.name,
                    if (it.parentUid == null) "cabinet" else "drawer",
                    parentKey = it.parentUid?.let { p -> com.eumeter.ui.cabinet.FilingKeys.drawer(p) },
                    current = it.uid == d.parentUid,
                )
            }
    }

    /** Notes and drawers under [drawerUid] — 0 means it can go without a question. */
    fun drawerContents(drawerUid: String): Int {
        val all = drawers.value.values
        val uids = subtree(drawerUid, all).map { it.uid }.toSet() + drawerUid
        val housed = allMetrics.value.count {
            !it.isArchived && com.eumeter.app.domain.model.Filing.drawerUidOf(it.config) in uids
        }
        return housed + (uids.size - 1)
    }

    /** Remove one of the drawer folder's own files. SAF has no trash, so this is the deletion itself. */
    fun deleteCabinetFile(uri: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    androidx.documentfile.provider.DocumentFile.fromSingleUri(appContext, android.net.Uri.parse(uri))?.delete() == true
                }.getOrDefault(false)
            }
            onDone(ok)
        }
    }

    /** Whether removing [panelId] would take a housed thing's FILING panel
     *  with it (its only panel on its own cabinet) — the caller asks first. */
    fun isFilingPanel(pwm: PanelWithMetrics): Boolean {
        val single = pwm.metrics.singleOrNull() ?: return false
        return pwm.childPanels.isEmpty() &&
            com.eumeter.app.domain.model.Filing.drawerUidOf(single.config) == pwm.panel.drawerUid &&
            pwm.panel.drawerUid != null
    }

    /**
     * Start button. Precedence: a configured START SURVEY (a real survey — its
     * per-question types decide forced-choice vs free text) → legacy line
     * prompts → immediate start.
     */
    fun requestStartSession(roomId: Long) {
        viewModelScope.launch {
            if (mySessions.active(roomId) != null) return@launch
            val room = roomDao.getRoomById(roomId) ?: return@launch
            val survey = roomStartSurvey(room)
            when {
                survey != null -> {
                    // PREPARED AHEAD: Start is then just Start — unless the
                    // room's survey changed so what was prepared no longer
                    // answers it, when the survey shows, refilled.
                    val decision = com.eumeter.ui.room.PreparedStartSurveys.decide(
                        _preparedSurveys.value[room.uid], surveyKey(survey), survey,
                    )
                    when (decision) {
                        is com.eumeter.ui.room.PreparedStartSurveys.Decision.StartNow ->
                            startSessionWithSurvey(roomId, survey, decision.answers, decision.answeredAt)
                        is com.eumeter.ui.room.PreparedStartSurveys.Decision.Ask ->
                            _startSurveyRequest.value =
                                StartSurveyRequest(room, survey, decision.initial, decision.preparedAt)
                    }
                }
                roomPrompts(room).isNotEmpty() -> _roomParamsRequest.value = room
                else -> startSession(roomId, null)
            }
        }
    }

    /** The room's start survey, when it has one with questions. */
    private suspend fun roomStartSurvey(room: RoomEntity): Survey? {
        val startSurveyId = runCatching {
            JSONObject(room.config).optLong("startSurveyId", -1L).takeIf { it > 0 }
        }.getOrNull() ?: return null
        return surveyRepository.getSurvey(startSurveyId)?.takeIf { it.questions.isNotEmpty() }
    }

    /** This device's handle for a start survey, as prepared answers name it. */
    private fun surveyKey(survey: Survey) = "id:${survey.id}"

    /** "Prepare": the start survey, to fill in (or change) ahead of starting. */
    fun requestPrepareSurvey(roomId: Long) {
        viewModelScope.launch {
            val room = roomDao.getRoomById(roomId) ?: return@launch
            val survey = roomStartSurvey(room) ?: return@launch
            val prepared = _preparedSurveys.value[room.uid]?.takeIf { it.surveyKey == surveyKey(survey) }
            val initial = prepared?.let { com.eumeter.ui.room.PreparedStartSurveys.fit(it, survey) }.orEmpty()
            _startSurveyRequest.value = StartSurveyRequest(
                room, survey, initial, prepared?.answeredAt?.takeIf { initial.isNotEmpty() },
            )
        }
    }

    /** "Save for later": keep the answers, stamped now, until Start. */
    fun savePreparedSurvey(room: RoomEntity, survey: Survey, answers: List<SurveyAnswer>) {
        _startSurveyRequest.value = null
        if (answers.isEmpty()) return
        val prepared = com.eumeter.ui.room.PreparedStartSurvey(
            surveyKey = surveyKey(survey),
            answeredAt = System.currentTimeMillis(),
            answers = answers,
        )
        _preparedSurveys.value = _preparedSurveys.value + (room.uid to prepared)
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { preparedStore.put(room.uid, prepared) }
        }
    }

    /** Throw the prepared answers away (nothing was ever recorded from them). */
    fun discardPreparedSurvey(room: RoomEntity) {
        _startSurveyRequest.value = null
        clearPrepared(room.uid)
    }

    private fun clearPrepared(roomUid: String) {
        if (roomUid !in _preparedSurveys.value) return
        _preparedSurveys.value = _preparedSurveys.value - roomUid
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { preparedStore.remove(roomUid) }
        }
    }

    /**
     * Completes the start survey: the answers are saved as a REAL survey
     * response (analyzable with every other sitting of that survey), and the
     * session records the linkage in its params. [answeredAt] is when they
     * were given — earlier than now when they were prepared ahead.
     *
     * The response is written INSIDE the start lock, after the no-session
     * check: a second tap (or a prepared Start racing a sheet's Start) must
     * find the first one's session and write nothing — before, the response
     * was saved first and a lost race left an orphan answer set behind.
     */
    fun startSessionWithSurvey(
        roomId: Long,
        survey: Survey,
        answers: List<SurveyAnswer>,
        answeredAt: Long? = null,
    ) {
        _startSurveyRequest.value = null
        viewModelScope.launch {
            val started = startSessionLocked(roomId) {
                val responseId = surveyRepository.saveResponse(
                    SurveyResponse(
                        surveyId    = survey.id,
                        completedAt = answeredAt ?: System.currentTimeMillis(),
                        answers     = answers,
                    )
                )
                JSONObject()
                    .put("startSurveyId", survey.id)
                    .put("startSurveyResponseId", responseId)
                    .toString()
            }
            // Used (or overtaken by a fresh filling-in): either way the
            // sitting has its answers now, so nothing stays prepared.
            if (started) roomDao.getRoomById(roomId)?.uid?.let { clearPrepared(it) }
        }
    }

    /**
     * A session is its OWN thing: a blank slate on both edges. One reset row
     * per room metric — even never-resetting ones (a session boundary is not
     * a period boundary) — clears panels, standing notes and projections;
     * everything recorded stays intact underneath (session-linked rows keep
     * their link). Runs at session START (fresh desk) and at save/discard
     * (a closed session leaves nothing lying out). Super-room windows are
     * NOT room data and are never touched.
     */
    private suspend fun writeCleanSlateResets(roomId: Long) {
        val room = roomDao.getRoomById(roomId)
        val cleanSlate = runCatching {
            JSONObject(room?.config ?: "{}").optBoolean("sessionCleanSlate", true)
        }.getOrDefault(true)
        if (!cleanSlate) return
        // Another person's session runs here too: the room's desk is theirs as much as the person's,
        // so neither one's start or end clears it (sessions never interfere — Jim, 2026-11-20).
        if (mySessions.othersRunning(roomId)) return
        val now = System.currentTimeMillis()
        fun metricsOf(p: com.eumeter.app.domain.model.PanelWithMetrics): List<Metric> =
            if (runCatching { JSONObject(p.panel.displayConfig).optBoolean("superRoom") }
                    .getOrDefault(false)
            ) emptyList()
            else p.metrics + p.childPanels.flatMap { metricsOf(it) }
        val resets = panelRepository.observePanelsWithMetrics().first()
            .filter { it.panel.roomId == roomId }
            .flatMap { metricsOf(it) }
            .distinctBy { it.id }
            .filter {
                it.inputType != Metric.InputType.SPACER && it.inputType != Metric.InputType.WIDGET &&
                    it.inputType != Metric.InputType.ROOM
            }
            .map { m ->
                com.eumeter.app.domain.model.MetricEntry(
                    metricId  = m.id,
                    timestamp = now,
                    valueBool = if (m.inputType == Metric.InputType.BOOLEAN) false else null,
                    isReset   = true,
                )
            }
        // ONE insert, ONE invalidation — N separate inserts caused N full
        // main-thread recomputes right as the room-exit recomposition ran.
        if (resets.isNotEmpty()) metricRepository.insertEntries(resets)
    }

    // Start must be idempotent under rapid taps: the clean-slate resets take
    // real time between "no active session" and the insert, and two launches
    // racing through that window minted TWIN sessions (visible in-app and as
    // duplicate session files in the backup).
    private val sessionStartMutex = Mutex()

    fun startSession(roomId: Long, paramsJson: String?) {
        _roomParamsRequest.value = null
        viewModelScope.launch { startSessionLocked(roomId) { paramsJson } }
    }

    /** The one way a session row is made; [params] runs only once it is
     *  certain this call starts the session. True when it did. */
    private suspend fun startSessionLocked(roomId: Long, params: suspend () -> String?): Boolean =
        sessionStartMutex.withLock {
            if (mySessions.active(roomId) != null) return@withLock false
            writeCleanSlateResets(roomId)
            // Re-check after the resets — the second tap of a double-tap
            // must find the first one's session, not slip past it.
            if (mySessions.active(roomId) != null) return@withLock false
            val paramsJson = params()
            val session = RoomSessionEntity(
                roomId     = roomId,
                startedAt  = System.currentTimeMillis(),
                paramsJson = paramsJson,
            )
            roomDao.insertSession(session)
            // Started here = followed here (docs/SESSIONS_ACROSS_DEVICES.md).
            com.eumeter.app.family.OwnSessions.follow(appContext, session.uid)
            true
        }

    /**
     * Discard: the session ends AND is tombstoned — it is not a data point.
     * (Soft-deleted, so the trace still exists in backup per the no-loss rule;
     * it simply never appears in the log, CSVs, or counts.)
     */
    fun discardSession(roomId: Long) {
        viewModelScope.launch {
            val sess = mySessions.active(roomId) ?: return@launch
            val now = System.currentTimeMillis()
            roomDao.updateSession(sess.pauseClosed(now).copy(
                endedAt        = now,
                deletedAt      = now,
            ))
            // A discarded session still leaves the room clean.
            writeCleanSlateResets(roomId)
            // The discard (session row + resets) is a real change — carry
            // it, like every other way of finishing a sitting.
            quickPush.request("session-discard")
        }
    }

    /** Leave the room VIEW only — the session keeps running (or stays paused).
     *  This is the HOME-button path: straight to the main home. */
    fun exitRoomView() {
        com.eumeter.app.FreezeWatch.note("room-exit (banner arrow)")
        activeRoomStore.exitToHome()
        onReturnedHome()
    }

    /**
     * Back on the main home: commit whatever was just recorded, and take a
     * cheap look for anything new (Jim: a quick pull on returning home so
     * the visual indicators are right). The push writes one journal file;
     * the check is the metadata fingerprint, which ends in a few queries
     * when nothing moved.
     */
    private fun onReturnedHome() {
        quickPush.request("room-exit")
        viewModelScope.launch { syncCheck.request("home-return", priority = true) }
    }

    fun pauseSession(roomId: Long) {
        viewModelScope.launch {
            val s = mySessions.active(roomId) ?: return@launch
            if (s.pauseStartedAt == null) {
                roomDao.updateSession(s.copy(pauseStartedAt = System.currentTimeMillis()))
                // The session may be running on another device too: carry it.
                quickPush.request("session-pause")
            }
        }
    }

    fun resumeSession(roomId: Long) {
        viewModelScope.launch {
            val s = mySessions.active(roomId) ?: return@launch
            if (s.pauseStartedAt == null) return@launch
            roomDao.updateSession(s.pauseClosed(System.currentTimeMillis()))
            quickPush.request("session-resume")
        }
    }

    /** Save & end: closes the session (folding any open pause) and returns home. */
    fun endSession(roomId: Long) {
        viewModelScope.launch {
            val s = mySessions.active(roomId) ?: return@launch
            val now = System.currentTimeMillis()
            roomDao.updateSession(s.pauseClosed(now).copy(endedAt = now))
            // Saving CLOSES the slate: the content lives in the session now,
            // not on the room's desk — the standing note included.
            writeCleanSlateResets(roomId)
            // Leave through the SAME DOOR as every other exit. Setting the
            // store to null directly bypassed onReturnedHome(), so ending a
            // session — a session's worth of recording plus the reset batch
            // just written — was the one exit that never pushed: the other
            // device didn't hear about a finished sitting until the next
            // periodic pass.
            //
            // A NESTED room's session ends back in its PARENT, not on the
            // main home: you're still inside the outer sitting, and the
            // back stack must survive. exitToHome() would clear it.
            if (activeRoomStore.hasBackFrame()) {
                com.eumeter.app.FreezeWatch.note("room-back (session ended, nested)")
                activeRoomStore.back()
                onReturnedHome()
            } else {
                exitRoomView()
            }
        }
    }

    /**
     * Archive: the room disappears from home (its door panels are removed —
     * the archive ⇔ not-on-home invariant) but its definition, panels and
     * sessions all survive. Unarchive from Manage → Rooms puts a door back.
     */
    fun archiveRoom(roomId: Long) {
        viewModelScope.launch {
            val room = roomDao.getRoomById(roomId) ?: return@launch
            mySessions.active(roomId)?.let { endSessionRow(it) }
            roomDao.updateRoom(room.copy(isArchived = true))
            doorPanelsFor(roomId).forEach { panelRepository.deletePanel(it) }
            if (activeRoomStore.activeRoomId.value == roomId) exitRoomView()
        }
    }

    /**
     * Delete: the one delete (LeaveRoomUseCase). The room's door goes and
     * the room is tombstoned; everything inside stays tied to it, out of
     * the main record and of every general list, and comes back with the
     * room (Manage › Rooms › Deleted rooms). Deleting a shared room IS
     * leaving it: the share or link is severed, so the tombstone stays
     * private and the room lives on for everyone else (SYNC_ENGINE_SPEC.md §10).
     */
    fun deleteRoom(roomId: Long) {
        viewModelScope.launch {
            leaveRoom(roomId)
            if (activeRoomStore.activeRoomId.value == roomId) exitRoomView()
        }
    }

    private suspend fun endSessionRow(s: RoomSessionEntity) {
        val now = System.currentTimeMillis()
        roomDao.updateSession(s.pauseClosed(now).copy(endedAt = now))
    }

    private suspend fun doorPanelsFor(roomId: Long) =
        panelRepository.observePanelsWithMetrics().first()
            .map { it.panel }
            .filter { p ->
                runCatching {
                    JSONObject(p.displayConfig).optLong("roomDoorFor", -1L) == roomId
                }.getOrDefault(false)
            }

    /** Share text with the start survey EMBEDDED — files are self-contained. */
    fun exportRoomText(room: RoomEntity, onText: (String) -> Unit) {
        viewModelScope.launch {
            val surveyJson = runCatching {
                JSONObject(room.config).optLong("startSurveyId", -1L).takeIf { it > 0 }
            }.getOrNull()
                ?.let { surveyRepository.getSurvey(it) }
                ?.let { com.eumeter.ui.survey.SurveyCodec.encode(it) }
            onText(com.eumeter.ui.room.RoomCodec.encode(room.name, room.config, surveyJson))
        }
    }

    /**
     * Repaints every metric inside the room to [colourHex] — the explicit bulk
     * version of the born-with-the-room's-colour default. Overwrites custom
     * metric colours (the dialog confirms first).
     */
    fun repaintRoomContents(roomId: Long, colourHex: String) {
        viewModelScope.launch {
            val ids = panelRepository.observePanelsWithMetrics().first()
                .filter { it.panel.roomId == roomId }
                .allMetricIds()
            ids.forEach { id ->
                metricRepository.getMetricById(id)?.let { m ->
                    metricRepository.updateMetric(m.copy(completeColorHex = colourHex))
                }
            }
        }
    }

    fun updateRoom(room: RoomEntity) {
        viewModelScope.launch {
            roomDao.updateRoom(room)
            // SESSIONS OFF ENDS THE ONE RUNNING. The banner shows session
            // controls while a session is live whatever the switch says
            // (a sitting must be closeable), so a session left running
            // kept "sessions" on screen after the switch was turned off
            // (Jim: "turned off repeatedly, the top bar still shows
            // sessions"). A room without sessions cannot have one open.
            if (!roomUsesSessions(room)) {
                mySessions.active(room.id)?.let { endSessionRow(it) }
            }
            // Keep door panels' displayed name in sync with the room's name.
            panelRepository.observePanelsWithMetrics().first()
                .map { it.panel }
                .filter { p ->
                    runCatching {
                        JSONObject(p.displayConfig).optLong("roomDoorFor", -1L) == room.id
                    }.getOrDefault(false)
                }
                .forEach { p ->
                    val cfg = runCatching { JSONObject(p.displayConfig) }.getOrDefault(JSONObject())
                    cfg.put("panelName", room.name)
                    panelRepository.updatePanel(p.copy(displayConfig = cfg.toString()))
                }
        }
    }

    companion object {
        /** Door tiles' names and counts for every live drawer. */
        fun drawerDoorInfos(
            drawers: Map<String, com.eumeter.app.data.local.entity.DrawerEntity>,
            metrics: List<Metric>,
        ): Map<String, com.eumeter.ui.model.DrawerDoorInfo> {
            val notes = metrics.filter { !it.isArchived }
                .groupingBy { com.eumeter.app.domain.model.Filing.drawerUidOf(it.config) ?: "" }.eachCount()
            val children = drawers.values.groupingBy { it.parentUid ?: "" }.eachCount()
            return drawers.values.associate { d ->
                d.uid to com.eumeter.ui.model.DrawerDoorInfo(
                    name = d.name,
                    count = (notes[d.uid] ?: 0) + (children[d.uid] ?: 0),
                    isCabinet = d.parentUid == null,
                )
            }
        }
        /** Start prompts from a room's config. "label: a|b|c" = forced choice. */
        fun roomPrompts(room: RoomEntity): List<String> = runCatching {
            val arr = JSONObject(room.config).optJSONArray("prompts") ?: return emptyList()
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { p -> p.isNotBlank() } }
        }.getOrDefault(emptyList())

        fun roomBannerColor(room: RoomEntity): String? = runCatching {
            JSONObject(room.config).optString("bannerColorHex").takeIf { it.isNotBlank() }
        }.getOrNull()

        /** Does this room use sessions at all? Absent = yes (rooms made
         *  before sessions became opt-in); new rooms are created with it
         *  off. Off means NO session UI anywhere — the one accessor every
         *  screen reads, so no screen can forget the rule. */
        fun roomUsesSessions(room: RoomEntity): Boolean = runCatching {
            JSONObject(room.config).optBoolean("requireSession", true)
        }.getOrDefault(true)

        /** The handle prepared answers carry for [room]'s start survey (see surveyKey). */
        fun startSurveyKeyOf(room: RoomEntity): String? = runCatching {
            JSONObject(room.config).optLong("startSurveyId", -1L).takeIf { it > 0 }?.let { "id:$it" }
        }.getOrNull()

        /** Does this room name a start survey (so it can be prepared ahead)? */
        fun roomHasStartSurvey(room: RoomEntity): Boolean = runCatching {
            JSONObject(room.config).optLong("startSurveyId", -1L) > 0
        }.getOrDefault(false)

        /** Tags go anywhere, on anything — rooms carry theirs in config. */
        fun roomTags(room: RoomEntity): String? = runCatching {
            JSONObject(room.config).optString("tags").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    // ── Room layouts across people ──────────────────────────────────────
    // A shared room can have MANY participants, so there is no "the" layout
    // to adopt — every arrangement on offer is named by who made it, and
    // nothing is applied without being chosen. Adopting is a one-time copy;
    // from then on the grids drift freely, which is a legitimate way for two
    // people to use one shared room differently.

    private val _layoutOffers =
        MutableStateFlow<List<com.eumeter.app.domain.usecase.RoomLayoutUseCase.Offer>>(emptyList())
    val layoutOffers: StateFlow<List<com.eumeter.app.domain.usecase.RoomLayoutUseCase.Offer>> =
        _layoutOffers.asStateFlow()

    fun loadLayoutOffers(roomId: Long) {
        viewModelScope.launch {
            _layoutOffers.value = runCatching {
                roomLayouts.offersFor(roomId, settingsDataStore.knownWriters.first())
            }.getOrDefault(emptyList())
        }
    }

    fun adoptRoomLayout(
        roomId: Long,
        offer: com.eumeter.app.domain.usecase.RoomLayoutUseCase.Offer,
    ) {
        viewModelScope.launch {
            runCatching { roomLayouts.adopt(roomId, offer) }
                .onSuccess { _layoutOffers.value = emptyList() }
        }
    }

    // ── The HOME grid across devices ────────────────────────────────────
    // Same offer-never-impose rule, one level out: another device's
    // arrangement of your general space, named by which device and when.

    private val _homeLayoutOffers =
        MutableStateFlow<List<com.eumeter.app.domain.usecase.RoomLayoutUseCase.Offer>>(emptyList())
    val homeLayoutOffers: StateFlow<List<com.eumeter.app.domain.usecase.RoomLayoutUseCase.Offer>> =
        _homeLayoutOffers.asStateFlow()

    fun loadHomeLayoutOffers() {
        viewModelScope.launch {
            _homeLayoutOffers.value = runCatching {
                roomLayouts.homeOffersFor(settingsDataStore.knownWriters.first())
            }.getOrDefault(emptyList())
        }
    }

    fun adoptHomeLayout(offer: com.eumeter.app.domain.usecase.RoomLayoutUseCase.Offer) {
        viewModelScope.launch {
            runCatching { roomLayouts.adoptHome(offer) }
                .onSuccess { _homeLayoutOffers.value = emptyList() }
        }
    }

    fun setCurrentPage(page: Int) { activeRoomStore.setPage(page) }

    /** The panel just made from the add menu, for home to scroll to. */
    val revealPanelId: StateFlow<Long?> = activeRoomStore.revealPanelId
    fun panelRevealed(panelId: Long) { activeRoomStore.revealDone(panelId) }
    fun revealIsFresh(): Boolean = activeRoomStore.revealIsFresh()

    /** Distinct sorted pages of the given top-level panel list (always contains 0). */
    fun pagesOf(panels: List<PanelWithMetrics>): List<Int> =
        (panels.map { it.panel.gridPage } + 0).distinct().sorted()

    /** Swipe navigation: step to the adjacent existing page in [direction] (±1), if any. */
    fun stepPage(direction: Int) { pageBeside(direction)?.let { activeRoomStore.setPage(it) } }

    /** Is there a page on that side of the one shown? (A tile let go at the edge goes to one that exists.) */
    fun hasPageBeside(direction: Int): Boolean = pageBeside(direction) != null

    private fun pageBeside(direction: Int): Int? {
        val panels = (_uiState.value as? HomeUiState.Success)?.panels
            ?.filter {
                it.panel.roomId == activeRoomStore.activeRoomId.value &&
                    it.panel.drawerUid == activeRoomStore.activeDrawerUid.value
            } ?: return null
        val pages  = pagesOf(panels)
        val cur    = activeRoomStore.currentPage.value
        return if (direction > 0) pages.firstOrNull { it > cur } else pages.lastOrNull { it < cur }
    }

    /**
     * Edge-drop while dragging: moves [panelId] to the adjacent page in
     * [direction] (±1) — the next existing page, or a brand-new page beyond the
     * current extreme — placing it at the first free cell that fits its span.
     * The view follows the panel to its new page.
     */
    fun movePanelToAdjacentPage(panelId: Long, direction: Int) {
        viewModelScope.launch { movePageNow(panelId, direction) }
    }

    private suspend fun movePageNow(panelId: Long, direction: Int) {
        run {
            val panel     = panelRepository.getPanelById(panelId) ?: return@run
            // Pages and occupancy are PER surface: main home and each room
            // have independent page/grid spaces.
            val allPanels = panelRepository.observePanelsWithMetrics().first()
                .filter { it.panel.roomId == panel.roomId && it.panel.drawerUid == panel.drawerUid }
            val pages     = pagesOf(allPanels)
            val cur       = panel.gridPage
            val target    = com.eumeter.ui.model.neighbourPage(pages, cur, direction)
            val occupied = buildSet<Pair<Int, Int>> {
                allPanels.forEach { pwm ->
                    if (pwm.panel.gridPage != target || pwm.panel.id == panelId) return@forEach
                    for (r in 0 until pwm.panel.gridRowSpan)
                        for (c in 0 until pwm.panel.gridColSpan)
                            add((pwm.panel.gridCol + c) to (pwm.panel.gridRow + r))
                }
            }
            val cs = panel.gridColSpan
            val rs = panel.gridRowSpan
            var freeCol = 0; var freeRow = 0
            outer@ for (row in 0..999) {
                for (col in 0..(com.eumeter.ui.grid.GRID_COLUMNS - cs)) {
                    val fits = (0 until rs).all { dr -> (0 until cs).all { dc -> ((col + dc) to (row + dr)) !in occupied } }
                    if (fits) { freeCol = col; freeRow = row; break@outer }
                }
            }
            val before = snapshotSpotsOf(listOf(panel))
            panelRepository.updatePanel(panel.copy(gridPage = target, gridCol = freeCol, gridRow = freeRow))
            activeRoomStore.setPage(target)
            offerLayoutUndoIfMoved("Undo move", before)
        }
    }

    init {
        viewModelScope.launch {
            observePanels()
                // Write bursts (session clean-slate, tap streaks) collapse to
                // the latest snapshot instead of queueing N full recomputes.
                .conflate()
                .catch { e -> _uiState.value = HomeUiState.Error(com.eumeter.app.domain.plainError(e)) }
                .collect { panels ->
                    _uiState.value = HomeUiState.Success(panels)
                }
        }
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            // Full-table read + per-metric compute — never on main.
            while (true) {
                resetMetrics()
                delay(60_000L)
            }
        }
    }

    /**
     * Log a boolean value.
     * If [explicitValue] is non-null, log that value directly (for split-tap).
     * If null, toggle the current value (for simple whole-panel tap).
     *
     * [currentValue] is only a hint from the UI closure. It can be stale
     * because panelGestures' pointerInput captures the first composition's
     * lambda (key = metric.id to "toggle" doesn't restart between recompositions),
     * so subsequent taps would re-read the original snapshot. We re-query the
     * latest entry from the repo to guarantee a true toggle each tap — same
     * pattern as tapIncrement / tapIncrementNumeric.
     */
    fun tapBoolean(metricId: Long, currentValue: Boolean?, explicitValue: Boolean? = null) {
        if (!sessionGateOk(metricId)) return
        viewModelScope.launch {
            // the answer that stands now (answerStandingNow): a row its reset has cleared is not flipped
            val row = metricRepository.getLatestEntry(metricId)
            val latest = if (row == null) currentValue
                else com.eumeter.app.domain.answerStandingNow(metricRepository.getMetricById(metricId), row)
            val next   = explicitValue ?: !(latest ?: false)
            val entryId = logMetricEntry(metricId = metricId, valueBool = next)
            markRecentlyLogged(metricId, entryId)
        }
    }

    // Coalescing accumulators for tap-increment. Rapid taps accumulate into a single DB
    // write after a 50 ms debounce, preventing double-log when Flow hasn't re-emitted yet.
    private val incrementQueue    = mutableMapOf<Long, Long>()
    private val incrementNumQueue = mutableMapOf<Long, Double>()
    private val incrementJobs     = mutableMapOf<Long, Job>()
    private val incrementNumJobs  = mutableMapOf<Long, Job>()

    fun tapIncrement(metricId: Long, currentInt: Long?, increment: Long = 1L) {
        if (!sessionGateOk(metricId)) return
        incrementQueue[metricId] = (incrementQueue[metricId] ?: 0L) + increment
        incrementJobs[metricId]?.cancel()
        incrementJobs[metricId] = viewModelScope.launch {
            delay(50L)
            val acc      = incrementQueue.remove(metricId) ?: return@launch
            val metric   = metricRepository.getMetricById(metricId)
            val isAccum  = try {
                JSONObject(metric?.config ?: "{}").optBoolean("accumulate", metric?.inputType == Metric.InputType.INTEGER)
            } catch (_: Exception) { false }
            val valueInt = if (isAccum) acc else {
                // THE BASE IS THIS PERIOD'S. The newest row overall can be
                // yesterday's — after a reset, or after a zone jump crossed
                // the anchor — and building on it made one tap read as two
                // (a count of 1 from the day before, plus this tap, where
                // the panel had shown nothing). Only an entry inside the
                // metric's current period is a base; otherwise the shown
                // value (null after a reset = 0) is.
                val latest = metric?.let { latestEntryInPeriod(it) }?.valueInt ?: (currentInt ?: 0L)
                latest + acc
            }
            val entryId = logMetricEntry(metricId = metricId, valueInt = valueInt)
            markRecentlyLogged(metricId, entryId)
            incrementJobs.remove(metricId)
        }
    }

    /**
     * The newest USER entry of [metric] that is inside its CURRENT period —
     * fixed periods by the entry's recorded wall clock, rolling by elapsed
     * time (PeriodStart), none = the newest overall. Null when nothing in
     * this period has been logged yet.
     */
    private suspend fun latestEntryInPeriod(metric: Metric): MetricEntry? {
        val cfg = com.eumeter.ui.model.ConfigCache.parse(metric.config)
        val now = System.currentTimeMillis()
        val period = when (com.eumeter.app.domain.effectiveResetMode(cfg, metric.inputType)) {
            "fixed" -> com.eumeter.ui.time.PeriodStart.fixed(cfg.optString("periodResetAnchor", "04:00"), now)
            "rolling" -> com.eumeter.ui.time.PeriodStart.rolling(
                (cfg.optDouble("periodHours", 24.0) * 3_600_000.0).toLong(), now,
            )
            else -> com.eumeter.ui.time.PeriodStart.ALL
        }
        return metricRepository.observeEntriesForMetric(metric.id).first()
            .filter { !it.isReset && !it.isSummary && period.contains(it.timestamp, it.tzOffsetMin) }
            .maxWithOrNull(compareBy<MetricEntry> { it.timestamp }.thenBy { it.id })
    }

    fun tapIncrementNumeric(metricId: Long, currentNumeric: Double?, increment: Double = 1.0) {
        if (!sessionGateOk(metricId)) return
        incrementNumQueue[metricId] = (incrementNumQueue[metricId] ?: 0.0) + increment
        incrementNumJobs[metricId]?.cancel()
        incrementNumJobs[metricId] = viewModelScope.launch {
            delay(50L)
            val acc         = incrementNumQueue.remove(metricId) ?: return@launch
            val metric      = metricRepository.getMetricById(metricId)
            val isAccum     = try {
                JSONObject(metric?.config ?: "{}").optBoolean("accumulate", false)
            } catch (_: Exception) { false }
            val valueNumeric = if (isAccum) acc else {
                // This period's base only — see tapIncrement.
                val latest = metric?.let { latestEntryInPeriod(it) }?.valueNumeric ?: (currentNumeric ?: 0.0)
                latest + acc
            }
            val entryId = logMetricEntry(metricId = metricId, valueNumeric = valueNumeric)
            markRecentlyLogged(metricId, entryId)
            incrementNumJobs.remove(metricId)
        }
    }

    fun logString(metricId: Long, text: String) {
        if (!sessionGateOk(metricId)) return
        viewModelScope.launch {
            val entryId = logMetricEntry(metricId = metricId, valueText = text)
            markRecentlyLogged(metricId, entryId)
        }
    }

    fun logMultipleChoice(metricId: Long, selected: String) {
        if (!sessionGateOk(metricId)) return
        viewModelScope.launch {
            val entryId = logMetricEntry(metricId = metricId, valueText = selected)
            markRecentlyLogged(metricId, entryId)
        }
    }

    fun logNumericValue(metricId: Long, value: Double) {
        if (!sessionGateOk(metricId)) return
        viewModelScope.launch {
            val entryId = logMetricEntry(metricId = metricId, valueNumeric = value)
            markRecentlyLogged(metricId, entryId)
        }
    }

    fun logIntValue(metricId: Long, value: Long) {
        if (!sessionGateOk(metricId)) return
        viewModelScope.launch {
            val entryId = logMetricEntry(metricId = metricId, valueInt = value)
            markRecentlyLogged(metricId, entryId)
        }
    }

    /**
     * Snapshot of a recently removed panel so the user can undo the deletion.
     * Captures both the [Panel] (for grid placement) and the metric IDs that
     * were assigned to it so re-insert restores the original metric set.
     * [archivedMetricIds] holds metrics that were auto-archived as part of the
     * deletion (because they had no other home panel) — undo must unarchive them.
     */
    data class RemovedPanelSnapshot(
        val panel: Panel,
        val metricIds: List<Long>,
        val archivedMetricIds: List<Long> = emptyList(),
        /** Metrics the removal sent to Unsorted → where they were filed before (null = home). */
        val refiled: Map<Long, String?> = emptyMap(),
        /** The empty cabinet whose last door this was — deleted with it, revived by Undo. */
        val removedDrawerUid: String? = null,
        /** WHAT WAS INSIDE (Jim, 2026-11-09): a drawer's child panels, in
         *  order, each with its metrics and its own children. Undo used to
         *  bring back the drawer alone — an empty one. */
        val children: List<ChildSnap> = emptyList(),
        /** The removed-drawers shelf entry this is, if it was shelved. */
        val id: String = java.util.UUID.randomUUID().toString(),
    )
    data class ChildSnap(val panel: Panel, val metricIds: List<Long>, val children: List<ChildSnap> = emptyList())

    /** The subtree under [pwm], doors left out (they detach onto the grid and survive). */
    private fun snapChildren(pwm: PanelWithMetrics): List<ChildSnap> =
        pwm.childPanels.sortedBy { it.panel.positionInParent }.mapNotNull { c ->
            val door = c.metrics.isEmpty() && runCatching {
                org.json.JSONObject(c.panel.displayConfig.ifBlank { "{}" })
                    .let { o -> o.optLong("roomDoorFor", -1L) > 0 || o.optString("drawerDoorFor", "").isNotBlank() }
            }.getOrDefault(false)
            if (door) null else ChildSnap(
                c.panel,
                c.metrics.sortedBy { c.metricPositions[it.id] ?: Int.MAX_VALUE }.map { it.id },
                snapChildren(c),
            )
        }

    private fun panelJson(p: Panel) = org.json.JSONObject()
        .put("gridCol", p.gridCol).put("gridRow", p.gridRow).put("gridColSpan", p.gridColSpan).put("gridRowSpan", p.gridRowSpan)
        .put("gridPage", p.gridPage).put("displayConfig", p.displayConfig).put("sortOrder", p.sortOrder)
        .put("positionInParent", p.positionInParent)
        .apply { p.roomId?.let { put("roomId", it) }; p.drawerUid?.let { put("drawerUid", it) } }
    private fun panelOf(o: org.json.JSONObject) = Panel(
        gridCol = o.optInt("gridCol"), gridRow = o.optInt("gridRow"),
        gridColSpan = o.optInt("gridColSpan", 1), gridRowSpan = o.optInt("gridRowSpan", 1), gridPage = o.optInt("gridPage", 0),
        displayConfig = o.optString("displayConfig", "{}"), sortOrder = o.optInt("sortOrder", 0),
        positionInParent = o.optInt("positionInParent", 0),
        roomId = if (o.has("roomId")) o.optLong("roomId") else null,
        drawerUid = o.optString("drawerUid", "").takeIf { it.isNotBlank() },
    )
    /** This device's panels as a layout row (the shape every device syncs), for LayoutDiff. */
    private fun layoutRowOf(tops: List<PanelWithMetrics>, uidOf: Map<Long, String>): org.json.JSONObject {
        val panels = org.json.JSONArray(); val links = org.json.JSONArray()
        fun walk(pwm: PanelWithMetrics) {
            val p = pwm.panel
            panels.put(panelJson(p).put("id", p.id).put("parentPanelId", p.parentPanelId ?: org.json.JSONObject.NULL))
            pwm.metrics.forEach { m ->
                uidOf[m.id]?.let { links.put(org.json.JSONObject().put("panelId", p.id).put("metricUid", it).put("position", pwm.metricPositions[m.id] ?: 0)) }
            }
            pwm.childPanels.forEach { walk(it) }
        }
        tops.forEach { walk(it) }
        return org.json.JSONObject().put("panels", panels).put("panelMetrics", links)
    }

    /** THE REMOVED-PANELS SHELF (RemovedPanelsStore ⇄ the record's table), for the gear's list. */
    val removedPanels: StateFlow<List<com.eumeter.ui.cabinet.RemovedPanelItem>> = removedPanelsStore.rows
        .map { rows ->
            com.eumeter.app.domain.sync.LayoutDiff.live(rows, System.currentTimeMillis())
                .filter { it.optString("roomUid", "") == "" }
                .map { com.eumeter.ui.cabinet.RemovedPanelItem(it.optString("uid"), com.eumeter.app.domain.sync.LayoutDiff.shownName(it), com.eumeter.app.domain.sync.LayoutDiff.shownKind(it), it.optInt("count"), it.optLong("removedAt")) }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Put a shelved panel back as it was — where it stood if that is free, else the first free slot — and retire the row everywhere. */
    fun restoreRemovedPanel(uid: String) {
        viewModelScope.launch {
            val row = removedPanelsStore.rows.value.firstOrNull { it.optString("uid") == uid } ?: return@launch
            val snapshot = row.optJSONObject("snapshot") ?: return@launch
            val snap = snapshotFromLayout(snapshot) ?: return@launch
            removedPanelsStore.markRestored(uid)
            restoreSnapshot(snap)
        }
    }

    /** A layout-style snapshot (panels + links by metric uid) → this device's snapshot shape, archived metrics revived. */
    private suspend fun snapshotFromLayout(snapshot: org.json.JSONObject): RemovedPanelSnapshot? {
        val panels = snapshot.optJSONArray("panels")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
        val links = snapshot.optJSONArray("links")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
        val root = panels.firstOrNull() ?: return null
        val all = metricDao.getAllLiveSuspend()
        val idOf = all.associate { it.uid to it.id }
        val archived = all.filter { it.isArchived }.map { it.id }.toSet()
        val byParent = panels.filter { it.opt("parentPanelId") is Number }.groupBy { (it.opt("parentPanelId") as Number).toLong() }
        fun ids(panelId: Long) = links.filter { it.optLong("panelId") == panelId }.sortedBy { it.optInt("position") }
            .mapNotNull { idOf[it.optString("metricUid")] }
        fun children(panelId: Long): List<ChildSnap> = byParent[panelId].orEmpty().sortedBy { it.optInt("positionInParent") }
            .map { c -> ChildSnap(panelOf(c), ids(c.optLong("id")), children(c.optLong("id"))) }
        fun allIds(c: List<ChildSnap>): List<Long> = c.flatMap { it.metricIds + allIds(it.children) }
        val rootIds = ids(root.optLong("id"))
        val kids = children(root.optLong("id"))
        return RemovedPanelSnapshot(
            panel = panelOf(root),
            metricIds = rootIds,
            archivedMetricIds = (rootIds + allIds(kids)).filter { it in archived },
            children = kids,
        )
    }

    /** Re-creates [snap]: the panel, then its children inside it, in order. */
    private suspend fun restoreSnapshot(snap: RemovedPanelSnapshot) {
        // The cabinet first: a door back to a tombstoned cabinet leads nowhere.
        snap.removedDrawerUid?.let { uid ->
            drawerDao.getByUid(uid)?.takeIf { it.deletedAt != null }?.let { drawerDao.update(it.copy(deletedAt = null)) }
        }
        snap.archivedMetricIds.forEach { metricRepository.setArchived(it, false) }
        settingsDataStore.clearUnpanelled(snap.metricIds + snap.archivedMetricIds)
        suspend fun live(ids: List<Long>) = ids.filter { metricRepository.getMetricById(it) != null }
        // Where it stood, if that is still free; else the first free slot on its surface.
        val p = snap.panel
        val all = panelRepository.observePanelsWithMetrics().first()
        val occupied = com.eumeter.ui.grid.GridEdit.occupiedCells(
            all.filter {
                it.panel.parentPanelId == null && it.panel.gridPage == p.gridPage &&
                    it.panel.roomId == p.roomId && it.panel.drawerUid == p.drawerUid
            }.map { com.eumeter.ui.grid.GridEdit.Box(it.panel.id, it.panel.gridCol, it.panel.gridRow, it.panel.gridColSpan, it.panel.gridRowSpan) },
        )
        val wanted = (0 until p.gridRowSpan).flatMap { dr -> (0 until p.gridColSpan).map { dc -> (p.gridCol + dc) to (p.gridRow + dr) } }
        val placed = if (wanted.none { it in occupied }) p else {
            val (c, r) = firstFreeOn(com.eumeter.app.domain.usecase.Surface(p.roomId, p.drawerUid), p.gridPage, p.gridColSpan, p.gridRowSpan)
            p.copy(gridCol = c, gridRow = r)
        }
        val rootId = panelRepository.insertPanel(placed.copy(id = 0, parentPanelId = null), live(snap.metricIds))
        suspend fun insertChildren(parentId: Long, children: List<ChildSnap>) {
            for (c in children.sortedBy { it.panel.positionInParent }) {
                val id = panelRepository.insertPanel(c.panel.copy(id = 0, parentPanelId = null, positionInParent = 0), live(c.metricIds))
                panelRepository.nestPanelInside(id, parentId)
                insertChildren(id, c.children)
            }
        }
        insertChildren(rootId, snap.children)
        // THE REPAIR'S SLABS GO (Jim, 2026-11-09: "you just slapped the
        // apps that were in the drawer onto home"): while the drawer was
        // missing, RepairArchiveInvariant gave its panel-less things their
        // own 2×2 panels. Now that they are back inside, a loose panel that
        // holds exactly one of them, and nothing else, is that duplicate.
        fun allIds(c: List<ChildSnap>): List<Long> = c.flatMap { it.metricIds + allIds(it.children) }
        val restoredIds = (snap.metricIds + allIds(snap.children)).toSet()
        panelRepository.observePanelsWithMetrics().first()
            .filter { it.panel.id != rootId && it.panel.parentPanelId == null && it.childPanels.isEmpty() &&
                it.panel.roomId == p.roomId && it.panel.drawerUid == p.drawerUid &&
                it.metrics.size == 1 && it.metrics[0].id in restoredIds &&
                !com.eumeter.ui.model.DrawerPanel.isDrawer(it.panel.displayConfig) }
            .forEach { panelRepository.deletePanel(it.panel) }
        // Out of Unsorted again: filed where it was, and the filing panel
        // Unsorted gave it goes (the restored panel is its home again).
        for ((id, prev) in snap.refiled) {
            val m = metricRepository.getMetricById(id) ?: continue
            val now = com.eumeter.app.domain.model.Filing.drawerUidOf(m.config) ?: continue
            metricRepository.updateMetric(m.copy(config =
                if (prev == null) com.eumeter.app.domain.model.Filing.fileAtHome(m.config)
                else com.eumeter.app.domain.model.Filing.file(m.config, prev)))
            panelRepository.observePanelsWithMetrics().first()
                .filter { it.panel.parentPanelId == null && it.panel.drawerUid == now && it.childPanels.isEmpty() && it.metrics.map { x -> x.id } == listOf(id) }
                .forEach { panelRepository.deletePanel(it.panel) }
        }
    }

    private val _lastRemovedPanel = MutableStateFlow<RemovedPanelSnapshot?>(null)
    val lastRemovedPanel: StateFlow<RemovedPanelSnapshot?> = _lastRemovedPanel.asStateFlow()

    /** Removing a SHARED room's door is ambiguous — did they mean to leave
     *  the room, or just tidy the grid? Ask (Jim), instead of guessing. */
    data class DoorPrompt(val panelId: Long, val roomId: Long, val roomName: String)

    private val _doorLeavePrompt = MutableStateFlow<DoorPrompt?>(null)
    val doorLeavePrompt: StateFlow<DoorPrompt?> = _doorLeavePrompt.asStateFlow()

    fun dismissDoorPrompt() {
        _doorLeavePrompt.value = null
    }

    /** Leave the shared room from the door prompt: full leave semantics. */
    fun leaveRoomFromPrompt(prompt: DoorPrompt) {
        _doorLeavePrompt.value = null
        deleteRoom(prompt.roomId)
    }

    fun removeDoorOnly(prompt: DoorPrompt) {
        _doorLeavePrompt.value = null
        removePanel(prompt.panelId, skipDoorPrompt = true)
    }

    /**
     * REMOVING A PANEL IS CASUAL; ARCHIVING IS NOT (Jim, 2026-10-25,
     * 2026-10-31). A window — a panel of something that lives elsewhere too
     * — goes at once, with the undo chip. Anything a removal would leave on
     * NO panel anywhere is asked about first, ONE BY ONE, before anything
     * changes:
     *  - a note: "Move to Unsorted" or "Archive" ("deleting a notes panel
     *    that is the only one should directly ask archive or move to
     *    unsorted across cases"); already in Unsorted: keep it there or
     *    archive;
     *  - a tracker (truly archived otherwise): "Keep" or "Archive" — kept
     *    where the removed panel stood (a drawer's Remove all: where the
     *    drawer was, or its parent drawer), or simply not removed;
     *  - apps and widgets go quietly (the app is still in the drawer).
     * Cancel changes nothing.
     */
    data class RemovalItem(
        val metricId: Long,
        val name: String,
        val isNote: Boolean,
        /** A note already filed in Unsorted: "keep" means it stays there. */
        val inUnsorted: Boolean,
    )

    sealed interface RemovalAction {
        data class Panel(val panelId: Long) : RemovalAction
        data class FromDrawer(val drawerId: Long, val metricId: Long) : RemovalAction
        data class Organise(val items: List<OrgItem>) : RemovalAction
    }

    data class RemovalReview(
        val items: List<RemovalItem>,
        val action: RemovalAction,
        /** What "Keep" does to a tracker here, in words. */
        val keepMeans: String,
    )

    private val _removalReview = MutableStateFlow<RemovalReview?>(null)
    val removalReview: StateFlow<RemovalReview?> = _removalReview.asStateFlow()

    fun dismissRemovalReview() { _removalReview.value = null }

    /** Answered: metricId → true = archive, false = keep (Unsorted for a note). */
    fun answerRemovalReview(review: RemovalReview, archive: Map<Long, Boolean>) {
        _removalReview.value = null
        when (val a = review.action) {
            is RemovalAction.Panel -> removePanel(a.panelId, skipDoorPrompt = true, drawerAnswered = true, decisions = archive)
            is RemovalAction.FromDrawer -> removeFromDrawer(a.drawerId, a.metricId, decisions = archive)
            is RemovalAction.Organise -> viewModelScope.launch { organiseRemoveNow(a.items, archive) }
        }
    }

    /** The [orphans] split: (widgets to archive quietly, things to ask about). */
    private suspend fun reviewOrphans(orphans: Collection<Long>): Pair<List<Long>, List<RemovalItem>> {
        // REMOVING A PANEL NEVER ARCHIVES, NEVER ASKS (Jim, 2026-11-07:
        // "we are explicitly enabling deleting panels without automatically
        // archiving the things they linked to … making it easy to quickly
        // find the stuff without a panel would be useful"). The thing stays
        // in the record exactly as housed, with no panel here; the gear's
        // "No panel here" lists it with Put here / Archive / Open. Only an
        // app/widget tile goes quietly to the archive — the app is still in
        // the drawer, and the undo brings the tile back.
        val quiet = mutableListOf<Long>()
        val left = mutableListOf<Long>()
        for (id in orphans) {
            val m = metricRepository.getMetricById(id) ?: continue
            if (m.inputType == Metric.InputType.WIDGET) quiet += id else left += id
        }
        settingsDataStore.markUnpanelled(left)
        return quiet to emptyList()
    }

    /** Notes kept → filed into Unsorted (unless already there); returns what was refiled. */
    private suspend fun fileIntoUnsorted(ids: Collection<Long>): Map<Long, String?> {
        val refiled = LinkedHashMap<Long, String?>()
        for (id in ids) {
            val m = metricRepository.getMetricById(id) ?: continue
            val unsorted = repairCabinets.ensureUnsorted(fileNote.recordRoomUidOf(id)).uid
            val was = com.eumeter.app.domain.model.Filing.drawerUidOf(m.config)
            if (was != unsorted) { fileNote.move(m, unsorted); refiled[id] = was }
        }
        if (ids.isNotEmpty()) runCatching { repairCabinets() }   // the filing panels move could not carry
        return refiled
    }

    /**
     * THE X ON ONE THING INSIDE A DRAWER (Jim, 2026-10-31: "X if there
     * should mean remove panel as it always does"; taking it out is the
     * pop-out icon). A window goes at once; the only place it lived is
     * asked about (RemovalReview) — a kept tracker simply stays.
     */
    fun removeFromDrawer(drawerId: Long, metricId: Long, decisions: Map<Long, Boolean>? = null) {
        viewModelScope.launch {
            val all = panelRepository.observePanelsWithMetrics().first()
            val drawer = findAnywhere(drawerId, all) ?: return@launch
            val elsewhere = idsOutside(drawerId, all) + drawer.childPanels.flatMap { it.allMetricIds() }
            val (quiet, ask) = if (metricId !in elsewhere) reviewOrphans(listOf(metricId)) else emptyList<Long>() to emptyList()
            if (ask.isNotEmpty() && decisions == null) {
                _removalReview.value = RemovalReview(ask, RemovalAction.FromDrawer(drawerId, metricId), "it stays in the drawer")
                return@launch
            }
            val item = ask.firstOrNull()
            if (item != null && !item.isNote && decisions?.get(metricId) != true) return@launch   // kept: nothing removed
            panelRepository.updatePanelMetrics(drawerId, drawer.metrics.map { it.id }.filter { it != metricId })
            quiet.forEach { metricRepository.setArchived(it, true) }
            if (item != null) {
                if (decisions?.get(metricId) == true) metricRepository.setArchived(metricId, true)
                else fileIntoUnsorted(listOf(metricId))
            }
        }
    }

    /** Metric ids on any panel OUTSIDE the subtree rooted at [panelId]. */
    private fun idsOutside(panelId: Long, list: List<PanelWithMetrics>): Set<Long> {
        val out = HashSet<Long>()
        fun walk(p: PanelWithMetrics) {
            if (p.panel.id == panelId) return
            p.metrics.forEach { out += it.id }
            p.childPanels.forEach { walk(it) }
        }
        list.forEach { walk(it) }
        return out
    }

    /**
     * THE X ON A DRAWER asks first (Jim, 2026-10-31: "doesn't ask about
     * whether to remove inside panels or drop them outside of deleted
     * drawer"): keep what is inside — it lands where the drawer stood (a
     * drawer in a drawer empties into its parent) — or remove it all.
     */
    data class DrawerRemoveAsk(val panelId: Long, val name: String, val count: Int)

    private val _drawerRemoveAsk = MutableStateFlow<DrawerRemoveAsk?>(null)
    val drawerRemoveAsk: StateFlow<DrawerRemoveAsk?> = _drawerRemoveAsk.asStateFlow()
    fun dismissDrawerRemoveAsk() { _drawerRemoveAsk.value = null }

    /** Answered: [keep] = spill the contents out, then remove the empty drawer. */
    fun answerDrawerRemoveAsk(ask: DrawerRemoveAsk, keep: Boolean) {
        _drawerRemoveAsk.value = null
        if (!keep) { removePanel(ask.panelId, skipDoorPrompt = true, drawerAnswered = true); return }
        viewModelScope.launch {
            val all = panelRepository.observePanelsWithMetrics().first()
            val drawer = findAnywhere(ask.panelId, all) ?: return@launch
            val parentId = drawer.panel.parentPanelId
            if (parentId != null) {
                val parent = findAnywhere(parentId, all) ?: return@launch
                panelRepository.updatePanelMetrics(parentId, (parent.metrics.map { it.id } + drawer.metrics.map { it.id }).distinct())
                panelRepository.updatePanelMetrics(drawer.panel.id, emptyList())
                drawer.childPanels.forEach { panelRepository.nestPanelInside(it.panel.id, parentId) }
            } else {
                val p = drawer.panel
                val occupied = com.eumeter.ui.grid.GridEdit.occupiedCells(
                    all.filter {
                        it.panel.id != p.id && it.panel.parentPanelId == null && it.panel.gridPage == p.gridPage &&
                            it.panel.roomId == p.roomId && it.panel.drawerUid == p.drawerUid
                    }.map { com.eumeter.ui.grid.GridEdit.Box(it.panel.id, it.panel.gridCol, it.panel.gridRow, it.panel.gridColSpan, it.panel.gridRowSpan) },
                ).toMutableSet()
                fun take(cs: Int, rs: Int): Pair<Int, Int> {
                    val (c, r) = com.eumeter.ui.grid.GridEdit.firstFreeCell(cs, rs, occupied)
                    for (dr in 0 until rs) for (dc in 0 until cs) occupied += (c + dc) to (r + dr)
                    return c to r
                }
                // In the drawer's own order, from where the drawer stood.
                panelRepository.updatePanelMetrics(p.id, emptyList())
                val order = drawer.metrics.map { m -> (drawer.metricPositions[m.id] ?: Int.MAX_VALUE) to m } +
                    drawer.childPanels.map { c -> c.panel.positionInParent to c }
                for ((_, thing) in order.sortedBy { it.first }) {
                    if (thing is Metric) {
                        val (c, r) = take(1, 1)
                        panelRepository.insertPanel(
                            Panel(gridCol = c, gridRow = r, gridColSpan = 1, gridRowSpan = 1, gridPage = p.gridPage,
                                roomId = p.roomId, drawerUid = p.drawerUid),
                            listOf(thing.id),
                        )
                    } else if (thing is PanelWithMetrics) {
                        val cs = thing.panel.gridColSpan.coerceIn(1, 2); val rs = thing.panel.gridRowSpan.coerceIn(1, 2)
                        val (c, r) = take(cs, rs)
                        panelRepository.detachChildPanel(thing.panel.id)
                        panelRepository.getPanelById(thing.panel.id)?.let {
                            panelRepository.updatePanel(it.copy(gridCol = c, gridRow = r, gridPage = p.gridPage, gridColSpan = cs, gridRowSpan = rs))
                        }
                    }
                }
            }
            panelRepository.getPanelById(ask.panelId)?.let { panelRepository.deletePanel(it) }
        }
    }

    /** The last door of an EMPTY cabinet is going: the door alone, or the cabinet with it? */
    data class CabinetDoorAsk(val panelId: Long, val drawerUid: String, val name: String)
    private val _cabinetDoorAsk = MutableStateFlow<CabinetDoorAsk?>(null)
    val cabinetDoorAsk: StateFlow<CabinetDoorAsk?> = _cabinetDoorAsk.asStateFlow()
    fun dismissCabinetDoorAsk() { _cabinetDoorAsk.value = null }
    fun answerCabinetDoorAsk(ask: CabinetDoorAsk, deleteCabinet: Boolean) {
        _cabinetDoorAsk.value = null
        removePanel(ask.panelId, cabinetAnswer = deleteCabinet)
    }

    fun removePanel(
        panelId: Long, skipDoorPrompt: Boolean = false, drawerAnswered: Boolean = false,
        /** The answered RemovalReview: metricId → archive (true) / keep (false). */
        decisions: Map<Long, Boolean>? = null,
        /** The answered CabinetDoorAsk: delete the empty cabinet too (true) or keep it (false). */
        cabinetAnswer: Boolean? = null,
    ) {
        viewModelScope.launch {
            val allPanels = panelRepository.observePanelsWithMetrics().first()
            val pwm = findAnywhere(panelId, allPanels) ?: return@launch
            if (!drawerAnswered && decisions == null && isDrawerLike(pwm)) {
                val count = pwm.metrics.size + pwm.childPanels.size
                if (count > 0) { _drawerRemoveAsk.value = DrawerRemoveAsk(panelId, drawerNameOf(pwm), count); return@launch }
            }
            // THE LAST DOOR OF AN EMPTY CABINET ASKS (Jim, 2026-11-07): the
            // same ✕ means "off my grid for now" to one person and "I never
            // wanted this cabinet" to another, and only they know which.
            val bareDoorUid = runCatching { org.json.JSONObject(pwm.panel.displayConfig).optString("drawerDoorFor", "") }.getOrDefault("")
                .takeIf { it.isNotBlank() && pwm.metrics.isEmpty() && pwm.childPanels.isEmpty() }
            if (cabinetAnswer == null && bareDoorUid != null &&
                !com.eumeter.app.domain.sync.SyncStamp.isUnsortedUid(bareDoorUid, drawerDao.getByUid(bareDoorUid)?.roomUid)
            ) {
                fun doorsTo(p: PanelWithMetrics): Int =
                    (if (p.panel.id != panelId && runCatching { org.json.JSONObject(p.panel.displayConfig).optString("drawerDoorFor", "") }.getOrDefault("") == bareDoorUid) 1 else 0) +
                        p.childPanels.sumOf { doorsTo(it) }
                if (allPanels.sumOf { doorsTo(it) } == 0 && drawerAdmin.isEmptyTrace(bareDoorUid)) {
                    _cabinetDoorAsk.value = CabinetDoorAsk(panelId, bareDoorUid, drawerDao.getByUid(bareDoorUid)?.name ?: "cabinet")
                    return@launch
                }
            }
            if (!skipDoorPrompt) {
                val doorRoomId = runCatching {
                    org.json.JSONObject(pwm.panel.displayConfig).optLong("roomDoorFor", -1L)
                }.getOrDefault(-1L)
                if (doorRoomId > 0) {
                    val room = roomDao.getRoomById(doorRoomId)
                    val shared = room != null && (
                        runCatching {
                            org.json.JSONObject(room.config).optBoolean("sharedLive")
                        }.getOrDefault(false) || room.uid in linkedRoomUids.value
                        )
                    if (shared) {
                        _doorLeavePrompt.value =
                            DoorPrompt(panelId, doorRoomId, room!!.name)
                        return@launch
                    }
                }
            }
            // WHAT WOULD BE LEFT ON NO PANEL, asked about before anything
            // changes (RemovalReview). Apps and widgets go quietly (the app
            // is still in the app drawer; the removal's undo brings them back).
            val idsInSubtree = pwm.allMetricIds()
            val (quiet, ask) = reviewOrphans(idsInSubtree - idsOutside(panelId, allPanels))
            if (ask.isNotEmpty() && decisions == null) {
                val parentName = pwm.panel.parentPanelId?.let { findAnywhere(it, allPanels) }?.let { drawerNameOf(it) }
                _removalReview.value = RemovalReview(
                    ask, RemovalAction.Panel(panelId),
                    keepMeans = when {
                        !isDrawerLike(pwm) && pwm.metrics.size <= 1 -> "the tile stays"
                        parentName != null -> "it goes into $parentName"
                        else -> "it stays where the tile was"
                    },
                )
                return@launch
            }
            val archive = ask.filter { decisions?.get(it.metricId) == true }.map { it.metricId }
            val keepNotes = ask.filter { it.isNote && decisions?.get(it.metricId) != true }.map { it.metricId }
            val keepTrackers = ask.filter { !it.isNote && decisions?.get(it.metricId) != true }.map { it.metricId }
            // A lone tracker kept: the panel simply stays.
            if (!isDrawerLike(pwm) && pwm.metrics.size <= 1 && keepTrackers.isNotEmpty()) return@launch
            // NESTED DOORS ARE SACRED: removing a compound must never take a
            // room's door down with it. Every door in the subtree detaches
            // back onto the grid before the panel goes.
            suspend fun detachDoors(p: com.eumeter.app.domain.model.PanelWithMetrics) {
                p.childPanels.forEach { c ->
                    val cDoor = c.metrics.isEmpty() && runCatching {
                        org.json.JSONObject(c.panel.displayConfig)
                            .let { o -> o.optLong("roomDoorFor", -1L) > 0 || o.optString("drawerDoorFor", "").isNotBlank() }
                    }.getOrDefault(false)
                    if (cDoor) panelRepository.detachChildPanel(c.panel.id)
                    else detachDoors(c)
                }
            }
            detachDoors(pwm)
            panelRepository.deletePanel(pwm.panel)
            // AN EMPTY CABINET WITH NO DOOR LEFT IS A TRACE, NOT A CABINET
            // (Jim, 2026-11-06: "accidentally adding a new cabinet and
            // immediately deleting it leaves a disproportional trace on the
            // record and search") — but only when the person SAID so
            // (CabinetDoorAsk, 2026-11-07): "Delete cabinet" deletes the row
            // as the row menu does; "Remove door" leaves the empty cabinet
            // in the record, out of view. Unsorted never goes.
            var droppedCabinet: String? = null
            if (cabinetAnswer == true && bareDoorUid != null) {
                drawerAdmin.delete(bareDoorUid)
                droppedCabinet = bareDoorUid
            }
            (quiet + archive).forEach { metricRepository.setArchived(it, true) }
            val refiled = fileIntoUnsorted(keepNotes)
            // KEPT TRACKERS: into the parent drawer, or loose where the panel stood.
            val parentId = pwm.panel.parentPanelId
            if (keepTrackers.isNotEmpty()) {
                if (parentId != null) {
                    findAnywhere(parentId, panelRepository.observePanelsWithMetrics().first())?.let { parent ->
                        panelRepository.updatePanelMetrics(parentId, (parent.metrics.map { it.id } + keepTrackers).distinct())
                    }
                } else for (id in keepTrackers) {
                    val p = pwm.panel
                    val (c, r) = firstFreeOn(com.eumeter.app.domain.usecase.Surface(p.roomId, p.drawerUid), p.gridPage, 1, 1)
                    panelRepository.insertPanel(
                        Panel(gridCol = c, gridRow = r, gridColSpan = 1, gridRowSpan = 1, gridPage = p.gridPage,
                            roomId = p.roomId, drawerUid = p.drawerUid),
                        listOf(id),
                    )
                }
            }
            val snap = RemovedPanelSnapshot(
                panel             = pwm.panel,
                metricIds         = pwm.metrics.sortedBy { pwm.metricPositions[it.id] ?: Int.MAX_VALUE }.map { it.id }.filter { it !in keepTrackers },
                archivedMetricIds = quiet + archive,
                refiled           = refiled,
                removedDrawerUid  = droppedCabinet,
                children          = snapChildren(pwm),
            )
            _lastRemovedPanel.value = snap
            // The record's removed-panels shelf notes what went (the layout diff in init), on every device.
        }
    }

    /**
     * TIDY A CABINET'S SURFACE (Jim, 2026-10-25: "tons of weird super dead
     * space" in a cabinet never rearranged, and "loose notes shouldn't
     * appear in front of folders"). Per page: the doors first, then
     * everything else, each group in its present reading order, packed
     * from the top-left with no gaps. Spans are kept. Only asked for —
     * never a standing rule, since a gap someone leaves is theirs.
     */
    fun tidyDrawerSurface(drawerUid: String) {
        viewModelScope.launch {
            val tops = panelRepository.observePanelsWithMetrics().first()
                .filter { it.panel.parentPanelId == null && it.panel.drawerUid == drawerUid }
            fun isDoor(pwm: PanelWithMetrics): Boolean = pwm.metrics.isEmpty() && pwm.childPanels.isEmpty() &&
                com.eumeter.ui.model.ConfigCache.parse(pwm.panel.displayConfig).let { o ->
                    o.optLong("roomDoorFor", -1L) > 0 || o.optString("drawerDoorFor", "").isNotBlank()
                }
            tops.groupBy { it.panel.gridPage }.forEach { (_, group) ->
                val ordered = group.sortedWith(
                    compareBy<PanelWithMetrics>({ if (isDoor(it)) 0 else 1 }, { it.panel.gridRow }, { it.panel.gridCol }),
                )
                val occupied = mutableSetOf<Pair<Int, Int>>()
                for (pwm in ordered) {
                    val p = pwm.panel
                    val (c, r) = com.eumeter.ui.grid.GridEdit.firstFreeCell(p.gridColSpan, p.gridRowSpan, occupied)
                    for (dr in 0 until p.gridRowSpan) for (dc in 0 until p.gridColSpan) occupied += (c + dc) to (r + dr)
                    if (c != p.gridCol || r != p.gridRow) panelRepository.updatePanel(p.copy(gridCol = c, gridRow = r))
                }
            }
        }
    }

    /** Re-inserts the most recently removed panel with its original metrics — and, for a drawer, everything inside it. */
    fun undoLastRemove() {
        val snap = _lastRemovedPanel.value ?: return
        _lastRemovedPanel.value = null
        viewModelScope.launch {
            restoreSnapshot(snap)
            // The shelf row the diff wrote for this removal is done with.
            fun allIds(c: List<ChildSnap>): List<Long> = c.flatMap { it.metricIds + allIds(it.children) }
            val uidOf = metricDao.getAllLiveSuspend().associate { it.id to it.uid }
            val sig = (snap.metricIds + allIds(snap.children)).mapNotNull { uidOf[it] }.sorted().joinToString(",")
            com.eumeter.app.domain.sync.LayoutDiff.live(removedPanelsStore.rows.value, System.currentTimeMillis())
                .filter { it.optString("sig") == sig }.forEach { removedPanelsStore.markRestored(it.optString("uid")) }
        }
    }

    /** Clears the pending remove-undo without restoring. */
    fun clearRemoveUndo() { _lastRemovedPanel.value = null }

    /** Removes metricId from the compound panel and creates a new standalone panel for it. */
    // ── ORGANISE (OrganiseModel.kt) ─────────────────────────────────────────

    /**
     * WHERE ELSE each thing lives, outside this layer (Jim, 2026-10-31:
     * "still telling me things live nowhere else that do have homes
     * elsewhere"): item key ("a:pkg" / "m:id", as buildOrgItems keys them)
     * → the names of the other surfaces holding it — home, a room, a
     * cabinet. "Nowhere" then means nowhere in the record, not just off
     * this layer. Rooms and cabinets are named, never opened up.
     */
    suspend fun organiseElsewhere(): Map<String, com.eumeter.ui.organise.OrgAway> {
        val here = activeSurface()
        val all = panelRepository.observePanelsWithMetrics().first()
        val roomNames = rooms.value
        val cabinets = drawers.value
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val others = all.filter { it.panel.parentPanelId == null }
                .sortedWith(compareBy({ it.panel.roomId ?: -1L }, { it.panel.drawerUid ?: "" }, { it.panel.gridPage }, { it.panel.gridRow }, { it.panel.gridCol }))
                .mapNotNull { top ->
                    val p = top.panel
                    if (p.roomId == here.roomId && p.drawerUid == here.drawerUid) return@mapNotNull null
                    val name = when {
                        p.drawerUid != null -> cabinets[p.drawerUid]?.name ?: return@mapNotNull null
                        p.roomId != null -> roomNames[p.roomId]?.name ?: return@mapNotNull null
                        else -> "Home"
                    }
                    // ROOM SEPARATION: another record's things are only named (ui-core's orgElsewhere).
                    com.eumeter.ui.organise.OrgOtherPanel(name, top.toPanelWithContent(), sameRecord = p.roomId == here.roomId)
                }
            com.eumeter.ui.organise.orgElsewhere(others)
        }
    }

    private fun findAnywhere(id: Long, list: List<PanelWithMetrics>): PanelWithMetrics? {
        for (p in list) { if (p.panel.id == id) return p; findAnywhere(id, p.childPanels)?.let { return it } }
        return null
    }

    /** One place emptied: a loose panel goes; a drawer keeps the rest and
     *  stays a drawer even down to one thing or none. */
    private suspend fun organiseLeave(place: OrgPlace) {
        val all = panelRepository.observePanelsWithMetrics().first()
        val mid = place.metricId ?: return
        val holder = findAnywhere(place.holderId, all) ?: return
        if (place.loose) { panelRepository.deletePanel(holder.panel); return }
        val rest = holder.metrics.map { it.id }.filter { it != mid }
        if (rest.size < 2 && !com.eumeter.ui.model.DrawerPanel.isDrawer(holder.panel.displayConfig)) {
            val cfg = runCatching { JSONObject(holder.panel.displayConfig.ifBlank { "{}" }) }.getOrDefault(JSONObject())
            cfg.put(com.eumeter.ui.model.DrawerPanel.KEY, true)
            if (!cfg.has("panelName")) cfg.put("panelName", drawerNameOf(holder))
            panelRepository.updatePanel(holder.panel.copy(displayConfig = cfg.toString()))
        }
        panelRepository.updatePanelMetrics(holder.panel.id, rest)
    }

    /** Put [mid] at [target] (a drawer's list, or a loose panel on the surface). */
    private suspend fun organiseArrive(mid: Long, targetDrawer: Long?) {
        if (targetDrawer != null) {
            val drawer = findAnywhere(targetDrawer, panelRepository.observePanelsWithMetrics().first()) ?: return
            panelRepository.updatePanelMetrics(targetDrawer, (drawer.metrics.map { it.id } + mid).distinct())
        } else {
            val surface = activeSurface(); val page = currentPage.value
            val (col, row) = firstFreeOn(surface, page, 1, 1)
            panelRepository.insertPanel(
                Panel(gridCol = col, gridRow = row, gridColSpan = 1, gridRowSpan = 1,
                    gridPage = page, roomId = surface.roomId, drawerUid = surface.drawerUid),
                listOf(mid),
            )
        }
    }

    /** The row an item that is on no panel here gets: the row it already
     *  has elsewhere, else an app's new widget row. */
    private suspend fun organiseRowFor(item: OrgItem): Long? = when {
        item.rowId != null -> item.rowId
        item.pkg != null -> metricRepository.insertMetric(
            Metric(
                name = item.name, inputType = Metric.InputType.WIDGET,
                config = com.eumeter.ui.widget.WidgetSpec(com.eumeter.ui.widget.WidgetKind.APP, packageName = item.pkg).toConfig(),
                createdAt = System.currentTimeMillis(),
            ),
        )
        else -> null
    }

    /**
     * MOVE (or ALSO ADD) the items to [target]. A move leaves every other
     * place on this layer; an add keeps them (the same row, one more
     * window). A drawer or door item moves as a panel; it is never copied.
     */
    fun organisePut(items: List<OrgItem>, target: OrgTarget, move: Boolean) {
        viewModelScope.launch {
            val targetDrawer: Long? = when (target) {
                OrgTarget.Loose -> null
                is OrgTarget.Drawer -> target.id
                is OrgTarget.NewDrawer -> {
                    val surface = activeSurface(); val page = currentPage.value
                    val (col, row) = firstFreeOn(surface, page)
                    panelRepository.insertPanel(
                        Panel(gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2, gridPage = page,
                            roomId = surface.roomId, drawerUid = surface.drawerUid,
                            displayConfig = com.eumeter.ui.model.DrawerPanel.config(target.name.ifBlank { "Drawer" })),
                        emptyList(),
                    )
                }
            }
            for (item in items) {
                // A DRAWER OR A DOOR: the panel itself moves.
                if (item.panelId != null) {
                    if (item.panelId == targetDrawer) continue
                    if (targetDrawer != null) panelRepository.nestPanelInside(item.panelId, targetDrawer)
                    else if (item.places.firstOrNull()?.loose == false) {
                        val surface = activeSurface(); val page = currentPage.value
                        val pnl = panelRepository.getPanelById(item.panelId) ?: continue
                        val (col, row) = firstFreeOn(surface, page, pnl.gridColSpan.coerceAtMost(2), pnl.gridRowSpan.coerceAtMost(2))
                        panelRepository.detachChildPanel(item.panelId)
                        panelRepository.getPanelById(item.panelId)?.let {
                            panelRepository.updatePanel(it.copy(gridCol = col, gridRow = row, gridPage = page,
                                gridColSpan = it.gridColSpan.coerceAtMost(2), gridRowSpan = it.gridRowSpan.coerceAtMost(2)))
                        }
                    }
                    continue
                }
                val atTarget = item.places.filter { if (targetDrawer == null) it.loose else it.holderId == targetDrawer }
                val others = item.places - atTarget.toSet()
                if (atTarget.isEmpty()) {
                    val mid = item.places.firstOrNull()?.metricId ?: organiseRowFor(item) ?: continue
                    organiseArrive(mid, targetDrawer)
                }
                if (move) others.forEach { organiseLeave(it) }
            }
        }
    }

    /**
     * Focused on a drawer, at ✓: the ticked things go in, the unticked come
     * out — ONE coroutine, in order, so two changes to the same drawer can
     * never read the same old list and drop each other.
     */
    fun organiseApply(drawerId: Long, ins: List<OrgItem>, outs: List<OrgItem>) {
        viewModelScope.launch {
            ins.forEach { addHere(it, drawerId) }
            val leaving = outs.filter { it.panelId == null }.map { o -> o.copy(places = o.places.filter { it.holderId == drawerId }) }
            outs.filter { it.panelId != null }.forEach { child ->
                val all = panelRepository.observePanelsWithMetrics().first()
                val parentId = findAnywhere(drawerId, all)?.panel?.parentPanelId
                if (parentId != null) panelRepository.nestPanelInside(child.panelId!!, parentId)
                else panelRepository.detachChildPanel(child.panelId!!)
            }
            organiseRemoveNow(leaving, null)
        }
    }

    /** Put [item] in the drawer. A loose copy on the surface moves in; one
     *  in another drawer stays (and shows as twice). */
    private suspend fun addHere(item: OrgItem, drawerId: Long) {
        if (item.places.any { it.holderId == drawerId }) return
        if (item.panelId != null) {
            if (item.panelId != drawerId) panelRepository.nestPanelInside(item.panelId, drawerId)
            return
        }
        val mid = item.places.firstOrNull()?.metricId ?: organiseRowFor(item) ?: return
        organiseArrive(mid, drawerId)
        item.places.filter { it.loose }.forEach { organiseLeave(it) }
    }

    /**
     * OFF THIS LAYER: every place here goes. A thing still on a panel
     * somewhere else just loses these windows. One that would be left on
     * NO panel anywhere is asked about first (RemovalReview): a note to
     * Unsorted or the archive, a tracker kept (it stays where it is) or
     * archived; an app's or widget's row is archived quietly — the app
     * stays in the app drawer.
     */
    fun organiseRemove(items: List<OrgItem>) {
        viewModelScope.launch { organiseRemoveNow(items, null) }
    }

    private suspend fun organiseRemoveNow(items: List<OrgItem>, decisions: Map<Long, Boolean>?) {
        val leaving = items.filter { it.panelId == null }
        // How many panels show each row, everywhere — and how many of those are going.
        val shown = HashMap<Long, Int>()
        fun count(p: PanelWithMetrics) { p.metrics.forEach { shown[it.id] = (shown[it.id] ?: 0) + 1 }; p.childPanels.forEach { count(it) } }
        panelRepository.observePanelsWithMetrics().first().forEach { count(it) }
        val going = HashMap<Long, Int>()
        leaving.forEach { i -> i.places.mapNotNull { it.metricId }.forEach { going[it] = (going[it] ?: 0) + 1 } }
        val orphans = going.filter { (id, n) -> (shown[id] ?: 0) <= n }.keys
        val (quiet, ask) = reviewOrphans(orphans)
        if (ask.isNotEmpty() && decisions == null) {
            _removalReview.value = RemovalReview(ask, RemovalAction.Organise(items), "it stays where it is")
            return
        }
        val keptTrackers = ask.filter { !it.isNote && decisions?.get(it.metricId) != true }.map { it.metricId }.toSet()
        val archive = ask.filter { decisions?.get(it.metricId) == true }.map { it.metricId }
        val keepNotes = ask.filter { it.isNote && decisions?.get(it.metricId) != true }.map { it.metricId }
        for (item in leaving) {
            if (item.places.any { it.metricId in keptTrackers }) continue
            item.places.forEach { organiseLeave(it) }
        }
        (quiet + archive).forEach { metricRepository.setArchived(it, true) }
        fileIntoUnsorted(keepNotes)
    }

    /**
     * OUT OF A DRAWER, ONE LEVEL UP (Jim, 2026-10-31: "dragging something
     * outside its drawer should drop it on surface up, including up a
     * drawer level"): out of a drawer inside a drawer it lands in that
     * outer drawer; out of a drawer on the grid, onto the grid.
     */
    fun takeOutOfDrawer(drawerId: Long, metricId: Long? = null, childId: Long? = null) {
        viewModelScope.launch {
            fun find(id: Long, list: List<PanelWithMetrics>): PanelWithMetrics? {
                for (p in list) { if (p.panel.id == id) return p; find(id, p.childPanels)?.let { return it } }
                return null
            }
            val all = panelRepository.observePanelsWithMetrics().first()
            val drawer = find(drawerId, all) ?: return@launch
            val parentId = drawer.panel.parentPanelId
            if (childId != null) {
                if (parentId != null) panelRepository.nestPanelInside(childId, parentId)
                else panelRepository.detachChildPanel(childId)
                return@launch
            }
            val mid = metricId ?: return@launch
            if (parentId == null) { splitMetricFromPanel(drawerId, mid); return@launch }
            val parent = find(parentId, all) ?: return@launch
            panelRepository.updatePanelMetrics(drawerId, drawer.metrics.map { it.id }.filter { it != mid })
            panelRepository.updatePanelMetrics(parentId, (parent.metrics.map { it.id } + mid).distinct())
        }
    }

    fun splitMetricFromPanel(panelId: Long, metricId: Long) {
        viewModelScope.launch {
            val allPanels = panelRepository.observePanelsWithMetrics().first()
            val pwm = allPanels.firstOrNull { it.panel.id == panelId } ?: return@launch
            val remaining = pwm.metrics.map { it.id }.filter { it != metricId }
            // A DRAWER may be emptied (it stays a drawer, DrawerPanel); any
            // other panel keeps its last metric.
            if (remaining.isNotEmpty() || pwm.childPanels.isNotEmpty() ||
                com.eumeter.ui.model.DrawerPanel.isDrawer(pwm.panel.displayConfig)) {
                panelRepository.updatePanelMetrics(panelId, remaining)
            } else {
                // Last metric: can't split — leave the panel as-is.
                return@launch
            }
            // Find the first free 2×2 block on the source panel's home page.
            val occupied = buildSet<Pair<Int, Int>> {
                allPanels.forEach { p ->
                    if (p.panel.gridPage != pwm.panel.gridPage ||
                        p.panel.roomId != pwm.panel.roomId ||
                        p.panel.drawerUid != pwm.panel.drawerUid) return@forEach
                    for (r in 0 until p.panel.gridRowSpan)
                        for (c in 0 until p.panel.gridColSpan)
                            add((p.panel.gridCol + c) to (p.panel.gridRow + r))
                }
            }
            var col = 0; var row = 0
            outer@ for (r in 0..999) {
                for (c in 0 until com.eumeter.ui.grid.GRID_COLUMNS step 2) {
                    if ((c to r) !in occupied && (c + 1 to r) !in occupied
                        && (c to r + 1) !in occupied && (c + 1 to r + 1) !in occupied
                    ) { col = c; row = r; break@outer }
                }
            }
            panelRepository.insertPanel(
                Panel(
                    gridCol     = col,
                    gridRow     = row,
                    gridColSpan = 2,
                    gridRowSpan = 2,
                    gridPage    = pwm.panel.gridPage,
                    roomId      = pwm.panel.roomId,
                    drawerUid   = pwm.panel.drawerUid,
                ),
                listOf(metricId),
            )
        }
    }

    fun updatePanelGrid(panelId: Long, col: Int, row: Int, colSpan: Int, rowSpan: Int, undoLabel: String? = null) {
        viewModelScope.launch {
            val panel = panelRepository.getPanelById(panelId) ?: return@launch
            // A MOVE ON THE GRID, or a size from the tile's settings sheet, can be taken back (undoLabel; FAMILY_UI §13).
            val before = if (undoLabel != null) snapshotSpotsOf(listOf(panel)) else null
            panelRepository.updatePanel(
                panel.copy(
                    gridCol     = col,
                    gridRow     = row,
                    gridColSpan = colSpan,
                    gridRowSpan = rowSpan,
                )
            )
            if (before != null && undoLabel != null) offerLayoutUndoIfMoved(undoLabel, before)
        }
    }

    /**
     * Moves [draggingId] to the new grid position and bumps [displacedId] to
     * the free cell nearest its own spot, after the mover's new footprint is
     * reserved — GridEdit's rule, shared with the desktop.
     *
     * Occupancy is ONE SURFACE, ONE PAGE: the panels sharing the mover's
     * room, drawer and page. It used to be every top-level panel on that
     * page NUMBER across every surface — home's panels counted as a
     * cabinet's — so a bump inside a cabinet found no room until rows
     * below everything, and each later arrival went below that (Jim:
     * "sends things way way below where open spots are").
     */
    /** One surface's one page of top-level panels, as the grid rules see them. */
    private suspend fun pageBoxesOf(panel: Panel): List<com.eumeter.ui.grid.GridEdit.Box> =
        panelRepository.observePanelsWithMetrics().first()
            .filter {
                it.panel.parentPanelId == null &&
                    it.panel.gridPage == panel.gridPage &&
                    it.panel.roomId == panel.roomId &&
                    it.panel.drawerUid == panel.drawerUid
            }
            .map { pwm ->
                com.eumeter.ui.grid.GridEdit.Box(
                    pwm.panel.id, pwm.panel.gridCol, pwm.panel.gridRow,
                    pwm.panel.gridColSpan, pwm.panel.gridRowSpan,
                )
            }

    /** A drop that lands on other panels: EVERY one covered is bumped to
     *  the free cell nearest it (GridEdit.displacementsFor — the preview's
     *  own answer). */
    fun movePanelWithDisplacement(
        draggingId : Long, newCol: Int, newRow: Int, newColSpan: Int, newRowSpan: Int,
    ) {
        viewModelScope.launch {
            val dragging = panelRepository.getPanelById(draggingId) ?: return@launch
            val before = snapshotSpotsOf(listOf(dragging))
            val pushes = com.eumeter.ui.grid.GridEdit.displacementsFor(
                draggingId, newCol, newRow, newColSpan, newRowSpan, pageBoxesOf(dragging),
            )
            panelRepository.updatePanel(dragging.copy(gridCol = newCol, gridRow = newRow, gridColSpan = newColSpan, gridRowSpan = newRowSpan))
            pushes.forEach { (id, c, r) ->
                val pushed = panelRepository.getPanelById(id) ?: return@forEach
                panelRepository.updatePanel(pushed.copy(gridCol = c, gridRow = r))
            }
            offerLayoutUndoIfMoved("Undo move", before)
        }
    }

    /** The pick bar's size chips: resize in place, pushing what is covered
     *  (the corner handle's rule, for tiles too small to carry the handle). */
    fun resizePanelTo(panelId: Long, colSpan: Int, rowSpan: Int) = resizePanelsTo(listOf(panelId), colSpan, rowSpan)

    /** EVERY picked panel to one size (Jim, 2026-10-30: "multi select
     *  panels should allow like make all 2x2 … with an undo"): in reading
     *  order, each pushing what it covers, the pages as they stood kept for
     *  [undoLayout]. */
    fun resizePanelsTo(panelIds: List<Long>, colSpan: Int, rowSpan: Int) {
        viewModelScope.launch {
            val panels = panelIds.mapNotNull { panelRepository.getPanelById(it) }
            if (panels.isEmpty()) return@launch
            val before = snapshotSpotsOf(panels)
            panels.sortedWith(compareBy({ it.gridPage }, { it.gridRow }, { it.gridCol })).forEach { p ->
                val panel = panelRepository.getPanelById(p.id) ?: return@forEach
                val col = panel.gridCol.coerceAtMost(com.eumeter.ui.grid.GRID_COLUMNS - colSpan).coerceAtLeast(0)
                val pushes = com.eumeter.ui.grid.GridEdit.resizePushesFor(
                    panel.id, col, panel.gridRow, colSpan, rowSpan, pageBoxesOf(panel),
                )
                panelRepository.updatePanel(panel.copy(gridCol = col, gridColSpan = colSpan, gridRowSpan = rowSpan))
                pushes.forEach { (id, c, r) ->
                    val pushed = panelRepository.getPanelById(id) ?: return@forEach
                    panelRepository.updatePanel(pushed.copy(gridCol = c, gridRow = r))
                }
            }
            offerLayoutUndo(if (panels.size == 1) "Undo resize" else "Undo resize (${panels.size})", before)
        }
    }

    /** A layout change that can be taken back: where every panel on the
     *  touched pages stood before it. */
    data class LayoutUndo(
        val label: String,
        val boxes: List<com.eumeter.ui.grid.GridEdit.Box>,
        val stamp: Long,
        /** The page each of [boxes] stood on — a page carry is undone too. */
        val pages: Map<Long, Int> = emptyMap(),
        /** Tiles the change put there ([tilesForNewApps]): undone, they go. */
        val added: List<Long> = emptyList(),
    )

    /** Where every panel on the touched pages stood: the cells and the pages. */
    class LayoutSpots(val boxes: List<com.eumeter.ui.grid.GridEdit.Box>, val pages: Map<Long, Int>)

    private val _layoutUndo = MutableStateFlow<LayoutUndo?>(null)
    val layoutUndo: StateFlow<LayoutUndo?> = _layoutUndo.asStateFlow()
    private var layoutUndoClear: kotlinx.coroutines.Job? = null

    private suspend fun snapshotSpotsOf(panels: List<Panel>): LayoutSpots {
        val boxes = ArrayList<com.eumeter.ui.grid.GridEdit.Box>()
        val pages = HashMap<Long, Int>()
        panels.distinctBy { Triple(it.gridPage, it.roomId, it.drawerUid) }.forEach { p ->
            pageBoxesOf(p).forEach { b -> if (pages.put(b.id, p.gridPage) == null) boxes += b }
        }
        return LayoutSpots(boxes, pages)
    }

    /**
     * THE UNDO CHIP AFTER EVERY LAYOUT CHANGE (Jim, 2026-11-20: "might as
     * well make those consistent"): a move, a bump, a corner resize, a page
     * carry and a pick-bar size all offer it, as the desktop and every
     * family grid (PagedTileGrid) do — when the change moved anything.
     */
    private suspend fun offerLayoutUndoIfMoved(label: String, before: LayoutSpots) {
        val moved = before.boxes.any { b ->
            val p = panelRepository.getPanelById(b.id) ?: return@any false
            p.gridCol != b.col || p.gridRow != b.row || p.gridColSpan != b.colSpan || p.gridRowSpan != b.rowSpan ||
                p.gridPage != (before.pages[b.id] ?: p.gridPage)
        }
        if (moved) offerLayoutUndo(label, before)
    }

    private fun offerLayoutUndo(label: String, before: LayoutSpots) =
        offerUndo(LayoutUndo(label, before.boxes, System.currentTimeMillis(), before.pages))

    private fun offerUndo(undo: LayoutUndo) {
        _layoutUndo.value = undo
        layoutUndoClear?.cancel()
        layoutUndoClear = viewModelScope.launch {
            kotlinx.coroutines.delay(10_000)
            if (_layoutUndo.value === undo) _layoutUndo.value = null
        }
    }

    /** Every panel back where the last layout change found it. */
    fun undoLayout() {
        val undo = _layoutUndo.value ?: return
        _layoutUndo.value = null
        viewModelScope.launch {
            if (undo.added.isNotEmpty()) panelRepository.observePanelsWithMetrics().first().filter { it.panel.id in undo.added }.forEach { t ->
                panelRepository.deletePanel(t.panel)
                t.metrics.forEach { metricRepository.setArchived(it.id, true) }   // as when an app's tile is taken off by hand
            }
            undo.boxes.forEach { b ->
                val p = panelRepository.getPanelById(b.id) ?: return@forEach
                val page = undo.pages[b.id] ?: p.gridPage
                if (p.gridCol != b.col || p.gridRow != b.row || p.gridColSpan != b.colSpan || p.gridRowSpan != b.rowSpan || p.gridPage != page)
                    panelRepository.updatePanel(p.copy(gridCol = b.col, gridRow = b.row, gridColSpan = b.colSpan, gridRowSpan = b.rowSpan, gridPage = page))
                // a page carry taken back: the view goes back with the tile, as it followed it there
                if (p.gridPage != page) activeRoomStore.setPage(page)
            }
        }
    }

    fun dismissLayoutUndo() { _layoutUndo.value = null }

    /** The picked panels, one after another, into a drawer on the grid. */
    fun mergePanelsInto(ids: List<Long>, targetId: Long) {
        viewModelScope.launch { ids.filter { it != targetId }.forEach { mergeNow(it, targetId) } }
    }

    /** A new drawer where the first picked panel stood, holding them all. */
    fun newDrawerWith(ids: List<Long>) {
        viewModelScope.launch { newDrawerWithNow(ids) }
    }

    /** A drawer where the first of [ids] stands, holding them all; its panel id. */
    private suspend fun newDrawerWithNow(ids: List<Long>): Long? {
        val first = ids.firstNotNullOfOrNull { panelRepository.getPanelById(it) } ?: return null
        val drawerId = panelRepository.insertPanel(
            Panel(
                gridCol = first.gridCol, gridRow = first.gridRow,
                gridColSpan = first.gridColSpan, gridRowSpan = first.gridRowSpan,
                gridPage = first.gridPage, roomId = first.roomId, drawerUid = first.drawerUid,
                displayConfig = com.eumeter.ui.model.DrawerPanel.config("Drawer"),
            ),
            emptyList(),
        )
        ids.forEach { mergeNow(it, drawerId) }
        return drawerId
    }

    fun updatePanelMetrics(panelId: Long, metricIds: List<Long>) {
        viewModelScope.launch {
            panelRepository.updatePanelMetrics(panelId, metricIds)
        }
    }

    private data class MergeUndoState(
        val deletedPanel          : Panel,
        val deletedPanelMetricIds : List<Long>,
        val targetId              : Long,
        val targetOriginalMetricIds: List<Long>,
    )

    private var lastMergeUndo: MergeUndoState? = null
    /** Set instead of [lastMergeUndo] when the merge NESTED the mover. */
    private var lastNestUndo: Long? = null

    /**
     * Merges all metrics from [movingId] into [targetId], then deletes [movingId].
     * Called when the user drag-drops a panel directly onto another with centers aligned.
     * Stores undo state so the action can be reversed via [undoLastMerge].
     *
     * If the moving panel is itself compound (has multiple metrics OR nested children),
     * it is nested inside the target instead of flat-merged.
     */
    fun mergePanelInto(movingId: Long, targetId: Long) {
        viewModelScope.launch { mergeNow(movingId, targetId) }
    }

    private suspend fun mergeNow(movingId: Long, targetId: Long) {
        if (movingId == targetId) return
        run {
            val allPwm    = panelRepository.observePanelsWithMetrics().first()
            val movingPwm = allPwm.firstOrNull { it.panel.id == movingId } ?: return@run
            val targetPwm = allPwm.firstOrNull { it.panel.id == targetId } ?: return@run

            // A door has no metrics: the flat-merge path below would carry
            // nothing over and then DELETE the door panel. Doors always
            // nest — that is how a door joins a compound and survives it.
            val movingIsDoor = movingPwm.metrics.isEmpty() && runCatching {
                org.json.JSONObject(movingPwm.panel.displayConfig)
                    .let { o -> o.optLong("roomDoorFor", -1L) > 0 || o.optString("drawerDoorFor", "").isNotBlank() }
            }.getOrDefault(false)
            val movingIsCompound = movingPwm.metrics.size > 1 ||
                movingPwm.childPanels.isNotEmpty() || movingIsDoor ||
                com.eumeter.ui.model.DrawerPanel.isDrawer(movingPwm.panel.displayConfig)
            // THE TARGET BECOMES A DRAWER, SAID SO (Jim, 2026-11-09): a
            // plain panel that takes something in is a drawer from now on —
            // the flag keeps it one (front page, stack, name) however its
            // contents come and go, instead of a tile with a secret inside.
            if (targetPwm.metrics.size <= 1 && targetPwm.childPanels.isEmpty() &&
                !com.eumeter.ui.model.DrawerPanel.isDrawer(targetPwm.panel.displayConfig)
            ) {
                val cfg = runCatching { JSONObject(targetPwm.panel.displayConfig.ifBlank { "{}" }) }.getOrDefault(JSONObject())
                cfg.put(com.eumeter.ui.model.DrawerPanel.KEY, true)
                if (!cfg.has("showFrontPage")) cfg.put("showFrontPage", true)
                panelRepository.updatePanel(targetPwm.panel.copy(displayConfig = cfg.toString()))
            }
            if (movingIsCompound) {
                panelRepository.nestPanelInside(movingId, targetId)
                // The undo chip must undo THIS nest — never replay an older
                // flat-merge's stored undo.
                lastMergeUndo = null
                lastNestUndo = movingId
                return@run
            }

            lastNestUndo = null
            lastMergeUndo = MergeUndoState(
                deletedPanel           = movingPwm.panel,
                deletedPanelMetricIds  = movingPwm.metrics.map { it.id },
                targetId               = targetId,
                targetOriginalMetricIds = targetPwm.metrics.map { it.id },
            )
            val combined  = (targetPwm.metrics.map { it.id } + movingPwm.metrics.map { it.id }).distinct()
            panelRepository.updatePanelMetrics(targetId, combined)
            val movingPanel = panelRepository.getPanelById(movingId) ?: return@run
            panelRepository.deletePanel(movingPanel)
        }
    }

    /** Undoes the last compound (merge) action. No-op if there is nothing to undo. */
    fun undoLastMerge() {
        lastNestUndo?.let { childId ->
            lastNestUndo = null
            viewModelScope.launch { panelRepository.detachChildPanel(childId) }
            return
        }
        val undo = lastMergeUndo ?: return
        lastMergeUndo = null
        viewModelScope.launch {
            panelRepository.updatePanelMetrics(undo.targetId, undo.targetOriginalMetricIds)
            panelRepository.insertPanel(undo.deletedPanel, undo.deletedPanelMetricIds)
        }
    }

    /** Nest [childId] inside [parentId] as a sub-panel. */
    fun nestPanelInside(childId: Long, parentId: Long) {
        viewModelScope.launch { panelRepository.nestPanelInside(childId, parentId) }
    }

    /** Remove [childId] from its parent and return it to the home grid. */
    fun detachChildPanel(childId: Long) {
        viewModelScope.launch { panelRepository.detachChildPanel(childId) }
    }

    /** Persist a reordered folder — [metricPositions] and [childPositions] are (id, position) pairs. */
    fun updateFolderOrder(
        parentId        : Long,
        metricPositions : List<Pair<Long, Int>>,
        childPositions  : List<Pair<Long, Int>>,
    ) {
        viewModelScope.launch {
            panelRepository.updateFolderOrder(parentId, metricPositions, childPositions)
        }
    }

    /** A drawer's name, set where it is shown (the open drawer's title);
     *  blank = no name, the drawer falls back to its first item's. Read
     *  fresh at the write so a concurrent settings change is kept. */
    fun renamePanel(panelId: Long, name: String) {
        viewModelScope.launch {
            val panel = panelRepository.getPanelById(panelId) ?: return@launch
            val cfg = runCatching { org.json.JSONObject(panel.displayConfig.ifBlank { "{}" }) }.getOrDefault(org.json.JSONObject())
            if (name.isBlank()) cfg.remove("panelName") else cfg.put("panelName", name.trim())
            panelRepository.updatePanel(panel.copy(displayConfig = cfg.toString()))
        }
    }

    fun updatePanelDisplayConfig(panelId: Long, displayConfig: String) {
        viewModelScope.launch {
            val panel = panelRepository.getPanelById(panelId) ?: return@launch
            panelRepository.updatePanel(panel.copy(displayConfig = displayConfig))
        }
    }

    /**
     * Resizes [panelId] to (finCs × finRs) and moves each displaced panel to its
     * pre-computed free cell.  [pushes] is a list of (displacedId, newCol, newRow).
     */
    fun resizePanelWithPush(
        panelId : Long, pcol  : Int, prow  : Int,
        finCs   : Int,  finRs : Int,
        pushes  : List<Triple<Long, Int, Int>>,
    ) {
        viewModelScope.launch {
            val panel = panelRepository.getPanelById(panelId) ?: return@launch
            val before = snapshotSpotsOf(listOf(panel))
            panelRepository.updatePanel(panel.copy(gridCol = pcol, gridRow = prow, gridColSpan = finCs, gridRowSpan = finRs))
            pushes.forEach { (pushedId, newCol, newRow) ->
                val pushed = panelRepository.getPanelById(pushedId) ?: return@forEach
                panelRepository.updatePanel(pushed.copy(gridCol = newCol, gridRow = newRow))
            }
            offerLayoutUndoIfMoved("Undo resize", before)
        }
    }

    // ── Slider overlay ─────────────────────────────────────────────────────────

    data class SliderState(
        val metricId : Long,
        val value    : Float,
        val min      : Float,
        val max      : Float,
        val isInteger: Boolean,
        val unit     : String,
    )

    private val _sliderState = MutableStateFlow<SliderState?>(null)
    val sliderState: StateFlow<SliderState?> = _sliderState.asStateFlow()

    fun activateSlider(metricId: Long, value: Float, min: Float, max: Float, isInteger: Boolean, unit: String) {
        if (!sessionGateOk(metricId)) return
        _sliderState.value = SliderState(metricId, value, min, max, isInteger, unit)
    }

    fun updateSlider(value: Float) {
        _sliderState.value = _sliderState.value?.copy(value = value)
    }

    fun commitSlider() {
        val s = _sliderState.value ?: return
        _sliderState.value = null
        viewModelScope.launch {
            val entryId = if (s.isInteger) logMetricEntry(metricId = s.metricId, valueInt = com.eumeter.ui.panel.sliderOverlayWhole(s.value))
                          else             logMetricEntry(metricId = s.metricId, valueNumeric = com.eumeter.ui.panel.sliderOverlayNumeric(s.value))
            markRecentlyLogged(s.metricId, entryId)
        }
    }

    fun cancelSlider() {
        _sliderState.value = null
    }

    /** Dismiss the slider overlay without logging. Called by the in-panel gesture after it
     *  has already logged via onSliderRelease, so the overlay doesn't stay on screen. */
    fun dismissSlider() {
        _sliderState.value = null
    }

    // ── Metric alarms ───────────────────────────────────────────────────────
    // Rings waiting for a response, straight from the engine. Alarm responses
    // are exempt from the session gate: the alarm initiated the recording.

    val alarmRings: StateFlow<Map<Long, com.eumeter.app.data.time.AlarmEngine.PendingFire>> =
        alarmEngine.pendingFires

    fun respondToAlarm(metricId: Long) {
        viewModelScope.launch {
            val entryId = alarmEngine.respond(metricId)
            if (entryId != null) markRecentlyLogged(metricId, entryId)
        }
    }

    fun dismissAlarmAsMissed(metricId: Long) {
        viewModelScope.launch { alarmEngine.dismissAsMissed(metricId) }
    }

    /** Same metric, visible in two places: a plain copy of a panel — its
     *  metrics, size and display config — dropped at the bottom of the
     *  current page. The metric (and its data) stays ONE metric; only the
     *  panel is duplicated. */
    fun duplicatePanel(panelId: Long) {
        viewModelScope.launch {
            val panels = (uiState.value as? HomeUiState.Success)?.panels ?: return@launch
            fun find(list: List<PanelWithMetrics>): PanelWithMetrics? =
                list.firstOrNull { it.panel.id == panelId }
                    ?: list.firstNotNullOfOrNull { find(it.childPanels) }
            val src = find(panels) ?: return@launch
            val page = currentPage.value
            val surface = activeRoomStore.activeRoomId.value
            val maxRow = panels
                .filter { it.panel.gridPage == page && it.panel.roomId == surface && it.panel.drawerUid == activeRoomStore.activeDrawerUid.value && it.panel.parentPanelId == null }
                .maxOfOrNull { it.panel.gridRow + it.panel.gridRowSpan } ?: 0
            panelRepository.insertPanel(
                src.panel.copy(
                    id               = 0,
                    gridCol          = 0,
                    gridRow          = maxRow,
                    gridPage         = page,
                    roomId           = surface,
                    drawerUid        = activeRoomStore.activeDrawerUid.value,
                    parentPanelId    = null,
                    positionInParent = 0,
                ),
                src.metrics.map { it.id },
            ).also(activeRoomStore::askReveal)   // home brings it into view
        }
    }

    /** The "new panel" path: another door to an EXISTING metric — this is
     *  how duplicates are made. [superRoom] (rooms only) makes a WINDOW
     *  panel: it renders inside the room but the metric stays general —
     *  deliberately NOT room data. */
    /**
     * THE COMPOSE BUTTON: a standing note without the form, filed where
     * loose notes go, its panel placed, and the editor opened on it.
     */
    fun createLooseNote(onOpen: (Long) -> Unit) {
        viewModelScope.launch {
            val id = runCatching {
                looseNotes.create(
                    roomId = activeRoomStore.activeRoomId.value,
                    activeDrawerUid = activeRoomStore.activeDrawerUid.value,
                    currentPage = currentPage.value,
                )
            }.getOrNull() ?: return@launch
            markCabinetOpened("note:$id")
            onOpen(id)
        }
    }

    fun createPanelForMetric(metricId: Long, superRoom: Boolean = false) {
        viewModelScope.launch {
            settingsDataStore.clearUnpanelled(listOf(metricId))
            val page    = currentPage.value
            val surface = activeSurface()
            val (col, row) = firstFreeOn(surface, page)
            panelRepository.insertPanel(
                Panel(
                    gridCol       = col,
                    gridRow       = row,
                    gridColSpan   = 2,
                    gridRowSpan   = 2,
                    gridPage      = page,
                    roomId        = surface.roomId,
                    drawerUid     = surface.drawerUid,
                    displayConfig = if (superRoom) JSONObject().put("superRoom", true).toString() else "{}",
                ),
                listOf(metricId),
            ).also(activeRoomStore::askReveal)   // home brings it into view
        }
    }

    /** Tick a task straight from the panel — each tick is a full version
     *  row, exactly like a save in the editor. */
    fun toggleTodoTask(metricId: Long, lineIndex: Int) {
        if (!sessionGateOk(metricId)) return
        viewModelScope.launch {
            val latest = metricRepository.getLatestEntry(metricId)
                ?.takeIf { !it.isReset } ?: return@launch
            val lines = latest.valueText.orEmpty().lines().toMutableList()
            val flipped = lines.getOrNull(lineIndex)
                ?.let { com.eumeter.ui.note.toggleTaskLine(it) } ?: return@launch
            lines[lineIndex] = flipped
            // Ancestry, same as any editor save: a tick from the panel is an
            // edit like any other, and without a parent this version would
            // be a chain root that no concurrent edit could ever merge with.
            val entryId = logMetricEntry(
                metricId = metricId,
                valueText = lines.joinToString("\n"),
                uid = com.eumeter.app.domain.sync.SyncStamp.newUid(),
                basedOnUids = com.eumeter.app.domain.sync.VersionGraph
                    .parentsCsv(listOfNotNull(latest.uid)),
            )
            markRecentlyLogged(metricId, entryId)
        }
    }

    fun snoozeAlarm(metricId: Long, minutes: Int) {
        viewModelScope.launch { alarmEngine.snooze(metricId, minutes) }
    }

    /** Home-panel tap on an idle alarm metric: flip its armed switch in config.
     *  Rescheduling follows automatically from the app-level metric observer. */
    /** Android 12+ exact-alarm access is missing and the user just armed
     *  something that wants it — surface one honest ask (Jim: asking is
     *  good; the windowed fallback still rings within a minute). */
    val exactAlarmAsk: StateFlow<Boolean> = exactAlarmAskFlag.pending
    fun dismissExactAlarmAsk() { exactAlarmAskFlag.dismiss() }
    val fullScreenAsk: StateFlow<Boolean> = exactAlarmAskFlag.fullScreenPending
    fun dismissFullScreenAsk() { exactAlarmAskFlag.dismissFullScreen() }
    /** On opening home: an armed alarm that could not take the screen gets
     *  the ask once, not only at the next save. */
    fun checkAlarmFullScreen() {
        if (exactAlarmAskFlag.checkedOnOpen) return
        exactAlarmAskFlag.checkedOnOpen = true
        viewModelScope.launch {
            val armed = metricRepository.observeActive().first().any {
                it.inputType == com.eumeter.app.domain.model.Metric.InputType.ALARM &&
                    com.eumeter.ui.time.alarmsOn(it.config)
            }
            if (armed) exactAlarmAskFlag.requestFullScreenIfMissing()
        }
    }

    /** THE LITTLE PATCH AT THE BOTTOM after an alarm is armed from its
     *  panel — "Rings at 07:30 · in 7 h 32 min" — so a tap that lit the
     *  panel also says when (Jim, 2026-09-23). Cleared by the screen. */
    /** "Rings at 07:30 · in 7 h 32 min" after arming, as a chip in the one
     *  stack every logged metric uses. */
    private fun alarmNotice(metricId: Long, config: String?) {
        com.eumeter.ui.time.alarmSetNotice(config)?.let { entryUndoStore.notice(metricId, it) }
    }

    fun toggleReminderItem(metricId: Long, index: Int) {
        // Through the ENGINE, which holds the one lock all reminder config
        // writers share — a raw read-modify-write here raced the engine's
        // auto-disarm and could resurrect a fired one-off.
        viewModelScope.launch { reminderEngine.toggleItem(metricId, index) }
    }

    /** The alarm panel's HOLD: move its first time to [time] ("HH:mm") and
     *  arm it — set for the next time that time hits. An alarm still
     *  wearing its automatic name ("Alarm 07:30") is renamed to follow. */
    fun setAlarmTime(metricId: Long, time: String) {
        viewModelScope.launch {
            val metric = metricRepository.getMetricById(metricId) ?: return@launch
            val next = com.eumeter.ui.time.configWithAlarmTime(metric.config, time, arm = true) ?: return@launch
            val name = if (com.eumeter.ui.time.isAutoAlarmName(metric.name, metric.config)) nameScope.freeName(
                com.eumeter.ui.time.alarmAutoName(com.eumeter.ui.time.alarmFirstTime(next)),
                roomId = nameScope.scopeRoomIdOf(metricId), exceptId = metricId,
            ) else metric.name
            metricRepository.updateMetric(metric.copy(name = name, config = next))
            alarmNotice(metricId, next)
            exactAlarmAskFlag.requestForAlarm()
        }
    }

    fun toggleAlarmArmed(metricId: Long) {
        viewModelScope.launch {
            val metric = metricRepository.getMetricById(metricId) ?: return@launch
            val cfg = runCatching { org.json.JSONObject(metric.config ?: "{}") }
                .getOrElse { org.json.JSONObject() }
            val turningOn = !cfg.optBoolean("alarmsOn", true)
            cfg.put("alarmsOn", turningOn)
            metricRepository.updateMetric(metric.copy(config = cfg.toString()))
            if (turningOn) {
                alarmNotice(metricId, cfg.toString())
                exactAlarmAskFlag.requestForAlarm()
            }
        }
    }

    // ── Manual numeric entry ────────────────────────────────────────────────

    data class ManualEntryState(
        val metricId   : Long,
        val isInteger  : Boolean,
        val unit       : String,
        val current    : String,
        val metricLabel: String = "",
        val parseError : Boolean = false,
    )

    private val _manualEntryState = MutableStateFlow<ManualEntryState?>(null)
    val manualEntryState: StateFlow<ManualEntryState?> = _manualEntryState.asStateFlow()

    fun activateManualEntry(metricId: Long, isInteger: Boolean, unit: String, currentValue: String) {
        if (!sessionGateOk(metricId)) return
        val label = (_uiState.value as? HomeUiState.Success)
            ?.panels?.flatMap { it.metrics }?.firstOrNull { it.id == metricId }?.label() ?: ""
        _manualEntryState.value = ManualEntryState(metricId, isInteger, unit, currentValue, metricLabel = label)
    }

    fun commitManualEntry(text: String) {
        val s = _manualEntryState.value ?: return
        val longVal   = if (s.isInteger) text.toLongOrNull() else null
        val doubleVal = if (!s.isInteger) text.toDoubleOrNull() else null
        if ((s.isInteger && longVal == null) || (!s.isInteger && doubleVal == null)) {
            _manualEntryState.value = s.copy(parseError = true)
            return
        }
        _manualEntryState.value = null
        viewModelScope.launch {
            val entryId = if (s.isInteger) logMetricEntry(metricId = s.metricId, valueInt = longVal!!)
                          else             logMetricEntry(metricId = s.metricId, valueNumeric = doubleVal!!)
            markRecentlyLogged(s.metricId, entryId)
        }
    }

    fun cancelManualEntry() {
        _manualEntryState.value = null
    }

    // ── Edit mode ──────────────────────────────────────────────────────────

    // ── Add-to-room (drag a panel onto a door — the informed flow) ──────
    /** Everything the dialog needs, resolved at request time so the UI
     *  layer does no lookups of its own. */
    data class AddToRoomRequest(
        val panelId: Long,
        val roomId: Long,
        val roomName: String,
        val panelLabel: String,
        val metricIds: List<Long>,
        /** Set when the panel holds exactly one metric — the only shape
         *  that can be MOVED into a room. */
        val singleMetricId: Long?,
        /** Room is shared or joined — the visibility warnings apply. */
        val shared: Boolean,
        /** The door (or door-holding compound) panel that was dropped on. */
        val doorPanelId: Long,
        /** A cabinet standing in the room, when the drop was on ITS door
         *  (§17.5): the moved thing is housed there and a window lands on
         *  its surface. Null = the room's floor. */
        val drawerUid: String? = null,
        /** True when the target is the bare door — the compound outcome
         *  then nests the DOOR into the dropped panel, not the reverse. */
        val targetIsPureDoor: Boolean,
    )

    private val _addToRoomRequest = MutableStateFlow<AddToRoomRequest?>(null)
    val addToRoomRequest: StateFlow<AddToRoomRequest?> = _addToRoomRequest.asStateFlow()

    fun clearAddToRoom() { _addToRoomRequest.value = null }

    /** A panel was dropped on a room's door. Resolve the facts and put the
     *  question to the person — nothing moves until they answer. */
    fun requestAddToRoom(panelId: Long, roomId: Long, doorPanelId: Long, drawerUid: String? = null) {
        viewModelScope.launch {
            val all = panelRepository.observePanelsWithMetrics().first()
            val pwm = all.firstOrNull { it.panel.id == panelId } ?: return@launch
            // Spacers and bare doors have nothing to offer a room. A compound
            // holding ONLY child panels still gets the dialog — its compound
            // option is real; window/move need direct metrics and hide.
            if (pwm.metrics.isEmpty() && pwm.childPanels.isEmpty()) return@launch
            val doorPwm = all.firstOrNull { it.panel.id == doorPanelId }
            val room = roomDao.getRoomById(roomId) ?: return@launch
            // Shared = marked shared, configured live-shared, or joined —
            // err toward TRUE: over-warning is a nuisance, under-warning is
            // a breach of the "fully informed" rule.
            val sharedMarks = runCatching {
                settingsDataStore.sharedRoomUids.first()
            }.getOrDefault(emptySet())
            val cfgShared = runCatching {
                org.json.JSONObject(room.config).optBoolean("sharedLive", false)
            }.getOrDefault(true)
            _addToRoomRequest.value = AddToRoomRequest(
                panelId = panelId,
                roomId = roomId,
                roomName = room.name,
                panelLabel = pwm.metrics.firstOrNull()?.label() ?: "tile",
                metricIds = pwm.metrics.map { it.id },
                singleMetricId = pwm.metrics.singleOrNull()?.id,
                shared = cfgShared || room.uid in sharedMarks,
                doorPanelId = doorPanelId,
                drawerUid = drawerUid,
                targetIsPureDoor = doorPwm != null && doorPwm.metrics.isEmpty() &&
                    doorPwm.childPanels.isEmpty(),
            )
        }
    }

    /** The WINDOW outcome: super-room panels in the room, metric stays
     *  personal — the room never owns it. */
    fun addRoomWindowPanels(req: AddToRoomRequest) {
        viewModelScope.launch {
            var maxRow = panelRepository.observePanelsWithMetrics().first()
                .filter { it.panel.roomId == req.roomId && it.panel.drawerUid == req.drawerUid && it.panel.parentPanelId == null }
                .maxOfOrNull { it.panel.gridRow + it.panel.gridRowSpan } ?: 0
            req.metricIds.forEach { metricId ->
                panelRepository.insertPanel(
                    com.eumeter.app.domain.model.Panel(
                        gridCol = 0, gridRow = maxRow,
                        gridColSpan = 2, gridRowSpan = 2, gridPage = 0,
                        roomId = req.roomId, drawerUid = req.drawerUid,
                        displayConfig = org.json.JSONObject().put("superRoom", true).toString(),
                    ),
                    listOf(metricId),
                )
                maxRow += 2
            }
            _addToRoomRequest.value = null
        }
    }

    /** The MOVE outcome: an in-room panel makes the metric ROOM-OWNED —
     *  the next backup's separation strip moves the metric and its whole
     *  history into the room's folder. The home panel goes with it (the
     *  archive ⇔ home agreement rule: a metric that left the personal
     *  record must not keep a live panel claiming otherwise). */
    fun moveMetricPanelToRoom(req: AddToRoomRequest) {
        val metricId = req.singleMetricId ?: return
        viewModelScope.launch {
            // Into one of the room's cabinets (§17.5): the housing row moves
            // too, so the cabinet decides ownership from here on. Onto the
            // floor: a thing housed elsewhere is un-housed, since a room's
            // floor is a placement and the old cabinet was another record's.
            metricRepository.getMetricById(metricId)?.let { m ->
                val cfg = if (req.drawerUid != null) com.eumeter.app.domain.model.Filing.file(m.config, req.drawerUid)
                          else com.eumeter.app.domain.model.Filing.fileAtHome(m.config)
                if (cfg != m.config) metricRepository.updateMetric(m.copy(config = cfg))
            }
            val maxRow = panelRepository.observePanelsWithMetrics().first()
                .filter { it.panel.roomId == req.roomId && it.panel.drawerUid == req.drawerUid && it.panel.parentPanelId == null }
                .maxOfOrNull { it.panel.gridRow + it.panel.gridRowSpan } ?: 0
            panelRepository.insertPanel(
                com.eumeter.app.domain.model.Panel(
                    gridCol = 0, gridRow = maxRow,
                    gridColSpan = 2, gridRowSpan = 2, gridPage = 0,
                    roomId = req.roomId, drawerUid = req.drawerUid,
                    displayConfig = "{}",
                ),
                listOf(metricId),
            )
            removePanel(req.panelId, skipDoorPrompt = true)
            _addToRoomRequest.value = null
        }
    }

    /** The COMPOUND outcome of a door drop: the panels join on the home
     *  grid and NOTHING enters the room. Dropped on a bare door, the DOOR
     *  nests into the dropped panel (nesting into a door would hide it
     *  behind its own face); dropped on a door-holding compound, the
     *  dropped panel joins that compound like any centre-drop. */
    fun compoundWithDoor(req: AddToRoomRequest) {
        if (req.targetIsPureDoor) mergePanelInto(req.doorPanelId, req.panelId)
        else mergePanelInto(req.panelId, req.doorPanelId)
        _addToRoomRequest.value = null
    }

    private val _editModeActive = MutableStateFlow(false)
    val editModeActive: StateFlow<Boolean> = _editModeActive.asStateFlow()

    fun enterEditMode() { _editModeActive.value = true }
    // The layout undo outlives Done: its chip runs its ten seconds out.
    fun exitEditMode()  { _editModeActive.value = false }

    // ── Recently-logged flash (for Track 7 illuminate-fade) ────────────────

    private val _recentlyLoggedMetricIds = MutableStateFlow<Set<Long>>(emptySet())
    val recentlyLoggedMetricIds: StateFlow<Set<Long>> = _recentlyLoggedMetricIds.asStateFlow()

    private val recentlyLoggedJobs = mutableMapOf<Long, Job>()

    private fun markRecentlyLogged(metricId: Long, entryId: Long) {
        recordLastEntry(metricId, entryId)
        // A CAPTURE IS A CHANGE WORTH CARRYING. Every other push in the app
        // hangs off a lifecycle or navigation moment — opening, leaving,
        // closing a note, exiting a room — so tapping a counter or sliding a
        // value while simply sitting on the grid wrote to the database and
        // stopped there. The record only reached the folder when the app was
        // next closed, which is what made syncing look like it was waiting
        // for the user to switch apps.
        //
        // Cheap enough to sit on this path: quickPush.request returns at once
        // when nothing is newer than the journal's watermark, and holds its
        // own 5-second floor besides, so a burst of taps costs one append.
        // The pushPending guard below keeps even the call itself off the
        // per-tap path while a push is already coming.
        schedulePushAfterCapture()
        _recentlyLoggedMetricIds.value = _recentlyLoggedMetricIds.value + metricId
        recentlyLoggedJobs[metricId]?.cancel()
        recentlyLoggedJobs[metricId] = viewModelScope.launch {
            // Just long enough for the snap-to-peak frame to register before
            // we hand off to the long fade. Keeping this near-zero means the
            // panel never "sits" at peak — it begins decaying immediately,
            // so a rapid follow-up tap still produces a perceptible flash.
            delay(50L)
            _recentlyLoggedMetricIds.value = _recentlyLoggedMetricIds.value - metricId
            recentlyLoggedJobs.remove(metricId)
        }
    }

    /** One pending post-capture push at a time. */
    private var pushJob: Job? = null

    /**
     * Carry what was just captured, shortly.
     *
     * DELIBERATELY NOT IMMEDIATE. Capturing comes in bursts — ticking four
     * things off a grid in ten seconds is the ordinary way this app is used —
     * and each push wakes eusync's process. Waiting a few seconds for the
     * burst to finish turns those four wakeups into one, and still gets the
     * entries onto the other device long before the foreground ticker or
     * closing the app would have.
     */
    // When the OLDEST unpushed capture happened; 0 = nothing pending.
    private var firstPendingCaptureAt = 0L

    private fun schedulePushAfterCapture() {
        val now = System.currentTimeMillis()
        if (firstPendingCaptureAt == 0L) firstPendingCaptureAt = now
        // CEILING ON THE DEBOUNCE. A pure trailing 8s debounce never fires
        // while the user keeps logging — which is exactly what an active
        // room session looks like, so a whole sitting could go uncarried
        // until the person paused (Jim: "syncs not quick while a session
        // is going"). The quiet-pause behaviour stays; a capture burst now
        // also pushes at least every 20s while it lasts.
        val waited = now - firstPendingCaptureAt
        // The anchor resets SYNCHRONOUSLY at the ceiling decision — resetting
        // it inside the coroutine meant a cancelled job (every superseded
        // one) never reset it, so after one 20s burst EVERY later capture
        // read a stale anchor, decided "over the ceiling", and pushed with
        // zero delay: the debounce collapsed into a per-tap push storm, the
        // exact thing it exists to prevent.
        val overCeiling = waited >= 20_000L
        if (overCeiling) firstPendingCaptureAt = 0L
        pushJob?.cancel()
        pushJob = viewModelScope.launch {
            delay(if (overCeiling) 0L else 8_000L)
            firstPendingCaptureAt = 0L
            quickPush.request("capture")
        }
    }

    // ── Last-logged entry undo ─────────────────────────────────────────────
    // State lives in EntryUndoStore (singleton) so EumeterRoot can render
    // the chips above PulseOverlay without z-order issues. The store owns
    // per-chip coalescing and 4 s auto-expiry.

    private fun recordLastEntry(metricId: Long, entryId: Long) {
        viewModelScope.launch {
            val label = metricRepository.getMetricById(metricId)?.label() ?: ""
            entryUndoStore.appendPending(metricId, label, entryId)
        }
    }
}
